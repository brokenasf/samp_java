package run.samp.client.sound;

import org.joml.Vector3f;

import org.jspecify.annotations.Nullable;

import run.samp.client.world.Traffic;
import run.samp.client.world.vehicle.Motion;
import run.samp.gta.audio.VehicleAudio;
import run.samp.gta.vehicle.Chassis;

/**
 * Engines of everything without a gearbox: boats 0x5003A0, helicopters 0x4FE420, planes 0x4FD8F0 and 0x501960, trains 0x4FA3F0 and
 * 0x500710, and the chain of bicycles 0x4FFDC0 of gta_sa.exe. Loudness is in decibels.
 */
final class Craft extends Parts {
	private static final int BOAT = 3;
	private static final int HELICOPTER = 4;
	private static final int PLANE = 5;
	private static final int TRAIN = 8;
	/** Event 0x4D of audio/CONFIG/EventVol.dat. */
	private static final float LOUDNESS = -3;
	private static final float FRAMES = 1.5f;
	private static final int COMMON = 138;
	private static final int JUMBO = 577;
	private static final int ANDROMADA = 592;
	private static final int TRAM = 449;

	/** Loudness and speed of the rotor while it starts, 0x8CBE18 and 0x8CBE40, and loudness of a propeller, 0x8CBE00. */
	private static final float[] ROTOR = {0, 0, 0.15f, 0, 0.38f, 0.6f, 0.63f, 1, 1, 1};
	private static final float[] ROTOR_SPEED = {0, 0, 0.15f, 0, 0.38f, 0.4f, 0.63f, 0.7f, 1, 1};
	private static final float[] PROPELLER = {0, 0, 0.15f, 0.3f, 1, 1};
	private static final float[] PEDALS = {0, 0, 0.1f, 0.3f, 0.2f, 0.45f, 0.5f, 0.85f, 1, 1};
	/** Every carriage of a train sounds a little different, 0x8CBF54. */
	private static final float[] CARRIAGES = {1.08f, 0.96f, 1.04f, 0.92f, 1};

	/** Loudness of the brakes of a train by its speed, 0x8CC1E8. */
	private static final float[] BRAKING = {0, 0, 0.001f, 0, 0.1f, 1, 1.0001f, 1};

	/** From where the sound of an aircraft far away is heard, and where it is whole. */
	private static final double RUMBLE = 48;
	private static final double RUMBLES = 128;

	private final VehicleAudio audio;
	private final Twin brakes = new Twin(4);
	/** Loudness and speed of the last tick, which change no faster than in the game; NaN before the first. */
	private double loud = Double.NaN;
	private double fast = Double.NaN;

	Craft(VehicleAudio audio) {
		this.audio = audio;
	}

	@Override
	void end() {
		super.end();
		loud = Double.NaN;
		fast = Double.NaN;
	}

	/** gas: 1, -1 or 0; box: speeds of a bicycle; ahead: 1 when the listener is right behind the vehicle, -1 in front of it; own: this player drives. */
	void tick(Traffic.Vehicle vehicle, int gas, @Nullable Chassis box, double ahead, boolean own) {
		Motion motion = vehicle.motion();
		int model = vehicle.model.id();
		switch (audio.kind()) {
			case VehicleAudio.BICYCLE -> bicycle(motion, gas, box);
			case BOAT -> boat(motion, gas);
			case HELICOPTER -> helicopter(motion, gas, ahead);
			case PLANE -> {
				if (audio.pulling() < 0) {
					jet(motion, model, gas, ahead);
				} else {
					propeller(motion, gas, ahead);
				}
			}
			case TRAIN -> {
				train(motion, vehicle.id, model, gas);
				squeal(motion, own ? gas : 0);
			}
			default -> {
				// The toys and the trailers stay silent.
			}
		}
	}

	private static double towards(double before, double wanted, double step) {
		return Double.isNaN(before) ? wanted : before + Math.clamp(wanted - before, -step, step);
	}

	private static float axis(Motion motion, float x, float y, float z) {
		return motion.turn.transform(new Vector3f(x, y, z)).z;
	}

	private void bicycle(Motion motion, int gas, @Nullable Chassis box) {
		if (box == null) {
			return;
		}
		double part = Math.clamp(motion.forward() / Motion.WIRE / box.top(), 0, 1);
		play(0, audio.idling(), 0, LOUDNESS - 8 + decibels(part), 0.7 * part + 0.4, 2.5f);
		if (gas > 0) {
			play(1, audio.idling(), 1, LOUDNESS - 15 + decibels(Motor.curve(PEDALS, part)),
					(1.1 + 0.1 * part) * (1 + 0.2 * Math.abs(Math.sin(motion.lean()))), 1.5f);
		} else {
			end(1);
		}
	}

	private void boat(Motion motion, int gas) {
		double power = Math.abs(gas);
		fast = towards(fast, 0.4 * power + 0.6 + 0.1 * (1 - axis(motion, 0, 0, 1)), 0.02 * FRAMES);
		loud = towards(loud, 3 * power - 3, 3 * FRAMES);
		play(0, audio.idling(), 0, LOUDNESS + loud, fast, 3.5f);
	}

	/** Two loops, one for each side of the machine, the box of the gears and what is left of it far away. */
	private void aircraft(double power, double far, double ahead, int near, int away, float gears) {
		double behind = (1 + ahead) / 2;
		play(0, audio.pulling(), 0, LOUDNESS + 8 + decibels((1 - 0.67 * behind) * power), fast, 4);
		play(1, audio.pulling(), 1, LOUDNESS + 8 + decibels((0.5 + 0.5 * behind) * power), fast, 4);
		play(2, near == 3 ? audio.pulling() : COMMON, near, LOUDNESS + gears + decibels(power), 1, 1);
		if (far > RUMBLE) {
			play(3, COMMON, away, LOUDNESS + 8 + decibels(power) + decibels(Math.min(1, (far - RUMBLE) / (RUMBLES - RUMBLE))), 1, 6);
		} else {
			end(3);
		}
	}

	private static double strain(int gas) {
		return gas > 0 ? 0.1 : gas < 0 ? -0.05 : 0;
	}

	private void helicopter(Motion motion, int gas, double ahead) {
		double rotor = motion.power();
		double wanted = Motor.curve(ROTOR_SPEED, rotor) * (1 + 0.1 * (1 - axis(motion, 0, 0, 1))) * (1 + strain(gas));
		fast = towards(fast, wanted, (rotor < 0.63 ? 0.03 : 0.00533) * FRAMES);
		aircraft(Motor.curve(ROTOR, rotor), distance(), ahead, 3, 3, 2);
	}

	private void bank(Motion motion, int gas) {
		double wanted = 1 + 0.1 * Math.abs(axis(motion, 1, 0, 0)) - 0.15 * axis(motion, 0, 1, 0) + strain(gas);
		fast = towards(fast, wanted, 0.00533 * FRAMES);
	}

	private void propeller(Motion motion, int gas, double ahead) {
		bank(motion, gas);
		double power = motion.power() * (0.7 + 0.3 * Math.abs(gas));
		aircraft(Motor.curve(PROPELLER, power), distance(), ahead, 17, 16, 8);
	}

	private void jet(Motion motion, int model, int gas, double ahead) {
		bank(motion, gas);
		double power = Math.max(0, motion.power() * (0.7 + 0.3 * Math.abs(gas)) - 0.2) * 1.25;
		double behind = (1 + ahead) / 2;
		double sides = model == JUMBO ? 20 : 8;
		double roar = model == JUMBO ? 6 : 0;
		loud = gas != 0 || Double.isNaN(loud) ? roar : Math.max(-100, loud - FRAMES);
		play(0, COMMON, 10, LOUDNESS + sides + decibels((1 - 0.67 * behind) * power), fast, 4);
		play(1, COMMON, 11, LOUDNESS + sides + decibels((0.5 + 0.5 * behind) * power), fast, 4);
		play(2, COMMON, 26, LOUDNESS + loud + decibels(power), 1, 4.5f);
		if (model == JUMBO || model == ANDROMADA) {
			play(3, COMMON, 14, LOUDNESS + (model == JUMBO ? -8 : -12), 1, 50);
		}
	}

	/** The brakes of the train this player drives, 0x500AB0: two samples that take turns. */
	private void squeal(Motion motion, int gas) {
		double speed = motion.forward() / Motion.WIRE;
		if (gas * speed >= 0) {
			brakes.end(this);
			return;
		}
		double part = Math.min(1, Math.abs(speed));
		brakes.play(this, audio.pulling(), 0, LOUDNESS + 9 + decibels(Motor.curve(BRAKING, part)), 0.68 + 0.32 * part, 3.5f);
	}

	private void train(Motion motion, int id, int model, int gas) {
		boolean tram = model == TRAM;
		double speed = Math.min(1, Math.abs(motion.forward()) / Motion.WIRE);
		play(1, audio.idling(), 2, LOUDNESS + (tram ? 10 : 6) + decibels(speed), (0.4 * speed + 0.8) * CARRIAGES[id % CARRIAGES.length], tram ? 5 : 4.5f);
		if (tram || model == 537 || model == 538) {
			double slope = 1 + Math.clamp(axis(motion, 0, 1, 0), -0.3, 0.3) * (tram ? -0.35 : -0.6);
			double power = (tram ? 11 + decibels(speed) : 0) + (gas > 0 ? 3 : 0);
			play(0, audio.idling(), 0, LOUDNESS + power, ((tram ? 0.2 : 0.4) * speed + (tram ? 0.9 : 0.8)) * slope, tram ? 4 : 4.5f);
		}
	}
}
