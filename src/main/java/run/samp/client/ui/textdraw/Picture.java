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
	}

	private final GpuTexture texture;
	private final GpuTextureView view;
	final TextureSetup setup;

	public Picture(String name, Source source) {
		texture = RenderSystem.getDevice().createTexture(name, GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
				GpuFormat.RGBA8_UNORM, source.width, source.height, 1, 1);
		ByteBuffer data = MemoryUtil.memAlloc(source.rgba.length).put(source.rgba).flip();
		RenderSystem.getDevice().createCommandEncoder().writeToTexture(texture, data, 0, 0, 0, 0, source.width, source.height);
		MemoryUtil.memFree(data);
		view = RenderSystem.getDevice().createTextureView(texture);
		setup = TextureSetup.singleTexture(view, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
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
