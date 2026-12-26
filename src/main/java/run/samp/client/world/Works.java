package run.samp.client.world;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import org.jspecify.annotations.Nullable;

import run.samp.gta.map.GtaMap;
import run.samp.gta.map.GtaMap.Placement;
import run.samp.gta.map.Machine;
import run.samp.gta.map.Transform;

/** What the engine of the game moves by itself: parts of windmills, oil pumps and signs, and the steps of escalators. */
public final class Works {
	private static final double TICK = 1 / 20.0;
	/** Parts follow their model as far as it is drawn. */
	private static final float ALWAYS = 1e6f;

	/** CEscalator, 0x717970 and 0x717F7B: metres between steps, steps in a second, steps in one flat piece. */
	private static final float STEP = 0.4f;
	private static final double RATE = 2;
	private static final int FLAT = 8;
	private static final int PLAIN = 1656;
	private static final int LONG = 1698;
	/** The top of a step above its middle. */
	private static final float TOP = 0.13f;
	/** Metres to the middle of an escalator: the steps are there, 0x717DA6 as SA-MP changes it, and hold a body. */
	private static final double SEEN = 50;
	private static final double FELT = 15;

	/** The way of the steps in the axes of the model: flat, up the slope, flat; forward or back. */
	private record Way(float[][] points, boolean forward) {
	}

	/** Extras of kind 10 in the models. */
	private static final Map<Integer, List<Way>> ESCALATORS = Map.of(
			3586, List.of(way(true, -0.96f, 6.63f, -3.24f, -0.95f, 4.53f, -3.24f, -0.98f, -4.37f, 3.38f, -0.99f, -6.45f, 3.38f),
					way(false, 0.98f, 6.63f, -3.24f, 0.99f, 4.53f, -3.24f, 0.95f, -4.37f, 3.38f, 0.95f, -6.45f, 3.38f)),
			3743, List.of(way(true, -0.01f, 6.55f, -3.63f, -0.01f, 4.49f, -3.63f, -0.02f, -4.45f, 2.95f, -0.03f, -6.37f, 2.95f)),
			8979, List.of(way(false, 27.58f, -0.64f, -2.19f, -9.69f, -0.64f, -2.12f, -18.73f, -0.64f, 2.33f, -27.56f, -0.64f, 2.32f)),
			8980, List.of(way(true, 27.58f, 0.69f, -2.19f, -9.69f, 0.69f, -2.12f, -18.73f, 0.69f, 2.33f, -27.56f, 0.69f, 2.32f)));

	private static Way way(boolean forward, float... p) {
		return new Way(new float[][] {{p[0], p[1], p[2]}, {p[3], p[4], p[5]}, {p[6], p[7], p[8]}, {p[9], p[10], p[11]}}, forward);
	}

	/** The parts of one machine near the player. */
	private record Running(Machine machine, List<SampObject.Custom> parts) {
	}

	/** One escalator near the player. */
	private final class Stairs {
		final Vec3[] points = new Vec3[4];
		final boolean forward;
		final List<SampObject.Custom> steps = new ArrayList<>();
		final int[] counts = new int[3];
		boolean solid;

		Stairs(Placement placement, Way way) {
			forward = way.forward;
			Transform t = placement.transform;
			for (int i = 0; i < 4; i++) {
				float[] p = way.points[i];
				// Game axes; the steps lie with their tops on the line.
				points[i] = new Vec3(t.worldX(p[0], p[1], p[2]), t.worldY(p[0], p[1], p[2]), t.worldZ(p[0], p[1], p[2]) - TOP);
			}
			for (int piece = 0; piece < 3; piece++) {
				double length = points[piece].distanceTo(points[piece + 1]);
				counts[piece] = 1 + (int) (length / (piece == 1 ? STEP : STEP * FLAT));
				for (int i = 0; i < counts[piece]; i++) {
					steps.add(new SampObject.Custom(map.models.get(piece == 1 ? PLAIN : LONG), ALWAYS));
				}
			}
			place(0);
		}

		void place(double phase) {
			double part = forward ? phase : 1 - phase;
			Vec3 flat = points[0].subtract(points[1]).multiply(1, 1, 0).normalize();
			int next = 0;
			for (int piece = 0; piece < 3; piece++) {
				Vec3 along = points[piece + 1].subtract(points[piece]).normalize();
				for (int i = 0; i < counts[piece]; i++) {
					Vec3 at = piece == 1 ? points[2].subtract(along.scale((i + 1 - part) * STEP))
							: points[piece].add(along.scale((FLAT / 2.0 + i * FLAT + part) * STEP));
					Transform t = steps.get(next++).transform.position((float) at.x, (float) at.y, (float) at.z);
					t.m[0] = (float) flat.y;
					t.m[1] = (float) -flat.x;
					t.m[3] = (float) flat.x;
					t.m[4] = (float) flat.y;
				}
			}
		}

		/** Metres in a tick, in Minecraft axes, without the climb: the steps lift the body themselves. */
		Vec3 speed() {
			Vec3 way = points[1].subtract(points[0]).multiply(1, 1, 0).normalize().scale(STEP * RATE * TICK * (forward ? 1 : -1));
			return new Vec3(way.x, 0, -way.y);
		}

		void solid(boolean on) {
			if (on != solid) {
				solid = on;
				steps.forEach(on ? physics::add : physics::remove);
			}
		}
	}

	private final GtaMap map;
	private final Physics physics;
	private final Objects objects;
	private final List<Placement> built = new ArrayList<>();
	private final Map<Placement, Running> machines = new HashMap<>();
	private final Map<Placement, List<Stairs>> escalators = new HashMap<>();
	private long ticks;

	public Works(GtaMap map, Physics physics, Objects objects) {
		this.map = map;
		this.physics = physics;
		this.objects = objects;
		for (Placement placement : map.placements) {
			if (works(placement)) {
				built.add(placement);
			}
		}
	}

	private boolean works(Placement placement) {
		return map.moving(placement.model) || ESCALATORS.containsKey(placement.model.id());
	}

	/** Parts of the machine that stands there, or nothing when it is far. */
	public List<? extends Placement> parts(Placement placement) {
		Running running = machines.get(placement);
		return running == null ? List.of() : running.parts;
	}

	public void tick(Player player, int area) {
		ticks++;
		Set<Placement> all = new HashSet<>();
		for (Placement placement : built) {
			if (!placement.removed && placement.inside(area)) {
				near(placement, player, all);
			}
		}
		for (SampObject object : objects.all().values()) {
			if (works(object.placement)) {
				near(object.placement, player, all);
			}
		}
		machines.keySet().retainAll(all);
		escalators.entrySet().removeIf(entry -> {
			boolean gone = !all.contains(entry.getKey());
			if (gone) {
				entry.getValue().forEach(stairs -> stairs.solid(false));
			}
			return gone;
		});
	}

	private void near(Placement placement, Player player, Set<Placement> all) {
		Transform t = placement.transform;
		double far = player.position().distanceTo(new Vec3(t.x, t.z, -t.y));
		List<Way> ways = ESCALATORS.get(placement.model.id());
		if (ways == null) {
			if (far < 2 * placement.model.distance() + SEEN) {
				all.add(placement);
				machines.computeIfAbsent(placement, p -> running(p));
			}
			return;
		}
		double size = map.collision(placement.model) == null ? FELT : map.collision(placement.model).radius;
		if (far > size + SEEN) {
			return;
		}
		all.add(placement);
		for (Stairs stairs : escalators.computeIfAbsent(placement, p -> ways.stream().map(way -> new Stairs(p, way)).toList())) {
			stairs.solid(far < size + FELT);
			stairs.place(phase(0));
			if (stairs.solid) {
				stairs.steps.forEach(physics::turned);
			}
		}
	}

	private @Nullable Running running(Placement placement) {
		Machine machine = map.machine(placement.model);
		return machine == null ? null : new Running(machine, machine.parts.stream().map(part -> new SampObject.Custom(part.model(), ALWAYS)).toList());
	}

	private double phase(float partial) {
		return (ticks + partial) * TICK * RATE % 1;
	}

	/** How the escalator under the feet moves them. */
	public Vec3 ride(Player player) {
		if (escalators.isEmpty() || !player.onGround()) {
			return Vec3.ZERO;
		}
		Placement under = null;
		for (List<Stairs> all : escalators.values()) {
			for (Stairs stairs : all) {
				if (stairs.solid) {
					under = under == null ? physics.carrier(player.position()) : under;
					if (under != null && stairs.steps.contains(under)) {
						return stairs.speed();
					}
				}
			}
		}
		return Vec3.ZERO;
	}

	/** Adds everything to the frame. */
	public void collect(Collection<SampObject.Custom> visible, float partial) {
		double seconds = (ticks + partial) * TICK;
		machines.forEach((placement, running) -> {
			// The renderer has said in the last frame whether the model is seen; objects of the server are always asked for.
			if (running != null && (placement.shown || placement instanceof SampObject.Custom)) {
				for (int i = 0; i < running.parts.size(); i++) {
					SampObject.Custom part = running.parts.get(i);
					running.machine.place(running.machine.parts.get(i), placement.transform, seconds, part.transform);
					visible.add(part);
				}
			}
		});
		for (List<Stairs> all : escalators.values()) {
			for (Stairs stairs : all) {
				stairs.place(phase(partial));
				visible.addAll(stairs.steps);
			}
		}
	}

	public void clear() {
		machines.clear();
		escalators.values().forEach(all -> all.forEach(stairs -> stairs.solid(false)));
		escalators.clear();
	}
}
