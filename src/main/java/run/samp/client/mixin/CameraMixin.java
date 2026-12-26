package run.samp.client.mixin;

import net.minecraft.client.Camera;
import net.minecraft.world.phys.Vec3;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import run.samp.client.Samp;
import run.samp.client.session.ServerCamera;
import run.samp.client.session.Session;

@Mixin(Camera.class)
abstract class CameraMixin {
	@Shadow
	private boolean detached;

	@Shadow
	protected abstract void setRotation(float yRot, float xRot);

	@Shadow
	protected abstract void setPosition(Vec3 position);

	@Shadow
	public abstract Vec3 position();

	/** The scope of a rifle brings the world closer. */
	@Inject(method = "calculateFov", at = @At("RETURN"), cancellable = true)
	private void sampworld$zoom(float partialTicks, CallbackInfoReturnable<Float> result) {
		Session session = Samp.session();
		if (session != null && session.combat().scoped()) {
			result.setReturnValue(result.getReturnValue() / session.combat().zoom());
		}
	}

	/** Login, class selection and spectating look from where the server wants. */
	@Inject(method = "alignWithEntity", at = @At("TAIL"))
	private void sampworld$place(float partialTicks, CallbackInfo call) {
		Session session = Samp.session();
		ServerCamera.View view = session == null ? null : session.view(partialTicks);
		if (view != null) {
			detached = session.bodyVisible();
			setRotation(view.yaw(), view.pitch());
			setPosition(view.position());
		} else if (session != null) {
			setPosition(position().add(session.lift()).subtract(0, detached ? 0 : session.sunk(partialTicks), 0));
		}
	}
}
