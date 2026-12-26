package run.samp.client.ui;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.components.PlayerFaceExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.PlayerSkin;

/** Pieces of the Minecraft interface, from its own textures, so that resource packs change them too. Sizes are in interface units. */
public final class Look {
	public static final int SLOT = 18;
	/** Width of a scroll bar and side of a face. */
	public static final int BAR = 6;
	public static final int FACE = 8;
	public static final int BOSS_WIDTH = 182;
	public static final int BOSS_HEIGHT = 5;
	/** Colour of the titles of containers. */
	public static final int TITLE = 0xFF404040;
	/** The background behind texts that the server has coloured. */
	private static final int DARK = 0xFF1E1E1E;
	private static final int SHADE = 0xFF373737;
	private static final int LIGHT = 0xFFFFFFFF;
	private static final int HOVERED = 0x30FFFFFF;
	private static final int PICKED = 0xFF4A4A4A;
	private static final float TAG = 0.25f;

	/** The window of a chest: 176 by 222 texels of a sheet of 256. */
	private static final Identifier CHEST = Identifier.withDefaultNamespace("textures/gui/container/generic_54.png");
	private static final float SHEET = 256;
	private static final int CHEST_WIDTH = 176;
	private static final int CHEST_HEIGHT = 222;
	private static final int EDGE = 4;

	private static final Identifier PAPER = Identifier.withDefaultNamespace("textures/map/map_background.png");
	private static final int PAPER_SIZE = 64;
	private static final int PAPER_EDGE = 8;

	private static final Identifier SLOT_SPRITE = Identifier.withDefaultNamespace("container/slot");
	private static final Identifier SCROLLER = Identifier.withDefaultNamespace("widget/scroller");
	private static final Identifier SCROLLER_BACK = Identifier.withDefaultNamespace("widget/scroller_background");

	private Look() {
	}

	public static void sprite(GuiGraphicsExtractor graphics, Identifier sprite, int x, int y, int w, int h) {
		graphics.blitSprite(GuiPipeline.TEXTURED, sprite, x, y, w, h);
	}

	/** The grey window of a container. */
	public static void panel(GuiGraphicsExtractor graphics, int x, int y, int w, int h) {
		int[] across = {x, x + EDGE, x + w - EDGE, x + w};
		int[] down = {y, y + EDGE, y + h - EDGE, y + h};
		// The middle of the window has slots, so one texel beside its frame is stretched there.
		int[][] us = {{0, EDGE}, {EDGE, EDGE + 1}, {CHEST_WIDTH - EDGE, CHEST_WIDTH}};
		int[][] vs = {{0, EDGE}, {EDGE, EDGE + 1}, {CHEST_HEIGHT - EDGE, CHEST_HEIGHT}};
		for (int row = 0; row < 3; row++) {
			for (int column = 0; column < 3; column++) {
				graphics.blit(CHEST, across[column], down[row], across[column + 1], down[row + 1], us[column][0] / SHEET, us[column][1] / SHEET,
						vs[row][0] / SHEET, vs[row][1] / SHEET);
			}
		}
	}

	/** A dark area sunk into a panel. */
	public static void inset(GuiGraphicsExtractor graphics, int x, int y, int w, int h) {
		inset(graphics, x, y, w, h, DARK);
	}

	/** An area of any colour with the edges of a slot. */
	public static void inset(GuiGraphicsExtractor graphics, int x, int y, int w, int h, int argb) {
		graphics.fill(x, y, x + w - 1, y + h - 1, SHADE);
		graphics.fill(x + 1, y + 1, x + w, y + h, LIGHT);
		graphics.fill(x + 1, y + 1, x + w - 1, y + h - 1, argb);
	}

	public static void slot(GuiGraphicsExtractor graphics, int x, int y) {
		sprite(graphics, SLOT_SPRITE, x, y, SLOT, SLOT);
	}

	/** The background of a row of a list. */
	public static void row(GuiGraphicsExtractor graphics, int x, int y, int w, int h, boolean picked, boolean hovered) {
		if (picked) {
			graphics.fill(x, y, x + w, y + h, PICKED);
			graphics.outline(x, y, w, h, LIGHT);
		} else if (hovered) {
			graphics.fill(x, y, x + w, y + h, HOVERED);
		}
	}

	/** Shows which of the rows are seen; nothing when all of them are. */
	public static void scroller(GuiGraphicsExtractor graphics, int x, int y, int h, int first, int shown, int count) {
		if (count > shown) {
			int size = Math.clamp(h * shown / count, Math.min(h, 8), h);
			sprite(graphics, SCROLLER_BACK, x, y, BAR, h);
			sprite(graphics, SCROLLER, x, y + (h - size) * first / (count - shown), BAR, size);
		}
	}

	/** The title of a panel; one with colours of the server gets a dark strip, on the grey it could not be read. */
	public static void title(GuiGraphicsExtractor graphics, Font font, Component title, boolean coloured, int x, int y) {
		if (coloured) {
			inset(graphics, x - 3, y - 3, font.width(title) + 6, font.lineHeight + 5);
			graphics.text(font, title, x, y, -1);
		} else {
			graphics.text(font, title.getString(), x, y, TITLE, false);
		}
	}

	/** One line in the style of the names over the heads. */
	public static void tag(GuiGraphicsExtractor graphics, Font font, Component text, int middle, int y) {
		int width = font.width(text);
		if (width > 0) {
			int x = middle - width / 2;
			graphics.fill(x - 1, y - 1, x + width, y + font.lineHeight - 1, Minecraft.getInstance().options.getBackgroundColor(TAG));
			graphics.text(font, text, x, y, -1, false);
		}
	}

	/** The bar of a boss cut to a width; part goes from 0 to 1. */
	public static void boss(GuiGraphicsExtractor graphics, String colour, int x, int y, int width, float part) {
		boss(graphics, colour + "_background", x, y, width);
		boss(graphics, colour + "_progress", x, y, Math.round(width * Math.clamp(part, 0, 1)));
	}

	private static void boss(GuiGraphicsExtractor graphics, String sprite, int x, int y, int width) {
		if (width > 0) {
			graphics.blitSprite(GuiPipeline.TEXTURED, Identifier.withDefaultNamespace("boss_bar/" + sprite), BOSS_WIDTH, BOSS_HEIGHT, 0, 0, x, y, width,
					BOSS_HEIGHT);
		}
	}

	public static void face(GuiGraphicsExtractor graphics, PlayerSkin skin, int x, int y) {
		PlayerFaceExtractor.extractRenderState(graphics, skin, x, y, FACE);
	}

	/** The paper of a map with its torn edges; scale is the size of a texel. */
	public static void paper(GuiGraphicsExtractor graphics, int x, int y, int w, int h, int scale) {
		for (int[] row : pieces(h, scale)) {
			for (int[] column : pieces(w, scale)) {
				graphics.blit(PAPER, x + column[0], y + row[0], x + column[1], y + row[1], column[2] / (float) PAPER_SIZE,
						(column[2] + (column[1] - column[0]) / (float) scale) / PAPER_SIZE, row[2] / (float) PAPER_SIZE,
						(row[2] + (row[1] - row[0]) / (float) scale) / PAPER_SIZE);
			}
		}
	}

	/** Both edges of the paper and its repeated middle: from, to and the first texel. */
	private static List<int[]> pieces(int size, int scale) {
		int edge = PAPER_EDGE * scale;
		int middle = (PAPER_SIZE - 2 * PAPER_EDGE) * scale;
		List<int[]> pieces = new ArrayList<>();
		pieces.add(new int[] {0, edge, 0});
		for (int at = edge; at < size - edge; at += middle) {
			pieces.add(new int[] {at, Math.min(at + middle, size - edge), PAPER_EDGE});
		}
		pieces.add(new int[] {size - edge, size, PAPER_SIZE - PAPER_EDGE});
		return pieces;
	}
}
