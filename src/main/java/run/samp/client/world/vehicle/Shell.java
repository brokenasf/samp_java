package run.samp.client.world.vehicle;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

import org.joml.Matrix4f;
import org.jspecify.annotations.Nullable;

import run.samp.client.world.SampObject;
import run.samp.gta.map.GtaMap;
import run.samp.gta.map.Transform;
import run.samp.gta.vehicle.Look;
import run.samp.gta.vehicle.VehicleModel.Piece;
import run.samp.gta.vehicle.VehicleModel.Role;
import run.samp.gta.vehicle.VehicleModel;

/** How one vehicle looks: paint, tuning, damage, lamps, doors, and where its moving parts are. */
public final class Shell {
	private static final float PIECE_DISTANCE = 120;
	private static final float DOOR_ANGLE = 1.15f;
	private static final float LID_ANGLE = 0.95f;
	private static final float DOOR_STEP = 0.16f;
	private static final int BLINK = 6;
	/** Angles of the arm of a tow truck from its place in the model, and the way it goes in a tick. */
	private static final float ARM_UP = 0.41f;
	private static final float ARM_DOWN = 0.82f;
	private static final float ARM_STEP = 0.02f;
	private static final int ALL_LAMPS = 15;
	/** Rotors above this share of their speed are drawn as a blurred disc. */
	private static final float BLURRED = 0.6f;
	private static final float BURST = 0.86f;
	private static final int TYRES = 4;
	private static final int PAINTJOBS = 3;

	private static final class Moving {
		final Piece piece;
		SampObject.@Nullable Custom placement;

		Moving(Piece piece) {
			this.piece = piece;
		}
	}

	private final GtaMap map;
	private final GtaMap.Model model;
	private final VehicleModel type;
	private final int extras;
	private final int[] colours;
	private final List<Moving> moving = new ArrayList<>();
	private final List<Integer> upgrades = new ArrayList<>();
	private final float[] swing = new float[VehicleModel.DOORS.size()];
	private final float[] swingBefore = new float[swing.length];
	private final int[] openFor = new int[swing.length];
	private int opened;
	private int wheel;
	private int paintjob;
	private String plate = "";
	private int ticks;
	private boolean lampsOn;
	private boolean blinking;
	private SampObject.@Nullable Custom body;

	public int panels;
	public int doors;
	public int lights;
	public int tyres;
	public boolean gearUp;
	private float arm = ARM_UP;
	private float armBefore = ARM_UP;
	/** Doors with the glass down, by bits. */
	private int windows;
	public boolean wrecked;

	public Shell(GtaMap map, GtaMap.Model model, int seed) {
		this.map = map;
		this.model = model;
		type = map.vehicle(model);
		extras = type.extras(seed);
		colours = type.colours(seed).clone();
		type.pieces.forEach(piece -> moving.add(new Moving(piece)));
	}

	public void paint(int primary, int secondary) {
		colours[0] = primary & 255;
		colours[1] = secondary & 255;
	}

	/** Numbers of paintjobs start with 0; the one after the last removes the picture. */
	public void paintjob(int number) {
		paintjob = number + 1;
	}

	/** What a tuning shop changes; paintjob is -1 without a picture. */
	public record Outfit(List<Integer> parts, int wheel, int paintjob, int primary, int secondary) {
		public boolean has(int component) {
			return wheel == component || parts.contains(component);
		}
	}

	public Outfit outfit() {
		return new Outfit(List.copyOf(upgrades), wheel, paintjob >= 1 && paintjob <= PAINTJOBS ? paintjob - 1 : -1, colours[0], colours[1]);
	}

	public void wear(Outfit outfit) {
		upgrades.clear();
		upgrades.addAll(outfit.parts);
		wheel = outfit.wheel;
		paintjob = outfit.paintjob + 1;
		paint(outfit.primary, outfit.secondary);
	}

	public void plate(String text) {
		plate = text;
	}

	/** Mounts a part of the tuning shop in place of the one of the same kind, together with its pair. */
	public void add(int component) {
		GtaMap.Model part = map.models.get(component);
		if (part == null || type.kind != VehicleModel.Kind.CAR || VehicleModel.socket(part.name()) < 0) {
			return;
		}
		if (VehicleModel.wheel(part.name())) {
			wheel = component;
			return;
		}
		mount(part);
		String other = type.linked(part.name());
		if (other != null) {
			map.models.values().stream().filter(m -> m.name().equals(other)).findFirst().ifPresent(this::mount);
		}
	}

	private void mount(GtaMap.Model part) {
		int socket = VehicleModel.socket(part.name());
		upgrades.removeIf(old -> VehicleModel.socket(map.models.get(old).name()) == socket);
		upgrades.add(part.id());
	}

	public void remove(int component) {
		GtaMap.Model part = map.models.get(component);
		if (wheel == component) {
			wheel = 0;
		} else if (part != null) {
			String other = type.linked(part.name());
			upgrades.removeIf(old -> old == component || map.models.get(old).name().equals(other));
		}
	}

	/** Doors are numbered as in {@link VehicleModel#DOORS}. */
	public void open(int door, boolean on) {
		opened = on ? opened | 1 << door : opened & ~(1 << door);
	}

	/** Doors this model has that are not shut now, by bits; one with a broken lock counts as shut when it hangs. */
	public int apart() {
		int result = 0;
		for (Moving part : moving) {
			if (part.piece.role() == Role.DOOR) {
				int i = part.piece.index();
				boolean ajar = i < 4 && (doors >>> i * 8 & 1) != 0;
				result |= (opened >> i & 1) != 0 || openFor[i] > 0 || swing[i] > (ajar ? 0.36f : 0) ? 1 << i : 0;
			}
		}
		return result;
	}

	public void window(int door, boolean down) {
		windows = down ? windows | 1 << door : windows & ~(1 << door);
	}

	/** Moves the arm of a tow truck: 1 lifts it, -1 lets it down. */
	public void lift(int direction) {
		arm = Math.clamp(arm - direction * ARM_STEP, ARM_UP, ARM_DOWN);
	}

	/** How far the arm is down, from 0 to 1. */
	public float lowered() {
		return (arm - ARM_UP) / (ARM_DOWN - ARM_UP);
	}

	/** Where the hook of the arm is, from the model's places of the arm and of the hook. */
	public float[] hook(float[] joint, float[] end) {
		float sin = (float) Math.sin(arm);
		float cos = (float) Math.cos(arm);
		float y = end[1] - joint[1];
		float z = end[2] - joint[2];
		return new float[] {end[0], joint[1] + y * cos - z * sin, joint[2] + y * sin + z * cos};
	}

	/** Opens a door for somebody who gets in or out. */
	public void openFor(int door, int time) {
		openFor[door] = time;
	}

	public void lamps(boolean on, boolean blink) {
		lampsOn = on;
		blinking = blink;
	}

	public void tick() {
		ticks++;
		armBefore = arm;
		for (int i = 0; i < swing.length; i++) {
			swingBefore[i] = swing[i];
			boolean ajar = i < 4 && (doors >>> i * 8 & 1) != 0;
			float wanted = (opened >> i & 1) != 0 || openFor[i] > 0 ? 1 : ajar ? 0.35f : 0;
			openFor[i] = Math.max(0, openFor[i] - 1);
			swing[i] += Math.clamp(wanted - swing[i], -DOOR_STEP, DOOR_STEP);
		}
	}

	private Look look() {
		int apart = 0;
		for (int i = 0; i < swing.length; i++) {
			apart |= swing[i] != 0 || swingBefore[i] != 0 ? 1 << i : 0;
		}
		int lit = blinking ? ticks / BLINK % 2 == 0 ? 0b1001 : 0b0110 : lampsOn ? ALL_LAMPS : 0;
		return new Look(Look.BODY, colours[0], colours[1], colours[2], colours[3], paintjob, extras, panels, doors, lights, lit, apart, gearUp, wrecked,
				List.copyOf(upgrades), plate, windows);
	}

	/** The old mesh stays on the screen until the new one has been built. */
	private SampObject.Custom restyle(SampObject.@Nullable Custom old, Look look, float distance) {
		if (old != null && old.model.look().equals(look)) {
			return old;
		}
		SampObject.Custom result = new SampObject.Custom(model.with(look), distance);
		if (old != null) {
			result.stale = old.stale != null ? old.stale : old.model;
		}
		return result;
	}

	/** Adds the vehicle to the frame. pose is its place in the game world. */
	public void collect(Collection<SampObject.Custom> visible, Matrix4f pose, Motion motion, float partial) {
		Look look = look();
		body = restyle(body, look, model.distance());
		put(body.transform, pose);
		visible.add(body);
		for (Moving part : moving) {
			Piece piece = part.piece;
			boolean tuned = wheel != 0 && piece.name().equals("wheel");
			if (hidden(piece, motion, look)) {
				continue;
			}
			part.placement = restyle(part.placement, look.of(tuned ? VehicleModel.TUNED + wheel : piece.name()), PIECE_DISTANCE);
			Matrix4f at = new Matrix4f(pose);
			float[] pivot = piece.pivot();
			if (piece.steers()) {
				at.translate(pivot[9], pivot[10], pivot[11]).rotateZ(motion.steer(partial)).translate(-pivot[9], -pivot[10], -pivot[11]);
			}
			at.mul(matrix(piece.frame()));
			switch (piece.role()) {
				case WHEEL -> {
					boolean left = piece.frame()[0] < 0;
					at.rotateX((left ? 1 : -1) * motion.rolled(partial) / Math.max(0.1f, piece.radius()));
					float size = tuned ? piece.steers() ? type.frontWheel : type.rearWheel : 1;
					at.scale((tyres >> piece.index() % TYRES & 1) != 0 ? size * BURST : size);
				}
				case ROTOR -> at.rotateZ(motion.spin(partial));
				case TAIL_ROTOR -> at.rotateX(motion.spin(partial) * 2);
				case PROPELLER -> at.rotateY(motion.spin(partial));
				case ARM -> at.rotateX(armBefore + (arm - armBefore) * partial);
				case DOOR -> swing(at, piece.index(), swingBefore[piece.index()] + (swing[piece.index()] - swingBefore[piece.index()]) * partial);
				default -> {
				}
			}
			put(part.placement.transform, at);
			visible.add(part.placement);
		}
	}

	private boolean hidden(Piece piece, Motion motion, Look look) {
		return switch (piece.role()) {
			case DOOR -> (look.apart() >> piece.index() & 1) == 0;
			case WHEEL -> gearUp;
			case ROTOR, TAIL_ROTOR, PROPELLER -> piece.fast() != motion.power() > BLURRED;
			default -> false;
		};
	}

	private static void swing(Matrix4f at, int door, float share) {
		String name = VehicleModel.DOORS.get(door);
		switch (name) {
			case "bonnet" -> at.rotateX(LID_ANGLE * share);
			case "boot" -> at.rotateX(-LID_ANGLE * share);
			default -> at.rotateZ((name.startsWith("door_l") ? -DOOR_ANGLE : DOOR_ANGLE) * share);
		}
	}

	private static Matrix4f matrix(float[] m) {
		return new Matrix4f(m[0], m[1], m[2], 0, m[3], m[4], m[5], 0, m[6], m[7], m[8], 0, m[9], m[10], m[11], 1);
	}

	/** Writes a pose in the form of the renderer. */
	public static void put(Transform out, Matrix4f m) {
		out.m[0] = m.m00();
		out.m[1] = m.m01();
		out.m[2] = m.m02();
		out.m[3] = m.m10();
		out.m[4] = m.m11();
		out.m[5] = m.m12();
		out.m[6] = m.m20();
		out.m[7] = m.m21();
		out.m[8] = m.m22();
		out.position(m.m30(), m.m31(), m.m32());
	}
}
