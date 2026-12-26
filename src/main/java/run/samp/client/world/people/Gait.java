package run.samp.client.world.people;

/** What a ped does with its feet, with the clip of the original game for it. */
public enum Gait {
	STAND("ped", "idle_stance", 4), WALK("ped", "walk_player", 4), RUN("ped", "run_player", 4), SPRINT("ped", "sprint_civi", 2),
	CROUCH("ped", "weapon_crouch", 4), SNEAK("ped", "guncrouchfwd", 8), RETREAT("ped", "guncrouchbwd", 8),
	LAUNCH("ped", "jump_launch", 8, false), GLIDE("ped", "jump_glide", 4), DROP("ped", "fall_glide", 4), FALL("ped", "fall_fall", 4),
	LAND("ped", "jump_land", 100, false), THUMP("ped", "fall_land", 100, false), COLLAPSE("ped", "fall_collapse", 100, false),
	TREAD("swim", "swim_tread", 8), BREAST("swim", "swim_breast", 2), CRAWL("swim", "swim_crawl", 2), DIVE("swim", "swim_under", 4),
	HOVER("ped", "jetpack_idle", 4);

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

	public boolean crouched() {
		return this == CROUCH || this == SNEAK || this == RETREAT;
	}

	public boolean swimming() {
		return this == TREAD || this == BREAST || this == CRAWL || this == DIVE;
	}
}
