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
import run.samp.client.ui.Notice;
import run.samp.client.ui.Words;
import run.samp.client.ui.hud.Board;

@Mixin(VideoSettingsScreen.class)
abstract class VideoSettingsScreenMixin {
	/** The look of San Andreas stands first among the settings of the picture. */
	@Inject(method = "displayOptions", at = @At("RETURN"), cancellable = true)
	private static void sampworld$graphics(Options options, CallbackInfoReturnable<OptionInstance<?>[]> callback) {
		OptionInstance<?>[] old = callback.getReturnValue();
		OptionInstance<?>[] all = Arrays.copyOf(old, old.length + 2);
		System.arraycopy(old, 0, all, 2, old.length);
		all[0] = OptionInstance.createBoolean("sampworld.graphics", OptionInstance.cachedConstantTooltip(Component.translatable("sampworld.graphics.tooltip")),
				(caption, cubes) -> Component.translatable(cubes ? "sampworld.graphics.cubes" : "sampworld.graphics.gta"), MapRenderer.cubic(), cubes -> {
					MapRenderer.cubic(cubes);
					Notice.show(Notice.Kind.PICTURE, Words.of("graphics"), Words.of(cubes ? "graphics.cubes" : "graphics.gta"));
				});
		all[1] = OptionInstance.createBoolean("sampworld.boards", OptionInstance.cachedConstantTooltip(Component.translatable("sampworld.boards.tooltip")),
				Board.on(), Board::on);
		callback.setReturnValue(all);
	}
}
