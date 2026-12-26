package run.samp.client.ui;

import java.util.function.IntConsumer;

import com.mojang.blaze3d.platform.InputConstants;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import run.samp.client.ui.textdraw.Textdraws;
import run.samp.net.message.HudMessages.Column;
import run.samp.net.message.HudMessages.Menu;

/** Menu of the server or of a tuning shop on the 640x448 screen of the game. */
public final class MenuScreen extends Screen {
	private static final int PITCH = 20;
	private static final int PADDING = 6;
	/** The panel around the rows in units of the interface. */
	private static final int EDGE = 6;
	/** Rows of the title and the column headers. */
	private static final int HEAD = 2;
	private static final int WHITE = 0xFFFFFFFF;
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
		int x = across(menu.x());
		int w = across(right()) - x;
		Look.panel(graphics, x - EDGE, down(0) - EDGE, w + 2 * EDGE, down(rows + HEAD) - down(0) + 2 * EDGE);
		Look.inset(graphics, x - 1, down(HEAD) - 1, w + 2, down(rows + HEAD) - down(HEAD) + 2);
		if (selected >= 0) {
			Look.row(graphics, x, down(selected + HEAD), w, down(selected + HEAD + 1) - down(selected + HEAD), true, false);
		}
		text(graphics, menu.title(), menu.x(), 0, Look.TITLE);
		float left = menu.x();
		for (Column column : menu.columns()) {
			text(graphics, column.header(), left, 1, Look.TITLE);
			for (int row = 0; row < column.cells().size(); row++) {
				text(graphics, column.cells().get(row), left, row + HEAD, menu.selectable(row) ? WHITE : DISABLED);
			}
			left += column.width();
		}
	}

	/** Places of the 640x448 screen in units of the interface. */
	private int across(float x) {
		return Math.round(x * width / Textdraws.GRID_WIDTH);
	}

	/** Upper edge of a row, those of the title and the headers included. */
	private int down(int row) {
		return Math.round((menu.y() + row * PITCH) * height / Textdraws.GRID_HEIGHT);
	}

	private void text(GuiGraphicsExtractor graphics, String text, float left, int row, int colour) {
		graphics.text(font, text, across(left + PADDING), (down(row) + down(row + 1) - font.lineHeight) / 2 + 1, colour, colour != Look.TITLE);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
