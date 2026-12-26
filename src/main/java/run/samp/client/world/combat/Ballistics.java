package run.samp.client.world.combat;

import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.phys.Vec3;

import org.jspecify.annotations.Nullable;

import run.samp.client.world.Objects;
import run.samp.client.world.People;
import run.samp.client.world.Physics;
import run.samp.client.world.SampPlayer;
import run.samp.client.world.Traffic;
import run.samp.gta.map.Collision;
import run.samp.gta.map.GtaMap;
import run.samp.gta.map.Transform;

/** Finds what stands in the way of a bullet: walls, bodies as they are drawn, vehicles and server objects. Points are in Minecraft axes. */
final class Ballistics {
	enum Kind {
		WORLD, PLAYER, VEHICLE, OBJECT, ACTOR
	}

	/** part is the hit part of a body by the numbers of the protocol; place is the pose of what was hit, in game axes. */
	record Hit(Kind kind, int id, Vec3 point, int part, People.@Nullable Person person, @Nullable Transform place) {
	}

	/** Boxes of a body: part, then the middle and the half size: to the right, up and forward. */
	private static final double[][] BODY = {
			{9, 0, 1.64, 0, 0.234, 0.234, 0.234}, {3, 0, 1.2, 0, 0.234, 0.21, 0.117}, {4, 0, 0.845, 0, 0.234, 0.145, 0.117},
			{5, -0.352, 1.055, 0, 0.117, 0.352, 0.117}, {6, 0.352, 1.055, 0, 0.117, 0.352, 0.117},
			{7, -0.117, 0.352, 0, 0.117, 0.352, 0.117}, {8, 0.117, 0.352, 0, 0.117, 0.352, 0.117}};
	private static final double REACH = 1.4;
	private static final double CROUCH = 0.2;
	private static final double DRIFT = 0.3;
	/** The world is searched piece by piece, so that a near wall ends a long shot at once. */
	private static final double PIECE = 24;

	private final GtaMap map;
	private final Physics physics;
	private final Objects objects;
	private final People people;
	private final Traffic traffic;

	Ballistics(GtaMap map, Physics physics, Objects objects, People people, Traffic traffic) {
		this.map = map;
		this.physics = physics;
		this.objects = objects;
		this.people = people;
		this.traffic = traffic;
	}

	static float[] game(Vec3 p) {
		return new float[] {(float) p.x, (float) -p.z, (float) p.y};
	}

	static Vec3 minecraft(float[] p) {
		return new Vec3(p[0], p[2], -p[1]);
	}

	double wall(Vec3 from, Vec3 to) {
		double length = from.distanceTo(to);
		int pieces = Math.max(1, (int) Math.ceil(length / PIECE));
		for (int i = 0; i < pieces; i++) {
			double free = physics.sight(from.lerp(to, i / (double) pieces), from.lerp(to, (i + 1) / (double) pieces));
			if (free < 1) {
				return (i + free) / pieces;
			}
		}
		return 1;
	}

	/**
	 * The first thing on the way, or null.
	 *
	 * @param shooter not hit by the own bullet, nor is the vehicle around the shooter
	 * @param spread metres by which bodies grow with every metre of distance, for shotguns
	 */
	@Nullable Hit cast(Vec3 from, Vec3 to, People.Person shooter, Traffic.@Nullable Vehicle around, float spread) {
		double nearest = wall(from, to);
		Hit best = nearest < 1 ? new Hit(Kind.WORLD, Arsenal.NOBODY, from.lerp(to, nearest), 0, null, null) : null;
		// Physics knows server objects as a part of the world; here the same wall gets its number.
		for (var entry : objects.all().entrySet()) {
			GtaMap.Placement placement = entry.getValue().placement;
			Collision collision = entry.getValue().broken ? null : map.collision(placement.model);
			double t = collision == null || !near(placement.transform, collision.radius, from, to) ? 1
					: solid(collision.triangles, placement.transform, from, to);
			if (t < 1 && t <= nearest + 1e-4) {
				nearest = Math.min(t, nearest);
				best = new Hit(Kind.OBJECT, entry.getKey(), from.lerp(to, t), 0, null, placement.transform);
			}
		}
		// Solid vehicles are also known to Physics, but at their place of the last tick.
		double drift = DRIFT / from.distanceTo(to);
		for (Traffic.Vehicle vehicle : traffic.all()) {
			Collision collision = vehicle.type.collision;
			if (vehicle != around && collision != null && near(vehicle.placement.transform, collision.radius, from, to)) {
				double t = solid(collision.triangles, vehicle.placement.transform, from, to);
				if (t < 1 && t <= nearest + drift) {
					nearest = Math.min(t, nearest);
					best = new Hit(Kind.VEHICLE, vehicle.id, from.lerp(to, t), 0, null, vehicle.placement.transform);
				}
			}
		}
		for (Kind kind : new Kind[] {Kind.PLAYER, Kind.ACTOR}) {
			for (var entry : (kind == Kind.PLAYER ? people.byId() : people.actorsById()).entrySet()) {
				People.Person person = entry.getValue();
				if (person == shooter || person.body == null || person.body.isDeadOrDying()) {
					continue;
				}
				double[] t = body(person.body, from, to, spread);
				if (t != null && t[0] < nearest) {
					nearest = t[0];
					best = new Hit(kind, entry.getKey(), from.lerp(to, t[0]), (int) t[1], person, place(person.body));
				}
			}
		}
		return best;
	}

	private static boolean near(Transform place, double radius, Vec3 from, Vec3 to) {
		Vec3 middle = new Vec3(place.x, place.z, -place.y);
		Vec3 way = to.subtract(from);
		double along = Math.clamp(middle.subtract(from).dot(way) / way.lengthSqr(), 0.0, 1.0);
		return from.add(way.scale(along)).distanceToSqr(middle) <= radius * radius;
	}

	/** Where the bullet meets the body and which part, or null. */
	static double @Nullable [] body(AbstractClientPlayer body, Vec3 from, Vec3 to, float spread) {
		Vec3 feet = body.position();
		double grow = spread * from.distanceTo(feet);
		Vec3 way = to.subtract(from);
		double along = Math.clamp(feet.add(0, 1, 0).subtract(from).dot(way) / way.lengthSqr(), 0.0, 1.0);
		if (from.add(way.scale(along)).distanceTo(feet.add(0, 1, 0)) > REACH + grow * 2) {
			return null;
		}
		double yaw = Math.toRadians(body.yBodyRot);
		double fx = -Math.sin(yaw);
		double fz = Math.cos(yaw);
		double scale = body.getScale();
		double[] start = local(from.subtract(feet), fx, fz, scale);
		double[] step = local(way, fx, fz, scale);
		double[] best = null;
		for (double[] box : BODY) {
			double lower = body.isCrouching() && box[2] > 0.5 ? CROUCH : 0;
			double enter = 0;
			double leave = 1;
			for (int i = 0; i < 3 && enter <= leave; i++) {
				double middle = box[1 + i] - (i == 1 ? lower : 0);
				double half = box[4 + i] + grow / scale;
				if (Math.abs(step[i]) < 1e-9) {
					if (Math.abs(start[i] - middle) > half) {
						leave = -1;
					}
					continue;
				}
				double a = (middle - half - start[i]) / step[i];
				double b = (middle + half - start[i]) / step[i];
				enter = Math.max(enter, Math.min(a, b));
				leave = Math.min(leave, Math.max(a, b));
			}
			if (enter <= leave && (best == null || enter < best[0])) {
				best = new double[] {enter, box[0]};
			}
		}
		return best;
	}

	/** To the right, up and forward of the body. */
	private static double[] local(Vec3 v, double fx, double fz, double scale) {
		return new double[] {(-v.x * fz + v.z * fx) / scale, v.y / scale, (v.x * fx + v.z * fz) / scale};
	}

	/** The matrix of a pedestrian: the middle of the body and its heading. */
	static Transform place(AbstractClientPlayer body) {
		Vec3 feet = body.position();
		return new Transform().angles(0, 0, 180 - body.getYRot()).position((float) feet.x, (float) -feet.z, (float) (feet.y + SampPlayer.CENTRE));
	}

	/** A point of the world, in game axes, as an offset from the pose. */
	static float[] offset(Transform t, float[] point, boolean turned) {
		float x = point[0] - t.x;
		float y = point[1] - t.y;
		float z = point[2] - t.z;
		return turned ? new float[] {t.m[0] * x + t.m[1] * y + t.m[2] * z, t.m[3] * x + t.m[4] * y + t.m[5] * z, t.m[6] * x + t.m[7] * y + t.m[8] * z}
				: new float[] {x, y, z};
	}

	static float[] world(Transform t, float[] offset, boolean turned) {
		return turned ? new float[] {t.worldX(offset[0], offset[1], offset[2]), t.worldY(offset[0], offset[1], offset[2]),
				t.worldZ(offset[0], offset[1], offset[2])} : new float[] {offset[0] + t.x, offset[1] + t.y, offset[2] + t.z};
	}

	/** Part of the way to the nearest triangle of a placed model; 1 when there is none. */
	private static double solid(float[] v, Transform place, Vec3 from, Vec3 to) {
		float[] a = offset(place, game(from), true);
		float[] b = offset(place, game(to), true);
		double dx = b[0] - a[0];
		double dy = b[1] - a[1];
		double dz = b[2] - a[2];
		double best = 1;
		for (int i = 0; i < v.length; i += 9) {
			double ex = v[i + 3] - v[i];
			double ey = v[i + 4] - v[i + 1];
			double ez = v[i + 5] - v[i + 2];
			double fx = v[i + 6] - v[i];
			double fy = v[i + 7] - v[i + 1];
			double fz = v[i + 8] - v[i + 2];
			double px = dy * fz - dz * fy;
			double py = dz * fx - dx * fz;
			double pz = dx * fy - dy * fx;
			double det = ex * px + ey * py + ez * pz;
			if (Math.abs(det) < 1e-9) {
				continue;
			}
			double sx = a[0] - v[i];
			double sy = a[1] - v[i + 1];
			double sz = a[2] - v[i + 2];
			double u = (sx * px + sy * py + sz * pz) / det;
			if (u < 0 || u > 1) {
				continue;
			}
			double qx = sy * ez - sz * ey;
			double qy = sz * ex - sx * ez;
			double qz = sx * ey - sy * ex;
			double w = (dx * qx + dy * qy + dz * qz) / det;
			double t = (fx * qx + fy * qy + fz * qz) / det;
			if (w >= 0 && u + w <= 1 && t > 1e-4 && t < best) {
				best = t;
			}
		}
		return best;
	}
}
