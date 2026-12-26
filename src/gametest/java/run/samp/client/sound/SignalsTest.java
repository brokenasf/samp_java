package run.samp.client.sound;

import java.io.IOException;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import com.mojang.blaze3d.platform.InputConstants;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;

import run.samp.client.Samp;
import run.samp.client.ui.ClassScreen;
import run.samp.net.FakeServer;
import run.samp.net.raknet.Bits;

/** Horn and siren, and the engines of boats, aircraft, trains and bicycles: the samples and their speed, not what they sound like. */
public final class SignalsTest implements FabricClientGameTest {
	private static final float RUNWAY = 13.55f;
	private static final float LANE = -2494;
	private static final int DRIVER = 6;
	private static final int ID = 20;
	private static final int HORN = 2;
	/** The only one with a siren: there the horn key switches it. */
	private static final int POLICE = 596;

	private ClientGameTestContext context;
	private FakeServer server;
	/** Everything that is wrong, told at once. */
	private final StringBuilder wrong = new StringBuilder();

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
			context.waitTicks(40);
			other();
			horn();
			// The Dinghy, the Maverick, the Dodo, the Shamal, the Freight and the BMX.
			engine(473, "21/0");
			engine(487, "85/0", "85/1");
			engine(593, "120/0", "120/1");
			engine(519, "138/10", "138/11", "138/26");
			engine(537, "131/0", "131/2");
			engine(481, "18/0", "18/1");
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

	/** The police car of another player; its horn is number 7 of the bank. */
	private void other() {
		context.runOnClient(client -> client.player.setPos(1890, RUNWAY + 0.1, -LANE + 10));
		server.push(137, new Bits().u16(DRIVER).u32(0x00FF00FF).u8(0).string8("Driver"));
		server.push(32, FakeServer.vector(new Bits().u16(DRIVER).u8(255).u32(0), 1880, LANE, RUNWAY + 1).f32(270).u32(-1).u8(4).raw(new byte[22]));
		server.push(164, vehicle(POLICE));
		String horn = "74/" + context.computeOnClient(client -> horn(POLICE));
		stand(0, false);
		expect("a quiet driver", Set.of(horn, "74/10", "74/11"), false);
		stand(HORN, false);
		expect("the horn of another one", Set.of(horn), true);
		stand(0, false);
		expect("a released horn", Set.of(horn), false);
		stand(0, true);
		expect("the siren of another one", Set.of("74/10"), true);
		stand(HORN, true);
		expect("the siren with the horn", Set.of("74/11"), true);
		expect("the siren with the horn", Set.of("74/10", horn), false);
		stand(0, false);
		expect("a siren that is off", Set.of("74/10", "74/11"), false);
		server.push(163, new Bits().u16(DRIVER));
		server.push(138, new Bits().u16(DRIVER).u8(0));
		server.push(165, new Bits().u16(ID));
		context.waitTicks(5);
	}

	private void horn() {
		enter(411);
		String horn = "74/" + context.computeOnClient(client -> horn(411));
		context.getInput().holdKey(InputConstants.KEY_H);
		context.waitTicks(10);
		expect("the own horn", Set.of(horn), true);
		context.getInput().releaseKey(InputConstants.KEY_H);
		context.waitTicks(4);
		expect("the own horn after the key", Set.of(horn), false);
		leave("the car");
	}

	private void engine(int model, String... samples) {
		enter(model);
		context.waitTicks(20);
		Map<String, Float> before = heard();
		context.getInput().holdKey(options -> options.keyUp);
		context.waitTicks(60);
		Map<String, Float> after = heard();
		context.getInput().releaseKey(options -> options.keyUp);
		Samp.LOG.info("model {} sounds {} and under way {}", model, before, after);
		expect("model " + model, Set.of(samples), true);
		if (after.getOrDefault(samples[0], 0f) <= before.getOrDefault(samples[0], 0f)) {
			wrong.append(model).append(" does not speed up: ").append(before).append(' ').append(after).append('\n');
		}
		leave("model " + model);
	}

	private void enter(int model) {
		server.push(164, vehicle(model));
		context.waitTicks(5);
		server.push(70, new Bits().u16(ID).u8(0));
		context.waitFor(client -> Samp.session().riding(), 100);
		context.waitTicks(5);
	}

	private void leave(String what) {
		server.push(165, new Bits().u16(ID));
		context.waitFor(client -> !Samp.session().riding(), 100);
		context.waitTicks(4);
		if (!heard().isEmpty()) {
			wrong.append(what).append(" is gone and sounds: ").append(heard()).append('\n');
		}
	}

	private static int horn(int model) {
		try {
			return run.samp.gta.audio.VehicleAudio.read().get(model).horn();
		} catch (IOException error) {
			throw new IllegalStateException(error);
		}
	}

	private void expect(String what, Set<String> samples, boolean heard) {
		Map<String, Float> now = heard();
		Set<String> found = new HashSet<>(samples);
		found.retainAll(now.keySet());
		if (heard ? found.size() != samples.size() : !found.isEmpty()) {
			wrong.append(what).append(heard ? " lacks " : " has some of ").append(samples).append(": ").append(now).append('\n');
		}
	}

	/** Packets of a driver who stands and holds these keys. */
	private void stand(int keys, boolean siren) {
		for (int i = 0; i < 10; i += 2) {
			Bits out = new Bits().u8(200).u16(DRIVER).u16(ID).u16(0).u16(0).u16(keys);
			out.bit(true).bit(false).bit(false).bit(true).u16(0).u16(0).u16(46340);
			FakeServer.vector(out, 1880, LANE, RUNWAY + 0.72f).f32(0);
			server.packet(out.u16(1000).u8(0xF0).u8(0).bit(siren).bit(false).bit(false).bit(false));
			context.waitTicks(2);
		}
	}

	private Map<String, Float> heard() {
		return context.computeOnClient(client -> Samp.session().engines().heard(ID));
	}

	private static Bits vehicle(int model) {
		return FakeServer.vector(new Bits().u16(ID).u32(model), 1880, LANE, RUNWAY + 0.7f).f32(270).u8(1).u8(1).f32(1000).u8(0).u32(0).u32(0).u8(0)
				.u8(0).u8(model == POLICE ? 1 : 0).raw(new byte[14]).u8(0).u32(-1).u32(-1);
	}
}
