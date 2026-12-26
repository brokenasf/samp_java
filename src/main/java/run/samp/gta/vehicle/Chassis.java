package run.samp.gta.vehicle;

import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.jspecify.annotations.Nullable;

/**
 * Body on springs, after CAutomobile::ProcessControl, 0x6B1880, CBike::ProcessControl, 0x6B9250, and CTrailer::ProcessControl, 0x6CED20,
 * of the original game: engine, brakes, tyres, springs, air. Distances are in metres, time is in steps of a fiftieth of a second.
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
	public static final int ROAD = 2;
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
	/** Height of the centre of mass of a bike with a rider or on its stand. */
	private static final double HEART = 0.1;
	private static final double CALM = 0.04;
	/** Turning in the air by the sticks, 0x871034, and the turn at which it stops, 0x87103C. */
	private static final double TUMBLE = 0.0007;
	private static final double TUMBLE_LIMIT = 0.02;
	/** Speed of a car that hangs on an edge with one axle, 0x6B0439. */
	private static final double HANGING = 0.02;
	/** Lines of the legs of a trailer. */
	private static final int LEGS = 4;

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

	// ---------- springs: front left, rear left, front right, rear right, both legs of a trailer; two at each wheel of a bike ----------

	private final Vector3d[] upper;
	private final Vector3d[] lower;
	/** Part of the line above the spring. */
	private final double[] free;
	private final double[] pressed;
	private final double[] contact = new double[4];
	private final int[] state = new int[LEGS + 2];
	private final Vector3d[] points;
	private final Vector3d[] speeds;
	/** Of the ground at every wheel: its normal, its group, and the part of the grip that the rain leaves. */
	private final Vector3d[] normals;
	private final int[] grounds = new int[LEGS + 2];
	private final double[] rain = {1, 1, 1, 1, 1, 1};
	private final double[] radius;
	/** How far the legs of a trailer are let down, from 0 to 1; NaN without legs. */
	private double legs = Double.NaN;
	private boolean towed;
	private final boolean flat;
	private final @Nullable Wings wings;
	/** Of the few that swim; null for what sinks. */
	private final @Nullable Buoyancy floats;
	/** The rider leans back, 1, or ahead, -1. */
	private double bent;
	private final double middle;
	/** The right and the rear end of the collision. */
	private final double wide;
	private final double belly;
	private final double tail;

	private final double rest;
	private final double restPitch;
	private double brake;
	private double water = Double.NaN;
	private double lean;
	/** Gas and brake together at a standstill: the driven rear wheels spin freely. */
	private boolean burning;
	/** An empty bike is on its side stand; without it and without a rider nothing keeps the bike upright. */
	private boolean stands = true;
	/** Grip that a bike keeps after such spinning. */
	private double warm = 1;

	/**
	 * wheels: place of the front left, rear left, front right and rear right one, or of the front and rear one of a bike. sizes: diameters.
	 * shape and box: spheres and corners of the collision. trails: a trailer with legs, flat: one without. wings: of an aircraft.
	 */
	Chassis(Handling handling, Handling.@Nullable Bike bike, boolean bicycle, float[][] wheels, float frontWheel, float rearWheel, float[] shape,
			float[] box, boolean trails, boolean flat, @Nullable Wings wings) {
		super(handling, bike == null ? handling.wheels().centre()[2] : HEART, shape);
		h = handling.wheels();
		this.bike = bike;
		this.bicycle = bicycle;
		this.wings = wings;
		middle = h.centre()[1];
		this.flat = flat;
		floats = wings != null && wings.floats() ? new Buoyancy(handling, new double[] {box[0], box[1], box[2]}, new double[] {box[3], box[4], box[5]},
				Buoyancy.FULL) : null;
		wide = box[3];
		belly = (box[2] + box[5]) / 2;
		tail = box[1];
		int lines = trails ? 6 : 4;
		upper = new Vector3d[lines];
		lower = new Vector3d[lines];
		free = new double[lines];
		pressed = new double[lines];
		points = new Vector3d[lines];
		speeds = new Vector3d[lines];
		normals = new Vector3d[lines];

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
		}
		if (trails) {
			// 0x6CF1A0: the legs stand where the wheels would carry the trailer level.
			double ahead = Math.abs(box[4]);
			double part = ahead / (Math.abs(upper[0].y + upper[1].y) / 2 + ahead);
			double stands = (1 - part / (4 * h.spring())) * (h.upper() - h.lower()) + radius[0] - upper[0].z;
			for (int i = LEGS; i < lines; i++) {
				double side = i == LEGS ? box[0] : -box[0];
				upper[i] = new Vector3d(side, box[4], box[5]);
				lower[i] = new Vector3d(side, box[4], box[5] - (box[5] + stands) / (1 - (1 - part) / 3));
			}
			legs = 1;
		}
		for (int i = 0; i < lines; i++) {
			points[i] = new Vector3d();
			speeds[i] = new Vector3d();
			normals[i] = new Vector3d(0, 0, 1);
			pressed[i] = 1;
		}
		boolean cars = carsSlipped;
		boolean bikes = bikesSlipped;
		Around road = Around.flat(ROAD);
		place.z = -lower[0].z * 0.9;
		press(road);
		for (int i = 0; i < 250; i++) {
			control(1, Sticks.NONE, true, 0);
			advance(1, road);
			velocity.x = 0;
			velocity.y = 0;
		}
		carsSlipped = cars;
		bikesSlipped = bikes;
		rest = place.z;
		restPitch = Math.asin(nose.z);
		if (wings != null) {
			wings.stop();
		}
	}

	private boolean front(int line) {
		return bike != null ? line < 2 : line % 2 == 0;
	}

	/** The sticks and pedals of the driver from -1 to 1: gas, right, back, the rudder to the right. both: gas and brake together, with no pedal then. */
	public record Sticks(double pedal, boolean both, double side, double back, double rudder, boolean handbrake) {
		public static final Sticks NONE = new Sticks(0, false, 0, 0, 0, false);
	}

	@Override
	public void start(Vector3d at, Quaterniond turn, Vector3d speed, Vector3d turning) {
		super.start(at, turn, speed, turning);
		double ahead = velocity.dot(nose);
		gear = ahead > 0.05 ? 1 : 0;
		double begin = top / h.gears() * (1 - 0.6667);
		revs = bike != null ? 0 : gear == 0 ? begin / (begin - down[0]) : (ahead + begin) / (up[1] + begin);
		clutch = 1;
		wheel = 0;
		lean = 0;
		warm = 1;
		bent = 0;
		stands = !tilted();
		java.util.Arrays.fill(state, ROLLS);
		java.util.Arrays.fill(pressed, 1);
		java.util.Arrays.fill(contact, 0);
	}

	/** On a flat road at the height zero, heading north, with a speed ahead. */
	public void start(double ahead) {
		start(new Vector3d(0, 0, rest), new Quaterniond().rotateX(restPitch), new Vector3d(0, ahead, 0), new Vector3d());
		press(Around.flat(ROAD));
	}

	/** Lies on its side, its nose or its roof and has stopped. */
	public boolean fallen() {
		return over.z < 0.3 && velocity.length() < 0.02;
	}

	/** The side stand does not hold a bike that leans more, 0x6B936E. */
	private boolean tilted() {
		return Math.abs(right.z) > 0.35 || Math.abs(nose.z) > 0.5;
	}

	/** The rider has been thrown off: the bike goes on without a side stand, 0x4BA54B. */
	public void topple() {
		stands = false;
		// It would stand on its edge for ever.
		spin.fma(right.z > 0 ? -0.005 : 0.005, nose);
	}

	@Override
	double fist() {
		return bike != null && !bicycle ? 3 : 1;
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

	/** The aircraft; null for everything else. */
	public @Nullable Wings wings() {
		return wings;
	}

	@Override
	boolean light() {
		return bike != null;
	}

	/** Whether another vehicle pulls this one: then a trailer draws its legs in. */
	public void towed(boolean on) {
		towed = on;
	}

	/** Baggage trailers hang on the hook only ahead and aside, 0x6D0AF0. */
	boolean flat() {
		return flat;
	}

	/** One step on its own. */
	public void step(double time, Sticks sticks, boolean running, int burst, Around around) {
		control(time, sticks, running, burst);
		advance(time, around);
	}

	/**
	 * Everything that changes the speeds. burst: bits of the tyres in the order of the damage status: rear right, front right, rear left,
	 * front left. The body is moved by {@link #advance} afterwards.
	 */
	public void control(double time, Sticks sticks, boolean running, int burst) {
		if (wings == null) {
			double pedal = sticks.pedal;
			pedals(running || pedal * velocity.dot(nose) < 0 ? pedal : 0, sticks.both && running && !bicycle);
			steer(sticks.side, h.lock(), time);
		} else {
			wings.sticks(this, sticks, running, time);
			gas = 0;
			burning = false;
			brake = wings.brake();
			steer = wings.wheel() * h.lock();
			drag = wings.drag(this);
		}
		stands = (stands || driven()) && !tilted();
		boolean held = driven() || stands;
		if (bike != null && held) {
			bend(time, sticks);
			balance(time);
		} else if (bike != null) {
			centre(middle, belly);
			if (velocity.length() < CALM) {
				// Our balls are rounder than the road is flat: without this a lying bike rocks for half a minute.
				spin.mul(Math.pow(0.95, time));
			}
		} else if (wings == null && flying()) {
			tumble(time, sticks);
		}
		if (touches()) {
			for (int i = 0; i < 4; i++) {
				if (pressed[i] < 1 && grounds[i] == SAND) {
					sink(time);
					break;
				}
			}
		}
		legs(time);
		fall(time);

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
			car(time, forward, sticks.handbrake && wings == null, running, burst);
			drag(time);
		} else {
			ride(time, forward, sticks.handbrake, running, burst);
		}
		if (wings != null) {
			wings.fly(this, time);
		}
		if (floats != null && !Double.isNaN(water)) {
			swim(time);
		}
		if (gas == 0 && Math.abs(velocity.x) < 0.005 && Math.abs(velocity.y) < 0.005 && Math.abs(velocity.z) < 0.005 && touches()
				&& (wings == null || !wings.lifts() && !wings.cushion())) {
			velocity.zero();
			spin.z = 0;
		}
		if (bike != null && held) {
			upright(time);
		} else if (bike != null) {
			lean *= 0.9;
		}
	}

	@Override
	public void advance(double time, Around around) {
		super.advance(time, around);
		press(around);
		water = around.water;
	}

	/** Wheels on the ground. */
	public int wheels() {
		int count = 0;
		for (double left : contact) {
			count += left > 0 ? 1 : 0;
		}
		return count;
	}

	double tail() {
		return tail;
	}

	/** None of the wheels is on the ground. */
	public boolean flying() {
		return contact[0] <= 0 && contact[1] <= 0 && contact[2] <= 0 && contact[3] <= 0;
	}

	/** A car in the air turns after the sticks while there is no gas, 0x6B4E14. */
	private void tumble(double time, Sticks sticks) {
		double force = TUMBLE * Math.min(1, 3000 / inertia) * time;
		if (sticks.handbrake) {
			if (willing(over, sticks.side)) {
				twist(force * sticks.side, right, nose);
			}
		} else if (gas <= 0 && willing(nose, sticks.side)) {
			twist(force * sticks.side, right, over);
		}
		if (gas <= 0 && willing(right, sticks.back)) {
			twist(force * sticks.back, over, nose);
		}
	}

	private boolean willing(Vector3d axis, double stick) {
		double turns = spin.dot(axis);
		return stick < 0 && turns < TUMBLE_LIMIT || stick > 0 && turns > -TUMBLE_LIMIT;
	}

	/** The rider moves the weight and pulls at the handlebars, 0x6BCA09. */
	private void bend(double time, Sticks sticks) {
		bent = Math.clamp(bent + (sticks.back - bent) * 0.2 * time, -1, 1);
		boolean back = bent > 0;
		centre(middle - (back ? bike.backCentre() : bike.aheadCentre()) * bent, HEART);
		double fast = Math.min(0.1, velocity.length());
		double pedal = back ? gas : brake;
		twist((back ? bike.backForce() : bike.aheadForce()) * bent * fast * (Math.max(fast / 0.1, pedal) + pedal) * 0.5 * time, over, nose);
	}

	/** The water carries it now. */
	boolean swims() {
		return floats != null && floats.lift > 0;
	}

	/** 0x6A8C00, without waves and splashes. */
	private void swim(double time) {
		floats.act(this, place.z - water, time);
		if (floats.lift > 0) {
			velocity.z += floats.lift / mass;
			double kept = Math.pow(Math.max(0.5, 1 - floats.lift / (time * mass * GRAVITY * 1.05) * 1.5 * 0.05), time);
			velocity.mul(kept);
			spin.mul(kept);
		}
	}

	/** The legs of a trailer go down when nothing carries it, 0x6CED20. */
	private void legs(double time) {
		if (towed) {
			legs = Math.max(0, legs - 0.002 * time);
		} else {
			legs = Math.min(1, legs + (legs > 0.1 ? 0.002 : 0.0005) * time);
		}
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

	public boolean touches() {
		return pressed[0] < 1 || pressed[1] < 1 || pressed[2] < 1 || pressed[3] < 1;
	}

	/** Friction group of the ground under a wheel; -1 in the air. */
	public int ground(int line) {
		return contact[line] > 0 ? grounds[line] : -1;
	}

	/** Ends of the lines on the road; to be called after a start, or a vehicle at rest falls through the first step and settles lower. */
	public void press(Around around) {
		for (int i = 0; i < upper.length; i++) {
			Vector3d from = whole(upper[i]);
			Vector3d to = whole(lower[i]);
			boolean out = wings != null && wings.gearUp();
			Around.Touch touch = out ? null : around.line(new Vector3d(from).add(place), new Vector3d(to).add(place));
			pressed[i] = touch == null ? 1 : touch.depth();
			points[i] = from.lerp(to, pressed[i]);
			if (touch != null) {
				normals[i] = touch.normal();
				grounds[i] = around.group(touch.surface());
				rain[i] = around.grip(touch.surface());
			}
		}
	}

	/** A car that lies on the wheels of one side is pushed over, 0x6B042B. */
	private void hang() {
		boolean left = pressed[0] < 1 || pressed[1] < 1;
		boolean aside = pressed[2] < 1 || pressed[3] < 1;
		if (left == aside || Math.abs(velocity.dot(nose)) >= HANGING || Math.abs(nose.y * right.x - nose.x * right.y) >= 0.6) {
			return;
		}
		double force = 0.0025 * (left ? -1 : 1);
		turn(new Vector3d(over).mul(force * inertia), new Vector3d(right).mul(wide));
		velocity.add(-nose.y * force, nose.x * force, 0);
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

	/** 0x6AFB10 with 0x543D60 and 0x543E90; the legs of a trailer after 0x6CF6A0. */
	private void springs(double time) {
		double[] force = new double[upper.length];
		double[] tight = pressed.clone();
		for (int i = LEGS; i < tight.length; i++) {
			tight[i] = legs > 0.1 && pressed[i] < legs ? pressed[i] / legs : 1;
		}
		for (int i = 0; i < force.length; i++) {
			if (tight[i] < 1) {
				double strength = i >= LEGS ? 1.5 : h.spring() * (front(i) ? h.bias() : 1 - h.bias());
				force[i] = (1 - tight[i]) * time * mass * strength * 0.016;
				push(new Vector3d(wings != null && wings.cushion() ? over : normals[i]).mul(force[i]), points[i]);
			}
		}
		for (int i = 0; i < force.length; i++) {
			speeds[i] = speed(points[i]);
		}
		for (int i = 0; i < force.length; i++) {
			if (tight[i] >= 1) {
				continue;
			}
			// Along the way down, as the original counts.
			Vector3d down = normals[i].z > 0.35 ? new Vector3d(normals[i]).negate() : new Vector3d(over).negate();
			double fall = speeds[i].dot(down);
			double now = speed(points[i]).dot(down);
			double stop = -Math.min(time * (i >= LEGS ? 0.1 : h.damping()), 0.25) * fall;
			if (stop > 0 && stop + now > 0 || stop < 0 && stop + now < 0) {
				stop = stop * now < 0 ? -now : 0;
			}
			push(down.mul(Math.min(stop * weight(points[i], down), Math.abs(force[i]) * 0.999)), points[i]);
		}
		if (bike == null && wings == null) {
			hang();
		}
	}

	private static double asin(double value) {
		return Math.asin(Math.min(1, value));
	}

	private void car(double time, double forward, boolean handbrake, boolean running, int burst) {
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
		if (wings == null && forward > 0.01 && (contact[0] > 0 || contact[2] > 0)) {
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
				int ground = grounds[i];
				double adhesion = rain[i] * GROUND[ground] * grip * load * 2 * (front ? h.traction() : 1 - h.traction()) * time;
				adhesion *= ground <= ROAD ? 1 : (h.flags() & OFF_ROAD_BEST) != 0 ? 1.4 : (h.flags() & OFF_ROAD) != 0 ? 1.15 : 1;
				boolean flat = (burst >> (i == 0 ? 3 : i == 1 ? 2 : i == 2 ? 1 : 0) & 1) != 0;
				roll(i, angle, touching, pulls ? thrust : 0, brakes, free ? 0 : flat ? adhesion * FLAT : adhesion, flat);
				if (pulls && gas < 0 && state[i] == SPINS) {
					state[i] = ROLLS;
				}
			}
		}
	}

	/** The legs of a trailer slide over the ground, 0x6CFA85. */
	private void drag(double time) {
		for (int i = LEGS; i < upper.length; i++) {
			if (legs > 0.1 && pressed[i] < legs) {
				speeds[i] = speed(points[i]);
				double load = Math.min(2, (1 - pressed[i] / legs) * 4 * h.spring());
				roll(i, 0, 2, 0, LOCKED, rain[i] * RUB[grounds[i]] * GRIP * h.grip() * 0.25 * load * time, false);
			}
		}
	}

	/** Grip of a tyre without air, 0x6B0ADD. */
	private static final double FLAT = 0.5;

	/** Where a wheel turned to the left points along the ground. */
	private Vector3d along(double angle, Vector3d normal) {
		Vector3d way = new Vector3d(nose).mul(Math.cos(angle)).fma(-Math.sin(angle), right);
		return way.fma(-way.dot(normal), normal).normalize();
	}

	/** A tyre on the road, 0x6D6C00. */
	private void roll(int i, double angle, int touching, double thrust, double brakes, double adhesion, boolean flat) {
		Vector3d ahead = along(angle, normals[i]);
		Vector3d aside = new Vector3d(ahead).cross(normals[i]).normalize();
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
				brakes = wings != null ? 0 : ROLLING / mass * (mass < 500 ? 0.1 : 1);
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
		spin.fma(0.07 * Math.clamp(right.dot(up()), -1, 1) * time, nose);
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

	/** The normal of the ground under all wheels that touch it. */
	private Vector3d up() {
		Vector3d sum = new Vector3d();
		for (int i = 0; i < 4; i++) {
			if (contact[i] > 0) {
				sum.add(normals[i]);
			}
		}
		return sum.lengthSquared() > 0 ? sum.normalize() : sum.set(0, 0, 1);
	}

	private void ride(double time, double forward, boolean handbrake, boolean running, int burst) {
		double thrust = running || bicycle ? accelerate(forward, time, 1) : 0;
		double grip = GRIP * h.grip() * 0.25;
		boolean slow = Math.abs(velocity.x) < 0.01 && Math.abs(velocity.y) < 0.01 && steer == 0;
		if (!slow && forward > 0.01 && (contact[0] > 0 || contact[1] > 0)) {
			double hold = GROUND[ROAD] * bike.steer() * grip * 4 * (grounds[pressed[0] < pressed[1] ? 0 : 1] > ROAD ? bike.slip() : 1);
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
			double adhesion = rain[line] * GROUND[grounds[line]] * grip * 2 * (front ? h.traction() : 1 - h.traction()) * time;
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
			pull = new Vector3d(nose).cross(up()).normalize().dot(velocity.sub(before, new Vector3d()));
		}
		double wanted = Math.asin(Math.clamp(pull / (Math.max(0.01, time) * GRAVITY), -bike.lean(), bike.lean()));
		double keep = Math.pow(bike.answer(), time);
		lean = lean * keep + wanted * (1 - keep);
	}

	/** A tyre of a bike, 0x6D73B0. */
	private void tyre(int which, int line, double angle, double thrust, double brakes, double adhesion) {
		Vector3d ahead = along(angle, normals[line]);
		Vector3d aside = new Vector3d(ahead).cross(normals[line]).normalize();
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
