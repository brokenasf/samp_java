package run.samp.client;

import java.io.IOException;
import java.util.function.IntSupplier;

import com.mojang.blaze3d.platform.InputConstants;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;

import run.samp.client.ui.ClassScreen;
import run.samp.client.ui.hud.MapScreen;
import run.samp.net.FakeServer;
import run.samp.net.raknet.Bits;

/** Buttons that only the server reads, the indicators of the game and the map of the pause menu. */
public final class ControlsTest implements FabricClientGameTest {
	/** Places in the packets 207 and 200. */
	private static final int FOOT_KEYS = 4;
	private static final int FOOT_WEAPON = 36;
	private static final int CAR_KEYS = 6;
	private static final int CAR_WEAPON = 54;

	@Override
	public void runTest(ClientGameTestContext context) {
		if (System.getenv("SAMP_QUICK") != null || System.getenv("SAMP_LIVE") != null) {
			return;
		}
		try (FakeServer server = new FakeServer()) {
			context.runOnClient(client -> Samp.connect(new TitleScreen(), "samp://127.0.0.1:" + server.port(), "Carl_Tester"));
			context.waitFor(client -> client.gui.screen() instanceof ClassScreen, 1200);
			context.runOnClient(client -> Samp.session().requestSpawn());
			context.waitFor(client -> server.log.contains("spawned"), 200);
			context.runOnClient(client -> client.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON));
			context.waitTicks(60);
			buttons(context, server);
			map(context, server);
			chat(context, server);
		} catch (IOException error) {
			throw new IllegalStateException(error);
		}
		context.runOnClient(client -> client.disconnectFromWorld(Component.literal("done")));
		context.waitFor(client -> client.level == null && client.getSingleplayerServer() == null && Samp.session() == null, 400);
		context.setScreen(TitleScreen::new);
	}

	private static void buttons(ClientGameTestContext context, FakeServer server) {
		IntSupplier answer = () -> (server.foot[FOOT_WEAPON] & 0xFF) >>> 6;
		IntSupplier foot = () -> word(server.foot, FOOT_KEYS);
		press(context, InputConstants.KEY_Y, answer, 1);
		press(context, InputConstants.KEY_N, answer, 2);
		press(context, InputConstants.KEY_H, answer, 3);
		press(context, InputConstants.KEY_LALT, foot, 1024);
		press(context, InputConstants.KEY_LCONTROL, foot, 2);
		press(context, InputConstants.KEY_NUMPAD4, foot, 0x2000);
		press(context, InputConstants.KEY_E, foot, 0);
		check(context.computeOnClient(client -> client.gui.screen() == null), "E opened a screen of Minecraft");

		context.runOnClient(client -> Samp.session().say("/street"));
		context.waitTicks(20);
		context.getInput().pressKey(options -> options.keySwapOffhand);
		context.waitFor(client -> Samp.session().riding(), 200);
		context.waitTicks(10);
		IntSupplier car = () -> word(server.driving, CAR_KEYS);
		press(context, InputConstants.KEY_H, car, 2);
		press(context, InputConstants.KEY_LCONTROL, car, 1);
		press(context, InputConstants.KEY_LALT, car, 4);
		press(context, InputConstants.KEY_Q, car, 256);
		press(context, InputConstants.KEY_E, car, 64);
		press(context, InputConstants.KEY_SPACE, car, 128);
		press(context, InputConstants.KEY_Y, () -> (server.driving[CAR_WEAPON] & 0xFF) >>> 6, 1);
		context.takeScreenshot("hud-car");
		context.getInput().pressKey(options -> options.keySwapOffhand);
		context.waitFor(client -> !Samp.session().riding(), 200);
	}

	/** A command of the server is plain text for Minecraft and goes out as it was typed. */
	private static void chat(ClientGameTestContext context, FakeServer server) {
		context.getInput().pressKey(options -> options.keyChat);
		context.waitForScreen(ChatScreen.class);
		context.getInput().typeChars("/gps 1 2");
		context.waitTicks(5);
		context.takeScreenshot("chat-command");
		context.getInput().pressKey(InputConstants.KEY_RETURN);
		context.waitTicks(10);
		check(server.log.contains("command /gps 1 2"), "the command was not sent: " + server.log);
	}

	private static void map(ClientGameTestContext context, FakeServer server) {
		server.push(108, new Bits().u16(1).f32(2300).f32(-1800).f32(2600).f32(-1500).u32(0x9000C000));
		server.push(108, new Bits().u16(2).f32(2600).f32(-1800).f32(2800).f32(-1400).u32(0x90C000C0));
		server.push(121, new Bits().u16(2).u32(0x900000FF));
		server.push(56, FakeServer.vector(new Bits().u8(3), 2400, -1600, 13).u8(22).u32(0).u8(1));
		server.push(107, FakeServer.vector(new Bits(), 2530, -1670, 13).f32(4));
		server.push(133, new Bits().u8(4));
		server.push(66, new Bits().f32(60));
		server.push(18, new Bits().u32(12500));
		server.push(30, new Bits().u8(1));
		context.waitTicks(20);
		context.takeScreenshot("hud-street");
		context.setScreen(() -> new PauseScreen(true));
		context.waitTicks(3);
		context.takeScreenshot("pause-menu");
		context.clickScreenButton("sampworld.map");
		context.waitForScreen(MapScreen.class);
		context.waitTicks(3);
		context.takeScreenshot("map");
		int marks = server.log.size();
		context.getInput().setCursorPos(500, 200);
		context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_RIGHT);
		context.waitTicks(10);
		check(server.log.subList(marks, server.log.size()).stream().anyMatch(line -> line.startsWith("map ")), "the mark was not sent: " + server.log);
		context.takeScreenshot("map-mark");
		context.runOnClient(client -> client.gui.screen().onClose());
		check(context.computeOnClient(client -> client.gui.screen() instanceof PauseScreen), "the map did not return to the menu");
		context.runOnClient(client -> client.gui.setScreen(null));
		context.waitTicks(5);
		context.takeScreenshot("hud-mark");
	}

	private static int word(byte[] body, int at) {
		return body[at] & 0xFF | (body[at + 1] & 0xFF) << 8;
	}

	/** Holds a key for a while; its bits must be in the packets then and be gone after. */
	private static void press(ClientGameTestContext context, int key, IntSupplier seen, int bits) {
		context.getInput().holdKey(key);
		context.waitTicks(6);
		int held = seen.getAsInt();
		context.getInput().releaseKey(key);
		context.waitTicks(6);
		check(held == bits, "key " + key + " gave " + held + " instead of " + bits);
		check(seen.getAsInt() == 0, "key " + key + " stayed " + seen.getAsInt());
	}

	private static void check(boolean condition, String what) {
		if (!condition) {
			throw new AssertionError(what);
		}
	}
}
