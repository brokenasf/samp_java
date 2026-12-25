package run.samp.gta.model;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Hides the facets of a model lit by the frame: smooth normals, and for vehicles four curved triangles in place of each. */
final class Smoothing {
	/** Facets that meet at a larger angle keep a sharp edge. */
	private static final float CREASE = (float) Math.cos(Math.toRadians(42));
	private static final float SAME = 0.999f;
	/** Heavier vehicles are smooth enough. */
	private static final int MOST_TRIANGLES = 16_000;
	/** A bulge larger than this share of the edge would be a fault of the model. */
	private static final float BULGE = 0.12f;

	private record Facet(float x, float y, float z, float weight) {
	}

	private record Ends(long low, long high) {
	}

	/** An edge of the surface with the normals of the first triangle at its ends. */
	private static final class Edge {
		final float[] low;
		final float[] high;
		int triangles;
		boolean smooth = true;

		Edge(float[] low, float[] high) {
			this.low = low;
			this.high = high;
		}
	}

	private final Mesh mesh;
	private int count;

	private Smoothing(Mesh mesh) {
		this.mesh = mesh;
		count = mesh.positions.length / 3;
	}

	static void apply(Mesh mesh) {
		boolean lit = false;
		for (float normal : mesh.normals) {
			lit |= normal != 0;
		}
		if (lit) {
			Smoothing work = new Smoothing(mesh);
			work.complete();
			work.facets();
			if (mesh.shiny && mesh.indices.length / 3 <= MOST_TRIANGLES) {
				work.round();
			}
		}
	}

	// ---------- normals ----------

	/** Corners without a normal get the one of their facet and a vertex of their own. */
	private void complete() {
		int missing = 0;
		for (int index : mesh.indices) {
			missing += Float.isNaN(mesh.normals[index * 3]) ? 1 : 0;
		}
		if (missing > 0) {
			grow(missing);
			for (int t = 0; t < mesh.indices.length; t += 3) {
				float[] facet = null;
				for (int k = t; k < t + 3; k++) {
					int from = mesh.indices[k];
					if (Float.isNaN(mesh.normals[from * 3])) {
						facet = facet == null ? facet(t) : facet;
						System.arraycopy(mesh.positions, from * 3, mesh.positions, count * 3, 3);
						System.arraycopy(mesh.coords, from * 2, mesh.coords, count * 2, 2);
						System.arraycopy(mesh.colours, from * 4, mesh.colours, count * 4, 4);
						System.arraycopy(facet, 0, mesh.normals, count * 3, 3);
						mesh.indices[k] = count++;
					}
				}
			}
		}
		for (int i = 0; i < mesh.normals.length; i += 3) {
			if (Float.isNaN(mesh.normals[i])) {
				Arrays.fill(mesh.normals, i, i + 3, 0);
			}
			normalize(mesh.normals, i);
		}
	}

	/** Facets with their own flat normals are averaged with the neighbours; normals smoothed by the author stay. */
	private void facets() {
		int[] indices = mesh.indices;
		float[] normals = mesh.normals;
		boolean[] flat = new boolean[indices.length / 3];
		Map<Long, List<Facet>> around = new HashMap<>();
		for (int t = 0; t < indices.length; t += 3) {
			int a = indices[t] * 3;
			float[] face = facet(t);
			if (Math.abs(dot(face, 0, normals, a)) < SAME || dot(normals, a, normals, indices[t + 1] * 3) < SAME
					|| dot(normals, a, normals, indices[t + 2] * 3) < SAME) {
				continue;
			}
			flat[t / 3] = true;
			for (int k = 0; k < 3; k++) {
				around.computeIfAbsent(place(indices[t + k]), key -> new ArrayList<>(6))
						.add(new Facet(normals[a], normals[a + 1], normals[a + 2], angle(indices[t + k], indices[t + (k + 1) % 3], indices[t + (k + 2) % 3])));
			}
		}
		float[] result = normals.clone();
		for (int t = 0; t < indices.length; t += 3) {
			if (!flat[t / 3]) {
				continue;
			}
			for (int k = t; k < t + 3; k++) {
				int at = indices[k] * 3;
				float[] sum = new float[3];
				for (Facet facet : around.get(place(indices[k]))) {
					if (facet.x * normals[at] + facet.y * normals[at + 1] + facet.z * normals[at + 2] > CREASE) {
						sum[0] += facet.x * facet.weight;
						sum[1] += facet.y * facet.weight;
						sum[2] += facet.z * facet.weight;
					}
				}
				if (normalize(sum, 0)) {
					System.arraycopy(sum, 0, result, at, 3);
				}
			}
		}
		mesh.normals = result;
	}

	// ---------- shape ----------

	/**
	 * Splits every triangle at the middles of its edges. The middle of a smooth edge moves to the curve its normals describe (PN triangles);
	 * borders and creases stay straight, so no gaps open there.
	 */
	private void round() {
		int[] indices = mesh.indices;
		Map<Ends, Edge> edges = new HashMap<>(indices.length);
		for (int t = 0; t < indices.length; t += 3) {
			for (int k = 0; k < 3; k++) {
				int a = indices[t + k];
				int b = indices[t + (k + 1) % 3];
				boolean turned = place(a) > place(b);
				float[] low = normal(turned ? b : a);
				float[] high = normal(turned ? a : b);
				Edge edge = edges.computeIfAbsent(ends(a, b), key -> new Edge(low, high));
				edge.triangles++;
				edge.smooth &= dot(edge.low, 0, low, 0) > 0.98f && dot(edge.high, 0, high, 0) > 0.98f;
			}
		}
		Map<Long, Integer> middles = new HashMap<>(indices.length);
		int first = count;
		int[] split = new int[indices.length];
		for (int t = 0; t < indices.length; t += 3) {
			for (int k = 0; k < 3; k++) {
				int a = indices[t + k];
				int b = indices[t + (k + 1) % 3];
				long key = (long) Math.min(a, b) << 32 | Math.max(a, b);
				Integer middle = middles.putIfAbsent(key, count);
				split[t + k] = middle == null ? count++ : middle;
			}
		}
		int added = count - first;
		count = first;
		grow(added);
		count = first + added;
		for (Map.Entry<Long, Integer> entry : middles.entrySet()) {
			int a = (int) (entry.getKey() >> 32);
			int b = entry.getKey().intValue();
			middle(a, b, entry.getValue(), edges.get(ends(a, b)));
		}
		int[] result = new int[indices.length * 4];
		int next = 0;
		for (int i = 0; i < mesh.parts.size(); i++) {
			Mesh.Part part = mesh.parts.get(i);
			int start = next;
			for (int t = part.first(); t < part.first() + part.count(); t += 3) {
				int[] corners = {indices[t], split[t], split[t + 2], split[t], indices[t + 1], split[t + 1],
						split[t + 2], split[t + 1], indices[t + 2], split[t], split[t + 1], split[t + 2]};
				System.arraycopy(corners, 0, result, next, corners.length);
				next += corners.length;
			}
			mesh.parts.set(i, new Mesh.Part(part.slot(), part.material(), start, next - start));
		}
		mesh.indices = Arrays.copyOf(result, next);
	}

	private void middle(int a, int b, int to, Edge edge) {
		float[] p = mesh.positions;
		for (int c = 0; c < 2; c++) {
			mesh.coords[to * 2 + c] = (mesh.coords[a * 2 + c] + mesh.coords[b * 2 + c]) / 2;
		}
		for (int c = 0; c < 4; c++) {
			mesh.colours[to * 4 + c] = (byte) (((mesh.colours[a * 4 + c] & 255) + (mesh.colours[b * 4 + c] & 255)) / 2);
		}
		for (int c = 0; c < 3; c++) {
			p[to * 3 + c] = (p[a * 3 + c] + p[b * 3 + c]) / 2;
			mesh.normals[to * 3 + c] = mesh.normals[a * 3 + c] + mesh.normals[b * 3 + c];
		}
		normalize(mesh.normals, to * 3);
		if (!edge.smooth || edge.triangles != 2 || dot(edge.low, 0, edge.high, 0) < 0.3f) {
			return;
		}
		// Both sides use the ends in the same order and the same normals, so the results are equal to the last bit.
		int low = place(a) > place(b) ? b : a;
		int high = low == a ? b : a;
		float[] way = {p[high * 3] - p[low * 3], p[high * 3 + 1] - p[low * 3 + 1], p[high * 3 + 2] - p[low * 3 + 2]};
		float rise = dot(way, 0, edge.low, 0);
		float fall = -dot(way, 0, edge.high, 0);
		float[] shift = new float[3];
		for (int c = 0; c < 3; c++) {
			shift[c] = -(rise * edge.low[c] + fall * edge.high[c]) / 8;
		}
		if (dot(shift, 0, shift, 0) < BULGE * BULGE * dot(way, 0, way, 0)) {
			for (int c = 0; c < 3; c++) {
				p[to * 3 + c] += shift[c];
			}
		}
	}

	// ---------- helpers ----------

	private void grow(int more) {
		mesh.positions = Arrays.copyOf(mesh.positions, (count + more) * 3);
		mesh.coords = Arrays.copyOf(mesh.coords, (count + more) * 2);
		mesh.normals = Arrays.copyOf(mesh.normals, (count + more) * 3);
		mesh.colours = Arrays.copyOf(mesh.colours, (count + more) * 4);
	}

	/** Vertices of one point of the surface share this number: tenths of a millimetre within a hundred metres. */
	private long place(int vertex) {
		long result = 0;
		for (int c = 0; c < 3; c++) {
			result = result << 21 | Math.round(mesh.positions[vertex * 3 + c] * 10_000d) & 0x1FFFFF;
		}
		return result;
	}

	private Ends ends(int a, int b) {
		long p = place(a);
		long q = place(b);
		return new Ends(Math.min(p, q), Math.max(p, q));
	}

	private float[] normal(int vertex) {
		return Arrays.copyOfRange(mesh.normals, vertex * 3, vertex * 3 + 3);
	}

	private float[] facet(int t) {
		float[] p = mesh.positions;
		int a = mesh.indices[t] * 3;
		int b = mesh.indices[t + 1] * 3;
		int c = mesh.indices[t + 2] * 3;
		float ux = p[b] - p[a];
		float uy = p[b + 1] - p[a + 1];
		float uz = p[b + 2] - p[a + 2];
		float vx = p[c] - p[a];
		float vy = p[c + 1] - p[a + 1];
		float vz = p[c + 2] - p[a + 2];
		float[] normal = {uy * vz - uz * vy, uz * vx - ux * vz, ux * vy - uy * vx};
		normalize(normal, 0);
		return normal;
	}

	private float angle(int at, int b, int c) {
		float[] p = mesh.positions;
		float[] u = new float[3];
		float[] v = new float[3];
		for (int i = 0; i < 3; i++) {
			u[i] = p[b * 3 + i] - p[at * 3 + i];
			v[i] = p[c * 3 + i] - p[at * 3 + i];
		}
		normalize(u, 0);
		normalize(v, 0);
		return (float) Math.acos(Math.clamp(dot(u, 0, v, 0), -1, 1));
	}

	private static float dot(float[] a, int i, float[] b, int j) {
		return a[i] * b[j] + a[i + 1] * b[j + 1] + a[i + 2] * b[j + 2];
	}

	private static boolean normalize(float[] v, int at) {
		float length = (float) Math.sqrt(dot(v, at, v, at));
		if (length < 1e-12f) {
			return false;
		}
		for (int c = at; c < at + 3; c++) {
			v[c] /= length;
		}
		return true;
	}
}
