package run.samp.client.world;

import java.util.HashSet;
import java.util.Set;

import org.jspecify.annotations.Nullable;

import run.samp.gta.map.GtaMap.Placement;
import run.samp.gta.map.Transform;

/** Gates that the server has shut on the car of this player. Such a gate would hold the car from inside, so it lets the car go until they are apart. */
final class Caught {
	/** A car that only leans on a gate is not caught: metres from the sides, and from the floor for lifts under the car. */
	private static final float INSIDE = 0.4f;
	private static final double NEAR = 60;

	private final Physics physics;
	private final Objects objects;
	private final Set<Placement> moved = new HashSet<>();
	private final Set<Placement> caught = new HashSet<>();

	Caught(Physics physics, Objects objects) {
		this.physics = physics;
		this.objects = objects;
	}

	void tick(Traffic.@Nullable Vehicle car) {
		Set<Placement> now = new HashSet<>();
		Set<Placement> still = new HashSet<>();
		if (car != null) {
			float[] at = car.position();
			Transform place = car.transform();
			objects.all().forEach((id, object) -> {
				Placement gate = object.placement;
				if (Math.hypot(gate.transform.x - at[0], gate.transform.y - at[1]) > NEAR) {
					return;
				}
				boolean moves = objects.moving(id);
				if (moves) {
					now.add(gate);
				}
				// The last step of a movement lies between two ticks.
				if ((moves || moved.contains(gate) || caught.contains(gate)) && physics.crosses(gate, place, car.type.low, car.type.high, INSIDE)) {
					still.add(gate);
				}
			});
		}
		caught.stream().filter(gate -> !still.contains(gate)).forEach(gate -> physics.press(gate, false));
		still.forEach(gate -> physics.press(gate, true));
		caught.clear();
		caught.addAll(still);
		moved.clear();
		moved.addAll(now);
	}

	void clear() {
		caught.forEach(gate -> physics.press(gate, false));
		caught.clear();
		moved.clear();
	}
}
