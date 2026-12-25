package run.samp.net.message;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.jspecify.annotations.Nullable;

import run.samp.net.raknet.Bits;
import run.samp.net.raknet.Tables;

/** Bodies of the SA-MP 0.3.7 messages used by the client. */
public final class Messages {
	private static final int FOOT = 207;
	/** The two high bits next to the weapon belong to the aim. */
	private static final int WEAPON = 0x3F;
	public static final int NO_ENTITY = 0xFFFF;
	private static final int DIALOG_LIMIT = 4096;
	private static final int MATERIALS = 16;
	private static final int NAME_LIMIT = 32;
	private static final int TEXT_LIMIT = 2048;
	private static final int VEHICLE_MODELS = 212;

	/**
	 * Rules of the game mode. Rates are milliseconds between movement packets; markers: 0 hides the players on the radar, 1 shows
	 * everyone, 2 only those nearby; compensation: 1 and 2 let the client report its hits, 1 also in the old way of aiming.
	 */
	public record Init(boolean zoneNames, boolean cjWalk, boolean allowWeapons, float chatRadius, boolean stunts, float tagDistance, boolean noEntrances,
			boolean manualVehicles, int classes, int player, boolean tags, int markers, int hour, int weather, float gravity, boolean lan,
			int deathMoney, boolean instantKill, int footRate, int carRate, int aimRate, int compensation, String name, int friendlyFire) {
	}

	public record Spawn(int skin, float[] position, float angle, int[] weapons, int[] ammo) {
	}

	public record Dialog(int id, int style, String title, String first, String second, String body) {
	}

	/**
	 * A replaced texture. model: -1 keeps the texture and changes the colour only, 0 is a blank one. colour is r, g, b, a from the lowest
	 * byte, 0 leaves it alone.
	 */
	public record Texturing(int slot, int model, String txd, String texture, int colour) implements Material {
	}

	/** A text painted on the slot. Colours are ARGB; alignment: 0 left, 1 centre, 2 right. */
	public record Lettering(int slot, int size, String font, int fontSize, boolean bold, int colour, int background, int alignment, String text)
			implements Material {
	}

	/** What the server puts on one of the sixteen material slots of an object. */
	public sealed interface Material {
		int slot();
	}

	/** The object may hang on a vehicle or on another object; without both the last three are not used. */
	public record Obj(int id, int model, float[] position, float[] angles, float distance, boolean ghost, int vehicle, int object, float[] offset,
			float[] turn, boolean turns, List<Material> materials) {
	}

	/**
	 * rotation is w, x, y, z; velocity is in metres per fiftieth of a second; surface is the vehicle, or the object plus 2000, that carries
	 * the player at the offset; animation is a clip number with flags.
	 */
	public record Foot(int leftRight, int upDown, int keys, float[] position, float[] rotation, int health, int armour, int weapon, int action,
			float[] velocity, int surface, float[] offset, int animation) {
	}

	private Messages() {
	}

	public static Init init(Bits in) {
		boolean zoneNames = in.bit();
		boolean cjWalk = in.bit();
		boolean allowWeapons = in.bit();
		boolean limited = in.bit();
		float chatRadius = in.f32();
		boolean stunts = in.bit();
		float tagDistance = in.real();
		boolean noEntrances = in.bit();
		in.bit(); // the original checks walls in front of the names whatever the server says
		boolean manualVehicles = in.bit();
		int classes = in.u32();
		int player = in.u16();
		boolean tags = in.bit();
		int markers = in.u32();
		int hour = in.u8() % 24;
		int weather = in.u8();
		float gravity = in.real();
		boolean lan = in.bit();
		int deathMoney = in.u32();
		boolean instantKill = in.bit();
		int footRate = in.u32();
		int carRate = in.u32();
		int aimRate = in.u32();
		in.u32(); // rate multiplier, unused by the original as well
		int compensation = in.u32();
		String name = in.string8();
		in.raw(VEHICLE_MODELS);
		return new Init(zoneNames, cjWalk, allowWeapons, limited ? chatRadius : 0, stunts, tagDistance, noEntrances, manualVehicles, classes, player,
				tags, markers, hour, weather, gravity, lan, deathMoney, instantKill, footRate, carRate, aimRate, compensation, name, in.u32());
	}

	public static Spawn spawn(Bits in) {
		in.u8();
		int skin = in.u32();
		in.u8();
		return new Spawn(skin, in.vector(), in.real(), new int[] {in.u32(), in.u32(), in.u32()}, new int[] {in.u32(), in.u32(), in.u32()});
	}

	public static Dialog dialog(Bits in) {
		return new Dialog(in.i16(), in.u8(), in.string8(), in.string8(), in.string8(), Tables.text(in, DIALOG_LIMIT));
	}

	/** Null for materials that the original refuses: a slot out of range or a name that is too long. */
	public static @Nullable Material material(Bits in) {
		int kind = in.u8();
		int slot = in.u8();
		if (kind == 1) {
			int model = in.i16();
			String txd = in.string8().toLowerCase(Locale.ROOT);
			String texture = in.string8().toLowerCase(Locale.ROOT);
			int colour = in.u32();
			return slot >= MATERIALS || txd.length() >= NAME_LIMIT || texture.length() >= NAME_LIMIT ? null
					: new Texturing(slot, model, txd, texture, colour);
		}
		if (kind != 2) {
			throw new Bits.WireException("material kind " + kind);
		}
		int size = in.u8();
		String font = in.string8();
		int fontSize = in.u8();
		boolean bold = in.u8() != 0;
		int colour = in.u32();
		int background = in.u32();
		int alignment = in.u8();
		String text = Tables.text(in, TEXT_LIMIT);
		return slot >= MATERIALS || font.length() >= NAME_LIMIT || text.isEmpty() ? null
				: new Lettering(slot, size, font, fontSize, bold, colour, background, alignment, text);
	}

	public static Obj object(Bits in) {
		int id = in.u16();
		int model = in.u32();
		float[] position = in.vector();
		float[] angles = in.vector();
		float distance = in.real();
		boolean ghost = in.u8() != 0;
		int vehicle = in.u16();
		int object = in.u16();
		boolean attached = vehicle != NO_ENTITY || object != NO_ENTITY;
		float[] offset = attached ? in.vector() : new float[3];
		float[] turn = attached ? in.vector() : new float[3];
		boolean turns = attached && in.u8() != 0;
		List<Material> materials = new ArrayList<>();
		for (int i = in.u8(); i > 0; i--) {
			Material material = material(in);
			if (material != null) {
				materials.add(material);
			}
		}
		return new Obj(id, model, position, angles, distance, ghost, vehicle, object, offset, turn, turns, materials);
	}

	/** Server form, after the packet id and the player index. */
	public static Foot foot(Bits in) {
		int leftRight = in.bit() ? in.i16() : 0;
		int upDown = in.bit() ? in.i16() : 0;
		int keys = in.u16();
		float[] position = in.vector();
		float[] rotation = in.quaternion();
		int condition = in.u8();
		int weapon = in.u8() & WEAPON;
		int action = in.u8();
		float[] velocity = in.velocity();
		boolean carried = in.bit();
		int surface = carried ? in.u16() : 0;
		float[] offset = carried ? in.vector() : new float[3];
		return new Foot(leftRight, upDown, keys, position, rotation, percent(condition >> 4), percent(condition & 15), weapon, action, velocity,
				surface, offset, in.bit() ? in.u32() : 0);
	}

	private static int percent(int packed) {
		return packed == 15 ? 100 : packed * 7;
	}

	/** Client form. */
	public static Bits foot(Foot value) {
		Bits out = new Bits().u8(FOOT).u16(value.leftRight).u16(value.upDown).u16(value.keys);
		floats(out, value.position);
		floats(out, value.rotation);
		out.u8(value.health).u8(value.armour).u8(value.weapon).u8(value.action);
		floats(out, value.velocity);
		floats(out, value.offset);
		return out.u16(value.surface).u32(value.animation);
	}

	private static void floats(Bits out, float[] values) {
		for (float value : values) {
			out.f32(value);
		}
	}
}
