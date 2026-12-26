package run.samp.client.render;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.IndexType;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.textures.AddressMode;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.MappableRingBuffer;
import net.minecraft.client.renderer.RenderPassLayouts;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryUtil;

import run.samp.client.Samp;
import run.samp.client.world.SampObject;
import run.samp.gta.map.GtaMap.Model;
import run.samp.gta.map.GtaMap.Placement;
import run.samp.gta.map.GtaMap;
import run.samp.gta.map.Transform;
import run.samp.gta.model.Cubes;
import run.samp.gta.model.Mesh;
import run.samp.gta.model.Texture;

/** Draws the original models of the game around the camera. Render thread only, except for asset parsing. */
public final class MapRenderer implements AutoCloseable {
	static final VertexFormat VERTEX = VertexFormat.builder(0)
			.addAttribute("Position", GpuFormat.RGB32_FLOAT)
			.addAttribute("UV0", GpuFormat.RG32_FLOAT)
			.addAttribute("Color", GpuFormat.RGBA8_UNORM)
			.addAttribute("Normal", GpuFormat.RGBA8_SNORM)
			.addAttribute("Night", GpuFormat.RGBA8_UNORM)
			.build();
	static final VertexFormat INSTANCE = VertexFormat.builder(1)
			.addAttribute("Row0", GpuFormat.RGBA32_FLOAT)
			.addAttribute("Row1", GpuFormat.RGBA32_FLOAT)
			.addAttribute("Row2", GpuFormat.RGBA32_FLOAT)
			.addAttribute("Tint", GpuFormat.RGBA32_FLOAT)
			.build();
	static final int INSTANCE_BYTES = 64;
	/** Light the game adds to the baked vertex colours. */
	private static final int AMBIENT = 56;
	/** Servers address this many materials of an object. */
	private static final int SLOTS = 16;
	static final int VERTEX_BYTES = 32;
	/** Sides of a checkpoint cylinder. */
	private static final int RING = 32;
	private static final float MARKER_HEIGHT = 2.5f;
	private static final RenderPipeline SOLID = builder("solid", "map", ColorTargetState.DEFAULT, true).withShaderDefine("SOLID").build();
	private static final RenderPipeline BLENDED = pipeline("blended", "map", new ColorTargetState(BlendFunction.TRANSLUCENT), false);
	private static final RenderPipeline SEA = pipeline("sea", "water", new ColorTargetState(BlendFunction.TRANSLUCENT), false);
	private static final RenderPipeline BLENDED_LIT = lit("blended_lit", "map");
	private static final RenderPipeline SEA_LIT = lit("sea_lit", "water");

	/** Detailed models replace the distant ones earlier than in the original game. */
	private static final float DISTANCE_SCALE = 2;
	private static final float FAR = 1900;
	/** Uploads take at most this share of a frame. */
	private static final int UPLOAD_SHARE = 4;
	private static final long UPLOAD_LIMIT = 12_000_000;
	/** Frames after which an unseen model leaves video memory. */
	private static final int KEEP = 1800;
	private static final int KEEP_CUBES = 600;
	/** Cubes are drawn up to so many of their sides away; farther they are smaller than a pixel or two. */
	private static final float CUBES_SEEN = 640;
	private static final float LEAST_SEEN = 25;
	/** Pixels to a metre of wire and bars, for the shader; thinner ones would vanish in bigger squares. */
	private static final int NETTING = 64;
	/** Models with a bigger radius are cut into tiles of this side, metres. */
	private static final float BIG = 45;
	private static final int TILE = 64;
	private static final int WHOLE = Integer.MIN_VALUE;
	/** How far tiles have cubes of 1/4 and of 1/2 metre; beyond that they are blocks. */
	private static final float[] LEVELS = {24, 90};
	private static final float SLACK = 12;
	/** Texels taken along a surface seen at a low angle. */
	private static final int ANISOTROPY = 8;
	/** Last byte of a normal of a vehicle: rubber and seats, then paint and glass. */
	private static final int MATTE = 64;
	private static final int GLOSSY = 127;

	private static final String KEY = "graphics";
	private static boolean cubic = true;

	/** Takes the choice of the settings: the world in cubes or as San Andreas has it. */
	public static void load() {
		cubic = !Samp.setting(KEY, "cubes").equals("gta");
	}

	public static boolean cubic() {
		return cubic;
	}

	public static void cubic(boolean on) {
		cubic = on;
		Samp.store(KEY, on ? "cubes" : "gta");
	}

	/** With the light and the air of {@link Atmosphere}. */
	private static RenderPipeline lit(String name, String shader) {
		return builder(name, shader, new ColorTargetState(BlendFunction.TRANSLUCENT), false).withShaderDefine("ATMOSPHERE")
				.withBindGroupLayout(Atmosphere.SURFACE).build();
	}

	private static RenderPipeline pipeline(String name, String shader, ColorTargetState target, boolean depth) {
		return builder(name, shader, target, depth).build();
	}

	private static RenderPipeline.Builder builder(String name, String shader, ColorTargetState target, boolean depth) {
		return RenderPipeline.builder()
				.withLocation(Samp.id("pipeline/map_" + name))
				.withVertexShader(Samp.id("core/" + shader))
				.withFragmentShader(Samp.id("core/" + shader))
				.withBindGroupLayout(BindGroupLayouts.PROJECTION)
				.withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
				.withBindGroupLayout(BindGroupLayouts.FOG)
				.withBindGroupLayout(BindGroupLayouts.SAMPLER0)
				.withVertexBinding(0, VERTEX)
				.withVertexBinding(1, INSTANCE)
				.withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
				.withCull(false)
				.withColorTargetState(target)
				.withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, depth));
	}

	/**
	 * What the server changed in one material. Without a dictionary the texture of the model stays.
	 * colour: 0 keeps the colour of the model, otherwise its bytes from the lowest are red, green, blue and alpha.
	 */
	public record Override(@Nullable String txd, @Nullable String texture, int colour) {
		/** Name of the dictionary and of the texture that are plain white. */
		public static final String BLANK = "#blank";

		private String image() {
			return txd + "/" + texture;
		}
	}

	private static final class Image {
		final GpuTexture texture;
		final GpuTextureView view;
		final boolean translucent;
		int users;

		Image(GpuTexture texture, boolean translucent) {
			this.texture = texture;
			this.translucent = translucent;
			view = RenderSystem.getDevice().createTextureView(texture);
		}

		void close() {
			view.close();
			texture.close();
		}
	}

	/** soft: the colours of the model itself are transparent. */
	private record Part(int slot, int first, int count, String key, Image image, boolean soft) {
		boolean blended() {
			return soft || image.translucent;
		}
	}

	private record Corner(int vertex, int tint, byte polish) {
	}

	/** Parsed on a worker, waiting for the render thread. */
	private record Loaded(Entry entry, Mesh mesh, ByteBuffer vertices, ByteBuffer indices, Map<String, Texture> textures) {
	}

	/**
	 * A model in cubes, in the lattice of the world or with a corner of its own at the origin; the lattice is moved by so many 1/256 metres.
	 * east and north: the number of the tile of a big model, or WHOLE.
	 */
	private record Shape(Model model, boolean world, int x, int y, int z, float side, int east, int north) {
	}

	private static final class Entry {
		final Model model;
		/** Null for the original shape. */
		final @Nullable Shape shape;
		/** How the original turns into cubes; asked for when it first comes near. */
		@Nullable Entry cubes;
		/** For a big model instead of that: what is drawn of each tile, and the numbers of the first tile and of the tiles in a row. */
		Entry @Nullable [] tiles;
		int[] grid;
		/** West, south, bottom, east, north and top end of the model. */
		float[] box = new float[6];
		GpuBuffer vertices;
		GpuBuffer indices;
		List<Part> parts = List.of();
		float radius;
		boolean ready;
		int used;
		final List<Placement> visible = new ArrayList<>();
		int offset;
		List<float[]> lamps = List.of();
		/** Placements that throw a shadow into the near and the far square or are roofs, and the numbers of their instances. */
		final List<List<Placement>> casting = List.of(new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
		final int[] shadow = new int[3];

		Entry(Model model, @Nullable Shape shape) {
			this.model = model;
			this.shape = shape;
		}
	}

	private record Blended(Entry entry, Part part, Placement placement, int instance, double distance) {
	}

	private final GtaMap map;
	private final ExecutorService workers = Executors.newFixedThreadPool(4, task -> {
		Thread thread = new Thread(task, "San Andreas loader");
		thread.setDaemon(true);
		thread.setPriority(Thread.MIN_PRIORITY);
		return thread;
	});
	private final ExecutorService builders = Executors.newFixedThreadPool(Math.clamp(Runtime.getRuntime().availableProcessors() / 2, 1, 6), task -> {
		Thread thread = new Thread(task, "San Andreas cubes");
		thread.setDaemon(true);
		thread.setPriority(Thread.MIN_PRIORITY);
		return thread;
	});
	private final ConcurrentLinkedQueue<Loaded> loaded = new ConcurrentLinkedQueue<>();
	private final Map<Model, Entry> entries = new HashMap<>();
	/** How many times the map has a model. */
	private final Map<Model, Integer> copies = new HashMap<>();
	private final Map<Shape, Entry> cubes = new HashMap<>();
	private final Map<String, Image> images = new HashMap<>();
	/** Textures of the server by dictionary and name; null for those that the game does not have. */
	private final Map<String, @Nullable Image> overrides = new HashMap<>();
	/** The first of the coloured copies of an instance, one for every material with a colour. */
	private final Map<Placement, Integer> tints = new IdentityHashMap<>();
	private int tintStart;
	private final List<Entry> drawn = new ArrayList<>();
	private final List<List<Entry>> casters = List.of(new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
	private final Atmosphere atmosphere;
	private final List<Blended> blended = new ArrayList<>();
	private final Image white;
	private final GpuBuffer waterVertices;
	private final int waterCount;
	private final GpuBuffer ringVertices;
	private List<float[]> markers = List.of();
	private MappableRingBuffer instances;
	private int instanceCount;
	private int frame;
	private Vec3 eye = Vec3.ZERO;
	private long lastFrame = System.nanoTime();
	private final GpuSampler sampler;
	private final @Nullable Image waves;
	private final Weather weather;
	private final long born = System.nanoTime();

	public MapRenderer(GtaMap map, Weather weather) {
		this.map = map;
		this.weather = weather;
		map.placements.forEach(placement -> copies.merge(placement.model, 1, Integer::sum));
		atmosphere = new Atmosphere(this, map, weather);
		ByteBuffer pixel = MemoryUtil.memAlloc(4).putInt(-1).flip();
		GpuDevice device = RenderSystem.getDevice();
		GpuTexture texture = device.createTexture("San Andreas white", GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
				GpuFormat.RGBA8_UNORM, 1, 1, 1, 1);
		device.createCommandEncoder().writeToTexture(texture, pixel, 0, 0, 0, 0, 1, 1);
		MemoryUtil.memFree(pixel);
		white = new Image(texture, false);
		sampler = device.createSampler(AddressMode.REPEAT, AddressMode.REPEAT, FilterMode.LINEAR, FilterMode.LINEAR,
				Math.min(ANISOTROPY, device.getDeviceInfo().limits().maxAnisotropy()), OptionalDouble.empty());
		waves = waves(map);
		List<float[]> sea = new ArrayList<>(map.water);
		float far = 8000;
		float edge = 3000;
		sea.add(new float[] {-far, -far, 0, far, -far, 0, far, -edge, 0, -far, -edge, 0});
		sea.add(new float[] {-far, edge, 0, far, edge, 0, far, far, 0, -far, far, 0});
		sea.add(new float[] {-far, -edge, 0, -edge, -edge, 0, -edge, edge, 0, -far, edge, 0});
		sea.add(new float[] {edge, -edge, 0, far, -edge, 0, far, edge, 0, edge, edge, 0});
		waterCount = sea.stream().mapToInt(p -> p.length / 3 == 4 ? 6 : 3).sum();
		ByteBuffer data = MemoryUtil.memAlloc(waterCount * VERTEX_BYTES);
		for (float[] polygon : sea) {
			for (int corner : polygon.length == 12 ? new int[] {0, 1, 2, 0, 2, 3} : new int[] {0, 1, 2}) {
				data.putFloat(polygon[corner * 3]).putFloat(polygon[corner * 3 + 1]).putFloat(polygon[corner * 3 + 2]).putFloat(0).putFloat(0);
				data.putInt(-1).putInt(0).putInt(0);
			}
		}
		ByteBuffer ring = MemoryUtil.memAlloc(RING * 6 * VERTEX_BYTES);
		for (int i = 0; i < RING; i++) {
			for (int corner : new int[] {0, 1, 3, 0, 3, 2}) {
				double angle = Math.PI * 2 * (i + (corner & 1)) / RING;
				boolean top = corner > 1;
				ring.putFloat((float) Math.cos(angle)).putFloat((float) Math.sin(angle)).putFloat(top ? 1 : 0).putFloat(0).putFloat(0);
				ring.put((byte) 255).put((byte) 86).put((byte) 86).put((byte) (top ? 0 : 150)).putInt(0).putInt(0);
			}
		}
		ringVertices = device.createBuffer(() -> "San Andreas marker", GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_COPY_DST, ring.flip());
		MemoryUtil.memFree(ring);
		waterVertices = device.createBuffer(() -> "San Andreas water", GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_COPY_DST, data.flip());
		MemoryUtil.memFree(data);
	}

	/** The wave texture lies in a loose dictionary, outside the archives. */
	private static @Nullable Image waves(GtaMap map) {
		try {
			ByteBuffer data = ByteBuffer.wrap(Files.readAllBytes(map.root.resolve("models/particle.txd"))).order(ByteOrder.LITTLE_ENDIAN);
			ByteBuffer raster = Texture.dictionary(data).get("waterclear256");
			return raster == null ? null : image("San Andreas waves", Texture.read(raster));
		} catch (IOException error) {
			Samp.LOG.warn("No texture of the water", error);
			return null;
		}
	}

	/** True once everything requested so far has been drawn at least once. */
	public boolean settled() {
		return !entries.isEmpty() && entries.values().stream().allMatch(e -> e.ready) && cubes.values().stream().allMatch(e -> e.ready);
	}

	/** Triangles in memory: of the original models and of their cubes. */
	public long[] triangles() {
		return new long[] {count(entries.values()), count(cubes.values())};
	}

	private static long count(Collection<Entry> of) {
		return of.stream().filter(e -> e.vertices != null).mapToLong(e -> e.indices.size() / 12).sum();
	}

	public int visibleObjects() {
		return instanceCount;
	}

	// ---------- loading ----------

	private Entry request(Model model) {
		Entry entry = entries.get(model);
		if (entry == null) {
			entry = new Entry(model, null);
			entries.put(model, entry);
			Entry target = entry;
			workers.execute(() -> loaded.add(load(target)));
		}
		entry.used = frame;
		return entry;
	}

	/** Side of the cubes of a model, metres. */
	private float side(Entry entry, boolean indoors) {
		if (entry.model.look() != null) {
			return 1 / 16f;
		}
		if (entry.radius < 1.5f) {
			// Weapons and what lies in a hand.
			return 1 / 64f;
		}
		if (entry.radius < 2.5f) {
			return 1 / 16f;
		}
		return entry.radius < 9 || indoors || entry.radius < 14 && copies.getOrDefault(entry.model, 2) > 1 ? 1 / 8f : 1 / 4f;
	}

	/** Shows the cubes of a placement when it is near and they are ready, otherwise the model itself. */
	private void showNear(Entry entry, Placement placement, Frustum frustum) {
		if (!cubic || entry.vertices == null) {
			show(entry, placement, frustum);
			return;
		}
		float side = side(entry, placement.area != 0 || weather.indoors());
		double away = Math.sqrt(distance(placement, eye)) - entry.radius;
		if (away > Math.max(side * CUBES_SEEN, LEAST_SEEN)) {
			show(entry, placement, frustum);
			return;
		}
		Shape shape = shape(entry, placement, side);
		if (entry.radius > BIG && copies.getOrDefault(entry.model, 2) == 1 && side == 1 / 4f) {
			showTiles(entry, placement, shape, frustum);
			return;
		}
		if (entry.cubes == null || !entry.cubes.shape.equals(shape)) {
			entry.cubes = make(entry, shape);
		}
		entry.cubes.used = frame;
		show(entry.cubes.ready && entry.cubes.vertices != null ? entry.cubes : entry, placement, frustum);
	}

	private Entry make(Entry entry, Shape shape) {
		return cubes.computeIfAbsent(shape, key -> {
			Entry made = new Entry(entry.model, key);
			builders.execute(() -> loaded.add(cubes(made)));
			return made;
		});
	}

	/** The ground is cut into squares: near ones have small cubes, those farther away bigger ones. */
	private void showTiles(Entry entry, Placement placement, Shape shape, Frustum frustum) {
		float dx = shape.x / 256f;
		float dy = shape.y / 256f;
		if (entry.tiles == null) {
			int east = (int) Math.floor((entry.box[0] + dx) / TILE);
			int north = (int) Math.floor((entry.box[1] + dy) / TILE);
			int row = (int) Math.floor((entry.box[3] + dx) / TILE) - east + 1;
			int rows = (int) Math.floor((entry.box[4] + dy) / TILE) - north + 1;
			entry.grid = new int[] {east, north, row};
			entry.tiles = new Entry[row * rows];
		}
		Transform t = placement.transform;
		// The eye in the lattice of the model.
		float ax = (float) eye.x - t.x;
		float ay = (float) -eye.z - t.y;
		float az = (float) eye.y - t.z;
		float x = t.m[0] * ax + t.m[1] * ay + t.m[2] * az + dx;
		float y = t.m[3] * ax + t.m[4] * ay + t.m[5] * az + dy;
		boolean whole = true;
		for (int i = 0; i < entry.tiles.length; i++) {
			int east = entry.grid[0] + i % entry.grid[2];
			int north = entry.grid[1] + i / entry.grid[2];
			double away = Math.hypot(Math.max(Math.max(east * TILE - x, x - (east + 1) * TILE), 0), Math.max(Math.max(north * TILE - y, y - (north + 1) * TILE), 0));
			Entry old = entry.tiles[i];
			// A square changes a little later than it should, or walking along a border would build it again and again.
			float side = 1;
			for (int level = 0; level < LEVELS.length; level++) {
				float size = 1f / (4 >> level);
				if (away < LEVELS[level] + (old != null && old.shape.side <= size ? SLACK : 0)) {
					side = size;
					break;
				}
			}
			if (old == null || !old.ready || old.shape.side != side) {
				Entry made = make(entry, new Shape(shape.model, shape.world, shape.x, shape.y, shape.z, side, east, north));
				made.used = frame;
				if (made.ready || old == null) {
					entry.tiles[i] = made;
				}
			}
			entry.tiles[i].used = frame;
			whole &= entry.tiles[i].ready;
		}
		if (!whole) {
			show(entry, placement, frustum);
			return;
		}
		for (Entry tile : entry.tiles) {
			show(tile, placement, frustum);
		}
	}

	/** Big things that stand straight share the lattice of the world, so that neighbours fit together. */
	private Shape shape(Entry entry, Placement placement, float side) {
		Transform t = placement.transform;
		boolean straight = side == 1 / 4f && !(placement instanceof SampObject.Custom) && copies.getOrDefault(entry.model, 2) == 1;
		for (float value : t.m) {
			straight &= Math.abs(value) < 0.001f || Math.abs(value) > 0.999f;
		}
		if (!straight) {
			return new Shape(entry.model, false, 0, 0, 0, side, WHOLE, WHOLE);
		}
		int[] phase = new int[3];
		for (int c = 0; c < 3; c++) {
			float along = t.m[c * 3] * t.x + t.m[c * 3 + 1] * t.y + t.m[c * 3 + 2] * t.z;
			phase[c] = phase(along);
		}
		return new Shape(entry.model, true, phase[0], phase[1], phase[2], side, WHOLE, WHOLE);
	}

	/** Cubes of every size fit into a metre. */
	private static int phase(float place) {
		return Math.floorMod(Math.round(place * 256), 256);
	}

	private Loaded cubes(Entry entry) {
		try {
			Mesh mesh = map.mesh(entry.model);
			Map<String, Texture> textures = textures(entry.model, mesh);
			Shape shape = entry.shape;
			float side = shape.side;
			int[] tile = shape.east == WHOLE ? null
					: new int[] {shape.east * TILE, shape.north * TILE, (shape.east + 1) * TILE, (shape.north + 1) * TILE};
			long start = System.nanoTime();
			// Steps would eat the shape of a vehicle; it gets flat panels with paint in pixels.
			Mesh built = entry.model.look() != null ? Cubes.panels(mesh, Math.round(1 / side)) : Cubes.build(mesh, textures, side, new float[] {shape.x / 256f, shape.y / 256f, shape.z / 256f}, side < 1 / 4f, tile);
			Samp.LOG.debug("{} r {} side {}: {} -> {} triangles in {} ms", entry.model.name(), mesh.radius, side, mesh.indices.length / 3,
					built.indices.length / 3, (System.nanoTime() - start) / 1_000_000);
			return pack(entry, Cracks.skin(entry.model, built), textures);
		} catch (RuntimeException error) {
			Samp.LOG.warn("No cubes for {}", entry.model.name(), error);
			return new Loaded(entry, null, null, null, Map.of());
		}
	}

	private Map<String, Texture> textures(Model model, Mesh mesh) {
		Map<String, Texture> textures = new HashMap<>();
		for (Mesh.Part part : mesh.parts) {
			String name = part.material().texture();
			if (name != null && !textures.containsKey(name)) {
				textures.put(name, map.texture(model.txd(), name));
			}
		}
		return textures;
	}

	/** Vertices of cubes belong to one material each. For the shader: cubes to a metre, and 128 in the lattice of the world. */
	private Loaded pack(Entry entry, Mesh mesh, Map<String, Texture> textures) {
		if (mesh.indices.length == 0) {
			return new Loaded(entry, null, null, null, Map.of());
		}
		int count = mesh.positions.length / 3;
		int[] tints = new int[count];
		byte[] finish = new byte[count];
		int[] corners = new int[count];
		for (int i = 0; i < count; i++) {
			corners[i] = i;
		}
		int lattice = mesh.cubes | (entry.shape != null && entry.shape.world ? 128 : 0);
		byte[] lattices = new byte[count];
		for (int p = 0; p < mesh.parts.size(); p++) {
			Mesh.Part part = mesh.parts.get(p);
			Mesh.Material m = part.material();
			int tint = m.red() | m.green() << 8 | m.blue() << 16 | m.alpha() << 24;
			byte polish = (byte) (!mesh.shiny ? 0 : glossy(m) ? GLOSSY : MATTE);
			for (int i = part.first(); i < part.first() + part.count(); i++) {
				tints[mesh.indices[i]] = tint;
				finish[mesh.indices[i]] = polish;
				lattices[mesh.indices[i]] = (byte) (mesh.flat.get(p) ? NETTING : lattice);
			}
		}
		return pack(entry, mesh, textures, corners, tints, finish, lattices, count, mesh.indices);
	}

	/** Paint, bare metal and glass of a vehicle; tyres, seats and lamps have textures of their own. */
	private static boolean glossy(Mesh.Material material) {
		String name = material.texture();
		return name == null || material.alpha() < 250 || name.contains("grunge") || name.contains("remap") || name.contains("chrome");
	}

	private Loaded load(Entry entry) {
		try {
			Mesh mesh = map.mesh(entry.model);
			if (mesh == null || mesh.indices.length == 0) {
				return new Loaded(entry, null, null, null, Map.of());
			}
			mesh = Cracks.skin(entry.model, mesh);
			Map<String, Texture> textures = textures(entry.model, mesh);
			// A corner shared by two materials is stored once for each of them.
			int[] corners = new int[mesh.indices.length];
			int[] tints = new int[mesh.indices.length];
			int[] indexes = new int[mesh.indices.length];
			int count = 0;
			byte[] finish = new byte[mesh.indices.length];
			Map<Corner, Integer> known = new HashMap<>();
			for (Mesh.Part part : mesh.parts) {
				Mesh.Material m = part.material();
				byte polish = (byte) (!mesh.shiny ? 0 : glossy(m) ? GLOSSY : MATTE);
				for (int i = part.first(); i < part.first() + part.count(); i++) {
					int tint = m.red() | m.green() << 8 | m.blue() << 16 | m.alpha() << 24;
					Integer index = known.putIfAbsent(new Corner(mesh.indices[i], tint, polish), count);
					indexes[i] = index == null ? count : index;
					if (index == null) {
						corners[count] = mesh.indices[i];
						finish[count] = polish;
						tints[count++] = tint;
					}
				}
			}
			return pack(entry, mesh, textures, corners, tints, finish, new byte[count], count, indexes);
		} catch (RuntimeException error) {
			Samp.LOG.warn("Cannot load {}", entry.model.name(), error);
			return new Loaded(entry, null, null, null, Map.of());
		}
	}

	private static Loaded pack(Entry entry, Mesh mesh, Map<String, Texture> textures, int[] corners, int[] tints, byte[] finish, byte[] lattices,
			int count, int[] indexes) {
		ByteBuffer vertices = MemoryUtil.memAlloc(count * VERTEX_BYTES);
		for (int k = 0; k < count; k++) {
			int i = corners[k];
			vertices.putFloat(mesh.positions[i * 3]).putFloat(mesh.positions[i * 3 + 1]).putFloat(mesh.positions[i * 3 + 2]);
			vertices.putFloat(mesh.coords[i * 2]).putFloat(mesh.coords[i * 2 + 1]);
			for (int c = 0; c < 4; c++) {
				int light = Math.min(255, (mesh.colours[i * 4 + c] & 255) + (c < 3 ? AMBIENT : 0));
				vertices.put((byte) (light * (tints[k] >>> c * 8 & 255) / 255));
			}
			for (int c = 0; c < 3; c++) {
				vertices.put((byte) Math.round(mesh.normals[i * 3 + c] * 127));
			}
			vertices.put(finish[k]);
			for (int c = 0; c < 4; c++) {
				// The day is drawn at half its strength at night; this is what the night has over it.
				int light = i * 4 + c < mesh.night.length && c < 3
						? Math.max(0, (mesh.night[i * 4 + c] & 255) - Math.min(255, (mesh.colours[i * 4 + c] & 255) + AMBIENT) / 2) : 0;
				vertices.put((byte) (c == 3 ? lattices[k] : light * (tints[k] >>> c * 8 & 255) / 255));
			}
		}
		ByteBuffer indices = MemoryUtil.memAlloc(mesh.indices.length * 4);
		for (int index : indexes) {
			indices.putInt(index);
		}
		return new Loaded(entry, mesh, vertices.flip(), indices.flip(), textures);
	}

	private void upload() {
		long now = System.nanoTime();
		long until = now + Math.min(UPLOAD_LIMIT, (now - lastFrame) / UPLOAD_SHARE);
		lastFrame = now;
		while (System.nanoTime() < until) {
			Loaded next = loaded.poll();
			if (next == null) {
				return;
			}
			finish(next);
		}
	}

	private void finish(Loaded data) {
		Entry entry = data.entry;
		entry.ready = true;
		Mesh mesh = data.mesh;
		if (mesh == null) {
			return;
		}
		GpuDevice device = RenderSystem.getDevice();
		entry.vertices = device.createBuffer(() -> entry.model.name(), GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_COPY_DST, data.vertices);
		entry.indices = device.createBuffer(() -> entry.model.name(), GpuBuffer.USAGE_INDEX | GpuBuffer.USAGE_COPY_DST, data.indices);
		MemoryUtil.memFree(data.vertices);
		MemoryUtil.memFree(data.indices);
		entry.radius = mesh.radius;
		for (int c = 0; c < 3; c++) {
			entry.box[c] = Float.MAX_VALUE;
			entry.box[c + 3] = -Float.MAX_VALUE;
		}
		for (int i = 0; i < mesh.positions.length; i++) {
			entry.box[i % 3] = Math.min(entry.box[i % 3], mesh.positions[i]);
			entry.box[i % 3 + 3] = Math.max(entry.box[i % 3 + 3], mesh.positions[i]);
		}
		entry.lamps = List.copyOf(mesh.lamps);
		entry.parts = new ArrayList<>();
		for (Mesh.Part part : mesh.parts) {
			Mesh.Material material = part.material();
			Texture texture = material.texture() == null ? null : data.textures.get(material.texture());
			String key = texture == null ? null : entry.model.txd() + "/" + material.texture();
			Image image = white;
			if (texture != null) {
				image = images.computeIfAbsent(key, k -> image(k, texture));
				image.users++;
			}
			boolean soft = Mesh.soft(mesh, part);
			entry.parts.add(new Part(part.slot(), part.first(), part.count(), key, image, soft));
		}
	}

	private static Image image(String name, Texture source) {
		GpuDevice device = RenderSystem.getDevice();
		int most = 32 - Integer.numberOfLeadingZeros(Math.min(source.width, source.height));
		int levels = Math.min(source.levels.size(), most);
		GpuTexture texture = device.createTexture(name, GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
				GpuFormat.RGBA8_UNORM, source.width, source.height, 1, levels);
		CommandEncoder encoder = device.createCommandEncoder();
		for (int level = 0; level < levels; level++) {
			byte[] pixels = source.levels.get(level);
			ByteBuffer data = MemoryUtil.memAlloc(pixels.length).put(pixels).flip();
			encoder.writeToTexture(texture, data, level, 0, 0, 0, Math.max(1, source.width >> level), Math.max(1, source.height >> level));
			MemoryUtil.memFree(data);
		}
		return new Image(texture, source.translucent);
	}

	private void evict() {
		evict(entries.values(), KEEP);
		evict(cubes.values(), KEEP_CUBES);
		for (Entry entry : entries.values()) {
			if (entry.cubes != null && !cubes.containsKey(entry.cubes.shape)) {
				entry.cubes = null;
			}
			if (entry.tiles != null) {
				for (Entry tile : entry.tiles) {
					if (tile != null && !cubes.containsKey(tile.shape)) {
						entry.tiles = null;
						break;
					}
				}
			}
		}
	}

	private void evict(Collection<Entry> from, int age) {
		from.removeIf(entry -> {
			if (!entry.ready || frame - entry.used < age) {
				return false;
			}
			free(entry);
			return true;
		});
	}

	private void free(Entry entry) {
		if (entry.vertices == null) {
			return;
		}
		entry.vertices.close();
		entry.indices.close();
		for (Part part : entry.parts) {
			if (part.key != null && --part.image.users == 0) {
				images.remove(part.key);
				part.image.close();
			}
		}
	}

	// ---------- frame ----------

	/** Chooses visible objects and writes their matrices. Runs before the level passes. */
	public void prepare(CameraRenderState camera, Collection<SampObject.Custom> objects, List<float[]> markers, int area, int hour) {
		this.markers = markers;
		frame++;
		upload();
		if (frame % 300 == 0) {
			evict();
		}
		drawn.clear();
		blended.clear();
		for (int square = 0; square < 3; square++) {
			for (Entry entry : casters.get(square)) {
				entry.casting.get(square).clear();
			}
			casters.get(square).clear();
		}
		eye = camera.pos;
		if (Atmosphere.on()) {
			atmosphere.begin(camera);
		}
		for (Placement placement : map.placements) {
			placement.shown = false;
			if (placement.detailed.isEmpty() && !placement.removed && placement.inside(area) && placement.model.visible(hour)) {
				float range = Math.min(FAR, placement.model.distance() * DISTANCE_SCALE);
				if (distance(placement, eye) < range * range) {
					Entry entry = request(placement.model);
					placement.shown = entry.ready;
					showNear(entry, placement, camera.cullFrustum);
				}
			}
		}
		for (Placement placement : map.placements) {
			if (placement.detailed.isEmpty() || placement.removed || !placement.inside(area) || !placement.model.visible(hour)
					|| distance(placement, eye) > FAR * FAR) {
				continue;
			}
			for (Placement child : placement.detailed) {
				if (!child.shown && !child.removed) {
					show(request(placement.model), placement, camera.cullFrustum);
					break;
				}
			}
		}
		for (SampObject.Custom object : objects) {
			if (distance(object, eye) < object.distance * object.distance) {
				Entry entry = request(object.model);
				if (entry.ready) {
					object.stale = null;
				} else if (object.stale != null) {
					entry = request(object.stale);
				}
				showNear(entry, object, camera.cullFrustum);
			}
		}
		write(eye);
		if (Atmosphere.on()) {
			atmosphere.finish(objects, camera);
		}
	}

	private static double distance(Placement placement, Vec3 eye) {
		Transform t = placement.transform;
		double dx = t.x - eye.x;
		double dy = t.z - eye.y;
		double dz = -t.y - eye.z;
		return dx * dx + dy * dy + dz * dz;
	}

	private void show(Entry entry, Placement placement, Frustum frustum) {
		if (!entry.ready || entry.vertices == null) {
			return;
		}
		Transform t = placement.transform;
		float r = entry.radius;
		if (Atmosphere.on()) {
			effects(entry, placement);
		}
		if (entry.shape != null && entry.shape.east != WHOLE) {
			float[] b = entry.box;
			float x = t.worldX((b[0] + b[3]) / 2, (b[1] + b[4]) / 2, (b[2] + b[5]) / 2);
			float y = t.worldY((b[0] + b[3]) / 2, (b[1] + b[4]) / 2, (b[2] + b[5]) / 2);
			float z = t.worldZ((b[0] + b[3]) / 2, (b[1] + b[4]) / 2, (b[2] + b[5]) / 2);
			r = (float) Math.sqrt((b[3] - b[0]) * (b[3] - b[0]) + (b[4] - b[1]) * (b[4] - b[1]) + (b[5] - b[2]) * (b[5] - b[2])) / 2;
			if (!frustum.isVisible(new AABB(x - r, z - r, -y - r, x + r, z + r, -y + r))) {
				return;
			}
		} else if (!frustum.isVisible(new AABB(t.x - r, t.z - r, -t.y - r, t.x + r, t.z + r, -t.y + r))) {
			return;
		}
		if (entry.visible.isEmpty()) {
			drawn.add(entry);
		}
		entry.visible.add(placement);
	}

	private void effects(Entry entry, Placement placement) {
		if (!entry.lamps.isEmpty()) {
			atmosphere.shine(entry.lamps, placement.transform);
		}
		for (int square = 0; square < 3; square++) {
			boolean moves = square == Atmosphere.ROOFS && entry.model.look() != null;
			if (!moves && atmosphere.wants(square) && atmosphere.casts(square, placement.transform, entry.radius)) {
				if (entry.casting.get(square).isEmpty()) {
					casters.get(square).add(entry);
				}
				entry.casting.get(square).add(placement);
			}
		}
	}

	private void write(Vec3 eye) {
		instanceCount = 0;
		for (Entry entry : drawn) {
			entry.offset = instanceCount;
			instanceCount += entry.visible.size();
		}
		tints.clear();
		tintStart = instanceCount + 1 + markers.size();
		int coloured = 0;
		for (Entry entry : drawn) {
			for (Placement placement : entry.visible) {
				if (placement instanceof SampObject.Custom custom && !custom.materials.isEmpty()) {
					tints.put(custom, tintStart + coloured);
					coloured += (int) custom.materials.values().stream().filter(o -> o.colour != 0).count();
				}
			}
		}
		int shadows = tintStart + coloured;
		for (int square = 0; square < 3; square++) {
			for (Entry entry : casters.get(square)) {
				entry.shadow[square] = shadows;
				shadows += entry.casting.get(square).size();
			}
		}
		int size = shadows * INSTANCE_BYTES;
		if (instances == null || instances.size() < size) {
			if (instances != null) {
				instances.close();
			}
			instances = new MappableRingBuffer(() -> "San Andreas instances", GpuBuffer.USAGE_MAP_WRITE | GpuBuffer.USAGE_VERTEX, size * 3 / 2);
		} else {
			instances.rotate();
		}
		try (GpuBufferSlice.MappedView view = instances.currentBuffer().map(false, true)) {
			ByteBuffer out = view.data();
			for (Entry entry : drawn) {
				for (int i = 0; i < entry.visible.size(); i++) {
					Placement placement = entry.visible.get(i);
					put(out, placement.transform, eye, 0);
					for (Part part : entry.parts) {
						if (blended(part, placement)) {
							blended.add(new Blended(entry, part, placement, entry.offset + i, distance(placement, eye)));
						}
					}
				}
			}
			put(out, new Transform(), eye, 0);
			for (float[] marker : markers) {
				Transform t = new Transform().position(marker[0], marker[1], marker[2] - 1);
				t.m[0] = marker[3];
				t.m[4] = marker[3];
				t.m[8] = MARKER_HEIGHT;
				put(out, t, eye, 0);
			}
			for (Entry entry : drawn) {
				for (Placement placement : entry.visible) {
					if (placement instanceof SampObject.Custom custom) {
						for (Override override : custom.materials.values()) {
							if (override.colour != 0) {
								put(out, custom.transform, eye, override.colour);
							}
						}
					}
				}
			}
			for (int square = 0; square < 3; square++) {
				for (Entry entry : casters.get(square)) {
					for (Placement placement : entry.casting.get(square)) {
						put(out, placement.transform, eye, 0);
					}
				}
			}
		}
		blended.sort(Comparator.comparingDouble(Blended::distance).reversed());
	}

	/** Game axes to camera-relative Minecraft axes. A colour other than 0 replaces the colours of the vertices. */
	static void put(ByteBuffer out, Transform t, Vec3 eye, int colour) {
		float[] m = t.m;
		out.putFloat(m[0]).putFloat(m[3]).putFloat(m[6]).putFloat((float) (t.x - eye.x));
		out.putFloat(m[2]).putFloat(m[5]).putFloat(m[8]).putFloat((float) (t.z - eye.y));
		out.putFloat(-m[1]).putFloat(-m[4]).putFloat(-m[7]).putFloat((float) (-t.y - eye.z));
		if (colour == 0) {
			out.putFloat(0).putFloat(0).putFloat(0).putFloat(-1);
		} else {
			for (int c = 0; c < 4; c++) {
				out.putFloat((colour >>> c * 8 & 255) / 255f);
			}
		}
	}

	public void draw(RenderPass pass) {
		if (instances == null) {
			return;
		}
		pass.pushDebugGroup(() -> "San Andreas");
		GpuBuffer matrices = instances.currentBuffer();
		RenderSystem.bindDefaultUniforms(pass);
		pass.setPipeline(RenderSystem.getCompiledPipeline(SOLID, pass.activeSubpass()));
		pass.setUniform("DynamicTransforms", RenderSystem.getDynamicUniforms().writeTransform(RenderSystem.getModelViewMatrixCopy(),
				new Vector4f(1, weather.fogStart(), weather.fogEnd(), 0.4f), weather.light(), dark(surroundings())));
		for (Entry entry : drawn) {
			pass.setVertexBuffer(0, entry.vertices.slice());
			pass.setIndexBuffer(entry.indices, IndexType.INT);
			boolean plain = true;
			for (Placement placement : entry.visible) {
				plain &= !(placement instanceof SampObject.Custom custom) || custom.materials.isEmpty();
			}
			int batches = plain ? 1 : entry.visible.size();
			int each = plain ? entry.visible.size() : 1;
			for (int batch = 0; batch < batches; batch++) {
				Placement placement = entry.visible.get(batch);
				for (Part part : entry.parts) {
					if (!blended(part, placement)) {
						int instance = instance(part, placement, entry.offset + batch);
						pass.setVertexBuffer(1, matrices.slice((long) instance * INSTANCE_BYTES, (long) each * INSTANCE_BYTES));
						pass.setUniform("Sampler0", image(part, placement).view, sampler);
						pass.drawIndexed(part.count, each, part.first, 0, 0);
					}
				}
			}
			entry.visible.clear();
		}
		pass.popDebugGroup();
	}

	/** Everything opaque that stands between the light and one of the squares. */
	void drawShadows(RenderPass pass, int square) {
		GpuBuffer matrices = instances.currentBuffer();
		for (Entry entry : casters.get(square)) {
			int count = entry.casting.get(square).size();
			pass.setVertexBuffer(0, entry.vertices.slice());
			pass.setIndexBuffer(entry.indices, IndexType.INT);
			pass.setVertexBuffer(1, matrices.slice((long) entry.shadow[square] * INSTANCE_BYTES, (long) count * INSTANCE_BYTES));
			for (Part part : entry.parts) {
				if (!part.blended()) {
					pass.setUniform("Sampler0", part.image.view, sampler);
					pass.drawIndexed(part.count, count, part.first, 0, 0);
				}
			}
		}
	}

	/** Binds a plain white texture. */
	void blank(RenderPass pass) {
		pass.setUniform("Sampler0", white.view, sampler);
	}

	public Atmosphere atmosphere() {
		return atmosphere;
	}

	/** Water, glass and soft shadows go over the finished sky, in a pass of their own. */
	public void drawBlended(RenderTarget target) {
		if (instances == null) {
			return;
		}
		atmosphere.world(target);
		try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(() -> "San Andreas blended",
				RenderPassLayouts.COLOR_DEPTH, target.getColorTextureView(), Optional.empty(), target.getDepthTextureView(), OptionalDouble.empty())) {
			drawBlended(pass, instances.currentBuffer());
		}
		atmosphere.glow(target);
	}

	private void drawBlended(RenderPass pass, GpuBuffer matrices) {
		RenderSystem.bindDefaultUniforms(pass);
		Matrix4f surroundings = surroundings();
		boolean lit = atmosphere.active();
		pass.setPipeline(RenderSystem.getCompiledPipeline(lit ? SEA_LIT : SEA, pass.activeSubpass()));
		if (lit) {
			atmosphere.bind(pass);
		}
		pass.setUniform("DynamicTransforms", RenderSystem.getDynamicUniforms().writeTransform(RenderSystem.getModelViewMatrixCopy(),
				new Vector4f(weather.fogStart(), weather.fogEnd(), cubic ? 1 : 0, 0), weather.light(), surroundings));
		pass.setVertexBuffer(0, waterVertices.slice());
		pass.setVertexBuffer(1, matrices.slice((long) instanceCount * INSTANCE_BYTES, INSTANCE_BYTES));
		pass.setUniform("Sampler0", (waves == null ? white : waves).view, sampler);
		pass.draw(waterCount, 1, 0, 0);
		pass.setPipeline(RenderSystem.getCompiledPipeline(lit ? BLENDED_LIT : BLENDED, pass.activeSubpass()));
		if (lit) {
			atmosphere.bind(pass);
		}
		pass.setUniform("DynamicTransforms", RenderSystem.getDynamicUniforms().writeTransform(RenderSystem.getModelViewMatrixCopy(),
				new Vector4f(0, weather.fogStart(), weather.fogEnd(), 0.02f), weather.light(), dark(surroundings)));
		pass.setUniform("Sampler0", white.view, sampler);
		pass.setVertexBuffer(0, ringVertices.slice());
		for (int i = 0; i < markers.size(); i++) {
			pass.setVertexBuffer(1, matrices.slice((long) (instanceCount + 1 + i) * INSTANCE_BYTES, INSTANCE_BYTES));
			pass.draw(RING * 6, 1, 0, 0);
		}
		for (Blended item : blended) {
			pass.setVertexBuffer(0, item.entry.vertices.slice());
			pass.setIndexBuffer(item.entry.indices, IndexType.INT);
			int instance = instance(item.part, item.placement, item.instance);
			pass.setVertexBuffer(1, matrices.slice((long) instance * INSTANCE_BYTES, INSTANCE_BYTES));
			pass.setUniform("Sampler0", image(item.part, item.placement).view, sampler);
			pass.drawIndexed(item.part.count, 1, item.part.first, 0, 0);
		}
	}

	/** What both shaders read from the columns of the texture matrix: the sun, the upper and the lower sky, the water. */
	private Matrix4f surroundings() {
		float angle = Minecraft.getInstance().gameRenderer.mainCamera().attributeProbe().getValue(EnvironmentAttributes.SUN_ANGLE, 1f);
		float turn = weather.indoors() ? -0.3f : (float) Math.toRadians(angle);
		float seconds = (System.nanoTime() - born) / 1e9f % 3600;
		return new Matrix4f(new Vector4f((float) -Math.sin(turn), (float) Math.cos(turn), 0, 1 - 0.95f * weather.grey()),
				new Vector4f(weather.skyTop(), seconds), new Vector4f(weather.skyBottom(), weather.wet()), weather.water());
	}

	/** Models have no use for the colour of the water; they take the share of their night colours from there. */
	private Matrix4f dark(Matrix4f surroundings) {
		return new Matrix4f(surroundings).setColumn(3, new Vector4f(Atmosphere.on() ? weather.night() : 0,
				cubic ? within(eye.x) : -1, within(eye.y), within(eye.z)));
	}

	/** The place in a block of 64 metres, enough for the shader to find the lattice of the world. */
	private static float within(double value) {
		return (float) (value - Math.floor(value / 64) * 64);
	}

	private static @Nullable Override override(Part part, Placement placement) {
		return placement instanceof SampObject.Custom custom && part.slot < SLOTS ? custom.materials.get(part.slot) : null;
	}

	private Image image(Part part, Placement placement) {
		Override override = override(part, placement);
		if (override == null || override.txd == null) {
			return part.image;
		}
		Image image = override.txd.equals(Override.BLANK) ? white : overrides.get(override.image());
		return image == null ? part.image : image;
	}

	private boolean blended(Part part, Placement placement) {
		Override override = override(part, placement);
		if (override == null) {
			return part.blended();
		}
		return image(part, placement).translucent || (override.colour == 0 ? part.soft : override.colour >>> 24 < 255);
	}

	/** Number of the instance to draw a part with: a material with a colour has its own. */
	private int instance(Part part, Placement placement, int plain) {
		Override override = override(part, placement);
		if (override == null || override.colour == 0) {
			return plain;
		}
		int index = tints.get(placement);
		for (Map.Entry<Integer, Override> entry : ((SampObject.Custom) placement).materials.entrySet()) {
			if (entry.getKey() == part.slot) {
				break;
			}
			index += entry.getValue().colour != 0 ? 1 : 0;
		}
		return index;
	}

	/** Loads a server texture; must run outside a render pass. */
	public void prepare(Override override) {
		if (override.txd != null && !override.txd.startsWith("#") && !overrides.containsKey(override.image())) {
			Texture texture = map.texture(override.txd, override.texture);
			overrides.put(override.image(), texture == null ? null : image(override.image(), texture));
		}
	}

	/** Uploads a picture painted by the client under the name of its key; must run outside a render pass. */
	public void prepare(Override key, Texture painted) {
		overrides.computeIfAbsent(key.image(), name -> image(name, painted));
	}

	@java.lang.Override
	public void close() {
		workers.shutdownNow();
		builders.shutdownNow();
		entries.values().forEach(this::free);
		entries.clear();
		cubes.values().forEach(this::free);
		cubes.clear();
		for (Image image : overrides.values()) {
			if (image != null) {
				image.close();
			}
		}
		overrides.clear();
		white.close();
		atmosphere.close();
		if (waves != null) {
			waves.close();
		}
		sampler.close();
		waterVertices.close();
		ringVertices.close();
		if (instances != null) {
			instances.close();
		}
		for (Loaded rest = loaded.poll(); rest != null; rest = loaded.poll()) {
			MemoryUtil.memFree(rest.vertices);
			MemoryUtil.memFree(rest.indices);
		}
	}
}
