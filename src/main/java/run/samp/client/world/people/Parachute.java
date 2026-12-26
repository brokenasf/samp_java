package run.samp.client.world.people;

import java.util.function.IntConsumer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.Vec3;

import org.joml.Quaternionf;
import org.joml.Vector3f;

import run.samp.client.world.Acting;
import run.samp.client.world.People;
import run.samp.client.world.Physics;
import run.samp.client.world.SampPlayer;
import run.samp.client.world.Traffic;
import run.samp.client.world.combat.Combat;
import run.samp.gta.map.Transform;
import run.samp.gta.vehicle.VehicleModel.Kind;

/**
 * The parachute of the own player. SA-MP leaves it to the script of the game, player_parachute.scm in the script.img of samp.saa, which its
 * main.scm starts at 0xC7D7 for everybody with weapon 46; the numbers are those of the script and of main.scm at 0xDAAB. The script works
 * once in a frame, here in a fiftieth of a second.
 */
public final class Parachute {
	private enum Phase {
		/** 0, 1 and 3 of the script; LANDED are 4 with the canopy still falling together. */
		NONE, FALLING, GLIDING, LANDED
	}

	/** What the script shows while the keys are held: 1 to 5 of its variable 15. */
	private enum Way {
		AHEAD, RIGHT, LEFT, BACK, FORWARD
	}

	public static final int WEAPON = 46;
	private static final String LIBRARY = "parachute";
	private static final double STEP = 1 / 50.0;
	private static final double TICK = 1 / 20.0;
	/** Metres per second downwards and metres over the ground from which a fall becomes a flight. */
	private static final double FAST = -10;
	private static final double HIGH = 20;
	private static final double TERMINAL = -30;
	/** Nobody survives a landing from such a fall, and one with such a canopy ends in it, on the belly or in a run. */
	private static final double DEADLY = -20;
	private static final double HARD = -10;
	private static final double ROUGH = -4;
	private static final double STANDS = -0.1;
	/** Speed ahead in the free fall, and how much of the difference is made up in a step. */
	private static final double DASH = 32;
	private static final double GRIP = 0.01;
	private static final double GLIDE = 5;
	private static final double SINK = -5;
	private static final double BRAKE = -1.5;
	/** Degrees that the body leans at most; it gets a twentieth of the rest in a step, and the turn is a part of the lean. */
	private static final double LEAN = 128 / 4.267;
	private static final double EASE = 20;
	private static final double TURN_FALLING = 5;
	private static final double TURN_GLIDING = 15;
	/** Milliseconds: the lean goes away, then the canopy grows, and the sound of its opening. */
	private static final int LEVELS = 500;
	private static final int UNFOLDS = 500;
	private static final int CRACK = 1100;
	private static final int TUMBLE = 700;
	private static final int RUNS = 1000;
	private static final int SETTLES = 100;
	/** A step of gravity in metres per second for the attribute of Minecraft, 0.05 for the 0.008 of the game. */
	private static final double GRAVITY = 0.008 / 0.05 * 50;
	/** CPhysical::ApplyAirResistance, 0x544CFE, with the 0.4 / 70 of a ped from 0x5E82B8; speeds are for a fiftieth of a second. */
	private static final double AIR = 0.4 / 70 / 50;
	private static final double WET = 0.5;
	/** CPlayerInfo, 0x56EB84: whoever is higher than this over the ground in an aircraft gets a parachute for the next five seconds. */
	private static final double ALOFT = 50;
	private static final int LASTING = 100;

	private final People people;
	private final Physics physics;
	private final Traffic traffic;
	private final Combat combat;
	private final IntConsumer sounds;
	private Phase phase = Phase.NONE;
	/** Degrees as the game counts them. */
	private double heading;
	private double roll;
	private double pitch;
	/** Real speed in game axes, metres per second, and the vertical one that the script wants. */
	private double vx;
	private double vy;
	private double vz;
	private double sink;
	private double wantedX;
	private double wantedY;
	private double fastest;
	/** Lean and speeds at the moment of the opening. */
	private double rollThen;
	private double pitchThen;
	private double dash;
	private double fall;
	/** Milliseconds since the opening or the landing. */
	private double time;
	private double rest;
	private boolean unfolding;
	private boolean ripped;
	private boolean cracked;
	private Way way = Way.AHEAD;
	/** The body gets up after this many milliseconds, or never. */
	private int rises;
	private boolean crushed;
	private float harm;
	private int granted;

	public Parachute(People people, Physics physics, Traffic traffic, Combat combat, IntConsumer sounds) {
		this.people = people;
		this.physics = physics;
		this.traffic = traffic;
		this.combat = combat;
		this.sounds = sounds;
	}

	private Acting acting() {
		return people.own.acting;
	}

	private Canopy canopy() {
		return people.own.canopy;
	}

	/** The script moves the body: free fall or the canopy. */
	public boolean flying() {
		return phase == Phase.FALLING || phase == Phase.GLIDING;
	}

	/** Test hook. */
	public boolean gliding() {
		return phase == Phase.GLIDING && !unfolding;
	}

	/** Leaves the fall to the ordinary body; the weapon stays when it has not been opened. */
	public void cancel() {
		if (phase == Phase.GLIDING || phase == Phase.LANDED) {
			spend();
		}
		end();
	}

	private void end() {
		phase = Phase.NONE;
		acting().tilt = null;
	}

	/** 0x1668 of the script: the canopy and the weapon are gone. */
	private void spend() {
		canopy().clear();
		combat.arsenal.remove(WEAPON);
	}

	/** The key of the vehicle doors cuts off an open canopy. */
	public void cut(LocalPlayer player, OwnPlayer body) {
		if (gliding() && !ripped) {
			acting().stop();
			spend();
			end();
			body.push(player, speed().scale(TICK));
		}
	}

	private Vec3 speed() {
		return new Vec3(vx, vz, -vy);
	}

	// ---------- aircraft ----------

	/** Every tick: remembers how high the aircraft around the player is. */
	public void ride() {
		Traffic.Vehicle own = traffic.ridden();
		if (own == null || own.type.kind != Kind.HELI && own.type.kind != Kind.PLANE) {
			return;
		}
		if (--granted <= 0) {
			Vec3 at = own.centre(1);
			granted = at.y - ground(at) > ALOFT ? LASTING : 0;
		}
	}

	/** The player gets out: 0x56EC40. */
	public void leave() {
		if (granted > 0) {
			granted = 0;
			combat.parachute();
		}
	}

	private double ground(Vec3 at) {
		double floor = physics.floor(at.x, at.z, at.y);
		return Double.isNaN(floor) ? 0 : floor;
	}

	// ---------- flight ----------

	/** The way of this tick. */
	public Vec3 way(LocalPlayer player, OwnPlayer body, boolean controllable) {
		double before = heading;
		double gravity = player.getAttributeValue(Attributes.GRAVITY) * GRAVITY;
		for (rest += TICK; rest > STEP / 2 && flying(); rest -= STEP) {
			step(player, controllable);
			if (flying()) {
				vz -= gravity;
				double left = 1 - AIR * Math.sqrt(vx * vx + vy * vy + vz * vz);
				vx *= left;
				vy *= left;
				vz *= left;
			}
		}
		body.turned(SampPlayer.yaw((float) heading));
		// The camera of the game stays behind the body.
		player.setYRot(player.getYRot() - (float) (heading - before));
		acting().tilt = flying() ? new Quaternionf().rotateX((float) Math.toRadians(pitch)).rotateY((float) Math.toRadians(roll)) : null;
		if (!flying()) {
			return Vec3.ZERO;
		}
		Vec3 wanted = speed().scale(TICK);
		Vec3 real = physics.move(player.position(), player.getBbHeight(), wanted, false);
		if (real.y > wanted.y + 1e-6) {
			harm = OwnPlayer.harm(-vz / 50, Math.hypot(vx, vy) / 50);
			vz = 0;
		}
		if (real.x != wanted.x || real.z != wanted.z) {
			vx = real.x / TICK;
			vy = -real.z / TICK;
			// The box that the script moves with the body, para_collision, is no wider than the body itself.
			if (gliding() && !ripped) {
				ripped = true;
				canopy().play("para_rip_loop_o", true);
			}
		}
		return real;
	}

	private boolean wet(LocalPlayer player) {
		return physics.water(player.getX(), player.getZ()) - player.getY() > WET;
	}

	private void step(LocalPlayer player, boolean controllable) {
		Options keys = Minecraft.getInstance().options;
		boolean free = controllable && Minecraft.getInstance().gui.screen() == null;
		int across = free ? (keys.keyRight.isDown() ? 1 : 0) - (keys.keyLeft.isDown() ? 1 : 0) : 0;
		int along = free ? (keys.keyDown.isDown() ? 1 : 0) - (keys.keyUp.isDown() ? 1 : 0) : 0;
		if (phase == Phase.FALLING) {
			fall(player, across, along, free && keys.keyAttack.isDown());
		} else {
			glide(player, across, along);
		}
		double x = Math.toRadians(heading);
		if (phase == Phase.GLIDING) {
			double ahead = !unfolding ? GLIDE : dash - (dash - GLIDE) * canopy().unfolded();
			if (!ripped && (!unfolding || time >= LEVELS)) {
				wantedX = -Math.sin(x) * ahead;
				wantedY = Math.cos(x) * ahead;
			}
			vx = wantedX;
			vy = wantedY;
			vz = sink;
		}
	}

	private void turn(int across, double part) {
		roll += (across * LEAN - roll) / EASE;
		heading -= roll / part;
		heading = heading > 180 ? heading - 360 : heading < -180 ? heading + 360 : heading;
	}

	private void fall(LocalPlayer player, int across, int along, boolean opens) {
		if (acting().quiet()) {
			acting().task("ped", "fall_skydive", 1, true, false, false, false, -1);
		}
		turn(across, TURN_FALLING);
		pitch += (along * LEAN - pitch) / EASE;
		vz = Math.max(vz, TERMINAL);
		fastest = Math.max(TERMINAL, Math.min(fastest, vz));
		boolean wet = wet(player);
		if (vz > fastest || wet) {
			crushed = !wet && fastest < DEADLY;
			acting().task("ped", "fall_skydive", 1, true, false, false, false, SETTLES);
			end();
			return;
		}
		double x = Math.toRadians(heading);
		double ahead = -pitch / 30 * DASH;
		vx += (-Math.sin(x) * ahead - vx) * GRIP;
		vy += (Math.cos(x) * ahead - vy) * GRIP;
		Way next = way(across, along);
		if (next != way) {
			way = next;
			acting().task(LIBRARY, switch (next) {
				case RIGHT -> "fall_skydive_r";
				case LEFT -> "fall_skydive_l";
				case FORWARD -> "fall_skydive_accel";
				default -> "fall_skydive";
			}, 1, true, false, false, true, -2);
		}
		if (opens) {
			acting().task(LIBRARY, "para_open", 8, false, false, false, true, -2);
			phase = Phase.GLIDING;
			time = 0;
			unfolding = true;
			ripped = false;
			cracked = false;
			rollThen = roll;
			pitchThen = pitch;
			dash = ahead;
			fall = vz;
			sink = vz;
			wantedX = vx;
			wantedY = vy;
		}
	}

	private static Way way(int across, int along) {
		return across != 0 && along == 0 ? across > 0 ? Way.RIGHT : Way.LEFT : along > 0 ? Way.BACK : along < 0 ? Way.FORWARD : Way.AHEAD;
	}

	private void glide(LocalPlayer player, int across, int along) {
		time += STEP * 1000;
		if (!cracked && time > CRACK) {
			cracked = true;
			sounds.accept(1039);
		}
		if (unfolding) {
			double left = Math.max(0, 1 - time / LEVELS);
			roll = rollThen * left;
			pitch = pitchThen * left;
			if (left == 0 && !canopy().open()) {
				canopy().open(UNFOLDS);
			}
			double part = canopy().open() ? canopy().unfolded() : 0;
			sink = fall - (fall - SINK) * part;
			unfolding = part < 1;
		} else if (!ripped) {
			steer(across, along);
		}
		if (wet(player)) {
			acting().task(LIBRARY, "para_land_water", 8, true, true, false, false, RUNS);
			spend();
			end();
		} else if (vz > STANDS) {
			land(player);
		}
	}

	private void steer(int across, int along) {
		turn(across, TURN_GLIDING);
		Way next = way(across, along);
		sink += ((next == Way.BACK ? BRAKE : SINK) - sink) / EASE;
		// Flying straight is the same clip with and without the key ahead.
		if (next != way && !(next == Way.AHEAD && way == Way.FORWARD)) {
			way = next;
			String clip = switch (next) {
				case RIGHT -> "para_steerr";
				case LEFT -> "para_steerl";
				case BACK -> "para_decel";
				default -> "para_float";
			};
			acting().task(LIBRARY, clip, 1, true, false, false, true, -2);
			canopy().play(clip + "_o", true);
		}
	}

	private void land(LocalPlayer player) {
		acting().tilt = null;
		canopy().drop(new Transform().angles(0, 0, (float) heading)
				.position((float) player.getX(), (float) -player.getZ(), (float) (player.getY() + SampPlayer.CENTRE)));
		time = 0;
		rises = 0;
		phase = Phase.LANDED;
		if (sink < HARD) {
			crushed = true;
		} else if (sink < ROUGH) {
			acting().task("ped", "fall_front", 20, false, false, false, true, TUMBLE);
			rises = TUMBLE;
		} else {
			acting().task("ped", "run_player", 8, true, true, false, false, RUNS);
		}
	}

	/** After the body has moved: begins and ends the flight; the health that the ground has taken. */
	public float tick(LocalPlayer player, OwnPlayer body, boolean free) {
		if (phase == Phase.NONE && free && combat.arsenal.has(WEAPON)) {
			begin(player, body);
		} else if (phase != Phase.NONE && !combat.arsenal.has(WEAPON)) {
			// The server has taken it away.
			boolean flew = flying();
			acting().stop();
			spend();
			end();
			if (flew) {
				body.push(player, speed().scale(TICK));
			}
		} else if (phase == Phase.LANDED) {
			time += TICK * 1000;
			if (rises > 0 && time >= rises) {
				rises = 0;
				acting().task("ped", "getup_front", 8, false, true, false, false, -2);
			}
			if (canopy().lies()) {
				spend();
				end();
			}
		}
		float taken = harm;
		harm = 0;
		return taken;
	}

	private void begin(LocalPlayer player, OwnPlayer body) {
		float[] v = body.velocity();
		Vec3 middle = player.position().add(0, SampPlayer.CENTRE, 0);
		if (player.onGround() || body.flies() || v[2] * 50 >= FAST || wet(player) || middle.y - ground(middle) <= HIGH) {
			return;
		}
		phase = Phase.FALLING;
		combat.arsenal.arm(WEAPON);
		heading = 180 - body.heading();
		roll = 0;
		pitch = 0;
		rest = 0;
		vx = v[0] * 50;
		vy = v[1] * 50;
		vz = v[2] * 50;
		fastest = 0;
		way = Way.AHEAD;
		canopy().prepare();
		acting().task("ped", "fall_skydive", 1, true, false, false, false, -1);
	}

	/** True once when the script lets the player die. */
	public boolean crushed() {
		boolean result = crushed;
		crushed = false;
		return result;
	}

	/** How somebody leans besides the heading, from the rotation in a movement packet: w, x, y, z of the reversed quaternion. */
	public static Quaternionf tilt(float[] rotation) {
		Quaternionf whole = new Quaternionf(-rotation[1], -rotation[2], -rotation[3], rotation[0]);
		Vector3f front = whole.transform(new Vector3f(0, 1, 0));
		return new Quaternionf().rotateZ((float) -Math.atan2(-front.x, front.y)).mul(whole);
	}
}
