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
	private static final int GATE = 73;
	private static final int BARRIER = 74;
	private static final int CARRIER = 75;
	private static final int HANGING = 76;
	private static final int CAR = 41;
	private static final float STREET = 12.4f;
	private static final float RUNWAY = 12.55f;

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
			gates();
			machines();
			stairs();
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
		create(id, model, x, y, z, 0, 0, angle);
	}

	private void create(int id, int model, float x, float y, float z, float rx, float ry, float rz) {
		server.push(44, FakeServer.vector(FakeServer.vector(new Bits().u16(id).u32(model), x, y, z), rx, ry, rz).f32(300).u8(0).u16(0xFFFF).u16(0xFFFF)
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
		check(context.computeOnClient(client -> Samp.session().map().placements.stream()
				.noneMatch(p -> p.model.id() >= 4504 && p.model.id() <= 4527)), "roadblocks of the single player are on the map");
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

	// ---------- what the server moves ----------

	/** Closed to the south, open to the north. */
	private static final float GATE_X = 1900;
	private static final float SHUT = -2494;

	private void gates() {
		server.push(71, new Bits());
		context.waitFor(client -> !Samp.session().riding(), 200);
		create(GATE, 980, GATE_X, SHUT, RUNWAY + 1.8f, 90);
		Placement gate = context.computeOnClient(client -> object(GATE));
		stand(GATE_X - 3, SHUT, 270);
		context.getInput().holdKey(options -> options.keyUp);
		context.waitTicks(30);
		double x = context.computeOnClient(client -> client.player.getX());
		check(x < GATE_X - 0.2, "the shut gate let the player through: " + x);
		context.takeScreenshot("gate-shut");
		move(GATE, GATE_X, SHUT, RUNWAY + 1.8f, SHUT + 13, 6, 90);
		float edge = 0;
		for (int i = 0; i < 80 && x < GATE_X + 0.5; i++) {
			context.waitTick();
			x = context.computeOnClient(client -> client.player.getX());
			edge = context.computeOnClient(client -> gate.transform.y) - 5.9f;
		}
		context.getInput().releaseKey(options -> options.keyUp);
		check(x >= GATE_X + 0.5, "the open gate held the player at " + x);
		check(edge > SHUT - 1, "the player went through the leaf, its edge was at " + (edge - SHUT));
		context.waitTicks(40);
		context.takeScreenshot("gate-open");

		// It shuts on a player, then on a car.
		stand(GATE_X, SHUT, 270);
		double[] pushed = shut(() -> context.computeOnClient(client -> new double[] {client.player.getX(), -client.player.getZ(), client.player.getY()}));
		Samp.LOG.info("gate and player: farthest tick {} m, height {}, at {} {}", pushed[0], pushed[1], pushed[2], pushed[3]);
		check(pushed[0] < 1 && Math.abs(pushed[1] - RUNWAY) < 1, "the gate threw the player: " + pushed[0] + ", " + pushed[1]);
		stand(GATE_X - 3, SHUT, 270);
		sit(CAR + 2, GATE_X - 12, SHUT, 270);
		double at = drive(40);
		check(at < GATE_X - 1, "the shut gate let the car through: " + at);
		context.takeScreenshot("gate-car");
		move(GATE, GATE_X, SHUT, RUNWAY + 1.8f, SHUT + 13, 13, 90);
		context.waitTicks(30);
		at = drive(60);
		check(at > GATE_X + 3, "the open gate held the car at " + at);
		sit(CAR + 3, GATE_X, SHUT, 270);
		pushed = shut(() -> context.computeOnClient(client -> {
			float[] p = Samp.session().traffic().ridden().position();
			return new double[] {p[0], p[1], p[2]};
		}));
		Samp.LOG.info("gate and car: farthest tick {} m, height {}, at {} {}", pushed[0], pushed[1], pushed[2], pushed[3]);
		context.takeScreenshot("gate-on-car");
		check(pushed[0] < 1 && Math.abs(pushed[1] - RUNWAY - 0.6) < 1, "the gate threw the car: " + pushed[0] + ", " + pushed[1]);
		at = drive(60);
		check(at > GATE_X + 5, "the car cannot leave the gate that shut on it: " + at);

		// A barrier that turns, and a leaf that hangs on an object which moves.
		create(BARRIER, 968, GATE_X + 30, SHUT - 3, RUNWAY + 0.8f, 0, 90, 90);
		sit(CAR + 4, GATE_X + 18, SHUT, 270);
		at = drive(50);
		context.takeScreenshot("barrier-shut");
		check(at < GATE_X + 29.5, "the shut barrier let the car through: " + at);
		server.push(99, FakeServer.vector(FakeServer.vector(FakeServer.vector(new Bits().u16(BARRIER), GATE_X + 30, SHUT - 3, RUNWAY + 0.8f), GATE_X + 30, SHUT - 3,
				RUNWAY + 0.81f).f32(0.01f), 0, 0, 90));
		context.waitTicks(40);
		at = drive(60);
		context.takeScreenshot("barrier-open");
		check(at > GATE_X + 33, "the open barrier held the car at " + at);
		server.push(71, new Bits());
		context.waitFor(client -> !Samp.session().riding(), 200);
		create(CARRIER, 1337, GATE_X - 60, SHUT, RUNWAY - 3, 0);
		server.push(44, FakeServer.vector(FakeServer.vector(FakeServer.vector(FakeServer.vector(new Bits().u16(HANGING).u32(980), GATE_X - 60, SHUT, RUNWAY), 0, 0, 0).f32(300)
				.u8(0).u16(0xFFFF).u16(CARRIER), 0, 0, 4.8f), 0, 0, 90).u8(1).u8(0));
		context.waitFor(client -> Samp.session().objects().get(HANGING) != null, 100);
		stand(GATE_X - 63, SHUT, 270);
		context.getInput().holdKeyFor(options -> options.keyUp, 30);
		x = context.computeOnClient(client -> client.player.getX());
		check(x < GATE_X - 60.2, "the hanging gate let the player through: " + x);
		move(CARRIER, GATE_X - 60, SHUT, RUNWAY - 3, SHUT + 13, 13, 0);
		context.waitTicks(30);
		context.getInput().holdKeyFor(options -> options.keyUp, 30);
		x = context.computeOnClient(client -> client.player.getX());
		check(x > GATE_X - 59.5, "the hanging gate did not go with its carrier: " + x);
	}

	private void move(int id, float x, float y, float z, float to, float speed, float angle) {
		server.push(99, FakeServer.vector(FakeServer.vector(FakeServer.vector(new Bits().u16(id), x, y, z), x, to, z).f32(speed), 0, 0, angle));
	}

	/** Shuts the gate and watches a body: its longest way in a tick, its height, and where it ends. */
	private double[] shut(java.util.function.Supplier<double[]> body) {
		move(GATE, GATE_X, SHUT + 13, RUNWAY + 1.8f, SHUT, 6, 90);
		double[] last = body.get();
		double most = 0;
		for (int i = 0; i < 80; i++) {
			context.waitTick();
			double[] now = body.get();
			most = Math.max(most, Math.sqrt(Math.pow(now[0] - last[0], 2) + Math.pow(now[1] - last[1], 2) + Math.pow(now[2] - last[2], 2)));
			last = now;
		}
		return new double[] {most, last[2], last[0], last[1]};
	}

	private void stand(float x, float y, float angle) {
		server.push(12, FakeServer.vector(new Bits(), x, y, RUNWAY + 1));
		context.waitTicks(15);
		context.runOnClient(client -> client.player.setYRot(180 - angle));
		context.waitTicks(3);
	}

	private void sit(int id, float x, float y, float angle) {
		server.push(164, FakeServer.vector(new Bits().u16(id).u32(560), x, y, RUNWAY + 0.7f).f32(angle).u8(1).u8(1).f32(1000).raw(new byte[27]).u32(-1).u32(-1));
		server.push(70, new Bits().u16(id).u8(0));
		context.waitFor(client -> Samp.session().riding() && Samp.session().traffic().ridden().id == id, 200);
		context.waitTicks(20);
	}

	/** Metres to the east where the car is after so many ticks of gas. */
	private double drive(int ticks) {
		context.getInput().holdKeyFor(options -> options.keyUp, ticks);
		return context.computeOnClient(client -> (double) Samp.session().traffic().ridden().position()[0]);
	}

	// ---------- what the engine moves ----------

	private void machines() {
		// Oil pumps in the desert.
		server.push(12, FakeServer.vector(new Bits(), 354, 1280, 20));
		context.waitTicks(20);
		Placement pump = placed(3426, 354, 1302);
		context.runOnClient(client -> client.player.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES,
				new Vec3(pump.transform.x, pump.transform.z + 3, -pump.transform.y)));
		context.waitFor(client -> Samp.session().settled(), 1200);
		context.waitTicks(5);
		context.takeScreenshot("pump-one");
		float[] one = part(pump);
		context.waitTicks(40);
		context.takeScreenshot("pump-two");
		float[] two = part(pump);
		check(Math.abs(one[0] - two[0]) > 0.1 && Math.abs(one[1] - two[1]) > 0.05, "the oil pump stands still");
		int total = context.computeOnClient(client -> (int) Samp.session().map().placements.stream().filter(p -> Samp.session().map().moving(p.model)).count());
		int alive = context.computeOnClient(client -> (int) Samp.session().map().placements.stream().filter(p -> Samp.session().map().machine(p.model) != null).count());
		Samp.LOG.info("machines {} of {}", alive, total);
		check(alive == total, alive + " of " + total + " machines have moving parts");
	}

	private float[] part(Placement placement) {
		return context.computeOnClient(client -> {
			// The first part goes up and down, the second turns.
			var parts = Samp.session().works().parts(placement);
			return new float[] {parts.get(0).transform.z, parts.get(1).transform.m[5], parts.get(1).transform.m[7]};
		});
	}

	private Placement placed(int model, float x, float y) {
		return context.computeOnClient(client -> Samp.session().map().placements.stream()
				.filter(p -> p.model.id() == model && Math.abs(p.transform.x - x) < 2 && Math.abs(p.transform.y - y) < 2).findFirst().orElseThrow());
	}

	/** Stands on the lower end of an escalator and lets it carry. */
	private void stairs() {
		Placement stairs = placed(3586, 1107, -1619);
		context.runOnClient(client -> {
			Transform t = stairs.transform;
			client.player.setPos(new Vec3(t.worldX(-0.96f, 5.5f, 0), t.worldZ(-0.96f, 5.5f, -3.1f), -t.worldY(-0.96f, 5.5f, 0)));
			client.player.setDeltaMovement(Vec3.ZERO);
		});
		context.waitTicks(10);
		double low = context.computeOnClient(client -> client.player.getY());
		context.waitFor(client -> Samp.session().settled(), 1200);
		context.waitTicks(100);
		context.takeScreenshot("escalator");
		context.waitTicks(260);
		double high = context.computeOnClient(client -> client.player.getY());
		Samp.LOG.info("escalator from {} to {}", low, high);
		check(high - low > 5.5, "the escalator carried the player only " + (high - low) + " m up");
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
