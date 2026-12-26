package run.samp.gta.anim;

import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * GTA pose carried over to the six boxes of a Minecraft player. Model axes: x left, y down, z back,
 * pixels, the ground at y = 24.
 */
public final class Puppet {
	public static final int HEAD = 0;
	public static final int BODY = 1;
	public static final int RIGHT_ARM = 2;
	public static final int LEFT_ARM = 3;
	public static final int RIGHT_LEG = 4;
	public static final int LEFT_LEG = 5;
	/** Values per part. */
	public static final int X = 0;
	public static final int Y = 1;
	public static final int Z = 2;
	public static final int X_ROT = 3;
	public static final int Y_ROT = 4;
	public static final int Z_ROT = 5;
	/** Length of the box relative to the standing one; below one only for bent legs. */
	public static final int LENGTH = 6;
	public static final int STRIDE = 7;

	private static final int SPINE = 3;
	private static final int NECK = 4;
	private static final int SKULL = 5;
	private static final int[] UPPER_ARM = {22, 32};
	private static final int[] HAND = {24, 34};
	private static final int[] THIGH = {51, 41};
	private static final int[] CALF = {52, 42};
	private static final int[] FOOT = {53, 43};

	private static final float GROUND = 24;
	private static final float HIPS = 12;
	/** Ground below the middle of the ped, metres. */
	private static final float CENTRE = 1;
	/** Pixels per metre along the ground: the player model is drawn at 15/16 of its size. */
	private static final float WIDE = 16 / 0.9375f;
	/** Pixels per metre of height: Minecraft hips are 12 pixels up, GTA ones slightly over a metre. */
	private static final float HIGH = 12 / 1.02f;
	/** Ankle to sole, metres. */
	private static final float SOLE = 0.14f;

	/** Boxes relative to their pivots: x, y, z from and to; the head may sink two pixels when lying. */
	private static final float[][] BOXES = {
			{-2, -6, -2, 2, 0, 2}, {-4, 0, -2, 4, 12, 2},
			{-3, -2, -2, 1, 10, 2}, {-1, -2, -2, 3, 10, 2},
			{-2, 0, -2, 2, 12, 2}, {-2, 0, -2, 2, 12, 2}};

	private Puppet() {
	}

	/**
	 * Writes six parts of STRIDE values.
	 *
	 * @param lockX the ped itself is moved forward by the clip, so the figure stays in place
	 * @param lockY the same to the side; the game honours it only together with lockX
	 */
	public static void pose(Skeleton skeleton, Animation.Pose pose, boolean lockX, boolean lockY, float[] parts) {
		float[] bones = skeleton.solve(pose);
		float[] right = position(bones, THIGH[0]);
		float[] left = position(bones, THIGH[1]);
		float[] hips = {(right[0] + left[0]) / 2, (right[1] + left[1]) / 2, (right[2] + left[2]) / 2};
		float x = -(hips[0] - (lockX && lockY ? pose.x : 0)) * WIDE;
		float y = GROUND - (hips[2] + CENTRE) * HIGH;
		float z = -(hips[1] - (lockX ? pose.y : 0)) * WIDE;

		// Spine and skull point up along x with y forward; limbs point down along x, arms with y back.
		float[] body = box(bones, SPINE, -1, -1);
		aim(body, minus(hips, position(bones, NECK)));
		float neckX = x - 12 * body[3];
		float neckY = y - 12 * body[4];
		float neckZ = z - 12 * body[5];
		put(parts, BODY, neckX, neckY, neckZ, body, 1);
		put(parts, HEAD, neckX, neckY, neckZ, box(bones, SKULL, -1, -1), 1);
		for (int side = 0; side < 2; side++) {
			float sign = side == 0 ? -1 : 1;
			float[] arm = box(bones, UPPER_ARM[side], 1, 1);
			aim(arm, minus(position(bones, HAND[side]), position(bones, UPPER_ARM[side])));
			put(parts, RIGHT_ARM + side, neckX + 5 * sign * body[0] + 2 * body[3], neckY + 5 * sign * body[1] + 2 * body[4],
					neckZ + 5 * sign * body[2] + 2 * body[5], arm, 1);

			float[] thigh = position(bones, THIGH[side]);
			float[] reach = minus(position(bones, FOOT[side]), thigh);
			float whole = length(minus(position(bones, CALF[side]), thigh))
					+ length(minus(position(bones, FOOT[side]), position(bones, CALF[side])));
			float[] leg = box(bones, THIGH[side], 1, -1);
			aim(leg, reach);
			put(parts, RIGHT_LEG + side, x + 1.9f * sign * body[0], y + 1.9f * sign * body[1], z + 1.9f * sign * body[2], leg,
					(length(reach) + SOLE) / (whole + SOLE));
		}
		stand(bones, parts);
	}

	/** Moves the hips to the place where Minecraft has them and turns the whole figure about them. */
	public static void seat(float[] parts, Quaternionf tilt) {
		int right = RIGHT_LEG * STRIDE;
		int left = LEFT_LEG * STRIDE;
		turn(parts, tilt, new Vector3f(parts[right + X] + parts[left + X], parts[right + Y] + parts[left + Y], parts[right + Z] + parts[left + Z]).mul(0.5f));
	}

	/** Turns the whole figure about its middle by a rotation in the axes of the ped. */
	public static void lean(float[] parts, Quaternionf ped) {
		turn(parts, new Quaternionf(-ped.x, -ped.z, -ped.y, ped.w), new Vector3f(0, HIPS, 0));
	}

	/** Turns the figure about a point, which comes to the place of the hips. */
	private static void turn(float[] parts, Quaternionf tilt, Vector3f hips) {
		for (int at = 0; at < parts.length; at += STRIDE) {
			Vector3f pivot = tilt.transform(new Vector3f(parts[at + X], parts[at + Y], parts[at + Z]).sub(hips));
			parts[at + X] = pivot.x;
			parts[at + Y] = pivot.y + HIPS;
			parts[at + Z] = pivot.z;
			Quaternionf turn = new Quaternionf(tilt).mul(new Quaternionf().rotationZYX(parts[at + Z_ROT], parts[at + Y_ROT], parts[at + X_ROT]));
			Vector3f angles = new Matrix3f().rotation(turn).getEulerAnglesZYX(new Vector3f());
			parts[at + X_ROT] = angles.x;
			parts[at + Y_ROT] = angles.y;
			parts[at + Z_ROT] = angles.z;
		}
	}

	/** Lifts the figure out of the ground unless the GTA pose goes there itself. */
	private static void stand(float[] bones, float[] parts) {
		float lowest = 0;
		for (int bone : new int[] {SKULL, SPINE, HAND[0], HAND[1], FOOT[0], FOOT[1], CALF[0], CALF[1]}) {
			lowest = Math.min(lowest, position(bones, bone)[2]);
		}
		float limit = GROUND + Math.max(0, -CENTRE - lowest) * HIGH;
		float bottom = limit;
		for (int part = HEAD; part <= LEFT_LEG; part++) {
			bottom = Math.max(bottom, bottom(parts, part));
		}
		for (int part = HEAD; part <= LEFT_LEG; part++) {
			parts[part * STRIDE + Y] -= bottom - limit;
		}
	}

	private static float bottom(float[] parts, int part) {
		int at = part * STRIDE;
		double sx = Math.sin(parts[at + X_ROT]);
		double cx = Math.cos(parts[at + X_ROT]);
		double cy = Math.cos(parts[at + Y_ROT]);
		double sy = Math.sin(parts[at + Y_ROT]);
		double sz = Math.sin(parts[at + Z_ROT]);
		double cz = Math.cos(parts[at + Z_ROT]);
		double[] down = {sz * cy, (sz * sy * sx + cz * cx) * parts[at + LENGTH], sz * sy * cx - cz * sx};
		double sum = parts[at + Y];
		for (int i = 0; i < 3; i++) {
			sum += Math.max(BOXES[part][i] * down[i], BOXES[part][i + 3] * down[i]);
		}
		return (float) sum;
	}

	/** Columns left, down and back of the box in model axes: down is the bone's x axis, back its y axis. */
	private static float[] box(float[] bones, int bone, int down, int back) {
		int at = bone * Skeleton.STRIDE;
		float[] m = new float[9];
		model(m, 3, bones, at, down);
		model(m, 6, bones, at + 3, back);
		side(m);
		return m;
	}

	private static void model(float[] to, int column, float[] from, int at, float sign) {
		to[column] = -from[at] * sign;
		to[column + 1] = -from[at + 2] * sign;
		to[column + 2] = -from[at + 1] * sign;
	}

	/** Left = down x back. */
	private static void side(float[] m) {
		m[0] = m[4] * m[8] - m[5] * m[7];
		m[1] = m[5] * m[6] - m[3] * m[8];
		m[2] = m[3] * m[7] - m[4] * m[6];
	}

	/** Turns the box the shortest way so that it points along a direction given in ped axes. */
	private static void aim(float[] m, float[] ped) {
		float size = length(ped);
		if (size < 1e-4f) {
			return;
		}
		float[] to = new float[3];
		model(to, 0, ped, 0, 1 / size);
		float ax = m[4] * to[2] - m[5] * to[1];
		float ay = m[5] * to[0] - m[3] * to[2];
		float az = m[3] * to[1] - m[4] * to[0];
		float cos = m[3] * to[0] + m[4] * to[1] + m[5] * to[2];
		if (cos > -0.999f) {
			float k = (ax * m[6] + ay * m[7] + az * m[8]) / (1 + cos);
			float bx = m[6] * cos + ay * m[8] - az * m[7] + ax * k;
			float by = m[7] * cos + az * m[6] - ax * m[8] + ay * k;
			float bz = m[8] * cos + ax * m[7] - ay * m[6] + az * k;
			m[6] = bx;
			m[7] = by;
			m[8] = bz;
		}
		System.arraycopy(to, 0, m, 3, 3);
		side(m);
	}

	/** ModelPart turns about x, then y, then z: the matrix is Rz * Ry * Rx. */
	private static void put(float[] parts, int part, float x, float y, float z, float[] m, float length) {
		int at = part * STRIDE;
		parts[at + X] = x;
		parts[at + Y] = y;
		parts[at + Z] = z;
		parts[at + X_ROT] = (float) Math.atan2(m[5], m[8]);
		parts[at + Y_ROT] = (float) Math.asin(Math.clamp(-m[2], -1, 1));
		parts[at + Z_ROT] = (float) Math.atan2(m[1], m[0]);
		parts[at + LENGTH] = length;
	}

	private static float[] position(float[] bones, int bone) {
		int at = bone * Skeleton.STRIDE + 9;
		return new float[] {bones[at], bones[at + 1], bones[at + 2]};
	}

	private static float[] minus(float[] a, float[] b) {
		return new float[] {a[0] - b[0], a[1] - b[1], a[2] - b[2]};
	}

	private static float length(float[] v) {
		return (float) Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
	}
}
