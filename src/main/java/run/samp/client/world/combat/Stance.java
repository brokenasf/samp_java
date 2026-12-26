package run.samp.client.world.combat;

import java.util.Map;
import java.util.Set;

import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;

import net.minecraft.util.Util;

import run.samp.client.world.Acting;
import run.samp.gta.anim.Animation;
import run.samp.gta.anim.Animations;
import run.samp.gta.anim.Puppet;

/** How somebody holds a weapon: aims, shoots, reloads, strikes and flinches with the clips of the game. */
public final class Stance {
	private static final float FADE = 150;
	private static final int FLINCH = 400;
	private static final float SWING = 380;
	private static final float KICK = 120;
	private static final float KICK_ANGLE = 0.2f;
	/** Pixels of the model from the right shoulder to the left hand along the barrel. */
	private static final float BARREL = 13;
	/** Library, then the clips of firing, firing while crouched, reloading and reloading while crouched, by animation group. */
	private static final Map<String, String[]> GROUPS = Map.ofEntries(
			group("python", "python", "python_fire", "python_crouchfire", "python_reload", "python_crouchreload"),
			group("pythonbad", "python", "python_fire_poor", "python_crouchfire", "python_reload", "python_crouchreload"),
			group("colt45", "colt45", "colt45_fire", "colt45_crouchfire", "colt45_reload", "colt45_crouchreload"),
			group("colt45pro", "colt45", "colt45_fire", "2guns_crouchfire", "colt45_reload", "colt45_crouchreload"),
			group("sawnoff", "colt45", "colt45_fire", "colt45_crouchfire", "sawnoff_reload", "colt45_crouchreload"),
			group("sawnoffpro", "colt45", "colt45_fire", "2guns_crouchfire", "sawnoff_reload", "colt45_crouchreload"),
			group("silenced", "silenced", "silence_fire", "silencecrouchfire", "silence_reload", "crouchreload"),
			group("shotgun", "shotgun", "shotgun_fire", "shotgun_crouchfire", "shotgun_fire", "shotgun_crouchfire"),
			group("shotgunbad", "shotgun", "shotgun_fire_poor", "shotgun_crouchfire", "shotgun_fire_poor", "shotgun_crouchfire"),
			group("buddy", "buddy", "buddy_fire", "buddy_crouchfire", "buddy_reload", "buddy_crouchreload"),
			group("uzi", "uzi", "uzi_fire", "uzi_crouchfire", "uzi_reload", "uzi_crouchreload"),
			group("uzibad", "uzi", "uzi_fire_poor", "uzi_crouchfire", "uzi_reload", "uzi_crouchreload"),
			group("rifle", "rifle", "rifle_fire", "rifle_crouchfire", "rifle_load", "rifle_crouchload"),
			group("riflebad", "rifle", "rifle_fire_poor", "rifle_crouchfire", "rifle_load", "rifle_crouchload"),
			group("sniper", "rifle", "rifle_fire", "rifle_crouchfire", "rifle_load", "rifle_crouchload"),
			group("flame", "flame", "flame_fire", "flame_fire", "flame_fire", "flame_fire"),
			group("rocket", "rocket", "rocketfire", "rocketfire", "rocketfire", "rocketfire"),
			group("spraycan", "spraycan", "spraycan_fire", "spraycan_fire", "spraycan_fire", "spraycan_fire"));
	/** Library and the clips of the three blows in a row, by melee weapon; the fists depend on the fighting style. */
	private static final String[] FISTS = {"ped", "fighta_1", "fighta_2", "fighta_3"};
	private static final String[][] STYLES = {{"fight_b", "fightb_1", "fightb_2", "fightb_3"}, {"fight_c", "fightc_1", "fightc_2", "fightc_3"},
			{"fight_d", "fightd_1", "fightd_2", "fightd_3"}};
	private static final Map<String, String[]> BLOWS = Map.of("bballbat", new String[] {"baseball", "bat_1", "bat_2", "bat_3"},
			"knife", new String[] {"knife", "knife_1", "knife_2", "knife_3"}, "sword", new String[] {"sword", "sword_1", "sword_2", "sword_3"},
			"dildo", new String[] {"dildo", "dildo_1", "dildo_2", "dildo_3"},
			"flowers", new String[] {"flowers", "flower_attack", "flower_attack", "flower_attack"},
			"chainsaw", new String[] {"chainsaw", "csaw_1", "csaw_2", "csaw_3"});

	private static final String[] FISTS_GUARD = {"ped", "fightidle", "fighta_block"};
	private static final Map<String, String[]> GUARDS = Map.of("bballbat", new String[] {"baseball", "bat_idle", "bat_block"},
			"knife", new String[] {"knife", "weapon_knifeidle", "knife_block"}, "sword", new String[] {"sword", "sword_idle", "sword_block"},
			"dildo", new String[] {"dildo", "dildo_idle", "dildo_block"}, "chainsaw", new String[] {"ped", "idle_csaw", "fighta_block"});
	private static final Set<String> HEAVY = Set.of("bballbat", "sword", "chainsaw");
	/** The arms are up after six frames of the block. */
	private static final int RAISED = 200;

	private final Animations animations;
	private Guns.@Nullable Gun gun;
	private boolean aiming;
	private boolean crouching;
	private boolean moving;
	private long raised;
	private long lowered;
	private long shot;
	private long reload;
	private @Nullable Animation once;
	private long onceAt;
	private float onceTime;
	private boolean striking;
	/** The clip in the hands is a blow, and how far it has carried the body already, in seconds. */
	private boolean blow;
	private float carried;
	private int style;
	private long blocked;

	Stance(Animations animations) {
		this.animations = animations;
	}

	private static Map.Entry<String, String[]> group(String name, String... clips) {
		return Map.entry(name, clips);
	}

	private static long now() {
		return Util.getMillis();
	}

	void update(Guns.@Nullable Gun held, boolean aims, boolean crouched, boolean walks) {
		crouching = crouched;
		moving = walks;
		if (held != gun) {
			gun = held;
			aiming = false;
			reload = 0;
		}
		if (aims != aiming) {
			aiming = aims;
			if (aims) {
				raised = now();
			} else {
				lowered = now();
			}
		}
	}

	/** The way of fighting of CJ, 4 to 7; it names the clips of the fists. */
	void style(int fighting) {
		style = fighting;
	}

	/** Fists or a cold weapon in the hands. */
	public boolean cold() {
		return gun == null || gun.melee() && gun.id() < Guns.GRENADE;
	}

	public boolean aims() {
		return aiming;
	}

	/** In the middle of a blow. */
	public boolean strikes() {
		return blow && once != null && now() - onceAt < onceTime;
	}

	/** Metres that the blow has carried the body forward since the last call; only that part of the way counts in the original. */
	public double lunge() {
		if (!strikes()) {
			return 0;
		}
		float from = carried;
		carried = (now() - onceAt) / 1000f;
		return once.root(carried)[1] - once.root(from)[1];
	}

	/** Library, then the clips of the fight stance and of the block: flags and groups of data/melee.dat. */
	public String[] guard() {
		return gun == null || gun.id() <= 1 ? switch (style) {
			case 5 -> new String[] {"fight_b", "fightb_idle", "fightb_block"};
			case 6 -> new String[] {"fight_c", "fightc_idle", "fightc_block"};
			case 7 -> new String[] {"fight_d", "fightd_idle", "fightd_block"};
			default -> FISTS_GUARD;
		} : GUARDS.getOrDefault(gun.group(), FISTS_GUARD);
	}

	public void block(boolean held) {
		blocked = !held ? 0 : blocked == 0 ? now() : blocked;
	}

	/** Whether the raised hands stop a blow of this weapon: 0x61C650. Heavy weapons are stopped only by heavy ones, and knives not by fists. */
	boolean stops(String weapon) {
		String own = gun == null ? "" : gun.group();
		return blocked != 0 && now() - blocked >= RAISED
				&& (HEAVY.contains(weapon) ? HEAVY.contains(own) : !weapon.equals("knife") || own.equals("knife") || HEAVY.contains(own));
	}

	/** Milliseconds since the weapon went up. */
	long raisedFor() {
		return aiming ? now() - raised : 0;
	}

	long lastShot() {
		return shot;
	}

	/** From 0 to 1 and back while the arm strikes or throws. */
	float swing() {
		float part = striking ? (now() - onceAt) / SWING : 1;
		return part >= 1 ? 0 : (float) Math.sin(part * Math.PI);
	}

	void shot() {
		shot = now();
	}

	void reload(long since) {
		reload = since;
	}

	/** Swings the melee weapon or throws; step counts the blows in a row from zero. */
	void strike(int weapon, int style, int step) {
		String[] clips = weapon <= 1 ? style >= 5 && style <= 7 ? STYLES[style - 5] : FISTS : gun == null ? FISTS : BLOWS.getOrDefault(gun.group(), FISTS);
		play(clips[0], clips[1 + step], Float.MAX_VALUE);
		striking = true;
		blow = true;
		carried = 0;
	}

	/** Plays a clip of throwing and returns its length in milliseconds. */
	long toss(String clip) {
		play("grenade", clip, Float.MAX_VALUE);
		striking = true;
		return (long) onceTime;
	}

	/** Reacts to a hit into a part of the body numbered as in the protocol. */
	void flinch(int part, boolean behind) {
		if (once != null) {
			return;
		}
		String place = switch (part) {
			case 5 -> "arml";
			case 6 -> "armr";
			case 7 -> "legl";
			case 8 -> "legr";
			default -> "stomach";
		};
		play("ped", "dam_" + place + (behind ? "_frmbk" : "_frmft"), FLINCH);
	}

	private void play(String library, String name, float limit) {
		striking = false;
		blow = false;
		once = animations.find(library, name);
		onceAt = now();
		onceTime = once == null ? 0 : Math.min(limit, once.duration * 1000);
	}

	/**
	 * The clip that the game has begun last for the hands, null when it is one of the steps. Two-handed weapons begin the stance of the legs
	 * after the clip of the weapon: CTaskSimpleUseGun, 0x62A55B and 0x61E3F0.
	 */
	public @Nullable String leading() {
		if (once != null && now() - onceAt < onceTime) {
			return once.name;
		}
		String[] clips = gun == null || !Guns.aimed(gun.id()) ? null : GROUPS.get(gun.group());
		if (clips == null || !aiming && reload == 0) {
			return null;
		}
		if (crouching || !aiming) {
			return clips[(crouching ? 2 : 1) + (reload != 0 ? 2 : 0)];
		}
		return gun.oneArm() ? moving ? null : clips[1] : moving ? "gunmove_bwd" : "gun_stand";
	}

	/** The pose at this moment for the given pitch of the look in degrees, or null when the hands are free. */
	public Acting.@Nullable Frame frame(float pitch) {
		long now = now();
		if (once != null) {
			float left = onceTime - (now - onceAt);
			if (left > 0) {
				return whole(once, now - onceAt, Math.min(1, Math.min(left, now - onceAt + 30) / FADE));
			}
			once = null;
		}
		String[] clips = gun == null ? null : GROUPS.get(gun.group());
		if (clips == null || !Guns.aimed(gun.id())) {
			return null;
		}
		if (reload != 0) {
			Animation clip = animations.find(clips[0], clips[crouching ? 4 : 3]);
			return clip == null || now - reload > clip.duration * 1000 ? null : whole(clip, now - reload, 1);
		}
		float weight = aiming ? Math.min(1, (now - raised) / FADE) : 1 - (now - lowered) / FADE;
		Animation clip = animations.find(clips[0], clips[crouching ? 2 : 1]);
		if (weight <= 0 || clip == null) {
			return null;
		}
		Guns.Cycle cycle = crouching ? gun.crouching() : gun.standing();
		// The recoil starts at the frame of the shot and comes back to the aim.
		float since = now - shot;
		boolean recoils = since < cycle.end() - cycle.fire();
		float[] parts = pose(clip, recoils ? cycle.fire() + since : cycle.start());
		float kick = since < KICK ? KICK_ANGLE * (1 - since / KICK) : 0;
		aim(parts, (float) Math.toRadians(pitch) - kick, gun.support() > 0, gun.twin());
		return new Acting.Frame(parts, weight, clip.legs() && !moving);
	}

	private float[] pose(Animation clip, float time) {
		Animation.Pose pose = new Animation.Pose().set(animations.idle);
		clip.sample(time / 1000, false, pose);
		float[] parts = new float[6 * Puppet.STRIDE];
		Puppet.pose(animations.skeleton, pose, true, true, parts);
		return parts;
	}

	private Acting.Frame whole(Animation clip, float time, float weight) {
		return new Acting.Frame(pose(clip, time), weight, clip.legs() && !moving);
	}

	/**
	 * Points the weapon where the player looks. In the game the wrist does it and the shooter stands sideways; here the weapon
	 * goes along the arm, so the figure turns until that arm is in front, and the other hand reaches for the barrel.
	 */
	private static void aim(float[] parts, float pitch, boolean both, boolean twin) {
		Vector3f arm = down(parts, Puppet.RIGHT_ARM);
		float turn = (float) Math.atan2(arm.x, -arm.z);
		Quaternionf yaw = new Quaternionf().rotationY(turn);
		for (int part = Puppet.HEAD; part <= Puppet.LEFT_LEG; part++) {
			int at = part * Puppet.STRIDE;
			Vector3f place = yaw.transform(new Vector3f(parts[at + Puppet.X], 0, parts[at + Puppet.Z]));
			parts[at + Puppet.X] = place.x;
			parts[at + Puppet.Z] = place.z;
			turn(parts, part, yaw);
		}
		int head = Puppet.HEAD * Puppet.STRIDE;
		parts[head + Puppet.X_ROT] = pitch;
		parts[head + Puppet.Y_ROT] = 0;
		parts[head + Puppet.Z_ROT] = 0;
		Vector3f front = new Vector3f(0, (float) Math.sin(pitch), (float) -Math.cos(pitch));
		point(parts, Puppet.RIGHT_ARM, front);
		if (twin) {
			point(parts, Puppet.LEFT_ARM, front);
		} else if (both) {
			int right = Puppet.RIGHT_ARM * Puppet.STRIDE;
			int left = Puppet.LEFT_ARM * Puppet.STRIDE;
			point(parts, Puppet.LEFT_ARM, new Vector3f(front).mul(BARREL).add(parts[right + Puppet.X] - parts[left + Puppet.X],
					parts[right + Puppet.Y] - parts[left + Puppet.Y], parts[right + Puppet.Z] - parts[left + Puppet.Z]).normalize());
		}
	}

	private static Quaternionf rotation(float[] parts, int part) {
		int at = part * Puppet.STRIDE;
		return new Quaternionf().rotationZYX(parts[at + Puppet.Z_ROT], parts[at + Puppet.Y_ROT], parts[at + Puppet.X_ROT]);
	}

	/** Where the box of a limb goes from its joint. */
	private static Vector3f down(float[] parts, int part) {
		return rotation(parts, part).transform(new Vector3f(0, 1, 0));
	}

	private static void point(float[] parts, int part, Vector3f way) {
		turn(parts, part, new Quaternionf().rotationTo(down(parts, part), way));
	}

	private static void turn(float[] parts, int part, Quaternionf by) {
		Vector3f angles = new Matrix3f().rotation(new Quaternionf(by).mul(rotation(parts, part))).getEulerAnglesZYX(new Vector3f());
		int at = part * Puppet.STRIDE;
		parts[at + Puppet.X_ROT] = angles.x;
		parts[at + Puppet.Y_ROT] = angles.y;
		parts[at + Puppet.Z_ROT] = angles.z;
	}
}
