package run.samp.client;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Locale;

import com.mojang.blaze3d.platform.InputConstants;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.util.Mth;
import net.minecraft.client.CameraType;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;

import run.samp.client.world.SampPlayer;
import run.samp.client.ui.ClassScreen;
import run.samp.client.world.People;
import run.samp.client.world.people.Gait;
import run.samp.net.FakeServer;
import run.samp.net.raknet.Bits;

/** Other players in all kinds of movement, the body of the own one, objects of the server and the list of players. */
public final class PeopleTest implements FabricClientGameTest {
	private static final float STREET = 13.35f;
	private static final int RUNNER = 10;
	private static final int JUMPER = 11;
	private static final int CROUCHER = 12;
	private static final int SWIMMER = 13;
	private static final int SURFER = 14;
	private static final int DRINKER = 15;
	private static final int FALLER = 16;
	private static final int CARRIER = 17;
	private static final int FAR = 30;
	private static final int SPRINT = 8;
	private static final int JUMP = 32;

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
			walks();
			clips();
			names();
			objects();
			others();
			own();
			list();
		} catch (IOException error) {
			throw new IllegalStateException(error);
		}
		context.runOnClient(client -> client.disconnectFromWorld(Component.literal("done")));
		context.waitFor(client -> client.level == null && client.getSingleplayerServer() == null && Samp.session() == null, 400);
		context.setScreen(TitleScreen::new);
	}

	// ---------- clips of different bodies ----------

	private static final String HINT = "~r~~k~~PED_SPRINT~ ~w~to stop the animation";

	private static Bits clip(int id, String library, String name) {
		return new Bits().u16(id).string8(library).string8(name).f32(4.1f).bit(true).bit(false).bit(false).bit(false).u32(0);
	}

	private static int packed(People.Person person) {
		return person.acting.packed() & 0xFFFF;
	}

	/** Two players, an actor and the own player each do a thing of their own, and nothing passes to the others. */
	private void clips() {
		stand(2496, 15, 1677, 0, 5);
		join(1, "Waver", 101, 2494, -1684, STREET);
		join(2, "Dancer", 102, 2496, -1684, STREET);
		join(3, "Idle", 103, 2498, -1684, STREET);
		server.push(171, FakeServer.vector(new Bits().u16(1).u32(104), 2500, -1684, STREET).f32(0).f32(100).u8(1));
		context.waitTicks(10);
		server.push(86, clip(1, "ped", "handsup"));
		server.push(86, clip(2, "dancing", "dance_loop"));
		server.push(173, clip(1, "ped", "phone_talk"));
		context.getInput().holdKey(InputConstants.KEY_C);
		context.waitTicks(20);
		int[] seen = context.computeOnClient(client -> {
			People people = Samp.session().people();
			return new int[] {packed(people.player(1)), packed(people.player(2)), packed(people.actorsById().get(1)), packed(people.player(3)), packed(people.own)};
		});
		int[] wanted = {number("ped", "handsup"), number("dancing", "dance_loop"), number("ped", "phone_talk"), number("ped", "idle_gang1"),
				number(Gait.CROUCH.library, Gait.CROUCH.clip)};
		check(Arrays.equals(seen, wanted), "clips " + Arrays.toString(seen) + " instead of " + Arrays.toString(wanted));
		check(context.computeOnClient(client -> Samp.session().people().player(3).acting.quiet()), "the idle player is posed by a clip");
		shot("people-clips", 1);
		context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_BACK));
		shot("people-own-crouch", 5);
		context.getInput().releaseKey(InputConstants.KEY_C);
		// A clip for the own player stays with them.
		int own = context.computeOnClient(client -> Samp.session().people().own.id);
		server.push(86, clip(own, "ped", "handsup"));
		shot("people-own-clip", 15);
		check(context.computeOnClient(client -> packed(Samp.session().people().own)) == wanted[0], "the own player ignores a clip");
		check(context.computeOnClient(client -> Samp.session().people().player(3).acting.quiet()), "the clip of the own player went to another");
		// Servers wait for the key of the sprint to end a clip, and tell so with a textdraw.
		server.push(134, new Bits().u16(7).u8(20).f32(0.3f).f32(1.2f).u32(-1).f32(1280).f32(1280).u32(0).u8(0).u8(1).u32(0xFF000000).u8(2).u8(0)
				.f32(610).f32(400).u16(0).f32(0).f32(0).f32(0).f32(1).u16(-1).u16(-1).u16(HINT.length()).raw(HINT.getBytes(Bits.TEXT)));
		for (int key : new int[] {InputConstants.KEY_LSHIFT, InputConstants.KEY_SPACE}) {
			check((server.keys & 8) == 0, "the sprint is held");
			context.getInput().holdKey(key);
			context.waitTicks(5);
			check((server.keys & 8) != 0, "the server does not hear key " + key + " during a clip");
			context.getInput().releaseKey(key);
			context.waitTicks(5);
		}
		shot("people-hint", 5);
		server.push(135, new Bits().u16(7));
		server.push(87, new Bits().u16(own));
		// The next owner of a number and the next body of a player begin clean.
		foot(2, 0, 2, 2496, -1684, STREET, 180, 24, 0, 0, 0, 0, 0);
		context.waitTicks(3);
		server.push(163, new Bits().u16(2));
		server.push(138, new Bits().u16(1).u8(0));
		context.waitTicks(3);
		join(1, "Newcomer", 105, 2494, -1684, STREET);
		server.push(32, FakeServer.vector(new Bits().u16(2).u8(255).u32(102), 2496, -1684, STREET).f32(90).u32(0).u8(4).raw(new byte[22]));
		context.waitTicks(5);
		check(context.computeOnClient(client -> Samp.session().people().player(1).acting.quiet()
				&& Samp.session().people().player(2).acting.quiet()), "an old clip is left on a new body");

		// Sitting: the own player at the wheel with another one beside, and a third in the next car.
		for (int id = 1; id <= 2; id++) {
			server.push(164, FakeServer.vector(new Bits().u16(id).u32(439), 2490 + id * 5, -1668, STREET).f32(0).u8(1).u8(3).f32(1000).raw(new byte[27])
					.u32(-1).u32(-1));
		}
		context.waitTicks(5);
		server.push(70, new Bits().u16(1).u8(0));
		context.waitTicks(20);
		server.packet(new Bits().u8(211).u16(1).u16(1).u8(1).raw(new byte[20]));
		server.packet(new Bits().u8(211).u16(2).u16(2).u8(1).raw(new byte[20]));
		context.waitTicks(20);
		check(context.computeOnClient(client -> {
			People people = Samp.session().people();
			return people.player(1).body.sits() && people.player(2).body.sits() && !people.player(3).body.sits();
		}), "the wrong player sits");
		// The head of a passenger follows their camera, but not farther than a neck turns; with the camera behind it looks ahead.
		for (int[] turn : new int[][] {{0, 0}, {45, 45}, {100, 70}, {180, 0}, {-45, -45}}) {
			double yaw = Math.toRadians(context.computeOnClient(client -> Samp.session().people().player(1).body.yBodyRot) + turn[0]);
			server.packet(new Bits().u8(203).u16(1).u8(18).f32((float) -Math.sin(yaw)).f32((float) -Math.cos(yaw)).f32(0).f32(0).f32(0).f32(0).f32(0)
					.u8(0).u8(0));
			context.waitTicks(20);
			float head = context.computeOnClient(client -> {
				SampPlayer body = Samp.session().people().player(1).body;
				return Mth.wrapDegrees(body.yHeadRot - body.yBodyRot);
			});
			check(Math.abs(head - turn[1]) < 2, "the head of a passenger is turned by " + head + " with the camera at " + turn[0]);
		}
		context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_FRONT));
		shot("people-seats", 20);
		context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
		// The area of the server ends beside the car, which is thrown back while it moves.
		server.push(17, new Bits().f32(20000).f32(-20000).f32(-1670).f32(-1800));
		context.getInput().holdKeyFor(options -> options.keyUp, 20);
		double wall = context.computeOnClient(client -> -client.player.getZ());
		check(wall < -1667, "the car stays outside of the bounds at " + wall);
		server.push(17, new Bits().f32(20000).f32(-20000).f32(20000).f32(-20000));
		server.push(71, new Bits());
		context.waitTicks(40);
		server.push(165, new Bits().u16(1));
		server.push(165, new Bits().u16(2));
		server.push(172, new Bits().u16(1));
		for (int id = 1; id <= 3; id++) {
			server.push(138, new Bits().u16(id).u8(0));
		}
		context.waitTicks(10);
	}

	private static int number(String library, String name) {
		try (InputStream in = PeopleTest.class.getResourceAsStream("/samp/animations.txt")) {
			return new String(in.readAllBytes(), StandardCharsets.US_ASCII).toLowerCase(Locale.ROOT).lines().toList().indexOf(library + ":" + name) + 1;
		} catch (IOException error) {
			throw new UncheckedIOException(error);
		}
	}

	/** Bubbles and labels over names near and far. */
	private void names() {
		stand(2496, 15, 1677, 0, -5);
		String talk = "Привет, это длинная фраза над головой, которая занимает несколько строк и не должна закрывать ник";
		float[][] places = {{2494.6f, -1680}, {2496, -1681}, {2498, -1684}, {2493, -1690}, {2500, -1697}};
		for (int i = 0; i < places.length; i++) {
			join(61 + i, "Speaker_" + i, 101 + i, places[i][0], places[i][1], STREET);
			foot(61 + i, 0, 0, places[i][0], places[i][1], STREET, 180, 0, 0, 0, 0, 0, 0);
			server.push(59, new Bits().u16(61 + i).u32(0xFFFF00FF).f32(100).u32(60000).string8(i % 2 == 0 ? talk : "Привет!"));
		}
		server.push(36, FakeServer.compressed(FakeServer.vector(new Bits().u16(1).u32(0x00FF00FF), 0, 0, 0.1f).f32(50).u8(0).u16(62).u16(0xFFFF),
				"Метка игрока"));
		shot("people-bubbles", 20);
		server.push(58, new Bits().u16(1));
		for (int i = 0; i < places.length; i++) {
			server.push(138, new Bits().u16(61 + i).u8(0));
		}
		context.waitTicks(5);
	}

	// ---------- objects ----------

	private void objects() {
		stand(2495, 13.2, 1689, 180, 0);
		Bits sign = object(50, 19353, 2495, -1684.5f, 14.5f, 0, 0, 90).u8(0).u16(0xFFFF).u16(0xFFFF).u8(1);
		server.push(44, text(sign, 0, 90, "Arial", 40, 0xFFFFFFFF, 0xFF203060, "Рынок\n{FFFF00}Grove Street"));
		server.push(44, object(51, 19353, 2499, -1684.5f, 14.5f, 0, 0, 90).u8(0).u16(0xFFFF).u16(0xFFFF).u8(1).u8(1).u8(0).u16(0xFFFF)
				.string8("none").string8("none").u32(0xFF0000FF));
		server.push(44, object(52, 19353, 2491, -1684.5f, 14.5f, 0, 0, 90).u8(0).u16(0xFFFF).u16(0xFFFF).u8(0));
		server.push(84, new Bits().u16(52).u8(1).u8(0).u16(0).string8("none").string8("none").u32(0xFF00A000));
		// A box on the side of the first box, which turns.
		server.push(44, object(53, 1225, 2497, -1686, 13, 0, 0, 0).u8(0).u16(0xFFFF).u16(0xFFFF).u8(0));
		server.push(44, FakeServer.vector(FakeServer.vector(object(54, 1225, 2497, -1686, 13, 0, 0, 0).u8(0).u16(0xFFFF).u16(53), 1, 0, 0), 0, 90, 0)
				.u8(1).u8(0));
		server.push(99, FakeServer.vector(FakeServer.vector(FakeServer.vector(new Bits().u16(53), 2497, -1686, 13), 2497, -1686, 14).f32(1), 0, 0, 90));
		shot("people-objects", 40);
		float[] hung = context.computeOnClient(client -> {
			byte[] state = Samp.session().placement(54);
			Bits in = new Bits(state);
			return in.vector();
		});
		check(Math.abs(hung[0] - 2497) < 0.05 && Math.abs(hung[1] + 1685) < 0.05 && Math.abs(hung[2] - 14) < 0.05,
				"the attached object is at " + hung[0] + " " + hung[1] + " " + hung[2]);
		for (int id = 50; id <= 54; id++) {
			server.push(47, new Bits().u16(id));
		}
	}

	private static Bits object(int id, int model, float x, float y, float z, float rx, float ry, float rz) {
		return FakeServer.vector(FakeServer.vector(new Bits().u16(id).u32(model), x, y, z), rx, ry, rz).f32(300);
	}

	private static Bits text(Bits out, int slot, int size, String font, int height, int colour, int back, String text) {
		return FakeServer.compressed(out.u8(2).u8(slot).u8(size).string8(font).u8(height).u8(1).u32(colour).u32(back).u8(1), text);
	}

	// ---------- other players ----------

	private void join(int id, String name, int skin, float x, float y, float z) {
		server.push(137, new Bits().u16(id).u32(0).u8(0).string8(name));
		server.push(32, FakeServer.vector(new Bits().u16(id).u8(255).u32(skin), x, y, z).f32(90).u32(0).u8(4).raw(new byte[22]));
	}

	/** Server form of the movement packet; speeds in metres per second. */
	private void foot(int id, int stick, int keys, float x, float y, float z, float heading, int action, float vx, float vy, float vz, int surface,
			int animation) {
		Bits out = new Bits().u8(207).u16(id).bit(false).bit(stick != 0);
		if (stick != 0) {
			out.u16(stick);
		}
		FakeServer.vector(out.u16(keys), x, y, z);
		double half = Math.toRadians(heading) / 2;
		float turn = (float) -Math.sin(half);
		out.bit(Math.cos(half) < 0).bit(false).bit(false).bit(turn < 0).u16(0).u16(0).u16((int) (Math.abs(turn) * 65535));
		out.u8(0xF7).u8(0).u8(action);
		float size = (float) Math.sqrt(vx * vx + vy * vy + vz * vz) / 50;
		out.f32(size);
		if (size > 0.00001f) {
			for (float v : new float[] {vx, vy, vz}) {
				out.u16((int) ((v / 50 / size + 1) * 32767.5f));
			}
		}
		out.bit(surface != 0);
		if (surface != 0) {
			FakeServer.vector(out.u16(surface), 0, 0, 1.2f);
		}
		out.bit(animation != 0);
		if (animation != 0) {
			out.u32(animation);
		}
		server.packet(out);
	}

	private Vec3 place(int id) {
		return context.computeOnClient(client -> Samp.session().people().player(id).body.position());
	}

	/** Skins of four groups walk, run and stand side by side: CJ, a man, a woman, a gangster and an old woman. */
	private void walks() {
		stand(1850, 13, 2489, 0, 8);
		context.waitTicks(20);
		context.waitFor(client -> Samp.session().settled(), 1200);
		float ground = (float) (double) context.computeOnClient(client -> Samp.session().floor(1850, 2494, 20)) + 1;
		int[] skins = {0, 7, 12, 105, 10};
		for (int i = 0; i < skins.length; i++) {
			join(40 + i, "Walker_" + i, skins[i], 1846, -2494, ground);
			server.push(80, new Bits().u16(40 + i).u8(0));
		}
		for (float speed : new float[] {1.4f, 4.3f}) {
			for (int tick = 0; tick < 50; tick++) {
				float x = 1850 + (tick - 42) / 20f * speed;
				for (int i = 0; i < skins.length; i++) {
					foot(40 + i, -128, 0, x + i * 1.5f - 3, -2494, ground, 270, 0, speed, 0, 0, 0, 0);
				}
				context.waitTick();
				if (tick >= 36 && tick % 4 == 0) {
					context.takeScreenshot("people-walk-" + (int) speed + "-" + (tick - 36) / 4);
				}
			}
		}
		String[] clips = context.computeOnClient(client -> {
			People people = Samp.session().people();
			return new String[] {people.style(people.player(40)).clips()[1], people.style(people.player(41)).clips()[1], people.style(people.player(42)).clips()[0]};
		});
		check(Arrays.equals(clips, new String[] {"run_player", "run_civi", "woman_walksexy"}), "groups " + Arrays.toString(clips));
		for (int i = 0; i < skins.length; i++) {
			server.push(138, new Bits().u16(40 + i).u8(0));
		}
		stand(2496, 15, 1677, 0, 5);
		context.waitTicks(20);
		context.waitFor(client -> Samp.session().settled(), 1200);
	}

	private void others() {
		stand(2496, 15, 1677, 0, 5);
		join(RUNNER, "Runner", 102, 2488, -1684, STREET);
		join(JUMPER, "Jumper", 103, 2492, -1684, STREET);
		join(CROUCHER, "Croucher", 104, 2494, -1685, STREET);
		join(DRINKER, "Cuffed", 105, 2496, -1685, STREET);
		join(CARRIER, "Carrier", 106, 2498, -1685, STREET);
		join(FALLER, "Faller", 107, 2500, -1684, STREET + 6);
		server.push(44, object(60, 1225, 2502, -1685, 12.8f, 0, 0, 0).u8(0).u16(0xFFFF).u16(0xFFFF).u8(0));
		join(SURFER, "Surfer", 108, 2502, -1685, 14);
		server.push(99, FakeServer.vector(FakeServer.vector(FakeServer.vector(new Bits().u16(60), 2502, -1685, 12.8f), 2502, -1685, 15).f32(1.5f), 0, 0, 180));
		context.waitTicks(20);
		double largest = 0;
		Vec3 before = null;
		// A sprint along the street with a packet every other tick: the body must go evenly.
		for (int tick = 0; tick < 50; tick++) {
			float t = tick / 20f;
			float hop = 6.07f * (t % 0.6f) - 10 * (t % 0.6f) * (t % 0.6f);
			if (tick % 2 == 0) {
				foot(RUNNER, -128, SPRINT, 2482 + 9.5f * t, -1684, STREET, 270, 0, 9.5f, 0, 0, 0, 0);
				foot(JUMPER, 0, JUMP, 2492, -1684, STREET + Math.max(0, hop), 180, 0, 0, 0, hop > 0 ? 6.07f - 20 * (t % 0.6f) : 0, 0, 0);
				foot(CROUCHER, 0, 2, 2494, -1685, STREET, 180, 1, 0, 0, 0, 0, 0);
				foot(DRINKER, 0, 0, 2496, -1685, STREET, 180, 24, 0, 0, 0, 0, 0);
				foot(CARRIER, 0, 0, 2498, -1685, STREET, 180, 25, 0, 0, 0, 0, 0);
				foot(FALLER, 0, 0, 2500, -1684, Math.max(STREET, STREET + 12 - 10 * t * t), 180, 0, 0, 0, t < 1.09f ? -20 * t : 0, 0, 0);
				foot(SURFER, 0, 0, 2502, -1685, 14, 180, 0, 0, 0, 1.5f, 2060, 0);
			}
			context.waitTick();
			Vec3 now = place(RUNNER);
			if (tick > 25) {
				largest = Math.max(largest, Math.abs(now.x - before.x - 9.5 / 20));
			}
			before = now;
			if (tick == 6 || tick == 10 || tick == 15 || tick == 18) {
				context.takeScreenshot("people-moves-" + tick);
			}
		}
		Samp.LOG.info("the sprint went {} unevenly", largest);
		check(largest < 0.2, "the sprint jerks by " + largest);
		Vec3 surfer = place(SURFER);
		check(Math.abs(surfer.y + 1 - 16.2) < 0.3, "the surfer is at " + surfer);
		Vec3 fallen = place(FALLER);
		check(Math.abs(fallen.y + 1 - STREET) < 0.4, "the faller is at " + fallen);
		// Names behind the back of a silent player stay, and the body does not run away.
		context.waitTicks(30);
		Vec3 stopped = place(RUNNER);
		context.waitTicks(10);
		check(stopped.distanceTo(place(RUNNER)) < 0.2, "a silent player runs on");
		actions();
		swimming();
	}

	/** Things that special actions put on the body, seen from the back and from the front. */
	private void actions() {
		int[] codes = {24, 25, 10, 2, 23, 20, 22, 21, 11, 68};
		server.push(47, new Bits().u16(60));
		for (int i = 0; i < codes.length; i++) {
			server.push(163, new Bits().u16(RUNNER + i));
			join(40 + i, "Action" + codes[i], 21 + i, 2491 + i * 1.1f, -1682, STREET);
		}
		stand(2495.8, 15, 1679.3, 0, 18);
		for (int side = 0; side < 2; side++) {
			for (int tick = 0; tick < 20; tick++) {
				for (int i = 0; i < codes.length; i++) {
					foot(40 + i, 0, 0, 2491 + i * 1.1f, -1682, STREET, side * 180, codes[i], 0, 0, 0, 0, 0);
				}
				context.waitTick();
			}
			shot("people-actions-" + side, 1);
		}
		for (int i = 0; i < codes.length; i++) {
			server.push(163, new Bits().u16(40 + i));
		}
	}

	/** The sea by the Santa Maria beach. */
	private void swimming() {
		server.push(12, FakeServer.vector(new Bits(), 330, -1930, 2));
		context.waitTicks(20);
		join(SWIMMER, "Swimmer", 109, 332, -1934, 0);
		join(RUNNER, "Diver", 102, 328, -1934, -0.3f);
		context.waitTicks(10);
		context.runOnClient(client -> {
			client.player.setYRot(0);
			client.player.setXRot(20);
		});
		for (int tick = 0; tick < 30; tick++) {
			foot(SWIMMER, -128, SPRINT, 332 - tick * 0.14f, -1934, -0.3f, 90, 0, -2.8f, 0, 0, 0, 0);
			foot(RUNNER, 0, 0, 328, -1934, -0.35f, 180, 0, 0, 0, 0, 0, 0);
			context.waitTick();
		}
		context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_BACK));
		shot("people-swimming", 5);
		Vec3 own = context.computeOnClient(client -> client.player.position());
		check(own.y > -1.8 && own.y < -1, "the swimmer floats at " + own.y);
		context.getInput().holdKeyFor(options -> options.keyUp, 40);
		check(clip() == 1538, "the clip of swimming is " + clip());
		Samp.LOG.info("swimming at {}", speed());
		check(Math.abs(speed() - 2.3) < 0.3, "swims at " + speed());
		context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
	}

	// ---------- the own player ----------

	private void own() {
		stand(2515, 15, 1668, 90, 0);
		context.waitTicks(15);
		check(clip() == 1189, "the clip of standing is " + clip());
		check(foot().action() == 0, "special action " + foot().action());
		context.getInput().holdKey(options -> options.keyUp);
		context.waitTicks(20);
		Samp.LOG.info("running at {}", speed());
		check(Math.abs(speed() - 5.7) < 0.3, "runs at " + speed());
		check(clip() == 1231, "the clip of running is " + clip());
		context.getInput().holdKey(InputConstants.KEY_LSHIFT);
		context.waitTicks(15);
		Samp.LOG.info("sprinting at {}", speed());
		check(Math.abs(speed() - 9.56) < 0.5, "sprints at " + speed());
		check(clip() == 1246, "the clip of sprinting is " + clip());
		context.getInput().releaseKey(InputConstants.KEY_LSHIFT);
		context.getInput().holdKey(InputConstants.KEY_LALT);
		context.waitTicks(15);
		Samp.LOG.info("walking at {}", speed());
		check(Math.abs(speed() - 1.56) < 0.2, "walks at " + speed());
		context.getInput().releaseKey(InputConstants.KEY_LALT);
		// Another skin has its own walk unless the server wants that of CJ.
		server.push(153, new Bits().u32(0).u32(7));
		context.waitTicks(20);
		Samp.LOG.info("the skin of a man runs at {}", speed());
		check(Math.abs(speed() - 4.3) < 0.2, "a man runs at " + speed());
		context.getInput().holdKey(InputConstants.KEY_LSHIFT);
		context.waitTicks(15);
		check(Math.abs(speed() - 5.9) < 0.3, "a man sprints at " + speed());
		context.getInput().releaseKey(InputConstants.KEY_LSHIFT);
		server.push(153, new Bits().u32(0).u32(0));
		context.getInput().releaseKey(options -> options.keyUp);

		stand(2515, 15, 1668, 90, 0);
		context.waitTicks(10);
		double floor = height();
		double top = floor;
		context.getInput().holdKey(options -> options.keyJump);
		for (int i = 0; i < 20; i++) {
			context.waitTick();
			top = Math.max(top, height());
		}
		context.getInput().releaseKey(options -> options.keyJump);
		Samp.LOG.info("jumped {} high", top - floor);
		check(top - floor > 0.85 && top - floor < 1, "jumps " + (top - floor));
		check(height() - floor < 0.05, "jumps again while the key is held");

		server.push(88, new Bits().u8(6));
		context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_FRONT));
		shot("people-dance", 25);
		Foot dancing = foot();
		check(dancing.action() == 6, "dances with the action " + dancing.action());
		check((dancing.animation() & 0xFF000000) == 0x11000000 && (dancing.animation() >> 16 & 255) == 16, "dance clip " + Integer.toHexString(dancing.animation()));
		Vec3 stage = context.computeOnClient(client -> client.player.position());
		context.getInput().holdKeyFor(options -> options.keyUp, 10);
		check(stage.distanceTo(context.computeOnClient(client -> client.player.position())) < 0.1, "walks while dancing");
		context.getInput().pressKey(options -> options.keySwapOffhand);
		context.waitTicks(15);
		check(foot().action() == 0, "still dances");
		context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));

		server.push(35, new Bits().u32(5000));
		context.waitTicks(30);
		check(server.drunk > 3000 && server.drunk < 5000, "drunk level " + server.drunk);
		server.push(35, new Bits().u32(0));

		server.push(17, new Bits().f32(2497).f32(2400).f32(-1600).f32(-1800));
		stand(2499, 15, 1668, 90, 0);
		shot("people-bounds", 8);
		context.waitTicks(20);
		double x = context.computeOnClient(client -> client.player.getX());
		check(x < 2497.2, "stays outside of the bounds at " + x);
		server.push(17, new Bits().f32(20000).f32(-20000).f32(20000).f32(-20000));

		// Riding on a moving platform.
		stand(2515, 15, 1668, 90, 0);
		server.push(44, object(61, 19353, 2515, -1668, 13.2f, 0, 90, 0).u8(0).u16(0xFFFF).u16(0xFFFF).u8(0));
		context.waitTicks(10);
		stand(2515, 15, 1668, 90, 0);
		context.waitTicks(10);
		Samp.LOG.info("on the box at {}", height());
		server.push(99, FakeServer.vector(FakeServer.vector(FakeServer.vector(new Bits().u16(61), 2515, -1668, 13.2f), 2509, -1668, 13.2f).f32(3), -1000, -1000, -1000));
		context.waitTicks(25);
		Foot riding = foot();
		Samp.LOG.info("riding at {}, box at {}", context.computeOnClient(client -> client.player.position()),
				context.computeOnClient(client -> new Bits(Samp.session().placement(61)).vector()));
		check(riding.surface() == 2061, "the surface is " + riding.surface());
		x = context.computeOnClient(client -> client.player.getX());
		check(x < 2512.5, "the platform left without the player, who is at " + x);
		server.push(47, new Bits().u16(61));

		server.log.clear();
		drop();
		context.waitTicks(40);
		check(server.log.contains("rpc 115"), "no damage of the fall: " + server.log);
		server.log.clear();
		context.runOnClient(client -> client.player.setPos(client.player.position().add(0, 5.5, 0)));
		context.waitTicks(30);
		check(!server.log.contains("rpc 115"), "a low fall hurts");
		context.runOnClient(client -> client.player.setPos(client.player.position().add(0, 300, 0)));
		context.waitTicks(2);
		stand(2515, 15, 1668, 90, 0);
		context.waitTicks(10);
		check(!server.log.contains("rpc 115"), "a change of place counts as a fall");
	}

	// ---------- the list of players ----------

	private void list() {
		server.push(137, new Bits().u16(FAR).u32(0x33AAFFFF).u8(0).string8("Far_Away"));
		server.packet(new Bits().u8(208).u32(1).u16(FAR).bit(true).u16(2560).u16(-1640).u16(13));
		server.push(155, new Bits().u16(0).u32(12).u32(34).u16(FAR).u32(-5).u32(180).u16(5).u32(1000).u32(60));
		shot("people-marker", 10);
		context.getInput().pressKey(options -> options.keyPlayerList);
		shot("people-list", 5);
		check(server.log.contains("rpc 155"), "the scores were not asked for");
		context.getInput().pressKey(options -> options.keyPlayerList);
		context.waitTicks(3);
		check(context.computeOnClient(client -> client.gui.screen()) == null, "the list stayed open");
	}

	// ---------- tools ----------

	/** What the server has received last. */
	private record Foot(float[] speed, int action, int surface, int animation) {
	}

	private Foot foot() {
		Bits in = new Bits(server.foot);
		in.raw(6 + 12 + 16 + 3);
		int action = in.u8();
		float[] speed = in.vector();
		in.raw(12);
		return new Foot(speed, action, in.u16(), in.u32());
	}

	private int clip() {
		int animation = foot().animation();
		check(animation < 0, "a clip of movement without its bit: " + Integer.toHexString(animation));
		return animation & 0xFFFF;
	}

	/** Metres per second. */
	private double speed() {
		float[] v = foot().speed();
		return Math.hypot(v[0], v[1]) * 50;
	}

	private double height() {
		return context.computeOnClient(client -> client.player.getY());
	}

	private void drop() {
		context.runOnClient(client -> client.player.setPos(client.player.position().add(0, 12, 0)));
	}

	/** Puts the player on the floor under the point. */
	private void stand(double x, double y, double z, float yaw, float pitch) {
		context.runOnClient(client -> {
			client.player.setPos(x, Samp.session().floor(x, z, y) + 0.05, z);
			client.player.setDeltaMovement(Vec3.ZERO);
			client.player.setYRot(yaw);
			client.player.setXRot(pitch);
		});
		context.waitTicks(5);
	}

	private void shot(String name, int ticks) {
		context.waitTicks(ticks);
		context.waitFor(client -> Samp.session().settled(), 1200);
		context.takeScreenshot(name);
	}

	private static void check(boolean condition, String what) {
		if (!condition) {
			throw new AssertionError(what);
		}
	}
}
