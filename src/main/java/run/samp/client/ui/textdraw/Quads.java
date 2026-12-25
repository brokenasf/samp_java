package run.samp.client.ui.textdraw;

import java.util.Arrays;

import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;

import org.joml.Matrix3x2f;
import org.jspecify.annotations.Nullable;

/** A batch of rectangles with one texture; coordinates are window pixels. */
public final class Quads {
	private static final int FLOATS = 8;

	private final @Nullable Picture picture;
	private float[] corners = new float[FLOATS * 16];
	private int[] colours = new int[16];
	private int count;

	public Quads(@Nullable Picture picture) {
		this.picture = picture;
	}

	public static void fill(GuiGraphicsExtractor graphics, float x0, float y0, float x1, float y1, int argb) {
		Quads quads = new Quads(null);
		quads.add(x0, y0, x1, y1, 0, 0, 0, 0, argb);
		quads.draw(graphics);
	}

	public void add(float x0, float y0, float x1, float y1, float u0, float v0, float u1, float v1, int argb) {
		if (argb >>> 24 == 0) {
			return;
		}
		if (count == colours.length) {
			corners = Arrays.copyOf(corners, corners.length * 2);
			colours = Arrays.copyOf(colours, colours.length * 2);
		}
		float[] quad = {x0, y0, x1, y1, u0, v0, u1, v1};
		System.arraycopy(quad, 0, corners, count * FLOATS, FLOATS);
		colours[count++] = argb;
	}

	public void draw(GuiGraphicsExtractor graphics) {
		draw(graphics, null);
	}

	/** Shows only what falls into the clip, given in interface units. */
	public void draw(GuiGraphicsExtractor graphics, @Nullable ScreenRectangle clip) {
		if (count == 0) {
			return;
		}
		float left = Float.MAX_VALUE;
		float top = Float.MAX_VALUE;
		float right = -Float.MAX_VALUE;
		float bottom = -Float.MAX_VALUE;
		for (int i = 0; i < count * FLOATS; i += FLOATS) {
			left = Math.min(left, corners[i]);
			top = Math.min(top, corners[i + 1]);
			right = Math.max(right, corners[i + 2]);
			bottom = Math.max(bottom, corners[i + 3]);
		}
		Matrix3x2f pose = new Matrix3x2f(graphics.pose()).scale(1f / Minecraft.getInstance().getWindow().getGuiScale());
		ScreenRectangle window = new ScreenRectangle(0, 0, graphics.guiWidth(), graphics.guiHeight());
		int x = (int) Math.floor(left);
		int y = (int) Math.floor(top);
		ScreenRectangle bounds = new ScreenRectangle(x, y, (int) Math.ceil(right) - x, (int) Math.ceil(bottom) - y)
				.transformMaxBounds(pose).intersection(clip == null ? window : clip);
		if (bounds != null) {
			graphics.guiRenderState.addGuiElement(new Element(this, pose, bounds, clip));
		}
	}

	private record Element(Quads quads, Matrix3x2f pose, ScreenRectangle bounds, @Nullable ScreenRectangle clip) implements GuiElementRenderState {
		@Override
		public void buildVertices(VertexConsumer out) {
			float[] c = quads.corners;
			for (int i = 0; i < quads.count; i++) {
				int at = i * FLOATS;
				vertex(out, c[at], c[at + 1], c[at + 4], c[at + 5], quads.colours[i]);
				vertex(out, c[at], c[at + 3], c[at + 4], c[at + 7], quads.colours[i]);
				vertex(out, c[at + 2], c[at + 3], c[at + 6], c[at + 7], quads.colours[i]);
				vertex(out, c[at + 2], c[at + 1], c[at + 6], c[at + 5], quads.colours[i]);
			}
		}

		private void vertex(VertexConsumer out, float x, float y, float u, float v, int argb) {
			VertexConsumer vertex = out.addVertexWith2DPose(pose, x, y);
			if (quads.picture != null) {
				vertex.setUv(u, v);
			}
			vertex.setColor(argb);
		}

		@Override
		public GuiPipeline pipeline() {
			return quads.picture == null ? GuiPipeline.DEFAULT : GuiPipeline.TEXTURED;
		}

		@Override
		public TextureSetup textureSetup() {
			return quads.picture == null ? TextureSetup.noTexture() : quads.picture.setup;
		}

		@Override
		public @Nullable ScreenRectangle scissorArea() {
			return clip;
		}
	}
}
