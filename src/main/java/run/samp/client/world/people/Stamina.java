package run.samp.client.world.people;

import run.samp.client.world.SampPlayer;

/**
 * How long the own player can still sprint: CPlayerPed::HandleSprintEnergy, 0x60A610, and 0x60A550. SA-MP leaves it on: its own main.scm
 * sets the stamina of CJ (stat 22) to 999 and his fat and muscles to nothing, and never makes the sprint endless.
 */
final class Stamina {
	/** Fiftieths of a second: 3000 for a full stat and 150 for everybody, 0x559DC9. */
	private static final double FULL = 0.999 * 3000 + 150;
	/** The sprint ends here, and another one begins only above zero. */
	private static final double SPENT = -150;
	/** What comes back in a fiftieth of a second while running, 0x60F1BB, and while walking or standing, 0x60F1E7. */
	private static final double RUNNING = 0.15;
	private static final double RESTING = 0.5;

	private double left = FULL;
	private boolean spent;

	void rest() {
		left = FULL;
		spent = false;
	}

	/** Test hook: takes everything but the given seconds of sprint. */
	void drain(double seconds) {
		left = SPENT + seconds * SampPlayer.TICKS * SampPlayer.WIRE_SPEED;
	}

	/** One tick with what the legs do. */
	void tick(Gait gait) {
		boolean sprints = gait == Gait.SPRINT || gait == Gait.CRAWL;
		double steps = SampPlayer.WIRE_SPEED;
		if (sprints) {
			left = Math.max(SPENT, left - steps);
		} else if (!gait.flies()) {
			left = Math.min(FULL, left + steps * (gait == Gait.RUN ? RUNNING : RESTING));
		}
		spent = sprints ? left <= SPENT : left <= 0;
	}

	/** No sprint now. */
	boolean spent() {
		return spent;
	}

	/** Stands out of breath. */
	boolean tired() {
		return left < 0;
	}
}
