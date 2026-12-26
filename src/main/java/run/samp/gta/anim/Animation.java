package run.samp.gta.anim;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import run.samp.gta.io.Archive;

/** One clip of an ANP3 (.ifp) library. */
public final class Animation {
	/** Bone ids of the body are below this; faces and clothes above it are not kept. */
	static final int BONES = 55;
	private static final int ANP3 = 0x33504E41;
	/** Key kinds: rotation and time, or the same with a translation. */
	private static final int ROTATION = 3;
	private static final int MOTION = 4;

	/** Rotations by bone id and the root offset from the middle of the ped, metres. */
	public static final class Pose {
		/** x, y, z, w; all zero for bones that no clip has set. */
		final float[] rotations = new float[BONES * 4];
		public float x;
		public float y;
		public float z;

		public Pose set(Pose other) {
			System.arraycopy(other.rotations, 0, rotations, 0, rotations.length);
			x = other.x;
			y = other.y;
			z = other.z;
			return this;
		}

		/** Moves towards the other pose; weight 1 gives the other pose. */
		public void blend(Pose other, float weight) {
			for (int bone = 0; bone < BONES; bone++) {
				slerp(rotations, bone * 4, other.rotations, bone * 4, weight);
			}
			x += (other.x - x) * weight;
			y += (other.y - y) * weight;
			z += (other.z - z) * weight;
		}
	}

	/** keys: qx, qy, qz, qw, time and, when moving, x, y, z. */
	private record Track(int bone, boolean moving, short[] keys) {
		int stride() {
			return moving ? 8 : 5;
		}

		float time(int key) {
			return keys[key * stride() + 4] / 60f;
		}
	}

	public final String name;
	/** Seconds. */
	public final float duration;
	private final List<Track> tracks;

	private Animation(String name, List<Track> tracks) {
		this.name = name;
		this.tracks = tracks;
		float last = 0;
		for (Track track : tracks) {
			last = Math.max(last, track.time(track.keys.length / track.stride() - 1));
		}
		duration = last;
	}

	/** A clip of one motionless pose; a bone is its id and the quaternion x, y, z, w. */
	static Animation still(String name, float[][] bones) {
		List<Track> tracks = new ArrayList<>();
		for (float[] bone : bones) {
			short[] key = new short[5];
			for (int i = 0; i < 4; i++) {
				key[i] = (short) Math.round(bone[1 + i] * 4096);
			}
			tracks.add(new Track((int) bone[0], false, key));
		}
		return new Animation(name, tracks);
	}

	/** Clips of a library by lower-case name. */
	public static Map<String, Animation> read(ByteBuffer source) throws IOException {
		ByteBuffer data = source.duplicate().order(ByteOrder.LITTLE_ENDIAN);
		if (data.remaining() < 36 || data.getInt() != ANP3) {
			throw new IOException("not an ANP3 library");
		}
		data.getInt(); // bytes that follow
		Archive.text(data, 24);
		int count = data.getInt();
		Map<String, Animation> clips = new HashMap<>();
		for (int i = 0; i < count; i++) {
			String name = Archive.text(data, 24);
			int bones = data.getInt();
			data.getInt(); // bytes of keys
			data.getInt(); // 1 for the packed keys below, 0 for plain floats of some map objects
			List<Track> tracks = new ArrayList<>(bones);
			for (int j = 0; j < bones; j++) {
				Archive.text(data, 24);
				int kind = data.getInt();
				int keys = data.getInt();
				int bone = data.getInt();
				if (kind != ROTATION && kind != MOTION) {
					throw new IOException(name + ": unknown key kind " + kind);
				}
				short[] values = new short[keys * (kind == MOTION ? 8 : 5)];
				data.asShortBuffer().get(values);
				data.position(data.position() + values.length * 2);
				if (bone >= 0 && bone < BONES && keys > 0) {
					tracks.add(new Track(bone, kind == MOTION, values));
				}
			}
			clips.putIfAbsent(name, new Animation(name, tracks));
		}
		return clips;
	}

	/** False for clips of the upper body only: walking goes on under them. */
	public boolean legs() {
		return tracks.stream().anyMatch(track -> track.bone == 41 || track.bone == 51);
	}

	/** Where the middle of the body is at a moment: right, forward, up. */
	public float[] root(float time) {
		Pose at = new Pose();
		sample(Math.min(time, duration), false, at);
		return new float[] {at.x, at.y, at.z};
	}

	/** Metres per second that the body goes forward in the clip. */
	double speed() {
		for (Track track : tracks) {
			if (track.moving && track.bone == 0) {
				int last = track.keys.length - track.stride();
				return duration <= 0 ? 0 : (track.keys[last + 6] - track.keys[6]) / 1024.0 / duration;
			}
		}
		return 0;
	}

	/** Writes the bones this clip moves and leaves the others as they are. */
	public void sample(float time, boolean loop, Pose pose) {
		if (loop && duration > 0) {
			time %= duration;
		}
		float[] end = new float[4];
		for (Track track : tracks) {
			int stride = track.stride();
			int last = track.keys.length / stride - 1;
			int next = 0;
			while (next < last && track.time(next) <= time) {
				next++;
			}
			int previous = Math.max(next - 1, 0);
			float span = track.time(next) - track.time(previous);
			float part = span <= 0 ? 1 : Math.clamp((time - track.time(previous)) / span, 0, 1);
			int a = previous * stride;
			int b = next * stride;
			int at = track.bone * 4;
			for (int i = 0; i < 4; i++) {
				pose.rotations[at + i] = track.keys[a + i] / 4096f;
				end[i] = track.keys[b + i] / 4096f;
			}
			slerp(pose.rotations, at, end, 0, part);
			if (track.moving && track.bone == 0) {
				pose.x = lerp(track.keys[a + 5], track.keys[b + 5], part) / 1024;
				pose.y = lerp(track.keys[a + 6], track.keys[b + 6], part) / 1024;
				pose.z = lerp(track.keys[a + 7], track.keys[b + 7], part) / 1024;
			}
		}
	}

	private static float lerp(float a, float b, float part) {
		return a + (b - a) * part;
	}

	/** Shortest way from a to b, stored in a. */
	private static void slerp(float[] a, int at, float[] b, int from, float part) {
		float dot = 0;
		for (int i = 0; i < 4; i++) {
			dot += a[at + i] * b[from + i];
		}
		float sign = dot < 0 ? -1 : 1;
		dot = Math.min(Math.abs(dot), 1);
		float first = 1 - part;
		float second = part;
		if (dot < 0.9995f) {
			double angle = Math.acos(dot);
			first = (float) (Math.sin(first * angle) / Math.sin(angle));
			second = (float) (Math.sin(second * angle) / Math.sin(angle));
		}
		for (int i = 0; i < 4; i++) {
			a[at + i] = a[at + i] * first + b[from + i] * second * sign;
		}
	}
}
