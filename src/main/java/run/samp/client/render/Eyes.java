package run.samp.client.render;

import com.mojang.blaze3d.vertex.PoseStack;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.world.phys.Vec3;

import org.joml.Vector3f;

import run.samp.client.mixin.LivingEntityRendererInvoker;

/** Finds the eyes of a figure in the pose in which it is drawn. */
public final class Eyes {
	/** Between the eyes, in the front of the head: right, down and back from the neck, in metres of the model. */
	private static final Vector3f FACE = new Vector3f(0, -4.5f / 16, -3.2f / 16);

	private Eyes() {
	}

	/** Puts the stack into the space of the model and poses the model. */
	@SuppressWarnings("unchecked")
	static AvatarRenderer<AbstractClientPlayer> pose(AvatarRenderer<?> any, AbstractClientPlayer player, float partial, Vec3 origin, PoseStack pose) {
		AvatarRenderer<AbstractClientPlayer> body = (AvatarRenderer<AbstractClientPlayer>) any;
		AvatarRenderState state = body.createRenderState(player, partial);
		LivingEntityRendererInvoker renderer = (LivingEntityRendererInvoker) body;
		Vec3 at = new Vec3(state.x, state.y, state.z).add(body.getRenderOffset(state)).subtract(origin);
		pose.translate(at.x, at.y, at.z);
		pose.scale(state.scale, state.scale, state.scale);
		renderer.sampworld$turn(state, pose, state.bodyRot, state.scale);
		pose.scale(-1, -1, 1);
		renderer.sampworld$scale(state, pose);
		pose.translate(0, -1.501f, 0);
		body.getModel().setupAnim(state);
		return body;
	}

	/** The place in the world from which the figure looks. */
	public static Vec3 place(AbstractClientPlayer player, float partial) {
		Vec3 origin = player.getPosition(partial);
		PoseStack pose = new PoseStack();
		var found = Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(player);
		if (!(found instanceof AvatarRenderer<?> any)) {
			return player.getEyePosition(partial);
		}
		var body = pose(any, player, partial, origin, pose);
		body.getModel().root().translateAndRotate(pose);
		body.getModel().head.translateAndRotate(pose);
		return origin.add(new Vec3(pose.last().pose().transformPosition(new Vector3f(FACE))));
	}
}
