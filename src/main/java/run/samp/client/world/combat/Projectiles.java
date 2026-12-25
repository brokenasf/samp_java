package run.samp.client.world.combat;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.phys.Vec3;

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
	private static final int ROCKET_TICKS = 70;

	private static final class Shell {
		final int weapon;
		final int owner;
		Vec3 at;
		Vec3 speed;
		int age;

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

	void launch(int weapon, int owner, Vec3 from, Vec3 way) {
		shells.add(new Shell(weapon, owner, from, rocket(weapon) ? way.scale(ROCKET) : way.scale(THROW).add(0, LIFT, 0)));
	}

	void tick() {
		for (Shell shell : List.copyOf(shells)) {
			boolean flies = rocket(shell.weapon);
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
			boolean burns = hit && (flies || shell.weapon == Guns.MOLOTOV) || flies && shell.age >= ROCKET_TICKS
					|| shell.weapon != Guns.SATCHEL && shell.age >= (shell.weapon == Guns.MOLOTOV ? ROCKET_TICKS * 2 : GRENADE_TICKS);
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
