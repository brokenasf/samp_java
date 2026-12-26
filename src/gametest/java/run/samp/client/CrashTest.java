package run.samp.client;

import org.joml.Vector3f;

import run.samp.net.FakeServer;
import run.samp.net.raknet.Bits;

/** Cars and bikes in the air, on their roofs, against walls and against each other. */
public final class CrashTest extends Ride {
	private static final int CONTAINER = 2934;
	private static final int INFERNUS = 411;
	private static final int NRG = 522;

	@Override
	void ride() {
		fall(INFERNUS, 1);
		fall(NRG, 2);
		turning();
		roof();
		wall();
		pushing();
	}

	/** From twenty metres with a speed ahead: the way of a stone, then on the wheels. */
	private void fall(int model, int id) {
		create(id, model, 1800, LANE, 1, EAST);
		drive(id);
		server.push(159, FakeServer.vector(new Bits().u16(id), 1800, LANE, ROAD + 20));
		push(20, 0, 0);
		context.waitTicks(3);
		State start = tell("falls", id);
		context.waitTicks(15);
		State later = tell("falls still", id);
		float pulls = (start.speed().z - later.speed().z) / 0.75f;
		expect(Math.abs(pulls - 19.4f) < 1, "gravity of " + model + ": " + pulls);
		expect(Math.abs(later.nose().z - start.nose().z) < 0.05f && later.speed().x > 18, model + " does not fly on: " + later);
		context.waitTicks(80);
		State down = tell("down", id);
		expect(down.over().z > 0.98f && down.wheels() == 4 && Math.abs(down.speed().z) < 0.2f, model + " has not landed: " + down);
		expect(down.health() < 1000, "the landing hurts nothing: " + down.health());
		remove(id);
	}

	/** The stick turns a car in the air only without gas. */
	private void turning() {
		create(3, INFERNUS, 1800, LANE, 1, EAST);
		drive(3);
		server.push(159, FakeServer.vector(new Bits().u16(3), 1800, LANE, ROAD + 40));
		context.waitTicks(3);
		hold(options -> options.keyRight, 15);
		State now = tell("rolls", 3);
		expect(now.right().z < -0.1f, "the car does not roll to the right: " + now);
		remove(3);
	}

	private void roof() {
		create(4, INFERNUS, 1800, LANE, 1, EAST);
		drive(4);
		context.runOnClient(client -> {
			var motion = Samp.session().traffic().vehicle(4).motion();
			motion.place(new float[] {1800, LANE, ROAD + 2});
			motion.turn.rotateY((float) Math.PI);
			motion.rest();
		});
		context.waitTicks(80);
		State before = tell("on the roof", 4);
		context.waitTicks(20);
		State after = state(4);
		expect(after.over().z < -0.9f, "the car does not stay on its roof: " + after);
		expect(before.at().distance(after.at()) < 0.05f, "the car on its roof moves: " + before + " " + after);
		context.takeScreenshot("roof");
		remove(4);
	}

	private void wall() {
		server.push(44, FakeServer.vector(FakeServer.vector(new Bits().u16(5).u32(CONTAINER), 1840, LANE, ROAD + 1.4f), 0, 0, 0).f32(300).u8(0)
				.u16(0xFFFF).u16(0xFFFF).u8(0));
		create(5, INFERNUS, 1800, LANE, 0.8f, EAST);
		drive(5);
		server.received.clear();
		push(30, 0, 0);
		context.waitTicks(50);
		context.takeScreenshot("wall");
		State after = tell("against the wall", 5);
		expect(after.at().x > 1825 && after.at().x < 1839 && after.speed().x < 3, "the wall does not stop the car: " + after);
		expect(after.health() < 900 && after.health() > 500, "health after the wall: " + after.health());
		expect(server.received.containsKey(1106), "the damage was not reported");
		hold(options -> options.keyUp, 40);
		State before = state(5);
		context.waitTicks(20);
		expect(before.at().distance(state(5).at()) < 0.1f, "the car shakes at the wall: " + before + " " + state(5));
		remove(5);
		server.push(47, new Bits().u16(5));
		context.waitTicks(5);
	}

	/** Both cars weigh the same: the one that is hit takes over about half of the speed. */
	private void pushing() {
		create(7, INFERNUS, 1840, LANE, 0.8f, EAST);
		create(6, INFERNUS, 1820, LANE, 0.8f, EAST);
		drive(6);
		server.received.clear();
		push(20, 0, 0);
		float most = 0;
		for (int i = 0; i < 40; i++) {
			context.waitTicks(1);
			most = Math.max(most, state(7).speed().x);
		}
		State own = tell("has hit", 6);
		State other = tell("was hit", 7);
		expect(most > 6 && most < 14, "speed of the car that was hit: " + most);
		expect(other.at().x > 1841 && other.at().x - own.at().x > 4, "the cars are not apart: " + own.at().x + " " + other.at().x);
		expect(server.received.containsKey(209), "the pushed car was not reported");
		expect(other.over().z > 0.95f && new Vector3f(other.nose()).dot(1, 0, 0) > 0.8f, "the pushed car lies about: " + other);
		remove(6);
		remove(7);
	}
}
