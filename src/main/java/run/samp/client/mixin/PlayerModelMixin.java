package run.samp.client.mixin;

import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.util.Mth;

import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import run.samp.client.world.Acting;
import run.samp.client.world.Costume;
import run.samp.client.world.People;
import run.samp.gta.anim.Puppet;

@Mixin(PlayerModel.class)
abstract class PlayerModelMixin extends HumanoidModel<AvatarRenderState> {
	private PlayerModelMixin(ModelPart root) {
		super(root);
	}

	@Inject(method = "setupAnim(Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;)V", at = @At("TAIL"))
	private void sampworld$perform(AvatarRenderState state, CallbackInfo call) {
		head.visible = state.getData(People.HEADLESS) == null;
		ModelPart[] order = {head, body, rightArm, leftArm, rightLeg, leftLeg};
		Acting.Frame frame = state.getData(People.FRAME);
		if (frame != null) {
			// On a seat the head follows the camera.
			float turned = head.yRot;
			float raised = head.xRot;
			for (int i = 0; i < (frame.legs() ? order.length : Puppet.RIGHT_LEG); i++) {
				sampworld$blend(order[i], frame.parts(), i * Puppet.STRIDE, frame.weight());
			}
			if (state.isPassenger) {
				head.setRotation(raised, turned, 0);
			}
		}
		Costume costume = state.getData(People.COSTUME);
		if (costume != null) {
			costume.follow(order);
		}
	}

	@Unique
	private static void sampworld$blend(ModelPart part, float[] p, int at, float weight) {
		part.x = Mth.lerp(weight, part.x, p[at + Puppet.X]);
		part.y = Mth.lerp(weight, part.y, p[at + Puppet.Y]);
		part.z = Mth.lerp(weight, part.z, p[at + Puppet.Z]);
		part.yScale = Mth.lerp(weight, part.yScale, p[at + Puppet.LENGTH]);
		Quaternionf turn = new Quaternionf().rotationZYX(part.zRot, part.yRot, part.xRot)
				.slerp(new Quaternionf().rotationZYX(p[at + Puppet.Z_ROT], p[at + Puppet.Y_ROT], p[at + Puppet.X_ROT]), weight);
		Vector3f angles = new Matrix3f().rotation(turn).getEulerAnglesZYX(new Vector3f());
		part.setRotation(angles.x, angles.y, angles.z);
	}
}
