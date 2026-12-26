package run.samp.client.sound;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;

import org.joml.Vector3f;

import run.samp.client.world.Traffic;
import run.samp.gta.audio.VehicleAudio;
import run.samp.gta.vehicle.Chassis;
import run.samp.gta.vehicle.VehicleModel;

/** What is heard of the vehicles around, with the samples of the installed game; the nearest ones only. */
public final class VehicleSounds {
	private static final double HEARD = 90;
	/** The same for aircraft. */
	private static final double FAR = 250;
	private static final int VEHICLES = 10;
	/** Loudness by the distance divided by the reach of the sound, from the table at 0x8AC270 of gta_sa.exe. */
	private static final float[] DISTANCE = {0, 0, 4.9f, 0, 6.4f, -5.2f, 8.4f, -10.81f, 10.9f, -16.48f, 14, -22.2f, 17.8f, -27.95f, 22.6f, -33.9f,
			28.5f, -39.91f, 35.7f, -45.97f, 44.8f, -52.29f, 55.7f, -58.55f, 68.9f, -64.86f, 85.3f, -71.39f, 105, -77.92f, 128, -84.29f};
	/** What is behind the camera is quieter by so much, 0x4D7F60. */
	private static final float BEHIND = -6;
	private static final double ASIDE = 0.707;
	private static final double SOUND = 340;
	private static final double FASTEST = 35;

	private final Traffic traffic;
	private final Map<Integer, VehicleAudio> table;
	/** Gearboxes by the model, for the speeds in them. */
	private final Map<Integer, Chassis> boxes = new HashMap<>();
	private record Heard(Parts engine, Signals signals, boolean around) {
		void end() {
			engine.end();
			signals.end();
		}
	}

	private final Map<Traffic.Vehicle, Heard> heard = new HashMap<>();
	private final Map<Traffic.Vehicle, Double> distances = new HashMap<>();
	/** Vehicles seen in the last tick, and those of them whose engine was on: only a change is a start. */
	private Set<Traffic.Vehicle> known = new HashSet<>();
	private Set<Traffic.Vehicle> running = new HashSet<>();

	public VehicleSounds(Path root, Traffic traffic) throws IOException {
		Samples.open(root);
		this.traffic = traffic;
		table = VehicleAudio.read();
		Samples.get(Motor.START_BANK, Motor.START);
	}

	public void tick() {
		Minecraft client = Minecraft.getInstance();
		Vec3 ear = client.gameRenderer.mainCamera().position();
		Vec3 look = new Vec3(client.gameRenderer.mainCamera().forwardVector());
		Set<Traffic.Vehicle> on = new HashSet<>();
		Set<Traffic.Vehicle> all = new HashSet<>(traffic.all());
		List<Traffic.Vehicle> near = new ArrayList<>();
		for (Traffic.Vehicle vehicle : all) {
			if (traffic.sounds(vehicle)) {
				on.add(vehicle);
			}
			if (table.containsKey(vehicle.model.id()) && traffic.here(vehicle) && vehicle.centre(1).distanceTo(ear) < reach(vehicle)
					&& (on.contains(vehicle) || vehicle.siren() || traffic.honks(vehicle))) {
				near.add(vehicle);
			}
		}
		near.sort(Comparator.comparingDouble(vehicle -> vehicle == traffic.ridden() ? -1 : vehicle.centre(1).distanceToSqr(ear)));
		Set<Traffic.Vehicle> chosen = new HashSet<>(near.subList(0, Math.min(VEHICLES, near.size())));
		heard.entrySet().removeIf(entry -> {
			boolean gone = !chosen.contains(entry.getKey()) || entry.getValue().around != around(client, entry.getKey());
			if (gone) {
				entry.getValue().end();
			}
			return gone;
		});
		distances.keySet().retainAll(chosen);
		for (Traffic.Vehicle vehicle : chosen) {
			VehicleAudio audio = table.get(vehicle.model.id());
			Heard one = heard.computeIfAbsent(vehicle, key -> new Heard(engine(key, audio), new Signals(audio), around(client, key)));
			Parts.Place place = one.around ? new Parts.Place(ear, 0, 0, 1, true) : place(vehicle, ear, look);
			one.engine.place(place);
			one.signals.place(place);
			if (on.contains(vehicle)) {
				run(vehicle, one.engine, one.around ? 0 : ahead(vehicle, ear));
			} else {
				one.engine.end();
			}
			one.signals.tick(vehicle, traffic.honks(vehicle));
		}
		known = all;
		running = on;
	}

	private Parts engine(Traffic.Vehicle vehicle, VehicleAudio audio) {
		return box(vehicle) != null ? new Motor(audio) : new Craft(audio);
	}

	private static double reach(Traffic.Vehicle vehicle) {
		return vehicle.type.kind == VehicleModel.Kind.HELI || vehicle.type.kind == VehicleModel.Kind.PLANE ? FAR : HEARD;
	}

	/** 1 when the vehicle shows its back to the listener, -1 when its nose. */
	private static double ahead(Traffic.Vehicle vehicle, Vec3 ear) {
		Vector3f nose = vehicle.motion().turn.transform(new Vector3f(0, 1, 0));
		return vehicle.centre(1).subtract(ear).normalize().dot(new Vec3(nose.x, nose.z, -nose.y));
	}

	private void run(Traffic.Vehicle vehicle, Parts engine, double ahead) {
		boolean driving = vehicle == traffic.ridden() && traffic.seat() == 0;
		if (engine instanceof Craft craft) {
			craft.tick(vehicle, traffic.gas(vehicle), gearbox(vehicle), ahead);
		} else if (engine instanceof Motor motor) {
			if (known.contains(vehicle) && !running.contains(vehicle)) {
				motor.starter();
			}
			Chassis own = driving ? vehicle.motion().chassis() : null;
			if (own != null) {
				motor.own(vehicle, own, traffic.controls());
			} else {
				motor.simple(vehicle, box(vehicle));
			}
		}
	}

	private Parts.Place place(Traffic.Vehicle vehicle, Vec3 ear, Vec3 look) {
		Vec3 at = vehicle.centre(1);
		Vec3 way = at.subtract(ear);
		double distance = way.length();
		double front = distance < 0.01 ? 1 : way.scale(1 / distance).dot(look);
		double turned = Math.clamp((ASIDE - front) / (2 * ASIDE), 0, 1) * BEHIND;
		Double before = distances.put(vehicle, distance);
		double leaves = before == null ? 0 : (distance - before) * 20;
		double doppler = Math.abs(leaves) >= SOUND ? 1 : SOUND / (SOUND + Math.clamp(leaves, -FASTEST, FASTEST));
		return new Parts.Place(at, distance, (float) turned, (float) doppler, false);
	}

	static float attenuation(double distance) {
		for (int i = 2; i < DISTANCE.length; i += 2) {
			if (distance <= DISTANCE[i]) {
				return (float) (DISTANCE[i - 1] + (DISTANCE[i + 1] - DISTANCE[i - 1]) * (distance - DISTANCE[i - 2]) / (DISTANCE[i] - DISTANCE[i - 2]));
			}
		}
		return -100;
	}

	/** In the eyes of the one who sits in it the vehicle has no side. */
	private boolean around(Minecraft client, Traffic.Vehicle vehicle) {
		return vehicle == traffic.ridden() && client.options.getCameraType().isFirstPerson();
	}

	/** Null for what has no engine of this kind. */
	private Chassis box(Traffic.Vehicle vehicle) {
		VehicleAudio audio = table.get(vehicle.model.id());
		if (audio == null || audio.kind() != VehicleAudio.CAR && audio.kind() != VehicleAudio.MOTORBIKE || audio.idling() < 0) {
			return null;
		}
		return gearbox(vehicle);
	}

	private Chassis gearbox(Traffic.Vehicle vehicle) {
		return boxes.computeIfAbsent(vehicle.model.id(), id -> vehicle.type.chassis());
	}

	/** Test hook: what sounds of a vehicle now, as bank/sample with its speed. */
	Map<String, Float> heard(int id) {
		Map<String, Float> result = new HashMap<>();
		heard.forEach((vehicle, one) -> {
			if (vehicle.id == id) {
				result.putAll(one.engine.heard());
				result.putAll(one.signals.heard());
			}
		});
		return result;
	}

	/** Everything goes silent when the server is left. */
	public void clear() {
		heard.values().forEach(Heard::end);
		heard.clear();
		distances.clear();
		known = new HashSet<>();
		running = new HashSet<>();
	}
}
