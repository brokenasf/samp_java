package run.samp.gta.model;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

/** Rebuilds a model from small cubes that keep its materials, its texture and its baked light. */
public final class Cubes {
	/** Rectangles of equal faces grow up to so many cubes. */
	private static final int LONGEST = 32;
	/** A model that needs more cubes or faces than this gets bigger cubes. */
	private static final int MOST = 700_000;
	private static final int MOST_FACES = 260_000;
	/** Surfaces steeper than this (cosine) turn into stairs, on which their own picture would lie askew. */
	private static final float SLANTED = 0.95f;
	/** Cables and the strings of the parachute stay thin lines. */
	private static final Pattern THIN = Pattern.compile("(?i).*(wire|cable).*|strings");
	private static final int BITS = 21;
	private static final int HALF = 1 << BITS - 1;
	private static final int MASK = (1 << BITS) - 1;
	/** Below this alpha a cube of leaves or wire is left out. */
	private static final int HOLE = 90;
	/** Glass and dirt over a wall are drawn this far before it, metres. */
	private static final float BEFORE = 0.006f;
	/** Steps are darker than the surface they belong to: east and west, north and south, below. */
	private static final float[] SHADE = {0.9f, 0.82f, 0.68f};

	private static final Pattern NETTING = Pattern.compile("(?i).*(fen|fnc|fync|mjfnce|mesh|grid|rail|cage|barb|bwire|steel|netting|grating|scaff|gate|bars?).*");

	/** Instead of the main axis of a triangle that is kept as it is. */
	private static final int THREAD = -2;

	private static final class TooMany extends RuntimeException {
	}

	private final Mesh from;
	private final float size;
	private final float[] phase;
	private final boolean small;
	private final Mesh to = new Mesh();
	private int faces;
	private final boolean[] flat;
	/** Cubes from lower up to upper get faces. */
	private final int[] lower;
	private final int[] upper;

	/** Per triangle: normal, the weights of the second and third corner as planes, number of its surface. */
	private final float[] normals;
	private final float[] weights;
	private final int[] surfaces;
	private final byte[] main;
	private final boolean[] cut;
	private final int[] parts;
	/** Ground needs no cubes' faces below. */
	private final boolean[] ground;
	private final @Nullable Texture[] images;
	/** Tiles to a cube for the parts whose texture just repeats, otherwise 0. */
	private final float[] tiles;
	/** Share of the texture that a cube takes. */
	private final float[] density;
	/** Parts that are drawn over the others. */
	private final boolean[] over;

	/** Cubes of one layer: open addressing, and the triangles that pass through each of them as chains. */
	private long[] keys;
	private int[] heads;
	private int filled;
	private int[] chain;
	private int[] triangles;
	private int links;

	/**
	 * phase: where the corner of the model lies in the lattice, in metres.
	 * small: a thing, not a piece of the world, whose ground is never seen from below.
	 */
	public static Mesh build(Mesh mesh, Map<String, Texture> textures, float size, float[] phase, boolean small) {
		return build(mesh, textures, size, phase, small, null);
	}

	/** tile: only the cubes from its first two numbers up to the last two in the lattice, metres to the east and north. */
	public static Mesh build(Mesh mesh, Map<String, Texture> textures, float size, float[] phase, boolean small, int @Nullable [] tile) {
		for (float side = size;; side *= 2) {
			try {
				return new Cubes(mesh, textures, side, phase, small, tile).run();
			} catch (TooMany again) {
				// The next size has a quarter of the cubes.
			}
		}
	}

	/** The same shape with every triangle lit as a flat panel; pixels: how many to a metre its paint has. */
	public static Mesh panels(Mesh from, int pixels) {
		Mesh to = new Mesh();
		int count = from.indices.length;
		to.positions = new float[count * 3];
		to.coords = new float[count * 2];
		to.normals = new float[count * 3];
		to.colours = new byte[count * 4];
		to.indices = new int[count];
		for (int i = 0; i < count; i++) {
			int at = from.indices[i];
			to.indices[i] = i;
			for (int c = 0; c < 3; c++) {
				to.positions[i * 3 + c] = from.positions[at * 3 + c];
			}
			System.arraycopy(from.coords, at * 2, to.coords, i * 2, 2);
			System.arraycopy(from.colours, at * 4, to.colours, i * 4, 4);
		}
		for (int t = 0; t < count; t += 3) {
			float[] e = new float[3];
			float[] f = new float[3];
			float[] old = new float[3];
			for (int c = 0; c < 3; c++) {
				e[c] = to.positions[t * 3 + 3 + c] - to.positions[t * 3 + c];
				f[c] = to.positions[t * 3 + 6 + c] - to.positions[t * 3 + c];
				old[c] = from.normals[from.indices[t] * 3 + c];
			}
			float[] n = cross(e, f);
			float length = (float) Math.sqrt(dot(n, n)) * (dot(n, old) < 0 ? -1 : 1);
			for (int i = 0; i < 9; i++) {
				to.normals[t * 3 + i] = length == 0 ? old[i % 3] : n[i % 3] / length;
			}
		}
		to.parts.addAll(from.parts);
		to.lamps.addAll(from.lamps);
		to.radius = from.radius;
		to.shiny = from.shiny;
		to.cubes = pixels;
		return to;
	}

	private Cubes(Mesh from, Map<String, Texture> textures, float size, float[] phase, boolean small, int @Nullable [] tile) {
		lower = new int[] {tile == null ? -HALF : Math.round(tile[0] / size), tile == null ? -HALF : Math.round(tile[1] / size), -HALF};
		upper = new int[] {tile == null ? HALF : Math.round(tile[2] / size), tile == null ? HALF : Math.round(tile[3] / size), HALF};
		this.from = from;
		this.size = size;
		this.phase = phase;
		this.small = small;
		int count = from.indices.length / 3;
		normals = new float[count * 3];
		weights = new float[count * 8];
		surfaces = new int[count];
		main = new byte[count];
		cut = new boolean[count];
		parts = new int[count];
		ground = new boolean[count];
		images = new Texture[from.parts.size()];
		over = new boolean[images.length];
		flat = new boolean[images.length];
		tiles = new float[images.length];
		density = new float[images.length];
		for (int p = 0; p < from.parts.size(); p++) {
			Mesh.Part part = from.parts.get(p);
			images[p] = part.material().texture() == null ? null : textures.get(part.material().texture());
			over[p] = images[p] != null && images[p].translucent || Mesh.soft(from, part);
			boolean holes = images[p] != null && !images[p].translucent && holes(images[p]);
			tiles[p] = small ? 0 : repeats(part, p);
			for (int t = part.first() / 3; t < (part.first() + part.count()) / 3; t++) {
				parts[t] = p;
				cut[t] = holes;
				boolean thin = part.material().texture() != null && (THIN.matcher(part.material().texture()).matches()
						|| holes && netting(part.material().texture(), images[p]));
				if (thin) {
					main[t] = THREAD;
				} else {
					measure(t);
				}
			}
			if (!small) {
				lie(part);
			}
		}
	}

	/** Some ground of the game is wound the wrong way round; it would lie a cube too high. */
	private void lie(Mesh.Part part) {
		float up = 0;
		float down = 0;
		for (int t = part.first() / 3; t < (part.first() + part.count()) / 3; t++) {
			if (main[t] == 2) {
				float[] a = {at(t, 1, 0) - at(t, 0, 0), at(t, 1, 1) - at(t, 0, 1), 0};
				float[] b = {at(t, 2, 0) - at(t, 0, 0), at(t, 2, 1) - at(t, 0, 1), 0};
				float area = cross(a, b)[2];
				up += Math.max(area, 0);
				down += Math.max(-area, 0);
			}
		}
		boolean turned = down > up * 5;
		for (int t = part.first() / 3; t < (part.first() + part.count()) / 3; t++) {
			if (main[t] == 2) {
				ground[t] = normals[t * 3 + 2] > 0;
				if (turned && !ground[t]) {
					for (int c = 0; c < 3; c++) {
						normals[t * 3 + c] = -normals[t * 3 + c];
					}
				}
			}
		}
	}

	/** Wire netting and bars would fall apart into crumbs. */
	private static boolean netting(String name, Texture image) {
		return NETTING.matcher(name).matches() && clear(image) > 0.4f;
	}

	private static boolean holes(Texture image) {
		return clear(image) > 0.005f;
	}

	/** Share of the holes. */
	private static float clear(Texture image) {
		byte[] pixels = image.levels.getFirst();
		int clear = 0;
		for (int i = 3; i < pixels.length; i += 4) {
			clear += (pixels[i] & 255) < 128 ? 1 : 0;
		}
		return clear / (pixels.length / 4f);
	}

	/** Coordinate of a corner in cubes. */
	private float at(int triangle, int corner, int axis) {
		return (from.positions[from.indices[triangle * 3 + corner] * 3 + axis] + phase[axis]) / size;
	}

	private void measure(int t) {
		float[] e = new float[3];
		float[] f = new float[3];
		for (int c = 0; c < 3; c++) {
			e[c] = at(t, 1, c) - at(t, 0, c);
			f[c] = at(t, 2, c) - at(t, 0, c);
		}
		float[] n = cross(e, f);
		float length = (float) Math.sqrt(dot(n, n));
		main[t] = -1;
		if (!(length > 1e-6f)) {
			return;
		}
		int best = 0;
		for (int c = 0; c < 3; c++) {
			n[c] /= length;
			normals[t * 3 + c] = n[c];
			best = Math.abs(n[c]) > Math.abs(n[best]) + 1e-4f ? c : best;
		}
		main[t] = (byte) best;
		// Weight of the second corner grows across the third edge, and the other way round.
		float[] b = cross(f, n);
		float[] c = cross(n, e);
		float scaleB = 1 / dot(b, e);
		float scaleC = 1 / dot(c, f);
		int w = t * 8;
		for (int i = 0; i < 3; i++) {
			weights[w + i] = b[i] * scaleB;
			weights[w + 4 + i] = c[i] * scaleC;
			weights[w + 3] -= weights[w + i] * at(t, 0, i);
			weights[w + 7] -= weights[w + 4 + i] * at(t, 0, i);
		}
		if (cut[t]) {
			surfaces[t] = -1;
			return;
		}
		if (stairs(t)) {
			surfaces[t] = tiles[parts[t]] > 0 ? parts[t] : -1;
			return;
		}
		int hash = parts[t] * 31 + best;
		for (int k = 0; k < 2; k++) {
			float ua = coord(t, 0, k);
			float ub = coord(t, 1, k) - ua;
			float uc = coord(t, 2, k) - ua;
			for (int i = 0; i < 3; i++) {
				hash = hash * 31 + Math.round((weights[w + i] * ub + weights[w + 4 + i] * uc) * 2000);
			}
			float origin = ua + weights[w + 3] * ub + weights[w + 7] * uc;
			hash = hash * 31 + Math.round((origin - (float) Math.floor(origin)) * 50) % 50;
			hash = hash * 31 + Math.round(n[k] * 50);
		}
		surfaces[t] = hash & Integer.MAX_VALUE;
	}

	private boolean stairs(int t) {
		return !small && Math.abs(normals[t * 3 + main[t]]) < SLANTED;
	}

	/** How many tiles a cube takes when the texture repeats both ways, as rock and grass do; 0 for pictures of one thing. */
	private float repeats(Mesh.Part part, int p) {
		float[] low = {Float.MAX_VALUE, Float.MAX_VALUE};
		float[] high = {-Float.MAX_VALUE, -Float.MAX_VALUE};
		double length = 0;
		double across = 0;
		for (int i = part.first(); i < part.first() + part.count(); i++) {
			int t = i / 3;
			int corner = i % 3;
			int next = (corner + 1) % 3;
			for (int k = 0; k < 2; k++) {
				low[k] = Math.min(low[k], coord(t, corner, k));
				high[k] = Math.max(high[k], coord(t, corner, k));
			}
			double x = at(t, corner, 0) - at(t, next, 0);
			double y = at(t, corner, 1) - at(t, next, 1);
			double z = at(t, corner, 2) - at(t, next, 2);
			length += Math.sqrt(x * x + y * y + z * z);
			across += Math.hypot(coord(t, corner, 0) - coord(t, next, 0), coord(t, corner, 1) - coord(t, next, 1));
		}
		density[p] = length == 0 ? 0 : (float) (across / length);
		return Math.min(high[0] - low[0], high[1] - low[1]) < 1.8f ? 0 : density[p];
	}

	private float coord(int triangle, int corner, int k) {
		return from.coords[from.indices[triangle * 3 + corner] * 2 + k];
	}

	private static float[] cross(float[] a, float[] b) {
		return new float[] {a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
	}

	private static float dot(float[] a, float[] b) {
		return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
	}

	private Mesh run() {
		Out[] outs = new Out[from.parts.size()];
		for (boolean glass : new boolean[] {false, true}) {
			keys = new long[1 << 14];
			heads = new int[1 << 14];
			chain = new int[1 << 14];
			triangles = new int[1 << 14];
			filled = 0;
			links = 1;
			for (int t = 0; t < parts.length; t++) {
				if (main[t] >= 0 && over[parts[t]] == glass) {
					fill(t, glass);
				}
			}
			if (filled > 0) {
				faces(outs, glass);
			}
		}
		threads(outs);
		return collect(outs);
	}

	private void threads(Out[] outs) {
		for (int t = 0; t < parts.length; t++) {
			if (main[t] != THREAD || floor(at(t, 0, 0)) < lower[0] || floor(at(t, 0, 0)) >= upper[0] || floor(at(t, 0, 1)) < lower[1] || floor(at(t, 0, 1)) >= upper[1]) {
				continue;
			}
			flat[parts[t]] = true;
			Out out = outs[parts[t]] == null ? outs[parts[t]] = new Out() : outs[parts[t]];
			for (int corner = 0; corner < 3; corner++) {
				out.room();
				int n = out.count++;
				int i = from.indices[t * 3 + corner];
				System.arraycopy(from.positions, i * 3, out.positions, n * 3, 3);
				System.arraycopy(from.normals, i * 3, out.normals, n * 3, 3);
				System.arraycopy(from.coords, i * 2, out.coords, n * 2, 2);
				System.arraycopy(from.colours, i * 4, out.colours, n * 4, 4);
				if (i * 4 + 3 < from.night.length) {
					System.arraycopy(from.night, i * 4, out.night, n * 4, 4);
				}
				out.index(n);
			}
		}
	}

	// ---------- cubes ----------

	private void fill(int t, boolean glass) {
		int d = main[t];
		int u = (d + 1) % 3;
		int v = (d + 2) % 3;
		// The cube lies behind the surface, so that its face is the nearest one of the lattice.
		float sign = Math.signum(normals[t * 3 + d]);
		float back = -0.5f * sign - (glass ? sign * 0.02f / size : 0) + 0.013f;
		float[] x = new float[3];
		float[] y = new float[3];
		float[] z = new float[3];
		for (int c = 0; c < 3; c++) {
			x[c] = at(t, c, u);
			y[c] = at(t, c, v);
			z[c] = at(t, c, d);
		}
		float nu = normals[t * 3 + u] / normals[t * 3 + d];
		float nv = normals[t * 3 + v] / normals[t * 3 + d];
		float flat = z[0] + nu * x[0] + nv * y[0] + back;
		int w = t * 8;
		int[] cell = new int[3];
		// One more cube on every side tells which faces are hidden.
		int lastU = Math.min(floor(max(x)), upper[u]);
		int lastV = Math.min(floor(max(y)), upper[v]);
		int firstV = Math.max(floor(min(y)), lower[v] - 1);
		for (int i = Math.max(floor(min(x)), lower[u] - 1); i <= lastU; i++) {
			for (int j = firstV; j <= lastV; j++) {
				float cu = i + 0.5f;
				float cv = j + 0.5f;
				float cd = flat - back - nu * cu - nv * cv;
				float b = weights[w + u] * cu + weights[w + v] * cv + weights[w + d] * cd + weights[w + 3];
				float c = weights[w + 4 + u] * cu + weights[w + 4 + v] * cv + weights[w + 4 + d] * cd + weights[w + 7];
				if (b >= -1e-4f && c >= -1e-4f && b + c <= 1.0001f) {
					cell[u] = i;
					cell[v] = j;
					cell[d] = floor(cd + back);
					put(cell, t);
				}
			}
		}
		// Pieces narrower than a cube may miss every centre.
		float[] sides = new float[3];
		for (int c = 0; c < 3; c++) {
			int next = (c + 1) % 3;
			float dx = x[next] - x[c];
			float dy = y[next] - y[c];
			float dz = z[next] - z[c];
			sides[c] = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
		}
		float around = sides[0] + sides[1] + sides[2];
		float half = around / 2;
		float inside = (float) Math.sqrt(Math.max(0, (half - sides[0]) * (half - sides[1]) * (half - sides[2]) / half));
		if (inside > 1.5f) {
			return;
		}
		float share = inside < 0.45f ? 1 : 0.45f / inside;
		float mx = (x[0] * sides[1] + x[1] * sides[2] + x[2] * sides[0]) / around;
		float my = (y[0] * sides[1] + y[1] * sides[2] + y[2] * sides[0]) / around;
		for (int c = 0; c < 3; c++) {
			int next = (c + 1) % 3;
			// A line inside the triangle, next to its edge.
			float ax = x[c] + (mx - x[c]) * share;
			float ay = y[c] + (my - y[c]) * share;
			float bx = x[next] + (mx - x[next]) * share;
			float by = y[next] + (my - y[next]) * share;
			if (share == 1) {
				// Too thin for that: along the middle, from corner to corner.
				ax = (x[c] + mx) / 2;
				ay = (y[c] + my) / 2;
				bx = mx;
				by = my;
			}
			int steps = (int) (Math.max(Math.abs(bx - ax), Math.abs(by - ay)) * 2) + 1;
			for (int s = 0; s <= steps; s++) {
				float pu = ax + (bx - ax) * s / steps;
				float pv = ay + (by - ay) * s / steps;
				cell[u] = floor(pu);
				cell[v] = floor(pv);
				cell[d] = floor(flat - nu * pu - nv * pv);
				put(cell, t);
			}
		}
	}

	private static int floor(float value) {
		return (int) Math.floor(value);
	}

	private static float min(float[] v) {
		return Math.min(v[0], Math.min(v[1], v[2]));
	}

	private static float max(float[] v) {
		return Math.max(v[0], Math.max(v[1], v[2]));
	}

	private static long key(int x, int y, int z) {
		return (long) (x + HALF & MASK) << 2 * BITS | (long) (y + HALF & MASK) << BITS | z + HALF & MASK;
	}

	private static int part(long key, int axis) {
		return (int) (key >>> (2 - axis) * BITS & MASK) - HALF;
	}

	private int slot(long key) {
		long mixed = key * 0x9E3779B97F4A7C15L;
		int slot = (int) (mixed >>> 32) & keys.length - 1;
		while (heads[slot] != 0 && keys[slot] != key) {
			slot = slot + 1 & keys.length - 1;
		}
		return slot;
	}

	private boolean full(int x, int y, int z) {
		return heads[slot(key(x, y, z))] != 0;
	}

	private void put(int[] cell, int t) {
		if (cell[0] < lower[0] - 1 || cell[1] < lower[1] - 1 || cell[0] > upper[0] || cell[1] > upper[1]
				|| cut[t] && texel(t, cell) < 0) {
			return;
		}
		long key = key(cell[0], cell[1], cell[2]);
		int slot = slot(key);
		if (heads[slot] == 0) {
			if (++filled > MOST) {
				throw new TooMany();
			}
			keys[slot] = key;
		} else if (triangles[heads[slot]] == t) {
			return;
		}
		if (links == chain.length) {
			chain = Arrays.copyOf(chain, links * 2);
			triangles = Arrays.copyOf(triangles, links * 2);
		}
		chain[links] = heads[slot];
		triangles[links] = t;
		heads[slot] = links++;
		if (filled * 2 > keys.length) {
			long[] oldKeys = keys;
			int[] oldHeads = heads;
			keys = new long[oldKeys.length * 2];
			heads = new int[keys.length];
			for (int i = 0; i < oldKeys.length; i++) {
				if (oldHeads[i] != 0) {
					int place = slot(oldKeys[i]);
					keys[place] = oldKeys[i];
					heads[place] = oldHeads[i];
				}
			}
		}
	}

	private float weight(int t, int which, float x, float y, float z) {
		int w = t * 8 + which * 4;
		return weights[w] * x + weights[w + 1] * y + weights[w + 2] * z + weights[w + 3];
	}

	/** Number of a solid texel of a surface with holes for this cube, or -1 when the cube is mostly a hole. */
	private int texel(int t, int[] cell) {
		Texture image = images[parts[t]];
		float b = weight(t, 0, cell[0] + 0.5f, cell[1] + 0.5f, cell[2] + 0.5f);
		float c = weight(t, 1, cell[0] + 0.5f, cell[1] + 0.5f, cell[2] + 0.5f);
		float u = coord(t, 0, 0) + b * (coord(t, 1, 0) - coord(t, 0, 0)) + c * (coord(t, 2, 0) - coord(t, 0, 0));
		float v = coord(t, 0, 1) + b * (coord(t, 1, 1) - coord(t, 0, 1)) + c * (coord(t, 2, 1) - coord(t, 0, 1));
		float widest = 0;
		int w = t * 8;
		for (int i = 0; i < 3; i++) {
			float du = weights[w + i] * (coord(t, 1, 0) - coord(t, 0, 0)) + weights[w + 4 + i] * (coord(t, 2, 0) - coord(t, 0, 0));
			float dv = weights[w + i] * (coord(t, 1, 1) - coord(t, 0, 1)) + weights[w + 4 + i] * (coord(t, 2, 1) - coord(t, 0, 1));
			widest = Math.max(widest, Math.max(Math.abs(du) * image.width, Math.abs(dv) * image.height));
		}
		int level = 0;
		while (level + 1 < image.levels.size() && widest > 1.5f * (1 << level)) {
			level++;
		}
		int width = image.width >> level;
		int height = image.height >> level;
		int px = Math.floorMod(floor(u * width), width);
		int py = Math.floorMod(floor(v * height), height);
		if ((image.levels.get(level)[(py * width + px) * 4 + 3] & 255) < HOLE) {
			return -1;
		}
		// The nearest solid texel of the full picture under that of the small one.
		byte[] pixels = image.levels.getFirst();
		int side = 1 << level;
		int best = (py * side * image.width + px * side);
		int most = -1;
		for (int i = 0; i < side * side; i++) {
			int at = (py * side + (i / side + side / 2) % side) * image.width + px * side + (i % side + side / 2) % side;
			int alpha = pixels[at * 4 + 3] & 255;
			if (alpha > most) {
				most = alpha;
				best = at;
			}
			if (alpha > 230) {
				break;
			}
		}
		return best;
	}

	// ---------- faces ----------

	private void faces(Out[] outs, boolean glass) {
		long[] places = new long[filled];
		int[] owners = new int[filled];
		for (int direction = 0; direction < 6; direction++) {
			int axis = direction >> 1;
			int sign = (direction & 1) == 0 ? 1 : -1;
			int count = 0;
			for (int slot = 0; slot < keys.length; slot++) {
				if (heads[slot] == 0) {
					continue;
				}
				int[] cell = {part(keys[slot], 0), part(keys[slot], 1), part(keys[slot], 2)};
				if (cell[0] < lower[0] || cell[1] < lower[1] || cell[0] >= upper[0] || cell[1] >= upper[1]) {
					continue;
				}
				cell[axis] += sign;
				if (full(cell[0], cell[1], cell[2])) {
					continue;
				}
				int owner = owner(heads[slot], axis, sign);
				if (owner >= 0) {
					cell[axis] -= sign;
					// Slices first, then rows.
					places[count] = key(cell[axis], cell[(axis + 2) % 3], cell[(axis + 1) % 3]);
					owners[count++] = owner;
				}
			}
			merge(outs, places, owners, count, axis, sign, glass);
		}
	}

	/** The triangle that gives a side of a cube its picture, or -1 for a side that nobody sees. */
	private int owner(int head, int axis, int sign) {
		int best = -1;
		float most = 0;
		boolean needed = axis != 2 || sign > 0;
		for (int link = head; link != 0; link = chain[link]) {
			int t = triangles[link];
			float towards = normals[t * 3 + axis] * sign;
			if (best < 0 || towards > most) {
				best = t;
				most = towards;
			}
			needed |= !ground[t];
		}
		return needed ? best : -1;
	}

	private record Row(int start, int length, int first, int from, int to) {
	}

	private void merge(Out[] outs, long[] places, int[] owners, int count, int axis, int sign, boolean glass) {
		long[] order = new long[count];
		int[] index = new int[count];
		System.arraycopy(places, 0, order, 0, count);
		Arrays.sort(order);
		// Finds the owner of a place after sorting.
		for (int i = 0; i < count; i++) {
			index[Arrays.binarySearch(order, places[i])] = owners[i];
		}
		java.util.ArrayList<Row> open = new java.util.ArrayList<>();
		java.util.ArrayList<Row> now = new java.util.ArrayList<>();
		long line = -1;
		int i = 0;
		while (i < count) {
			long current = order[i] >>> BITS;
			if (current != line + 1 || part(order[i], 0) != part(line << BITS, 0)) {
				open.forEach(row -> emit(outs, order, index, row, axis, sign, glass));
				open.clear();
			}
			line = current;
			now.clear();
			int candidate = 0;
			while (i < count && order[i] >>> BITS == line) {
				int start = i;
				int surface = surfaces[index[i]];
				i++;
				while (i < count && order[i] == order[i - 1] + 1 && i - start < LONGEST && surface >= 0 && surfaces[index[i]] == surface) {
					i++;
				}
				int column = part(order[start], 2);
				Row row = new Row(column, i - start, start, start, 1);
				while (candidate < open.size() && open.get(candidate).start < column) {
					emit(outs, order, index, open.get(candidate++), axis, sign, glass);
				}
				if (candidate < open.size() && open.get(candidate).start == column) {
					Row above = open.get(candidate++);
					if (above.length == row.length && above.to < LONGEST && surface >= 0 && surfaces[index[above.first]] == surface) {
						row = new Row(column, row.length, above.first, start, above.to + 1);
					} else {
						emit(outs, order, index, above, axis, sign, glass);
					}
				}
				now.add(row);
			}
			while (candidate < open.size()) {
				emit(outs, order, index, open.get(candidate++), axis, sign, glass);
			}
			open.clear();
			open.addAll(now);
		}
		open.forEach(row -> emit(outs, order, index, row, axis, sign, glass));
	}

	/** row: first is the place of its first line, from that of its last one, to the number of lines. */
	private void emit(Out[] outs, long[] order, int[] index, Row row, int axis, int sign, boolean glass) {
		if (++faces > MOST_FACES) {
			throw new TooMany();
		}
		int owner = index[row.first];
		int p = parts[owner];
		Out out = outs[p] == null ? outs[p] = new Out() : outs[p];
		int u = (axis + 1) % 3;
		int v = (axis + 2) % 3;
		int slice = part(order[row.first], 0);
		int top = part(order[row.first], 1);
		int base = out.count;
		int texel = -1;
		if (cut[owner]) {
			int[] cell = new int[3];
			cell[axis] = slice;
			cell[u] = row.start;
			cell[v] = top;
			texel = texel(owner, cell);
		}
		float[] middle = null;
		if (texel < 0 && stairs(owner) && tiles[p] == 0) {
			middle = new float[3];
			middle[axis] = slice + 0.5f;
			middle[u] = row.start + 0.5f;
			middle[v] = top + 0.5f;
		}
		float[] point = new float[3];
		for (int corner = 0; corner < 4; corner++) {
			boolean right = (corner & 1) != 0;
			boolean down = (corner & 2) != 0;
			int own = index[(down ? row.from : row.first) + (right ? row.length - 1 : 0)];
			point[axis] = slice + (sign > 0 ? 1 : 0);
			point[u] = row.start + (right ? row.length : 0);
			point[v] = top + (down ? row.to : 0);
			vertex(out, owner, own, point, axis, sign, glass, texel, middle);
		}
		boolean turned = sign > 0;
		for (int corner : turned ? new int[] {0, 1, 3, 0, 3, 2} : new int[] {0, 3, 1, 0, 2, 3}) {
			out.index(base + corner);
		}
	}

	private void vertex(Out out, int owner, int own, float[] point, int axis, int sign, boolean glass, int texel, float @Nullable [] middle) {
		out.room();
		int n = out.count++;
		for (int c = 0; c < 3; c++) {
			out.positions[n * 3 + c] = point[c] * size - phase[c] + (glass && c == axis ? sign * BEFORE : 0);
		}
		float b = weight(owner, 0, point[0], point[1], point[2]);
		float c = weight(owner, 1, point[0], point[1], point[2]);
		if (texel >= 0) {
			Texture image = images[parts[owner]];
			out.coords[n * 2] = (texel % image.width + 0.5f) / image.width;
			out.coords[n * 2 + 1] = (texel / image.width + 0.5f) / image.height;
		} else if (stairs(owner)) {
			// Straight on each side of a cube: a repeated texture goes on from cube to cube, others start in the middle of each.
			float scale = density[parts[owner]];
			float across = axis == 0 ? point[1] : point[0];
			float along = axis == 2 ? point[1] : -point[2];
			if (middle == null) {
				out.coords[n * 2] = across * scale;
				out.coords[n * 2 + 1] = along * scale;
			} else {
				b = Math.clamp(weight(owner, 0, middle[0], middle[1], middle[2]), 0, 1);
				c = Math.clamp(weight(owner, 1, middle[0], middle[1], middle[2]), 0, 1 - b);
				float[] turned = {across - (axis == 0 ? middle[1] : middle[0]), along - (axis == 2 ? middle[1] : -middle[2])};
				for (int k = 0; k < 2; k++) {
					float zero = coord(owner, 0, k);
					out.coords[n * 2 + k] = zero + b * (coord(owner, 1, k) - zero) + c * (coord(owner, 2, k) - zero) + turned[k] * scale;
				}
			}
		} else {
			for (int k = 0; k < 2; k++) {
				float zero = coord(owner, 0, k);
				out.coords[n * 2 + k] = zero + b * (coord(owner, 1, k) - zero) + c * (coord(owner, 2, k) - zero);
			}
		}
		b = Math.clamp(weight(own, 0, point[0], point[1], point[2]), 0, 1);
		c = Math.clamp(weight(own, 1, point[0], point[1], point[2]), 0, 1);
		if (b + c > 1) {
			float sum = b + c;
			b /= sum;
			c /= sum;
		}
		int i0 = from.indices[own * 3];
		int i1 = from.indices[own * 3 + 1];
		int i2 = from.indices[own * 3 + 2];
		boolean baked = from.normals[i0 * 3] == 0 && from.normals[i0 * 3 + 1] == 0 && from.normals[i0 * 3 + 2] == 0;
		float shade = baked && main[own] != axis ? axis < 2 ? SHADE[axis] : sign > 0 ? 1 : SHADE[2] : 1;
		for (int k = 0; k < 4; k++) {
			float day = mix(from.colours, i0, i1, i2, k, b, c);
			out.colours[n * 4 + k] = (byte) Math.round(k < 3 ? day * shade : day);
			boolean known = Math.max(i0, Math.max(i1, i2)) * 4 + 3 < from.night.length;
			out.night[n * 4 + k] = (byte) Math.round(known ? mix(from.night, i0, i1, i2, k, b, c) * shade : 0);
		}
		if (!baked) {
			// The slant of the surface still shows a little.
			float slant = 0.15f;
			float x = normals[own * 3] * slant + (axis == 0 ? sign : 0);
			float y = normals[own * 3 + 1] * slant + (axis == 1 ? sign : 0);
			float z = normals[own * 3 + 2] * slant + (axis == 2 ? sign : 0);
			float length = (float) Math.sqrt(x * x + y * y + z * z);
			out.normals[n * 3] = x / length;
			out.normals[n * 3 + 1] = y / length;
			out.normals[n * 3 + 2] = z / length;
		}
	}

	private static float mix(byte[] of, int i0, int i1, int i2, int k, float b, float c) {
		return (of[i0 * 4 + k] & 255) * (1 - b - c) + (of[i1 * 4 + k] & 255) * b + (of[i2 * 4 + k] & 255) * c;
	}

	private static final class Out {
		float[] positions = new float[192];
		float[] coords = new float[128];
		float[] normals = new float[192];
		byte[] colours = new byte[256];
		byte[] night = new byte[256];
		int[] indices = new int[384];
		int count;
		int used;

		void room() {
			if ((count + 1) * 2 > coords.length) {
				positions = Arrays.copyOf(positions, positions.length * 2);
				coords = Arrays.copyOf(coords, coords.length * 2);
				normals = Arrays.copyOf(normals, normals.length * 2);
				colours = Arrays.copyOf(colours, colours.length * 2);
				night = Arrays.copyOf(night, night.length * 2);
			}
		}

		void index(int value) {
			if (used == indices.length) {
				indices = Arrays.copyOf(indices, used * 2);
			}
			indices[used++] = value;
		}
	}

	private Mesh collect(Out[] outs) {
		int vertices = 0;
		int used = 0;
		for (Out out : outs) {
			vertices += out == null ? 0 : out.count;
			used += out == null ? 0 : out.used;
		}
		to.positions = new float[vertices * 3];
		to.coords = new float[vertices * 2];
		to.normals = new float[vertices * 3];
		to.colours = new byte[vertices * 4];
		to.night = new byte[from.night.length == 0 ? 0 : vertices * 4];
		to.indices = new int[used];
		int base = 0;
		int first = 0;
		for (int p = 0; p < outs.length; p++) {
			Out out = outs[p];
			if (out == null) {
				continue;
			}
			System.arraycopy(out.positions, 0, to.positions, base * 3, out.count * 3);
			System.arraycopy(out.coords, 0, to.coords, base * 2, out.count * 2);
			System.arraycopy(out.normals, 0, to.normals, base * 3, out.count * 3);
			System.arraycopy(out.colours, 0, to.colours, base * 4, out.count * 4);
			if (to.night.length > 0) {
				System.arraycopy(out.night, 0, to.night, base * 4, out.count * 4);
			}
			for (int i = 0; i < out.used; i++) {
				to.indices[first + i] = out.indices[i] + base;
			}
			Mesh.Part part = from.parts.get(p);
			if (flat[p]) {
				to.flat.set(to.parts.size());
			}
			to.parts.add(new Mesh.Part(part.slot(), part.material(), first, out.used));
			base += out.count;
			first += out.used;
			outs[p] = null;
		}
		if (lower[0] <= 0 && upper[0] > 0 && lower[1] <= 0 && upper[1] > 0) {
			// The tile with the origin has the lamps of all.
			to.lamps.addAll(List.copyOf(from.lamps));
		}
		to.radius = from.radius + size;
		to.shiny = from.shiny;
		to.cubes = Math.round(1 / size);
		return to;
	}
}
