package run.samp.client.world.people;

/** Follows one ped from tick to tick and tells how it moves. */
public final class Steps {
	/** Water above the feet at which a ped starts to swim, and at which it is below the surface. */
	public static final double SWIM_DEPTH = 1.2;
	private static final double DIVE_DEPTH = 2.4;
	/** Metres per second. */
	private static final double STILL = 0.4;
	private double walking = 2.6;
	private double running = 7.2;
	private static final double RISING = 1.5;
	private static final double FALLING = -8;
	/** The original lets a ped collapse after landing at this speed. */
	private static final double HARD = -20;
	private static final int LAUNCH_TICKS = 4;
	private static final int LAND_TICKS = 5;
	private static final int THUMP_TICKS = 9;
	private static final int COLLAPSE_TICKS = 20;
	/** Steps down and gaps of the network shorter than this are not falls. */
	private static final int LOOSE_TICKS = 3;

	private Gait gait = Gait.STAND;
	/** Ticks left of a clip that plays to its end. */
	private int hold;
	private int loose;
	private double fastest;

	/** Tells the steps apart by the speeds of a style. */
	void pace(double[] speeds) {
		walking = (speeds[0] + speeds[1]) / 2;
		running = (speeds[1] + speeds[2]) / 2;
	}

	/**
	 * One tick.
	 *
	 * @param flat speed along the ground, metres per second
	 * @param climb speed upwards
	 * @param depth height of the water surface above the feet, NaN on land
	 */
	public Gait next(double flat, double climb, boolean grounded, boolean crouched, boolean sprint, double depth) {
		if (depth > SWIM_DEPTH) {
			hold = 0;
			loose = 0;
			fastest = 0;
			gait = flat < STILL ? Gait.TREAD : depth > DIVE_DEPTH ? Gait.DIVE : sprint ? Gait.CRAWL : Gait.BREAST;
		} else if (grounded) {
			land(flat);
			if (hold > 0) {
				hold--;
			} else {
				gait = crouched ? flat < STILL ? Gait.CROUCH : Gait.SNEAK
						: flat < STILL ? Gait.STAND : flat < walking ? Gait.WALK : flat > running ? Gait.SPRINT : Gait.RUN;
			}
		} else {
			fly(climb);
		}
		return gait;
	}

	private void land(double flat) {
		if (loose >= LOOSE_TICKS) {
			boolean still = flat < walking;
			gait = fastest < HARD ? Gait.COLLAPSE : fastest < FALLING ? Gait.THUMP : Gait.LAND;
			hold = gait == Gait.COLLAPSE ? COLLAPSE_TICKS : !still ? 0 : gait == Gait.THUMP ? THUMP_TICKS : LAND_TICKS;
		}
		loose = 0;
		fastest = 0;
	}

	private void fly(double climb) {
		fastest = Math.min(fastest, climb);
		if (loose++ == 0 && climb > RISING) {
			gait = Gait.LAUNCH;
			hold = LAUNCH_TICKS;
			loose = LOOSE_TICKS;
		} else if (hold > 0) {
			hold--;
		} else if (loose >= LOOSE_TICKS) {
			gait = climb < FALLING ? Gait.FALL : gait == Gait.FALL ? Gait.FALL
					: gait == Gait.LAUNCH || gait == Gait.GLIDE ? Gait.GLIDE : Gait.DROP;
		}
	}
}
