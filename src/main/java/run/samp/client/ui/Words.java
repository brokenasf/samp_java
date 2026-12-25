package run.samp.client.ui;

import net.minecraft.client.resources.language.I18n;

/** Texts of the mod in the language chosen in Minecraft; they lie in assets/sampworld/lang. */
public final class Words {
	private Words() {
	}

	public static String of(String key, Object... values) {
		return I18n.get("sampworld." + key, values);
	}
}
