package run.samp.client.world.people;

/** What a ped does with its feet, with the clip of the original game for it. */
public enum Gait {
	STAND("ped", "idle_stance"), WALK("ped", "walk_player"), RUN("ped", "run_player"), SPRINT("ped", "sprint_civi"),
	CROUCH("ped", "weapon_crouch"), SNEAK("ped", "guncrouchfwd"),
	LAUNCH("ped", "jump_launch", false), GLIDE("ped", "jump_glide"), FALL("ped", "fall_fall"), LAND("ped", "jump_land", false),
	THUMP("ped", "fall_land", false), COLLAPSE("ped", "fall_collapse", false),
	TREAD("swim", "swim_tread"), BREAST("swim", "swim_breast"), CRAWL("swim", "swim_crawl"), DIVE("swim", "swim_under"),
	HOVER("ped", "jetpack_idle");

	public final String library;
	public final String clip;
	public final boolean loop;

	Gait(String library, String clip) {
		this(library, clip, true);
	}

	Gait(String library, String clip, boolean loop) {
		this.library = library;
		this.clip = clip;
		this.loop = loop;
	}

	/** Upright steps look better the way Minecraft draws them: its legs do not bend. */
	public boolean vanilla() {
		return this == STAND || this == WALK || this == RUN || this == SPRINT;
	}

	public boolean swimming() {
		return this == TREAD || this == BREAST || this == CRAWL || this == DIVE;
	}
}
