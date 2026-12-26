package run.samp.gta.vehicle;

import org.joml.Vector3d;

/**
 * What keeps an aircraft in the air: CVehicle::FlyingControl, 0x6D85F0, with the engines and the sticks of CPlane, 0x6CADD0 and 0x6CB7C0,
 * and of CHeli, 0x6C4830 and 0x6C4E60. The wind of the original is not here.
 */
public final class Wings {
	private static final int BARON = 464;
	private static final int RAIDER = 465;
	private static final int GOBLIN = 501;
	private static final int HYDRA = 520;
	private static final int VORTEX = 539;
	/** Speeds of a rotor: where it stops to climb and where it carries. */
	private static final double ROTOR = 0.22;
	private static final double CARRIES = 0.15;
	private static final double PROPELLER = 0.18;
	private static final double PULLS = 0.05;
	private static final double STALL = Math.toRadians(20);
	/** Heights over which the air gets too thin. */
	private static final double CEILING = 800;
	private static final double TOY_CEILING = 500;
	/** Nozzles of the Hydra: straight down and where they begin to carry it like a rotor, 0x8D33C4 and 0x8D33C8. */
	public static final int DOWN = 5000;
	private static final int HOVERS = 3000;

	private final int model;
	private final boolean rotor;
	private final Handling.Flight flight;
	/** The Hydra hovers by the line of the seaplane, the first one of the file. */
	private final Handling.Flight hover;
	private final double drag;
	private double turning;
	private double rudder;
	private double back;
	private double side;
	private double thrust;
	private double brake;
	private double wheel;
	private boolean running;
	/** 0: the landing gear is out, 1: it is in; less than 0 on its way out. */
	private double folded;
	private double nozzles;
	private boolean lifts;

	Wings(int model, boolean rotor, Handling handling, Handling.Flight flight, Handling.Flight hover) {
		this.model = model;
		this.rotor = rotor;
		this.flight = flight;
		this.hover = hover;
		double file = handling.wheels().drag();
		drag = file >= 0.01 ? file / 1000 * 0.5 : file;
		stop();
	}

	void stop() {
		turning = 0;
		rudder = 0;
		back = 0;
		side = 0;
		thrust = 0;
		folded = 0;
		nozzles = model == HYDRA ? DOWN : 0;
	}

	/** The engine at full power at once, for a vehicle that is taken over in flight. */
	public void run() {
		turning = rotor ? ROTOR : PROPELLER;
	}

	/** Part of the full speed of the rotor or of the propeller, from 0 to 1. */
	public double power() {
		return Math.clamp(turning / (rotor ? ROTOR : PROPELLER), 0, 1);
	}

	/** The angle of the nozzles from 0, back, to {@link #DOWN}. */
	public int nozzles() {
		return (int) nozzles;
	}

	/** Turns the nozzles: 1 down, -1 back. */
	public void nozzles(int direction, double time) {
		if (model == HYDRA && folded == 1) {
			nozzles = Math.clamp(nozzles + direction * 25 * time, 0, DOWN);
		}
	}

	public void nozzles(int angle) {
		nozzles = Math.clamp(angle, 0, DOWN);
	}

	/** Skimmer, Sea Sparrow, Leviathan and Vortex do not sink. */
	boolean floats() {
		return model == 460 || model == 447 || model == 417 || model == VORTEX;
	}

	/** The Vortex on its cushion: it is never held where it has stopped, 0x6B356A, and its springs push along the body, 0x6B0017. */
	boolean cushion() {
		return model == VORTEX;
	}

	/** The gear can be drawn in, 0x6CB382. */
	public boolean folds() {
		return !rotor && flight.gearUp() < 1 && model != BARON;
	}

	public void gear(boolean up, double time) {
		if (!folds()) {
			return;
		}
		if (up && folded >= 0 && folded < 1) {
			folded = Math.min(1, folded + 0.02 * time);
		} else if (!up && folded > 0) {
			folded = -folded;
		} else if (folded < 0) {
			folded = up ? -folded : Math.min(0, folded + 0.02 * time);
		}
	}

	boolean gearUp() {
		return folded != 0;
	}

	boolean lifts() {
		return lifts;
	}

	double brake() {
		return brake;
	}

	/** Angle of the wheels on the ground to the left, in parts of the lock. */
	double wheel() {
		return wheel;
	}

	double drag(Body body) {
		return folded == 1 ? drag * flight.gearUp() : drag;
	}

	void sticks(Chassis body, Chassis.Sticks s, boolean engine, double time) {
		running = engine;
		if (rotor) {
			rudder = s.rudder();
			back = s.back();
			side = -s.side();
			thrust = s.pedal();
			brake = 1;
			wheel = 0;
			return;
		}
		rudder = Math.clamp(rudder + (s.rudder() - rudder) * 0.2 * time, -1, 1);
		back = Math.clamp(back + (s.back() - back) * 0.2 * time, -1, 1);
		side = Math.clamp(side + (s.side() - side) * 0.2 * time, -1, 1);
		thrust = s.pedal();
		double ahead = body.velocity.dot(body.nose);
		wheel = -rudder * Math.max(0.1, 1 - ahead);
		if (ahead > 0 && thrust < 0) {
			brake = ahead > 0.35 ? 0.5 : 1;
		} else {
			brake = body.velocity.length() < 0.1 && thrust == 0 ? 0.5 : 0;
		}
	}

	void fly(Chassis body, double time) {
		lifts = false;
		if (rotor) {
			if (!running) {
				turning = Math.max(0, turning - 0.00055 * time);
				return;
			}
			// Once in every frame, however long it is.
			if (turning < ROTOR) {
				turning += model == RAIDER || model == GOBLIN ? 0.003 : 0.001;
			}
			Vector3d v = body.velocity;
			if (turning > CARRIES && (body.wheels() < 4 || thrust > 0 || Math.abs(v.x) > 0.02 || Math.abs(v.y) > 0.02 || Math.abs(v.z) > 0.02)) {
				lifts = true;
				hover(body, flight, rudder, back, side, thrust, time);
			}
			return;
		}
		if (!running) {
			turning = Math.max(0, turning - (turning > 0.18 ? 0.003 : 0.001) * time);
			return;
		}
		double wanted = PROPELLER + (thrust > 0 ? 0.16 : 0.13) * thrust;
		double high = body.place.z - ceiling();
		if (high > 0) {
			wanted *= Math.max(0, 1 - 0.02 * high);
			thrust = Math.max(-1, thrust - high * 0.04);
		}
		turning += (wanted - turning) * time * 0.01;
		if (model != BARON && turning <= PULLS && body.velocity.lengthSquared() <= 0.05) {
			return;
		}
		lifts = thrust > 0;
		if (model == HYDRA && nozzles >= HOVERS) {
			if (thrust > 0 || body.wheels() < 4) {
				hover(body, hover, rudder, back, -side, 0.25 * thrust, time);
			}
			return;
		}
		glide(body, time);
	}

	private double ceiling() {
		return model == BARON ? TOY_CEILING : CEILING;
	}

	/** The way the engines push: turned up by the nozzles of the Hydra. down: how it is with the nozzles straight down. */
	private Vector3d jet(Body body, Vector3d plain) {
		if (model != HYDRA) {
			return new Vector3d(plain);
		}
		double angle = nozzles / DOWN * Math.PI / 2;
		return new Vector3d(body.nose).mul(Math.cos(angle)).fma(Math.sin(angle), body.over);
	}

	/** Models 1 and 3 of the original: planes. */
	private void glide(Chassis body, double time) {
		Handling.Flight f = flight;
		boolean toy = model == BARON;
		Vector3d before = new Vector3d(body.velocity);
		double ahead = before.dot(body.nose);
		// The sticks move in a circle, the rudders in a square.
		double both = Math.max(Math.abs(rudder), Math.abs(back));
		double reach = both > 0 ? Math.hypot(rudder, back) / both : 1;
		double yaw = rudder * reach;
		double pitch = back * reach;
		if (toy) {
			body.velocity.z += 0.5 * Body.GRAVITY * time;
		}
		double pull;
		if (thrust <= 0 && (body.touches() || model == VORTEX || body.swims() && ahead <= 0.2)) {
			pull = thrust < 0 && ahead < 0.02 ? Math.min(0, thrust - ahead * 7.76) * f.thrust() : 0;
		} else {
			pull = model == VORTEX ? thrust * f.thrust() : (thrust + 1) * f.thrust() * 0.5;
			if (ahead > 0 && f.fall() < 1) {
				double off = f.fall() < 0 ? ahead + f.fall() : ahead - f.fall();
				pull *= Math.max(0, 1 - off * off * (f.fall() < 0 ? 3 : 0.65));
			}
		}
		body.velocity.fma(pull * Body.GRAVITY * time, jet(body, body.nose));
		double slip = -before.dot(body.right);
		body.velocity.fma(slip * Math.abs(slip) * f.slip() * time, body.right);

		// The fin and the elevator are at the tail.
		Vector3d tail = new Vector3d(body.nose).mul(body.tail());
		Vector3d arm = body.arm(tail);
		double drift = -body.speed(tail).dot(body.right);
		double flow = ahead;
		if (model == VORTEX) {
			flow = Math.max(ahead, pull);
			if (flow <= 0) {
				flow = Math.min(ahead, pull);
			}
		}
		Vector3d whole = new Vector3d(body.nose).mul(body.tail());
		body.spin.add(whole.cross(new Vector3d(body.right).mul((drift * Math.abs(drift) * f.yawHold() + flow * f.yaw() * yaw) * time)));
		body.spin.fma(f.roll() * ahead * side * time, body.nose);
		Vector3d level = new Vector3d(body.nose).cross(0, 0, 1);
		if (body.over.z <= 0) {
			level.negate();
		}
		double tilt = 1 - level.dot(body.right);
		body.spin.fma((body.right.z > 0 ? -1 : 1) * tilt * (1 - Math.abs(body.nose.z)) * f.rollHold() * time * 0.5, body.nose);
		double rise = -body.speed(tail).dot(body.over);
		whole.set(body.nose).mul(body.tail());
		body.spin.add(whole.cross(new Vector3d(body.over).mul((rise * Math.abs(rise) * f.pitchHold() - ahead * f.pitch() * pitch) * time)));

		double angle = -Math.asin(Math.clamp(before.dot(body.over) / Math.max(0.01, before.length()), -1, 1));
		double form = f.lift();
		if (toy && ahead * ahead * form > 0.5 * Body.GRAVITY) {
			form = 0.5 * Body.GRAVITY / (ahead * ahead);
		} else if (!toy && folded < 1) {
			form *= f.gearDown();
		}
		double lift = (angle * f.attack() + form) * ahead * ahead * time;
		double high = body.place.z - ceiling();
		if (high > 0 && lift > Body.GRAVITY * time) {
			lift = Math.max(0, 1 - high * 0.02) * Body.GRAVITY * time;
		}
		body.velocity.fma(lift, body.over);
		calm(body, f, body.velocity.length() * (toy ? 6 : 2), time);
	}

	/** Model 6: helicopters, and the Hydra on its nozzles. */
	private void hover(Chassis body, Handling.Flight f, double yaw, double pitch, double roll, double pull, double time) {
		Vector3d before = new Vector3d(body.velocity);
		Vector3d up = jet(body, body.over);
		body.velocity.mul(Math.pow(f.keep(), time));
		body.velocity.z += (0.5 - body.velocity.z) * Body.GRAVITY * time;
		double climbs = before.dot(up);
		double lift = pull * f.thrust() + 0.45 - climbs * (climbs > 0 ? 2 : 1) * f.fall();
		double high = body.place.z - ceiling();
		if (high > 0) {
			lift *= 10 / (high * 0.3 + 10);
		}
		body.velocity.fma(lift * Body.GRAVITY * time, up);

		body.spin.fma(lean(body, body.right.z, f) * f.attack() * time, body.nose);
		body.spin.fma(-lean(body, body.nose.z, f) * f.attack() * time, body.right);
		body.spin.fma(pitch * f.pitch() * time, body.right);
		body.spin.fma(-roll * f.roll() * time, body.nose);
		double slip = -before.dot(body.right);
		body.velocity.fma(slip * Math.abs(slip) * f.slip() * time, body.right);
		body.spin.fma((slip * Math.abs(slip) * f.yawHold() + yaw * f.yaw()) * time, body.over);
		body.spin.fma(yaw * f.yaw() * time, body.over);
		calm(body, f, body.velocity.length() + 1, time);
	}

	/** How far an axis is off the level, as much as the rotor brings it back. */
	private static double lean(Body body, double rise, Handling.Flight f) {
		return body.over.z > 0 ? Math.clamp(rise, -f.lift(), f.lift()) : rise < 0 ? -f.lift() : f.lift();
	}

	/** The air slows the turning, 0x6DA900. */
	private static void calm(Body body, Handling.Flight f, double wind, double time) {
		Vector3d[] axes = {body.right, body.nose, body.over};
		Vector3d kept = new Vector3d();
		for (int i = 0; i < 3; i++) {
			double turns = body.spin.dot(axes[i]);
			double left = Math.pow(f.turn()[i], time);
			if (f.speed()[i] > 0) {
				turns += (Math.pow(left / (turns * turns * f.speed()[i] + 1), time) - 1) * turns * wind;
			} else {
				turns *= Math.pow(left, wind);
			}
			kept.fma(turns, axes[i]);
		}
		body.spin.set(kept);
		if (body.velocity.length() > 1.5) {
			body.velocity.normalize(1.5);
		}
		if (body.spin.length() > 0.2) {
			body.spin.normalize(0.2);
		}
	}
}
