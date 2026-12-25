package run.samp.client.world;

import it.unimi.dsi.fastutil.longs.Long2FloatOpenHashMap;

/** Roofs over the columns of blocks around the player. A few are looked up in a frame, the others wait. */
public final class Cover {
	private static final int LOOKUPS = 24;
	private static final int LIMIT = 4000;
	/** Metres over and under the eye that are searched. */
	private static final double ABOVE = 60;
	private static final double BELOW = 30;

	private final Physics physics;
	private final Long2FloatOpenHashMap known = new Long2FloatOpenHashMap();
	private long moment;
	private int left;

	public Cover(Physics physics) {
		this.physics = physics;
	}

	/** Height of the highest surface near the eye, or the lowest number while it is unknown. */
	public int height(int x, int z, double eye) {
		float ground = ground(x, z, eye);
		return Float.isNaN(ground) ? Integer.MIN_VALUE : (int) Math.ceil(ground);
	}

	/** The same exactly; NaN while it is unknown. */
	public float ground(int x, int z, double eye) {
		long now = System.nanoTime() / 16_000_000;
		if (now != moment) {
			moment = now;
			left = LOOKUPS;
		}
		long key = (long) x << 32 | z & 0xFFFFFFFFL;
		if (known.containsKey(key)) {
			return known.get(key);
		}
		if (left-- <= 0) {
			return Float.NaN;
		}
		if (known.size() > LIMIT) {
			known.clear();
		}
		float height = (float) physics.floor(x + 0.5, z + 0.5, eye + ABOVE, eye - BELOW);
		known.put(key, height);
		return height;
	}
}
