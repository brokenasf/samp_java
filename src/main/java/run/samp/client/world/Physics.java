package run.samp.client.world;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.ObjIntConsumer;
import java.util.function.Predicate;

import net.minecraft.world.phys.Vec3;

import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;

import run.samp.gta.map.Collision;
import run.samp.gta.map.GtaMap.Placement;
import run.samp.gta.map.GtaMap;
import run.samp.gta.map.Transform;
import run.samp.gta.vehicle.Around;

/** Walking on the collision triangles of the game. Works in Minecraft axes: x, height, -y. */
public final class Physics {
	private static final int CELL = 64;
	private static final double RADIUS = 0.3;
	private static final double STEP = 0.6;
	private static final double SNAP = 0.45;
	/** Normals steeper than this are walls. */
	private static final double FLOOR = 0.55;
	private static final double[][] FEET = {{0, 0}, {0.2, 0}, {-0.2, 0}, {0, 0.2}, {0, -0.2}};

	private final GtaMap map;
	private final Map<Long, List<Placement>> cells = new HashMap<>();
	private final Map<Placement, float[]> triangles = new HashMap<>();
	private final Set<Placement> objects = new HashSet<>();
	/** Objects that do not stop the camera. */
	private final Set<Placement> ghosts = new HashSet<>();
	/** Doors that a vehicle has pressed as wide as they go and gates that have shut on it: they stop nothing until it is gone. */
	private final Set<Placement> pressed = new HashSet<>();
	private int area;
	/** How wet the roads are, from 0 to 1. */
	public float wet;

	/** Triangles around the current move, nine numbers each. */
	private double[] near = new double[9 * 256];
	private byte[] grounds = new byte[256];
	private int count;
	private int struck = -1;
	/** The same of the last wall across a line. */
	private int barrier;

	public Physics(GtaMap map) {
		this.map = map;
		for (Placement placement : map.placements) {
			Collision collision = map.collision(placement.model);
			if (collision == null || placement.lod == null && !placement.detailed.isEmpty()) {
				continue;
			}
			float r = collision.radius;
			for (int x = cell(placement.transform.x - r); x <= cell(placement.transform.x + r); x++) {
				for (int z = cell(-placement.transform.y - r); z <= cell(-placement.transform.y + r); z++) {
					cells.computeIfAbsent(key(x, z), k -> new ArrayList<>()).add(placement);
				}
			}
		}
	}

	private static int cell(double value) {
		return (int) Math.floor(value / CELL);
	}

	private static long key(int x, int z) {
		return (long) x << 32 | z & 0xFFFFFFFFL;
	}

	public void area(int current) {
		area = current;
	}

	public void add(Placement object) {
		objects.add(object);
	}

	public void ghost(Placement object) {
		ghosts.add(object);
	}

	public void remove(Placement object) {
		objects.remove(object);
		ghosts.remove(object);
		pressed.remove(object);
		triangles.remove(object);
	}

	void press(Placement door, boolean on) {
		if (on) {
			pressed.add(door);
		} else {
			pressed.remove(door);
		}
	}

	/** The object was moved or turned. */
	void changed(Placement object) {
		triangles.remove(object);
	}

	/** The same, but the collision stays in this place while frames move the object on. */
	void turned(Placement object) {
		triangles.remove(object);
		world(object);
	}

	private float[] world(Placement placement) {
		return triangles.computeIfAbsent(placement, p -> {
			float[] local = map.collision(p.model).triangles;
			float[] out = new float[local.length];
			Transform t = p.transform;
			for (int i = 0; i < local.length; i += 3) {
				out[i] = t.worldX(local[i], local[i + 1], local[i + 2]);
				out[i + 1] = t.worldZ(local[i], local[i + 1], local[i + 2]);
				out[i + 2] = -t.worldY(local[i], local[i + 1], local[i + 2]);
			}
			return out;
		});
	}

	private void gather(double x0, double y0, double z0, double x1, double y1, double z1) {
		gather(x0, y0, z0, x1, y1, z1, (placement, from) -> {
		});
	}

	/** each: hears of every placement and of the number of triangles before its own. */
	private void gather(double x0, double y0, double z0, double x1, double y1, double z1, ObjIntConsumer<Placement> each) {
		count = 0;
		if (triangles.size() > 4000) {
			triangles.clear();
		}
		Set<Placement> done = new HashSet<>();
		for (int x = cell(x0); x <= cell(x1); x++) {
			for (int z = cell(z0); z <= cell(z1); z++) {
				for (Placement placement : cells.getOrDefault(key(x, z), List.of())) {
					if (done.add(placement) && !placement.removed && placement.inside(area)) {
						int from = count;
						gather(placement, x0, y0, z0, x1, y1, z1);
						each.accept(placement, from);
					}
				}
			}
		}
		for (Placement object : objects) {
			int from = count;
			gather(object, x0, y0, z0, x1, y1, z1);
			each.accept(object, from);
		}
	}

	private void gather(Placement placement, double x0, double y0, double z0, double x1, double y1, double z1) {
		Collision collision = map.collision(placement.model);
		if (collision == null || pressed.contains(placement)) {
			return;
		}
		Transform t = placement.transform;
		float r = collision.radius;
		if (t.x + r < x0 || t.x - r > x1 || t.z + r < y0 || t.z - r > y1 || -t.y + r < z0 || -t.y - r > z1) {
			return;
		}
		float[] v = world(placement);
		for (int i = 0; i < v.length; i += 9) {
			if (Math.min(v[i], Math.min(v[i + 3], v[i + 6])) > x1 || Math.max(v[i], Math.max(v[i + 3], v[i + 6])) < x0
					|| Math.min(v[i + 1], Math.min(v[i + 4], v[i + 7])) > y1 || Math.max(v[i + 1], Math.max(v[i + 4], v[i + 7])) < y0
					|| Math.min(v[i + 2], Math.min(v[i + 5], v[i + 8])) > z1 || Math.max(v[i + 2], Math.max(v[i + 5], v[i + 8])) < z0) {
				continue;
			}
			if (near.length < (count + 1) * 9) {
				near = java.util.Arrays.copyOf(near, near.length * 2);
				grounds = java.util.Arrays.copyOf(grounds, grounds.length * 2);
			}
			grounds[count] = collision.surfaces[i / 9];
			for (int c = 0; c < 9; c++) {
				near[count * 9 + c] = v[i + c];
			}
			count++;
		}
	}

	/** Everything within a box of the game that does not move, for the body of a vehicle. keep: which of the objects take part. */
	public void fill(Around around, Vector3f low, Vector3f high, Predicate<Placement> keep) {
		gather(low.x, low.z, -high.y, high.x, high.z, -low.y, (placement, from) -> {
			if (from == count || !keep.test(placement)) {
				count = from;
				return;
			}
			around.add(null);
			for (int i = from; i < count; i++) {
				int o = i * 9;
				around.triangle(near[o], -near[o + 2], near[o + 1], near[o + 3], -near[o + 5], near[o + 4], near[o + 6], -near[o + 8], near[o + 7],
						grounds[i] & 255);
			}
			count = from;
		});
		around.rain = wet;
		around.water = water((low.x + high.x) / 2, -(low.y + high.y) / 2);
	}

	/** Whether an object goes through a box that is smaller than the given one on every side. */
	boolean crosses(Placement object, Transform box, float[] low, float[] high, float less) {
		if (map.collision(object.model) == null) {
			return false;
		}
		float[] v = world(object);
		float[] half = new float[3];
		float[] middle = new float[3];
		for (int i = 0; i < 3; i++) {
			half[i] = (high[i] - low[i]) / 2 - less;
			middle[i] = (high[i] + low[i]) / 2;
		}
		float[][] corners = new float[3][3];
		for (int i = 0; i < v.length; i += 9) {
			for (int c = 0; c < 3; c++) {
				float dx = v[i + c * 3] - box.x;
				float dy = -v[i + c * 3 + 2] - box.y;
				float dz = v[i + c * 3 + 1] - box.z;
				for (int axis = 0; axis < 3; axis++) {
					corners[c][axis] = box.m[axis * 3] * dx + box.m[axis * 3 + 1] * dy + box.m[axis * 3 + 2] * dz - middle[axis];
				}
			}
			if (meets(corners, half)) {
				return true;
			}
		}
		return false;
	}

	/** Separating axes of a triangle and a box around the origin: the sides of the box, the triangle itself, and the products of their edges. */
	private static boolean meets(float[][] t, float[] half) {
		Vector3f[] edges = new Vector3f[3];
		for (int i = 0; i < 3; i++) {
			edges[i] = new Vector3f(t[(i + 1) % 3]).sub(new Vector3f(t[i]));
		}
		if (apart(t, half, edges[0].cross(edges[1], new Vector3f()))) {
			return false;
		}
		for (int side = 0; side < 3; side++) {
			Vector3f axis = new Vector3f().setComponent(side, 1);
			if (apart(t, half, axis)) {
				return false;
			}
			for (Vector3f edge : edges) {
				if (apart(t, half, axis.cross(edge, new Vector3f()))) {
					return false;
				}
			}
		}
		return true;
	}

	private static boolean apart(float[][] t, float[] half, Vector3f axis) {
		float reach = half[0] * Math.abs(axis.x) + half[1] * Math.abs(axis.y) + half[2] * Math.abs(axis.z);
		float a = axis.x * t[0][0] + axis.y * t[0][1] + axis.z * t[0][2];
		float b = axis.x * t[1][0] + axis.y * t[1][1] + axis.z * t[1][2];
		float c = axis.x * t[2][0] + axis.y * t[2][1] + axis.z * t[2][2];
		return Math.min(a, Math.min(b, c)) > reach || Math.max(a, Math.max(b, c)) < -reach;
	}

	/** Height of the highest floor in the column between two heights; NaN when there is none. */
	public double floor(double x, double z, double from, double to) {
		gather(x - 0.01, to, z - 0.01, x + 0.01, from, z + 0.01);
		return hit(x, z, from, to, true);
	}

	/** Number in data/surfinfo.dat of the floor that was found last. */
	int surface() {
		return struck;
	}

	/** Highest floor below the given height; NaN when there is none. */
	public double floor(double x, double z, double from) {
		return floor(x, z, from, from - 1000);
	}

	/** Surface of the floor near the height, by its line in data/surfinfo.dat; -1 when there is none. */
	public int surface(double x, double z, double height) {
		return Double.isNaN(floor(x, z, height + 0.5, height - 1)) ? -1 : struck;
	}

	private double hit(double x, double z, double high, double low, boolean highest) {
		double best = Double.NaN;
		for (int i = 0; i < count; i++) {
			int o = i * 9;
			double ex = near[o + 3] - near[o];
			double ez = near[o + 5] - near[o + 2];
			double fx = near[o + 6] - near[o];
			double fz = near[o + 8] - near[o + 2];
			double det = ex * fz - ez * fx;
			if (Math.abs(det) < 1e-9) {
				continue;
			}
			double ey = near[o + 4] - near[o + 1];
			double fy = near[o + 7] - near[o + 1];
			double nx = ey * fz - ez * fy;
			double nz = ex * fy - ey * fx;
			if (highest && Math.abs(det) < FLOOR * Math.sqrt(nx * nx + det * det + nz * nz)) {
				continue;
			}
			double dx = x - near[o];
			double dz = z - near[o + 2];
			double s = (dx * fz - dz * fx) / det;
			double t = (dz * ex - dx * ez) / det;
			if (s < -1e-6 || t < -1e-6 || s + t > 1 + 1e-6) {
				continue;
			}
			double y = near[o + 1] + s * ey + t * fy;
			if (y <= high && y >= low && (Double.isNaN(best) || (highest ? y > best : y < best))) {
				best = y;
				struck = grounds[i] & 255;
			}
		}
		return best;
	}

	/** The vehicle or the object of the server under the feet, or null. */
	public @Nullable Placement carrier(Vec3 feet) {
		for (Placement placement : objects) {
			count = 0;
			gather(placement, feet.x - RADIUS, feet.y - SNAP, feet.z - RADIUS, feet.x + RADIUS, feet.y + SNAP, feet.z + RADIUS);
			if (count > 0 && !Double.isNaN(ground(feet.x, feet.z, feet.y + SNAP / 2, feet.y - SNAP / 2))) {
				return placement;
			}
		}
		return null;
	}

	/** Part of the way from one point to another that is free of walls for the camera, from 0 to 1. */
	public double view(Vec3 from, Vec3 to) {
		objects.removeAll(ghosts);
		double free = sight(from, to);
		objects.addAll(ghosts);
		return free;
	}

	/** Part of the way from one point to another that is free of walls, from 0 to 1. */
	public double sight(Vec3 from, Vec3 to) {
		gather(Math.min(from.x, to.x), Math.min(from.y, to.y), Math.min(from.z, to.z), Math.max(from.x, to.x), Math.max(from.y, to.y),
				Math.max(from.z, to.z));
		return free(from, to);
	}

	/** Surface of the first wall between two points, by its line in data/surfinfo.dat; -1 when there is none. */
	public int wall(Vec3 from, Vec3 to) {
		return sight(from, to) < 1 ? barrier : -1;
	}

	/** Metres along a look to one object, or the whole range when the look passes by. */
	public double distance(Placement placement, Vec3 eye, Vec3 look, double range) {
		Vec3 to = eye.add(look.scale(range));
		count = 0;
		gather(placement, Math.min(eye.x, to.x), Math.min(eye.y, to.y), Math.min(eye.z, to.z), Math.max(eye.x, to.x), Math.max(eye.y, to.y),
				Math.max(eye.z, to.z));
		return free(eye, to) * range;
	}

	private double free(Vec3 from, Vec3 to) {
		Vec3 way = to.subtract(from);
		double free = 1;
		for (int i = 0; i < count; i++) {
			int o = i * 9;
			Vec3 a = new Vec3(near[o], near[o + 1], near[o + 2]);
			Vec3 e = new Vec3(near[o + 3], near[o + 4], near[o + 5]).subtract(a);
			Vec3 f = new Vec3(near[o + 6], near[o + 7], near[o + 8]).subtract(a);
			Vec3 p = way.cross(f);
			double det = e.dot(p);
			if (Math.abs(det) < 1e-9) {
				continue;
			}
			Vec3 s = from.subtract(a);
			double u = s.dot(p) / det;
			Vec3 q = s.cross(e);
			double v = way.dot(q) / det;
			double t = f.dot(q) / det;
			if (u >= 0 && v >= 0 && u + v <= 1 && t > 1e-4 && t < free) {
				free = t;
				barrier = grounds[i] & 255;
			}
		}
		return free;
	}

	/** Where a ball touches something: its number, the point, the way from the point to its middle, and the surface. */
	public record Touch(int ball, Vec3 point, Vec3 normal, int surface, Placement on) {
	}

	/** For every placement that the balls touch the first of them in their order, at its closest point. */
	public List<Touch> touches(Vec3[] balls, double radius, Predicate<Placement> keep) {
		Vec3 low = balls[0];
		Vec3 high = balls[0];
		for (Vec3 ball : balls) {
			low = new Vec3(Math.min(low.x, ball.x), Math.min(low.y, ball.y), Math.min(low.z, ball.z));
			high = new Vec3(Math.max(high.x, ball.x), Math.max(high.y, ball.y), Math.max(high.z, ball.z));
		}
		List<Touch> found = new ArrayList<>();
		gather(low.x - radius, low.y - radius, low.z - radius, high.x + radius, high.y + radius, high.z + radius, (placement, from) -> {
			if (from < count && keep.test(placement)) {
				Touch touch = touch(balls, radius, placement, from);
				if (touch != null) {
					found.add(touch);
				}
			}
			count = from;
		});
		return found;
	}

	private @Nullable Touch touch(Vec3[] balls, double radius, Placement on, int from) {
		double[] q = new double[3];
		for (int ball = 0; ball < balls.length; ball++) {
			Vec3 middle = balls[ball];
			double best = radius * radius;
			Touch touch = null;
			for (int i = from; i < count; i++) {
				closest(i * 9, middle.x, middle.y, middle.z, q);
				Vec3 point = new Vec3(q[0], q[1], q[2]);
				double far = point.distanceToSqr(middle);
				if (far < best) {
					best = far;
					touch = new Touch(ball, point, middle.subtract(point).normalize(), grounds[i] & 255, on);
				}
			}
			if (touch != null) {
				return touch;
			}
		}
		return null;
	}

	/** Hands can hold on to this surface of data/surfinfo.dat. */
	public boolean climbable(int surface) {
		return map.climbable(surface);
	}

	/** An object, which can move or go away, and not a part of the map. */
	public boolean moves(Placement placement) {
		return objects.contains(placement);
	}

	private double ground(double x, double z, double high, double low) {
		double best = Double.NaN;
		for (double[] foot : FEET) {
			double y = hit(x + foot[0], z + foot[1], high, low, true);
			if (!Double.isNaN(y) && (Double.isNaN(best) || y > best)) {
				best = y;
			}
		}
		return best;
	}

	/** How far a standing body really moves. */
	public Vec3 move(Vec3 feet, double height, Vec3 wanted, boolean standing) {
		double reach = wanted.length() + 1;
		gather(feet.x - reach, feet.y - reach, feet.z - reach, feet.x + reach, feet.y + height + reach, feet.z + reach);
		if (count == 0) {
			return wanted;
		}
		int steps = Math.max(1, (int) Math.ceil(wanted.length() / 0.2));
		double[] p = {feet.x, feet.y, feet.z};
		boolean held = standing && wanted.y <= 0;
		for (int step = 0; step < steps; step++) {
			p[0] += wanted.x / steps;
			p[2] += wanted.z / steps;
			push(p, height);
			double y = p[1] + wanted.y / steps;
			if (wanted.y > 0) {
				double ceiling = hit(p[0], p[2], y + height, p[1] + 1, false);
				if (!Double.isNaN(ceiling)) {
					y = Math.max(p[1], ceiling - height);
				}
			}
			double ground = ground(p[0], p[2], p[1] + STEP, y - SNAP);
			if (!Double.isNaN(ground) && (y <= ground || held && y - ground <= SNAP)) {
				y = ground;
				held = wanted.y <= 0;
			}
			p[1] = y;
		}
		double dx = p[0] - feet.x;
		double dz = p[2] - feet.z;
		double dy = p[1] - feet.y;
		// A difference by rounding would count as a hit and stop the body.
		return new Vec3(Math.abs(dx - wanted.x) < 1e-5 ? wanted.x : dx, Math.abs(dy - wanted.y) < 1e-5 ? wanted.y : dy, Math.abs(dz - wanted.z) < 1e-5 ? wanted.z : dz);
	}

	/** Moves the body sideways out of walls above the step height. */
	private void push(double[] p, double height) {
		double[] q = new double[3];
		double[] levels = {STEP + RADIUS, (STEP + height) / 2, height - RADIUS};
		for (int pass = 0; pass < 3; pass++) {
			boolean moved = false;
			for (int i = 0; i < count; i++) {
				for (double level : levels) {
					double y = p[1] + level;
					closest(i * 9, p[0], y, p[2], q);
					double dx = p[0] - q[0];
					double dy = y - q[1];
					double dz = p[2] - q[2];
					double flat = Math.sqrt(dx * dx + dz * dz);
					double limit = Math.sqrt(Math.max(0, RADIUS * RADIUS - dy * dy));
					if (flat < limit && flat > 1e-6) {
						double by = (limit - flat) / flat;
						p[0] += dx * by;
						p[2] += dz * by;
						moved = true;
					}
				}
			}
			if (!moved) {
				return;
			}
		}
	}

	/** Closest point of a triangle (Ericson, Real-Time Collision Detection). */
	private void closest(int o, double x, double y, double z, double[] out) {
		double ax = near[o];
		double ay = near[o + 1];
		double az = near[o + 2];
		double abx = near[o + 3] - ax;
		double aby = near[o + 4] - ay;
		double abz = near[o + 5] - az;
		double acx = near[o + 6] - ax;
		double acy = near[o + 7] - ay;
		double acz = near[o + 8] - az;
		double d1 = abx * (x - ax) + aby * (y - ay) + abz * (z - az);
		double d2 = acx * (x - ax) + acy * (y - ay) + acz * (z - az);
		double v;
		double w;
		double bx = x - near[o + 3];
		double by = y - near[o + 4];
		double bz = z - near[o + 5];
		double d3 = abx * bx + aby * by + abz * bz;
		double d4 = acx * bx + acy * by + acz * bz;
		double cx = x - near[o + 6];
		double cy = y - near[o + 7];
		double cz = z - near[o + 8];
		double d5 = abx * cx + aby * cy + abz * cz;
		double d6 = acx * cx + acy * cy + acz * cz;
		double va = d3 * d6 - d5 * d4;
		double vb = d5 * d2 - d1 * d6;
		double vc = d1 * d4 - d3 * d2;
		if (d1 <= 0 && d2 <= 0) {
			v = 0;
			w = 0;
		} else if (d3 >= 0 && d4 <= d3) {
			v = 1;
			w = 0;
		} else if (vc <= 0 && d1 >= 0 && d3 <= 0) {
			v = d1 / (d1 - d3);
			w = 0;
		} else if (d6 >= 0 && d5 <= d6) {
			v = 0;
			w = 1;
		} else if (vb <= 0 && d2 >= 0 && d6 <= 0) {
			v = 0;
			w = d2 / (d2 - d6);
		} else if (va <= 0 && d4 - d3 >= 0 && d5 - d6 >= 0) {
			w = (d4 - d3) / (d4 - d3 + d5 - d6);
			v = 1 - w;
		} else {
			double sum = va + vb + vc;
			v = sum == 0 ? 0 : vb / sum;
			w = sum == 0 ? 0 : vc / sum;
		}
		out[0] = ax + abx * v + acx * w;
		out[1] = ay + aby * v + acy * w;
		out[2] = az + abz * v + acz * w;
	}

	/** Water surface above the point, or NaN. */
	public double water(double x, double z) {
		if (Math.abs(x) > 3000 || Math.abs(z) > 3000) {
			return 0;
		}
		for (float[] polygon : map.water) {
			double x0 = Double.MAX_VALUE;
			double x1 = -Double.MAX_VALUE;
			double y0 = Double.MAX_VALUE;
			double y1 = -Double.MAX_VALUE;
			for (int i = 0; i < polygon.length; i += 3) {
				x0 = Math.min(x0, polygon[i]);
				x1 = Math.max(x1, polygon[i]);
				y0 = Math.min(y0, polygon[i + 1]);
				y1 = Math.max(y1, polygon[i + 1]);
			}
			if (x >= x0 && x <= x1 && -z >= y0 && -z <= y1) {
				return polygon[2];
			}
		}
		return Double.NaN;
	}
}
