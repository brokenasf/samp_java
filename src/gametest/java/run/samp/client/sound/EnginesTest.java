package run.samp.client.sound;

import java.io.IOException;
import java.util.Map;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;

import run.samp.client.Samp;
import run.samp.client.ui.ClassScreen;
import run.samp.net.FakeServer;
import run.samp.net.raknet.Bits;

/** Sounds of vehicles on the runway: the samples and their speed, not what they sound like. */
public final class EnginesTest implements FabricClientGameTest {
	private static final float RUNWAY = 13.55f;
	private static final float LANE = -2494;
	private static final int DRIVER = 6;
	private static final int ID = 20;

	private ClientGameTestContext context;
	private FakeServer server;

	@Override
	public void runTest(ClientGameTestContext context) {
		if (System.getenv("SAMP_QUICK") != null || System.getenv("SAMP_LIVE") != null) {
			return;
		}
		this.context = context;
		check(VehicleSounds.attenuation(4) == 0 && Math.abs(VehicleSounds.attenuation(10) + 14.57f) < 0.2f, "the distance is wrong");
		try (FakeServer server = new FakeServer()) {
			this.server = server;
			context.runOnClient(client -> Samp.connect(new TitleScreen(), "samp://127.0.0.1:" + server.port(), "Carl_Tester"));
			context.waitFor(client -> client.gui.screen() instanceof ClassScreen, 1200);
			context.runOnClient(client -> Samp.session().requestSpawn());
			context.waitFor(client -> server.log.contains("spawned"), 200);
			context.waitTicks(40);
			// The Infernus, the Linerunner and the NRG-500.
			other(411, 38, 37);
			own(411, 38, 37);
			own(403, 84, 83);
			own(522, 125, 124);
		} catch (IOException error) {
			throw new IllegalStateException(error);
		}
		context.runOnClient(client -> client.disconnectFromWorld(Component.literal("done")));
		context.waitFor(client -> client.level == null && client.getSingleplayerServer() == null && Samp.session() == null, 400);
		context.setScreen(TitleScreen::new);
	}

	private void own(int model, int pulling, int idling) {
		server.push(164, vehicle(ID, model, 1880));
		context.waitTicks(10);
		check(heard().isEmpty(), "a parked vehicle sounds: " + heard());
		server.push(70, new Bits().u16(ID).u8(0));
		context.waitFor(client -> Samp.session().riding(), 100);
		context.waitTicks(20);
		check(heard().keySet().equals(java.util.Set.of(idling + "/1")), model + " stands with " + heard());
		context.getInput().holdKey(options -> options.keyUp);
		context.waitTicks(40);
		Map<String, Float> first = heard();
		check(first.containsKey(pulling + "/0"), model + " pulls away with " + first);
		float rises = first.get(pulling + "/0");
		context.waitTicks(5);
		StringBuilder log = new StringBuilder();
		for (int i = 0; i < 8; i++) {
			context.waitTicks(10);
			log.append(heard()).append(speed()).append(' ');
		}
		Samp.LOG.info("engine of {}: {} {}", model, first, log);
		check(rises > 0.9f, model + " turns at " + rises);
		context.getInput().releaseKey(options -> options.keyUp);
		context.waitTicks(3);
		check(heard().containsKey(idling + "/1") && heard().containsKey(pulling + "/2"), model + " without gas has " + heard());
		context.getInput().holdKeyFor(options -> options.keyDown, 60);
		server.push(71, new Bits());
		context.waitFor(client -> !Samp.session().riding(), 100);
		context.waitTicks(5);
		check(heard().isEmpty(), model + " sounds without a driver: " + heard());
		// The server switches the engine on and off.
		server.push(24, parameters(1));
		context.waitTicks(5);
		check(!heard().isEmpty(), model + " is silent with its engine on");
		server.push(24, parameters(0));
		context.waitTicks(5);
		check(heard().isEmpty(), model + " sounds without its engine: " + heard());
		server.push(165, new Bits().u16(ID));
		context.waitTicks(5);
	}

	private void other(int model, int pulling, int idling) {
		context.runOnClient(client -> client.player.setPos(1900, RUNWAY + 0.1, -LANE + 10));
		server.push(137, new Bits().u16(DRIVER).u32(0x00FF00FF).u8(0).string8("Driver"));
		server.push(32, FakeServer.vector(new Bits().u16(DRIVER).u8(255).u32(0), 1880, LANE, RUNWAY + 1).f32(270).u32(-1).u8(4).raw(new byte[22]));
		server.push(164, vehicle(ID, model, 1880));
		drive(1880, 0, 20);
		check(heard().keySet().equals(java.util.Set.of(idling + "/1")), "another one stands with " + heard());
		drive(1880, 15, 30);
		float slow = heard().getOrDefault(idling + "/0", 0f);
		drive(1902, 40, 24);
		float fast = heard().getOrDefault(idling + "/0", 0f);
		Samp.LOG.info("the other engine turns at {} and at {}", slow, fast);
		check(slow > 0.8f && fast > slow + 0.05f, "the speed is not heard: " + slow + " and " + fast);
		check(!heard().containsKey(pulling + "/0"), "gears of another one: " + heard());
		server.push(165, new Bits().u16(ID));
		context.waitTicks(5);
		check(heard().isEmpty(), "a vehicle that is gone sounds: " + heard());
		server.push(163, new Bits().u16(DRIVER));
		server.push(138, new Bits().u16(DRIVER).u8(0));
	}

	private void drive(float x, float speed, int ticks) {
		for (int i = 0; i < ticks; i += 2) {
			Bits out = new Bits().u8(200).u16(DRIVER).u16(ID).u16(0).u16(0).u16(8);
			out.bit(true).bit(false).bit(false).bit(true).u16(0).u16(0).u16(46340);
			FakeServer.vector(out, x + speed * i / 20, LANE, RUNWAY + 0.72f).f32(speed / 50);
			if (speed > 0) {
				out.u16(65535).u16(32767).u16(32767);
			}
			server.packet(out.u16(1000).u8(0xF0).u8(0).bit(false).bit(false).bit(false).bit(false));
			context.waitTicks(2);
		}
	}

	/** Without the starter, which goes on for a second. */
	private Map<String, Float> heard() {
		Map<String, Float> all = context.computeOnClient(client -> Samp.session().engines().heard(ID));
		all.remove(Motor.START_BANK + "/" + Motor.START);
		return all;
	}

	private int speed() {
		return context.computeOnClient(client -> Math.round(Samp.session().traffic().ridden().motion().forward()));
	}

	private static Bits parameters(int engine) {
		byte[] raw = new byte[16];
		java.util.Arrays.fill(raw, (byte) -1);
		raw[0] = (byte) engine;
		return new Bits().u16(ID).raw(raw);
	}

	private static Bits vehicle(int id, int model, float x) {
		return FakeServer.vector(new Bits().u16(id).u32(model), x, LANE, RUNWAY + 0.7f).f32(270).u8(1).u8(1).f32(1000).u8(0).u32(0).u32(0).u8(0).u8(0)
				.u8(0).raw(new byte[14]).u8(0).u32(-1).u32(-1);
	}

	private static void check(boolean condition, String what) {
		if (!condition) {
			throw new AssertionError(what);
		}
	}
}
