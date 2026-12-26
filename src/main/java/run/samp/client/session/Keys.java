package run.samp.client.session;

import com.mojang.blaze3d.platform.InputConstants;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.gui.screens.Screen;

import run.samp.client.ui.ScoreScreen;

/**
 * Controls while playing on a server: Shift sprints, Alt walks, C or Ctrl crouches; in a vehicle H is the horn, Ctrl and Alt are the
 * two fire buttons, Q and E look aside and turn aircraft, 2 works the landing
 * gear, Num 2 and Num 8 lift and lower the arm of a tow truck and turn the nozzles of the Hydra, the arrows lean back and ahead. Y, N and H answer the server everywhere. The settings of Minecraft stay as they are.
 */
final class Keys {
	private static final int ACTION = 1;
	private static final int FIRE = 4;
	private static final int ENTER = 16;
	private static final int LOOK_RIGHT = 64;
	private static final int LOOK_LEFT = 256;
	private static final int SUBMISSION = 512;
	private static final int ANALOG_UP = 0x800;
	private static final int ANALOG_DOWN = 0x1000;
	private static final int ANALOG_LEFT = 0x2000;
	private static final int ANALOG_RIGHT = 0x4000;

	/** The two buttons as they are pressed, before a raised weapon takes them away from the movement. */
	private static boolean sprint;
	private static boolean jump;

	private Keys() {
	}

	/** Notes what the packets tell about the buttons. */
	static void note(Options options) {
		sprint = options.keySprint.isDown();
		jump = options.keyJump.isDown();
	}

	static boolean sprint() {
		return sprint;
	}

	static boolean jump() {
		return jump;
	}

	/** The slow step instead of the run. */
	static boolean walking() {
		return Minecraft.getInstance().gui.screen() == null && InputConstants.isKeyDown(InputConstants.KEY_LALT);
	}

	/** The horn, and the siren on vehicles that have one. */
	static boolean horn() {
		return down(InputConstants.KEY_H);
	}

	/** The landing gear of aircraft. */
	static boolean gear() {
		return down(InputConstants.KEY_2) || down(InputConstants.KEY_ADD);
	}

	/** Q and E turn the rudder of an aircraft: 1 to the right, -1 to the left. */
	static int look() {
		return (down(InputConstants.KEY_E) ? 1 : 0) - (down(InputConstants.KEY_Q) ? 1 : 0);
	}

	/** The arrows bend the rider of a bike and turn a car in the air: 1 back, -1 ahead. */
	static int lean() {
		return (down(InputConstants.KEY_DOWN) ? 1 : 0) - (down(InputConstants.KEY_UP) ? 1 : 0);
	}

	/** The arm of a tow truck: 1 up, -1 down. */
	static int arm() {
		return (down(InputConstants.KEY_NUMPAD2) ? 1 : 0) - (down(InputConstants.KEY_NUMPAD8) ? 1 : 0);
	}

	/** Bits of the buttons that only the server reads; the numbers come from CPed::GetKeys. */
	static int extra(boolean riding) {
		Options options = Minecraft.getInstance().options;
		int keys = (Minecraft.getInstance().gui.screen() == null && options.keySwapOffhand.isDown() ? ENTER : 0)
				| (down(InputConstants.KEY_NUMPAD8) ? ANALOG_UP : 0) | (down(InputConstants.KEY_NUMPAD2) ? ANALOG_DOWN : 0)
				| (down(InputConstants.KEY_NUMPAD4) ? ANALOG_LEFT : 0) | (down(InputConstants.KEY_NUMPAD6) ? ANALOG_RIGHT : 0);
		return riding
				? keys | (down(InputConstants.KEY_LCONTROL) ? ACTION : 0) | (down(InputConstants.KEY_LALT) ? FIRE : 0)
						| (down(InputConstants.KEY_Q) ? LOOK_LEFT : 0) | (down(InputConstants.KEY_E) ? LOOK_RIGHT : 0)
						| (gear() ? SUBMISSION : 0)
				: keys | (options.keyPickItem.isDown() ? SUBMISSION : 0) | (list() ? ACTION : 0);
	}

	/** Tab is the action button on foot; it opens the list of players at the same time. */
	private static boolean list() {
		Screen screen = Minecraft.getInstance().gui.screen();
		return (screen == null || screen instanceof ScoreScreen) && InputConstants.isKeyDown(InputConstants.KEY_TAB);
	}

	/** Y, N and H travel in the upper bits of the byte with the weapon, one at a time; see CPed::GetAim. */
	static int answer() {
		return (down(InputConstants.KEY_Y) ? 1 : down(InputConstants.KEY_N) ? 2 : down(InputConstants.KEY_H) ? 3 : 0) << 6;
	}

	private static boolean down(int key) {
		return Minecraft.getInstance().gui.screen() == null && InputConstants.isKeyDown(key);
	}

	/** Overrides what the keyboard has done to the vanilla mappings; runs before the player moves. */
	static void apply(Minecraft client) {
		if (client.gui.screen() != null) {
			return;
		}
		Options options = client.options;
		// These would open screens of Minecraft or throw its items.
		for (KeyMapping unused : new KeyMapping[] {options.keyInventory, options.keyDrop, options.keyAdvancements, options.keyFriends, options.keyQuickActions}) {
			while (unused.consumeClick()) {
				continue;
			}
		}
		options.keySprint.setDown(InputConstants.isKeyDown(InputConstants.KEY_LSHIFT));
		options.keyShift.setDown(InputConstants.isKeyDown(InputConstants.KEY_C) || InputConstants.isKeyDown(InputConstants.KEY_LCONTROL));
	}
}
