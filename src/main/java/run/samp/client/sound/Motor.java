package run.samp.client.sound;

import java.util.Map;
import java.util.TreeMap;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import run.samp.client.world.Traffic;
import run.samp.client.world.vehicle.Motion;
import run.samp.gta.audio.SoundBanks;
import run.samp.gta.audio.VehicleAudio;
import run.samp.gta.vehicle.Chassis;

/**
 * The engine of one car or motorbike, after CAEVehicleAudioEntity of gta_sa.exe. A vehicle of somebody else has two sounds, the idling
 * and the turning engine, that change into each other by the speed, 0x501480 and 0x4FCA10. The own one goes through its gears,
 * 0x4FBB10. Loudness is in decibels, speeds are in metres per step of a fiftieth of a second, as there.
 */
final class Motor {
	/** Places of the samples, in the numbers of the game; the first two are in the bank of the idling engine. */
	private static final int TURN = 0;
	private static final int IDLE = 1;
	private static final int CRUISE = 2;
	private static final int GEAR = 3;
	private static final int COAST = 4;
	private static final int[] SAMPLES = {0, 1, 1, 0, 2};
	private static final int OFF = -1;

	/** The game counts by its frames, thirty in a second. */
	private static final float FRAMES = 1.5f;
	private static final float TICK = 0.05f;
	private static final int WAIT = 40;
	private static final int REVVED = 150;
	/** A new gear is heard so many seconds before the end of the sample. */
	private static final float SHIFT = 0.12f;
	private static final int GEARS = 5;
	/** Event 0x4D and 0x67 of audio/CONFIG/EventVol.dat. */
	private static final float LOUDNESS = -3;
	private static final float START_LOUDNESS = -12;
	static final int START_BANK = 138;
	static final int START = 37;

	private static final float[] GEAR_SPEED = {0.4f, 0.22f, 0.13f, 0.075f, 0, -0.075f};
	private static final float[] IDLE_SPEED = {0, 0, 0.075f, 0.7f, 0.15f, 1.1f, 0.25f, 1.25f, 1, 1.7f};
	/** Curves of the change from the idling to the turning engine: loudness and speed of the one and of the other. */
	private static final float[] LEAVING = {0, 1, 0.3f, 1, 0.5f, 1, 0.7f, 0.707f, 1, 0};
	private static final float[] LEAVING_SPEED = {0, 1, 0.3f, 1, 0.5f, 0.85f, 0.7f, 0.85f, 1, 0.85f};
	private static final float[] COMING = {0, 0, 0.3f, 0, 0.5f, 0.707f, 0.7f, 1, 1, 1};
	private static final float[] COMING_SPEED = {0, 1, 0.5f, 1, 0.7f, 1.2f, 0.85f, 1, 1, 1};

	private final VehicleAudio audio;
	/** The own one is heard from inside. */
	private final boolean around;
	private final Voice[] voices = new Voice[SAMPLES.length];
	private int mode = OFF;
	/** Changes of the simple engine: what is coming in and what is going out. */
	private float coming;
	private float leaving;
	/** The own engine: gear of the sound, seconds of its sample, how long it cruises, and ticks in which hills may change it. */
	private int gear;
	private float played;
	private float revved;
	/** Loudness and speed of the sound that follows the gas. */
	private double coasting;
	private double coastingSpeed;
	private int climbing;
	private int climbed;
	private double before;
	/** Set for a tick. */
	private Vec3 at = Vec3.ZERO;
	private float far;
	private float doppler = 1;

	Motor(VehicleAudio audio, boolean around) {
		this.audio = audio;
		this.around = around;
	}

	boolean around() {
		return around;
	}

	/** What the game hears between the vehicle and the listener. */
	void place(Vec3 at, float far, float doppler) {
		this.at = at;
		this.far = far;
		this.doppler = doppler;
	}

	/** The starter, when the engine has just been switched on. */
	void starter() {
		SoundBanks.Sample sample = Samples.get(START_BANK, START);
		if (sample != null) {
			Voice voice = new Voice(START_BANK, START, sample, around);
			voice.set(at, START_LOUDNESS + far, doppler);
			voice.start();
		}
	}

	/** Test hook: what sounds now, as bank/sample with its speed. */
	Map<String, Float> heard() {
		Map<String, Float> result = new TreeMap<>();
		for (Voice voice : voices) {
			if (voice != null && voice.playing()) {
				result.put(voice.bank + "/" + voice.index, voice.getPitch());
			}
		}
		return result;
	}

	void end() {
		for (int i = 0; i < voices.length; i++) {
			end(i);
		}
		mode = OFF;
		gear = 0;
	}

	private void end(int part) {
		if (voices[part] != null) {
			voices[part].end();
			voices[part] = null;
		}
	}

	private void play(int part, double decibels, double speed) {
		float loud = (float) decibels + audio.volume() + LOUDNESS + far;
		Voice voice = voices[part];
		if (voice == null || !voice.playing() && part != COAST) {
			int bank = part <= IDLE ? audio.idling() : audio.pulling();
			SoundBanks.Sample sample = Samples.get(bank, SAMPLES[part]);
			if (sample == null) {
				return;
			}
			voice = new Voice(bank, SAMPLES[part], sample, around);
			voice.set(at, loud, (float) speed * doppler);
			voice.start();
			voices[part] = voice;
		} else {
			voice.set(at, loud, (float) speed * doppler);
		}
	}

	private static double decibels(double part) {
		return part < 0.00001 ? -100 : 20 * Math.log10(part);
	}

	private static double curve(float[] points, double x) {
		for (int i = 2; i < points.length; i += 2) {
			if (x <= points[i]) {
				return Mth.lerp((x - points[i - 2]) / (points[i] - points[i - 2]), points[i - 1], points[i + 1]);
			}
		}
		return points[points.length - 1];
	}

	// ---------- vehicles of others ----------

	void simple(Traffic.Vehicle vehicle, Chassis box) {
		double part = Math.min(1, Math.abs(vehicle.motion().forward()) / Motion.WIRE / box.top());
		int wanted = part < (mode == TURN ? 0.15 : 0.2) ? IDLE : TURN;
		if (mode == OFF) {
			coming = 1;
			leaving = 1;
		} else if (wanted != mode) {
			coming = 0;
			leaving = 0;
		} else {
			coming = Math.min(1, coming + (mode == IDLE ? 0.1f : 0.05f) * FRAMES);
			leaving = Math.min(1, leaving + (mode == IDLE ? 0.1f : 0.05f) * FRAMES);
		}
		mode = wanted;
		boolean gone = leaving > 0.99f;
		double low = Math.min(1, part / 0.2);
		double high = Math.clamp((part - 0.15) / 0.85, 0, 1);
		double idle = -3 + 3 * low;
		double turn = -4.5 + 4.5 * high;
		if (mode == IDLE) {
			play(IDLE, idle + decibels(coming) / 2, 0.85 + 0.35 * low);
			if (gone) {
				end(TURN);
			} else {
				play(TURN, turn + decibels(1 - leaving) / 2, 0.9 + 0.6 * high);
			}
		} else {
			play(TURN, turn + decibels(curve(COMING, coming)), (0.9 + 0.6 * high) * curve(COMING_SPEED, coming));
			if (gone) {
				end(IDLE);
			} else {
				play(IDLE, idle + decibels(curve(LEAVING, leaving)), (0.85 + 0.35 * low) * curve(LEAVING_SPEED, leaving));
			}
		}
	}

	// ---------- the own vehicle ----------

	void own(Traffic.Vehicle vehicle, Chassis box, Motion.Controls controls) {
		double speed = vehicle.motion().forward() / Motion.WIRE;
		double slope = speed == 0 ? 0 : vehicle.motion().velocity.z / Motion.WIRE / speed;
		boolean back = speed < -0.001;
		boolean gas = controls.throttle() > 0 || controls.both();
		boolean loose = controls.throttle() < 0 || controls.both() || controls.handbrake() || box.spin() > 5 || !box.touches();
		boolean slow = !audio.gearless() && speed < 0.1;
		climbing = Math.max(0, climbing - 1);
		climbed = Math.max(0, climbed - 1);

		if (mode == OFF) {
			// The short ones cannot wait for the disk later.
			for (int part = 0; part < SAMPLES.length; part++) {
				Samples.get(part <= IDLE ? audio.idling() : audio.pulling(), SAMPLES[part]);
			}
		}
		int wanted;
		if (!gas) {
			wanted = IDLE;
		} else if (back || loose || slow) {
			wanted = TURN;
		} else {
			boolean more = box.gear() < box.gears() && speed > before + 0.001 * FRAMES;
			boolean hill = more && slope > 0.2;
			wanted = switch (mode) {
				case GEAR -> hill && climbing > 0 || !shift(box) ? CRUISE : GEAR;
				case CRUISE -> more && climbed > 0 && speed > before + 0.0015 * FRAMES ? GEAR : CRUISE;
				default -> hill ? CRUISE : GEAR;
			};
		}
		if (wanted != mode) {
			change(wanted, box);
		}
		if (voices[COAST] != null && voices[COAST].playing()) {
			play(COAST, coasting, coastingSpeed);
		}
		if (mode == CRUISE) {
			revved = speed > before - 0.05 ? Math.min(REVVED, revved + FRAMES) : Math.max(0, revved - 0.25f * FRAMES);
		}
		before = speed;

		double part = Math.min(1, Math.abs(speed) / box.top());
		double first = Math.min(1, Math.abs(speed) / box.shifts());
		double hills = slope > 0 ? -Math.min(slope, 0.2) / 0.2 * 0.15 : Math.min(-slope, 0.2) / 0.2 * 0.15;
		double lean = audio.kind() == VehicleAudio.MOTORBIKE ? Math.abs(Math.sin(vehicle.motion().lean())) * 0.12 : 0;
		double strain = (1 + (back ? -hills : hills) * first) * (1 + lean * first);
		double spin = box.spin();
		switch (mode) {
			case TURN -> play(TURN, 4 * box.within(Math.abs(speed)) - 4, (spin > 5 ? (spin - 5) * 0.04 + 1.2 : spin * 0.04 + 1) * strain);
			case IDLE -> play(IDLE, 1.5 * part - 3, (0.65 * curve(IDLE_SPEED, part) + 0.85) * strain);
			case CRUISE -> play(CRUISE, audio.gearless() ? -2 : revved * 2 / REVVED,
					(spin * 0.05 + (audio.gearless() ? 1 : 0.925) + revved * 0.325 / REVVED) * strain);
			case GEAR -> {
				double pitch = (spin * 0.05 + 1 + (audio.gearless() ? 0 : GEAR_SPEED[gear])) * strain;
				play(GEAR, audio.gearless() ? -2 : gear * 0.4 - 2, pitch);
				played += (float) pitch * TICK;
			}
			default -> throw new IllegalStateException();
		}
	}

	private void change(int wanted, Chassis box) {
		if (mode != OFF) {
			end(mode);
			if (wanted == IDLE) {
				double part = Math.min(1, Math.abs(before) / box.top());
				end(COAST);
				coasting = 1.5 * part - 3;
				coastingSpeed = 0.5 * part + 0.75;
				play(COAST, coasting, coastingSpeed);
			}
		}
		if (wanted == GEAR) {
			gear = audio.gearless() ? 1 : Math.min(Math.min(Math.max(box.gear(), 1), gear), Math.max(box.gears() - 1, 0));
			played = 0;
			climbing = mode == CRUISE ? WAIT : 0;
		} else if (wanted == CRUISE) {
			climbed = mode == GEAR ? WAIT : 0;
			revved = 0;
		}
		mode = wanted;
	}

	/** At the end of the sample the next gear begins with it; false after the last one. */
	private boolean shift(Chassis box) {
		Voice voice = voices[GEAR];
		if (voice == null) {
			return true;
		}
		float length = voice.seconds();
		if (played < length - SHIFT) {
			return true;
		}
		if (gear + 2 > box.gears() && box.gear() >= box.gears()) {
			return false;
		}
		gear = Math.min(GEARS, gear + 1);
		played -= length;
		return true;
	}
}
