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
	private static final int ROW = 12;
	private static final int MARGIN = 8;
	private static final int GAP = 12;
	/** The panel around the dark area with the text, over which the title stands. */
	private static final int EDGE = 7;
	private static final int HEAD = 20;
	private static final int FOOT = 34;
	/** What the panel leaves free above and below. */
	private static final int FREE = 10;
	private static final int RULE = 0xFF5A5A5A;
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
	/** The bar of the list is being dragged. */
	private boolean dragged;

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
		int widest = width - 20 - 2 * EDGE;
		w = Math.clamp(font.width(title) + 2 * MARGIN, NARROWEST, Math.max(NARROWEST, widest));
		int controls = (header == null ? 0 : ROW) + (typed() ? 26 : 0);
		int most = Math.max(ROW, (height - HEAD - FOOT - FREE - controls) / ROW * ROW);
		if (list()) {
			measure();
			h = rows.size() * ROW;
			w = Math.clamp(Arrays.stream(columns).sum() + 2 * MARGIN + (h > most ? Look.BAR : 0), Math.min(w, widest), widest);
		} else {
			lines = font.split(Text.parse(dialog.body().replace("\r", "").replace("\t", "    "), TEXT), widest - 2 * MARGIN - Look.BAR);
			for (FormattedCharSequence line : lines) {
				w = Math.max(w, font.width(line) + 2 * MARGIN + Look.BAR);
			}
			w = Math.min(w, widest);
			h = lines.size() * ROW;
		}
		h = Math.clamp(h, ROW, most);
		y = (height - h - controls - HEAD - FOOT) / 2 + HEAD;
		x = (width - w) / 2;
		bottom = top() + h + EDGE;
		if (typed()) {
			String old = input == null ? "" : input.getValue();
			input = new EditBox(font, x, bottom, w, 20, title);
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

	private boolean inside(double mouseX, double mouseY) {
		return mouseX >= x && mouseX < x + w - bar() && mouseY >= top() && mouseY < top() + h;
	}

	/** Width of the scroll bar, zero when everything is seen. */
	private int bar() {
		return count() > visible() ? Look.BAR : 0;
	}

	private void drag(double mouseY) {
		scroll((int) Math.round((mouseY - top()) / h * count() - visible() / 2.0));
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
		if (dragged) {
			drag(event.y());
			return true;
		}
		return super.mouseDragged(event, dx, dy);
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		dragged = false;
		return super.mouseReleased(event);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean twice) {
		dragged = event.isLeftMouse() && event.x() >= x + w - bar() && event.x() < x + w && event.y() >= top() && event.y() < top() + h;
		if (dragged) {
			drag(event.y());
			return true;
		}
		int row = (int) Math.floor((event.y() - top()) / ROW);
		if (list() && inside(event.x(), event.y()) && row + scroll < count()) {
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
		Look.panel(graphics, x - EDGE, y - HEAD, w + 2 * EDGE, bottom - y + HEAD + FOOT - EDGE);
		Look.inset(graphics, x - 1, y - 1, w + 2, top() + h - y + 2);
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics) {
		super.extractRenderState(graphics);
		boolean coloured = title.getSiblings().stream().anyMatch(part -> part.getStyle().getColor().getValue() != WHITE);
		Look.title(graphics, font, title, coloured, x + 3, y - 13);
		if (header != null) {
			row(graphics, header, y, TEXT);
			graphics.horizontalLine(x, x + w - 1, top() - 1, RULE);
		}
		graphics.enableScissor(x, top(), x + w, top() + h);
		for (int i = 0; i < visible() && i + scroll < count(); i++) {
			int at = top() + i * ROW;
			if (!list()) {
				graphics.text(font, lines.get(i + scroll), x + MARGIN, at + 2, -1);
				continue;
			}
			boolean hovered = inside(graphics.mouseX(), graphics.mouseY()) && (graphics.mouseY() - top()) / ROW == i;
			Look.row(graphics, x, at, w - bar(), ROW, i + scroll == selected, hovered);
			row(graphics, rows.get(i + scroll), at, WHITE);
		}
		graphics.disableScissor();
		Look.scroller(graphics, x + w - Look.BAR, top(), h, scroll, visible(), count());
	}

	private void row(GuiGraphicsExtractor graphics, String[] cells, int at, int colour) {
		int left = x + MARGIN;
		for (int i = 0; i < cells.length; i++) {
			graphics.text(font, cell(cells[i], colour), left, at + 2, -1);
			left += columns[i];
		}
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
