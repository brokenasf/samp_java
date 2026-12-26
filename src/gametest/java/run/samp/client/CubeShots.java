package run.samp.client;

import java.io.IOException;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.events.ContainerEventHandler;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.options.VideoSettingsScreen;
import net.minecraft.client.CameraType;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;

import run.samp.client.ui.ClassScreen;
import run.samp.client.render.MapRenderer;
import run.samp.net.FakeServer;
import run.samp.net.raknet.Bits;

/** Photographs the world in cubes. */
public final class CubeShots implements FabricClientGameTest {
	private static final int CAR = 60;

	private ClientGameTestContext context;
	private FakeServer server;

	@Override
	public void runTest(ClientGameTestContext context) {
		this.context = context;
		try (FakeServer server = new FakeServer()) {
			this.server = server;
			server.empty = true;
			context.getInput().resizeWindow(1920, 1080);
			context.runOnClient(client -> Samp.connect(new TitleScreen(), "samp://127.0.0.1:" + server.port(), "Carl_Johnson"));
			context.waitFor(client -> client.gui.screen() instanceof ClassScreen, 1200);
			context.runOnClient(client -> Samp.session().requestSpawn());
			context.waitFor(client -> server.log.contains("spawned"), 200);
			context.waitTicks(20);
			server.push(18, new Bits().u32(25_000));
			server.push(30, new Bits().u8(1));
			scenes();
		} catch (IOException error) {
			throw new IllegalStateException(error);
		}
		context.runOnClient(client -> client.disconnectFromWorld(Component.literal("done")));
		context.waitFor(client -> client.level == null && client.getSingleplayerServer() == null && Samp.session() == null, 400);
		context.setScreen(TitleScreen::new);
	}

	private void light(int hour, int weather) {
		server.push(152, new Bits().u8(weather));
		server.push(94, new Bits().u8(hour));
		server.push(29, new Bits().u8(hour).u8(0));
	}

	private void shot(String name, int ticks) {
		context.waitTicks(ticks);
		context.waitFor(client -> Samp.session().settled(), 1200);
		context.runOnClient(client -> client.gui.hud.getChat().clearMessages(false));
		context.waitTicks(3);
		context.takeScreenshot(name);
	}

	/** Own feet, in the axes of the game, and the view. */
	private void stand(float x, float y, float z, float yaw, float pitch) {
		context.runOnClient(client -> {
			client.player.setPos(x, z, -y);
			client.player.setDeltaMovement(Vec3.ZERO);
			client.player.setYRot(yaw);
			client.player.setXRot(pitch);
		});
		context.waitTicks(20);
		context.waitFor(client -> Samp.session().settled(), 1200);
		context.runOnClient(client -> client.player.setPos(x, Samp.session().floor(x, -y, z + 3) + 0.05, -y));
		context.waitTicks(10);
	}

	private void player(int id, String name, int skin, float x, float y, float z, float angle, int colour) {
		server.push(137, new Bits().u16(id).u32(0).u8(0).string8(name));
		server.push(32, FakeServer.vector(new Bits().u16(id).u8(255).u32(skin), x, y, z).f32(angle).u32(colour).u8(4).raw(new byte[22]));
	}

	private void act(int id, String library, String name) {
		server.push(86, new Bits().u16(id).string8(library).string8(name).f32(4.1f).bit(true).bit(false).bit(false).bit(false).u32(0));
	}

	private void vehicle(int id, int model, float x, float y, float z, float angle, int first, int second) {
		server.push(164, FakeServer.vector(new Bits().u16(id).u32(model), x, y, z).f32(angle).u8(first).u8(second).f32(1000).raw(new byte[27]).u32(-1).u32(-1));
	}

	private void sit(int id) {
		server.push(70, new Bits().u16(id).u8(0));
		context.waitFor(client -> Samp.session().riding(), 100);
		context.waitTicks(15);
	}

	private void out(int... vehicles) {
		server.push(71, new Bits());
		context.waitTicks(40);
		for (int id : vehicles) {
			server.push(165, new Bits().u16(id));
		}
	}

	private void turn(float yaw, float pitch) {
		context.runOnClient(client -> {
			client.player.setYRot(yaw);
			client.player.setXRot(pitch);
		});
	}

	private void both(String name) {
		shot(name, 5);
		measure(name);
	}

	private void measure(String name) {
		long[] start = {0};
		context.runOnClient(client -> start[0] = System.nanoTime());
		context.waitTicks(5);
		context.runOnClient(client -> Samp.LOG.info("SHOT {} fps {} triangles {}", name, client.getFps(), Samp.session().triangles()));
	}

	private void scenes() {
		context.runOnClient(client -> {
			client.options.cloudStatus().set(net.minecraft.client.CloudStatus.FANCY);
			client.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
		});
		light(8, 1);
		stand(2493, -1671, 13.4f, 270, -30);
		shot("sky-day", 40);
		// The bodies of the sky themselves, without clouds before them.
		context.runOnClient(client -> client.options.cloudStatus().set(net.minecraft.client.CloudStatus.OFF));
		shot("sky-sun", 5);
		light(23, 1);
		turn(270, -50);
		shot("sky-moon", 40);
		context.runOnClient(client -> client.options.cloudStatus().set(net.minecraft.client.CloudStatus.FANCY));
		turn(100, -45);
		shot("sky-night", 40);
		light(10, 8);
		turn(200, -20);
		shot("sky-rain", 60);
		light(13, 1);
		turn(5, 5);
		context.waitTicks(30);
		for (int kind : new int[] {0, 4}) {
			server.push(79, FakeServer.vector(new Bits(), 2492, -1682, 13.2f).u32(kind).f32(5));
			for (int step = 0; step < 3; step++) {
				context.waitTicks(step == 0 ? 7 : 9);
				context.takeScreenshot("blast-" + kind + "-" + step);
			}
			context.waitTicks(50);
		}
	}

	private static CycleButton<?> find(ContainerEventHandler in, String text) {
		for (GuiEventListener child : in.children()) {
			CycleButton<?> found = child instanceof CycleButton<?> button && button.getMessage().getString().contains(text) ? button
					: child instanceof ContainerEventHandler more ? find(more, text) : null;
			if (found != null) {
				return found;
			}
		}
		return null;
	}
}
