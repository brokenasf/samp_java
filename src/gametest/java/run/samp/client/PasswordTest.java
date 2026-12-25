package run.samp.client;

import java.io.IOException;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.client.gui.screens.AlertScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;

import run.samp.client.ui.ClassScreen;
import run.samp.client.ui.NickScreen;
import run.samp.net.FakeServer;

/** A server with a password: the field appears, a wrong word is refused with a message, the right one lets in. */
public final class PasswordTest implements FabricClientGameTest {
	@Override
	public void runTest(ClientGameTestContext context) {
		if (System.getenv("SAMP_QUICK") != null || System.getenv("SAMP_LIVE") != null) {
			return;
		}
		try (FakeServer server = new FakeServer()) {
			server.password = "grove";
			ask(context, server, "ballas");
			context.waitFor(client -> client.gui.screen() instanceof AlertScreen, 1200);
			context.waitTicks(20);
			context.takeScreenshot("password-wrong");
			if (context.computeOnClient(client -> Samp.session() != null || client.level != null)) {
				throw new AssertionError("the refused session goes on");
			}
		} catch (IOException error) {
			throw new IllegalStateException(error);
		}
		try (FakeServer server = new FakeServer()) {
			server.password = "grove";
			ask(context, server, "grove");
			context.waitFor(client -> client.gui.screen() instanceof ClassScreen, 1200);
			context.runOnClient(client -> client.disconnectFromWorld(Component.literal("done")));
			context.waitFor(client -> client.level == null && client.getSingleplayerServer() == null && Samp.session() == null, 400);
			context.setScreen(TitleScreen::new);
		} catch (IOException error) {
			throw new IllegalStateException(error);
		}
	}

	private static void ask(ClientGameTestContext context, FakeServer server, String password) {
		context.setScreen(() -> new NickScreen(new TitleScreen(), "samp://127.0.0.1:" + server.port()));
		context.waitFor(client -> client.gui.screen() instanceof NickScreen nick && nick.locked(), 200);
		context.runOnClient(client -> ((NickScreen) client.gui.screen()).fill("Carl_Tester", password));
		context.waitTicks(3);
		context.takeScreenshot("password-field");
		context.runOnClient(client -> ((NickScreen) client.gui.screen()).enter("Carl_Tester", password));
		context.waitTicks(1);
	}
}
