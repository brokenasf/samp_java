package run.samp.client.ui.textdraw;

import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;

import org.joml.Matrix3x2f;
import org.jspecify.annotations.Nullable;

/** A convex polygon with one texture or colour; corners are x, y, u, v in window pixels. */
public record Patch(float[] corners, @Nullable Picture picture, int argb, Matrix3x2f pose, ScreenRectangle bounds,
		@Nullable ScreenRectangle scissorArea) implements GuiElementRenderState {
	private static final int FLOATS = 4;

	public static void draw(GuiGraphicsExtractor graphics, float[] corners, @Nullable Picture picture, int argb, @Nullable ScreenRectangle clip) {
		if (corners.length < 3 * FLOATS || argb >>> 24 == 0) {
			return;
		}
		Matrix3x2f pose = new Matrix3x2f(graphics.pose()).scale(1f / Minecraft.getInstance().getWindow().getGuiScale());
		ScreenRectangle window = clip != null ? clip : new ScreenRectangle(0, 0, graphics.guiWidth(), graphics.guiHeight());
		graphics.guiRenderState.addGuiElement(new Patch(corners, picture, argb, pose, window, clip));
	}

	@Override
	public void buildVertices(VertexConsumer out) {
		int last = corners.length / FLOATS - 1;
		// A fan of triangles, each given as a quad with a doubled corner; the order faces the viewer.
		for (int i = 1; i < last; i++) {
			vertex(out, 0);
			vertex(out, i + 1);
			vertex(out, i);
			vertex(out, i);
		}
	}

	private void vertex(VertexConsumer out, int index) {
		int at = index * FLOATS;
		VertexConsumer vertex = out.addVertexWith2DPose(pose, corners[at], corners[at + 1]);
		if (picture != null) {
			vertex.setUv(corners[at + 2], corners[at + 3]);
		}
		vertex.setColor(argb);
	}

	@Override
	public GuiPipeline pipeline() {
		return picture == null ? GuiPipeline.DEFAULT : GuiPipeline.TEXTURED;
	}

	@Override
	public TextureSetup textureSetup() {
		return picture == null ? TextureSetup.noTexture() : picture.setup;
	}
}
