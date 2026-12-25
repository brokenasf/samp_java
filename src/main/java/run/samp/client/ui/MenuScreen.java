package run.samp.client.ui;

import java.util.function.IntConsumer;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.Window;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import run.samp.client.ui.textdraw.Quads;
import run.samp.client.ui.textdraw.Textdraws;
import run.samp.net.message.HudMessages.Column;
import run.samp.net.message.HudMessages.Menu;

/** Menu of the server or of a tuning shop on the 640x448 screen of the game. */
public final class MenuScreen extends Screen {
	private static final int PITCH = 20;
	private static final int PADDING = 6;
	/** Rows of the title and the column headers. */
	private static final int HEAD = 2;
	private static final int WHITE = 0xFFFFFFFF;
	private static final int HEADER = 0xFFE1E1E1;
	private static final int DISABLED = 0xFF8C8C8C;

	private final IntConsumer choose;
	private final Runnable leave;
	private final Menu menu;
	private int selected = -1;

	MenuScreen(Menu menu, IntConsumer choose, Runnable leave) {
		super(Component.literal(menu.title()));
		this.choose = choose;
		this.leave = leave;
		this.menu = menu;
		step(1);
	}

	private void step(int direction) {
		int count = menu.columns().getFirst().cells().size();
		for (int i = 1; i <= count; i++) {
			int row = Math.floorMod(selected + i * direction, count);
			if (menu.selectable(row)) {
				selected = row;
				return;
			}
		}
	}

	private float right() {
		float right = menu.x();
		for (Column column : menu.columns()) {
			right += column.width();
		}
		return right;
	}

	/** Selectable row under the pointer or -1. */
	private int row(double mouseX, double mouseY) {
		double x = mouseX * Textdraws.GRID_WIDTH / width;
		int row = (int) Math.floor((mouseY * Textdraws.GRID_HEIGHT / height - menu.y()) / PITCH) - HEAD;
		return x >= menu.x() && x < right() && menu.selectable(row) ? row : -1;
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (event.isUp() || event.isDown()) {
			step(event.isUp() ? -1 : 1);
			return true;
		}
		if (event.key() == InputConstants.KEY_RETURN || event.key() == InputConstants.KEY_NUMPADENTER) {
			if (selected >= 0) {
				choose.accept(selected);
			}
			return true;
		}
		return super.keyPressed(event);
	}

	@Override
	public void mouseMoved(double mouseX, double mouseY) {
		int row = row(mouseX, mouseY);
		selected = row >= 0 ? row : selected;
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean twice) {
		int row = row(event.x(), event.y());
		if (event.isLeftMouse() && row >= 0) {
			choose.accept(row);
			return true;
		}
		return super.mouseClicked(event, twice);
	}

	@Override
	public void onClose() {
		leave.run();
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics) {
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics) {
		int rows = 0;
		for (Column column : menu.columns()) {
			rows = Math.max(rows, column.cells().size());
		}
		fill(graphics, 0, rows + HEAD, 0xC8000000);
		if (selected >= 0) {
			fill(graphics, selected + HEAD, 1, 0xA06478AA);
		}
		text(graphics, menu.title(), menu.x(), 0, WHITE);
		float left = menu.x();
		for (Column column : menu.columns()) {
			text(graphics, column.header(), left, 1, HEADER);
			for (int row = 0; row < column.cells().size(); row++) {
				text(graphics, column.cells().get(row), left, row + HEAD, menu.selectable(row) ? WHITE : DISABLED);
			}
			left += column.width();
		}
	}

	private void fill(GuiGraphicsExtractor graphics, int row, int rows, int colour) {
		Window window = minecraft.getWindow();
		float sx = window.getWidth() / Textdraws.GRID_WIDTH;
		float sy = window.getHeight() / Textdraws.GRID_HEIGHT;
		float top = menu.y() + row * PITCH;
		Quads.fill(graphics, menu.x() * sx, top * sy, right() * sx, (top + rows * PITCH) * sy, colour);
	}

	private void text(GuiGraphicsExtractor graphics, String text, float left, int row, int colour) {
		float x = (left + PADDING) * width / Textdraws.GRID_WIDTH;
		float y = (menu.y() + (row + 0.5f) * PITCH) * height / Textdraws.GRID_HEIGHT - font.lineHeight / 2f;
		graphics.text(font, text, Math.round(x), Math.round(y), colour);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
