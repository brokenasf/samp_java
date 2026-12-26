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

/** Pictures for the page of the mod; no test and not in the list of them. */
public final class ForumShots implements FabricClientGameTest {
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
			grove();
			strip();
			highway();
			bike();
			sky();
			sea();
			shop();
			fight();
			rain();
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

	private void grove() {
		light(15, 1);
		stand(2493, -1671, 13.4f, 5, 7);
		player(1, "Sweet_Johnson", 270, 2494.6f, -1677.4f, 13.35f, 15, 0x33AA33FF);
		player(2, "Big_Smoke", 269, 2498.6f, -1675.4f, 13.35f, 40, 0x33AA33FF);
		player(3, "Lance_Wilson", 271, 2490.8f, -1678.2f, 13.35f, 340, 0x33AA33FF);
		player(4, "Kendl_Johnson", 65, 2486.6f, -1675, 13.35f, 320, 0xFFAA33FF);
		vehicle(10, 567, 2499.5f, -1682, 13.2f, 60, 86, 86);
		vehicle(11, 492, 2486, -1682.5f, 13.2f, 300, 86, 86);
		context.waitTicks(20);
		act(1, "GANGS", "prtial_gngtlkH");
		act(3, "DANCING", "dnce_M_b");
		act(4, "ped", "phone_talk");
		shot("01-grove-street", 30);
		turn(330, 12);
		shot("01-grove-street-b", 5);
		light(22, 8);
		shot("09-rain-night", 80);
		for (int id = 1; id <= 4; id++) {
			server.push(138, new Bits().u16(id).u8(1));
		}
	}


	private void strip() {
		light(23, 1);
		float[][] places = {{2075, 1160, 0}, {2075, 1500, 180}, {2045, 1700, 0}, {2075, 2000, 0}};
		for (int i = 0; i < places.length; i++) {
			stand(places[i][0], places[i][1], 10.7f, places[i][2], 0);
			vehicle(12, 541, places[i][0] + 2.5f, places[i][1] + (places[i][2] == 0 ? -5 : 5), 10.4f, 20, 3, 3);
			shot("02-las-venturas-night-" + i, 60);
			server.push(165, new Bits().u16(12));
		}
	}


	private void highway() {
		light(17, 1);
		stand(1250, -1712, 13.5f, 270, 5);
		vehicle(CAR, 411, 1240, -1712, 13.4f, 270, 3, 1);
		context.waitTicks(20);
		sit(CAR);
		context.getInput().holdKey(options -> options.keyUp);
		shot("03-infernus", 28);
		shot("03-infernus-b", 18);
		context.getInput().releaseKey(options -> options.keyUp);
		out(CAR);
	}


	private void bike() {
		light(17, 1);
		stand(330, -1800, 5, 90, 5);
		vehicle(CAR + 1, 522, 330, -1800, 5, 90, 7, 79);
		context.waitTicks(20);
		sit(CAR + 1);
		context.getInput().holdKey(options -> options.keyUp);
		shot("04-nrg", 25);
		context.getInput().releaseKey(options -> options.keyUp);
		out(CAR + 1);
	}


	private void sky() {
		light(17, 1);
		stand(1300, -1350, 120, 90, 10);
		vehicle(CAR + 2, 487, 1300, -1350, 120, 290, 3, 1);
		context.waitTicks(5);
		sit(CAR + 2);
		context.getInput().holdKey(options -> options.keyJump);
		shot("05-helicopter", 40);
		context.getInput().releaseKey(options -> options.keyJump);
		out(CAR + 2);
	}

	private void sea() {
		light(18, 1);
		stand(330, -2050, 2, 90, 10);
		vehicle(CAR + 3, 446, 330, -2050, 0.5f, 90, 1, 5);
		context.waitTicks(5);
		sit(CAR + 3);
		context.getInput().holdKey(options -> options.keyUp);
		shot("06-boat", 50);
		context.getInput().releaseKey(options -> options.keyUp);
		out(CAR + 3);
	}

	private void shop() {
		light(12, 1);
		server.push(156, new Bits().u8(17));
		server.push(12, FakeServer.vector(new Bits(), -25.9f, -185.9f, 1003.55f));
		context.waitTicks(30);
		player(1, "Mike_Toreno", 295, -25.6f, -178.5f, 1003.55f, 180, 0xFFCC33FF);
		stand(-25.9f, -183.5f, 1002.6f, 180, 8);
		context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
		shot("07-shop", 30);
		context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_BACK));
		server.push(138, new Bits().u16(1).u8(1));
		server.push(156, new Bits().u8(0));
	}

	private void fight() {
		light(16, 1);
		stand(1850, -2494, 13.6f, 90, 2);
		server.push(22, new Bits().u32(31).u32(300));
		player(1, "Officer_Tenpenny", 265, 1838, -2487.5f, 13.55f, 270, 0x3366FFFF);
		player(2, "Officer_Hernandez", 267, 1837, -2500f, 13.55f, 270, 0x3366FFFF);
		vehicle(13, 596, 1834, -2494.5f, 13.3f, 20, 0, 1);
		vehicle(16, 596, 1833, -2487, 13.3f, 340, 0, 1);
		context.waitTicks(25);
		turn(90, 1);
		server.push(133, new Bits().u8(4));
		context.getInput().holdKey(options -> options.keyUse);
		context.waitTicks(10);
		context.getInput().holdKey(options -> options.keyAttack);
		context.waitTicks(5);
		context.takeScreenshot("08-shootout");
		context.waitTicks(2);
		context.takeScreenshot("08-shootout-b");
		context.getInput().releaseKey(options -> options.keyAttack);
		context.getInput().releaseKey(options -> options.keyUse);
		server.push(133, new Bits().u8(0));
		server.push(138, new Bits().u16(1).u8(1));
		server.push(138, new Bits().u16(2).u8(1));
		server.push(21, new Bits());
	}

	private void rain() {
		context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
		light(6, 1);
		stand(1480, -1720, 60, 180, 10);
		context.runOnClient(client -> Samp.session().openMap(null));
		context.waitTicks(5);
		context.takeScreenshot("10-map");
		context.runOnClient(client -> client.gui.setScreen(null));
	}
}
