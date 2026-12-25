package run.samp.client.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.multiplayer.ServerData;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import run.samp.client.ui.NickScreen;
import run.samp.net.query.Query;

@Mixin(JoinMultiplayerScreen.class)
abstract class JoinMultiplayerScreenMixin {
	@Inject(method = "join", at = @At("HEAD"), cancellable = true)
	private void sampworld$join(ServerData data, CallbackInfo call) {
		if (Query.isSamp(data.ip)) {
			call.cancel();
			Minecraft.getInstance().gui.setScreen(new NickScreen((Screen) (Object) this, data.ip));
		}
	}
}
