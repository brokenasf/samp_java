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

/** Photographs what the own eyes see of the own animations. */
public final class FirstPersonShots implements FabricClientGameTest {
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

	private int own() {
		return context.computeOnClient(client -> Samp.session().people().own.id);
	}

	private void own(String library, String name, boolean loop, boolean freeze) {
		server.push(86, new Bits().u16(own()).string8(library).string8(name).f32(4.1f).bit(loop).bit(false).bit(false).bit(freeze).u32(0));
	}

	private void calm() {
		server.push(87, new Bits().u16(own()));
		server.push(88, new Bits().u8(0));
		context.waitTicks(6);
	}

	private void now(String name) {
		context.runOnClient(client -> client.gui.hud.getChat().clearMessages(false));
		context.takeScreenshot(name);
	}

	private void scenes() {
		light(13, 1);
		stand(2493, -1671, 13.4f, 5, 10);
		context.runOnClient(client -> client.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON));
		server.push(22, new Bits().u32(24).u32(100));
		server.push(22, new Bits().u32(31).u32(200));
		server.push(22, new Bits().u32(8).u32(1));
		server.push(67, new Bits().u32(31));
		context.waitTicks(12);
		now("stand");
		context.getInput().holdKey(com.mojang.blaze3d.platform.InputConstants.KEY_C);
		context.waitTicks(8);
		context.runOnClient(client -> Samp.LOG.info("SHOT crouch {} eye {} camera {} feet {}", client.player.isShiftKeyDown(), client.player.getEyeY(), client.gameRenderer.mainCamera().position().y, client.player.getY()));
		now("crouch");
		context.getInput().holdKey(options -> options.keyUse);
		context.waitTicks(8);
		now("crouch-aim");
		context.getInput().releaseKey(options -> options.keyUse);
		context.getInput().releaseKey(com.mojang.blaze3d.platform.InputConstants.KEY_C);
		calm();
		server.push(67, new Bits().u32(0));
		context.waitTicks(10);
		own("ped", "phone_talk", true, false);
		context.waitTicks(20);
		now("phone");
		calm();
		int seat = 0;
		for (int model : new int[] {596, 522}) {
			vehicle(10 + seat, model, 2491, -1676, 13.4f, 90, 0, 1);
			context.waitTicks(15);
			server.push(70, new Bits().u16(10 + seat).u8(0));
			context.waitFor(client -> Samp.session().riding(), 100);
			context.waitTicks(15);
			shot("drive-" + model, 5);
			context.getInput().holdKey(options -> options.keyLeft);
			context.waitTicks(10);
			now("steer-" + model);
			context.getInput().holdKeyFor(options -> options.keyUp, 15);
			now("ride-" + model);
			context.waitTicks(30);
			context.getInput().releaseKey(options -> options.keyLeft);
			context.runOnClient(client -> client.player.setXRot(45));
			context.waitTicks(4);
			now("lap-" + model);
			context.runOnClient(client -> client.player.setXRot(5));
			context.getInput().pressKey(options -> options.keySwapOffhand);
			context.waitTicks(12);
			now("leave-" + model);
			context.waitTicks(40);
			context.getInput().pressKey(options -> options.keySwapOffhand);
			context.waitTicks(22);
			now("enter-" + model);
			context.waitTicks(50);
			server.push(71, new Bits());
			context.waitTicks(20);
			server.push(70, new Bits().u16(10 + seat).u8(1));
			context.waitFor(client -> Samp.session().riding(), 100);
			context.waitTicks(20);
			now("passenger-" + model);
			server.push(71, new Bits());
			context.waitTicks(20);
			server.push(165, new Bits().u16(10 + seat++));
		}
	}
}
