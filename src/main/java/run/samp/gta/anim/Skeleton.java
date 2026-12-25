package run.samp.gta.anim;

import java.nio.ByteBuffer;
import java.util.List;

import run.samp.gta.io.Rw;
import run.samp.gta.map.Transform;

/** Bones of a ped model. Ped axes: x right, y forward, z up, origin at the middle of the body. */
public final class Skeleton {
	private static final int HANIM = 0x11E;
	/** World rows per bone: x axis, y axis, z axis, position. */
	static final int STRIDE = 12;

	private final int[] ids;
	private final int[] parents;
	/** Placement of every frame relative to its parent, in the same rows. */
	private final float[] frames;

	private Skeleton(int count) {
		ids = new int[count];
		parents = new int[count];
		frames = new float[count * STRIDE];
	}

	/** Reads the frames of a skin (.dff). */
	public static Skeleton read(ByteBuffer data) {
		Rw.Section clump = Rw.find(Rw.sections(data), Rw.CLUMP);
		List<Rw.Section> list = Rw.find(clump.children(), Rw.FRAME_LIST).children();
		ByteBuffer frames = list.getFirst().data();
		List<Rw.Section> extensions = list.stream().filter(s -> s.kind() == Rw.EXTENSION).toList();
		Skeleton skeleton = new Skeleton(frames.getInt(0));
		for (int i = 0; i < skeleton.ids.length; i++) {
			for (int c = 0; c < STRIDE; c++) {
				skeleton.frames[i * STRIDE + c] = frames.getFloat(4 + i * 56 + c * 4);
			}
			skeleton.parents[i] = frames.getInt(4 + i * 56 + 48);
			Rw.Section bone = Rw.find(extensions.get(i).children(), HANIM);
			skeleton.ids[i] = bone == null ? -1 : bone.data().getInt(4);
		}
		return skeleton;
	}

	/** Places every bone; the result is indexed by bone id times STRIDE. */
	float[] solve(Animation.Pose pose) {
		float[] world = new float[ids.length * STRIDE];
		float[] result = new float[Animation.BONES * STRIDE];
		float[] local = new float[STRIDE];
		Transform turn = new Transform();
		for (int i = 0; i < ids.length; i++) {
			int id = ids[i];
			System.arraycopy(frames, i * STRIDE, local, 0, STRIDE);
			boolean known = id >= 0 && id < Animation.BONES;
			if (known) {
				float x = pose.rotations[id * 4];
				float y = pose.rotations[id * 4 + 1];
				float z = pose.rotations[id * 4 + 2];
				float w = pose.rotations[id * 4 + 3];
				if (x != 0 || y != 0 || z != 0 || w != 0) {
					System.arraycopy(turn.quaternion(x, y, z, w).m, 0, local, 0, 9);
				}
				if (id == 0) {
					local[9] = pose.x;
					local[10] = pose.y;
					local[11] = pose.z;
				}
			}
			int at = i * STRIDE;
			if (parents[i] < 0) {
				System.arraycopy(local, 0, world, at, STRIDE);
			} else {
				int up = parents[i] * STRIDE;
				for (int row = 0; row < 4; row++) {
					for (int c = 0; c < 3; c++) {
						world[at + row * 3 + c] = local[row * 3] * world[up + c] + local[row * 3 + 1] * world[up + 3 + c]
								+ local[row * 3 + 2] * world[up + 6 + c] + (row == 3 ? world[up + 9 + c] : 0);
					}
				}
			}
			if (known) {
				System.arraycopy(world, at, result, id * STRIDE, STRIDE);
			}
		}
		return result;
	}
}
