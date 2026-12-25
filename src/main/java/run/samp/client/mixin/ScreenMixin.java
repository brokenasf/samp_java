package run.samp.client.mixin;

import net.minecraft.client.gui.screens.Screen;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import run.samp.client.Samp;

@Mixin(Screen.class)
abstract class ScreenMixin {
	/** A server does not wait while a menu is open. */
	@Inject(method = "isPauseScreen", at = @At("HEAD"), cancellable = true)
	private void sampworld$neverPause(CallbackInfoReturnable<Boolean> result) {
		if (Samp.session() != null) {
			result.setReturnValue(false);
		}
	}
}
