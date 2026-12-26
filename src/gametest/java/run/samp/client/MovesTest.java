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

/** Climbing, the roll, the skid, tiredness and the fight stance of the own player, and what the packets tell about them. */
public final class MovesTest extends Ride {
	/** Two metres high, a fence of three metres without any thickness, and a gate of nine metres. */
	private static final int CRATE = 3798;
	private static final int FENCE = 8674;
	private static final int GATE = 971;
	private static final int DEAGLE = 24;
	private static final int MOVING = 0x80;
	private static final float SOUTH = 180;

	private List<String> names;

	private record Foot(int keys, float height, int action, int clip, int flags) {
	}

	@Override
	void ride() {
		try (InputStream in = MovesTest.class.getResourceAsStream("/samp/animations.txt")) {
			names = new String(in.readAllBytes(), StandardCharsets.US_ASCII).toLowerCase(Locale.ROOT).lines().toList();
		} catch (IOException error) {
			throw new UncheckedIOException(error);
		}
		context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_BACK));
		server.push(21, new Bits());
		object(5, CRATE, 1806, LANE, 0);
		object(6, FENCE, 1820, LANE, 1.47f);
		object(7, GATE, 1840, LANE, 4.57f);
		others();
		crate();
		fence();
		gate();
		fists();
		rolls();
		tires();
	}

	private void object(int id, int model, float x, float y, float low) {
		server.push(44, FakeServer.vector(FakeServer.vector(new Bits().u16(id).u32(model), x, y, ROAD + low), 0, 0, 0).f32(300).u8(0)
				.u16(0xFFFF).u16(0xFFFF).u8(0));
	}

	/** On the asphalt at a place of the game, turned as Minecraft counts it. */
	private void place(double x, double y, float yaw) {
		context.runOnClient(client -> {
			client.player.setPos(x, ROAD + 0.05, -y);
			client.player.setDeltaMovement(Vec3.ZERO);
			client.player.setYRot(yaw);
			client.player.setXRot(10);
		});
		context.waitTicks(12);
		server.received.clear();
	}

	private List<Foot> feet() {
		return server.received.getOrDefault(207, List.of()).stream().map(bytes -> {
			Bits in = new Bits(bytes);
			in.u8();
			in.raw(4);
			int keys = in.u16();
			in.raw(8);
			float height = in.f32();
			in.raw(16 + 3);
			int action = in.u8();
			in.raw(12 + 12 + 2);
			int animation = in.u32();
			return new Foot(keys, height, action, animation & 0xFFFF, animation >>> 24);
		}).toList();
	}

	private String name(int number) {
		return number < 1 || number > names.size() ? "none " + number : names.get(number - 1);
	}

	private Set<String> clips() {
		return feet().stream().map(foot -> name(foot.clip)).collect(Collectors.toSet());
	}

	private void is(String what, String clip) {
		Foot foot = feet().getLast();
		Samp.LOG.info("{}: {} {}", what, name(foot.clip), foot);
		expect(name(foot.clip).equals(clip) && foot.flags == MOVING, what + ": " + name(foot.clip) + " " + foot);
	}

	private Vec3 body() {
		return context.computeOnClient(client -> client.player.position());
	}

	private void crate() {
		place(1804, LANE, EAST);
		context.getInput().holdKeyFor(options -> options.keyJump, 3);
		context.waitTicks(12);
		context.takeScreenshot("moves-crate");
		context.waitTicks(25);
		Vec3 end = body();
		Samp.LOG.info("crate: {} {}", end, clips());
		expect(Math.abs(end.y - ROAD - 2) < 0.1 && end.x > 1805, "not on the crate: " + end);
		expect(clips().contains("ped:climb_stand") && !clips().contains("ped:climb_idle"), "clips of the crate: " + clips());
		expect(clips().stream().allMatch(clip -> clip.startsWith("ped:")), "strange clips " + clips());
	}

	private void fence() {
		place(1820, LANE - 0.9, SOUTH);
		context.getInput().holdKeyFor(options -> options.keyJump, 2);
		context.waitTicks(25);
		is("hangs", "ped:climb_idle");
		Vec3 hanging = body();
		expect(Math.abs(hanging.y - (ROAD + 2.95 - 2.1)) < 0.15, "hangs at " + hanging);
		context.takeScreenshot("moves-hangs");
		context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
		context.waitTicks(2);
		context.takeScreenshot("moves-hangs-eyes");
		context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_BACK));
		context.getInput().pressKey(options -> options.keySwapOffhand);
		context.waitTicks(15);
		Vec3 fallen = body();
		expect(Math.abs(fallen.y - ROAD) < 0.15 && -fallen.z < LANE, "has not let go: " + fallen);
		place(1820, LANE - 0.9, SOUTH);
		context.getInput().holdKeyFor(options -> options.keyJump, 25);
		context.waitTicks(5);
		context.takeScreenshot("moves-over");
		context.waitTicks(35);
		Vec3 end = body();
		Samp.LOG.info("fence: {} {}", end, clips());
		expect(-end.z > LANE + 0.2 && Math.abs(end.y - ROAD) < 0.15, "not over the fence: " + end);
		expect(clips().containsAll(Set.of("ped:climb_jump", "ped:climb_pull", "ped:climb_jump_b")), "clips of the fence: " + clips());
	}

	private void gate() {
		place(1840, LANE - 1, SOUTH);
		context.getInput().holdKeyFor(options -> options.keyJump, 3);
		context.waitTicks(25);
		Vec3 end = body();
		expect(clips().stream().noneMatch(clip -> clip.startsWith("ped:climb")) && Math.abs(end.y - ROAD) < 0.15, "climbs the gate: " + clips() + end);
		expect(clips().containsAll(Set.of("ped:jump_launch", "ped:jump_glide", "ped:fall_land")), "a jump on the spot: " + clips());
	}

	private void fists() {
		place(1850, LANE, EAST);
		context.getInput().holdKeyFor(options -> options.keyAttack, 2);
		context.waitTicks(16);
		is("stands after a blow", "ped:fightidle");
		context.takeScreenshot("moves-guard");
		Vec3 from = body();
		hold(options -> options.keyLeft, 10);
		expect(clips().contains("ped:fightsh_left"), "no steps aside: " + clips());
		double way = body().distanceTo(from);
		Samp.LOG.info("steps aside by {}", way);
		expect(way > 0.8 && way < 1.5, "steps aside by " + way);
		context.waitTicks(45);
		is("the stance is over", "ped:idle_stance");
		context.getInput().holdKey(options -> options.keyUse);
		context.getInput().holdKey(options -> options.keyJump);
		context.waitTicks(10);
		is("blocks", "ped:fighta_block");
		expect((feet().getLast().keys & 160) == 160, "keys of the block " + feet().getLast());
		expect(Math.abs(body().y - ROAD) < 0.1, "jumps instead of a block");
		context.takeScreenshot("moves-block");
		context.getInput().releaseKey(options -> options.keyJump);
		context.getInput().releaseKey(options -> options.keyUse);
		context.waitTicks(50);
	}

	private void rolls() {
		server.push(22, new Bits().u32(DEAGLE).u32(50));
		place(1850, LANE, EAST);
		context.getInput().holdKey(options -> options.keyUse);
		context.getInput().holdKey(InputConstants.KEY_C);
		context.waitTicks(12);
		Vec3 from = body();
		context.getInput().holdKeyFor(options -> options.keyLeft, 3);
		context.waitTicks(5);
		is("rolls", "ped:crouch_roll_l");
		expect(feet().getLast().action == 1, "a roll without the crouch");
		context.takeScreenshot("moves-roll");
		context.waitTicks(18);
		Vec3 end = body();
		Samp.LOG.info("rolls from {} to {}", from, end);
		// The clip goes from 0.05 to 2.80 metres.
		expect(Math.abs(end.distanceTo(from) - 2.75) < 0.1 && end.z < from.z, "rolls by " + end.subtract(from));
		context.getInput().releaseKey(InputConstants.KEY_C);
		context.getInput().releaseKey(options -> options.keyUse);
		server.push(21, new Bits());
		context.waitTicks(8);
	}

	private void tires() {
		place(1850, LANE - 6, EAST);
		context.getInput().holdKey(options -> options.keyUp);
		context.getInput().holdKey(InputConstants.KEY_LSHIFT);
		context.waitTicks(25);
		is("sprints", "ped:sprint_civi");
		release();
		context.waitTicks(4);
		expect(feet().getLast().clip == names.indexOf("ped:run_stop") + 1 || feet().getLast().clip == names.indexOf("ped:run_stopr") + 1,
				"no skid: " + name(feet().getLast().clip));
		context.takeScreenshot("moves-skid");
		context.waitTicks(25);
		is("stands", "ped:idle_stance");
		context.runOnClient(client -> Samp.session().body().drain(1));
		context.getInput().holdKey(options -> options.keyUp);
		context.getInput().holdKey(InputConstants.KEY_LSHIFT);
		context.waitTicks(45);
		double from = body().x;
		context.waitTicks(20);
		double speed = body().x - from;
		Samp.LOG.info("out of breath at {} m/s", speed);
		expect(speed > 4 && speed < 7.5, "still sprints at " + speed);
		expect((feet().getLast().keys & 8) != 0, "the key of the sprint is hidden");
		release();
		context.waitTicks(12);
		// The number is that of the first library with a clip of this name.
		is("is tired", "fat:idle_tired");
		context.takeScreenshot("moves-tired");
		context.waitTicks(130);
		is("has got the breath back", "ped:idle_stance");
	}

	private void release() {
		context.getInput().releaseKey(InputConstants.KEY_LSHIFT);
		context.getInput().releaseKey(options -> options.keyUp);
	}

	/** Others whose packets name these clips. */
	private void others() {
		String[] clips = {"ped:climb_idle", "ped:fightidle", "ped:crouch_roll_l", "ped:idle_tired", "ped:fighta_block", "ped:run_stop"};
		place(1790, LANE - 5, SOUTH);
		for (int i = 0; i < clips.length; i++) {
			int id = 40 + i;
			float x = 1786 + i * 1.6f;
			server.push(137, new Bits().u16(id).u32(-1).u8(0).string8("Mover_" + i));
			server.push(32, FakeServer.vector(new Bits().u16(id).u8(255).u32(0), x, LANE, ROAD + 1).f32(180).u32(-1).u8(4).raw(new byte[22]));
			context.waitTicks(2);
			Bits out = FakeServer.vector(new Bits().u8(207).u16(id).bit(false).bit(false).u16(0), x, LANE, ROAD + 1);
			out.bit(false).bit(false).bit(false).bit(true).u16(0).u16(0).u16(65535).u8(0xF7).u8(0).u8(i == 2 ? 1 : 0).f32(0).bit(false)
					.bit(true).u32(names.indexOf(clips[i]) + 1 | 4 << 16 | 1 << 31);
			server.packet(out);
		}
		context.waitTicks(25);
		context.takeScreenshot("moves-others");
	}
}
