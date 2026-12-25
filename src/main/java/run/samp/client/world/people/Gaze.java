package run.samp.client.world.people;

import java.util.Arrays;

import net.minecraft.world.phys.Vec3;

import run.samp.client.world.Objects;
import run.samp.client.world.People;
import run.samp.client.world.Physics;
import run.samp.client.world.Traffic;
import run.samp.net.raknet.Bits;

/** What the player looks at, for servers that ask: object, vehicle, player and actor. */
public final class Gaze {
	private static final int NOTHING = 0xFFFF;
	private static final double FAR = 40;
	private static final double NEAR = 20;
	private static final double BODY = 0.75;
	private static final double VEHICLE = 1.8;
	private static final int TICKS = 2;

	private final People people;
	private final Traffic traffic;
	private final Objects objects;
	private final Physics physics;
	private int[] told = nothing();
	private boolean wanted;
	private int wait;

	public Gaze(People people, Traffic traffic, Objects objects, Physics physics) {
		this.people = people;
		this.traffic = traffic;
		this.objects = objects;
		this.physics = physics;
	}

	private static int[] nothing() {
		return new int[] {NOTHING, NOTHING, NOTHING, NOTHING};
	}

	public void want(boolean on) {
		wanted = on;
		told = nothing();
	}

	/** Body of the report when the target has changed, otherwise null. */
	public Bits tick(Vec3 eye, Vec3 look) {
		if (!wanted || ++wait < TICKS) {
			return null;
		}
		wait = 0;
		double free = physics.sight(eye, eye.add(look.scale(FAR)));
		double wall = free >= 1 ? FAR : free * FAR;
		int[] seen = nothing();
		seen[0] = objects.under(eye, look, FAR);
		double best = wall;
		for (Traffic.Vehicle vehicle : traffic.all()) {
			double at = vehicle == traffic.ridden() ? NOTHING : along(eye, look, vehicle.centre(1), VEHICLE);
			if (at < best) {
				best = at;
				seen[1] = vehicle.id;
			}
		}
		best = Math.min(wall, NEAR);
		for (People.Person person : people.players()) {
			double at = person.body == null ? NOTHING : along(eye, look, person.body.position().add(0, 1, 0), BODY);
			if (at < best) {
				best = at;
				seen[2] = person.id;
			}
		}
		seen[3] = people.actorAlong(eye, look, Math.min(wall, NEAR), BODY);
		if (Arrays.equals(seen, told)) {
			return null;
		}
		told = seen;
		return new Bits().u16(seen[0]).u16(seen[1]).u16(seen[2]).u16(seen[3]);
	}

	/** Distance along the look to a ball around the point; far away when the look passes by. */
	public static double along(Vec3 eye, Vec3 look, Vec3 point, double radius) {
		Vec3 way = point.subtract(eye);
		double at = way.dot(look);
		return at < 0 || way.subtract(look.scale(at)).length() > radius ? NOTHING : at;
	}
}
