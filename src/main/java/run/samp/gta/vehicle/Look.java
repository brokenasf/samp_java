package run.samp.gta.vehicle;

import java.util.List;

/**
 * Appearance of a vehicle or of one moving part of it. Vehicles that look alike share one mesh.
 * Colours are numbers of the palette. panels, doors and lights are the damage words of the protocol.
 * lit: lamps that shine, by bits; apart: doors drawn separately, by bits; windows: doors with the glass down, by bits; paintjob: 0 for none.
 */
public record Look(String part, int primary, int secondary, int tertiary, int quaternary, int paintjob, int extras, int panels, int doors,
		int lights, int lit, int apart, boolean gearUp, boolean wrecked, List<Integer> upgrades, String plate, int windows) {
	/** Everything with all wheels, in one piece. */
	public static final String WHOLE = "";
	/** Everything that does not move by itself. */
	public static final String BODY = "body";

	public static Look plain(int primary, int secondary) {
		return new Look(WHOLE, primary, secondary, 0, 0, 0, 0, 0, 0, 0, 0, 0, false, false, List.of(), "", 0);
	}

	/** The same vehicle, another part of it. */
	public Look of(String name) {
		boolean door = VehicleModel.DOORS.contains(name);
		return new Look(name, primary, secondary, tertiary, quaternary, paintjob, 0, 0, door ? doors : 0, door ? lights : 0, door ? lit : 0, 0, false,
				wrecked, door ? upgrades : List.of(), door ? plate : "", door ? windows : 0);
	}
}
