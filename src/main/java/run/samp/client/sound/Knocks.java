package run.samp.client.sound;

import java.util.concurrent.ThreadLocalRandom;

import run.samp.gta.audio.SurfaceAudio;
import run.samp.gta.audio.VehicleAudio;

/**
 * Short sounds of one vehicle, after gta_sa.exe: doors, burst tyres and the hook of a trailer, 0x4F6420, and collisions, 0x4DBA10, the
 * first blow of which is heard whole, 0x4DB150, and the scraping after it as a loop, 0x4DB450 and 0x4DA540.
 */
final class Knocks extends Parts {
	static final int GENERAL = 138;
	static final int BLOWS = 39;
	private static final int TYRES = 27;
	private static final int HOOKS = 143;
	private static final int HOOK = 70;
	/** By the kind of the doors in the table of the vehicles. */
	private static final int[] OPENED = {39, 41, 40, 43, 42};
	private static final int[] SHUT = {32, 34, 33, 36, 35};
	private static final int USUAL = 2;
	/** Events 0x4E, 0x54, 0x5A, 0x72 and 0x74 of audio/CONFIG/EventVol.dat. */
	private static final double DOOR = -6;
	private static final double BURST = -6;
	private static final double HITCH = 12;
	private static final double BLOW = -3;

	/** Numbers of data/surfinfo.dat: the body of a car, and what it is when it comes down on the ground. */
	static final int BODY = 63;
	static final int BELLY = 67;
	private static final float REACH = 2;
	private static final int SCRAPE = 0;
	private static final int TOUCHES = 3;
	private static final float FRAMES = 1.5f;

	private final VehicleAudio audio;
	private final SurfaceAudio surfaces;
	/** Ticks until the scraping ends without another touch, its sample, its loudness and its speed. */
	private int touches;
	private int scraping;
	private double loud;
	private double fast;
	private boolean struck;
	private int last;

	Knocks(VehicleAudio audio, SurfaceAudio surfaces) {
		this.audio = audio;
		this.surfaces = surfaces;
	}

	/** Reads the samples before the first of them is needed: a blow does not wait for the disk. */
	static void ready() {
		for (int i = 0; i < 72; i++) {
			Samples.get(BLOWS, i);
		}
		for (int i = SHUT[0]; i <= OPENED[3]; i++) {
			Samples.get(GENERAL, i);
		}
		Samples.get(TYRES, 0);
		Samples.get(HOOKS, HOOK);
	}

	private static double about(double speed, double spread) {
		return speed + ThreadLocalRandom.current().nextDouble(-spread, spread);
	}

	void door(boolean opens) {
		int kind = audio.doors() < 0 || audio.doors() >= SHUT.length ? USUAL : audio.doors();
		once(GENERAL, (opens ? OPENED : SHUT)[kind], DOOR, about(1, 0.02), 1);
	}

	void burst() {
		once(TYRES, 0, BURST, 1, 1);
	}

	void hook(boolean fastened) {
		once(HOOKS, HOOK, HITCH, about(fastened ? 0.56 : 0.5, 0.05), REACH);
	}

	/** Call in every tick: ends the scraping when nothing touches the vehicle any more. */
	void tick() {
		if (touches > 0 && --touches == 0) {
			end(SCRAPE);
		} else if (touches > 0) {
			play(SCRAPE, BLOWS, scraping, loud, fast, REACH);
		}
		struck &= rings();
	}

	/** own and other: surfaces that met; lost: speed lost, moved: speed of the vehicle, in metres per step of a fiftieth of a second. */
	void strike(int own, int other, double lost, double moved) {
		if (touches == 0 && !struck) {
			struck = blow(own, other, lost) | blow(other, own, lost);
			return;
		}
		double hard = surfaces.blow(own).hardness() * surfaces.blow(other).hardness() * 1e-4 * moved;
		if (touches == 0) {
			double part = Math.min(0.3, 3 * Math.sqrt(hard));
			SurfaceAudio.Kind kind = surfaces.kind(other);
			scraping = kind.green() && kind != SurfaceAudio.Kind.LONG_GRASS ? 0 : kind == SurfaceAudio.Kind.WATER ? 3 : 2;
			loud = scrape(part);
			fast = 0.8 * Math.max(0.75, part);
		} else {
			double part = Math.min(1, 3 * hard);
			loud += Math.clamp(scrape(part) - loud, -FRAMES, FRAMES);
			fast += Math.clamp(0.8 * Math.max(0.75, part) - fast, -0.1 * FRAMES, 0.1 * FRAMES);
		}
		touches = TOUCHES;
	}

	private static double scrape(double part) {
		return BLOW + decibels(Math.min(1, part * 4 / 3));
	}

	/** One of the two that met: it sounds by the hardness of the other one. False when it makes no sound. */
	private boolean blow(int surface, int other, double lost) {
		SurfaceAudio.Blow row = surfaces.blow(surface);
		double level = level(row, surfaces.blow(other), lost);
		if (row.first() < 0 || level < Voice.SILENT) {
			return false;
		}
		int sample = row.first();
		if (row.last() > row.first()) {
			do {
				sample = ThreadLocalRandom.current().nextInt(row.first(), row.last() + 1);
			} while (sample == last);
			last = sample;
		}
		once(BLOWS, sample, level, about(1, 0.02), REACH);
		return true;
	}

	/** Loudness of a blow, 0x4DB280. */
	static double level(SurfaceAudio.Blow row, SurfaceAudio.Blow other, double lost) {
		int strength = (int) Math.min(100, other.hardness() * lost * 5);
		return strength < 1 ? -100 : BLOW - 3 + decibels(Math.min(1, strength / (100.0 - row.threshold())));
	}

	@Override
	void end() {
		super.end();
		touches = 0;
		struck = false;
	}
}
