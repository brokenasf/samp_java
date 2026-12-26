package run.samp.client;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;

import com.mojang.blaze3d.platform.InputConstants;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.client.CameraType;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.world.phys.Vec3;

import org.joml.Vector3f;

import run.samp.client.ui.ClassScreen;
import run.samp.net.FakeServer;
import run.samp.net.raknet.Bits;

/** Shoots at a player, an actor, a car, an object and a wall of a local peer and checks every value it receives. */
public final class WeaponTest implements FabricClientGameTest {
	private static final int TARGET = 5;
	private static final int M4 = 31;
	private static final int DEAGLE = 24;
	private static final int SHOTGUN = 25;
	private static final int NOBODY = 0xFFFF;
	private static final int CAR = 20;
	private static final float X = 2495.3f;
	private static final float Y = -1687.2f;
	private static final float Z = 13.4f;

	/** Bullet packet as the server reads it. */
	private record Bullet(int kind, int id, float[] from, float[] point, float[] offset, int weapon) {
		static Bullet read(byte[] data) {
			check(data.length == 41, "bullet length " + data.length);
			Bits in = new Bits(data);
			in.u8();
			return new Bullet(in.u8(), in.u16(), in.vector(), in.vector(), in.vector(), in.u8());
		}

		@Override
		public String toString() {
			return kind + ":" + id + " from " + Arrays.toString(from) + " to " + Arrays.toString(point) + " offset " + Arrays.toString(offset) + " weapon "
					+ weapon;
		}
	}

	@Override
	public void runTest(ClientGameTestContext context) {
		if (System.getenv("SAMP_LIVE") != null || System.getenv("SAMP_QUICK") != null) {
			return;
		}
		try (FakeServer server = new FakeServer()) {
			server.compensation = 1;
			server.still = true;
			run(context, server);
		} catch (IOException error) {
			throw new IllegalStateException(error);
		}
	}

	private static void check(boolean condition, String what) {
		if (!condition) {
			throw new AssertionError(what);
		}
	}

	private static void run(ClientGameTestContext context, FakeServer server) {
		context.runOnClient(client -> Samp.connect(new TitleScreen(), "samp://127.0.0.1:" + server.port(), "Weapon_Tester"));
		context.waitFor(client -> client.gui.screen() instanceof ClassScreen, 1200);
		context.runOnClient(client -> Samp.session().requestSpawn());
		context.waitFor(client -> server.log.contains("spawned"), 200);
		context.runOnClient(client -> client.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON));
		context.waitTicks(40);
		context.waitFor(client -> Samp.session().settled(), 1200);
		context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));

		inventory(context, server);
		player(context, server);
		third(context, server);
		others(context, server);
		shotgun(context, server);
		melee(context, server);
		blasts(context, server);
		fires(context, server);
		vehicles(context, server);
		hands(context, server);
		steady(context, server);
		wounds(context, server);

		context.runOnClient(client -> client.disconnectFromWorld(net.minecraft.network.chat.Component.literal("done")));
		context.waitFor(client -> client.level == null && client.getSingleplayerServer() == null && Samp.session() == null, 400);
		context.setScreen(TitleScreen::new);
	}

	private static void give(ClientGameTestContext context, FakeServer server, int weapon, int ammo) {
		server.push(22, new Bits().u32(weapon).u32(ammo));
		context.waitTicks(6);
	}

	private static void inventory(ClientGameTestContext context, FakeServer server) {
		server.push(21, new Bits());
		context.waitTicks(4);
		server.inventories.clear();
		give(context, server, DEAGLE, 20);
		give(context, server, M4, 120);
		Bits in = new Bits(server.inventories.get(0));
		in.u8();
		check(in.u16() == NOBODY && in.u16() == NOBODY, "aimed at somebody");
		check(in.u8() == 2 && in.u8() == DEAGLE && in.u16() == 20, "slot of the pistol");
		check(in.remaining() == 0, "more than one slot: " + in.remaining());
		int held = context.computeOnClient(client -> Samp.session().combat().arsenal.weapon());
		check(held == M4, "held " + held);
		context.getInput().scroll(-1);
		context.waitTicks(2);
		check(context.computeOnClient(client -> Samp.session().combat().arsenal.weapon()) == 0, "the wheel leads from the last weapon to the fists");
		context.getInput().pressKey(options -> options.keyHotbarSlots[1]);
		context.waitTicks(2);
		check(context.computeOnClient(client -> Samp.session().combat().arsenal.weapon()) == DEAGLE, "key 2 takes the first weapon, the pistol");
		server.push(145, new Bits().u8(DEAGLE).u16(50));
		server.push(67, new Bits().u32(M4));
		context.waitTicks(4);
		check(context.computeOnClient(client -> Samp.session().combat().arsenal.weapon()) == M4, "armed by the server");
		context.takeScreenshot("weapon-hud");
	}

	/** Puts the other player in front and turns to a point of the game world. */
	private static void face(ClientGameTestContext context, FakeServer server, float x, float y, float z) {
		context.runOnClient(client -> {
			client.player.setPos(X, Z - 1, -Y);
			Vec3 way = new Vec3(x, z, -y).subtract(client.player.getEyePosition());
			client.player.setYRot((float) Math.toDegrees(Math.atan2(-way.x, way.z)));
			client.player.setXRot((float) -Math.toDegrees(Math.atan2(way.y, way.horizontalDistance())));
		});
	}

	private static void stand(ClientGameTestContext context, FakeServer server, int keys, int weapon, float x, float y) {
		for (int i = 0; i < 4; i++) {
			server.foot(TARGET, x, y, Z, 180, keys, weapon);
			context.waitTicks(3);
		}
	}

	private static void player(ClientGameTestContext context, FakeServer server) {
		stand(context, server, 0, 0, X, Y + 8);
		face(context, server, X, Y + 8, Z + 0.2f);
		context.getInput().holdKey(options -> options.keyUse);
		context.waitTicks(10);
		server.bullets.clear();
		server.damage.clear();
		server.aims.clear();
		context.getInput().holdKeyFor(options -> options.keyAttack, 20);
		context.takeScreenshot("weapon-first-person");
		context.waitTicks(4);
		Samp.LOG.info("bullets {}, damage {}", server.bullets.size(), server.damage);
		// The M4 fires every four frames of thirty, 7.5 times a second.
		check(server.bullets.size() >= 7 && server.bullets.size() <= 9, "rate of fire: " + server.bullets.size() + " in a second");
		Bullet first = Bullet.read(server.bullets.get(0));
		check(first.kind == 1 && first.id == TARGET && first.weapon == M4, "first bullet " + first);
		check(Math.abs(first.offset[0]) < 0.4 && Math.abs(first.offset[1]) < 0.4 && Math.abs(first.offset[2]) < 1, "offset "
				+ Arrays.toString(first.offset));
		check(Math.abs(first.point[1] - Y - 8) < 0.4, "point " + Arrays.toString(first.point));
		check(server.damage.get(0).equals("give 5 9.9 31 3"), "damage " + server.damage.get(0));
		Bits aim = new Bits(server.aims.getLast());
		check(server.aims.getLast().length == 32, "aim length");
		aim.u8();
		check(aim.u8() == 53, "camera mode while aiming");
		float[] front = aim.vector();
		check(front[1] > 0.95, "camera front " + Arrays.toString(front));
		aim.vector();
		aim.f32();
		check(aim.u8() == (2 << 6 | 63), "zoom and weapon state");
		check((server.keys & 0x84) == 0x80, "keys " + server.keys);
		context.getInput().releaseKey(options -> options.keyUse);
		int total = context.computeOnClient(client -> Samp.session().combat().arsenal.total());
		check(total == 120 - server.bullets.size(), "ammunition " + total);
	}

	/** Over the shoulder the crosshair is not in the middle, and the bullet goes under it. */
	private static void third(ClientGameTestContext context, FakeServer server) {
		context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_BACK));
		face(context, server, X, Y + 8, Z);
		context.getInput().holdKey(options -> options.keyUse);
		context.waitTicks(15);
		context.takeScreenshot("weapon-third-person");
		server.bullets.clear();
		context.getInput().holdKeyFor(options -> options.keyAttack, 3);
		context.waitTicks(4);
		check(!server.bullets.isEmpty(), "no bullet over the shoulder");
		Samp.LOG.info("over the shoulder: {}", Bullet.read(server.bullets.get(0)));
		context.getInput().releaseKey(options -> options.keyUse);
		context.waitTicks(5);
		context.takeScreenshot("weapon-carried");
		context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
	}

	private static Bullet shoot(ClientGameTestContext context, FakeServer server, float x, float y, float z) {
		face(context, server, x, y, z);
		context.getInput().holdKey(options -> options.keyUse);
		context.waitTicks(10);
		server.bullets.clear();
		server.damage.clear();
		context.getInput().holdKeyFor(options -> options.keyAttack, 2);
		context.waitTicks(8);
		context.getInput().releaseKey(options -> options.keyUse);
		check(!server.bullets.isEmpty(), "no bullet towards " + x + " " + y + " " + z);
		return Bullet.read(server.bullets.get(0));
	}

	private static void others(ClientGameTestContext context, FakeServer server) {
		stand(context, server, 0, 0, X + 30, Y);
		Bullet actor = shoot(context, server, 2493, -1681.5f, 13.6f);
		check(actor.kind == 0 && actor.id == NOBODY, "an actor is not a target of a bullet packet: " + actor);
		check(server.damage.size() >= 1 && server.damage.get(0).startsWith("actor 2 30.0 31 "), "actor damage " + server.damage);
		Bullet car = shoot(context, server, 2489, -1684, 13.1f);
		check(car.kind == 2 && car.id == 20 && server.damage.isEmpty(), "car " + car + server.damage);
		check(Math.abs(car.offset[0]) < 1.5 && Math.abs(car.offset[1]) < 3, "car offset " + Arrays.toString(car.offset));
		Bullet object = shoot(context, server, 2497, -1680, 13.0f);
		check(object.kind == 3 && object.id == 3, "object " + object);
		Bullet road = shoot(context, server, X, Y + 5, Z - 1);
		check(road.kind == 0 && road.id == NOBODY && Math.abs(road.point[1] - Y - 5) < 1.5 && Math.abs(road.point[2] - Z + 1) < 0.5,
				"road " + road);
		check(List.of(road.point[0], road.point[1], road.point[2]).equals(List.of(road.offset[0], road.offset[1], road.offset[2])), "road offset");
		Bullet sky = shoot(context, server, X, Y + 5, Z + 30);
		check(sky.kind == 0 && sky.point[0] == 0 && sky.offset[2] == 0, "sky " + sky);
	}

	private static void shotgun(ClientGameTestContext context, FakeServer server) {
		give(context, server, SHOTGUN, 3);
		stand(context, server, 0, 0, X, Y + 5);
		Bullet shot = shoot(context, server, X, Y + 5, Z + 0.2f);
		Samp.LOG.info("shotgun {} {}", shot, server.damage);
		check(server.bullets.size() == 1 && shot.weapon == SHOTGUN, "one packet for all the pellets");
		check(server.damage.size() == 1, "damage of the pellets " + server.damage);
		float amount = Float.parseFloat(server.damage.get(0).split(" ")[2]);
		check(amount > 3 && amount < 49.6 && Math.abs(amount / 3.3 - Math.round(amount / 3.3)) < 0.01, "pellets " + amount);
	}

	private static void melee(ClientGameTestContext context, FakeServer server) {
		server.push(21, new Bits());
		stand(context, server, 0, 0, X, Y + 1.2f);
		face(context, server, X, Y + 1.2f, Z + 0.5f);
		server.damage.clear();
		context.takeScreenshot("weapon-bare-hands");
		context.getInput().holdKeyFor(options -> options.keyAttack, 30);
		context.takeScreenshot("weapon-fists");
		Samp.LOG.info("blows {}", server.damage);
		check(server.damage.size() >= 3 && server.damage.get(0).equals("give 5 1.32 0 3"), "blows " + server.damage);
	}

	/** A grenade and a rocket hurt those around them, an explosion of the server hurts the own player. */
	private static void blasts(ClientGameTestContext context, FakeServer server) {
		stand(context, server, 0, 0, X, Y + 14);
		give(context, server, 16, 2);
		face(context, server, X, Y + 14, Z);
		server.damage.clear();
		context.getInput().holdKeyFor(options -> options.keyAttack, 2);
		context.waitTicks(60);
		Samp.LOG.info("grenade {}", server.damage);
		check(server.damage.stream().anyMatch(line -> line.startsWith("give 5 ") && line.endsWith(" 51 3")), "grenade " + server.damage);
		check(context.computeOnClient(client -> Samp.session().combat().arsenal.total()) == 1, "one grenade is left");
		give(context, server, 35, 1);
		face(context, server, X, Y + 14, Z - 0.5f);
		server.damage.clear();
		context.getInput().holdKey(options -> options.keyUse);
		context.waitTicks(6);
		context.getInput().holdKeyFor(options -> options.keyAttack, 2);
		context.waitTicks(14);
		context.takeScreenshot("weapon-rocket");
		context.waitTicks(40);
		context.getInput().releaseKey(options -> options.keyUse);
		Samp.LOG.info("rocket {}", server.damage);
		check(server.damage.stream().anyMatch(line -> line.startsWith("give 5 ")), "rocket " + server.damage);
		server.damage.clear();
		server.push(79, FakeServer.vector(new Bits(), X, Y + 6, Z).u32(0).f32(5));
		context.waitTicks(4);
		check(server.damage.size() == 1 && server.damage.get(0).startsWith("take 65535 "), "explosion " + server.damage);
		server.push(14, new Bits().f32(100));
		context.waitTicks(2);
	}

	private static void heal(ClientGameTestContext context, FakeServer server) {
		server.push(14, new Bits().f32(100));
		server.push(66, new Bits().f32(100));
		server.push(147, new Bits().u16(CAR).f32(1000));
		context.waitTicks(3);
	}

	/** Fire and jets hurt little by little, tear gas is a cloud. */
	private static void fires(ClientGameTestContext context, FakeServer server) {
		for (int weapon : new int[] {37, 42, 41}) {
			heal(context, server);
			server.push(21, new Bits());
			give(context, server, weapon, 500);
			stand(context, server, 0, 0, X, Y + 3);
			face(context, server, X, Y + 3, Z);
			server.damage.clear();
			context.getInput().holdKey(options -> options.keyUse);
			context.getInput().holdKeyFor(options -> options.keyAttack, 12);
			context.takeScreenshot("weapon-jet-" + weapon);
			context.getInput().releaseKey(options -> options.keyUse);
			Samp.LOG.info("jet {} {}", weapon, server.damage);
			String wound = weapon == 37 ? "give 5 0.41 37 3" : "give 5 0.33 " + weapon + " 3";
			check(server.damage.contains(wound), "jet " + weapon + " " + server.damage);
			check(context.computeOnClient(client -> Samp.session().combat().arsenal.total()) < 500, "the jet takes ammunition");
			context.waitTicks(50);
		}
		heal(context, server);
		stand(context, server, 0, 0, X + 30, Y);
		face(context, server, X, Y + 8, Z);
		server.damage.clear();
		server.push(79, FakeServer.vector(new Bits(), X, Y, Z - 0.8f).u32(1).f32(5));
		context.waitTicks(20);
		context.takeScreenshot("weapon-fire");
		check(server.damage.contains("take 65535 0.41 37 3"), "fire " + server.damage);
		context.waitTicks(190);
		heal(context, server);
		server.push(21, new Bits());
		give(context, server, 17, 1);
		context.getInput().holdKeyFor(options -> options.keyAttack, 2);
		context.waitTicks(100);
		context.takeScreenshot("weapon-gas");
		Samp.LOG.info("gas {}", server.damage);
		context.waitTicks(330);
	}

	private static float health(ClientGameTestContext context) {
		return context.computeOnClient(client -> Samp.session().traffic().vehicle(CAR).health());
	}

	/** Bullets and rockets spoil a car; a passenger leans out of it and a driver shoots aside. */
	private static void vehicles(ClientGameTestContext context, FakeServer server) {
		heal(context, server);
		server.push(21, new Bits());
		give(context, server, M4, 200);
		shoot(context, server, 2489, -1684, 13.1f);
		float lost = 1000 - health(context);
		check(lost > 0 && Math.abs(lost / 30 - Math.round(lost / 30)) < 0.01, "bullets take " + lost);
		check(server.damage.isEmpty(), "nothing is told about the car " + server.damage);
		heal(context, server);
		give(context, server, 36, 1);
		face(context, server, 2489, -1684, 15);
		context.getInput().holdKey(options -> options.keyUse);
		// The launcher needs a second and a half to take the car into its sight.
		context.waitTicks(40);
		context.getInput().holdKeyFor(options -> options.keyAttack, 2);
		context.waitTicks(25);
		context.getInput().releaseKey(options -> options.keyUse);
		Samp.LOG.info("homing rocket: {}", health(context));
		check(health(context) < 1000, "the rocket has missed the car");

		heal(context, server);
		server.push(21, new Bits());
		give(context, server, 28, 200);
		server.push(70, new Bits().u16(CAR).u8(1));
		context.waitTicks(10);
		context.getInput().holdKeyFor(InputConstants.KEY_H, 3);
		server.bullets.clear();
		context.getInput().holdKeyFor(options -> options.keyAttack, 10);
		context.takeScreenshot("weapon-passenger");
		byte[] seated = server.received.get(211).getLast();
		check((seated[3] & 64) != 0 && (seated[3] & 63) == 1 && (seated[4] & 63) == 28, "passenger packet " + Arrays.toString(seated));
		check(!server.bullets.isEmpty() && Bullet.read(server.bullets.get(0)).weapon == 28, "no bullets of the passenger");
		check(server.aims.getLast()[1] == 55, "camera mode of the passenger");

		server.push(70, new Bits().u16(CAR).u8(0));
		context.waitTicks(10);
		int before = context.computeOnClient(client -> Samp.session().combat().arsenal.total());
		server.bullets.clear();
		context.getInput().holdKey(InputConstants.KEY_E);
		context.getInput().holdKeyFor(InputConstants.KEY_LCONTROL, 10);
		context.takeScreenshot("weapon-driver");
		context.getInput().releaseKey(InputConstants.KEY_E);
		check(context.computeOnClient(client -> Samp.session().combat().arsenal.total()) < before, "the driver does not shoot");
		check(server.bullets.isEmpty(), "the original tells nothing about the shots of a driver");
		server.push(71, new Bits());
		context.waitTicks(60);
		heal(context, server);
	}

	/** The arms hold every kind of weapon before the eyes. */
	private static void hands(ClientGameTestContext context, FakeServer server) {
		stand(context, server, 0, 0, X + 30, Y);
		face(context, server, X, Y + 8, Z);
		for (int weapon : new int[] {DEAGLE, 22, SHOTGUN, 29, M4, 34, 35, 5, 4, 16}) {
			server.push(21, new Bits());
			give(context, server, weapon, 50);
			context.waitFor(client -> Samp.session().settled(), 400);
			context.waitTicks(4);
			context.takeScreenshot("weapon-hands-" + weapon);
		}
	}

	/** The weapon stays in the hand while the player walks, runs and turns. */
	private static void steady(ClientGameTestContext context, FakeServer server) {
		server.push(21, new Bits());
		give(context, server, M4, 50);
		face(context, server, X, Y + 8, Z);
		context.waitFor(client -> Samp.session().settled(), 400);
		context.waitTicks(4);
		context.getInput().holdKey(options -> options.keyUp);
		for (int step = 0; step < 3; step++) {
			int turn = step == 2 ? 9 : 0;
			if (step == 1) {
				context.getInput().holdKey(InputConstants.KEY_LSHIFT);
			}
			for (int i = 0; i < 20; i++) {
				context.runOnClient(client -> client.player.setYRot(client.player.getYRot() + turn));
				context.waitTick();
				Vector3f gap = context.computeOnClient(client -> Samp.session().combat().gap());
				check(gap != null && gap.length() < 0.001f, "the weapon leaves the hand by " + gap + " in step " + step);
			}
			context.takeScreenshot("weapon-steady-" + step);
		}
		context.getInput().releaseKey(InputConstants.KEY_LSHIFT);
		context.getInput().releaseKey(options -> options.keyUp);
	}

	/** The other player shoots: the wound is reported, taken from the armour first, and the death names the killer. */
	private static void wounds(ClientGameTestContext context, FakeServer server) {
		for (int weapon : new int[] {22, SHOTGUN, M4}) {
			stand(context, server, 0x80, weapon, X, Y + 4);
			face(context, server, X, Y + 4, Z);
			context.waitTicks(6);
			context.takeScreenshot("weapon-aims-at-me-" + weapon);
		}
		server.look(TARGET, 53, new float[] {0, -0.9f, 0.43f});
		context.waitTicks(6);
		context.takeScreenshot("weapon-aims-up");
		face(context, server, X, Y + 8, Z);
		context.runOnClient(client -> client.player.setPos(X + 3, Z - 1, -Y - 4));
		context.runOnClient(client -> client.player.setYRot(90));
		context.waitTicks(4);
		context.takeScreenshot("weapon-aims-side");
		stand(context, server, 0x84, M4, X, Y + 8);
		context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_BACK));
		face(context, server, X, Y + 8, Z);
		server.push(66, new Bits().f32(10));
		context.waitTicks(4);
		server.damage.clear();
		server.shoot(TARGET, 1, 0, new float[] {X, Y + 7.5f, Z + 0.3f}, new float[] {X, Y, Z + 0.2f}, new float[] {0, 0, 0.2f}, M4);
		context.waitTicks(3);
		context.takeScreenshot("weapon-shot-by-other");
		check(server.damage.equals(List.of("take 5 9.9 31 3")), "wound " + server.damage);
		server.shoot(TARGET, 1, 0, new float[] {X, Y + 7.5f, Z + 0.3f}, new float[] {X, Y, Z + 0.2f}, new float[] {0, 0, 0.2f}, M4);
		context.waitTicks(5);
		context.takeScreenshot("weapon-wounded");
		check(server.health < 95 && server.health > 88, "health after two bullets " + server.health);
		server.push(14, new Bits().f32(5));
		context.waitTicks(3);
		server.shoot(TARGET, 1, 0, new float[] {X, Y + 7.5f, Z + 0.3f}, new float[] {X, Y, Z + 0.2f}, new float[] {0, 0, 0.2f}, M4);
		context.waitTicks(5);
		check(server.log.contains("death 31 5"), "death " + server.log);
		context.takeScreenshot("weapon-death");
		context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
	}
}
