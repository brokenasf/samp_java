package run.samp.client.world;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.phys.Vec3;

import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.jspecify.annotations.Nullable;

import run.samp.client.world.combat.Stance;
import run.samp.gta.anim.Puppet;
import run.samp.gta.map.Collision;
import run.samp.gta.map.GtaMap;
import run.samp.gta.map.Transform;
import run.samp.net.raknet.Bits;

/** Models of the game fastened to the parts of a Minecraft body: accessories and the weapon in the hand. */
public final class Costume {
	private static final float PIXEL = 1 / 16f;
	private static final float MODEL_SCALE = 0.9375f;
	/** Heads and limbs of Minecraft are thicker than those of the game, and the items grow with them. */
	private static final float HEAD_SCALE = 1.9f;
	private static final float BODY_SCALE = 1.25f;
	private static final float DISTANCE = 90;
	private static final int WEAPON_SLOT = -1;
	private static final int STUFF_SLOT = -3;
	private static final int SPINE = 1;
	private static final int JETPACK = 370;
	private static final int PARACHUTE = 46;
	private static final int SECOND_SLOT = -2;
	private static final int RIGHT_HAND = 6;
	private static final int LEFT_HAND = 5;
	/** Things of the server larger or farther than this, in metres, are not shown before the eyes. */
	private static final float HANDY = 0.4f;
	/** Models of the weapons by their numbers, from the brass knuckles to the parachute. */
	private static final int[] WEAPONS = {0, 331, 333, 334, 335, 336, 337, 338, 339, 341, 321, 322, 323, 324, 325, 326, 342, 343, 344, 0, 0, 0, 346,
			347, 348, 349, 350, 351, 352, 353, 355, 356, 372, 357, 358, 359, 360, 361, 362, 363, 364, 365, 366, 367, 368, 369, 371};

	/** Where a bone of the game sits on the model; axes tell where its x, y and z point: Up, Down, Left, Right, Front, Back. */
	private record Bone(int part, float x, float y, float z, String axes) {
	}

	private static final Bone[] BONES = {
			new Bone(Puppet.BODY, 0, 6, 0, "UFL"), new Bone(Puppet.HEAD, 0, -2, 0, "UFL"),
			new Bone(Puppet.LEFT_ARM, 0, 0, 0, "DBL"), new Bone(Puppet.RIGHT_ARM, 0, 0, 0, "DBL"),
			new Bone(Puppet.LEFT_ARM, 0, 8, 0, "DRB"), new Bone(Puppet.RIGHT_ARM, 0, 8, 0, "DLF"),
			new Bone(Puppet.LEFT_LEG, 0, 0, 0, "DFR"), new Bone(Puppet.RIGHT_LEG, 0, 0, 0, "DFR"),
			new Bone(Puppet.LEFT_LEG, 0, 10, 0, "DFR"), new Bone(Puppet.RIGHT_LEG, 0, 10, 0, "DFR"),
			new Bone(Puppet.RIGHT_LEG, 0, 5.5f, 0, "DFR"), new Bone(Puppet.LEFT_LEG, 0, 5.5f, 0, "DFR"),
			new Bone(Puppet.LEFT_ARM, 0, 4, 0, "DBL"), new Bone(Puppet.RIGHT_ARM, 0, 4, 0, "DBL"),
			new Bone(Puppet.BODY, 0.6f, 0, 0, "LBU"), new Bone(Puppet.BODY, -0.6f, 0, 0, "RBD"),
			new Bone(Puppet.BODY, 0, 0, 0, "UFL"), new Bone(Puppet.HEAD, 0, -1, -2, "FDL")};

	/** joint: directions of the bone when the item was drawn last; colours are only kept for the answer of the editor. */
	public record Item(SampObject.Custom placement, int bone, float[] offset, float[] turn, float[] scale, int[] colours, Transform joint) {
		Item(SampObject.Custom placement, int bone, float[] offset, float[] turn, float[] scale) {
			this(placement, bone, offset, turn, scale, new int[2], new Transform());
		}

		public boolean left() {
			return bone == LEFT_HAND;
		}

		/** Puts the model to a bone given without the place of the eyes; the matrix is changed. */
		public void put(Matrix4f m, Vec3 from) {
			m.translate(offset[0], offset[1], offset[2]).rotateX((float) Math.toRadians(turn[0])).rotateY((float) Math.toRadians(turn[1]))
					.rotateZ((float) Math.toRadians(turn[2])).scale(scale[0], scale[1], scale[2]);
			Costume.turn(m, placement.transform);
			placement.transform.position((float) (from.x + m.m30()), (float) -(from.z + m.m32()), (float) (from.y + m.m31()));
		}
	}

	private final GtaMap map;
	private final Map<Integer, Item> items = new HashMap<>();
	private int weapon;
	private boolean twin;
	/** Set by the fight, which moves the hands with the weapon. */
	public @Nullable Stance stance;
	/** x, y, z and turns of the six parts as they were drawn last. */
	private float @Nullable [] parts;

	Costume(GtaMap map) {
		this.map = map;
	}

	/** Body of the "attached object" message after the id of the player. */
	void change(Bits in) {
		int slot = in.u32();
		if (!in.bit()) {
			items.remove(slot);
			return;
		}
		GtaMap.Model model = map.models.get(in.u32());
		int bone = in.u32();
		float[] offset = in.vector();
		float[] turn = in.vector();
		float[] scale = in.vector();
		if (model != null && bone >= 1 && bone <= BONES.length) {
			items.put(slot, new Item(new SampObject.Custom(model, DISTANCE), bone, offset, turn, scale, new int[] {in.u32(), in.u32()}, new Transform()));
		}
	}

	/** What the server has fastened at a slot; the editor changes its numbers in place. */
	public @Nullable Item accessory(int slot) {
		return slot < 0 ? null : items.get(slot);
	}

	public void arm(int id) {
		arm(id, twin && id == weapon);
	}

	/** Takes a weapon into the right hand or one into each. */
	public void arm(int id, boolean both) {
		if (id == weapon && both == twin) {
			return;
		}
		weapon = id;
		twin = both;
		GtaMap.Model model = map.models.get(model(id));
		if (id == PARACHUTE && model != null) {
			// CVisibilityPlugins, 0x732FD4: the only weapon that is worn on the back.
			items.remove(SECOND_SLOT);
			items.put(WEAPON_SLOT, new Item(new SampObject.Custom(model, DISTANCE), SPINE, new float[] {0.1f, -0.15f, 0}, new float[] {0, 90, 0}, new float[] {1, 1, 1}));
			return;
		}
		hold(WEAPON_SLOT, model, RIGHT_HAND);
		hold(SECOND_SLOT, both ? model : null, LEFT_HAND);
	}

	/** Model of a weapon, or 0 for bare hands. */
	public static int model(int id) {
		return id < WEAPONS.length ? WEAPONS[id] : 0;
	}

	private void hold(int slot, GtaMap.@Nullable Model model, int hand) {
		if (model == null) {
			items.remove(slot);
		} else {
			items.put(slot, new Item(new SampObject.Custom(model, DISTANCE), hand, new float[3], new float[3], new float[] {1, 1, 1}));
		}
	}

	/** Things in the hands: the weapons first, then a bottle, then what the server has fastened there, unless it would hide the view. */
	public List<Item> inHands() {
		List<Item> result = new ArrayList<>();
		for (int slot : new int[] {WEAPON_SLOT, SECOND_SLOT, STUFF_SLOT}) {
			Item item = items.get(slot);
			if (item != null && item.bone != SPINE) {
				result.add(item);
			}
		}
		items.forEach((slot, item) -> {
			if (slot >= 0 && (item.bone == RIGHT_HAND || item.left()) && small(item)) {
				result.add(item);
			}
		});
		return result;
	}

	private boolean small(Item item) {
		Collision shape = map.collision(item.placement.model);
		float size = Math.max(item.scale[0], Math.max(item.scale[1], item.scale[2]));
		return (shape == null || shape.radius * size < HANDY) && new Vector3f(item.offset).length() < HANDY;
	}

	public int weapon() {
		return weapon;
	}

	/** A bottle or a cigarette in the hand, a jetpack on the back; 0 takes it away. */
	public void hold(int model, float... offset) {
		GtaMap.Model stuff = map.models.get(model);
		if (stuff == null) {
			items.remove(STUFF_SLOT);
			return;
		}
		boolean back = model == JETPACK;
		items.put(STUFF_SLOT, new Item(new SampObject.Custom(stuff, DISTANCE), back ? SPINE : RIGHT_HAND, offset, back ? new float[] {0, 90, 0} : new float[3],
				new float[] {1, 1, 1}));
	}

	public boolean empty() {
		return items.isEmpty();
	}

	/** Remembers the pose of the model that is being drawn; the items follow it one frame later. */
	public void follow(ModelPart... order) {
		if (parts == null) {
			parts = new float[order.length * 6];
		}
		for (int i = 0; i < order.length; i++) {
			ModelPart part = order[i];
			float[] values = {part.x, part.y, part.z, part.xRot, part.yRot, part.zRot};
			System.arraycopy(values, 0, parts, i * 6, 6);
		}
	}

	void collect(Collection<SampObject.Custom> visible, AbstractClientPlayer body, float partial, boolean head) {
		if (parts == null || items.isEmpty() || body.isDeadOrDying() || body.deathTime > 0) {
			return;
		}
		Vec3 at = body.getPosition(partial);
		for (Item item : items.values()) {
			Bone bone = BONES[item.bone - 1];
			if (!head && bone.part == Puppet.HEAD) {
				continue;
			}
			int p = bone.part * 6;
			// The offset from the body keeps the numbers small; the world position is added at the end.
			Matrix4f m = new Matrix4f().rotateY((float) Math.toRadians(180 - body.getPreciseBodyRotation(partial))).scale(body.getScale())
					.scale(-MODEL_SCALE, -MODEL_SCALE, MODEL_SCALE).translate(0, -1.501f, 0)
					.translate(parts[p] * PIXEL, parts[p + 1] * PIXEL, parts[p + 2] * PIXEL).rotateZYX(parts[p + 5], parts[p + 4], parts[p + 3])
					.translate(bone.x * PIXEL, bone.y * PIXEL, bone.z * PIXEL).mul(axes(bone.axes)).scale((bone.part == Puppet.HEAD ? HEAD_SCALE : BODY_SCALE) / MODEL_SCALE);
			turn(m, item.joint);
			item.put(m, at);
			visible.add(item.placement);
		}
	}

	/** Takes the directions of a matrix from the axes of Minecraft to those of the game. */
	private static void turn(Matrix4f m, Transform out) {
		float[] t = out.m;
		t[0] = m.m00();
		t[1] = -m.m02();
		t[2] = m.m01();
		t[3] = m.m10();
		t[4] = -m.m12();
		t[5] = m.m11();
		t[6] = m.m20();
		t[7] = -m.m22();
		t[8] = m.m21();
	}

	/** Axes of the model: x to the left, y down, z back. */
	private static Matrix4f axes(String letters) {
		Matrix4f result = new Matrix4f();
		for (int column = 0; column < 3; column++) {
			char way = letters.charAt(column);
			result.setColumn(column, new Vector4f(way == 'L' ? 1 : way == 'R' ? -1 : 0, way == 'D' ? 1 : way == 'U' ? -1 : 0,
					way == 'B' ? 1 : way == 'F' ? -1 : 0, 0));
		}
		return result;
	}

	void clear() {
		items.clear();
		weapon = 0;
		twin = false;
		stance = null;
		parts = null;
	}
}
