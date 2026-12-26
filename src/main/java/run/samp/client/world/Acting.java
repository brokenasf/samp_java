package run.samp.client.world;

import java.util.List;
import java.util.Locale;
import java.util.Set;

import net.minecraft.util.Util;

import org.joml.Quaternionf;
import org.jspecify.annotations.Nullable;

import run.samp.client.world.combat.Stance;
import run.samp.client.world.people.Gait;
import run.samp.gta.anim.Animation;
import run.samp.gta.anim.Animations;
import run.samp.gta.anim.Puppet;
import run.samp.gta.anim.Walks;
import run.samp.gta.vehicle.Seating;
import run.samp.net.raknet.Bits;

/** The clips of the original game that a player or an actor performs over the movement of Minecraft. */
public final class Acting {
	/** Parts of the model as {@link Puppet} writes them; without legs the last two are left to Minecraft. */
	public record Frame(float[] parts, float weight, boolean legs) {
		/** This pose with the legs of another one. */
		public Frame over(Frame steps) {
			float[] mixed = parts.clone();
			int arms = 4 * Puppet.STRIDE;
			System.arraycopy(steps.parts, arms, mixed, arms, mixed.length - arms);
			return new Frame(mixed, weight, steps.legs);
		}

	}

	/** Seconds of the fade at the end of a clip. */
	private static final float FADE = 0.25f;
	/** Moment of the block at which the arms stay up, 6 frames of data/melee.dat. */
	private static final float BLOCKED = 0.2f;
	/** Appearance of the clips of movement, per second. */
	private static final int STEP_RATE = 8;
	/** Kilometres per hour from which the feet of a cyclist go round. */
	private static final int PEDALLING = 3;
	/** Bit of the packed value for ordinary movement; the number below it is still the clip that is seen. */
	private static final int MOVING = 1 << 31;
	private static final int LOOP = 1 << 24;
	private static final int LOCK_X = 1 << 25;
	private static final int LOCK_Y = 1 << 26;
	private static final int FREEZE = 1 << 27;
	/** Somebody drinks from the machine and then swallows. */
	private static final int VENDING = 0x1804067C;
	/** The original does not play this library. */
	private static final String REFUSED = "sex";
	private static final int JETPACK = 2;
	private static final int DANCE = 5;
	private static final int LAST_DANCE = 8;
	private static final int HANDS_UP = 10;
	private static final int PHONE = 11;
	private static final int CUFFED = 24;
	private static final int CARRY = 25;
	private static final int URINATE = 68;
	private static final String[][] DANCES = {{"wop", "dance_loop"}, {"gfunk", "dance_loop"}, {"runningman", "dance_loop"},
			{"strip", "str_loop_b"}};
	private static final String[] STRIP = {"strip_a", "strip_b", "strip_c", "strip_d", "strip_e", "strip_f", "strip_g", "str_a2b", "str_b2a", "str_b2c",
			"str_c1", "str_c2", "str_c2b", "str_a2b", "str_b2c", "str_c2"};
	/** Movements that the packets do not tell from ordinary steps, by the beginnings of the clip names. */
	private static final String[] TOLD = {"car_", "climb_", "bike", "wf_", "bmx_", "mtb_", "choppa_", "quad_", "truck_", "van_", "bus_",
			"coach_", "dozer_", "kart_", "bf_", "vortex_", "tank_", "plane_", "ev_", "crouch_roll", "getup", "kd_", "ko_", "jump_", "fall_",
			"run_stop", "idle_tired", "fightidle", "fightsh", "fighta_block", "fightb_block", "fightc_block", "fightd_block", "fightb_idle", "fightc_idle",
			"fightd_idle", "bat_block", "bat_idle", "knife_block", "weapon_knifeidle", "sword_block", "sword_idle", "dildo_block", "dildo_idle", "idle_csaw"};
	/** Those of them that go on until the next one. */
	private static final Set<String> ENDLESS = Set.of("jump_glide", "fall_glide", "fall_fall", "climb_idle", "crouch_roll_l", "crouch_roll_r",
			"idle_tired", "fightidle", "fightsh_fwd", "fightsh_bwd", "fightsh_left", "fightsh_right", "fightb_idle", "fightc_idle", "fightd_idle", "bat_idle",
			"weapon_knifeidle", "sword_idle", "dildo_idle", "idle_csaw");
	/** The body is put to the place of these at once, so nothing may be mixed into them. */
	private static final Set<String> SUDDEN = Set.of("climb_pull", "climb_stand", "climb_stand_finish", "climb_jump_b", "climb_jump2fall");
	private static final int AT_ONCE = 1000;
	/** Beginnings of the clips over which the hands go on fighting. */
	private static final List<String> FIGHTS = List.of("fight", "bat_idle", "weapon_knifeidle", "sword_idle", "dildo_idle", "idle_csaw");
	private static final String SHUFFLE = "fightsh";
	private static final String CLIMB = "climb_";

	/** One clip with its own clock. */
	private final class Track {
		private @Nullable Animation clip;
		private Animation.@Nullable Pose before;
		private final Animation.Pose shown = new Animation.Pose();
		private float speed;
		private boolean loop;
		private boolean lockX;
		private boolean lockY;
		private boolean freeze;
		private float limit;
		private double started;
		private double ended;
		/** The clip stops at this moment. */
		private float last = Float.MAX_VALUE;

		boolean play(@Nullable Animation next, float rate, boolean looped, boolean x, boolean y, boolean hold, int time) {
			if (next == null) {
				return false;
			}
			before = clip == null ? null : new Animation.Pose().set(shown);
			clip = next;
			speed = rate;
			loop = looped || time > 0 && !hold;
			lockX = x;
			lockY = y;
			freeze = hold;
			limit = time > 0 ? time / 1000f : 0;
			started = now();
			ended = 0;
			last = Float.MAX_VALUE;
			return true;
		}

		boolean running() {
			return clip != null && ended == 0;
		}

		void end() {
			if (running()) {
				ended = now();
			}
		}

		/** Ends a clip that has played to its end, whether anyone draws it or not. */
		void expire() {
			float time = time();
			if (running() && (limit > 0 && time > limit || !loop && !freeze && time > clip.duration)) {
				ended = now();
			}
		}

		float time() {
			return (float) (now() - started);
		}

		/** Prepares {@link #shown} over the pose below it; the result is the share of this clip, 0 when it is over. */
		float sample(Animation.Pose below) {
			if (clip == null) {
				return 0;
			}
			expire();
			float time = time();
			float rise = speed > 0 ? Math.min(1, speed * time) : 1;
			float fall = ended == 0 ? 1 : 1 - (float) (now() - ended) / FADE;
			if (fall <= 0) {
				clip = null;
				return 0;
			}
			shown.set(below);
			clip.sample(Math.min(time, last), loop, shown);
			if (lockX) {
				shown.y = 0;
				shown.x = lockY ? 0 : shown.x;
			}
			if (before != null && rise < 1) {
				Animation.Pose mixed = new Animation.Pose().set(before);
				mixed.blend(shown, rise);
				shown.set(mixed);
				rise = 1;
			}
			return rise * fall;
		}
	}

	private final Animations animations;
	/** Clips of steps, jumps and swimming, and above them those of servers and special actions. */
	private final Track steps = new Track();
	private final Track act = new Track();
	private final Animation.Pose pose = new Animation.Pose();
	private boolean scripted;
	private int packed;
	private int sent;
	/** The movement whose clip the original would have begun last: walking begins the clip of the run too, and a run after a sprint begins none. */
	private Gait begun = Gait.STAND;
	private int action;
	private Gait gait = Gait.STAND;
	/** Clips of the steps, which differ between the skins. */
	public Walks.@Nullable Style style;
	/** Clip number told by the packet for a movement that cannot be guessed. */
	private int told;
	private float travelled;
	/** How the body leans in a fall or under a canopy, in the axes of the ped; null for an upright one. */
	public @Nullable Quaternionf tilt;
	/** Library, stance and block of the way in which the own player fights. */
	public String[] guard = {"ped", "fightidle", "fighta_block"};

	Acting(Animations animations) {
		this.animations = animations;
	}

	private static double now() {
		return Util.getMillis() / 1000.0;
	}

	/** Body of the "apply animation" messages after the id of the player. */
	public void command(Bits in) {
		String library = in.string8();
		String name = in.string8();
		float rate = in.real();
		boolean looped = in.bit();
		boolean x = in.bit();
		boolean y = in.bit();
		boolean hold = in.bit();
		int time = in.u32();
		if (library.equalsIgnoreCase(REFUSED)) {
			return;
		}
		scripted = true;
		start(library, name, rate, looped, x, y, hold, time);
	}

	/** Plays a clip as the servers do, so that the others are told about it. */
	private void start(String library, String name, float rate, boolean looped, boolean x, boolean y, boolean hold, int time) {
		if (act.play(animations.find(library, name), rate, looped, x, y, hold, time)) {
			travelled = 0;
			sent = animations.index(library, name) | (int) rate << 16 & 0xFF0000 | (act.loop ? LOOP : 0) | (x ? LOCK_X : 0) | (y ? LOCK_Y : 0)
					| (hold ? FREEZE : 0) | (time > 0 ? 2 : time < 0 ? 1 : 0) << 28;
		}
	}

	/** A clip that a script of the game plays; the others are told about it as about those of servers. */
	public void task(String library, String name, float rate, boolean looped, boolean x, boolean y, boolean hold, int time) {
		scripted = true;
		start(library, name, rate, looped, x, y, hold, time);
	}

	private boolean falls() {
		return act.clip != null && (act.clip.name.startsWith("fall_skydive") || act.clip.name.startsWith("para_"));
	}

	/** Plays a clip of the game once and holds its last frame until {@link #stop} or the next clip. */
	public void perform(Animation clip) {
		scripted = true;
		act.play(clip, STEP_RATE, false, true, true, true, 0);
		sent = movement(clip.name, STEP_RATE);
	}

	/** The clips of the game. */
	public Animations animations() {
		return animations;
	}

	/**
	 * The pose on a seat, with the hips where Minecraft has them.
	 *
	 * @param steer from -1, the wheel to the left, to 1
	 * @param tilt  how the vehicle lies, in the axes of the model
	 */
	public @Nullable Frame seated(Seating seating, boolean driver, float speed, float steer, Quaternionf tilt) {
		List<@Nullable Animation> clips = seating.pose(animations, driver, speed > PEDALLING);
		Animation still = clips.getFirst();
		if (still == null) {
			return null;
		}
		Animation.Pose sitting = new Animation.Pose().set(animations.idle);
		still.sample((float) now(), true, sitting);
		Animation aside = clips.get(steer < 0 ? 1 : 2);
		if (aside != null && steer != 0) {
			Animation.Pose turned = new Animation.Pose().set(sitting);
			aside.sample(aside.duration, false, turned);
			sitting.blend(turned, Math.min(1, Math.abs(steer)));
		}
		float[] parts = new float[6 * Puppet.STRIDE];
		Puppet.pose(animations.skeleton, sitting, false, false, parts);
		Puppet.seat(parts, tilt);
		return new Frame(parts, 1, true);
	}

	/** The value of a movement packet; only a change starts or stops something. */
	void follow(int value, int special) {
		told = value < 0 ? told(value & 0xFFFF) : 0;
		int next = value < 0 ? 0 : value;
		if (next != packed) {
			int previous = packed;
			packed = next;
			scripted = false;
			if (next != 0) {
				act.play(animations.find(next & 0xFFFF), next >>> 16 & 255, (next & LOOP) != 0, (next & LOCK_X) != 0, (next & LOCK_Y) != 0,
						(next & FREEZE) != 0, (next >>> 28 & 3) == 2 ? 1 : 0);
			} else if (previous == VENDING) {
				scripted = act.play(animations.find("vending", "vend_eat_p"), 4, false, false, false, false, -1);
			}
		}
		if (next == 0 && !scripted && special == action && !lasting(special)) {
			end();
		}
		if (special != action) {
			special(special);
		}
	}

	private int told(int index) {
		Animation clip = animations.find(index);
		if (clip != null) {
			for (String start : TOLD) {
				if (clip.name.startsWith(start)) {
					return index;
				}
			}
		}
		return 0;
	}

	private static boolean lasting(int special) {
		return special == HANDS_UP || special == PHONE || special == CUFFED || special == CARRY || special == URINATE;
	}

	/** Model that a special action puts on the body, 0 without one, and its place on the bone. */
	static int stuff(int action) {
		return switch (action) {
			case JETPACK -> 370;
			case 20 -> 1543;
			case 21 -> 1485;
			case 22 -> 1486;
			case 23 -> 1546;
			default -> 0;
		};
	}

	static float[] grip(int action) {
		return switch (action) {
			case 20 -> new float[] {0.05f, 0.03f, -0.3f};
			case 22 -> new float[] {0.05f, 0.03f, -0.05f};
			case 23 -> new float[] {0.04f, 0.1f, -0.02f};
			default -> new float[3];
		};
	}

	/** Begins or ends a special action of the protocol. */
	public void special(int next) {
		if (lasting(action) || action >= DANCE && action <= LAST_DANCE) {
			end();
		}
		action = next;
		switch (next) {
			case HANDS_UP -> {
				act.play(animations.find("ped", "handsup"), 4, false, false, false, true, 0);
				sent = movement("handsup", 4);
			}
			case PHONE -> {
				act.play(animations.find("ped", "phone_talk"), 4, true, false, false, false, 0);
				sent = movement("phone_talk", 4);
			}
			case CUFFED -> act.play(animations.cuffed, 8, true, false, false, true, 0);
			case CARRY -> act.play(animations.carrying, 8, true, false, false, true, 0);
			case URINATE -> start("paulnmac", "piss_loop", 4, true, false, false, false, -1);
			default -> {
			}
		}
	}

	/** The special action that is shown. */
	public int action() {
		return action;
	}

	/** The dance of the own player; the others see it as an ordinary clip. again: the server has not just begun it. */
	public void dance(int style, boolean again) {
		action = style;
		String[] name = DANCES[Math.clamp(style - DANCE, 0, DANCES.length - 1)];
		start(name[0], name[1], again ? 4 : 16, true, false, false, false, again ? 0 : -1);
	}

	/** One figure of the dance, 0 to 15, as the keys of movement choose it: CPed::ProcessDancing. */
	public void figure(int style, int move, boolean woman) {
		String library = DANCES[Math.clamp(style - DANCE, 0, DANCES.length - 1)][0];
		start(library, style == LAST_DANCE ? STRIP[move] : (woman ? "dance_g" : "dance_b") + (move + 1), 4, false, false, false, false, 0);
	}

	/** Raises the bottle or the cigarette that is in the hand. */
	public void sip(boolean cigarette, boolean woman) {
		if (cigarette) {
			start("gangs", "smkcig_prtl", 700, false, false, false, false, 2750);
		} else {
			start("bar", woman ? "dnk_stndf_loop" : "dnk_stndm_loop", 4, false, false, false, false, -1);
		}
	}

	/** Lets the clip fade away. */
	void end() {
		act.end();
		sent = 0;
	}

	/** Stops at once. */
	public void stop() {
		act.clip = null;
		steps.clip = null;
		told = 0;
		scripted = false;
		packed = 0;
		sent = 0;
		action = 0;
		gait = Gait.STAND;
		begun = gait;
	}

	/** How the body moves at this tick. */
	public void move(Gait next) {
		Animation clip = told != 0 ? animations.find(told) : animations.find(next == Gait.GUARD || next == Gait.BLOCK ? guard[0] : next.library, clip(next));
		if (told != 0 && next == Gait.STAND && named(SHUFFLE)) {
			// The original begins no clip when the feet stop, so the number stays.
			clip = animations.find(guard[0], guard[1]);
		}
		if (next != gait) {
			begun = next == Gait.GUARD && begun.shuffles() ? begun : next != Gait.WALK && next != Gait.RUN ? next : begun == Gait.SPRINT && gait.vanilla() ? Gait.SPRINT : Gait.RUN;
			if (sent < 0 && act.clip != null && !act.clip.legs()) {
				sent = 0; // The clip of the step is the later one now, while the hand keeps the phone.
			}
		}
		gait = next;
		act.expire();
		if (clip == null) {
			steps.end();
		} else if (!steps.running() || steps.clip != clip) {
			boolean loop = told == 0 ? next.loop : ENDLESS.contains(clip.name.toLowerCase(Locale.ROOT));
			String name = clip.name.toLowerCase(Locale.ROOT);
			boolean climbs = name.startsWith(CLIMB);
			steps.play(clip, SUDDEN.contains(name) ? AT_ONCE : STEP_RATE, loop, !climbs, !climbs, !loop, 0);
			steps.last = name.endsWith("_block") ? BLOCKED : steps.last;
		}
	}

	private boolean named(String start) {
		Animation clip = told == 0 ? null : animations.find(told);
		return clip != null && clip.name.toLowerCase(Locale.ROOT).startsWith(start);
	}

	/** Holds the clip of the movement in its first frame. */
	public void pause() {
		steps.started = now();
	}

	/** Moment of the clip of the movement, from 0 to 1. */
	public float phase() {
		return steps.clip == null || steps.clip.duration <= 0 ? 0 : steps.time() / steps.clip.duration % 1;
	}

	/** Somebody whom the packets show on an edge: their body jumps from place to place. */
	boolean climbs() {
		return named(CLIMB);
	}

	/** True while a clip of the whole body goes on. */
	public boolean busy() {
		return act.running() && act.clip.legs();
	}

	/** True without a clip over the movement. */
	public boolean quiet() {
		return !act.running();
	}

	/** Metres to the right and forward that the clip has carried the ped since the last call. */
	public float[] travel() {
		if (!act.running() || !act.lockX) {
			return new float[2];
		}
		Animation clip = act.clip;
		float from = travelled;
		float to = act.time();
		travelled = to;
		float[] end = root(clip, clip.duration);
		float[] start = root(clip, 0);
		int laps = act.loop && clip.duration > 0 ? (int) (to / clip.duration) - (int) (from / clip.duration) : 0;
		float[] a = root(clip, act.loop && clip.duration > 0 ? from % clip.duration : from);
		float[] b = root(clip, act.loop && clip.duration > 0 ? to % clip.duration : to);
		return new float[] {act.lockY ? b[0] - a[0] + laps * (end[0] - start[0]) : 0, b[1] - a[1] + laps * (end[1] - start[1])};
	}

	private static float[] root(Animation clip, float time) {
		Animation.Pose at = new Animation.Pose();
		clip.sample(time, false, at);
		return new float[] {at.x, at.y};
	}

	/** What the own player reports in movement packets: the clip of a server, or the last one of the game with the highest bit. */
	public int packed() {
		return act.running() && sent != 0 ? sent : movement(clip(begun), begun.rate);
	}

	/** The same for somebody who holds a weapon; a clip of the whole body is above that of the hands. */
	public int packed(@Nullable Stance stance) {
		String clip = stance == null || busy() || act.running() && sent > 0 || gait.whole() ? null : stance.leading();
		return clip == null ? packed() : movement(clip, STEP_RATE);
	}

	/** CPed::PackQueuedAnimation. */
	private int movement(String clip, int rate) {
		return animations.movement(clip) | rate << 16 | MOVING;
	}

	private String clip(Gait gait) {
		return style == null ? gait.clip : switch (gait) {
			case WALK -> style.clips()[0];
			case RUN -> style.clips()[1];
			case SPRINT -> style.clips()[2];
			case STAND -> style.clips()[3];
			case GUARD -> guard[1];
			case BLOCK -> guard[2];
			default -> gait.clip;
		};
	}

	/** Only the ordinary steps move the body, so a weapon may take the arms. */
	public boolean plain() {
		return (told == 0 ? gait.upright() : FIGHTS.stream().anyMatch(this::named)) && !act.running();
	}

	/** The pose at this moment, or null when Minecraft animates alone. */
	public @Nullable Frame frame() {
		pose.set(animations.idle);
		float weight = steps.sample(pose);
		boolean legs = weight > 0;
		if (legs) {
			pose.set(steps.shown);
		}
		float over = act.sample(pose);
		if (over > 0) {
			pose.blend(act.shown, legs ? over : 1);
			weight = Math.max(weight, over);
			legs |= act.clip.legs();
		}
		if (weight <= 0) {
			return null;
		}
		float[] parts = new float[6 * Puppet.STRIDE];
		Puppet.pose(animations.skeleton, pose, false, false, parts);
		if (tilt != null && falls()) {
			Puppet.lean(parts, tilt);
		}
		return new Frame(parts, weight, legs);
	}
}
