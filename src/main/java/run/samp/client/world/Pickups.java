package run.samp.client.world;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;

import net.minecraft.world.phys.Vec3;

import run.samp.gta.map.GtaMap;
import run.samp.net.raknet.Bits;

/** Spinning items of the server. While the player stands in one, it is reported every quarter of a second, as by the original client. */
public final class Pickups {
	private static final double REACH = 1.34;
	private static final double REACH_UP = 2;
	private static final float DEGREES_PER_SECOND = 90;
	private static final long REPEAT = 250_000_000;
	private static final long RESPAWN = 30_000_000_000L;

	private static final class Item {
		final SampObject.Custom placement;
		final int kind;
		final float[] position;
		long reported = Long.MIN_VALUE / 2;
		long hiddenUntil;

		Item(GtaMap.Model model, int kind, float[] position) {
			placement = new SampObject.Custom(model, model.distance());
			this.kind = kind;
			this.position = position;
		}
	}

	private final GtaMap map;
	private final Map<Integer, Item> items = new HashMap<>();

	public Pickups(GtaMap map) {
		this.map = map;
	}

	/** False when the message belongs to someone else. */
	public boolean handle(int id, Bits in) {
		if (id == 95) {
			int index = in.u32();
			GtaMap.Model model = map.models.get(in.u32());
			int kind = in.u32();
			float[] position = in.vector();
			if (model != null) {
				items.put(index, new Item(model, kind, position));
			}
			return true;
		}
		if (id == 63) {
			items.remove(in.u32());
			return true;
		}
		return false;
	}

	/** Reports the pickups the player stands in. */
	public void touch(Vec3 feet, java.util.function.IntConsumer report) {
		long now = System.nanoTime();
		items.forEach((index, item) -> {
			double dx = item.position[0] - feet.x;
			double dz = -item.position[1] - feet.z;
			double up = item.position[2] - feet.y - SampPlayer.CENTRE;
			boolean near = dx * dx + dz * dz < REACH * REACH && Math.abs(up) < REACH_UP;
			if (near && now - item.reported > REPEAT && item.hiddenUntil <= now) {
				item.reported = now;
				report.accept(index);
				item.hiddenUntil = switch (item.kind) {
					case 2, 15 -> now + RESPAWN;
					case 3, 8, 19, 22 -> Long.MAX_VALUE;
					default -> 0;
				};
			}
		});
	}

	public void collect(Collection<SampObject.Custom> visible) {
		long now = System.nanoTime();
		float angle = (float) (now / 1e9 * DEGREES_PER_SECOND % 360);
		for (Item item : items.values()) {
			if (item.hiddenUntil <= now) {
				item.placement.transform.angles(0, 0, angle).position(item.position[0], item.position[1], item.position[2]);
				visible.add(item.placement);
			}
		}
	}

	public void clear() {
		items.clear();
	}
}
