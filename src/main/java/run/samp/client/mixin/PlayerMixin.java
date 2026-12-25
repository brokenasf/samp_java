package run.samp.client.mixin;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import run.samp.client.Samp;
import run.samp.client.session.Session;

@Mixin(Player.class)
abstract class PlayerMixin {
	/** Without blocks every place looks like an edge to a crouching player. */
	@Inject(method = "maybeBackOffFromEdge", at = @At("HEAD"), cancellable = true)
	private void sampworld$ignoreEdges(Vec3 delta, MoverType type, CallbackInfoReturnable<Vec3> result) {
		Session session = Samp.session();
		if (session != null && session.isLocal((Entity) (Object) this)) {
			result.setReturnValue(delta);
		}
	}
}
