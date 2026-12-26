package run.samp.gta.vehicle;

import java.util.ArrayList;
import java.util.List;

import org.joml.Vector3d;

import run.samp.gta.map.Collision;
import run.samp.gta.map.Matter;

/** A thing that has been torn out or broken off: it falls, bounces and comes to rest, CObject::ProcessControl, 0x5A2130. */
public final class Thing extends Body {
	/** Below this speed of moving and turning for ten steps it lies still, 0x5A23CA. */
	private static final double SLEEPY = 0.003;
	private static final int YAWNS = 10;
	/** Largest ball put into the corners of a collision that has none of its own. */
	private static final float CORNER = 0.15f;

	private final double air;
	private final Vector3d lately = new Vector3d();
	private final Vector3d latelyTurned = new Vector3d();
	private int yawns;

	public Thing(Matter matter, Collision collision) {
		super(matter.mass(), Math.max(1, matter.turn()), matter.elastic(), collision.spheres.length > 0 ? collision.spheres : corners(collision.box));
		air = matter.air();
	}

	/** Balls in the corners, in the middles of the edges and of the box. */
	private static float[] corners(float[] box) {
		float r = CORNER;
		for (int i = 0; i < 3; i++) {
			r = Math.min(r, Math.max(0.02f, (box[3 + i] - box[i]) / 2));
		}
		List<Float> balls = new ArrayList<>();
		for (int i = 0; i < 27; i++) {
			int[] part = {i % 3, i / 3 % 3, i / 9};
			for (int c = 0; c < 3; c++) {
				float middle = (box[c] + box[3 + c]) / 2;
				balls.add(part[c] == 1 ? middle : part[c] == 0 ? Math.min(middle, box[c] + r) : Math.max(middle, box[3 + c] - r));
			}
			balls.add(r);
		}
		float[] all = new float[balls.size()];
		for (int i = 0; i < all.length; i++) {
			all[i] = balls.get(i);
		}
		return all;
	}

	@Override
	void air(double time) {
		double left = Math.pow(air, time);
		velocity.mul(left);
		spin.mul(left);
	}

	/** One step; true when it has come to rest. */
	public boolean step(double time, Around around) {
		lately.add(velocity).mul(0.5);
		latelyTurned.add(spin).mul(0.5);
		boolean calm = lately.length() < SLEEPY * time && latelyTurned.length() < SLEEPY * time;
		yawns = calm ? yawns + 1 : 0;
		if (yawns > YAWNS) {
			velocity.zero();
			spin.zero();
			return true;
		}
		fall(time);
		advance(time, around);
		return false;
	}

	/** A blow at a point of the world. */
	public void hit(Vector3d force, Vector3d point) {
		push(force, new Vector3d(point).sub(place));
		yawns = 0;
	}

	/** 1 while it stands upright, 0 when it lies. */
	public double upright() {
		return over.z;
	}
}
