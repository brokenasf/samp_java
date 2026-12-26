package run.samp.client.world.people;

import net.minecraft.world.phys.Vec3;

import org.jspecify.annotations.Nullable;

import run.samp.client.world.SampPlayer;
import run.samp.gta.anim.Animation;

/** A clip that carries the body by its own way until it ends: the skid after a sprint, the roll and the landings. */
final class Drive {
	private @Nullable Animation clip;
	private Gait gait = Gait.STAND;
	private float rate;
	private float at;
	/** The clip also goes to the side; the original takes that way only of some, by their flag 0x80. */
	private boolean aside;

	void begin(Gait next, @Nullable Animation animation, float speed) {
		gait = next;
		clip = animation;
		rate = speed;
		at = 0;
		aside = next == Gait.ROLL_LEFT || next == Gait.ROLL_RIGHT;
	}

	boolean active() {
		return clip != null;
	}

	Gait gait() {
		return gait;
	}

	void stop() {
		clip = null;
	}

	/** The way of the next tick along the ground for a body turned by yaw. */
	Vec3 way(float yaw) {
		float next = Math.min(at + rate / SampPlayer.TICKS, clip.duration);
		float[] a = clip.root(at);
		float[] b = clip.root(next);
		at = next;
		return new Vec3(aside ? a[0] - b[0] : 0, 0, b[1] - a[1]).yRot((float) -Math.toRadians(yaw));
	}

	/** After the tick. */
	boolean over() {
		return at >= clip.duration;
	}
}
