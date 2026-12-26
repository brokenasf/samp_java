package run.samp.client;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Predicate;

import com.mojang.blaze3d.platform.InputConstants;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.sounds.SoundEventListener;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

import run.samp.client.session.Session;
import run.samp.client.ui.ClassScreen;
import run.samp.net.FakeServer;
import run.samp.net.raknet.Bits;

/** The sounds of the feet: by the ground of the game, for the own player and for another one, and none on a seat. */
public final class StepsTest implements FabricClientGameTest {
	private static final int OTHER = 1;
	private static final int CAR = 40;
	private static final int LENGTH = 14;
	/** The other one runs beside the own player at this distance. */
	private static final int BESIDE = 3;
	private static final double SPEED = 5;

	/** Sounds of the category of players: name of the sound, and whether it came from the place of the own player. */
	private record Heard(String name, boolean own) {
	}

	private final List<Heard> heard = Collections.synchronizedList(new ArrayList<>());
	private ClientGameTestContext context;
	private FakeServer server;

	@Override
	public void runTest(ClientGameTestContext context) {
		if (System.getenv("SAMP_QUICK") != null || System.getenv("SAMP_LIVE") != null) {
			return;
		}
		this.context = context;
		SoundEventListener listener = (sound, event, range, loaded) -> {
			Session session = Samp.session();
			if (sound.getSource() == SoundSource.PLAYERS && session != null) {
				Vec3 own = Minecraft.getInstance().player.position();
				heard.add(new Heard(sound.getIdentifier().getPath(), own.distanceTo(new Vec3(sound.getX(), sound.getY(), sound.getZ())) < BESIDE / 2.0));
			}
		};
		context.runOnClient(client -> client.getSoundManager().addListener(listener));
		try (FakeServer server = new FakeServer()) {
			this.server = server;
			context.runOnClient(client -> Samp.connect(new TitleScreen(), "samp://127.0.0.1:" + server.port(), "Carl_Tester"));
			context.waitFor(client -> client.gui.screen() instanceof ClassScreen, 1200);
			context.runOnClient(client -> Samp.session().requestSpawn());
			context.waitFor(client -> server.log.contains("spawned"), 200);
			context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
			context.waitTicks(40);
			run("tarmac|pavement", 2500, 1670, "block.stone.step");
			run("grass", 2500, 1670, "block.grass.step");
			Vec3 beach = run("sand", 350, 1850, "block.sand.step");
			crouch(beach);
			jump(beach);
			drive(beach);
		} catch (IOException error) {
			throw new IllegalStateException(error);
		}
		context.runOnClient(client -> client.getSoundManager().removeListener(listener));
		context.runOnClient(client -> client.disconnectFromWorld(Component.literal("done")));
		context.waitFor(client -> client.level == null && client.getSingleplayerServer() == null && Samp.session() == null, 400);
		context.setScreen(TitleScreen::new);
	}

	private Vec3 run(String ground, double x, double z, String wanted) {
		Vec3 from = context.computeOnClient(client -> strip(ground, x, z));
		check(from != null, "no even " + ground + " near " + x + " " + z);
		stand(from);
		server.push(137, new Bits().u16(OTHER).u32(0).u8(0).string8("Runner"));
		server.push(32, FakeServer.vector(new Bits().u16(OTHER).u8(255).u32(101), (float) from.x, (float) -from.z - BESIDE, (float) from.y + 1).f32(270)
				.u32(0).u8(4).raw(new byte[22]));
		context.waitTicks(10);
		heard.clear();
		context.getInput().holdKey(options -> options.keyUp);
		for (int tick = 0; tick < 40; tick += 2) {
			foot((float) (from.x + SPEED * tick / 20), (float) -from.z - BESIDE, (float) from.y + 1, (float) SPEED);
			context.waitTicks(2);
		}
		context.getInput().releaseKey(options -> options.keyUp);
		Samp.LOG.info("steps on {} at {}: {}", ground, from, count(any -> true));
		for (boolean own : new boolean[] {true, false}) {
			Map<String, Integer> steps = count(sound -> sound.own == own);
			int number = steps.getOrDefault(wanted, 0);
			check(number >= 4 && number <= 12, (own ? "the own player" : "the other one") + " on " + ground + " sounds like " + steps);
			check(steps.size() == 1, "more than steps on " + ground + ": " + steps);
		}
		server.push(163, new Bits().u16(OTHER));
		server.push(138, new Bits().u16(OTHER).u8(0));
		context.waitTicks(3);
		return from;
	}

	private void crouch(Vec3 from) {
		stand(from);
		context.getInput().holdKey(InputConstants.KEY_C);
		context.waitTicks(10);
		heard.clear();
		context.getInput().holdKeyFor(options -> options.keyUp, 30);
		context.getInput().releaseKey(InputConstants.KEY_C);
		check(heard.isEmpty(), "a crouching player is heard: " + heard);
	}

	private void jump(Vec3 from) {
		stand(from);
		context.waitTicks(10);
		heard.clear();
		context.getInput().holdKeyFor(options -> options.keyJump, 3);
		context.waitTicks(25);
		check(heard.equals(List.of(new Heard("block.sand.step", true))), "a jump sounds like " + heard);
		heard.clear();
		context.runOnClient(client -> client.player.setPos(client.player.position().add(0, 7, 0)));
		context.waitTicks(50);
		Map<String, Integer> fall = count(any -> true);
		Samp.LOG.info("a fall sounds like {}", fall);
		check(fall.equals(Map.of("block.sand.fall", 1, "entity.player.small_fall", 1)), "a fall sounds like " + fall);
	}

	private void drive(Vec3 from) {
		Bits car = FakeServer.vector(new Bits().u16(CAR).u32(411), (float) from.x + 2, (float) -from.z, (float) from.y + 1).f32(270).u8(1).u8(1).f32(1000)
				.u8(0).u32(0).u32(0).u8(0).u8(0).u8(0).raw(new byte[14]);
		server.push(164, car.u8(0).u32(-1).u32(-1));
		context.waitTicks(10);
		server.push(70, new Bits().u16(CAR).u8(0));
		context.waitFor(client -> Samp.session().riding(), 100);
		context.waitTicks(5);
		heard.clear();
		context.getInput().holdKeyFor(options -> options.keyUp, 40);
		check(count(sound -> sound.name.contains("step")).isEmpty(), "steps in a car: " + heard);
	}

	/** Two rows of even ground of one kind, going east. */
	private static Vec3 strip(String ground, double x, double z) {
		Session session = Samp.session();
		for (int ring = 0; ring < 80; ring++) {
			for (int dx = -ring; dx <= ring; dx++) {
				for (int dz = -ring; dz <= ring; dz += Math.abs(dx) == ring ? 1 : Math.max(1, 2 * ring)) {
					Vec3 from = new Vec3(x + dx * 2, session.floor(x + dx * 2, z + dz * 2, 40), z + dz * 2);
					if (even(session, ground, from) && even(session, ground, from.add(0, 0, BESIDE))) {
						return from;
					}
				}
			}
		}
		return null;
	}

	private static boolean even(Session session, String ground, Vec3 from) {
		double before = from.y;
		for (double way = -1; way <= LENGTH; way += 0.5) {
			double floor = session.floor(from.x + way, from.z, 40);
			if (!(Math.abs(floor - before) < 0.25) || !session.ground(from.x + way, from.z, floor).matches(".*(" + ground + ").*")) {
				return false;
			}
			before = floor;
		}
		return true;
	}

	private Map<String, Integer> count(Predicate<Heard> which) {
		Map<String, Integer> result = new TreeMap<>();
		synchronized (heard) {
			heard.stream().filter(which).forEach(sound -> result.merge(sound.name, 1, Integer::sum));
		}
		return result;
	}

	private void stand(Vec3 at) {
		context.runOnClient(client -> {
			client.player.setPos(at.add(0, 0.05, 0));
			client.player.setDeltaMovement(Vec3.ZERO);
			client.player.setYRot(-90);
			client.player.setXRot(0);
		});
		context.waitTicks(5);
	}

	/** Runs to the east. */
	private void foot(float x, float y, float z, float speed) {
		Bits out = FakeServer.vector(new Bits().u8(207).u16(OTHER).bit(false).bit(true).u16(0xFF80).u16(0), x, y, z);
		double half = Math.toRadians(270) / 2;
		out.bit(Math.cos(half) < 0).bit(false).bit(false).bit(-Math.sin(half) < 0).u16(0).u16(0).u16((int) (Math.sin(half) * 65535));
		out.u8(0xF7).u8(0).u8(0).f32(speed / 50).u16(65535).u16(32767).u16(32767).bit(false).bit(false);
		server.packet(out);
	}

	private static void check(boolean condition, String what) {
		if (!condition) {
			throw new AssertionError(what);
		}
	}
}
