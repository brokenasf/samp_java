package run.samp.client.mixin;

import com.mojang.blaze3d.pipeline.RenderTarget;

import net.minecraft.client.renderer.GameRenderer;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import run.samp.client.Samp;
import run.samp.client.session.Session;

@Mixin(GameRenderer.class)
abstract class GameRendererMixin {
	@Shadow
	@Final
	private RenderTarget mainRenderTarget;

	@Inject(method = "renderLevel", at = @At("TAIL"))
	private void sampworld$grade(CallbackInfo call) {
		if (Samp.session() != null) {
			Samp.session().grade(mainRenderTarget);
		}
	}

	/** A camera away from the eyes shows no hand. */
	@Inject(method = "renderItemInHand", at = @At("HEAD"), cancellable = true)
	private void sampworld$hideHand(CallbackInfo call) {
		Session session = Samp.session();
		if (session != null && session.view(1) != null) {
			call.cancel();
		}
	}
}
