package run.samp.client.world.tuning;

import java.util.Locale;

import org.jspecify.annotations.Nullable;

import run.samp.client.ui.Words;

/** Rows of the first menu; camera is the name of the view in tuning_cameras.txt. Kinds of parts go by the beginning of their names. */
enum Section {
	PAINTJOBS("paint", null), COLOURS("base", null),
	BONNETS("bonnet", "bnt_"), VENTS("bonnet", "bntl_"), SPOILERS("spoiler", "spl_"),
	SKIRTS("skirt", "wg_"), BULLBARS("bullbar", "fbb_"), REAR_BULLBARS("rearbar", "bbb_"),
	LAMPS("lamps", "lgt_"), ROOFS("roof", "rf_"), NITRO("nitro", "nto_"), HYDRAULICS("paint", "hydralics"),
	STEREO("paint", "stereo"), WHEELS("wheel", "wheel_"), EXHAUSTS("exhaust", "exh_"),
	FRONT_BUMPERS("front", "fbmp_"), REAR_BUMPERS("rear", "rbmp_"), MISC("misc", "misc_");

	final String camera;
	private final @Nullable String prefix;

	Section(String camera, @Nullable String prefix) {
		this.camera = camera;
		this.prefix = prefix;
	}

	String title() {
		return Words.of("tuning." + name().toLowerCase(Locale.ROOT));
	}

	/** Null for the parts of the right side, which come with the left ones. */
	static @Nullable Section of(String part) {
		if (part.startsWith("wg_r_")) {
			return null;
		}
		for (Section section : values()) {
			if (section.prefix != null && part.startsWith(section.prefix)) {
				return section;
			}
		}
		return null;
	}
}
