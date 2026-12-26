package run.samp.gta.vehicle;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.jspecify.annotations.Nullable;

import run.samp.gta.io.Rw;
import run.samp.gta.map.Collision;
import run.samp.gta.map.GtaMap;
import run.samp.gta.model.Mesh;

/** Structure of a vehicle model: its moving parts, seats and collision. Builds a mesh for every look. */
public final class VehicleModel {
	public enum Kind {
		CAR, BIKE, BICYCLE, BOAT, HELI, PLANE, TRAIN, TRAILER;

		public boolean twoWheeled() {
			return this == BIKE || this == BICYCLE;
		}
	}

	/** How a part moves. Rotors turn around the height, tail rotors across, propellers along the vehicle. */
	public enum Role {
		WHEEL, ROTOR, TAIL_ROTOR, PROPELLER, FORK, ARM, DOOR
	}

	/**
	 * A part drawn on its own. frame: rows right, up, at and position in the vehicle; pivot: what it turns around while steering.
	 * index: number of the door or of the wheel in the order of the tyre bits.
	 */
	public record Piece(String name, Role role, float[] frame, float[] pivot, boolean steers, boolean fast, int index, float radius) {
	}

	/** In the order of the damage word; the word has no place for the rear doors. */
	public static final List<String> DOORS = List.of("bonnet", "boot", "door_lf", "door_rf", "door_lr", "door_rr");
	private static final List<String> PANELS = List.of("wing_lf", "wing_rf", "wing_lr", "wing_rr", "windscreen", "bump_front", "bump_rear");
	/** Part of a look that is a wheel from the tuning shop; its model number follows. */
	public static final String TUNED = "wheel:";
	public static final int TOWTRUCK = 525;
	public static final int TRACTOR = 531;
	/** Trailers on four wheels, which need no legs. */
	private static final Set<Integer> BAGGAGE = Set.of(606, 607);
	/** Half a head, and the height under which only the seat itself is. */
	private static final float HEAD = 0.15f;
	private static final float BACKREST = 0.35f;
	private static final int MISSING_PANEL = 3;
	private static final int MISSING_DOOR = 4;

	private static final Pattern WHEEL_DUMMY = Pattern.compile("wheel_[lr][fmb]\\d?_dummy");
	private static final Pattern EXTRA = Pattern.compile("extra\\d");
	private static final Pattern NEVER = Pattern.compile(".*_vlo\\d?|.*gunflash.*|.*_l[12]");
	private static final Pattern DAMAGED = Pattern.compile(".*_dam\\d*");

	/** Beginning of the name of a tuning part and the frame it is fastened to. The last four replace a part of the vehicle. */
	private static final String[][] SOCKETS = {{"bntl_", "ug_bonnet_left"}, {"bntr_", "ug_bonnet_right"}, {"bnt_", "ug_bonnet"},
			{"spl_", "ug_spoiler"}, {"wg_l_", "ug_wing_left"}, {"wg_r_", "ug_wing_right"}, {"fbb_", "ug_frontbullbar"},
			{"bbb_", "ug_backbullbar"}, {"lgt_", "ug_lights"}, {"rf_", "ug_roof"}, {"nto_", "ug_nitro"}, {"hydralics", ""}, {"stereo", ""},
			{"wheel_", "wheel"}, {"exh_", "exhaust_ok"}, {"fbmp_", "bump_front"}, {"rbmp_", "bump_rear"}, {"misc_c_", "misc_c"}};
	private static final int REPLACING = 14;

	private record Frame(String name, int parent, float[] local, float[] whole) {
	}

	private record Atomic(int frame, int geometry) {
	}

	private final GtaMap map;
	private final GtaMap.Model model;
	private final Garage garage;
	private final List<Frame> frames = new ArrayList<>();
	private final List<Atomic> atomics = new ArrayList<>();
	/** Parts of the body that have a dented version. */
	private final Set<String> dented = new HashSet<>();
	private final Map<Integer, Integer> doorFrames = new HashMap<>();
	private int wheelAtomic = -1;

	public final Kind kind;
	private final float[] rooms = {Float.NaN, Float.NaN, Float.NaN, Float.NaN};
	public final Handling handling;
	public final Seating seating;
	/** Diameters of tuning wheels, front and rear. */
	public final float frontWheel;
	public final float rearWheel;
	public final List<Piece> pieces = new ArrayList<>();
	/** Null for a few models without one. */
	public final Collision collision;
	/** Corners of the collision, or of a usual car. */
	public final float[] low = {-1, -2.3f, -0.7f};
	public final float[] high = {1, 2.3f, 0.8f};
	/** Height of the origin over the road. */
	public final float ride;
	/** Nose up of an aircraft on the ground, in radians. */
	public final float stance;
	/** Distance between the axles and the middle between them. */
	public final float wheelbase;
	public final float axles;

	public VehicleModel(GtaMap map, Garage garage, GtaMap.Model model, ByteBuffer data) {
		this.map = map;
		this.garage = garage;
		this.model = model;
		Garage.Type type = garage.type(model.id());
		kind = type.kind();
		handling = garage.handling(type);
		seating = garage.seating(type);
		frontWheel = type.frontWheel();
		rearWheel = type.rearWheel();
		List<Rw.Section> parts = Mesh.clump(data);
		read(parts);
		collision = collision(parts);
		if (collision != null && collision.triangles.length > 0) {
			for (int c = 0; c < 3; c++) {
				low[c] = Float.MAX_VALUE;
				high[c] = -Float.MAX_VALUE;
			}
			for (int i = 0; i < collision.triangles.length; i++) {
				low[i % 3] = Math.min(low[i % 3], collision.triangles[i]);
				high[i % 3] = Math.max(high[i % 3], collision.triangles[i]);
			}
		}
		find(Rw.find(parts, Rw.GEOMETRY_LIST));
		float bottom = Float.MAX_VALUE;
		float front = -Float.MAX_VALUE;
		float rear = Float.MAX_VALUE;
		for (Piece piece : pieces) {
			if (piece.role == Role.WHEEL) {
				bottom = Math.min(bottom, piece.frame[11] - piece.radius);
				front = Math.max(front, piece.frame[10]);
				rear = Math.min(rear, piece.frame[10]);
			}
		}
		boolean aircraft = kind == Kind.HELI || kind == Kind.PLANE;
		Chassis springs = aircraft || kind == Kind.TRAILER || kind == Kind.CAR && bottom > 0 ? springs() : null;
		// The seaplane has no wheels in the data to stand on.
		if (springs != null && Math.abs(springs.restPitch()) < 0.5) {
			ride = (float) springs.rest();
			stance = aircraft ? (float) springs.restPitch() : 0;
			for (Piece piece : pieces) {
				if (piece.role == Role.WHEEL && piece.frame != piece.pivot) {
					// The springs are pressed while the wheel stays on the road.
					piece.frame[11] = (piece.radius - ride - piece.frame[10] * (float) Math.sin(stance)) / (float) Math.cos(stance);
				}
			}
		} else {
			ride = bottom < 0 ? -bottom : Math.max(0.3f, -low[2]);
			stance = 0;
		}
		wheelbase = front - rear > 0.5f ? front - rear : Math.max(1, (high[1] - low[1]) * 0.6f);
		axles = front >= rear ? (front + rear) / 2 : 0;
	}

	/** The body for swimming; null for what is no boat. */
	public @Nullable Hull hull() {
		Handling.Boat boat = kind == Kind.BOAT ? garage.boat(garage.type(model.id())) : null;
		if (boat == null || handling.wheels() == null || collision == null) {
			return null;
		}
		float[] box = collision.box;
		return new Hull(handling, boat, model.id(), collision.spheres, new float[] {box[0], box[1], box[2]}, new float[] {box[3], box[4], box[5]});
	}

	/** The body on its springs for driving on wheels; null for what has none. */
	public @Nullable Chassis chassis() {
		return kind == Kind.CAR || kind.twoWheeled() ? springs() : null;
	}

	/** The body that moves through the world by itself; null for trains and for what has no data. */
	public @Nullable Body body() {
		return kind == Kind.TRAIN ? null : kind == Kind.BOAT ? hull() : springs();
	}

	/** Aircraft stand on the same springs as cars, also when their wheels are never drawn. */
	private @Nullable Chassis springs() {
		boolean bike = kind.twoWheeled();
		if (handling.wheels() == null || bike && garage.bike(garage.type(model.id())) == null) {
			return null;
		}
		float[][] wheels = new float[bike ? 2 : 4][];
		for (int i = 0; i < frames.size(); i++) {
			int at = (bike ? List.of("wheel_front", "wheel_rear") : List.of("wheel_lf_dummy", "wheel_lb_dummy", "wheel_rf_dummy", "wheel_rb_dummy"))
					.indexOf(frames.get(i).name);
			if (at >= 0) {
				float[] whole = whole(i);
				wheels[at] = new float[] {whole[9], whole[10], whole[11]};
			}
		}
		for (float[] wheel : wheels) {
			if (wheel == null) {
				return null;
			}
		}
		Garage.Type type = garage.type(model.id());
		boolean rotor = kind == Kind.HELI;
		Wings wings = (rotor || kind == Kind.PLANE) && garage.flight(type) != null
				? new Wings(model.id(), rotor, handling, garage.flight(type), garage.hover()) : null;
		return new Chassis(handling, bike ? garage.bike(type) : null, kind == Kind.BICYCLE, wheels, frontWheel, rearWheel,
				collision == null ? new float[0] : collision.spheres, collision == null ? new float[6] : collision.box,
				kind == Kind.TRAILER && !BAGGAGE.contains(model.id()), kind == Kind.TRAILER && BAGGAGE.contains(model.id()), wings);
	}

	/** This vehicle as something that others run into; the speeds are for a step. Null without the data for it. */
	public Around.@Nullable Other other(Vector3d at, Quaterniond turn, Vector3d velocity, Vector3d spin) {
		if (handling.wheels() == null) {
			return null;
		}
		double[] centre = handling.wheels().centre();
		return new Around.Other(handling.mass(), handling.wheels().turn(), turn.transform(new Vector3d(centre)).add(at), velocity, spin);
	}

	public int id() {
		return model.id();
	}

	/** Metres from the origin to the farthest corner. */
	public float reach() {
		return (float) Math.sqrt(Math.max(square(low), square(high)));
	}

	private static float square(float[] v) {
		return v[0] * v[0] + v[1] * v[1] + v[2] * v[2];
	}

	/** How strongly a blow damages it, 0x6F5080. */
	public float damage() {
		return handling.damage() * 2000 / handling.mass();
	}

	private static final Set<Integer> HOOKED = Set.of(403, 514, 515, 591);
	private static final Set<Integer> CARTS = Set.of(485, 583, 606, 607);
	private static final Set<Integer> CART_TRAILERS = Set.of(606, 607, 608);

	/** Where something is hitched behind, 0x6AF250 and 0x6CFD60. lowered: how far the arm of a tow truck or a tractor is down. */
	public float[] bar(int behind, float lowered) {
		int id = model.id();
		if (id == TOWTRUCK || id == TRACTOR) {
			return new float[] {0, box(1) - (id == TOWTRUCK ? 1.05f : 0.6f), 0.5f + 0.5f * (1 - lowered) - ride};
		}
		boolean cart = CARTS.contains(id) && CART_TRAILERS.contains(behind);
		if (kind != Kind.TRAILER && (HOOKED.contains(id) || cart || id == 552 && behind == 611)) {
			float[] hook = point("misc_a");
			if (hook != null) {
				return hook;
			}
		}
		return new float[] {0, box(1) + (kind == Kind.TRAILER ? 0.05f : -0.5f), 0.5f - ride};
	}

	/** Where it is hitched itself, 0x6AF1D0 and 0x6CEEA0. */
	public float[] hitch() {
		float[] hook = kind == Kind.TRAILER ? point("hookup") : null;
		return hook != null ? hook : new float[] {0, box(4) - 0.5f, 0.5f - ride};
	}

	private float box(int side) {
		return collision == null ? side < 3 ? low[side] : high[side - 3] : collision.box[side];
	}

	/** An empty place for a body to move in. */
	public Around around() {
		return garage.around();
	}

	private static Collision collision(List<Rw.Section> parts) {
		Rw.Section extension = Rw.find(parts, Rw.EXTENSION);
		Rw.Section section = extension == null ? null : Rw.find(extension.children(), Rw.COLLISION);
		if (section == null) {
			return null;
		}
		Map<String, Collision> found = new HashMap<>();
		Collision.read(section.data(), found);
		return found.values().stream().findFirst().orElse(null);
	}

	private void read(List<Rw.Section> parts) {
		List<Rw.Section> list = Rw.find(parts, Rw.FRAME_LIST).children();
		ByteBuffer data = list.getFirst().data();
		List<String> names = Mesh.names(list);
		for (int i = 0; i < names.size(); i++) {
			float[] local = new float[12];
			for (int c = 0; c < 12; c++) {
				local[c] = data.getFloat(4 + i * 56 + c * 4);
			}
			frames.add(new Frame(names.get(i).strip(), data.getInt(4 + i * 56 + 48), local, Mesh.matrix(data, i)));
		}
		for (Rw.Section section : parts) {
			if (section.kind() == Rw.ATOMIC) {
				ByteBuffer head = section.children().getFirst().data();
				atomics.add(new Atomic(head.getInt(0), head.getInt(4)));
			}
		}
		for (Atomic atomic : atomics) {
			if (DAMAGED.matcher(frames.get(atomic.frame).name).matches()) {
				dented.add(component(atomic.frame));
			}
		}
	}

	// ---------- moving parts ----------

	/** The one wheel in the file that is drawn at every dummy: it hangs on the right front one, mostly under the name "wheel". */
	private boolean spun(int frame) {
		String name = frames.get(frame).name;
		int parent = frames.get(frame).parent;
		return name.equals("wheel") || name.startsWith("wheel") && !name.startsWith("wheel_") && parent >= 0 && frames.get(parent).name.equals("wheel_rf_dummy");
	}

	private void find(Rw.Section geometries) {
		Map<Integer, String> drawn = new HashMap<>();
		for (Atomic atomic : atomics) {
			drawn.put(atomic.frame, frames.get(atomic.frame).name);
			if (wheelAtomic < 0 && spun(atomic.frame)) {
				wheelAtomic = atomic.frame;
			}
		}
		Map<Integer, Float> radii = radii(geometries);
		for (int i = 0; i < frames.size(); i++) {
			String name = frames.get(i).name;
			float[] whole = whole(i);
			if (wheelAtomic >= 0 && WHEEL_DUMMY.matcher(name).matches() && !drawn.containsKey(i)) {
				float[] frame = Mesh.multiply(frames.get(wheelAtomic).local, whole);
				if (name.charAt(6) == 'l') {
					for (int c = 0; c < 6; c++) {
						frame[c] = -frame[c];
					}
				}
				boolean front = name.charAt(7) == 'f';
				int tyre = (name.charAt(6) == 'l' ? 2 : 0) + (front ? 1 : 0);
				pieces.add(new Piece("wheel", Role.WHEEL, frame, whole, front, false, tyre, radii.getOrDefault(wheelAtomic, 0.35f)));
			} else if (drawn.containsKey(i) && (name.equals("wheel_l") || name.equals("wheel_r"))) {
				// Only the front wheels of the stunt plane have their own names; its rear wheel belongs to the body.
				float[] dummy = whole(frames.get(i).parent);
				pieces.add(new Piece(name, Role.WHEEL, whole.clone(), dummy, true, false, name.endsWith("l") ? 3 : 1, radii.getOrDefault(i, 0.35f)));
			} else if (drawn.containsKey(i) && role(name) != null) {
				boolean front = name.equals("wheel_front");
				int fork = front ? index("forks_front") : -1;
				pieces.add(new Piece(name, role(name), whole, fork < 0 ? whole : whole(fork), front || role(name) == Role.FORK,
						name.startsWith("moving"), front ? 1 : 0, radii.getOrDefault(i, 0.35f)));
			}
			int door = name.endsWith("_dummy") ? DOORS.indexOf(name.substring(0, name.length() - 6)) : -1;
			if (door >= 0 && doorFrames.putIfAbsent(door, i) == null) {
				pieces.add(new Piece(DOORS.get(door), Role.DOOR, whole, whole, false, false, door, 0));
			}
		}
	}

	private Role role(String name) {
		return switch (name) {
			case "wheel_front", "wheel_rear" -> Role.WHEEL;
			case "forks_front", "handlebars" -> Role.FORK;
			case "static_rotor", "moving_rotor" -> Role.ROTOR;
			case "static_rotor2", "moving_rotor2" -> Role.TAIL_ROTOR;
			case "static_prop", "moving_prop", "static_prop2", "moving_prop2" -> Role.PROPELLER;
			case "misc_a" -> model.id() == TOWTRUCK ? Role.ARM : null;
			default -> null;
		};
	}

	private Map<Integer, Float> radii(Rw.Section list) {
		List<Rw.Section> geometries = geometries(list);
		Map<Integer, Float> result = new HashMap<>();
		for (Atomic atomic : atomics) {
			if (frames.get(atomic.frame).name.startsWith("wheel")) {
				Mesh mesh = new Mesh();
				mesh.append(geometries.get(atomic.geometry), null);
				float radius = 0;
				for (int i = 2; i < mesh.positions.length; i += 3) {
					radius = Math.max(radius, mesh.positions[i]);
				}
				result.put(atomic.frame, radius);
			}
		}
		return result;
	}

	private static List<Rw.Section> geometries(Rw.Section list) {
		return list.children().stream().filter(s -> s.kind() == Rw.GEOMETRY).toList();
	}

	/** Matrix of a frame in the vehicle; the root itself is the placement. */
	private float[] whole(int frame) {
		float[] whole = frames.get(frame).whole;
		return whole == null ? new float[] {1, 0, 0, 0, 1, 0, 0, 0, 1, 0, 0, 0} : whole;
	}

	private int index(String name) {
		for (int i = 0; i < frames.size(); i++) {
			if (frames.get(i).name.equals(name)) {
				return i;
			}
		}
		return -1;
	}

	/** Position of a frame, or null. */
	public float[] point(String name) {
		int index = index(name);
		return index < 0 ? null : new float[] {whole(index)[9], whole(index)[10], whole(index)[11]};
	}

	/** Seat 0 is the driver, then the front, rear left and rear right passengers; on a bike the passenger sits behind. */
	public float[] seat(int place) {
		boolean front = place == 0 || place == 1 && !kind.twoWheeled();
		float[] position = point(front ? "ped_frontseat" : "ped_backseat");
		if (position == null) {
			return new float[3];
		}
		if (!kind.twoWheeled() && (place == 0 || place == 2)) {
			position[0] = -position[0];
		}
		return position;
	}

	/** Free height between a seat and the roof over it, infinite where the head is in the open. */
	public float room(int place) {
		int seat = Math.clamp(place, 0, rooms.length - 1);
		if (Float.isNaN(rooms[seat])) {
			rooms[seat] = kind.twoWheeled() ? Float.POSITIVE_INFINITY : room(build(Look.plain(1, 1)), seat(seat));
		}
		return rooms[seat];
	}

	/** The lowest of nine places over the head; a third of them in the open means that there is no roof. */
	private static float room(Mesh mesh, float[] seat) {
		float lowest = Float.POSITIVE_INFINITY;
		int open = 0;
		for (int i = 0; i < 9; i++) {
			float roof = roof(mesh, seat[0] + (i % 3 - 1) * HEAD, seat[1] + (i / 3 - 1) * HEAD, seat[2] + BACKREST);
			open += Float.isNaN(roof) ? 1 : 0;
			lowest = Float.isNaN(roof) ? lowest : Math.min(lowest, roof);
		}
		return open >= 3 ? Float.POSITIVE_INFINITY : lowest - seat[2];
	}

	/** The highest surface over a point, NaN without one. */
	private static float roof(Mesh mesh, float x, float y, float from) {
		float[] p = mesh.positions;
		float best = Float.NaN;
		for (int i = 0; i + 2 < mesh.indices.length; i += 3) {
			int a = mesh.indices[i] * 3;
			int b = mesh.indices[i + 1] * 3;
			int c = mesh.indices[i + 2] * 3;
			float area = (p[b] - p[a]) * (p[c + 1] - p[a + 1]) - (p[c] - p[a]) * (p[b + 1] - p[a + 1]);
			float u = ((p[b] - x) * (p[c + 1] - y) - (p[c] - x) * (p[b + 1] - y)) / area;
			float v = ((p[c] - x) * (p[a + 1] - y) - (p[a] - x) * (p[c + 1] - y)) / area;
			if (u >= 0 && v >= 0 && u + v <= 1) {
				float z = u * p[a + 2] + v * p[b + 2] + (1 - u - v) * p[c + 2];
				best = z > from && !(z <= best) ? z : best;
			}
		}
		return best;
	}

	/** Numbers of the optional parts of the model. */
	public int extras(int seed) {
		List<Integer> present = new ArrayList<>();
		for (Atomic atomic : atomics) {
			String name = frames.get(atomic.frame).name;
			if (EXTRA.matcher(name).matches()) {
				present.add(name.charAt(5) - '1');
			}
		}
		return garage.extras(garage.type(model.id()), present, seed);
	}

	/** Colours from the game data for vehicles whose colours the server leaves open. */
	public int[] colours(int seed) {
		return garage.colours(model.name(), seed);
	}

	// ---------- tuning ----------

	/** Place of a tuning part, or -1 for objects of other kinds. Two parts cannot share a place. */
	public static int socket(String part) {
		for (int i = 0; i < SOCKETS.length; i++) {
			if (part.startsWith(SOCKETS[i][0])) {
				return i;
			}
		}
		return -1;
	}

	public static boolean wheel(String part) {
		return part.startsWith("wheel_");
	}

	/** The part mounted on the other side together with this one, or null. */
	public String linked(String part) {
		return garage.linked(part);
	}

	// ---------- meshes ----------

	/** The body part a frame belongs to: the name of the nearest dummy above it. */
	private String component(int frame) {
		for (int at = frame; at >= 0; at = frames.get(at).parent) {
			String name = frames.get(at).name;
			if (name.endsWith("_dummy") && !name.equals("chassis_dummy")) {
				return name.substring(0, name.length() - 6);
			}
		}
		return "";
	}

	/** 0 intact, 1 damaged, 2 lost. */
	private static int state(String component, Look look) {
		int door = DOORS.indexOf(component);
		if (door >= 0) {
			int state = door < 4 ? look.doors() >>> door * 8 & 255 : 0;
			return state >= MISSING_DOOR ? 2 : state >= 2 ? 1 : 0;
		}
		int panel = PANELS.indexOf(component);
		int state = panel < 0 ? 0 : look.panels() >>> panel * 4 & 15;
		return state >= MISSING_PANEL ? 2 : state > 0 ? 1 : 0;
	}

	/** Chosen by the state of the vehicle, without the parts that move by themselves. */
	private boolean shown(int frame, Look look) {
		String name = frames.get(frame).name;
		if (NEVER.matcher(name).matches()) {
			return false;
		}
		if (EXTRA.matcher(name).matches()) {
			return (look.extras() >> name.charAt(5) - '1' & 1) != 0;
		}
		String component = component(frame);
		int state = state(component, look);
		if (state == 2) {
			return false;
		}
		if (DAMAGED.matcher(name).matches()) {
			return state == 1;
		}
		if (state == 1 && name.endsWith("_ok") && dented.contains(component)) {
			return false;
		}
		return !look.gearUp() || !name.startsWith("gear_") && !component.startsWith("wheel_") && !name.equals("wheel_l") && !name.equals("wheel_r");
	}

	public Mesh build(Look look) {
		if (look.part().startsWith(TUNED)) {
			return wheel(look, map.models.get(Integer.parseInt(look.part().substring(TUNED.length()))));
		}
		Mesh mesh = new Mesh();
		mesh.shiny = true;
		List<Rw.Section> geometries = geometries(Rw.find(Mesh.clump(map.file(model.name())), Rw.GEOMETRY_LIST));
		int door = DOORS.indexOf(look.part());
		boolean whole = look.part().equals(Look.WHOLE);
		boolean body = whole || look.part().equals(Look.BODY);
		Set<String> replaced = new HashSet<>();
		for (int part : look.upgrades()) {
			int socket = socket(map.models.get(part).name());
			if (socket >= REPLACING) {
				replaced.add(SOCKETS[socket][1]);
			}
		}
		for (Atomic atomic : atomics) {
			String name = frames.get(atomic.frame).name;
			Rw.Section geometry = geometries.get(atomic.geometry);
			if (!body && door < 0) {
				if (name.equals(look.part()) || belongs(atomic.frame, look.part()) && role(name) == null) {
					add(mesh, geometry, relative(atomic.frame, index(look.part())), look, "");
				}
				continue;
			}
			String component = component(atomic.frame);
			int in = DOORS.indexOf(component);
			if (body ? in >= 0 && (look.apart() >> in & 1) != 0 : in != door) {
				continue;
			}
			boolean spare = name.startsWith("wheel") && WHEEL_DUMMY.matcher(component + "_dummy").matches() && !component.equals(name.replace("_dummy", ""));
			if (spare || atomic.frame == wheelAtomic || !whole && moving(atomic.frame) || role(name) != null && name.startsWith("moving")) {
				continue;
			}
			boolean exchanged = replaced.contains(name) || replaced.contains(component) && name.startsWith(component);
			if (shown(atomic.frame, look) && !exchanged) {
				int before = mesh.parts.size();
				add(mesh, geometry, body ? whole(atomic.frame) : relative(atomic.frame, doorFrames.get(door)), look, "");
				if (in >= 0 && (look.windows() >> in & 1) != 0) {
					mesh.parts.subList(before, mesh.parts.size()).removeIf(part -> part.material().alpha() < 255);
				}
			}
		}
		if (body || door >= 0) {
			for (int part : look.upgrades()) {
				upgrade(mesh, map.models.get(part), look, body ? -1 : door);
			}
		}
		if (whole && wheelAtomic >= 0) {
			for (Atomic atomic : atomics) {
				if (atomic.frame == wheelAtomic) {
					for (Piece piece : pieces) {
						if (piece.name.equals("wheel")) {
							add(mesh, geometries.get(atomic.geometry), piece.frame, look, "");
						}
					}
				}
			}
		}
		mesh.measure();
		return mesh;
	}

	/** Where a part of the vehicle has its origin while it rests. */
	public float[] rest(Look look) {
		int door = DOORS.indexOf(look.part());
		if (look.part().equals(Look.WHOLE) || look.part().equals(Look.BODY) || look.part().startsWith(TUNED)) {
			return new float[3];
		}
		float[] frame = whole(door >= 0 ? doorFrames.get(door) : index(look.part()));
		return new float[] {frame[9], frame[10], frame[11]};
	}

	/** Mesh of a wheel from the tuning shop, a metre across. */
	private Mesh wheel(Look look, GtaMap.Model part) {
		Mesh mesh = new Mesh();
		mesh.shiny = true;
		List<Rw.Section> clump = Mesh.clump(map.file(part.name()));
		add(mesh, geometries(Rw.find(clump, Rw.GEOMETRY_LIST)).getFirst(), null, look, part.txd() + "/");
		mesh.measure();
		return mesh;
	}

	private void upgrade(Mesh mesh, GtaMap.Model part, Look look, int door) {
		int socket = socket(part.name());
		if (socket < 0 || wheel(part.name()) || SOCKETS[socket][1].isEmpty()) {
			return;
		}
		int frame = index(SOCKETS[socket][1]);
		if (frame < 0) {
			frame = index(SOCKETS[socket][1] + "_ok");
		}
		ByteBuffer data = map.file(part.name());
		if (frame < 0 || data == null) {
			return;
		}
		String component = component(frame);
		int in = DOORS.indexOf(component);
		boolean here = door < 0 ? in < 0 || (look.apart() >> in & 1) == 0 : in == door;
		int state = state(component, look);
		if (!here || state == 2) {
			return;
		}
		List<Rw.Section> clump = Mesh.clump(data);
		List<Rw.Section> geometries = geometries(Rw.find(clump, Rw.GEOMETRY_LIST));
		List<String> names = Mesh.names(Rw.find(clump, Rw.FRAME_LIST).children());
		Rw.Section chosen = geometries.getFirst();
		for (Rw.Section section : clump) {
			if (section.kind() == Rw.ATOMIC) {
				ByteBuffer head = section.children().getFirst().data();
				if (DAMAGED.matcher(names.get(head.getInt(0))).matches() == (state == 1)) {
					chosen = geometries.get(head.getInt(4));
				}
			}
		}
		add(mesh, chosen, door < 0 ? whole(frame) : relative(frame, doorFrames.get(door)), look, part.txd() + "/");
	}

	/** Drawn as a piece of its own or together with one. */
	private boolean moving(int frame) {
		for (int at = frame; at >= 0; at = frames.get(at).parent) {
			if (role(frames.get(at).name) != null) {
				return true;
			}
		}
		return false;
	}

	private boolean belongs(int frame, String name) {
		for (int at = frame; at >= 0; at = frames.get(at).parent) {
			if (frames.get(at).name.equals(name)) {
				return true;
			}
		}
		return false;
	}

	/** Matrix of a frame inside another one above it. */
	private float[] relative(int frame, int root) {
		float[] result = null;
		for (int at = frame; at != root && at >= 0; at = frames.get(at).parent) {
			result = result == null ? frames.get(at).local : Mesh.multiply(result, frames.get(at).local);
		}
		return result;
	}

	private void add(Mesh mesh, Rw.Section geometry, float[] matrix, Look look, String txd) {
		int first = mesh.parts.size();
		mesh.append(geometry, matrix);
		for (int i = first; i < mesh.parts.size(); i++) {
			Mesh.Part part = mesh.parts.get(i);
			mesh.parts.set(i, new Mesh.Part(part.slot(), material(part.material(), look, txd), part.first(), part.count()));
		}
	}

	/** Colours of the models are marks: four for the paint and four for the lamps. */
	private Mesh.Material material(Mesh.Material m, Look look, String txd) {
		String texture = m.texture();
		if (texture != null) {
			String painted = model.name() + look.paintjob();
			if (look.paintjob() > 0 && texture.startsWith("remap") && map.paintjob(painted) != null) {
				texture = painted + "/" + map.paintjob(painted);
			} else if (texture.equals("carplate")) {
				texture = Plate.PREFIX + look.plate();
			} else if (texture.equals("carpback")) {
				texture = "plateback1";
			} else {
				texture = txd + texture;
			}
		}
		int mark = m.red() << 16 | m.green() << 8 | m.blue();
		int lamp = switch (mark) {
			case 0xFFAF00 -> 0;
			case 0x00FFC8 -> 1;
			case 0xFF3C00 -> 2;
			case 0xB9FF00 -> 3;
			default -> -1;
		};
		int rgb = switch (mark) {
			case 0x3CFF00 -> garage.colour(look.primary());
			case 0xFF00AF -> garage.colour(look.secondary());
			case 0x00FFFF -> garage.colour(look.tertiary());
			case 0xFF00FF -> garage.colour(look.quaternary());
			default -> lamp >= 0 ? 0xFFFFFF : mark;
		};
		if (lamp >= 0) {
			boolean broken = (look.lights() >> lamp * 2 & 3) != 0;
			rgb = broken ? 0x505050 : rgb;
			if (!broken && (look.lit() >> lamp & 1) != 0 && texture != null && texture.endsWith("vehiclelights128")) {
				texture = "vehiclelightson128";
			}
		}
		if (look.wrecked()) {
			rgb = rgb >> 2 & 0x3F3F3F;
		}
		return new Mesh.Material(texture, rgb >> 16, rgb >> 8 & 255, rgb & 255, m.alpha());
	}
}
