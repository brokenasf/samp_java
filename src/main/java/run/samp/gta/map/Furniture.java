package run.samp.gta.map;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Furniture of shops, houses and offices, which the game itself puts into empty rooms when the player comes in.
 * Its random choice is seeded by the place of the room, so every visit and every player gets the same; furniture.txt keeps that result.
 */
final class Furniture {
	private static final float NEAR = 1;

	private Furniture() {
	}

	/** Furniture for the rooms that this installation has where the original has them. */
	static List<GtaMap.Placement> read(GtaMap map) throws IOException {
		List<GtaMap.Placement> result = new ArrayList<>();
		int area = 0;
		boolean here = false;
		for (String line : resource()) {
			String[] f = line.split(" ");
			if (f[0].equals("#")) {
				continue;
			}
			if (f[0].equals("room")) {
				area = Integer.parseInt(f[2]);
				here = room(map, Integer.parseInt(f[1]), area, Float.parseFloat(f[3]), Float.parseFloat(f[4]), Float.parseFloat(f[5]));
				continue;
			}
			GtaMap.Model model = map.models.get(Integer.parseInt(f[0]));
			if (here && model != null) {
				result.add(new GtaMap.Placement(model, area, new Transform().angles(0, 0, Float.parseFloat(f[4]))
						.position(Float.parseFloat(f[1]), Float.parseFloat(f[2]), Float.parseFloat(f[3]))));
			}
		}
		return result;
	}

	private static boolean room(GtaMap map, int model, int area, float x, float y, float z) {
		for (GtaMap.Placement placement : map.placements) {
			Transform t = placement.transform;
			if (placement.model.id() == model && placement.area == area && Math.abs(t.x - x) < NEAR && Math.abs(t.y - y) < NEAR && Math.abs(t.z - z) < NEAR) {
				return true;
			}
		}
		return false;
	}

	private static List<String> resource() throws IOException {
		try (InputStream in = Furniture.class.getResourceAsStream("/samp/furniture.txt")) {
			return new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().toList();
		}
	}
}
