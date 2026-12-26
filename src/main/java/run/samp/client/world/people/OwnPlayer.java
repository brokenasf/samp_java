package run.samp.client.world.people;

import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.Vec3;

import run.samp.client.world.Acting;
import run.samp.client.world.Objects;
import run.samp.client.world.People;
import run.samp.client.world.Physics;
import run.samp.client.world.SampPlayer;
import run.samp.client.world.Traffic;
import run.samp.gta.map.GtaMap.Placement;
import run.samp.gta.map.Transform;
import run.samp.gta.anim.Walks;
import run.samp.net.raknet.Bits;

/** The body of this player: it walks, jumps, swims and falls with the speeds of the original game. */
public final class OwnPlayer {
	private static final int TICKS = SampPlayer.TICKS;
	/** Metres per second, from the root movement and the length of the clips. */
	/** The stick of the original grows by 0.07 in a fiftieth of a second, 0x688520; 1 is a walk, 2 a run and 3 a sprint. */
	private static final double QUICKEN = 0.07 * SampPlayer.WIRE_SPEED;
	private static final double SNEAK = 3.75;
	private static final double BREAST = 2.32;
	private static final double CRAWL = 2.78;
	private static final double DIVE = 1.67;
	private static final double HOVER = 10;
	/** Least speeds of a jump from a walk, a run and a sprint, and its speed upwards: an impulse of 8.5 for 70 kilograms. */
	private static final double WALK_JUMP = 5;
	private static final double RUN_JUMP = 8.5;
	private static final double SPRINT_JUMP = 11;
	private static final double JUMP = 8.5 / 70 * SampPlayer.WIRE_SPEED;
	/** Speed on the ground, metres per second, for one unit of the movement attribute without air drag. */
	private static final double ATTRIBUTE = 0.98 / (1 - 0.6) * TICKS;
	private static final double VANILLA_SPRINT = 1.3;
	private static final double VANILLA_SNEAK = 0.3;
	/** Depth of the feet of a swimmer at the surface. */
	private static final double FLOAT = 1.35;
	/** CPlayerPed::HandlePlayerBreath, 0x60A8D0: a chest of 1000 empties by 50 in a second under water and fills twice as fast. */
	private static final float BREATH = 1f / 20 / TICKS;
	private static final double WATER_GRIP = 0.25;
	private static final double WATER_LIFT = 0.1;
	private static final double AIR_GRIP = 0.15;
	private static final double HOVER_LIFT = 0.25;
	private static final double TELEPORT = 5;
	/** Speeds of a landing that the harm is counted from, that hurts at all and that kills; the player takes a third of the harm. */
	private static final double HARMLESS = 0.25;
	private static final double HURTING = 0.375;
	private static final double DEADLY = 0.6;
	private static final double DEATH = 500;
	private static final double PLAYER_SHARE = 0.33;
	/** Water above the feet that softens a fall. */
	private static final double WET = 0.5;
	/** The solid copy of a vehicle stands where the vehicle does. */
	private static final double SAME_PLACE = 0.3;
	private static final int TRAM = 569;
	private static final int TRAIN = 570;
	private static final int OBJECTS = 2000;
	/** Ticks in the air after which a moving surface lets go. */
	private static final int HOP = 6;
	private static final float LIMIT = 20_000;
	private static final int JETPACK = 2;
	/** On the way into a vehicle. */
	private static final int BOARDING = 3;
	private static final int DANCE = 5;
	private static final int LAST_DANCE = 8;
	private static final int HANDS_UP = 10;
	private static final int STOP_PHONE = 13;
	private static final int PHONE = 11;
	private static final int BEER = 20;
	private static final int CIGARETTE = 21;
	private static final int WINE = 22;
	private static final int SODA = 23;
	private static final int CUFFED = 24;
	private static final int CARRY = 25;
	private static final int URINATE = 68;
	private static final int SIP = 1250;
	private static final int DEAD_DRUNK = 50_000;
	/** The view starts to sway above this level. */
	private static final int TIPSY = 2000;
	private static final float SWAY = 0.6f;

	private final Minecraft client = Minecraft.getInstance();
	private final People people;
	private final Traffic traffic;
	private final Objects objects;
	private final Physics physics;
	private Steps steps = new Steps();
	private final Footsteps.Trace trace = new Footsteps.Trace();
	private double effort;
	/** Largest and smallest x, then y, of the area the server lets the player walk in. */
	private float[] bounds = {LIMIT, -LIMIT, LIMIT, -LIMIT};
	private int drunk;
	private float breath = 1;
	private int special;
	private Vec3 last = Vec3.ZERO;
	private Vec3 velocity = Vec3.ZERO;
	/** Speed along the ground at the moment of the jump; nothing changes it in the air. */
	private Vec3 flight = Vec3.ZERO;
	private boolean jumpHeld;
	private boolean drinkHeld;
	/** Largest speed downwards since the last contact with the ground. */
	private double drop;
	private int surface;
	private float[] offset = new float[3];
	private Placement carrier;
	private int hop;
	/** Way of the surface in this tick. */
	private Vec3 carried = Vec3.ZERO;
	private int age;

	public OwnPlayer(People people, Traffic traffic, Objects objects, Physics physics) {
		this.people = people;
		this.traffic = traffic;
		this.objects = objects;
		this.physics = physics;
	}

	/** False when the message belongs to someone else. */
	public boolean handle(int id, Bits in) {
		switch (id) {
			case 17 -> bounds = new float[] {in.real(), in.real(), in.real(), in.real()};
			case 35 -> drunk = in.u32();
			case 88 -> special(in.u8());
			default -> {
				return false;
			}
		}
		return true;
	}

	private Acting acting() {
		return people.own.acting;
	}

	private void special(int action) {
		boolean riding = traffic.ridden() != null;
		switch (action) {
			case 0 -> act(0);
			case JETPACK, HANDS_UP, CUFFED, CARRY -> act(action);
			case DANCE, DANCE + 1, DANCE + 2, LAST_DANCE -> {
				special = action;
				acting().dance(action);
			}
			case STOP_PHONE -> {
				if (special == PHONE) {
					act(0);
				}
			}
			case PHONE, BEER, CIGARETTE, WINE, SODA, URINATE -> {
				if (!riding) {
					act(action);
				}
			}
			default -> {
			}
		}
	}

	private void act(int action) {
		special = action;
		acting().special(action);
		people.own.stuff(action);
	}

	private boolean holding() {
		return special >= BEER && special <= SODA;
	}

	/** The key of the vehicle doors ends dances, bottles and the like; true when there was something to end. */
	public boolean cancel() {
		boolean ends = special >= DANCE && special <= HANDS_UP || holding() || special == URINATE;
		if (ends) {
			act(0);
		}
		return ends;
	}

	/** Special action for movement packets. */
	public int action(boolean crouched) {
		return special != 0 ? special : acting().performing() ? BOARDING : crouched ? 1 : 0;
	}

	/** Death ends the effect of the drinks. */
	public void sober() {
		drunk = 0;
	}

	public int drunk() {
		return drunk;
	}

	/** Metres per fiftieth of a second in game axes, as the movement packets want it. */
	public float[] velocity() {
		double scale = 1 / SampPlayer.WIRE_SPEED;
		return new float[] {(float) (velocity.x * scale), (float) (-velocity.z * scale), (float) (velocity.y * scale)};
	}

	/** Vehicle, or object plus 2000, that carries the player; 0 without one. */
	public int surface() {
		return surface;
	}

	public float[] offset() {
		return surface == 0 ? new float[3] : offset;
	}

	/** The body stands somewhere else now. */
	public void placed(Vec3 feet) {
		last = feet;
		drop = 0;
		velocity = Vec3.ZERO;
		flight = Vec3.ZERO;
		surface = 0;
		carrier = null;
		steps = new Steps();
	}

	/** The server throws the player, metres per tick. */
	public void push(LocalPlayer player, Vec3 speed) {
		flight = speed.horizontal();
		drop = 0;
		player.setOnGround(false);
		player.setDeltaMovement(speed);
	}

	/** A new life. */
	public void spawned() {
		act(0);
		drunk = 0;
		breath = 1;
	}

	/** Everything the server has set for the game mode. */
	public void clear() {
		spawned();
		bounds = new float[] {LIMIT, -LIMIT, LIMIT, -LIMIT};
	}

	/** What is left of the breath, from 0 to 1. */
	public float breath() {
		return breath;
	}

	// ---------- before the body moves ----------

	private static void set(LocalPlayer player, Holder<Attribute> attribute, double value) {
		player.getAttribute(attribute).setBaseValue(value);
	}

	/** Where the movement keys point, along the ground; zero without them. */
	private Vec3 wish(LocalPlayer player) {
		Options keys = client.options;
		double forward = (keys.keyUp.isDown() ? 1 : 0) - (keys.keyDown.isDown() ? 1 : 0);
		double left = (keys.keyLeft.isDown() ? 1 : 0) - (keys.keyRight.isDown() ? 1 : 0);
		if (client.gui.screen() != null) {
			return Vec3.ZERO;
		}
		return new Vec3(left, 0, forward).normalize().yRot((float) -Math.toRadians(player.getYRot()));
	}

	private Walks.Style style() {
		return people.style(people.own);
	}

	/** Prepares the speeds of this tick; free: the player walks and nothing holds them. */
	public void before(LocalPlayer player, boolean free, boolean slow) {
		boolean crouched = player.isShiftKeyDown();
		// Minecraft sprints until the player stops, the original as long as the key is held.
		if (slow || !client.options.keySprint.isDown()) {
			player.setSprinting(false);
		}
		double[] pace = style().speeds();
		Vec3 wanted = wish(player);
		effort = wanted.equals(Vec3.ZERO) ? 0 : Math.min(effort + QUICKEN, slow ? 1 : player.isSprinting() ? 3 : 2);
		double upright = effort <= 1 ? pace[0] * effort : pace[(int) Math.ceil(effort) - 2] * (Math.ceil(effort) - effort)
				+ pace[(int) Math.ceil(effort) - 1] * (1 - Math.ceil(effort) + effort);
		double speed = crouched ? SNEAK / VANILLA_SNEAK : player.isSprinting() ? upright / VANILLA_SPRINT : upright;
		set(player, Attributes.MOVEMENT_SPEED, speed / ATTRIBUTE);
		// The view must not change with the speed.
		player.getAbilities().setWalkingSpeed((float) (speed / ATTRIBUTE));
		set(player, Attributes.AIR_DRAG_MODIFIER, 0);
		set(player, Attributes.JUMP_STRENGTH, 0);
		if (!free) {
			return;
		}
		ride(player);
		sip();
		sway(player);
		Vec3 wish = wish(player);
		boolean jump = client.options.keyJump.isDown();
		Vec3 motion = player.getDeltaMovement();
		if (acting().busy()) {
			player.setDeltaMovement(0, motion.y, 0);
		} else if (special == JETPACK) {
			double lift = jump ? HOVER_LIFT : crouched ? -HOVER_LIFT : 0;
			Vec3 next = velocity.lerp(wish.scale(HOVER / TICKS).add(0, lift, 0), AIR_GRIP);
			steer(player, wish, next.x, next.y, next.z);
		} else if (depth(player) > Steps.SWIM_DEPTH) {
			swim(player, wish, jump, crouched);
		} else if (player.onGround()) {
			if (jump && !jumpHeld && !crouched) {
				double flat = Math.max(velocity.horizontalDistance() * TICKS, slow ? WALK_JUMP : player.isSprinting() ? SPRINT_JUMP : RUN_JUMP);
				flight = wish.scale(flat / TICKS);
				// Half of the first tick of gravity makes the jump as high as that of the original.
				steer(player, wish, flight.x, JUMP - player.getAttributeValue(Attributes.GRAVITY) / 2, flight.z);
				player.setOnGround(false);
			}
		} else {
			steer(player, wish, flight.x, motion.y, flight.z);
		}
		jumpHeld = jump;
	}

	/** Sets the speed off the ground, less what the vanilla control in the air is going to add. */
	private static void steer(LocalPlayer player, Vec3 wish, double x, double y, double z) {
		double extra = player.isSprinting() ? 0.98 * 0.026 : 0.98 * 0.02;
		player.setDeltaMovement(x - wish.x * extra, y, z - wish.z * extra);
	}

	private void swim(LocalPlayer player, Vec3 wish, boolean up, boolean down) {
		double depth = depth(player);
		double speed = depth > FLOAT * 2 ? DIVE : player.isSprinting() ? CRAWL : BREAST;
		double lift = down ? -WATER_LIFT : up && depth > FLOAT ? WATER_LIFT : Math.clamp((depth - FLOAT) * WATER_GRIP, -WATER_LIFT, WATER_LIFT);
		Vec3 flat = velocity.horizontal().lerp(wish.scale(speed / TICKS), WATER_GRIP);
		steer(player, wish, flat.x, lift, flat.z);
		flight = flat;
	}

	/** Water above the feet; NaN on land and in the caves of the map far below the sea. */
	private double depth(LocalPlayer player) {
		double depth = physics.water(player.getX(), player.getZ()) - player.getY();
		return depth > 60 ? Double.NaN : depth;
	}

	/** The attack key raises what is in the hand. */
	private void sip() {
		boolean pressed = client.options.keyAttack.isDown();
		if (pressed && !drinkHeld && holding() && acting().quiet()) {
			acting().sip(special == CIGARETTE, false);
			if (special == BEER || special == WINE) {
				drunk = Math.min(DEAD_DRUNK, drunk + SIP);
			}
		}
		drinkHeld = pressed;
	}

	private void sway(LocalPlayer player) {
		if (drunk > TIPSY) {
			float strength = SWAY * Math.min(1, drunk / 12_500f);
			player.setYRot(player.getYRot() + strength * (float) Math.sin(age * 0.11));
			player.setXRot(Math.clamp(player.getXRot() + strength * 0.5f * (float) Math.sin(age * 0.17), -90, 90));
		}
	}

	/** Goes along with the surface. */
	private void ride(LocalPlayer player) {
		if (carrier == null || surface == 0) {
			return;
		}
		Transform t = carrier.transform;
		Vec3 now = new Vec3(t.worldX(offset[0], offset[1], offset[2]), t.worldZ(offset[0], offset[1], offset[2]) - SampPlayer.CENTRE,
				-t.worldY(offset[0], offset[1], offset[2]));
		Vec3 way = now.subtract(player.position());
		if (way.length() < TELEPORT) {
			player.setPos(now);
			last = last.add(way);
			carried = way;
		}
	}

	/** How far the body really moves: over the ground of the game, or where the clip of a server leads it. */
	public Vec3 collide(LocalPlayer player, Vec3 movement) {
		Vec3 wanted = movement;
		if (acting().busy()) {
			float[] travel = acting().travel();
			double yaw = Math.toRadians(player.getYRot());
			wanted = new Vec3(-Math.sin(yaw) * travel[1] - Math.cos(yaw) * travel[0], movement.y, Math.cos(yaw) * travel[1] - Math.sin(yaw) * travel[0]);
		}
		return physics.move(player.position(), player.getBbHeight(), wanted, player.onGround());
	}

	// ---------- after the body has moved ----------

	/** Looks at what the tick has done; returns the damage of a fall. */
	public float after(LocalPlayer player, boolean free) {
		age++;
		drunk = Math.max(0, drunk - 2 - (age & 1));
		Vec3 now = player.position();
		Vec3 way = now.subtract(last);
		last = now;
		boolean teleported = way.length() > TELEPORT;
		way = teleported ? Vec3.ZERO : way;
		velocity = way.add(carried);
		drop = teleported ? 0 : drop;
		carried = Vec3.ZERO;
		if (!free) {
			drop = 0;
			acting().move(steps.next(0, 0, true, false, false, Double.NaN));
			people.footsteps.tick(player, null, trace);
			return 0;
		}
		boolean grounded = player.onGround();
		double depth = depth(player);
		breath = Math.clamp(breath + (depth > FLOAT * 2 ? -BREATH : 2 * BREATH), 0, 1);
		if (grounded) {
			velocity = velocity.with(Direction.Axis.Y, surface == 0 ? 0 : velocity.y);
			flight = way.horizontal();
		} else if (way.horizontalDistance() < flight.length() / 2) {
			flight = way.horizontal();
		}
		stand(now, grounded);
		boolean still = acting().busy();
		steps.pace(style().speeds());
		Gait gait = special == JETPACK ? Gait.HOVER
				: steps.next(still ? 0 : way.horizontalDistance() * TICKS, way.y * TICKS, grounded, player.isShiftKeyDown(), player.isSprinting(), depth);
		acting().move(gait);
		people.footsteps.tick(player, still ? null : gait, trace);
		return fall(grounded, depth, way.horizontalDistance() / SampPlayer.WIRE_SPEED, way.y / SampPlayer.WIRE_SPEED);
	}

	/** The rule of the original for a ped that hits the ground; speeds are in metres per fiftieth of a second. */
	private float fall(boolean grounded, double depth, double flat, double climb) {
		if (special == JETPACK || depth > WET || surface != 0) {
			drop = 0;
			return 0;
		}
		if (!grounded) {
			drop = Math.max(drop, -climb);
			return 0;
		}
		double speed = drop;
		drop = 0;
		if (speed <= HURTING) {
			return 0;
		}
		double harm = speed > DEADLY ? DEATH : (speed - HARMLESS) * 400 + Math.max(0, flat - HARMLESS) * 100;
		return (float) (harm * PLAYER_SHARE);
	}

	/** Finds the moving thing under the feet and the place on it. */
	private void stand(Vec3 feet, boolean grounded) {
		if (!grounded && ++hop < HOP) {
			return;
		}
		hop = grounded ? 0 : hop;
		carrier = grounded ? physics.carrier(feet) : null;
		surface = carrier == null ? 0 : number(carrier);
		if (surface != 0) {
			Transform t = carrier.transform;
			float dx = (float) feet.x - t.x;
			float dy = (float) -feet.z - t.y;
			float dz = (float) (feet.y + SampPlayer.CENTRE) - t.z;
			for (int axis = 0; axis < 3; axis++) {
				offset[axis] = t.m[axis * 3] * dx + t.m[axis * 3 + 1] * dy + t.m[axis * 3 + 2] * dz;
			}
		}
	}

	/** Only driven vehicles, trains and moving objects carry. */
	private int number(Placement placement) {
		for (Traffic.Vehicle vehicle : traffic.all()) {
			Transform t = placement.transform;
			if (vehicle.centre(1).distanceTo(new Vec3(t.x, t.z, -t.y)) < SAME_PLACE) {
				int model = placement.model.id();
				return people.occupied(vehicle, 0) || model == TRAM || model == TRAIN ? vehicle.id : 0;
			}
		}
		int object = objects.find(placement);
		return object > 0 && objects.moving(object) ? object + OBJECTS : 0;
	}

	/** Turns the driven vehicle back into the area of the server; true when it was outside. */
	public boolean confine(Traffic.Vehicle vehicle) {
		return vehicle.confine(bounds);
	}

	/** Pushes the player back into the area of the server; true when they were outside. */
	public boolean confine(LocalPlayer player) {
		double x = player.getX();
		double y = -player.getZ();
		boolean across = x > bounds[0] || x < bounds[1];
		if (!across && y <= bounds[2] && y >= bounds[3]) {
			return false;
		}
		double side = 0.2 * SampPlayer.WIRE_SPEED;
		double lift = 0.1 * SampPlayer.WIRE_SPEED;
		player.setPos(player.position().add(0, 0.04, 0));
		push(player, across ? new Vec3(x > bounds[0] ? -side : side, lift, 0) : new Vec3(0, lift, y > bounds[2] ? side : -side));
		return true;
	}
}
