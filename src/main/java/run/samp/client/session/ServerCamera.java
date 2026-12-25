package run.samp.client.session;

import net.minecraft.util.Util;
import net.minecraft.world.phys.Vec3;

import org.jspecify.annotations.Nullable;

import run.samp.client.world.SampObject;
import run.samp.gta.map.Transform;
import run.samp.net.message.HudMessages;

/** Camera placed by the server; absent while the player looks with their own eyes. */
public final class ServerCamera {
	/** Angles are in degrees, as Minecraft keeps them. */
	public record View(Vec3 position, float yaw, float pitch) {
		static View towards(Vec3 position, Vec3 target) {
			Vec3 way = target.subtract(position);
			return new View(position, (float) Math.toDegrees(Math.atan2(-way.x, way.z)),
					(float) -Math.toDegrees(Math.atan2(way.y, way.horizontalDistance())));
		}

		/** From behind the point, with the given angles. */
		public static View behind(Vec3 point, float yaw, float pitch, double distance) {
			return new View(point.subtract(Vec3.directionFromRotation(pitch, yaw).scale(distance)), yaw, pitch);
		}
	}

	private record Motion(Vec3 from, Vec3 to, long start, int time) {
		Vec3 now() {
			return time == 0 ? to : from.lerp(to, Math.clamp((Util.getMillis() - start) / (double) time, 0.0, 1.0));
		}
	}

	private @Nullable Motion position;
	private @Nullable Motion target;
	private @Nullable SampObject carrier;

	/** Game axes to Minecraft axes. */
	static Vec3 point(float x, float y, float z) {
		return new Vec3(x, z, -y);
	}

	private static Motion still(float[] at) {
		Vec3 point = point(at[0], at[1], at[2]);
		return new Motion(point, point, 0, 0);
	}

	void place(float[] at) {
		carrier = null;
		position = still(at);
	}

	void look(float[] at) {
		target = still(at);
	}

	void move(HudMessages.Motion motion) {
		if (motion.time() == 0) {
			return;
		}
		Motion started = new Motion(still(motion.from()).to, still(motion.to()).to, Util.getMillis(), motion.time());
		if (motion.moving()) {
			carrier = null;
			position = started;
		} else {
			target = started;
		}
	}

	void attach(SampObject object) {
		carrier = object;
	}

	void clear() {
		position = null;
		target = null;
		carrier = null;
	}

	/** Null when the server has not placed the camera. The arguments are the view of the player. */
	@Nullable View view(Vec3 eye, float yaw, float pitch) {
		if (position == null && target == null && carrier == null) {
			return null;
		}
		Vec3 at = eye;
		if (carrier != null) {
			Transform transform = carrier.placement.transform;
			at = point(transform.x, transform.y, transform.z);
		} else if (position != null) {
			at = position.now();
		}
		Vec3 aim = target == null ? at : target.now();
		return aim.distanceToSqr(at) < 1e-6 ? new View(at, yaw, pitch) : View.towards(at, aim);
	}
}
