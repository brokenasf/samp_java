package run.samp.gta.vehicle;

import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;

import run.samp.gta.model.Texture;

/** Number plates with the text of the server. */
public final class Plate {
	/** Name of a texture that is painted instead of being read. */
	public static final String PREFIX = "carplate:";
	private static final String EMPTY = "XYZSR998";
	private static final int WIDTH = 128;
	private static final int HEIGHT = 64;
	private static final int GROUND = 0xFFBEB6A8;
	private static final int LETTERS = 0xFF444470;

	private Plate() {
	}

	public static Texture paint(String text) {
		String line = text.replaceAll("\\{[0-9a-fA-F]{6}}", "");
		line = line.isBlank() ? EMPTY : line;
		BufferedImage image = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = image.createGraphics();
		g.setColor(new Color(GROUND));
		g.fillRect(0, 0, WIDTH, HEIGHT);
		g.setColor(new Color(LETTERS));
		g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
		g.setFont(new Font("Arial", Font.BOLD, 34));
		FontMetrics metrics = g.getFontMetrics();
		double scale = Math.min(1, (WIDTH - 8.0) / Math.max(1, metrics.stringWidth(line)));
		g.translate(WIDTH / 2.0, HEIGHT / 2.0 + (metrics.getAscent() - metrics.getDescent()) / 2.0);
		g.scale(scale, 1);
		g.drawString(line, -metrics.stringWidth(line) / 2f, 0);
		g.dispose();
		byte[] rgba = new byte[WIDTH * HEIGHT * 4];
		for (int i = 0; i < WIDTH * HEIGHT; i++) {
			int pixel = image.getRGB(i % WIDTH, i / WIDTH);
			rgba[i * 4] = (byte) (pixel >> 16);
			rgba[i * 4 + 1] = (byte) (pixel >> 8);
			rgba[i * 4 + 2] = (byte) pixel;
			rgba[i * 4 + 3] = -1;
		}
		return Texture.of(WIDTH, HEIGHT, rgba);
	}
}
