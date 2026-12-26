package run.samp.client.world.people;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.Vec3;

import org.joml.Vector3d;
import org.jspecify.annotations.Nullable;

import run.samp.client.world.Acting;
import run.samp.client.world.Physics;
import run.samp.client.world.SampPlayer;
import run.samp.gta.anim.Animation;
import run.samp.gta.vehicle.Saddle;

/**
 * The own player flies off a bike, lies and gets up: CTaskComplexFallAndGetUp, 0x6786C0. The throw itself takes no health, the ground does,
 * by the rule of 0x5E2DEC.
 */
public final class Thrown {
	/** Metres per tick for one per step of the original. */
	private static final double TICK = 2.5;
	private static final double GRAVITY = 0.05;
	/** Speeds for a step at which the ground hurts, from which the harm is counted, and that kills. */
	private static final double FLAT = 0.33;
	private static final double HARMLESS = 0.25;
	private static final double DEADLY = 0.6;
	private static final double DEATH = 500;
	private static final double SHARE = 0.33;
	/** Part of the speed that is left after a tick of sliding over the ground. */
	private static final double SLIDES = 0.85;
	private static final double RESTS = 0.05;
	/** Nobody falls for longer than this many ticks. */
	private static final int LONGEST = 400;
	private static final double LIFT = 0.5;
	private static final int LIES = 14;

	private final Physics physics;
	private boolean active;
	private boolean landed;
	private boolean rising;
	private Vec3 speed = Vec3.ZERO;
	private float yaw;
	private float harm;
	private @Nullable Animation up;
	private int left;
	private int ticks;

	public Thrown(Physics physics) {
		this.physics = physics;
	}

	public boolean active() {
		return active;
	}

	/** On the back after a fall of more than twenty metres in a second, 0x67CE21; it lies for another 0.7 seconds. */
	public void crash(LocalPlayer player, Acting acting, float heading) {
		active = true;
		landed = true;
		rising = false;
		harm = 0;
		ticks = 0;
		yaw = heading;
		speed = Vec3.ZERO;
		Animation fall = acting.animations().find("ped", "ko_skid_back");
		up = acting.animations().find("ped", "getup_front");
		left = Math.round(fall.duration * 20) + LIES;
		acting.perform(fall);
	}

	/** Off the saddle; the body is still where it sat. */
	public void begin(LocalPlayer player, Acting acting, Saddle.Toss toss, float heading) {
		active = true;
		landed = false;
		rising = false;
		harm = 0;
		ticks = 0;
		yaw = heading;
		Vector3d v = toss.speed();
		speed = new Vec3(v.x, v.z, -v.y).scale(TICK);
		String name = clip(toss.side());
		Animation fall = acting.animations().find("ped", name);
		up = acting.animations().find("ped", name.equals("ko_skid_back") ? "getup_front" : "getup");
		left = Math.max(1, Math.round(fall.duration * 20));
		acting.perform(fall);
		player.setPos(player.position().add(0, LIFT, 0));
		player.setOnGround(false);
	}

	/** 0x5DEF60 and 0x4B06D0: the clip goes by the side on which the obstacle is. */
	private static String clip(@Nullable Vector3d side) {
		if (side == null) {
			return "bike_fallr";
		}
		if (Math.abs(side.y) >= Math.abs(side.x)) {
			return side.y >= 0 ? "ko_skid_back" : "ko_skid_front";
		}
		return side.x < 0 ? "kd_right" : "kd_left";
	}

	/** One tick; the health that the ground has taken. */
	public float tick(LocalPlayer player, Acting acting) {
		if (!active) {
			return 0;
		}
		player.setYBodyRot(yaw);
		left--;
		boolean wet = physics.water(player.getX(), player.getZ()) - player.getY() > Steps.SWIM_DEPTH;
		if (wet || ++ticks > LONGEST) {
			end(acting);
		} else if (left <= 0 && landed && !rising && speed.horizontalDistance() < RESTS && up != null) {
			rising = true;
			left = Math.max(1, Math.round(up.duration * 20));
			acting.perform(up);
		} else if (left <= 0 && rising) {
			end(acting);
		}
		float taken = harm;
		harm = 0;
		return taken;
	}

	private void end(Acting acting) {
		acting.stop();
		active = false;
	}

	/** Something else has happened to the player. */
	public void cancel(Acting acting) {
		if (active) {
			end(acting);
		}
	}

	/** The way of this tick. */
	public Vec3 way(LocalPlayer player) {
		speed = speed.add(0, -GRAVITY, 0);
		Vec3 way = physics.move(player.position(), player.getBbHeight(), speed, landed);
		boolean ground = speed.y < 0 && way.y > speed.y + 1e-6;
		if (ground && !landed) {
			harm = harm(speed.horizontalDistance() / TICK, -speed.y / TICK);
		}
		landed = ground;
		double keep = ground ? SLIDES : 1;
		speed = new Vec3(way.x * keep, ground ? 0 : speed.y > 0 ? Math.min(speed.y, way.y) : speed.y, way.z * keep);
		return way;
	}

	private static float harm(double flat, double down) {
		if (flat <= FLAT && down <= HARMLESS) {
			return 0;
		}
		double raw = down > DEADLY ? DEATH : Math.max(0, down - HARMLESS) * 400 + Math.max(0, flat - HARMLESS) * 100;
		return (float) (raw * SHARE);
	}
}
