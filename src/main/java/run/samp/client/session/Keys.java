package run.samp.client.session;

import com.mojang.blaze3d.platform.InputConstants;

import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;

/** Controls while playing on a server: Shift sprints, Alt walks, C or Ctrl crouches. The settings of Minecraft stay as they are. */
final class Keys {
	private Keys() {
	}

	/** The slow step instead of the run. */
	static boolean walking() {
		return Minecraft.getInstance().gui.screen() == null && InputConstants.isKeyDown(InputConstants.KEY_LALT);
	}

	/** Overrides what the keyboard has done to the vanilla mappings; runs before the player moves. */
	static void apply(Minecraft client) {
		if (client.gui.screen() != null) {
			return;
		}
		Options options = client.options;
		options.keySprint.setDown(InputConstants.isKeyDown(InputConstants.KEY_LSHIFT));
		options.keyShift.setDown(InputConstants.isKeyDown(InputConstants.KEY_C) || InputConstants.isKeyDown(InputConstants.KEY_LCONTROL));
	}
}
