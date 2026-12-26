package run.samp.client.world.people;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

import net.minecraft.util.Util;

import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.jspecify.annotations.Nullable;

import run.samp.client.world.SampObject;
import run.samp.gta.map.Cloth;
import run.samp.gta.map.GtaMap;
import run.samp.gta.map.Transform;

/** The open parachute over one player: object 3131 of the game with its own clips, fastened to the middle of the body. */
public final class Canopy {
	private static final int MODEL = 3131;
	private static final int WEAPON = 46;
	private static final String LIBRARY = "parachute:";
	private static final String OPENS = "para_open_o";
	private static final String LANDS = "para_land_o";
	private static final float DISTANCE = 100;
	/** Small enough not to be seen while its poses are being loaded. */
	private static final float FOLDED = 0.001f;

	private final GtaMap map;
	private @Nullable String clip;
	private boolean loops;
	private long since;
	/** Milliseconds in which it grows to its size after the opening. */
	private int unfolds;
	private long opened;
	private SampObject.@Nullable Custom shown;
	/** The place where it was dropped, or null while it hangs over somebody. */
	private @Nullable Transform left;
	/** The last packed clip of the player and the poses that have to be ready. */
	private int packed;
	private List<SampObject.Custom> folded = List.of();

	public Canopy(GtaMap map) {
		this.map = map;
	}

	/** Loads what the opening is going to show. */
	void prepare() {
		GtaMap.Model model = map.models.get(MODEL);
		if (model != null && folded.isEmpty()) {
			folded = new ArrayList<>();
			for (String name : new String[] {OPENS, "para_float_o"}) {
				map.cloth(model).poses(model, name).forEach(pose -> folded.add(new SampObject.Custom(pose, DISTANCE)));
			}
		}
	}

	/** Opens at once, or grows for so many milliseconds. */
	void open(int growing) {
		folded = List.of();
		left = null;
		unfolds = growing;
		opened = Util.getMillis();
		play(OPENS, false);
	}

	void play(String name, boolean looped) {
		clip = name;
		loops = looped;
		since = Util.getMillis();
	}

	public boolean open() {
		return clip != null && left == null;
	}

	/** Part of the opening that is over, from 0 to 1. */
	float unfolded() {
		return clip == null ? 0 : OPENS.equals(clip) ? Math.min(1, seconds() / duration()) : 1;
	}

	/** Falls together where it is. */
	void drop(Transform body) {
		if (clip != null) {
			left = body;
			play(LANDS, false);
		}
	}

	/** True when the dropped one lies still. */
	boolean lies() {
		return left != null && seconds() >= duration();
	}

	public void clear() {
		clip = null;
		left = null;
		packed = 0;
		folded = List.of();
	}

	/**
	 * CPed::ProcessParachuteEvent and CheckParachuteWeapon: the clips of another player open and move the canopy as long as the parachute
	 * is the weapon in the packets. True when it has just opened.
	 */
	public boolean follow(int animation, @Nullable String name, int weapon) {
		if (weapon != WEAPON) {
			clear();
			packed = animation;
			return false;
		}
		boolean changed = animation != packed;
		packed = animation;
		if (!changed || name == null || !name.startsWith(LIBRARY)) {
			return false;
		}
		String next = name.substring(LIBRARY.length());
		switch (next) {
			case "para_open" -> {
				if (!open()) {
					open(0);
				}
				return true;
			}
			case "para_decel", "para_float", "para_steerr", "para_steerl", "para_land_water" -> {
				if (!open()) {
					open(0);
				}
				play(next + "_o", !next.equals("para_land_water"));
			}
			default -> {
			}
		}
		return false;
	}

	private float seconds() {
		return (Util.getMillis() - since) / 1000f;
	}

	private float duration() {
		return map.cloth(map.models.get(MODEL)).duration(clip);
	}

	/** body: the middle of the player; tilt: how the player leans, in the axes of the body. */
	public void collect(Collection<SampObject.Custom> visible, @Nullable Transform body, @Nullable Quaternionf tilt) {
		GtaMap.Model model = map.models.get(MODEL);
		if (body == null || model == null) {
			return;
		}
		for (SampObject.Custom pose : folded) {
			put(pose, body, null, FOLDED);
			visible.add(pose);
		}
		if (clip == null) {
			return;
		}
		float at = seconds();
		float whole = duration();
		GtaMap.Model pose = Cloth.model(model, clip, loops ? at % whole : Math.min(at, whole));
		if (shown == null || !shown.model.equals(pose)) {
			SampObject.Custom next = new SampObject.Custom(pose, DISTANCE);
			next.stale = shown == null ? null : shown.model;
			shown = next;
		}
		float size = unfolds == 0 ? 1 : Math.clamp((Util.getMillis() - opened) / (float) unfolds, FOLDED, 1);
		put(shown, left == null ? body : left, left == null ? tilt : null, size);
		visible.add(shown);
	}

	private static void put(SampObject.Custom thing, Transform body, @Nullable Quaternionf tilt, float size) {
		Matrix3f turn = new Matrix3f().set(body.m);
		if (tilt != null) {
			turn.rotate(tilt);
		}
		turn.scale(size).get(thing.transform.m);
		thing.transform.position(body.x, body.y, body.z);
	}
}
