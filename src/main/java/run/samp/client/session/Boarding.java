package run.samp.client.session;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.Vec3;

import org.jspecify.annotations.Nullable;

import run.samp.client.world.Acting;
import run.samp.client.world.Physics;
import run.samp.client.world.Traffic;

/** Getting into a vehicle and out of it takes the way to the door and the time of the original animations. */
final class Boarding {
	enum Stage {
		NONE, WALKING, OPENING, SITTING_DOWN, LEAVING, CLIMBING_OUT, ROLLING
	}

	/** The original gives up the way to the door after three seconds. */
	private static final int WALK_TICKS = 60;
	private static final double DOOR_REACH = 0.7;
	private static final double DOOR_SIDE = 0.75;
	private static final int OPEN_TICKS = 22;
	private static final int SIT_TICKS = 20;
	private static final int LEAVE_TICKS = 6;
	private static final int CLIMB_TICKS = 20;
	private static final int ROLL_TICKS = 28;
	/** Kilometres per hour. Slower vehicles are stopped by a driver who leaves, out of faster ones everybody jumps. */
	private static final int STANDING_STILL = 3;
	private static final int JUMP_SPEED = 18;
	/** Share of the speed that a rolling body keeps in every tick. */
	private static final double ROLL = 0.9;
	private static final double GRAVITY = 0.05;

	private final Traffic traffic;
	private Stage stage = Stage.NONE;
	private Traffic.@Nullable Vehicle vehicle;
	private int seat;
	private int ticks;
	private boolean jump;
	/** The keys held at the start do not count as a change of mind. */
	private boolean steady;
	private boolean taken;
	private Vec3 speed = Vec3.ZERO;

	Boarding(Traffic traffic) {
		this.traffic = traffic;
	}

	boolean idle() {
		return stage == Stage.NONE;
	}

	/** On the way to the door. */
	boolean walking() {
		return stage == Stage.WALKING;
	}

	/** The player stands at the door and does not walk. */
	boolean held() {
		return stage == Stage.OPENING || stage == Stage.SITTING_DOWN || stage == Stage.CLIMBING_OUT || stage == Stage.ROLLING;
	}

	/** pull: somebody sits there and is dragged out. */
	void enter(Traffic.Vehicle target, int place, boolean pull) {
		taken = pull;
		vehicle = target;
		seat = place;
		stage = Stage.WALKING;
		ticks = WALK_TICKS;
		steady = false;
	}

	void leave() {
		seat = traffic.seat();
		jump = traffic.ridden().speed() > JUMP_SPEED || traffic.aloft(traffic.ridden());
		stage = Stage.LEAVING;
		ticks = LEAVE_TICKS;
	}

	void cancel() {
		stage = Stage.NONE;
		vehicle = null;
	}

	/** One step; true when the player has just taken the seat. Leaving ends with {@link #left}. */
	boolean tick(Minecraft client, LocalPlayer player, Acting acting) {
		if (vehicle != null && traffic.vehicle(vehicle.id) != vehicle) {
			acting.stop();
			cancel();
		}
		switch (stage) {
			case WALKING -> walk(client, player, acting);
			case OPENING -> {
				if (--ticks <= 0) {
					stage = Stage.SITTING_DOWN;
					ticks = SIT_TICKS;
					acting.perform("ped", left() ? "car_getin_lhs" : "car_getin_rhs");
				}
			}
			case CLIMBING_OUT, ROLLING -> {
				if (--ticks <= 0) {
					acting.stop();
					cancel();
				}
			}
			case SITTING_DOWN -> {
				if (--ticks <= 0) {
					acting.stop();
					traffic.sit(vehicle, seat);
					cancel();
					return true;
				}
			}
			default -> {
			}
		}
		return false;
	}

	/** True once, when the door is open; a slow vehicle has to stop first. */
	boolean left(Traffic.Vehicle own) {
		if (stage != Stage.LEAVING || !jump && own.speed() > STANDING_STILL || --ticks > 0) {
			return false;
		}
		speed = jump ? own.velocity() : Vec3.ZERO;
		cancel();
		return true;
	}

	/** The player is outside now; returns the speed of somebody who falls out of an aircraft, otherwise null. */
	@Nullable Vec3 out(Acting acting, Traffic.Vehicle from) {
		if (jump && traffic.aloft(from)) {
			return speed;
		}
		stage = jump ? Stage.ROLLING : Stage.CLIMBING_OUT;
		ticks = jump ? ROLL_TICKS : CLIMB_TICKS;
		acting.perform("ped", (jump ? "car_rollout_" : "car_getout_") + (left() ? "lhs" : "rhs"));
		return null;
	}

	/** A clip of getting in or out goes on. */
	boolean climbing() {
		return stage != Stage.NONE && stage != Stage.LEAVING;
	}

	boolean rolling() {
		return stage == Stage.ROLLING;
	}

	/** Way of this tick for a body that rolls over the ground after a jump. */
	Vec3 roll(LocalPlayer player, Physics physics) {
		speed = new Vec3(speed.x * ROLL, speed.y - GRAVITY, speed.z * ROLL);
		Vec3 way = physics.move(player.position(), player.getBbHeight(), speed, true);
		speed = new Vec3(way.x, Math.min(0, way.y), way.z);
		return way;
	}

	/** The driver brakes in order to get out. */
	boolean leaving() {
		return stage == Stage.LEAVING && !jump;
	}

	private boolean left() {
		return seat == 0 || seat == 2;
	}

	private void walk(Minecraft client, LocalPlayer player, Acting acting) {
		boolean steering = client.options.keyDown.isDown() || client.options.keyLeft.isDown() || client.options.keyRight.isDown();
		steady |= !steering;
		boolean changedMind = steady && steering;
		if (--ticks <= 0 || changedMind || client.gui.screen() != null) {
			client.options.keyUp.setDown(false);
			cancel();
			return;
		}
		Vec3 door = traffic.door(vehicle, seat, DOOR_SIDE);
		Vec3 way = door.subtract(player.position());
		if (way.horizontalDistance() < DOOR_REACH) {
			client.options.keyUp.setDown(false);
			player.setDeltaMovement(Vec3.ZERO);
			player.setYRot(vehicle.yaw() + (left() ? 90 : -90));
			stage = Stage.OPENING;
			ticks = OPEN_TICKS;
			traffic.open(vehicle, seat);
			acting.perform("ped", (taken ? "car_pullout_" : "car_open_") + (left() ? "lhs" : "rhs"));
			return;
		}
		player.setYRot((float) Math.toDegrees(Math.atan2(-way.x, way.z)));
		client.options.keyUp.setDown(true);
	}
}
