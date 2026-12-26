package run.samp.gta.vehicle;

import java.util.List;

import org.joml.Matrix3d;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.jspecify.annotations.Nullable;

/**
 * Rigid body of the original game, CPhysical. Distances are in metres, time is in steps of a fiftieth of a second, the axes are those of
 * the game.
 */
public abstract sealed class Body permits Chassis, Hull, Thing {
	public static final double STEP = 0.02;
	static final double GRAVITY = 0.008;
	static final double ENGINE = 1 / 2500.0;
	/** Taken off the acceleration while the file is read, 0x5BE2B2, and once more by the gearbox, 0x6D078E. */
	static final double PASSED = 0.4;
	private static final double ELASTIC = 0.05;
	/** The limit from which a thing holds the body back while it falls, 0x549012, and the part of the force. */
	private static final double DEEP = 200;
	private static final double HELD = 0.2;
	/** Friction between the hard body and a group of the ground: row "Hard" of data/surface.dat. */
	static final double[] RUB = {3.6, 2, 3, 3.5, 4, 2};
	static final int LOOSE = 3;
	static final int SAND = 4;
	/** 0x8CD7A8, 0x8CD7B0 and 0x8CD7B4. */
	private static final double SCRAPE = 150;
	private static final double SLOW = 0.02;
	private static final double SLOW_TURN = 0.01;
	/** Passes of CWorld::Process, 0x5684A0, before a body that cannot move is pushed out. */
	private static final int PASSES = 7;

	/**
	 * The strongest blow since the last call: speed lost against the thing, force of the original, side of the thing in the axes of the
	 * body, the place, and the line of data/surfinfo.dat.
	 */
	public record Blow(double speed, double force, Vector3d side, Vector3d point, int surface, boolean vehicle) {
	}

	final double mass;
	/** Moment of inertia. */
	final double inertia;
	double drag;
	private final double elastic;
	private final Vector3d centre;
	private final double[] spheres;
	private final double[] placed;
	/** Of the origin. */
	public final Vector3d place = new Vector3d();
	final Vector3d right = new Vector3d(1, 0, 0);
	final Vector3d nose = new Vector3d(0, 1, 0);
	final Vector3d over = new Vector3d(0, 0, 1);
	public final Vector3d velocity = new Vector3d();
	public final Vector3d spin = new Vector3d();
	double wheel;
	double steer;
	double gas;
	private @Nullable Blow blow;
	private boolean walled;
	/** Rubbing changes the speeds only at the beginning of the next step, 0x543220. */
	private final Vector3d late = new Vector3d();
	private final Vector3d lateSpin = new Vector3d();
	private boolean again;
	/** The body of a driver is not turned by others as easily. */
	private boolean driven = true;
	/** How many times heavier it is with what it tows. */
	private double burden = 1;

	/** spheres: middle and radius of those of the collision. */
	Body(Handling handling, double middle, float[] spheres) {
		Handling.Wheels h = handling.wheels();
		mass = handling.mass();
		inertia = h.turn();
		elastic = ELASTIC;
		drag = h.drag() >= 0.01 ? h.drag() / 1000 * 0.5 : h.drag();
		centre = new Vector3d(h.centre()[0], h.centre()[1], middle);
		this.spheres = new double[spheres.length];
		for (int i = 0; i < spheres.length; i++) {
			this.spheres[i] = spheres[i];
		}
		placed = this.spheres.clone();
	}

	/** Of a thing whose centre of mass is its origin. */
	Body(double mass, double inertia, double elastic, float[] spheres) {
		this.mass = mass;
		this.inertia = inertia;
		this.elastic = elastic;
		centre = new Vector3d();
		this.spheres = new double[spheres.length];
		for (int i = 0; i < spheres.length; i++) {
			this.spheres[i] = spheres[i];
		}
		placed = this.spheres.clone();
	}

	/** Moves the centre of mass along the body and over its origin. */
	void centre(double ahead, double height) {
		centre.y = ahead;
		centre.z = height;
	}

	/** Somebody is at the wheel. */
	boolean driven() {
		return driven;
	}

	/** How much harder a thing feels a blow of this body than the body itself, 0x548D80. */
	double fist() {
		return 1;
	}

	/** Goes on from this pose; the speeds are in the axes of the game, for a step. */
	public void start(Vector3d at, Quaterniond turn, Vector3d speed, Vector3d turning) {
		place.set(at);
		turn.transform(right.set(1, 0, 0));
		turn.transform(nose.set(0, 1, 0));
		turn.transform(over.set(0, 0, 1));
		velocity.set(speed);
		spin.set(turning);
		wheel = 0;
		blow = null;
		late.zero();
		lateSpin.zero();
	}

	/** driven: somebody is at the wheel; towed: mass of what hangs on it. */
	public void load(boolean driver, double towed) {
		driven = driver;
		burden = (mass + towed) / mass;
	}

	public double mass() {
		return mass;
	}

	public Quaterniond turn() {
		return new Quaterniond().setFromNormalized(new Matrix3d(right, nose, over));
	}

	/** Angle of the front wheels or of the rudder, to the left. */
	public double steer() {
		return steer;
	}

	/** What the body has struck since the last call; null for nothing. */
	public @Nullable Blow blow() {
		Blow last = blow;
		blow = null;
		return last;
	}

	/** The body as something that others run into. */
	public Around.Other other() {
		return new Around.Other(mass, inertia, whole(centre).add(place), velocity, spin);
	}

	/** 0x6AD690: the wheel follows the stick, and the tyres follow its square. */
	void steer(double stick, double lock, double time) {
		wheel = Math.clamp(wheel + (-stick - wheel) * 0.2 * time, -1, 1);
		steer = lock * wheel * Math.abs(wheel);
	}

	/** Gravity, 0x542FE0, and the air, 0x544C40. */
	void fall(double time) {
		walled = false;
		velocity.add(late);
		spin.add(lateSpin);
		late.zero();
		lateSpin.zero();
		velocity.z -= GRAVITY * time;
		air(time);
	}

	void air(double time) {
		velocity.mul(Math.pow(1 - velocity.length() * drag, time));
		spin.mul(0.99);
	}

	/** 0x542DD0 and 0x542E20. */
	private void move(double time) {
		place.fma(time, velocity);
		Vector3d axis = new Vector3d(spin).mul(time);
		Vector3d middle = whole(centre).negate();
		for (Vector3d v : new Vector3d[] {right, nose, over}) {
			v.add(new Vector3d(axis).cross(v));
		}
		place.add(axis.cross(middle));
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

	/** Turns the body by a push along one axis at the end of another. The original forgets to turn the centre of mass with the body there. */
	void twist(double strength, Vector3d way, Vector3d end) {
		turn(new Vector3d(way).mul(strength * inertia), new Vector3d(centre).add(end));
	}

	/** Points are given from the origin of the body, in the axes of the game. */
	Vector3d arm(Vector3d point) {
		return new Vector3d(point).sub(whole(centre));
	}

	Vector3d whole(Vector3d local) {
		return new Vector3d().fma(local.x, right).fma(local.y, nose).fma(local.z, over);
	}

	Vector3d speed(Vector3d point) {
		return new Vector3d(spin).add(lateSpin).cross(arm(point)).add(velocity).add(late);
	}

	/** Like a push, but for the next step. */
	private void drag(Vector3d force, Vector3d point) {
		late.fma(1 / mass, force);
		lateSpin.fma(1 / inertia, arm(point).cross(force));
	}

	/** Mass that a push at a point along a way has to move. */
	double weight(Vector3d point, Vector3d way) {
		return 1 / (arm(point).cross(way).lengthSquared() / inertia + 1 / mass);
	}

	// ---------- moving through the world ----------

	/** CPhysical::ProcessCollision, 0x54DFB0, repeated and followed by ProcessShift, 0x54DB10, as in CWorld::Process. */
	public void advance(double time, Around around) {
		for (int pass = 0; pass < PASSES; pass++) {
			again = pass > 0;
			if (pass(time, around)) {
				return;
			}
		}
		shift(time, around);
	}

	/** True when the way is free; otherwise the speeds have changed and the body is where it was. */
	private boolean pass(double time, Around around) {
		Vector3d at = new Vector3d(place);
		Vector3d[] axes = {new Vector3d(right), new Vector3d(nose), new Vector3d(over)};
		double way = velocity.length() * time;
		// 0x6D0E90.
		int steps = way < 0.4 ? 1 : (int) Math.ceil(way * (light() ? 6.6667 : 5));
		for (int i = 1; i <= steps; i++) {
			move(time * i / steps);
			if (collide(around)) {
				back(at, axes);
				return false;
			}
			if (i < steps) {
				back(at, axes);
			}
		}
		return true;
	}

	private void back(Vector3d at, Vector3d[] axes) {
		place.set(at);
		right.set(axes[0]);
		nose.set(axes[1]);
		over.set(axes[2]);
	}

	/** A two-wheeled vehicle. */
	boolean light() {
		return false;
	}

	private double[] spheres() {
		for (int i = 0; i < spheres.length; i += 4) {
			Vector3d at = whole(new Vector3d(spheres[i], spheres[i + 1], spheres[i + 2])).add(place);
			placed[i] = at.x;
			placed[i + 1] = at.y;
			placed[i + 2] = at.z;
		}
		return placed;
	}

	/** 0x54BA60: the first thing that the body moves against changes the speeds. */
	private boolean collide(Around around) {
		double[] shape = spheres();
		for (int thing = 0; thing < around.things(); thing++) {
			List<Around.Touch> touches = around.touches(thing, shape);
			if (touches.isEmpty()) {
				continue;
			}
			Around.Other other = around.other(thing);
			if (other == null ? wall(touches, around) : other.gone ? false : other.stand != null ? strike(touches, other, around) : meet(touches, other, around)) {
				return true;
			}
		}
		return false;
	}

	/** Against something that stands until the blow is hard enough, 0x548CB9: it breaks, it is torn out and gives way, or it is a wall. */
	private boolean strike(List<Around.Touch> touches, Around.Other other, Around around) {
		for (Around.Touch touch : touches) {
			Vector3d n = touch.normal();
			Vector3d point = new Vector3d(touch.point()).sub(place);
			double against = speed(point).dot(n);
			if (against >= 0) {
				continue;
			}
			double force = -(1 + elastic) * weight(point, n) * against;
			Around.Answer answer = other.stand.struck(force, force * fist(), touch.point(), n);
			if (answer == Around.Answer.GONE) {
				push(new Vector3d(n).mul(force * other.stand.reply()), point);
				other.gone = true;
				return false;
			}
			if (answer == Around.Answer.LOOSE) {
				if (other.stand.limit() > DEEP) {
					push(new Vector3d(n).mul(force * HELD), point);
				}
				other.stand = null;
				return meet(touches, other, around);
			}
		}
		return wall(touches, around);
	}

	/** Against something that does not move: all places together, 0x544D50, with the friction of each. */
	private boolean wall(List<Around.Touch> touches, Around around) {
		walled = true;
		Vector3d move = new Vector3d();
		Vector3d turn = new Vector3d();
		int hits = 0;
		for (Around.Touch touch : touches) {
			Vector3d point = new Vector3d(touch.point()).sub(place);
			double against = speed(point).dot(touch.normal());
			if (against >= 0) {
				continue;
			}
			double weight = weight(point, touch.normal());
			// A body on its roof that has almost stopped is let sink in a little instead of trembling.
			double calm = 1.4 * GRAVITY;
			boolean still = over.z < -0.3 && Math.abs(velocity.x) < calm && Math.abs(velocity.y) < calm && Math.abs(velocity.z) < 2 * calm;
			double force = -(still ? 0.95 : 1 + elastic) * weight * against;
			Vector3d push = new Vector3d(touch.normal()).mul(force);
			move.fma((velocity.lengthSquared() > 0.1 ? 1 : 1.2) / mass, push);
			turn.fma(0.8 / inertia, arm(point).cross(push));
			hits++;
			remember(force / weight, force, touch, false);
			rub(friction(touch, around, touches.size(), force), touch.normal(), point);
		}
		if (hits == 0) {
			return false;
		}
		velocity.fma(1.0 / hits, move);
		spin.fma(1.0 / hits, turn);
		if (!again && Math.abs(velocity.x) > 0.2 && Math.abs(velocity.y) > 0.2) {
			late.fma(-0.3 / hits, move);
			lateSpin.fma(-0.3 / hits, turn);
		}
		return true;
	}

	/** Friction in one of several places where the body meets a wall or the ground with a force, 0x54CB44. */
	double friction(Around.Touch touch, Around around, int places, double force) {
		if (over.z > 0.3 && velocity.lengthSquared() < SLOW && spin.lengthSquared() < SLOW_TURN) {
			return 0;
		}
		return RUB[around.group(touch.surface())] / places * (touch.normal().dot(over) < 0.707 ? SCRAPE / mass * force : 1);
	}

	/** 0x5454C0. */
	private void rub(double most, Vector3d normal, Vector3d point) {
		Vector3d slide = speed(point);
		slide.fma(-slide.dot(normal), normal);
		double fast = slide.length();
		if (fast > 0) {
			slide.div(-fast);
			drag(slide.mul(Math.min(weight(point, slide) * fast, most)), point);
		}
	}

	/** Against another vehicle, one place after another: 0x548680 and 0x545980. */
	private boolean meet(List<Around.Touch> touches, Around.Other other, Around around) {
		boolean hit = false;
		double strongest = 0;
		Around.Touch hardest = null;
		for (Around.Touch touch : touches) {
			Vector3d n = touch.normal();
			Vector3d point = new Vector3d(touch.point()).sub(place);
			double mine = speed(point).dot(n);
			double its = other.speed(touch.point()).dot(n);
			double weight = burden / (arm(point).cross(n).lengthSquared() / inertia + 1 / mass);
			double load = other.weight(touch.point(), n);
			double common = (load * its + weight * mine) / (load + weight);
			if (mine - common >= 0) {
				continue;
			}
			hit = true;
			double after = walled ? common : common - (mine - common) * elastic;
			double force = (after - mine) * weight;
			double back = (common - (its - common) * elastic - its) * load;
			Vector3d push = new Vector3d(n).mul(force / burden);
			if (n.z < 0.7) {
				push.z *= 0.3;
			}
			Vector3d reply = new Vector3d(n).mul(back);
			if (-n.z < 0.7) {
				reply.z *= 0.3;
			}
			Vector3d held = new Vector3d(point).mul(driven ? 0.8 : 1);
			if (again) {
				drag(new Vector3d(push).mul(-0.3), held);
				other.push(new Vector3d(reply).mul(-0.3), touch.point());
			}
			push(push, held);
			other.push(reply, touch.point());
			remember(force / weight, force, touch, true);
			if (force > strongest) {
				strongest = force;
				hardest = touch;
			}

			double most = RUB[1] / touches.size();
			if (velocity.lengthSquared() > SLOW || spin.lengthSquared() > SLOW_TURN) {
				most *= force;
			}
			Vector3d slide = speed(point);
			double pressed = slide.dot(n);
			if (Math.abs(pressed) < 0.2 * 0.707) {
				most *= 0.05;
			}
			slide.fma(-pressed, n);
			Vector3d passing = other.speed(touch.point());
			passing.fma(-passing.dot(n), n);
			double fast = slide.length();
			if (fast <= 0) {
				continue;
			}
			slide.div(fast);
			double grip = weight(point, slide);
			double hold = other.weight(touch.point(), slide);
			double both = (hold * passing.length() + grip * fast) / (hold + grip);
			if (fast - both > 0) {
				drag(new Vector3d(slide).mul(Math.max((both - fast) * grip, -most)), point);
				other.push(new Vector3d(slide).mul(Math.min((both - passing.length()) * hold, most)), touch.point());
			}
		}
		if (hardest != null && other.feels != null) {
			other.gone = !other.feels.bumped(strongest, hardest.point(), hardest.normal());
		}
		return hit;
	}

	private void remember(double speed, double force, Around.Touch touch, boolean vehicle) {
		if (blow == null || force > blow.force) {
			Vector3d n = touch.normal();
			blow = new Blow(speed, force, new Vector3d(-n.dot(right), -n.dot(nose), -n.dot(over)), new Vector3d(touch.point()), touch.surface(), vehicle);
		}
	}

	/** Out of everything the body is stuck in, 0x546670. */
	private void shift(double time, Around around) {
		move(time);
		Vector3d way = new Vector3d();
		double deepest = 0;
		double[] shape = spheres();
		for (int thing = 0; thing < around.things(); thing++) {
			for (Around.Touch touch : around.touches(thing, shape)) {
				way.add(touch.normal());
				deepest = Math.max(deepest, touch.depth());
			}
		}
		if (way.length() > 1) {
			way.normalize();
		}
		place.fma(deepest * (way.z < -0.5 ? 0.75 : 1.5), way);
		velocity.fma(GRAVITY * time, new Vector3d(way.x, way.y, Math.max(0, way.z)));
	}
}
