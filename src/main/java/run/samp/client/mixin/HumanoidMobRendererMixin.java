package run.samp.client.mixin;

import net.minecraft.client.renderer.entity.HumanoidMobRenderer;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.world.entity.LivingEntity;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import run.samp.client.Samp;
import run.samp.client.session.Session;
import run.samp.client.world.SampPlayer;

@Mixin(HumanoidMobRenderer.class)
abstract class HumanoidMobRendererMixin {
	/** People sit in vehicles that Minecraft knows nothing about. */
	@Inject(method = "extractHumanoidRenderState", at = @At("TAIL"))
	private static void sampworld$sit(LivingEntity entity, HumanoidRenderState state, float partialTicks, ItemModelResolver items, CallbackInfo call) {
		Session session = Samp.session();
		if (session != null && session.isLocal(entity) && session.riding() || entity instanceof SampPlayer player && player.sits()) {
			state.isPassenger = true;
		}
	}
}
