package run.samp.client.world.tuning;

import org.jspecify.annotations.Nullable;

/** Rows of the first menu; camera is the name of the view in tuning_cameras.txt. Kinds of parts go by the beginning of their names. */
enum Section {
	PAINTJOBS("Покрасочные работы", "paint", null), COLOURS("Цвета", "base", null),
	BONNETS("Капот", "bonnet", "bnt_"), VENTS("Вентиляция", "bonnet", "bntl_"), SPOILERS("Спойлеры", "spoiler", "spl_"),
	SKIRTS("Боковые юбки", "skirt", "wg_"), BULLBARS("Передняя решётка", "bullbar", "fbb_"), REAR_BULLBARS("Задняя решётка", "rearbar", "bbb_"),
	LAMPS("Огни", "lamps", "lgt_"), ROOFS("Крыша", "roof", "rf_"), NITRO("Азот", "nitro", "nto_"), HYDRAULICS("Гидравлика", "paint", "hydralics"),
	STEREO("Стерео", "paint", "stereo"), WHEELS("Колёса", "wheel", "wheel_"), EXHAUSTS("Глушители", "exhaust", "exh_"),
	FRONT_BUMPERS("Передний бампер", "front", "fbmp_"), REAR_BUMPERS("Задний бампер", "rear", "rbmp_"), MISC("Разное", "misc", "misc_");

	final String title;
	final String camera;
	private final @Nullable String prefix;

	Section(String title, String camera, @Nullable String prefix) {
		this.title = title;
		this.camera = camera;
		this.prefix = prefix;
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
