package run.samp.client;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

import com.mojang.blaze3d.platform.InputConstants;

import net.minecraft.client.CameraType;
import net.minecraft.world.phys.Vec3;

import run.samp.net.FakeServer;
import run.samp.net.raknet.Bits;

/** What the packets tell about the own player: clips, special actions, keys and seats. */
public final class OwnStateTest extends Ride {
	private static final int INFERNUS = 411;
	private static final int NRG = 522;
	private static final int CONTAINER = 2934;
	private static final int DEAGLE = 24;
	private static final int PASSENGER = 211;
	/** The highest byte of the value for the movements of the game. */
	private static final int MOVING = 0x80;

	private List<String> names;

	private record Foot(int leftRight, int upDown, int keys, float turn, int weapon, int action, int clip, int rate, int flags) {
	}

	@Override
	void ride() {
		try (InputStream in = OwnStateTest.class.getResourceAsStream("/samp/animations.txt")) {
			names = new String(in.readAllBytes(), StandardCharsets.US_ASCII).toLowerCase(Locale.ROOT).lines().toList();
		} catch (IOException error) {
			throw new UncheckedIOException(error);
		}
		place(1800, 0);
		context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_BACK));
		sits();
		dances();
		hands();
		moves();
		aims();
		cuffed();
		thrown();
		swims();
	}

	private void place(double x, float yaw) {
		context.runOnClient(client -> {
			client.player.setPos(x, Samp.session().floor(x, -LANE, ROAD + 1) + 0.05, -LANE);
			client.player.setDeltaMovement(Vec3.ZERO);
			client.player.setYRot(yaw);
			client.player.setXRot(10);
		});
		context.waitTicks(15);
	}

	private List<Foot> feet() {
		return server.received.getOrDefault(207, List.of()).stream().map(bytes -> {
			Bits in = new Bits(bytes);
			in.u8();
			int leftRight = in.u16();
			int upDown = in.u16();
			int keys = in.u16();
			in.raw(12);
			in.raw(12);
			float turn = in.f32();
			in.u16();
			int weapon = in.u8();
			int action = in.u8();
			in.raw(12 + 12 + 2);
			int animation = in.u32();
			return new Foot(leftRight, upDown, keys, turn, weapon, action, animation & 0xFFFF, animation >> 16 & 255, animation >>> 24);
		}).toList();
	}

	private Foot last() {
		return feet().getLast();
	}

	/** The clips of all packets since the last {@link #clear}. */
	private Set<String> clips() {
		return feet().stream().map(foot -> name(foot.clip)).collect(Collectors.toSet());
	}

	private String name(int number) {
		return number < 1 || number > names.size() ? "none " + number : names.get(number - 1);
	}

	private void clear() {
		server.received.clear();
	}

	private void is(String what, String clip, int flags, int action) {
		Foot foot = last();
		Samp.LOG.info("{}: {} {}", what, name(foot.clip), foot);
		expect(name(foot.clip).equals(clip) && foot.flags == flags && foot.action == action,
				what + ": " + name(foot.clip) + " flags " + Integer.toHexString(foot.flags) + " action " + foot.action);
	}

	private int own() {
		return context.computeOnClient(client -> Samp.session().people().own.id);
	}

	/** The last frame of sitting down stays, and the body does not turn with the view. */
	private void sits() {
		server.push(86, new Bits().u16(own()).string8("ped").string8("seat_down").f32(4.1f).bit(false).bit(true).bit(true).bit(true).u32(0));
		context.waitTicks(20);
		is("sits down", "ped:seat_down", 0x0E, 0);
		expect(last().rate == 4, "the rate of the clip is " + last().rate);
		float turn = last().turn;
		context.runOnClient(client -> client.player.setYRot(120));
		context.waitTicks(60);
		is("stays seated", "ped:seat_down", 0x0E, 0);
		expect(Math.abs(last().turn - turn) < 0.001f, "the seated body turns with the view");
		context.takeScreenshot("own-sits");
		server.push(87, new Bits().u16(own()));
		context.waitTicks(15);
		is("got up", "ped:idle_stance", MOVING, 0);
	}

	private void dances() {
		server.push(88, new Bits().u8(5));
		context.waitTicks(10);
		is("dances", "wop:dance_loop", 0x11, 5);
		hold(options -> options.keyRight, 5);
		context.waitTicks(3);
		is("a figure", "wop:dance_b4", 0, 5);
		context.takeScreenshot("own-dances");
		context.getInput().pressKey(options -> options.keySwapOffhand);
		context.waitTicks(12);
		is("the dance is over", "ped:idle_stance", MOVING, 0);
	}

	private void hands() {
		server.push(88, new Bits().u8(10));
		context.waitTicks(10);
		is("hands up", "ped:handsup", MOVING, 10);
		server.push(87, new Bits().u16(own()));
		context.waitTicks(12);
		is("hands down", "ped:idle_stance", MOVING, 0);
		server.push(88, new Bits().u8(11));
		context.waitTicks(10);
		is("phone", "ped:phone_talk", MOVING, 11);
		server.push(88, new Bits().u8(13));
		context.waitTicks(12);
		expect(last().action == 0, "the phone stays: " + last());
	}

	private void moves() {
		place(1800, 270);
		context.getInput().holdKey(options -> options.keyUp);
		context.waitTicks(15);
		is("runs", "ped:run_player", MOVING, 0);
		context.getInput().holdKey(InputConstants.KEY_LSHIFT);
		context.waitTicks(12);
		is("sprints", "ped:sprint_civi", MOVING, 0);
		expect((last().keys & 8) != 0, "no key of the sprint");
		context.getInput().releaseKey(InputConstants.KEY_LSHIFT);
		context.getInput().releaseKey(options -> options.keyUp);
		context.waitTicks(8);
		expect(name(last().clip).startsWith("ped:run_stop"), "no skid after the sprint: " + name(last().clip));
		context.waitTicks(25);
		is("stands", "ped:idle_stance", MOVING, 0);
		context.getInput().holdKey(InputConstants.KEY_LALT);
		hold(options -> options.keyUp, 15);
		Set<String> walk = clips();
		expect((last().keys & 1024) != 0 || feet().stream().anyMatch(foot -> (foot.keys & 1024) != 0), "no key of the walk");
		context.getInput().releaseKey(InputConstants.KEY_LALT);
		Samp.LOG.info("walks with {}", walk);
		context.waitTicks(10);
		clear();
		context.getInput().holdKeyFor(options -> options.keyJump, 3);
		context.waitTicks(25);
		Samp.LOG.info("jumps with {}", clips());
		expect(clips().containsAll(Set.of("ped:jump_launch", "ped:jump_glide", "ped:fall_land", "ped:idle_stance")), "a jump is " + clips());
		expect(feet().stream().anyMatch(foot -> (foot.keys & 32) != 0), "no key of the jump");
		context.getInput().holdKey(InputConstants.KEY_C);
		context.waitTicks(10);
		is("crouches", "ped:weapon_crouch", MOVING, 1);
		context.getInput().holdKey(options -> options.keyUp);
		context.waitTicks(10);
		is("sneaks", "ped:guncrouchfwd", MOVING, 1);
		context.getInput().releaseKey(options -> options.keyUp);
		context.getInput().holdKey(options -> options.keyDown);
		context.waitTicks(10);
		is("sneaks back", "ped:guncrouchbwd", MOVING, 1);
		context.getInput().releaseKey(options -> options.keyDown);
		context.getInput().releaseKey(InputConstants.KEY_C);
		context.waitTicks(10);
		is("stands up", "ped:idle_stance", MOVING, 0);
	}

	private void aims() {
		server.push(22, new Bits().u32(DEAGLE).u32(50));
		context.waitTicks(5);
		context.getInput().holdKey(options -> options.keyUse);
		context.waitTicks(10);
		is("aims", "ped:gun_stand", MOVING, 0);
		expect((last().keys & 128) != 0 && (last().weapon & 63) == DEAGLE, "aims with " + last());
		context.getInput().releaseKey(options -> options.keyUse);
		context.waitTicks(5);
		is("lowers the weapon", "ped:idle_stance", MOVING, 0);
	}

	/** In cuffs: no weapon, no sprint, and the way to the seat beside the driver and back. */
	private void cuffed() {
		place(1800, 270);
		server.push(88, new Bits().u8(24));
		context.waitTicks(10);
		expect(last().action == 24 && (last().weapon & 63) == 0, "cuffed: " + last());
		create(1, INFERNUS, 1804, LANE - 3, 0.7f, EAST);
		context.waitTicks(15);
		clear();
		context.getInput().pressKey(InputConstants.KEY_G);
		context.waitFor(client -> Samp.session().riding(), 200);
		Set<Integer> actions = feet().stream().map(Foot::action).collect(Collectors.toSet());
		Samp.LOG.info("gets in with {} {}", actions, clips());
		expect(actions.contains(3), "the way in is " + actions);
		expect(clips().stream().anyMatch(clip -> clip.startsWith("ped:car_")), "no clip of the door: " + clips());
		byte[] enter = server.received.getOrDefault(1026, List.of(new byte[3])).getFirst();
		expect(enter[0] == 1 && enter[2] == 1, "the message about the way in");
		clear();
		context.waitTicks(40);
		List<byte[]> seats = server.received.getOrDefault(PASSENGER, List.of());
		expect(seats.size() >= 3, "a still passenger sends " + seats.size());
		expect(!seats.isEmpty() && (seats.getLast()[3] & 255) == 0x81, "the seat of a cuffed passenger");
		context.takeScreenshot("own-passenger");
		clear();
		context.getInput().pressKey(options -> options.keySwapOffhand);
		context.waitFor(client -> !Samp.session().riding(), 200);
		context.waitTicks(6);
		is("gets out", "ped:car_getoutl_rhs", MOVING, 4);
		expect(server.received.containsKey(1154), "no message about the way out");
		context.waitTicks(50);
		expect(last().action == 24, "the cuffs are lost: " + last());
		server.push(88, new Bits().u8(0));
		context.waitTicks(10);
		is("free", "ped:idle_stance", MOVING, 0);
		remove(1);
	}

	private void thrown() {
		server.push(44, FakeServer.vector(FakeServer.vector(new Bits().u16(5).u32(CONTAINER), 1830, LANE, ROAD + 1.4f), 0, 0, 0).f32(300).u8(0)
				.u16(0xFFFF).u16(0xFFFF).u8(0));
		create(2, NRG, 1800, LANE, 0.7f, EAST);
		context.waitTicks(5);
		drive(2);
		clear();
		push(30, 0, 0);
		context.waitFor(client -> Samp.session().thrown(), 100);
		context.waitFor(client -> !Samp.session().thrown(), 300);
		Samp.LOG.info("flies off with {}", clips());
		expect(clips().stream().anyMatch(clip -> clip.startsWith("ped:ko_skid") || clip.startsWith("ped:kd_") || clip.startsWith("ped:bike_fall")),
				"no clip of the fall: " + clips());
		expect(clips().stream().anyMatch(clip -> clip.startsWith("ped:getup")), "no clip of getting up: " + clips());
		expect(feet().stream().allMatch(foot -> foot.action == 0), "a special action of the fall");
		context.waitTicks(15);
		is("on the feet", "ped:idle_stance", MOVING, 0);
	}

	private void swims() {
		server.push(12, FakeServer.vector(new Bits(), 330, -1930, 0));
		context.waitTicks(40);
		is("treads water", "ped:swim_tread", MOVING, 0);
	}
}
