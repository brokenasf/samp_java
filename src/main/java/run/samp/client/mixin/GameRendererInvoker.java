package run.samp.client.mixin;

import com.mojang.blaze3d.vertex.PoseStack;

import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** The shaking that Minecraft puts into the projection of the world. */
@Mixin(GameRenderer.class)
public interface GameRendererInvoker {
	@Invoker("bobHurt")
	void sampworld$bobHurt(CameraRenderState camera, PoseStack pose);

	@Invoker("bobView")
	void sampworld$bobView(CameraRenderState camera, PoseStack pose);
}
