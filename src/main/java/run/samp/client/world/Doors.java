package run.samp.client.world;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import org.jspecify.annotations.Nullable;

import run.samp.gta.map.Collision;
import run.samp.gta.map.GtaMap;
import run.samp.gta.map.GtaMap.Placement;
import run.samp.gta.map.Transform;

/**
 * Swing doors: objects of the map and of the server whose line in object.dat has the collision case 6. A body pushes the leaf around its own
 * point, a spring brings it back. Case 7 is a locked door, which stands still in the original as well.
 */
public final class Doors {
	private static final String SWING = "6";
	/** Column of the collision case in object.dat, and its number of columns without the breaking. */
	private static final int CASE = 9;
	private static final int COLUMNS = 17;

	/** CObject::ProcessControl, 0x5A2742: the spring pulls by the angle, at most this one, while the leaf is slower than the limit. Per step of 1/50 s. */
	private static final double SPRING = 0.002;
	private static final double SPRING_ANGLE = 0.3;
	private static final double SPRING_SPEED = 0.02;
	/** Below this angle and speed the leaf is shut. */
	private static final double REST = 0.01;
	/** CPhysical::ApplySpeed, 0x548186: the leaf opens so far and bounces. */
	private static final double WIDEST = 1.885;
	private static final double BOUNCE = -0.2;
	/** Air resistance of the doors in object.dat. */
	private static final double DRAG = 0.98;
	private static final double STEPS = 50 / 20.0;

	/** Metres from the hinge within which a body matters. */
	private static final double NEAR = 8;
	private static final double BODY = 0.32;
	/** The collision of a leaf: half a thin board, and the spheres of 0.4 m at the handle, by their shares of the length. */
	private static final double BOARD = 0.08;
	private static final double HANDLE = 0.34;
	private static final double HANDLE_FROM = 0.52;
	private static final double HANDLE_TO = 0.94;
	/** The part of a leaf at the hinge that nobody can push. */
	private static final double HINGE = 0.1;
	/** Radians that a body turns the leaf by in one tick, and the search step. */
	private static final double HARDEST = 0.8;
	private static final double SEARCH = 0.04;

	private final GtaMap map;
	private final Physics physics;
	private final Objects objects;
	private final People people;
	private final Traffic traffic;
	private final Set<String> names = new HashSet<>();
	private final List<Placement> built = new ArrayList<>();
	private final Map<Placement, Leaf> moving = new HashMap<>();
	private final Caught caught;
	private int area;

	/** Something that pushes, seen from above in Minecraft axes: a round body, or a vehicle with the half sizes across and along. */
	private record Pusher(double x, double z, double low, double high, double across, double along, double sin, double cos) {
		static Pusher body(Vec3 feet, double height) {
			return new Pusher(feet.x, feet.z, feet.y, feet.y + height, 0, 0, 0, 1);
		}

		/** Whether a piece of a leaf of this half thickness runs into it. */
		boolean meets(double hx, double hz, double tx, double tz, double thick) {
			double ax = hx - x;
			double az = hz - z;
			double bx = tx - x;
			double bz = tz - z;
			if (across == 0) {
				double dx = bx - ax;
				double dz = bz - az;
				double part = Math.clamp(-(ax * dx + az * dz) / (dx * dx + dz * dz), 0, 1);
				return Math.hypot(ax + dx * part, az + dz * part) < BODY + thick;
			}
			// The leaf in the axes of the vehicle, cut by its sides.
			double[] from = {ax * cos + az * sin, az * cos - ax * sin};
			double[] to = {bx * cos + bz * sin, bz * cos - bx * sin};
			double[] half = {across + thick, along + thick};
			double enter = 0;
			double leave = 1;
			for (int i = 0; i < 2; i++) {
				double way = to[i] - from[i];
				if (Math.abs(way) < 1e-9) {
					if (Math.abs(from[i]) > half[i]) {
						return false;
					}
					continue;
				}
				double one = (-half[i] - from[i]) / way;
				double two = (half[i] - from[i]) / way;
				enter = Math.max(enter, Math.min(one, two));
				leave = Math.min(leave, Math.max(one, two));
			}
			return enter < leave;
		}
	}

	/** A door that is not at rest. Angles are around the vertical of the game, zero is shut. */
	private static final class Leaf {
		final Placement placement;
		final Transform shut = new Transform();
		/** What was written last: another place means that the server has moved the object. */
		final float[] written = new float[12];
		final double length;
		final double low;
		final double high;
		/** Heading of the shut leaf in Minecraft axes, from the hinge to the tip. */
		final double course;
		double angle;
		/** Angles at the ends of the last two ticks, for the frames. */
		double before;
		double last;
		double speed;

		Leaf(Placement placement, Collision collision) {
			this.placement = placement;
			Transform t = placement.transform;
			System.arraycopy(t.m, 0, shut.m, 0, 9);
			shut.position(t.x, t.y, t.z);
			float far = 0;
			float bottom = Float.MAX_VALUE;
			float top = -Float.MAX_VALUE;
			for (int i = 0; i < collision.triangles.length; i += 3) {
				float x = collision.triangles[i];
				far = Math.abs(x) > Math.abs(far) ? x : far;
				bottom = Math.min(bottom, collision.triangles[i + 2]);
				top = Math.max(top, collision.triangles[i + 2]);
			}
			length = Math.abs(far);
			low = t.z + bottom;
			high = t.z + top;
			course = Math.atan2(-t.m[1] * Math.signum(far), t.m[0] * Math.signum(far));
			write(0);
		}

		boolean moved() {
			Transform t = placement.transform;
			for (int i = 0; i < 9; i++) {
				if (t.m[i] != written[i]) {
					return true;
				}
			}
			return t.x != written[9] || t.y != written[10] || t.z != written[11];
		}

		void write(double turned) {
			Transform t = placement.transform;
			if (turned == 0) {
				System.arraycopy(shut.m, 0, t.m, 0, 9);
			} else {
				float sin = (float) Math.sin(turned);
				float cos = (float) Math.cos(turned);
				for (int i = 0; i < 9; i += 3) {
					t.m[i] = cos * shut.m[i] - sin * shut.m[i + 1];
					t.m[i + 1] = sin * shut.m[i] + cos * shut.m[i + 1];
					t.m[i + 2] = shut.m[i + 2];
				}
			}
			System.arraycopy(t.m, 0, written, 0, 9);
			written[9] = t.x;
			written[10] = t.y;
			written[11] = t.z;
		}

		boolean level(Pusher pusher) {
			return pusher.high > low && pusher.low + 0.3 < high;
		}

		boolean meets(Pusher pusher, double at) {
			// A turn to the left of the game lowers the angle of Minecraft, whose z looks south.
			double way = course - at;
			return meets(pusher, way, HINGE, 1, BOARD) || meets(pusher, way, HANDLE_FROM, HANDLE_TO, HANDLE);
		}

		private boolean meets(Pusher pusher, double way, double from, double to, double thick) {
			double x = Math.cos(way) * length;
			double z = Math.sin(way) * length;
			return pusher.meets(shut.x + x * from, -shut.y + z * from, shut.x + x * to, -shut.y + z * to, thick);
		}

		/** 1 when a body at the point pushes the leaf to the left of the game, otherwise -1. */
		int side(double x, double z) {
			double way = course - angle;
			return Math.cos(way) * (z + shut.y) - Math.sin(way) * (x - shut.x) > 0 ? 1 : -1;
		}
	}

	public Doors(GtaMap map, Physics physics, Objects objects, People people, Traffic traffic) throws IOException {
		this.map = map;
		this.physics = physics;
		this.objects = objects;
		this.people = people;
		this.traffic = traffic;
		caught = new Caught(physics, objects);
		for (String line : GtaMap.lines(map.root.resolve("data/object.dat"))) {
			String[] f = line.split("[\\s,]+");
			if (!line.startsWith(";") && f.length >= COLUMNS && f[CASE].equals(SWING)) {
				names.add(f[0]);
			}
		}
		for (Placement placement : map.placements) {
			if (swings(placement)) {
				built.add(placement);
			}
		}
	}

	/** Tilted doors of a server are left alone. */
	private boolean swings(Placement placement) {
		return names.contains(placement.model.name()) && placement.transform.m[8] > 0.99f && map.collision(placement.model) != null;
	}

	public void area(int current) {
		area = current;
	}

	/** Angle in radians by which the door is open. */
	public double angle(Placement placement) {
		Leaf leaf = moving.get(placement);
		return leaf == null ? 0 : leaf.angle;
	}

	private static boolean near(Placement placement, double x, double z) {
		return Math.abs(placement.transform.x - x) < NEAR && Math.abs(-placement.transform.y - z) < NEAR;
	}

	private List<Placement> around(double x, double z) {
		List<Placement> found = new ArrayList<>();
		for (Placement placement : built) {
			if (near(placement, x, z) && !placement.removed && placement.inside(area)) {
				found.add(placement);
			}
		}
		for (SampObject object : objects.all().values()) {
			if (near(object.placement, x, z) && object.bond == null && !object.moving() && swings(object.placement)) {
				found.add(object.placement);
			}
		}
		return found;
	}

	/** The own player is about to move: the leaves on the way give way first, so that they do not hold the body. */
	public void push(Vec3 feet, double height, Vec3 wanted) {
		Pusher body = Pusher.body(feet.add(wanted), height);
		for (Placement placement : around(feet.x, feet.z)) {
			push(placement, body, feet.x, feet.z);
		}
	}

	private void push(Placement placement, Pusher pusher, double fromX, double fromZ) {
		Leaf leaf = moving.get(placement);
		if (leaf == null) {
			leaf = new Leaf(placement, map.collision(placement.model));
		}
		if (!leaf.level(pusher) || !leaf.meets(pusher, leaf.angle)) {
			return;
		}
		int side = leaf.side(fromX, fromZ);
		double turned = 0;
		while (turned < HARDEST && leaf.meets(pusher, leaf.angle + side * turned)) {
			turned += SEARCH;
		}
		double to = Math.clamp(leaf.angle + side * turned, -WIDEST, WIDEST);
		if (pusher.across > 0 && Math.abs(to) == WIDEST) {
			// A car is wider than any doorway: it goes over the hinge instead of being caught by it.
			physics.press(placement, true);
		}
		if (to == leaf.angle) {
			return;
		}
		// The leaf leaves at the speed of the body that is behind it.
		leaf.speed = (to - leaf.angle) / STEPS;
		leaf.angle = to;
		moving.put(placement, leaf);
		place(leaf);
	}

	private void place(Leaf leaf) {
		leaf.write(leaf.angle);
		physics.turned(leaf.placement);
	}

	public void tick(@Nullable Player own) {
		caught.tick(traffic.seat() == 0 ? traffic.ridden() : null);
		// A leaf that the server has moved is shut where it is now.
		moving.values().removeIf(leaf -> {
			boolean moved = leaf.moved();
			if (moved) {
				physics.press(leaf.placement, false);
			}
			return moved;
		});
		List<Pusher> pushers = new ArrayList<>();
		for (People.Person person : people.players()) {
			if (person.body != null && person.vehicle < 0) {
				Pusher body = Pusher.body(person.body.position(), person.body.getBbHeight());
				pushers.add(body);
				for (Placement placement : around(body.x, body.z)) {
					push(placement, body, person.body.xo, person.body.zo);
				}
			}
		}
		for (Traffic.Vehicle vehicle : traffic.all()) {
			Vec3 speed = vehicle.velocity();
			float[] at = vehicle.position();
			List<Placement> doors = around(at[0], -at[1]);
			if (doors.isEmpty()) {
				continue;
			}
			float[] low = vehicle.type.low;
			float[] high = vehicle.type.high;
			Vec3 middle = vehicle.point(new float[] {(low[0] + high[0]) / 2, (low[1] + high[1]) / 2, 0});
			Vec3 right = vehicle.point(new float[] {1, 0, 0}).subtract(vehicle.point(new float[3]));
			double flat = Math.max(1e-3, right.horizontalDistance());
			Pusher body = new Pusher(middle.x + speed.x, middle.z + speed.z, at[2] + low[2], at[2] + high[2], (high[0] - low[0]) / 2, (high[1] - low[1]) / 2,
					right.z / flat, right.x / flat);
			pushers.add(body);
			for (Placement placement : doors) {
				push(placement, body, middle.x, middle.z);
			}
		}
		if (own != null && traffic.ridden() == null) {
			pushers.add(Pusher.body(own.position(), own.getBbHeight()));
		}
		for (Iterator<Leaf> all = moving.values().iterator(); all.hasNext();) {
			Leaf leaf = all.next();
			swing(leaf, pushers);
			if (Math.abs(leaf.angle) < REST && Math.abs(leaf.speed) < REST) {
				leaf.angle = 0;
				all.remove();
			}
			place(leaf);
			leaf.before = leaf.last;
			leaf.last = leaf.angle;
		}
	}

	private void swing(Leaf leaf, List<Pusher> pushers) {
		double spring = Math.clamp(-leaf.angle, -SPRING_ANGLE, SPRING_ANGLE);
		double angle = leaf.angle;
		for (double rest = STEPS; rest > 0; rest -= 1) {
			double step = Math.min(1, rest);
			if (leaf.speed * Math.signum(spring) < SPRING_SPEED) {
				leaf.speed += spring * SPRING * step;
			}
			leaf.speed *= Math.pow(DRAG, step);
			angle += leaf.speed * step;
			if (Math.abs(angle) > WIDEST) {
				angle = Math.copySign(WIDEST, angle);
				leaf.speed *= BOUNCE;
			}
			spring = Math.clamp(-angle, -SPRING_ANGLE, SPRING_ANGLE);
		}
		for (Pusher pusher : pushers) {
			// A leaf that comes back rests against the body.
			if (leaf.level(pusher) && leaf.meets(pusher, angle)) {
				leaf.speed = 0;
				return;
			}
		}
		physics.press(leaf.placement, false);
		leaf.angle = angle;
	}

	/** Turns the leaves for the frame; the collision stays at the last tick. */
	public void frame(float partial) {
		for (Leaf leaf : moving.values()) {
			if (!leaf.moved()) {
				leaf.write(leaf.before + (leaf.angle - leaf.before) * partial);
			}
		}
	}

	public void clear() {
		caught.clear();
		for (Leaf leaf : moving.values()) {
			if (!leaf.moved()) {
				leaf.write(0);
			}
			physics.changed(leaf.placement);
			physics.press(leaf.placement, false);
		}
		moving.clear();
	}
}
