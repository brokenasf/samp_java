package run.samp.gta.vehicle;

import org.joml.Vector3d;

/** A boat on flat water, after CVehicle::ProcessBoatControl, 0x6DBCE0, and cBuoyancy::ProcessBuoyancy, 0x6C3030, of the original game. */
public final class Hull extends Body {
	private static final double SCREW = 40;
	/** How full the hull is at nine points: rows from the stern to the bow; tables at 0x8D32CC, 0x8D3314, 0x8D3338 and 0x8D335C. */
	private static final double[][] SHAPES = {{0.75, 0.9, 0.75, 0.95, 1, 0.95, 0.4, 0.7, 0.4}, {0.55, 0.95, 0.55, 0.75, 1.1, 0.75, 0.3, 0.8, 0.3},
			{0.65, 0.85, 0.65, 0.85, 1.1, 0.85, 0.65, 0.95, 0.65}, {0.7, 0.9, 0.7, 0.95, 1, 0.95, 0.6, 0.7, 0.6}};

	private final Handling.Wheels h;
	private final Handling.Boat boat;
	private final double engine;
	private final double carries;
	private final double[] shape;
	/** Lowest corner of the collision, where the screw is measured from. */
	private final float[] corner;
	private final double[] low;
	private final double[] high;
	private double brake;

	private double lift;
	private double sunk;
	private final Vector3d middle = new Vector3d();

	Hull(Handling handling, Handling.Boat boat, int model, float[] low, float[] high) {
		super(handling, handling.wheels().centre()[2]);
		h = handling.wheels();
		this.boat = boat;
		engine = h.engine() * PASSED * ENGINE * (h.drive() == '4' ? 0.25 : 0.5);
		carries = handling.mass() * 0.8 / (handling.submerged() * 100);
		corner = low;
		// 0x6C2B90: the box that swims is not quite the box that collides.
		double[] change = switch (model) {
			case 446 -> new double[] {0.9, 0.9, 0, 3};
			case 452 -> new double[] {1.25, 0.83, 0, 3};
			case 453 -> new double[] {1, 0.9, 0, 0};
			case 454 -> new double[] {1.3, 0.82, 0.2, 0};
			case 472 -> new double[] {1.1, 0.9, 0.3, 2};
			case 473 -> new double[] {1.3, 0.9, 0.2, 2};
			case 484 -> new double[] {1.1, 0.9, 0, 1};
			case 493 -> new double[] {1, 0.9, 0, 3};
			case 595 -> new double[] {1.25, 0.8, 0.1, 3};
			default -> new double[] {1.05, 0.9, 0, 0};
		};
		this.high = new double[] {high[0], high[1] * change[0], high[2]};
		this.low = new double[] {low[0], low[1] * change[1], low[2] - change[2]};
		shape = SHAPES[(int) change[3]];
		for (int i = 0; i < 400; i++) {
			step(1, 0, 0, false, false);
			velocity.x = 0;
			velocity.y = 0;
		}
		start(0, 0);
	}

	@Override
	public void start(double across, double ahead) {
		velocity.set(across, ahead, 0);
		spin.zero();
		wheel = 0;
		brake = 0;
	}

	/** Height of the origin over the water. */
	public double height() {
		return height;
	}

	/** Nose up, in radians. */
	public double pitch() {
		return Math.asin(Math.clamp(nose.z, -1, 1));
	}

	public void step(double time, double pedal, double stick, boolean handbrake, boolean running) {
		// 0x6F0A10: there is no brake, only the screw turning back with less than a third of the force.
		brake += (Math.max(0, -pedal) - brake) * 0.1;
		if (brake < 0.05) {
			brake = 0;
			gas = Math.max(0, pedal);
		} else {
			gas = brake * -0.3;
		}
		if (!running) {
			gas = 0;
		}
		steer(stick, h.lock(), time);
		fall(time, 0, 0);
		swim(time);
		if (lift > 0) {
			velocity.z += lift / mass;
			boolean wet = lift > mass * 0.0008 * time;
			if (wet) {
				plane(time);
			}
			screw(time, handbrake);
			drift(time, handbrake);
			if (wet) {
				resist(time);
			}
			swing(time);
		}
		move(time);
	}

	/** 0x6C3030: the water carries the hull at nine points. */
	private void swim(double time) {
		lift = 0;
		sunk = 0;
		middle.zero();
		double halfX = (high[0] - low[0]) / 2;
		double halfY = (high[1] - low[1]) / 2;
		double tall = high[2] - low[2];
		double most = Math.max(tall / 2, Math.max(halfX, halfY));
		int wet = 0;
		for (int column = 0; column < 3; column++) {
			for (int row = 0; row < 3; row++) {
				double x = low[0] + column * halfX;
				double y = low[1] + row * halfY;
				double level = -height - right.z * x - nose.z * y;
				if (level < low[2]) {
					continue;
				}
				level = Math.min(level, high[2]);
				double full = shape[row * 3 + column];
				double deep = Math.abs(level - low[2]) - (1 - full);
				if (deep < 0) {
					continue;
				}
				deep = deep * full * deep * full;
				sunk += deep;
				wet++;
				middle.mul(1 - 1.0 / wet).add(new Vector3d(halfX / most * x, halfY / most * y, tall / 2 / most * (level + low[2]) / 2).mul(deep / wet));
				Vector3d point = whole(new Vector3d(x, y, 0));
				double force = deep / (9 * tall) * carries * time * Math.max(0, 1 - speed(point).z * h.damping());
				lift += force;
				turn(new Vector3d(0, 0, force), point);
			}
		}
		sunk /= 9 * tall;
	}

	/** The screw lifts a fast hull out of the water. */
	private void plane(double time) {
		if (over.z <= 0 || gas <= 0.05) {
			return;
		}
		double force = Math.min(velocity.lengthSquared() * boat.plane() * time * lift * 0.5 * gas, time * boat.planeLimit() * mass * GRAVITY);
		Vector3d up = new Vector3d(over).mul(force);
		velocity.fma(1 / mass, up);
		turn(up, whole(middle).fma(-boat.planeAt(), nose));
	}

	private void screw(double time, boolean handbrake) {
		if (over.z <= -0.6 || Math.abs(gas) <= 0.05 && Math.hypot(velocity.x, velocity.y) <= 0.01) {
			return;
		}
		double slip = velocity.dot(nose) * h.traction() * (handbrake ? 0.5 : 1);
		double hold = Math.clamp(1 - slip, 0, 1);
		double angle = steer * hold;
		Vector3d at = whole(new Vector3d(0, corner[1] * boat.screwY(), corner[2] * boat.screwZ()));
		double deep = 0.5 - at.z - height;
		if (deep <= 0) {
			return;
		}
		deep = deep > 1 ? 1 : deep * deep;
		double side = Math.sin(angle);
		double strength = Math.abs(gas);
		if (strength > 0.01) {
			Vector3d force = whole(new Vector3d(side, Math.cos(angle), -Math.abs(steer))).mul(gas * SCREW * engine * mass * deep);
			if (force.z > 0.2) {
				force.z = (1.2 - force.z) * (1.2 - force.z) + 0.2;
			}
			double across = force.dot(right);
			force.mul(time);
			velocity.fma(1 / mass, force);
			turn(force, new Vector3d(at).fma(-boat.screwUp(), over));
			turn(new Vector3d(right).mul(-across * h.grip() * time), over);
		}
		if (strength < 0.5) {
			double flow = Math.min(velocity.dot(nose) * h.loss(), h.turn() * 0.01);
			if (strength > 0.01) {
				flow *= (0.55 - strength) * 2.6;
			}
			if (gas < 0 && flow > 0 || gas > 0 && flow < 0) {
				flow = -flow;
			}
			Vector3d force = new Vector3d(right).mul(side * flow * time);
			velocity.fma(1 / mass, force);
			turn(force, at);
			if (hold > 0) {
				turn(new Vector3d(right).mul(0.75 * side * flow * Math.max(0.01, time) / hold), over);
			}
		}
	}

	/** The keel holds against sliding, and the hand brake against going ahead. */
	private void drift(double time, boolean handbrake) {
		if (h.bias() != 0) {
			Vector3d side = new Vector3d(nose.y, -nose.x, 0);
			double force = side.dot(velocity) * h.bias() * time * sunk * 0.1;
			velocity.fma(-force, new Vector3d(side.x - 0.3 * side.y, side.y + 0.3 * side.x, 0));
		}
		double ahead = velocity.dot(nose);
		if (handbrake && ahead > 0) {
			velocity.fma(-0.1 * ahead * h.lower() * time * sunk, nose);
		}
	}

	/** 0x6D2740. */
	private void resist(double time) {
		double ahead = velocity.dot(nose);
		double water = 1 / Math.abs(1 + (ahead * ahead + 0.05) * 0.001 * mass * h.spring() * sunk * sunk);
		double x = Math.pow(water * boat.move()[0], time / 2);
		double y = Math.pow(water * boat.move()[1], time / 2);
		double z = Math.pow(water * boat.move()[2], time / 2);
		double kept = ahead * y;
		velocity.set(whole(new Vector3d(velocity.dot(right) * x, kept, velocity.dot(over) * z)));
		turn(new Vector3d(nose).mul((y - 1) * kept * mass), new Vector3d(over).negate());
		velocity.z *= velocity.z > 0 ? z : (1 + z) / 2;
	}

	private void swing(double time) {
		double nod = spin.dot(right);
		double sway = spin.dot(nose) * Math.pow(boat.turn()[1], time);
		double yaw = spin.dot(over) * Math.pow(boat.turn()[2], time);
		double kept = Math.pow(boat.turn()[0], time) / (1 + 1000 * nod * nod) * nod;
		spin.set(whole(new Vector3d(kept, sway, yaw)));
	}
}
