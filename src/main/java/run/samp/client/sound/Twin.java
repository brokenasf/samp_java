package run.samp.client.sound;

import java.util.concurrent.ThreadLocalRandom;

/** Two neighbouring samples that go round together while one of them is heard, now this and now that: 0x4F28A0 of gta_sa.exe. */
final class Twin {
	/** One of them is heard from 200 to 1000 milliseconds. */
	private static final int SHORTEST = 4;
	private static final int LONGEST = 20;
	private static final double SILENCE = -200;

	private final int part;
	private boolean second;
	private int left;

	/** part: the first of the two places it takes. */
	Twin(int part) {
		this.part = part;
	}

	void play(Parts parts, int bank, int index, double decibels, double speed, float reach) {
		if (left-- <= 0) {
			second = !second;
			left = ThreadLocalRandom.current().nextInt(SHORTEST, LONGEST + 1);
		}
		parts.play(part, bank, index, second ? SILENCE : decibels, speed, reach);
		parts.play(part + 1, bank, index + 1, second ? decibels : SILENCE, speed, reach);
	}

	void end(Parts parts) {
		parts.end(part);
		parts.end(part + 1);
	}
}
