package run.samp.client.mixin;

import java.util.Arrays;

import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import net.minecraft.client.gui.screens.options.VideoSettingsScreen;
import net.minecraft.network.chat.Component;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import run.samp.client.render.MapRenderer;

@Mixin(VideoSettingsScreen.class)
abstract class VideoSettingsScreenMixin {
	/** The look of San Andreas stands first among the settings of the picture. */
	@Inject(method = "displayOptions", at = @At("RETURN"), cancellable = true)
	private static void sampworld$graphics(Options options, CallbackInfoReturnable<OptionInstance<?>[]> callback) {
		OptionInstance<?>[] old = callback.getReturnValue();
		OptionInstance<?>[] all = Arrays.copyOf(old, old.length + 1);
		System.arraycopy(old, 0, all, 1, old.length);
		all[0] = OptionInstance.createBoolean("sampworld.graphics", OptionInstance.cachedConstantTooltip(Component.translatable("sampworld.graphics.tooltip")),
				(caption, cubes) -> Component.translatable(cubes ? "sampworld.graphics.cubes" : "sampworld.graphics.gta"), MapRenderer.cubic(), MapRenderer::cubic);
		callback.setReturnValue(all);
	}
}
