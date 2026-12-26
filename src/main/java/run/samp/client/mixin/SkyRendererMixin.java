package run.samp.client.mixin;

import net.minecraft.client.renderer.SkyRenderer;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import run.samp.client.Samp;
import run.samp.client.render.Atmosphere;
import run.samp.client.render.MapRenderer;

/** The smooth world has a round sun of the effects; over the cubes stands the square one of Minecraft, behind clouds in bad weather. */
@Mixin(SkyRenderer.class)
abstract class SkyRendererMixin {
	@Inject(method = "renderSun", at = @At("HEAD"), cancellable = true)
	private void sampworld$sun(CallbackInfo call) {
		if (Samp.session() != null && Atmosphere.on() && !MapRenderer.cubic()) {
			call.cancel();
		}
	}

	@ModifyVariable(method = {"renderSun", "renderMoon", "renderStars"}, at = @At("HEAD"), argsOnly = true, ordinal = 0)
	private float sampworld$clouds(float brightness) {
		return Samp.session() == null ? brightness : brightness * (1 - Samp.session().sky().grey());
	}
}
