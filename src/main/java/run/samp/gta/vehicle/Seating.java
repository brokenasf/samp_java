package run.samp.gta.vehicle;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.jspecify.annotations.Nullable;

import run.samp.gta.anim.Animation;
import run.samp.gta.anim.Animations;

/**
 * Clips with which people get into a vehicle, sit there and get out. The groups are those of vehicles.ide and gta_sa.exe (0x8AA5A8).
 * In all of them the ped looks where the vehicle looks, and the clip itself carries it from the ground to the seat.
 */
public record Seating(String group, boolean low, boolean boat, boolean standing) {
	/** open is null when there is no door; in ends on the seat, out begins there. */
	public record Way(@Nullable Animation open, Animation in, Animation out) {
	}

	/** Groups of two wheels and the beginnings of their clip names. */
	private static final Map<String, String> SADDLES = Map.of("bikes", "bikes_", "bikev", "bikev_", "bikeh", "bikeh_", "biked", "biked_",
			"wayfarer", "wf_", "bmx", "bmx_", "mtb", "mtb_", "choppa", "choppa_", "quad", "quad_");
	private static final Set<String> PEDALS = Set.of("bmx", "mtb", "choppa");
	private static final Set<String> HIGH_WHEEL = Set.of("truck", "dozer", "bus", "coach");

	public boolean saddle() {
		return SADDLES.containsKey(group);
	}

	/** Way through the door on one side; rear seats of vans have their own doors. */
	public Way way(Animations animations, boolean left, boolean rear) {
		String side = left ? "lhs" : "rhs";
		String car = low ? "l_" : "_";
		Way usual = new Way(animations.find("ped", "car_open_" + side), animations.find("ped", "car_getin" + car + side),
				animations.find("ped", "car_getout" + car + side));
		Way own = switch (group) {
			case "bikes", "bikev", "bikeh", "biked", "wayfarer", "bmx", "mtb", "choppa" -> {
				String name = SADDLES.get(group);
				yield new Way(null, towards(animations, name + "jumponl", name + "jumponr", left), animations.find(group, name + "getoff" + side));
			}
			case "quad" -> new Way(null, animations.find(group, "quad_geton_" + side), animations.find(group, "quad_getoff_" + side));
			case "truck" -> way(animations, "truck_open_" + side, "truck_getin_" + side, "truck_getout_" + side);
			case "van" -> rear ? way(animations, "van_open_back_" + side, "van_getin_back_" + side, "van_getout_back_" + side) : usual;
			case "bus" -> way(animations, left ? "bus_open" : "bus_open_rhs", "bus_getin_" + side, "bus_getout_" + side);
			case "coach" -> way(animations, left ? "coach_opnl" : "coach_opnr", left ? "coach_inl" : "coach_inr", left ? "coach_outl" : "coach_outr");
			case "dozer" -> way(animations, null, "dozer_getin_" + side, "dozer_getout_" + side);
			case "kart" -> way(animations, null, "kart_getin_" + side, "kart_getout_" + side);
			case "bf_injection" -> way(animations, null, "bf_getin_" + side, "bf_getout_" + side);
			case "vortex" -> way(animations, null, "car_jumpin_" + side, "vortex_getout_" + side);
			case "tank" -> left ? way(animations, "tank_open_lhs", "tank_getin_lhs", "tank_getout_lhs") : usual;
			case "rustler" -> left ? way(animations, "plane_open", "plane_getin", "plane_getout") : usual;
			default -> boat ? new Way(null, usual.in, usual.out) : usual;
		};
		return own.in == null || own.out == null ? usual : own;
	}

	private Way way(Animations animations, @Nullable String open, String in, String out) {
		return new Way(open == null ? null : animations.find(group, open), animations.find(group, in), animations.find(group, out));
	}

	/** The files do not agree which side the last letter of these names means, so the way of the body decides. */
	private Animation towards(Animations animations, String one, String other, boolean right) {
		Animation first = animations.find(group, one);
		return first != null && first.root(first.duration)[0] > 0 == right ? first : animations.find(group, other);
	}

	/** The still pose, the one with the wheel turned to the left and the one with it to the right; the last two may be null. */
	public List<@Nullable Animation> pose(Animations animations, boolean driver, boolean moving) {
		String saddle = SADDLES.get(group);
		if (saddle != null) {
			Animation passenger = driver ? null : animations.find(group, saddle + "passenger");
			if (passenger != null) {
				return Arrays.asList(passenger, null, null);
			}
			String name = moving && PEDALS.contains(group) ? "pedal" : "ride";
			return Arrays.asList(animations.find(group, saddle + name), animations.find(group, saddle + "left"),
					animations.find(group, saddle + "right"));
		}
		if (!driver) {
			return Arrays.asList(animations.find("ped", low ? "car_sitplo" : "car_sitp"), null, null);
		}
		String[] names = standing ? new String[] {"drive_boat", "drive_boat_l", "drive_boat_r"}
				: group.equals("kart") ? new String[] {"kart_drive", "kart_l", "kart_r"}
				: HIGH_WHEEL.contains(group) ? new String[] {"drive_truck", "drive_truck_l", "drive_truck_r"}
				: low ? new String[] {"car_lsit", "drive_lo_l", "drive_lo_r"} : new String[] {"car_sit", "drive_l", "drive_r"};
		return Arrays.asList(animations.find("ped", names[0]), animations.find("ped", names[1]), animations.find("ped", names[2]));
	}
}
