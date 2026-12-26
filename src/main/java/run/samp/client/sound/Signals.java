package run.samp.client.sound;

import run.samp.client.world.Traffic;
import run.samp.gta.audio.VehicleAudio;

/** Horn and siren of one vehicle, 0x4F99D0 of gta_sa.exe. The horn key turns the running siren into the fast one. */
final class Signals extends Parts {
	private static final int HORN = 0;
	private static final int SIREN = 1;
	private static final int BANK = 74;
	private static final int SLOW = 10;
	private static final int FAST = 11;
	/** The music of the ice cream van, which has no fast siren. */
	private static final int VAN = 423;
	private static final int VAN_BANK = 79;
	private static final int VAN_MUSIC = 3;
	/** Events 0x5F, 0x60 and 0x61 of audio/CONFIG/EventVol.dat, and how far they carry. */
	private static final float HORN_LOUDNESS = 0;
	private static final float BELL_LOUDNESS = -9;
	private static final float SIREN_LOUDNESS = -3;
	private static final float HORN_REACH = 2.5f;
	private static final float SIREN_REACH = 3;

	private final VehicleAudio audio;

	Signals(VehicleAudio audio) {
		this.audio = audio;
	}

	void tick(Traffic.Vehicle vehicle, boolean horn) {
		boolean siren = vehicle.siren();
		// Number 0 is the bell of the bicycles, with its own loudness and speed.
		if (horn && !siren && audio.horn() == 0) {
			play(HORN, BANK, 0, BELL_LOUDNESS, 1, HORN_REACH);
		} else if (horn && !siren && audio.horn() > 0) {
			play(HORN, BANK, audio.horn(), HORN_LOUDNESS + audio.volume(), audio.hornSpeed(), HORN_REACH);
		} else {
			end(HORN);
		}
		if (!siren) {
			end(SIREN);
		} else if (vehicle.model.id() == VAN) {
			play(SIREN, VAN_BANK, VAN_MUSIC, SIREN_LOUDNESS, 1, SIREN_REACH);
		} else {
			play(SIREN, BANK, horn ? FAST : SLOW, SIREN_LOUDNESS, 1, SIREN_REACH);
		}
	}
}
