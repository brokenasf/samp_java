package run.samp.gta.vehicle;

/**
 * Line of handling.cfg. The speeds and accelerations are in metres and seconds, the data for the wheels is in the units of
 * {@link Chassis}. The top speed and the acceleration here are those of the vehicles without wheels on a road.
 */
public record Handling(float mass, float submerged, float traction, float topSpeed, float acceleration, float braking, float steeringLock,
		float damage, Wheels wheels) {
	static final Handling DEFAULT = new Handling(1500, 0.75f, 0.7f, 40, 8, 8, 0.6f, 0.5f, null);
	/** Air resistance keeps boats and aircraft below the number in the file. */
	private static final float REACHED = 0.92f;
	/** The gearbox passes on this part of the engine acceleration. */
	private static final float DRIVE = 0.4f;

	/**
	 * What the original makes of the numbers, 0x5BD830 and 0x6F5080. centre: of mass; loss: grip left while slipping;
	 * traction and brakes: share of the front wheels; upper and lower: ends of the suspension; dive: how little the body nods.
	 */
	record Wheels(double turn, double drag, double[] centre, double grip, double loss, double traction, int gears, double engine, double inertia,
			char drive, double brake, double brakes, double lock, double spring, double damping, double upper, double lower, double bias,
			double dive, int flags) {
	}

	/**
	 * Line of handling.cfg that starts with "!". lean: sine of the steepest one; answer: how fast it is taken; wheelie and stoppie:
	 * sines of the slopes at which one wheel can be held up, and how strongly it is held there.
	 */
	record Bike(double lean, double answer, double steer, double slip, double wheelie, double stoppie, double turn, double wheelieHold,
			double stoppieHold) {
		static Bike parse(String[] f) {
			return new Bike(sine(f[6]), number(f[8]), number(f[9]), number(f[10]), sine(f[12]), sine(f[13]), number(f[14]),
					number(f[15]), number(f[16]));
		}
	}

	/** Line of handling.cfg that starts with "%": place of the screw, rising on fast water, and what is left of the speeds after a step. */
	record Boat(double screwY, double screwZ, double screwUp, double plane, double planeLimit, double planeAt, double[] move, double[] turn) {
		static Boat parse(String[] f) {
			return new Boat(number(f[2]), number(f[3]), number(f[4]), number(f[5]), number(f[6]), number(f[7]),
					new double[] {number(f[9]), number(f[10]), number(f[11])}, new double[] {number(f[12]), number(f[13]), number(f[14])});
		}
	}

	static Handling parse(String[] f) {
		Wheels wheels = new Wheels(number(f[2]), number(f[3]), new double[] {number(f[4]), number(f[5]), number(f[6])}, number(f[8]), number(f[9]),
				number(f[10]), (int) number(f[11]), number(f[13]), number(f[14]), Character.toUpperCase(f[15].charAt(0)), number(f[17]), number(f[18]),
				Math.toRadians(number(f[20])), number(f[21]), number(f[22]), number(f[24]), number(f[25]), number(f[26]), number(f[27]),
				(int) Long.parseLong(f[32], 16));
		return new Handling(number(f[1]), number(f[7]) / 100, number(f[8]), number(f[12]) / 3.6f * REACHED, number(f[13]) * DRIVE, number(f[17]),
				(float) Math.toRadians(number(f[20])), number(f[29]), wheels);
	}

	/** Speed in the file, in metres per step of the original. */
	double limit() {
		return topSpeed / REACHED / 50;
	}

	private static double sine(String degrees) {
		return Math.sin(Math.toRadians(number(degrees)));
	}

	private static float number(String text) {
		return Float.parseFloat(text);
	}
}
