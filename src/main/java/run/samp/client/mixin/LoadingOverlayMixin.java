package run.samp.client.mixin;

import java.util.function.IntSupplier;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.screens.LoadingOverlay;
import net.minecraft.resources.Identifier;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import run.samp.client.ui.LoadingArt;

@Mixin(LoadingOverlay.class)
abstract class LoadingOverlayMixin {
	@Shadow
	private float currentProgress;

	/** The red ground would shine through while the picture fades. */
	@WrapOperation(method = "extractRenderState", at = @At(value = "INVOKE", target = "Ljava/util/function/IntSupplier;getAsInt()I"))
	private int sampworld$ground(IntSupplier colour, Operation<Integer> original) {
		return LoadingArt.wanted() ? 0xFF000000 : original.call(colour);
	}

	/** The two halves of the logo; the first gives way to the picture of the game, the second to nothing. */
	@WrapOperation(method = "extractRenderState", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;blit(Lnet/minecraft/client/gui/GuiPipeline;Lnet/minecraft/resources/Identifier;IIFFIIIIIII)V"))
	private void sampworld$art(GuiGraphicsExtractor graphics, GuiPipeline pipeline, Identifier texture, int x, int y, float u, float v, int width,
			int height, int uWidth, int vHeight, int textureWidth, int textureHeight, int colour, Operation<Void> original) {
		if (!LoadingArt.wanted()) {
			original.call(graphics, pipeline, texture, x, y, u, v, width, height, uWidth, vHeight, textureWidth, textureHeight, colour);
		} else if (u < 0) {
			LoadingArt.draw(graphics, (colour >>> 24) / 255f, currentProgress, null);
		}
	}

	@Inject(method = "extractProgressBar", at = @At("HEAD"), cancellable = true)
	private void sampworld$ownBar(CallbackInfo callback) {
		if (LoadingArt.wanted()) {
			callback.cancel();
		}
	}
}
