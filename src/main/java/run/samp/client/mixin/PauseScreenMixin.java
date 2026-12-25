package run.samp.client.mixin;

import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import run.samp.client.Samp;
import run.samp.client.ui.Words;

@Mixin(PauseScreen.class)
abstract class PauseScreenMixin extends Screen {
	private PauseScreenMixin(Component title) {
		super(title);
	}

	/** The map of the game opens from the pause menu, as in the original. */
	@Inject(method = "init", at = @At("TAIL"))
	private void sampworld$map(CallbackInfo callback) {
		if (Samp.session() != null) {
			addRenderableWidget(Button.builder(Component.literal(Words.of("map")), button -> Samp.session().openMap(this)).bounds(width / 2 - 102, 12, 204, 20).build());
		}
	}
}
