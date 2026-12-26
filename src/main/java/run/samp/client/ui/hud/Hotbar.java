package run.samp.client.ui.hud;

import java.util.List;
import java.util.function.IntFunction;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;

import org.jspecify.annotations.Nullable;

import run.samp.client.ui.Look;
import run.samp.client.ui.textdraw.Picture;
import run.samp.client.ui.textdraw.Quads;
import run.samp.client.ui.textdraw.Textdraws;
import run.samp.client.world.combat.Arsenal;
import run.samp.client.world.combat.Guns;

/** Hearts, armour, breath and the slots with weapons, in the places and with the pictures of Minecraft. */
final class Hotbar {
	private static final int WIDTH = 182;
	private static final int HEIGHT = 22;
	private static final int PITCH = 20;
	private static final int ICON = 16;
	/** The icons of the game are white, as the numbers over them. */
	private static final int DIM = 0xFFB0B0B0;
	private static final int ICONS = 10;
	private static final int STEP = 8;
	private static final int SIZE = 9;
	private static final int ROW = 10;
	/** Points of health or armour in half an icon. */
	private static final float HALF = 5;
	/** Halves in a row; more than two rows are told by the number only. */
	private static final int FULL = 2 * ICONS;
	/** Halves of the health at which the hearts tremble. */
	private static final int LOW = 4;
	/** Milliseconds of the flash after a wound, which is twice as long as after a cure, of its half period, and of the slots after a change of the weapon. */
	private static final long FLASH = 1000;
	private static final long BLINK = 150;
	private static final long SHOWN = 2000;
	private static final int TREMBLE = 50;
	/** Part of a bubble that is left when it bursts. */
	private static final float BURST = 0.15f;

	private static final Identifier BAR = hud("hotbar");
	private static final Identifier SELECTION = hud("hotbar_selection");
	private static final Identifier CONTAINER = hud("heart/container");
	private static final Identifier CONTAINER_BLINKING = hud("heart/container_blinking");
	private static final Identifier HEART = hud("heart/full");
	private static final Identifier HALF_HEART = hud("heart/half");
	private static final Identifier LOST = hud("heart/full_blinking");
	private static final Identifier HALF_LOST = hud("heart/half_blinking");
	private static final Identifier EXTRA = hud("heart/absorbing_full");
	private static final Identifier HALF_EXTRA = hud("heart/absorbing_half");
	private static final Identifier ARMOUR = hud("armor_full");
	private static final Identifier HALF_ARMOUR = hud("armor_half");
	private static final Identifier NO_ARMOUR = hud("armor_empty");
	private static final Identifier AIR = hud("air");
	private static final Identifier BURSTING = hud("air_bursting");
	private static final Identifier NO_AIR = hud("air_empty");

	private final Font font = Minecraft.getInstance().font;
	private final Textdraws textdraws;
	/** Icons of the weapons by number. */
	private final IntFunction<@Nullable Picture> icons;
	private final RandomSource random = RandomSource.create();
	private int weapon = -1;
	private long changed;
	private int halves = FULL;
	private int before = FULL;
	/** When the flash ends. */
	private long flash;

	Hotbar(Textdraws textdraws, IntFunction<@Nullable Picture> icons) {
		this.textdraws = textdraws;
		this.icons = icons;
	}

	private static Identifier hud(String name) {
		return Identifier.withDefaultNamespace("hud/" + name);
	}

	void draw(GuiGraphicsExtractor graphics, Hud.Status status) {
		long now = System.nanoTime() / 1_000_000;
		int left = graphics.guiWidth() / 2 - WIDTH / 2;
		int right = left + WIDTH;
		int base = graphics.guiHeight() - 39;
		Arsenal arsenal = status.combat().arsenal;
		if (arsenal.weapon() != weapon) {
			weapon = arsenal.weapon();
			changed = now;
		}
		if (now - changed < SHOWN || !covered(left, graphics.guiHeight() - HEIGHT)) {
			slots(graphics, arsenal, left, graphics.guiHeight() - HEIGHT);
		}
		int rows = hearts(graphics, status.health(), left, base, now);
		if (status.armour() > 0) {
			armour(graphics, status.armour(), left, base - rows * ROW);
		}
		if (Guns.counted(weapon)) {
			String rounds = arsenal.clips() ? arsenal.clip() + "/" + (arsenal.total() - arsenal.clip()) : String.valueOf(arsenal.total());
			graphics.text(font, rounds, right - font.width(rounds), base + 1, -1);
		}
		if (status.breath() < 1) {
			breath(graphics, status.breath() * ICONS, right, base - ROW);
		}
	}

	/** A textdraw of the server lies in the place of the slots. */
	private boolean covered(int left, int top) {
		float gui = Minecraft.getInstance().getWindow().getGuiScale();
		return textdraws.covers(left * gui, top * gui, (left + WIDTH) * gui, (top + HEIGHT) * gui);
	}

	private void slots(GuiGraphicsExtractor graphics, Arsenal arsenal, int left, int top) {
		Look.sprite(graphics, BAR, left, top, WIDTH, HEIGHT);
		int picked = arsenal.picked();
		if (picked >= 0) {
			Look.sprite(graphics, SELECTION, left - 1 + picked * PITCH, top - 1, 24, 23);
		}
		List<Arsenal.Held> row = arsenal.row();
		for (int i = 0; i < row.size(); i++) {
			Arsenal.Held held = row.get(i);
			int x = left + 3 + i * PITCH;
			icon(graphics, icons.apply(held.weapon()), x, top + 3, DIM);
			if (Guns.counted(held.weapon())) {
				String count = held.rounds() < 1000 ? String.valueOf(held.rounds()) : held.rounds() / 1000 + "k";
				graphics.text(font, count, x + ICON + 1 - font.width(count), top + 3 + 9, -1);
			}
		}
	}

	/** An icon of a weapon with the size of an item. */
	static void icon(GuiGraphicsExtractor graphics, @Nullable Picture picture, int x, int y, int tint) {
		if (picture != null) {
			float gui = Minecraft.getInstance().getWindow().getGuiScale();
			Quads quads = new Quads(picture);
			quads.add(x * gui, y * gui, (x + ICON) * gui, (y + ICON) * gui, 0, 0, 1, 1, tint);
			quads.draw(graphics);
		}
	}

	/** Ten hearts, and golden ones over them for what a server gives above a hundred. Returns the rows. */
	private int hearts(GuiGraphicsExtractor graphics, float health, int left, int base, long now) {
		int all = halves(health);
		if (all != halves) {
			before = halves;
			flash = now + (all < halves ? FLASH : FLASH / 2);
			halves = all;
		}
		boolean blink = now < flash && (flash - now) / BLINK % 2 == 0;
		random.setSeed(now / TREMBLE);
		for (int i = 0; i < ICONS; i++) {
			int x = left + i * STEP;
			int y = base + (all <= LOW ? random.nextInt(2) : 0);
			Look.sprite(graphics, blink ? CONTAINER_BLINKING : CONTAINER, x, y, SIZE, SIZE);
			if (blink) {
				icon(graphics, before - 2 * i, LOST, HALF_LOST, x, y);
			}
			icon(graphics, all - 2 * i, HEART, HALF_HEART, x, y);
		}
		if (all <= FULL) {
			return 1;
		}
		number(graphics, health, left, base);
		for (int i = 0; i < ICONS && all - FULL > 2 * i; i++) {
			Look.sprite(graphics, CONTAINER, left + i * STEP, base - ROW, SIZE, SIZE);
			icon(graphics, all - FULL - 2 * i, EXTRA, HALF_EXTRA, left + i * STEP, base - ROW);
		}
		return 2;
	}

	private void armour(GuiGraphicsExtractor graphics, float armour, int left, int y) {
		int all = halves(armour);
		for (int i = 0; i < ICONS; i++) {
			int x = left + i * STEP;
			if (all <= 2 * i) {
				Look.sprite(graphics, NO_ARMOUR, x, y, SIZE, SIZE);
			}
			icon(graphics, all - 2 * i, ARMOUR, HALF_ARMOUR, x, y);
		}
		if (all > FULL) {
			number(graphics, armour, left, y);
		}
	}

	private static int halves(float points) {
		return (int) Math.ceil(points / HALF);
	}

	/** One icon when so many halves are left for it. */
	private static void icon(GuiGraphicsExtractor graphics, int left, Identifier full, Identifier half, int x, int y) {
		if (left > 0) {
			Look.sprite(graphics, left > 1 ? full : half, x, y, SIZE, SIZE);
		}
	}

	/** What the icons cannot show stands beside them. */
	private void number(GuiGraphicsExtractor graphics, float value, int left, int y) {
		graphics.text(font, String.valueOf(Math.round(value)), left + ICONS * STEP + 3, y + 1, -1);
	}

	private static void breath(GuiGraphicsExtractor graphics, float bubbles, int right, int y) {
		int full = (int) Math.ceil(bubbles - BURST);
		for (int i = 1; i <= ICONS; i++) {
			Look.sprite(graphics, i <= full ? AIR : i < bubbles + 1 ? BURSTING : NO_AIR, right - (i - 1) * STEP - SIZE, y, SIZE, SIZE);
		}
	}
}
