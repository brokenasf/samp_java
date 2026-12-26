package run.samp.gta.map;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Map;

import run.samp.gta.io.Archive;

/** Triangles of one collision model in game axes: nine floats each. Boxes and spheres become boxes of triangles. */
public final class Collision {
	private static final int[] BOX = {0, 1, 3, 0, 3, 2, 4, 6, 7, 4, 7, 5, 0, 4, 5, 0, 5, 1, 2, 3, 7, 2, 7, 6, 0, 2, 6, 0, 6, 4, 1, 5, 7, 1, 7, 3};

	public final float[] triangles;
	/** Middle and radius of every sphere. The triangles begin with the boxes made of them, {@link #SPHERE} for each. */
	public final float[] spheres;
	public static final int SPHERE = BOX.length / 3;
	/** Number in data/surfinfo.dat for every triangle. */
	public final byte[] surfaces;
	public final float radius;
	/** Box in the head of the model: the lowest corner, then the highest. */
	public final float[] box = new float[6];

	private Collision(Builder shape, ByteBuffer in, int bounds) {
		for (int i = 0; i < box.length; i++) {
			box[i] = in.getFloat(bounds + i * 4);
		}
		triangles = shape.values;
		surfaces = shape.surfaces;
		spheres = shape.spheres;
		float far = 0;
		for (int i = 0; i < triangles.length; i += 3) {
			far = Math.max(far, triangles[i] * triangles[i] + triangles[i + 1] * triangles[i + 1] + triangles[i + 2] * triangles[i + 2]);
		}
		radius = (float) Math.sqrt(far);
	}

	/** Reads every model of a .col file. */
	public static void read(ByteBuffer data, Map<String, Collision> out) {
		data.order(ByteOrder.LITTLE_ENDIAN);
		int at = 0;
		while (at + 32 <= data.limit()) {
			int magic = data.getInt(at);
			int version = magic == 0x4C4C4F43 ? 1 : (magic & 0xFFFFFF) == 0x4C4F43 ? (magic >>> 24) - '0' : 0;
			if (version == 0) {
				return;
			}
			int size = data.getInt(at + 4) + 8;
			String name = Archive.text(data.duplicate().position(at + 8), 22);
			if (size > 32) {
				ByteBuffer body = data.slice(at, size).order(ByteOrder.LITTLE_ENDIAN);
				out.put(name, version == 1 ? new Collision(first(body), body, 48) : new Collision(later(body), body, 32));
			}
			at += size;
		}
	}

	private static Builder first(ByteBuffer in) {
		int at = 72;
		int spheres = in.getInt(at);
		int sphere = at + 4;
		at = sphere + spheres * 20 + 4;
		int boxes = in.getInt(at);
		int box = at + 4;
		at = box + boxes * 28;
		int vertices = in.getInt(at);
		int vertex = at + 4;
		at = vertex + vertices * 12;
		int faces = in.getInt(at);
		int face = at + 4;
		Builder out = new Builder(spheres, boxes, faces);
		for (int i = 0; i < spheres; i++) {
			out.sphere(in, sphere + i * 20 + 4, in.getFloat(sphere + i * 20));
		}
		for (int i = 0; i < boxes; i++) {
			out.box(in, box + i * 28);
		}
		for (int i = 0; i < faces * 3; i++) {
			out.surface(in.get(face + i / 3 * 16 + 12));
			int v = vertex + in.getInt(face + i / 3 * 16 + i % 3 * 4) * 12;
			out.point(in.getFloat(v), in.getFloat(v + 4), in.getFloat(v + 8));
		}
		return out;
	}

	private static Builder later(ByteBuffer in) {
		int spheres = Short.toUnsignedInt(in.getShort(72));
		int boxes = Short.toUnsignedInt(in.getShort(74));
		int faces = Short.toUnsignedInt(in.getShort(76));
		int sphere = in.getInt(84) + 4;
		int box = in.getInt(88) + 4;
		int vertex = in.getInt(96) + 4;
		int face = in.getInt(100) + 4;
		Builder out = new Builder(spheres, boxes, faces);
		for (int i = 0; i < spheres; i++) {
			out.sphere(in, sphere + i * 20, in.getFloat(sphere + i * 20 + 12));
		}
		for (int i = 0; i < boxes; i++) {
			out.box(in, box + i * 28);
		}
		for (int i = 0; i < faces * 3; i++) {
			out.surface(in.get(face + i / 3 * 8 + 6));
			int v = vertex + Short.toUnsignedInt(in.getShort(face + i / 3 * 8 + i % 3 * 2)) * 6;
			out.point(in.getShort(v) / 128f, in.getShort(v + 2) / 128f, in.getShort(v + 4) / 128f);
		}
		return out;
	}

	private static final class Builder {
		final float[] values;
		final byte[] surfaces;
		final float[] spheres;
		private int next;

		Builder(int spheres, int boxes, int faces) {
			values = new float[(spheres + boxes) * BOX.length * 3 + faces * 9];
			surfaces = new byte[values.length / 9];
			this.spheres = new float[spheres * 4];
		}

		/** Of the triangle whose point comes next. */
		void surface(byte number) {
			surfaces[next / 9] = number;
		}

		void point(float x, float y, float z) {
			values[next++] = x;
			values[next++] = y;
			values[next++] = z;
		}

		void box(ByteBuffer in, int at) {
			float[] b = new float[6];
			for (int i = 0; i < 6; i++) {
				b[i] = in.getFloat(at + i * 4);
			}
			box(b);
		}

		void sphere(ByteBuffer in, int at, float radius) {
			float r = radius * 0.8f;
			float x = in.getFloat(at);
			float y = in.getFloat(at + 4);
			float z = in.getFloat(at + 8);
			int ball = next / (BOX.length * 3) * 4;
			spheres[ball] = x;
			spheres[ball + 1] = y;
			spheres[ball + 2] = z;
			spheres[ball + 3] = radius;
			box(new float[] {x - r, y - r, z - r, x + r, y + r, z + r});
		}

		private void box(float[] b) {
			for (int corner : BOX) {
				point(b[(corner & 1) * 3], b[1 + (corner >> 1 & 1) * 3], b[2 + (corner >> 2) * 3]);
			}
		}
	}
}
