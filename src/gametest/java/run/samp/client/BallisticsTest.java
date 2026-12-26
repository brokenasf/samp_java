package run.samp.client;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import com.mojang.blaze3d.platform.InputConstants;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.client.CameraType;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.world.phys.Vec3;

import run.samp.client.ui.ClassScreen;
import run.samp.net.FakeServer;
import run.samp.net.raknet.Bits;

/** Compares the spread, the rate, the pellets and the range of shots with the formulas of gta_sa.exe and data/weapon.dat. */
public final class BallisticsTest implements FabricClientGameTest {
	private static final int TARGET = 5;
	private static final int PISTOL = 22;
	private static final int SHOTGUN = 25;
	private static final int M4 = 31;
	private static final int SNIPER = 34;
	private static final float X = 2495.3f;
	private static final float Y = -1687.2f;
	private static final float Z = 13.4f;

	/** A bullet: the tick it came in and how far from the line of sight it went, in radians. */
	private record Shot(int tick, double angle) {
	}

	@Override
	public void runTest(ClientGameTestContext context) {
		if (System.getenv("SAMP_LIVE") != null || System.getenv("SAMP_QUICK") != null) {
			return;
		}
		try (FakeServer server = new FakeServer()) {
			server.compensation = 1;
			server.still = true;
			context.runOnClient(client -> Samp.connect(new TitleScreen(), "samp://127.0.0.1:" + server.port(), "Ballistics_Tester"));
			context.waitFor(client -> client.gui.screen() instanceof ClassScreen, 1200);
			context.runOnClient(client -> Samp.session().requestSpawn());
			context.waitFor(client -> server.log.contains("spawned"), 200);
			context.waitTicks(40);
			context.waitFor(client -> Samp.session().settled(), 1200);
			context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));

			stand(context, server, X + 30, Y, Z);
			// Weapon, crouched, ticks of fire, period, then 5 / accuracy * 15 / range * 0.75 / (3 * range) and damage * 0.04.
			burst(context, server, PISTOL, false, 44, 400, 5 / 1.25 * (15 / 35.0) * 0.75 / 105, 1);
			burst(context, server, M4, false, 40, 400 / 3.0, 5 / 0.8 * (15 / 90.0) * 0.75 / 270, 1.2);
			burst(context, server, M4, true, 30, 400 / 3.0, 5 / 0.8 * (15 / 90.0) * 0.75 / 270 / 2, 1.2);
			// A round in the clip and a second to change it: every third turn of the clip of firing.
			burst(context, server, SNIPER, false, 60, 1100, 0, 0);
			shotgun(context, server);
			range(context, server);

			context.runOnClient(client -> client.disconnectFromWorld(net.minecraft.network.chat.Component.literal("done")));
			context.waitFor(client -> client.level == null && client.getSingleplayerServer() == null && Samp.session() == null, 400);
			context.setScreen(TitleScreen::new);
		} catch (IOException error) {
			throw new IllegalStateException(error);
		}
	}

	private static void check(boolean condition, String what) {
		if (!condition) {
			throw new AssertionError(what);
		}
	}

	private static void arm(ClientGameTestContext context, FakeServer server, int weapon) {
		server.push(21, new Bits());
		server.push(22, new Bits().u32(weapon).u32(200));
		context.waitTicks(6);
	}

	private static void face(ClientGameTestContext context, float x, float y, float z) {
		context.runOnClient(client -> {
			client.player.setPos(X, Z - 1, -Y);
			Vec3 way = new Vec3(x, z, -y).subtract(client.player.getEyePosition());
			client.player.setYRot((float) Math.toDegrees(Math.atan2(-way.x, way.z)));
			client.player.setXRot((float) -Math.toDegrees(Math.atan2(way.y, way.horizontalDistance())));
		});
	}

	private static void stand(ClientGameTestContext context, FakeServer server, float x, float y, float z) {
		for (int i = 0; i < 4; i++) {
			server.foot(TARGET, x, y, z, 180, 0, 0);
			context.waitTicks(3);
		}
	}

	/** Holds the trigger towards the road and checks every bullet against the formula, fed with the times of the shots before it. */
	private static void burst(ClientGameTestContext context, FakeServer server, int weapon, boolean crouched, int ticks, double period, double width,
			double step) {
		arm(context, server, weapon);
		face(context, X, Y + 18, Z - 1);
		if (crouched) {
			context.getInput().holdKey(InputConstants.KEY_C);
		}
		context.getInput().holdKey(options -> options.keyUse);
		context.waitTicks(12);
		Vec3 front = context.computeOnClient(client -> client.player.getViewVector(1));
		server.bullets.clear();
		context.getInput().holdKey(options -> options.keyAttack);
		List<Shot> shots = new ArrayList<>();
		for (int tick = 0; tick < ticks; tick++) {
			context.waitTick();
			while (shots.size() < server.bullets.size()) {
				Bits in = new Bits(server.bullets.get(shots.size()));
				in.u8();
				in.u8();
				in.u16();
				float[] from = in.vector();
				float[] point = in.vector();
				check(point[0] != 0, "a bullet of " + weapon + " has met nothing");
				Vec3 way = new Vec3(point[0] - from[0], point[2] - from[2], from[1] - point[1]).normalize();
				shots.add(new Shot(tick, way.cross(front).length()));
			}
		}
		context.getInput().releaseKey(options -> options.keyAttack);
		context.getInput().releaseKey(options -> options.keyUse);
		if (crouched) {
			context.getInput().releaseKey(InputConstants.KEY_C);
		}
		context.waitTicks(4);
		Samp.LOG.info("weapon {} crouched {}: {}", weapon, crouched, shots);
		check(shots.size() >= 3, "shots of " + weapon + ": " + shots.size());
		double measured = 50.0 * (shots.getLast().tick - shots.getFirst().tick) / (shots.size() - 1);
		check(Math.abs(measured - period) < 0.1 * period + 50.0 / (shots.size() - 1), "period of " + weapon + ": " + measured + " instead of " + period);
		double counter = 0;
		for (int i = 0; i < shots.size(); i++) {
			if (i > 0) {
				counter = (counter + step) * Math.pow(0.96, 2.5 * (shots.get(i).tick - shots.get(i - 1).tick));
			}
			double wanted = counter * width;
			check(Math.abs(shots.get(i).angle - wanted) < 0.25 * wanted + 0.0006, "bullet " + i + " of " + weapon + ": " + shots.get(i).angle
					+ " instead of " + wanted);
		}
	}

	/** Fires a few times at the other player and returns the damage of every shot. */
	private static List<Float> hit(ClientGameTestContext context, FakeServer server, float y, float z, float aim, int ticks) {
		stand(context, server, X, y, z);
		face(context, X, y, z + aim);
		context.getInput().holdKey(options -> options.keyUse);
		context.waitTicks(10);
		server.bullets.clear();
		server.damage.clear();
		context.getInput().holdKeyFor(options -> options.keyAttack, ticks);
		context.waitTicks(6);
		context.getInput().releaseKey(options -> options.keyUse);
		context.waitTicks(4);
		return server.damage.stream().map(line -> Float.parseFloat(line.split(" ")[2])).toList();
	}

	private static void shotgun(ClientGameTestContext context, FakeServer server) {
		arm(context, server, SHOTGUN);
		List<Float> near = hit(context, server, Y + 3, Z, -0.1f, 4);
		check(near.size() == 1 && Math.abs(near.get(0) - 49.5f) < 0.1f, "fifteen pellets of ten, a third of them: " + near);
		context.waitTicks(20);
		List<Float> far = hit(context, server, Y + 14, Z, 0, 50);
		Samp.LOG.info("shotgun near {} far {}", near, far);
		check(far.size() >= 2 && far.stream().allMatch(amount -> Math.abs(amount / 3.3 - Math.round(amount / 3.3)) < 0.02), "whole pellets " + far);
		check(far.stream().anyMatch(amount -> amount < 49), "all the pellets meet at fourteen metres " + far);
		check(server.bullets.size() == far.size(), "one packet for a shot: " + server.bullets.size());
	}

	/** The range is measured on the map: a target in the sky within it is hit, though the way to it is longer. */
	private static void range(ClientGameTestContext context, FakeServer server) {
		arm(context, server, PISTOL);
		List<Float> within = hit(context, server, Y + 33.5f, Z + 20, 0.2f, 3);
		check(!within.isEmpty() && Math.abs(within.get(0) - 8.25f) < 0.01f, "within the range " + within);
		List<Float> beyond = hit(context, server, Y + 36.5f, Z + 20, 0.2f, 3);
		check(beyond.isEmpty() && !server.bullets.isEmpty() && server.bullets.get(0)[1] == 1, "beyond the range " + beyond);
	}
}
