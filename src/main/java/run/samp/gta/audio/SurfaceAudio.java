package run.samp.gta.audio;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import run.samp.gta.map.GtaMap;

/** What the surfaces of the collision sound like: data/surfaud.dat of the game and samp/impact_sounds.txt. */
public final class SurfaceAudio {
	/** In the order of the columns of data/surfaud.dat. */
	public enum Kind {
		CONCRETE, GRASS, SAND, GRAVEL, WOOD, WATER, METAL, LONG_GRASS, TILE, NONE;

		public boolean green() {
			return this == GRASS || this == LONG_GRASS;
		}

		/** Sand, gravel and water, which sound alike under a tyre. */
		public boolean loose() {
			return this == SAND || this == GRAVEL || this == WATER;
		}
	}

	/** A row of samp/impact_sounds.txt. */
	public record Blow(int first, int last, int threshold, int hardness) {
	}

	private final List<Kind> kinds = new ArrayList<>();
	private final List<Blow> blows = new ArrayList<>();

	/** names: of the surfaces, by their numbers. */
	public SurfaceAudio(Path root, List<String> names) throws IOException {
		Map<String, Kind> found = new HashMap<>();
		for (String line : GtaMap.lines(root.resolve("data/surfaud.dat"))) {
			String[] w = line.split("\\s+");
			for (int i = 1; i < w.length; i++) {
				if (w[i].equals("1")) {
					found.put(w[0], Kind.values()[i - 1]);
				}
			}
		}
		names.forEach(name -> kinds.add(found.getOrDefault(name, Kind.NONE)));
		try (InputStream in = SurfaceAudio.class.getResourceAsStream("/samp/impact_sounds.txt")) {
			for (String line : new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\n")) {
				if (!line.isBlank() && !line.startsWith("#")) {
					String[] w = line.strip().split(" ");
					blows.add(new Blow(Integer.parseInt(w[1]), Integer.parseInt(w[2]), Integer.parseInt(w[3]), Integer.parseInt(w[4])));
				}
			}
		}
	}

	/** An unknown surface is the first one, which is concrete. */
	public Kind kind(int surface) {
		return kinds.get(surface >= 0 && surface < kinds.size() ? surface : 0);
	}

	public Blow blow(int surface) {
		return blows.get(surface >= 0 && surface < blows.size() ? surface : 0);
	}
}
