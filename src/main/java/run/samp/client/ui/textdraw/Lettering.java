package run.samp.client.ui.textdraw;

import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import net.minecraft.client.gui.GuiGraphicsExtractor;

import org.jspecify.annotations.Nullable;

import run.samp.gta.model.Sprites.Sheet;
import run.samp.gta.model.Texture;
import run.samp.net.raknet.Bits;

/**
 * Letters of the four text styles. A text uses the sheets of the game when they have every character of it, otherwise a system
 * face: the sheets have no Russian alphabet, and localized ones replace Latin capitals with Russian ones.
 */
public final class Lettering implements AutoCloseable {
	/** Colour of a run that keeps the colour of the whole text; each number below is one step brighter. */
	public static final int BASE = -1;
	/** Heights in units of the vertical letter scale. */
	static final float HEIGHT = 20;
	static final float PITCH = 18;

	private static final int GOTHIC = 0;
	private static final int PLAIN = 1;
	private static final int MENU = 2;
	private static final int PRICEDOWN = 3;
	private static final int STYLES = 4;
	private static final int CAPITALS = 33;
	private static final int SECOND_CAPITALS = 155;
	/** From this glyph the rows of a sheet are 32 texels high instead of 40. */
	private static final int LOW_ROWS = 192;
	private static final String SAME_CAPITALS = "ABCEHIKMOPTX";

	private static final int FACE_HEIGHT = 48;
	private static final int FACE_CELL = 68;
	private static final int FACE_COLUMNS = 16;
	/** Width of the system face in letter units, close to the letters of the same style. */
	private static final float[] FACE_WIDTHS = {38, 36, 40, 30};
	private static final float FACE_FIXED = 20;

	public record Run(String text, int rgb) {
	}

	/** Sizes are in letter units, texture coordinates in fractions. */
	private record Glyph(float u0, float v0, float u1, float v1, float left, float width, float height, float advance, float fixed) {
	}

	private record Alphabet(Picture picture, Map<Character, Glyph> glyphs) {
	}

	private record Placed(Glyph glyph, float x, int rgb) {
	}

	public static final class Line {
		public float width;
		private final List<Placed> glyphs = new ArrayList<>();
	}

	/** Lines ready to draw; cell and rise are the pixel sizes of one letter unit. */
	public record Layout(Alphabet alphabet, List<Line> lines, float cell, float rise) {
	}

	private final List<Picture> pictures = new ArrayList<>();
	private final Alphabet[] game = new Alphabet[STYLES];
	private final Alphabet[] system = new Alphabet[STYLES];

	public Lettering(List<Sheet> sheets) {
		Picture[] sheetPictures = new Picture[sheets.size()];
		for (int i = 0; i < sheetPictures.length; i++) {
			sheetPictures[i] = add(new Picture("San Andreas letters " + i, new Picture.Source(sheets.get(i).texture())));
		}
		for (int style = 0; style < STYLES; style++) {
			int sheet = style == GOTHIC || style == MENU ? 0 : 1;
			game[style] = new Alphabet(sheetPictures[sheet], glyphs(sheets.get(sheet), style));
		}
		BufferedImage[] faces = {face(Font.PLAIN), face(Font.BOLD)};
		for (int bold = 0; bold < faces.length; bold++) {
			BufferedImage image = faces[bold];
			int[] argb = image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth());
			byte[] rgba = new byte[argb.length * 4];
			for (int i = 0; i < argb.length; i++) {
				rgba[i * 4] = rgba[i * 4 + 1] = rgba[i * 4 + 2] = -1;
				rgba[i * 4 + 3] = (byte) (argb[i] >>> 24);
			}
			Picture picture = add(new Picture("System letters " + bold, new Picture.Source(image.getWidth(), image.getHeight(), rgba)));
			for (int style = 0; style < STYLES; style++) {
				if ((style == PLAIN) == (bold == 0)) {
					system[style] = new Alphabet(picture, glyphs(image, bold == 0 ? Font.PLAIN : Font.BOLD, FACE_WIDTHS[style]));
				}
			}
		}
	}

	private Picture add(Picture picture) {
		pictures.add(picture);
		return picture;
	}

	@Override
	public void close() {
		pictures.forEach(Picture::close);
	}

	// ---------- sheets of the game ----------

	private static Map<Character, Glyph> glyphs(Sheet sheet, int style) {
		boolean second = style == MENU || style == PRICEDOWN;
		boolean latin = latin(sheet.texture(), second ? SECOND_CAPITALS : CAPITALS);
		Map<Character, Glyph> result = new HashMap<>();
		for (char c = ' '; c < 127; c++) {
			char capital = second ? Character.toUpperCase(c) : c;
			if (!latin && capital >= 'A' && capital <= 'Z' && SAME_CAPITALS.indexOf(capital) < 0) {
				continue;
			}
			int index = c - ' ';
			if (index == 63) {
				index = 0;
			}
			if (second) {
				index = second(index, style == PRICEDOWN);
			}
			float width = index < sheet.widths().length ? sheet.widths()[index] : 10;
			if (index == LOW_ROWS + 16) {
				index = 0;
			}
			int row = index / 16;
			boolean low = index >= LOW_ROWS;
			if (c != ' ' && c != '_' && ink(sheet.texture(), index) == null) {
				continue;
			}
			float u = index % 16 / 16f;
			float v = row / 12.8f;
			result.put(c, new Glyph(u, v + 0.0021f, u + 1 / 16f - 0.001f, v + 1 / 12.8f - (low ? 0.016f : 0.0021f),
					0, 32, low ? 16 : 20, width, sheet.fixed()));
		}
		return result;
	}

	/** Glyph of the second alphabet of a sheet, as CFont::FindSubFontCharacter picks it. */
	private static int second(int index, boolean pricedown) {
		if (pricedown) {
			switch (index) {
				case 26:
					return 154;
				case 8, 9:
					return index + 86;
				case 4:
					return 93;
				case 7:
					return 206;
				case 14:
					return 207;
				case 1:
					return 208;
				default:
			}
		}
		return switch (index) {
			case 31 -> 91;
			case 6 -> 10;
			case 62 -> 32;
			default -> index >= 16 && index <= 25 ? index + 128
					: index >= 33 && index <= 58 ? index + 122
					: index >= 65 && index <= 90 ? index + 90 : index;
		};
	}

	/** Bounds of the drawn texels: left, top, right, bottom; null for an empty cell. */
	private static int @Nullable [] ink(Texture sheet, int index) {
		int[] box = {Integer.MAX_VALUE, Integer.MAX_VALUE, -1, -1};
		byte[] texels = sheet.levels.getFirst();
		int cell = sheet.width / 16;
		int from = index / 16 * 40 * sheet.height / 512;
		int to = Math.min(sheet.height, from + 40 * sheet.height / 512);
		for (int y = from; y < to; y++) {
			for (int x = index % 16 * cell; x < (index % 16 + 1) * cell; x++) {
				if ((texels[(y * sheet.width + x) * 4 + 3] & 255) > 128) {
					box[0] = Math.min(box[0], x);
					box[1] = Math.min(box[1], y);
					box[2] = Math.max(box[2], x);
					box[3] = Math.max(box[3], y);
				}
			}
		}
		return box[2] < 0 ? null : box;
	}

	/** Localized sheets have И in place of N: its diagonal goes the other way. */
	private static boolean latin(Texture sheet, int capitals) {
		int[] box = ink(sheet, capitals + 'N' - 'A');
		if (box == null) {
			return false;
		}
		float slope = 0;
		for (int y = box[1]; y <= box[3]; y++) {
			for (int x = box[0]; x <= box[2]; x++) {
				if ((sheet.levels.getFirst()[(y * sheet.width + x) * 4 + 3] & 255) > 128) {
					slope += (x - (box[0] + box[2]) / 2f) * (y - (box[1] + box[3]) / 2f);
				}
			}
		}
		return slope > 0;
	}

	// ---------- system face ----------

	/** ASCII and the upper half of windows-1251. */
	private static char character(int index) {
		return index < 128 ? (char) index : new String(new byte[] {(byte) index}, Bits.TEXT).charAt(0);
	}

	private static Font font(int weight) {
		for (String name : new String[] {"Segoe UI", "Arial", Font.SANS_SERIF}) {
			Font font = new Font(name, weight, FACE_HEIGHT);
			if (font.getFamily(Locale.ROOT).equals(name) || name.equals(Font.SANS_SERIF)) {
				return font;
			}
		}
		throw new IllegalStateException("no system font");
	}

	private static Graphics2D pen(BufferedImage image, int weight) {
		Graphics2D graphics = image.createGraphics();
		graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
		graphics.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
		Font font = font(weight);
		FontMetrics full = graphics.getFontMetrics(font);
		graphics.setFont(font.deriveFont((float) FACE_HEIGHT * FACE_HEIGHT / (full.getAscent() + full.getDescent())));
		graphics.setColor(Color.WHITE);
		return graphics;
	}

	private static BufferedImage face(int weight) {
		BufferedImage image = new BufferedImage(FACE_COLUMNS * FACE_CELL, 14 * FACE_CELL, BufferedImage.TYPE_INT_ARGB);
		Graphics2D graphics = pen(image, weight);
		for (int i = ' '; i < 256; i++) {
			char c = character(i);
			if (graphics.getFont().canDisplay(c)) {
				graphics.drawString(String.valueOf(c), (i - ' ') % FACE_COLUMNS * FACE_CELL + 6,
						(i - ' ') / FACE_COLUMNS * FACE_CELL + 6 + graphics.getFontMetrics().getAscent());
			}
		}
		graphics.dispose();
		return image;
	}

	private static Map<Character, Glyph> glyphs(BufferedImage image, int weight, float units) {
		Graphics2D graphics = pen(image, weight);
		float scale = units / FACE_HEIGHT;
		Map<Character, Glyph> result = new HashMap<>();
		for (int i = ' '; i < 256; i++) {
			char c = character(i);
			if (!graphics.getFont().canDisplay(c)) {
				continue;
			}
			float x = (i - ' ') % FACE_COLUMNS * FACE_CELL;
			float y = (i - ' ') / FACE_COLUMNS * FACE_CELL + 6;
			float advance = (float) graphics.getFont().getStringBounds(String.valueOf(c), graphics.getFontRenderContext()).getWidth();
			result.put(c, new Glyph(x / image.getWidth(), y / image.getHeight(), (x + FACE_CELL) / image.getWidth(),
					(y + FACE_HEIGHT) / image.getHeight(), -6 * scale, FACE_CELL * scale, HEIGHT, advance * scale, FACE_FIXED));
		}
		graphics.dispose();
		return result;
	}

	// ---------- text ----------

	/**
	 * Breaks lines that do not fit the limit in pixels. Extra is added to every advance, as the game does for the outline.
	 */
	public Layout layout(List<List<Run>> paragraphs, int style, float cell, float rise, boolean proportional, float extra, float limit) {
		Alphabet alphabet = game[style];
		for (List<Run> paragraph : paragraphs) {
			for (Run run : paragraph) {
				for (int i = 0; i < run.text.length(); i++) {
					if (!alphabet.glyphs.containsKey(run.text.charAt(i))) {
						alphabet = system[style];
					}
				}
			}
		}
		List<Line> lines = new ArrayList<>();
		Glyph unknown = alphabet.glyphs.get('?');
		for (List<Run> paragraph : paragraphs) {
			Line line = new Line();
			float gap = 0;
			int word = 0;
			float before = 0;
			for (Run run : paragraph) {
				for (int i = 0; i < run.text.length(); i++) {
					char c = run.text.charAt(i);
					Glyph glyph = alphabet.glyphs.getOrDefault(c, unknown);
					if (glyph == null) {
						continue;
					}
					float width = ((proportional ? glyph.advance : glyph.fixed) + extra) * cell;
					if (c == ' ') {
						gap += width;
						word = line.glyphs.size();
						before = line.width;
						continue;
					}
					if (word > 0 && line.width + gap + width > limit) {
						Line next = new Line();
						List<Placed> tail = line.glyphs.subList(word, line.glyphs.size());
						if (!tail.isEmpty()) {
							float shift = tail.getFirst().x;
							tail.forEach(placed -> next.glyphs.add(new Placed(placed.glyph, placed.x - shift, placed.rgb)));
							next.width = line.width - shift;
							tail.clear();
						}
						line.width = before;
						lines.add(line);
						line = next;
						word = 0;
						gap = 0;
					}
					line.width += gap;
					gap = 0;
					float centre = proportional ? 0 : (glyph.fixed - glyph.advance) / 2 * cell;
					line.glyphs.add(new Placed(glyph, line.width + centre, run.rgb));
					line.width += width;
				}
			}
			lines.add(line);
		}
		return new Layout(alphabet, lines, cell, rise);
	}

	/** Queue of the letters of one layout. */
	public static Quads batch(Layout layout) {
		return new Quads(layout.alphabet.picture);
	}

	static int brighter(int rgb) {
		int result = 0;
		for (int shift = 0; shift < 24; shift += 8) {
			int value = rgb >> shift & 255;
			result |= Math.min(255, value + value / 2) << shift;
		}
		return result;
	}

	private static int colour(int run, int argb) {
		int rgb = run < 0 ? argb & 0xFFFFFF : run;
		for (int step = run; step < BASE; step++) {
			rgb = brighter(rgb);
		}
		return argb & 0xFF000000 | rgb;
	}

	/** Adds one line; a forced colour replaces the colours of the runs. */
	public static void paint(Quads quads, Layout layout, Line line, float x, float y, int argb, boolean forced) {
		for (Placed placed : line.glyphs) {
			Glyph glyph = placed.glyph;
			float left = x + placed.x + glyph.left * layout.cell;
			quads.add(left, y, left + glyph.width * layout.cell, y + glyph.height * layout.rise, glyph.u0, glyph.v0, glyph.u1, glyph.v1,
					forced ? argb : colour(placed.rgb, argb));
		}
	}
}
