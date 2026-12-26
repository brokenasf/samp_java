package run.samp.client;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

import net.minecraft.client.CameraType;
import net.minecraft.world.phys.Vec3;

import run.samp.net.FakeServer;
import run.samp.net.raknet.Bits;

/** The parachute of the own player and of another one, a fall without opening it, getting out of a helicopter, and a machine with drinks. */
public final class ParachuteTest extends Ride {
	private static final int WEAPON = 46;
	private static final int MAVERICK = 487;
	private static final int OTHER = 5;
	private static final int FALL = 54;

	private List<String> names;

	private record Foot(int keys, float[] turn, int weapon, int action, float[] speed, String clip, int flags) {
	}

	@Override
	void ride() {
		try (InputStream in = ParachuteTest.class.getResourceAsStream("/samp/animations.txt")) {
			names = new String(in.readAllBytes(), StandardCharsets.US_ASCII).toLowerCase(Locale.ROOT).lines().toList();
		} catch (IOException error) {
			throw new UncheckedIOException(error);
		}
		server.still = true;
		context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_BACK));
		glides();
		other();
		drinks();
		bails();
		falls();
	}

	private List<Foot> feet() {
		return server.received.getOrDefault(207, List.of()).stream().map(bytes -> {
			Bits in = new Bits(bytes);
			in.raw(5);
			int keys = in.u16();
			in.raw(12);
			float[] turn = {in.f32(), in.f32(), in.f32(), in.f32()};
			in.u16();
			int weapon = in.u8() & 63;
			int action = in.u8();
			float[] speed = {in.f32() * 50, in.f32() * 50, in.f32() * 50};
			in.raw(14);
			int clip = in.u32();
			int number = clip & 0xFFFF;
			return new Foot(keys, turn, weapon, action, speed, number < 1 || number > names.size() ? "none" : names.get(number - 1), clip >>> 24);
		}).toList();
	}

	private Foot last(String what) {
		Foot foot = feet().getLast();
		Samp.LOG.info("{}: {} flags {} keys {} weapon {} action {} speed {} {} {} turn {} {} {} {}", what, foot.clip, Integer.toHexString(foot.flags), foot.keys,
				foot.weapon, foot.action, foot.speed[0], foot.speed[1], foot.speed[2], foot.turn[0], foot.turn[1], foot.turn[2], foot.turn[3]);
		return foot;
	}

	private Set<String> clips() {
		return feet().stream().map(Foot::clip).collect(Collectors.toSet());
	}

	private void up(float metres) {
		server.push(22, new Bits().u32(WEAPON).u32(1));
		server.push(12, FakeServer.vector(new Bits(), 1700, LANE, ROAD + metres));
		context.waitFor(client -> client.player.getY() > ROAD + metres / 2, 40);
	}

	private double height() {
		return context.computeOnClient(client -> client.player.getY()) - ROAD;
	}

	private float yaw() {
		return context.computeOnClient(client -> client.player.yBodyRot);
	}

	private void glides() {
		up(210);
		server.received.clear();
		context.waitFor(client -> Samp.session().parachute().flying(), 60);
		context.waitTicks(4);
		Foot falls = last("falls");
		expect(falls.clip.equals("ped:fall_skydive") && falls.flags == 0x11 && falls.weapon == WEAPON && falls.action == 0, "the free fall: " + falls);
		context.getInput().holdKey(options -> options.keyUp);
		context.waitTicks(35);
		Foot ahead = last("dives ahead");
		expect(ahead.clip.equals("parachute:fall_skydive_accel") && ahead.flags == 0x19, "the dive: " + ahead);
		context.takeScreenshot("para-falls");
		context.waitFor(client -> client.player.getY() < ROAD + 115, 200);
		Foot fast = last("before the opening");
		double flat = Math.hypot(fast.speed[0], fast.speed[1]);
		expect(Math.abs(fast.speed[2] + 30.3f) < 0.4f && flat > 8 && flat < 32, "speeds of the fall: " + fast.speed[2] + " and " + flat);
		expect(Math.abs(fast.turn[1]) > 0.15f, "the body does not lean in the packets");
		context.getInput().releaseKey(options -> options.keyUp);
		context.getInput().holdKeyFor(options -> options.keyAttack, 2);
		context.waitTicks(3);
		Foot opens = last("opens");
		expect(opens.clip.equals("parachute:para_open") && opens.flags == 0x18, "the opening: " + opens);
		expect(feet().stream().anyMatch(foot -> (foot.keys & 4) != 0), "no key of the opening");
		context.waitTicks(16);
		context.takeScreenshot("para-opens");
		context.waitFor(client -> Samp.session().parachute().gliding(), 100);
		context.waitTicks(15);
		Foot glides = last("glides");
		flat = Math.hypot(glides.speed[0], glides.speed[1]);
		expect(Math.abs(glides.speed[2] + 5.4f) < 0.1f && Math.abs(flat - 5) < 0.1f, "speeds of the glide: " + glides.speed[2] + " and " + flat);
		context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
		context.waitTicks(3);
		context.takeScreenshot("para-eyes");
		context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_BACK));
		float before = yaw();
		context.getInput().holdKey(options -> options.keyRight);
		context.waitTicks(30);
		float turned = yaw() - before;
		Foot turns = last("turns");
		expect(turns.clip.equals("parachute:para_steerr") && turns.flags == 0x19, "the turn: " + turns);
		context.runOnClient(client -> client.player.setXRot(-40));
		context.waitTicks(2);
		context.takeScreenshot("para-turns");
		context.runOnClient(client -> client.player.setXRot(10));
		context.getInput().releaseKey(options -> options.keyRight);
		// 75 steps of the script: a thirtieth of a turn grows to two degrees in a step, 113 degrees in all.
		Samp.LOG.info("turned by {}", turned);
		expect(turned > 90 && turned < 125, "turned by " + turned);
		context.waitTicks(20);
		context.getInput().holdKey(options -> options.keyDown);
		context.waitTicks(25);
		Foot brakes = last("brakes");
		expect(brakes.clip.equals("parachute:para_decel") && Math.abs(brakes.speed[2] + 1.9f) < 0.2f, "braking: " + brakes + " " + brakes.speed[2]);
		context.takeScreenshot("para-brakes");
		context.getInput().releaseKey(options -> options.keyDown);
		server.received.clear();
		context.waitFor(client -> !Samp.session().parachute().flying(), 500);
		context.waitTicks(8);
		context.takeScreenshot("para-lands");
		context.waitTicks(80);
		Samp.LOG.info("lands with {}", clips());
		expect(clips().containsAll(Set.of("ped:fall_front", "ped:getup_front", "ped:idle_stance")), "the landing: " + clips());
		Foot stands = last("stands");
		expect(stands.weapon == 0 && height() < 1, "the parachute stays: " + stands);
		float health = context.computeOnClient(client -> Samp.session().health());
		expect(health == 100, "health after the landing " + health);
	}

	/** Another player opens and turns; the clips are packed as the original sends them. */
	private void other() {
		Vec3 at = context.computeOnClient(client -> {
			client.options.setCameraType(CameraType.FIRST_PERSON);
			client.player.setYRot(180);
			client.player.setXRot(-25);
			return client.player.position();
		});
		context.waitTicks(3);
		float x = (float) at.x;
		float y = (float) -at.z + 7;
		float z = (float) at.y + 4;
		int[] clip = {number("parachute:para_open") | 0x18080000};
		for (int i = 0; i < 60; i++) {
			if (i == 45) {
				clip[0] = number("parachute:para_steerr") | 0x19010000;
			}
			server.foot(OTHER, x, y, z, 30, 0, WEAPON, clip[0]);
			context.waitTicks(1);
			if (i == 12) {
				context.takeScreenshot("para-other-opens");
			}
		}
		context.takeScreenshot("para-other");
		context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_BACK));
		expect(open(), "no canopy over the other player");
		server.foot(OTHER, x, y, z, 30, 0, 0, 0);
		context.waitTicks(5);
		expect(!open(), "the canopy stays without the weapon");
	}

	private boolean open() {
		return context.computeOnClient(client -> Samp.session().people().player(OTHER).canopy.open());
	}

	private int number(String clip) {
		return names.indexOf(clip) + 1;
	}

	private void drinks() {
		Vec3 at = context.computeOnClient(client -> Samp.session().vending().any());
		Samp.LOG.info("a machine at {}", at);
		server.push(12, FakeServer.vector(new Bits(), (float) at.x, (float) -at.z, (float) at.y + 0.5f));
		Bits had = new Bits(server.received.get(205).getLast());
		had.u8();
		int before = had.u32();
		server.push(18, new Bits().u32(5));
		server.push(14, new Bits().f32(50));
		context.waitTicks(30);
		server.received.clear();
		context.getInput().pressKey(options -> options.keySwapOffhand);
		context.waitTicks(25);
		context.takeScreenshot("vending");
		Foot uses = last("uses");
		expect(uses.clip.equals("vending:vend_use") && uses.flags == 0x18, "at the machine: " + uses);
		context.waitFor(client -> !Samp.session().vending().busy(), 400);
		context.waitTicks(25);
		Samp.LOG.info("drinks with {}", clips());
		float health = context.computeOnClient(client -> Samp.session().health());
		expect(health == 80, "health after the drink " + health);
		Bits stats = new Bits(server.received.get(205).getLast());
		stats.u8();
		int money = stats.u32();
		expect(money == before + 4, "money after the drink " + money);
	}

	private void bails() {
		create(1, MAVERICK, 1700, LANE, 110, EAST);
		drive(1);
		context.getInput().pressKey(options -> options.keySwapOffhand);
		context.waitFor(client -> !Samp.session().riding(), 60);
		context.waitFor(client -> Samp.session().parachute().flying(), 80);
		context.waitTicks(3);
		expect(last("out of the helicopter").weapon == WEAPON, "no parachute from the helicopter");
		context.getInput().holdKeyFor(options -> options.keyAttack, 2);
		context.waitFor(client -> Samp.session().parachute().gliding(), 100);
		context.getInput().pressKey(options -> options.keySwapOffhand);
		context.waitTicks(3);
		expect(!context.computeOnClient(client -> Samp.session().parachute().flying()), "the canopy cannot be cut off");
		expect(last("cut off").weapon == 0, "the weapon stays after the canopy was cut off");
		remove(1);
	}

	private void falls() {
		up(150);
		server.received.clear();
		context.waitFor(client -> Samp.session().mourning(), 400);
		context.waitTicks(3);
		byte[] death = server.received.getOrDefault(1053, List.of(new byte[3])).getFirst();
		expect((death[0] & 255) == FALL, "the reason of the death is " + (death[0] & 255));
	}
}
