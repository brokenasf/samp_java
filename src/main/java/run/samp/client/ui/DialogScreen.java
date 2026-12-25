package run.samp.client.ui;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import com.mojang.blaze3d.platform.InputConstants;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;

import org.jspecify.annotations.Nullable;

import run.samp.net.message.Messages.Dialog;

/** Server dialog: message, input, password and lists. */
public final class DialogScreen extends Screen {
	private static final int INPUT = 1;
	private static final int LIST = 2;
	private static final int PASSWORD = 3;
	private static final int HEADERS = 5;
	private static final int COLUMNS = 4;
	private static final int NOTHING = -1;
	private static final int LONGEST_TITLE = 64;
	private static final int LONGEST_ANSWER = 128;
	private static final int WHITE = 0xFFFFFF;
	private static final int TEXT = 0xA9C4E4;
	private static final int ROW = 11;
	private static final int MARGIN = 8;
	private static final int GAP = 12;
	private static final int BAR = 3;
	private static final int BUTTON = 100;
	private static final int NARROWEST = 2 * BUTTON + 24;

	private final Overlay overlay;
	private final Dialog dialog;
	/** Cells of the selectable rows; empty lines are not counted by the server either. */
	private final List<String[]> rows = new ArrayList<>();
	private String @Nullable [] header;
	private @Nullable EditBox input;
	private List<FormattedCharSequence> lines = List.of();
	private final int[] columns = new int[COLUMNS];
	private int selected;
	private int scroll;
	private int x;
	private int y;
	private int w;
	private int h;
	private int bottom;

	DialogScreen(Overlay overlay, Dialog dialog) {
		super(Text.parse(dialog.title().substring(0, Math.min(LONGEST_TITLE, dialog.title().length())), WHITE));
		this.overlay = overlay;
		this.dialog = dialog;
		if (list()) {
			String[] source = dialog.body().replace("\r", "").split("\n");
			for (int i = 0; i < source.length; i++) {
				if (i == 0 && dialog.style() == HEADERS) {
					header = cells(source[i]);
				} else if (!source[i].isEmpty()) {
					rows.add(dialog.style() == LIST ? new String[] {source[i]} : cells(source[i]));
				}
			}
		}
	}

	/** Several tabs in a row separate cells like one. */
	private static String[] cells(String row) {
		int from = 0;
		while (from < row.length() && row.charAt(from) == '\t') {
			from++;
		}
		String[] cells = row.substring(from).split("\t+");
		return cells.length > COLUMNS ? Arrays.copyOf(cells, COLUMNS) : cells;
	}

	private boolean list() {
		return dialog.style() == LIST || dialog.style() > PASSWORD;
	}

	private boolean typed() {
		return dialog.style() == INPUT || dialog.style() == PASSWORD;
	}

	private int top() {
		return y + (header == null ? 0 : ROW);
	}

	@Override
	protected void init() {
		int widest = width - 20;
		w = Math.max(NARROWEST, font.width(title) + 2 * MARGIN);
		if (list()) {
			measure();
			w = Math.clamp(Arrays.stream(columns).sum() + 2 * MARGIN, Math.min(w, widest), widest);
			h = rows.size() * ROW;
		} else {
			lines = font.split(Text.parse(dialog.body().replace("\r", "").replace("\t", "    "), TEXT), widest - 2 * MARGIN);
			for (FormattedCharSequence line : lines) {
				w = Math.max(w, font.width(line) + 2 * MARGIN);
			}
			w = Math.min(w, widest);
			h = lines.size() * ROW;
		}
		int controls = (header == null ? 0 : ROW) + (typed() ? 26 : 0);
		h = Math.clamp(h, ROW, Math.max(ROW, (height - 64 - controls) / ROW * ROW));
		y = (height - h - controls - 44) / 2 + 16;
		x = (width - w) / 2;
		bottom = top() + h + 6;
		if (typed()) {
			String old = input == null ? "" : input.getValue();
			input = new EditBox(font, x + MARGIN, bottom, w - 2 * MARGIN, 18, title);
			input.setMaxLength(LONGEST_ANSWER);
			input.setValue(old);
			if (dialog.style() == PASSWORD) {
				input.addFormatter((text, at) -> FormattedCharSequence.forward("*".repeat(text.length()), Style.EMPTY));
			}
			addRenderableWidget(input);
			bottom += 26;
		}
		boolean two = !dialog.second().isEmpty();
		button(dialog.first(), two ? -BUTTON - 4 : -BUTTON / 2, true);
		if (two) {
			button(dialog.second(), 4, false);
		}
		select(selected);
	}

	@Override
	protected void setInitialFocus() {
		if (input != null) {
			setInitialFocus(input);
		}
	}

	private void button(String text, int left, boolean accepted) {
		addRenderableWidget(Button.builder(Text.parse(text, WHITE), b -> answer(accepted)).bounds(width / 2 + left, bottom, BUTTON, 20).build());
	}

	private void measure() {
		Arrays.fill(columns, 0);
		if (header != null) {
			measure(header);
		}
		rows.forEach(this::measure);
	}

	private void measure(String[] cells) {
		for (int i = 0; i < cells.length; i++) {
			columns[i] = Math.max(columns[i], font.width(cell(cells[i], WHITE)) + GAP);
		}
	}

	private static Component cell(String text, int colour) {
		return Text.parse(text.replace("\t", "    "), colour);
	}

	private void answer(boolean accepted) {
		String text = "";
		int item = NOTHING;
		if (input != null) {
			text = input.getValue();
		} else if (selected < rows.size()) {
			item = selected;
			text = rows.get(item)[0];
			text = Text.plain(text.substring(0, Math.min(LONGEST_ANSWER, text.length())));
		}
		overlay.answer(dialog, accepted, item, text);
	}

	@Override
	public void onClose() {
		answer(false);
	}

	// ---------- scrolling ----------

	private int visible() {
		return h / ROW;
	}

	private int count() {
		return list() ? rows.size() : lines.size();
	}

	private void scroll(int first) {
		scroll = Math.clamp(first, 0, Math.max(0, count() - visible()));
	}

	private void select(int index) {
		if (list()) {
			selected = Math.clamp(index, 0, Math.max(0, count() - 1));
			scroll(Math.clamp(scroll, Math.max(0, selected - visible() + 1), selected));
		} else {
			scroll(scroll);
		}
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (event.key() == InputConstants.KEY_RETURN || event.key() == InputConstants.KEY_NUMPADENTER) {
			answer(true);
			return true;
		}
		int step = event.isUp() ? -1 : event.isDown() ? 1 : event.key() == InputConstants.KEY_PAGEUP ? -visible()
				: event.key() == InputConstants.KEY_PAGEDOWN ? visible() : 0;
		if (step != 0) {
			if (list()) {
				select(selected + step);
			} else {
				scroll(scroll + step);
			}
			return true;
		}
		return super.keyPressed(event);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean twice) {
		int row = (int) Math.floor((event.y() - top()) / ROW);
		if (list() && event.x() >= x && event.x() < x + w && row >= 0 && row < visible() && row + scroll < count()) {
			boolean same = row + scroll == selected;
			select(row + scroll);
			if (twice && same) {
				answer(true);
			}
			return true;
		}
		return super.mouseClicked(event, twice);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
		scroll(scroll - (int) Math.signum(vertical) * 3);
		return true;
	}

	// ---------- drawing ----------

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics) {
		graphics.fill(x, y - 18, x + w, y - 4, 0xFF000000);
		graphics.fill(x, y - 4, x + w, bottom + 26, 0xD0101418);
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics) {
		super.extractRenderState(graphics);
		graphics.text(font, title, x + 6, y - 15, -1);
		if (header != null) {
			row(graphics, header, y, TEXT);
		}
		graphics.enableScissor(x, top(), x + w, top() + h);
		for (int i = 0; i < visible() && i + scroll < count(); i++) {
			int at = top() + i * ROW;
			if (!list()) {
				graphics.text(font, lines.get(i + scroll), x + MARGIN, at + 1, -1);
				continue;
			}
			if (i + scroll == selected) {
				graphics.fill(x + 4, at, x + w - 4, at + ROW, 0xFF7A1F1F);
			}
			row(graphics, rows.get(i + scroll), at, WHITE);
		}
		graphics.disableScissor();
		if (count() > visible()) {
			int size = Math.max(6, h * visible() / count());
			int at = top() + (h - size) * scroll / (count() - visible());
			graphics.fill(x + w - BAR, at, x + w, at + size, 0xFF808890);
		}
	}

	private void row(GuiGraphicsExtractor graphics, String[] cells, int at, int colour) {
		int left = x + MARGIN;
		for (int i = 0; i < cells.length; i++) {
			graphics.text(font, cell(cells[i], colour), left, at + 1, -1);
			left += columns[i];
		}
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
