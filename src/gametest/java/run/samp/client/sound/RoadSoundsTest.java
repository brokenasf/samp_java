package run.samp.client.sound;

import java.io.IOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;

import run.samp.client.Samp;
import run.samp.client.ui.ClassScreen;
import run.samp.net.FakeServer;
import run.samp.net.raknet.Bits;

/** Tyres, doors, collisions, wind and a damaged engine on the runway: which samples sound and how often, not what they sound like. */
public final class RoadSoundsTest implements FabricClientGameTest {
	private static final float RUNWAY = 13.55f;
	private static final float LANE = -2494;
	private static final float START = 1880;
	private static final int DRIVER = 6;
	private static final int ID = 20;
	private static final int OTHER = 21;
	private static final int PARKED = 30;
	private static final int INFERNUS = 411;
	private static final int CONTAINER = 2934;
	private static final int HANDBRAKE = 128;

	private ClientGameTestContext context;
	private FakeServer server;
	/** Everything that is wrong, told at once. */
	private final StringBuilder wrong = new StringBuilder();
	/** How often each sample has begun since the last look, and what sounded in the last tick. */
	private final Map<String, Integer> begun = new TreeMap<>();
	private Set<String> before = new HashSet<>();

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
			parked();
			own();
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

	private void parked() {
		for (int i = 0; i < 12; i++) {
			server.push(164, vehicle(PARKED + i, INFERNUS, START + 4 * i, LANE - 12));
		}
		context.waitTicks(20);
		for (int i = 0; i < 12; i++) {
			int id = PARKED + i;
			Map<String, Float> now = context.computeOnClient(client -> Samp.session().engines().heard(id));
			expect(now.isEmpty(), "a parked car sounds: " + now);
			server.push(165, new Bits().u16(id));
		}
	}

	private void own() {
		server.push(164, vehicle(ID, INFERNUS, START, LANE));
		context.waitTicks(5);
		watch(ID, 5);
		server.push(24, door(1));
		watch(ID, 15);
		expect(begun.getOrDefault("138/40", 0) == 1 && !begun.containsKey("138/33"), "a door opens with " + begun);
		watch(ID, 1);
		server.push(24, door(0));
		watch(ID, 15);
		expect(begun.getOrDefault("138/33", 0) == 1 && !begun.containsKey("138/40"), "a door shuts with " + begun);

		server.push(70, new Bits().u16(ID).u8(0));
		context.waitFor(client -> Samp.session().riding(), 100);
		watch(ID, 20);
		expect(!before.contains("138/21"), "a standing car is on the road: " + before);
		context.getInput().holdKey(options -> options.keyUp);
		watch(ID, 60);
		float wind = context.computeOnClient(client -> Samp.session().engines().wind());
		Samp.LOG.info("driving {} at {} with the wind {}", heard(ID), speed(), wind);
		expect(before.contains("138/21"), "no road under " + before);
		expect(wind > 0.03f, "no wind: " + wind);
		context.getInput().releaseKey(options -> options.keyUp);
		context.getInput().holdKey(options -> options.keyJump);
		context.getInput().holdKey(options -> options.keyLeft);
		watch(ID, 12);
		Samp.LOG.info("skidding {} at {}", heard(ID), speed());
		expect(before.contains("138/24") && before.contains("138/25"), "no skid: " + before);
		context.getInput().releaseKey(options -> options.keyLeft);
		watch(ID, 60);
		context.getInput().releaseKey(options -> options.keyJump);
		watch(ID, 10);
		Samp.LOG.info("stopped {} at {}", heard(ID), speed());
		expect(!before.contains("138/24") && !before.contains("138/21"), "the stopped car still sounds: " + before);
		context.getInput().holdKey(options -> options.keyDown);
		watch(ID, 30);
		Samp.LOG.info("backwards {} at {}", heard(ID), speed());
		expect(before.contains("138/19"), "no gears of the way back: " + before);
		context.getInput().releaseKey(options -> options.keyDown);

		server.push(106, new Bits().u16(ID).u32(0).u32(0).u8(0).u8(15));
		server.push(147, new Bits().u16(ID).f32(380));
		watch(ID, 10);
		expect(begun.getOrDefault("27/0", 0) == 1, "burst tyres: " + begun);
		expect(before.contains("143/28") && before.contains("138/2"), "a damaged engine: " + before);
		server.push(165, new Bits().u16(ID));
		context.waitFor(client -> !Samp.session().riding(), 100);
		watch(ID, 30);
		expect(before.isEmpty(), "a car that is gone sounds: " + before);
		expect(context.computeOnClient(client -> Samp.session().engines().wind()) == 0, "the wind goes on");

		server.push(44, FakeServer.vector(FakeServer.vector(new Bits().u16(5).u32(CONTAINER), START + 40, LANE, RUNWAY + 1.4f), 0, 0, 0).f32(300).u8(0)
				.u16(0xFFFF).u16(0xFFFF).u8(0));
		server.push(164, vehicle(ID, INFERNUS, START, LANE));
		context.waitTicks(5);
		server.push(70, new Bits().u16(ID).u8(0));
		context.waitFor(client -> Samp.session().riding(), 100);
		watch(ID, 5);
		context.getInput().holdKey(options -> options.keyUp);
		watch(ID, 1);
		int ticks = 0;
		while (ticks++ < 120 && blows() == 0) {
			watch(ID, 1);
		}
		Samp.LOG.info("the container after {} ticks: {} at {}", ticks, begun, speed());
		expect(blows() == 1, "a wall is hit with " + begun);
		watch(ID, 40);
		Samp.LOG.info("pushing against it: {}", begun);
		expect(blows() <= 2, "one wall is hit again and again: " + begun);
		context.getInput().releaseKey(options -> options.keyUp);
		server.push(165, new Bits().u16(ID));
		context.waitFor(client -> !Samp.session().riding(), 100);
		watch(ID, 5);
		expect(before.isEmpty(), "the wrecked car is gone and sounds: " + before);
	}

	private void other() {
		context.runOnClient(client -> client.player.setPos(START + 20, RUNWAY + 0.1, -LANE + 10));
		server.push(137, new Bits().u16(DRIVER).u32(0x00FF00FF).u8(0).string8("Driver"));
		server.push(32, FakeServer.vector(new Bits().u16(DRIVER).u8(255).u32(0), START, LANE, RUNWAY + 1).f32(270).u32(-1).u8(4).raw(new byte[22]));
		server.push(164, vehicle(OTHER, INFERNUS, START, LANE));
		float x = drive(START, 0, 0, 10);
		watch(OTHER, 1);
		x = drive(x, 20, 0, 40);
		Samp.LOG.info("another one drives with {}", heard(OTHER));
		expect(before.contains("138/21") && !before.contains("138/24"), "another one drives with " + before);
		expect(blows() == 0, "another one hits nothing: " + begun);
		x = drive(x, 20, HANDBRAKE, 10);
		expect(before.contains("138/24") && before.contains("138/25"), "another one skids with " + before);
		watch(OTHER, 1);
		drive(x, 1, 0, 6);
		Samp.LOG.info("another one crashes with {}", begun);
		expect(blows() == 1, "another one crashes with " + begun);
		server.push(163, new Bits().u16(DRIVER));
		server.push(138, new Bits().u16(DRIVER).u8(0));
		server.push(165, new Bits().u16(OTHER));
		watch(OTHER, 5);
		expect(before.isEmpty(), "another one is gone and sounds: " + before);
	}

	/** Packets of a driver going along the runway; where they end. */
	private float drive(float from, float speed, int keys, int ticks) {
		begun.clear();
		float x = from;
		for (int i = 0; i < ticks; i += 2) {
			Bits out = new Bits().u8(200).u16(DRIVER).u16(OTHER).u16(0).u16(0).u16(keys == 0 && speed > 1 ? 8 : keys);
			out.bit(true).bit(false).bit(false).bit(true).u16(0).u16(0).u16(46340);
			FakeServer.vector(out, x, LANE, RUNWAY + 0.72f).f32(speed / 50);
			if (speed > 0) {
				out.u16(65535).u16(32767).u16(32767);
			}
			server.packet(out.u16(1000).u8(0xF0).u8(0).bit(false).bit(false).bit(false).bit(false));
			listen(OTHER, 2);
			x += speed / 10;
		}
		return x;
	}

	/** Forgets what has begun and listens for some ticks. */
	private void watch(int id, int ticks) {
		begun.clear();
		listen(id, ticks);
	}

	private void listen(int id, int ticks) {
		for (int i = 0; i < ticks; i++) {
			context.waitTicks(1);
			Set<String> now = heard(id).keySet();
			for (String sample : now) {
				if (!before.contains(sample)) {
					begun.merge(sample, 1, Integer::sum);
				}
			}
			before = new HashSet<>(now);
		}
	}

	/** Blows of a body of a car, samples 20 to 28 of their bank. */
	private int blows() {
		int count = 0;
		for (int i = 20; i <= 28; i++) {
			count += begun.getOrDefault("39/" + i, 0);
		}
		return count;
	}

	private Map<String, Float> heard(int id) {
		return new HashMap<>(context.computeOnClient(client -> Samp.session().engines().heard(id)));
	}

	private int speed() {
		return context.computeOnClient(client -> Math.round(Samp.session().traffic().ridden().motion().forward()));
	}

	private static Bits door(int open) {
		byte[] raw = new byte[16];
		java.util.Arrays.fill(raw, (byte) -1);
		raw[8] = (byte) open;
		return new Bits().u16(ID).raw(raw);
	}

	private static Bits vehicle(int id, int model, float x, float y) {
		return FakeServer.vector(new Bits().u16(id).u32(model), x, y, RUNWAY + 0.7f).f32(270).u8(1).u8(1).f32(1000).u8(0).u32(0).u32(0).u8(0).u8(0)
				.u8(0).raw(new byte[14]).u8(0).u32(-1).u32(-1);
	}

	private void expect(boolean condition, String what) {
		if (!condition) {
			wrong.append(what).append('\n');
		}
	}
}
