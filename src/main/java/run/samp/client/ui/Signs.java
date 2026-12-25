package run.samp.client.ui;

import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

import run.samp.gta.model.Texture;
import run.samp.net.message.Messages;

/** Paints texts of the server on object textures, with the fonts of the system as the original does. */
public final class Signs {
	private static final Pattern COLOUR = Pattern.compile("\\{([0-9A-Fa-f]{6})}");
	/** Sizes of the texture by the code of the protocol divided by ten. */
	private static final int[][] SIZES = {null, {32, 32}, {64, 32}, {64, 64}, {128, 32}, {128, 64}, {128, 128}, {256, 32}, {256, 64}, {256, 128},
			{256, 256}, {512, 64}, {512, 128}, {512, 256}, {512, 512}};
	/** The texture is painted finer than the original one, or the letters blur on a large screen. */
	private static final int FINER = 2;
	private static final int CENTRE = 1;
	private static final int RIGHT = 2;

	private Signs() {
	}

	/** Null for a size that the original does not know. Safe from any thread. */
	public static @Nullable Texture paint(Messages.Lettering sign) {
		int[] size = sign.size() % 10 == 0 && sign.size() / 10 < SIZES.length ? SIZES[sign.size() / 10] : null;
		if (size == null) {
			return null;
		}
		int width = size[0] * FINER;
		int height = size[1] * FINER;
		BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
		Graphics2D graphics = image.createGraphics();
		graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
		if (sign.background() != 0) {
			// The original has no alpha channel behind a coloured background.
			graphics.setColor(new Color(sign.background() | 0xFF000000));
			graphics.fillRect(0, 0, width, height);
		}
		FontMetrics metrics = font(graphics, sign);
		String[] lines = sign.text().replace("\r", "").replace("\t", "    ").split("\n", -1);
		int y = sign.alignment() == CENTRE ? (height - lines.length * metrics.getHeight()) / 2 : 0;
		Color colour = new Color(sign.colour(), true);
		for (String line : lines) {
			int free = width - metrics.stringWidth(COLOUR.matcher(line).replaceAll(""));
			int x = sign.alignment() == CENTRE ? free / 2 : sign.alignment() == RIGHT ? free : 0;
			colour = write(graphics, metrics, line, x, y + metrics.getAscent(), colour);
			y += metrics.getHeight();
		}
		graphics.dispose();
		return texture(image);
	}

	/** The size of the protocol is the height of a line, not of the letters. */
	private static FontMetrics font(Graphics2D graphics, Messages.Lettering sign) {
		int wanted = Math.max(1, sign.fontSize()) * FINER;
		Font font = new Font(sign.font(), sign.bold() ? Font.BOLD : Font.PLAIN, wanted);
		int height = Math.max(1, graphics.getFontMetrics(font).getHeight());
		graphics.setFont(font.deriveFont((float) wanted * wanted / height));
		return graphics.getFontMetrics();
	}

	/** Returns the colour in effect after the line. */
	private static Color write(Graphics2D graphics, FontMetrics metrics, String line, int x, int y, Color colour) {
		Matcher matcher = COLOUR.matcher(line);
		int from = 0;
		while (true) {
			boolean more = matcher.find();
			String piece = line.substring(from, more ? matcher.start() : line.length());
			graphics.setColor(colour);
			graphics.drawString(piece, x, y);
			x += metrics.stringWidth(piece);
			if (!more) {
				return colour;
			}
			colour = new Color(Integer.parseInt(matcher.group(1), 16) | colour.getAlpha() << 24, true);
			from = matcher.end();
		}
	}

	private static Texture texture(BufferedImage image) {
		int[] argb = image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth());
		byte[] rgba = new byte[argb.length * 4];
		for (int i = 0; i < argb.length; i++) {
			rgba[i * 4] = (byte) (argb[i] >> 16);
			rgba[i * 4 + 1] = (byte) (argb[i] >> 8);
			rgba[i * 4 + 2] = (byte) argb[i];
			rgba[i * 4 + 3] = (byte) (argb[i] >> 24);
		}
		return Texture.of(image.getWidth(), image.getHeight(), rgba);
	}
}
