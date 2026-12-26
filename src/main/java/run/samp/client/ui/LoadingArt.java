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

/**
 * The loading pictures of the installed game in the order of gta_sa.exe (CLoadingScreen, 0x5900B0 and 0x590D00): first the title with
 * the legal text, out of black and back into it, then the others in a random order, one changing into the next. The logos before the
 * title are skipped, as SA-MP skips them.
 */
public final class LoadingArt {
	/** How long the title and every other picture stay, 0x859B4C and 0x858C80. */
	private static final long TITLE = 5500;
	private static final long SHOWN = 5000;
	/** 50 frames of the game, at 60 in a second. */
	private static final long CHANGE = 833;
	private static final int BAR = 0xACCBF1;
	private static final int BAR_BACK = 0x28323F;
	/** The pictures are square files made for a screen of 4 by 3, and the bar is placed on one of 640 by 448. */
	private static final float ASPECT = 4f / 3;
	private static final float WIDE = 640;
	private static final float HIGH = 448;

	private static volatile List<Picture.Source> sources = List.of();
	private static final List<Picture> pictures = new ArrayList<>();
	private static volatile boolean wanted;
	/** Start of the present row of pictures, zero before its first frame. */
	private static long since;
	/** The row at the start of Minecraft begins with the title. */
	private static boolean titled = true;
	private static int first;
	private static int latest;

	private LoadingArt() {
	}

	/** Reads the pictures on another thread; without the game the screens of Minecraft stay. */
	public static void load(Path root) {
		wanted = true;
		Thread.ofVirtual().name("GTA loading pictures").start(() -> {
			try {
				Map<String, ByteBuffer> all = Texture.dictionary(
						ByteBuffer.wrap(Files.readAllBytes(root.resolve("models/txd/LOADSCS.txd"))).order(ByteOrder.LITTLE_ENDIAN));
				List<String> names = new ArrayList<>(all.keySet().stream().filter(name -> name.matches("loadsc[1-9]\\d*")).toList());
				Collections.shuffle(names);
				// Without the title the first of the others would stand in for it.
				names.addFirst(all.containsKey("title_pc_us") ? "title_pc_us" : names.getFirst());
				List<Picture.Source> found = new ArrayList<>();
				for (String name : names) {
					found.add(new Picture.Source(Texture.read(all.get(name))));
					if (found.size() == 1) {
						sources = List.copyOf(found);
					}
				}
				sources = List.copyOf(found);
			} catch (IOException | RuntimeException error) {
				Samp.LOG.warn("No loading pictures", error);
				wanted = false;
			}
		});
	}

	public static boolean wanted() {
		return wanted;
	}

	/** The next pictures, for the way into a server. */
	public static void restart() {
		restart(false);
	}

	static void restart(boolean title) {
		titled = title;
		first = latest + 1;
		since = 0;
	}

	/** The part of the window with the picture: whole, never stretched or cut; the rest of the window is black. */
	public static Frame frame(float width, float height) {
		float wide = Math.min(width, height * ASPECT);
		float high = wide / ASPECT;
		return new Frame((width - wide) / 2, (height - high) / 2, wide, high);
	}

	public record Frame(float x, float y, float width, float height) {
	}

	/** Covers the window; progress below zero hides the bar, and the text needs the fonts of Minecraft to be ready. */
	public static void draw(GuiGraphicsExtractor graphics, float alpha, float progress, @Nullable String text) {
		int shade = Math.round(alpha * 255) << 24;
		graphics.fill(0, 0, graphics.guiWidth(), graphics.guiHeight(), shade);
		Frame frame = frame(graphics.guiWidth(), graphics.guiHeight());
		boolean title = pictures(graphics, frame, alpha);
		int left = Math.round(frame.x + frame.width * 50 / WIDE);
		int top = Math.round(frame.y + frame.height * (HIGH - 40) / HIGH);
		int high = Math.max(3, Math.round(frame.height * 10 / HIGH));
		// The game shows no bar over the legal text.
		if (progress >= 0 && !title) {
			int wide = Math.round(frame.width * 180 / WIDE);
			graphics.fill(left - 1, top - 1, left + wide + 1, top + high + 1, shade);
			graphics.fill(left, top, left + wide, top + high, shade | BAR_BACK);
			graphics.fill(left, top, left + Math.round(wide * Math.clamp(progress, 0, 1)), top + high, shade | BAR);
		}
		if (text != null) {
			graphics.text(Minecraft.getInstance().font, text, left, top + high + 3, 0xFFFFFFFF);
		}
	}

	/** True while the title is shown. */
	private static boolean pictures(GuiGraphicsExtractor graphics, Frame frame, float alpha) {
		List<Picture.Source> ready = sources;
		if (ready.isEmpty()) {
			return titled;
		}
		long now = Util.getMillis();
		if (since == 0) {
			since = now;
		}
		long time = now - since;
		if (titled) {
			if (time < TITLE || ready.size() == 1) {
				float part = ready.size() == 1 ? 1 : Math.min(1, (TITLE - time) / (float) CHANGE);
				add(graphics, frame, texture(ready, 0), alpha * Math.min(part, time / (float) CHANGE));
				return true;
			}
			time -= TITLE;
		}
		int count = (int) (time / SHOWN);
		float part = Math.min(1, time % SHOWN / (float) CHANGE);
		latest = first + count;
		add(graphics, frame, picture(ready, latest), alpha * part);
		if (part < 1 && count > 0) {
			add(graphics, frame, picture(ready, latest - 1), alpha * (1 - part));
		}
		return false;
	}

	/** A picture of the row without the title. */
	private static Picture picture(List<Picture.Source> ready, int number) {
		return texture(ready, ready.size() == 1 ? 0 : 1 + number % (ready.size() - 1));
	}

	private static Picture texture(List<Picture.Source> ready, int index) {
		while (pictures.size() <= index) {
			pictures.add(new Picture("loading " + pictures.size(), ready.get(pictures.size())));
		}
		return pictures.get(index);
	}

	private static void add(GuiGraphicsExtractor graphics, Frame frame, Picture picture, float alpha) {
		graphics.guiRenderState.addGuiElement(new Sheet(picture.setup(), Math.round(Math.clamp(alpha, 0, 1) * 255), frame,
				new Matrix3x2f(graphics.pose()), new ScreenRectangle(0, 0, graphics.guiWidth(), graphics.guiHeight())));
	}

	/**
	 * A picture drawn like the logo of Minecraft, the only textured pipeline that exists during the first loading; it adds light, so the
	 * ground below has to be black.
	 */
	private record Sheet(TextureSetup textureSetup, int alpha, Frame frame, Matrix3x2fc pose, ScreenRectangle bounds)
			implements GuiElementRenderState {
		@Override
		public void buildVertices(VertexConsumer out) {
			vertex(out, 0, 0);
			vertex(out, 0, 1);
			vertex(out, 1, 1);
			vertex(out, 1, 0);
		}

		private void vertex(VertexConsumer out, float u, float v) {
			out.addVertexWith2DPose(pose, frame.x + frame.width * u, frame.y + frame.height * v).setUv(u, v).setColor(alpha << 24 | 0xFFFFFF);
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
