package run.samp.client.render;

import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;

import com.mojang.blaze3d.platform.NativeImage;

import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;

import org.jspecify.annotations.Nullable;

import run.samp.gta.map.GtaMap;
import run.samp.gta.model.Mesh;
import run.samp.gta.model.Texture;

/** The cracks of a block that is being mined, on anything: a skin just over the model, one picture to a metre as on blocks. */
public final class Cracks {
	public static final int STAGES = 10;
	private static final float OVER = 0.004f;
	private static final String NAME = "destroy_stage_";

	private static final @Nullable Texture[] PICTURES = new Texture[STAGES];

	private Cracks() {
	}

	/** Material of the skin at a stage from 0 to 9. Must run on the render thread, outside a pass. */
	public static MapRenderer.@Nullable Override stage(MapRenderer renderer, int stage) {
		if (PICTURES[stage] == null) {
			PICTURES[stage] = picture(stage);
		}
		if (PICTURES[stage] == null) {
			return null;
		}
		MapRenderer.Override key = new MapRenderer.Override("#cracks", NAME + stage, 0);
		renderer.prepare(key, PICTURES[stage]);
		return key;
	}

	/** Minecraft multiplies what is below by twice the colour; here black and white with a transparency come to the same. */
	private static @Nullable Texture picture(int stage) {
		Identifier file = Identifier.withDefaultNamespace("textures/block/" + NAME + stage + ".png");
		try (InputStream in = Minecraft.getInstance().getResourceManager().open(file); NativeImage image = NativeImage.read(in)) {
			int side = image.getWidth();
			byte[] rgba = new byte[side * side * 4];
			for (int y = 0; y < side; y++) {
				for (int x = 0; x < side; x++) {
					int argb = image.getPixel(x, y);
					double light = ((argb >> 16 & 255) + (argb >> 8 & 255) + (argb & 255)) / 3.0 / 127.5;
					int at = (y * side + x) * 4;
					Arrays.fill(rgba, at, at + 3, (byte) (light > 1 ? 255 : 0));
					rgba[at + 3] = (byte) ((argb >>> 24) * (light > 1 ? (light - 1) / 2 : 1 - light));
				}
			}
			return Texture.of(side, side, rgba);
		} catch (IOException missing) {
			return null;
		}
	}

	/** Turns the mesh of a model of cracks into the skin; every other mesh stays as it is. */
	static Mesh skin(GtaMap.Model model, Mesh from) {
		if (from == null || !model.cracks()) {
			return from;
		}
		int count = from.indices.length;
		Mesh to = new Mesh();
		to.positions = new float[count * 3];
		to.normals = new float[count * 3];
		to.coords = new float[count * 2];
		to.colours = new byte[count * 4];
		Arrays.fill(to.colours, (byte) -1);
		to.indices = new int[count];
		for (int t = 0; t < count; t += 3) {
			float[] p = new float[9];
			for (int i = 0; i < 9; i++) {
				p[i] = from.positions[from.indices[t + i / 3] * 3 + i % 3];
			}
			float[] n = new float[3];
			for (int c = 0; c < 3; c++) {
				int a = (c + 1) % 3;
				int b = (c + 2) % 3;
				n[c] = (p[3 + a] - p[a]) * (p[6 + b] - p[b]) - (p[3 + b] - p[b]) * (p[6 + a] - p[a]);
			}
			float length = (float) Math.sqrt(n[0] * n[0] + n[1] * n[1] + n[2] * n[2]);
			int main = Math.abs(n[2]) >= Math.abs(n[0]) && Math.abs(n[2]) >= Math.abs(n[1]) ? 2 : Math.abs(n[0]) >= Math.abs(n[1]) ? 0 : 1;
			for (int corner = 0; corner < 3; corner++) {
				int i = t + corner;
				to.indices[i] = i;
				for (int c = 0; c < 3; c++) {
					to.normals[i * 3 + c] = length == 0 ? 0 : n[c] / length;
					to.positions[i * 3 + c] = p[corner * 3 + c] + to.normals[i * 3 + c] * OVER;
				}
				to.coords[i * 2] = p[corner * 3 + (main == 0 ? 1 : 0)];
				to.coords[i * 2 + 1] = p[corner * 3 + (main == 2 ? 1 : 2)];
			}
		}
		to.parts.add(new Mesh.Part(0, new Mesh.Material(null, 255, 255, 255, 255), 0, count));
		to.radius = from.radius;
		return to;
	}
}
