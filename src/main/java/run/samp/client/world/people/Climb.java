package run.samp.client.world.people;

import java.util.List;
import java.util.function.Predicate;

import net.minecraft.util.Util;
import net.minecraft.world.phys.Vec3;

import org.jspecify.annotations.Nullable;

import run.samp.client.world.Physics;
import run.samp.client.world.Physics.Touch;
import run.samp.client.world.SampPlayer;
import run.samp.gta.anim.Animations;
import run.samp.gta.map.GtaMap.Placement;
import run.samp.gta.map.Transform;

/**
 * The own player catches an edge, hangs on it, pulls up and steps on it or goes over: CTaskSimpleClimb. Edges are looked for with the balls
 * of 0x67A890 in the order of 0x67DE10, and the places of the body on the edge are those of 0x8D2F1C. Heights count from the middle of the
 * body, a metre above the feet.
 */
public final class Climb {
	/** Where the hands hold: the edge, the way over it, and what it belongs to. */
	record Edge(Vec3 point, Vec3 front, Placement on) {
	}

	private static final double REACH = 0.4;
	/** Ahead and up. The first four are over the head and must be free, and so must the highest of the two nearest rows. */
	private static final double[][] BALLS = {{-0.06, 1.2}, {-0.06, 1.7}, {-0.06, 2.2}, {-0.06, 2.5},
			{0.5, 2.9}, {0.5, 2.4}, {0.5, 1.9}, {0.5, 1.4}, {0.5, 0.9}, {0.5, 0.4},
			{1, 2.9}, {1, 2.4}, {1, 1.9}, {1, 1.4}, {1, 0.9}, {1, 0.4},
			{1.5, 2.9}, {1.5, 2.4}, {1.5, 1.9}, {1.5, 1.4}, {1.5, 0.9}, {1.5, 0.4}};
	private static final int OVERHEAD = 4;
	private static final int ROW = 6;
	/** Around the point found by the first balls: from the near side and from above. */
	private static final double LIP = 0.3;
	private static final double[][] LIPS = {{-0.5, 0.5}, {-0.5, 0.3}, {-0.5, 0.1}, {-0.5, -0.1}, {-0.3, 0.5}, {-0.3, 0.3}, {-0.3, 0.1}, {-0.3, -0.1},
			{-0.1, 0.5}, {-0.1, 0.3}, {-0.1, 0.1}, {-0.1, -0.1}, {0.1, 0.5}, {0.1, 0.3}, {0.1, 0.1}, {0.1, -0.1}};
	/** Room for a body that has pulled itself up, and what it would stand on behind the edge. */
	private static final double ROOM = 0.35;
	private static final double[][] BODY = {{0.6, 1.75}, {0.6, 1.3}, {0.6, 0.85}, {0.3, 0.65}, {0, 0.5}, {0, 0.1}, {0, -0.3}};
	private static final double BEHIND = 0.3;
	private static final double[][] FLOOR = {{1.1, -0.2}, {1.1, 0.2}, {1.1, 0.6}, {0.7, 0.6}, {0.35, 0.6}, {0, 0.6}};
	/** Of a normal that points up, along the ground, and of one that the body faces. */
	private static final double FLAT = 0.05;
	private static final double FACING = 0.3;
	/** Places of the body from the edge, ahead and up. */
	private static final double[] HANGING = {-0.4, -1.1};
	private static final double[] EDGE = {-0.4, 0};
	private static final double[] ON_TOP = {0.15, 1};
	private static final double[] BEYOND = {0.5, 0};
	/** Edges lower than this are climbed without hanging, after a jump on the spot and out of the air. */
	private static final double LOW = 1.4;
	private static final double LOW_IN_AIR = 1.1;
	/** A quarter of the way in a fiftieth of a second, not faster than ten metres in a second. */
	private static final double SHARE = 1 - Math.pow(0.75, SampPlayer.WIRE_SPEED);
	private static final double FASTEST = 0.2 * SampPlayer.WIRE_SPEED;
	private static final double CLOSE = 0.1;
	/** Ticks after which hands that do not come to the edge let it go. */
	private static final int PATIENCE = 20;
	private static final int PATIENCE_IDLE = 10;
	/** The clip of the jump comes first, 0.2 seconds. */
	private static final int LAUNCH = 4;
	private static final double PEEK = 0.8;
	private static final int FIRST_VEHICLE = 400;
	private static final int LAST_VEHICLE = 611;
	private static final List<Integer> TRAINS = List.of(449, 537, 538, 569, 570, 590);

	private final Physics physics;
	private @Nullable Edge edge;
	/** The edge in the axes of what it belongs to, when that can move. */
	private float @Nullable [] point;
	private float[] front = new float[3];
	private Gait gait = Gait.GRAB;
	/** The place of the body for the clip. */
	private double[] place = HANGING;
	private int launch;
	private int time;
	private int far;
	/** The clip waits in its first frame until the body has come to the edge. */
	private boolean waits;
	private boolean snapped;
	private boolean landed;
	private boolean dropped;
	private long began;
	private Vec3 way = Vec3.ZERO;

	Climb(Physics physics) {
		this.physics = physics;
	}

	// ---------- the edge ----------

	private static Vec3[] balls(Vec3 middle, Vec3 front, double[][] from) {
		Vec3[] balls = new Vec3[from.length];
		for (int i = 0; i < balls.length; i++) {
			balls[i] = middle.add(front.scale(from[i][0])).add(0, from[i][1], 0);
		}
		return balls;
	}

	/** Vehicles are not climbed; trains are. */
	private static boolean holds(Placement placement) {
		int model = placement.model.id();
		return model < FIRST_VEHICLE || model > LAST_VEHICLE || TRAINS.contains(model);
	}

	/** An edge within reach of a body that looks to the front, or null; launch: from the ground, where the hands reach higher. */
	@Nullable Edge scan(Vec3 feet, Vec3 front, boolean launch) {
		Vec3 middle = feet.add(0, SampPlayer.CENTRE, 0);
		Vec3 best = middle.add(front.scale(10));
		Vec3 over = front;
		Placement on = null;
		for (Touch touch : physics.touches(balls(middle, front, BALLS), REACH, Climb::holds)) {
			int ball = touch.ball();
			int row = ball - OVERHEAD;
			boolean lower = touch.point().y <= best.y && touch.point().subtract(best).dot(front) >= 0;
			boolean high = row >= 0 && (row % ROW == 0 || row % ROW == 1 && !launch);
			if (row < 0 || lower || high || !physics.climbable(touch.surface())) {
				if (row < 0 || row == 0 || row == ROW) {
					return null;
				}
				continue;
			}
			Vec3 facing = facing(touch, middle, front);
			if (facing != null) {
				best = touch.point();
				over = facing;
				on = touch.on();
			}
			Placement same = touch.on();
			for (Touch lip : physics.touches(balls(touch.point(), front, LIPS), LIP, placement -> placement == same)) {
				Vec3 turned = facing(lip, middle, front);
				if (turned != null) {
					best = lip.point();
					if (!flat(lip.normal())) {
						over = turned;
						on = same;
					}
				}
			}
		}
		Edge found = on == null ? null : new Edge(best, over, on);
		return found == null || !room(found, front) ? null : found;
	}

	private static boolean flat(Vec3 normal) {
		return Math.abs(normal.x) <= FLAT && Math.abs(normal.z) <= FLAT;
	}

	/** The way over what has been touched: that of the body on a level top, straight at a wall, null past a wall. */
	private static @Nullable Vec3 facing(Touch touch, Vec3 middle, Vec3 front) {
		Vec3 normal = touch.normal();
		if (flat(normal)) {
			return front;
		}
		Vec3 out = touch.point().subtract(middle).horizontal().dot(normal) < 0 ? normal.reverse() : normal;
		return out.dot(front) > FACING ? out.horizontal().normalize() : null;
	}

	private Vec3 at(Edge edge, double[] place) {
		return edge.point.add(edge.front.scale(place[0])).add(0, place[1], 0);
	}

	/** Nothing is where the body goes over the edge. */
	private boolean room(Edge edge, Vec3 front) {
		return physics.touches(balls(at(edge, EDGE), front, BODY), ROOM, placement -> true).isEmpty();
	}

	/** Nothing is behind the edge to stand on. */
	private boolean narrow(Edge edge) {
		return physics.touches(balls(at(edge, EDGE), edge.front, FLOOR), BEHIND, placement -> true).isEmpty();
	}

	// ---------- the climb ----------

	void begin(Edge found, Vec3 feet, boolean jumps) {
		edge = found;
		Transform t = found.on.transform;
		point = physics.moves(found.on) ? local(t, found.point.x - t.x, -found.point.z - t.y, found.point.y - t.z) : null;
		front = local(t, found.front.x, -found.front.z, found.front.y);
		launch = jumps ? LAUNCH : 0;
		place = HANGING;
		landed = false;
		dropped = false;
		far = 0;
		boolean low = found.point.y - feet.y - SampPlayer.CENTRE < (jumps ? LOW : LOW_IN_AIR);
		start(low ? Gait.STAND_UP : Gait.GRAB);
		waits = low;
		place = low ? EDGE : HANGING;
	}

	private void start(Gait next) {
		gait = next;
		time = 0;
		began = Util.getMillis();
		waits = false;
	}

	/** Starts a clip whose place the body takes at once. */
	private void start(Gait next, double[] there) {
		start(next);
		place = there;
		snapped = true;
	}

	boolean active() {
		return edge != null;
	}

	void stop() {
		edge = null;
	}

	/** The key of the vehicle doors lets the edge go: CPad::ExitVehicle in 0x6815A5. */
	void drop() {
		dropped = true;
	}

	Gait gait() {
		return launch > 0 ? Gait.LAUNCH : gait;
	}

	/** The clip stands in its first frame. */
	boolean waits() {
		return waits;
	}

	/** The body has been put to its place at once in the last tick. */
	boolean snapped() {
		return snapped;
	}

	boolean landed() {
		return landed;
	}

	Vec3 way() {
		return way;
	}

	float yaw() {
		return (float) Math.toDegrees(Math.atan2(-edge.front.x, edge.front.z));
	}

	private static float[] local(Transform t, double x, double y, double z) {
		float[] out = new float[3];
		for (int axis = 0; axis < 3; axis++) {
			out[axis] = (float) (t.m[axis * 3] * x + t.m[axis * 3 + 1] * y + t.m[axis * 3 + 2] * z);
		}
		return out;
	}

	/** Follows an object that moves; false when it is gone. */
	private boolean follow() {
		if (point == null) {
			return !edge.on.removed;
		}
		if (!physics.moves(edge.on)) {
			return false;
		}
		Transform t = edge.on.transform;
		Vec3 now = new Vec3(t.worldX(point[0], point[1], point[2]), t.worldZ(point[0], point[1], point[2]), -t.worldY(point[0], point[1], point[2]));
		Vec3 turned = new Vec3(t.worldX(front[0], front[1], front[2]) - t.x, 0, t.y - t.worldY(front[0], front[1], front[2]));
		edge = new Edge(now, turned.normalize(), edge.on);
		return true;
	}

	/** One tick, CTaskSimpleClimb::ProcessPed; afterwards {@link #way} is the way of the body. False when the climb is over. */
	boolean tick(Vec3 feet, boolean held, Animations animations) {
		snapped = false;
		way = Vec3.ZERO;
		if (launch > 0 && --launch > 0) {
			began = Util.getMillis();
			return true;
		}
		if (dropped || !follow()) {
			return false;
		}
		float length = animations.find(gait.library, gait.clip).duration * SampPlayer.TICKS;
		time += waits ? 0 : 1;
		switch (gait) {
			case GRAB -> {
				if (time + 1 >= length) {
					start(held ? Gait.PULL : Gait.HANG);
				}
			}
			case HANG -> {
				if (held) {
					start(Gait.PULL);
				}
			}
			case PULL -> {
				if (time >= length) {
					stand();
				}
			}
			case STAND_UP -> {
				if (waits) {
					break;
				}
				if (time >= length) {
					start(Gait.STEP_UP, ON_TOP);
					landed = true;
				} else if (!room(edge, edge.front)) {
					return false;
				}
			}
			case VAULT -> {
				if (time + 1 >= length) {
					start(Gait.LET_GO, BEYOND);
				} else if (!room(edge, edge.front)) {
					return false;
				}
			}
			default -> {
				// STEP_UP and LET_GO end as soon as the body is in its place.
				return false;
			}
		}
		Vec3 wanted = at(edge, place).subtract(feet.add(0, SampPlayer.CENTRE, 0));
		if (snapped || wanted.lengthSqr() < CLOSE) {
			way = wanted;
			if (waits) {
				stand();
				snapped = false;
			}
			return true;
		}
		way = wanted.scale(Math.min(SHARE, FASTEST / wanted.length()));
		return !waits && gait != Gait.HANG || ++far <= (gait == Gait.HANG ? PATIENCE_IDLE : PATIENCE);
	}

	/** On the edge, or straight over it when there is nothing behind. */
	private void stand() {
		boolean over = narrow(edge);
		start(over ? Gait.VAULT : Gait.STAND_UP, EDGE);
	}

	/**
	 * The camera goes evenly while the body is put from place to place: CTaskSimpleClimb::GetCameraTargetPos, 0x67A390. eyes: the view of the
	 * player, which the original does not have; it looks over the edge instead of into the cubes that the hands hold.
	 */
	Vec3 lift(Animations animations, boolean eyes) {
		if (edge == null || launch > 0 || waits) {
			return Vec3.ZERO;
		}
		double[] to = switch (gait) {
			case PULL -> EDGE;
			case STAND_UP -> ON_TOP;
			case VAULT -> BEYOND;
			default -> place;
		};
		double part = Math.clamp((Util.getMillis() - began) / 1000.0 / animations.find(gait.library, gait.clip).duration, 0, 1);
		double peek = !eyes ? 0 : switch (gait) {
			case GRAB -> PEEK * part;
			case HANG -> PEEK;
			case PULL -> PEEK * (1 - part);
			default -> 0;
		};
		return edge.front.scale((to[0] - place[0]) * part).add(0, (to[1] - place[1]) * part + peek, 0);
	}
}
