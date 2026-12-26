package run.samp.client.ui.hud;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;

import run.samp.client.Samp;

/** Wooden boards behind the texts that stand at a place of the world. The middle is of dark wood: the colours of servers are made for a dark background. */
public final class Board {
	private static final String KEY = "boards";
	private static final Identifier FRAME = Identifier.withDefaultNamespace("textures/block/oak_planks.png");
	private static final Identifier MIDDLE = Identifier.withDefaultNamespace("textures/block/dark_oak_planks.png");
	private static final int TILE = 16;
	private static final int EDGE = 2;
	/** From the text to the outer side of the frame. */
	private static final int AROUND = EDGE + 3;
	private static final int OUTLINE = 0xFF2B1B0C;

	private static boolean on = !Samp.setting(KEY, "on").equals("off");

	private Board() {
	}

	public static boolean on() {
		return on;
	}

	public static void on(boolean value) {
		on = value;
		Samp.store(KEY, value ? "on" : "off");
	}

	/** A board around a text of this size. */
	static void draw(GuiGraphicsExtractor graphics, int x, int y, int width, int height) {
		int left = x - AROUND;
		int top = y - AROUND;
		int right = x + width + AROUND;
		int bottom = y + height + AROUND;
		graphics.outline(left - 1, top - 1, right - left + 2, bottom - top + 2, OUTLINE);
		planks(graphics, FRAME, left, top, right, bottom);
		planks(graphics, MIDDLE, left + EDGE, top + EDGE, right - EDGE, bottom - EDGE);
	}

	private static void planks(GuiGraphicsExtractor graphics, Identifier wood, int left, int top, int right, int bottom) {
		for (int y = top; y < bottom; y += TILE) {
			int height = Math.min(TILE, bottom - y);
			for (int x = left; x < right; x += TILE) {
				int width = Math.min(TILE, right - x);
				graphics.blit(wood, x, y, x + width, y + height, 0, width / (float) TILE, 0, height / (float) TILE);
			}
		}
	}
}
