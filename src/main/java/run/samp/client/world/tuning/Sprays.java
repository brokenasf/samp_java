package run.samp.client.world.tuning;

import java.util.ArrayList;
import java.util.List;

import org.jspecify.annotations.Nullable;

import run.samp.client.ui.Words;
import run.samp.client.world.Traffic;
import run.samp.gta.map.GtaMap;

/**
 * Pay 'n' Spray: the garages of type 5 in the "grge" lines. The client of the original runs them by itself and tells the server nothing but
 * the new health. The gate is open, shuts behind a car that stands inside, and opens again when the car is whole.
 */
public final class Sprays {
	/** CGarage::Update, 0x44AC50. */
	private static final int PRICE = 100;
	/** Damage below this health costs money. */
	private static final float HURT = 970;
	private static final int WORK = 40;

	/** Least x, y, z and most x, y, z of a garage, and the model and the place of its gate. */
	private record Garage(float[] low, float[] high, int door, float x, float y) {
		boolean holds(Traffic.Vehicle car) {
			float[] l = car.type.low;
			float[] h = car.type.high;
			for (int corner = 0; corner < 4; corner++) {
				var at = car.point(new float[] {corner % 2 == 0 ? l[0] : h[0], corner < 2 ? l[1] : h[1], 0});
				if (at.x < low[0] || at.x > high[0] || -at.z < low[1] || -at.z > high[1] || at.y < low[2] || at.y > high[2]) {
					return false;
				}
			}
			return true;
		}
	}

	private static Garage garage(float x0, float y0, float z0, float x1, float y1, float z1, int door, float x, float y) {
		return new Garage(new float[] {x0, y0, z0}, new float[] {x1, y1, z1}, door, x, y);
	}

	private static final List<Garage> ALL = List.of(
			garage(-103.636f, 1112.42f, 18.7f, -96.361f, 1125.79f, 24.55f, 3294, -100, 1111.4f),
			garage(-1424.11f, 2576.61f, 54.8f, -1416.85f, 2590.84f, 60.87f, 3294, -1420.5f, 2591.2f),
			garage(715.806f, -462.403f, 14.96f, 724.293f, -447.29f, 21.44f, 13028, 720, -462.5f),
			garage(-1908.93f, 277.989f, 40.04f, -1900.11f, 292.353f, 45.54f, 11319, -1904.5f, 277.9f),
			garage(-2430.13f, 1013.71f, 49.34f, -2421.2f, 1027.76f, 55.34f, 9625, -2425.7f, 1028),
			garage(1968.23f, 2157.88f, 9.6f, 1983.32f, 2167.03f, 16.24f, 7891, 1968.7f, 2162.5f),
			garage(2056.6f, -1835.9f, 12.54f, 2071.3f, -1826.97f, 18.54f, 5422, 2071.5f, -1831.4f),
			garage(1021.81f, -1029.53f, 30.9f, 1027.93f, -1018.71f, 36.9f, 5856, 1025, -1029.4f),
			garage(481.972f, -1747.55f, 9.45f, 492.717f, -1735.77f, 17.57f, 6400, 488.3f, -1734.7f));

	private record Gate(Garage garage, GtaMap.Placement door) {
	}

	private final Tuning.Host host;
	private final Traffic traffic;
	private final List<Gate> gates = new ArrayList<>();
	private boolean opened;
	private @Nullable Gate shut;
	private Traffic.@Nullable Vehicle car;
	private int timer;
	/** Served or refused: nothing happens until the car has left. */
	private boolean done;

	public Sprays(GtaMap map, Traffic traffic, Tuning.Host host) {
		this.traffic = traffic;
		this.host = host;
		for (Garage garage : ALL) {
			map.placements.stream().filter(p -> p.model.id() == garage.door && Math.hypot(p.transform.x - garage.x, p.transform.y - garage.y) < 2)
					.findFirst().ifPresent(door -> gates.add(new Gate(garage, door)));
		}
	}

	public void tick() {
		if (!opened) {
			opened = true;
			gates.forEach(gate -> gate.door.removed = true);
		}
		Traffic.Vehicle driven = host.playing() && traffic.seat() == 0 ? traffic.ridden() : null;
		if (shut != null) {
			if (driven != car) {
				open();
			} else if (++timer >= WORK) {
				if (car.health() < HURT) {
					host.spend(Math.min(PRICE, Math.max(0, host.money())));
				}
				car.repair();
				open();
			}
			return;
		}
		Gate here = null;
		if (driven != null) {
			for (Gate gate : gates) {
				here = gate.garage.holds(driven) ? gate : here;
			}
		}
		if (here == null) {
			done = false;
		} else if (!done && driven.speed() == 0) {
			done = true;
			if (host.money() < PRICE) {
				host.say(Words.of("spray.money"));
				return;
			}
			shut = here;
			car = driven;
			timer = 0;
			here.door.removed = false;
			host.freeze(true);
		}
	}

	private void open() {
		shut.door.removed = true;
		shut = null;
		car = null;
		host.freeze(false);
	}

	/** The map has become whole again, the gates too. */
	public void reset() {
		opened = false;
		shut = null;
		car = null;
		done = false;
	}
}
