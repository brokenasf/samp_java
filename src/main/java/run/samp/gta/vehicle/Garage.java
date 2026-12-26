package run.samp.gta.vehicle;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import run.samp.gta.map.GtaMap;

/** What the data files of the game say about vehicles: kinds, colours, handling, tuning. */
public final class Garage {
	private static final int NO_RULE = 0xF;
	private static final int LOW = 4;
	private static final int SITS_IN_BOAT = 0x400;

	/** Line of vehicles.ide. rules choose the optional parts. */
	record Type(VehicleModel.Kind kind, String handling, String clips, int rules, float frontWheel, float rearWheel) {
	}

	private final Map<Integer, Type> types = new HashMap<>();
	private final Map<String, Handling> handlings = new HashMap<>();
	/** Model flags of handling.cfg. One line has a digit too many; the lower 32 bits count. */
	private final Map<String, Integer> shapes = new HashMap<>();
	private final Map<String, Handling.Bike> bikes = new HashMap<>();
	private final Map<String, Handling.Boat> boats = new HashMap<>();
	private final Map<String, Handling.Flight> flights = new HashMap<>();
	private final Map<String, List<int[]>> colours = new HashMap<>();
	private final Map<String, String> links = new HashMap<>();
	private final int[] palette;
	/** Friction group of every surface: its place in the list below. */
	private final int[] ground;
	/** Change of the grip of every surface in the rain. */
	private final float[] wet;
	private static final List<String> GROUPS = List.of("rubber", "hard", "road", "loose", "sand", "wet");

	public Garage(Path root) throws IOException {
		palette = palette();
		ground = GtaMap.lines(root.resolve("data/surfinfo.dat")).stream()
				.mapToInt(line -> Math.max(0, GROUPS.indexOf(line.split("\\s+")[1]))).toArray();
		List<String> surfaces = GtaMap.lines(root.resolve("data/surfinfo.dat"));
		wet = new float[surfaces.size()];
		for (int i = 0; i < wet.length; i++) {
			wet[i] = Float.parseFloat(surfaces.get(i).split("\\s+")[3]);
		}
		String section = "";
		for (String line : GtaMap.lines(root.resolve("data/carcols.dat"))) {
			String[] f = line.split("[\\s,.]+");
			if (f.length == 1) {
				section = f[0];
			} else if (section.equals("car") || section.equals("car4")) {
				int size = section.equals("car") ? 2 : 4;
				List<int[]> sets = colours.computeIfAbsent(f[0], key -> new ArrayList<>());
				for (int i = 1; i + size <= f.length; i += size) {
					int[] set = new int[4];
					for (int c = 0; c < size; c++) {
						set[c] = Integer.parseInt(f[i + c]);
					}
					sets.add(set);
				}
			}
		}
		for (String line : GtaMap.lines(root.resolve("data/handling.cfg"))) {
			String[] f = line.split("\\s+");
			if (f.length == 36 && Character.isLetterOrDigit(line.charAt(0))) {
				handlings.put(f[0], Handling.parse(f));
				shapes.put(f[0], (int) Long.parseLong(f[31], 16));
			} else if (f[0].equals("!")) {
				bikes.put(f[1], Handling.Bike.parse(f));
			} else if (f[0].equals("%")) {
				boats.put(f[1], Handling.Boat.parse(f));
			} else if (f[0].equals("$")) {
				flights.put(f[1], Handling.Flight.parse(f));
			}
		}
		for (String line : GtaMap.lines(root.resolve("data/carmods.dat"))) {
			String[] f = line.split("[\\s,]+");
			if (f.length == 1) {
				section = f[0];
			} else if (section.equals("link")) {
				links.put(f[0], f[1]);
				links.put(f[1], f[0]);
			}
		}
	}

	/** SA-MP replaces the colour table of the game with one of 256 entries. */
	private static int[] palette() throws IOException {
		try (InputStream in = Garage.class.getResourceAsStream("/samp/vehicle_colours.txt")) {
			return new String(in.readAllBytes(), StandardCharsets.US_ASCII).lines().mapToInt(line -> Integer.parseInt(line, 16)).toArray();
		} catch (NullPointerException missing) {
			throw new UncheckedIOException(new IOException("vehicle_colours.txt is missing"));
		}
	}

	/** Fields of a line in the "cars" section; boats and planes have no wheels there. */
	public void define(int id, String[] f) {
		VehicleModel.Kind kind = switch (f[3]) {
			case "bike" -> VehicleModel.Kind.BIKE;
			case "bmx" -> VehicleModel.Kind.BICYCLE;
			case "boat" -> VehicleModel.Kind.BOAT;
			case "heli" -> VehicleModel.Kind.HELI;
			case "plane" -> VehicleModel.Kind.PLANE;
			case "train" -> VehicleModel.Kind.TRAIN;
			case "trailer" -> VehicleModel.Kind.TRAILER;
			default -> VehicleModel.Kind.CAR;
		};
		boolean wheels = f.length > 13;
		types.put(id, new Type(kind, f[4], f.length > 6 ? f[6] : "null", f.length > 10 ? Integer.parseUnsignedInt(f[10], 16) : 0,
				wheels ? Float.parseFloat(f[12]) : 1, wheels ? Float.parseFloat(f[13]) : 1));
	}

	Type type(int id) {
		return types.get(id);
	}

	Handling handling(Type type) {
		return handlings.getOrDefault(type.handling, Handling.DEFAULT);
	}

	Seating seating(Type type) {
		int shape = shapes.getOrDefault(type.handling, 0);
		boolean boat = type.kind == VehicleModel.Kind.BOAT;
		return new Seating(type.clips, (shape & LOW) != 0, boat, boat && (shape & SITS_IN_BOAT) == 0);
	}

	Handling.Bike bike(Type type) {
		return bikes.get(type.handling);
	}

	Handling.Boat boat(Type type) {
		return boats.get(type.handling);
	}

	/** Null for an aircraft without a line of its own. */
	Handling.Flight flight(Type type) {
		return flights.get(type.handling);
	}

	/** The line by which the Hydra hovers. */
	Handling.Flight hover() {
		return flights.get("seaplane");
	}

	/** An empty place that knows the surfaces of the game. */
	public Around around() {
		return new Around(ground, wet);
	}

	public int colour(int index) {
		return palette[index & 255];
	}

	/** Colours the game itself could give to this vehicle. */
	int[] colours(String model, int seed) {
		List<int[]> sets = colours.get(model);
		return sets == null || sets.isEmpty() ? new int[4] : sets.get(new Random(seed).nextInt(sets.size()));
	}

	/** The part for the other side that is mounted together with this one, or null. */
	String linked(String part) {
		return links.get(part);
	}

	/** Optional parts as bits: up to two, by the rules of the model or by chance. */
	int extras(Type type, Collection<Integer> present, int seed) {
		if (present.isEmpty()) {
			return 0;
		}
		Random random = new Random(seed * 31L + 7);
		List<Integer> free = new ArrayList<>(present);
		int first = type.rules & 0xFFFF;
		int second = type.rules >>> 16;
		int result = 0;
		for (int rule : new int[] {first, second}) {
			int chosen = -1;
			if (rule >>> 12 != 0) {
				chosen = choose(rule, present, random);
			} else if (rule == first && random.nextInt(3) < 2) {
				Map<Integer, Boolean> ruled = new LinkedHashMap<>();
				for (int shift = 0; shift < 12 && second != 0; shift += 4) {
					ruled.put(second >> shift & 15, true);
				}
				free.removeAll(ruled.keySet());
				chosen = free.isEmpty() ? -1 : free.get(random.nextInt(free.size()));
			}
			if (present.contains(chosen)) {
				result |= 1 << chosen;
			}
		}
		return result;
	}

	/** Kinds of rules: 1 and 2 always take one of the listed parts, 3 may take none, 4 takes any. */
	private static int choose(int rule, Collection<Integer> present, Random random) {
		List<Integer> listed = new ArrayList<>();
		for (int shift = 0; shift < 12; shift += 4) {
			if ((rule >> shift & 15) != NO_RULE) {
				listed.add(rule >> shift & 15);
			}
		}
		if (rule >>> 12 == 4) {
			listed = new ArrayList<>(present);
		}
		int pick = rule >>> 12 == 3 ? random.nextInt(listed.size() + 1) - 1 : listed.isEmpty() ? -1 : random.nextInt(listed.size());
		return pick < 0 ? -1 : listed.get(pick);
	}
}
