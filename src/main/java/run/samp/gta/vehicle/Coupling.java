package run.samp.gta.vehicle;

import org.joml.Vector3d;

/**
 * The joint between a vehicle and what it tows: CVehicle::UpdateTractorLink, 0x6E0050, and CVehicle::UpdateTrailerLink, 0x6DFC70, called
 * by the towed one at the end of its control, 0x6B3260. Both ends take over the speed of each other, then what is left between them is drawn in.
 */
public final class Coupling {
	private static final double APART = 0.7;
	/** Cosine between the noses at which the hitch breaks. */
	private static final double FOLDED = -0.3;

	private Coupling() {
	}

	/** bar: on the vehicle ahead, hitch: on the one behind, both in the axes of their vehicle. False when the hitch has broken. */
	public static boolean pull(Chassis ahead, Vector3d bar, Chassis behind, Vector3d hitch, double time) {
		if (ahead.velocity.lengthSquared() > 0 || behind.velocity.lengthSquared() > 0.01) {
			push(ahead, bar, behind, hitch, 0.5 * (1 - ahead.mass / (ahead.mass + behind.mass)), 0, true);
		}
		if (broken(ahead, bar, behind, hitch, time)) {
			return false;
		}
		push(ahead, bar, behind, hitch, 1, 0, false);
		if (ahead.velocity.lengthSquared() > 0 || behind.velocity.lengthSquared() > 0.01) {
			push(ahead, bar, behind, hitch, 0, 0.1 / Math.max(1, time), true);
		}
		push(ahead, bar, behind, hitch, 0, 0.3 / Math.max(1, time), false);
		return true;
	}

	private static boolean broken(Chassis ahead, Vector3d bar, Chassis behind, Vector3d hitch, double time) {
		Vector3d gap = ahead.whole(bar).add(ahead.place).sub(behind.whole(hitch)).sub(behind.place);
		return gap.length() > Math.max(time, APART) || ahead.nose.dot(behind.nose) < FOLDED || ahead.over.dot(behind.over) < 0;
	}

	/** Moves one end by a part of the difference of the speeds or of the places. */
	private static void push(Chassis ahead, Vector3d bar, Chassis behind, Vector3d hitch, double speed, double place, boolean first) {
		Vector3d one = ahead.whole(bar);
		Vector3d two = behind.whole(hitch);
		Vector3d change = speed > 0 ? behind.speed(two).sub(ahead.speed(one)).mul(speed)
				: new Vector3d(two).add(behind.place).sub(one).sub(ahead.place).mul(place);
		Chassis moved = first ? ahead : behind;
		Vector3d point = first ? one : two;
		if (!first) {
			change.negate();
		}
		if (behind.flat()) {
			change.fma(-change.dot(behind.over), behind.over);
		}
		double size = change.length();
		if (size > 0) {
			moved.push(change.mul(moved.weight(point, new Vector3d(change).div(size))), point);
		}
	}
}
