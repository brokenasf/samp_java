package run.samp.client.world.vehicle;

import net.minecraft.world.phys.Vec3;

import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;

import run.samp.client.world.Physics;
import run.samp.gta.vehicle.Chassis;
import run.samp.gta.vehicle.Handling;
import run.samp.gta.vehicle.Hull;
import run.samp.gta.vehicle.Rails;
import run.samp.gta.vehicle.VehicleModel;

/** Place and speed of one vehicle, in game axes and metres per second: driven here, coasting, or following the reports of others. */
public final class Motion {
	public static final float TICK = 0.05f;
	/** Speeds on the wire are in fiftieths of a metre per second. */
	public static final float WIRE = 50;
	/** 0.008 per step of the original game. */
	private static final float GRAVITY = 20;
	/** The original puts vehicles farther away than this straight to the reported place. */
	private static final float SNAP = 8;
	private static final float SNAP_HEIGHT = 2;
	private static final float CORRECTION = 0.12f;
	/** Ticks without a report after which a vehicle is no longer carried by its last speed. */
	private static final int SILENCE = 20;
	/** The same for turning. */
	private static final int TURN_SILENCE = 4;
	/** Seconds between two reports from which the speed of turning can be told, and the fastest turn that is no tumble. */
	private static final float SHORT = 0.03f;
	private static final float LONG = 0.5f;
	private static final float TUMBLE = 6;

	/** Steps of the original in one tick: two and a half, counted as three shorter ones, as at sixty frames a second. */
	private static final int STEPS = 3;
	private static final double SPAN = TICK / Chassis.STEP / STEPS;

	private static final float REVERSE = 10;
	/** Acceleration that tyres with a traction of 1 can pass to the road. */
	private static final float HOLD = 14;
	private static final float BODY = 1.5f;
	/** Half the width of the columns that touch the walls. */
	private static final float COLUMN = 0.3f;
	private static final float GRIP = 0.45f;
	private static final float SLIDE = 0.96f;
	private static final float SIDE_FORCE = 16;
	private static final float BOUNCE = 1.15f;
	private static final float SPIN_UP = 0.012f;
	private static final float ROTOR = 0.9f;
	private static final float CLIMB = 11;
	private static final float STILL = 0.15f;
	private static final float DROP = 1;

	/** What the driver does: from -1 to 1 forward, to the right and up. both: gas and brake together, with no throttle then. */
	public record Controls(int throttle, boolean both, int steering, int lift, boolean handbrake) {
		public static final Controls NONE = new Controls(0, false, 0, 0, false);
	}

	/** Speed against an obstacle and the side it is on, in the axes of the vehicle. */
	public record Impact(float speed, Vector3f side) {
	}

	private final VehicleModel type;
	private final Physics physics;
	public final Vector3f at;
	public final Quaternionf turn;
	public final Vector3f velocity = new Vector3f();
	private final Vector3f from;
	private final Quaternionf fromTurn;
	private final Vector3f target;
	private final Quaternionf targetTurn;
	/** Turning between the last two reports, in radians per second about the axes of the world. */
	private final Vector3f rate = new Vector3f();
	private final Quaternionf told = new Quaternionf();
	private long heard;
	private int silent = SILENCE;
	private final Rails rails;
	/** Place on the railway; null for everything else and while the reports of others move the train. */
	private Rails.@Nullable Spot spot;
	/** 1 or -1: whether the nose points along the line. */
	private int along;

	private float heading;
	/** Heights of the road under the corners; null until the vehicle moves by itself. */
	private float @Nullable [] ground;
	private boolean grounded = true;
	/** Null for what does not drive on wheels, and until it moves by itself. */
	private @Nullable Chassis chassis;
	private @Nullable Hull hull;
	private float tilt;
	/** Height of the plane through the corners at the origin. */
	private float plane;
	private static final float BUMP = 0.4f;
	private float steer;
	private float steerBefore;
	private float rolled;
	private float rolledBefore;
	private float spin;
	private float spinBefore;
	private float power;
	private float lean;
	private float pitch;

	public Motion(VehicleModel type, Physics physics, Rails rails, float[] position, float angle) {
		this.type = type;
		this.physics = physics;
		this.rails = rails;
		at = new Vector3f(position);
		from = new Vector3f(at);
		target = new Vector3f(at);
		turn = new Quaternionf().rotateZ((float) Math.toRadians(angle));
		fromTurn = new Quaternionf(turn);
		targetTurn = new Quaternionf(turn);
	}

	// ---------- reports of others ----------

	/**
	 * A report tells the place at the moment it arrived, and the last tick stood for another one: the vehicle has gone on since then.
	 * Taken as the place of the tick, it would throw a fast vehicle back or forth by up to a tick of its way.
	 */
	public void report(float[] position, Quaternionf rotation, float[] speed, long arrived, long clock) {
		float late = Math.clamp((clock - arrived) * 1e-9f, -LONG, LONG);
		velocity.set(speed).mul(WIRE);
		target.set(position).fma(late, velocity);
		targetTurn.set(rotation).normalize();
		float since = (arrived - heard) * 1e-9f;
		rate.zero();
		if (silent < SILENCE && since < LONG) {
			rate.set(between(told, targetTurn)).div(Math.max(SHORT, since));
			if (rate.length() > TUMBLE) {
				rate.zero();
			}
		}
		told.set(targetTurn);
		heard = arrived;
		advance(targetTurn, late);
		silent = 0;
		ground = null;
		spot = null;
		if (Math.abs(target.x - at.x) > SNAP || Math.abs(target.y - at.y) > SNAP || Math.abs(target.z - at.z) > SNAP_HEIGHT) {
			at.set(target);
			turn.set(targetTurn);
			from.set(at);
			fromTurn.set(turn);
		}
	}

	/** The turn from one pose to another: its axis in the world, as long as the angle. */
	private static Vector3f between(Quaternionf before, Quaternionf after) {
		Quaternionf change = new Quaternionf(after).mul(new Quaternionf(before).conjugate());
		float sign = change.w < 0 ? -2 : 2;
		return new Vector3f(change.x, change.y, change.z).mul(sign);
	}

	private void advance(Quaternionf pose, float seconds) {
		float speed = rate.length();
		if (speed > 1e-4f) {
			pose.premul(new Quaternionf().rotateAxis(speed * seconds, rate.x / speed, rate.y / speed, rate.z / speed));
		}
	}

	/** The server puts the vehicle somewhere. */
	public void place(float[] position) {
		at.set(position);
		rest();
	}

	/** A new vehicle comes down on its wheels when the road is near, a train is put on the rails. */
	public void drop() {
		if (type.kind == VehicleModel.Kind.TRAIN && locate()) {
			stand();
			rest();
			return;
		}
		double road = physics.floor(at.x, -at.y, at.z + reach());
		float height = (float) road + type.ride;
		if (type.kind != VehicleModel.Kind.BOAT && type.kind != VehicleModel.Kind.TRAIN && at.z - height < DROP) {
			at.z = height;
			if (type.stance != 0) {
				Vector3f nose = turn.transform(new Vector3f(0, 1, 0));
				turn.identity().rotateZ((float) Math.atan2(-nose.x, nose.y)).rotateX(type.stance);
			}
			rest();
		}
	}

	/** How far over the origin a road still lifts the vehicle: in the original it pushes out whatever part of the body is over it. */
	private float reach() {
		return Math.max(0.5f, type.high[2]);
	}

	public void face(float angle) {
		turn.identity().rotateZ((float) Math.toRadians(angle));
		rest();
	}

	/** Stays where it is. */
	public void rest() {
		velocity.zero();
		from.set(at);
		fromTurn.set(turn);
		target.set(at);
		targetTurn.set(turn);
		silent = SILENCE;
		ground = null;
		spot = null;
	}

	/** Pose given by something else, such as the truck in front of a trailer. */
	public void hold(Vector3f position, Quaternionf rotation) {
		at.set(position);
		turn.set(rotation);
		target.set(at);
		targetTurn.set(turn);
		ground = null;
		spot = null;
		velocity.set(at).sub(from).div(TICK);
	}

	/** Remembers the pose of the last tick. */
	public void begin() {
		from.set(at);
		fromTurn.set(turn);
		steerBefore = steer;
		rolledBefore = rolled;
		spinBefore = spin;
	}

	/** Follows the reports; steering is the stick of the driver, from -1 to 1. */
	public void follow(float steering, boolean engine) {
		if (silent < SILENCE) {
			silent++;
			target.fma(TICK, velocity);
		} else {
			velocity.zero();
		}
		at.lerp(target, CORRECTION).fma(silent < SILENCE ? TICK * (1 - CORRECTION) : 0, velocity);
		if (at.distanceSquared(target) < 1e-6f) {
			at.set(target);
		}
		if (silent < TURN_SILENCE) {
			advance(turn, TICK);
			advance(targetTurn, TICK);
		}
		turn.slerp(targetTurn, 0.4f);
		steer += (steering * -type.handling.steeringLock() * 0.6f - steer) * 0.3f;
		lean += ((type.kind.twoWheeled() ? steering * Math.min(1, velocity.length() / 25) * 0.5f : 0) - lean) * 0.2f;
		turnParts(engine);
	}

	private void turnParts(boolean engine) {
		rolled += forward() * TICK;
		power = Math.clamp(power + (engine ? SPIN_UP : -SPIN_UP / 2), 0, 1);
		spin += power * ROTOR;
	}

	// ---------- driving ----------

	/** Takes the wheel over from whoever reported the vehicle before. */
	private float[] corners() {
		if (ground == null) {
			Vector3f nose = turn.transform(new Vector3f(0, 1, 0));
			heading = (float) Math.atan2(-nose.x, nose.y);
			plane = at.z - type.ride;
			boolean aircraft = type.kind == VehicleModel.Kind.HELI || type.kind == VehicleModel.Kind.PLANE;
			if (aircraft) {
				pitch = (float) Math.asin(Math.clamp(nose.z, -1, 1));
			}
			ground = new float[type.kind.twoWheeled() ? 2 : 4];
			for (int i = 0; i < ground.length; i++) {
				Vector3f corner = turn.transform(new Vector3f(side(i), along(i), aircraft ? 0 : -type.ride)).add(at);
				if (aircraft) {
					corner.z = at.z - type.ride;
				}
				// A vehicle put into the road comes out of it instead of falling under it.
				double road = type.kind == VehicleModel.Kind.BOAT ? Double.NaN : physics.floor(corner.x, -corner.y, at.z + reach(), corner.z);
				ground[i] = Double.isNaN(road) ? corner.z : (float) road;
			}
		}
		return ground;
	}

	/** Corners: front left, front right, rear left, rear right; a bike has only the two in the middle. */
	private float side(int corner) {
		return type.kind.twoWheeled() ? 0 : (corner % 2 == 0 ? type.low[0] + COLUMN : type.high[0] - COLUMN);
	}

	private float along(int corner) {
		boolean front = type.kind.twoWheeled() ? corner == 0 : corner < 2;
		return front ? type.high[1] - COLUMN : type.low[1] + COLUMN;
	}

	/** One tick of the vehicle's own movement; the result tells what it has run into. */
	public @Nullable Impact move(Controls controls, boolean engine, int burst) {
		if (ground == null && type.kind == VehicleModel.Kind.TRAIN) {
			locate();
		}
		boolean taken = ground == null;
		corners();
		if (taken) {
			chassis = chassis == null ? type.chassis() : chassis;
			hull = hull == null ? type.hull() : hull;
			if (hull != null) {
				hull.start(across() / WIRE, along() / WIRE);
			}
			if (chassis != null) {
				chassis.start(across() / WIRE, along() / WIRE);
			}
		}
		Impact impact = switch (type.kind) {
			case BOAT -> sail(controls, engine);
			case HELI -> hover(controls, engine);
			case PLANE -> fly(controls, engine);
			case TRAIN -> spot == null ? roll(controls, engine, burst) : railway(spot, controls, engine);
			default -> chassis == null ? roll(controls, engine, burst) : drive(chassis, controls, engine, burst);
		};
		target.set(at);
		targetTurn.set(turn);
		silent = SILENCE;
		turnParts(engine);
		return impact;
	}

	/** The motor pulls weaker near the top speed, brakes come first, and nothing drives a vehicle whose engine is off. */
	private float accelerate(float speed, Controls controls, boolean engine, float top, float back) {
		Handling h = type.handling;
		int throttle = controls.throttle;
		if (throttle != 0 && speed * throttle < -0.5f) {
			return approach(speed, 0, Math.max(3, h.braking()) * TICK);
		}
		if (throttle == 0 || !engine) {
			return approach(speed, 0, (0.8f + speed * speed * 0.0012f) * TICK);
		}
		float limit = throttle > 0 ? top : back;
		boolean wheels = type.kind != VehicleModel.Kind.PLANE;
		float pull = Math.min(h.acceleration(), wheels ? Math.min(h.traction(), 0.85f) * HOLD : HOLD) * (throttle > 0 ? 1 : 0.6f) * Math.max(0.03f, 1 - speed * speed / (limit * limit));
		return Math.abs(speed) > limit ? approach(speed, throttle * limit, 3 * TICK) : approach(speed, throttle * limit, pull * TICK);
	}

	private static float approach(float value, float wanted, float step) {
		return value + Math.clamp(wanted - value, -step, step);
	}

	private void steer(Controls controls, float speed) {
		float lock = type.handling.steeringLock();
		float wanted = -controls.steering * lock / (1 + Math.abs(speed) * 0.06f);
		steer = approach(steer, wanted, lock * 5 * TICK);
	}

	/** Speed along the heading and to the right of it. */
	private float along() {
		return (float) (-Math.sin(heading) * velocity.x + Math.cos(heading) * velocity.y);
	}

	private float across() {
		return (float) (Math.cos(heading) * velocity.x + Math.sin(heading) * velocity.y);
	}

	/** Wheels on the road by the rules of the original; in the air the vehicle flies on as it was. */
	private @Nullable Impact drive(Chassis body, Controls controls, boolean engine, int burst) {
		float next = heading;
		if (grounded) {
			body.push(across() / WIRE, along() / WIRE);
			int surface = physics.surface(at.x, -at.y, at.z - type.ride);
			int under = type.ground(surface);
			body.wet(1 + type.wet(surface) * physics.wet);
			// Every wheel feels the road of its own place; the plane through the corners is only what the body is counted from.
			for (int i = 0; i < 4; i++) {
				double[] foot = body.foot(i);
				double x = at.x + Math.cos(heading) * foot[0] - Math.sin(heading) * foot[1];
				double y = at.y + Math.sin(heading) * foot[0] + Math.cos(heading) * foot[1];
				double flat = plane + Math.tan(pitch) * foot[1] - Math.tan(tilt) * foot[0];
				double road = physics.floor(x, -y, flat + BUMP, flat - 2 * BUMP);
				body.road(i, Double.isNaN(road) ? -2 * BUMP : road - flat);
			}
			for (int i = 0; i < STEPS; i++) {
				body.step(SPAN, controls.throttle, controls.both, controls.steering, controls.handbrake, engine, burst, under, -Math.sin(pitch), Math.sin(tilt));
			}
			next += (float) body.align();
			if (body.fallen()) {
				// The original throws the rider off; here the vehicle is put back on its wheels.
				body.start(0, 0);
			}
			float sin = (float) Math.sin(next);
			float cos = (float) Math.cos(next);
			float along = (float) body.velocity.y * WIRE;
			float across = (float) body.velocity.x * WIRE;
			velocity.x = -sin * along + cos * across;
			velocity.y = cos * along + sin * across;
			steer = (float) body.steer();
			lean = (float) body.lean();
		}
		return sweep(next, true);
	}

	/** Something on wheels that only rolls: a trailer, or a vehicle without data. */
	private @Nullable Impact roll(Controls controls, boolean engine, int burst) {
		Handling h = type.handling;
		float sin = (float) Math.sin(heading);
		float cos = (float) Math.cos(heading);
		float along = -sin * velocity.x + cos * velocity.y;
		float across = cos * velocity.x + sin * velocity.y;
		float next = heading;
		steer(controls, along);
		if (grounded) {
			float top = h.topSpeed() / (1 + 0.15f * Integer.bitCount(burst));
			if (controls.handbrake) {
				along = approach(along, 0, h.braking() * 0.7f * TICK);
			} else {
				along = accelerate(along, controls, engine, top, REVERSE);
			}
			if (Math.abs(along) > 0.5f || controls.throttle != 0 && engine) {
				along -= (float) Math.sin(pitch) * GRAVITY * 0.5f * TICK;
			}
			float rate = along * (float) Math.tan(steer) / type.wheelbase;
			float most = SIDE_FORCE * Math.max(0.5f, h.traction()) / Math.max(1, Math.abs(along));
			next += Math.clamp(rate, -most, most) * TICK;
			across *= controls.handbrake ? SLIDE : GRIP;
			if (Math.abs(along) < STILL && controls.throttle == 0) {
				along = 0;
			}
		}
		float newSin = (float) Math.sin(next);
		float newCos = (float) Math.cos(next);
		velocity.x = -newSin * along + newCos * across;
		velocity.y = newCos * along + newSin * across;
		lean += ((type.kind.twoWheeled() ? Math.clamp((float) Math.tan(steer) * along * along / type.wheelbase / GRAVITY, -0.8f, 0.8f) : 0) + lean) * -0.2f;
		return sweep(next, true);
	}

	/** Finds the railway under the train. */
	private boolean locate() {
		spot = rails.nearest(at);
		if (spot != null) {
			Vector3f way = spot.line().at(spot.place() + 1).sub(spot.line().at(spot.place()));
			along = way.dot(turn.transform(new Vector3f(0, 1, 0))) >= 0 ? 1 : -1;
		}
		return spot != null;
	}

	/** Both ends of a train are on the rails. Returns the direction of its nose. */
	private Vector3f stand() {
		float half = type.high[1] * 0.7f;
		Vector3f front = spot.line().at(spot.place() + along * half);
		Vector3f rear = spot.line().at(spot.place() - along * half);
		Vector3f way = new Vector3f(front).sub(rear);
		heading = (float) Math.atan2(-way.x, way.y);
		at.set(front).add(rear).mul(0.5f);
		at.z += type.ride;
		turn.identity().rotateZ(heading).rotateX((float) Math.atan2(way.z, Math.hypot(way.x, way.y)));
		return way.normalize();
	}

	/** Puts a carriage on the rails right behind this train or carriage; false when there are none. */
	public boolean pull(Motion carriage) {
		if (spot == null && !locate()) {
			return false;
		}
		carriage.along = along;
		carriage.spot = new Rails.Spot(spot.line(), spot.place() - along * (carriage.type.high[1] - type.low[1]));
		carriage.stand();
		Rails.Spot place = carriage.spot;
		carriage.hold(new Vector3f(carriage.at), new Quaternionf(carriage.turn));
		carriage.spot = place;
		return true;
	}

	/** Nothing turns or stops a train but its driver and the end of the line. */
	private @Nullable Impact railway(Rails.Spot now, Controls controls, boolean engine) {
		float speed = accelerate(forward(), controls, engine, type.handling.topSpeed(), REVERSE);
		float wanted = now.place() + along * speed * TICK;
		float place = now.line().limit(wanted);
		spot = new Rails.Spot(now.line(), place);
		velocity.set(stand()).mul(place == wanted ? speed : 0);
		return null;
	}

	/** Boats float at the height of the water and stop at the shore. */
	private @Nullable Impact sail(Controls controls, boolean engine) {
		double level = physics.water(at.x, -at.y);
		if (hull == null || Double.isNaN(level) || level > at.z + 3) {
			return roll(Controls.NONE, false, 0);
		}
		hull.push(across() / WIRE, along() / WIRE);
		for (int i = 0; i < STEPS; i++) {
			hull.step(SPAN, controls.throttle, controls.steering, controls.handbrake, engine);
		}
		steer = (float) hull.steer();
		float next = heading + (float) hull.align();
		float speed = (float) hull.velocity.y * WIRE;
		float side = (float) hull.velocity.x * WIRE;
		velocity.x = -(float) Math.sin(next) * speed + (float) Math.cos(next) * side;
		velocity.y = (float) Math.cos(next) * speed + (float) Math.sin(next) * side;
		float height = (float) (level + hull.height());
		velocity.z = Math.clamp((height - at.z) * 4, -6, 6);
		for (int i = 0; i < 4; i++) {
			double x = at.x + velocity.x * TICK - Math.sin(next) * along(i) + Math.cos(next) * side(i);
			double y = at.y + velocity.y * TICK + Math.cos(next) * along(i) + Math.sin(next) * side(i);
			double shore = physics.floor(x, -y, level + 1.5);
			if (Double.isNaN(physics.water(x, -y)) || shore > level - 0.2) {
				boolean out = speed * along(i) <= 0;
				if (!out) {
					Impact impact = new Impact(Math.abs(speed), new Vector3f(0, Math.signum(speed), 0));
					velocity.x *= -0.2f;
					velocity.y *= -0.2f;
					heading = next;
					settle(height, (float) hull.pitch(), (float) hull.roll());
					return impact;
				}
			}
		}
		at.z += velocity.z * TICK;
		flat(at.z);
		Impact impact = sweep(next, false);
		settle(at.z, (float) hull.pitch(), (float) hull.roll());
		return impact;
	}

	private @Nullable Impact hover(Controls controls, boolean engine) {
		float next = heading - controls.steering * 1.3f * TICK * (grounded ? 0 : 1);
		boolean lifted = engine && power > 0.95f;
		float speed = lifted && !grounded ? controls.throttle * type.handling.topSpeed() * 0.8f : 0;
		float step = 9 * TICK;
		velocity.x = approach(velocity.x, -(float) Math.sin(next) * speed, step);
		velocity.y = approach(velocity.y, (float) Math.cos(next) * speed, step);
		velocity.z = lifted ? approach(velocity.z, controls.lift * CLIMB, 8 * TICK) : velocity.z - GRAVITY * 0.4f * TICK;
		return air(next, grounded ? 0 : -0.3f * controls.throttle, controls.steering * 0.2f);
	}

	private @Nullable Impact fly(Controls controls, boolean engine) {
		// On the ground the nose of many planes points up, but they roll along the road.
		float speed = accelerate(grounded ? along() : forward(), controls, engine, type.handling.topSpeed(), grounded ? REVERSE / 2 : 0);
		float stall = Math.min(22, type.handling.topSpeed() * 0.45f);
		float share = Math.clamp(speed / stall, 0, 1);
		float next = heading - controls.steering * (grounded ? 0.6f * Math.min(1, speed / 5) : 0.7f * share) * TICK;
		float climb = grounded && speed < stall ? 0 : controls.lift * 0.45f;
		float level = grounded ? 1 : (float) Math.cos(pitch);
		velocity.x = -(float) Math.sin(next) * speed * level;
		velocity.y = (float) Math.cos(next) * speed * level;
		velocity.z = grounded ? controls.lift > 0 && speed >= stall ? 3 : -1 : approach(velocity.z, speed * (float) Math.sin(pitch) - (1 - share) * 14, 14 * TICK);
		return air(next, climb, controls.steering * (grounded ? 0 : 0.6f * share));
	}

	/** Movement without wheels on the road; the ground is felt only from above. */
	private @Nullable Impact air(float next, float wantedPitch, float wantedRoll) {
		if (velocity.z > 0) {
			at.z += velocity.z * TICK;
			flat(at.z);
		} else {
			flat(at.z);
			at.z += velocity.z * TICK;
		}
		Impact impact = sweep(next, false);
		if (grounded) {
			Impact landing = velocity.z < -5 ? new Impact(-velocity.z, new Vector3f(0, 0, -1)) : null;
			velocity.z = 0;
			settle(at.z, type.stance, 0);
			return landing != null ? landing : impact;
		}
		pitch += (wantedPitch - pitch) * 0.12f;
		lean += (wantedRoll - lean) * 0.12f;
		turn.identity().rotateZ(heading).rotateX(pitch).rotateY(lean);
		return impact;
	}

	private void flat(float height) {
		java.util.Arrays.fill(ground, height - type.ride);
	}

	/** Levels the vehicle at the given height. */
	private void settle(float height, float nose, float roll) {
		at.z = height;
		pitch += (nose - pitch) * 0.3f;
		lean += (roll - lean) * 0.2f;
		turn.identity().rotateZ(heading).rotateX(pitch).rotateY(lean);
	}

	/** Moves the corners through the world as pedestrians of the same size and puts the body on them. */
	private @Nullable Impact sweep(float next, boolean wheels) {
		float[] road = ground;
		int n = road.length;
		float fall = wheels ? grounded ? -0.02f : velocity.z * TICK : Math.min(-0.001f, velocity.z * TICK);
		float sin = (float) Math.sin(heading);
		float cos = (float) Math.cos(heading);
		float newSin = (float) Math.sin(next);
		float newCos = (float) Math.cos(next);
		float lowX = 0;
		float highX = 0;
		float lowY = 0;
		float highY = 0;
		float torque = 0;
		float inertia = 0;
		boolean landed = false;
		for (int i = 0; i < n; i++) {
			float ox = side(i);
			float oy = along(i);
			double px = at.x + cos * ox - sin * oy;
			double py = at.y + sin * ox + cos * oy;
			double qx = at.x + velocity.x * TICK + newCos * ox - newSin * oy;
			double qy = at.y + velocity.y * TICK + newSin * ox + newCos * oy;
			Vec3 wanted = new Vec3(qx - px, fall, py - qy);
			Vec3 moved = physics.move(new Vec3(px, road[i], -py), BODY, wanted, wheels && grounded);
			float cx = (float) (moved.x - wanted.x);
			float cy = (float) (wanted.z - moved.z);
			lowX = Math.min(lowX, cx);
			highX = Math.max(highX, cx);
			lowY = Math.min(lowY, cy);
			highY = Math.max(highY, cy);
			float rx = newCos * ox - newSin * oy;
			float ry = newSin * ox + newCos * oy;
			torque += rx * cy - ry * cx;
			inertia += rx * rx + ry * ry;
			landed |= moved.y > wanted.y + 1e-4;
			road[i] += (float) moved.y;
		}
		float pushX = lowX + highX;
		float pushY = lowY + highY;
		at.x += velocity.x * TICK + pushX;
		at.y += velocity.y * TICK + pushY;
		heading = next + Math.clamp(torque / Math.max(0.1f, inertia), -0.08f, 0.08f);
		boolean was = grounded;
		grounded = landed;
		Impact impact = wheels ? stand(road, was) : null;
		if (!wheels && landed) {
			float highest = road[0];
			for (float height : road) {
				highest = Math.max(highest, height);
			}
			at.z = highest + type.ride;
		}
		float push = (float) Math.hypot(pushX, pushY);
		if (push > 1e-3f) {
			float nx = pushX / push;
			float ny = pushY / push;
			float against = -(velocity.x * nx + velocity.y * ny);
			if (against > 0) {
				velocity.x += nx * against * BOUNCE;
				velocity.y += ny * against * BOUNCE;
				Vector3f side = new Vector3f(-(newCos * nx + newSin * ny), newSin * nx - newCos * ny, 0);
				return new Impact(against, side);
			}
		}
		return impact;
	}

	/** Height and slope from the heights of the corners. */
	private @Nullable Impact stand(float[] road, boolean was) {
		int n = road.length;
		float highest = road[0];
		for (float height : road) {
			highest = Math.max(highest, height);
		}
		float length = type.high[1] - type.low[1] - 2 * COLUMN;
		float front = 0;
		float left = 0;
		float sum = 0;
		for (int i = 0; i < n; i++) {
			road[i] = Math.max(road[i], highest - length * 0.7f);
			sum += road[i];
			front += (n == 2 ? i == 0 : i < 2) ? road[i] : -road[i];
			left += n == 2 ? 0 : i % 2 == 0 ? road[i] : -road[i];
		}
		float half = n / 2f;
		float slope = (float) Math.atan2(front / half, Math.max(0.5f, length));
		float roll = n == 2 ? 0 : (float) Math.atan2(left / half, Math.max(0.5f, type.high[0] - type.low[0] - 2 * COLUMN));
		pitch = slope;
		tilt = roll;
		float middle = sum / n - (float) Math.tan(slope) * (along(0) + along(n - 1)) / 2;
		plane = middle;
		float height = middle + type.ride;
		at.z = grounded && was ? at.z + (height - at.z) * 0.6f : height;
		boolean sprung = chassis != null && grounded;
		turn.slerp(new Quaternionf().rotateZ(heading).rotateX(slope + (sprung ? (float) chassis.pitch() : 0))
				.rotateY(roll + (n == 2 ? lean : sprung ? (float) chassis.roll() : 0)), 0.5f);
		Impact landing = null;
		if (grounded) {
			landing = velocity.z < -9 ? new Impact(-velocity.z, new Vector3f(0, 0, -1)) : null;
			velocity.z = 0;
		} else {
			velocity.z -= GRAVITY * TICK;
		}
		return landing;
	}

	/** Slows down as in water and lets the vehicle sink. */
	public void drown() {
		velocity.mul(0.85f, 0.85f, 1);
		velocity.z = Math.max(velocity.z, -2);
	}

	public boolean still() {
		return at.distanceSquared(from) < 1e-7f && velocity.lengthSquared() < STILL * STILL;
	}

	// ---------- what others see ----------

	/** Ticks since the last report. */
	public int silent() {
		return silent;
	}

	/** Whether the train stands on a railway. */
	public boolean railed() {
		return spot != null;
	}

	/** Null for what does not drive on wheels, and until this player has driven it. */
	public @Nullable Chassis chassis() {
		return chassis;
	}

	/** Speed along the vehicle. */
	public float forward() {
		return turn.transform(new Vector3f(0, 1, 0)).dot(velocity);
	}

	/** The way of the last tick as a speed of the protocol. */
	public Vector3f reported() {
		return new Vector3f(at).sub(from).div(TICK * WIRE);
	}

	/** Turning speed of the last tick, in radians per step of the original game. */
	public Vector3f turning() {
		return between(fromTurn, turn).div(TICK * WIRE);
	}

	public float distance() {
		return from.distance(at);
	}

	public float lean() {
		return lean;
	}

	public float power() {
		return power;
	}

	public float steer(float partial) {
		return steerBefore + (steer - steerBefore) * partial;
	}

	float rolled(float partial) {
		return rolledBefore + (rolled - rolledBefore) * partial;
	}

	float spin(float partial) {
		return spinBefore + (spin - spinBefore) * partial;
	}

	public Vector3f position(float partial) {
		return from.lerp(at, partial, new Vector3f());
	}

	public Matrix4f pose(float partial) {
		return new Matrix4f().translate(position(partial)).rotate(fromTurn.slerp(turn, partial, new Quaternionf()));
	}
}
