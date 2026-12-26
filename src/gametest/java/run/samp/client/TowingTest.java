package run.samp.client;

import run.samp.net.raknet.Bits;

/** A truck with a trailer, its swing and its fold, a car on a tow truck, and a tractor with its trailer. */
public final class TowingTest extends Ride {
	@Override
	void ride() {
		truck();
		tow();
		tractor();
	}

	/** Metres between the bar of the vehicle ahead and the hitch of the one behind. */
	private float gap(int ahead, int behind, float lowered) {
		return context.computeOnClient(client -> {
			var traffic = Samp.session().traffic();
			var one = traffic.vehicle(ahead).motion();
			var two = traffic.vehicle(behind).motion();
			for (float reach = 0; reach < 20; reach += 0.05f) {
				if (one.near(two, reach, lowered)) {
					return reach;
				}
			}
			return 20f;
		});
	}

	private boolean hitched(int ahead) {
		return context.computeOnClient(client -> Samp.session().traffic().vehicle(ahead).trailer() != null);
	}

	private void truck() {
		create(1, 403, 1700, LANE, 1.7f, EAST);
		drive(1);
		context.getInput().holdKeyFor(options -> options.keyUp, 60);
		float alone = state(1).fast();
		remove(1);
		create(1, 403, 1700, LANE, 1.7f, EAST);
		create(2, 435, 1690, LANE, 1.7f, EAST);
		context.waitTicks(10);
		State stands = tell("the trailer on its legs", 2);
		expect(Math.abs(stands.nose().z) < 0.06f, "the trailer does not stand level: " + stands);
		server.push(148, new Bits().u16(2).u16(1));
		drive(1);
		context.waitTicks(10);
		expect(hitched(1) && gap(1, 2, 0) < 0.3f, "the trailer is " + gap(1, 2, 0) + " m from the hook");
		server.received.clear();
		context.getInput().holdKeyFor(options -> options.keyUp, 60);
		float loaded = state(1).fast();
		Samp.LOG.info("the truck reaches {} m/s alone, {} with the trailer", alone, loaded);
		expect(loaded < alone * 0.85f && loaded > alone * 0.3f, "the trailer weighs nothing: " + alone + " " + loaded);
		expect(server.received.containsKey(210), "the trailer was not reported");
		context.getInput().holdKey(options -> options.keyUp);
		float widest = 0;
		float worst = 0;
		context.getInput().holdKey(options -> options.keyRight);
		for (int i = 0; i < 50; i++) {
			context.waitTicks(1);
			widest = Math.max(widest, (float) Math.acos(Math.clamp(state(1).nose().dot(state(2).nose()), -1, 1)));
			worst = Math.max(worst, gap(1, 2, 0));
		}
		context.takeScreenshot("trailer");
		context.getInput().releaseKey(options -> options.keyRight);
		context.getInput().releaseKey(options -> options.keyUp);
		Samp.LOG.info("the trailer swings {} rad, the hitch opens {} m", widest, worst);
		expect(widest > 0.1f && widest < 1.8f, "the trailer swings by " + widest);
		expect(worst < 0.5f, "the hitch opens by " + worst);
		remove(1);
		remove(2);

		// Backwards from a straight line with the wheel turned the trailer folds until the hitch breaks.
		create(1, 403, 1750, LANE, 1.7f, EAST);
		create(2, 435, 1740, LANE, 1.7f, EAST);
		server.push(148, new Bits().u16(2).u16(1));
		drive(1);
		context.waitTicks(20);
		context.getInput().holdKey(options -> options.keyRight);
		int ticks = 0;
		float folded = 0;
		context.getInput().holdKey(options -> options.keyDown);
		while (ticks++ < 240 && hitched(1)) {
			context.waitTicks(1);
			folded = Math.max(folded, (float) Math.acos(Math.clamp(state(1).nose().dot(state(2).nose()), -1, 1)));
		}
		context.getInput().releaseKey(options -> options.keyDown);
		context.getInput().releaseKey(options -> options.keyRight);
		Samp.LOG.info("backwards for {} ticks, folded to {} rad, hitched {}", ticks, folded, hitched(1));
		context.takeScreenshot("folded");
		expect(folded > 0.8f && ticks > 40, "the truck folds in " + ticks + " ticks to " + folded);
		remove(1);
		remove(2);
	}

	private void tow() {
		create(3, 525, 1700, LANE, 0.9f, EAST);
		create(4, 411, 1693, LANE, 0.8f, EAST);
		drive(3);
		context.waitTicks(5);
		context.runOnClient(client -> {
			var traffic = Samp.session().traffic();
			for (int i = 0; i < 30; i++) {
				traffic.arm(-1);
			}
			traffic.horn(true);
			traffic.horn(false);
			for (int i = 0; i < 30; i++) {
				traffic.arm(1);
			}
		});
		expect(hitched(3), "the car is not on the hook, " + gap(3, 4, 1) + " m away");
		context.waitTicks(20);
		State hangs = tell("hangs", 4);
		expect(hangs.nose().z > 0.03f, "the car is not lifted: " + hangs);
		context.getInput().holdKeyFor(options -> options.keyUp, 60);
		context.takeScreenshot("tow");
		tell("tow truck", 3);
		State towed = tell("towed", 4);
		expect(hitched(3) && towed.speed().x > 4 && gap(3, 4, 0) < 0.5f, "the car is not towed: " + gap(3, 4, 0) + " " + towed);
		remove(3);
		remove(4);
	}

	private void tractor() {
		create(5, 531, 1700, LANE, 0.8f, EAST);
		create(6, 610, 1696, LANE, 0.5f, EAST);
		server.push(148, new Bits().u16(6).u16(5));
		drive(5);
		context.getInput().holdKeyFor(options -> options.keyUp, 60);
		State behind = tell("farm trailer", 6);
		expect(hitched(5) && behind.speed().x > 3 && gap(5, 6, 0) < 0.5f, "the tractor does not pull: " + gap(5, 6, 0) + " " + behind);
		remove(5);
		remove(6);
	}
}
