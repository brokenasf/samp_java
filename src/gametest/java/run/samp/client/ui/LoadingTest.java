package run.samp.client.ui;

import java.io.IOException;
import java.util.LinkedHashSet;
import java.util.Set;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.GenericMessageScreen;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;

import run.samp.client.Samp;
import run.samp.net.FakeServer;

/** The loading pictures: their order, their shape in windows of several sizes, and nothing of Minecraft between them on the way in. */
public final class LoadingTest implements FabricClientGameTest {
	private static final int[][] WINDOWS = {{854, 480}, {1920, 1080}, {1024, 768}, {600, 900}};

	@Override
	public void runTest(ClientGameTestContext context) {
		if (System.getenv("SAMP_QUICK") != null || System.getenv("SAMP_LIVE") != null) {
			return;
		}
		for (int[] window : WINDOWS) {
			LoadingArt.Frame frame = LoadingArt.frame(window[0], window[1]);
			check(Math.abs(frame.width() / frame.height() - 4f / 3) < 0.001f && frame.x() >= 0 && frame.y() >= 0
					&& (frame.x() < 0.01f || frame.y() < 0.01f), "the picture does not fit " + window[0] + "x" + window[1]);
		}
		context.setScreen(Pictures::new);
		context.runOnClient(client -> LoadingArt.restart(true));
		sizes(context, "loading-title", 1500);
		sleep(context, 5000);
		sizes(context, "loading-first", 1500);
		sleep(context, 3000);
		context.takeScreenshot("loading-second");
		join(context);
		context.runOnClient(client -> client.disconnectFromWorld(Component.literal("done")));
		context.waitFor(client -> client.level == null && client.getSingleplayerServer() == null && Samp.session() == null, 400);
		context.setScreen(TitleScreen::new);
	}

	private static void join(ClientGameTestContext context) {
		Set<String> seen = new LinkedHashSet<>();
		try (FakeServer server = new FakeServer()) {
			context.runOnClient(client -> Samp.connect(new TitleScreen(), "samp://127.0.0.1:" + server.port(), "Carl_Tester"));
			int shots = 0;
			String name = "";
			for (int tick = 0; tick < 1200 && !name.equals(ClassScreen.class.getName()); tick++) {
				name = context.computeOnClient(client -> client.gui.screen() == null ? "none" : client.gui.screen().getClass().getName());
				if (seen.add(name) || tick % 40 == 20) {
					context.takeScreenshot("loading-join-" + shots++);
				}
				context.waitTick();
			}
		} catch (IOException error) {
			throw new IllegalStateException(error);
		}
		seen.removeAll(Set.of("none", ClassScreen.class.getName(), GenericMessageScreen.class.getName(), LevelLoadingScreen.class.getName()));
		check(seen.isEmpty(), "other screens on the way into the server: " + seen);
	}

	/** Waits for the time of the pictures, which do not count ticks. */
	private static void sleep(ClientGameTestContext context, long millis) {
		long end = System.currentTimeMillis() + millis;
		while (System.currentTimeMillis() < end) {
			context.waitTick();
		}
	}

	private static void sizes(ClientGameTestContext context, String name, long wait) {
		sleep(context, wait);
		for (int[] window : WINDOWS) {
			context.getInput().resizeWindow(window[0], window[1]);
			context.waitTick();
			context.takeScreenshot(name + "-" + window[0]);
		}
		context.getInput().resizeWindow(WINDOWS[0][0], WINDOWS[0][1]);
	}

	private static void check(boolean condition, String what) {
		if (!condition) {
			throw new AssertionError(what);
		}
	}

	private static final class Pictures extends Screen {
		Pictures() {
			super(Component.literal("pictures"));
		}

		@Override
		public void extractBackground(GuiGraphicsExtractor graphics) {
			LoadingArt.draw(graphics, 1, 0.6f, null);
		}
	}
}
