package run.samp.client.mixin;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.LevelLoadingScreen;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import run.samp.client.Samp;
import run.samp.client.ui.LoadingArt;
import run.samp.client.ui.Words;

@Mixin(LevelLoadingScreen.class)
abstract class LevelLoadingScreenMixin {
	@Shadow
	private float smoothedProgress;

	@Inject(method = "extractRenderState", at = @At("HEAD"), cancellable = true)
	private void sampworld$art(GuiGraphicsExtractor graphics, CallbackInfo callback) {
		if (Samp.joining() && LoadingArt.wanted()) {
			LoadingArt.draw(graphics, 1, smoothedProgress, Words.of("loading"));
			callback.cancel();
		}
	}

	@Inject(method = "extractBackground", at = @At("HEAD"), cancellable = true)
	private void sampworld$noPanorama(GuiGraphicsExtractor graphics, CallbackInfo callback) {
		if (Samp.joining() && LoadingArt.wanted()) {
			callback.cancel();
		}
	}
}
