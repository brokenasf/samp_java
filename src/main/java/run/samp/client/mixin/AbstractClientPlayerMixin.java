package run.samp.client.mixin;

import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.entity.player.PlayerSkin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import run.samp.client.Samp;
import run.samp.client.session.Session;

@Mixin(AbstractClientPlayer.class)
abstract class AbstractClientPlayerMixin {
	/** Everyone on a server looks like the ped of the game chosen for them. */
	@Inject(method = "getSkin", at = @At("HEAD"), cancellable = true)
	private void sampworld$ped(CallbackInfoReturnable<PlayerSkin> result) {
		Session session = Samp.session();
		PlayerSkin skin = session == null ? null : session.skin((AbstractClientPlayer) (Object) this);
		if (skin != null) {
			result.setReturnValue(skin);
		}
	}
}
