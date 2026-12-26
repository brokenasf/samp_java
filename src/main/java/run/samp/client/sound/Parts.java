package run.samp.client.sound;

import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;

import net.minecraft.world.phys.Vec3;

import run.samp.gta.audio.SoundBanks;

/** The sounds of one source, each in a place of its own; what is played again there only changes. */
class Parts {
	/**
	 * Where the source is for the listener. distance: metres; turned: decibels lost behind the camera; doppler: change of the speed;
	 * around: it has no side, as for the one who sits in the vehicle.
	 */
	record Place(Vec3 at, double distance, float turned, float doppler, boolean around) {
		float far(float reach) {
			return around ? 0 : VehicleSounds.attenuation(distance / reach) + turned;
		}
	}

	private final Map<Integer, Voice> voices = new HashMap<>();
	private Place place;

	void place(Place next) {
		place = next;
	}

	/** Metres to the listener. */
	double distance() {
		return place.distance;
	}

	/** decibels: at the source; reach: how many times farther than usual the sound carries. A sample that is not read yet waits. */
	void play(int part, int bank, int index, double decibels, double speed, float reach) {
		Voice voice = voices.get(part);
		boolean fresh = voice == null || voice.bank != bank || voice.index != index || !voice.playing();
		if (fresh) {
			SoundBanks.Sample sample = Samples.get(bank, index);
			if (sample == null) {
				return;
			}
			end(part);
			voice = new Voice(bank, index, sample, place.around);
			voices.put(part, voice);
		}
		voice.set(place.at, (float) decibels + place.far(reach), (float) speed * place.doppler);
		if (fresh) {
			voice.start();
		}
	}

	boolean plays(int part) {
		return voices.containsKey(part) && voices.get(part).playing();
	}

	/** Seconds of the sample in a place, zero without one. */
	float seconds(int part) {
		return voices.containsKey(part) ? voices.get(part).seconds() : 0;
	}

	void end(int part) {
		Voice voice = voices.remove(part);
		if (voice != null) {
			voice.end();
		}
	}

	void end() {
		voices.values().forEach(Voice::end);
		voices.clear();
	}

	/** Test hook: what sounds now, as bank/sample with its speed. */
	Map<String, Float> heard() {
		Map<String, Float> result = new TreeMap<>();
		voices.values().stream().filter(Voice::playing).forEach(voice -> result.put(voice.bank + "/" + voice.index, voice.getPitch()));
		return result;
	}
}
