package run.samp.client;

import java.io.IOException;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;

import run.samp.client.ui.ClassScreen;
import run.samp.gta.map.GtaMap.Placement;
import run.samp.gta.map.Transform;
import run.samp.net.FakeServer;
import run.samp.net.raknet.Bits;

/** Swing doors open before a body and shut again, a locked one holds it. */
public final class DoorsTest implements FabricClientGameTest {
	private static final int SWINGING = 70;
	private static final int LOCKED = 71;
	private static final int ON_RUNWAY = 72;
	private static final int CAR = 41;
	private static final float STREET = 12.4f;
	private static final float RUNWAY = 13.55f;

	private ClientGameTestContext context;
	private FakeServer server;

	@Override
	public void runTest(ClientGameTestContext context) {
		if (System.getenv("SAMP_QUICK") != null || System.getenv("SAMP_LIVE") != null) {
			return;
		}
		this.context = context;
		try (FakeServer server = new FakeServer()) {
			this.server = server;
			context.runOnClient(client -> Samp.connect(new TitleScreen(), "samp://127.0.0.1:" + server.port(), "Carl_Tester"));
			context.waitFor(client -> client.gui.screen() instanceof ClassScreen, 1200);
			context.runOnClient(client -> Samp.session().requestSpawn());
			context.waitFor(client -> server.log.contains("spawned"), 200);
			context.runOnClient(client -> client.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK));
			context.waitTicks(40);
			ofServer();
			ofMap();
			car();
			spray();
		} catch (IOException error) {
			throw new IllegalStateException(error);
		}
		context.runOnClient(client -> client.disconnectFromWorld(Component.literal("done")));
		context.waitFor(client -> client.level == null && client.getSingleplayerServer() == null && Samp.session() == null, 400);
		context.setScreen(TitleScreen::new);
	}

	private static Placement object(int id) {
		return Samp.session().objects().get(id).placement;
	}

	private void create(int id, int model, float x, float y, float z, float angle) {
		server.push(44, FakeServer.vector(FakeServer.vector(new Bits().u16(id).u32(model), x, y, z), 0, 0, angle).f32(300).u8(0).u16(0xFFFF).u16(0xFFFF)
				.u8(0));
		context.waitFor(client -> Samp.session().objects().get(id) != null, 100);
	}

	private void ofServer() {
		create(SWINGING, 1502, 2494.5f, -1683, STREET, 0);
		create(LOCKED, 1498, 2499.5f, -1683, STREET, 0);
		Placement swinging = context.computeOnClient(client -> object(SWINGING));
		through(swinging, 1, "door-server");
		through(swinging, -1, "door-back");
		Placement locked = context.computeOnClient(client -> object(LOCKED));
		double[] result = walk(locked, 1, null);
		check(result[0] == 0 && result[1] < 0, "the locked door let the player through: " + result[0] + ", " + result[1]);
	}

	private void ofMap() {
		// The crack den: a door of the map in an interior.
		server.push(156, new Bits().u8(2));
		context.waitTicks(5);
		Placement door = context.computeOnClient(client -> Samp.session().map().placements.stream()
				.filter(p -> p.model.id() == 1491 && p.area == 2 && Math.abs(p.transform.x - 2543.9) < 0.3 && Math.abs(p.transform.y + 1306.4) < 0.3)
				.findFirst().orElseThrow());
		through(door, 1, "door-map");
		server.push(156, new Bits().u8(0));
	}

	private void car() {
		create(ON_RUNWAY, 1502, 1955, -2494.8f, RUNWAY, 90);
		Placement door = context.computeOnClient(client -> object(ON_RUNWAY));
		server.push(164, FakeServer.vector(new Bits().u16(CAR).u32(560), 1944, -2494, RUNWAY + 0.7f).f32(270).u8(1).u8(1).f32(1000).raw(new byte[27])
				.u32(-1).u32(-1));
		server.push(70, new Bits().u16(CAR).u8(0));
		context.waitFor(client -> Samp.session().riding(), 200);
		context.waitTicks(20);
		context.waitFor(client -> Samp.session().settled(), 1200);
		context.takeScreenshot("door-car");
		context.getInput().holdKey(options -> options.keyUp);
		double widest = 0;
		boolean past = false;
		boolean shot = false;
		for (int i = 0; i < 160 && !past; i++) {
			context.waitTick();
			widest = Math.max(widest, context.computeOnClient(client -> Math.abs(Samp.session().doors().angle(door))));
			if (!shot && widest > 0.4) {
				shot = true;
				context.takeScreenshot("door-car-open");
			}
			past = context.computeOnClient(client -> Samp.session().traffic().ridden().position()[0] > 1960);
		}
		context.getInput().releaseKey(options -> options.keyUp);
		check(past && widest > 0.8, "the car and the door: past " + past + ", opened by " + widest + ", at " + context.computeOnClient(
				client -> java.util.Arrays.toString(Samp.session().traffic().ridden().position()) + ", speed " + Samp.session().traffic().ridden().speed()));
	}

	private void spray() {
		server.push(20, new Bits());
		server.push(18, new Bits().u32(500));
		server.push(164, FakeServer.vector(new Bits().u16(CAR + 1).u32(560), 2064, -1831.4f, 13.3f).f32(90).u8(1).u8(1).f32(600).raw(new byte[27])
				.u32(-1).u32(-1));
		Placement gate = context.computeOnClient(client -> Samp.session().map().placements.stream().filter(p -> p.model.id() == 5422).findFirst().orElseThrow());
		check(context.computeOnClient(client -> gate.removed), "the gate of the spray is shut");
		server.push(70, new Bits().u16(CAR + 1).u8(0));
		context.waitFor(client -> Samp.session().riding() && Samp.session().traffic().ridden().id == CAR + 1, 200);
		context.waitFor(client -> !gate.removed, 200);
		context.takeScreenshot("spray-shut");
		context.waitFor(client -> gate.removed, 100);
		check(context.computeOnClient(client -> Samp.session().traffic().ridden().health()) == 1000, "the car is not repaired");
		context.waitTicks(40);
		check(context.computeOnClient(client -> gate.removed), "the gate shut again");
		context.waitFor(client -> Samp.session().settled(), 1200);
		context.takeScreenshot("spray-open");
		Bits report = new Bits(server.received.get(205).getLast());
		report.u8();
		int money = report.u32();
		check(money == 400, "money " + money);
	}

	private void through(Placement door, int side, String name) {
		context.waitFor(client -> Samp.session().doors().angle(door) == 0, 100);
		float[] shut = context.computeOnClient(client -> door.transform.m.clone());
		double[] result = walk(door, side, name);
		check(result[0] > 0.6, name + " opened by " + result[0]);
		check(result[1] > 2, name + " held the player at " + result[1]);
		check(result[2] < 50, name + " took " + result[2] + " ticks");
		context.waitFor(client -> Samp.session().doors().angle(door) == 0, 600);
		check(java.util.Arrays.equals(shut, context.computeOnClient(client -> door.transform.m.clone())), name + " did not come back");
	}

	/** Walks over the middle of the leaf; stops where the leaf cannot reach; returns the widest angle, the metres behind the leaf and the ticks. */
	private double[] walk(Placement door, int side, String name) {
		context.runOnClient(client -> {
			Transform t = door.transform;
			float from = -2 * side;
			client.player.setPos(new Vec3(t.worldX(0.75f, from, 0), t.z + 0.1, -t.worldY(0.75f, from, 0)));
			client.player.setDeltaMovement(Vec3.ZERO);
			// To the "up" axis of the door: x east, y north.
			client.player.setYRot((float) Math.toDegrees(Math.atan2(-t.m[3] * side, -t.m[4] * side)));
			client.player.setXRot(10);
		});
		context.waitTicks(10);
		context.waitFor(client -> Samp.session().settled(), 1200);
		if (name != null) {
			context.takeScreenshot(name + "-shut");
		}
		context.getInput().holdKey(options -> options.keyUp);
		double widest = 0;
		double behind = -9;
		int ticks = 0;
		boolean shot = name == null;
		float[] shut = context.computeOnClient(client -> {
			Transform t = door.transform;
			return new float[] {t.x, t.y, t.m[3], t.m[4]};
		});
		for (; ticks < 60 && behind < 2.1; ticks++) {
			context.waitTick();
			double angle = context.computeOnClient(client -> Math.abs(Samp.session().doors().angle(door)));
			widest = Math.max(widest, angle);
			behind = context.computeOnClient(client -> side * ((client.player.getX() - shut[0]) * shut[2] + (-client.player.getZ() - shut[1]) * shut[3]));
			if (!shot && angle > 0.4) {
				shot = true;
				context.takeScreenshot(name + "-open");
			}
		}
		context.getInput().releaseKey(options -> options.keyUp);
		return new double[] {widest, behind, ticks};
	}

	private static void check(boolean condition, String what) {
		if (!condition) {
			throw new AssertionError(what);
		}
	}
}
