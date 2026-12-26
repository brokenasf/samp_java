package run.samp.client.sound;

import org.jspecify.annotations.Nullable;

import run.samp.client.world.Physics;
import run.samp.client.world.Traffic;
import run.samp.client.world.vehicle.Motion;
import run.samp.gta.audio.SurfaceAudio;
import run.samp.gta.audio.VehicleAudio;
import run.samp.gta.vehicle.Chassis;
import run.samp.gta.vehicle.VehicleModel;

/**
 * What a vehicle on wheels sounds like besides its engine, after CAEVehicleAudioEntity of gta_sa.exe: the road 0x4F8B00, skidding
 * 0x4F8F10, a tyre without air 0x4F8940, the gears of the way back 0x4F8DF0 and a damaged engine 0x4FAE20. Speeds are in metres per
 * step of a fiftieth of a second, loudness is in decibels.
 */
final class Tyres extends Parts {
	/** A sample of the bank, its loudness and its speed. */
	record Tone(int sample, double decibels, double speed) {
	}

	private static final int ROAD = 0;
	private static final int FLAT = 1;
	private static final int BACK = 2;
	private static final int RATTLE = 3;
	private static final int KNOCK = 4;
	private static final int SKID = 5;

	private static final int BANK = 138;
	private static final int FAULTS = 143;
	private static final int TRAILER = 9;
	private static final float FRAMES = 1.5f;
	/** The ground under a vehicle is looked up only in every fourth tick. */
	private static final int LOOK = 4;

	private static final float SPINS = 0.4f;
	private static final double CREEPS = 0.04;
	private static final double ROLLS = 0.008;
	/** Metres per second sideways at which all tyres of another driver slide, as for their smoke. */
	private static final double SLIDES = 3.5;
	private static final int HANDBRAKE = 128;
	private static final float DAMAGED = 650;
	private static final float BROKEN = 390;

	private final VehicleAudio audio;
	private final Physics physics;
	private final SurfaceAudio surfaces;
	private final Twin skid = new Twin(SKID);
	private final double loudness;
	private int ticks;
	private int surface = -1;
	/** The pedal as the ear follows it, and how much the tyres slide. */
	private double gas;
	private double sliding;

	Tyres(VehicleAudio audio, Physics physics, SurfaceAudio surfaces) {
		this.audio = audio;
		this.physics = physics;
		this.surfaces = surfaces;
		loudness = loudness(audio.kind());
	}

	/** Event 0x4D of audio/CONFIG/EventVol.dat; 0x4F7858 makes some kinds quieter. */
	static double loudness(int kind) {
		return kind == VehicleAudio.CAR || kind == VehicleAudio.MOTORBIKE || kind == TRAILER ? -4.5 : -3;
	}

	/** Trailers are of one kind with toys, which have no tyres to hear. */
	static boolean rolls(Traffic.Vehicle vehicle, VehicleAudio audio) {
		return audio.kind() <= VehicleAudio.MOTORBIKE || audio.kind() == VehicleAudio.BICYCLE || trailer(vehicle, audio);
	}

	private static boolean trailer(Traffic.Vehicle vehicle, VehicleAudio audio) {
		return audio.kind() == TRAILER && vehicle.type.kind == VehicleModel.Kind.TRAILER;
	}

	/** box: speeds of the model; body: wheels of the vehicle when this player drives it; pedal: 1, -1 or 0; on: the engine runs. */
	void tick(Traffic.Vehicle vehicle, @Nullable Chassis box, @Nullable Chassis body, int pedal, boolean on) {
		Motion motion = vehicle.motion();
		boolean trailer = trailer(vehicle, audio);
		double speed = trailer ? motion.distance() / Motion.TICK / Motion.WIRE : motion.forward() / Motion.WIRE;
		if (motion.distance() == 0 && sliding < 0.001 && (body == null || pedal == 0)) {
			surface = -1;
			ticks = 0;
		} else if (ticks++ % LOOK == 0) {
			surface = physics.surface(motion.at.x, -motion.at.y, motion.at.z - vehicle.type.ride);
		}
		gas += Math.clamp(Math.abs(pedal) - gas, -0.07 * FRAMES, 0.09 * FRAMES);
		if (audio.kind() != VehicleAudio.BICYCLE) {
			road(Math.abs(speed));
		}
		skid(vehicle, body, speed);
		flat(vehicle, box, Math.abs(speed));
		if (audio.kind() == VehicleAudio.CAR && body != null && on && body.gear() == 0) {
			back(body, speed, pedal);
		} else {
			end(BACK);
		}
		damage(vehicle.health(), on && audio.kind() <= VehicleAudio.MOTORBIKE, box == null ? 0 : Math.min(1, Math.abs(speed) / box.top()));
	}

	private void road(double speed) {
		double part = Math.min(1, 2 * speed);
		if (surface < 0 || part <= ROLLS) {
			end(ROAD);
			return;
		}
		Tone tone = road(surfaces.kind(surface), part, distance());
		hum(ROAD, BANK, tone.sample, loudness + tone.decibels, tone.speed, 3);
	}

	static Tone road(SurfaceAudio.Kind kind, double part, double distance) {
		double pitch = 0.75 + 0.5 * Math.max(1, distance / 72);
		return new Tone(kind.loose() ? 22 : 21, (kind.loose() ? -7.5 : -12) + decibels(part), kind.green() ? pitch * 1.3 : pitch);
	}

	private void skid(Traffic.Vehicle vehicle, @Nullable Chassis body, double speed) {
		int[] slips = new int[vehicle.type.kind.twoWheeled() ? 2 : 4];
		for (int i = 0; i < slips.length; i++) {
			slips[i] = body != null ? body.slip(i) : guess(vehicle, i % 2 == 1);
		}
		double wanted = surface < 0 ? 0 : squeal(slips, body == null ? 'R' : body.drive(), gas, speed, audio.kind() == VehicleAudio.BICYCLE);
		sliding += (wanted - sliding) * 0.5;
		double part = sliding / slips.length;
		if (part < 0.001) {
			skid.end(this);
			return;
		}
		Tone tone = skid(surfaces.kind(surface), audio.kind(), sliding, slips.length);
		skid.play(this, BANK, tone.sample, loudness + tone.decibels, tone.speed, 2.5f);
	}

	/** sum: from {@link #squeal}. */
	static Tone skid(SurfaceAudio.Kind kind, int vehicle, double sum, int wheels) {
		double level = decibels(sum / wheels);
		if (vehicle == VehicleAudio.BICYCLE) {
			return new Tone(0, level - 12, 0.9 + 0.25 * sum);
		} else if (kind.green()) {
			return new Tone(6, level - 12, 0.9 + 0.2 * sum);
		} else if (kind.loose()) {
			return new Tone(8, level - 9, 0.9 + 0.2 * sum);
		}
		return new Tone(24, level, (0.8 + 0.125 * sum) * (vehicle == VehicleAudio.MOTORBIKE ? 1.2 : 1));
	}

	/** The network tells nothing about the wheels of others: the handbrake locks the rear ones, and whoever goes sideways slides. */
	private static int guess(Traffic.Vehicle vehicle, boolean rear) {
		Motion motion = vehicle.motion();
		double aside = Math.sqrt(Math.max(0, motion.velocity.lengthSquared() - motion.forward() * motion.forward() - motion.velocity.z * motion.velocity.z));
		boolean bike = vehicle.type.kind.twoWheeled();
		return rear && (vehicle.keys() & HANDBRAKE) != 0 ? 3 : !bike && aside > SLIDES ? 2 : 0;
	}

	/** Sum of the noise of the wheels, 0x4F5F30 and 0x4F6000: spinning by the gas, sliding and locked ones by the speed. */
	static double squeal(int[] slips, char drive, double gas, double speed, boolean bicycle) {
		boolean rear = slips[1] == 2 || slips.length > 2 && slips[3] == 2;
		double fast = Math.abs(speed);
		double sum = 0;
		for (int i = 0; i < slips.length; i++) {
			boolean front = i % 2 == 0;
			boolean driven = drive == '4' || drive == 'F' == front;
			sum += switch (slips[i]) {
				case 1 -> driven && gas > SPINS ? (gas - SPINS) / 0.6 * 0.75 : 0;
				// Front wheels that slide alone are not heard.
				case 2 -> front && !rear ? 0 : Math.min(1, fast) * 0.75 * (bicycle && !driven ? 0.2 : 1);
				case 3 -> fast > CREEPS ? Math.min(1, 5 * fast) * 1.2 : 0;
				default -> 0;
			};
		}
		return sum;
	}

	private void flat(Traffic.Vehicle vehicle, @Nullable Chassis box, double speed) {
		double part = box == null || surface < 0 || vehicle.shell().tyres == 0 ? 0 : Math.min(1, speed / (0.3 * box.top()));
		hum(FLAT, BANK, 4, loudness - 9 + decibels(part), 1 + 0.4 * part, 2);
	}

	private void back(Chassis body, double speed, int pedal) {
		double part = surface < 0 ? 0 : Math.abs(speed / body.bottom());
		hum(BACK, BANK, pedal < 0 ? 19 : 20, loudness - 6 + decibels(part), 0.75 + 0.2 * part, 1);
	}

	private void damage(float health, boolean on, double part) {
		if (on && health > 0 && health < DAMAGED) {
			hum(RATTLE, FAULTS, 28, loudness - 24 + 3 * part, 0.9 + 0.2 * part, 1);
		} else {
			end(RATTLE);
		}
		if (on && health > 0 && health < BROKEN && audio.kind() == VehicleAudio.CAR) {
			hum(KNOCK, BANK, 2, loudness - 24 + 6 * part, 0.9 + 0.3 * part, 2.5f);
		} else {
			end(KNOCK);
		}
	}
}
