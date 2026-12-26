package run.samp.client.world.people;

/** What a ped does with its feet, with the clip of the original game for it. */
public enum Gait {
	STAND("ped", "idle_stance", 4), WALK("ped", "walk_player", 4), RUN("ped", "run_player", 4), SPRINT("ped", "sprint_civi", 2),
	CROUCH("ped", "weapon_crouch", 4), SNEAK("ped", "guncrouchfwd", 8), RETREAT("ped", "guncrouchbwd", 8),
	LAUNCH("ped", "jump_launch", 8, false), GLIDE("ped", "jump_glide", 4), DROP("ped", "fall_glide", 4), FALL("ped", "fall_fall", 4),
	LAND("ped", "jump_land", 100, false), THUMP("ped", "fall_land", 100, false), COLLAPSE("ped", "fall_collapse", 100, false),
	TREAD("swim", "swim_tread", 8), BREAST("swim", "swim_breast", 2), CRAWL("swim", "swim_crawl", 2), DIVE("swim", "swim_under", 4),
	HOVER("ped", "jetpack_idle", 4),
	LAUNCH_RIGHT("ped", "jump_launch_r", 8, false), TIRED("ped", "idle_tired", 4),
	SKID("ped", "run_stop", 8, false), SKID_RIGHT("ped", "run_stopr", 8, false),
	ROLL_LEFT("ped", "crouch_roll_l", 8, false), ROLL_RIGHT("ped", "crouch_roll_r", 8, false),
	/** The clips of these two depend on the weapon and the fighting style. */
	GUARD("ped", "fightidle", 4), BLOCK("ped", "fighta_block", 8, false),
	SHUFFLE_AHEAD("ped", "fightsh_fwd", 8), SHUFFLE_BACK("ped", "fightsh_bwd", 8), SHUFFLE_LEFT("ped", "fightsh_left", 8),
	SHUFFLE_RIGHT("ped", "fightsh_right", 8),
	/** From the hands on the edge to the feet on it or beyond it; the body is put to the place of the next clip at once. */
	GRAB("ped", "climb_jump", 8, false), HANG("ped", "climb_idle", 4), PULL("ped", "climb_pull", 1000, false),
	STAND_UP("ped", "climb_stand", 1000, false), STEP_UP("ped", "climb_stand_finish", 1000, false), VAULT("ped", "climb_jump_b", 1000, false),
	LET_GO("ped", "climb_jump2fall", 1000, false);

	public final String library;
	public final String clip;
	public final boolean loop;
	/** How fast the original lets the clip appear, per second; its packets carry the number. */
	public final int rate;

	Gait(String library, String clip, int rate) {
		this(library, clip, rate, true);
	}

	Gait(String library, String clip, int rate, boolean loop) {
		this.rate = rate;
		this.library = library;
		this.clip = clip;
		this.loop = loop;
	}

	/** Upright steps look better the way Minecraft draws them: its legs do not bend. */
	public boolean vanilla() {
		return this == STAND || this == WALK || this == RUN || this == SPRINT;
	}

	/** The hands are free for a weapon, a blow or a jerk of pain. */
	public boolean upright() {
		return vanilla() || this == TIRED || this == GUARD || shuffles();
	}

	public boolean shuffles() {
		return this == SHUFFLE_AHEAD || this == SHUFFLE_BACK || this == SHUFFLE_LEFT || this == SHUFFLE_RIGHT;
	}

	/** Nothing goes on in the hands meanwhile. */
	public boolean whole() {
		return ordinal() >= GRAB.ordinal() || this == ROLL_LEFT || this == ROLL_RIGHT || this == SKID || this == SKID_RIGHT || this == BLOCK;
	}

	public boolean flies() {
		return this == LAUNCH || this == LAUNCH_RIGHT || this == GLIDE || this == DROP || this == FALL;
	}

	public boolean lands() {
		return this == LAND || this == THUMP || this == COLLAPSE;
	}

	public boolean crouched() {
		return this == CROUCH || this == SNEAK || this == RETREAT || this == ROLL_LEFT || this == ROLL_RIGHT;
	}

	public boolean swimming() {
		return this == TREAD || this == BREAST || this == CRAWL || this == DIVE;
	}
}
