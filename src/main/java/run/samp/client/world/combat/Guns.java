package run.samp.client.world.combat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Weapons of the game by their SA-MP numbers, from data/weapon.dat and data/melee.dat. */
public final class Guns {
	public static final int FISTS = 0;
	public static final int GRENADE = 16;
	public static final int TEARGAS = 17;
	public static final int MOLOTOV = 18;
	public static final int SHOTGUN = 25;
	public static final int SAWNOFF = 26;
	public static final int COMBAT_SHOTGUN = 27;
	public static final int SNIPER = 34;
	public static final int ROCKET = 35;
	public static final int HEAT_ROCKET = 36;
	public static final int FLAMETHROWER = 37;
	public static final int SATCHEL = 39;
	public static final int DETONATOR = 40;
	public static final int SPRAYCAN = 41;
	public static final int EXTINGUISHER = 42;
	public static final int CAMERA = 43;
	public static final int PARACHUTE = 46;
	public static final int EXPLOSION = 51;
	/** The best skill, which every player of SA-MP starts with. */
	public static final int MASTER = 999;

	private static final int CAN_AIM = 1;
	private static final int ONE_ARM = 0x2;
	private static final int MOVE_AIM = 0x10;
	private static final int MOVE_FIRE = 0x20;
	private static final int TWIN = 0x800;
	private static final int RELOAD = 0x1000;
	private static final int LONG_RELOAD = 0x8000;
	private static final int FIRST_GUN = 22;
	/** Animations of the original run at thirty frames per second. */
	private static final float FRAME = 1000 / 30f;
	/** The part of the damage of a blow that a player without training deals. */
	private static final float STRENGTH = 0.8f;

	private static final List<String> NAMES = List.of("unarmed", "brassknuckle", "golfclub", "nightstick", "knife", "baseballbat", "shovel",
			"poolcue", "katana", "chainsaw", "dildo1", "dildo2", "vibe1", "vibe2", "flowers", "cane", "grenade", "teargas", "molotov", "rocket",
			"rocket_hs", "freefall_bomb", "pistol", "pistol_silenced", "desert_eagle", "shotgun", "sawnoff", "spas12", "micro_uzi", "mp5", "ak47",
			"m4", "tec9", "countryrifle", "sniperrifle", "rlauncher", "rlauncher_hs", "fthrower", "minigun", "satchel_charge", "detonator",
			"spraycan", "extinguisher", "camera", "nightvision", "infrared", "parachute");

	/** Milliseconds of the firing animation: where it is held while aiming, where it starts over and when the shot leaves. */
	public record Cycle(float start, float end, float fire) {
		float period() {
			return end - start;
		}
	}

	/** One line of weapon.dat; damage is what the original computes before it is scaled for players. */
	public record Gun(int id, int model, int slot, boolean melee, float range, String group, int clip, int damage, float[] muzzle, int required,
			float accuracy, float speed, Cycle standing, Cycle crouching, int flags) {
		boolean aimsWalking() {
			return (flags & MOVE_AIM) != 0;
		}

		/** Of a hundred: the player is a little less steady with weapons that can be aimed at somebody, 0x685A39. */
		int steadiness() {
			return (flags & CAN_AIM) != 0 ? 95 : 100;
		}

		/** Changes the clip with a movement of its own; the others go on with the clip of firing and shoot at its next turn. */
		boolean reloads() {
			return (flags & RELOAD) != 0;
		}

		boolean firesWalking() {
			return (flags & MOVE_FIRE) != 0;
		}

		/** Aimed with the arm alone, while the body walks as always. */
		boolean oneArm() {
			return (flags & ONE_ARM) != 0;
		}

		/** How far along the barrel the left hand holds it, in metres; zero for one-handed weapons. */
		float support() {
			return melee ? 0 : switch (group) {
				case "rifle", "riflebad", "sniper", "shotgun", "shotgunbad", "buddy", "uzi", "uzibad", "flame" -> muzzle[0] * 0.55f;
				case "rocket" -> 0.2f;
				default -> 0;
			};
		}

		/** Carried in both hands by a master. */
		boolean twin() {
			return (flags & TWIN) != 0;
		}
	}

	/** One blow: milliseconds to the hit and to the next blow. */
	public record Blow(float hit, float chain, int damage) {
	}

	private final Map<Integer, Gun[]> guns = new HashMap<>();
	private final Map<String, Blow[]> combos = new HashMap<>();
	/** Milliseconds of reloading by animation group. */
	private final Map<String, Integer> reloads = new HashMap<>();

	Guns(Path root) throws IOException {
		for (String line : lines(root.resolve("data/weapon.dat"))) {
			String[] f = line.split("\\s+");
			switch (f[0].charAt(0)) {
				case '$' -> gun(f);
				case '%' -> reloads.put(f[1], reload(f));
				case '\u00A3' -> {
					int id = NAMES.indexOf(f[1]);
					guns.put(id, new Gun[] {null, new Gun(id, number(f[5]), number(f[7]), true, Float.parseFloat(f[4]), f[8], 1, 0, new float[3], 0, 1,
							1, null, null, MOVE_AIM | MOVE_FIRE), null});
				}
				default -> {
				}
			}
		}
		String combo = "";
		for (String line : lines(root.resolve("data/melee.dat"))) {
			String[] f = line.split("\\s+");
			int blow = List.of("attack1", "attack2", "attack3", "aground", "amoving").indexOf(f[0]);
			if (f[0].equals("start_combo")) {
				combo = f[1];
				combos.put(combo, new Blow[5]);
			} else if (blow >= 0) {
				combos.get(combo)[blow] = new Blow(Float.parseFloat(f[1]) * FRAME, Float.parseFloat(f[2]) * FRAME, (int) (number(f[5]) * STRENGTH));
			}
		}
	}

	static List<String> lines(Path file) throws IOException {
		return Files.readAllLines(file, StandardCharsets.ISO_8859_1).stream().map(line -> line.strip().toLowerCase(Locale.ROOT))
				.filter(line -> !line.isEmpty() && line.charAt(0) != '#').toList();
	}

	private static int number(String text) {
		return Integer.parseInt(text);
	}

	private void gun(String[] f) {
		int id = NAMES.indexOf(f[1]);
		float[] v = new float[f.length];
		for (int i = 11; i < 24; i++) {
			v[i] = Float.parseFloat(f[i]);
		}
		int level = number(f[14]);
		if (id < 0 || level > 2) {
			return;
		}
		guns.computeIfAbsent(id, key -> new Gun[3])[level] = new Gun(id, number(f[5]), number(f[7]), false, Float.parseFloat(f[4]), f[8],
				number(f[9]), number(f[10]), new float[] {v[11], v[12], v[13]}, number(f[15]), v[16], v[17],
				new Cycle(v[18] * FRAME, v[19] * FRAME, v[20] * FRAME), new Cycle(v[21] * FRAME, v[22] * FRAME, v[23] * FRAME),
				Integer.parseInt(f[25], 16));
	}

	/** The first sample later than 400 ms ends the reloading. */
	private static int reload(String[] f) {
		for (int column : new int[] {6, 8, 7, 9}) {
			int time = number(f[column]) + 100;
			if (time > 400) {
				return time;
			}
		}
		return 400;
	}

	/** Null for a number that is not a weapon a player can hold. */
	public Gun get(int id, int skill) {
		Gun[] levels = guns.get(id);
		if (levels == null || id > GRENADE + 2 && id < FIRST_GUN) {
			return null;
		}
		return levels[2] != null && skill >= levels[2].required ? levels[2]
				: levels[1] != null && (levels[0] == null || skill >= levels[1].required) ? levels[1] : levels[0];
	}

	/** Milliseconds between the last shot of a clip and the next one. */
	int reload(Gun gun) {
		if ((gun.flags & RELOAD) != 0) {
			return gun.twin() ? 2000 : 1000;
		}
		return (gun.flags & LONG_RELOAD) != 0 ? 1000 : reloads.getOrDefault(gun.group, 400);
	}

	/** Blows of a weapon: three in a row, one at somebody lying and one while running. */
	Blow[] blows(int weapon, int style) {
		String combo = weapon <= 1 ? "unarmed_" + (style >= 5 && style <= 7 ? style - 3 : 1) : guns.get(weapon)[1].group;
		return combos.get(combo);
	}

	/** Index of the weapon in the skills of the protocol, or -1. */
	static int skill(int weapon) {
		return weapon == 32 ? 6 : weapon == 33 || weapon == SNIPER ? 10 : weapon >= FIRST_GUN && weapon <= 31 ? weapon - FIRST_GUN : -1;
	}

	static boolean pellets(int weapon) {
		return weapon >= SHOTGUN && weapon <= COMBAT_SHOTGUN;
	}

	/** Shoots along a line at once. */
	static boolean bullets(int weapon) {
		return weapon >= FIRST_GUN && weapon <= SNIPER || weapon == 38;
	}

	/** Fired by a driver to the side. */
	static boolean driveBy(int weapon) {
		return weapon == 28 || weapon == 29 || weapon == 32;
	}

	/** Leaves a jet while the trigger is held. */
	static boolean jet(int weapon) {
		return weapon == FLAMETHROWER || weapon == SPRAYCAN || weapon == EXTINGUISHER;
	}

	static boolean thrown(int weapon) {
		return weapon >= GRENADE && weapon <= MOLOTOV || weapon == SATCHEL;
	}

	/** Aimed with the right button. */
	static boolean aimed(int weapon) {
		return weapon >= FIRST_GUN && weapon <= CAMERA && weapon != SATCHEL && weapon != DETONATOR;
	}

	/** Looked through while aiming. */
	static boolean scoped(int weapon) {
		return weapon == SNIPER || weapon == CAMERA;
	}

	/** The original sends a pressed trigger of these only while they have ammunition. */
	static boolean needsAmmo(int weapon) {
		return weapon >= GRENADE && weapon != PARACHUTE;
	}

	/** Whether its ammunition is shown. */
	public static boolean counted(int weapon) {
		return needsAmmo(weapon) && weapon != DETONATOR && weapon != 44 && weapon != 45;
	}
}
