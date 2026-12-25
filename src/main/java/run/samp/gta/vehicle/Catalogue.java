package run.samp.gta.vehicle;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import run.samp.gta.map.GtaMap;

/** What the tuning shops sell: data/shopping.dat, data/carmods.dat and the tuning fields of the vehicles. */
public final class Catalogue {
	/** Bits of the second flag word in handling.cfg. */
	private static final int LOW_RIDER = 0x2000000;
	private static final int STREET_RACER = 0x4000000;
	/** Every vehicle with a line in carmods.dat takes these as well, 0x5B67A5. */
	private static final List<String> COMMON = List.of("hydralics", "stereo");
	/** How many colours of the palette the shop goes through and how many it shows, 0x5820E0. */
	private static final int PALETTE = 128;
	private static final int SHOWN = 64;
	private static final int ALIKE = 15;

	/** A part on the shelf. */
	public record Part(int id, String name, int price) {
	}

	private final GtaMap map;
	private final Map<String, Integer> prices = new HashMap<>();
	private final Map<Integer, List<String>> shelves = new HashMap<>();
	private final Map<String, Set<String>> fitting = new HashMap<>();
	private final Map<Integer, Set<String>> wheels = new HashMap<>();
	private final Map<String, Integer> wheelClasses = new HashMap<>();
	private final Map<String, Integer> shops = new HashMap<>();
	private final Map<String, Integer> ids = new HashMap<>();

	public Catalogue(GtaMap map) throws IOException {
		this.map = map;
		map.models.values().stream().filter(model -> !model.vehicle()).forEach(model -> ids.putIfAbsent(model.name(), model.id()));
		String section = "";
		for (String line : GtaMap.lines(map.root.resolve("data/shopping.dat"))) {
			String[] f = line.split("\\s+");
			if (f[0].equals("section")) {
				section = f[1];
			} else if (section.equals("carmods") && f.length == 7) {
				prices.put(f[0], Integer.parseInt(f[6]));
			} else if (section.matches("carmod\\d") && f[0].equals("item")) {
				shelves.computeIfAbsent(section.charAt(6) - '0', key -> new ArrayList<>()).add(f[1]);
			}
		}
		section = "";
		for (String line : GtaMap.lines(map.root.resolve("data/carmods.dat"))) {
			String[] f = line.split("[\\s,]+");
			if (f.length == 1) {
				section = f[0];
			} else if (section.equals("mods")) {
				Set<String> parts = fitting.computeIfAbsent(f[0], key -> new HashSet<>(COMMON));
				parts.addAll(List.of(f).subList(1, f.length));
			} else if (section.equals("wheel")) {
				wheels.put(Integer.parseInt(f[0]), Set.of(f));
			}
		}
		Map<String, Integer> classes = new HashMap<>();
		for (String line : GtaMap.lines(map.root.resolve("data/handling.cfg"))) {
			String[] f = line.split("\\s+");
			if (f.length == 36 && Character.isLetterOrDigit(line.charAt(0))) {
				int flags = Integer.parseUnsignedInt(f[32], 16);
				classes.put(f[0], (flags & STREET_RACER) != 0 ? 3 : (flags & LOW_RIDER) != 0 ? 2 : 1);
			}
		}
		section = "";
		for (String line : GtaMap.lines(map.root.resolve("data/vehicles.ide"))) {
			String[] f = line.split("[\\s,]+");
			if (f.length == 1) {
				section = f[0];
			} else if (section.equals("cars")) {
				shops.put(f[1], classes.getOrDefault(f[4], 1));
				if (f.length > 14) {
					wheelClasses.put(f[1], Integer.parseInt(f[14]));
				}
			}
		}
	}

	/** The shop that takes the vehicle: 1 TransFender, 2 Loco Low Co., 3 Wheel Arch Angels; 0 when nothing fits it. */
	public int shop(GtaMap.Model vehicle) {
		return fitting.containsKey(vehicle.name()) ? kind(vehicle) : 0;
	}

	/** The shop whose door opens for the vehicle, even when it sells nothing for it, 0x1565260. */
	public int kind(GtaMap.Model vehicle) {
		return shops.getOrDefault(vehicle.name(), 1);
	}

	/** What a shop has for the vehicle, in the order of its shelf. */
	public List<Part> parts(GtaMap.Model vehicle, int shop) {
		Set<String> own = fitting.getOrDefault(vehicle.name(), Set.of());
		Set<String> round = wheels.getOrDefault(wheelClasses.getOrDefault(vehicle.name(), -1), Set.of());
		List<Part> result = new ArrayList<>();
		for (String name : shelves.getOrDefault(shop, List.of())) {
			Integer id = ids.get(name);
			if (id != null && prices.containsKey(name) && (VehicleModel.wheel(name) ? round : own).contains(name)) {
				result.add(new Part(id, name, prices.get(name)));
			}
		}
		return result;
	}

	public int paintjobs(GtaMap.Model vehicle) {
		int count = 0;
		while (count < 3 && map.paintjob(vehicle.name() + (count + 1)) != null) {
			count++;
		}
		return count;
	}

	/** Numbers of the colours in the table of the shop: those of the palette that differ from the ones before. */
	public int[] colours() {
		int[] result = new int[SHOWN];
		int[] seen = new int[SHOWN];
		for (int cell = 0; cell < SHOWN; cell++) {
			int number = 0;
			// The next cell is still black, so nothing close to black is taken after the first.
			while (number < PALETTE - 1 && cell > 0 && alike(map.colour(number), seen, cell + 1)) {
				number++;
			}
			result[cell] = number;
			seen[cell] = map.colour(number);
		}
		return result;
	}

	private static boolean alike(int colour, int[] seen, int count) {
		for (int i = 0; i < Math.min(count, seen.length); i++) {
			if (near(colour >> 16, seen[i] >> 16) && near(colour >> 8, seen[i] >> 8) && near(colour, seen[i])) {
				return true;
			}
		}
		return false;
	}

	private static boolean near(int one, int other) {
		return Math.abs((one & 255) - (other & 255)) < ALIKE;
	}
}
