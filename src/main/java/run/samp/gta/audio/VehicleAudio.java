package run.samp.gta.audio;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/** A row of samp/vehicle_sounds.txt: which samples a model sounds with. */
public record VehicleAudio(int kind, int pulling, int idling, boolean gearless, int horn, float hornSpeed, int doors, float volume) {
	public static final int CAR = 0;
	public static final int MOTORBIKE = 1;
	public static final int BICYCLE = 2;

	public static Map<Integer, VehicleAudio> read() throws IOException {
		Map<Integer, VehicleAudio> result = new HashMap<>();
		try (InputStream in = VehicleAudio.class.getResourceAsStream("/samp/vehicle_sounds.txt")) {
			for (String line : new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\n")) {
				if (line.isBlank() || line.startsWith("#")) {
					continue;
				}
				String[] w = line.strip().split(" ");
				result.put(Integer.parseInt(w[0]), new VehicleAudio(Integer.parseInt(w[1]), Integer.parseInt(w[2]), Integer.parseInt(w[3]),
						w[4].equals("1"), Integer.parseInt(w[5]), Float.parseFloat(w[6]), Integer.parseInt(w[7]), Float.parseFloat(w[8])));
			}
		}
		return result;
	}
}
