package run.samp.net.message;

import java.util.ArrayList;
import java.util.List;

import run.samp.net.raknet.Bits;
import run.samp.net.raknet.Tables;

/** Bodies of the messages that draw on the screen or move the camera. */
public final class HudMessages {
	/** "No textdraw" in clicks: the selection was cancelled. */
	public static final int NO_TEXTDRAW = 0xFFFF;
	public static final int MENU_ROWS = 12;
	private static final int TEXTDRAWS = 2304;
	private static final int TEXT_LIMIT = 800;
	private static final int PREVIEW = 5;
	private static final int GAME_TEXT_STYLES = 7;
	private static final int GAME_TEXT_LIMIT = 200;
	private static final int MENUS = 128;
	private static final int CELL = 32;
	private static final int LONGEST_MOTION = 3_600_000;

	/** Colours are ARGB. */
	public record Textdraw(int id, int flags, float letterWidth, float letterHeight, int colour, float lineWidth, float lineHeight,
			int boxColour, int shadow, int outline, int background, int style, boolean selectable, float x, float y, int model,
			float[] rotation, float zoom, int firstColour, int secondColour, String text) {
		public boolean box() {
			return (flags & 1) != 0;
		}

		public boolean right() {
			return (flags & 4) != 0;
		}

		public boolean centred() {
			return !right() && (flags & 8) != 0;
		}

		public boolean proportional() {
			return (flags & 16) != 0;
		}

		public Textdraw with(String replacement) {
			return new Textdraw(id, flags, letterWidth, letterHeight, colour, lineWidth, lineHeight, boxColour, shadow, outline, background,
					style, selectable, x, y, model, rotation, zoom, firstColour, secondColour, replacement);
		}
	}

	/** Hover colour is ARGB. */
	public record Selection(boolean enabled, int colour) {
	}

	public record GameText(int style, int time, String text) {
	}

	public record Column(float width, String header, List<String> cells) {
	}

	public record Menu(int id, String title, float x, float y, boolean enabled, boolean[] rows, List<Column> columns) {
		public boolean selectable(int row) {
			return enabled && row >= 0 && row < columns.getFirst().cells().size() && rows[row];
		}
	}

	/** moving: the motion of the camera itself, otherwise of the point it looks at. */
	public record Motion(boolean moving, float[] from, float[] to, int time) {
	}

	private HudMessages() {
	}

	/** Text packed with the string compressor of RakNet. */
	public static String compressed(Bits in, int limit) {
		return Tables.text(in, limit);
	}

	public static Textdraw textdraw(Bits in) {
		int id = textdrawId(in);
		int flags = in.u8() & 31;
		float letterWidth = in.real();
		float letterHeight = in.real();
		int colour = abgr(in.u32());
		float lineWidth = in.real();
		float lineHeight = in.real();
		int box = abgr(in.u32());
		int shadow = in.u8();
		int outline = in.u8();
		int background = abgr(in.u32());
		int style = in.u8();
		boolean selectable = in.u8() != 0;
		if (style > PREVIEW) {
			throw new Bits.WireException("textdraw style " + style);
		}
		float x = in.real();
		float y = in.real();
		int model = in.u16();
		float[] rotation = in.vector();
		float zoom = in.real();
		int firstColour = in.i16();
		int secondColour = in.i16();
		return new Textdraw(id, flags, letterWidth, letterHeight, colour, lineWidth, lineHeight, box, shadow, outline, background, style,
				selectable, x, y, model, rotation, zoom, firstColour, secondColour, text(in, TEXT_LIMIT - 1));
	}

	public static int textdrawId(Bits in) {
		int id = in.u16();
		if (id >= TEXTDRAWS) {
			throw new Bits.WireException("textdraw " + id);
		}
		return id;
	}

	/** After the textdraw id. The game clears its text when the new one does not fit. */
	public static String textdrawText(Bits in) {
		String text = text(in, TEXT_LIMIT);
		return text.length() == TEXT_LIMIT ? "" : text;
	}

	public static Selection selection(Bits in) {
		boolean enabled = in.bit();
		return new Selection(enabled, Integer.rotateRight(in.u32(), 8));
	}

	public static GameText gameText(Bits in) {
		int style = in.u32();
		int time = in.u32();
		String text = in.string32();
		if (style < 0 || style >= GAME_TEXT_STYLES || time < 0 || text.isEmpty() || text.length() > GAME_TEXT_LIMIT) {
			throw new Bits.WireException("game text");
		}
		return new GameText(style, time, text);
	}

	public static Menu menu(Bits in) {
		int id = menuId(in);
		int count = in.u32() != 0 ? 2 : 1;
		String title = cell(in);
		float x = in.real();
		float y = in.real();
		float[] widths = new float[count];
		for (int i = 0; i < count; i++) {
			widths[i] = in.real();
		}
		boolean enabled = in.u32() != 0;
		boolean[] rows = new boolean[MENU_ROWS];
		for (int i = 0; i < MENU_ROWS; i++) {
			rows[i] = in.u32() != 0;
		}
		List<Column> columns = new ArrayList<>();
		for (int i = 0; i < count; i++) {
			String header = cell(in);
			int size = in.u8();
			if (size > MENU_ROWS) {
				throw new Bits.WireException("menu rows " + size);
			}
			List<String> cells = new ArrayList<>();
			for (int row = 0; row < size; row++) {
				cells.add(cell(in));
			}
			columns.add(new Column(widths[i], header, cells));
		}
		return new Menu(id, title, x, y, enabled, rows, columns);
	}

	public static int menuId(Bits in) {
		int id = in.u8();
		if (id >= MENUS) {
			throw new Bits.WireException("menu " + id);
		}
		return id;
	}

	public static Motion motion(Bits in) {
		boolean moving = in.bit();
		float[] from = in.vector();
		float[] to = in.vector();
		int time = in.u32();
		if (time < 0 || time > LONGEST_MOTION) {
			throw new Bits.WireException("camera motion time " + time);
		}
		return new Motion(moving, from, to, time);
	}

	private static String cell(Bits in) {
		return cut(new String(in.raw(CELL), Bits.TEXT));
	}

	private static String text(Bits in, int limit) {
		int length = in.u16();
		if (length > limit) {
			throw new Bits.WireException("text is too long");
		}
		return cut(new String(in.raw(length), Bits.TEXT));
	}

	private static String cut(String text) {
		int end = text.indexOf('\0');
		return end < 0 ? text : text.substring(0, end);
	}

	private static int abgr(int value) {
		return value & 0xFF00FF00 | (value & 255) << 16 | value >>> 16 & 255;
	}
}
