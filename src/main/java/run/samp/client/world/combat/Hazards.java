package run.samp.client.world.combat;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import net.minecraft.world.phys.Vec3;

import org.jspecify.annotations.Nullable;

import run.samp.client.world.People;
import run.samp.client.world.Physics;
import run.samp.client.world.Traffic;
import run.samp.client.world.combat.Ballistics.Kind;

/** What hurts for some time: burning ground, burning people and clouds of gas. The numbers are those of gta_sa.exe. */
final class Hazards {
	/** One who can be hurt; the kind is null for the own player. */
	record Target(@Nullable Kind kind, int id, People.Person person, Vec3 feet) {
	}

	interface Harm {
		void hurt(Target target, int owner, float raw, int weapon);
	}

	/** Raw damage of a tick on fire: half a point for every fiftieth of a second. */
	private static final float BURN = 1.25f;
	private static final int BURN_TICKS = 47;
	private static final int FIRE_TICKS = 140;
	private static final double FIRE_REACH = 1.2;
	/** Bottles leave a middle fire and some around it. */
	private static final int FIRES = 5;
	private static final double FIRE_SPREAD = 1.3;
	private static final int GAS_TICKS = 350;
	private static final double GAS_REACH = 6;
	/** A tenth of the frames of the original, at thirty a second, does harm. */
	private static final double GAS_CHANCE = 0.15;
	private static final double JET_WIDTH = 0.7;

	private static final class Spot {
		final Vec3 at;
		final int owner;
		int left;

		Spot(Vec3 at, int owner, int left) {
			this.at = at;
			this.owner = owner;
			this.left = left;
		}
	}

	private final Ballistics ballistics;
	private final Physics physics;
	private final Traffic traffic;
	private final Effects effects;
	private final Harm harm;
	private final List<Spot> fires = new ArrayList<>();
	private final List<Spot> gas = new ArrayList<>();
	private final Map<People.Person, Spot> burning = new HashMap<>();

	Hazards(Ballistics ballistics, Physics physics, Traffic traffic, Effects effects, Harm harm) {
		this.ballistics = ballistics;
		this.physics = physics;
		this.traffic = traffic;
		this.effects = effects;
		this.harm = harm;
	}

	/** The ground burns where a bottle has broken. */
	void ignite(Vec3 at, int owner) {
		for (int i = 0; i < FIRES; i++) {
			double angle = i * 2 * Math.PI / (FIRES - 1);
			Vec3 spot = i == 0 ? at : at.add(Math.cos(angle) * FIRE_SPREAD, 0, Math.sin(angle) * FIRE_SPREAD);
			double floor = physics.floor(spot.x, spot.z, spot.y + 1);
			fires.add(new Spot(Double.isNaN(floor) || spot.y - floor > 3 ? spot : new Vec3(spot.x, floor, spot.z), owner, FIRE_TICKS));
		}
	}

	void gas(Vec3 at, int owner) {
		gas.add(new Spot(at, owner, GAS_TICKS));
	}

	/** One tick of a flamethrower, a spray can or an extinguisher; the target who holds it is left out. */
	void jet(int weapon, int owner, People.Person holder, Vec3 from, Vec3 way, double range, int damage, List<Target> targets) {
		Vec3 to = from.add(way.scale(range));
		to = from.lerp(to, ballistics.wall(from, to));
		effects.jet(weapon, from, way, from.distanceTo(to));
		for (Target target : targets) {
			if (target.person == holder || away(from, to, target.feet.add(0, 1, 0)) > JET_WIDTH) {
				continue;
			}
			if (weapon == Guns.FLAMETHROWER) {
				burning.putIfAbsent(target.person, new Spot(target.feet, owner, BURN_TICKS));
			} else {
				harm.hurt(target, owner, damage, weapon);
			}
			if (weapon == Guns.EXTINGUISHER) {
				burning.remove(target.person);
			}
		}
		if (weapon == Guns.EXTINGUISHER) {
			Vec3 end = to;
			fires.removeIf(fire -> away(from, end, fire.at) < FIRE_REACH);
		} else if (weapon == Guns.FLAMETHROWER) {
			for (Traffic.Vehicle vehicle : List.copyOf(traffic.all())) {
				if (vehicle != traffic.ridden() && away(from, to, vehicle.centre(1)) < 2.5) {
					traffic.hit(vehicle, vehicle.centre(1), BURN, true);
				}
			}
		}
	}

	/** Distance from a point to a piece of a line. */
	private static double away(Vec3 from, Vec3 to, Vec3 point) {
		Vec3 way = to.subtract(from);
		double along = way.lengthSqr() < 1e-6 ? 0 : Math.clamp(point.subtract(from).dot(way) / way.lengthSqr(), 0.0, 1.0);
		return from.add(way.scale(along)).distanceTo(point);
	}

	void tick(List<Target> targets) {
		each(fires, fire -> {
			effects.fire(fire.at);
			for (Target target : targets) {
				if (target.feet.distanceTo(fire.at) < FIRE_REACH && !wet(target.feet)) {
					burning.putIfAbsent(target.person, new Spot(target.feet, fire.owner, BURN_TICKS));
				}
			}
			for (Traffic.Vehicle vehicle : List.copyOf(traffic.all())) {
				if (vehicle.centre(1).distanceTo(fire.at) < 2) {
					traffic.hit(vehicle, fire.at, BURN, true);
				}
			}
		});
		each(gas, cloud -> {
			effects.gas(cloud.at, GAS_REACH / 2);
			if (Math.random() >= GAS_CHANCE) {
				return;
			}
			for (Target target : targets) {
				Vec3 way = target.feet.subtract(cloud.at);
				if (Math.abs(way.x) < GAS_REACH && Math.abs(way.y) < GAS_REACH && Math.abs(way.z) < GAS_REACH) {
					harm.hurt(target, cloud.owner, 1, Guns.TEARGAS);
				}
			}
		});
		burning.keySet().removeIf(person -> targets.stream().noneMatch(target -> target.person == person));
		for (Target target : targets) {
			Spot fire = burning.get(target.person);
			if (fire == null) {
				continue;
			}
			if (--fire.left <= 0 || wet(target.feet)) {
				burning.remove(target.person);
				continue;
			}
			effects.fire(target.feet.add(0, 0.8, 0));
			harm.hurt(target, fire.owner, BURN, Guns.FLAMETHROWER);
		}
	}

	private static void each(List<Spot> spots, Consumer<Spot> action) {
		for (Iterator<Spot> all = spots.iterator(); all.hasNext();) {
			Spot spot = all.next();
			action.accept(spot);
			if (--spot.left <= 0) {
				all.remove();
			}
		}
	}

	private boolean wet(Vec3 feet) {
		return physics.water(feet.x, feet.z) > feet.y + 0.5;
	}

	/** The own player gets a new life. */
	void quench(People.Person person) {
		burning.remove(person);
	}

	void clear() {
		fires.clear();
		gas.clear();
		burning.clear();
	}
}
