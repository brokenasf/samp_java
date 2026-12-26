package run.samp.gta.map;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.jspecify.annotations.Nullable;

import run.samp.gta.io.Archive;
import run.samp.gta.model.Mesh;
import run.samp.gta.model.Texture;
import run.samp.gta.vehicle.Around;
import run.samp.gta.vehicle.Garage;
import run.samp.gta.vehicle.Look;
import run.samp.gta.vehicle.Plate;
import run.samp.gta.vehicle.VehicleModel;

/** Definitions, placements and lazily parsed assets of an installed GTA San Andreas with SA-MP. */
public final class GtaMap {
	/**
	 * assembled: the model is an animated clump built from frames. on/off: hours a timed object is visible.
	 * look: null for everything except vehicles.
	 */
	public record Model(int id, String name, String txd, float distance, int flags, boolean assembled, int on, int off, @Nullable Look look) {
		private static final int DRAW_LAST = 4;
		private static final int NO_CULL = 0x200000;
		private static final int GLASS = 0x600;
		/** At the end of the name: the model as it looks after a blow, without its lamps. */
		private static final String BROKEN = "!";
		/** The same for the cracks over the model. */
		private static final String CRACKS = "~";

		public boolean drawLast() {
			return (flags & DRAW_LAST) != 0;
		}

		public boolean twoSided() {
			return (flags & NO_CULL) != 0;
		}

		public boolean vehicle() {
			return look != null;
		}

		/** A window that shatters. */
		public boolean glass() {
			return (flags & GLASS) != 0;
		}

		/** The same after a blow: with its dented version if it has one, and dark. */
		public Model broken() {
			return named(name + BROKEN);
		}

		/** A skin with cracks just over this model. */
		public Model cracked() {
			return named(name + CRACKS);
		}

		public boolean cracks() {
			return name.endsWith(CRACKS);
		}

		private Model named(String other) {
			return new Model(id, other, txd, distance, flags, assembled, on, off, look);
		}

		public Model with(Look other) {
			return new Model(id, name, txd, distance, flags, assembled, on, off, other);
		}

		public boolean visible(int hour) {
			return on == off || (on < off ? hour >= on && hour < off : hour >= on || hour < off);
		}
	}

	private static final int EVERY_AREA = 13;
	/** Column of data/surfinfo.dat. */
	private static final int CLIMBABLE = 34;
	/** The burnt factory in San Fierro, which main.scm of SA-MP hides at 0xC3F8: it stands in the place of the whole one. */
	private static final Set<Integer> HIDDEN = Set.of(11088, 11282);
	/**
	 * The only section without a text scene that main.scm of SA-MP switches on, at 0xC3D5. The others are for the single player:
	 * roadblocks of the closed cities in barriers1 and barriers2, truthsfarm, carter.
	 */
	private static final String SWITCHED_ON = "crack.ipl";
	private static final float VEHICLE_DISTANCE = 200;
	/** Textures common to all vehicles; the dictionary lies outside the archives. */
	private static final String SHARED_VEHICLE = "vehicle";

	public final Path root;
	public final Map<Integer, Model> models = new HashMap<>();
	public final List<Placement> placements = new ArrayList<>();
	/** Water polygons: x, y, z of three or four corners; the last two of four are swapped into a fan order. */
	public final List<float[]> water = new ArrayList<>();

	private final Archive archive = new Archive();
	private final List<Ground> grounds = new ArrayList<>();
	private final Map<String, String> parents = new HashMap<>();
	private final Map<String, Collision> collisions = new HashMap<>();
	private final Map<String, Map<String, ByteBuffer>> dictionaries = new ConcurrentHashMap<>();
	private final Garage garage;
	/** Libraries of clips by the numbers of the models that move. */
	private final Map<Integer, String> clips = new HashMap<>();
	private final Map<Integer, Cloth> cloths = new ConcurrentHashMap<>();
	private final Map<Integer, Optional<Machine>> machines = new ConcurrentHashMap<>();
	private final Map<Integer, VehicleModel> vehicles = new ConcurrentHashMap<>();
	private final Set<String> reported = ConcurrentHashMap.newKeySet();

	/** What the lines of data/object.dat say about the models. */
	public final Map<String, Matter> matter;
	/** Names of data/surfinfo.dat in small letters, by the numbers in the collision. */
	public final List<String> surfaces = new ArrayList<>();
	/** Those of them that hands can hold on to. */
	private final BitSet climbable = new BitSet();

	/** Whether a ped can climb over an edge of this surface. */
	public boolean climbable(int surface) {
		return climbable.get(surface);
	}

	public GtaMap(Path root) throws IOException {
		this.root = root;
		garage = new Garage(root);
		matter = Matter.read(root);
		for (String line : lines(root.resolve("data/surfinfo.dat"))) {
			String[] columns = line.split("\\s+");
			climbable.set(surfaces.size(), columns.length > CLIMBABLE && columns[CLIMBABLE].equals("1"));
			surfaces.add(columns[0]);
			grounds.add(ground(surfaces.getLast()));
		}
		for (String name : new String[] {"models/gta3.img", "models/gta_int.img", "SAMP/SAMP.img", "SAMP/custom.img", "SAMP/SAMPCOL.img"}) {
			archive.add(root.resolve(name));
		}
		List<Path> scenes = new ArrayList<>();
		for (String list : new String[] {"data/default.dat", "data/gta.dat"}) {
			for (String line : lines(root.resolve(list))) {
				String[] words = line.split("\\s+");
				if (words.length < 2) {
					continue;
				}
				Path file = root.resolve(words[1].replace('\\', '/'));
				if (words[0].equals("ide")) {
					define(file);
				} else if (words[0].equals("ipl") && words[1].endsWith(".ipl")) {
					scenes.add(file);
				}
			}
		}
		dictionaries.put(SHARED_VEHICLE, Texture.dictionary(
				ByteBuffer.wrap(Files.readAllBytes(root.resolve("models/generic/vehicle.txd"))).order(ByteOrder.LITTLE_ENDIAN)));
		define(root.resolve("SAMP/SAMP.ide"));
		define(root.resolve("SAMP/CUSTOM.ide"));
		scenes.add(root.resolve("SAMP/SAMP.ipl"));
		Map<String, List<Placement>> scenesByName = new HashMap<>();
		for (Path scene : scenes) {
			String name = scene.getFileName().toString().toLowerCase(Locale.ROOT);
			place(scene, scenesByName.computeIfAbsent(name.substring(0, name.length() - 4), key -> new ArrayList<>()));
		}
		for (String name : archive.names(n -> n.endsWith(".ipl"))) {
			int stream = name.indexOf("_stream");
			if (stream < 0 && !name.equals(SWITCHED_ON)) {
				continue;
			}
			stream(archive.read(name), stream < 0 ? List.of() : scenesByName.getOrDefault(name.substring(0, stream), List.of()));
		}
		placements.addAll(Furniture.read(this));
		for (String name : archive.names(n -> n.endsWith(".col"))) {
			Collision.read(archive.read(name), collisions);
		}
		for (String line : lines(root.resolve("data/water.dat"))) {
			String[] words = line.split("\\s+");
			if ((words.length == 22 || words.length == 29) && (Integer.parseInt(words[words.length - 1]) & 1) != 0) {
				int corners = words.length / 7;
				float[] polygon = new float[corners * 3];
				for (int i = 0; i < corners; i++) {
					int from = corners == 4 && i > 1 ? 5 - i : i;
					for (int c = 0; c < 3; c++) {
						polygon[i * 3 + c] = Float.parseFloat(words[from * 7 + c]);
					}
				}
				water.add(polygon);
			}
		}
	}

	public static List<String> lines(Path file) throws IOException {
		if (!Files.isRegularFile(file)) {
			return List.of();
		}
		List<String> result = new ArrayList<>();
		for (String line : Files.readAllLines(file, StandardCharsets.ISO_8859_1)) {
			int comment = line.indexOf('#');
			String text = (comment < 0 ? line : line.substring(0, comment)).strip().toLowerCase(Locale.ROOT);
			if (!text.isEmpty()) {
				result.add(text);
			}
		}
		return result;
	}

	/** Soft ground that wheels throw up. */
	public enum Ground {
		SAND, GRASS, DIRT, GRAVEL
	}

	/** What a surface of data/surfinfo.dat is made of, or null when it is hard. */
	public Ground ground(int surface) {
		return surface >= 0 && surface < grounds.size() ? grounds.get(surface) : null;
	}

	private static Ground ground(String name) {
		return name.contains("sand") || name.contains("beach") || name.contains("desert") ? Ground.SAND
				: name.contains("grass") || name.contains("meadow") || name.contains("forest") || name.contains("forrest")
						|| name.contains("woodland") || name.contains("bushy") || name.contains("cornfield") ? Ground.GRASS
				: name.contains("dirt") || name.contains("mud") || name.contains("wasteground") || name.contains("flowerbed") ? Ground.DIRT
				: name.contains("gravel") || name.contains("rubble") || name.contains("railtrack") ? Ground.GRAVEL : null;
	}

	private void define(Path file) throws IOException {
		String section = "";
		for (String line : lines(file)) {
			// Vehicle lines mix commas and tabs.
			String[] f = line.split(section.equals("cars") ? "[\\s,]+" : "\\s*,\\s*");
			if (f.length == 1) {
				section = f[0];
				continue;
			}
			switch (section) {
				case "txdp" -> parents.put(f[0], f[1]);
				case "objs", "tobj" -> {
					boolean timed = section.equals("tobj");
					int tail = f.length - (timed ? 2 : 0);
					int id = Integer.parseInt(f[0]);
					models.put(id, new Model(id, f[1], f[2], Float.parseFloat(f[tail - 2]), Integer.parseInt(f[tail - 1]), false,
							timed ? Integer.parseInt(f[tail]) : 0, timed ? Integer.parseInt(f[tail + 1]) : 0, null));
				}
				case "anim" -> {
					int id = Integer.parseInt(f[0]);
					models.put(id, new Model(id, f[1], f[2], Float.parseFloat(f[4]), Integer.parseInt(f[5]), true, 0, 0, null));
					clips.put(id, f[3]);
				}
				case "weap" -> {
					int id = Integer.parseInt(f[0]);
					models.put(id, new Model(id, f[1], f[2], Float.parseFloat(f[5]), 0, true, 0, 0, null));
				}
				case "cars" -> {
					int id = Integer.parseInt(f[0]);
					models.put(id, new Model(id, f[1], f[2], VEHICLE_DISTANCE, 0, true, 0, 0, Look.plain(0, 0)));
					garage.define(id, f);
					parents.putIfAbsent(f[2], SHARED_VEHICLE);
				}
				default -> {
				}
			}
		}
	}

	/** Seat position in the vehicle: 0 is the driver, then front, rear left and rear right passengers. */
	public float[] seat(Model vehicle, int seat) {
		return vehicle(vehicle).seat(seat);
	}

	private void place(Path file, List<Placement> scene) throws IOException {
		String section = "";
		List<Integer> links = new ArrayList<>();
		for (String line : lines(file)) {
			String[] f = line.split("\\s*,\\s*");
			if (f.length == 1) {
				section = f[0];
			} else if (section.equals("inst")) {
				float[] pose = new float[7];
				for (int i = 0; i < 7; i++) {
					pose[i] = Float.parseFloat(f[3 + i]);
				}
				scene.add(add(Integer.parseInt(f[0]), Integer.parseInt(f[2]), pose));
				links.add(Integer.parseInt(f[10]));
			}
		}
		for (int i = 0; i < links.size(); i++) {
			link(scene.get(i), links.get(i), scene);
		}
	}

	private void stream(ByteBuffer data, List<Placement> scene) {
		if (data.remaining() < 32 || data.getInt(0) != 0x79726E62) {
			return;
		}
		int count = data.getInt(4);
		int start = data.getInt(28);
		for (int i = 0; i < count; i++) {
			int at = start + i * 40;
			float[] pose = new float[7];
			for (int c = 0; c < 7; c++) {
				pose[c] = data.getFloat(at + c * 4);
			}
			link(add(data.getInt(at + 28), data.getInt(at + 32), pose), data.getInt(at + 36), scene);
		}
	}

	private Placement add(int id, int area, float[] pose) {
		Model model = models.get(id);
		Placement placement = new Placement(model, area & 255, new Transform().quaternion(-pose[3], -pose[4], -pose[5], pose[6])
				.position(pose[0], pose[1], pose[2]));
		if (model != null && !HIDDEN.contains(id)) {
			placements.add(placement);
		}
		return placement;
	}

	private static void link(Placement detailed, int lod, List<Placement> scene) {
		if (lod >= 0 && lod < scene.size()) {
			detailed.lod = scene.get(lod);
			detailed.lod.detailed.add(detailed);
		}
	}

	/** An object of the map or of the server. */
	public static class Placement {
		public final Model model;
		public final int area;
		public final Transform transform;
		public final List<Placement> detailed = new ArrayList<>();
		public Placement lod;
		public boolean removed;
		/** Removed only because something has knocked it over or broken it. */
		public boolean knocked;
		/** Set by the renderer: the detailed object replaces its distant version this frame. */
		public boolean shown;

		public Placement(Model model, int area, Transform transform) {
			this.model = model;
			this.area = area;
			this.transform = transform;
		}

		public boolean inside(int current) {
			return area == current || area == EVERY_AREA;
		}
	}

	/** Parses the model; null when the game has no usable file. Safe from any thread. */
	public Mesh mesh(Model model) {
		if (Chip.is(model)) {
			return Chip.mesh();
		}
		if (Cloth.is(model)) {
			return cloth(models.get(model.id)).mesh(model);
		}
		if (model.cracks()) {
			Mesh mesh = mesh(model.named(model.name.substring(0, model.name.length() - Model.CRACKS.length())));
			if (mesh != null) {
				mesh.lamps.clear();
			}
			return mesh;
		}
		if (model.name.endsWith(Model.BROKEN)) {
			String whole = model.name.substring(0, model.name.length() - Model.BROKEN.length());
			ByteBuffer dff = archive.read(whole + ".dff");
			return dff == null ? null : Mesh.broken(dff, model.assembled);
		}
		int part = model.name.indexOf(Machine.PART);
		ByteBuffer data = archive.read((part < 0 ? model.name : model.name.substring(0, part)) + ".dff");
		if (data == null) {
			report(model.name + ".dff is missing");
			return null;
		}
		try {
			if (part >= 0) {
				return Mesh.part(data, Integer.parseInt(model.name.substring(part + 1)));
			}
			Machine machine = machine(model);
			return model.look != null ? vehicle(model).build(model.look) : Mesh.read(data, model.assembled, machine == null ? null : machine::moves);
		} catch (RuntimeException error) {
			report(model.name + ".dff: " + error);
			return null;
		}
	}

	/** The structure of a model that hangs on bones. Safe from any thread. */
	public Cloth cloth(Model model) {
		return cloths.computeIfAbsent(model.id, id -> Cloth.read(archive, model.name));
	}

	/** The model has a line of its own for a clip. */
	public boolean moving(Model model) {
		return clips.containsKey(model.id);
	}

	/** The moving parts of a model, or null for the many that stand still. Safe from any thread. */
	public Machine machine(Model model) {
		return !clips.containsKey(model.id) ? null : machines.computeIfAbsent(model.id, id -> {
			ByteBuffer dff = archive.read(model.name + ".dff");
			ByteBuffer ifp = archive.read(clips.get(id) + ".ifp");
			return dff == null || ifp == null ? Optional.empty() : Optional.ofNullable(Machine.read(model, dff, ifp));
		}).orElse(null);
	}

	/** Null for objects without collision. */
	public Collision collision(Model model) {
		return model.look != null ? vehicle(model).collision : collisions.get(model.name);
	}

	/** Structure of a vehicle that the game has. Safe from any thread. */
	public VehicleModel vehicle(Model model) {
		return vehicles.computeIfAbsent(model.id, id -> new VehicleModel(this, garage, model, file(model.name)));
	}

	/** An empty place for a body that moves by itself. */
	public Around around() {
		return garage.around();
	}

	/** A colour of vehicles by its number, RGB. */
	public int colour(int number) {
		return garage.colour(number);
	}

	/** Contents of a model file, or null. */
	public ByteBuffer file(String model) {
		return archive.read(model + ".dff");
	}

	/** Name of the picture in a paintjob dictionary, or null when the vehicle has no such paintjob. */
	public String paintjob(String dictionary) {
		return dictionary(dictionary).keySet().stream().findFirst().orElse(null);
	}

	private Map<String, ByteBuffer> dictionary(String txd) {
		return dictionaries.computeIfAbsent(txd, key -> Texture.dictionary(archive.read(key + ".txd")));
	}

	/** Finds the texture in the dictionary or its parents; a name with a slash holds its own dictionary. Safe from any thread. */
	public Texture texture(String txd, String name) {
		if (name.startsWith(Plate.PREFIX)) {
			return Plate.paint(name.substring(Plate.PREFIX.length()));
		}
		int slash = name.indexOf('/');
		if (slash >= 0) {
			return texture(name.substring(0, slash), name.substring(slash + 1));
		}
		for (String at = txd; at != null; at = parents.get(at)) {
			ByteBuffer raster = dictionary(at).get(name);
			if (raster != null) {
				try {
					return Texture.read(raster);
				} catch (RuntimeException error) {
					report(txd + "/" + name + ": " + error);
					return null;
				}
			}
		}
		report(txd + "/" + name + " is missing");
		return null;
	}

	private void report(String problem) {
		reported.add(problem);
	}

	/** Assets that could not be read so far. */
	public Set<String> problems() {
		return reported;
	}

	public int collisionCount() {
		return collisions.size();
	}
}
