package run.samp.client.world.props;

import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.jspecify.annotations.Nullable;

import run.samp.client.render.Cracks;
import run.samp.client.world.SampObject;
import run.samp.gta.map.Collision;
import run.samp.gta.map.GtaMap.Placement;
import run.samp.gta.map.Matter;
import run.samp.gta.map.Transform;
import run.samp.gta.vehicle.Around.Answer;
import run.samp.gta.vehicle.Around;
import run.samp.gta.vehicle.Thing;

/** One lamp post, fence, box or bin that has met a vehicle, a bullet or a blast: CObject::ObjectDamage, 0x5A0D90. */
final class Prop implements Around.Stand {
	enum Stage {
		STANDS, MOVES, LIES, GONE
	}

	/** Damage of one blow that breaks a thing, 0x5A0EE3, and the least that is felt, 0x548DA5. */
	private static final double BREAKS = 150;
	private static final double FELT = 20;
	/** 0x59F94B. */
	private static final double HEALTH = 1000;
	/** Ten seconds in ticks: the length of the effect water_hydrant. */
	private static final int SPOUT = 200;
	private static final int HYDRANT = 1211;
	/** A fallen lamp post is in nobody's way, 0x59FFC6. */
	private static final double DOWN = 0.66;

	private final Props props;
	final Placement placement;
	/** The object of the server, or null for a part of the map. */
	final @Nullable SampObject object;
	final Matter matter;
	final Collision collision;
	final Thing body;
	Stage stage = Stage.STANDS;
	private double health = HEALTH;
	private boolean changed;
	private boolean exploded;
	/** Broken off as a whole: it falls past everything but the ground. */
	private boolean ghostly;
	int spout;
	int age;
	/** What is seen of a thing that has left its place. */
	SampObject.@Nullable Custom shown;
	/** The skin with the cracks. */
	SampObject.@Nullable Custom cracks;
	/** Largest part of the limit that a window has borne. */
	private double strained;
	final Vector3d from = new Vector3d();
	final Quaterniond fromTurn = new Quaterniond();
	private final Transform pose = new Transform();
	/** Where the server had put the object: another place means that it has moved it. */
	private final float[] home = new float[12];

	Prop(Props props, Placement placement, @Nullable SampObject object, Matter matter, Collision collision) {
		this.props = props;
		this.placement = placement;
		this.object = object;
		this.matter = matter;
		this.collision = collision;
		body = new Thing(matter, collision);
		Transform t = placement.transform;
		System.arraycopy(t.m, 0, home, 0, 9);
		home[9] = t.x;
		home[10] = t.y;
		home[11] = t.z;
		body.start(new Vector3d(t.x, t.y, t.z), new Quaterniond().setFromNormalized(new org.joml.Matrix3d(t.m[0], t.m[1], t.m[2], t.m[3], t.m[4], t.m[5],
				t.m[6], t.m[7], t.m[8])), new Vector3d(), new Vector3d());
		begin();
	}

	void begin() {
		from.set(body.place);
		fromTurn.set(body.turn());
	}

	/** The server has moved the object since. */
	boolean displaced() {
		Transform t = placement.transform;
		for (int i = 0; i < 9; i++) {
			if (t.m[i] != home[i]) {
				return true;
			}
		}
		return t.x != home[9] || t.y != home[10] || t.z != home[11];
	}

	/** Vehicles touch it. */
	boolean solid() {
		return stage == Stage.STANDS || (stage == Stage.MOVES || stage == Stage.LIES) && !ghostly && !(matter.kind() == Matter.POST && body.upright() < DOWN);
	}

	Transform pose() {
		if (stage == Stage.STANDS) {
			return placement.transform;
		}
		return put(pose, body.place, body.turn());
	}

	static Transform put(Transform t, Vector3d at, Quaterniond turn) {
		return t.quaternion((float) turn.x, (float) turn.y, (float) turn.z, (float) turn.w).position((float) at.x, (float) at.y, (float) at.z);
	}

	Around.Other other() {
		Around.Other other = body.other();
		other.stand = stage == Stage.STANDS ? this : null;
		other.feels = this;
		return other;
	}

	@Override
	public double limit() {
		return matter.uproot();
	}

	@Override
	public double reply() {
		return 1 / (2 * Math.max(0.01, matter.harm()));
	}

	@Override
	public Answer struck(double force, double felt, Vector3d point, Vector3d normal) {
		if (matter.effect() != 0 && felt > FELT) {
			hurt(felt, point, normal, force * reply());
			if (stage != Stage.STANDS) {
				return Answer.GONE;
			}
		}
		if (!matter.loose() || force <= matter.uproot()) {
			if (placement.model.glass() && matter.loose()) {
				strained = Math.max(strained, force / matter.uproot());
			}
			return Answer.STANDS;
		}
		if (placement.model.glass()) {
			shatter(new Vector3d(normal).negate(), true);
			return Answer.GONE;
		}
		loosen();
		return Answer.LOOSE;
	}

	@Override
	public boolean bumped(double force, Vector3d point, Vector3d normal) {
		if (matter.effect() != 0 && force > FELT) {
			hurt(force, point, normal, 0);
		}
		return stage != Stage.GONE;
	}

	/** force: what the thing takes over from the blow when it falls as a whole. */
	void hurt(double damage, Vector3d point, Vector3d normal, double force) {
		if (stage == Stage.GONE) {
			return;
		}
		double felt = damage * matter.harm();
		health = Math.max(0, health - felt);
		if (matter.effect() == 0 || felt <= BREAKS && health > 0) {
			return;
		}
		Vector3d away = new Vector3d(normal).negate();
		switch (matter.effect()) {
			case 1 -> change();
			case 20 -> shatter(away, true);
			case 21 -> {
				if (changed) {
					shatter(away, true);
				} else {
					change();
				}
			}
			default -> {
				boolean splinters = felt >= matter.smash() * BREAKS;
				if (matter.kind() == Matter.POST && !splinters && stage == Stage.STANDS) {
					topple(point, away.mul(force));
				} else if (!ghostly) {
					shatter(away, splinters);
				}
			}
		}
		if (matter.explodes()) {
			detonate();
		}
	}

	void detonate() {
		if (!exploded) {
			exploded = true;
			props.explode(this);
		}
	}

	/** Takes another look. */
	private void change() {
		if (!changed) {
			changed = true;
			if (shown == null) {
				props.hide(this);
				show();
			}
			if (stage == Stage.STANDS) {
				props.keep(this);
			}
		}
	}

	/** Stage of the cracks from 0 to 9, or -1: the health it has lost so far, for a window without any the part of its limit. */
	int crack() {
		double part = matter.effect() != 0 ? 1 - health / HEALTH : strained;
		return stage == Stage.GONE || ghostly || part <= 0 ? -1 : (int) Math.clamp(part * Cracks.STAGES, 0, Cracks.STAGES - 1);
	}

	private void show() {
		shown = props.copy(this);
		put(shown.transform, body.place, body.turn());
	}

	/** Nothing holds it any longer. */
	void loosen() {
		if (stage != Stage.STANDS) {
			return;
		}
		props.release(this);
		if (shown == null) {
			props.hide(this);
			show();
		}
		stage = Stage.MOVES;
		if (placement.model.id() == HYDRANT) {
			spout = SPOUT;
		}
	}

	private void topple(Vector3d point, Vector3d push) {
		ghostly = true;
		loosen();
		double[] v = matter.breaking();
		body.velocity.set(v[0] + either(), v[1] + either(), v[2] + either());
		body.hit(push, point);
		props.crash(this);
	}

	private double either() {
		return (Math.random() * 2 - 1) * matter.spread();
	}

	private void shatter(Vector3d away, boolean splinters) {
		props.burst(this, away, splinters);
		if (stage == Stage.STANDS) {
			props.release(this);
		}
		if (shown == null) {
			props.hide(this);
		}
		shown = null;
		stage = Stage.GONE;
	}

	/** Falls out of the world. */
	void lose() {
		shown = null;
		stage = Stage.GONE;
	}

	/** Not as it was built. */
	boolean touched() {
		return stage != Stage.STANDS || changed;
	}
}
