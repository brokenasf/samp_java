package run.samp.gta.map;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;

import run.samp.gta.io.Archive;
import run.samp.gta.io.Rw;
import run.samp.gta.model.Mesh;

/** A model of the map with parts that a clip turns without end: windmills, oil pumps, signs. Its lines are in the "anim" sections. */
public final class Machine {
	/** Stands between the name of a model and the number of its part. */
	static final char PART = '#';
	private static final int ANP3 = 0x33504E41;
	/** A key: four shorts of a quaternion, a time and, for the second kind, three of a place. */
	private static final int TURN = 3;
	private static final int MOTION = 4;

	private record Track(boolean moves, int stride, short[] keys) {
		float time(int key) {
			return keys[key * stride + 4] / 60f;
		}

		int last() {
			return keys.length / stride - 1;
		}
	}

	/** One geometry that moves; its model has only this one. */
	public record Part(GtaMap.Model model, int frame) {
	}

	public final List<Part> parts = new ArrayList<>();
	private final ByteBuffer frames;
	private final Map<Integer, Track> tracks = new HashMap<>();
	private float duration;

	private Machine(ByteBuffer frames) {
		this.frames = frames;
	}

	/** Null when no part of the model moves. */
	static @Nullable Machine read(GtaMap.Model model, ByteBuffer dff, ByteBuffer ifp) {
		List<Rw.Section> sections = Mesh.clump(dff);
		List<Rw.Section> list = Rw.find(sections, Rw.FRAME_LIST).children();
		Machine machine = new Machine(list.getFirst().data());
		machine.clip(model.name(), Mesh.names(list), ifp.duplicate().order(ByteOrder.LITTLE_ENDIAN));
		int number = 0;
		for (Rw.Section section : sections) {
			if (section.kind() == Rw.ATOMIC) {
				int frame = section.children().getFirst().data().getInt(0);
				if (machine.moves(frame)) {
					machine.parts.add(new Part(new GtaMap.Model(model.id(), model.name() + PART + number, model.txd(), model.distance(), model.flags(), true,
							model.on(), model.off(), null), frame));
				}
				number++;
			}
		}
		return machine.parts.isEmpty() || machine.duration <= 0 ? null : machine;
	}

	private void clip(String model, List<String> names, ByteBuffer in) {
		if (in.remaining() < 36 || in.getInt() != ANP3) {
			return;
		}
		in.position(in.position() + 28);
		for (int clips = in.getInt(); clips > 0; clips--) {
			boolean own = Archive.text(in, 24).equalsIgnoreCase(model);
			int bones = in.getInt();
			in.getInt();
			in.getInt();
			for (; bones > 0; bones--) {
				String bone = Archive.text(in, 24);
				int kind = in.getInt();
				int count = in.getInt();
				in.getInt();
				if (kind != TURN && kind != MOTION) {
					return;
				}
				int stride = kind == MOTION ? 8 : 5;
				short[] keys = new short[count * stride];
				in.asShortBuffer().get(keys);
				in.position(in.position() + keys.length * 2);
				for (int frame = 0; own && count > 0 && frame < names.size(); frame++) {
					if (names.get(frame).equalsIgnoreCase(bone)) {
						Track track = new Track(kind == MOTION, stride, keys);
						tracks.put(frame, track);
						duration = Math.max(duration, track.time(track.last()));
					}
				}
			}
			if (own) {
				return;
			}
		}
	}

	private int parent(int frame) {
		return frames.getInt(4 + frame * 56 + 48);
	}

	/** The frame is turned by the clip, itself or with one above it. */
	boolean moves(int frame) {
		for (int at = frame; at >= 0 && parent(at) >= 0; at = parent(at)) {
			if (tracks.containsKey(at)) {
				return true;
			}
		}
		return false;
	}

	/** Rows right, up, at and the place of a part relative to the model at a time in seconds. */
	private float[] matrix(int frame, float seconds) {
		float[] result = null;
		// The root frame is the place of the model itself.
		for (int at = frame; parent(at) >= 0; at = parent(at)) {
			float[] local = new float[12];
			for (int i = 0; i < 12; i++) {
				local[i] = frames.getFloat(4 + at * 56 + i * 4);
			}
			Track track = tracks.get(at);
			if (track != null) {
				turn(track, seconds, local);
			}
			result = result == null ? local : Mesh.multiply(result, local);
		}
		return result;
	}

	private static void turn(Track track, float seconds, float[] local) {
		int next = 0;
		while (next < track.last() && track.time(next) <= seconds) {
			next++;
		}
		int before = Math.max(0, next - 1);
		float span = track.time(next) - track.time(before);
		float part = span <= 0 ? 1 : Math.clamp((seconds - track.time(before)) / span, 0, 1);
		int a = before * track.stride;
		int b = next * track.stride;
		short[] k = track.keys;
		float dot = 0;
		for (int i = 0; i < 4; i++) {
			dot += (float) k[a + i] * k[b + i];
		}
		float[] q = new float[4];
		for (int i = 0; i < 4; i++) {
			q[i] = k[a + i] * (1 - part) + k[b + i] * part * (dot < 0 ? -1 : 1);
		}
		System.arraycopy(new Transform().quaternion(q[0], q[1], q[2], q[3]).m, 0, local, 0, 9);
		for (int i = 0; track.moves && i < 3; i++) {
			local[9 + i] = (k[a + 5 + i] * (1 - part) + k[b + 5 + i] * part) / 1024;
		}
	}

	/** Puts a part of the model that stands at the place where it is at the time. */
	public void place(Part part, Transform model, double seconds, Transform out) {
		float[] m = matrix(part.frame, (float) (seconds % duration));
		for (int row = 0; row < 3; row++) {
			float a = m[row * 3];
			float b = m[row * 3 + 1];
			float c = m[row * 3 + 2];
			out.m[row * 3] = model.worldX(a, b, c) - model.x;
			out.m[row * 3 + 1] = model.worldY(a, b, c) - model.y;
			out.m[row * 3 + 2] = model.worldZ(a, b, c) - model.z;
		}
		out.position(model.worldX(m[9], m[10], m[11]), model.worldY(m[9], m[10], m[11]), model.worldZ(m[9], m[10], m[11]));
	}
}
