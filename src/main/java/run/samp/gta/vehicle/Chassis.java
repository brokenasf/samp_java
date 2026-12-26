package run.samp.gta.vehicle;

import org.joml.Vector3d;
import org.jspecify.annotations.Nullable;

/**
 * Body of a car or a bike on its springs over a flat road, after CAutomobile::ProcessControl, 0x6B1880, and CBike::ProcessControl,
 * 0x6B9250, of the original game: engine, brakes, tyres, springs, air. Distances are in metres, time is in steps of a fiftieth of a second.
 * The axes are those of the road under the vehicle, turned with its nose: x to the right, y ahead, z up.
 */
public final class Chassis extends Body {
	private static final double GRIP = 0.004;
	private static final double ROLLING = 0.9;
	private static final double LOCKED = 20000;
	private static final double ELASTIC = 0.05;
	private static final int BOOST_FIRST = 1;
	private static final int BOOST_SECOND = 2;
	private static final int REAR_STEER = 0x20;
	private static final int REAR_FIRST = 0x800000;
	private static final int LIMITED = 0x1000000;
	/** Friction of a tyre by the group of the ground: rubber, hard, road, loose, sand, wet; row "Rubber" of data/surface.dat. */
	private static final double[] GROUND = {6, 3.6, 4.5, 3.2, 3, 2.8};
	/** The same for the body: row "Hard". */
	private static final double[] BODY = {3.6, 2, 3, 3.5, 4, 2};
	public static final int ROAD = 2;
	private static final int SAND = 4;
	/** Tyres that hold better off the road, and the best ones. */
	private static final int OFF_ROAD = 0x100000;
	private static final int OFF_ROAD_BEST = 0x200000;

	private static final int ROLLS = 0;
	private static final int SPINS = 1;
	private static final int SLIDES = 2;
	private static final int BLOCKED = 3;
	/** Set by the first slip of any wheel of a car or of a bike and never taken back, as the static flags at 0xC1CDAC and 0xC1CDAF. */
	private static boolean carsSlipped;
	private static boolean bikesSlipped;

	private final Handling.Wheels h;
	private final Handling.@Nullable Bike bike;
	private final boolean bicycle;

	// ---------- gearbox ----------

	private final double engine;
	private final double back;
	private final double top;
	private final double[] ends;
	private final double[] up;
	private final double[] down;
	private int gear;
	private double revs;
	private double clutch;

	// ---------- springs: front left, rear left, front right, rear right; two at each wheel of a bike ----------

	private final Vector3d[] upper = new Vector3d[4];
	private final Vector3d[] lower = new Vector3d[4];
	/** Part of the line above the spring. */
	private final double[] free = new double[4];
	private final double[] pressed = {1, 1, 1, 1};
	private final double[] contact = new double[4];
	/** Road under every line over the plane under the body. */
	private final double[] rise = new double[4];
	private double rain = 1;
	private final int[] state = new int[4];
	private final Vector3d[] points = new Vector3d[4];
	private final Vector3d[] speeds = new Vector3d[4];
	private final double[] radius;
	/** Of the collision of the model. */
	private final Vector3d[] corners;

	private final double rest;
	private final double restPitch;
	private double brake;
	private double lean;
	/** Gas and brake together at a standstill: the driven rear wheels spin freely. */
	private boolean burning;
	/** Grip that a bike keeps after such spinning. */
	private double warm = 1;

	/** wheels: place of the front left, rear left, front right and rear right one, or of the front and rear one of a bike. sizes: diameters. */
	Chassis(Handling handling, Handling.@Nullable Bike bike, boolean bicycle, float[][] wheels, float frontWheel, float rearWheel, float[] shape) {
		super(handling, bike == null ? handling.wheels().centre()[2] : 0.1);
		h = handling.wheels();
		this.bike = bike;
		this.bicycle = bicycle;
		java.util.LinkedHashSet<Vector3d> found = new java.util.LinkedHashSet<>();
		for (int i = 0; i < shape.length; i += 3) {
			found.add(new Vector3d(shape[i], shape[i + 1], shape[i + 2]));
		}
		corners = found.toArray(Vector3d[]::new);

		double pull = h.engine() * PASSED * ENGINE;
		double file = handling.limit();
		double cruise = file;
		while (cruise > 0) {
			cruise -= 0.01;
			double air = h.drag() >= 0.01 ? h.drag() / 1000 * 0.5 * cruise * cruise : -(1 / (h.drag() * cruise * cruise + 1) - 1) * cruise;
			if (pull / 6 >= air) {
				break;
			}
		}
		if ((h.flags() & LIMITED) != 0) {
			top = file;
			back = Math.min(-0.2, file / 1.2 * -0.25);
		} else {
			top = cruise * 1.2;
			back = bike != null ? -0.05 : Math.min(-0.2, cruise * -0.3);
		}
		engine = pull * (h.drive() == '4' ? 0.25 : 0.5);
		int n = h.gears();
		ends = new double[n + 1];
		up = new double[n + 1];
		down = new double[n + 1];
		for (int g = 1; g <= n; g++) {
			ends[g] = top * 0.5 / n + (top - top * 0.5 / n) * g / n;
			double before = g == 1 ? 0 : ends[g - 1];
			up[g] = g < n ? before + (ends[g] - before) * 0.6667 : top;
			if (g < n) {
				down[g + 1] = before + (ends[g] - before) * 0.42;
			}
		}
		ends[0] = back;
		up[0] = -0.01;
		down[0] = back;
		if (n > 0) {
			down[1] = -0.01;
		}

		radius = new double[] {frontWheel / 2, rearWheel / 2};
		for (int i = 0; i < 4; i++) {
			boolean front = front(i);
			float[] at = bike != null ? wheels[front ? 0 : 1] : wheels[i];
			double along = at[1] + (bike != null ? 2 * radius[front ? 0 : 1] * (i % 2 == 0 ? 0.25 : -0.25) : 0);
			upper[i] = new Vector3d(at[0], along, at[2] + h.upper());
			lower[i] = new Vector3d(at[0], along, at[2] + h.lower() - radius[front ? 0 : 1]);
			free[i] = 1 - (h.upper() - h.lower()) / (upper[i].z - lower[i].z);
			points[i] = new Vector3d();
			speeds[i] = new Vector3d();
		}
		boolean cars = carsSlipped;
		boolean bikes = bikesSlipped;
		height = -lower[0].z * 0.9;
		press();
		for (int i = 0; i < 250; i++) {
			step(1, 0, false, 0, true, false, 0, ROAD, 0, 0);
			velocity.x = 0;
			velocity.y = 0;
		}
		carsSlipped = cars;
		bikesSlipped = bikes;
		rest = height;
		restPitch = Math.asin(nose.z);
		start(0, 0);
	}

	private boolean front(int line) {
		return bike != null ? line < 2 : line % 2 == 0;
	}

	/** Goes on with this speed, in metres per step. */
	public void start(double across, double ahead) {
		velocity.set(across, ahead, 0);
		spin.zero();
		right.set(1, 0, 0);
		nose.set(0, Math.cos(restPitch), Math.sin(restPitch));
		over.set(0, -Math.sin(restPitch), Math.cos(restPitch));
		height = rest;
		java.util.Arrays.fill(rise, 0);
		press();
		gear = ahead > 0.05 ? 1 : 0;
		double begin = top / h.gears() * (1 - 0.6667);
		revs = bike != null ? 0 : gear == 0 ? begin / (begin - down[0]) : (ahead + begin) / (up[1] + begin);
		clutch = 1;
		wheel = 0;
		lean = 0;
		warm = 1;
		java.util.Arrays.fill(state, ROLLS);
	}

	/** Lies on its side, its nose or its roof and has stopped. */
	public boolean fallen() {
		return over.z < 0.3 && velocity.length() < 0.02;
	}

	/** Highest speed of the gearbox, in metres per step. */
	public double top() {
		return top;
	}

	/** Highest speed backwards, below zero. */
	public double bottom() {
		return back;
	}

	/** Driven wheels: F, R or 4. */
	public char drive() {
		return h.drive();
	}

	/** What a tyre does: 0 rolls, 1 spins, 2 slides, 3 is locked; -1 without the ground. Front left, rear left, front right, rear right. */
	public int slip(int wheel) {
		boolean on = bike != null ? contact[wheel * 2] > 0 || contact[wheel * 2 + 1] > 0 : contact[wheel] > 0;
		return on ? state[wheel] : -1;
	}

	/** Speed at which the first gear ends. */
	public double shifts() {
		return up[1];
	}

	public int gears() {
		return h.gears();
	}

	public int gear() {
		return gear;
	}

	/** Place of a speed in the present gear, from 0 to 1. */
	public double within(double speed) {
		return gear == 0 ? 0 : Math.clamp((speed - down[gear]) / (ends[gear] - down[gear]), 0, 1);
	}

	/** How freely the driven wheels turn: ten for each without the ground under gas, one for each that slips, 0x6B2CD8. */
	public double spin() {
		double sum = 0;
		for (int i = 0; i < 4; i++) {
			if (h.drive() == '4' || h.drive() == 'F' == front(i)) {
				sum += contact[i] <= 0 && Math.abs(gas) > 0.5 ? 10 : state[i] == SPINS ? 1 : 0;
			}
		}
		return sum * (h.drive() == '4' ? 0.25 : 0.5);
	}

	/** Lean of a bike to the right, in radians. */
	public double lean() {
		return lean;
	}

	/** Height of the origin over the road at rest. */
	double rest() {
		return rest;
	}

	/** Nose up at rest, in radians. */
	double restPitch() {
		return restPitch;
	}

	/** How far the springs have moved the body from where it stands at rest: up, nose up, right side down. */
	public double lifted() {
		return height - rest;
	}

	public double pitch() {
		return Math.asin(Math.clamp(nose.z, -1, 1)) - restPitch;
	}

	/**
	 * One step. pedal: from -1, back, to 1, ahead; both: gas and brake are pressed together, which makes no pedal; stick: from -1, left, to 1; burst: bits of the tyres in the order of the damage status:
	 * rear right, front right, rear left, front left; slope: pull of the earth along the road and across it, 1 for the whole of it.
	 */
	public void step(double time, double pedal, boolean both, double stick, boolean handbrake, boolean running, int burst, int ground, double ahead, double across) {
		pedals(running || pedal * velocity.dot(nose) < 0 ? pedal : 0, both && running && !bicycle);
		steer(stick, h.lock(), time);

		if (bike != null) {
			balance(time);
		}
		if (ground == SAND && touches()) {
			sink(time);
		}
		fall(time, ahead, across);

		for (int i = 0; i < 4; i++) {
			pressed[i] = (pressed[i] - free[i]) / (1 - free[i]);
		}
		springs(time);
		for (int i = 0; i < 4; i++) {
			if (pressed[i] >= 1) {
				points[i] = whole(lower[i]);
			}
			speeds[i] = speed(points[i]);
			contact[i] = pressed[i] < 1 ? 4 : Math.max(0, contact[i] - time);
		}
		double forward = velocity.dot(nose);
		if (bike == null) {
			car(time, forward, handbrake, running, burst, ground);
		} else {
			ride(time, forward, handbrake, running, burst, ground);
		}
		if (gas == 0 && Math.abs(velocity.x) < 0.005 && Math.abs(velocity.y) < 0.005 && Math.abs(velocity.z) < 0.005 && touches()) {
			velocity.zero();
			spin.z = 0;
		}
		if (bike != null) {
			upright(time);
		}

		move(time);
		strike(ground);
		press();
	}

	/** Sand holds the wheels back, 0x6A4AF0 and 0x6B6D40. */
	private void sink(double time) {
		double fast = Math.hypot(velocity.x, velocity.y);
		if (bike != null) {
			double along = gas > 0.3 ? 1 : 1 - 0.02 * time;
			velocity.x *= 1 - 0.02 * time;
			velocity.y *= along;
			return;
		}
		double held = fast > 0.3 ? 0.3 / fast * Math.max(0.2, 1 - 2 * fast) : 1;
		held *= (h.flags() & OFF_ROAD_BEST) != 0 ? 0.3 : (h.flags() & OFF_ROAD) != 0 ? 0.6 : 1;
		velocity.x *= 1 - 0.005 * held * time;
		velocity.y *= 1 - 0.005 * held * time;
	}

	/** For comparing with the original after something has slipped. */
	public static void slipped() {
		carsSlipped = true;
		bikesSlipped = true;
	}

	/** The body meets the road, as in CPhysical::ApplyCollision with a building, 0x5435C0, and rubs on it, 0x5454C0. */
	private void strike(int ground) {
		double deepest = 0;
		Vector3d lowest = null;
		for (Vector3d corner : corners) {
			Vector3d point = whole(corner);
			double deep = -height - point.z;
			if (deep > deepest) {
				deepest = deep;
				lowest = point;
			}
		}
		if (lowest == null) {
			return;
		}
		double fall = speed(lowest).z;
		if (fall < 0) {
			Vector3d arm = arm(lowest);
			push(new Vector3d(0, 0, -(1 + ELASTIC) * fall / ((arm.x * arm.x + arm.y * arm.y) / h.turn() + 1 / mass)), lowest);
		}
		Vector3d rub = speed(lowest);
		rub.z = 0;
		double fast = rub.length();
		if (fast > 0) {
			rub.div(-fast);
			double stop = fast / (arm(lowest).cross(rub).lengthSquared() / h.turn() + 1 / mass);
			push(rub.mul(Math.min(stop, BODY[ground])), lowest);
		}
		height += deepest;
	}

	public boolean touches() {
		return pressed[0] < 1 || pressed[1] < 1 || pressed[2] < 1 || pressed[3] < 1;
	}

	/** Place of the wheel of a line in the axes of {@link #align}, across and ahead. */
	public double[] foot(int line) {
		Vector3d at = whole(lower[line]);
		return new double[] {at.x, at.y};
	}

	/** Part of the grip that the rain leaves, 0x55E600. */
	public void wet(double left) {
		rain = left;
	}

	/** Height of the road under a line over the plane under the body. */
	public void road(int line, double height) {
		rise[line] = height;
	}

	/** Ends of the lines on the road. */
	private void press() {
		for (int i = 0; i < 4; i++) {
			Vector3d from = whole(upper[i]);
			Vector3d to = whole(lower[i]);
			double share = (from.z + height - rise[i]) / (from.z - to.z);
			pressed[i] = from.z > to.z && share < 1 ? Math.max(0, share) : 1;
			points[i] = from.lerp(to, pressed[i]);
		}
	}

	/** 0x6AD990: the pedal against the movement is the brake. */
	private void pedals(double pedal, boolean both) {
		double forward = velocity.dot(nose);
		double before = gas;
		gas = 0;
		brake = 0;
		burning = both && Math.abs(forward) < 0.01;
		if (burning) {
			gas = 1;
			brake = 1;
			return;
		}
		if (Math.abs(forward) < 0.01 || forward * pedal >= 0 && (forward >= 0 || pedal < 0) || bike == null && before > 0.5 && forward > -0.15 && forward < 0) {
			gas = pedal;
		} else {
			brake = Math.abs(pedal);
		}
	}

	/** 0x6D05E0. */
	private double accelerate(double speed, double time, int driven) {
		if (speed < back) {
			return 0;
		}
		boolean shifted = false;
		while (true) {
			if (speed > top) {
				return 0;
			}
			if (speed > up[gear] && (gear > 0 || gas > 0)) {
				gear++;
			} else if (speed < down[gear] && gear > 0 && (gear > 1 || gas < 0)) {
				gear--;
			} else {
				break;
			}
			shifted = true;
		}
		int n = h.gears();
		double pull = 1;
		if (n > 1) {
			double low = 1 - (gear - 1) / (n - 1.0);
			double boost = (h.flags() & BOOST_FIRST) != 0 ? 5 : (h.flags() & BOOST_SECOND) != 0 ? 4 : 3;
			pull = gear < 1 ? 4.5 : low * low * boost + 1;
		}
		double force = engine * pull * PASSED * gas * time;
		if (bike == null && !shifted) {
			if (driven == 0) {
				revs = Math.min(1, revs + Math.abs(gas) / h.inertia() * time * 0.1);
				clutch = 0.1;
			} else {
				double begin = top / n * (1 - 0.6667);
				double now = gear == 0 ? (begin - speed) / (begin - down[0]) : gear == 1 ? (speed + begin) / (up[1] + begin)
						: (speed - down[gear]) / (up[gear] - down[gear]);
				clutch = 0.15 * Math.clamp(1 - (now - revs) * h.inertia(), 0.1, 1) + 0.85 * clutch;
				revs = now;
				force *= clutch;
			}
		}
		double past = gear == 0 ? ends[0] - speed : speed - ends[gear];
		return past > 0 ? force * (1 - Math.min(1, past / 0.05)) : force;
	}

	/** 0x6AFB10 with 0x543D60 and 0x543E90. */
	private void springs(double time) {
		double[] force = new double[4];
		for (int i = 0; i < 4; i++) {
			if (pressed[i] < 1) {
				force[i] = (1 - pressed[i]) * time * mass * h.spring() * (front(i) ? h.bias() : 1 - h.bias()) * 0.016;
				push(new Vector3d(0, 0, force[i]), points[i]);
			}
		}
		for (int i = 0; i < 4; i++) {
			speeds[i] = speed(points[i]);
		}
		for (int i = 0; i < 4; i++) {
			if (pressed[i] >= 1) {
				continue;
			}
			// Along the way down, as the original counts.
			double fall = -speeds[i].z;
			double now = -speed(points[i]).z;
			double stop = -Math.min(time * h.damping(), 0.25) * fall;
			if (stop > 0 && stop + now > 0 || stop < 0 && stop + now < 0) {
				stop = stop * now < 0 ? -now : 0;
			}
			Vector3d arm = arm(points[i]);
			double push = stop / ((arm.x * arm.x + arm.y * arm.y) / h.turn() + 1 / mass);
			push(new Vector3d(0, 0, -Math.min(push, Math.abs(force[i]) * 0.999)), points[i]);
		}
	}

	private static double asin(double value) {
		return Math.asin(Math.min(1, value));
	}

	private void car(double time, double forward, boolean handbrake, boolean running, int burst, int ground) {
		int touching = 0;
		int driven = 0;
		for (int i = 0; i < 4; i++) {
			if (contact[i] > 0) {
				touching++;
				driven += h.drive() == '4' || h.drive() == 'F' == front(i) ? 1 : 0;
			}
		}
		double thrust = running ? accelerate(forward, time, driven) : 0;
		double grip = GRIP * h.grip() * 0.25;
		if (forward > 0.01 && (contact[0] > 0 || contact[2] > 0)) {
			double side = velocity.dot(right);
			if (!(steer < 0 && side > 0.05 || steer > 0 && side < -0.05 || handbrake)) {
				steer *= Math.min(1, asin(GROUND[ROAD] * grip * 16 / (forward * forward)) / h.lock());
			}
		}
		boolean rearFirst = (h.flags() & REAR_FIRST) != 0;
		for (int pair = 0; pair < 2; pair++) {
			boolean front = pair == 0 != rearFirst;
			boolean pulls = h.drive() == '4' || h.drive() == 'F' == front;
			boolean steers = front == ((h.flags() & REAR_STEER) == 0);
			double angle = steers ? front ? steer : -steer : 0;
			double brakes = !front && handbrake ? LOCKED : h.brake() * ENGINE * brake * time;
			brakes *= 2 * (front ? h.brakes() : 1 - h.brakes());
			// 0x6A4FBA: the brake holds the front wheels only. The original also means to turn the rear aside, but gives the place of the
			// wheel for the force and the force for the place, so that next to nothing comes of it.
			boolean free = burning && !front && pulls;
			if (free) {
				brakes = 0;
				turn(points[1], new Vector3d());
			}
			for (int i = front ? 0 : 1; i < 4; i += 2) {
				if (contact[i] <= 0) {
					continue;
				}
				double load = Math.min(2, (1 - pressed[i]) * 4 * h.spring() * 2 * (front ? h.bias() : 1 - h.bias()));
				double adhesion = rain * GROUND[ground] * grip * load * 2 * (front ? h.traction() : 1 - h.traction()) * time;
				adhesion *= ground <= ROAD ? 1 : (h.flags() & OFF_ROAD_BEST) != 0 ? 1.4 : (h.flags() & OFF_ROAD) != 0 ? 1.15 : 1;
				boolean flat = (burst >> (i == 0 ? 3 : i == 1 ? 2 : i == 2 ? 1 : 0) & 1) != 0;
				roll(i, angle, touching, pulls ? thrust : 0, brakes, free ? 0 : flat ? adhesion * FLAT : adhesion, flat);
				if (pulls && gas < 0 && state[i] == SPINS) {
					state[i] = ROLLS;
				}
			}
		}
	}

	/** Grip of a tyre without air, 0x6B0ADD. */
	private static final double FLAT = 0.5;

	/** A tyre on the road, 0x6D6C00. */
	private void roll(int i, double angle, int touching, double thrust, double brakes, double adhesion, boolean flat) {
		Vector3d ahead = new Vector3d(nose.x, nose.y, 0).normalize().rotateZ(angle);
		Vector3d aside = new Vector3d(ahead.y, -ahead.x, 0);
		double along = speeds[i].dot(ahead);
		double across = speeds[i].dot(aside);
		if (state[i] != ROLLS) {
			carsSlipped = true;
			adhesion *= h.loss() * (state[i] == SPINS ? 1 - Math.abs(gas) * 0.2 : 1);
		}
		int now = ROLLS;
		double side = -across / touching;
		if (flat && across != 0) {
			side += (Math.random() * 2 - 1) * 0.13 * Math.min(along, 0.3);
		}
		boolean drives = brakes == 0 && thrust != 0;
		double force = 0;
		if (drives) {
			force = thrust;
			side = Math.clamp(side, -adhesion, adhesion);
		} else if (along != 0) {
			force = -along / touching;
			if (brakes == 0 && Math.abs(gas) < 0.01) {
				brakes = ROLLING / mass * (mass < 500 ? 0.1 : 1);
			}
			if (brakes > adhesion) {
				now = Math.abs(along) > 0.005 ? BLOCKED : now;
			} else {
				force = Math.clamp(force, -brakes, brakes);
			}
		}
		double all = Math.hypot(side, force);
		if (all > adhesion) {
			if (now != BLOCKED) {
				now = drives && adhesion * (along > 0.15 && i % 2 == 0 ? 0.6 : 0.3) < Math.abs(force) ? SPINS : SLIDES;
			}
			double kept = carsSlipped ? 1 : h.loss() * (now == SPINS ? 1 - Math.abs(gas) * 0.2 : 1);
			side *= kept * adhesion / all;
			force *= kept * adhesion / all;
		}
		state[i] = now;
		if (side == 0 && force == 0) {
			return;
		}
		Vector3d push = new Vector3d().fma(force, ahead).fma(side, aside);
		velocity.add(push);
		double level = h.dive() > 0 && brakes != 0 && !drives ? h.dive() : h.dive() > 0 && drives ? h.dive() * 0.5 : 0;
		Vector3d tilt = new Vector3d(push).fma(-level * force, ahead);
		double size = tilt.length();
		if (size > 0) {
			Vector3d arm = new Vector3d(points[i]).cross(tilt).div(size);
			turn(tilt.div(arm.lengthSquared() / h.turn() + 1 / mass), points[i]);
		}
	}

	/** Slows the nodding and swaying of a bike, 0x6B93DA. */
	private void balance(double time) {
		double nod = spin.dot(right);
		double sway = spin.dot(nose);
		double keep = 0.9995;
		double wild = 1;
		if (pressed[0] >= 1 && pressed[1] >= 1) {
			wild = 100;
			boolean rear = pressed[2] < 1 || pressed[3] < 1;
			keep = rear && nose.z > 0 ? keep - Math.min(0.05, Math.abs(bike.wheelie() - nose.z) * 0.2) : 0.98;
		} else if (contact[2] <= 0 && contact[3] <= 0) {
			wild = 100;
			if (nose.z < 0) {
				keep *= Math.min(0.075, Math.abs(bike.stoppie() - nose.z) * 0.25) + 0.9;
			}
		}
		spin.fma(nod * (Math.pow(keep / (1 + nod * nod * wild), time) - 1), right);
		spin.fma(sway * (Math.pow(0.9 / (1 + sway * sway * 1000), time) - 1), nose);
	}

	/** What keeps a bike upright and on one wheel, 0x6BC192. */
	private void upright(double time) {
		spin.fma(0.07 * Math.clamp(right.z, -1, 1) * time, nose);
		boolean front = contact[0] > 0 || contact[1] > 0;
		boolean rear = contact[2] > 0 || contact[3] > 0;
		if (front == rear) {
			return;
		}
		double fast = velocity.length();
		if (rear && nose.z > 0) {
			double off = bike.wheelie() - nose.z;
			off = off > 0.15 ? Math.max(0, 0.3 - off) : off < -0.08 ? Math.min(0, -0.14 - off) : off;
			spin.fma(off * bike.wheelieHold() * Math.min(0.1, fast) * time * 0.5, right);
			spin.fma(-bike.turn() * steer * time * 0.5, over);
			velocity.fma(fast * fast * bike.turn() * steer * time * 0.01, right);
			lean -= 0.1 * steer * time;
		} else if (front && nose.z < 0) {
			double off = bike.stoppie() - nose.z;
			off = off > 0.15 ? Math.max(0, 0.3 - off) : off < -0.15 ? Math.min(0, -0.3 - off) : off;
			spin.fma(off * bike.stoppieHold() * Math.min(0.1, fast) * time * 0.5, right);
			turn(new Vector3d(right).mul(-velocity.dot(right) * h.turn() * time * 0.05), new Vector3d(right.y, -right.x, 0).normalize());
		}
	}

	private void ride(double time, double forward, boolean handbrake, boolean running, int burst, int ground) {
		double thrust = running || bicycle ? accelerate(forward, time, 1) : 0;
		double grip = GRIP * h.grip() * 0.25;
		boolean slow = Math.abs(velocity.x) < 0.01 && Math.abs(velocity.y) < 0.01 && steer == 0;
		if (!slow && forward > 0.01 && (contact[0] > 0 || contact[1] > 0)) {
			double hold = GROUND[ROAD] * bike.steer() * grip * 4 * (ground == 3 || ground == 4 ? bike.slip() : 1);
			double most = asin(hold / (forward * forward)) / h.lock();
			steer *= Math.min(1, steer < 0 && lean < 0 || steer > 0 && lean > 0 ? most * 2 : most);
		}
		Vector3d before = new Vector3d(velocity);
		boolean rearFirst = (h.flags() & REAR_FIRST) != 0;
		for (int turn = 0; turn < 2; turn++) {
			boolean front = turn == 0 != rearFirst;
			int first = front ? 0 : 2;
			if (contact[first] <= 0 && contact[first + 1] <= 0) {
				continue;
			}
			int line = pressed[first] < pressed[first + 1] ? first : first + 1;
			int source = front ? 0 : 3;
			double end = upper[source].z - pressed[line] * (h.upper() - h.lower()) - radius[front ? 0 : 1];
			points[line] = whole(new Vector3d(0, upper[source].y, end));
			speeds[line] = speed(points[line]);
			double adhesion = rain * GROUND[ground] * grip * 2 * (front ? h.traction() : 1 - h.traction()) * time;
			if ((burst >> (front ? 1 : 0) & 1) != 0) {
				adhesion *= 0.4;
			}
			double brakes = !front && handbrake ? LOCKED : h.brake() * ENGINE * brake * time * 2 * (front ? h.brakes() : 1 - h.brakes());
			if (!front) {
				double spun = 0;
				if (handbrake) {
					warm = 1;
				} else if (burning) {
					spun = 1;
					brakes = 0;
					adhesion = 0;
				} else if (warm < 1 && gas > 0.75) {
					spun = 1 - warm;
					adhesion *= warm;
				}
				if (spun > 0) {
					// Here too the force and the place are exchanged, 0x6BB2D4.
					turn(points[line], new Vector3d(right).mul(-0.0007 * h.turn() * steer * spun * time));
				}
			}
			tyre(front ? 0 : 1, line, front ? steer : 0, front ? 0 : thrust, brakes, adhesion);
		}
		warm = burning && state[1] == SPINS ? Math.max(0, warm - 0.002 * time) : Math.min(1, warm + 0.005 * time);
		double pull = 0;
		if (contact[0] > 0 || contact[1] > 0 || contact[2] > 0 || contact[3] > 0) {
			pull = (velocity.x - before.x) * nose.y - (velocity.y - before.y) * nose.x;
		}
		double wanted = Math.asin(Math.clamp(pull / (Math.max(0.01, time) * GRAVITY), -bike.lean(), bike.lean()));
		double keep = Math.pow(bike.answer(), time);
		lean = lean * keep + wanted * (1 - keep);
	}

	/** A tyre of a bike, 0x6D73B0. */
	private void tyre(int which, int line, double angle, double thrust, double brakes, double adhesion) {
		Vector3d ahead = new Vector3d(nose.x, nose.y, 0).normalize().rotateZ(angle);
		Vector3d aside = new Vector3d(ahead.y, -ahead.x, 0);
		double along = speeds[line].dot(ahead);
		double across = speeds[line].dot(aside);
		bikesSlipped |= state[which] != ROLLS;
		if (bikesSlipped) {
			adhesion *= h.loss();
		}
		int now = ROLLS;
		double side = -across / 2;
		boolean drives = brakes == 0 && thrust != 0;
		boolean braked = brakes != 0;
		double force = 0;
		if (drives) {
			force = thrust;
			side = Math.clamp(side, -adhesion, adhesion);
		} else if (along != 0) {
			force = -along / 2;
			if (!braked && Math.abs(gas) < 0.01) {
				if (!bicycle) {
					brakes = ROLLING * 0.6 / (mass + 200);
				} else if (Math.abs(force) < 0.05) {
					brakes = ROLLING * 0.5 / (mass + 200);
				}
			}
			if (brakes <= adhesion) {
				force = Math.clamp(force, -brakes, brakes);
			} else if (Math.abs(along) > 0.005) {
				now = BLOCKED;
			}
		}
		double all = Math.hypot(side, force);
		if (all > adhesion) {
			if (now != BLOCKED) {
				now = drives && along < 0.1 ? SPINS : SLIDES;
			}
			double kept = bikesSlipped ? 1 : h.loss();
			side *= kept * adhesion / all;
			force *= kept * adhesion / all;
		}
		state[which] = now;
		if (side == 0 && force == 0) {
			return;
		}
		Vector3d push = new Vector3d().fma(force, ahead).fma(side, aside);
		velocity.add(push);
		double size = push.length();
		Vector3d arm = new Vector3d(points[line]).cross(push).div(size);
		push.div(arm.lengthSquared() / h.turn() + 1 / mass);
		double sideways = push.dot(right);
		double x = points[line].dot(right);
		double y = points[line].dot(nose);
		if (which != 1 || !braked && thrust >= 0) {
			turn(new Vector3d(push).fma(-sideways, right).mul(2), new Vector3d(points[line]).fma(-x, right));
		}
		turn(new Vector3d(right).mul(sideways), new Vector3d(nose).mul(y));
	}
}
