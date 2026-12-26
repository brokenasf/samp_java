package run.samp.client.world.props;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.minecraft.world.phys.Vec3;

import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;

import run.samp.client.render.Cracks;
import run.samp.client.render.MapRenderer;
import run.samp.client.world.Objects;
import run.samp.client.world.Physics;
import run.samp.client.world.SampObject;
import run.samp.client.world.Traffic;
import run.samp.gta.map.Collision;
import run.samp.gta.map.GtaMap;
import run.samp.gta.map.GtaMap.Placement;
import run.samp.gta.map.Matter;
import run.samp.gta.map.Transform;
import run.samp.gta.vehicle.Around;
import run.samp.gta.vehicle.VehicleModel.Kind;

/**
 * Lamp posts, fences, boxes and other things of data/object.dat, those of the map and of the server alike: SA-MP makes its objects with the
 * ordinary command 0107, so they break and fall on every client by itself, and nobody is told.
 */
public final class Props {
	private static final int CELL = 32;
	/** Metres from the player at which a thing is put back, 0x615FB6: both its place and where it has got to are farther. */
	private static final double AWAY = 80;
	private static final int STEPS = 3;
	private static final double SPAN = 2.5 / STEPS;
	/** Ticks after which nothing moves any longer, and the depth under its place at which it is lost. */
	private static final int RESTLESS = 400;
	private static final double DEPTH = 100;
	/** A long thing would go on settling by millimetres; ours stops then. */
	private static final int CREEPS = 50;
	private static final double CREEP = 0.008;
	/** Metres from the camera within which the vehicles of others knock things over, and their least speed in metres per second. */
	private static final double PASSING = 120;
	private static final float SLOW = 1;
	private static final float DISTANCE = 2;
	private static final float FAR = 300;
	/** Raw damage of a bullet, of one that breaks, 0x73BBAF, and of a blast, 0x858FD8; the force of a blast. */
	private static final double BULLET = 50;
	private static final double PIERCING = 151;
	private static final double BLAST = 300;
	/** Speed that a blast of that force gives to anything light, 0x864F98. */
	private static final double BLOWN = BLAST / 1400;
	/** Heavier in this column than anything a bullet can hurt, 0x86D6B0. */
	private static final double TOUGH = 99.9;
	private static final double SHOVE = 2;
	private static final double PUNCH = 0.5;
	private static final double SLACK = 0.3;
	private static final float CRACKS_SEEN = 60;

	private final GtaMap map;
	private final Physics physics;
	private final Objects objects;
	private final Traffic traffic;
	private final Chips chips;
	private final Map<Long, List<Placement>> cells = new HashMap<>();
	private final Map<GtaMap.Model, Boolean> fits = new HashMap<>();
	/** Objects of the server that stand still. */
	private final Map<Placement, SampObject> served = new IdentityHashMap<>();
	/** Everything that has been hurt or has been near a vehicle. */
	private final Map<Placement, Prop> known = new IdentityHashMap<>();
	/** Standing things of the map with another look. */
	private final Set<Placement> copies = Collections.newSetFromMap(new IdentityHashMap<>());
	private final List<Vec3> blasts = new ArrayList<>();
	private final Around around;
	private int area;

	public Props(GtaMap map, Physics physics, Objects objects, Traffic traffic) {
		this.map = map;
		this.physics = physics;
		this.objects = objects;
		this.traffic = traffic;
		chips = new Chips(map, physics);
		around = map.around();
		for (Placement placement : map.placements) {
			if (!fits(placement.model) || placement.lod == null && !placement.detailed.isEmpty()) {
				continue;
			}
			Transform t = placement.transform;
			float r = map.collision(placement.model).radius;
			for (int x = cell(t.x - r); x <= cell(t.x + r); x++) {
				for (int y = cell(t.y - r); y <= cell(t.y + r); y++) {
					cells.computeIfAbsent(key(x, y), k -> new ArrayList<>()).add(placement);
				}
			}
		}
	}

	private static int cell(double value) {
		return (int) Math.floor(value / CELL);
	}

	private static long key(int x, int y) {
		return (long) x << 32 | y & 0xFFFFFFFFL;
	}

	/** Doors, hanging things and balls have ways of their own; the rest without a limit and an effect is as good as a wall. */
	private boolean fits(GtaMap.Model model) {
		return fits.computeIfAbsent(model, m -> {
			Matter matter = map.matter.get(m.name());
			Collision collision = map.collision(m);
			return matter != null && matter.kind() < Matter.SWING && collision != null && collision.triangles.length > 0 && !m.vehicle()
					&& (matter.loose() || matter.effect() != 0);
		});
	}

	/** Cubes and crumbs for whoever breaks something. */
	public Chips chips() {
		return chips;
	}

	public void area(int current) {
		area = current;
	}

	/** Whether vehicles meet the thing here instead of in the walls of the world. */
	public boolean has(Placement placement) {
		return placement instanceof SampObject.Custom ? served.containsKey(placement) || copies.contains(placement) : fits(placement.model);
	}

	private Prop prop(Placement placement) {
		return known.computeIfAbsent(placement, p -> new Prop(this, p, served.get(p), map.matter.get(p.model.name()), map.collision(p.model)));
	}

	/** Everything within a box of the game, standing or not. */
	private List<Prop> near(double x0, double y0, double z0, double x1, double y1, double z1) {
		Set<Placement> found = new HashSet<>();
		for (int x = cell(x0); x <= cell(x1); x++) {
			for (int y = cell(y0); y <= cell(y1); y++) {
				for (Placement placement : cells.getOrDefault(key(x, y), List.of())) {
					if (!placement.removed && placement.inside(area) && within(placement.transform, placement, x0, y0, z0, x1, y1, z1)) {
						found.add(placement);
					}
				}
			}
		}
		for (Placement placement : served.keySet()) {
			if (!placement.removed && within(placement.transform, placement, x0, y0, z0, x1, y1, z1)) {
				found.add(placement);
			}
		}
		for (Prop prop : known.values()) {
			if (prop.touched() && prop.stage != Prop.Stage.GONE && within(prop.pose(), prop.placement, x0, y0, z0, x1, y1, z1)) {
				found.add(prop.placement);
			}
		}
		return found.stream().map(this::prop).toList();
	}

	private boolean within(Transform t, Placement placement, double x0, double y0, double z0, double x1, double y1, double z1) {
		float r = map.collision(placement.model).radius;
		return t.x + r > x0 && t.x - r < x1 && t.y + r > y0 && t.y - r < y1 && t.z + r > z0 && t.z - r < z1;
	}

	/** Adds the things within a box of the game to what a vehicle can touch. */
	public void surround(Around place, Vector3f low, Vector3f high) {
		for (Prop prop : near(low.x, low.y, low.z, high.x, high.y, high.z)) {
			if (prop.solid()) {
				place.add(prop.other());
				shape(place, prop);
			}
		}
	}

	private static void shape(Around place, Prop prop) {
		Collision collision = prop.collision;
		Transform t = prop.pose();
		float[] v = collision.triangles;
		for (int i = collision.spheres.length / 4 * Collision.SPHERE * 9; i < v.length; i += 9) {
			place.triangle(t.worldX(v[i], v[i + 1], v[i + 2]), t.worldY(v[i], v[i + 1], v[i + 2]), t.worldZ(v[i], v[i + 1], v[i + 2]),
					t.worldX(v[i + 3], v[i + 4], v[i + 5]), t.worldY(v[i + 3], v[i + 4], v[i + 5]), t.worldZ(v[i + 3], v[i + 4], v[i + 5]),
					t.worldX(v[i + 6], v[i + 7], v[i + 8]), t.worldY(v[i + 6], v[i + 7], v[i + 8]), t.worldZ(v[i + 6], v[i + 7], v[i + 8]),
					collision.surfaces[i / 9] & 255);
		}
		float[] balls = collision.spheres;
		for (int i = 0; i < balls.length; i += 4) {
			place.ball(t.worldX(balls[i], balls[i + 1], balls[i + 2]), t.worldY(balls[i], balls[i + 1], balls[i + 2]),
					t.worldZ(balls[i], balls[i + 1], balls[i + 2]), balls[i + 3]);
		}
	}

	// ---------- what the things ask for ----------

	/** Takes the standing thing out of the world. */
	void hide(Prop prop) {
		prop.placement.removed = true;
		prop.placement.knocked = true;
	}

	/** Bodies, bullets and cameras go through from now on. */
	void release(Prop prop) {
		if (prop.object != null) {
			prop.object.broken = true;
			physics.remove(prop.placement);
		} else if (prop.shown != null) {
			copies.remove(prop.shown);
			physics.remove(prop.shown);
		}
	}

	/** A thing of the map that stands on with another look stays a wall. */
	void keep(Prop prop) {
		if (prop.object == null) {
			copies.add(prop.shown);
			physics.add(prop.shown);
		}
	}

	SampObject.Custom copy(Prop prop) {
		GtaMap.Model model = prop.placement.model;
		SampObject.Custom copy = new SampObject.Custom(model.broken(), prop.placement instanceof SampObject.Custom custom ? custom.distance
				: Math.min(FAR, model.distance() * DISTANCE));
		copy.stale = model;
		if (prop.placement instanceof SampObject.Custom custom) {
			copy.materials.putAll(custom.materials);
		}
		return copy;
	}

	void crash(Prop prop) {
		chips.noise(prop, false);
	}

	void burst(Prop prop, Vector3d away, boolean splinters) {
		chips.burst(prop, away, splinters);
	}

	/** 0x5A1340: half a metre over the thing. */
	void explode(Prop prop) {
		Transform t = prop.pose();
		blasts.add(new Vec3(t.x, t.z + 0.5, -t.y));
	}

	/** Places where things have blown up since the last call. */
	public List<Vec3> blasts() {
		List<Vec3> all = List.copyOf(blasts);
		blasts.clear();
		return all;
	}

	// ---------- bullets, blasts and blows; points are in Minecraft axes ----------

	private static Vector3d game(Vec3 p) {
		return new Vector3d(p.x, -p.z, p.y);
	}

	/** The standing thing on a short way, or null. */
	private @Nullable Prop along(Vec3 from, Vec3 way, double range) {
		Vec3 to = from.add(way.scale(range));
		Vector3d a = game(from);
		Vector3d b = game(to);
		Prop best = null;
		double nearest = range;
		for (Prop prop : near(Math.min(a.x, b.x), Math.min(a.y, b.y), Math.min(a.z, b.z), Math.max(a.x, b.x), Math.max(a.y, b.y), Math.max(a.z, b.z))) {
			double at = prop.stage == Prop.Stage.STANDS ? physics.distance(prop.placement, from, way, range) : range;
			if (at < nearest) {
				nearest = at;
				best = prop;
			}
		}
		return best;
	}

	/** A bullet has met the world at a point, 0x73BB8B; count: pellets of a shotgun. */
	public void shot(Vec3 from, Vec3 point, int count) {
		Vec3 way = point.subtract(from).normalize();
		Vec3 before = point.subtract(way.scale(SLACK));
		Prop prop = along(before, way, 2 * SLACK);
		if (prop == null) {
			return;
		}
		Vector3d normal = game(way).negate();
		Vector3d at = game(point);
		Matter matter = prop.matter;
		for (int i = 0; i < count; i++) {
			if (matter.brittle()) {
				prop.hurt(matter.gun() == 1 ? PIERCING : matter.gun() == 2 ? PIERCING * matter.smash() : BULLET, at, normal, 0);
				continue;
			}
			push(prop, at, normal, SHOVE);
			prop.hurt(BULLET, at, normal, 0);
		}
	}

	/** Moves only what nothing holds. */
	private static void push(Prop prop, Vector3d at, Vector3d normal, double force) {
		Matter matter = prop.matter;
		if (!matter.light() || matter.harm() >= TOUGH) {
			return;
		}
		if (prop.stage == Prop.Stage.STANDS && matter.uproot() <= 0) {
			prop.loosen();
		}
		if (prop.stage != Prop.Stage.STANDS && prop.stage != Prop.Stage.GONE) {
			prop.stage = Prop.Stage.MOVES;
			prop.body.hit(new Vector3d(normal).mul(-force), at);
		}
	}

	/** A fist or a cold weapon, 0x61D400; damage is raw. */
	public void blow(Vec3 eye, Vec3 way, double reach, double damage) {
		Prop prop = along(eye, way, reach);
		if (prop != null) {
			Vector3d at = game(eye.add(way.scale(reach)));
			Vector3d normal = game(way).negate();
			if (!prop.matter.brittle()) {
				push(prop, at, normal, PUNCH);
			}
			prop.hurt(damage * 10, at, normal, 0);
		}
	}

	/** An explosion, 0x567804. */
	public void blast(Vec3 centre, double radius) {
		Vector3d c = game(centre);
		for (Prop prop : near(c.x - radius, c.y - radius, c.z - radius, c.x + radius, c.y + radius, c.z + radius)) {
			Transform t = prop.pose();
			Vector3d way = new Vector3d(t.x, t.y, t.z).sub(c);
			double far = way.length();
			if (far >= radius) {
				continue;
			}
			double part = Math.min(1, 2 * (radius - far) / radius);
			way.div(Math.max(0.01, far));
			Vector3d normal = new Vector3d(way).negate();
			if (prop.matter.explodes()) {
				prop.detonate();
			}
			if (prop.stage == Prop.Stage.STANDS && prop.matter.loose() && BLAST > prop.matter.uproot()) {
				if (prop.placement.model.glass()) {
					prop.struck(Double.MAX_VALUE, 0, c, normal);
				} else {
					prop.loosen();
				}
			}
			if (prop.stage == Prop.Stage.MOVES || prop.stage == Prop.Stage.LIES) {
				prop.stage = Prop.Stage.MOVES;
				prop.body.velocity.add(way.x * part * BLOWN, way.y * part * BLOWN, Math.max(0, way.z) * part * BLOWN);
			}
			prop.hurt(part * BLAST, new Vector3d(t.x, t.y, t.z), normal, 0);
		}
	}

	// ---------- time ----------

	public void tick(Vec3 player) {
		served.clear();
		for (SampObject object : objects.all().values()) {
			if (object.stands() && fits(object.placement.model)) {
				served.put(object.placement, object);
			}
		}
		for (Iterator<Prop> all = known.values().iterator(); all.hasNext();) {
			Prop prop = all.next();
			if (vanished(prop) || away(prop, player)) {
				restore(prop);
				all.remove();
				continue;
			}
			move(prop);
			if (prop.spout > 0) {
				prop.spout--;
				chips.spout(prop.placement.transform);
			}
		}
		for (Traffic.Vehicle vehicle : traffic.all()) {
			pass(vehicle, player);
		}
		chips.tick();
	}

	/** The server has taken the object away or put it somewhere else, or has removed the building for good. */
	private boolean vanished(Prop prop) {
		if (prop.object == null) {
			return prop.touched() && !prop.placement.knocked;
		}
		return !objects.all().containsValue(prop.object) || prop.stage != Prop.Stage.GONE && (prop.displaced() || !prop.object.stands());
	}

	/** The streaming of the game brings the map back; an object of the server stays as it is. Others are only forgotten. */
	private boolean away(Prop prop, Vec3 player) {
		if (prop.object != null && (prop.touched() || prop.crack() >= 0)) {
			return false;
		}
		Vector3d eye = game(player);
		Transform t = prop.placement.transform;
		return eye.distance(t.x, t.y, t.z) > AWAY && eye.distance(prop.body.place) > AWAY;
	}

	private void restore(Prop prop) {
		if (prop.shown != null) {
			copies.remove(prop.shown);
			physics.remove(prop.shown);
		}
		if (!prop.placement.knocked) {
			return;
		}
		prop.placement.knocked = false;
		prop.placement.removed = false;
		if (prop.object != null && prop.stage != Prop.Stage.STANDS && objects.all().containsValue(prop.object)) {
			prop.object.broken = false;
			physics.add(prop.placement);
			if (prop.object.ghost) {
				physics.ghost(prop.placement);
			}
		}
	}

	private void move(Prop prop) {
		prop.begin();
		if (prop.stage == Prop.Stage.LIES && prop.body.velocity.lengthSquared() > 1e-8) {
			// A vehicle has pushed it.
			prop.stage = Prop.Stage.MOVES;
			prop.age = 0;
		}
		if (prop.stage != Prop.Stage.MOVES) {
			return;
		}
		Vector3d at = prop.body.place;
		around.clear();
		float reach = prop.collision.radius + (float) prop.body.velocity.length() * 3 + 0.5f;
		Vector3f middle = new Vector3f((float) at.x, (float) at.y, (float) at.z);
		physics.fill(around, new Vector3f(middle).sub(reach, reach, reach), new Vector3f(middle).add(reach, reach, reach), other -> other != prop.placement);
		for (int i = 0; i < STEPS; i++) {
			if (prop.body.step(SPAN, around) || prop.age > RESTLESS || prop.age > CREEPS && prop.body.velocity.length() + prop.body.spin.length() < CREEP) {
				prop.stage = Prop.Stage.LIES;
				prop.body.velocity.zero();
				prop.body.spin.zero();
				break;
			}
		}
		prop.age++;
		if (at.z < prop.placement.transform.z - DEPTH) {
			prop.lose();
		}
	}

	/** A vehicle that follows the reports of its driver. */
	private void pass(Traffic.Vehicle vehicle, Vec3 player) {
		Vector3f speed = vehicle.motion().velocity;
		Around.Other body = vehicle == traffic.ridden() && traffic.seat() == 0 || vehicle.type.collision == null || speed.length() < SLOW
				|| !traffic.here(vehicle) || vehicle.centre(1).distanceTo(player) > PASSING ? null : vehicle.motion().other();
		if (body == null) {
			return;
		}
		Vector3f at = vehicle.motion().at;
		float reach = vehicle.type.reach();
		around.clear();
		surround(around, new Vector3f(at).sub(reach, reach, reach), new Vector3f(at).add(reach, reach, reach));
		float[] balls = vehicle.type.collision.spheres;
		double[] placed = new double[balls.length];
		for (int i = 0; i < balls.length; i += 4) {
			Vector3f ball = vehicle.motion().turn.transform(new Vector3f(balls[i], balls[i + 1], balls[i + 2])).add(at);
			placed[i] = ball.x;
			placed[i + 1] = ball.y;
			placed[i + 2] = ball.z;
			placed[i + 3] = balls[i + 3];
		}
		around.graze(body, placed, vehicle.type.kind == Kind.BIKE ? 3 : 1);
	}

	// ---------- frame ----------

	public void collect(Collection<SampObject.Custom> visible, MapRenderer renderer, float partial) {
		for (Prop prop : known.values()) {
			if (prop.shown != null) {
				Prop.put(prop.shown.transform, prop.from.lerp(prop.body.place, partial, new Vector3d()),
						prop.fromTurn.slerp(prop.body.turn(), partial, new Quaterniond()));
				visible.add(prop.shown);
			}
			crack(prop, visible, renderer, partial);
		}
		chips.collect(visible, partial);
	}

	private void crack(Prop prop, Collection<SampObject.Custom> visible, MapRenderer renderer, float partial) {
		int stage = prop.crack();
		if (stage < 0) {
			prop.cracks = null;
			return;
		}
		GtaMap.Model model = (prop.shown == null ? prop.placement.model : prop.shown.model).cracked();
		if (prop.cracks == null || !prop.cracks.model.equals(model)) {
			prop.cracks = new SampObject.Custom(model, CRACKS_SEEN);
		}
		MapRenderer.Override picture = Cracks.stage(renderer, stage);
		if (picture == null) {
			return;
		}
		prop.cracks.materials.put(0, picture);
		Transform at = prop.shown == null ? prop.placement.transform : prop.shown.transform;
		System.arraycopy(at.m, 0, prop.cracks.transform.m, 0, 9);
		prop.cracks.transform.position(at.x, at.y, at.z);
		visible.add(prop.cracks);
	}

	/** Stage of the cracks on a thing near a point of the game, -1 without any; for the tests. */
	public int crack(int model, float x, float y) {
		return known.values().stream().filter(prop -> prop.placement.model.id() == model
				&& Math.hypot(prop.placement.transform.x - x, prop.placement.transform.y - y) < 1).mapToInt(Prop::crack).findFirst().orElse(-1);
	}

	/** Stage and place of a thing of the map near a point of the game, for the tests: 0 stands, 1 moves, 2 lies, 3 is gone. */
	public float @Nullable [] state(int model, float x, float y) {
		Placement best = null;
		double nearest = AWAY;
		for (Placement placement : concat(model)) {
			double far = Math.hypot(placement.transform.x - x, placement.transform.y - y);
			if (far < nearest) {
				nearest = far;
				best = placement;
			}
		}
		if (best == null) {
			return null;
		}
		Prop prop = known.get(best);
		Transform t = prop == null ? best.transform : prop.pose();
		return new float[] {prop == null ? 0 : prop.stage.ordinal(), t.x, t.y, t.z, t.m[8]};
	}

	/** How many things are not as they were built. */
	public int knocked() {
		return (int) known.values().stream().filter(Prop::touched).count();
	}

	private List<Placement> concat(int model) {
		List<Placement> all = new ArrayList<>();
		for (Placement placement : map.placements) {
			if (placement.model.id() == model && fits(placement.model)) {
				all.add(placement);
			}
		}
		for (SampObject object : objects.all().values()) {
			if (object.placement.model.id() == model) {
				all.add(object.placement);
			}
		}
		return all;
	}

	public void clear() {
		known.values().forEach(this::restore);
		known.clear();
		served.clear();
		blasts.clear();
		chips.clear();
	}
}
