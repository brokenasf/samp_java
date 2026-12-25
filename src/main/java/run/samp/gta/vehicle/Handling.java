package run.samp.gta.vehicle;

/**
 * Line of handling.cfg. Speeds are in metres per second, accelerations in metres per second squared.
 * The game divides both of its accelerations by 2500 per step, which is the same number again in these units.
 */
public record Handling(float mass, float submerged, float traction, float topSpeed, float acceleration, float braking, float steeringLock,
		float damage) {
	static final Handling DEFAULT = new Handling(1500, 0.75f, 0.7f, 40, 8, 8, 0.6f, 0.5f);
	/** Air resistance keeps vehicles below the number in the file. */
	private static final float REACHED = 0.92f;
	/** The gearbox passes on this part of the engine acceleration. */
	private static final float DRIVE = 0.4f;

	static Handling parse(String[] f) {
		return new Handling(number(f[1]), number(f[7]) / 100, number(f[8]), number(f[12]) / 3.6f * REACHED, number(f[13]) * DRIVE, number(f[17]),
				(float) Math.toRadians(number(f[20])), number(f[29]));
	}

	private static float number(String text) {
		return Float.parseFloat(text);
	}
}
