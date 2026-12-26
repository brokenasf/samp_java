package run.samp.client.session;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.Vec3;

import org.jspecify.annotations.Nullable;

import run.samp.client.world.Acting;
import run.samp.client.world.Physics;
import run.samp.client.world.Traffic;
import run.samp.gta.anim.Animation;
import run.samp.gta.vehicle.Seating;

/** Getting into a vehicle and out of it takes the way to the door and the time of the original animations. */
final class Boarding {
	enum Stage {
		NONE, WALKING, LIFTING, OPENING, SITTING_DOWN, LEAVING, CLIMBING_OUT, ROLLING
	}

	/** The original gives up the way to the door after three seconds. */
	private static final int WALK_TICKS = 60;
	private static final double DOOR_REACH = 0.7;
	/** The last steps to the exact place, metres in a tick. */
	private static final double STEP = 0.2;
	private static final int LEAVE_TICKS = 6;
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
	private Seating.@Nullable Way way;
	private @Nullable Animation clip;
	/** Ticks since the clip has begun. */
	private int played;
	/** Where the clips begin on the ground, and the heading of the body in all of them. */
	private Vec3 base = Vec3.ZERO;
	private float yaw;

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
		return stage == Stage.LIFTING || stage == Stage.OPENING || stage == Stage.SITTING_DOWN || stage == Stage.CLIMBING_OUT || stage == Stage.ROLLING;
	}

	/** Special action of the way in, 3, and of the way out, 4; 0 without one. CPed::GetVehicleTransitionTaskState and HasLeaveCarTask. */
	int action() {
		return switch (stage) {
			case WALKING, LIFTING, OPENING, SITTING_DOWN -> 3;
			case CLIMBING_OUT, ROLLING -> 4;
			default -> 0;
		};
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
		if (walking()) {
			Minecraft.getInstance().options.keyUp.setDown(false);
		}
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
			case LIFTING -> {
				face(player);
				if (--ticks <= 0) {
					acting.stop();
					stage = Stage.WALKING;
					ticks = WALK_TICKS;
				}
			}
			case OPENING -> {
				face(player);
				if (--ticks <= 0) {
					stage = Stage.SITTING_DOWN;
					play(acting, way.in());
				}
			}
			case CLIMBING_OUT, ROLLING -> {
				face(player);
				if (--ticks <= 0) {
					acting.stop();
					cancel();
				}
			}
			case SITTING_DOWN -> {
				face(player);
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
		yaw = from.yaw();
		if (jump) {
			stage = Stage.ROLLING;
			play(acting, acting.animations().find("ped", left() ? "car_rollout_lhs" : "car_rollout_rhs"));
			ticks = ROLL_TICKS;
		} else {
			stage = Stage.CLIMBING_OUT;
			play(acting, way.out());
		}
		return null;
	}

	/** Where somebody stands who has climbed out of the vehicle; null for those who jump. */
	@Nullable Vec3 beside(Acting acting, Traffic.Vehicle from) {
		way = traffic.way(acting.animations(), from, seat);
		if (jump) {
			return null;
		}
		base = traffic.door(from, seat, way.out().root(0));
		return base;
	}

	private void play(Acting acting, Animation next) {
		clip = next;
		played = 0;
		ticks = Math.max(1, Math.round(next.duration * 20));
		acting.perform(next);
	}

	private void face(LocalPlayer player) {
		played++;
		player.setYBodyRot(yaw);
	}

	/** The way of this tick for a body that a clip carries, along the ground. */
	Vec3 way(LocalPlayer player) {
		if (clip == null || stage == Stage.LIFTING) {
			return Vec3.ZERO;
		}
		Vec3 left = on(clip.root(played / 20f)).subtract(player.position());
		boolean sliding = stage == Stage.OPENING && left.length() > STEP;
		return sliding ? left.normalize().scale(STEP) : left;
	}

	/** A point of a clip in the world. */
	private Vec3 on(float[] root) {
		return base.add(new Vec3(-root[0], 0, root[1]).yRot((float) -Math.toRadians(yaw)));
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
		way = traffic.way(acting.animations(), vehicle, seat);
		yaw = vehicle.yaw();
		base = traffic.door(vehicle, seat, way.in().root(way.in().duration));
		Animation first = taken && !vehicle.type.seating.saddle() ? acting.animations().find("ped", left() ? "car_pullout_lhs" : "car_pullout_rhs")
				: way.open() == null ? way.in() : way.open();
		Vec3 way = on(first.root(0)).subtract(player.position());
		if (way.horizontalDistance() < DOOR_REACH) {
			client.options.keyUp.setDown(false);
			player.setDeltaMovement(Vec3.ZERO);
			player.setYRot(yaw);
			if (vehicle.lies()) {
				stage = Stage.LIFTING;
				play(acting, acting.animations().find("ped", left() ? "bike_pickupl" : "bike_pickupr"));
				traffic.raise(vehicle, ticks);
				return;
			}
			stage = first == this.way.in() ? Stage.SITTING_DOWN : Stage.OPENING;
			traffic.open(vehicle, seat);
			play(acting, first);
			return;
		}
		player.setYRot((float) Math.toDegrees(Math.atan2(-way.x, way.z)));
		client.options.keyUp.setDown(true);
	}
}
