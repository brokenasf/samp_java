package run.samp.client.mixin;

import com.mojang.blaze3d.vertex.PoseStack;

import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** The place of a body in the world, as Minecraft turns it before drawing. */
@Mixin(LivingEntityRenderer.class)
public interface LivingEntityRendererInvoker {
	@Invoker("setupRotations")
	void sampworld$turn(LivingEntityRenderState state, PoseStack pose, float bodyRot, float scale);

	@Invoker("scale")
	void sampworld$scale(LivingEntityRenderState state, PoseStack pose);
}
