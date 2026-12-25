package run.samp.client.world.tuning;

import java.util.List;

/** A garage of a tuning shop. shop: 1 TransFender, 2 Loco Low Co., 3 Wheel Arch Angels, which is also the interior. */
record Site(int shop, float[] place, float height, int door) {
	/** Numbers from the script CARMOD1 of SA-MP: 0x065C, 0x0ACF, 0x0D84. The doors are objects of the map. */
	static final List<Site> ALL = List.of(
			new Site(1, new float[] {1042.01f, -1019.93f, 31.127f}, 2, 5779),
			new Site(1, new float[] {-1935.53f, 247.029f, 33.561f}, 2, 11313),
			new Site(1, new float[] {2387.07f, 1050.51f, 9.812f}, 2, 9093),
			new Site(2, new float[] {2645.11f, -2045.74f, 12.607f}, 4, 5340),
			new Site(3, new float[] {-2723.84f, 217.804f, 3.585f}, 1, 10575));

	static final float REACH = 4;
	private static final float[][] INSIDE = {{617.536f, -1.99f, 999.98f}, {616.783f, -74.815f, 997.014f}, {615.286f, -124.239f, 996.995f}};
	private static final float[] AWAY = {0, 180, 90};
	/** Loco Low Co. lets the car out at its own height, 0x0BFA. */
	private static final float LOCO_FLOOR = 12.5f;

	float[] inside() {
		return INSIDE[shop - 1];
	}

	/** Heading of the car that leaves. */
	float heading() {
		return AWAY[shop - 1];
	}

	float[] outside(float[] entered) {
		return shop == 2 ? new float[] {entered[0], entered[1], LOCO_FLOOR} : entered;
	}

	boolean holds(float[] at, float reach) {
		return Math.abs(at[0] - place[0]) < REACH && Math.abs(at[1] - place[1]) < REACH && Math.abs(at[2] - place[2]) < reach;
	}
}
