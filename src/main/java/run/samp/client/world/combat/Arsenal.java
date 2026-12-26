package run.samp.client.world.combat;

import java.util.Arrays;
import java.util.List;
import java.util.function.IntUnaryOperator;
import java.util.stream.IntStream;

import org.jspecify.annotations.Nullable;

import run.samp.net.raknet.Bits;

/** Weapons of the own player in the thirteen slots of the game. */
public final class Arsenal {
	static final int SLOTS = 13;
	/** Slots that Minecraft shows at once. */
	public static final int SHOWN = 9;
	/** Submachine guns. */
	private static final int SMALL = 4;
	private static final int GIFTS = 10;
	private static final int LIMIT = 99_999;
	private static final int REPEAT = 100;
	static final int NOBODY = 0xFFFF;

	/** A weapon in the row of slots; rounds is all its ammunition. */
	public record Held(int weapon, int rounds) {
	}

	private final Guns guns;
	/** Skill by weapon. */
	private final IntUnaryOperator skills;
	private final int[] weapons = new int[SLOTS];
	/** All the ammunition, that of the clip included. */
	private final int[] total = new int[SLOTS];
	private final int[] clip = new int[SLOTS];
	/** When the reloading ends, or zero. */
	private final long[] ready = new long[SLOTS];
	private int slot;

	private final int[] sentWeapons = new int[SLOTS];
	private final int[] sentTotal = new int[SLOTS];
	private int sentWeapon;
	private int aimedPlayer = NOBODY;
	private int aimedActor = NOBODY;
	private long sentAt;

	Arsenal(Guns guns, IntUnaryOperator skills) {
		this.guns = guns;
		this.skills = skills;
	}

	public int weapon() {
		return weapons[slot];
	}

	Guns.Gun gun() {
		return guns.get(weapon(), skills.applyAsInt(weapon()));
	}

	public int clip() {
		return clip[slot];
	}

	public int total() {
		return total[slot];
	}

	boolean loaded() {
		return !Guns.needsAmmo(weapon()) || total[slot] > 0;
	}

	boolean reloading() {
		return ready[slot] != 0;
	}

	/** Share of the reloading that is done; 0 without one. */
	float refilled(long now) {
		return reloading() ? Math.clamp(1 - (float) (ready[slot] - now) / guns.reload(gun()), 0f, 1f) : 0;
	}

	/** Whether the held weapon has a clip, so that its rest is worth showing. */
	public boolean clips() {
		return Guns.needsAmmo(weapon()) && gun().clip() > 1;
	}

	void give(int weapon, int ammo) {
		Guns.Gun gun = weapon == Guns.FISTS ? null : guns.get(weapon, skills.applyAsInt(weapon));
		if (gun == null) {
			return;
		}
		int at = gun.slot();
		if (weapons[at] == weapon) {
			if (at != GIFTS) {
				total[at] = Math.min(total[at] + ammo, LIMIT);
				ready[at] = 0;
				if (total[at] != 0) {
					clip[at] = Math.min(gun.clip(), total[at]);
				}
			}
		} else {
			// Shotguns, submachine guns and rifles share the ammunition inside their slots.
			total[at] = Math.min(ammo + (at >= 3 && at <= 5 ? total[at] : 0), LIMIT);
			weapons[at] = weapon;
			clip[at] = Math.min(gun.clip(), total[at]);
			ready[at] = 0;
		}
		slot = at;
	}

	/** Takes a weapon into the hand; one the player does not have changes nothing. */
	public void arm(int weapon) {
		for (int i = 0; i < SLOTS; i++) {
			if (weapons[i] == weapon && (weapon != Guns.FISTS || i == 0)) {
				slot = i;
				return;
			}
		}
	}

	public boolean has(int weapon) {
		return Arrays.stream(weapons).anyMatch(held -> held == weapon);
	}

	/** Takes one weapon away; from the hand it leaves the fists. */
	public void remove(int weapon) {
		for (int i = 0; i < SLOTS; i++) {
			if (weapons[i] == weapon) {
				weapons[i] = 0;
				total[i] = 0;
				clip[i] = 0;
				ready[i] = 0;
				slot = slot == i ? 0 : slot;
			}
		}
	}

	void ammo(int weapon, int value) {
		for (int i = 0; i < SLOTS; i++) {
			if (weapons[i] == weapon) {
				total[i] = value;
				return;
			}
		}
	}

	void clear() {
		Arrays.fill(weapons, 0);
		Arrays.fill(total, 0);
		Arrays.fill(clip, 0);
		Arrays.fill(ready, 0);
		slot = 0;
	}

	/** The driver holds the submachine gun, or nothing. */
	void drive() {
		slot = usable(SMALL) && Guns.driveBy(weapons[SMALL]) ? SMALL : 0;
	}

	private boolean usable(int at) {
		return at == 0 || weapons[at] != 0 && (!Guns.needsAmmo(weapons[at]) || total[at] > 0);
	}

	/** The next slot with something to use, up or down; the ends lead to the fists and to the last slot. */
	void turn(int step) {
		int at = slot;
		do {
			at = Math.floorMod(at + step, SLOTS);
		} while (!usable(at));
		slot = at;
	}

	/** Slots of the game shown on the screen: the fists and what can be used, up to the held weapon when there are too many. */
	private int[] shown() {
		int[] all = IntStream.range(0, SLOTS).filter(this::usable).toArray();
		int from = Math.max(0, Arrays.binarySearch(all, slot) - SHOWN + 1);
		return Arrays.copyOfRange(all, from, Math.min(all.length, from + SHOWN));
	}

	public List<Held> row() {
		return Arrays.stream(shown()).mapToObj(at -> new Held(weapons[at], total[at])).toList();
	}

	/** Place of the held weapon in the row, negative for one that has just run out. */
	public int picked() {
		return Arrays.binarySearch(shown(), slot);
	}

	/** Takes the weapon at a place of the row. */
	void pick(int place) {
		int[] shown = shown();
		if (place < shown.length) {
			slot = shown[place];
		}
	}

	/** False when the trigger clicks in vain: the clip is being changed or there is nothing left. */
	boolean fire(long now) {
		if (reloading() || !loaded()) {
			return false;
		}
		Guns.Gun gun = gun();
		if (clip[slot] <= 0) {
			clip[slot] = Math.min(gun.clip(), total[slot]);
		}
		clip[slot]--;
		total[slot]--;
		if (clip[slot] <= 0 && total[slot] > 0) {
			ready[slot] = now + guns.reload(gun);
		}
		return true;
	}

	/** Ends the reloading and puts away what has run out. */
	void tick(long now) {
		if (reloading() && now >= ready[slot]) {
			ready[slot] = 0;
			clip[slot] = Math.min(gun().clip(), total[slot]);
		}
		while (!usable(slot)) {
			slot--;
		}
	}

	/** The inventory packet with the changed slots, or null when the server knows everything. */
	@Nullable Bits report(int player, int actor, long now) {
		boolean changed = player != aimedPlayer || actor != aimedActor;
		if (!changed && weapon() == sentWeapon && now - sentAt < REPEAT) {
			return null;
		}
		aimedPlayer = player;
		aimedActor = actor;
		sentWeapon = weapon();
		Bits out = new Bits().u8(204).u16(player).u16(actor);
		for (int i = 0; i < SLOTS; i++) {
			if (weapons[i] != sentWeapons[i] || total[i] != sentTotal[i]) {
				sentWeapons[i] = weapons[i];
				sentTotal[i] = total[i];
				out.u8(i).u8(weapons[i]).u16(total[i]);
				changed = true;
			}
		}
		if (!changed) {
			return null;
		}
		sentAt = now;
		return out;
	}
}
