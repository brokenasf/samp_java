package run.samp.client.ui.tuning;

import com.mojang.blaze3d.platform.InputConstants;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import run.samp.client.ui.Look;
import run.samp.client.ui.textdraw.Textdraws;
import run.samp.client.world.tuning.Tuning;
import run.samp.gta.map.GtaMap;

/** Table of colours of the tuning shop on the 640x448 screen of the game. */
public final class ColourScreen extends Screen {
	private static final int SIDE = 8;
	private static final float CELL = 25.7f;
	/** The panel around the colours, in units of the interface. */
	private static final int EDGE = 7;
	private static final float HEAD = 20;
	private static final int OPAQUE = 0xFF000000;
	private static final int WHITE = 0xFFFFFFFF;

	private final Tuning tuning;
	private final Tuning.Page page;
	private final GtaMap map;
	private int selected;

	public ColourScreen(Tuning tuning, Tuning.Page page, GtaMap map) {
		super(Component.literal(page.menu().title()));
		this.tuning = tuning;
		this.page = page;
		this.map = map;
	}

	private void select(int cell) {
		if (cell != selected && cell >= 0 && cell < page.palette().length) {
			selected = cell;
			tuning.hover(cell);
		}
	}

	/** Colour under the pointer or -1. */
	private int cell(double mouseX, double mouseY) {
		int column = (int) Math.floor((mouseX * Textdraws.GRID_WIDTH / width - page.menu().x()) / CELL);
		int row = (int) Math.floor((mouseY * Textdraws.GRID_HEIGHT / height - page.menu().y() - HEAD) / CELL);
		return column >= 0 && column < SIDE && row >= 0 && row < SIDE ? row * SIDE + column : -1;
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		int step = event.isUp() ? -SIDE : event.isDown() ? SIDE : event.isLeft() ? -1 : event.isRight() ? 1 : 0;
		if (step != 0) {
			select(selected + step);
			return true;
		}
		if (event.key() == InputConstants.KEY_RETURN || event.key() == InputConstants.KEY_NUMPADENTER) {
			tuning.choose(selected);
			return true;
		}
		return super.keyPressed(event);
	}

	@Override
	public void mouseMoved(double mouseX, double mouseY) {
		select(cell(mouseX, mouseY));
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean twice) {
		int cell = cell(event.x(), event.y());
		if (event.isLeftMouse() && cell >= 0) {
			select(cell);
			tuning.choose(cell);
			return true;
		}
		return super.mouseClicked(event, twice);
	}

	@Override
	public void onClose() {
		tuning.back();
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics) {
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics) {
		int left = across(0);
		int title = Math.round(page.menu().y() * height / Textdraws.GRID_HEIGHT);
		Look.panel(graphics, left - EDGE, title - EDGE, across(SIDE) - left + 2 * EDGE, down(SIDE) - title + 2 * EDGE);
		graphics.text(font, page.menu().title(), left + 1, title, Look.TITLE, false);
		for (int i = 0; i < page.palette().length; i++) {
			int x = across(i % SIDE);
			int y = down(i / SIDE);
			int w = across(i % SIDE + 1) - x;
			int h = down(i / SIDE + 1) - y;
			Look.inset(graphics, x, y, w, h, OPAQUE | map.colour(page.palette()[i]));
			if (i == selected) {
				graphics.outline(x, y, w, h, WHITE);
				graphics.outline(x + 1, y + 1, w - 2, h - 2, OPAQUE);
			}
		}
	}

	/** Left edge of a column and upper edge of a row of colours in units of the interface. */
	private int across(int column) {
		return Math.round((page.menu().x() + column * CELL) * width / Textdraws.GRID_WIDTH);
	}

	private int down(int row) {
		return Math.round((page.menu().y() + HEAD + row * CELL) * height / Textdraws.GRID_HEIGHT);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
