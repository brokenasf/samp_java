package run.samp.client.world.combat;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.phys.Vec3;

import org.jspecify.annotations.Nullable;

import run.samp.client.world.People;
import run.samp.client.world.Traffic;
import run.samp.gta.vehicle.VehicleModel.Kind;

/**
 * Grenades, bottles, charges and rockets on their way, as CProjectileInfo and CPhysical of the original move them. Lengths are metres and
 * speeds are metres in a fiftieth of a second, the unit of time of the game.
 */
final class Projectiles {
	/** Owner is a player number of the protocol. */
	interface Fuse {
		void burn(Vec3 at, int weapon, int owner);
	}

	/** Fiftieths of a second in a tick, which is done in steps. */
	private static final double TICK = 2.5;
	private static final int STEPS = 2;
	private static final double GRAVITY = 0.008;
	/** Part of the speed that is left after a fiftieth: data/object.dat. */
	private static final double AIR = 0.99;
	/** Speed of a throw without any swing, and what a full swing adds; 0x737E02. */
	private static final double THROW = 0.15;
	private static final double SWING = 0.22;
	private static final double WEAK = 0.2;
	private static final double LIFT = 0.4;
	private static final double BOUNCE = 0.5;
	/** Charges stick to the ground, and so does a shell that has nearly stopped. */
	private static final double DULL = 0.03;
	private static final double SLOW = 0.05;
	/** How much of a blow into a wall slows the shell along it. */
	private static final double RUB = 0.5;
	private static final double SKIN = 0.02;
	private static final double PROBE = 0.05;
	private static final int FUSE = 2000;
	/** The shell itself lies for twenty seconds, but the cloud begins here. */
	private static final int GAS_FUSE = 2500;
	/** Nearer to its owner a bottle does not break; the square of the distance. */
	private static final double SAFE = 2;

	private static final double ROCKET = 0.4;
	private static final double THRUST = 0.008;
	private static final int ROCKET_LIFE = 3000;
	private static final double HOMING = 0.2;
	private static final int HOMING_LIFE = 10_000;
	/** Of the own rocket and of those of the others. */
	private static final double HOMING_THRUST = 0.0117;
	private static final double OTHER_THRUST = 0.009;
	/** A fast target is chased harder. */
	private static final double FAST = 0.8;
	private static final double CHASE = 1.2;
	private static final double LEAD = 50;
	private static final double COAST = 100;
	/** Aeroplanes are followed by the own rockets in another way. */
	private static final double PLANE_LEAD = 1.5;
	private static final double PLANE_THRUST = 0.15;
	private static final double PLANE_AIR = 0.95;
	private static final double LIMIT = 9.9;

	private static final class Shell {
		final int weapon;
		final int owner;
		final People.Person thrower;
		final boolean own;
		Vec3 at;
		Vec3 speed;
		Vec3 front;
		double bounce;
		int age;
		/** Followed by a homing rocket. */
		Traffic.@Nullable Vehicle target;

		Shell(int weapon, int owner, People.Person thrower, boolean own, Vec3 at, Vec3 front, Vec3 speed) {
			this.weapon = weapon;
			this.owner = owner;
			this.thrower = thrower;
			this.own = own;
			this.at = at;
			this.front = front;
			this.speed = speed;
			bounce = weapon == Guns.SATCHEL ? DULL : BOUNCE;
		}
	}

	private final Ballistics ballistics;
	private final Effects effects;
	private final Fuse fuse;
	private final List<Shell> shells = new ArrayList<>();

	Projectiles(Ballistics ballistics, Effects effects, Fuse fuse) {
		this.ballistics = ballistics;
		this.effects = effects;
		this.fuse = fuse;
	}

	private static boolean rocket(int weapon) {
		return weapon == Guns.ROCKET || weapon == Guns.HEAT_ROCKET;
	}

	/**
	 * Something leaves the hand. The look up or down means nothing, only the heading and the swing do.
	 *
	 * @param force the swing, from 0 to 1
	 */
	void toss(int weapon, int owner, People.Person thrower, boolean own, Vec3 from, float yaw, double force) {
		double speed = THROW + SWING * force;
		if (weapon == Guns.MOLOTOV) {
			speed = Math.max(WEAK, speed);
		} else if (weapon == Guns.SATCHEL) {
			speed /= 2;
		}
		double lift = weapon == Guns.MOLOTOV ? WEAK * force + LIFT : (force + 1) * LIFT;
		Vec3 front = Vec3.directionFromRotation(0, yaw);
		shells.add(new Shell(weapon, owner, thrower, own, from, front, front.scale(speed).add(0, lift * speed, 0)));
	}

	/** A rocket begins a metre before the barrel; without a target a homing one is a common one. */
	void launch(int weapon, int owner, People.Person thrower, boolean own, Vec3 from, Vec3 way, Traffic.@Nullable Vehicle target) {
		Shell shell = new Shell(weapon, owner, thrower, own, from, way, way.scale(target == null ? ROCKET : HOMING));
		shell.target = target;
		Ballistics.Hit hit = ballistics.cast(from, from.add(way), thrower, null, 0);
		if (hit != null) {
			fuse.burn(hit.point(), weapon, owner);
			return;
		}
		shell.at = from.add(way);
		shells.add(shell);
	}

	void tick() {
		for (Shell shell : List.copyOf(shells)) {
			Vec3 before = shell.at;
			shell.age += 50;
			int life = shell.weapon == Guns.SATCHEL ? Integer.MAX_VALUE : shell.weapon == Guns.TEARGAS ? GAS_FUSE
					: !rocket(shell.weapon) ? FUSE : shell.target == null ? ROCKET_LIFE : HOMING_LIFE;
			boolean burns = shell.age > life;
			for (int i = 0; i < STEPS && !burns; i++) {
				burns = rocket(shell.weapon) ? fly(shell, TICK / STEPS) : fall(shell, TICK / STEPS);
			}
			effects.trail(before, shell.at, rocket(shell.weapon) ? ParticleTypes.SMOKE : null);
			if (burns) {
				shells.remove(shell);
				fuse.burn(shell.at, shell.weapon, shell.owner);
			}
		}
	}

	/** One step of a rocket; true when it has met something. */
	private boolean fly(Shell shell, double time) {
		if (shell.target == null) {
			shell.speed = shell.speed.add(shell.front.scale(THRUST * time));
		} else {
			chase(shell, shell.target, time);
		}
		if (shell.speed.length() > LIMIT) {
			shell.speed = shell.speed.normalize().scale(LIMIT);
		}
		shell.speed = shell.speed.scale(Math.pow(AIR, time));
		return move(shell, time);
	}

	private static void chase(Shell shell, Traffic.Vehicle target, double time) {
		boolean plane = shell.own && target.type.kind == Kind.PLANE;
		Vec3 centre = target.centre(1);
		Vec3 pace = centre.subtract(target.centre(0)).scale(1 / TICK);
		double lead = Math.min(plane ? PLANE_LEAD : LEAD, centre.distanceTo(shell.at));
		Vec3 way = centre.add(pace.scale(lead)).subtract(plane ? shell.at : shell.at.add(shell.speed.scale(COAST)));
		shell.front = shell.speed.normalize();
		double back = way.dot(shell.front);
		if (back < 0) {
			way = way.subtract(shell.front.scale(back));
		}
		double thrust = plane ? PLANE_THRUST : (shell.own ? HOMING_THRUST : OTHER_THRUST) * (pace.length() > FAST ? CHASE : 1);
		shell.speed = shell.speed.scale(plane ? Math.pow(PLANE_AIR, time) : 1).add(way.normalize().scale(thrust * time));
	}

	private boolean move(Shell shell, double time) {
		Vec3 next = shell.at.add(shell.speed.scale(time));
		Ballistics.Hit hit = ballistics.cast(shell.at, next, shell.thrower, null, 0);
		if (!shell.own && hit == null && Ballistics.body(Minecraft.getInstance().player, shell.at, next, 0) != null) {
			return true;
		}
		shell.at = hit == null ? next : hit.point().subtract(shell.speed.normalize().scale(SKIN));
		return hit != null;
	}

	/** One step of a thrown thing; true when a bottle breaks. */
	private boolean fall(Shell shell, double time) {
		shell.speed = shell.speed.add(0, -GRAVITY * time, 0).scale(Math.pow(AIR, time));
		AbstractClientPlayer thrower = shell.own ? Minecraft.getInstance().player : shell.thrower.body;
		boolean safe = thrower != null && thrower.position().add(0, 1, 0).distanceToSqr(shell.at) < SAFE;
		if (shell.weapon == Guns.MOLOTOV && !safe) {
			return move(shell, time);
		}
		Vec3 next = shell.at.add(shell.speed.scale(time));
		double free = shell.speed.lengthSqr() < 1e-8 ? 1 : ballistics.wall(shell.at, next);
		if (free >= 1) {
			shell.at = next;
			return false;
		}
		Vec3 wall = normal(shell.at, next, free);
		double blow = -shell.speed.dot(wall);
		Vec3 along = shell.speed.add(wall.scale(blow));
		double slide = along.length();
		shell.at = shell.at.lerp(next, free).add(wall.scale(SKIN));
		shell.speed = along.scale(slide < 1e-6 ? 0 : Math.max(0, 1 - RUB * blow / slide)).add(wall.scale(blow * shell.bounce));
		if (Math.abs(shell.speed.x) < SLOW && Math.abs(shell.speed.y) < SLOW && Math.abs(shell.speed.z) < SLOW) {
			shell.bounce = DULL;
		}
		return false;
	}

	/** Which way the surface looks that ends a line, felt with two more lines beside it. */
	private Vec3 normal(Vec3 from, Vec3 to, double free) {
		Vec3 way = to.subtract(from).normalize();
		Vec3 beside = way.cross(Math.abs(way.y) > 0.9 ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0)).normalize().scale(PROBE);
		Vec3 above = beside.cross(way);
		Vec3 middle = from.lerp(to, free);
		Vec3 far = middle.add(way.scale(PROBE * 4));
		Vec3 near = middle.subtract(way.scale(PROBE * 4));
		double first = ballistics.wall(near.add(beside), far.add(beside));
		double second = ballistics.wall(near.add(above), far.add(above));
		if (first >= 1 || second >= 1) {
			return way.scale(-1);
		}
		Vec3 a = near.add(beside).lerp(far.add(beside), first).subtract(middle);
		Vec3 b = near.add(above).lerp(far.add(above), second).subtract(middle);
		Vec3 wall = a.cross(b).normalize();
		return wall.dot(way) > 0 ? wall.scale(-1) : wall;
	}

	/** The detonator blows up every charge of its owner. */
	void detonate(int owner) {
		for (Shell shell : List.copyOf(shells)) {
			if (shell.weapon == Guns.SATCHEL && shell.owner == owner) {
				shells.remove(shell);
				fuse.burn(shell.at, shell.weapon, owner);
			}
		}
	}

	void clear() {
		shells.clear();
	}
}
