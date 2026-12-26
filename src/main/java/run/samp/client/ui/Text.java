package run.samp.client.ui;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/** SA-MP text with {RRGGBB} colours. */
public final class Text {
	private static final Pattern COLOUR = Pattern.compile("\\{([0-9A-Fa-f]{6})}");

	private Text() {
	}

	/** The wire order is RGBA. */
	public static int rgb(int rgba) {
		return rgba >>> 8;
	}

	public static MutableComponent parse(String text, int colour) {
		MutableComponent result = Component.empty();
		Matcher matcher = COLOUR.matcher(text);
		int from = 0;
		while (matcher.find()) {
			append(result, text.substring(from, matcher.start()), colour);
			colour = Integer.parseInt(matcher.group(1), 16);
			from = matcher.end();
		}
		append(result, text.substring(from), colour);
		return result;
	}

	private static void append(MutableComponent to, String text, int colour) {
		if (!text.isEmpty()) {
			to.append(Component.literal(text).withColor(colour));
		}
	}

	/** The colour in effect after the text. */
	public static int last(String text, int colour) {
		Matcher matcher = COLOUR.matcher(text);
		while (matcher.find()) {
			colour = Integer.parseInt(matcher.group(1), 16);
		}
		return colour;
	}

	public static String plain(String text) {
		return COLOUR.matcher(text).replaceAll("");
	}
}
