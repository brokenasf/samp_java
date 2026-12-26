package run.samp.client.world.combat;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

import com.mojang.blaze3d.vertex.PoseStack;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.util.Mth;
import net.minecraft.util.Util;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.phys.Vec3;

import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;

import run.samp.client.mixin.GameRendererInvoker;
import run.samp.client.world.Costume;
import run.samp.client.world.Objects;
import run.samp.client.world.People;
import run.samp.client.world.Physics;
import run.samp.client.world.SampObject;
import run.samp.client.world.SampPlayer;
import run.samp.client.world.Traffic;
import run.samp.client.world.combat.Ballistics.Hit;
import run.samp.client.world.combat.Ballistics.Kind;
import run.samp.client.world.props.Props;
import run.samp.client.world.people.Pain;
import run.samp.gta.anim.Animations;
import run.samp.gta.map.GtaMap;
import run.samp.gta.map.Transform;
import run.samp.gta.vehicle.VehicleModel;
import run.samp.net.raknet.Bits;

/** Weapons on foot: aiming, shots and blows of the own player and of the others, and what they do. */
public final class Combat {
	/** What combat needs from the session. */
	public interface Host {
		void send(int id, Bits body);

		/** A bullet packet, which has a channel of its own. */
		void bullet(Bits body);

		void report(Bits body);

		/** Takes damage already scaled for a player. */
		void wound(float damage);

		/** Where the camera is and where it looks. */
		Look look();
	}

	public record Look(Vec3 eye, float yaw, float pitch) {
	}

	/** Why and by whom the own player dies. */
	public record Death(int reason, int killer) {
	}

	private static final int TAKE = 115;
	private static final int ACTOR = 177;
	private static final int BULLET = 206;
	private static final int UNKNOWN = 255;
	private static final int TORSO = 3;
	private static final int HEAD = 9;
	private static final int KEY_FIRE = 4;
	private static final int KEY_AIM = 128;
	/** The second fire button of a vehicle and the two that look aside. */
	private static final int KEY_ACTION = 1;
	private static final int KEY_RIGHT = 64;
	private static final int KEY_LEFT = 256;
	private static final int FALL = 54;
	/** Milliseconds between the shots of a driver. */
	private static final int SIDE_PERIOD = 70;
	/** Bullets of a driver end in a box of this half size, 0x73F2FF. */
	private static final double SIDE_SPREAD = 1.28;
	/** A driver shoots at whoever is this near to the line; every metre of distance counts as a part of a metre, 0x73D720. */
	private static final double SIDE_AIM = 2.5;
	private static final double SIDE_FAR = 0.15;
	/** Players take a third of the damage in weapon.dat. */
	private static final float SCALE = 0.33f;
	private static final int NO_TEAM = 255;
	private static final int DEFAULT_STYLE = 4;
	private static final double RECOIL = 0.04;
	private static final double CALM = 0.96;
	private static final double SWAY = 0.75;
	private static final double SWAY_RANGE = 15;
	private static final double AIM_REACH = 3;
	/** The bullet of a sniper rifle in one frame at thirty a second: 0x73AAC0 and the hook of SA-MP at 0x73AC4B. */
	private static final double SCOPE_REACH = 667;
	/** Vehicles that are no bikes and those inside are hit from farther, 0x73B380. */
	private static final double VEHICLE_REACH = 3;
	private static final float PELLETS = 0.05f;
	private static final double OFFSET_LIMIT = 300;
	private static final double BLOW_REACH = 1.6;
	private static final double BLOW_CONE = 0.5;
	/** Metres ahead of the one who blocks, 0x61C6D2. */
	private static final double BLOCK_FRONT = 0.3;
	/** The crosshair of the original is right of the middle of the screen and above it. */
	public static final float SIGHT_X = 0.53f;
	public static final float SIGHT_Y = 0.4f;
	private static final int CAMERA_FOLLOW = 4;
	private static final int CAMERA_SNIPER = 7;
	private static final int CAMERA_ROCKET = 8;
	private static final int CAMERA_PHOTO = 46;
	private static final int CAMERA_AIM = 53;
	private static final int CAMERA_CAR = 18;
	private static final int CAMERA_LEANING = 55;
	private static final int FULL_ZOOM = 63;
	/** Metres per tick, as the clips of walking with a raised weapon go. */
	private static final double AIM_WALK = 1.85;
	private static final double RUN = 5.7;
	private static final int WHEEL_REST = 4;
	/** The part of the swaying of the view that a raised weapon keeps. */
	private static final float STEADY = 0.2f;
	/** The weapon is nearer to the eyes than an item of Minecraft; with this part of the way it sways as far on the screen. */
	private static final float NEAR = 0.6f;
	/** The hands lag behind a turn of the view by this part of it. */
	private static final float LAG = 0.1f;
	/** Milliseconds between two pushes of the detonator or two rockets. */
	private static final int THROW_TIME = 1000;
	/** A longer swing does not throw farther, 0x62B021. */
	private static final double FULL_SWING = 533;
	/** A homing rocket takes a target that has been in the sight for this long. */
	private static final int LOCK_TIME = 1500;
	/** How far beside the line of sight a target may be: distance over this. */
	private static final double LOCK_CONE = 1.2;
	private static final double LOCK_FAR = 0.1;
	private static final double LOCK_KEPT = 0.25;
	private static final float VEHICLE_BLAST = 1100;
	private static final int CAR_BLAST = 4;
	/** Barrels and the like, 0x5A13A8. */
	private static final int SMALL_BLAST = 9;
	/** Raw damage in the middle of an explosion and its radius by kind. */
	private static final float BLAST = 250;
	private static final int[] BLAST_RADII = {9, 6, 10, 10, 9, 9, 25, 25, 10, 3, 10, 3, 3};

	private final Minecraft client = Minecraft.getInstance();
	private final Animations animations;
	private final People people;
	private final Traffic traffic;
	private final Props props;
	private final Host host;
	private final Guns guns;
	private final Ballistics ballistics;
	private final Effects effects;
	private final Projectiles projectiles;
	private final Hazards hazards;
	public final Arsenal arsenal;
	private final Map<Integer, Fighter> fighters = new HashMap<>();
	private final Fighter self = new Fighter();
	private final InHand inHand = new InHand();
	private int ownId = -1;
	/** 0 when the server does not take hits from the client, 1 and 2 are the two ways to measure offsets. */
	private int compensation;
	/** Bullets of the own team do not hurt the own vehicle. */
	private boolean friendly;
	private boolean active;
	/** The player may use the hands. */
	private boolean able;
	/** A passenger who has leaned out with a weapon. */
	private boolean leaning;
	private boolean driving;
	/** The weapon from before the player took the wheel. */
	private int kept;
	/** Buttons of the vehicle. */
	private int pressed;
	private boolean trigger;
	private boolean aiming;
	/** The key of the aim is held with a weapon that is not raised by it. */
	private boolean targets;
	private double recoil;
	/** Of the weapon that was used last on foot; a passenger keeps it. */
	private int steadiness = 100;
	private long calmed;
	private float zoom = 1;
	/** The weapon of the last tick; a change breaks the shot. */
	private int last;
	/** What the arms and the weapon of this frame have in common; null while they are not seen. */
	private @Nullable Held held;
	private @Nullable Vector3f gap;
	private Death death = new Death(UNKNOWN, Arsenal.NOBODY);

	/** Shaken is what the world is seen through, sway the movement of the hands with everything in them. */
	private record Held(Vector3f grip, float swing, Matrix4f sway, Matrix4f shaken, Vec3 eye) {
	}

	/** Fight of one player; times are in milliseconds. */
	private static final class Fighter {
		int style = DEFAULT_STYLE;
		final Map<Integer, Integer> skills = new HashMap<>();
		/** The earliest moment of the next shot, or zero while the trigger is free. */
		double next;
		/** The trigger has been pulled, the shot has not left yet. */
		boolean pending;
		int step;
		long hitAt;
		long chainAt;
		Guns.@Nullable Blow blow;
		/** Start of a throw, or zero; the swing ends when the key is let go or with the throw. */
		long windup;
		long swing;
		/** What the homing launcher has in its sight, and since when. */
		Traffic.@Nullable Vehicle prey;
		long preyAt;

		int skill(int weapon) {
			return skills.getOrDefault(Guns.skill(weapon), Guns.MASTER);
		}
	}

	public Combat(GtaMap map, Animations animations, Physics physics, Objects objects, People people, Traffic traffic, Props props, Host host) throws IOException {
		this.animations = animations;
		this.people = people;
		this.traffic = traffic;
		this.props = props;
		this.host = host;
		guns = new Guns(map.root);
		ballistics = new Ballistics(map, physics, objects, people, traffic);
		effects = new Effects(map.root);
		projectiles = new Projectiles(ballistics, effects, this::burst);
		hazards = new Hazards(ballistics, physics, traffic, effects, this::burn);
		arsenal = new Arsenal(guns, self::skill);
	}

	/** Start of a game mode. */
	public void begin(int player, int shots, boolean friendlyFire) {
		ownId = player;
		friendly = friendlyFire;
		compensation = shots == 1 || shots == 2 ? shots : 0;
	}

	private static long now() {
		return Util.getMillis();
	}

	// ---------- messages ----------

	/** False when the message belongs to someone else. */
	public boolean handle(int id, Bits in) {
		switch (id) {
			case 22 -> arsenal.give(in.u32(), in.u32());
			case 21 -> arsenal.clear();
			case 67 -> arsenal.arm(in.u32());
			case 145 -> arsenal.ammo(in.u8(), in.u16());
			case 34 -> {
				Fighter fighter = fighter(in.u16());
				int skill = in.u32();
				fighter.skills.put(skill, in.u16());
			}
			case 89 -> fighter(in.u16()).style = in.u8();
			case 79 -> {
				Vec3 at = Ballistics.minecraft(in.vector());
				int kind = in.u32();
				in.real(); // how strongly the camera shakes
				explode(at, kind, Arsenal.NOBODY);
			}
			default -> {
				return false;
			}
		}
		return true;
	}

	private Fighter fighter(int id) {
		return id == ownId ? self : fighters.computeIfAbsent(id, key -> new Fighter());
	}

	/** Weapons of the class, given in the order of the original: the first one ends in the hand. */
	public void spawn(int[] weapons, int[] ammo) {
		arsenal.clear();
		hazards.quench(people.own);
		death = new Death(UNKNOWN, Arsenal.NOBODY);
		for (int i = weapons.length - 1; i >= 0; i--) {
			if (weapons[i] != -1) {
				arsenal.give(weapons[i], ammo[i]);
			}
		}
	}

	/** The next death without another cause is the end of this fall. */
	public void fallen() {
		death = new Death(FALL, Arsenal.NOBODY);
	}

	public Death death() {
		return death;
	}

	// ---------- controls ----------

	/**
	 * Reads the controls before the player moves and keeps Minecraft from using them.
	 *
	 * @param alive a player who cannot move can still be hurt
	 * @param buttons those of {@code Keys.extra}
	 */
	public void control(LocalPlayer player, boolean allowed, boolean alive, int buttons, boolean horn) {
		boolean riding = traffic.ridden() != null;
		boolean wheel = riding && traffic.seat() == 0;
		if (wheel && !driving) {
			kept = arsenal.weapon();
		} else if (!wheel && driving) {
			arsenal.arm(kept);
		}
		driving = wheel;
		if (wheel) {
			arsenal.drive();
		}
		pressed = buttons;
		Options options = client.options;
		for (int i = 0; i < Inventory.getSelectionSize(); i++) {
			while (options.keyHotbarSlots[i].consumeClick()) {
				if (allowed && !riding) {
					arsenal.pick(i);
				}
			}
		}
		int turn = player.getInventory().getSelectedSlot() - WHEEL_REST;
		player.getInventory().setSelectedSlot(WHEEL_REST);
		boolean clicked = drain(options.keyAttack);
		drain(options.keyUse);
		boolean free = allowed && client.gui.screen() == null;
		active = alive;
		able = allowed;
		trigger = free && (options.keyAttack.isDown() || clicked || riding && (buttons & KEY_FIRE) != 0);
		boolean first = options.getCameraType().isFirstPerson();
		int weapon = arsenal.weapon();
		boolean ready = weapon != Guns.FISTS && weapon != Guns.PARACHUTE && arsenal.loaded();
		leaning = alive && riding && !wheel && ready && (leaning || free && horn);
		traffic.lean(leaning);
		aiming = free && !riding && Guns.aimed(weapon) && (options.keyUse.isDown() || first && (trigger || self.pending) && Guns.bullets(weapon));
		targets = free && !riding && !Guns.aimed(weapon) && options.keyUse.isDown();
		if (scoped()) {
			zoom = Math.clamp(zoom * (float) Math.pow(1.25, -turn), 1.5f, 12);
		} else {
			zoom = 4;
			if (turn != 0 && allowed && !riding) {
				arsenal.turn(turn > 0 ? 1 : -1);
			}
		}
		if (aiming) {
			options.keySprint.setDown(false);
			options.keyJump.setDown(false);
			player.setSprinting(false);
			player.setYBodyRot(player.getYRot());
		}
	}

	/** Nobody runs with a raised weapon. */
	public void slow(LocalPlayer player) {
		if (aiming) {
			Guns.Gun gun = arsenal.gun();
			double speed = !gun.aimsWalking() || trigger && !gun.firesWalking() ? 0 : AIM_WALK * gun.speed() / RUN;
			player.getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(player.getAttribute(Attributes.MOVEMENT_SPEED).getBaseValue() * speed);
		}
	}

	private static boolean drain(KeyMapping key) {
		boolean clicked = false;
		while (key.consumeClick()) {
			clicked = true;
		}
		return clicked;
	}

	public boolean aiming() {
		return aiming || leaning;
	}

	/** Whether the player shoots out of a vehicle as a passenger. */
	public boolean leaning() {
		return leaning;
	}

	/** The camera is in the scope of the weapon. */
	public boolean scoped() {
		return aiming && Guns.scoped(arsenal.weapon());
	}

	public float zoom() {
		return scoped() ? zoom : 1;
	}

	/** The hands are needed for something else. */
	public void holster() {
		arsenal.arm(Guns.FISTS);
	}

	/** Somebody who gets out of an aircraft in the air has a parachute, which is in use at once. */
	public void parachute() {
		arsenal.give(Guns.PARACHUTE, 1);
		kept = Guns.PARACHUTE;
	}

	/** Whether a weapon is in the hands of the own player. */
	public boolean armed() {
		return arsenal.weapon() != Guns.FISTS;
	}

	/** Keys of the movement packet that belong to combat. */
	public int keys() {
		if (traffic.ridden() != null) {
			return trigger ? KEY_FIRE : 0;
		}
		return (trigger && arsenal.loaded() ? KEY_FIRE : 0) | (aiming || targets ? KEY_AIM : 0);
	}

	// ---------- the aim packet ----------

	public Look look() {
		return host.look();
	}

	public int cameraMode() {
		return leaning ? CAMERA_LEANING : traffic.ridden() != null ? CAMERA_CAR : !aiming ? CAMERA_FOLLOW : switch (arsenal.weapon()) {
			case Guns.SNIPER -> CAMERA_SNIPER;
			case Guns.ROCKET, Guns.HEAT_ROCKET -> CAMERA_ROCKET;
			case Guns.CAMERA -> CAMERA_PHOTO;
			default -> CAMERA_AIM;
		};
	}

	/** Pitch of the raised weapon: down is positive, the place of the crosshair is taken into account. */
	public float aimHeight() {
		return aiming() ? (float) Math.toRadians(host.look().pitch) - (centred() ? 0 : (float) Math.atan((1 - 2 * SIGHT_Y) * tangent())) : 0;
	}

	/** Zoom in the low bits, then 0 for an empty clip, 1 for the last round, 2 for more and 3 for reloading. */
	public int zoomAndWeapon() {
		// The scale of the original starts at half of its usual field of view.
		int magnification = Math.max(0, (int) ((2 / zoom() - 1) * FULL_ZOOM));
		return magnification & FULL_ZOOM | (arsenal.reloading() ? 3 : Math.min(2, arsenal.clip())) << 6;
	}

	private boolean centred() {
		return client.options.getCameraType().isFirstPerson() || scoped();
	}

	/** Tangent of half the vertical field of view. */
	private double tangent() {
		return Math.tan(Math.toRadians(client.gameRenderer.mainCamera().getFov()) / 2);
	}

	/** Where the crosshair points. */
	private Vec3 sight(Look look) {
		Vec3 front = Vec3.directionFromRotation(look.pitch, look.yaw);
		if (centred()) {
			return front;
		}
		Vec3 up = Vec3.directionFromRotation(look.pitch - 90, look.yaw);
		double tangent = tangent();
		double aspect = client.getWindow().getWidth() / (double) client.getWindow().getHeight();
		return front.add(front.cross(up).scale((2 * SIGHT_X - 1) * tangent * aspect)).add(up.scale((1 - 2 * SIGHT_Y) * tangent)).normalize();
	}

	// ---------- every tick ----------

	public void tick(LocalPlayer player) {
		long now = now();
		boolean riding = traffic.ridden() != null;
		boolean idle = !able || riding && !leaning && !driving;
		boolean wasReloading = arsenal.reloading();
		arsenal.tick(now);
		people.own.costume.arm(arsenal.weapon(), twin(arsenal.weapon(), self));
		inHand.tick(people.own.costume.inHands(), arsenal.weapon() == Guns.PARACHUTE ? Guns.FISTS : arsenal.weapon());
		Stance stance = stance(people.own);
		if (wasReloading && !arsenal.reloading()) {
			stance.reload(0);
		}
		stance.style(self.style);
		stance.update(guns.get(arsenal.weapon(), self.skill(arsenal.weapon())), aiming(), player.isCrouching(),
				player.input.getMoveVector().lengthSquared() > 0.01f);
		recoil = aiming ? recoil * Math.pow(CALM, (now - calmed) / 20.0) : 0;
		calmed = now;
		if (idle) {
			self.next = 0;
			self.pending = false;
			self.blow = null;
			self.windup = 0;
		} else if (driving) {
			aside(ownId, people.own, self, traffic.ridden(), pressed | keys(), now);
		} else {
			shoot(player, now);
			fight(self, people.own, player, arsenal.weapon(), trigger && !aiming && !riding, now);
		}
		int aimedPlayer = Arsenal.NOBODY;
		int aimedActor = Arsenal.NOBODY;
		if (active && aiming()) {
			Look look = host.look();
			Hit hit = ballistics.cast(look.eye, look.eye.add(sight(look).scale(arsenal.gun().range())), people.own, traffic.ridden(), 0);
			aimedPlayer = hit != null && hit.kind() == Kind.PLAYER ? hit.id() : aimedPlayer;
			aimedActor = hit != null && hit.kind() == Kind.ACTOR ? hit.id() : aimedActor;
		}
		if (active) {
			Bits inventory = arsenal.report(aimedPlayer, aimedActor, now);
			if (inventory != null) {
				host.report(inventory);
			}
		}
		traffic.blasts().forEach(at -> explode(at, CAR_BLAST, Arsenal.NOBODY));
		props.blasts().forEach(at -> explode(at, SMALL_BLAST, Arsenal.NOBODY));
		projectiles.tick();
		hazards.tick(targets());
		people.byId().forEach((id, person) -> {
			if (person.body != null && !person.body.isDeadOrDying()) {
				follow(id, person, now);
			}
		});
	}

	private boolean twin(int weapon, Fighter fighter) {
		Guns.Gun gun = guns.get(weapon, fighter.skill(weapon));
		return gun != null && gun.twin();
	}

	private Stance stance(People.Person person) {
		if (person.costume.stance == null) {
			person.costume.stance = new Stance(animations);
		}
		return person.costume.stance;
	}

	// ---------- own shots ----------

	private void shoot(LocalPlayer player, long now) {
		int weapon = arsenal.weapon();
		if (weapon != last) {
			last = weapon;
			self.next = 0;
			self.chainAt = 0;
			self.pending = false;
			self.windup = 0;
			recoil = 0;
		}
		Look sight = host.look();
		seek(self, weapon == Guns.HEAT_ROCKET && aiming(), people.own, sight.eye, sight(sight), now);
		if (Guns.jet(weapon)) {
			if (!trigger || !arsenal.loaded()) {
				self.next = 0;
				return;
			}
			self.next = self.next == 0 ? now : self.next;
			while (now >= self.next && arsenal.fire(now)) {
				self.next += arsenal.gun().standing().period();
			}
			Vec3 way = aiming() ? sight(host.look()) : Vec3.directionFromRotation(0, player.getYRot());
			jet(ownId, people.own, arsenal.gun(), muzzle(player, client.options.getCameraType().isFirstPerson()), way);
			return;
		}
		if (Guns.thrown(weapon)) {
			toss(ownId, people.own, self, weapon, trigger, now);
			return;
		}
		if (weapon == Guns.ROCKET || weapon == Guns.HEAT_ROCKET || weapon == Guns.DETONATOR) {
			launch(player, weapon, now);
			return;
		}
		if (!Guns.bullets(weapon) || !trigger && !self.pending) {
			self.next = 0;
			self.pending = false;
			return;
		}
		Guns.Gun gun = arsenal.gun();
		Guns.Cycle cycle = player.isCrouching() ? gun.crouching() : gun.standing();
		if (self.next == 0) {
			// A weapon that is up already only finishes the frame of the shot.
			double raising = Math.max(0, cycle.start() - stance(people.own).raisedFor());
			self.next = Math.max(now + raising + cycle.fire() - cycle.start(), self.chainAt);
			self.pending = true;
		}
		while (now >= self.next) {
			self.pending = false;
			if (!arsenal.fire(now)) {
				if (gun.reloads() || !arsenal.loaded()) {
					self.next = now;
					return;
				}
				self.next += cycle.period();
				continue;
			}
			self.next += cycle.period();
			self.chainAt = (long) self.next;
			fire(player, gun, now);
			if (arsenal.reloading() && gun.reloads() || !trigger) {
				self.next = now;
			}
			if (arsenal.reloading()) {
				stance(people.own).reload(now + (long) (cycle.end() - cycle.fire()));
				return;
			}
			if (!trigger) {
				return;
			}
		}
	}

	/** Keeps an eye on the vehicle that a homing rocket would follow: the one closest to the line of sight, 0x73F910 and 0x511EC8. */
	private void seek(Fighter fighter, boolean aims, People.Person person, Vec3 from, Vec3 way, long now) {
		Traffic.Vehicle best = null;
		double closest = Double.MAX_VALUE;
		Traffic.Vehicle around = person == people.own ? traffic.ridden() : person.vehicle < 0 ? null : traffic.vehicle(person.vehicle);
		for (Traffic.Vehicle vehicle : aims ? traffic.all() : List.<Traffic.Vehicle>of()) {
			Vec3 rest = vehicle.centre(1).subtract(from);
			double far = rest.length();
			double beside = rest.subtract(way.scale(Math.max(0, rest.dot(way)))).length();
			double score = (LOCK_FAR * Math.sqrt(far) + beside / far) * (vehicle == fighter.prey ? LOCK_KEPT : 1);
			if (vehicle != around && vehicle.health() > 0 && beside * LOCK_CONE < far && score < closest) {
				closest = score;
				best = vehicle;
			}
		}
		if (best != null) {
			Hit hit = ballistics.cast(from, best.centre(1), person, around, 0);
			best = hit == null || hit.kind() == Kind.VEHICLE && hit.id() == best.id ? best : null;
		}
		if (best == null || best != fighter.prey) {
			fighter.preyAt = now;
		}
		fighter.prey = best;
	}

	/**
	 * Grenades, bottles and charges: first the swing, then the throw, which goes the farther the longer the key has been held.
	 * Nothing is sent about throws, every client makes them up from the pressed key.
	 */
	private void toss(int id, People.Person person, Fighter fighter, int weapon, boolean held, long now) {
		boolean own = person == people.own;
		if (fighter.windup == 0) {
			if (held && now >= fighter.chainAt && (!own || arsenal.loaded() && !arsenal.reloading())) {
				fighter.windup = now;
				fighter.swing = -1;
				fighter.pending = false;
				fighter.next = now + stance(person).toss("weapon_start_throw");
			}
			return;
		}
		if (fighter.swing < 0 && !held) {
			fighter.swing = now - fighter.windup;
		}
		if (now < fighter.next) {
			return;
		}
		if (!fighter.pending) {
			boolean full = fighter.swing < 0 && weapon != Guns.SATCHEL;
			Guns.Gun gun = guns.get(weapon, Guns.MASTER);
			fighter.pending = true;
			fighter.next += full ? gun.crouching().fire() : gun.standing().fire();
			fighter.chainAt = now + stance(person).toss(full ? "weapon_throwu" : "weapon_throw");
			return;
		}
		double force = Math.min(FULL_SWING, fighter.swing < 0 ? now - fighter.windup : fighter.swing) / FULL_SWING;
		fighter.windup = 0;
		fighter.pending = false;
		if (!own || arsenal.fire(now)) {
			AbstractClientPlayer body = own ? client.player : person.body;
			projectiles.toss(weapon, id, person, own, muzzle(body, false), body.getYRot(), force);
		}
	}

	private Traffic.@Nullable Vehicle locked(Fighter fighter, int weapon, long now) {
		return weapon == Guns.HEAT_ROCKET && now - fighter.preyAt > LOCK_TIME ? fighter.prey : null;
	}

	/** Rockets and the detonator. */
	private void launch(LocalPlayer player, int weapon, long now) {
		if (self.pending && now >= self.next) {
			self.pending = false;
			if (arsenal.fire(now)) {
				projectiles.launch(weapon, ownId, people.own, true, muzzle(player, false), sight(host.look()), locked(self, weapon, now));
			}
			return;
		}
		if (!trigger || self.pending || now < self.chainAt || weapon != Guns.DETONATOR && !aiming() || arsenal.reloading() || !arsenal.loaded()) {
			return;
		}
		self.chainAt = now + THROW_TIME;
		if (weapon == Guns.DETONATOR) {
			projectiles.detonate(ownId);
			return;
		}
		self.pending = true;
		self.next = now + arsenal.gun().standing().fire();
	}

	private void fire(LocalPlayer player, Guns.Gun gun, long now) {
		Vec3 muzzle = muzzle(player, client.options.getCameraType().isFirstPerson());
		Vec3 from;
		Vec3 to;
		if (aiming()) {
			Look look = host.look();
			Vec3 way = sight(look);
			if (gun.id() == Guns.SNIPER) {
				from = look.eye;
				to = from.add(way.scale(SCOPE_REACH));
			} else {
				// The line starts beside the shooter: nothing between the camera and the weapon is hit.
				from = look.eye.add(way.scale(Math.max(0, muzzle.subtract(look.eye).dot(way))));
				to = from.add(way.scale(gun.range() * AIM_REACH)).add(sway(way, player, gun, now));
			}
		} else {
			from = muzzle;
			to = from.add(Vec3.directionFromRotation(0, player.getYRot()).scale(gun.range()));
		}
		float spread = spread(gun);
		Traffic.Vehicle around = traffic.ridden();
		Hit hit = ballistics.cast(from, to, people.own, around, spread);
		stance(people.own).shot();
		effects.shot(gun.id(), muzzle, hit == null ? to : hit.point(), hit == null ? null : hit.kind(), true);
		if (compensation != 0 && (gun.id() != Guns.SNIPER || hit != null)) {
			host.bullet(bullet(gun.id(), Ballistics.game(from), hit));
		}
		// The line is three times longer than the reach of the bullet, which is measured on the map.
		if (hit == null || gun.id() != Guns.SNIPER && flat(from, hit.point()) > gun.range() * reach(hit)) {
			return;
		}
		boolean[] met = pierce(gun, player, muzzle, from, to, hit);
		// A shot that has caught its target with the edge only goes on behind it once.
		if (met != null && (!met[0] || count(met) * 2 < met.length)) {
			hit = ballistics.cast(hit.point(), to, hit.person() == null ? people.own : hit.person(),
					hit.kind() == Kind.VEHICLE ? traffic.vehicle(hit.id()) : around, spread);
			if (hit != null) {
				pierce(gun, player, muzzle, from, to, hit);
			}
		}
	}

	/** What one line of a shot does to the thing it has met; the answer is which pellets have, or null for a single bullet. */
	private boolean @Nullable [] pierce(Guns.Gun gun, LocalPlayer player, Vec3 muzzle, Vec3 from, Vec3 to, Hit hit) {
		if (hit.kind() == Kind.VEHICLE) {
			Hit inside = ballistics.occupant(traffic.vehicle(hit.id()), from, to, people.own);
			hit = inside == null ? hit : inside;
		}
		boolean vehicle = hit.kind() == Kind.VEHICLE;
		if (!vehicle && hit.person() == null) {
			props.shot(from, hit.point(), load(gun));
			return null;
		}
		boolean[] met = Guns.pellets(gun.id()) ? ballistics.pellets(load(gun), spread(gun), muzzle, hit) : null;
		int hits = met == null ? 1 : count(met);
		if (hits > 0 && vehicle) {
			traffic.hit(traffic.vehicle(hit.id()), hit.point(), gun.damage() * hits, false);
		} else if (hits > 0) {
			harm(hit.kind(), hit.id(), hit.person(), gun.damage() * hits, gun.id(), hit.part(), player.position());
		}
		return met;
	}

	private static int count(boolean[] met) {
		int count = 0;
		for (boolean one : met) {
			count += one ? 1 : 0;
		}
		return count;
	}

	/** Metres by which the shot of a shotgun grows with every metre; zero for the others. */
	private static float spread(Guns.Gun gun) {
		return Guns.pellets(gun.id()) ? PELLETS / gun.accuracy() : 0;
	}

	private static double flat(Vec3 from, Vec3 to) {
		return to.subtract(from).horizontalDistance();
	}

	private double reach(Hit hit) {
		int id = hit.kind() == Kind.VEHICLE ? hit.id() : hit.person() == null ? -1 : hit.person().vehicle;
		return reach(id < 0 ? null : traffic.vehicle(id));
	}

	private static double reach(Traffic.@Nullable Vehicle vehicle) {
		return vehicle == null || vehicle.type.kind == VehicleModel.Kind.BIKE ? 1 : VEHICLE_REACH;
	}

	/** The bullet circles around the aim, the wider the longer the burst, 0x740408. Every shot of a passenger is like the first one. */
	private Vec3 sway(Vec3 way, LocalPlayer player, Guns.Gun gun, long now) {
		if (!leaning) {
			steadiness = gun.steadiness();
		}
		if (leaning || Guns.pellets(gun.id()) || steadiness == 100) {
			return Vec3.ZERO;
		}
		double unsteady = (100 - steadiness) / gun.accuracy() * (player.isCrouching() ? 0.5 : 1);
		double width = unsteady * Math.min(1, SWAY_RANGE / gun.range()) * recoil * SWAY;
		recoil += gun.damage() * RECOIL;
		Vec3 right = way.cross(new Vec3(0, 1, 0)).normalize();
		double angle = now % 1000 / 1000.0 * 2 * Math.PI;
		return right.scale(Math.sin(angle) * width).add(right.cross(way).scale(Math.cos(angle) * width));
	}

	/** What the original sends about a shot: a hit is measured from the pose of its target, a hit into the map is a point of the world. */
	private Bits bullet(int weapon, float[] from, @Nullable Hit hit) {
		int kind = 0;
		int id = Arsenal.NOBODY;
		float[] point = new float[3];
		float[] offset = new float[3];
		if (hit != null) {
			point = Ballistics.game(hit.point());
			boolean turned = compensation == 1;
			switch (hit.kind()) {
				case WORLD -> offset = point;
				case ACTOR -> offset = Ballistics.world(hit.place(), Ballistics.offset(hit.place(), point, turned), true);
				default -> {
					kind = hit.kind() == Kind.PLAYER ? 1 : hit.kind() == Kind.VEHICLE ? 2 : 3;
					id = hit.id();
					offset = Ballistics.offset(hit.place(), point, turned);
				}
			}
		}
		Bits out = new Bits().u8(BULLET).u8(kind).u16(id);
		for (float[] vector : new float[][] {from, point, offset}) {
			out.f32(vector[0]).f32(vector[1]).f32(vector[2]);
		}
		return out.u8(weapon);
	}

	private static int load(Guns.Gun gun) {
		return !Guns.pellets(gun.id()) ? 1 : gun.id() == Guns.COMBAT_SHOTGUN ? 8 : 15;
	}

	/** The own player has hit somebody; damage is raw. */
	private void harm(Kind kind, int id, People.Person victim, float damage, int weapon, int part, Vec3 from) {
		stance(victim).flinch(part, behind(victim.body, from));
		Pain.show(victim.body, from);
		report(kind, id, damage, weapon, part);
	}

	private void report(Kind kind, int id, float damage, int weapon, int part) {
		if (kind == Kind.ACTOR) {
			host.send(ACTOR, damage(false, id, damage, weapon, part));
		} else {
			host.send(TAKE, damage(false, id, damage * SCALE, weapon, part));
		}
	}

	private static Bits damage(boolean taken, int id, float amount, int weapon, int part) {
		return new Bits().bit(taken).u16(id).f32(amount).u32(weapon).u32(part);
	}

	private static boolean behind(AbstractClientPlayer body, Vec3 from) {
		return Vec3.directionFromRotation(0, body.yBodyRot).dot(from.subtract(body.position())) < 0;
	}

	// ---------- damage to the own player ----------

	/** Somebody has hit the own player; attacker is null for an explosion without an owner. */
	private void suffer(int attacker, People.@Nullable Person by, float raw, int weapon, int part) {
		if (!active) {
			return;
		}
		float damage = raw * SCALE;
		host.send(TAKE, damage(true, attacker, damage, weapon, part));
		// Players of one team cannot hurt each other.
		if (by != null && by.team != NO_TEAM && by.team == people.own.team) {
			return;
		}
		// The original names the reason only together with a killer.
		death = attacker == Arsenal.NOBODY ? new Death(UNKNOWN, attacker) : new Death(weapon, attacker);
		if (by != null && by.body != null) {
			stance(people.own).flinch(part, behind(client.player, by.body.position()));
		}
		if (Guns.jet(weapon)) {
			Pain.last(client.player);
		} else {
			Pain.show(client.player, by == null || by.body == null ? null : by.body.position());
		}
		host.wound(damage);
	}

	// ---------- others ----------

	/** The bullet packet of another player, after its number. */
	public void bullet(Bits in) {
		int shooter = in.u16();
		People.Person person = people.byId().get(shooter);
		int kind = in.u8();
		int target = in.u16();
		float[] origin = in.vector();
		float[] point = in.vector();
		float[] offset = in.vector();
		int weapon = in.u8();
		if (person == null || person.body == null || !Guns.bullets(weapon)) {
			return;
		}
		if (kind != 0 && (Math.abs(offset[0]) > OFFSET_LIMIT || Math.abs(offset[1]) > OFFSET_LIMIT || Math.abs(offset[2]) > OFFSET_LIMIT)) {
			return;
		}
		Fighter fighter = fighter(shooter);
		Guns.Gun gun = guns.get(weapon, fighter.skill(weapon));
		person.costume.arm(weapon, gun.twin());
		Stance stance = stance(person);
		stance.shot();
		boolean turned = compensation == 1;
		Vec3 from = Ballistics.minecraft(origin);
		Vec3 muzzle = muzzle(person.body, false);
		Vec3 end = null;
		Kind hit = null;
		if (kind == 1 && target == ownId) {
			LocalPlayer own = client.player;
			end = Ballistics.minecraft(Ballistics.world(Ballistics.place(own), offset, turned));
			hit = Kind.PLAYER;
			effects.shot(weapon, muzzle, end, hit, false);
			hitOwn(shooter, person, gun, from, end);
			return;
		}
		if (kind == 1) {
			People.Person victim = people.byId().get(target);
			if (victim != null && victim != person && victim.body != null) {
				end = Ballistics.minecraft(Ballistics.world(Ballistics.place(victim.body), offset, turned));
				hit = Kind.PLAYER;
				stance(victim).flinch(TORSO, behind(victim.body, person.body.position()));
				Pain.show(victim.body, person.body.position());
			}
		} else if (kind == 2) {
			Traffic.Vehicle vehicle = traffic.vehicle(target);
			if (vehicle != null) {
				Transform place = vehicle.placement.transform;
				end = Ballistics.minecraft(Ballistics.world(place, offset, turned));
				hit = Kind.VEHICLE;
				if (!pierced(shooter, person, gun, vehicle, from, end.add(end.subtract(from)))) {
					strike(vehicle, person, end, gun);
				}
			}
		}
		if (end == null) {
			// Zeros mean that nothing was hit: the bullet flies where the shooter looks.
			boolean missed = point[0] == 0 && point[1] == 0 && point[2] == 0;
			end = missed ? from.add(person.body.getViewVector(1).scale(gun.range())) : Ballistics.minecraft(point);
			hit = missed ? null : Kind.WORLD;
			if (!missed) {
				props.shot(from, end, load(gun));
			}
		}
		effects.shot(weapon, muzzle, end, hit, false);
	}

	/** The shot of another player flies through the point of the own body that the shooter has hit. */
	private void hitOwn(int shooter, People.Person person, Guns.Gun gun, Vec3 from, Vec3 end) {
		LocalPlayer own = client.player;
		if (!active || gun.id() != Guns.SNIPER && flat(from, end) > gun.range() * reach(traffic.ridden())) {
			return;
		}
		Vec3 beyond = end.add(end.subtract(from));
		double[] met = Ballistics.body(own, from, beyond, spread(gun));
		if (met == null || ballistics.wall(from, beyond) < met[0]) {
			return;
		}
		wound(shooter, person, gun, from, end, (int) met[1]);
	}

	private void wound(int shooter, People.Person person, Guns.Gun gun, Vec3 from, Vec3 end, int part) {
		int pellets = !Guns.pellets(gun.id()) ? 1
				: count(ballistics.pellets(load(gun), spread(gun), from, new Hit(Kind.PLAYER, ownId, end, part, null, null)));
		if (pellets > 0) {
			suffer(shooter, person, gun.damage() * pellets, gun.id(), part);
		}
	}

	/** Whether the shot into the vehicle finds the head of the own player in it. */
	private boolean pierced(int shooter, People.Person person, Guns.Gun gun, Traffic.Vehicle vehicle, Vec3 from, Vec3 to) {
		Vec3 point = !active || vehicle != traffic.ridden() ? null : Ballistics.head(client.player, from, to);
		if (point == null) {
			return false;
		}
		wound(shooter, person, gun, from, point, HEAD);
		return true;
	}

	/** A bullet of another player meets a vehicle; the own team spares the own one when the server says so. */
	private void strike(Traffic.Vehicle vehicle, People.Person by, Vec3 at, Guns.Gun gun) {
		boolean own = vehicle == traffic.ridden() && traffic.seat() == 0;
		if (!own || !friendly || by.team == NO_TEAM || by.team != people.own.team) {
			traffic.hit(vehicle, at, gun.damage() * load(gun), false);
		}
	}

	/**
	 * A driver shoots straight to the side where he looks, and only with a submachine gun. The original sends no bullet packets about
	 * it: the others make the shots up from the keys.
	 */
	private void aside(int id, People.Person person, Fighter fighter, Traffic.Vehicle vehicle, int keys, long now) {
		int weapon = person == people.own ? arsenal.weapon() : person.costume.weapon();
		int side = ((keys & KEY_RIGHT) != 0 ? 1 : 0) - ((keys & KEY_LEFT) != 0 ? 1 : 0);
		if (side == 0 || (keys & (KEY_FIRE | KEY_ACTION)) == 0 || !Guns.driveBy(weapon)) {
			fighter.next = 0;
			return;
		}
		if (fighter.next == 0) {
			fighter.next = now;
		}
		Guns.Gun gun = guns.get(weapon, fighter.skill(weapon));
		Vec3 out = vehicle.point(new float[] {side, 0, 0}).subtract(vehicle.point(new float[3])).normalize();
		ThreadLocalRandom random = ThreadLocalRandom.current();
		while (now >= fighter.next) {
			if (person == people.own && !arsenal.fire(now)) {
				fighter.next = now;
				return;
			}
			fighter.next += SIDE_PERIOD;
			Vec3 from = person.body == null ? client.player.position().add(0, 1, 0) : person.body.position().add(0, 1, 0);
			from = from.add(out.scale(0.8));
			Vec3 to = nearest(person, vehicle, from, from.add(out.scale(gun.range())).add(random.nextDouble(-SIDE_SPREAD, SIDE_SPREAD),
					random.nextDouble(-SIDE_SPREAD, SIDE_SPREAD), random.nextDouble(-SIDE_SPREAD, SIDE_SPREAD)));
			if (person != people.own) {
				guess(id, person, gun, from, to, vehicle);
				continue;
			}
			Hit hit = ballistics.cast(from, to, person, vehicle, 0);
			stance(person).shot();
			effects.shot(weapon, from, hit == null ? to : hit.point(), hit == null ? null : hit.kind(), true);
			if (hit != null && hit.kind() == Kind.VEHICLE) {
				traffic.hit(traffic.vehicle(hit.id()), hit.point(), gun.damage(), false);
			} else if (hit != null && hit.person() != null) {
				harm(hit.kind(), hit.id(), hit.person(), gun.damage(), weapon, hit.part(), client.player.position());
			}
		}
	}

	/** The original turns the shot of a driver to somebody close to its line: the answer is the end of the turned line. */
	private Vec3 nearest(People.Person shooter, Traffic.Vehicle vehicle, Vec3 from, Vec3 to) {
		double length = from.distanceTo(to);
		Vec3 way = to.subtract(from).normalize();
		Vec3 driver = (shooter.body == null ? client.player : shooter.body).position();
		double closest = SIDE_AIM;
		Vec3 best = null;
		List<Vec3> all = new ArrayList<>();
		for (People.Person person : people.byId().values()) {
			if (person != shooter && person.body != null && !person.body.isDeadOrDying() && person.vehicle != vehicle.id) {
				all.add(person.body.position());
			}
		}
		people.actorsById().values().stream().filter(person -> person.body != null && !person.body.isDeadOrDying())
				.forEach(person -> all.add(person.body.position()));
		if (shooter != people.own && active && traffic.ridden() != vehicle) {
			all.add(client.player.position());
		}
		for (Vec3 feet : all) {
			Vec3 rest = feet.add(0, 1, 0).subtract(from);
			double along = rest.dot(way);
			double score = rest.subtract(way.scale(Math.clamp(along, 0, length))).length() + SIDE_FAR * feet.distanceTo(driver);
			if (along > 0 && rest.length() < length && score < closest) {
				closest = score;
				best = rest;
			}
		}
		return best == null ? to : from.add(best.normalize().scale(length));
	}

	/** Poses and blows of another player by the keys of the movement packets. */
	private void follow(int id, People.Person person, long now) {
		SampPlayer body = person.body;
		Fighter fighter = fighter(id);
		int weapon = person.costume.weapon();
		boolean riding = person.vehicle >= 0;
		boolean fire = (person.keys & KEY_FIRE) != 0 && (!riding || person.leaning);
		boolean aims = riding ? person.leaning : Guns.aimed(weapon) && ((person.keys & KEY_AIM) != 0 || fire);
		Guns.Gun gun = guns.get(weapon, fighter.skill(weapon));
		person.costume.arm(weapon, gun != null && gun.twin());
		stance(person).update(gun, aims, body.isCrouching(), body.position().distanceToSqr(body.xo, body.yo, body.zo) > 1e-4);
		if (aims || fire) {
			// Minecraft lets the body lag behind the head, but the weapon is raised along the body.
			body.setYBodyRot(body.getYRot());
		}
		Traffic.Vehicle vehicle = riding ? traffic.vehicle(person.vehicle) : null;
		if (vehicle != null && person.seat == 0) {
			aside(id, person, fighter, vehicle, vehicle.keys(), now);
			return;
		}
		if (fire && Guns.jet(weapon)) {
			jet(id, person, gun, muzzle(body, false), body.getViewVector(1));
		}
		if (compensation == 0) {
			spray(id, person, fighter, gun, fire && Guns.bullets(weapon), now);
		}
		seek(fighter, weapon == Guns.HEAT_ROCKET && aims, person, body.getEyePosition(), body.getViewVector(1), now);
		if (Guns.thrown(weapon)) {
			toss(id, person, fighter, weapon, fire, now);
		} else if (weapon == Guns.ROCKET || weapon == Guns.HEAT_ROCKET) {
			launch(id, person, fighter, weapon, fire, now);
		} else {
			fight(fighter, person, body, weapon, fire && !riding && !Guns.aimed(weapon), now);
		}
	}

	/** The rockets of the others are made up from the pressed key as well. */
	private void launch(int id, People.Person person, Fighter fighter, int weapon, boolean fire, long now) {
		if (fighter.pending && now >= fighter.next) {
			fighter.pending = false;
			projectiles.launch(weapon, id, person, false, muzzle(person.body, false), person.body.getViewVector(1), locked(fighter, weapon, now));
		} else if (fire && !fighter.pending && now >= fighter.chainAt) {
			fighter.pending = true;
			fighter.next = now + guns.get(weapon, Guns.MASTER).standing().fire();
			fighter.chainAt = now + THROW_TIME;
		}
	}

	/** Without bullet packets the shots of the others are made up from their keys and their aim, as in the original. */
	private void spray(int id, People.Person person, Fighter fighter, Guns.@Nullable Gun gun, boolean fire, long now) {
		if (!fire) {
			fighter.next = 0;
			return;
		}
		Guns.Cycle cycle = person.body.isCrouching() ? gun.crouching() : gun.standing();
		if (fighter.next == 0) {
			fighter.next = now + cycle.fire();
		}
		if (now < fighter.next) {
			return;
		}
		fighter.next += cycle.period();
		Vec3 from = muzzle(person.body, false);
		Vec3 to = from.add(person.body.getViewVector(1).scale(gun.range()));
		guess(id, person, gun, from, to, person.vehicle < 0 ? null : traffic.vehicle(person.vehicle));
	}

	/** A shot of another player that no packet tells about. */
	private void guess(int id, People.Person person, Guns.Gun gun, Vec3 from, Vec3 to, Traffic.@Nullable Vehicle around) {
		Traffic.Vehicle ridden = traffic.ridden();
		// The walls of a vehicle hide the own player.
		double[] met = ridden != null && !ridden.type.kind.twoWheeled() ? null : Ballistics.body(client.player, from, to, 0);
		Hit hit = ballistics.cast(from, to, person, around, 0);
		stance(person).shot();
		if (met != null && (hit == null || from.distanceTo(hit.point()) > met[0] * from.distanceTo(to))) {
			Vec3 end = from.lerp(to, met[0]);
			effects.shot(gun.id(), from, end, Kind.PLAYER, false);
			hitOwn(id, person, gun, from, end);
		} else {
			effects.shot(gun.id(), from, hit == null ? to : hit.point(), hit == null ? null : hit.kind(), false);
			if (hit != null && hit.kind() == Kind.VEHICLE && !pierced(id, person, gun, traffic.vehicle(hit.id()), from, to)) {
				strike(traffic.vehicle(hit.id()), person, hit.point(), gun);
			} else if (hit != null && hit.kind() != Kind.VEHICLE && hit.person() == null) {
				props.shot(from, hit.point(), load(gun));
			}
		}
	}

	// ---------- blows ----------

	/** Fists and cold weapons: up to three blows in a row while the key is held. */
	private void fight(Fighter fighter, People.Person person, AbstractClientPlayer body, int weapon, boolean strike, long now) {
		if (fighter.blow != null && fighter.hitAt != 0 && now >= fighter.hitAt) {
			fighter.hitAt = 0;
			land(fighter, person, body, weapon);
		}
		if (fighter.blow != null && now >= fighter.chainAt) {
			boolean last = fighter.step == 2;
			fighter.blow = null;
			fighter.step = strike && !last ? fighter.step + 1 : 0;
		}
		boolean cold = weapon < Guns.GRENADE;
		if (!cold || !strike || fighter.blow != null) {
			return;
		}
		fighter.blow = guns.blows(weapon, fighter.style)[fighter.step];
		fighter.hitAt = now + (long) fighter.blow.hit();
		stance(person).strike(weapon, fighter.style, fighter.step);
		// A chain of 99 frames means that nothing follows; the animation is over by then.
		fighter.chainAt = now + (long) Math.min(fighter.blow.chain(), 1000);
	}

	private void land(Fighter fighter, People.Person attacker, AbstractClientPlayer body, int weapon) {
		float damage = fighter.blow.damage();
		props.blow(body.getEyePosition(), body.getViewVector(1), BLOW_REACH, damage);
		if (attacker != people.own) {
			if (reachable(body, client.player)) {
				effects.blow(client.player.position().add(0, 1.2, 0));
				if (blocked(body, weapon, fighter)) {
					return;
				}
				people.byId().forEach((id, person) -> {
					if (person == attacker) {
						suffer(id, person, damage, weapon, TORSO);
					}
				});
			}
			return;
		}
		Hit best = null;
		double nearest = Double.MAX_VALUE;
		for (Kind kind : new Kind[] {Kind.PLAYER, Kind.ACTOR}) {
			for (var entry : (kind == Kind.PLAYER ? people.byId() : people.actorsById()).entrySet()) {
				People.Person person = entry.getValue();
				if (person.body == null || person.body.isDeadOrDying() || !reachable(body, person.body)) {
					continue;
				}
				double distance = person.body.distanceToSqr(body);
				if (distance < nearest) {
					nearest = distance;
					best = new Hit(kind, entry.getKey(), person.body.position().add(0, 1.2, 0), TORSO, person, null);
				}
			}
		}
		if (best != null) {
			effects.blow(best.point());
			harm(best.kind(), best.id(), best.person(), damage, weapon, TORSO, body.position());
		}
	}

	/** The own player has raised the arms towards the attacker; the second kick of the last style goes through. */
	private boolean blocked(AbstractClientPlayer attacker, int weapon, Fighter fighter) {
		LocalPlayer own = client.player;
		Vec3 way = attacker.position().subtract(own.position());
		return way.dot(Vec3.directionFromRotation(0, own.yBodyRot)) >= BLOCK_FRONT && !(weapon <= 1 && fighter.style == 7 && fighter.step == 1)
				&& stance(people.own).stops(weapon <= 1 ? "" : guns.get(weapon, Guns.MASTER).group());
	}

	private boolean reachable(AbstractClientPlayer attacker, AbstractClientPlayer victim) {
		Vec3 way = victim.position().subtract(attacker.position());
		return way.length() < BLOW_REACH && way.normalize().dot(Vec3.directionFromRotation(0, attacker.getYRot())) > BLOW_CONE
				&& ballistics.wall(attacker.getEyePosition(), victim.getEyePosition()) >= 1;
	}

	// ---------- fire and gas ----------

	/** Everybody alive who can burn or choke. */
	private List<Hazards.Target> targets() {
		List<Hazards.Target> all = new ArrayList<>();
		if (active) {
			all.add(new Hazards.Target(null, ownId, people.own, client.player.position()));
		}
		for (Kind kind : new Kind[] {Kind.PLAYER, Kind.ACTOR}) {
			(kind == Kind.PLAYER ? people.byId() : people.actorsById()).forEach((id, person) -> {
				if (person != people.own && person.body != null && !person.body.isDeadOrDying()) {
					all.add(new Hazards.Target(kind, id, person, person.body.position()));
				}
			});
		}
		return all;
	}

	private void jet(int id, People.Person person, Guns.Gun gun, Vec3 from, Vec3 way) {
		hazards.jet(gun.id(), id, person, from, way, gun.range(), gun.damage(), targets());
	}

	/** Damage of fire and gas: every client reports its own losses and those that it has caused itself. */
	private void burn(Hazards.Target target, int owner, float raw, int weapon) {
		if (target.kind() == null) {
			suffer(owner, owner == ownId ? null : people.byId().get(owner), raw, weapon, TORSO);
			return;
		}
		Pain.last(target.person().body);
		if (owner == ownId) {
			report(target.kind(), target.id(), raw, weapon, TORSO);
		}
	}

	private void burst(Vec3 at, int weapon, int owner) {
		if (weapon == Guns.TEARGAS) {
			hazards.gas(at, owner);
		} else {
			explode(at, weapon == Guns.MOLOTOV ? 1 : weapon == Guns.ROCKET || weapon == Guns.HEAT_ROCKET ? 2 : 0, owner);
		}
	}

	// ---------- explosions ----------

	/** The original lets every client work out its own losses; the owner also reports what the others have got. */
	private void explode(Vec3 at, int kind, int owner) {
		effects.explosion(at, kind, kind == CAR_BLAST);
		if (kind == 1) {
			hazards.ignite(at, owner);
			return;
		}
		double radius = kind >= 0 && kind < BLAST_RADII.length ? BLAST_RADII[kind] : BLAST_RADII[0];
		props.blast(at, radius);
		// Those in vehicles are hurt only by the end of the vehicle.
		float own = traffic.ridden() != null ? 0 : blast(at, radius, client.player);
		if (own > 0) {
			suffer(owner, people.byId().get(owner), own, Guns.EXPLOSION, TORSO);
		}
		for (Traffic.Vehicle vehicle : List.copyOf(traffic.all())) {
			double distance = vehicle.centre(1).distanceTo(at);
			if (distance < radius) {
				traffic.hit(vehicle, at, (float) (VEHICLE_BLAST * Math.min(1, 2 * (radius - distance) / radius)), true);
			}
		}
		if (owner != ownId) {
			return;
		}
		for (Kind target : new Kind[] {Kind.PLAYER, Kind.ACTOR}) {
			(target == Kind.PLAYER ? people.byId() : people.actorsById()).forEach((id, person) -> {
				float damage = person.body == null || person.body.isDeadOrDying() || person.vehicle >= 0 ? 0 : blast(at, radius, person.body);
				if (damage > 0) {
					harm(target, id, person, damage, Guns.EXPLOSION, TORSO, at);
				}
			});
		}
	}

	/** Walls do not help, 0x567750. */
	private static float blast(Vec3 at, double radius, AbstractClientPlayer body) {
		double distance = body.position().add(0, 1, 0).distanceTo(at);
		return distance >= radius ? 0 : (float) (BLAST * Math.min(1, 2 * (radius - distance) / radius));
	}

	// ---------- frame ----------

	/** The end of the barrel, near the right hand. */
	private static Vec3 muzzle(AbstractClientPlayer body, boolean first) {
		Vec3 front = body.getViewVector(1);
		Vec3 right = Vec3.directionFromRotation(0, body.getYRot() + 90);
		return first ? body.getEyePosition().add(front.scale(0.9)).add(right.scale(0.18)).add(0, -0.12, 0)
				: body.position().add(0, body.isCrouching() ? 1.1 : 1.35, 0).add(right.scale(0.28)).add(front.scale(0.9));
	}

	/** The own weapon in front of the eyes. */
	public void collect(Collection<SampObject.Custom> visible, CameraRenderState camera) {
		held = null;
		if (!active || traffic.ridden() != null || scoped()) {
			return;
		}
		float swing = stance(people.own).swing();
		// The world is drawn through a shaken projection and the arms are not: the weapon has to be freed from the shaking first.
		PoseStack pose = new PoseStack();
		GameRendererInvoker game = (GameRendererInvoker) client.gameRenderer;
		game.sampworld$bobHurt(camera, pose);
		if (client.options.bobView().get()) {
			game.sampworld$bobView(camera, pose);
		}
		Matrix4f shaken = new Matrix4f(pose.last().pose()).mul(camera.viewRotationMatrix);
		float share = aiming ? STEADY : 1;
		Matrix4f sway = new Matrix4f().lerp(pose.last().pose(), share).normalize3x3();
		sway.setTranslation(sway.m30() * NEAR, sway.m31() * NEAR, sway.m32() * NEAR);
		LocalPlayer player = client.player;
		float partial = camera.cameraEntityPartialTicks;
		float pitch = player.getViewXRot(partial) - Mth.lerp(partial, player.xBobO, player.xBob);
		float yaw = Mth.wrapDegrees(player.getViewYRot(partial) - Mth.lerp(partial, player.yBobO, player.yBob));
		sway.rotateX((float) Math.toRadians(pitch * LAG * share)).rotateY((float) Math.toRadians(yaw * LAG * share))
				.translate(0, -inHand.lowered(partial), 0);
		float blow = inHand.weapon() <= 1 ? 0 : swing;
		float dip = (float) Math.sin(Math.PI * arsenal.refilled(now()));
		held = new Held(Hands.grip(aiming, kick(), blow).add(0, -DIP * dip, 0.4f * DIP * dip), swing, sway, shaken, camera.pos);
		inHand.show(visible, camera.pos, shaken.invert(new Matrix4f()).mul(sway), held.grip, blow);
	}

	/** Nothing is held before the eyes in this frame. */
	public void rest() {
		held = null;
	}

	/** The own arms in the view from the eyes, in the pose of the weapon of this frame. */
	public void hands(SubmitNodeCollector collector, AvatarRenderState state) {
		if (held == null) {
			return;
		}
		int weapon = inHand.weapon();
		boolean bare = inHand.bare();
		float support = weapon <= 1 ? 0 : guns.get(weapon, self.skill(weapon)).support();
		Vector3f hand = Hands.submit(collector, state, held.sway, bare ? null : held.grip, support * (1 - 0.6f * (float) Math.sin(Math.PI * arsenal.refilled(now()))), inHand.twin(), bare ? held.swing : 0, self.step % 2 == 0,
				bare && !people.own.acting.quiet() && !people.own.acting.busy());
		gap = weapon <= 1 ? null : held.shaken.transformPosition(inHand.place().subtract(held.eye).toVector3f()).sub(hand);
	}

	/** Test hook: the hands are in their place, and not on the way down or up. */
	public boolean handsReady() {
		return inHand.weapon() == arsenal.weapon() && inHand.lowered(0) == 0;
	}

	/** Test hook: from the hand to the weapon as they were drawn last, or null without a weapon. */
	public @Nullable Vector3f gap() {
		return gap;
	}

	/** How far the weapon sinks while a new clip goes in, metres. */
	private static final float DIP = 0.13f;

	private float kick() {
		return Math.max(0, 1 - (now() - stance(people.own).lastShot()) / 120f);
	}

	public void clear() {
		arsenal.clear();
		fighters.clear();
		projectiles.clear();
		hazards.clear();
		self.skills.clear();
		self.style = DEFAULT_STYLE;
		aiming = false;
		trigger = false;
		active = false;
		leaning = false;
		driving = false;
		death = new Death(UNKNOWN, Arsenal.NOBODY);
	}
}
