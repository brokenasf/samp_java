package run.samp.client.mixin;

import net.minecraft.world.attribute.EnvironmentAttribute;
import net.minecraft.world.attribute.EnvironmentAttributeProbe;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import run.samp.client.Samp;

/** The sky, the fog and the clouds take the colours of the weather of the server. */
@Mixin(EnvironmentAttributeProbe.class)
abstract class EnvironmentMixin {
	@Inject(method = "getValue", at = @At("RETURN"), cancellable = true)
	private void sampworld$weather(EnvironmentAttribute<?> attribute, float partialTicks, CallbackInfoReturnable<Object> result) {
		if (Samp.session() != null) {
			Object value = Samp.session().sky().attribute(attribute, result.getReturnValue());
			if (value != null) {
				result.setReturnValue(value);
			}
		}
	}
}
