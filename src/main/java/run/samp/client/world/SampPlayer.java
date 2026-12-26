package run.samp.client.world;

import java.util.UUID;

import com.mojang.authlib.GameProfile;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.phys.Vec3;

import org.jspecify.annotations.Nullable;

import run.samp.client.Samp;
import run.samp.client.session.Session;
import run.samp.client.world.people.Footsteps;
import run.samp.client.world.people.Gait;
import run.samp.client.world.people.Pain;
import run.samp.client.world.people.Steps;
import run.samp.net.message.Messages;
import run.samp.gta.vehicle.VehicleModel;

/** A SA-MP player or actor shown with the Minecraft player model. */
public final class SampPlayer extends RemotePlayer {
	/** The game reports the middle of the body; Minecraft stands on its feet. */
	public static final double CENTRE = 1.0;
	/** Speeds on the wire are metres per fiftieth of a second. */
	public static final double WIRE_SPEED = 50 / 20.0;
	public static final int TICKS = 20;
	private static final double SEEN = 300;
	/** Farther than this from the reported place, along the ground and in height, the body jumps there. */
	private static final double FAR = 2;
	private static final double HIGH = 1;
	/** Share of the error corrected in a tick: a tenth of it for every fiftieth of a second. */
	private static final double CORRECTION = 0.1 * WIRE_SPEED;
	/** Somebody who climbs is put from place to place, and the clip makes up for it at once. */
	private static final double SHIFTED = 0.5;
	/** Jumps shorter than this are drawn as a quick slide. */
	private static final double BLINK = 6;
	/** A moving ped reports itself twice a second at least; without news it stops. */
	private static final int LOST = 20;
	/** The original marks a player as away after three silent seconds. */
	private static final int AWAY = 60;
	private static final float SLOPE = 0.02f;
	private static final double STANDING = 0.35;
	/** Time for the skin to be painted before the body is shown without it. */
	private static final int PATIENCE = 20;
	private static final double SEATED_SCALE = 0.72;
	private static final double SADDLE_SCALE = 0.85;
	/** From the hips to the top of the hair at full size, and the air above. */
	private static final double UPPER = 1.2;
	private static final double AIR = 0.03;
	/** How far the head turns away from the body, in degrees. */
	private static final float NECK = 70;
	/** A camera farther behind does not turn the head at all. */
	private static final float BEHIND = 120;
	private static final int KEY_FIRE = 4;
	private static final int KEY_SPRINT = 8;
	private static final int KEY_JUMP = 32;
	private static final int ACTION_DUCK = 1;
	private static final int ACTION_JETPACK = 2;
	private static int nextId = -1_000_000;

	private final People people;
	final People.Person owner;
	private final Steps steps = new Steps();
	private final Footsteps.Trace trace = new Footsteps.Trace();
	private Vec3 target;
	private Vec3 speed = Vec3.ZERO;
	private float heading;
	private boolean seated;
	private @Nullable Vec3 gaze;
	private Messages.@Nullable Foot last;
	private int silence;
	private int age;
	/** Ticks without a vertical speed. */
	private int level;

	SampPlayer(ClientLevel level, People people, People.Person owner, float[] position, float angle) {
		super(level, new GameProfile(UUID.randomUUID(), profileName(owner.name)));
		this.people = people;
		this.owner = owner;
		setId(nextId--);
		target = feet(position);
		heading = yaw(angle);
		snapTo(target, heading, 0);
		setOldPosAndRot();
		setYBodyRot(heading);
		setYHeadRot(heading);
		setNoGravity(true);
	}

	/** Profiles accept at most sixteen characters. */
	private static String profileName(String name) {
		return name.length() > 16 ? name.substring(0, 16) : name;
	}

	public static Vec3 feet(float[] position) {
		return new Vec3(position[0], position[2] - CENTRE, -position[1]);
	}

	/** Degrees counter-clockwise from north to Minecraft yaw. */
	public static float yaw(float angle) {
		return Mth.wrapDegrees(180 - angle);
	}

	public static float yaw(float[] quaternion) {
		return yaw((float) Math.toDegrees(-2 * Math.atan2(quaternion[3], quaternion[0])));
	}

	/** Falls over as Minecraft players do; the server takes the body away or moves it. */
	void die() {
		setHealth(0);
	}

	/** The direction of the camera, which the head follows. */
	void look(float[] front) {
		gaze = new Vec3(front[0], front[2], -front[1]);
	}

	/** Size of a body on a seat: under a roof the head has to fit, on a saddle the feet have to reach the pegs. */
	static double seated(VehicleModel type, int place) {
		return type.seating.saddle() ? SADDLE_SCALE : Math.min(SEATED_SCALE, (type.room(place) - AIR) / UPPER);
	}

	/** Bodies in vehicles are smaller, or they would not fit under the roof. */
	public static void shrink(LivingEntity body, Traffic.@Nullable Vehicle vehicle, int place) {
		AttributeInstance scale = body.getAttribute(Attributes.SCALE);
		double wanted = vehicle == null ? 1 : seated(vehicle.type, place);
		if (scale.getBaseValue() != wanted) {
			scale.setBaseValue(wanted);
		}
	}

	/** Puts the body to a place at once. */
	void place(float[] position) {
		target = feet(position);
		speed = Vec3.ZERO;
		jump();
	}

	void turn(float yaw) {
		heading = yaw;
	}

	/** Any packet about this player has come. */
	void heard() {
		silence = 0;
		if (getHealth() <= 0) {
			makePoofParticles();
			setHealth(getMaxHealth());
			deathTime = 0;
		}
	}

	/** True when the player has not been heard of for a while. */
	public boolean away() {
		return silence > AWAY;
	}

	void foot(Messages.Foot foot) {
		heard();
		if (seated) {
			seated = false;
			shrink(this, null, 0);
			target = feet(foot.position());
			jump();
		}
		if (last != null && foot.health() + foot.armour() < last.health() + last.armour()) {
			Pain.show(this, null);
		}
		last = foot;
		target = feet(foot.position());
		float[] v = foot.velocity();
		speed = new Vec3(v[0], v[2], -v[1]).scale(WIRE_SPEED);
		heading = yaw(foot.rotation());
		if ((foot.keys() & KEY_FIRE) != 0 && !isSwinging()) {
			swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, false);
		}
	}

	/** Keeps the body on a vehicle seat. */
	void ride(Traffic traffic, Traffic.Vehicle vehicle, int place) {
		target = traffic.seat(vehicle, place);
		heading = vehicle.yaw();
		seated = true;
		last = null;
		shrink(this, vehicle, place);
	}

	/** On a seat. Minecraft must not take the body for a passenger: it leaves those to their vehicles and does not tick them. */
	public boolean sits() {
		return seated;
	}

	/** Vehicles of the game are no entities, so a seated body has nothing above it; vanilla would look for that under the crosshair. */
	@Override
	public Entity getRootVehicle() {
		return seated ? this : super.getRootVehicle();
	}

	private void jump() {
		boolean blink = position().distanceToSqr(target) > BLINK * BLINK || owner.acting.climbs();
		setPos(target);
		if (blink) {
			setOldPosAndRot();
		}
	}

	/**
	 * Moves with the reported speed and a part of the error, as the original does. The reported place goes on with the same speed, so
	 * that rare packets do not hold the body back.
	 */
	private void drift() {
		Vec3 error = target.subtract(position());
		boolean climbs = owner.acting.climbs() && error.length() > SHIFTED;
		if (Math.abs(error.x) > FAR || Math.abs(error.z) > FAR || Math.abs(error.y) > HIGH || climbs) {
			jump();
			return;
		}
		if (++silence > LOST) {
			speed = Vec3.ZERO;
			target = last == null ? target : feet(last.position());
		}
		Vec3 next = position().add(speed).add(error.scale(CORRECTION));
		if (speed.y < -SLOPE && last != null) {
			double floor = people.physics.floor(next.x, next.z, Math.max(getY(), next.y) + CENTRE, next.y);
			if (!Double.isNaN(floor)) {
				next = new Vec3(next.x, floor, next.z);
				speed = speed.with(Direction.Axis.Y, 0);
			}
		}
		target = target.add(speed);
		setPos(next);
	}

	@Override
	public void tick() {
		age++;
		Vec3 surface = last == null ? null : people.surface(last.surface(), last.offset());
		if (surface != null) {
			silence++;
			target = surface.subtract(0, CENTRE, 0);
			setPos(target);
		} else if (seated) {
			silence++;
			setPos(target);
		} else {
			drift();
		}
		float turn = Mth.wrapDegrees(heading - getYRot()) * 0.5f;
		setYRot(getYRot() + turn);
		float head = 0;
		float up = 0;
		if (gaze != null) {
			float aside = Mth.wrapDegrees((float) Math.toDegrees(Math.atan2(-gaze.x, gaze.z)) - getYRot());
			head = Math.abs(aside) > BEHIND ? 0 : Math.clamp(aside, -NECK, NECK);
			up = (float) -Math.toDegrees(Math.atan2(gaze.y, gaze.horizontalDistance()));
		}
		setYHeadRot(getYHeadRot() + Mth.wrapDegrees(getYRot() + head - getYHeadRot()) * 0.5f);
		setXRot(getXRot() + (up - getXRot()) * 0.5f);
		step(surface != null);
		super.tick();
	}

	/** Chooses the legs for this tick. */
	private void step(boolean carried) {
		if (last == null || seated) {
			owner.acting.move(steps.next(0, 0, true, false, false, Double.NaN));
			people.footsteps.tick(this, null, trace);
			return;
		}
		boolean silent = silence > LOST;
		level = Math.abs(speed.y) < SLOPE && (last.keys() & KEY_JUMP) == 0 ? level + 1 : 0;
		// The top of a jump is level for one tick only.
		boolean grounded = carried || level > 1
				|| !Double.isNaN(people.physics.floor(getX(), getZ(), getY() + STANDING, getY() - STANDING))
				&& speed.y < SLOPE * 5;
		setOnGround(grounded);
		Gait gait = last.action() == ACTION_JETPACK ? Gait.HOVER
				: steps.next(silent || carried && still() ? 0 : speed.horizontalDistance() * TICKS, speed.y * TICKS, grounded, last.action() == ACTION_DUCK,
						(last.keys() & KEY_SPRINT) != 0, people.physics.water(getX(), getZ()) - getY());
		owner.acting.move(gait);
		people.footsteps.tick(this, owner.acting.busy() ? null : gait, trace);
	}

	/** On a moving surface the speed includes that of the surface, and only the keys tell whether the ped walks. */
	private boolean still() {
		return last.leftRight() == 0 && last.upDown() == 0;
	}

	/** A new body waits for its skin instead of flashing in the one of Minecraft. */
	/** The server decides who is near; Minecraft would hide a body after some sixty metres. */
	@Override
	public boolean shouldRenderAtSqrDistance(double distance) {
		return distance < SEEN * SEEN;
	}

	@Override
	public boolean shouldRender(double x, double y, double z) {
		Session session = Samp.session();
		return (age > PATIENCE || session == null || session.skin(this) != null) && super.shouldRender(x, y, z);
	}

	/** Names are drawn by {@link run.samp.client.ui.NameTags}. */
	@Override
	public boolean shouldShowName() {
		return false;
	}
}
