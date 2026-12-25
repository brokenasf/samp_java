package run.samp.gta.vehicle;

/**
 * Line of handling.cfg. Speeds are in metres per second, accelerations in metres per second squared.
 * The game divides both of its accelerations by 2500 per step, which is the same number again in these units.
 */
public record Handling(float mass, float submerged, float traction, float topSpeed, float acceleration, float braking, float steeringLock,
		float damage, float drag, int gears, float gearbox, float engine, int flags) {
	static final Handling DEFAULT = new Handling(1500, 0.75f, 0.7f, 40, 8, 8, 0.6f, 0.5f, 2, 5, 50, 20, 0);
	/** Air resistance keeps vehicles below the number in the file. */
	private static final float REACHED = 0.92f;
	/** The gearbox passes on this part of the engine acceleration. */
	private static final float DRIVE = 0.4f;
	/** A step of the original game, in which it counts speeds, is a fiftieth of a second. */
	private static final float STEPS = 50;
	/**
	 * Part of the thrust that moves the vehicle. The rest is lost at the wheels in a way not taken from the game yet: these two
	 * numbers are chosen, not found there, so that an Infernus reaches 222 km/h and an NRG-500 178.
	 */
	private static final float CAR_SHARE = 0.238f;
	private static final float BIKE_SHARE = 0.406f;
	/** Thrust in the reverse gear against the highest one. */
	private static final float REVERSE_GEAR = 4.5f;
	/** Share of the band of a gear after which the next one is taken. */
	private static final float SHIFT = 0.6667f;
	private static final int BOOST_FIRST = 1;
	private static final int BOOST_SECOND = 2;
	private static final int LIMITED = 0x1000000;

	static Handling parse(String[] f) {
		return new Handling(number(f[1]), number(f[7]) / 100, number(f[8]), number(f[12]) / 3.6f * REACHED, number(f[13]) * DRIVE, number(f[17]),
				(float) Math.toRadians(number(f[20])), number(f[29]), number(f[3]), (int) number(f[11]), number(f[12]) / 3.6f, number(f[13]),
				(int) Long.parseLong(f[32], 16));
	}

	/** The speed at which a sixth of the engine meets the air, as cHandlingDataMgr::ConvertDataToGameUnits looks for it. */
	private float cruise() {
		return (flags & LIMITED) != 0 ? gearbox / 1.2f : Math.min(gearbox, (float) Math.sqrt(engine / 6 / (drag / 2000)));
	}

	/** The gearbox gives nothing above this speed. */
	public float limit(boolean bike, boolean back) {
		if (!back) {
			return cruise() * 1.2f;
		}
		return bike ? 0.05f * STEPS : Math.max(0.2f * STEPS, cruise() * ((flags & LIMITED) != 0 ? 0.25f : 0.3f));
	}

	/** Acceleration by the engine at a speed along the way it pulls, as in CTransmission::CalculateDriveAcceleration; the air is apart. */
	public float thrust(float speed, boolean bike, boolean back) {
		float share = engine * DRIVE * (bike ? 0.5f * BIKE_SHARE : CAR_SHARE);
		if (back) {
			return share * REVERSE_GEAR;
		}
		// Each gear ends at its place in the upper half of the speeds, and the next is taken before that. The original counts from its
		// limit; with the thrust above the last gear would never be reached, so here it is the speed at which the air stops the vehicle.
		float top = Math.min(limit(bike, false), (float) Math.sqrt(share / (drag / 2000)));
		int gear = 1;
		while (gear < gears && speed > shift(gear, top)) {
			gear++;
		}
		float low = gears > 1 ? 1 - (gear - 1) / (gears - 1f) : 0;
		float boost = (flags & BOOST_FIRST) != 0 ? 5 : (flags & BOOST_SECOND) != 0 ? 4 : 3;
		return share * (1 + low * low * boost);
	}

	private float shift(int gear, float top) {
		float before = gear == 1 ? 0 : end(gear - 1, top);
		return before + (end(gear, top) - before) * SHIFT;
	}

	private float end(int gear, float top) {
		return top * (0.5f + 0.5f * gear / gears);
	}

	/** Braking by the air. */
	public float air(float speed) {
		return drag / 2000 * speed * speed;
	}

	private static float number(String text) {
		return Float.parseFloat(text);
	}
}
