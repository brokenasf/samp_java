package run.samp.client.mixin;

import net.minecraft.client.renderer.SkyRenderer;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import run.samp.client.Samp;
import run.samp.client.render.Atmosphere;

/** The effects draw a round sun of their own. */
@Mixin(SkyRenderer.class)
abstract class SkyRendererMixin {
	@Inject(method = "renderSun", at = @At("HEAD"), cancellable = true)
	private void sampworld$sun(CallbackInfo call) {
		if (Samp.session() != null && Atmosphere.on()) {
			call.cancel();
		}
	}
}
