package run.samp.client.world.vehicle;

import java.util.ArrayList;
import java.util.List;

import org.joml.Matrix4f;
import org.joml.Quaterniond;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;

import run.samp.client.world.Physics;
import run.samp.gta.vehicle.Around;
import run.samp.gta.vehicle.Body;
import run.samp.gta.vehicle.Chassis;
import run.samp.gta.vehicle.Coupling;
import run.samp.gta.vehicle.Hull;
import run.samp.gta.vehicle.Rails;
import run.samp.gta.vehicle.Saddle;
import run.samp.gta.vehicle.VehicleModel;
import run.samp.gta.vehicle.Wings;

/** Place and speed of one vehicle, in game axes and metres per second: driven here, coasting, or following the reports of others. */
public final class Motion {
	public static final float TICK = 0.05f;
	/** Speeds on the wire are in fiftieths of a metre per second. */
	public static final float WIRE = 50;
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

	private static final float SPIN_UP = 0.012f;
	private static final float ROTOR = 0.9f;
	private static final float STILL = 0.15f;
	private static final float DROP = 1;
	/** What a train takes from its engine and its brakes in a step, 0x8D4938 and 0x6F8B58, and its top speed, at which SA-MP stops it from leaving the rails. */
	private static final double TRAIN_GAS = 0.002;
	private static final double TRAIN_BRAKE = 0.006;
	private static final double TRAIN_KEEPS = 0.99975;
	private static final double TRAIN_TOP = 1;
	private static final double PEDAL = 255 / 256.0;

	/**
	 * What the driver does: from -1 to 1 forward, to the right and up. both: gas and brake together, with no throttle then. rudder: turns
	 * an aircraft to the right. lean: back, 1, or ahead, -1, on a bike or in the air.
	 */
	public record Controls(int throttle, boolean both, int steering, int lift, boolean handbrake, int rudder, int lean) {
		public static final Controls NONE = new Controls(0, false, 0, 0, false, 0, 0);
	}

	/**
	 * The strongest blow of a tick: metres per second lost against the obstacle, the side it is on in the axes of the vehicle, and its line
	 * in data/surfinfo.dat. hurt: the force of all blows, less what the vehicle bears.
	 */
	public record Impact(float speed, Vector3f side, int surface, boolean vehicle, float hurt) {
	}

	/** Fills in everything a vehicle can touch within a box. */
	public interface Scene {
		void fill(Around around, Motion self, Vector3f low, Vector3f high);
	}

	/** What hangs on a hook. lowered: how far the arm of the vehicle ahead is down, from 0 to 1. */
	public record Towed(Motion trailer, float lowered) {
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

	/** Null for a train, for what has no data, and until it moves by itself; it goes on from the last pose only while driving is set. */
	private @Nullable Body body;
	private boolean driving;
	/** The body has just been started and does not know the ground under it yet. */
	private boolean started;
	private @Nullable Around around;
	private @Nullable Motion broken;
	private Saddle.@Nullable Toss toss;
	private double trainSpeed;
	/** What the server has told about the lean of a bike; NaN when it is to be guessed. */
	private float leaning = Float.NaN;
	private float steer;
	private float steerBefore;
	private float rolled;
	private float rolledBefore;
	private float spin;
	private float spinBefore;
	private float power;
	private float lean;
	private float leanBefore;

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
		driving = false;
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
		driving = false;
		spot = null;
	}

	/** Pose given by something else, such as the truck in front of a trailer. */
	public void hold(Vector3f position, Quaternionf rotation) {
		at.set(position);
		turn.set(rotation);
		target.set(at);
		targetTurn.set(turn);
		driving = false;
		spot = null;
		velocity.set(at).sub(from).div(TICK);
	}

	/** Remembers the pose of the last tick. */
	public void begin() {
		from.set(at);
		fromTurn.set(turn);
		steerBefore = steer;
		leanBefore = lean;
		rolledBefore = rolled;
		spinBefore = spin;
	}

	/** The lean of a bike that another player rides, to the right. */
	public void leaning(float angle) {
		leaning = angle;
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
		float guess = Float.isNaN(leaning) ? steering * Math.min(1, velocity.length() / 25) * 0.5f : leaning;
		lean += ((type.kind.twoWheeled() ? guess : 0) - lean) * 0.2f;
		turnParts(engine);
	}

	private void turnParts(boolean engine) {
		rolled += forward() * TICK;
		Wings wings = wings();
		power = driving && wings != null ? (float) wings.power() : Math.clamp(power + (engine ? SPIN_UP : -SPIN_UP / 2), 0, 1);
		spin += power * ROTOR;
	}

	// ---------- driving ----------

	/** The engine of the aircraft while this player flies it. */
	public @Nullable Wings wings() {
		return body instanceof Chassis chassis ? chassis.wings() : null;
	}

	/** Takes the wheel over from whoever reported the vehicle before. */
	private boolean take() {
		if (body == null) {
			body = type.body();
			around = type.around();
		}
		if (body == null) {
			return false;
		}
		if (!driving) {
			lift();
			body.start(new Vector3d(at), new Quaterniond(turn), new Vector3d(velocity).div(WIRE), new Vector3d(rate).div(WIRE));
			Wings wings = wings();
			if (wings != null && power > 0.9f) {
				wings.run();
			}
			driving = true;
			started = true;
		} else {
			// The server, the water and other vehicles change the speed from outside.
			body.velocity.set(velocity).div(WIRE);
			body.spin.set(rate).div(WIRE);
		}
		return true;
	}

	/** A vehicle put into the road comes out of it instead of falling under it. */
	private void lift() {
		if (type.kind == VehicleModel.Kind.BOAT || turn.transform(new Vector3f(0, 0, 1)).z < 0.5f) {
			return;
		}
		float most = 0;
		for (int i = 0; i < 4; i++) {
			float x = type.kind.twoWheeled() ? 0 : (i % 2 == 0 ? type.low[0] : type.high[0]) * 0.7f;
			float y = (i < 2 ? type.high[1] : type.low[1]) * 0.7f;
			// The road under an aircraft that stands with its nose up.
			float under = (-type.ride - y * (float) Math.sin(type.stance)) / (float) Math.cos(type.stance);
			Vector3f wheel = turn.transform(new Vector3f(x, y, under)).add(at);
			double road = physics.floor(wheel.x, -wheel.y, at.z + reach(), wheel.z);
			most = Double.isNaN(road) ? most : Math.max(most, (float) road - wheel.z);
		}
		if (most > 0.05f) {
			at.z += most;
		}
	}

	/** One tick of the vehicle's own movement together with what it tows; the result tells what it has run into. */
	public @Nullable Impact move(Controls controls, boolean engine, int burst, Scene scene, List<Towed> behind) {
		if (type.kind == VehicleModel.Kind.TRAIN) {
			if (spot != null || locate()) {
				railway(spot, controls, engine, behind.size());
			}
			still(engine);
			return null;
		}
		if (!take()) {
			still(engine);
			return null;
		}
		List<Motion> all = new ArrayList<>();
		all.add(this);
		for (Towed next : behind) {
			if (!next.trailer.take()) {
				break;
			}
			all.add(next.trailer);
		}
		for (int i = 0; i < all.size(); i++) {
			Motion each = all.get(i);
			each.around.clear();
			float reach = each.type.reach() + each.velocity.length() * TICK + 1.5f;
			scene.fill(each.around, each, new Vector3f(each.at).sub(reach, reach, reach), new Vector3f(each.at).add(reach, reach, reach));
			double load = i + 1 < all.size() ? all.get(i + 1).type.handling.mass() : 0;
			each.body.load(i == 0 && (controls != Controls.NONE || engine), load);
			if (each.body instanceof Chassis chassis) {
				chassis.towed(i > 0);
				if (each.started) {
					chassis.press(each.around);
				}
			}
			each.started = false;
		}
		toss = null;
		boolean saddle = (controls != Controls.NONE || engine) && (type.kind.twoWheeled() || type.id() == Saddle.QUAD);
		Body.Blow worst = null;
		float hurt = 0;
		// The parts of one vehicle bear more, those of a bike a fixed blow, 0x6A7650 and 0x6B8EC0.
		double bears = type.kind.twoWheeled() ? 25 : 25 * type.handling.mass() / 1500;
		int hitched = all.size();
		for (int step = 0; step < STEPS; step++) {
			for (int i = 0; i < all.size(); i++) {
				all.get(i).control(i == 0 ? controls : Controls.NONE, i == 0 && engine, i == 0 ? burst : 0);
				if (i > 0 && i < hitched && !joined(all.get(i - 1), all.get(i), behind.get(i - 1).lowered)) {
					hitched = i;
				}
			}
			for (Motion each : all) {
				each.body.advance(SPAN, each.around);
			}
			Body.Blow blow = body.blow();
			if (blow != null) {
				hurt += (float) Math.max(0, blow.force() - bears);
				worst = worst == null || blow.force() > worst.force() ? blow : worst;
			}
			if (saddle && toss == null && body instanceof Chassis chassis) {
				toss = Saddle.after(chassis, blow, type.id(), type.kind == VehicleModel.Kind.BICYCLE);
			}
		}
		for (Motion each : all) {
			each.body.blow();
			each.settle(each == this && engine);
		}
		broken = hitched < all.size() ? all.get(hitched) : null;
		return worst == null ? null : new Impact((float) worst.speed() * WIRE, new Vector3f(worst.side()), worst.surface(), worst.vehicle(), hurt);
	}

	/** How the rider has been thrown off in the last tick, or null. */
	public Saddle.@Nullable Toss toss() {
		return toss;
	}

	/** Nobody holds the bike any longer. */
	public void topple() {
		if (body instanceof Chassis chassis) {
			chassis.topple();
			rate.set(body.spin).mul(WIRE);
		}
	}

	/** A bike on its side. */
	public boolean lies() {
		return type.kind.twoWheeled() && turn.transform(new Vector3f(0, 0, 1)).z < 0.7f;
	}

	/** Where the origin of a lying bike is when it stands on its wheels again, and its turn then. */
	public Vector3f standing(Quaternionf turned) {
		Vector3f nose = turn.transform(new Vector3f(0, 1, 0));
		turned.identity().rotateZ((float) Math.atan2(-nose.x, nose.y));
		double road = physics.floor(at.x, -at.y, at.z + 1);
		return new Vector3f(at.x, at.y, Double.isNaN(road) || road < at.z - 2 ? at.z : (float) road + type.ride);
	}

	/** Somebody lifts a lying bike: one tick of so many that are left. */
	public void raise(int left) {
		Quaternionf up = new Quaternionf();
		Vector3f place = standing(up);
		float part = 1f / Math.max(1, left);
		hold(at.lerp(place, part, new Vector3f()), turn.slerp(up, part, new Quaternionf()));
	}

	private static boolean joined(Motion ahead, Motion trailer, float lowered) {
		if (lowered > 0.5f || !(ahead.body instanceof Chassis one) || !(trailer.body instanceof Chassis two)) {
			// The arm of a tow truck that is down holds nothing.
			return true;
		}
		return Coupling.pull(one, new Vector3d(ahead.type.bar(trailer.type.id(), lowered)), two, new Vector3d(trailer.type.hitch()), SPAN);
	}

	private void control(Controls c, boolean engine, int burst) {
		if (body instanceof Hull hull) {
			hull.control(SPAN, c.throttle, c.steering, c.handbrake, engine, around);
			return;
		}
		// The pedals of a helicopter lift it, the keys of the pedals bend it.
		Chassis.Sticks sticks = switch (type.kind) {
			case HELI -> new Chassis.Sticks(c.lift, false, c.steering, -c.throttle, c.rudder, false);
			case PLANE -> new Chassis.Sticks(c.throttle, false, c.steering, c.lift, c.rudder, false);
			default -> new Chassis.Sticks(c.throttle, c.both, c.steering, c.lean, 0, c.handbrake);
		};
		((Chassis) body).control(SPAN, sticks, engine, burst);
	}

	/** Takes the pose of the body over. */
	private void settle(boolean engine) {
		at.set(body.place);
		turn.set(body.turn());
		velocity.set(body.velocity).mul(WIRE);
		rate.set(body.spin).mul(WIRE);
		steer = (float) body.steer();
		if (body instanceof Chassis chassis) {
			lean = type.kind.twoWheeled() ? (float) chassis.lean() : chassis.wings() != null ? (float) Math.asin(-turn.transform(new Vector3f(1, 0, 0)).z) : 0;
		}
		still(engine);
	}

	private void still(boolean engine) {
		target.set(at);
		targetTurn.set(turn);
		silent = SILENCE;
		turnParts(engine);
	}

	/** The one whose hitch has broken in the last tick. */
	public @Nullable Motion broken() {
		return broken;
	}

	/** What another vehicle has done to this one; the speeds are for a step of the original. */
	public void struck(Around.Other blow) {
		velocity.set(blow.velocity).mul(WIRE);
		rate.set(blow.spin).mul(WIRE);
		if (driving) {
			body.velocity.set(blow.velocity);
			body.spin.set(blow.spin);
		}
	}

	/** This vehicle as something that others run into; null for a train, which gives way to nothing. */
	public Around.@Nullable Other other() {
		if (type.kind == VehicleModel.Kind.TRAIN) {
			return null;
		}
		return type.other(new Vector3d(at), new Quaterniond(turn), new Vector3d(velocity).div(WIRE), new Vector3d(silent < TURN_SILENCE || driving ? rate : new Vector3f()).div(WIRE));
	}

	/** Puts what is towed on the hook at once. */
	public void hitch(Motion trailer) {
		trailer.turn.set(turn);
		Vector3f hook = turn.transform(new Vector3f(type.bar(trailer.type.id(), 0))).add(at);
		trailer.at.set(hook.sub(trailer.turn.transform(new Vector3f(trailer.type.hitch()))));
		trailer.rest();
		trailer.velocity.set(velocity);
	}

	/** Whether the hook and the hitch are close enough to hold. */
	public boolean near(Motion trailer, float reach, float lowered) {
		Vector3f hook = turn.transform(new Vector3f(type.bar(trailer.type.id(), lowered))).add(at);
		return hook.distance(trailer.turn.transform(new Vector3f(trailer.type.hitch())).add(trailer.at)) < reach;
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
		// 0x6F9353: the middle between two places as far apart as the train is long.
		float half = (type.high[1] - type.low[1]) / 2;
		Vector3f front = spot.line().at(spot.place() + along * half);
		Vector3f rear = spot.line().at(spot.place() - along * half);
		Vector3f way = new Vector3f(front).sub(rear);
		float heading = (float) Math.atan2(-way.x, way.y);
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

	/** CTrain::ProcessControl, 0x6F86A0: nothing turns or stops a train but its driver and the end of the line. */
	private void railway(Rails.Spot now, Controls controls, boolean engine, int carriages) {
		trainSpeed = driving ? trainSpeed : forward() / WIRE;
		driving = true;
		float place = now.place();
		for (int i = 0; i < STEPS; i++) {
			int way = Math.abs(trainSpeed) < 0.001 ? 0 : (int) Math.signum(trainSpeed);
			double load = carriages + 3;
			if (way * controls.throttle >= 0) {
				trainSpeed += engine ? controls.throttle * PEDAL * TRAIN_GAS * SPAN / load : 0;
			} else {
				double brake = PEDAL * TRAIN_BRAKE * SPAN / load;
				trainSpeed = Math.abs(trainSpeed) < brake ? 0 : trainSpeed - way * brake;
			}
			trainSpeed = Math.clamp(trainSpeed * Math.pow(TRAIN_KEEPS, SPAN), -TRAIN_TOP, TRAIN_TOP);
			float wanted = place + (float) (along * trainSpeed * SPAN);
			place = now.line().limit(wanted);
			if (place != wanted) {
				trainSpeed = 0;
			}
		}
		spot = new Rails.Spot(now.line(), place);
		velocity.set(stand()).mul((float) trainSpeed * WIRE);
	}

	/** Gives a train a speed along the rails, in metres per second. */
	public void run(float speed) {
		trainSpeed = speed / WIRE;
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
		return body instanceof Chassis chassis && chassis.wings() == null ? chassis : null;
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
		Matrix4f pose = new Matrix4f().translate(position(partial)).rotate(fromTurn.slerp(turn, partial, new Quaternionf()));
		if (type.kind.twoWheeled()) {
			// The body stays upright; only what is seen leans over the place where the tyres touch the road.
			pose.translate(0, 0, -type.ride).rotateY(leanBefore + (lean - leanBefore) * partial).translate(0, 0, type.ride);
		}
		return pose;
	}
}
