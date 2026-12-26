package run.samp.client.ui.textdraw;

import java.nio.ByteBuffer;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;

import net.minecraft.client.gui.render.TextureSetup;

import org.lwjgl.system.MemoryUtil;

import run.samp.gta.model.Texture;

/** An interface texture in video memory. */
public final class Picture implements AutoCloseable {
	/** Decoded RGBA texels, ready to upload. */
	public record Source(int width, int height, byte[] rgba) {
		public Source(Texture texture) {
			this(texture.width, texture.height, texture.levels.getFirst());
		}

		/** The picture in coarse squares: so many across the whole of it. */
		public Source coarse(int across) {
			return coarse(0, 0, width, height, across, Math.max(1, across * height / width));
		}

		/**
		 * The icon of a weapon as an item of Minecraft, 16 by 16 squares. The black frame of the game goes over the weapon, so all
		 * the black is dropped and the rest gets a dark edge of its own.
		 */
		public Source item() {
			byte[] bright = rgba.clone();
			int left = width;
			int top = height;
			int right = 0;
			int bottom = 0;
			for (int i = 0; i < width * height; i++) {
				if ((rgba[i * 4 + 3] & 255) <= EMPTY || (rgba[i * 4] & 255) + (rgba[i * 4 + 1] & 255) + (rgba[i * 4 + 2] & 255) < BLACK) {
					bright[i * 4 + 3] = 0;
					continue;
				}
				left = Math.min(left, i % width);
				top = Math.min(top, i / width);
				right = Math.max(right, i % width + 1);
				bottom = Math.max(bottom, i / width + 1);
			}
			if (right <= left) {
				return this;
			}
			// One square on every side is for the edge.
			int side = Math.max(right - left, bottom - top) * ITEM / (ITEM - 2) + 1;
			byte[] item = new Source(width, height, bright).coarse(left - (side - right + left) / 2, top - (side - bottom + top) / 2, side, side, ITEM,
					ITEM).rgba;
			byte[] result = new byte[item.length];
			for (int i = 0; i < ITEM * ITEM; i++) {
				if (filled(item, i % ITEM, i / ITEM)) {
					System.arraycopy(item, i * 4, result, i * 4, 3);
					result[i * 4 + 3] = -1;
				} else if (filled(item, i % ITEM - 1, i / ITEM) || filled(item, i % ITEM + 1, i / ITEM) || filled(item, i % ITEM, i / ITEM - 1)
						|| filled(item, i % ITEM, i / ITEM + 1)) {
					result[i * 4] = result[i * 4 + 1] = result[i * 4 + 2] = OUTLINE;
					result[i * 4 + 3] = -1;
				}
			}
			return new Source(ITEM, ITEM, result);
		}

		private static boolean filled(byte[] item, int x, int y) {
			return x >= 0 && x < ITEM && y >= 0 && y < ITEM && (item[(y * ITEM + x) * 4 + 3] & 255) > EMPTY;
		}

		/** Means of the texels of an area, which may go over the edges. */
		private Source coarse(int left, int top, int w, int h, int columns, int rows) {
			byte[] result = new byte[columns * rows * 4];
			for (int row = 0; row < rows; row++) {
				for (int column = 0; column < columns; column++) {
					int[] sum = new int[4];
					int count = 0;
					for (int y = row * h / rows; y < Math.max(row * h / rows + 1, (row + 1) * h / rows); y++) {
						for (int x = column * w / columns; x < Math.max(column * w / columns + 1, (column + 1) * w / columns); x++) {
							count++;
							if (x + left < 0 || x + left >= width || y + top < 0 || y + top >= height) {
								continue;
							}
							int at = ((y + top) * width + x + left) * 4;
							int alpha = rgba[at + 3] & 255;
							for (int i = 0; i < 3; i++) {
								sum[i] += (rgba[at + i] & 255) * alpha;
							}
							sum[3] += alpha;
						}
					}
					int to = (row * columns + column) * 4;
					for (int i = 0; i < 3 && sum[3] > 0; i++) {
						result[to + i] = (byte) (sum[i] / sum[3]);
					}
					result[to + 3] = (byte) (sum[3] / count);
				}
			}
			return new Source(columns, rows, result);
		}
	}

	private static final int ITEM = 16;
	private static final int EMPTY = 100;
	/** Sum of the three colours under which a texel is black. */
	private static final int BLACK = 200;
	private static final byte OUTLINE = 0x20;

	private final GpuTexture texture;
	private final GpuTextureView view;
	final TextureSetup setup;

	public Picture(String name, Source source) {
		this(name, source, FilterMode.LINEAR);
	}

	/** With hard edges between the texels. */
	public static Picture sharp(String name, Source source) {
		return new Picture(name, source, FilterMode.NEAREST);
	}

	private Picture(String name, Source source, FilterMode filter) {
		texture = RenderSystem.getDevice().createTexture(name, GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
				GpuFormat.RGBA8_UNORM, source.width, source.height, 1, 1);
		ByteBuffer data = MemoryUtil.memAlloc(source.rgba.length).put(source.rgba).flip();
		RenderSystem.getDevice().createCommandEncoder().writeToTexture(texture, data, 0, 0, 0, 0, source.width, source.height);
		MemoryUtil.memFree(data);
		view = RenderSystem.getDevice().createTextureView(texture);
		setup = TextureSetup.singleTexture(view, RenderSystem.getSamplerCache().getClampToEdge(filter));
	}

	public TextureSetup setup() {
		return setup;
	}

	@Override
	public void close() {
		view.close();
		texture.close();
	}
}
