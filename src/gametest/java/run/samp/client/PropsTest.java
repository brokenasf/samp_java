package run.samp.client;

import org.jspecify.annotations.Nullable;

import run.samp.net.FakeServer;
import run.samp.net.raknet.Bits;

/** Lamp posts, fences and boxes in the way of vehicles, a rider thrown off a bike, and vehicles at rest. */
public final class PropsTest extends Ride {
	private static final int INFERNUS = 411;
	private static final int NRG = 522;
	private static final int SPEEDER = 452;
	private static final int LAMP = 1226;
	private static final int FENCE = 1411;
	private static final int CRATE = 1224;
	private static final int WOOD = 1418;
	private static final int HYDRANT = 1211;
	private static final int BOLLARD = 1215;
	private static final int CONTAINER = 2934;
	private static final int STANDS = 0;
	private static final int LIES = 2;
	private static final int GONE = 3;

	@Override
	void ride() {
		context.runOnClient(client -> client.gui.hud.getChat().clearMessages(true));
		rest();
		lamp();
		fences();
		crate();
		hydrant();
		bollard();
		wall();
		slope();
	}

	private void object(int id, int model, float x, float y, float low, float turn) {
		server.push(44, FakeServer.vector(FakeServer.vector(new Bits().u16(id).u32(model), x, y, ROAD + low), 0, 0, turn).f32(300).u8(0)
				.u16(0xFFFF).u16(0xFFFF).u8(0));
	}

	private void destroy(int id) {
		server.push(47, new Bits().u16(id));
		context.waitTicks(3);
	}

	private float @Nullable [] prop(int model, float x, float y) {
		float[] now = context.computeOnClient(client -> Samp.session().props().state(model, x, y));
		Samp.LOG.info("prop {}: {}", model, java.util.Arrays.toString(now));
		return now;
	}

	private int stage(int model, float x, float y) {
		float[] now = prop(model, x, y);
		return now == null ? -1 : (int) now[0];
	}

	private void look(float x, float y, float z, float toX, float toY, float toZ) {
		server.push(157, FakeServer.vector(new Bits(), x, y, z));
		server.push(158, FakeServer.vector(new Bits(), toX, toY, toZ).u8(2));
	}

	/** An empty car in the air, a boat on the sea, a car on the road. */
	private void rest() {
		create(1, INFERNUS, 1800, LANE, 3.7f, EAST);
		create(2, INFERNUS, 1800, LANE + 8, 0.7f, EAST);
		create(3, SPEEDER, 1800, LANE - 1000, -ROAD + 0.5f, EAST);
		context.waitTicks(90);
		float road = context.computeOnClient(client -> Samp.session().traffic().vehicle(2).type.ride);
		State fell = tell("fell", 1);
		State stood = tell("stood", 2);
		expect(Math.abs(fell.at().z - ROAD - road) < 0.12f && fell.over().z > 0.98f, "the empty car has not come down: " + fell);
		expect(Math.abs(stood.at().z - ROAD - road) < 0.12f, "the car does not stand: " + stood + " " + road);
		drive(3);
		context.waitTicks(40);
		State boat = tell("floats", 3);
		expect(boat.at().z > -0.8f && boat.at().z < 1.5f && boat.over().z > 0.9f, "the boat does not float: " + boat);
		for (int id = 1; id <= 3; id++) {
			remove(id);
		}
	}

	private void lamp() {
		object(1, LAMP, 1830, LANE, 3.87f, 0);
		create(1, INFERNUS, 1826, LANE, 0.7f, EAST);
		drive(1);
		push(3.5f, 0, 0);
		context.waitTicks(40);
		State slow = tell("slowly", 1);
		expect(stage(LAMP, 1830, LANE) == STANDS, "a slow car has felled the lamp post");
		expect(slow.at().x > 1826.3f && slow.at().x < 1829, "the car went through the lamp post: " + slow);
		remove(1);
		create(1, INFERNUS, 1790, LANE, 0.7f, EAST);
		drive(1);
		look(1822, LANE - 12, ROAD + 4, 1833, LANE, ROAD + 2);
		context.waitTicks(3);
		server.received.clear();
		push(30, 0, 0);
		float before = 30;
		for (int i = 0; i < 60 && state(1).at().x < 1828; i++) {
			before = state(1).speed().x;
			context.waitTicks(1);
		}
		context.waitTicks(4);
		State after = tell("through the lamp", 1);
		context.takeScreenshot("lamp-falls");
		expect(after.speed().x > 5 && after.speed().x < before - 1, "the lamp post has not slowed the car from " + before + ": " + after);
		expect(prop(LAMP, 1830, LANE)[0] != STANDS, "the lamp post stands");
		context.waitTicks(80);
		float[] down = prop(LAMP, 1830, LANE);
		expect(down[0] == LIES && Math.abs(down[4]) < 0.5f, "the lamp post does not lie: " + java.util.Arrays.toString(down));
		context.takeScreenshot("lamp-lies");
		double free = context.computeOnClient(client -> Samp.session().free(1825, LANE, ROAD + 2, 1835, LANE, ROAD + 2));
		expect(free == 1, "something still stands in the place of the lamp post: " + free);
		remove(1);
		destroy(1);
	}

	private void fences() {
		object(2, FENCE, 1830, LANE, 1.61f, 90);
		create(1, INFERNUS, 1795, LANE, 0.7f, EAST);
		drive(1);
		look(1824, LANE - 9, ROAD + 3, 1834, LANE, ROAD + 1);
		context.waitTicks(20);
		context.takeScreenshot("fence-stands");
		push(28, 0, 0);
		for (int i = 0; i < 60 && state(1).at().x < 1830; i++) {
			context.waitTicks(1);
		}
		context.waitTicks(3);
		context.takeScreenshot("fence-breaks");
		context.waitTicks(15);
		tell("through the fence", 1);
		expect(stage(FENCE, 1830, LANE) == GONE, "the fence is whole");
		context.takeScreenshot("fence-broken");
		remove(1);
		destroy(2);
	}

	/** Slow blows crack a wooden fence, the game counts them together; a fast car breaks a crate. */
	private void crate() {
		object(3, WOOD, 1830, LANE, 1.2f, 90);
		look(1833.5f, LANE - 1.5f, ROAD + 1.6f, 1830, LANE, ROAD + 1);
		create(1, INFERNUS, 1826.5f, LANE, 0.7f, EAST);
		drive(1);
		int first = 0;
		for (int i = 0; i < 3; i++) {
			context.runOnClient(client -> Samp.session().traffic().vehicle(1).motion().place(new float[] {1826.5f, LANE, ROAD + 0.75f}));
			context.waitTicks(2);
			push(5, 0, 0);
			context.waitTicks(12);
			first = i == 0 ? cracks() : first;
		}
		int later = cracks();
		Samp.LOG.info("cracks {} then {}", first, later);
		context.takeScreenshot("fence-cracks");
		expect(stage(WOOD, 1830, LANE) == STANDS && first >= 0 && later > first, "the cracks do not grow: " + first + " " + later);
		remove(1);
		destroy(3);
		object(3, CRATE, 1830, LANE, 0.61f, 0);
		look(1824, LANE - 7, ROAD + 2.5f, 1831, LANE, ROAD + 0.8f);
		create(1, INFERNUS, 1815, LANE, 0.7f, EAST);
		drive(1);
		push(26, 0, 0);
		context.waitTicks(16);
		context.takeScreenshot("crate-breaks");
		expect(stage(CRATE, 1830, LANE) == GONE, "the crate is whole");
		remove(1);
		destroy(3);
	}

	private int cracks() {
		return context.computeOnClient(client -> Samp.session().props().crack(WOOD, 1830, LANE));
	}

	private void hydrant() {
		object(4, HYDRANT, 1830, LANE, 0.61f, 0);
		create(1, INFERNUS, 1816, LANE, 0.7f, EAST);
		drive(1);
		look(1826, LANE - 7, ROAD + 2, 1831, LANE, ROAD + 1);
		push(26, 0, 0);
		context.waitTicks(30);
		expect(prop(HYDRANT, 1830, LANE)[0] != STANDS, "the hydrant stands");
		context.takeScreenshot("hydrant");
		remove(1);
		destroy(4);
	}

	/** A thing of the map: it leaves the world, and a removed building does not come back. */
	private void bollard() {
		float x = 1980.9f;
		float y = -2413.9f;
		create(1, INFERNUS, x, y + 14, 0.9f, 180);
		drive(1);
		push(0, -20, 0);
		look(x + 5, y + 5, ROAD + 3, x, y, ROAD + 0.5f);
		context.waitTicks(25);
		tell("at the bollard", 1);
		int stage = stage(BOLLARD, x, y);
		context.takeScreenshot("bollard");
		expect(stage != STANDS, "the bollard of the map stands");
		server.push(43, FakeServer.vector(new Bits().u32(BOLLARD), x, y, 13.1f).f32(2));
		context.waitTicks(5);
		expect(context.computeOnClient(client -> Samp.session().props().knocked()) == 0, "the removed bollard is still there");
		remove(1);
		server.push(162, new Bits());
	}

	/** Head on into a container: the rider flies off, gets up and lifts the bike. */
	private void wall() {
		object(5, CONTAINER, 1830, LANE, 1.4f, 0);
		create(1, NRG, 1800, LANE, 0.7f, EAST);
		drive(1);
		look(1818, LANE - 9, ROAD + 3, 1826, LANE, ROAD + 0.5f);
		context.waitTicks(3);
		server.received.clear();
		push(30, 0, 0);
		context.waitFor(client -> !Samp.session().riding(), 100);
		context.waitTicks(8);
		context.takeScreenshot("thrown");
		expect(server.received.containsKey(207) && !server.received.containsKey(1154), "wrong packets of a thrown rider: " + server.received.keySet());
		context.waitTicks(22);
		context.takeScreenshot("lies");
		context.waitFor(client -> !Samp.session().thrown(), 200);
		context.waitTicks(60);
		State bike = tell("the bike", 1);
		context.takeScreenshot("bike-lies");
		expect(bike.over().z < 0.6f && Math.abs(bike.nose().z) < 0.6f, "the bike does not lie: " + bike);
		context.waitTicks(20);
		expect(state(1).at().distance(bike.at()) < 0.3f, "the lying bike moves");
		server.push(162, new Bits());
		context.runOnClient(client -> client.player.setPos(state(client, 1).add(0, 0, 1.5)));
		context.getInput().pressKey(options -> options.keySwapOffhand);
		context.waitTicks(25);
		context.takeScreenshot("bike-lifted");
		context.waitFor(client -> Samp.session().riding(), 200);
		context.waitTicks(10);
		State up = tell("mounted", 1);
		expect(up.over().z > 0.95f, "the bike has not been picked up: " + up);
		context.takeScreenshot("bike-mounted");
		remove(1);
		destroy(5);
	}

	private static net.minecraft.world.phys.Vec3 state(net.minecraft.client.Minecraft client, int id) {
		return Samp.session().traffic().vehicle(id).centre(1);
	}

	/** Aslant along a wall with speed left: the ground takes health by the rule of the game. */
	private void slope() {
		object(5, CONTAINER, 1840, LANE, 1.4f, 45);
		create(2, NRG, 1790, LANE - 2, 0.7f, EAST);
		drive(2);
		float whole = context.computeOnClient(client -> Samp.session().health());
		push(48, 0, 0);
		context.waitFor(client -> !Samp.session().riding(), 100);
		context.waitFor(client -> !Samp.session().thrown(), 300);
		float left = context.computeOnClient(client -> Samp.session().health());
		Samp.LOG.info("health {} -> {}", whole, left);
		expect(left < whole && left > 0, "the fall at speed takes no health: " + whole + " " + left);
		tell("the other bike", 2);
		remove(2);
		destroy(5);
	}
}
