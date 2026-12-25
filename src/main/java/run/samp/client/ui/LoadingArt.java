package run.samp.client.ui;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import net.minecraft.util.Util;

import org.joml.Matrix3x2f;
import org.joml.Matrix3x2fc;
import org.jspecify.annotations.Nullable;

import run.samp.client.Samp;
import run.samp.client.ui.textdraw.Picture;
import run.samp.gta.model.Texture;

/** The loading pictures of the installed game, changing one into another, with its thin progress bar. */
public final class LoadingArt {
	private static final long SHOWN = 6000;
	private static final long CHANGE = 700;
	private static final int BLACK = 0xFF000000;
	private static final int BAR = 0xFFACCBF1;
	private static final int BAR_BACK = 0xFF28323F;
	/** The pictures are made for a screen of 4 by 3. */
	private static final float ASPECT = 4f / 3;

	private static volatile List<Picture.Source> sources = List.of();
	private static final List<Picture> pictures = new ArrayList<>();
	private static boolean wanted;

	private LoadingArt() {
	}

	/** Reads the pictures on another thread; without the game the screens of Minecraft stay. */
	public static void load(Path root) {
		wanted = true;
		Thread.ofVirtual().name("GTA loading pictures").start(() -> {
			try {
				Map<String, ByteBuffer> all = Texture.dictionary(
						ByteBuffer.wrap(Files.readAllBytes(root.resolve("models/txd/LOADSCS.txd"))).order(ByteOrder.LITTLE_ENDIAN));
				List<String> names = new ArrayList<>(all.keySet().stream().filter(name -> name.matches("loadsc\\d+")).toList());
				Collections.shuffle(names);
				List<Picture.Source> found = new ArrayList<>();
				for (String name : names) {
					found.add(new Picture.Source(Texture.read(all.get(name))));
					sources = List.copyOf(found);
				}
			} catch (IOException | RuntimeException error) {
				Samp.LOG.warn("No loading pictures", error);
				wanted = false;
			}
		});
	}

	public static boolean wanted() {
		return wanted;
	}

	/** Covers the window; progress below zero hides the bar, and the text needs the fonts of Minecraft to be ready. */
	public static void draw(GuiGraphicsExtractor graphics, float alpha, float progress, @Nullable String text) {
		int width = graphics.guiWidth();
		int height = graphics.guiHeight();
		graphics.fill(0, 0, width, height, (int) (alpha * 255) << 24 | BLACK & 0xFFFFFF);
		picture(graphics, alpha);
		int left = width / 13;
		int top = height * 9 / 10;
		if (progress >= 0) {
			int wide = width * 28 / 100;
			int high = Math.max(3, height / 60);
			int shade = (int) (alpha * 255) << 24;
			graphics.fill(left - 1, top - 1, left + wide + 1, top + high + 1, shade);
			graphics.fill(left, top, left + wide, top + high, shade | BAR_BACK & 0xFFFFFF);
			graphics.fill(left, top, left + Math.round(wide * Math.clamp(progress, 0, 1)), top + high, shade | BAR & 0xFFFFFF);
		}
		if (text != null) {
			graphics.text(Minecraft.getInstance().font, text, left, top - 14, 0xFFFFFFFF);
		}
	}

	private static void picture(GuiGraphicsExtractor graphics, float alpha) {
		List<Picture.Source> ready = sources;
		if (ready.isEmpty()) {
			return;
		}
		long now = Util.getMillis();
		int index = (int) (now / SHOWN % ready.size());
		float part = Math.min(1, now % SHOWN / (float) CHANGE);
		add(graphics, texture(ready, index), alpha * part);
		if (part < 1 && ready.size() > 1) {
			add(graphics, texture(ready, (index + ready.size() - 1) % ready.size()), alpha * (1 - part));
		}
	}

	private static Picture texture(List<Picture.Source> ready, int index) {
		while (pictures.size() <= index) {
			pictures.add(new Picture("loading " + pictures.size(), ready.get(pictures.size())));
		}
		return pictures.get(index);
	}

	private static void add(GuiGraphicsExtractor graphics, Picture picture, float alpha) {
		graphics.guiRenderState.addGuiElement(new Sheet(picture.setup(), Math.round(alpha * 255), graphics.guiWidth(), graphics.guiHeight(),
				new Matrix3x2f(graphics.pose()), new ScreenRectangle(0, 0, graphics.guiWidth(), graphics.guiHeight())));
	}

	/**
	 * A picture over the whole window, cut to keep its shape. Drawn like the logo of Minecraft, the only textured pipeline that exists
	 * during the first loading; it adds light, so the ground below has to be black.
	 */
	private record Sheet(TextureSetup textureSetup, int alpha, int width, int height, Matrix3x2fc pose, ScreenRectangle bounds)
			implements GuiElementRenderState {
		@Override
		public void buildVertices(VertexConsumer out) {
			float shape = width / (float) height;
			float u = Math.min(1, shape / ASPECT) / 2;
			float v = Math.min(1, ASPECT / shape) / 2;
			vertex(out, 0, 0, 0.5f - u, 0.5f - v);
			vertex(out, 0, height, 0.5f - u, 0.5f + v);
			vertex(out, width, height, 0.5f + u, 0.5f + v);
			vertex(out, width, 0, 0.5f + u, 0.5f - v);
		}

		private void vertex(VertexConsumer out, float x, float y, float u, float v) {
			out.addVertexWith2DPose(pose, x, y).setUv(u, v).setColor(alpha << 24 | 0xFFFFFF);
		}

		@Override
		public GuiPipeline pipeline() {
			return GuiPipeline.MOJANG_LOGO;
		}

		@Override
		public @Nullable ScreenRectangle scissorArea() {
			return null;
		}
	}
}
