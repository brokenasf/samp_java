package run.samp.client.ui.hud;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.state.level.CameraRenderState;

import org.jspecify.annotations.Nullable;

import run.samp.client.ui.textdraw.Lettering;
import run.samp.client.ui.textdraw.Picture;
import run.samp.client.ui.textdraw.Quads;
import run.samp.client.world.Costume;
import run.samp.client.world.People;
import run.samp.client.world.Physics;
import run.samp.client.world.Traffic;
import run.samp.client.world.combat.Combat;
import run.samp.client.world.combat.Guns;
import run.samp.gta.map.GtaMap;
import run.samp.gta.model.Sprites;
import run.samp.gta.model.Texture;
import run.samp.net.raknet.Bits;

/** Indicators of the original game: radar, health, armour, money, clock, wanted stars, deaths and texts in the world. */
public final class Hud implements AutoCloseable {
	/** What the session knows about its own player. */
	public record Status(float health, float armour, int money, int hour, int minute, Combat combat) {
	}

	private static final float GRID = 448;
	private static final int PRICEDOWN = 3;
	private static final int DEATHS = 5;
	private static final int NOBODY = 0xFFFF;
	private static final float WALK_RANGE = 130;
	private static final float RIDE_RANGE = 230;
	private static final int RADAR = 92;
	private static final int MARGIN = 14;

	private record Death(@Nullable String killer, int killerColour, String victim, int victimColour) {
	}

	private final Minecraft client = Minecraft.getInstance();
	private final People people;
	private final Traffic traffic;
	private final Lettering letters;
	private final Radar radar;
	private final WorldTexts texts;
	private final GtaMap map;
	private final Sprites sprites;
	/** Pictures by dictionary and name; null for those the game does not have. */
	private final Map<String, @Nullable Picture> pictures = new HashMap<>();
	private final ArrayDeque<Death> deaths = new ArrayDeque<>();
	private int wanted;
	/** The original shows the clock only when the server asks for it. */
	private boolean clock;
	private float @Nullable [] checkpoint;
	private float @Nullable [] race;

	public Hud(GtaMap map, Sprites sprites, Lettering letters, People people, Traffic traffic, Physics physics) {
		this.people = people;
		this.traffic = traffic;
		this.letters = letters;
		this.map = map;
		this.sprites = sprites;
		radar = new Radar(map, sprites);
		texts = new WorldTexts(people, traffic, physics);
	}

	/** False when the message belongs to someone else. */
	public boolean handle(int id, Bits in) {
		switch (id) {
			case 133 -> wanted = Math.min(6, in.u8());
			case 30 -> clock = in.u8() != 0;
			case 60 -> in.u32(); // The internal clock of the game engine; the original shows it nowhere.
			case 55 -> {
				Death death = death(in.u16(), in.u16());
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

	private @Nullable Death death(int killer, int victim) {
		People.Person by = killer == NOBODY ? null : people.player(killer);
		People.Person dead = people.player(victim);
		return dead == null ? null : new Death(by == null ? null : by.name, by == null ? 0 : by.colour, dead.name, dead.colour);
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

	public void prepare(CameraRenderState camera) {
		texts.prepare(camera);
	}

	/** Height in interface units that the chat has to leave free at the bottom. */
	public static int radarSpace(Minecraft client) {
		return Math.round((RADAR + MARGIN) * client.getWindow().getHeight() / GRID / client.getWindow().getGuiScale()) - 30;
	}

	public void draw(GuiGraphicsExtractor graphics, Status status) {
		if (status.combat.scoped()) {
			scope(graphics);
		}
		texts.draw(graphics);
		LocalPlayer player = client.player;
		float width = client.getWindow().getWidth();
		float unit = client.getWindow().getHeight() / GRID;
		float gui = client.getWindow().getGuiScale();
		if (!(client.gui.screen() instanceof ChatScreen)) {
			List<Radar.Dot> dots = new ArrayList<>();
			for (People.Person person : people.players()) {
				float[] dot = people.dot(person);
				if (dot != null) {
					dots.add(new Radar.Dot(dot[0], dot[1], person.colour));
				}
			}
			radar.draw(graphics, MARGIN * unit, (GRID - RADAR - MARGIN) * unit, RADAR * unit, traffic.ridden() == null ? WALK_RANGE : RIDE_RANGE,
					gui, player, dots, checkpoint != null ? checkpoint : race);
		}
		float right = width - 24 * unit;
		float y = 14 * unit;
		if (traffic.ridden() == null) {
			weapon(graphics, status.combat, right - 64 * unit, y, unit);
		}
		if (status.combat.aiming() && !status.combat.scoped() && !client.options.getCameraType().isFirstPerson()) {
			mirrored(graphics, picture("hud", "sitem16"), width * Combat.SIGHT_X, GRID * unit * Combat.SIGHT_Y, 14 * unit);
		}
		if (clock) {
			write(graphics, String.format("%02d:%02d", status.hour, status.minute), right, y, 0.95f * unit, 0xFFE1E1E1);
			y += 24 * unit;
		}
		if (status.armour > 0) {
			bar(graphics, right, y, unit, status.armour / 100, 0xFFE1E1E1, 0xFF6A6A6A);
			y += 11 * unit;
		}
		bar(graphics, right, y, unit, status.health / 100, 0xFFB4191D, 0xFF5A0C0E);
		// The money goes below the icon of the weapon.
		y = Math.max(y + 12 * unit, (14 + 48) * unit);
		write(graphics, (status.money < 0 ? "-$" : "$") + String.format("%08d", Math.abs((long) status.money)), right, y, 0.95f * unit,
				status.money < 0 ? 0xFFB4191D : 0xFF36682C);
		y += 24 * unit;
		if (wanted > 0) {
			graphics.text(client.font, "★".repeat(wanted), Math.round((right / gui) - client.font.width("★".repeat(wanted))), Math.round(y / gui), 0xFFBD9A27);
			y += 16 * unit;
		}
		drawDeaths(graphics, Math.round(right / gui), Math.round((y + 10 * unit) / gui));
		Traffic.Vehicle ridden = traffic.ridden();
		if (ridden != null) {
			write(graphics, ridden.speed() + " km/h", right, (GRID - 40) * unit, 0.8f * unit, 0xFFE1E1E1);
		}
	}

	private void drawDeaths(GuiGraphicsExtractor graphics, int right, int y) {
		Font font = client.font;
		for (Death death : deaths) {
			int x = right - font.width(death.victim);
			graphics.text(font, death.victim, x, y, 0xFF000000 | death.victimColour);
			String sign = death.killer == null ? "☠ " : " ☠ ";
			x -= font.width(sign);
			graphics.text(font, sign, x, y, -1);
			if (death.killer != null) {
				graphics.text(font, death.killer, x - font.width(death.killer), y, 0xFF000000 | death.killerColour);
			}
			y += 10;
		}
	}

	private @Nullable Picture picture(String txd, String name) {
		return pictures.computeIfAbsent(txd + "/" + name, key -> {
			Texture texture = sprites.find(txd, name);
			return texture == null ? null : new Picture(key, new Picture.Source(texture));
		});
	}

	/** The icon of the weapon left of the bars, with the clip and the rest of the ammunition below. */
	private void weapon(GuiGraphicsExtractor graphics, Combat combat, float right, float y, float unit) {
		int weapon = combat.arsenal.weapon();
		GtaMap.Model model = map.models.get(Costume.model(weapon));
		Picture icon = model == null ? picture("hud", "fist") : picture(model.txd(), model.name() + "icon");
		float size = 46 * unit;
		if (icon != null) {
			Quads quads = new Quads(icon);
			quads.add(right - size, y, right, y + size, 0, 0, 1, 1, -1);
			quads.draw(graphics);
		}
		float gui = client.getWindow().getGuiScale();
		int middle = Math.round((right - size / 2) / gui);
		if (Guns.counted(weapon)) {
			int clip = combat.arsenal.clip();
			int rest = combat.arsenal.total();
			graphics.centeredText(client.font, combat.arsenal.clips() ? rest - clip + "-" + clip : String.valueOf(rest), middle,
					Math.round((y + size - 6 * unit) / gui), 0xFFAFC7E1);
		}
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

	private static void bar(GuiGraphicsExtractor graphics, float right, float y, float unit, float part, int full, int empty) {
		float left = right - 62 * unit;
		float bottom = y + 8 * unit;
		Quads.fill(graphics, left - unit, y - unit, right + unit, bottom + unit, 0xFF000000);
		Quads.fill(graphics, left, y, right, bottom, empty);
		Quads.fill(graphics, left, y, left + (right - left) * Math.clamp(part, 0, 1), bottom, full);
	}

	/** Right-aligned text in the font of the money counter. */
	private void write(GuiGraphicsExtractor graphics, String text, float right, float y, float scale, int argb) {
		Lettering.Layout layout = letters.layout(List.of(List.of(new Lettering.Run(text, Lettering.BASE))), PRICEDOWN, scale * 0.55f, scale, true, 0,
				Float.MAX_VALUE);
		Lettering.Line line = layout.lines().getFirst();
		float x = right - line.width;
		Quads quads = Lettering.batch(layout);
		for (int dx = -1; dx <= 1; dx++) {
			for (int dy = -1; dy <= 1; dy++) {
				Lettering.paint(quads, layout, line, x + dx * scale, y + dy * scale, 0xFF000000, true);
			}
		}
		Lettering.paint(quads, layout, line, x, y, argb, true);
		quads.draw(graphics);
	}

	/** Forgets what belongs to the current game mode. */
	public void clear() {
		radar.clear();
		texts.clear();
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
