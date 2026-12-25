package run.samp.client.mixin;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import run.samp.client.Samp;
import run.samp.client.session.Session;

@Mixin(Entity.class)
abstract class EntityMixin {
	/** The world has no blocks: the player walks on the collision of the game. */
	@Inject(method = "collide(Lnet/minecraft/world/phys/Vec3;)Lnet/minecraft/world/phys/Vec3;", at = @At("HEAD"), cancellable = true)
	private void sampworld$collide(Vec3 movement, CallbackInfoReturnable<Vec3> result) {
		Session session = Samp.session();
		Vec3 moved = session == null ? null : session.collide((Entity) (Object) this, movement);
		if (moved != null) {
			result.setReturnValue(moved);
		}
	}
}
