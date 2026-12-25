package run.samp.client.mixin;

import net.minecraft.client.gui.components.CommandSuggestions;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import run.samp.client.Samp;

@Mixin(CommandSuggestions.class)
abstract class CommandSuggestionsMixin {
	/** The commands belong to the SA-MP server; Minecraft knows none of them and would call every one unknown, in red. */
	@Inject(method = "updateCommandInfo", at = @At("HEAD"), cancellable = true)
	private void sampworld$plain(CallbackInfo callback) {
		if (Samp.session() != null) {
			callback.cancel();
		}
	}
}
