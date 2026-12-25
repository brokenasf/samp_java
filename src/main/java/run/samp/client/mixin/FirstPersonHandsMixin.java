package run.samp.client.mixin;

import com.mojang.blaze3d.vertex.PoseStack;

import net.minecraft.client.renderer.FirstPersonHandsAndItemsRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.FirstPersonHandsAndItemsRenderState;
import net.minecraft.client.renderer.state.level.PlayerRenderState;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import run.samp.client.Samp;
import run.samp.client.session.Session;

@Mixin(FirstPersonHandsAndItemsRenderer.class)
abstract class FirstPersonHandsMixin {
	/** The hands hold the weapon of the game instead of an item of Minecraft. */
	@Inject(method = "submitHandsWithItems", at = @At("HEAD"), cancellable = true)
	private void sampworld$hold(float partialTicks, PoseStack pose, SubmitNodeCollector collector, PlayerRenderState player,
			FirstPersonHandsAndItemsRenderState state, CallbackInfo call) {
		Session session = Samp.session();
		if (session != null) {
			if (player.avatarRenderState != null) {
				session.combat().hands(collector, player.avatarRenderState);
			}
			call.cancel();
		}
	}
}
