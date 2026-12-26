package run.samp.client.world;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.phys.Vec3;

import run.samp.client.sound.Sliders;
import run.samp.gta.map.GtaMap;
import run.samp.net.raknet.Bits;

/** Items of the server, which turn and rock over the ground like those of Minecraft. While the player stands in one, it is reported every quarter of a second, as by the original client. */
public final class Pickups {
	private static final double REACH = 1.34;
	private static final double REACH_UP = 2;
	/** A dropped item of Minecraft turns by a radian and passes two radians of its wave in a second, and rises by so many metres. */
	private static final double WAVE = 2;
	private static final double HEIGHT = 0.1;
	/** A removal so soon after a report means that the player has taken the thing. */
	private static final long TAKEN = 1_000_000_000;
	/** The way to the taker, and how far it may be. */
	private static final long FLIGHT = 150_000_000;
	private static final double NEAR = 8;
	private static final long REPEAT = 250_000_000;
	private static final long RESPAWN = 30_000_000_000L;

	private static final class Item {
		final SampObject.Custom placement;
		final int kind;
		final float[] position;
		long reported = Long.MIN_VALUE / 2;
		long hiddenUntil;
		/** Things beside each other do not move in step. */
		final double phase = Math.random() * 2 * Math.PI;

		Item(GtaMap.Model model, int kind, float[] position) {
			placement = new SampObject.Custom(model, model.distance());
			this.kind = kind;
			this.position = position;
		}
	}

	/** A thing on the way to the one who has taken it. */
	private record Flight(SampObject.Custom thing, Vec3 from, long started) {
	}

	private final GtaMap map;
	private final List<Flight> flights = new ArrayList<>();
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
			Item item = items.remove(in.u32());
			long now = System.nanoTime();
			if (item != null && item.hiddenUntil <= now && now - item.reported < TAKEN) {
				take(item, now);
			}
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
				if (item.hiddenUntil > now) {
					take(item, now);
				}
			}
		});
	}

	/** The thing flies to the player with the sound of Minecraft. */
	private void take(Item item, long now) {
		var at = item.placement.transform;
		Vec3 from = new Vec3(at.x, at.z, -at.y);
		Minecraft client = Minecraft.getInstance();
		if (client.player.position().distanceTo(from) > NEAR) {
			return;
		}
		flights.add(new Flight(item.placement, from, now));
		var random = client.level.getRandom();
		client.level.playLocalSound(from.x, from.y, from.z, SoundEvents.ITEM_PICKUP, Sliders.EFFECTS, 0.2f,
				(random.nextFloat() - random.nextFloat()) * 1.4f + 2, false);
	}

	/** Test hook. */
	public int flying() {
		return flights.size();
	}

	public void collect(Collection<SampObject.Custom> visible, float partial) {
		long now = System.nanoTime();
		LocalPlayer player = Minecraft.getInstance().player;
		Vec3 body = player.getPosition(partial).add(0, player.getEyeHeight() / 2, 0);
		flights.removeIf(flight -> now - flight.started > FLIGHT);
		for (Flight flight : flights) {
			double part = (now - flight.started) / (double) FLIGHT;
			Vec3 at = flight.from.lerp(body, part * part);
			flight.thing.transform.position((float) at.x, (float) -at.z, (float) at.y);
			visible.add(flight.thing);
		}
		for (Item item : items.values()) {
			if (item.hiddenUntil <= now) {
				double turn = now / 1e9 + item.phase;
				// Never below the place that the server has given, or large things would sink into the ground.
				double up = (Math.sin(turn * WAVE) + 1) * HEIGHT;
				item.placement.transform.angles(0, 0, (float) (Math.toDegrees(turn) % 360))
						.position(item.position[0], item.position[1], (float) (item.position[2] + up));
				visible.add(item.placement);
			}
		}
	}

	public void clear() {
		items.clear();
		flights.clear();
	}
}
