package run.samp.client.world;

import java.util.HashMap;
import java.util.Map;

import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.jspecify.annotations.Nullable;

import run.samp.client.render.MapRenderer;
import run.samp.gta.map.GtaMap.Model;
import run.samp.gta.map.GtaMap.Placement;
import run.samp.gta.map.Transform;

/** An object created by the server. */
public final class SampObject {
	/** Rotation target meaning "keep the current rotation". */
	private static final float KEEP = -999;
	private static final float DEFAULT_DISTANCE = 300;

	/** Placement with replaced textures by material slot. */
	public static final class Custom extends Placement {
		public final Map<Integer, MapRenderer.Override> materials = new HashMap<>();
		public final float distance;
		/** What is drawn until the model has been loaded; the renderer forgets it afterwards. */
		public @Nullable Model stale;

		public Custom(Model model, float distance) {
			super(model, 13, new Transform());
			this.distance = distance;
		}
	}

	/** What the object hangs on; turns: it also turns with an object, vehicles and players always turn it. */
	record Bond(Kind to, int id, float[] offset, Transform turn, boolean turns) {
		enum Kind {
			VEHICLE, OBJECT, PLAYER
		}
	}

	public final Custom placement;
	/** The camera passes through. */
	public boolean ghost;
	/** Knocked over or broken on this client; the server knows nothing about it, as in the original. */
	public boolean broken;
	@Nullable Bond bond;
	private float[] position;
	private Quaternionf turn;
	private float[] angles;
	private float[] fromPosition;
	private Quaternionf fromTurn;
	private float @Nullable [] toPosition;
	private Quaternionf toTurn;
	private long started;
	private long duration;

	SampObject(Model model, float[] position, float[] angles, float distance) {
		placement = new Custom(model, distance > 0 ? distance : DEFAULT_DISTANCE);
		this.position = position;
		this.angles = angles;
		turn = turn(angles);
		apply();
	}

	private static Quaternionf turn(float[] angles) {
		return new Quaternionf().setFromNormalized(new Matrix3f().set(new Transform().angles(angles[0], angles[1], angles[2]).m));
	}

	void position(float[] value) {
		position = value;
		toPosition = null;
		apply();
	}

	void angles(float[] value) {
		angles = value;
		turn = turn(value);
		apply();
	}

	/** Moves from where the object is; an unfinished movement first jumps to its end. */
	void move(float[] to, float speed, float[] target) {
		if (toPosition != null) {
			position = toPosition;
			turn = toTurn;
		}
		fromPosition = position;
		boolean turns = target[0] > KEEP && target[1] > KEEP && target[2] > KEEP;
		angles = turns ? target : angles;
		toPosition = to;
		fromTurn = turn;
		toTurn = turns ? turn(target) : turn;
		double length = Math.sqrt(square(to[0] - position[0]) + square(to[1] - position[1]) + square(to[2] - position[2]));
		started = System.nanoTime();
		duration = Math.max(1, (long) (length / Math.max(speed, 1e-4) * 1e9));
	}

	/** Moves along an axis of the object itself; angles are kept. */
	void shift(int axis, float metres) {
		float[] m = placement.transform.m;
		position(new float[] {position[0] + m[axis * 3] * metres, position[1] + m[axis * 3 + 1] * metres, position[2] + m[axis * 3 + 2] * metres});
	}

	void turn(int axis, float degrees) {
		float[] turned = angles.clone();
		turned[axis] = normal(turned[axis] + degrees);
		angles(turned);
	}

	/** An angle between -180 and 180 degrees. */
	public static float normal(float angle) {
		return angle > 180 ? angle - 360 : angle < -180 ? angle + 360 : angle;
	}

	void stop() {
		toPosition = null;
	}

	/** Position and the last angles set by the server. */
	float[] state() {
		return new float[] {position[0], position[1], position[2], angles[0], angles[1], angles[2]};
	}

	boolean moving() {
		return toPosition != null;
	}

	/** Neither moves nor hangs on anything. */
	public boolean stands() {
		return toPosition == null && bond == null;
	}

	/** Advances the movement; true when the object changed its place. */
	boolean update() {
		if (toPosition == null) {
			return false;
		}
		float part = Math.min(1, (System.nanoTime() - started) / (float) duration);
		position = mix(fromPosition, toPosition, part);
		turn = fromTurn.slerp(toTurn, part, new Quaternionf());
		if (part >= 1) {
			toPosition = null;
		}
		apply();
		return true;
	}

	/** Follows the carrier. */
	void hang(Bond held, Transform carrier) {
		Transform t = placement.transform;
		float[] o = held.offset;
		t.position(carrier.worldX(o[0], o[1], o[2]), carrier.worldY(o[0], o[1], o[2]), carrier.worldZ(o[0], o[1], o[2]));
		if (held.turns) {
			new Matrix3f().set(carrier.m).mul(new Matrix3f().set(held.turn.m)).get(t.m);
		} else {
			new Matrix3f().rotation(turn).mul(new Matrix3f().set(held.turn.m)).get(t.m);
		}
		position = new float[] {t.x, t.y, t.z};
	}

	private void apply() {
		placement.transform.quaternion(turn.x, turn.y, turn.z, turn.w).position(position[0], position[1], position[2]);
	}

	private static float square(float value) {
		return value * value;
	}

	private static float[] mix(float[] a, float[] b, float part) {
		return new float[] {a[0] + (b[0] - a[0]) * part, a[1] + (b[1] - a[1]) * part, a[2] + (b[2] - a[2]) * part};
	}
}
