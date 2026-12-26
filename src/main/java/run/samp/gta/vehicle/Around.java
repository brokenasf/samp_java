package run.samp.gta.vehicle;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.joml.Vector3d;
import org.jspecify.annotations.Nullable;

/** What a body can touch for one tick: triangles of the map and of objects, and other vehicles. In the axes of the game. */
public final class Around {
	private static final int CAR = 63;

	/** What a blow has done to something that stands. */
	public enum Answer {
		STANDS, LOOSE, GONE
	}

	/** Something that stands until it is struck hard enough: CPhysical::ApplyCollision, 0x548680. */
	public interface Stand {
		/** force of the blow, and the damage it does; the place and the direction away from the thing are those of the world. */
		Answer struck(double force, double felt, Vector3d point, Vector3d normal);

		/** A blow after which it moves away, whether it stood before or not, 0x54C676; false when nothing of it is left. */
		boolean bumped(double force, Vector3d point, Vector3d normal);

		/** Force that tears it out. */
		double limit();

		/** Part of the force that the body feels when the thing breaks. */
		double reply();
	}

	/** Something that gives way. The velocities are per step and change when it is struck. */
	public static final class Other {
		final double mass;
		final double inertia;
		final Vector3d centre;
		public final Vector3d velocity;
		public final Vector3d spin;
		public boolean struck;
		/** While it stands; null for what moves already. */
		public @Nullable Stand stand;
		/** Of the same thing also when it moves. */
		public @Nullable Stand feels;
		boolean gone;

		/** centre: of mass, in the world. */
		Other(double mass, double inertia, Vector3d centre, Vector3d velocity, Vector3d spin) {
			this.mass = mass;
			this.inertia = inertia;
			this.centre = centre;
			this.velocity = velocity;
			this.spin = spin;
		}

		Vector3d speed(Vector3d point) {
			return new Vector3d(spin).cross(new Vector3d(point).sub(centre)).add(velocity);
		}

		double weight(Vector3d point, Vector3d way) {
			return 1 / (new Vector3d(point).sub(centre).cross(way).lengthSquared() / inertia + 1 / mass);
		}

		void push(Vector3d force, Vector3d point) {
			velocity.fma(1 / mass, force);
			spin.fma(1 / inertia, new Vector3d(point).sub(centre).cross(force));
			struck = true;
		}
	}

	/** normal: from the thing to the body; surface: line of data/surfinfo.dat. */
	record Touch(Vector3d point, Vector3d normal, double depth, int surface) {
	}

	private final int[] groups;
	private final float[] wets;
	private double[] points = new double[9 * 256];
	private int[] surfaces = new int[256];
	private int[] owners = new int[256];
	private int count;
	/** Middle and radius. */
	private double[] balls = new double[4 * 32];
	private int[] ballOwners = new int[32];
	private int ballCount;
	private final List<@Nullable Other> others = new ArrayList<>();
	private static final double ELASTIC = 1.05;
	/** Height of an endless floor, NaN without one. */
	private double floor = Double.NaN;
	private int floorSurface;
	/** Height of the water; NaN without any. */
	public double water = Double.NaN;
	/** How wet the ground is, from 0 to 1. */
	public double rain;

	/** groups and wets: friction group and change of the grip in the rain for every surface. */
	Around(int[] groups, float[] wets) {
		this.groups = groups;
		this.wets = wets;
	}

	/** An endless flat road at the height zero, whose friction is that of the group. */
	public static Around flat(int group) {
		Around around = new Around(new int[] {group}, new float[1]);
		around.floor = 0;
		return around;
	}

	/** Empties the place for the next tick. */
	public void clear() {
		others.clear();
		count = 0;
		ballCount = 0;
	}

	/** Begins with the next thing; null for what does not give way. */
	public void add(@Nullable Other other) {
		others.add(other);
	}

	/** A triangle of the thing added last. */
	public void triangle(double ax, double ay, double az, double bx, double by, double bz, double cx, double cy, double cz, int surface) {
		if (surfaces.length == count) {
			points = Arrays.copyOf(points, points.length * 2);
			surfaces = Arrays.copyOf(surfaces, count * 2);
			owners = Arrays.copyOf(owners, count * 2);
		}
		int o = count * 9;
		points[o] = ax;
		points[o + 1] = ay;
		points[o + 2] = az;
		points[o + 3] = bx;
		points[o + 4] = by;
		points[o + 5] = bz;
		points[o + 6] = cx;
		points[o + 7] = cy;
		points[o + 8] = cz;
		surfaces[count] = surface;
		owners[count++] = others.size() - 1;
	}

	/** A sphere of the thing added last. */
	public void ball(double x, double y, double z, double radius) {
		if (ballOwners.length == ballCount) {
			balls = Arrays.copyOf(balls, balls.length * 2);
			ballOwners = Arrays.copyOf(ballOwners, ballCount * 2);
		}
		balls[ballCount * 4] = x;
		balls[ballCount * 4 + 1] = y;
		balls[ballCount * 4 + 2] = z;
		balls[ballCount * 4 + 3] = radius;
		ballOwners[ballCount++] = others.size() - 1;
	}

	/**
	 * A vehicle that is moved by the reports of its driver goes through standing things: they feel it, it does not feel them.
	 * spheres: of its collision in the world. fist: 3 for a motorbike.
	 */
	public void graze(Other car, double[] spheres, double fist) {
		for (int thing = 0; thing < others.size(); thing++) {
			Other other = others.get(thing);
			if (other == null || other.stand == null) {
				continue;
			}
			for (Touch touch : touches(thing, spheres)) {
				double against = car.speed(touch.point).dot(touch.normal);
				if (against >= 0) {
					continue;
				}
				double force = -ELASTIC * car.weight(touch.point, touch.normal) * against;
				Answer answer = other.stand.struck(force, force * fist, touch.point, touch.normal);
				if (answer == Answer.LOOSE) {
					double load = other.weight(touch.point, touch.normal);
					other.push(new Vector3d(touch.normal).mul(against * load), touch.point);
				}
				if (answer != Answer.STANDS) {
					break;
				}
			}
		}
	}

	/** Number of things; the endless floor is the last one. */
	int things() {
		return others.size() + (Double.isNaN(floor) ? 0 : 1);
	}

	@Nullable Other other(int thing) {
		return thing < others.size() ? others.get(thing) : null;
	}

	int group(int surface) {
		return surface >= 0 && surface < groups.length ? groups[surface] : Chassis.ROAD;
	}

	/** Part of the grip that the rain leaves, 0x55E600. */
	double grip(int surface) {
		return 1 + (surface >= 0 && surface < wets.length ? wets[surface] : 0) * rain;
	}

	/** The nearest thing on a line; the depth is the part of the line before it. */
	@Nullable Touch line(Vector3d from, Vector3d to) {
		Vector3d way = new Vector3d(to).sub(from);
		double best = 1;
		int found = -1;
		if (from.z > floor && to.z < floor) {
			best = (from.z - floor) / (from.z - to.z);
			found = count;
		}
		for (int i = 0; i < count; i++) {
			int o = i * 9;
			double ax = points[o];
			double ay = points[o + 1];
			double az = points[o + 2];
			double ex = points[o + 3] - ax;
			double ey = points[o + 4] - ay;
			double ez = points[o + 5] - az;
			double fx = points[o + 6] - ax;
			double fy = points[o + 7] - ay;
			double fz = points[o + 8] - az;
			double px = way.y * fz - way.z * fy;
			double py = way.z * fx - way.x * fz;
			double pz = way.x * fy - way.y * fx;
			double det = ex * px + ey * py + ez * pz;
			if (Math.abs(det) < 1e-12) {
				continue;
			}
			double sx = from.x - ax;
			double sy = from.y - ay;
			double sz = from.z - az;
			double u = (sx * px + sy * py + sz * pz) / det;
			if (u < -1e-6 || u > 1 + 1e-6) {
				continue;
			}
			double qx = sy * ez - sz * ey;
			double qy = sz * ex - sx * ez;
			double qz = sx * ey - sy * ex;
			double v = (way.x * qx + way.y * qy + way.z * qz) / det;
			double t = (fx * qx + fy * qy + fz * qz) / det;
			if (v >= -1e-6 && u + v <= 1 + 1e-6 && t >= 0 && t < best) {
				best = t;
				found = i;
			}
		}
		if (found < 0) {
			return null;
		}
		Vector3d normal = found == count ? new Vector3d(0, 0, 1) : normal(found);
		if (normal.dot(way) > 0) {
			normal.negate();
		}
		return new Touch(new Vector3d(from).fma(best, way), normal, best, found == count ? floorSurface : surfaces[found]);
	}

	private Vector3d normal(int triangle) {
		int o = triangle * 9;
		Vector3d a = new Vector3d(points[o], points[o + 1], points[o + 2]);
		return new Vector3d(points[o + 3], points[o + 4], points[o + 5]).sub(a)
				.cross(new Vector3d(points[o + 6], points[o + 7], points[o + 8]).sub(a)).normalize();
	}

	/** Every sphere touches a thing in one place, the nearest, as in CCollision::ProcessColModels, 0x4185C0. spheres: middle and radius. */
	List<Touch> touches(int thing, double[] spheres) {
		List<Touch> found = new ArrayList<>();
		for (int s = 0; s < spheres.length; s += 4) {
			Vector3d c = new Vector3d(spheres[s], spheres[s + 1], spheres[s + 2]);
			double radius = spheres[s + 3];
			if (thing == others.size()) {
				if (c.z - radius < floor) {
					found.add(new Touch(new Vector3d(c.x, c.y, floor), new Vector3d(0, 0, 1), floor + radius - c.z, floorSurface));
				}
				continue;
			}
			double best = radius;
			Vector3d nearest = null;
			int surface = CAR;
			for (int i = 0; i < ballCount; i++) {
				if (ballOwners[i] == thing) {
					Vector3d way = new Vector3d(c).sub(balls[i * 4], balls[i * 4 + 1], balls[i * 4 + 2]);
					double gap = way.length() - balls[i * 4 + 3];
					if (gap < best && way.lengthSquared() > 1e-9) {
						best = gap;
						nearest = new Vector3d(c).fma(-gap, way.normalize());
						if (gap < 0) {
							// The middle is already inside: the way out is still away from the other middle.
							found.add(new Touch(nearest, way, radius - gap, CAR));
							nearest = null;
							best = -Double.MAX_VALUE;
							break;
						}
					}
				}
			}
			for (int i = 0; i < count && best > 0; i++) {
				int o = i * 9;
				if (owners[i] != thing || Math.min(points[o], Math.min(points[o + 3], points[o + 6])) > c.x + best
						|| Math.max(points[o], Math.max(points[o + 3], points[o + 6])) < c.x - best
						|| Math.min(points[o + 1], Math.min(points[o + 4], points[o + 7])) > c.y + best
						|| Math.max(points[o + 1], Math.max(points[o + 4], points[o + 7])) < c.y - best
						|| Math.min(points[o + 2], Math.min(points[o + 5], points[o + 8])) > c.z + best
						|| Math.max(points[o + 2], Math.max(points[o + 5], points[o + 8])) < c.z - best) {
					continue;
				}
				Vector3d point = closest(o, c);
				double distance = point.distance(c);
				if (distance < best) {
					best = distance;
					nearest = point;
					surface = surfaces[i];
				}
			}
			if (nearest != null) {
				Vector3d normal = new Vector3d(c).sub(nearest);
				if (normal.lengthSquared() > 1e-12) {
					found.add(new Touch(nearest, normal.normalize(), radius - best, surface));
				}
			}
		}
		return found;
	}

	/** Closest point of a triangle (Ericson, Real-Time Collision Detection). */
	private Vector3d closest(int o, Vector3d p) {
		Vector3d a = new Vector3d(points[o], points[o + 1], points[o + 2]);
		Vector3d b = new Vector3d(points[o + 3], points[o + 4], points[o + 5]);
		Vector3d c = new Vector3d(points[o + 6], points[o + 7], points[o + 8]);
		Vector3d ab = new Vector3d(b).sub(a);
		Vector3d ac = new Vector3d(c).sub(a);
		Vector3d ap = new Vector3d(p).sub(a);
		double d1 = ab.dot(ap);
		double d2 = ac.dot(ap);
		if (d1 <= 0 && d2 <= 0) {
			return a;
		}
		Vector3d bp = new Vector3d(p).sub(b);
		double d3 = ab.dot(bp);
		double d4 = ac.dot(bp);
		if (d3 >= 0 && d4 <= d3) {
			return b;
		}
		double vc = d1 * d4 - d3 * d2;
		if (vc <= 0 && d1 >= 0 && d3 <= 0) {
			return a.fma(d1 / (d1 - d3), ab);
		}
		Vector3d cp = new Vector3d(p).sub(c);
		double d5 = ab.dot(cp);
		double d6 = ac.dot(cp);
		if (d6 >= 0 && d5 <= d6) {
			return c;
		}
		double vb = d5 * d2 - d1 * d6;
		if (vb <= 0 && d2 >= 0 && d6 <= 0) {
			return a.fma(d2 / (d2 - d6), ac);
		}
		double va = d3 * d6 - d5 * d4;
		if (va <= 0 && d4 - d3 >= 0 && d5 - d6 >= 0) {
			return b.fma((d4 - d3) / (d4 - d3 + d5 - d6), c.sub(b));
		}
		double sum = va + vb + vc;
		return sum == 0 ? a : a.fma(vb / sum, ab).fma(vc / sum, ac);
	}
}
