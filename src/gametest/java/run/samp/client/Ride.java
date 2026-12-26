package run.samp.client;

import java.io.IOException;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Options;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;

import org.joml.Vector3f;

import run.samp.client.ui.ClassScreen;
import run.samp.client.world.Traffic;
import run.samp.client.world.vehicle.Motion;
import run.samp.net.FakeServer;
import run.samp.net.raknet.Bits;

/** A short test of vehicles on the runway of the airport: joins the server, and tells everything that is wrong at once. */
abstract class Ride implements FabricClientGameTest {
	/** The asphalt, and a row along it without anything on it. */
	static final float ROAD = 12.55f;
	static final float LANE = -2494;
	static final float EAST = 270;

	ClientGameTestContext context;
	FakeServer server;
	private final StringBuilder wrong = new StringBuilder();

	/** Everything about a vehicle at one tick, in the axes of the game and in metres and seconds. */
	record State(Vector3f at, Vector3f speed, Vector3f nose, Vector3f right, Vector3f over, float health, int wheels, float power) {
		float fast() {
			return speed.length();
		}

		@Override
		public String toString() {
			return String.format(java.util.Locale.ROOT, "at %.2f %.2f %.2f speed %.2f %.2f %.2f nose %.2f %.2f %.2f over %.2f health %.0f wheels %d power %.2f", at.x, at.y,
					at.z, speed.x, speed.y, speed.z, nose.x, nose.y, nose.z, over.z, health, wheels, power);
		}
	}

	abstract void ride();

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
			context.waitTicks(20);
			ride();
		} catch (IOException error) {
			throw new IllegalStateException(error);
		}
		context.runOnClient(client -> client.disconnectFromWorld(Component.literal("done")));
		context.waitFor(client -> client.level == null && client.getSingleplayerServer() == null && Samp.session() == null, 400);
		context.setScreen(TitleScreen::new);
		if (!wrong.isEmpty()) {
			throw new AssertionError(wrong.toString());
		}
	}

	void expect(boolean condition, String what) {
		if (!condition) {
			Samp.LOG.info("WRONG: {}", what);
			wrong.append(what).append('\n');
		}
	}

	/** A new vehicle; low: metres of its origin over the asphalt. */
	void create(int id, int model, float x, float y, float low, float angle) {
		server.push(164, FakeServer.vector(new Bits().u16(id).u32(model), x, y, ROAD + low).f32(angle).u8(1).u8(1).f32(1000).raw(new byte[27]).u32(-1).u32(-1));
	}

	void drive(int id) {
		server.push(70, new Bits().u16(id).u8(0));
		context.waitFor(client -> Samp.session().riding(), 100);
		context.waitTicks(5);
	}

	void remove(int id) {
		server.push(165, new Bits().u16(id));
		context.waitTicks(5);
	}

	void push(float x, float y, float z) {
		server.push(91, FakeServer.vector(new Bits().u8(0), x / Motion.WIRE, y / Motion.WIRE, z / Motion.WIRE));
	}

	/** Holds a key for some ticks. */
	void hold(java.util.function.Function<Options, KeyMapping> key, int ticks) {
		context.getInput().holdKeyFor(key, ticks);
	}

	State state(int id) {
		return context.computeOnClient(client -> {
			Traffic.Vehicle vehicle = Samp.session().traffic().vehicle(id);
			Motion motion = vehicle.motion();
			return new State(new Vector3f(motion.at), new Vector3f(motion.velocity), motion.turn.transform(new Vector3f(0, 1, 0)), motion.turn.transform(new Vector3f(1, 0, 0)),
					motion.turn.transform(new Vector3f(0, 0, 1)), vehicle.health(), motion.chassis() == null ? -1 : motion.chassis().wheels(), motion.power());
		});
	}

	State tell(String what, int id) {
		State now = state(id);
		Samp.LOG.info("{}: {}", what, now);
		return now;
	}
}
