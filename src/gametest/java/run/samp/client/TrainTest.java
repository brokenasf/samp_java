package run.samp.client;

import run.samp.client.world.Traffic;
import run.samp.net.raknet.Bits;

/** A train with three carriages: pull, brakes, top speed and the way along the rails, by the formulas of CTrain::ProcessControl. */
public final class TrainTest extends Ride {
	private static final int TRAIN = 1;

	@Override
	void ride() {
		server.push(164, run.samp.net.FakeServer.vector(new Bits().u16(TRAIN).u32(537), 2555.46f, 2292.25f, 3.5f).f32(194).u8(1).u8(1).f32(1000).raw(new byte[27]).u32(-1).u32(-1));
		drive(TRAIN);
		context.getInput().holdKeyFor(options -> options.keyUp, 160);
		float fast = context.computeOnClient(client -> Samp.session().traffic().vehicle(TRAIN).motion().forward());
		// 400 steps with the pull of 0.002 * 255 / 256 among six, less 0.00025 of the speed in every step.
		double expected = 0;
		for (int i = 0; i < 480; i++) {
			expected = (expected + 0.002 * 255 / 256 * (2.5 / 3) / 6) * Math.pow(0.99975, 2.5 / 3);
		}
		Samp.LOG.info("train {} m/s, expected {}", fast, expected * 50);
		expect(Math.abs(fast - expected * 50) < 0.4, "speed of the train: " + fast + " instead of " + expected * 50);
		carriages();
		context.takeScreenshot("train");
		context.getInput().holdKeyFor(options -> options.keyDown, 20);
		float slower = context.computeOnClient(client -> Samp.session().traffic().vehicle(TRAIN).motion().forward());
		// The brakes are three times as strong as the engine.
		double brakes = 0.006 * 255 / 256 / 6 * 50 * 50;
		Samp.LOG.info("braked to {} m/s, {} m/s2", slower, fast - slower);
		expect(Math.abs(fast - slower - brakes) < 0.4, "the brakes take " + (fast - slower) + " instead of " + brakes);

		context.runOnClient(client -> Samp.session().traffic().vehicle(TRAIN).motion().run(80));
		context.waitTicks(20);
		float top = context.computeOnClient(client -> Samp.session().traffic().vehicle(TRAIN).motion().forward());
		expect(top > 48 && top < 50.1f, "the top speed is " + top);
		carriages();
		Bits last = new Bits(server.received.get(200).getLast());
		last.raw(60);
		float told = Float.intBitsToFloat(last.u32());
		expect(Math.abs(told - top / 50) < 0.03f, "the speed in the packet: " + told);
	}

	private void carriages() {
		context.runOnClient(client -> {
			Traffic traffic = Samp.session().traffic();
			for (int id = TRAIN + 1; id <= TRAIN + 3; id++) {
				double gap = traffic.vehicle(id).centre(1).distanceTo(traffic.vehicle(id - 1).centre(1));
				expect(traffic.vehicle(id).railed() && gap > 10 && gap < 25, "carriage " + id + " is " + gap + " m behind");
			}
		});
	}
}
