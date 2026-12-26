package run.samp.client.ui.hud;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.state.level.CameraRenderState;

import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;

import org.jspecify.annotations.Nullable;

import run.samp.client.Samp;
import run.samp.client.ui.Look;
import run.samp.client.ui.edit.WorldScreen;
import run.samp.client.ui.textdraw.Picture;
import run.samp.client.ui.textdraw.Quads;
import run.samp.client.ui.textdraw.Textdraws;
import run.samp.client.world.Costume;
import run.samp.client.world.People;
import run.samp.client.world.Physics;
import run.samp.client.world.Skins;
import run.samp.client.world.Traffic;
import run.samp.client.world.combat.Combat;
import run.samp.client.world.combat.Guns;
import run.samp.gta.map.GtaMap;
import run.samp.gta.model.Sprites;
import run.samp.gta.model.Texture;
import run.samp.net.raknet.Bits;

/** Indicators of the original game in the look of Minecraft: radar, slots, money, clock, wanted stars, deaths and texts in the world. */
public final class Hud implements AutoCloseable {
	/** What the session knows about its own player; breath goes from 0 to 1. */
	public record Status(float health, float armour, float breath, int money, int hour, int minute, Combat combat) {
	}

	private static final float GRID = 448;
	private static final int DEATHS = 5;
	private static final int STARS = 6;
	private static final int NOBODY = 0xFFFF;
	private static final float WALK_RANGE = 130;
	private static final float RIDE_RANGE = 230;
	private static final int RADAR = 92;
	private static final int MARGIN = 14;
	/** Paper around the radar in units of the interface. */
	private static final int PAPER = 4;
	/** Height of the letters of the money on the original screen. */
	private static final float LETTERS = 18;
	/** Rows of the money and of the stars. */
	private static final int LINE = 11;
	private static final float DEATHS_TOP = 114;
	private static final int MONEY = 0xFF55FF55;
	private static final int DEBT = 0xFFFF5555;
	private static final int OPAQUE = 0xFF000000;
	private static final int GAP = 2;
	private static final float DEATH_BACK = 0.35f;
	/** Top of the name of a boss, and from it to the bar. */
	private static final int BOSS_TOP = 3;
	private static final int BOSS_NAME = 9;
	private static final int CROSSHAIR = 15;
	private static final Identifier SIGHT = Identifier.withDefaultNamespace("hud/crosshair");
	private static final String[] STAR = {
			"    #    ",
			"   #+#   ",
			"####+####",
			"#+++++oo#",
			" #+++oo# ",
			"  #+oo#  ",
			" #+ooo## ",
			" #o###o# ",
			" ##   ## "};

	/** Skins are numbers for {@link Skins#portrait}. */
	private record Death(@Nullable String killer, int killerColour, int killerSkin, String victim, int victimColour, int victimSkin, int weapon) {
	}

	private final Minecraft client = Minecraft.getInstance();
	private final People people;
	private final Traffic traffic;
	private final Skins skins;
	private final Hotbar hotbar;
	private final Radar radar;
	private final WorldTexts texts;
	private final GtaMap map;
	private final Sprites sprites;
	/** Pictures by dictionary and name; null for those the game does not have. */
	private final Map<String, @Nullable Picture> pictures = new HashMap<>();
	private final ArrayDeque<Death> deaths = new ArrayDeque<>();
	private final Textdraws textdraws;
	private final Countdown countdown = new Countdown();
	private Countdown.@Nullable Bar bar;
	private int wanted;
	/** The original shows the clock only when the server asks for it. */
	private boolean clock;
	private float @Nullable [] checkpoint;
	private float @Nullable [] race;

	public Hud(GtaMap map, Sprites sprites, Textdraws textdraws, People people, Traffic traffic, Physics physics, Skins skins) {
		this.people = people;
		this.traffic = traffic;
		this.skins = skins;
		this.map = map;
		this.sprites = sprites;
		this.textdraws = textdraws;
		radar = new Radar(map, sprites);
		hotbar = new Hotbar(textdraws, this::icon);
		texts = new WorldTexts(people, traffic, physics);
	}

	/** False when the message belongs to someone else. */
	public boolean handle(int id, Bits in) {
		switch (id) {
			case 133 -> wanted = Math.min(6, in.u8());
			case 30 -> clock = in.u8() != 0;
			case 60 -> in.u32(); // The internal clock of the game engine; the original shows it nowhere.
			case 55 -> {
				Death death = death(in.u16(), in.u16(), in.u8());
				if (death != null) {
					deaths.add(death);
					if (deaths.size() > DEATHS) {
						deaths.remove();
					}
				}
			}
			case 107 -> checkpoint = new float[] {in.real(), in.real(), in.real(), in.real()};
			case 37 -> checkpoint = null;
			case 38 -> {
				in.u8();
				float[] at = in.vector();
				in.vector();
				race = new float[] {at[0], at[1], at[2], in.real()};
			}
			case 39 -> race = null;
			default -> {
				return radar.handle(id, in) || texts.handle(id, in);
			}
		}
		return true;
	}

	private @Nullable Death death(int killer, int victim, int weapon) {
		People.Person by = killer == NOBODY ? null : people.player(killer);
		People.Person dead = people.player(victim);
		return dead == null ? null : new Death(by == null ? null : by.name, by == null ? 0 : by.colour, by == null ? -1 : people.face(by),
				dead.name, dead.colour, people.face(dead), weapon);
	}

	/** Cylinders to show in the world: x, y, z and radius in game axes. */
	public List<float[]> markers() {
		List<float[]> result = new ArrayList<>();
		if (checkpoint != null) {
			result.add(checkpoint);
		}
		if (race != null) {
			result.add(race);
		}
		return result;
	}

	private List<Radar.Dot> dots(LocalPlayer player) {
		List<Radar.Dot> dots = new ArrayList<>();
		for (Traffic.Vehicle vehicle : traffic.all()) {
			Vec3 at = vehicle.point(new float[3]);
			Radar.Dot dot = Radar.Dot.vehicle((float) at.x, (float) -at.z, (float) at.y, at.distanceTo(player.position()), people.occupied(vehicle),
					vehicle.objective());
			if (dot != null) {
				dots.add(dot);
			}
		}
		for (People.Person person : people.players()) {
			float[] at = people.dot(person);
			if (at != null) {
				dots.add(Radar.Dot.player(at, person.mark(), person.body != null));
			}
		}
		for (float[] target : markers()) {
			dots.add(Radar.Dot.checkpoint(target));
		}
		return dots;
	}


	/** The map over the whole window around a point, with the north up; scale is in pixels per metre. */
	void map(GuiGraphicsExtractor graphics, Radar.View view, LocalPlayer player) {
		radar.ground(graphics, view);
		radar.marks(graphics, view, client.getWindow().getHeight() / GRID * 7, client.getWindow().getHeight() / GRID, player, dots(player));
	}

	float @Nullable [] waypoint() {
		return radar.waypoint();
	}

	void waypoint(float @Nullable [] place) {
		radar.waypoint(place);
	}

	public void prepare(CameraRenderState camera) {
		texts.prepare(camera);
	}

	/** Height in interface units that the chat has to leave free at the bottom. */
	public static int radarSpace(Minecraft client) {
		return Math.round((RADAR + MARGIN) * client.getWindow().getHeight() / GRID / client.getWindow().getGuiScale()) - 30 + 2 * LINE * scale(client);
	}

	/** How many times the letters of Minecraft are enlarged to be as high as those of the game. */
	private static int scale(Minecraft client) {
		return Math.max(1, Math.round(LETTERS * client.getWindow().getHeight() / GRID / client.getWindow().getGuiScale() / client.font.lineHeight));
	}

	/** Boards of the world lie under everything else, also under the names of players. */
	public void boards(GuiGraphicsExtractor graphics) {
		texts.boards(graphics);
	}

	/** Test hook: the part left of the countdown on the screen, negative without one. */
	public float countdown() {
		return bar == null ? -1 : bar.part();
	}

	/** The countdown of the server as the bar of a boss, unless a textdraw lies there. */
	private void boss(GuiGraphicsExtractor graphics) {
		bar = countdown.follow(textdraws.texts(), System.nanoTime());
		if (bar == null) {
			return;
		}
		int width = Math.max(Look.BOSS_WIDTH, client.font.width(bar.text()));
		int left = (graphics.guiWidth() - width) / 2;
		int bottom = BOSS_TOP + BOSS_NAME + Look.BOSS_HEIGHT;
		float gui = client.getWindow().getGuiScale();
		if (textdraws.covers(left * gui, BOSS_TOP * gui, (left + width) * gui, bottom * gui)) {
			bar = null;
			return;
		}
		graphics.centeredText(client.font, bar.text(), graphics.guiWidth() / 2, BOSS_TOP, -1);
		Look.boss(graphics, "yellow", (graphics.guiWidth() - Look.BOSS_WIDTH) / 2, BOSS_TOP + BOSS_NAME, Look.BOSS_WIDTH, bar.part());
	}

	public void draw(GuiGraphicsExtractor graphics, Status status) {
		if (status.combat.scoped()) {
			scope(graphics);
		}
		texts.draw(graphics);
		boss(graphics);
		LocalPlayer player = client.player;
		float width = client.getWindow().getWidth();
		float unit = client.getWindow().getHeight() / GRID;
		float gui = client.getWindow().getGuiScale();
		if (!(client.gui.screen() instanceof ChatScreen) && !Samp.session().tuning().busy()) {
			// Whole units of the interface, so that the squares of the paper stay even.
			int side = 2 * Math.round(RADAR * unit / gui / 2);
			int left = Math.round(MARGIN * unit / gui);
			int top = Math.round((GRID - MARGIN) * unit / gui) - side;
			Look.paper(graphics, left - PAPER, top - PAPER, side + 2 * PAPER, side + 2 * PAPER, 1);
			float half = side * gui / 2;
			float range = traffic.ridden() == null ? WALK_RANGE : RIDE_RANGE;
			Radar.View view = new Radar.View(left * gui + half, top * gui + half, half, half, (float) player.getX(), (float) -player.getZ(),
					half / range, Math.toRadians(180 - player.getYRot()), true);
			radar.ground(graphics, view);
			radar.marks(graphics, view, half / 9, unit, player, dots(player));
		}
		if (!(client.gui.screen() instanceof WorldScreen)) {
			// The buttons of the editor lie in the same place.
			hotbar.draw(graphics, status);
		}
		if (status.combat.aiming() && !status.combat.scoped() && !client.options.getCameraType().isFirstPerson()) {
			graphics.pose().pushMatrix();
			graphics.pose().translate(graphics.guiWidth() * Combat.SIGHT_X - CROSSHAIR / 2f, graphics.guiHeight() * Combat.SIGHT_Y - CROSSHAIR / 2f);
			graphics.blitSprite(GuiPipeline.CROSSHAIR, SIGHT, 0, 0, CROSSHAIR, CROSSHAIR);
			graphics.pose().popMatrix();
		}
		// The places of the original on its grid of 640 by 448, counted from the right edge: servers leave them free.
		int right = Math.round((width - 32 * unit) / gui);
		int scale = scale(client);
		if (clock) {
			write(graphics, String.format("%02d:%02d", status.hour, status.minute), right, 22 * unit / gui, scale, -1);
		}
		// The money and the stars stand over the radar, between it and the chat.
		int left = Math.round(MARGIN * unit / gui) - PAPER;
		int over = Math.round((GRID - MARGIN - RADAR) * unit / gui) - PAPER - LINE * scale;
		String money = (status.money < 0 ? "-$" : "$") + String.format("%08d", Math.abs((long) status.money));
		write(graphics, money, left + client.font.width(money) * scale, over, scale, status.money < 0 ? DEBT : MONEY);
		if (wanted > 0) {
			for (int i = 0; i < STARS; i++) {
				star(graphics, left + i * (STAR.length + 1) * scale, over - LINE * scale, scale, i < wanted);
			}
		}
		drawDeaths(graphics, right, Math.round(DEATHS_TOP * unit / gui));
		Traffic.Vehicle ridden = traffic.ridden();
		if (ridden != null) {
			write(graphics, ridden.speed() + " km/h", right, (GRID - 40) * unit / gui, scale, -1);
		}
	}

	/** A star of squares; one that is not earned is a shadow. */
	private static void star(GuiGraphicsExtractor graphics, int left, int top, int scale, boolean lit) {
		for (int row = 0; row < STAR.length; row++) {
			for (int column = 0; column < STAR.length; column++) {
				char kind = STAR[row].charAt(column);
				if (kind != ' ') {
					int x = left + column * scale;
					int y = top + row * scale;
					graphics.fill(x, y, x + scale, y + scale, !lit ? 0x60000000 : kind == '#' ? 0xFF3F2A00 : kind == '+' ? 0xFFFFF27A : 0xFFFFC21A);
				}
			}
		}
	}

	/** Right-aligned text in whole multiples of the letters of Minecraft. */
	private void write(GuiGraphicsExtractor graphics, String text, int right, float y, int scale, int argb) {
		graphics.pose().pushMatrix();
		graphics.pose().translate(right, Math.round(y));
		graphics.pose().scale(scale);
		graphics.text(client.font, text, -client.font.width(text), 0, argb);
		graphics.pose().popMatrix();
	}

	/** Kills, the newest below: the faces and names of both, and between them the weapon in a slot. */
	private void drawDeaths(GuiGraphicsExtractor graphics, int right, int y) {
		for (Death death : deaths) {
			int left = right - Look.FACE - nameWidth(death.victim) - Look.SLOT - (death.killer == null ? 0 : nameWidth(death.killer) + Look.FACE);
			graphics.fill(left - 2, y + 3, right + 2, y + Look.SLOT - 3, client.options.getBackgroundColor(DEATH_BACK));
			int x = left;
			if (death.killer != null) {
				Look.face(graphics, skins.portrait(death.killerSkin), x, y + 5);
				x += Look.FACE;
				graphics.text(client.font, death.killer, x + GAP, y + 5, OPAQUE | death.killerColour);
				x += nameWidth(death.killer);
			}
			Look.slot(graphics, x, y);
			Picture icon = icon(death.weapon);
			if (icon == null) {
				graphics.centeredText(client.font, "☠", x + Look.SLOT / 2, y + 5, -1);
			} else {
				Hotbar.icon(graphics, icon, x + 1, y + 1, -1);
			}
			x += Look.SLOT;
			Look.face(graphics, skins.portrait(death.victimSkin), x + GAP, y + 5);
			graphics.text(client.font, death.victim, x + Look.FACE + 2 * GAP, y + 5, OPAQUE | death.victimColour);
			y += Look.SLOT + 1;
		}
	}

	private int nameWidth(String name) {
		return client.font.width(name) + 2 * GAP;
	}

	/** Icon of a weapon as an item of Minecraft; null for a reason of death that is no weapon. */
	private @Nullable Picture icon(int weapon) {
		GtaMap.Model model = map.models.get(Costume.model(weapon));
		String txd = weapon == Guns.FISTS ? "hud" : model == null ? null : model.txd();
		String name = weapon == Guns.FISTS ? "fist" : model == null ? null : model.name() + "icon";
		String key = "item " + txd + "/" + name;
		if (txd != null && !pictures.containsKey(key)) {
			Texture texture = sprites.find(txd, name);
			pictures.put(key, texture == null ? null : Picture.sharp(key, new Picture.Source(texture).item()));
		}
		return pictures.get(key);
	}

	private @Nullable Picture picture(String txd, String name) {
		return pictures.computeIfAbsent(txd + "/" + name, key -> {
			Texture texture = sprites.find(txd, name);
			return texture == null ? null : new Picture(key, new Picture.Source(texture));
		});
	}

	/** A quarter of a picture drawn four times around the point. */
	private static void mirrored(GuiGraphicsExtractor graphics, @Nullable Picture quarter, float x, float y, float size) {
		if (quarter == null) {
			return;
		}
		Quads quads = new Quads(quarter);
		quads.add(x - size, y - size, x, y, 0, 0, 1, 1, -1);
		quads.add(x, y - size, x + size, y, 1, 0, 0, 1, -1);
		quads.add(x - size, y, x, y + size, 0, 1, 1, 0, -1);
		quads.add(x, y, x + size, y + size, 1, 1, 0, 0, -1);
		quads.draw(graphics);
	}

	private void scope(GuiGraphicsExtractor graphics) {
		float width = client.getWindow().getWidth();
		float height = client.getWindow().getHeight();
		float half = height / 2;
		mirrored(graphics, picture("sniper", "snipercrosshair"), width / 2, half, half);
		Quads.fill(graphics, 0, 0, width / 2 - half, height, 0xFF000000);
		Quads.fill(graphics, width / 2 + half, 0, width, height, 0xFF000000);
	}

	/** Forgets what belongs to the current game mode. */
	public void clear() {
		radar.clear();
		texts.clear();
		countdown.clear();
		bar = null;
		deaths.clear();
		wanted = 0;
		clock = false;
		checkpoint = null;
		race = null;
	}

	@Override
	public void close() {
		radar.close();
		pictures.values().forEach(picture -> {
			if (picture != null) {
				picture.close();
			}
		});
		pictures.clear();
	}
}
