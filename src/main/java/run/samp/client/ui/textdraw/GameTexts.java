package run.samp.client.ui.textdraw;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import com.mojang.blaze3d.platform.Window;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.util.Util;

import org.jspecify.annotations.Nullable;

import run.samp.net.message.HudMessages.GameText;

/** Large messages of the server, one per style. */
public final class GameTexts {
	/** Top, letter height and line pitch as fractions of the window height. */
	private static final float[][] PLACES = {{0.553f, 0.072f, 0.083f}, {0.746f, 0.048f, 0.049f}, {0.453f, 0.068f, 0.083f},
			{0.417f, 0.052f, 0.056f}, {0.330f, 0.052f, 0.056f}, {0.556f, 0.043f, 0.056f}, {0.209f, 0.068f, 0.083f}};
	/** Text style of the letters. */
	private static final int[] FONTS = {3, 3, 0, 2, 2, 2, 3};
	private static final float RIGHT_MARGIN = 20;
	private static final int CORNER = 1;
	private static final int FIRST_TIME = 9000;
	private static final int SIXTH_TIME = 3000;
	/** A long corner message fades away in the last second of every cycle. */
	private static final int CYCLE = 9000;
	private static final int FADE = 1000;
	private static final int[] AROUND = {-2, 0, 2, 0, 0, -2, 0, 2};

	private record Shown(List<List<Lettering.Run>> lines, long start, int time) {
	}

	private final Lettering letters;
	private final @Nullable Shown[] slots = new Shown[PLACES.length];

	public GameTexts(Lettering letters) {
		this.letters = letters;
	}

	public void show(GameText text) {
		int time = switch (text.style()) {
			case 0 -> FIRST_TIME;
			case 5 -> SIXTH_TIME;
			default -> text.time();
		};
		slots[text.style()] = new Shown(parse(text.text(), text.style()), Util.getMillis(), time);
	}

	public void clear() {
		Arrays.fill(slots, null);
	}

	public void draw(GuiGraphicsExtractor graphics) {
		long now = Util.getMillis();
		for (int style = 0; style < slots.length; style++) {
			Shown shown = slots[style];
			if (shown != null && now - shown.start >= shown.time) {
				slots[style] = null;
			}
		}
		for (int style = 0; style < slots.length; style++) {
			if (slots[style] != null && (style == 0 || slots[0] == null)) {
				draw(graphics, style, slots[style], now);
			}
		}
	}

	private void draw(GuiGraphicsExtractor graphics, int style, Shown shown, long now) {
		Window window = Minecraft.getInstance().getWindow();
		float[] place = PLACES[style];
		float sx = window.getWidth() / Textdraws.GRID_WIDTH;
		float rise = window.getHeight() * place[1] / Lettering.HEIGHT;
		float cell = place[1] * Textdraws.GRID_HEIGHT / 40 * sx;
		int opacity = 0xFF000000;
		if (style == CORNER && shown.time > CYCLE - FADE) {
			long gone = Math.max(0, (now - shown.start) % CYCLE - (CYCLE - FADE));
			opacity = (int) (255 - 255 * gone / FADE) << 24;
		}
		Lettering.Layout layout = letters.layout(shown.lines, FONTS[style], cell, rise, true, 0, Float.POSITIVE_INFINITY);
		Quads quads = Lettering.batch(layout);
		float y = window.getHeight() * place[0];
		for (Lettering.Line line : layout.lines()) {
			float x = style == CORNER ? window.getWidth() - RIGHT_MARGIN * sx - line.width : (window.getWidth() - line.width) / 2;
			for (int i = 0; i < AROUND.length; i += 2) {
				Lettering.paint(quads, layout, line, x + AROUND[i], y + AROUND[i + 1], opacity, true);
			}
			Lettering.paint(quads, layout, line, x, y, opacity | 0xFFFFFF, false);
			y += window.getHeight() * place[2];
		}
		quads.draw(graphics);
	}

	private static List<List<Lettering.Run>> parse(String text, int style) {
		List<List<Lettering.Run>> lines = new ArrayList<>();
		List<Lettering.Run> line = new ArrayList<>();
		StringBuilder run = new StringBuilder();
		int base = 0xFFFFFF;
		int steps = 1;
		int level = 0;
		for (int i = 0; i < text.length(); i++) {
			char c = text.charAt(i);
			boolean marked = c == '~' && i + 2 < text.length() && text.charAt(i + 2) == '~';
			if (!marked && c != '\n') {
				run.append(c == '_' || c < ' ' ? ' ' : c);
				continue;
			}
			char token = marked ? text.charAt(i + 1) : 'n';
			i += marked ? 2 : 0;
			switch (token) {
				case 'n' -> {
					Textdraws.flush(line, run, shade(base, steps, level));
					lines.add(line);
					line = new ArrayList<>();
				}
				case 'h' -> {
					Textdraws.flush(line, run, shade(base, steps, level));
					level = Math.min(level + 1, steps);
				}
				case 'r', 'g', 'b', 'y', 'p', 'l', 'w', 's' -> {
					Textdraws.flush(line, run, shade(base, steps, level));
					level = 0;
					base = switch (token) {
						case 'r' -> 0xFF4040;
						case 'g' -> 0x40FF40;
						case 'b' -> 0x4080FF;
						case 'y' -> 0xFFFF40;
						case 'p' -> 0xC840FF;
						case 'l' -> 0;
						default -> 0xFFFFFF;
					};
					steps = switch (token) {
						case 'r' -> 5;
						case 'g' -> 4;
						case 'b' -> 3;
						case 'y', 'p' -> 2;
						case 'l' -> 0;
						default -> 1;
					};
				}
				case 'u' -> run.append('^');
				case 'd' -> run.append('v');
				case '<', '>' -> run.append(token);
				case ']' -> run.append(style >= 3 && style <= 5 ? "*" : "");
				case 'k' -> {
					int close = text.startsWith("~", i + 1) ? text.indexOf('~', i + 2) : -1;
					if (close > 0) {
						run.append(Textdraws.control(text.substring(i + 2, close)));
						i = close;
					}
				}
				default -> run.append('~').append(token).append('~');
			}
		}
		Textdraws.flush(line, run, shade(base, steps, level));
		lines.add(line);
		return lines;
	}

	/** Every level brings the colour closer to white. */
	private static int shade(int rgb, int steps, int level) {
		int result = 0;
		for (int shift = 0; shift < 24; shift += 8) {
			int value = rgb >> shift & 255;
			result |= value + (255 - value) * level / (steps + 1) << shift;
		}
		return result;
	}
}
