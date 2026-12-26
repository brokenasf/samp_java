package run.samp.client;

import java.io.IOException;
import java.util.Collections;
import java.util.List;
import java.util.ArrayList;

import com.mojang.blaze3d.platform.InputConstants;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.client.CameraType;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.sounds.SoundEventListener;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;

import org.joml.Vector3f;

import run.samp.client.ui.ClassScreen;
import run.samp.net.FakeServer;
import run.samp.net.raknet.Bits;

/** What Minecraft adds to the feeling of the game: hands, things to pick up, wounds and death. */
public final class FeelTest implements FabricClientGameTest {
	private static final int OTHER = 5;
	private static final int DEAGLE = 24;
	private static final int M4 = 31;
	private static final int THING = 60;
	private static final float X = 2495.3f;
	private static final float Y = -1687.2f;
	private static final float Z = 13.4f;

	private final List<String> heard = Collections.synchronizedList(new ArrayList<>());
	private ClientGameTestContext context;
	private FakeServer server;

	@Override
	public void runTest(ClientGameTestContext context) {
		if (System.getenv("SAMP_QUICK") != null || System.getenv("SAMP_LIVE") != null) {
			return;
		}
		this.context = context;
		SoundEventListener listener = (sound, event, range, loaded) -> heard.add(sound.getIdentifier().getPath());
		context.runOnClient(client -> client.getSoundManager().addListener(listener));
		try (FakeServer server = new FakeServer()) {
			this.server = server;
			server.still = true;
			context.runOnClient(client -> Samp.connect(new TitleScreen(), "samp://127.0.0.1:" + server.port(), "Feel_Tester"));
			context.waitFor(client -> client.gui.screen() instanceof ClassScreen, 1200);
			context.runOnClient(client -> Samp.session().requestSpawn());
			context.waitFor(client -> server.log.contains("spawned"), 200);
			context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
			context.waitTicks(20);
			context.waitFor(client -> Samp.session().settled(), 1200);
			hands();
			pickup();
			wound();
			death();
		} catch (IOException error) {
			throw new IllegalStateException(error);
		}
		context.runOnClient(client -> client.getSoundManager().removeListener(listener));
		context.runOnClient(client -> client.disconnectFromWorld(Component.literal("done")));
		context.waitFor(client -> client.level == null && client.getSingleplayerServer() == null && Samp.session() == null, 400);
		context.setScreen(TitleScreen::new);
	}

	private static void check(boolean condition, String what) {
		if (!condition) {
			throw new AssertionError(what);
		}
	}

	private void place(float x, float y, float yaw) {
		context.runOnClient(client -> {
			client.player.setPos(x, Z - 1, -y);
			client.player.setYRot(yaw);
			client.player.setXRot(0);
		});
	}

	private boolean ready() {
		return context.computeOnClient(client -> Samp.session().combat().handsReady());
	}

	private void hands() {
		server.push(21, new Bits());
		server.push(22, new Bits().u32(DEAGLE).u32(50));
		server.push(22, new Bits().u32(M4).u32(200));
		place(X, Y, 180);
		context.waitFor(client -> Samp.session().settled() && Samp.session().combat().handsReady(), 400);
		context.waitTicks(12);
		context.takeScreenshot("feel-hand");
		context.getInput().pressKey(options -> options.keyHotbarSlots[1]);
		check(!ready(), "the weapon changes at once");
		context.takeScreenshot("feel-switch-1");
		context.waitTicks(1);
		context.takeScreenshot("feel-switch-2");
		context.waitTicks(2);
		context.takeScreenshot("feel-switch-3");
		context.waitTicks(4);
		check(ready(), "the new weapon has not come up");
		server.push(67, new Bits().u32(M4));
		context.waitTicks(10);
		context.getInput().holdKey(options -> options.keyUp);
		for (int i = 0; i < 16; i++) {
			context.waitTick();
			Vector3f gap = context.computeOnClient(client -> Samp.session().combat().gap());
			check(gap != null && gap.length() < 0.001f, "the weapon leaves the hand by " + gap);
			if (i == 11 || i == 15) {
				context.takeScreenshot("feel-walk-" + i);
			}
		}
		context.getInput().releaseKey(options -> options.keyUp);
		// A bottle in the hand.
		server.push(67, new Bits().u32(0));
		server.push(88, new Bits().u8(20));
		context.waitTicks(20);
		context.waitFor(client -> Samp.session().settled(), 400);
		context.takeScreenshot("feel-bottle");
		server.push(88, new Bits().u8(0));
		context.waitTicks(4);
	}

	private void pickup() {
		place(X, Y, 180);
		for (int kind : new int[] {3, 1}) {
			int id = THING + kind;
			server.push(95, FakeServer.vector(new Bits().u32(id).u32(1240).u32(kind), X - 1, Y + 3, Z));
			context.waitTicks(4);
			context.waitFor(client -> Samp.session().settled(), 400);
			context.waitTicks(2);
			context.takeScreenshot("feel-pickup-" + kind);
			heard.clear();
			place(X - 1, Y + 1.8f, 180);
			if (kind == 1) {
				context.waitTicks(4);
				check(context.computeOnClient(client -> Samp.session().pickups().flying()) == 0, "a lasting pickup flies away");
				server.push(63, new Bits().u32(id));
			}
			context.waitFor(client -> Samp.session().pickups().flying() == 1, 10);
			context.takeScreenshot("feel-pickup-flies-" + kind);
			context.waitTicks(6);
			check(context.computeOnClient(client -> Samp.session().pickups().flying()) == 0, "the thing has not arrived");
			check(heard.contains("entity.item.pickup"), "no sound of the pickup: " + heard);
			check(server.log.contains("pickup " + id), "the server was not told: " + server.log);
			place(X, Y, 180);
			context.waitTicks(3);
		}
	}

	private void other() {
		for (int i = 0; i < 4; i++) {
			server.foot(OTHER, X, Y + 4, Z, 180, 0, M4);
			context.waitTicks(3);
		}
	}

	private void wound() {
		server.push(67, new Bits().u32(M4));
		place(X, Y, 180);
		other();
		context.waitTicks(10);
		heard.clear();
		context.getInput().holdKey(options -> options.keyAttack);
		context.waitFor(client -> Samp.session().people().byId().get(OTHER).body.hurtTime > 0, 40);
		context.getInput().releaseKey(options -> options.keyAttack);
		context.takeScreenshot("feel-hit");
		check(heard.contains("entity.player.hurt"), "no cry: " + heard);
		context.waitTicks(20);

		server.push(14, new Bits().f32(45));
		context.waitTicks(30);
		shoot();
		context.waitFor(client -> client.player.hurtTime > 0, 20);
		context.waitTicks(3);
		context.takeScreenshot("feel-tilt");
		context.waitTicks(25);
		server.push(14, new Bits().f32(15));
		context.waitTicks(2);
		context.takeScreenshot("feel-low-flash");
		context.waitTicks(30);
		context.takeScreenshot("feel-low");
	}

	private void shoot() {
		server.shoot(OTHER, 1, 0, new float[] {X, Y + 3.5f, Z + 0.3f}, new float[] {X, Y, Z + 0.2f}, new float[] {0, 0, 0.2f}, M4);
	}

	private void death() {
		server.push(14, new Bits().f32(5));
		context.waitTicks(3);
		long spawns = server.log.stream().filter("spawned"::equals).count();
		int before = server.log.size();
		shoot();
		context.waitFor(client -> Samp.session().mourning(), 40);
		context.waitTicks(12);
		context.takeScreenshot("feel-death");
		context.getInput().pressKey(InputConstants.KEY_T);
		context.waitTicks(3);
		check(context.computeOnClient(client -> client.gui.screen() instanceof ChatScreen), "no chat for the dead");
		context.takeScreenshot("feel-death-chat");
		context.runOnClient(client -> client.gui.setScreen(null));
		context.waitFor(client -> server.log.stream().filter("spawned"::equals).count() == spawns + 1, 100);
		context.waitTicks(2);
		check(!context.computeOnClient(client -> Samp.session().mourning()) && context.computeOnClient(client -> client.player.deathTime) == 0,
				"the death goes on after the spawn");
		List<String> sent = server.log.subList(before, server.log.size());
		check(sent.stream().filter(line -> line.startsWith("death")).toList().equals(List.of("death 31 5")), "sent " + sent);
		context.takeScreenshot("feel-respawn");

		server.push(21, new Bits());
		place(X, Y, 180);
		context.runOnClient(client -> client.player.setXRot(25));
		other();
		server.push(166, new Bits().u16(OTHER));
		context.waitTicks(4);
		context.takeScreenshot("feel-other-falls");
		context.waitTicks(16);
		context.takeScreenshot("feel-other-dead");
		server.push(163, new Bits().u16(OTHER));
		context.waitTicks(3);
		check(context.computeOnClient(client -> Samp.session().people().byId().get(OTHER).body == null), "the dead body stays");
		context.takeScreenshot("feel-poof");
	}
}
