package run.samp.client.world.combat;

import java.util.Collection;
import java.util.List;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import org.joml.Matrix4f;
import org.joml.Vector3f;

import run.samp.client.world.Costume;
import run.samp.client.world.SampObject;

/** What the own player holds before the eyes. As in Minecraft, the old thing drops out of sight and the new one rises from there. */
final class InHand {
	/** Part of the way in a tick, and how much of it is left when the things are exchanged. */
	private static final float STEP = 0.4f;
	private static final float GONE = 0.1f;
	/** The whole way in metres. */
	private static final float DROP = 0.6f;

	private List<Costume.Item> things = List.of();
	private int weapon;
	private float height;
	private float before;

	void tick(List<Costume.Item> next, int armed) {
		before = height;
		boolean same = armed == weapon && same(things, next);
		height += Math.clamp((same ? 1 : 0) - height, -STEP, STEP);
		if (same || height < GONE) {
			things = next;
			weapon = armed;
		}
	}

	private static boolean same(List<Costume.Item> a, List<Costume.Item> b) {
		if (a.size() != b.size()) {
			return false;
		}
		for (int i = 0; i < a.size(); i++) {
			if (a.get(i).placement().model != b.get(i).placement().model || a.get(i).bone() != b.get(i).bone()) {
				return false;
			}
		}
		return true;
	}

	/** The weapon that is seen: for a moment after a change it is still the old one. */
	int weapon() {
		return weapon;
	}

	/** Nothing but fists, with or without knuckles. */
	boolean bare() {
		return weapon <= 1 && things.size() <= weapon;
	}

	/** The left hand holds a thing of its own. */
	boolean twin() {
		return things.stream().anyMatch(Costume.Item::left);
	}

	/** How far the hands are below their place, in metres. */
	float lowered(float partial) {
		return DROP * (1 - Mth.lerp(partial, before, height));
	}

	/**
	 * Shows the things; cold weapons stand upright and fall forward in a blow.
	 *
	 * @param view from the axes before the eyes (to the right, up and back) to those of the world, without the place of the eyes
	 */
	void show(Collection<SampObject.Custom> visible, Vec3 eye, Matrix4f view, Vector3f grip, float swing) {
		float lean = weapon > 0 && weapon < Guns.GRENADE ? (float) Math.toRadians(20 + 70 * swing) : 0;
		for (Costume.Item thing : things) {
			// The bone of the hand has its x along the arm, y to the left and z up.
			Matrix4f place = new Matrix4f(view).translate(thing.left() ? -grip.x : grip.x, grip.y, grip.z).rotateX(-lean)
					.mul(new Matrix4f(0, 0, -1, 0, -1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 1));
			thing.put(place, eye);
			visible.add(thing.placement());
		}
	}

	/** Where the weapon in the right hand has been put, in Minecraft axes. */
	Vec3 place() {
		var at = things.getFirst().placement().transform;
		return new Vec3(at.x, at.z, -at.y);
	}
}
