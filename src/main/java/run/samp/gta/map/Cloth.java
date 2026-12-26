package run.samp.gta.map;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import run.samp.gta.io.Archive;
import run.samp.gta.io.Rw;
import run.samp.gta.model.Mesh;

/** The canopy of the parachute: a model whose corners hang on bones. Every pose of its clips is a model of its own for the renderer. */
public final class Cloth {
	/** Stands before the clip and before the moment in the name of a model. */
	private static final char POSE = '@';
	private static final String LIBRARY = "parachute.ifp";
	private static final int ANP3 = 0x33504E41;
	private static final int BONES = 0x11E;
	private static final int SKIN = 0x116;
	/** Moments of the clips that are drawn, in a second. */
	private static final int RATE = 5;
	private static final int FRAME = 12;

	/** Keys of a bone: a quaternion, a time and a place. */
	private record Track(short[] keys) {
		private static final int STRIDE = 8;

		float time(int key) {
			return keys[key * STRIDE + 4] / 60f;
		}

		int last() {
			return keys.length / STRIDE - 1;
		}
	}

	private final Rw.Section geometry;
	private final ByteBuffer frames;
	/** Bones by frame, frames by the bone of the skin, places of the model on the bones. */
	private final int[] bones;
	private final int[] order;
	private final float[] bind;
	private final byte[] hangs;
	private final float[] weights;
	private final Map<String, Map<Integer, Track>> clips = new HashMap<>();

	Cloth(ByteBuffer dff, ByteBuffer ifp) {
		List<Rw.Section> clump = Mesh.clump(dff);
		List<Rw.Section> list = Rw.find(clump, Rw.FRAME_LIST).children();
		frames = list.getFirst().data();
		bones = new int[frames.getInt(0)];
		List<Integer> hierarchy = new ArrayList<>();
		int frame = 0;
		for (Rw.Section section : list) {
			if (section.kind() != Rw.EXTENSION) {
				continue;
			}
			Rw.Section bone = Rw.find(section.children(), BONES);
			bones[frame++] = bone == null ? -1 : bone.data().getInt(4);
			for (int i = 0; bone != null && i < bone.data().getInt(8); i++) {
				hierarchy.add(bone.data().getInt(20 + i * 12));
			}
		}
		geometry = Rw.find(Rw.find(clump, Rw.GEOMETRY_LIST).children(), Rw.GEOMETRY);
		ByteBuffer skin = Rw.find(Rw.find(geometry.children(), Rw.EXTENSION).children(), SKIN).data();
		int count = skin.get(0) & 255;
		int vertices = geometry.children().getFirst().data().getInt(8);
		int at = 4 + (skin.get(1) & 255);
		hangs = new byte[vertices * 4];
		skin.get(at, hangs);
		weights = new float[vertices * 4];
		at += hangs.length;
		for (int i = 0; i < weights.length; i++) {
			weights[i] = skin.getFloat(at + i * 4);
		}
		at += weights.length * 4;
		order = new int[count];
		bind = new float[count * FRAME];
		for (int i = 0; i < count; i++) {
			for (int j = 0; j < bones.length; j++) {
				order[i] = bones[j] == hierarchy.get(i) ? j : order[i];
			}
			for (int c = 0; c < FRAME; c++) {
				bind[i * FRAME + c] = skin.getFloat(at + i * 64 + (c / 3 * 4 + c % 3) * 4);
			}
		}
		read(ifp);
	}

	private void read(ByteBuffer in) {
		if (in.getInt() != ANP3) {
			throw new IllegalArgumentException("not an ANP3 library");
		}
		in.position(in.position() + 28);
		for (int left = in.getInt(); left > 0; left--) {
			String name = Archive.text(in, 24);
			int count = in.getInt();
			in.position(in.position() + 8);
			Map<Integer, Track> tracks = new HashMap<>();
			for (; count > 0; count--) {
				in.position(in.position() + 24);
				boolean moves = in.getInt() == 4;
				short[] keys = new short[in.getInt() * (moves ? Track.STRIDE : 5)];
				int bone = in.getInt();
				in.asShortBuffer().get(keys);
				in.position(in.position() + keys.length * 2);
				if (moves) {
					tracks.put(bone, new Track(keys));
				}
			}
			clips.put(name, tracks);
		}
	}

	static boolean is(GtaMap.Model model) {
		return model.name().indexOf(POSE) >= 0;
	}

	static Cloth read(Archive archive, String model) {
		return new Cloth(archive.read(model + ".dff"), archive.read(LIBRARY));
	}

	/** Seconds of a clip. */
	public float duration(String clip) {
		float last = 0;
		for (Track track : clips.get(clip).values()) {
			last = Math.max(last, track.time(track.last()));
		}
		return last;
	}

	/** The canopy at a moment of a clip. */
	public static GtaMap.Model model(GtaMap.Model whole, String clip, float seconds) {
		String name = whole.name() + POSE + clip + POSE + Math.round(seconds * RATE);
		return new GtaMap.Model(whole.id(), name, whole.txd(), whole.distance(), whole.flags(), false, whole.on(), whole.off(), null);
	}

	/** All poses of a clip. */
	public List<GtaMap.Model> poses(GtaMap.Model whole, String clip) {
		List<GtaMap.Model> result = new ArrayList<>();
		for (int i = 0; i <= Math.round(duration(clip) * RATE); i++) {
			result.add(model(whole, clip, i / (float) RATE));
		}
		return result;
	}

	Mesh mesh(GtaMap.Model model) {
		String[] name = model.name().split(String.valueOf(POSE));
		Mesh mesh = new Mesh();
		mesh.append(geometry, null);
		bend(mesh.positions, clips.get(name[1]), Integer.parseInt(name[2]) / (float) RATE);
		mesh.measure();
		return mesh;
	}

	private void bend(float[] positions, Map<Integer, Track> clip, float seconds) {
		float[][] world = new float[bones.length][];
		for (int i = 0; i < bones.length; i++) {
			float[] local = new float[FRAME];
			for (int c = 0; c < FRAME; c++) {
				local[c] = frames.getFloat(4 + i * 56 + c * 4);
			}
			int parent = frames.getInt(4 + i * 56 + 48);
			Track track = clip.get(bones[i]);
			if (track != null) {
				turn(track, seconds, local);
			}
			world[i] = parent < 0 ? local : Mesh.multiply(local, world[parent]);
		}
		float[][] ways = new float[order.length][];
		for (int i = 0; i < ways.length; i++) {
			float[] back = new float[FRAME];
			System.arraycopy(bind, i * FRAME, back, 0, FRAME);
			ways[i] = Mesh.multiply(back, world[order[i]]);
		}
		for (int v = 0; v < positions.length / 3; v++) {
			float x = positions[v * 3];
			float y = positions[v * 3 + 1];
			float z = positions[v * 3 + 2];
			for (int c = 0; c < 3; c++) {
				float sum = 0;
				for (int i = v * 4; i < v * 4 + 4; i++) {
					float[] m = ways[weights[i] == 0 ? 0 : hangs[i] & 255];
					sum += weights[i] * (x * m[c] + y * m[3 + c] + z * m[6 + c] + m[9 + c]);
				}
				positions[v * 3 + c] = sum;
			}
		}
	}

	private static void turn(Track track, float seconds, float[] local) {
		int next = 0;
		while (next < track.last() && track.time(next) <= seconds) {
			next++;
		}
		int before = Math.max(0, next - 1);
		float span = track.time(next) - track.time(before);
		float part = span <= 0 ? 1 : Math.clamp((seconds - track.time(before)) / span, 0, 1);
		short[] k = track.keys;
		int a = before * Track.STRIDE;
		int b = next * Track.STRIDE;
		float dot = 0;
		for (int i = 0; i < 4; i++) {
			dot += (float) k[a + i] * k[b + i];
		}
		float[] q = new float[4];
		for (int i = 0; i < 4; i++) {
			q[i] = k[a + i] * (1 - part) + k[b + i] * part * (dot < 0 ? -1 : 1);
		}
		System.arraycopy(new Transform().quaternion(q[0], q[1], q[2], q[3]).m, 0, local, 0, 9);
		for (int i = 0; i < 3; i++) {
			local[9 + i] = (k[a + 5 + i] * (1 - part) + k[b + 5 + i] * part) / 1024;
		}
	}
}
