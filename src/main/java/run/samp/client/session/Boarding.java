package run.samp.client.session;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.Vec3;

import org.jspecify.annotations.Nullable;

import run.samp.client.world.Acting;
import run.samp.client.world.Traffic;

/** Getting into a vehicle and out of it takes the way to the door and the time of the original animations. */
final class Boarding {
	enum Stage {
		NONE, WALKING, OPENING, SITTING_DOWN, LEAVING
	}

	/** The original gives up the way to the door after three seconds. */
	private static final int WALK_TICKS = 60;
	private static final double DOOR_REACH = 0.7;
	private static final double DOOR_SIDE = 0.75;
	private static final int OPEN_TICKS = 22;
	private static final int SIT_TICKS = 20;
	private static final int LEAVE_TICKS = 23;
	private static final int STANDING_STILL = 3;

	private final Traffic traffic;
	private Stage stage = Stage.NONE;
	private Traffic.@Nullable Vehicle vehicle;
	private int seat;
	private int ticks;

	Boarding(Traffic traffic) {
		this.traffic = traffic;
	}

	boolean idle() {
		return stage == Stage.NONE;
	}

	/** The player stands at the door and does not walk. */
	boolean held() {
		return stage == Stage.OPENING || stage == Stage.SITTING_DOWN;
	}

	void enter(Traffic.Vehicle target, int place) {
		vehicle = target;
		seat = place;
		stage = Stage.WALKING;
		ticks = WALK_TICKS;
	}

	void leave() {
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

	/** True once, when the player has climbed out; a moving vehicle has to stop first. */
	boolean left(Traffic.Vehicle own) {
		if (stage != Stage.LEAVING || own.speed() > STANDING_STILL || --ticks > 0) {
			return false;
		}
		cancel();
		return true;
	}

	boolean leaving() {
		return stage == Stage.LEAVING;
	}

	private boolean left() {
		return seat == 0 || seat == 2;
	}

	private void walk(Minecraft client, LocalPlayer player, Acting acting) {
		boolean changedMind = client.options.keyDown.isDown() || client.options.keyLeft.isDown() || client.options.keyRight.isDown();
		if (--ticks <= 0 || changedMind || client.gui.screen() != null) {
			cancel();
			return;
		}
		Vec3 door = traffic.door(vehicle, seat, DOOR_SIDE);
		Vec3 way = door.subtract(player.position());
		if (way.horizontalDistance() < DOOR_REACH) {
			player.setDeltaMovement(Vec3.ZERO);
			player.setYRot(vehicle.yaw() + (left() ? 90 : -90));
			stage = Stage.OPENING;
			ticks = OPEN_TICKS;
			traffic.open(vehicle, seat);
			acting.perform("ped", left() ? "car_open_lhs" : "car_open_rhs");
			return;
		}
		player.setYRot((float) Math.toDegrees(Math.atan2(-way.x, way.z)));
		client.options.keyUp.setDown(true);
	}
}
