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
public final class SlidersTest implements FabricClientGameTest {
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
			java.util.Set<net.minecraft.sounds.SoundSource> cars = java.util.concurrent.ConcurrentHashMap.newKeySet();
			java.util.Set<net.minecraft.sounds.SoundSource> steps = java.util.concurrent.ConcurrentHashMap.newKeySet();
			context.runOnClient(client -> client.getSoundManager().addListener((sound, events, range, loaded) ->
					(sound instanceof Voice ? cars : steps).add(sound.getSource())));
			context.getInput().holdKeyFor(options -> options.keyUp, 30);
			server.push(164, vehicle(ID, 411, 1880));
			context.waitTicks(10);
			server.push(70, new Bits().u16(ID).u8(0));
			context.waitFor(client -> Samp.session().riding(), 100);
			context.waitTicks(20);
			// The slider rules a running engine at once, and the engine is still there when it goes up again.
			for (double volume : new double[] {0, 1}) {
				context.runOnClient(client -> client.options.getSoundSourceOptionInstance(Sliders.VEHICLES).set((Double) volume));
				context.waitTicks(10);
				check(!heard().isEmpty(), "the engine is lost with the slider at " + volume);
			}
			Samp.LOG.info("vehicles use {}, the rest {}", cars, steps);
			check(cars.equals(java.util.Set.of(Sliders.VEHICLES)), "vehicles use " + cars);
			check(steps.contains(Sliders.PEOPLE), "steps use " + steps);
			context.setScreen(() -> new net.minecraft.client.gui.screens.options.SoundOptionsScreen(null, net.minecraft.client.Minecraft.getInstance().options));
			context.waitTicks(5);
			context.takeScreenshot("sliders");
			context.runOnClient(client -> client.gui.setScreen(null));
		} catch (IOException error) {
			throw new IllegalStateException(error);
		}
		context.runOnClient(client -> client.disconnectFromWorld(Component.literal("done")));
		context.waitFor(client -> client.level == null && client.getSingleplayerServer() == null && Samp.session() == null, 400);
		context.setScreen(TitleScreen::new);
	}




	/** Without the starter, which goes on for a second. */
	private Map<String, Float> heard() {
		Map<String, Float> all = context.computeOnClient(client -> Samp.session().engines().heard(ID));
		all.remove(Motor.START_BANK + "/" + Motor.START);
		return all;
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
