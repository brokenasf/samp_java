package run.samp.client.ui.tuning;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.Window;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import run.samp.client.ui.textdraw.Quads;
import run.samp.client.ui.textdraw.Textdraws;
import run.samp.client.world.tuning.Tuning;
import run.samp.gta.map.GtaMap;

/** Table of colours of the tuning shop on the 640x448 screen of the game. */
public final class ColourScreen extends Screen {
	private static final int SIDE = 8;
	private static final float CELL = 25.7f;
	private static final float GAP = 2;
	private static final float HEAD = 20;
	private static final int OPAQUE = 0xFF000000;
	private static final int BACK = 0xC8000000;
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
		fill(graphics, 0, -HEAD, SIDE * CELL, SIDE * CELL, BACK);
		for (int i = 0; i < page.palette().length; i++) {
			float x = i % SIDE * CELL;
			float y = i / SIDE * CELL;
			if (i == selected) {
				fill(graphics, x, y, x + CELL, y + CELL, WHITE);
			}
			fill(graphics, x + GAP, y + GAP, x + CELL - GAP, y + CELL - GAP, OPAQUE | map.colour(page.palette()[i]));
		}
		graphics.text(font, page.menu().title(), Math.round((page.menu().x() + 3 * GAP) * width / Textdraws.GRID_WIDTH),
				Math.round((page.menu().y() + HEAD / 2) * height / Textdraws.GRID_HEIGHT - font.lineHeight / 2f), WHITE);
	}

	/** Corners are counted from the first colour. */
	private void fill(GuiGraphicsExtractor graphics, float left, float top, float right, float bottom, int colour) {
		Window window = minecraft.getWindow();
		float sx = window.getWidth() / Textdraws.GRID_WIDTH;
		float sy = window.getHeight() / Textdraws.GRID_HEIGHT;
		float x = page.menu().x();
		float y = page.menu().y() + HEAD;
		Quads.fill(graphics, (x + left) * sx, (y + top) * sy, (x + right) * sx, (y + bottom) * sy, colour);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
