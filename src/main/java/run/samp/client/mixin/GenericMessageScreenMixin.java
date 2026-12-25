package run.samp.client.mixin;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.GenericMessageScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import run.samp.client.Samp;
import run.samp.client.ui.LoadingArt;

@Mixin(GenericMessageScreen.class)
abstract class GenericMessageScreenMixin extends Screen {
	private GenericMessageScreenMixin(Component title) {
		super(title);
	}

	/** The box in the middle would hide the picture; its text goes into the corner. */
	@Inject(method = "init", at = @At("TAIL"))
	private void sampworld$noBox(CallbackInfo callback) {
		if (Samp.joining() && LoadingArt.wanted()) {
			clearWidgets();
		}
	}

	@Inject(method = "extractBackground", at = @At("HEAD"), cancellable = true)
	private void sampworld$art(GuiGraphicsExtractor graphics, CallbackInfo callback) {
		if (Samp.joining() && LoadingArt.wanted()) {
			LoadingArt.draw(graphics, 1, -1, title.getString());
			callback.cancel();
		}
	}
}
