package run.samp.gta.vehicle;

import org.joml.Vector3d;

/**
 * Rigid body of the original game, CPhysical. Distances are in metres, time is in steps of a fiftieth of a second. The axes are
 * those of the surface under the vehicle, turned with its nose: x to the right, y ahead, z up.
 */
public abstract sealed class Body permits Chassis, Hull {
	public static final double STEP = 0.02;
	static final double GRAVITY = 0.008;
	static final double ENGINE = 1 / 2500.0;
	/** Taken off the acceleration while the file is read, 0x5BE2B2, and once more by the gearbox, 0x6D078E. */
	static final double PASSED = 0.4;

	final double mass;
	/** Moment of inertia. */
	private final double inertia;
	private final double drag;
	private final Vector3d centre;
	final Vector3d right = new Vector3d(1, 0, 0);
	final Vector3d nose = new Vector3d(0, 1, 0);
	final Vector3d over = new Vector3d(0, 0, 1);
	/** Of the origin over the surface. */
	double height;
	public final Vector3d velocity = new Vector3d();
	final Vector3d spin = new Vector3d();
	double wheel;
	double steer;
	double gas;

	Body(Handling handling, double middle) {
		Handling.Wheels h = handling.wheels();
		mass = handling.mass();
		inertia = h.turn();
		drag = h.drag() >= 0.01 ? h.drag() / 1000 * 0.5 : h.drag();
		centre = new Vector3d(h.centre()[0], h.centre()[1], middle);
	}

	/** Goes on with this speed, in metres per step. */
	public abstract void start(double across, double ahead);

	/** Pushes from outside: the walls and other vehicles have changed the speed along the surface. */
	public void push(double across, double ahead) {
		velocity.x = across;
		velocity.y = ahead;
	}

	/** Turns the axes back to the nose; the result is how far it has turned to the left since. */
	public double align() {
		double angle = Math.atan2(-nose.x, nose.y);
		for (Vector3d v : new Vector3d[] {right, nose, over, velocity, spin}) {
			v.rotateZ(-angle);
		}
		return angle;
	}

	/** Angle of the front wheels or of the rudder, to the left. */
	public double steer() {
		return steer;
	}

	public double turning() {
		return spin.z;
	}

	/** Right side down, in radians. */
	public double roll() {
		return Math.asin(Math.clamp(-right.z, -1, 1));
	}

	/** 0x6AD690: the wheel follows the stick, and the tyres follow its square. */
	void steer(double stick, double lock, double time) {
		wheel = Math.clamp(wheel + (-stick - wheel) * 0.2 * time, -1, 1);
		steer = lock * wheel * Math.abs(wheel);
	}

	/** Gravity on a slope, 0x542FE0, and the air, 0x544C40. */
	void fall(double time, double ahead, double across) {
		velocity.x += GRAVITY * across * time;
		velocity.y += GRAVITY * ahead * time;
		velocity.z -= GRAVITY * Math.sqrt(Math.max(0, 1 - ahead * ahead - across * across)) * time;
		velocity.mul(Math.pow(1 - velocity.length() * drag, time));
		spin.mul(0.99);
	}

	/** 0x542DD0 and 0x542E20. */
	void move(double time) {
		height += velocity.z * time;
		Vector3d axis = new Vector3d(spin).mul(time);
		Vector3d middle = whole(centre).negate();
		for (Vector3d v : new Vector3d[] {right, nose, over}) {
			v.add(new Vector3d(axis).cross(v));
		}
		height += new Vector3d(axis).cross(middle).z;
		nose.cross(over, right).normalize();
		nose.normalize();
		right.cross(nose, over);
	}

	void push(Vector3d force, Vector3d point) {
		velocity.fma(1 / mass, force);
		turn(force, point);
	}

	void turn(Vector3d force, Vector3d point) {
		spin.fma(1 / inertia, arm(point).cross(force));
	}

	Vector3d arm(Vector3d point) {
		return new Vector3d(point).sub(whole(centre));
	}

	Vector3d whole(Vector3d local) {
		return new Vector3d().fma(local.x, right).fma(local.y, nose).fma(local.z, over);
	}

	Vector3d speed(Vector3d point) {
		return new Vector3d(spin).cross(arm(point)).add(velocity);
	}
}
