package run.samp.client;

import java.io.IOException;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.client.CameraType;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;

import run.samp.client.ui.ClassScreen;
import run.samp.net.FakeServer;
import run.samp.net.raknet.Bits;

/** Furniture that the game itself puts into rooms: a shop, a house and an office. */
public final class InteriorTest implements FabricClientGameTest {
	private ClientGameTestContext context;
	private FakeServer server;

	@Override
	public void runTest(ClientGameTestContext context) {
		if (System.getenv("SAMP_QUICK") != null || System.getenv("SAMP_LIVE") != null) {
			return;
		}
		this.context = context;
		CameraType before = context.computeOnClient(client -> client.options.getCameraType());
		try (FakeServer server = new FakeServer()) {
			this.server = server;
			context.runOnClient(client -> Samp.connect(new TitleScreen(), "samp://127.0.0.1:" + server.port(), "Carl_Tester"));
			context.waitFor(client -> client.gui.screen() instanceof ClassScreen, 1200);
			context.runOnClient(client -> Samp.session().requestSpawn());
			context.waitFor(client -> server.log.contains("spawned"), 200);
			context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));

			enter(17, -25.88f, -185.87f, 1003.55f);
			look("shop-door", 180);
			look("shop-back", 0);
			check(furniture(17, 1800, 2900, -40, -195, 0, -165) > 150, "the shop is empty");
			walk();
			enter(17, -20, -174.5f, 1003.55f);
			look("shop-aisle", 90);

			enter(5, 226.3f, 1114.24f, 1080.99f);
			look("house-hall", 270);
			enter(5, 237.5f, 1115.5f, 1081.1f);
			look("house-kitchen", 180);
			enter(5, 245, 1108, 1081.1f);
			look("house-lounge", 0);
			look("house-lounge-back", 180);

			enter(3, 366, 188, 1014.2f);
			look("office", 90);

			// Furnished by the map itself.
			enter(10, 363, -75, 1001.5f);
			look("burger-shot", 315);
			enter(15, 207.7f, -109, 1005.5f);
			look("clothes", 180);
		} catch (IOException error) {
			throw new IllegalStateException(error);
		}
		context.runOnClient(client -> client.options.setCameraType(before));
		context.runOnClient(client -> client.disconnectFromWorld(Component.literal("done")));
		context.waitFor(client -> client.level == null && client.getSingleplayerServer() == null && Samp.session() == null, 400);
		context.setScreen(TitleScreen::new);
	}

	private void enter(int area, float x, float y, float z) {
		server.push(156, new Bits().u8(area));
		server.push(12, FakeServer.vector(new Bits(), x, y, z));
		context.waitTicks(10);
		context.waitFor(client -> Samp.session().settled(), 1200);
		context.waitTicks(20);
		Vec3 at = context.computeOnClient(client -> client.player.position());
		check(Math.abs(at.y - z) < 1.5, "fell out of area " + area + ": " + at);
	}

	/** Yaw of Minecraft: 180 looks north in the game, 270 east. */
	private void look(String name, float yaw) {
		context.runOnClient(client -> {
			client.player.setYRot(yaw);
			client.player.setXRot(12);
		});
		context.waitTicks(5);
		context.takeScreenshot(name);
	}

	/** From the way in to the shelves nothing may stop the player. */
	private void walk() {
		context.runOnClient(client -> client.player.setYRot(180));
		double from = context.computeOnClient(client -> client.player.getZ());
		context.getInput().holdKeyFor(options -> options.keyUp, 15);
		double way = Math.abs(context.computeOnClient(client -> client.player.getZ()) - from);
		check(way > 1.5, "the way from the door is blocked after " + way);
	}

	private long furniture(int area, int first, int last, float x0, float y0, float x1, float y1) {
		return context.computeOnClient(client -> Samp.session().map().placements.stream()
				.filter(p -> p.area == area && p.model.id() >= first && p.model.id() <= last
						&& p.transform.x > x0 && p.transform.x < x1 && p.transform.y > y0 && p.transform.y < y1)
				.count());
	}

	private static void check(boolean condition, String message) {
		if (!condition) {
			throw new AssertionError(message);
		}
	}
}
