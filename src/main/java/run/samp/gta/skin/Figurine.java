package run.samp.gta.skin;

import java.util.List;

import run.samp.gta.model.Mesh;
import run.samp.gta.model.Texture;

/** The player model of Minecraft in a skin, standing in the axes and the size of a ped: x to its right, y forward, z up, the middle at zero. */
public record Figurine(Mesh mesh, List<Texture> textures) {
	/** Metres in a pixel of the model, which is 32 of them high. */
	private static final float PIXEL = 1.875f / 32;
	private static final float SOLES = -1;
	private static final float LAYOUT = 64;
	/** Boxes: middle to the right, lowest point, width, height, depth, corner of the picture, corner of the outer layer and its thickness. */
	private static final float[][] BOXES = {
			{0, 24, 8, 8, 8, 0, 0, 32, 0, 0.5f}, {0, 12, 8, 12, 4, 16, 16, 16, 32, 0.25f},
			{6, 12, 4, 12, 4, 40, 16, 40, 32, 0.25f}, {-6, 12, 4, 12, 4, 32, 48, 48, 48, 0.25f},
			{2, 0, 4, 12, 4, 0, 16, 0, 32, 0.25f}, {-2, 0, 4, 12, 4, 16, 48, 0, 48, 0.25f}};
	private static final int RIGHT_ARM = 2;
	private static final int LEFT_ARM = 3;
	/** Light on the top, the front and the back, the sides and the bottom. */
	private static final int[] LIGHT = {255, 240, 190, 140};
	private static final int FACES = 6;

	public static Figurine of(SkinBaker.Skin skin) {
		int quads = BOXES.length * 2 * FACES;
		Mesh mesh = new Mesh();
		mesh.positions = new float[quads * 4 * 3];
		mesh.coords = new float[quads * 4 * 2];
		mesh.indices = new int[quads * 6];
		int quad = 0;
		for (int i = 0; i < BOXES.length; i++) {
			float[] b = BOXES[i].clone();
			if (skin.slim() && (i == RIGHT_ARM || i == LEFT_ARM)) {
				b[2] = 3;
				b[0] = i == RIGHT_ARM ? 5.5f : -5.5f;
			}
			quad = box(mesh, quad, b, b[5], b[6], 0);
			quad = box(mesh, quad, b, b[7], b[8], b[9]);
		}
		return new Figurine(mesh, List.of(Texture.of(skin.size(), skin.size(), skin.rgba())));
	}

	private static int box(Mesh mesh, int quad, float[] b, float u, float v, float more) {
		float w = b[2];
		float h = b[3];
		float d = b[4];
		float right = b[0] + w / 2 + more;
		float left = b[0] - w / 2 - more;
		float front = d / 2 + more;
		float low = b[1] - more;
		float high = b[1] + h + more;
		// Each face as its upper left, upper right and lower left corner for somebody who looks at it, then its place in the picture.
		quad = face(mesh, quad, 0, new float[] {right, -front, high}, new float[] {left, -front, high}, new float[] {right, front, high}, u + d, v, w, d);
		quad = face(mesh, quad, 1, new float[] {right, front, high}, new float[] {left, front, high}, new float[] {right, front, low}, u + d, v + d, w, h);
		quad = face(mesh, quad, 1, new float[] {left, -front, high}, new float[] {right, -front, high}, new float[] {left, -front, low}, u + 2 * d + w, v + d, w, h);
		quad = face(mesh, quad, 2, new float[] {right, -front, high}, new float[] {right, front, high}, new float[] {right, -front, low}, u, v + d, d, h);
		quad = face(mesh, quad, 2, new float[] {left, front, high}, new float[] {left, -front, high}, new float[] {left, front, low}, u + d + w, v + d, d, h);
		return face(mesh, quad, 3, new float[] {right, -front, low}, new float[] {left, -front, low}, new float[] {right, front, low}, u + d + w, v, w, d);
	}

	private static int face(Mesh mesh, int quad, int light, float[] corner, float[] across, float[] down, float u, float v, float width, float height) {
		int first = quad * 4;
		for (int i = 0; i < 4; i++) {
			int right = i & 1;
			int low = i >> 1;
			for (int axis = 0; axis < 3; axis++) {
				float value = corner[axis] + right * (across[axis] - corner[axis]) + low * (down[axis] - corner[axis]);
				mesh.positions[(first + i) * 3 + axis] = value * PIXEL + (axis == 2 ? SOLES : 0);
			}
			// A little inside, or the neighbour in the picture would show at the edge.
			mesh.coords[(first + i) * 2] = (u + (right == 0 ? 0.01f : width - 0.01f)) / LAYOUT;
			mesh.coords[(first + i) * 2 + 1] = (v + (low == 0 ? 0.01f : height - 0.01f)) / LAYOUT;
		}
		int[] order = {0, 1, 2, 2, 1, 3};
		for (int i = 0; i < order.length; i++) {
			mesh.indices[quad * 6 + i] = first + order[i];
		}
		int grey = LIGHT[light];
		mesh.parts.add(new Mesh.Part(0, new Mesh.Material(null, grey, grey, grey, 255), quad * 6, order.length));
		return quad + 1;
	}
}
