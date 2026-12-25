package run.samp.client.world.tuning;

import java.util.List;

/** A garage of a tuning shop. shop: 1 TransFender, 2 Loco Low Co., 3 Wheel Arch Angels, which is also the interior. */
record Site(int shop, float[] place, float height, int door, float[] garage) {
	/** Places from the script CARMOD1 of SA-MP: 0x065C, 0x0ACF, 0x0D84. The doors are objects of the map, the garages are its "grge" lines: least x, y, most x, y. */
	static final List<Site> ALL = List.of(
			new Site(1, new float[] {1042.01f, -1019.93f, 31.127f}, 2, 5779, new float[] {1038.24f, -1025.67f, 1068.35f, -995.044f}),
			new Site(1, new float[] {-1935.53f, 247.029f, 33.561f}, 2, 11313, new float[] {-1941.04f, 239.541f, -1930.66f, 251.714f}),
			new Site(1, new float[] {2387.07f, 1050.51f, 9.812f}, 2, 9093, new float[] {2382.28f, 1044, 2391.14f, 1059.73f}),
			new Site(2, new float[] {2645.11f, -2045.74f, 12.607f}, 4, 5340, new float[] {2640.78f, -2049.99f, 2648.96f, -2039.55f}),
			new Site(3, new float[] {-2723.84f, 217.804f, 3.585f}, 1, 10575, new float[] {-2728.53f, 212.295f, -2716.36f, 222.669f}));

	static final float REACH = 4;
	private static final float[][] INSIDE = {{617.536f, -1.99f, 999.98f}, {616.783f, -74.815f, 997.014f}, {615.286f, -124.239f, 996.995f}};
	private static final float[] AWAY = {0, 180, 90};
	/** Loco Low Co. lets the car out at its own height, 0x0BFA. */
	private static final float LOCO_FLOOR = 12.5f;

	/** CGarage::Update, 0x44C6BD and 0x44C578: metres from the walls at which the door opens, and from the middle at which it shuts. */
	private static final double OPENS = 8;
	private static final double SHUTS = 30;

	boolean opens(float[] at) {
		return Math.hypot(at[0] - Math.clamp(at[0], garage[0], garage[2]), at[1] - Math.clamp(at[1], garage[1], garage[3])) < OPENS;
	}

	boolean shuts(float[] at) {
		return Math.hypot(at[0] - (garage[0] + garage[2]) / 2, at[1] - (garage[1] + garage[3]) / 2) > SHUTS;
	}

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
