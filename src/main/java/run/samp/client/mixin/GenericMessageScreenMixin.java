package run.samp.client.mixin;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.GenericMessageScreen;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import run.samp.client.Samp;
import run.samp.client.ui.LoadingArt;

@Mixin(GenericMessageScreen.class)
abstract class GenericMessageScreenMixin {
	/** The line of the screen itself is drawn over the picture. */
	@Inject(method = "extractBackground", at = @At("HEAD"), cancellable = true)
	private void sampworld$art(GuiGraphicsExtractor graphics, CallbackInfo callback) {
		if (Samp.joining() && LoadingArt.wanted()) {
			LoadingArt.draw(graphics, 1, -1, null);
			callback.cancel();
		}
	}
}
