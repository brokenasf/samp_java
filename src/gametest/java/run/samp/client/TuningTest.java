package run.samp.client;

import java.io.IOException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;

import run.samp.client.ui.ClassScreen;
import run.samp.client.world.tuning.Tuning;
import run.samp.net.FakeServer;
import run.samp.net.raknet.Bits;

/** A visit to Wheel Arch Angels: every message the server gets about it, in order, and the money. */
public final class TuningTest implements FabricClientGameTest {
	private static final int CAR = 40;
	private static final int ELEGY = 562;
	private static final int FIRST = 6;
	private static final int SECOND = 1;
	private static final int SPOILER = 1147;
	private static final int MONEY = 6500;
	/** Places in the menu of sections for this car. */
	private static final int PAINTJOBS = 0;
	private static final int COLOURS = 1;
	private static final int SPOILERS = 2;
	/** RPCs are kept under their numbers from here on. */
	private static final int RPC = 1000;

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
			context.runOnClient(client -> client.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON));
			context.waitTicks(40);
			visit();
		} catch (IOException error) {
			throw new IllegalStateException(error);
		}
		context.runOnClient(client -> client.disconnectFromWorld(Component.literal("done")));
		context.waitFor(client -> client.level == null && client.getSingleplayerServer() == null && Samp.session() == null, 400);
		context.setScreen(TitleScreen::new);
	}

	private void visit() {
		server.push(20, new Bits());
		server.push(18, new Bits().u32(MONEY));
		server.push(164, FakeServer.vector(new Bits().u16(CAR).u32(ELEGY), -2705, 217.6f, 4.2f).f32(90).u8(FIRST).u8(SECOND).f32(1000).raw(new byte[27])
				.u32(-1).u32(-1));
		server.push(70, new Bits().u16(CAR).u8(0));
		context.waitFor(client -> Samp.session().riding(), 200);
		context.waitTicks(20);
		context.waitFor(client -> Samp.session().settled(), 1200);
		context.takeScreenshot("tuning-door");
		// Slowly in, as a player would, and a full stop on the place of the shop.
		boolean pressed = false;
		for (int i = 0; i < 300 && !context.computeOnClient(client -> tuning().busy()); i++) {
			boolean push = context.computeOnClient(client -> {
				var car = Samp.session().traffic().ridden();
				return car.position()[0] > -2721 && car.speed() < 12;
			});
			if (push != pressed) {
				pressed = push;
				if (push) {
					context.getInput().releaseKey(options -> options.keyJump);
					context.getInput().holdKey(options -> options.keyUp);
				} else {
					context.getInput().releaseKey(options -> options.keyUp);
					context.getInput().holdKey(options -> options.keyJump);
				}
			}
			context.waitTick();
		}
		context.getInput().releaseKey(options -> options.keyUp);
		check(context.computeOnClient(client -> tuning().busy()), "the shop did not take the car at " + context.computeOnClient(
				client -> Arrays.toString(Samp.session().traffic().ridden().position()) + ", speed " + Samp.session().traffic().ridden().speed()));
		context.getInput().releaseKey(options -> options.keyJump);
		context.waitFor(client -> tuning().page() != null, 200);
		shot("tuning-menu");

		choose(SPOILERS);
		choose(0);
		shot("tuning-part");
		back();
		choose(0);
		choose(0);
		choose(PAINTJOBS);
		choose(0);
		back();
		choose(1);
		shot("tuning-paintjob");
		choose(0);
		choose(COLOURS);
		choose(0);
		int colour = context.computeOnClient(client -> tuning().page().palette()[3]);
		context.runOnClient(client -> tuning().hover(3));
		shot("tuning-colours");
		choose(3);
		shot("tuning-done");
		back();
		context.waitFor(client -> !tuning().busy(), 200);
		context.waitTicks(25);
		Bits report = new Bits(server.received.get(205).getLast());
		report.u8();
		int money = report.u32();
		check(money == MONEY - 600 - 500 - 150, "money " + money);
		context.getInput().holdKey(options -> options.keyDown);
		context.waitFor(client -> Samp.session().traffic().ridden().position()[0] > -2718, 300);
		context.waitTicks(20);
		context.getInput().releaseKey(options -> options.keyDown);
		context.waitTicks(10);
		context.takeScreenshot("tuning-out");

		int[][] expected = {{1, 3, 4}, {FIRST, SECOND, 3}, {FIRST, SECOND, 3}, {SPOILER, 0, 2}, {0, 0, 1}, {FIRST, SECOND, 3}, {-1, 0, 1},
				{1, 0, 1}, {FIRST, SECOND, 3}, {0, 0, 4}, {colour, SECOND, 3}};
		List<byte[]> sent = server.received.getOrDefault(RPC + 96, List.of());
		check(sent.size() == expected.length, sent.size() + " messages about tuning instead of " + expected.length);
		for (int i = 0; i < expected.length; i++) {
			byte[] wanted = new Bits().u32(CAR).u32(expected[i][0]).u32(expected[i][1]).u32(expected[i][2]).bytes();
			check(Arrays.equals(sent.get(i), wanted), "message " + i + ": " + HexFormat.of().formatHex(sent.get(i)));
		}
		int inside = server.log.indexOf("interior 3");
		check(inside >= 0 && server.log.lastIndexOf("interior 0") > inside, "interiors: " + server.log);
	}

	private static Tuning tuning() {
		return Samp.session().tuning();
	}

	private void choose(int row) {
		context.runOnClient(client -> tuning().choose(row));
		context.waitTicks(3);
	}

	private void back() {
		context.runOnClient(client -> tuning().back());
		context.waitTicks(3);
	}

	private void shot(String name) {
		context.waitTicks(5);
		context.waitFor(client -> Samp.session().settled(), 1200);
		context.waitTicks(3);
		context.takeScreenshot(name);
	}

	private static void check(boolean condition, String what) {
		if (!condition) {
			throw new AssertionError(what);
		}
	}
}
