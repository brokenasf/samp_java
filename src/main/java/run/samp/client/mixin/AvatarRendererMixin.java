package run.samp.client.mixin;

import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.world.entity.Avatar;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import run.samp.client.Samp;
import run.samp.client.session.Session;
import run.samp.client.world.Acting;
import run.samp.client.world.People;

@Mixin(AvatarRenderer.class)
abstract class AvatarRendererMixin {
	/** The pose is taken once here, because the model is set up again for every layer. */
	@Inject(method = "extractRenderState(Lnet/minecraft/world/entity/Avatar;Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;F)V",
			at = @At("TAIL"))
	private void sampworld$perform(Avatar entity, AvatarRenderState state, float partialTicks, CallbackInfo call) {
		Session session = Samp.session();
		People.Person person = session == null ? null : session.person(entity);
		if (person == null) {
			return;
		}
		if (session.isLocal(entity) && session.embodied()) {
			state.setData(People.HEADLESS, true);
		}
		if (!person.costume.empty()) {
			state.setData(People.COSTUME, person.costume);
		}
		Acting.Frame frame = state.isPassenger ? session.people().seated(person, partialTicks) : person.acting.frame();
		if (!state.isPassenger && person.costume.stance != null && (frame == null || person.acting.plain())) {
			Acting.Frame armed = person.costume.stance.frame(state.xRot);
			frame = armed == null ? frame : frame == null || armed.legs() ? armed : armed.over(frame);
		}
		if (frame != null) {
			state.setData(People.FRAME, frame);
			state.isCrouching &= !frame.legs();
		}
	}
}
