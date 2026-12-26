package run.samp.gta.map;

import java.util.Arrays;

import run.samp.gta.model.Mesh;

/** A plain white cube of one metre around the origin: the pieces of broken things, coloured and scaled where they are drawn. */
public final class Chip {
	private static final String NAME = "!chip";
	public static final GtaMap.Model MODEL = new GtaMap.Model(-1, NAME, "", 100, 0, false, 0, 0, null);

	private Chip() {
	}

	static boolean is(GtaMap.Model model) {
		return model.name().equals(NAME);
	}

	static Mesh mesh() {
		Mesh mesh = new Mesh();
		mesh.positions = new float[6 * 4 * 3];
		mesh.normals = new float[mesh.positions.length];
		mesh.coords = new float[6 * 4 * 2];
		mesh.colours = new byte[6 * 4 * 4];
		Arrays.fill(mesh.colours, (byte) -1);
		mesh.indices = new int[6 * 6];
		for (int side = 0; side < 6; side++) {
			int axis = side / 2;
			float way = side % 2 == 0 ? 0.5f : -0.5f;
			for (int corner = 0; corner < 4; corner++) {
				int at = (side * 4 + corner) * 3;
				mesh.positions[at + axis] = way;
				// Seen from outside the corners go round to the left.
				mesh.positions[at + (axis + 1) % 3] = (corner == 1 || corner == 2 ? 1 : -1) * way;
				mesh.positions[at + (axis + 2) % 3] = corner > 1 ? 0.5f : -0.5f;
				mesh.normals[at + axis] = 2 * way;
			}
			int[] order = {0, 1, 2, 0, 2, 3};
			for (int i = 0; i < 6; i++) {
				mesh.indices[side * 6 + i] = side * 4 + order[i];
			}
		}
		mesh.parts.add(new Mesh.Part(0, new Mesh.Material(null, 255, 255, 255, 255), 0, mesh.indices.length));
		mesh.radius = 0.87f;
		return mesh;
	}
}
