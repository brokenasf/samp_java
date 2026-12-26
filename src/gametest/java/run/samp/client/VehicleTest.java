package run.samp.client;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Consumer;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelExtractionEvents;

import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

import run.samp.client.ui.ClassScreen;
import run.samp.client.world.Traffic;
import run.samp.net.FakeServer;
import run.samp.net.raknet.Bits;

/** Materials of objects, then vehicles: how they look, drive and what the server hears about them. */
public final class VehicleTest implements FabricClientGameTest {
	private static final int NOTHING = 0xFFFF;

	private ClientGameTestContext context;
	private FakeServer server;

	@Override
	public void runTest(ClientGameTestContext context) {
		if (System.getenv("SAMP_QUICK") != null) {
			return;
		}
		this.context = context;
		try (FakeServer server = new FakeServer()) {
			this.server = server;
			context.runOnClient(client -> Samp.connect(new TitleScreen(), "samp://127.0.0.1:" + server.port(), "Carl_Tester"));
			context.waitFor(client -> client.gui.screen() instanceof ClassScreen, 1200);
			context.runOnClient(client -> Samp.session().requestSpawn());
			context.waitFor(client -> server.log.contains("spawned"), 200);
			context.runOnClient(client -> client.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON));
			context.runOnClient(client -> client.gui.hud.getChat().clearMessages(true));
			step("objects", this::objects);
			step("curves", this::curves);
			step("sunk", this::sunk);
			step("hanging", this::hanging);
			step("standing", this::standing);
			step("camera", this::camera);
			step("speeds", this::speeds);
			step("smooth", this::smooth);
			step("looks", this::looks);
			step("driving", this::driving);
			step("others", this::others);
			if (!failures.isEmpty()) {
				throw new AssertionError(failures.size() + " failures:\n" + String.join("\n", failures));
			}
			context.runOnClient(client -> client.disconnectFromWorld(Component.literal("done")));
			context.waitFor(client -> client.level == null && client.getSingleplayerServer() == null && Samp.session() == null, 400);
			// The test runner postpones the disconnect, so the title screen set by the game is already gone.
			context.setScreen(TitleScreen::new);
		} catch (IOException error) {
			throw new IllegalStateException(error);
		}
	}

	/** A run takes minutes, so it goes on after a failure and tells all of them at the end. */
	private static final List<String> failures = java.util.Collections.synchronizedList(new ArrayList<>());
	private static volatile String running;

	private static void check(boolean condition, String what) {
		if (!condition) {
			failures.add(running + ": " + what);
			Samp.LOG.error("FAILED {}: {}", running, what);
		}
	}

	/** SAMP_STEPS: the only steps to run, as "standing,camera". */
	private void step(String name, Runnable body) {
		String only = System.getenv("SAMP_STEPS");
		if (only != null && !List.of(only.split(",")).contains(name)) {
			return;
		}
		running = name;
		try {
			body.run();
		} catch (RuntimeException | AssertionError error) {
			Samp.LOG.error("the step {} has stopped", name, error);
			failures.add(name + " has stopped: " + error);
		}
	}

	/** Shows the scene from a point of the game world once everything has loaded. */
	private void shot(String name, float x, float y, float z, float toX, float toY, float toZ) {
		server.push(157, FakeServer.vector(new Bits(), x, y, z));
		server.push(158, FakeServer.vector(new Bits(), toX, toY, toZ).u8(2));
		context.waitTicks(10);
		context.waitFor(client -> Samp.session().settled(), 1200);
		context.waitTicks(3);
		context.takeScreenshot(name);
	}

	// ---------- vehicles ----------

	/** Flat ground without traffic: a runway of the airport. */
	private static final float RUNWAY_X = 1950;
	private static final float RUNWAY_Y = -2494;
	private static final float RUNWAY = 13.55f;

	private Bits vehicle(int id, int model, float x, float y, float angle, int first, int second, int panels, int doors, int lights, int tyres,
			boolean siren, int[] parts, int paintjob) {
		Bits out = FakeServer.vector(new Bits().u16(id).u32(model), x, y, RUNWAY + 0.7f).f32(angle).u8(first).u8(second).f32(1000).u8(0)
				.u32(doors).u32(panels).u8(lights).u8(tyres).u8(siren ? 1 : 0);
		for (int i = 0; i < 14; i++) {
			out.u8(i < parts.length ? parts[i] - 999 : 0);
		}
		return out.u8(paintjob).u32(-1).u32(-1);
	}

	private void looks() {
		context.runOnClient(client -> client.player.setPos(RUNWAY_X, RUNWAY + 0.5, -RUNWAY_Y + 12));
		int[] none = {};
		server.push(164, vehicle(1, 411, 1938, -2494, 200, 3, 1, 0, 0, 0, 0, false, none, 0));
		server.push(123, new Bits().u16(1).u8(8).raw("SAMP 26".getBytes(Bits.TEXT)).u8(32));
		server.push(164, vehicle(2, 562, 1943, -2494, 200, 1, 1, 0, 0, 0, 0, false, new int[] {1171, 1149, 1147, 1034, 1036, 1038, 1080}, 1));
		server.push(164, vehicle(3, 483, 1948, -2494, 200, 1, 31, 0, 0, 0, 0, false, none, 0));
		server.push(164, vehicle(4, 596, 1953, -2494, 200, 0, 1, 0, 0, 0, 0, true, none, 0));
		server.push(164, vehicle(5, 522, 1957, -2494, 200, 3, 8, 0, 0, 0, 0, false, none, 0));
		server.push(164, vehicle(6, 560, 1961, -2494, 200, 211, 1, 0x3111111, 0x04020202, 0x45, 15, false, none, 0));
		byte[] parameters = new byte[16];
		java.util.Arrays.fill(parameters, (byte) -1);
		parameters[1] = 1;
		parameters[4] = 1;
		parameters[8] = 1;
		server.push(24, new Bits().u16(1).raw(parameters));
		server.push(164, vehicle(7, 487, 1935, -2510, 200, 3, 1, 0, 0, 0, 0, false, none, 0));
		server.push(164, vehicle(8, 476, 1950, -2512, 200, 7, 6, 0, 0, 0, 0, false, none, 0));
		server.push(164, vehicle(9, 403, 1965, -2510, 200, 36, 1, 0, 0, 0, 0, false, none, 0));
		server.push(164, vehicle(10, 435, 1968, -2502, 200, 1, 1, 0, 0, 0, 0, false, none, 0));
		server.push(148, new Bits().u16(10).u16(9));
		shot("vehicles", 1950, -2480, 18, 1950, -2500, 13);
		shot("vehicles-left", 1941, -2486, 15.5f, 1941, -2495, 14);
		shot("vehicles-right", 1957, -2486, 15.5f, 1957, -2495, 14);
		shot("vehicles-rear", 1941, -2503, 16, 1941, -2494, 14);
		server.push(96, new Bits().u16(0).u32(3).u32(1).u32(130).u32(1));
		server.push(96, new Bits().u16(0).u32(1).u32(3).u32(0).u32(0));
		server.push(57, new Bits().u16(2).u16(1147));
		shot("plate", 1936.95f, -2491.1f, 14.4f, 1937.16f, -2491.69f, 14.28f);
		shot("vehicles-changed", 1944, -2486, 15.5f, 1944, -2495, 14);
	}

	/** Sits down at the wheel and drives; every packet has to fit the one before. */
	private void driving() {
		server.push(162, new Bits());
		for (int id = 1; id <= 10; id++) {
			server.push(165, new Bits().u16(id));
		}
		server.push(164, vehicle(20, 411, 1900, -2494, 270, 6, 1, 0, 0, 0, 0, false, new int[0], 0));
		server.push(70, new Bits().u16(20).u8(0));
		context.waitTicks(20);
		context.runOnClient(client -> client.player.setXRot(10));
		context.waitTicks(5);
		context.waitFor(client -> Samp.session().settled(), 1200);
		context.takeScreenshot("driver");
		server.received.clear();
		context.getInput().holdKeyFor(options -> options.keyUp, 80);
		context.takeScreenshot("fast");
		float fast = follow(200);
		Samp.LOG.info("speed after four seconds {} km/h", fast * 3.6f);
		check(fast > 25 && fast < 61, "speed " + fast);
		context.getInput().holdKeyFor(options -> options.keyJump, 120);
		check(follow(200) < 5, "the hand brake does not hold");
		server.push(24, new Bits().u16(20).raw(new byte[] {0, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1}));
		context.waitTicks(20);
		server.received.clear();
		context.getInput().holdKeyFor(options -> options.keyUp, 20);
		check(!server.received.containsKey(200) || follow(200) < 0.5, "moves with the engine off");
		server.push(24, new Bits().u16(20).raw(new byte[] {1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1}));

		server.push(164, vehicle(21, 401, 2130, -2494, 0, 7, 1, 0, 0, 0, 0, false, new int[0], 0));
		context.waitTicks(5);
		server.received.clear();
		context.getInput().holdKeyFor(options -> options.keyUp, 90);
		context.takeScreenshot("crash");
		check(server.received.containsKey(1106), "damage was not reported");
		check(server.received.containsKey(209), "the pushed car was not reported");
		Bits pushed = new Bits(server.received.get(209).getLast());
		check(pushed.u8() == 209 && pushed.u16() == 21 && pushed.u8() == 0 && pushed.bits() == 68 * 8, "unoccupied packet");
		context.waitTicks(60);
		check(context.computeOnClient(client -> Samp.session().traffic().vehicle(20).speed()) < 1, "the car shakes against the one it has hit");

		server.log.clear();
		server.received.clear();
		context.getInput().pressKey(options -> options.keySwapOffhand);
		context.waitTicks(60);
		check(server.log.contains("exit 20"), "did not leave: " + server.log);
		check(!server.received.containsKey(209), "a standing vehicle was reported");
		context.takeScreenshot("out");
		float[] beside = server.lastPosition;
		check(Math.abs(beside[1] + 2494) < 4, "left far from the door: " + beside[1]);

		step("steady", this::steady);
		step("jump", this::jump);
		step("passenger", this::passenger);
		step("siren", this::siren);
		step("coupling", this::coupling);
		step("jacking", this::jacking);
		step("sinking", this::sinking);
		step("windows", this::windows);
		step("train", this::train);
		step("towing", this::towing);
		step("trailer", this::trailer);
		step("aircraft", this::aircraft);
		step("boat", this::boat);
		step("bike", this::bike);
		step("explosion", this::explosion);
	}

	private void take(int id, int model, float x, float y, float z, float angle) {
		server.push(164, FakeServer.vector(new Bits().u16(id).u32(model), x, y, z).f32(angle).u8(1).u8(3).f32(1000).raw(new byte[27]).u32(-1).u32(-1));
		server.push(70, new Bits().u16(id).u8(0));
		context.waitTicks(20);
		context.waitFor(client -> Samp.session().settled(), 1200);
	}

	/** Largest distance between a body and its seat within a tick; the body and the vehicle must be drawn at the same moment. */
	private static double loose(Traffic traffic, Traffic.Vehicle vehicle, int seat, LivingEntity body) {
		double most = 0;
		for (float partial = 0; partial <= 1; partial += 0.25f) {
			most = Math.max(most, body.getPosition(partial).distanceTo(traffic.seat(vehicle, seat, partial)));
		}
		return most;
	}

	private double loose() {
		return context.computeOnClient(client -> {
			Traffic traffic = Samp.session().traffic();
			return loose(traffic, traffic.ridden(), traffic.seat(), client.player);
		});
	}

	private void steady() {
		take(22, 411, 1850, -2494, RUNWAY + 0.7f, 270);
		context.getInput().holdKey(options -> options.keyUp);
		double most = 0;
		for (int i = 0; i < 60; i++) {
			if (i == 30) {
				context.getInput().holdKey(options -> options.keyRight);
			}
			context.waitTick();
			most = Math.max(most, loose());
		}
		context.getInput().releaseKey(options -> options.keyRight);
		context.getInput().releaseKey(options -> options.keyUp);
		Samp.LOG.info("the driver is up to {} m off the seat", most);
		check(most < 0.05, "the driver shakes in the seat: " + most);
	}

	/** Out of a fast car: it rolls on, and the player rolls over the ground. */
	private void jump() {
		take(23, 411, 1850, -2494, RUNWAY + 0.7f, 270);
		context.getInput().holdKeyFor(options -> options.keyUp, 60);
		server.log.clear();
		server.received.clear();
		context.getInput().pressKey(options -> options.keySwapOffhand);
		context.waitTicks(12);
		check(!context.computeOnClient(client -> Samp.session().riding()), "the car has to stop first");
		check(context.computeOnClient(client -> !Samp.session().people().own.acting.quiet()), "no clip of the jump");
		context.takeScreenshot("jump-out");
		double x = context.computeOnClient(client -> client.player.getX());
		float speed = context.computeOnClient(client -> (float) Samp.session().traffic().vehicle(23).speed());
		check(speed > 15, "the car has stopped at once: " + speed);
		context.waitTicks(8);
		check(context.computeOnClient(client -> client.player.getX()) - x > 0.5, "the player does not roll on");
		context.waitTicks(40);
		check(server.log.contains("exit 23") && server.received.containsKey(209), "the jump was not reported: " + server.log);
		double height = context.computeOnClient(client -> client.player.getY()
				- Samp.session().floor(client.player.getX(), client.player.getZ(), client.player.getY() + 1));
		check(Math.abs(height) < 0.1, "metres over the ground: " + height);
		server.push(165, new Bits().u16(22));
		server.push(165, new Bits().u16(23));
	}

	/** Nothing a passenger presses reaches the vehicle. */
	private void passenger() {
		server.push(164, vehicle(24, 596, 1850, -2494, 270, 0, 1, 0, 0, 0, 0, true, new int[0], 0));
		server.push(70, new Bits().u16(24).u8(1));
		context.waitTicks(20);
		Vec3 before = context.computeOnClient(client -> Samp.session().traffic().vehicle(24).centre(1));
		server.received.clear();
		context.getInput().holdKey(options -> options.keyRight);
		context.getInput().holdKeyFor(options -> options.keyUp, 20);
		context.getInput().holdKeyFor(options -> options.keyDown, 20);
		context.getInput().releaseKey(options -> options.keyRight);
		context.getInput().holdKeyFor(options -> options.keyJump, 5);
		context.runOnClient(client -> {
			Samp.session().traffic().horn(true);
			Samp.session().traffic().siren();
			Samp.session().traffic().horn(false);
			Samp.session().traffic().gear(true);
			Samp.session().traffic().gear(false);
		});
		context.waitTicks(5);
		Vec3 after = context.computeOnClient(client -> Samp.session().traffic().vehicle(24).centre(1));
		check(before.distanceTo(after) < 0.01, "a passenger moves the car: " + before + " " + after);
		check(!context.computeOnClient(client -> Samp.session().traffic().vehicle(24).siren()), "a passenger switches the siren");
		check(server.received.containsKey(211), "no passenger packets");
		for (int id : new int[] {200, 209, 210, 1106}) {
			check(!server.received.containsKey(id), "a passenger sends " + id);
		}
	}

	private void siren() {
		server.push(70, new Bits().u16(24).u8(0));
		context.waitTicks(10);
		context.runOnClient(client -> Samp.session().traffic().siren());
		server.received.clear();
		context.getInput().holdKeyFor(options -> options.keyUp, 5);
		context.takeScreenshot("siren");
		Bits driver = new Bits(server.received.get(200).getLast());
		driver.raw(56);
		check(driver.u8() == 1, "the siren is not in the driver packet");
		int[] models = {411, 560, 431, 522, 441, 407};
		int[] seats = {2, 4, 9, 2, 1, 2};
		for (int i = 0; i < models.length; i++) {
			int id = 80 + i;
			server.push(164, vehicle(id, models[i], 1700 + i * 15, -2550, 0, 1, 1, 0, 0, 0, 0, false, new int[0], 0));
			context.waitTicks(3);
			int found = context.computeOnClient(client -> Traffic.seats(Samp.session().traffic().vehicle(id)));
			check(found == seats[i], "seats of " + models[i] + ": " + found);
			server.push(165, new Bits().u16(id));
		}
		server.push(165, new Bits().u16(24));
	}

	/** A truck that backs under a trailer takes it along. */
	private void coupling() {
		server.push(164, vehicle(33, 435, 1880, -2494, 270, 1, 1, 0, 0, 0, 0, false, new int[0], 0));
		take(32, 403, 1897, -2494, RUNWAY + 1.3f, 270);
		context.waitTicks(100);
		server.received.clear();
		context.getInput().holdKey(options -> options.keyDown);
		for (int i = 0; i < 160 && !server.received.containsKey(210); i++) {
			context.waitTick();
		}
		context.getInput().releaseKey(options -> options.keyDown);
		context.takeScreenshot("coupled");
		check(server.received.containsKey(210), "the trailer was not coupled");
		server.push(165, new Bits().u16(32));
		server.push(165, new Bits().u16(33));
		context.waitTicks(5);
	}

	/** Another player drives: first this one takes the wheel, then loses it. */
	private void jacking() {
		server.push(137, new Bits().u16(7).u32(0x00FF00FF).u8(0).string8("Victim"));
		server.push(32, FakeServer.vector(new Bits().u16(7).u8(255).u32(0), 1850, -2494, RUNWAY + 1).f32(270).u32(0xFF8800FF).u8(4).raw(new byte[22]));
		server.push(164, vehicle(25, 411, 1850, -2494, 270, 3, 1, 0, 0, 0, 0, false, new int[0], 0));
		server.packet(remote(7, 25, 1850, -2494, 0, 1000, false, 0));
		context.waitTicks(5);
		context.runOnClient(client -> client.player.setPos(1850, RUNWAY + 0.2, 2491));
		context.waitTicks(5);
		server.log.clear();
		context.getInput().pressKey(options -> options.keySwapOffhand);
		for (int i = 0; i < 120 && !context.computeOnClient(client -> Samp.session().riding()); i++) {
			server.packet(remote(7, 25, 1850, -2494, 0, 1000, false, 0));
			if (i == 30) {
				context.takeScreenshot("jacking");
			}
			context.waitTick();
		}
		server.packet(remote(7, 25, 1850, -2494, 0, 1000, false, 0));
		context.waitTicks(5);
		check(server.log.contains("enter 25 0"), "the server does not know: " + server.log);
		check(context.computeOnClient(client -> Samp.session().riding()), "the wheel was not taken");
		context.waitTicks(40);
		server.packet(remote(7, 25, 1850, -2494, 0, 1000, false, 0));
		context.waitTicks(5);
		check(!context.computeOnClient(client -> Samp.session().riding()), "two drivers in one car");
		server.push(163, new Bits().u16(7));
		server.push(165, new Bits().u16(25));
		context.waitTicks(5);
	}

	/** A car in deep water sinks and is lost. */
	private void sinking() {
		take(26, 411, 700, -2100, 1, 180);
		context.waitTicks(20);
		context.takeScreenshot("sinking");
		context.waitTicks(80);
		double height = context.computeOnClient(client -> Samp.session().traffic().vehicle(26).centre(1).y);
		check(height < -1, "the car floats: " + height);
		server.received.clear();
		server.push(12, FakeServer.vector(new Bits(), 1850, -2490, RUNWAY + 1));
		context.waitTicks(10);
		check(server.received.containsKey(1136), "the sunk car was not reported");
		server.push(165, new Bits().u16(26));
	}

	/** The same car twice, the second with all the glass of its doors down. */
	private void windows() {
		server.push(164, vehicle(27, 560, 1938, -2494, 200, 1, 1, 0, 0, 0, 0, false, new int[0], 0));
		server.push(164, vehicle(28, 560, 1943, -2494, 200, 1, 1, 0, 0, 0, 0, false, new int[0], 0));
		byte[] parameters = new byte[16];
		java.util.Arrays.fill(parameters, (byte) -1);
		java.util.Arrays.fill(parameters, 12, 16, (byte) 0);
		server.push(24, new Bits().u16(28).raw(parameters));
		shot("windows", 1941, -2487, 15, 1941, -2494, 13.8f);
		server.push(162, new Bits());
		server.push(165, new Bits().u16(27));
		server.push(165, new Bits().u16(28));
	}

	/** Follows a bend of the railway without steering. */
	private void train() {
		take(90, 537, 2555.46f, 2292.25f, 3.5f, 194);
		server.received.clear();
		context.getInput().holdKeyFor(options -> options.keyUp, 160);
		context.takeScreenshot("train");
		Bits last = new Bits(server.received.get(200).getLast());
		last.raw(25);
		float[] at = last.vector();
		Samp.LOG.info("train {} m/s at {}", follow(200), at);
		check(at[1] < 2280, "the train does not go: " + at[1]);
		context.runOnClient(client -> {
			Traffic traffic = Samp.session().traffic();
			check(traffic.vehicle(90).railed(), "the train has left the rails");
			for (int id = 91; id <= 93; id++) {
				check(traffic.vehicle(id).railed(), "the carriage has left the rails: " + id);
				double gap = traffic.vehicle(id).centre(1).distanceTo(traffic.vehicle(id - 1).centre(1));
				check(gap > 10 && gap < 25, "the carriage is not behind: " + gap);
			}
		});
		server.push(165, new Bits().u16(90));
		context.waitTicks(5);
	}

	/** The arm of a tow truck takes a car along; a passenger moves neither the arm nor the hook. */
	private void towing() {
		server.push(164, vehicle(34, 525, 1850, -2494, 270, 1, 1, 0, 0, 0, 0, false, new int[0], 0));
		server.push(164, vehicle(35, 411, 1843, -2494, 270, 3, 1, 0, 0, 0, 0, false, new int[0], 0));
		server.push(70, new Bits().u16(34).u8(1));
		context.waitTicks(20);
		context.runOnClient(client -> {
			Traffic traffic = Samp.session().traffic();
			float height = traffic.vehicle(34).coupling()[2];
			tap(traffic, -1);
			check(traffic.vehicle(34).coupling()[2] == height, "a passenger moves the arm");
			check(traffic.vehicle(34).trailer() == null, "a passenger hooks a car");
		});
		server.push(70, new Bits().u16(34).u8(0));
		context.waitTicks(20);
		context.runOnClient(client -> {
			Traffic traffic = Samp.session().traffic();
			float height = traffic.vehicle(34).coupling()[2];
			tap(traffic, -1);
			check(traffic.vehicle(34).coupling()[2] < height - 0.5f, "the arm does not go down");
			check(traffic.vehicle(34).trailer() == traffic.vehicle(35), "the car is not on the hook");
		});
		context.waitTicks(3);
		context.takeScreenshot("tow-down");
		context.runOnClient(client -> {
			for (int i = 0; i < 30; i++) {
				Samp.session().traffic().arm(1);
			}
		});
		server.received.clear();
		context.getInput().holdKeyFor(options -> options.keyUp, 30);
		context.takeScreenshot("tow-up");
		Bits driver = new Bits(server.received.get(200).getLast());
		driver.raw(58);
		check(driver.u16() == 35, "no towed car in the driver packet");
		server.push(165, new Bits().u16(35));
		server.push(165, new Bits().u16(34));
		context.waitTicks(5);
	}

	/** The arm all the way and one press of the horn. */
	private static void tap(Traffic traffic, int direction) {
		for (int i = 0; i < 30; i++) {
			traffic.arm(direction);
		}
		traffic.horn(true);
		traffic.horn(false);
	}

	private void trailer() {
		server.push(164, vehicle(31, 435, 1880, -2494, 270, 1, 1, 0, 0, 0, 0, false, new int[0], 0));
		take(30, 403, 1900, -2494, RUNWAY + 1.3f, 270);
		server.push(148, new Bits().u16(31).u16(30));
		context.waitTicks(5);
		server.received.clear();
		context.getInput().holdKeyFor(options -> options.keyUp, 60);
		float speed = follow(200);
		context.takeScreenshot("trailer");
		Bits driver = new Bits(server.received.get(200).getLast());
		driver.raw(58);
		check(driver.u16() == 31, "no trailer in the driver packet");
		Bits behind = new Bits(server.received.get(210).getLast());
		check(behind.u8() == 210 && behind.u16() == 31 && behind.bits() == 55 * 8, "trailer packet");
		Samp.LOG.info("truck {} m/s, trailer at {}", speed, behind.vector());
	}

	private void aircraft() {
		take(40, 487, 1950, -2494, RUNWAY + 1, 270);
		context.waitTicks(100);
		server.received.clear();
		context.getInput().holdKeyFor(options -> options.keyJump, 60);
		context.getInput().holdKeyFor(options -> options.keyUp, 40);
		float speed = follow(200);
		context.takeScreenshot("helicopter");
		Bits last = new Bits(server.received.get(200).getLast());
		last.raw(25);
		float[] at = last.vector();
		Samp.LOG.info("helicopter {} m/s at {}", speed, at);
		check(at[2] > RUNWAY + 10, "did not take off: " + at[2]);
		take(41, 476, 1750, -2494, RUNWAY + 1.2f, 270);
		server.received.clear();
		context.getInput().holdKey(options -> options.keyUp);
		context.waitTicks(100);
		context.getInput().holdKeyFor(options -> options.keyJump, 60);
		context.getInput().releaseKey(options -> options.keyUp);
		speed = follow(200);
		context.takeScreenshot("plane");
		last = new Bits(server.received.get(200).getLast());
		last.raw(25);
		at = last.vector();
		Samp.LOG.info("plane {} m/s at {}", speed, at);
		check(at[2] > RUNWAY + 5, "did not fly: " + at[2]);
		context.runOnClient(client -> {
			Samp.session().traffic().gear(true);
			Samp.session().traffic().gear(false);
		});
		context.waitTicks(4);
		context.takeScreenshot("gear-up");
		last = new Bits(server.received.get(200).getLast());
		last.raw(57);
		check(last.u8() == 1, "the landing gear is not in the driver packet");
	}

	private void boat() {
		take(50, 446, 700, -2100, 0.5f, 180);
		server.received.clear();
		context.getInput().holdKeyFor(options -> options.keyUp, 60);
		float speed = follow(200);
		context.takeScreenshot("boat");
		Bits last = new Bits(server.received.get(200).getLast());
		last.raw(25);
		float[] at = last.vector();
		Samp.LOG.info("boat {} m/s at {}", speed, at);
		check(Math.abs(speed / 43.7 - 1) < 0.05 && Math.abs(at[2]) < 2, "does not float: " + at[2] + " at " + speed);
	}

	private void bike() {
		take(60, 522, 1900, -2494, RUNWAY + 0.5f, 270);
		server.received.clear();
		context.getInput().holdKey(options -> options.keyUp);
		context.waitTicks(20);
		context.getInput().holdKeyFor(options -> options.keyRight, 15);
		context.takeScreenshot("bike");
		context.getInput().releaseKey(options -> options.keyUp);
		Samp.LOG.info("bike {} m/s", follow(200));
	}

	private void explosion() {
		server.log.clear();
		server.received.clear();
		server.push(147, new Bits().u16(60).f32(200));
		context.waitTicks(60);
		context.takeScreenshot("fire");
		for (int i = 0; i < 200 && !server.received.containsKey(1136); i++) {
			context.waitTick();
		}
		context.takeScreenshot("wreck");
		check(server.received.containsKey(1053) && server.received.containsKey(1136), "the loss was not reported: " + server.log);
		check(new Bits(server.received.get(1136).getFirst()).u16() == 60, "another vehicle was lost");
	}

	// ---------- camera ----------

	private static volatile Consumer<CameraRenderState> frames = camera -> {
	};

	/** How far the camera moves and turns from frame to frame against what it follows, while the mouse lies still. */
	private static final class Shake implements Consumer<CameraRenderState> {
		private Vec3 before;
		private float turned;
		private int count;
		private double move;
		private double turn;
		private double head;
		private float headed;

		@Override
		public void accept(CameraRenderState camera) {
			Minecraft client = Minecraft.getInstance();
			float partial = client.getDeltaTracker().getGameTimeDeltaPartialTick(true);
			Traffic.Vehicle own = Samp.session().traffic().ridden();
			float yaw = own == null ? 0 : own.yaw(partial);
			Vec3 at = camera.pos.subtract(own == null ? client.player.getEyePosition(partial) : own.centre(partial)).yRot((float) Math.toRadians(yaw));
			float side = Mth.wrapDegrees(camera.yRot - yaw);
			float neck = Mth.wrapDegrees(Mth.rotLerp(partial, client.player.yHeadRotO, client.player.yHeadRot) - yaw);
			if (count++ > 0) {
				head = Math.max(head, Math.abs(Mth.wrapDegrees(neck - headed)));
				move = Math.max(move, at.distanceTo(before));
				turn = Math.max(turn, Math.abs(Mth.wrapDegrees(side - turned)));
			}
			before = at;
			turned = side;
			headed = neck;
		}
	}

	private void shaken(String what, boolean back, CameraType type, Runnable drive) {
		context.runOnClient(client -> {
			client.options.setCameraType(type);
			client.player.turn(back ? 180 / 0.15 : 0, 0);
		});
		context.waitTicks(12);
		Shake shake = new Shake();
		frames = shake;
		drive.run();
		frames = camera -> {
		};
		context.takeScreenshot("camera-" + what.replace(' ', '-') + (back ? "-back" : "-ahead") + "-" + type.name().toLowerCase(java.util.Locale.ROOT));
		context.runOnClient(client -> client.player.turn(back ? 180 / 0.15 : 0, 0));
		Samp.LOG.info(String.format(java.util.Locale.ROOT, "camera %s, looks %s, %s: moves %.4f m, turns %.3f deg, the head %.2f deg in %d frames", what, back ? "back" : "ahead", type,
				shake.move, shake.turn, shake.head, shake.count));
		check(shake.count > 20 && shake.move < 0.02 && shake.turn < 0.1 && shake.head < 3, "the camera shakes " + what + (back ? " back " : " ahead ") + type);
	}

	/** The camera stays where it is against the car or the walker, wherever the player looks. */
	private void camera() {
		LevelExtractionEvents.END_EXTRACTION.register(level -> frames.accept(level.levelState().cameraRenderState));
		server.push(162, new Bits());
		CameraType old = context.computeOnClient(client -> client.options.getCameraType());
		for (CameraType type : new CameraType[] {CameraType.FIRST_PERSON, CameraType.THIRD_PERSON_BACK}) {
			for (boolean back : new boolean[] {false, true}) {
				take(79, 411, 1850, -2494, RUNWAY + 0.7f, 270);
				context.getInput().holdKeyFor(options -> options.keyUp, 20);
				shaken("driving straight", back, type, () -> context.getInput().holdKeyFor(options -> options.keyUp, 20));
				shaken("driving round", back, type, () -> {
					context.getInput().holdKey(options -> options.keyUp);
					context.getInput().holdKeyFor(options -> options.keyRight, 20);
					context.getInput().releaseKey(options -> options.keyUp);
				});
				server.push(165, new Bits().u16(79));
				context.waitTicks(5);
				take(79, 411, 2430, -1660, 13.5f, 270);
				context.getInput().holdKeyFor(options -> options.keyUp, 10);
				shaken("driving in a street", back, type, () -> context.getInput().holdKeyFor(options -> options.keyUp, 30));
				server.push(165, new Bits().u16(79));
				context.waitTicks(5);
			}
		}
		for (boolean back : new boolean[] {false, true}) {
			server.push(12, FakeServer.vector(new Bits(), 1850, -2494, RUNWAY + 1));
			context.waitTicks(20);
			shaken("walking", back, CameraType.THIRD_PERSON_BACK, () -> context.getInput().holdKeyFor(options -> back ? options.keyDown : options.keyUp, 30));
		}
		context.runOnClient(client -> client.options.setCameraType(old));
	}

	// ---------- speeds ----------

	/** The model of the wheels and of the hull against the machine code of the original, from a standstill with the pedal down. */
	private void curves() {
		context.runOnClient(client -> {
			run.samp.gta.vehicle.Chassis.slipped();
			run.samp.gta.vehicle.Around road = run.samp.gta.vehicle.Around.flat(run.samp.gta.vehicle.Chassis.ROAD);
			run.samp.gta.vehicle.Around sea = Samp.session().map().vehicle(Samp.session().map().models.get(411)).around();
			sea.water = 0;
			try (java.io.InputStream in = VehicleTest.class.getResourceAsStream("/vehicle_speeds.txt")) {
				for (String line : new String(in.readAllBytes(), java.nio.charset.StandardCharsets.US_ASCII).lines().filter(l -> l.charAt(0) != '#').toList()) {
					String[] f = line.split(" ");
					run.samp.gta.vehicle.VehicleModel type = Samp.session().map().vehicle(Samp.session().map().models.get(Integer.parseInt(f[0])));
					run.samp.gta.vehicle.Chassis wheels = type.chassis();
					run.samp.gta.vehicle.Hull hull = type.hull();
					double worst = 0;
					double speed = 0;
					for (int half = 1; half < f.length; half++) {
						for (int i = 0; i < 30; i++) {
							if (wheels != null) {
								wheels.step(2.5 / 3, new run.samp.gta.vehicle.Chassis.Sticks(1, false, 0, 0, 0, false), true, 0, road);
							} else {
								hull.step(2.5 / 3, 1, 0, false, true, sea);
							}
						}
						speed = (wheels != null ? wheels : hull).velocity.length() * 180;
						worst = Math.max(worst, Math.abs(speed - Double.parseDouble(f[half])) / Math.max(20, speed));
					}
					Samp.LOG.info("model {}: {} km/h after thirty seconds, at most {} % off the original", f[0], speed, worst * 100);
					check(worst < 0.03, "the speeds of " + f[0] + " are off by " + worst);
				}
			} catch (IOException error) {
				throw new IllegalStateException(error);
			}
		});
	}

	/** Servers put vehicles into the road; they have to come out of it, standing or driven off at once. */
	private void sunk() {
		// The place in the constant is for the feet of a player, a metre over the asphalt.
		float road = RUNWAY - 1;
		for (int model : new int[] {515, 411, 522}) {
			for (float deep : new float[] {0.3f, 0.6f, 1.2f}) {
				float ride = context.computeOnClient(client -> Samp.session().map().vehicle(Samp.session().map().models.get(model)).ride);
				take(79, model, 1930, -2494, road + ride - deep, 0);
				String what = model + " put " + deep + " too low is at ";
				for (int i = 0; i < 2; i++) {
					double height = context.computeOnClient(client -> Samp.session().traffic().vehicle(79).centre(1).y) - road - ride;
					check(Math.abs(height) < 0.3, what + height);
					// Placed again under the driver, as a server may do at any time.
					server.push(159, FakeServer.vector(new Bits().u16(79), 1930, -2494, road + ride - deep));
					context.getInput().holdKeyFor(options -> options.keyUp, 20);
				}
				double height = context.computeOnClient(client -> Samp.session().traffic().vehicle(79).centre(1).y) - road - ride;
				double speed = context.computeOnClient(client -> Samp.session().traffic().vehicle(79).velocity().length() * 20);
				check(Math.abs(height) < 0.3 && speed > 3, what + height + " and goes " + speed);
				server.push(165, new Bits().u16(79));
				context.waitTicks(5);
			}
		}
	}

	/** An empty vehicle that the server puts into the air comes down on its wheels by itself. */
	private void hanging() {
		float road = RUNWAY - 1;
		for (int model : new int[] {515, 411, 522}) {
			float ride = context.computeOnClient(client -> Samp.session().map().vehicle(Samp.session().map().models.get(model)).ride);
			server.push(164, FakeServer.vector(new Bits().u16(79).u32(model), 1930, -2494, road + ride + 3).f32(0).u8(1).u8(3).f32(1000).raw(new byte[27]).u32(-1).u32(-1));
			context.waitTicks(70);
			for (int i = 0; i < 2; i++) {
				double off = context.computeOnClient(client -> Samp.session().traffic().vehicle(79).centre(1).y) - road - ride;
				// The springs of a bike without a rider keep it a little over the height with one; its wheels touch the road.
				check(Math.abs(off) < (model == 522 ? 0.1 : 0.06), model + " hangs " + off + " m over the road");
				server.push(159, FakeServer.vector(new Bits().u16(79), 1930, -2494, road + ride + 3));
				context.waitTicks(70);
			}
			server.push(165, new Bits().u16(79));
			context.waitTicks(5);
		}
	}

	/**
	 * Aircraft stand on the ground as in the original: created by the server, with a pilot, and again after a flight of a helicopter.
	 * game: how deep the springs of the original itself let the lowest point into the ground. The machine code run on a flat road, the origin
	 * and the rise of the nose: the Vortex always comes to 0.360 m, 7 cm of its skirt under the road. The original holds anything else where
	 * it slows down, so the height depends on the fall: the Baron comes to 0.19 to 0.31 m, highest at 0.307 with 0.236, where its wheels are
	 * just on the road; that is how the mod puts it.
	 */
	private void standing() {
		float road = RUNWAY - 1;
		java.util.Map<Integer, Float> game = java.util.Map.of(487, -0.19f, 447, -0.16f, 539, -0.07f);
		for (int model : new int[] {417, 425, 447, 469, 487, 488, 497, 548, 563, 464, 465, 501, 476, 511, 512, 513, 519, 520, 539, 553, 577, 592, 593}) {
			float ride = context.computeOnClient(client -> Samp.session().map().vehicle(Samp.session().map().models.get(model)).ride);
			server.push(164, FakeServer.vector(new Bits().u16(80).u32(model), 1930, -2494, road + ride + 0.25f).f32(0).u8(1).u8(3).f32(1000).raw(new byte[27]).u32(-1).u32(-1));
			context.waitTicks(3);
			double wanted = game.getOrDefault(model, 0f);
			double free = lowest(80) - road;
			server.push(70, new Bits().u16(80).u8(0));
			context.waitTicks(20);
			double piloted = lowest(80) - road;
			Samp.LOG.info("aircraft {} stands {} m over the ground, {} m with a pilot", model, free, piloted);
			check(Math.abs(free - wanted) < 0.07 && Math.abs(piloted - wanted) < 0.07, "aircraft " + model + " stands at " + free + " and " + piloted);
			if (model == 487) {
				context.getInput().holdKeyFor(options -> options.keyJump, 90);
				double up = lowest(80) - road;
				check(up > 2, "the helicopter does not take off: " + up);
				context.getInput().holdKeyFor(com.mojang.blaze3d.platform.InputConstants.KEY_C, 120);
				context.waitTicks(20);
				double down = lowest(80) - road;
				Samp.LOG.info("helicopter up {} down {}", up, down);
				check(Math.abs(down - wanted) < 0.07, "the helicopter has landed at " + down);
			}
			server.push(165, new Bits().u16(80));
			context.waitTicks(3);
		}
	}

	/** The lowest point of what is seen of a vehicle: the body and the wheels. */
	private double lowest(int id) {
		return context.computeOnClient(client -> {
			Traffic.Vehicle vehicle = Samp.session().traffic().vehicle(id);
			run.samp.gta.model.Mesh body = vehicle.type.build(new run.samp.gta.vehicle.Look(run.samp.gta.vehicle.Look.BODY, 1, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, false, false,
					List.of(), "", 0));
			double low = Double.MAX_VALUE;
			for (int i = 0; i < body.positions.length; i += 3) {
				low = Math.min(low, vehicle.point(new float[] {body.positions[i], body.positions[i + 1], body.positions[i + 2]}).y);
			}
			for (run.samp.gta.vehicle.VehicleModel.Piece piece : vehicle.type.pieces) {
				if (piece.role() == run.samp.gta.vehicle.VehicleModel.Role.WHEEL) {
					low = Math.min(low, vehicle.point(new float[] {piece.frame()[9], piece.frame()[10], piece.frame()[11]}).y - piece.radius());
				}
			}
			return low;
		});
	}

	/** Speeds that the code of gta_sa.exe gives on a flat road: ten seconds ahead, five back; see docs/vehicles.md. */
	private void speeds() {
		float[][] cases = {{462, 26.7f, 2.7f}, {522, 45.5f, 2.7f}, {411, 56.6f, 15.7f}, {431, 27.7f, 10.1f}};
		for (float[] one : cases) {
			take(78, (int) one[0], 1560, -2494, RUNWAY + 0.7f, 270);
			context.getInput().holdKeyFor(options -> options.keyUp, 200);
			float ahead = context.computeOnClient(client -> (float) Samp.session().traffic().vehicle(78).velocity().length() * 20);
			server.push(165, new Bits().u16(78));
			context.waitTicks(5);
			take(78, (int) one[0], 1860, -2494, RUNWAY + 0.7f, 270);
			context.getInput().holdKeyFor(options -> options.keyDown, 100);
			float back = context.computeOnClient(client -> (float) Samp.session().traffic().vehicle(78).velocity().length() * 20);
			server.push(165, new Bits().u16(78));
			context.waitTicks(5);
			Samp.LOG.info("model {} goes {} km/h after ten seconds, {} km/h back", (int) one[0], ahead * 3.6f, back * 3.6f);
			check(Math.abs(ahead / one[1] - 1) < 0.03 && Math.abs(back / one[2] - 1) < 0.05, "speed of " + (int) one[0] + ": " + ahead + " " + back);
		}
	}

	// ---------- smoothness ----------

	/** Called at the end of every client tick: the test itself may miss one. */
	private static volatile Consumer<Traffic> watcher = traffic -> {
	};

	/** The largest change from one tick to the next of the step along the nose, the height, the pitch and the turn, and the distance of a body from its seat. */
	private static final class Jitter {
		private final int vehicle;
		private final int person;
		private Vec3 at;
		private double[] before;
		private int ticks;
		private double step;
		/** How often the step has jumped one way right after the other. */
		private int flips;
		private double jump;
		private double height;
		private double pitch;
		private double turn;
		private double seat;
		private double squares;
		private double travelled;

		Jitter(int vehicle, int person) {
			this.vehicle = vehicle;
			this.person = person;
		}

		void tick(Traffic traffic) {
			Traffic.Vehicle v = traffic.vehicle(vehicle);
			Vec3 now = v.centre(1);
			Vec3 nose = v.point(new float[] {0, 1, 0}).subtract(now);
			double yaw = v.yaw(1);
			if (at != null) {
				Vec3 way = now.subtract(at);
				double[] next = {way.dot(nose), now.y, nose.y, yaw, before == null ? 0 : Mth.wrapDegrees(yaw - before[3])};
				if (ticks++ > 10) {
					double change = next[0] - before[0];
					step = Math.max(step, Math.abs(change));
					flips += Math.min(Math.abs(change), Math.abs(jump)) > 0.02 && change * jump < 0 ? 1 : 0;
					jump = change;
					squares += change * change;
					height = Math.max(height, Math.abs(next[1] - before[1]));
					pitch = Math.max(pitch, Math.toDegrees(Math.abs(next[2] - before[2])));
					turn = Math.max(turn, Math.abs(next[4] - before[4]));
					if (person >= 0) {
						seat = Math.max(seat, loose(traffic, v, 0, Samp.session().people().player(person).body));
					}
					if (traffic.ridden() == v) {
						seat = Math.max(seat, loose(traffic, v, traffic.seat(), Minecraft.getInstance().player));
					}
					travelled += next[0];
				}
				before = next;
			}
			at = now;
		}

		void check(String what, double limit) {
			Samp.LOG.info(String.format(java.util.Locale.ROOT, "jitter %s: step %.3f m (rms %.3f), height %.4f m, pitch %.3f deg, turn %.2f deg, seat %.4f m, went %.1f m in %d ticks",
					what, step, Math.sqrt(squares / Math.max(1, ticks - 11)), height, pitch, turn, seat, travelled, ticks));
			// The railway climbs a little, and a turn starts at once.
			VehicleTest.check(ticks > 20 && step < limit && height < 0.04 && pitch < 0.5 && turn < 2 && seat < 0.05, what + " shakes");
		}
	}

	/** Another car and the own one go straight, turn and brake, backwards and forwards. */
	private void smooth() {
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			if (Samp.session() != null) {
				watcher.accept(Samp.session().traffic());
			}
		});
		server.push(162, new Bits());
		server.push(137, new Bits().u16(6).u32(0x00FF00FF).u8(0).string8("Driver"));
		server.push(32, FakeServer.vector(new Bits().u16(6).u8(255).u32(0), 1850, LANE, RUNWAY + 1).f32(270).u32(0xFF8800FF).u8(4).raw(new byte[22]));
		for (int way : new int[] {-1, 1}) {
			server.push(164, vehicle(72, 596, 1850, LANE, 270, 0, 1, 0, 0, 0, 0, true, new int[0], 0));
			context.waitTicks(5);
			server.push(70, new Bits().u16(72).u8(1));
			context.waitTicks(5);
			report(way);
			server.push(165, new Bits().u16(72));
			context.waitTicks(5);
		}
		server.push(163, new Bits().u16(6));
		server.push(164, vehicle(75, 435, 1880, -2494, 270, 1, 1, 0, 0, 0, 0, false, new int[0], 0));
		take(74, 403, 1900, -2494, RUNWAY + 1.3f, 270);
		server.push(148, new Bits().u16(75).u16(74));
		context.waitTicks(10);
		back("truck", 74, 75);
		server.push(165, new Bits().u16(74));
		server.push(165, new Bits().u16(75));
		take(76, 537, 2555.46f, 2292.25f, 3.5f, 194);
		back("train", 76, 77);
		server.push(165, new Bits().u16(76));
		for (int way : new int[] {-1, 1}) {
			take(73, 411, 1850, -2494, RUNWAY + 0.7f, 270);
			Jitter jitter = new Jitter(73, -1);
			watcher = jitter::tick;
			context.getInput().holdKey(options -> way < 0 ? options.keyDown : options.keyUp);
			context.waitTicks(40);
			context.getInput().holdKeyFor(options -> options.keyRight, 40);
			context.getInput().releaseKey(options -> way < 0 ? options.keyDown : options.keyUp);
			context.getInput().holdKeyFor(options -> way < 0 ? options.keyUp : options.keyDown, 12);
			watcher = traffic -> {
			};
			// The reverse gear changes the step by 0.053 m in a tick, the brakes by 0.065 m, and a car steered backwards slides aside.
			jitter.check("own " + (way < 0 ? "backwards" : "forwards"), way < 0 ? 0.09 : 0.07);
			Samp.LOG.info("the step has jumped to and fro {} times", jitter.flips);
			check(jitter.flips < 3, "the own car shakes to and fro " + jitter.flips + " times");
			server.push(165, new Bits().u16(73));
			context.waitTicks(5);
		}
	}

	/** The own truck and train push what hangs behind them. */
	private void back(String what, int first, int second) {
		Jitter front = new Jitter(first, -1);
		Jitter behind = new Jitter(second, -1);
		watcher = traffic -> {
			front.tick(traffic);
			behind.tick(traffic);
		};
		context.getInput().holdKeyFor(options -> options.keyDown, 60);
		watcher = traffic -> {
		};
		front.check("own " + what + " backwards", 0.05);
		behind.check("behind the " + what, 0.05);
	}

	private record Sent(long at, Bits packet) {
	}

	/** The way of a driver on the clock, told in packets that leave every 30 to 120 ms and are up to 15 ms late. */
	private void report(int way) {
		Random random = new Random(7);
		List<Sent> packets = new ArrayList<>();
		double x = 1850;
		double y = LANE;
		double heading = Math.toRadians(270);
		double speed = 10 * way;
		int next = 0;
		for (int ms = 0; ms < 5500; ms++) {
			heading += ms >= 2500 && ms < 4000 ? 0.0006 : 0;
			speed = ms >= 4000 ? way * Math.max(0, Math.abs(speed) - 0.008) : speed;
			x -= Math.sin(heading) * speed / 1000;
			y += Math.cos(heading) * speed / 1000;
			if (ms == next) {
				packets.add(new Sent((ms + random.nextInt(16)) * 1_000_000L, remote(6, 72, (float) x, (float) y, heading, speed)));
				next += 30 + random.nextInt(91);
			}
		}
		String[] names = {"straight", "turning", "braking"};
		Jitter[] parts = new Jitter[names.length];
		for (int i = 0; i < parts.length; i++) {
			parts[i] = new Jitter(72, 6);
		}
		long start = System.nanoTime();
		watcher = traffic -> {
			long ms = (System.nanoTime() - start) / 1_000_000;
			parts[ms < 2600 ? 0 : ms < 4100 ? 1 : 2].tick(traffic);
		};
		Thread sender = new Thread(() -> {
			for (Sent sent : packets) {
				LockSupport.parkNanos(sent.at - (System.nanoTime() - start));
				server.packet(sent.packet);
			}
		}, "Driver");
		sender.setDaemon(true);
		sender.start();
		while (System.nanoTime() - start < 5_600_000_000L) {
			context.waitTick();
		}
		watcher = traffic -> {
		};
		for (int i = 0; i < parts.length; i++) {
			parts[i].check("other " + (way < 0 ? "backwards " : "forwards ") + names[i], LIMITS[i]);
		}
	}

	private static final double[] LIMITS = {0.05, 0.05, 0.08};

	/** Server form of the packet of a driver with any heading, in radians, and speed along the nose. */
	private static Bits remote(int player, int vehicle, float x, float y, double heading, double speed) {
		Bits out = new Bits().u8(200).u16(player).u16(vehicle).u16(0).u16(0).u16(speed < 0 ? 32 : 8);
		double z = -Math.sin(heading / 2);
		out.bit(Math.cos(heading / 2) < 0).bit(false).bit(false).bit(z < 0).u16(0).u16(0).u16((int) Math.round(Math.abs(z) * 65535));
		FakeServer.vector(out, x, y, RUNWAY - 0.28f).f32((float) Math.abs(speed / 50));
		if (speed != 0) {
			double sign = Math.signum(speed);
			out.u16((int) Math.round((1 - Math.sin(heading) * sign) * 32767.5)).u16((int) Math.round((1 + Math.cos(heading) * sign) * 32767.5)).u16(32768);
		}
		return out.u16(1000).u8(0xF0).u8(0).bit(true).bit(false).bit(false).bit(false);
	}

	// ---------- another driver ----------

	private static final float LANE = -2486;

	/** Server form of a driver packet for a vehicle that goes east. */
	private static Bits remote(int player, int vehicle, float x, float y, float speed, int health, boolean siren, int trailer) {
		Bits out = new Bits().u8(200).u16(player).u16(vehicle).u16(0).u16(0).u16(8);
		// w and z are negative, x and y are zero: the quaternion of the protocol is inverted.
		out.bit(true).bit(false).bit(false).bit(true).u16(0).u16(0).u16(46340);
		FakeServer.vector(out, x, y, RUNWAY - 0.28f).f32(speed / 50).u16(65535).u16(32767).u16(32767);
		out.u16(health).u8(0xF0).u8(0).bit(siren).bit(false).bit(false).bit(trailer != 0);
		return trailer == 0 ? out : out.u16(trailer);
	}

	/** The camera of a spectator stays with the vehicle, so its way shows how smoothly the vehicle goes. */
	private void others() {
		server.push(137, new Bits().u16(6).u32(0x00FF00FF).u8(0).string8("Driver"));
		server.push(32, FakeServer.vector(new Bits().u16(6).u8(255).u32(0), 1850, LANE, RUNWAY + 1).f32(270).u32(0xFF8800FF).u8(4).raw(new byte[22]));
		server.push(164, vehicle(70, 596, 1850, LANE, 270, 0, 1, 0, 0, 0, 0, true, new int[0], 0));
		server.push(124, new Bits().u32(1));
		server.push(127, new Bits().u16(70).u8(1));
		context.waitTicks(20);
		int jerks = 0;
		double before = 0;
		double least = 100;
		double most = 0;
		for (int i = 0; i < 100; i++) {
			if (i % 3 == 0) {
				server.packet(remote(6, 70, 1850 + i * 1.0f, LANE, 20, 900, true, 0));
			}
			context.waitTick();
			double x = context.computeOnClient(client -> Samp.session().traffic().vehicle(70).centre(1).x);
			double off = context.computeOnClient(client -> loose(Samp.session().traffic(), Samp.session().traffic().vehicle(70), 0,
					Samp.session().people().player(6).body));
			check(i < 10 || off < 0.05, "another driver shakes in the seat: " + off);
			if (i > 30) {
				jerks += Math.abs(x - before - 1) > 0.4 ? 1 : 0;
				least = Math.min(least, x - before);
				most = Math.max(most, x - before);
			}
			before = x;
		}
		context.takeScreenshot("other-driver");
		Samp.LOG.info("another driver goes {} to {} metres in a tick, at {}", least, most, before);
		// Now and then the client makes two ticks for one of the test.
		check(jerks < 3, "another vehicle jerks: " + jerks);
		check(Math.abs(before - 1949) < 3, "another vehicle is late: " + before);

		Bits still = FakeServer.vector(FakeServer.vector(new Bits().u8(209).u16(6).u16(71).u8(0), 0, 1, 0), -1, 0, 0);
		server.push(164, vehicle(71, 411, 1960, LANE, 0, 3, 1, 0, 0, 0, 0, false, new int[0], 0));
		FakeServer.vector(still, 1965, LANE, RUNWAY - 0.28f);
		FakeServer.vector(FakeServer.vector(still, 0, 0, 0), 0, 0, 0).f32(300);
		context.waitTicks(3);
		server.push(127, new Bits().u16(71).u8(1));
		server.packet(still);
		context.waitTicks(40);
		context.takeScreenshot("unoccupied");
		server.push(106, new Bits().u16(71).u32(0x3300000).u32(0x04040404).u8(0).u8(3));
		server.push(26, new Bits().u16(6).u16(70).u8(0));
		context.waitTicks(10);
		context.takeScreenshot("damaged");
		server.push(65, new Bits().u16(71).u8(3));
		context.waitTicks(5);
		context.takeScreenshot("other-interior");
		server.push(124, new Bits().u32(0));
		context.waitTicks(20);
	}

	/** Checks the packets of one kind and returns the last speed in metres per second. */
	private float follow(int id) {
		float[] before = null;
		float speed = 0;
		for (byte[] packet : server.received.getOrDefault(id, java.util.List.of())) {
			Bits in = new Bits(packet);
			in.raw(25);
			float[] at = in.vector();
			float[] v = in.vector();
			speed = (float) Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]) * 50;
			if (before != null) {
				float x = at[0] - before[0] - v[0] * 2.5f;
				float y = at[1] - before[1] - v[1] * 2.5f;
				check(Math.hypot(x, y) < 0.3, "the reported speed is not the real one: " + x + " " + y);
			}
			before = at;
		}
		return speed;
	}

	// ---------- materials ----------

	/** Christmas balls and trees: plain, coloured, and with another texture. */
	private void objects() {
		int[] models = {19059, 19076};
		for (int row = 0; row < 2; row++) {
			for (int i = 0; i < 4; i++) {
				Bits out = new Bits().u16(100 + row * 10 + i).u32(models[row]);
				FakeServer.vector(out, 2488 + i * (row == 0 ? 2 : 6), row == 0 ? -1672 : -1660, row == 0 ? 14 : 12.6f);
				FakeServer.vector(out, 0, 0, 0).f32(300).u8(0).u16(NOTHING).u16(NOTHING);
				switch (i) {
					case 1 -> material(material(out.u8(2), 0, 0, "none", "none", 0xFF20C0FF), 1, 0, "none", "none", 0x8000FF00);
					case 2 -> material(out.u8(1), 1, 18646, "matcolours", "red", 0);
					case 3 -> material(out.u8(1), 0, 0xFFFF, "none", "none", 0xFFFF4040);
					default -> out.u8(0);
				}
				server.push(44, out);
			}
		}
		shot("materials", 2493, -1680, 16, 2494, -1665, 15);
	}

	private static Bits material(Bits out, int slot, int model, String txd, String texture, int colour) {
		return out.u8(1).u8(slot).u16(model).string8(txd).string8(texture).u32(colour);
	}
}
