package run.samp.client.world.combat;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.phys.Vec3;

import org.jspecify.annotations.Nullable;

import run.samp.client.world.Traffic;

/** Grenades, bottles and rockets on their way. Speeds are metres per tick. */
final class Projectiles {
	/** Owner is a player number of the protocol. */
	interface Fuse {
		void burn(Vec3 at, int weapon, int owner);
	}

	private static final double THROW = 0.85;
	private static final double LIFT = 0.25;
	private static final double ROCKET = 1.7;
	private static final double GRAVITY = 0.0245;
	private static final double BOUNCE = 0.35;
	private static final int GRENADE_TICKS = 40;
	private static final int GAS_TICKS = 50;
	/** Part of its way that a homing rocket turns to the target every tick, and the distance at which it goes off. */
	private static final double TURN = 0.2;
	private static final double NEAR = 2;
	private static final int ROCKET_TICKS = 70;

	private static final class Shell {
		final int weapon;
		final int owner;
		Vec3 at;
		Vec3 speed;
		int age;
		/** Followed by a homing rocket. */
		Traffic.@Nullable Vehicle target;

		Shell(int weapon, int owner, Vec3 at, Vec3 speed) {
			this.weapon = weapon;
			this.owner = owner;
			this.at = at;
			this.speed = speed;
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

	void launch(int weapon, int owner, Vec3 from, Vec3 way, Traffic.@Nullable Vehicle target) {
		Shell shell = new Shell(weapon, owner, from, rocket(weapon) ? way.scale(ROCKET) : way.scale(THROW).add(0, LIFT, 0));
		shell.target = target;
		shells.add(shell);
	}

	void tick() {
		for (Shell shell : List.copyOf(shells)) {
			boolean flies = rocket(shell.weapon);
			boolean reached = false;
			if (shell.target != null) {
				Vec3 rest = shell.target.centre(1).subtract(shell.at);
				reached = rest.length() < NEAR;
				shell.speed = shell.speed.normalize().lerp(rest.normalize(), TURN).normalize().scale(ROCKET);
			}
			if (!flies) {
				shell.speed = shell.speed.add(0, -GRAVITY, 0);
			}
			Vec3 next = shell.at.add(shell.speed);
			double free = shell.speed.lengthSqr() < 1e-6 ? 1 : ballistics.wall(shell.at, next);
			effects.trail(shell.at, next, flies ? ParticleTypes.SMOKE : null);
			boolean hit = free < 1;
			shell.at = hit ? shell.at.lerp(next, Math.max(0, free - 0.05)) : next;
			if (hit && !flies && shell.weapon != Guns.MOLOTOV) {
				// The wall is not known, so the shell loses its way forward and jumps up a little.
				shell.speed = new Vec3(shell.speed.x * BOUNCE, Math.abs(shell.speed.y) * BOUNCE, shell.speed.z * BOUNCE);
			}
			shell.age++;
			int fuseTicks = shell.weapon == Guns.MOLOTOV ? ROCKET_TICKS * 2 : shell.weapon == Guns.TEARGAS ? GAS_TICKS : GRENADE_TICKS;
			boolean burns = reached || hit && (flies || shell.weapon == Guns.MOLOTOV) || flies && shell.age >= ROCKET_TICKS
					|| shell.weapon != Guns.SATCHEL && !flies && shell.age >= fuseTicks;
			if (burns) {
				shells.remove(shell);
				fuse.burn(shell.at, shell.weapon, shell.owner);
			}
		}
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
