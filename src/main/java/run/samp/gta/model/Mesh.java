package run.samp.gta.model;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

import run.samp.gta.io.Archive;
import run.samp.gta.io.Rw;

/** Triangles of a DFF model in game axes, grouped by material. */
public final class Mesh {
	/** rgba is the material colour; texture is null for untextured materials. */
	public record Material(String texture, int red, int green, int blue, int alpha) {
	}

	/** Consecutive indices drawn with one material; slot is its number in the geometry, as servers address it. */
	public record Part(int slot, Material material, int first, int count) {
	}

	public float[] positions = {};
	public float[] coords = {};
	/** Directions for the light of the frame; zero where the light is baked into the colours. */
	public float[] normals = {};
	/** RGBA bytes of the baked daylight; white when the model has none. */
	public byte[] colours = {};
	/** The same for the night; shorter than the others when the last vertices have none. */
	public byte[] night = {};
	public int[] indices = {};
	public final List<Part> parts = new ArrayList<>();
	/** Lamps: place, colour from 0 to 1, size of the glow, reach of the light, 1 for those of a traffic light. */
	public final List<float[]> lamps = new ArrayList<>();
	/** Distance from the origin to the farthest vertex. */
	public float radius;
	/** Painted metal catches more light than walls. */
	public boolean shiny;
	/** Cubes to a metre when {@link Cubes} built it, otherwise 0. */
	public int cubes;
	/** Numbers of the parts that stayed flat there, as wire does. */
	public final java.util.BitSet flat = new java.util.BitSet();

	private static final Pattern HIDDEN = Pattern.compile(".*_(dam|l1|l2|vlo)|extra\\d|.*gunflash.*");

	/** How a lamp of a traffic light shines. */
	private static final int TRAFFIC = 7;
	/** Flag of the lamps that burn at night. */
	private static final int NIGHT_LAMP = 64;

	private record Atomic(int frame, int geometry) {
	}

	/** Static models show one undamaged atomic; animated ones are assembled from their frames. */
	public static Mesh read(ByteBuffer data, boolean assembled) {
		return read(data, assembled, null);
	}

	/** One part of a machine, without its place. */
	public static Mesh part(ByteBuffer data, int number) {
		List<Rw.Section> parts = clump(data);
		int geometry = parts.stream().filter(s -> s.kind() == Rw.ATOMIC).skip(number).findFirst().orElseThrow().children().getFirst().data().getInt(4);
		Mesh mesh = new Mesh();
		mesh.append(Rw.find(parts, Rw.GEOMETRY_LIST).children().stream().filter(s -> s.kind() == Rw.GEOMETRY).skip(geometry).findFirst().orElseThrow(), null);
		mesh.measure();
		return mesh;
	}

	/** apart: numbers of frames that are drawn separately, or null. */
	public static Mesh read(ByteBuffer data, boolean assembled, java.util.function.@Nullable IntPredicate apart) {
		List<Rw.Section> parts = clump(data);
		List<Rw.Section> frames = Rw.find(parts, Rw.FRAME_LIST).children();
		List<Rw.Section> geometries = Rw.find(parts, Rw.GEOMETRY_LIST).children().stream()
				.filter(s -> s.kind() == Rw.GEOMETRY).toList();
		List<String> names = names(frames);
		Mesh mesh = new Mesh();
		for (Rw.Section section : parts) {
			if (section.kind() != Rw.ATOMIC) {
				continue;
			}
			ByteBuffer head = section.children().getFirst().data();
			Atomic atomic = new Atomic(head.getInt(0), head.getInt(4));
			String name = atomic.frame < names.size() ? names.get(atomic.frame) : "";
			if (HIDDEN.matcher(name).matches() || apart != null && apart.test(atomic.frame)) {
				continue;
			}
			mesh.append(geometries.get(atomic.geometry), assembled ? matrix(frames.getFirst().data(), atomic.frame) : null);
			if (!assembled) {
				break;
			}
		}
		mesh.measure();
		return mesh;
	}

	/** The colours of the model make this part transparent. */
	public static boolean soft(Mesh mesh, Part part) {
		if (part.material.alpha < 250) {
			return true;
		}
		for (int i = part.first; i < part.first + part.count; i++) {
			if ((mesh.colours[mesh.indices[i] * 4 + 3] & 255) < 250) {
				return true;
			}
		}
		return false;
	}

	/** A static model after a blow: the atomic whose name ends with _dam if there is one, and no light. */
	public static Mesh broken(ByteBuffer data, boolean assembled) {
		List<Rw.Section> parts = clump(data);
		List<String> names = names(Rw.find(parts, Rw.FRAME_LIST).children());
		Mesh mesh = new Mesh();
		for (Rw.Section section : parts) {
			ByteBuffer head = section.kind() == Rw.ATOMIC ? section.children().getFirst().data() : null;
			if (head != null && !assembled && head.getInt(0) < names.size() && names.get(head.getInt(0)).endsWith("_dam")) {
				mesh.append(Rw.find(parts, Rw.GEOMETRY_LIST).children().stream().filter(s -> s.kind() == Rw.GEOMETRY).skip(head.getInt(4)).findFirst().orElseThrow(), null);
				mesh.measure();
				break;
			}
		}
		mesh = mesh.parts.isEmpty() ? read(data, assembled) : mesh;
		mesh.lamps.clear();
		return mesh;
	}

	/** Call once after the last geometry. */
	public void measure() {
		Smoothing.apply(this);
		float far = 0;
		for (int i = 0; i < positions.length; i += 3) {
			far = Math.max(far, positions[i] * positions[i] + positions[i + 1] * positions[i + 1] + positions[i + 2] * positions[i + 2]);
		}
		radius = (float) Math.sqrt(far);
	}

	public static List<Rw.Section> clump(ByteBuffer data) {
		Rw.Section clump = Rw.find(Rw.sections(data), Rw.CLUMP);
		if (clump == null) {
			throw new IllegalArgumentException("no clump");
		}
		return clump.children();
	}

	public static List<String> names(List<Rw.Section> frames) {
		List<String> names = new ArrayList<>();
		for (Rw.Section section : frames) {
			if (section.kind() == Rw.EXTENSION) {
				Rw.Section name = Rw.find(section.children(), Rw.FRAME_NAME);
				names.add(name == null ? "" : Archive.text(name.data().duplicate(), name.data().remaining()));
			}
		}
		return names;
	}

	/** Rows right, up, at, position of the frame relative to the model. */
	public static float[] matrix(ByteBuffer frames, int index) {
		float[] result = null;
		while (index >= 0) {
			int at = 4 + index * 56;
			float[] local = new float[12];
			for (int i = 0; i < 12; i++) {
				local[i] = frames.getFloat(at + i * 4);
			}
			int parent = frames.getInt(at + 48);
			if (parent < 0) {
				break; // the root frame is replaced by the placement
			}
			result = result == null ? local : multiply(result, local);
			index = parent;
		}
		return result;
	}

	public static float[] multiply(float[] a, float[] b) {
		float[] r = new float[12];
		for (int row = 0; row < 4; row++) {
			for (int col = 0; col < 3; col++) {
				r[row * 3 + col] = a[row * 3] * b[col] + a[row * 3 + 1] * b[3 + col] + a[row * 3 + 2] * b[6 + col]
						+ (row == 3 ? b[9 + col] : 0);
			}
		}
		return r;
	}

	public void append(Rw.Section geometry, float[] matrix) {
		List<Rw.Section> sections = geometry.children();
		ByteBuffer body = sections.getFirst().data();
		int flags = body.getInt(0);
		int triangles = body.getInt(4);
		int vertices = body.getInt(8);
		if ((flags & 0x01000000) != 0) {
			throw new IllegalArgumentException("platform-native geometry");
		}
		int at = 16 + (geometry.version() < 0x34000 ? 12 : 0);
		int base = positions.length / 3;
		int firstIndex = indices.length;
		positions = Arrays.copyOf(positions, (base + vertices) * 3);
		coords = Arrays.copyOf(coords, (base + vertices) * 2);
		normals = Arrays.copyOf(normals, (base + vertices) * 3);
		colours = Arrays.copyOf(colours, (base + vertices) * 4);
		indices = Arrays.copyOf(indices, firstIndex + triangles * 3);
		if ((flags & 8) != 0) {
			body.get(at, colours, base * 4, vertices * 4);
			at += vertices * 4;
		} else {
			Arrays.fill(colours, base * 4, colours.length, (byte) -1);
		}
		int sets = flags >> 16 & 255;
		if (sets == 0) {
			sets = (flags & 0x80) != 0 ? 2 : (flags & 4) != 0 ? 1 : 0;
		}
		if (sets > 0) {
			for (int i = 0; i < vertices * 2; i++) {
				coords[base * 2 + i] = body.getFloat(at + i * 4);
			}
		}
		at += sets * vertices * 8;
		int faces = at;
		at += triangles * 8 + 24;
		for (int i = 0; i < vertices; i++) {
			float x = body.getFloat(at + i * 12);
			float y = body.getFloat(at + i * 12 + 4);
			float z = body.getFloat(at + i * 12 + 8);
			int to = (base + i) * 3;
			if (matrix == null) {
				positions[to] = x;
				positions[to + 1] = y;
				positions[to + 2] = z;
			} else {
				for (int c = 0; c < 3; c++) {
					positions[to + c] = x * matrix[c] + y * matrix[3 + c] + z * matrix[6 + c] + matrix[9 + c];
				}
			}
		}
		if ((flags & 8) == 0) {
			int from = at + vertices * 12;
			boolean present = (flags & 0x10) != 0 && from + vertices * 12 <= body.limit();
			for (int i = 0; i < vertices; i++) {
				for (int c = 0; c < 3; c++) {
					float normal = present ? body.getFloat(from + i * 12 + c * 4) : Float.NaN;
					for (int row = 0; row < 3; row++) {
						normals[(base + i) * 3 + row] += matrix == null ? row == c ? normal : 0 : normal * matrix[c * 3 + row];
					}
				}
			}
		}
		List<Material> materials = materials(Rw.find(sections, Rw.MATERIAL_LIST).children());
		Rw.Section extension = Rw.find(sections, Rw.EXTENSION);
		Rw.Section effects = extension == null ? null : Rw.find(extension.children(), Rw.EFFECTS);
		if (effects != null && matrix == null) {
			lamps(effects.data());
		}
		Rw.Section dark = extension == null ? null : Rw.find(extension.children(), Rw.NIGHT);
		if (dark != null && dark.data().remaining() >= 4 + vertices * 4 && dark.data().getInt(0) != 0 && (flags & 8) != 0) {
			night = Arrays.copyOf(night, (base + vertices) * 4);
			dark.data().get(4, night, base * 4, vertices * 4);
		}
		Rw.Section split = extension == null ? null : Rw.find(extension.children(), Rw.BIN_MESH);
		if (split != null) {
			split(split.data(), base, materials);
			return;
		}
		int next = firstIndex;
		for (int slot = 0; slot < materials.size(); slot++) {
			int start = next;
			for (int i = 0; i < triangles; i++) {
				int face = faces + i * 8;
				if (Short.toUnsignedInt(body.getShort(face + 4)) == slot) {
					indices[next++] = base + Short.toUnsignedInt(body.getShort(face + 2));
					indices[next++] = base + Short.toUnsignedInt(body.getShort(face));
					indices[next++] = base + Short.toUnsignedInt(body.getShort(face + 6));
				}
			}
			if (next > start) {
				parts.add(new Part(slot, materials.get(slot), start, next - start));
			}
		}
		indices = Arrays.copyOf(indices, next);
	}

	private void lamps(ByteBuffer in) {
		int at = 4;
		for (int i = 0; i < in.getInt(0) && at + 20 <= in.limit(); i++) {
			int size = in.getInt(at + 16);
			if (in.getInt(at + 12) == 0 && size >= 76 && at + 20 + size <= in.limit()) {
				int light = at + 20;
				float glow = in.getFloat(light + 12);
				boolean traffic = in.get(light + 20) == TRAFFIC;
				if ((in.get(light + 24) & NIGHT_LAMP) != 0 && glow > 0) {
					lamps.add(new float[] {in.getFloat(at), in.getFloat(at + 4), in.getFloat(at + 8), (in.get(light) & 255) / 255f,
							(in.get(light + 1) & 255) / 255f, (in.get(light + 2) & 255) / 255f, glow, in.getFloat(light + 8), traffic ? 1 : 0});
				}
			}
			at += 20 + size;
		}
	}

	/** Triangles as the game draws them; the materials next to the faces of the geometry are often empty. */
	private void split(ByteBuffer in, int base, List<Material> materials) {
		boolean strip = in.getInt(0) == 1;
		int meshes = in.getInt(4);
		int total = in.getInt(8);
		int at = 12;
		int first = parts.isEmpty() ? 0 : parts.getLast().first + parts.getLast().count;
		indices = Arrays.copyOf(indices, first + total * (strip ? 3 : 1));
		int next = first;
		for (int i = 0; i < meshes; i++) {
			int count = in.getInt(at);
			int slot = in.getInt(at + 4);
			at += 8;
			int start = next;
			for (int k = 0; k + 2 < count; k += strip ? 1 : 3) {
				int a = in.getInt(at + k * 4);
				int b = in.getInt(at + k * 4 + 4);
				int c = in.getInt(at + k * 4 + 8);
				if (a != b && b != c && a != c) {
					boolean turned = strip && (k & 1) != 0;
					indices[next++] = base + (turned ? b : a);
					indices[next++] = base + (turned ? a : b);
					indices[next++] = base + c;
				}
			}
			at += count * 4;
			if (next > start) {
				parts.add(new Part(slot, materials.get(slot), start, next - start));
			}
		}
		indices = Arrays.copyOf(indices, next);
	}

	private static List<Material> materials(List<Rw.Section> sections) {
		ByteBuffer references = sections.getFirst().data();
		List<Material> result = new ArrayList<>();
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
			Rw.Section name = texture == null ? null : Rw.find(texture.children(), Rw.STRING);
			result.add(new Material(name == null ? null : Archive.text(name.data().duplicate(), name.data().remaining()),
					head.get(4) & 255, head.get(5) & 255, head.get(6) & 255, head.get(7) & 255));
		}
		return result;
	}
}
