package run.samp.client.world.combat;

import com.mojang.blaze3d.vertex.PoseStack;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.resources.Identifier;

import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;

/** Arms of the own player before the eyes: they hold the weapon or box. Points are to the right, up and back from the eyes, in metres. */
public final class Hands {
	/** Where the hands are with nothing in them, and how far a blow reaches. */
	private static final Vector3f RIGHT_FIST = new Vector3f(0.3f, -0.3f, -0.55f);
	private static final Vector3f LEFT_FIST = new Vector3f(-0.3f, -0.32f, -0.5f);
	/** Beside the face, as with a telephone. */
	private static final Vector3f EAR = new Vector3f(0.36f, -0.1f, -0.42f);
	private static final Vector3f BLOW = new Vector3f(0.02f, -0.08f, -0.95f);
	private static final Vector3f RIGHT_SHOULDER = new Vector3f(0.5f, -0.75f, 0.2f);
	private static final Vector3f LEFT_SHOULDER = new Vector3f(-0.5f, -0.75f, 0.1f);
	private static final float SCALE = 0.62f;
	/** The middle of the lower end of the arm in the model, in its units. */
	private static final Vector3f RIGHT_END = new Vector3f(-6 / 16f, 12 / 16f, 0);
	private static final Vector3f LEFT_END = new Vector3f(6 / 16f, 12 / 16f, 0);
	/** Hands are drawn with this field of view, whatever the world is seen with. */
	private static final double FIELD = Math.toRadians(70);

	private Hands() {
	}

	/** Where the weapon is held. An aimed one comes to the middle, a shot kicks it, a blow swings it. */
	static Vector3f grip(boolean aimed, float kick, float swing) {
		return new Vector3f((aimed ? 0.1f : 0.2f) - 0.12f * swing, -0.22f + 0.05f * swing, -(aimed ? 0.38f : 0.42f) + 0.05f * kick - 0.2f * swing);
	}

	/**
	 * Draws both arms, or only the right one when the left has nothing to hold.
	 *
	 * @param sway movement that the arms share with the weapon
	 * @param weapon where the weapon is held, or null for the fists
	 * @param support how far along the barrel the left hand is, or zero when it is free
	 * @param twin the left hand holds a weapon of its own
	 * @param blow from 0 to 1 and back while a fist strikes
	 * @param raised the right hand is at the ear or the mouth in a clip of the arms
	 * @return where the right hand has come out, as the world would show it
	 */
	static Vector3f submit(SubmitNodeCollector collector, AvatarRenderState state, Matrix4f sway, @Nullable Vector3f weapon, float support, boolean twin, float blow, boolean left, boolean raised) {
		Minecraft client = Minecraft.getInstance();
		PoseStack pose = new PoseStack();
		pose.mulPose(new Matrix4f().rotation(client.gameRenderer.mainCamera().rotation()));
		AvatarRenderer<?> renderer = client.getEntityRenderDispatcher().getRenderer(state);
		Identifier skin = state.skin.body().texturePath();
		Vector3f right = weapon != null ? new Vector3f(weapon) : raised ? new Vector3f(EAR) : new Vector3f(RIGHT_FIST).lerp(BLOW, left ? 0 : blow);
		pose.pushPose();
		place(pose, sway, RIGHT_SHOULDER, right, RIGHT_END);
		Vector3f drawn = pose.last().pose().transformPosition(new Vector3f(RIGHT_END));
		renderer.submitRightHand(pose, collector, state.lightCoords, skin, state.showRightSleeve);
		pose.popPose();
		if (weapon == null || twin || support > 0) {
			Vector3f other = weapon == null ? new Vector3f(LEFT_FIST).lerp(BLOW, left ? blow : 0) 
					: twin ? new Vector3f(-weapon.x, weapon.y, weapon.z) : new Vector3f(weapon).add(-0.03f, 0, -support);
			pose.pushPose();
			place(pose, sway, LEFT_SHOULDER, other, LEFT_END);
			renderer.submitLeftHand(pose, collector, state.lightCoords, skin, state.showLeftSleeve);
			pose.popPose();
		}
		new Matrix4f().rotation(client.gameRenderer.mainCamera().rotation()).invert().transformPosition(drawn);
		return drawn.div(wide(), wide(), 1);
	}

	/** Things before the eyes are drawn with another field of view than the world. */
	private static float wide() {
		double world = Math.toRadians(Minecraft.getInstance().gameRenderer.mainCamera().getFov());
		return (float) (Math.tan(FIELD / 2) / Math.tan(world / 2));
	}

	/** Lays the arm from the shoulder to the hand. */
	private static void place(PoseStack pose, Matrix4f sway, Vector3f shoulder, Vector3f hand, Vector3f end) {
		Vector3f to = sway.transformPosition(new Vector3f(hand)).mul(wide(), wide(), 1);
		Vector3f way = new Vector3f(to).sub(sway.transformPosition(new Vector3f(shoulder))).normalize();
		pose.mulPose(new Matrix4f().translate(to).rotate(new Quaternionf().rotationTo(new Vector3f(0, 1, 0), way)).scale(SCALE)
				.translate(-end.x, -end.y, -end.z));
	}
}
