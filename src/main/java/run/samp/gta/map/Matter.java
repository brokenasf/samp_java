package run.samp.gta.map;

import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/**
 * One line of data/object.dat, read by 0x5B5360: how heavy a thing is and what a blow does to it.
 *
 * @param air      part of the speed that is left after a step
 * @param uproot   force that tears the thing out of the ground
 * @param harm     what the force of a blow is multiplied by before the thing is damaged
 * @param effect   0 nothing, 1 another look, 20 gone, 21 one after the other, 200 and 202 in pieces
 * @param kind     special collision: 1 a lamp post, 6 a swing door, 7 a locked one, 8 something hanging, 9 a ball
 * @param smash    how many times stronger the blow is that leaves only splinters
 * @param breaking speed of the pieces for a step
 * @param gun      0 bullets do not break it, 1 they do, 2 they leave splinters
 */
public record Matter(String name, double mass, double turn, double air, double elastic, double uproot, double harm, int effect, int kind, boolean explodes,
		String cloud, double smash, double[] breaking, double spread, int gun) {
	public static final int POST = 1;
	public static final int SWING = 6;
	/** Heavier things and those with a higher limit never leave their place, 0x5A2D6B and 0x863C20. */
	private static final double FIXED = 99_998;
	private static final double ROOTED = 9999;
	/** Columns without the breaking. */
	private static final int LEAST = 11;

	/** By the names of the models in small letters. */
	static Map<String, Matter> read(Path root) throws IOException {
		Map<String, Matter> all = new HashMap<>();
		for (String line : GtaMap.lines(root.resolve("data/object.dat"))) {
			if (line.startsWith("*")) {
				break;
			}
			String[] f = line.split("[\\s,]+");
			if (!line.startsWith(";") && f.length >= LEAST) {
				all.put(f[0], new Matter(f[0], number(f, 1), number(f, 2), number(f, 3), number(f, 4), number(f, 6), number(f, 7), (int) number(f, 8),
						(int) number(f, 9), number(f, 11) != 0, f.length > 16 && number(f, 12) != 0 ? f[16] : "", number(f, 17),
						new double[] {number(f, 18), number(f, 19), number(f, 20)}, number(f, 21), (int) number(f, 22)));
			}
		}
		return all;
	}

	/** Missing columns are zeros, as in the original. */
	private static double number(String[] fields, int column) {
		try {
			return column < fields.length ? Double.parseDouble(fields[column]) : 0;
		} catch (NumberFormatException broken) {
			return 0;
		}
	}

	/** A blow can move it from its place. */
	public boolean loose() {
		return mass < FIXED && uproot < ROOTED;
	}

	/** Can be pushed by a body, a bullet or a blast once nothing holds it. */
	public boolean light() {
		return mass < FIXED;
	}

	/** Breaks into pieces instead of changing its look. */
	public boolean brittle() {
		return effect >= 200;
	}
}
