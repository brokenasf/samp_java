package run.samp.client.ui.textdraw;

import java.util.Arrays;

import org.joml.Matrix3f;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;

import run.samp.client.world.Skins;
import run.samp.gta.map.GtaMap;
import run.samp.gta.model.Mesh;
import run.samp.gta.model.Texture;
import run.samp.gta.skin.Figurine;
import run.samp.gta.vehicle.Look;
import run.samp.gta.vehicle.VehicleModel;
import run.samp.net.message.HudMessages.Textdraw;

/** Picture of a map object, a vehicle or a player of Minecraft in a skin for a textdraw, drawn on the processor. */
final class ModelPreview {
	private static final int SIZE = 256;
	private static final float NEAR = 0.01f;
	private static final float FAR = 300;
	/** Models up to this one are people. */
	private static final int LAST_SKIN = 320;
	private static final int TALLER = 162;

	private final byte[] pixels = new byte[SIZE * SIZE * 4];
	private final float[] depths = new float[SIZE * SIZE];

	private ModelPreview(int background) {
		for (int i = 0; i < SIZE * SIZE; i++) {
			put(i, background >> 16, background >> 8, background, background >>> 24);
		}
		Arrays.fill(depths, Float.POSITIVE_INFINITY);
	}

	/** Null when the game has no such model. */
	static Picture.@Nullable Source render(GtaMap map, Skins skins, Textdraw draw) {
		Figurine figurine = draw.model() > LAST_SKIN ? null : skins.figurine(draw.model());
		GtaMap.Model model = map.models.get(draw.model());
		boolean vehicle = model != null && model.vehicle();
		if (vehicle && draw.firstColour() >= 0 && draw.secondColour() >= 0) {
			model = model.with(Look.plain(draw.firstColour(), draw.secondColour()));
		}
		Mesh mesh = figurine != null ? figurine.mesh() : model == null ? null : map.mesh(model);
		if (mesh == null) {
			return null;
		}
		float[] low = {Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE};
		float[] high = {-Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
		for (int i = 0; i < mesh.positions.length; i++) {
			low[i % 3] = Math.min(low[i % 3], mesh.positions[i]);
			high[i % 3] = Math.max(high[i % 3], mesh.positions[i]);
		}
		Vector3f centre = new Vector3f(low[0] + high[0], low[1] + high[1], low[2] + high[2]).div(2);
		float radius = centre.distance(low[0], low[1], low[2]);
		float distance = (vehicle ? 1 + 2 * radius : 0.1f + 2.25f * radius) * draw.zoom();
		if (vehicle) {
			centre.zero();
			if (map.vehicle(model).kind == VehicleModel.Kind.BOAT) {
				distance = 5.5f + 2.5f * radius;
			}
		} else if (figurine != null) {
			centre.set(0, 0, draw.model() == TALLER ? -0.15f : -0.05f);
			distance = 2.25f * draw.zoom();
		}
		float[] angles = draw.rotation();
		Matrix3f turn = new Matrix3f().rotateX((float) Math.toRadians(angles[0])).rotateY((float) Math.toRadians(angles[1]))
				.rotateZ((float) Math.toRadians(angles[2]));
		float[] screen = new float[mesh.positions.length];
		Vector3f point = new Vector3f();
		for (int i = 0; i < screen.length; i += 3) {
			turn.transform(point.set(mesh.positions[i], mesh.positions[i + 1], mesh.positions[i + 2]));
			float depth = distance - point.y;
			screen[i] = SIZE * (0.5f + (centre.x - point.x) / depth);
			screen[i + 1] = SIZE * (0.5f + (centre.z - point.z) / depth);
			screen[i + 2] = depth;
		}
		ModelPreview preview = new ModelPreview(draw.background());
		for (Mesh.Part part : mesh.parts) {
			Texture texture = figurine != null ? figurine.textures().get(part.slot())
					: part.material().texture() == null ? null : map.texture(model.txd(), part.material().texture());
			for (int i = part.first(); i < part.first() + part.count(); i += 3) {
				preview.triangle(mesh, screen, mesh.indices[i], mesh.indices[i + 1], mesh.indices[i + 2], part.material(), texture);
			}
		}
		return new Picture.Source(SIZE, SIZE, preview.pixels);
	}

	private void put(int pixel, int red, int green, int blue, int alpha) {
		pixels[pixel * 4] = (byte) red;
		pixels[pixel * 4 + 1] = (byte) green;
		pixels[pixel * 4 + 2] = (byte) blue;
		pixels[pixel * 4 + 3] = (byte) alpha;
	}

	private static float edge(float ax, float ay, float bx, float by, float x, float y) {
		return (bx - ax) * (y - ay) - (by - ay) * (x - ax);
	}

	private void triangle(Mesh mesh, float[] s, int a, int b, int c, Mesh.Material material, @Nullable Texture texture) {
		float ax = s[a * 3];
		float ay = s[a * 3 + 1];
		float az = s[a * 3 + 2];
		float bx = s[b * 3];
		float by = s[b * 3 + 1];
		float bz = s[b * 3 + 2];
		float cx = s[c * 3];
		float cy = s[c * 3 + 1];
		float cz = s[c * 3 + 2];
		float area = edge(ax, ay, bx, by, cx, cy);
		if (Math.min(az, Math.min(bz, cz)) < NEAR || Math.max(az, Math.max(bz, cz)) > FAR || Math.abs(area) < 1e-4f) {
			return;
		}
		int left = Math.max(0, (int) Math.min(ax, Math.min(bx, cx)));
		int right = Math.min(SIZE - 1, (int) Math.max(ax, Math.max(bx, cx)));
		int top = Math.max(0, (int) Math.min(ay, Math.min(by, cy)));
		int bottom = Math.min(SIZE - 1, (int) Math.max(ay, Math.max(by, cy)));
		boolean mapped = texture != null && mesh.coords.length > Math.max(a, Math.max(b, c)) * 2 + 1;
		for (int y = top; y <= bottom; y++) {
			for (int x = left; x <= right; x++) {
				float p = edge(bx, by, cx, cy, x + 0.5f, y + 0.5f) / area;
				float q = edge(cx, cy, ax, ay, x + 0.5f, y + 0.5f) / area;
				float r = 1 - p - q;
				if (p < 0 || q < 0 || r < 0) {
					continue;
				}
				p /= az;
				q /= bz;
				r /= cz;
				float depth = 1 / (p + q + r);
				int pixel = y * SIZE + x;
				if (depth >= depths[pixel]) {
					continue;
				}
				int red = material.red();
				int green = material.green();
				int blue = material.blue();
				int alpha = material.alpha();
				if (mapped) {
					float u = (p * mesh.coords[a * 2] + q * mesh.coords[b * 2] + r * mesh.coords[c * 2]) * depth;
					float v = (p * mesh.coords[a * 2 + 1] + q * mesh.coords[b * 2 + 1] + r * mesh.coords[c * 2 + 1]) * depth;
					int column = Math.min(texture.width - 1, (int) ((u - Math.floor(u)) * texture.width));
					int row = Math.min(texture.height - 1, (int) ((v - Math.floor(v)) * texture.height));
					byte[] texels = texture.levels.getFirst();
					int at = (row * texture.width + column) * 4;
					red = red * (texels[at] & 255) / 255;
					green = green * (texels[at + 1] & 255) / 255;
					blue = blue * (texels[at + 2] & 255) / 255;
					alpha = alpha * (texels[at + 3] & 255) / 255;
				}
				if (alpha > 0) {
					depths[pixel] = depth;
					put(pixel, red, green, blue, alpha);
				}
			}
		}
	}
}
