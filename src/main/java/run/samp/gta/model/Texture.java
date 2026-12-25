package run.samp.gta.model;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import run.samp.gta.io.Archive;
import run.samp.gta.io.Rw;

/** One decoded raster: RGBA bytes for every stored mip level. */
public final class Texture {
	public final int width;
	public final int height;
	public final List<byte[]> levels = new ArrayList<>();
	/** Some texels are partly transparent, so the surface has to be blended. */
	public boolean translucent;

	private Texture(int width, int height) {
		this.width = width;
		this.height = height;
	}

	/** A painted image with smaller copies for the distance. */
	public static Texture of(int width, int height, byte[] rgba) {
		Texture texture = new Texture(width, height);
		texture.levels.add(rgba);
		for (int i = 3; i < rgba.length; i += 4) {
			texture.translucent |= rgba[i] != -1;
		}
		for (int w = width, h = height; w > 1 && h > 1; w /= 2, h /= 2) {
			byte[] big = texture.levels.getLast();
			byte[] small = new byte[w / 2 * (h / 2) * 4];
			for (int i = 0; i < small.length; i++) {
				int at = (i / 4 / (w / 2) * 2 * w + i / 4 % (w / 2) * 2) * 4 + i % 4;
				small[i] = (byte) (((big[at] & 255) + (big[at + 4] & 255) + (big[at + w * 4] & 255) + (big[at + w * 4 + 4] & 255) + 2) / 4);
			}
			texture.levels.add(small);
		}
		return texture;
	}

	/** Undecoded rasters of a dictionary by name. */
	public static Map<String, ByteBuffer> dictionary(ByteBuffer data) {
		Map<String, ByteBuffer> result = new HashMap<>();
		Rw.Section root = data == null ? null : Rw.find(Rw.sections(data), Rw.DICTIONARY);
		if (root != null) {
			for (Rw.Section section : root.children()) {
				if (section.kind() == Rw.NATIVE_TEXTURE) {
					ByteBuffer info = section.children().getFirst().data();
					result.putIfAbsent(Archive.text(info.duplicate().position(8), 32), info);
				}
			}
		}
		return result;
	}

	public static Texture read(ByteBuffer source) {
		ByteBuffer info = source.duplicate().order(ByteOrder.LITTLE_ENDIAN);
		int platform = info.getInt(0);
		int format = info.getInt(72);
		int code = info.getInt(76);
		int width = Short.toUnsignedInt(info.getShort(80));
		int height = Short.toUnsignedInt(info.getShort(82));
		int depth = info.get(84) & 255;
		int mips = info.get(85) & 255;
		int dxt = info.get(87) & 255;
		if (platform == 9) {
			dxt = (code & 0xFFFFFF) == 0x545844 ? (code >>> 24) - '0' : 0;
		}
		int at = 88;
		byte[] palette = null;
		if ((format & 0x6000) != 0) {
			palette = new byte[((format & 0x2000) != 0 ? 256 : depth == 8 ? 32 : 16) * 4];
			info.get(at, palette);
			at += palette.length;
		}
		Texture texture = new Texture(width, height);
		for (int level = 0; level < mips; level++) {
			int w = Math.max(1, width >> level);
			int h = Math.max(1, height >> level);
			int size = info.getInt(at);
			at += 4;
			if (size <= 0) {
				break;
			}
			texture.levels.add(decode(info, at, w, h, dxt, palette, depth, format & 0xF00));
			at += size;
		}
		int solid = 0;
		int clear = 0;
		byte[] top = texture.levels.getFirst();
		for (int i = 3; i < top.length; i += 4) {
			int alpha = top[i] & 255;
			if (alpha > 230) {
				solid++;
			} else if (alpha < 25) {
				clear++;
			}
		}
		int soft = top.length / 4 - solid - clear;
		// Leaves and fences are cut out; only surfaces without holes, such as glass, are blended.
		texture.translucent = clear * 20 < top.length / 4 && soft * 5 > top.length / 4;
		texture.shrink();
		return texture;
	}

	/** Most textures of the game have one level; the rest are averaged from it. */
	private void shrink() {
		while (Math.min(width, height) >> levels.size() > 0) {
			byte[] from = levels.getLast();
			int fromWidth = width >> levels.size() - 1;
			int w = width >> levels.size();
			int h = height >> levels.size();
			byte[] to = new byte[w * h * 4];
			for (int y = 0; y < h; y++) {
				for (int x = 0; x < w; x++) {
					int alpha = 0;
					int[] sum = new int[3];
					for (int i = 0; i < 4; i++) {
						int at = ((y * 2 + (i >> 1)) * fromWidth + x * 2 + (i & 1)) * 4;
						int a = from[at + 3] & 255;
						alpha += a;
						for (int c = 0; c < 3; c++) {
							sum[c] += (from[at + c] & 255) * a;
						}
					}
					int at = (y * w + x) * 4;
					for (int c = 0; c < 3; c++) {
						to[at + c] = (byte) (alpha == 0 ? from[(y * 2 * fromWidth + x * 2) * 4 + c] & 255 : sum[c] / alpha);
					}
					to[at + 3] = (byte) (alpha / 4);
				}
			}
			levels.add(to);
		}
	}

	private static byte[] decode(ByteBuffer in, int at, int w, int h, int dxt, byte[] palette, int depth, int format) {
		byte[] out = new byte[w * h * 4];
		if (dxt != 0) {
			blocks(in, at, w, h, dxt, out);
			return out;
		}
		for (int i = 0; i < w * h; i++) {
			int o = i * 4;
			if (palette != null) {
				System.arraycopy(palette, (in.get(at + i) & 255) * 4, out, o, 4);
			} else if (depth == 32) {
				out[o] = in.get(at + o + 2);
				out[o + 1] = in.get(at + o + 1);
				out[o + 2] = in.get(at + o);
				out[o + 3] = format == 0x600 ? -1 : in.get(at + o + 3);
			} else {
				int v = Short.toUnsignedInt(in.getShort(at + i * 2));
				switch (format) {
					case 0x200 -> rgb565(v, out, o);
					case 0x300 -> {
						out[o] = (byte) ((v >> 8 & 15) * 17);
						out[o + 1] = (byte) ((v >> 4 & 15) * 17);
						out[o + 2] = (byte) ((v & 15) * 17);
						out[o + 3] = (byte) ((v >> 12) * 17);
					}
					case 0x100, 0xA00 -> {
						out[o] = (byte) ((v >> 10 & 31) * 255 / 31);
						out[o + 1] = (byte) ((v >> 5 & 31) * 255 / 31);
						out[o + 2] = (byte) ((v & 31) * 255 / 31);
						out[o + 3] = format == 0xA00 || (v & 0x8000) != 0 ? (byte) -1 : 0;
					}
					default -> throw new IllegalArgumentException("raster format " + Integer.toHexString(format));
				}
			}
		}
		return out;
	}

	private static void rgb565(int v, byte[] out, int o) {
		out[o] = (byte) ((v >> 11) * 255 / 31);
		out[o + 1] = (byte) ((v >> 5 & 63) * 255 / 63);
		out[o + 2] = (byte) ((v & 31) * 255 / 31);
		out[o + 3] = -1;
	}

	private static void blocks(ByteBuffer in, int at, int w, int h, int dxt, byte[] out) {
		byte[] table = new byte[16];
		int[] alphas = new int[8];
		int size = dxt == 1 ? 8 : 16;
		for (int by = 0; by < h; by += 4) {
			for (int bx = 0; bx < w; bx += 4, at += size) {
				int colour = at + size - 8;
				int a = Short.toUnsignedInt(in.getShort(colour));
				int b = Short.toUnsignedInt(in.getShort(colour + 2));
				rgb565(a, table, 0);
				rgb565(b, table, 4);
				boolean four = dxt != 1 || a > b;
				for (int c = 0; c < 3; c++) {
					int p = table[c] & 255;
					int q = table[4 + c] & 255;
					table[8 + c] = (byte) (four ? (2 * p + q) / 3 : (p + q) / 2);
					table[12 + c] = (byte) (four ? (p + 2 * q) / 3 : 0);
				}
				table[11] = -1;
				table[15] = (byte) (four ? -1 : 0);
				long soft = dxt == 1 ? 0 : in.getLong(at);
				if (dxt >= 4) {
					int p = (int) (soft & 255);
					int q = (int) (soft >> 8 & 255);
					alphas[0] = p;
					alphas[1] = q;
					for (int i = 2; i < 8; i++) {
						alphas[i] = p > q ? ((8 - i) * p + (i - 1) * q) / 7
								: i < 6 ? ((6 - i) * p + (i - 1) * q) / 5 : i == 6 ? 0 : 255;
					}
					soft >>>= 16;
				}
				int bits = in.getInt(colour + 4);
				for (int i = 0; i < 16; i++) {
					int x = bx + (i & 3);
					int y = by + (i >> 2);
					if (x < w && y < h) {
						int o = (y * w + x) * 4;
						System.arraycopy(table, (bits >>> i * 2 & 3) * 4, out, o, 4);
						if (dxt == 2 || dxt == 3) {
							out[o + 3] = (byte) ((soft >>> i * 4 & 15) * 17);
						} else if (dxt >= 4) {
							out[o + 3] = (byte) alphas[(int) (soft >>> i * 3 & 7)];
						}
					}
				}
			}
		}
	}
}
