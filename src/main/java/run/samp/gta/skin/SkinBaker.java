package run.samp.gta.skin;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import run.samp.gta.io.Archive;
import run.samp.gta.io.Rw;
import run.samp.gta.model.Mesh;
import run.samp.gta.model.Texture;

/**
 * Paints Minecraft player skins from GTA ped models. The ped is stood up straight, looked at from six sides
 * and every view is stretched over the matching face of the box figure.
 */
public final class SkinBaker {
	/** Pixels per unit of the usual 64x64 layout. */
	private static final int SCALE = 8;
	/** Samples per pixel along each axis. */
	private static final int FINE = 2;

	/** Square RGBA image in the layout of a 64x64 player skin; slim: arms three units wide. */
	public record Skin(int size, byte[] rgba, boolean slim) {
	}

	/** How far the bare body lies under the clothes: the two surfaces cross each other. */
	private static final float UNDER = 0.05f;
	/** Player clothes at the start of the game: model and dictionary. The vest is cut out where the skin shows. */
	private static final String BARE = "player_torso";
	private static final String[][] CLOTHES = {
			{"head", "player_face"}, {"torso", BARE}, {"hands", BARE}, {"vest", "vest"}, {"jeans", "jeansdenim"}, {"sneaker", "sneakerbincblk"}};
	/** Skins that SA-MP adds over peds.ide from the story characters. */
	private static final String STORY = """
			1 truth 2 maccer 3 andre 4 bbthin 5 bb 6 emmet 8 janitor 42 jethro 65 kendl 86 ryder3 119 sindaco 149 smokev
			208 suzie 265 tenpen 266 pulaski 267 hern 268 dwayne 269 smoke 270 sweet 271 ryder 272 forelli 273 tbone
			289 zero 290 rose 291 paul 292 cesar 293 ogloc 294 wuzimu 295 torino 296 jizzy 297 maddogg 298 cat 299 claude""";

	/** Share of the profile that is already on the front of the head; otherwise every eye would be there twice. */
	private static final float PROFILE = 0.3f;

	private static final int HANIM = 0x11E;
	private static final int SKIN = 0x116;

	private static final int[] UP = {0, 0, 1};
	private static final int[] DOWN = {0, 0, -1};
	private static final int[] FORWARD = {0, 1, 0};
	private static final int[] BACK = {0, -1, 0};
	private static final int[] RIGHT = {1, 0, 0};
	private static final int[] LEFT = {-1, 0, 0};
	/** Directions of the bone axes x, y, z in a straight standing pose. */
	private static final Map<Integer, int[][]> STRAIGHT = new HashMap<>();

	static {
		straight(UP, FORWARD, LEFT, 1, 2, 3, 4, 5);
		straight(DOWN, FORWARD, RIGHT, 41, 42, 43, 51, 52, 53);
		straight(FORWARD, UP, RIGHT, 44, 54);
		straight(DOWN, BACK, LEFT, 22, 23, 32, 33);
		straight(DOWN, RIGHT, BACK, 34, 35, 36);
		straight(DOWN, LEFT, FORWARD, 24, 25, 26);
		straight(LEFT, BACK, UP, 31);
		straight(RIGHT, BACK, DOWN, 21);
	}

	private static void straight(int[] x, int[] y, int[] z, int... bones) {
		for (int bone : bones) {
			STRAIGHT.put(bone, new int[][] {x, y, z});
		}
	}

	private static final int TRUNK = 0;
	private static final int RIGHT_ARM = 1;
	private static final int LEFT_ARM = 2;
	private static final int RIGHT_LEG = 3;
	private static final int LEFT_LEG = 4;
	private static final int HEAD = 5;

	/** Views of a box; the first four go round it in the order of the skin layout. */
	private static final int FROM_RIGHT = 0;
	private static final int FROM_FRONT = 1;
	private static final int FROM_LEFT = 2;
	private static final int FROM_BACK = 3;
	private static final int FROM_ABOVE = 4;
	private static final int FROM_BELOW = 5;

	private record Ped(String model, String txd, boolean woman) {
	}

	private record Paint(Texture texture, int red, int green, int blue, float under) {
	}

	/** Three corners of x, y, z, u, v. */
	private record Triangle(float[] corners, Paint paint, int limb) {
	}

	/** Joints of the straight pose and the lowest point of the face. */
	private static final class Figure {
		final List<Triangle> triangles = new ArrayList<>();
		float hip;
		float shoulder;
		float chin = Float.NaN;
	}

	private final Archive archive = new Archive();
	private final Map<Integer, Ped> peds = new HashMap<>();

	public SkinBaker(Path root) throws IOException {
		for (String name : new String[] {"models/gta3.img", "SAMP/SAMP.img", "SAMP/custom.img", "models/player.img"}) {
			archive.add(root.resolve(name));
		}
		for (String name : new String[] {"data/peds.ide", "SAMP/SAMP.ide", "SAMP/CUSTOM.ide"}) {
			define(root.resolve(name));
		}
		String[] story = STORY.split("\\s+");
		for (int i = 0; i < story.length; i += 2) {
			String name = story[i + 1];
			peds.put(Integer.parseInt(story[i]), new Ped(name, name, name.equals("kendl") || name.equals("cat")));
		}
	}

	private void define(Path file) throws IOException {
		if (!Files.isRegularFile(file)) {
			return;
		}
		boolean inside = false;
		for (String line : Files.readAllLines(file, StandardCharsets.ISO_8859_1)) {
			String[] f = line.replaceFirst("#.*", "").strip().toLowerCase(Locale.ROOT).split("\\s*,\\s*");
			if (f.length == 1) {
				inside = f[0].isEmpty() ? inside : f[0].equals("peds");
			} else if (inside) {
				peds.put(Integer.parseInt(f[0]), new Ped(f[1], f[2], f[3].equals("civfemale") || f[3].equals("prostitute")));
			}
		}
	}

	/** Unknown ids give the player's own character, as in the game. Safe from any thread. */
	public Skin bake(int id) throws IOException {
		Ped ped = known(id);
		return paint(figure(id), ped != null && ped.woman);
	}

	private Ped known(int id) {
		Ped ped = id == 0 ? null : peds.get(id);
		return ped == null || archive.read(ped.model + ".dff") == null ? null : ped;
	}

	private Figure figure(int id) throws IOException {
		Ped ped = known(id);
		Figure figure = new Figure();
		if (ped == null) {
			for (String[] piece : CLOTHES) {
				dress(figure, piece[0], piece[1]);
			}
		} else {
			dress(figure, ped.model, ped.txd);
		}
		return figure;
	}

	/** The ped itself, standing straight; the slot of a part is the number of its texture. */
	public record Statue(Mesh mesh, List<Texture> textures) {
	}

	/** Triangles of a skin for pictures of it. Safe from any thread. */
	public Statue statue(int id) throws IOException {
		Figure figure = figure(id);
		Map<Paint, List<Triangle>> painted = new LinkedHashMap<>();
		for (Triangle triangle : figure.triangles) {
			painted.computeIfAbsent(triangle.paint, paint -> new ArrayList<>()).add(triangle);
		}
		int corners = figure.triangles.size() * 3;
		Mesh mesh = new Mesh();
		mesh.positions = new float[corners * 3];
		mesh.coords = new float[corners * 2];
		mesh.indices = new int[corners];
		List<Texture> textures = new ArrayList<>();
		int next = 0;
		for (Map.Entry<Paint, List<Triangle>> entry : painted.entrySet()) {
			Paint paint = entry.getKey();
			int first = next;
			for (Triangle triangle : entry.getValue()) {
				for (int k = 0; k < 3; k++) {
					System.arraycopy(triangle.corners, k * 5, mesh.positions, next * 3, 3);
					System.arraycopy(triangle.corners, k * 5 + 3, mesh.coords, next * 2, 2);
					mesh.indices[next] = next++;
				}
			}
			mesh.parts.add(new Mesh.Part(textures.size(), new Mesh.Material(null, paint.red, paint.green, paint.blue, 255), first, next - first));
			textures.add(paint.texture);
		}
		return new Statue(mesh, textures);
	}

	private void dress(Figure figure, String model, String txd) throws IOException {
		ByteBuffer data = archive.read(model + ".dff");
		if (data == null) {
			throw new IOException(model + ".dff is missing");
		}
		Map<String, ByteBuffer> dictionary = Texture.dictionary(archive.read(txd + ".txd"));
		List<Rw.Section> clump = Rw.find(Rw.sections(data), Rw.CLUMP).children();
		List<Rw.Section> list = Rw.find(clump, Rw.FRAME_LIST).children();
		Map<Integer, float[]> bones = stand(list);
		int[] order = order(list);
		for (Rw.Section geometry : Rw.find(clump, Rw.GEOMETRY_LIST).children()) {
			if (geometry.kind() == Rw.GEOMETRY) {
				skin(figure, geometry.children(), bones, order, dictionary, txd.equals(BARE) ? UNDER : 0);
			}
		}
		figure.hip = bones.get(41)[11];
		figure.shoulder = bones.get(22)[11];
	}

	/** Bone ids in the order the skin addresses them. */
	private static int[] order(List<Rw.Section> frames) {
		for (Rw.Section section : frames) {
			Rw.Section bone = section.kind() == Rw.EXTENSION ? Rw.find(section.children(), HANIM) : null;
			if (bone != null && bone.data().getInt(8) > 0) {
				int[] ids = new int[bone.data().getInt(8)];
				for (int i = 0; i < ids.length; i++) {
					ids[i] = bone.data().getInt(20 + i * 12);
				}
				return ids;
			}
		}
		throw new IllegalArgumentException("no skeleton");
	}

	/** World rows x, y, z, position of every bone by id. */
	private static Map<Integer, float[]> stand(List<Rw.Section> list) {
		ByteBuffer frames = list.getFirst().data();
		List<Rw.Section> extensions = list.stream().filter(s -> s.kind() == Rw.EXTENSION).toList();
		float[][] world = new float[frames.getInt(0)][];
		Map<Integer, float[]> bones = new HashMap<>();
		for (int i = 0; i < world.length; i++) {
			float[] local = new float[12];
			for (int c = 0; c < 12; c++) {
				local[c] = frames.getFloat(4 + i * 56 + c * 4);
			}
			int parent = frames.getInt(4 + i * 56 + 48);
			world[i] = parent < 0 ? local : multiply(local, world[parent]);
			Rw.Section bone = Rw.find(extensions.get(i).children(), HANIM);
			if (bone != null) {
				int id = bone.data().getInt(4);
				int[][] axes = STRAIGHT.get(id);
				for (int c = 0; axes != null && c < 9; c++) {
					world[i][c] = axes[c / 3][c % 3];
				}
				bones.put(id, world[i]);
			}
		}
		return bones;
	}

	private static float[] multiply(float[] a, float[] b) {
		float[] r = new float[12];
		for (int row = 0; row < 4; row++) {
			for (int c = 0; c < 3; c++) {
				r[row * 3 + c] = a[row * 3] * b[c] + a[row * 3 + 1] * b[3 + c] + a[row * 3 + 2] * b[6 + c] + (row == 3 ? b[9 + c] : 0);
			}
		}
		return r;
	}

	private static int limb(int bone) {
		return switch (bone) {
			case 22, 23, 24, 25, 26 -> RIGHT_ARM;
			case 32, 33, 34, 35, 36 -> LEFT_ARM;
			case 51, 52, 53, 54 -> RIGHT_LEG;
			case 41, 42, 43, 44 -> LEFT_LEG;
			case 5, 6, 7, 8 -> HEAD;
			default -> TRUNK;
		};
	}

	private static void skin(Figure figure, List<Rw.Section> geometry, Map<Integer, float[]> bones, int[] order,
			Map<String, ByteBuffer> dictionary, float under) {
		ByteBuffer body = geometry.getFirst().data();
		int flags = body.getInt(0);
		int triangles = body.getInt(4);
		int vertices = body.getInt(8);
		int at = 16 + ((flags & 8) != 0 ? vertices * 4 : 0);
		int coords = at;
		int sets = Math.max(flags >> 16 & 255, (flags & 4) != 0 ? 1 : 0);
		int faces = at + sets * vertices * 8;
		int positions = faces + triangles * 8 + 24;

		ByteBuffer skin = Rw.find(Rw.find(geometry, Rw.EXTENSION).children(), SKIN).data();
		int indices = 4 + (skin.get(1) & 255);
		int weights = indices + vertices * 4;
		int matrices = weights + vertices * 16;
		float[][] moves = new float[skin.get(0) & 255][];
		for (int i = 0; i < moves.length; i++) {
			float[] inverse = new float[12];
			for (int c = 0; c < 12; c++) {
				inverse[c] = skin.getFloat(matrices + i * 64 + (c / 3 * 4 + c % 3) * 4);
			}
			moves[i] = multiply(inverse, bones.get(order[i]));
		}

		float[][] points = new float[vertices][];
		float[][] shares = new float[vertices][HEAD + 1];
		for (int i = 0; i < vertices; i++) {
			float x = body.getFloat(positions + i * 12);
			float y = body.getFloat(positions + i * 12 + 4);
			float z = body.getFloat(positions + i * 12 + 8);
			float[] point = new float[5];
			float jaw = 0;
			for (int k = 0; k < 4; k++) {
				float weight = skin.getFloat(weights + (i * 4 + k) * 4);
				if (weight > 0) {
					int bone = skin.get(indices + i * 4 + k) & 255;
					float[] m = moves[bone];
					for (int c = 0; c < 3; c++) {
						point[c] += weight * (x * m[c] + y * m[3 + c] + z * m[6 + c] + m[9 + c]);
					}
					shares[i][limb(order[bone])] += weight;
					jaw += order[bone] == 8 ? weight : 0;
				}
			}
			if (sets > 0) {
				point[3] = body.getFloat(coords + i * 8);
				point[4] = body.getFloat(coords + i * 8 + 4);
			}
			if (jaw > 0.5f && !(figure.chin <= point[2])) {
				figure.chin = point[2];
			}
			points[i] = point;
		}

		List<Paint> paints = paints(Rw.find(geometry, Rw.MATERIAL_LIST).children(), dictionary, under);
		for (int i = 0; i < triangles; i++) {
			int face = faces + i * 8;
			float[] corners = new float[15];
			float[] share = new float[HEAD + 1];
			for (int k = 0; k < 3; k++) {
				int vertex = Short.toUnsignedInt(body.getShort(face + new int[] {2, 0, 6}[k]));
				System.arraycopy(points[vertex], 0, corners, k * 5, 5);
				for (int s = 0; s <= HEAD; s++) {
					share[s] += shares[vertex][s];
				}
			}
			int limb = 0;
			for (int s = 1; s <= HEAD; s++) {
				limb = share[s] > share[limb] ? s : limb;
			}
			figure.triangles.add(new Triangle(corners, paints.get(Short.toUnsignedInt(body.getShort(face + 4))), limb));
		}
	}

	/** Player clothes name no texture: the dictionary that comes with them holds the one they wear. */
	private static List<Paint> paints(List<Rw.Section> sections, Map<String, ByteBuffer> dictionary, float under) {
		ByteBuffer references = sections.getFirst().data();
		List<Paint> result = new ArrayList<>();
		int next = 1;
		for (int i = 0; i < references.getInt(0); i++) {
			int reference = references.getInt(4 + i * 4);
			if (reference >= 0) {
				result.add(result.get(reference));
				continue;
			}
			List<Rw.Section> inner = sections.get(next++).children();
			ByteBuffer head = inner.getFirst().data();
			Rw.Section texture = Rw.find(inner, Rw.TEXTURE);
			ByteBuffer raster = null;
			if (texture != null) {
				ByteBuffer name = Rw.find(texture.children(), Rw.STRING).data();
				raster = dictionary.get(Archive.text(name.duplicate(), name.remaining()));
			} else if (!dictionary.isEmpty()) {
				raster = dictionary.getOrDefault("torso", dictionary.values().iterator().next());
			}
			result.add(new Paint(raster == null ? null : Texture.read(raster), head.get(4) & 255, head.get(5) & 255, head.get(6) & 255,
					under));
		}
		return result;
	}

	private static Skin paint(Figure figure, boolean slim) {
		float top = Float.NEGATIVE_INFINITY;
		float sole = Float.POSITIVE_INFINITY;
		float[][] arms = {{Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY}, {Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY}};
		for (Triangle triangle : figure.triangles) {
			for (int k = 2; k < 15; k += 5) {
				float z = triangle.corners[k];
				if (triangle.limb == RIGHT_ARM || triangle.limb == LEFT_ARM) {
					float[] arm = arms[triangle.limb - RIGHT_ARM];
					arm[0] = Math.min(arm[0], z);
					arm[1] = Math.max(arm[1], z);
				} else {
					top = Math.max(top, z);
					sole = Math.min(sole, z);
				}
			}
		}
		float neck = figure.shoulder + 0.03f;
		for (float[] arm : arms) {
			arm[1] = Math.min(arm[1], figure.shoulder + 0.05f); // cloth above it reaches the collar
		}
		float chin = Float.isNaN(figure.chin) ? neck + 0.06f : figure.chin;
		float waist = figure.hip - 0.02f;
		Skin skin = new Skin(64 * SCALE, new byte[64 * SCALE * 64 * SCALE * 4], slim);
		int wide = slim ? 3 : 4;
		box(skin, figure, HEAD, 0, 0, 8, 8, 8, chin, top);
		box(skin, figure, TRUNK, 16, 16, 8, 12, 4, waist, neck);
		box(skin, figure, RIGHT_ARM, 40, 16, wide, 12, 4, arms[0][0], arms[0][1]);
		box(skin, figure, LEFT_ARM, 32, 48, wide, 12, 4, arms[1][0], arms[1][1]);
		box(skin, figure, RIGHT_LEG, 0, 16, 4, 12, 4, sole, waist);
		box(skin, figure, LEFT_LEG, 16, 48, 4, 12, 4, sole, waist);
		return skin;
	}

	/** Paints the six faces of a box from the part of the figure between two heights. */
	private static void box(Skin skin, Figure figure, int limb, int u, int v, int w, int h, int d, float low, float high) {
		face(skin, figure, limb, FROM_RIGHT, u, v + d, d, h, low, high);
		face(skin, figure, limb, FROM_FRONT, u + d, v + d, w, h, low, high);
		face(skin, figure, limb, FROM_LEFT, u + d + w, v + d, d, h, low, high);
		face(skin, figure, limb, FROM_BACK, u + d + w + d, v + d, w, h, low, high);
		face(skin, figure, limb, FROM_ABOVE, u + d, v, w, d, low, high);
		face(skin, figure, limb, FROM_BELOW, u + d + w, v, w, d, low, high);
	}

	/** Whether the triangle belongs on the box: long hair also on the back, coats and skirts on the legs under them. */
	private static boolean shown(int box, int limb) {
		return switch (box) {
			case HEAD, RIGHT_ARM, LEFT_ARM -> limb == box;
			case RIGHT_LEG, LEFT_LEG -> limb == box || limb == TRUNK;
			default -> limb != RIGHT_ARM && limb != LEFT_ARM;
		};
	}

	private static void face(Skin skin, Figure figure, int box, int view, int u, int v, int w, int h, float low, float high) {
		boolean flat = view >= FROM_ABOVE;
		// Picture axes: across to the right, down, and towards the viewer.
		int across = view == FROM_RIGHT || view == FROM_LEFT ? 1 : 0;
		float acrossSign = view == FROM_RIGHT || view == FROM_BACK ? 1 : -1;
		int down = flat ? 1 : 2;
		float downSign = flat ? 1 : -1;
		int near = flat ? 2 : 1 - across;
		float nearSign = view == FROM_RIGHT || view == FROM_FRONT || view == FROM_ABOVE ? 1 : -1;
		// A limb is open where it was cut off: from its end only the nearest third is looked at, not the hand inside a sleeve.
		float third = box == HEAD ? high - low : (high - low) / 3;
		float floor = view == FROM_ABOVE ? high - third : low;
		float ceiling = view == FROM_BELOW ? low + third : view == FROM_ABOVE ? high + third : high;
		float side = box == RIGHT_LEG ? 1 : box == LEFT_LEG ? -1 : 0;

		List<Triangle> triangles = new ArrayList<>();
		float left = Float.POSITIVE_INFINITY;
		float right = Float.NEGATIVE_INFINITY;
		float first = flat ? Float.POSITIVE_INFINITY : -high;
		float last = flat ? Float.NEGATIVE_INFINITY : -low;
		for (Triangle triangle : figure.triangles) {
			float[] p = triangle.corners;
			if (shown(box, triangle.limb) && Math.max(p[2], Math.max(p[7], p[12])) >= low && Math.min(p[2], Math.min(p[7], p[12])) <= high) {
				triangles.add(triangle);
				for (int k = 0; k < 15; k += 5) {
					left = Math.min(left, p[k + across] * acrossSign);
					right = Math.max(right, p[k + across] * acrossSign);
					if (flat) {
						first = Math.min(first, p[k + 1]);
						last = Math.max(last, p[k + 1]);
					}
				}
			}
		}
		int width = w * SCALE * FINE;
		int height = h * SCALE * FINE;
		float[] depth = new float[width * height];
		Arrays.fill(depth, Float.NEGATIVE_INFINITY);
		int[] colours = new int[width * height];
		float stepX = (right - left) / width;
		float stepY = (last - first) / height;
		for (Triangle triangle : triangles) {
			float[] p = triangle.corners;
			float[] sx = new float[3];
			float[] sy = new float[3];
			for (int k = 0; k < 3; k++) {
				sx[k] = (p[k * 5 + across] * acrossSign - left) / stepX - 0.5f;
				sy[k] = (p[k * 5 + down] * downSign - first) / stepY - 0.5f;
			}
			float area = (sx[1] - sx[0]) * (sy[2] - sy[0]) - (sx[2] - sx[0]) * (sy[1] - sy[0]);
			if (area > -1e-6f) {
				continue; // turned away: the inside shows where the neck and the arms were cut off
			}
			int y1 = Math.min(height - 1, (int) Math.floor(Math.max(sy[0], Math.max(sy[1], sy[2]))));
			int x1 = Math.min(width - 1, (int) Math.floor(Math.max(sx[0], Math.max(sx[1], sx[2]))));
			for (int y = Math.max(0, (int) Math.ceil(Math.min(sy[0], Math.min(sy[1], sy[2])))); y <= y1; y++) {
				for (int x = Math.max(0, (int) Math.ceil(Math.min(sx[0], Math.min(sx[1], sx[2])))); x <= x1; x++) {
					float b = ((x - sx[0]) * (sy[2] - sy[0]) - (sx[2] - sx[0]) * (y - sy[0])) / area;
					float c = ((sx[1] - sx[0]) * (y - sy[0]) - (x - sx[0]) * (sy[1] - sy[0])) / area;
					float a = 1 - b - c;
					if (a < 0 || b < 0 || c < 0) {
						continue;
					}
					float distance = (p[near] * a + p[5 + near] * b + p[10 + near] * c) * nearSign - triangle.paint.under;
					float z = p[2] * a + p[7] * b + p[12] * c;
					float offset = (p[0] * a + p[5] * b + p[10] * c) * side;
					int at = y * width + x;
					if (distance <= depth[at] || z < floor || z > ceiling || offset < 0) {
						continue;
					}
					int colour = sample(triangle.paint, p[3] * a + p[8] * b + p[13] * c, p[4] * a + p[9] * b + p[14] * c);
					if (colour != 0) {
						depth[at] = distance;
						colours[at] = colour;
					}
				}
			}
		}
		lay(skin, stretch(colours, width, height, flat, box != HEAD ? 0 : view == FROM_RIGHT ? PROFILE : view == FROM_LEFT ? -PROFILE : 0), u * SCALE, v * SCALE, w * SCALE, h * SCALE);
	}

	/** Opaque ARGB, or 0 where the texture is cut out. */
	private static int sample(Paint paint, float u, float v) {
		int red = paint.red;
		int green = paint.green;
		int blue = paint.blue;
		Texture texture = paint.texture;
		if (texture != null) {
			int x = Math.min((int) ((u - Math.floor(u)) * texture.width), texture.width - 1);
			int y = Math.min((int) ((v - Math.floor(v)) * texture.height), texture.height - 1);
			byte[] pixels = texture.levels.getFirst();
			int at = (y * texture.width + x) * 4;
			if ((pixels[at + 3] & 255) < 100) {
				return 0;
			}
			red = red * (pixels[at] & 255) / 255;
			green = green * (pixels[at + 1] & 255) / 255;
			blue = blue * (pixels[at + 2] & 255) / 255;
		}
		return 0xFF000000 | red << 16 | green << 8 | blue;
	}

	/**
	 * Widens every row to the edges of the face, so that a round body leaves no holes in the box.
	 *
	 * @param crop leave out narrow rows at both ends: a nose seen from above would become a stripe
	 * @param cut  share of the width left out at the right edge, or at the left one when negative
	 */
	private static int[] stretch(int[] colours, int width, int height, boolean crop, float cut) {
		float[] from = new float[height];
		float[] to = new float[height];
		int rows = 0;
		float[] widths = new float[height];
		for (int y = 0; y < height; y++) {
			int left = 0;
			int right = width - 1;
			while (left < width && colours[y * width + left] == 0) {
				left++;
			}
			while (right > left && colours[y * width + right] == 0) {
				right--;
			}
			from[y] = left;
			to[y] = right;
			if (left < width) {
				widths[rows++] = right - left;
			}
		}
		int[] result = new int[colours.length];
		if (rows == 0) {
			return result;
		}
		Arrays.sort(widths, 0, rows);
		float usual = widths[rows / 2];
		int smooth = Math.max(1, height / 24);
		int first = 0;
		int last = height - 1;
		while (crop && to[first] - from[first] < usual * 0.7f) {
			first++;
		}
		while (crop && to[last] - from[last] < usual * 0.7f) {
			last--;
		}
		for (int y = 0; y < height; y++) {
			int row = nearest(from, first + y * (last - first) / (height - 1), width);
			float left = 0;
			float right = 0;
			int count = 0;
			for (int i = Math.max(0, row - smooth); i <= Math.min(height - 1, row + smooth); i++) {
				if (from[i] < width) {
					left += from[i];
					right += to[i];
					count++;
				}
			}
			float middle = (left + right) / count / 2;
			// Narrow rows such as the chin keep most of their proportions; the outermost samples are seen edge on.
			float half = Math.max((right - left) / count, usual * 0.8f) / 2 * 0.95f;
			for (int x = 0; x < width; x++) {
				float share = (x + 0.5f) / width * (1 - Math.abs(cut)) + Math.max(0, -cut);
				float wanted = middle + (share * 2 - 1) * half;
				result[y * width + x] = closest(colours, row * width, Math.round(Math.clamp(wanted, from[row], to[row])), width);
			}
		}
		return result;
	}

	private static int nearest(float[] from, int row, int width) {
		for (int step = 0;; step++) {
			if (row - step >= 0 && from[row - step] < width) {
				return row - step;
			}
			if (row + step < from.length && from[row + step] < width) {
				return row + step;
			}
		}
	}

	private static int closest(int[] colours, int row, int x, int width) {
		for (int step = 0;; step++) {
			if (x - step >= 0 && colours[row + x - step] != 0) {
				return colours[row + x - step];
			}
			if (x + step < width && colours[row + x + step] != 0) {
				return colours[row + x + step];
			}
		}
	}

	private static void lay(Skin skin, int[] picture, int u, int v, int w, int h) {
		for (int y = 0; y < h; y++) {
			for (int x = 0; x < w; x++) {
				int red = 0;
				int green = 0;
				int blue = 0;
				for (int i = 0; i < FINE * FINE; i++) {
					int colour = picture[(y * FINE + i / FINE) * w * FINE + x * FINE + i % FINE];
					red += colour >> 16 & 255;
					green += colour >> 8 & 255;
					blue += colour & 255;
				}
				int at = ((v + y) * skin.size + u + x) * 4;
				skin.rgba[at] = (byte) (red / (FINE * FINE));
				skin.rgba[at + 1] = (byte) (green / (FINE * FINE));
				skin.rgba[at + 2] = (byte) (blue / (FINE * FINE));
				skin.rgba[at + 3] = -1;
			}
		}
	}
}
