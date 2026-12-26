package run.samp.client.world.props;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.TerrainParticle;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.util.Util;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import org.joml.Quaterniond;
import org.joml.Vector3d;

import run.samp.client.render.MapRenderer;
import run.samp.client.sound.Sliders;
import run.samp.client.world.Physics;
import run.samp.client.world.SampObject;
import run.samp.gta.map.Chip;
import run.samp.gta.map.GtaMap;
import run.samp.gta.map.Transform;
import run.samp.gta.model.Mesh;
import run.samp.gta.model.Texture;

/** What is left of broken things: small cubes in the colours of their textures that fall and lie for a while, crumbs of blocks, and noise. */
public final class Chips {
	private static final int COLOURS = 24;
	private static final int GREY = 0xFF9A9A9A;
	private static final int WATER = 0xFF3F76E4;
	/** Pieces of one thing, of one that has gone to splinters, and of all things. */
	private static final int PIECES = 14;
	private static final int SPLINTERS = 26;
	private static final int MOST = 260;
	private static final int DUST = 40;
	private static final int LIFE = 160;
	private static final int SHRINK = 20;
	private static final double GRAVITY = 0.05;
	private static final double BOUNCE = -0.35;
	private static final double RUB = 0.6;
	private static final double HEARD = 60;

	private static final class Piece {
		final SampObject.Custom cube = new SampObject.Custom(Chip.MODEL, 100);
		final double size;
		final Vector3d at;
		final Vector3d speed;
		final Vector3d axis;
		final Quaterniond turn = new Quaterniond();
		final Vector3d before = new Vector3d();
		final Quaterniond turned = new Quaterniond();
		final double floor;
		int age;

		Piece(Vector3d at, Vector3d speed, double size, int colour, double floor) {
			this.at = at;
			this.speed = speed;
			this.size = size;
			this.floor = floor;
			before.set(at);
			axis = new Vector3d(some(0.6), some(0.6), some(0.6));
			cube.materials.put(0, new MapRenderer.Override(MapRenderer.Override.BLANK, MapRenderer.Override.BLANK, colour));
		}

		void tick() {
			before.set(at);
			turned.set(turn);
			age++;
			speed.z -= GRAVITY;
			at.add(speed);
			if (at.z < floor + size / 2) {
				at.z = floor + size / 2;
				boolean rests = speed.z > -2 * GRAVITY;
				speed.z = rests ? 0 : speed.z * BOUNCE;
				speed.x *= RUB;
				speed.y *= RUB;
				axis.mul(rests ? 0 : RUB);
				if (rests) {
					// It lies on a side.
					turn.slerp(new Quaterniond().rotateZ(2 * Math.atan2(turn.z, turn.w)), 0.5);
				}
			}
			turn.premul(new Quaterniond().rotateXYZ(axis.x, axis.y, axis.z));
		}
	}

	private final GtaMap map;
	private final Physics physics;
	private final List<Piece> pieces = new ArrayList<>();
	/** Colours of a model in the shares in which they are seen, painted in the background. */
	private final Map<GtaMap.Model, CompletableFuture<int[]>> palettes = new HashMap<>();

	private record Burst(CompletableFuture<int[]> palette, Prop prop, Transform pose, Vector3d away, boolean splinters) {
	}

	private final List<Burst> waiting = new ArrayList<>();

	Chips(GtaMap map, Physics physics) {
		this.map = map;
		this.physics = physics;
	}

	private static double some(double most) {
		return (ThreadLocalRandom.current().nextDouble() * 2 - 1) * most;
	}

	/**
	 * Cubes and crumbs from a place, in Minecraft axes and metres per tick.
	 *
	 * @param colours one is taken for each piece; the bytes from the lowest are red, green, blue and 255
	 * @param half    half the size of the box in which they begin
	 * @param speed   of all of them, and scatter: what each has besides, to any side
	 * @param size    side of a cube in metres, give or take
	 */
	public void fling(int[] colours, Vec3 centre, Vec3 half, Vec3 speed, double scatter, int cubes, int crumbs, double size) {
		ThreadLocalRandom random = ThreadLocalRandom.current();
		double floor = physics.floor(centre.x, centre.z, centre.y + 0.5);
		floor = Double.isNaN(floor) ? centre.y - half.y : floor;
		ClientLevel level = Minecraft.getInstance().level;
		for (int i = 0; i < cubes + crumbs; i++) {
			Vector3d at = new Vector3d(centre.x + some(half.x), -centre.z + some(half.z), centre.y + some(half.y));
			Vector3d way = new Vector3d(speed.x + some(scatter), -speed.z + some(scatter), speed.y + some(scatter));
			int colour = colours[random.nextInt(colours.length)];
			if (i < cubes) {
				add(new Piece(at, way, size * (0.6 + random.nextDouble() * 0.8), colour, floor));
			} else if (level != null) {
				dust(level, at, way, colour);
			}
		}
	}

	/** Colours of the textures of a model in the shares in which they are seen; ready in a moment. */
	public CompletableFuture<int[]> colours(GtaMap.Model model) {
		return palettes.computeIfAbsent(model, m -> CompletableFuture.supplyAsync(() -> palette(m), Util.backgroundExecutor())
				.exceptionally(error -> new int[] {GREY}));
	}

	private void add(Piece piece) {
		pieces.add(piece);
		if (pieces.size() > MOST) {
			pieces.removeFirst();
		}
	}

	private int[] palette(GtaMap.Model model) {
		Mesh mesh = map.mesh(model);
		if (mesh == null || mesh.indices.length == 0) {
			return new int[] {GREY};
		}
		ThreadLocalRandom random = ThreadLocalRandom.current();
		Map<String, Texture> textures = new HashMap<>();
		int[] result = new int[COLOURS];
		for (int i = 0; i < COLOURS; i++) {
			int corner = random.nextInt(mesh.indices.length);
			Mesh.Part part = mesh.parts.stream().filter(p -> corner >= p.first() && corner < p.first() + p.count()).findFirst().orElse(mesh.parts.getFirst());
			Mesh.Material material = part.material();
			int r = material.red();
			int g = material.green();
			int b = material.blue();
			Texture texture = material.texture() == null ? null : textures.computeIfAbsent(material.texture(), name -> map.texture(model.txd(), name));
			for (int tries = 0; texture != null && tries < 60; tries++) {
				byte[] pixels = texture.levels.getFirst();
				int at = random.nextInt(pixels.length / 4) * 4;
				if ((pixels[at + 3] & 255) > 128) {
					r = r * (pixels[at] & 255) / 255;
					g = g * (pixels[at + 1] & 255) / 255;
					b = b * (pixels[at + 2] & 255) / 255;
					break;
				}
			}
			// Nothing opaque was met: the wires of a fence.
			boolean bare = texture != null && texture.translucent && r == material.red() && g == material.green() && b == material.blue();
			result[i] = bare ? GREY : 0xFF000000 | b << 16 | g << 8 | r;
		}
		return result;
	}

	/** away: where the blow goes, in game axes. */
	void burst(Prop prop, Vector3d away, boolean splinters) {
		GtaMap.Model model = prop.placement.model;
		CompletableFuture<int[]> palette = colours(model);
		Transform t = prop.pose();
		Transform pose = new Transform().position(t.x, t.y, t.z);
		System.arraycopy(t.m, 0, pose.m, 0, 9);
		waiting.add(new Burst(palette, prop, pose, new Vector3d(away), splinters));
		noise(prop, true);
		if (!prop.matter.cloud().isEmpty()) {
			ClientLevel level = Minecraft.getInstance().level;
			for (int i = 0; i < 4 && level != null; i++) {
				level.addParticle(ParticleTypes.POOF, t.x + some(0.3), t.z + 0.3, -t.y + some(0.3), some(0.05), 0.05, some(0.05));
			}
		}
	}

	private void scatter(Burst burst) {
		float[] box = burst.prop.collision.box;
		int[] palette = burst.palette.join();
		ThreadLocalRandom random = ThreadLocalRandom.current();
		double volume = Math.max(0.001, (box[3] - box[0]) * (box[4] - box[1]) * (box[5] - box[2]));
		int count = burst.splinters ? SPLINTERS : PIECES;
		double size = Math.clamp(Math.cbrt(volume / count) * 0.6, 0.06, burst.splinters ? 0.18 : 0.32);
		double floor = physics.floor(burst.pose.x, -burst.pose.y, burst.pose.z + Math.max(0.3, box[5]));
		floor = Double.isNaN(floor) ? burst.pose.z + box[2] : floor;
		ClientLevel level = Minecraft.getInstance().level;
		double[] own = burst.prop.matter.breaking();
		for (int i = 0; i < count + DUST; i++) {
			float x = box[0] + random.nextFloat() * (box[3] - box[0]);
			float y = box[1] + random.nextFloat() * (box[4] - box[1]);
			float z = box[2] + random.nextFloat() * (box[5] - box[2]);
			Vector3d at = new Vector3d(burst.pose.worldX(x, y, z), burst.pose.worldY(x, y, z), burst.pose.worldZ(x, y, z));
			// Speeds of the game are for a fiftieth of a second.
			Vector3d speed = new Vector3d(burst.away).mul(0.05 + random.nextDouble() * 0.15).add(own[0] * 2.5 + some(0.08), own[1] * 2.5 + some(0.08),
					Math.min(0.25, own[2] * 2.5) + random.nextDouble() * 0.12);
			int colour = palette[random.nextInt(palette.length)];
			if (i < count) {
				add(new Piece(at, speed, size * (0.6 + random.nextDouble() * 0.8), colour, floor));
			} else if (level != null) {
				dust(level, at, speed, colour);
			}
		}
	}

	/** A crumb of a block, in the colour given. */
	private static void dust(ClientLevel level, Vector3d at, Vector3d speed, int colour) {
		TerrainParticle crumb = new TerrainParticle(level, at.x, at.z, -at.y, 0, 0, 0, Blocks.SNOW_BLOCK.defaultBlockState());
		crumb.setParticleSpeed(speed.x, speed.z, -speed.y);
		crumb.setColor((colour & 255) / 255f, (colour >> 8 & 255) / 255f, (colour >> 16 & 255) / 255f);
		Minecraft.getInstance().particleEngine.add(crumb);
	}

	/** The jet over the place of a hydrant. */
	void spout(Transform place) {
		ClientLevel level = Minecraft.getInstance().level;
		for (int i = 0; i < 14 && level != null; i++) {
			int blue = i % 3 == 0 ? 0xFFF0D8C0 : WATER >> 16 & 255 | WATER & 0xFF00 | (WATER & 255) << 16 | 0xFF000000;
			dust(level, new Vector3d(place.x + some(0.1), place.y + some(0.1), place.z), new Vector3d(some(0.06), some(0.06), 0.45 + Math.random() * 0.2), blue);
		}
	}

	void noise(Prop prop, boolean breaks) {
		ClientLevel level = Minecraft.getInstance().level;
		Transform t = prop.pose();
		if (level == null || Minecraft.getInstance().gameRenderer.mainCamera().position().distanceTo(new Vec3(t.x, t.z, -t.y)) > HEARD) {
			return;
		}
		int surface = prop.collision.surfaces.length == 0 ? 0 : prop.collision.surfaces[0] & 255;
		String name = surface < map.surfaces.size() ? map.surfaces.get(surface) : "";
		String kind = prop.placement.model.glass() || name.contains("glass") ? "glass" : name.contains("wood") || name.contains("cardboard")
				? "wood" : name.contains("metal") || name.contains("lamp") || name.contains("scaffold") || name.contains("car") ? "metal" : "stone";
		SoundEvent sound = SoundEvent.createVariableRangeEvent(Identifier.withDefaultNamespace("block." + kind + (breaks ? ".break" : ".hit")));
		level.playLocalSound(t.x, t.z, -t.y, sound, Sliders.VEHICLES, 1.6f, 0.8f, false);
	}

	void tick() {
		waiting.removeIf(burst -> {
			boolean ready = burst.palette.isDone();
			if (ready) {
				scatter(burst);
			}
			return ready;
		});
		pieces.forEach(Piece::tick);
		pieces.removeIf(piece -> piece.age > LIFE);
	}

	void collect(Collection<SampObject.Custom> visible, float partial) {
		for (Piece piece : pieces) {
			Transform t = piece.cube.transform;
			Prop.put(t, piece.before.lerp(piece.at, partial, new Vector3d()), piece.turned.slerp(piece.turn, partial, new Quaterniond()));
			float size = (float) (piece.size * Math.clamp((LIFE - piece.age) / (double) SHRINK, 0.01, 1));
			for (int i = 0; i < 9; i++) {
				t.m[i] *= size;
			}
			visible.add(piece.cube);
		}
	}

	void clear() {
		pieces.clear();
		waiting.clear();
	}
}
