package run.samp.client;

import com.mojang.blaze3d.platform.InputConstants;

import run.samp.client.world.vehicle.Motion;
import run.samp.net.raknet.Bits;

/** Planes and helicopters: engines, take-off, turns, stall, gear and the nozzles of the Hydra. The numbers come from whole flights in gta_sa.exe. */
public final class AircraftTest extends Ride {
	@Override
	void ride() {
		plane();
		helicopter();
		hydra();
		toy();
	}

	private void plane() {
		create(1, 476, 1500, LANE, 2, EAST);
		drive(1);
		context.waitTicks(20);
		float from = state(1).at().x;
		context.getInput().holdKey(options -> options.keyUp);
		context.waitTicks(100);
		State rolls = tell("300 steps", 1);
		// The original with a warm engine: 85.7 metres and 27.4 metres per second.
		expect(Math.abs(rolls.at().x - from - 85.7f) < 2 && Math.abs(rolls.speed().x - 27.4f) < 0.5f, "the run of the plane: " + (rolls.at().x - from) + " m, " + rolls);
		context.waitTicks(33);
		context.getInput().holdKeyFor(options -> options.keyJump, 25);
		State climbs = tell("climbs", 1);
		expect(climbs.at().z > ROAD + 4 && climbs.nose().z > 0.2f, "the plane does not take off: " + climbs);
		context.runOnClient(client -> {
			Samp.session().traffic().gear(true);
			Samp.session().traffic().gear(false);
		});
		context.getInput().holdKeyFor(options -> options.keyRight, 15);
		State banks = tell("banks", 1);
		expect(banks.right().z < -0.1f, "the plane does not bank to the right: " + banks);
		Bits last = new Bits(server.received.get(200).getLast());
		last.raw(57);
		expect(last.u8() == 1, "the landing gear is not in the driver packet");
		context.takeScreenshot("plane");
		context.getInput().releaseKey(options -> options.keyUp);
		remove(1);
	}

	private void helicopter() {
		create(2, 487, 1700, LANE, 1.3f, EAST);
		drive(2);
		context.getInput().holdKeyFor(options -> options.keyJump, 40);
		expect(state(2).at().z < ROAD + 1.6f, "the helicopter flies before the rotor turns: " + state(2));
		context.getInput().holdKeyFor(options -> options.keyJump, 60);
		State up = tell("up", 2);
		expect(up.at().z > ROAD + 10, "the helicopter does not rise: " + up);
		context.getInput().holdKeyFor(options -> options.keyUp, 20);
		State ahead = tell("ahead", 2);
		expect(ahead.nose().z < -0.1f && ahead.speed().x > 1, "the helicopter does not fly ahead: " + ahead);
		context.getInput().holdKeyFor(InputConstants.KEY_E, 15);
		State turned = tell("turned", 2);
		expect(turned.nose().y < -0.2f, "the rudder does not turn to the right: " + turned);
		context.waitTicks(40);
		State levels = tell("levels", 2);
		expect(levels.over().z > 0.9f, "the rotor does not level: " + levels);
		context.takeScreenshot("helicopter");
		remove(2);
	}

	private void hydra() {
		create(3, 520, 1700, LANE, 2, EAST);
		drive(3);
		context.waitTicks(20);
		float from = state(3).at().x;
		context.getInput().holdKeyFor(options -> options.keyUp, 80);
		State up = tell("hydra", 3);
		expect(up.at().z > ROAD + 5 && Math.abs(up.at().x - from) < 10, "the Hydra does not rise on its nozzles: " + up);
		// The nozzles turn only while the gear is drawn in.
		context.runOnClient(client -> {
			Samp.session().traffic().gear(true);
			Samp.session().traffic().gear(false);
		});
		context.waitTicks(30);
		context.getInput().holdKey(options -> options.keyUp);
		context.getInput().holdKeyFor(InputConstants.KEY_NUMPAD8, 60);
		State flies = tell("hydra ahead", 3);
		int nozzles = context.computeOnClient(client -> Samp.session().traffic().vehicle(3).motion().wings().nozzles());
		Samp.LOG.info("nozzles {}", nozzles);
		context.getInput().releaseKey(options -> options.keyUp);
		expect(nozzles < 3000 && flies.speed().x > 5, "the nozzles do not turn: " + nozzles + " " + flies);
		Bits last = new Bits(server.received.get(200).getLast());
		last.raw(60);
		expect((last.u32() & 0xFFFF) > 0, "the nozzles are not in the driver packet");
		remove(3);
	}

	private void toy() {
		create(4, 464, 1700, LANE, 0.5f, EAST);
		drive(4);
		context.getInput().holdKey(options -> options.keyUp);
		context.waitTicks(40);
		context.getInput().holdKeyFor(options -> options.keyJump, 20);
		State flies = tell("toy", 4);
		context.getInput().releaseKey(options -> options.keyUp);
		expect(flies.at().z > ROAD + 1 && flies.fast() > 5 && flies.fast() < 1.5f * Motion.WIRE, "the toy plane does not fly: " + flies);
		remove(4);
	}
}
