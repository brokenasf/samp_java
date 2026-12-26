package run.samp.client.world;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiPredicate;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;

import run.samp.client.Samp;
import run.samp.client.render.Atmosphere;
import run.samp.client.world.vehicle.Motion.Controls;
import run.samp.client.world.vehicle.Motion.Impact;
import run.samp.client.world.vehicle.Motion.Towed;
import run.samp.client.world.props.Props;
import run.samp.client.world.vehicle.Motion;
import run.samp.client.world.vehicle.Shell;
import run.samp.gta.anim.Animations;
import run.samp.gta.map.Collision;
import run.samp.gta.map.GtaMap;
import run.samp.gta.map.Transform;
import run.samp.gta.vehicle.Around;
import run.samp.gta.vehicle.Rails;
import run.samp.gta.vehicle.Saddle;
import run.samp.gta.vehicle.Seating;
import run.samp.gta.vehicle.VehicleModel.Kind;
import run.samp.gta.vehicle.VehicleModel;
import run.samp.gta.vehicle.Wings;
import run.samp.net.raknet.Bits;
import run.samp.net.raknet.Link;

/** Vehicles of the server and the one the player sits in. Poses are in game axes. */
public final class Traffic {
	/** Seated bodies are lowered so that the hips meet the seat. */
	private static final double HIPS = 0.703;
	private static final float ENTER_REACH = 8;
	private static final float BESIDE = 0.55f;
	/** The server leaves this state to the game. */
	private static final int UNSET = -1;
	private static final int LIMIT = 2000;
	private static final int NOBODY = 0xFFFF;

	private static final long TICK_NANOS = 50_000_000;
	/** Steps of the original in a tick. */
	private static final double TICK_STEPS = 2.5;
	/** A clock farther off than this is set anew, otherwise it comes nearer by one part in so many each tick. */
	private static final long CLOCK_LIMIT = 250_000_000;
	private static final int CLOCK_SHARE = 10;

	private static final int ALARM = 400;
	/** Ticks from one blow of the horn to the next. */
	private static final int ALARM_BEAT = 15;
	private static final int DOOR_TIME = 25;
	/** Ticks before a vehicle in the air falls: the objects of the server it may stand on come after it. */
	private static final int HANGING = 20;
	private static final double HOVER = 0.1;
	private static final int BONNET = 0;
	private static final int BOOT = 1;
	private static final int FIRST_SEAT_DOOR = 2;

	/** Below this health a vehicle burns and explodes in five seconds. */
	private static final float FIRE = 250;
	private static final float SMOKE = 390;
	/** Metres per second from which wheels throw up water, and those sideways at which tyres smoke. */
	private static final float SPRAY = 5;
	private static final float SLIDE = 3.5f;
	/** Speed at which the wind carries the exhaust away. */
	private static final float IDLE = 8;
	/** Health below which the engine steams. */
	private static final float STEAM = 650;
	/** Metres within which vehicles throw up particles. */
	private static final float PARTICLES = 32;
	private static final int SPARKS = 20;
	private static final int CLODS = 2;
	/** Drops from one wheel in a tick. */
	private static final int SPLASHES = 8;
	/** A wheel higher than this over the ground touches nothing. */
	private static final double GROUNDED = 1.6;
	private static final int BURN_TICKS = 100;
	private static final int SUNK_TICKS = 60;
	private static final double WATERLINE = 1;
	/** Part of the force of a blow that a car of this player loses, 0x6A8067 and 0x6A82D5, a bike, 0x6B9172, and what breaks a part of it, 0x6C24FA. */
	private static final float CAR_HARM = 0.6f * 0.5f;
	private static final float BIKE_HARM = 0.5f;
	private static final float BREAKS = 150 / (4 * 2.5f);
	/** Metres per second from which a blow is heard and throws sparks. */
	private static final float KNOCK = 0.5f;
	private static final float SPARK = 3;
	private static final int HYDRA = 520;

	private static final float SYNC_RANGE = 90;
	private static final int SYNC_TICKS = 2;
	private static final int SYNC_LIMIT = 3;
	private static final float HITCH_REACH = 1;
	/** A truck with its hook this close to a trailer drives under it. */
	private static final float HITCH_ROOM = 5;
	private static final float TOW_REACH = 2.5f;
	private static final int UNHITCHED = 100;
	private static final int MARKER = 1318;
	/** Packets of the driver who has just been thrown out are still on their way for so long. */
	private static final int THROWN_OUT = 30;
	/** Metres of air below an aircraft in flight. */
	private static final double ALOFT = 4;
	private static final List<Integer> BUSES = List.of(431, 437);
	private static final int BUS_SEATS = 9;
	private static final List<Integer> TOYS = List.of(441, 464, 465, 501, 564, 594);

	private static final float AIRCRAFT_SHARE = 0.4f;
	/** Wheels in the order of the tyre bits. */
	private static final String[] WHEELS = {"wheel_rb_dummy", "wheel_rf_dummy", "wheel_lb_dummy", "wheel_lf_dummy"};
	private static final double WHEEL_REACH = 0.45;

	private static final int HORN = 2;
	private static final int ACCELERATE = 8;
	private static final int BRAKE = 32;
	private static final int HANDBRAKE = 128;
	private static final int STICK = 128;
	private static final int LEANING = 64;
	private static final int CUFFED = 128;
	private static final int TOWTRUCK = 525;
	private static final List<Integer> TRACTORS = List.of(403, 514, 515, 583, 531, 552);
	/** Locomotives and the carriages that come with them. */
	private static final Map<Integer, Integer> TRAINS = Map.of(537, 569, 538, 570);
	private static final int CARRIAGES = 3;

	/**
	 * A blow for the ear: metres per second lost, the side it came from in the axes of the vehicle, the vehicle that was hit, and the line of
	 * data/surfinfo.dat of anything else, -1 when it is not known.
	 */
	public record Blow(float speed, Vector3f side, @Nullable Vehicle other, int surface) {
	}

	public static final class Vehicle {
		public final int id;
		public final GtaMap.Model model;
		public final VehicleModel type;
		/** Place in the current frame. */
		public final GtaMap.Placement placement;
		/** Place at the last tick, for collisions. */
		private final GtaMap.Placement body;
		private final Shell shell;
		private final Motion motion;
		private float health;
		private int engine = UNSET;
		private int lamps = UNSET;
		private boolean locked;
		private boolean horned;
		private boolean siren;
		private int alarm;
		private int interior;
		private boolean objective;
		private SampObject.@Nullable Custom marker;
		private @Nullable Vehicle trailer;
		private @Nullable Vehicle tractor;
		private int freed;
		private boolean aligned;
		/** Stick of a driver of another client. */
		private float steering;
		/** Rolls without a driver because of this player. */
		private boolean loose;
		/** Ticks until somebody has lifted a lying bike. */
		private int raising;
		/** Ticks since the server has put it somewhere. */
		private int put;
		private int synced;
		private boolean solid;
		/** Ticks during which bodies pass through. */
		private int passable;
		/** How far the arm of a tow truck is down, from 0 to 1. */
		private float lowered() {
			return type.id() == VehicleModel.TOWTRUCK ? shell.lowered() : 0;
		}

		private int burning;
		private int sinking;
		private boolean driven;
		/** The arm of the tow truck moves. */
		private boolean lifting;
		/** Buttons and weapon of a driver of another client. */
		private int keys;
		private int weapon;
		private @Nullable Blow blow;

		private Vehicle(GtaMap map, Physics physics, Rails rails, int id, GtaMap.Model model, float[] position, float angle, float health) {
			this.id = id;
			this.model = model;
			this.health = health;
			type = map.vehicle(model);
			shell = new Shell(map, model, id);
			motion = new Motion(type, physics, rails, position, angle);
			placement = new GtaMap.Placement(model, 13, new Transform());
			body = new GtaMap.Placement(model, 13, new Transform());
			settle();
		}

		private void settle() {
			Quaternionf q = motion.turn;
			body.transform.quaternion(q.x, q.y, q.z, q.w).position(motion.at.x, motion.at.y, motion.at.z);
		}

		/** A point given in the axes of the vehicle, in Minecraft axes. */
		public Vec3 point(float[] offset) {
			return world(local(offset));
		}

		private Vector3f local(float[] offset) {
			return motion.turn.transform(new Vector3f(offset)).add(motion.at);
		}

		/** The middle of the vehicle between two ticks. */
		public Vec3 centre(float partial) {
			return world(motion.position(partial));
		}

		static Vec3 world(Vector3f p) {
			return new Vec3(p.x, p.z, -p.y);
		}

		/** Kilometres per hour, by the way of the last tick. */
		public int speed() {
			return Math.round(motion.distance() / Motion.TICK * 3.6f);
		}

		public Motion motion() {
			return motion;
		}

		public Shell shell() {
			return shell;
		}

		/** Puts the vehicle somewhere and turns it to a heading of the game. */
		public void place(float[] position, float heading, int area) {
			motion.place(position);
			motion.face(heading);
			motion.drop();
			interior = area;
		}

		/** Place at this moment, for collisions. */
		Transform transform() {
			Quaternionf q = motion.turn;
			return new Transform().quaternion(q.x, q.y, q.z, q.w).position(motion.at.x, motion.at.y, motion.at.z);
		}

		/** Coordinates of the game. */
		public float[] position() {
			return vector(motion.at);
		}

		public void repair() {
			health = 1000;
			burning = 0;
			damage(0, 0, 0, 0);
		}

		public float health() {
			return health;
		}

		public int keys() {
			return driven ? keys : 0;
		}

		public int weapon() {
			return weapon;
		}

		/** What it has run into since the last question. */
		public @Nullable Blow blow() {
			Blow result = blow;
			blow = null;
			return result;
		}

		/** Distance from the middle at which a camera behind the vehicle sees all of it. */
		public double back() {
			return Math.max(6.5, 1.8 + 1.9 * Math.max(-type.low[1], type.high[1]));
		}

		public double height() {
			return Math.max(0.9, type.high[2]);
		}

		/** Throws a moving vehicle back into the area of the server: most x, least x, most y, least y. True when it was outside. */
		public boolean confine(float[] bounds) {
			Vector3f at = motion.at;
			Vector3f speed = motion.velocity;
			boolean across = at.x > bounds[0] || at.x < bounds[1];
			if (!across && at.y <= bounds[2] && at.y >= bounds[3]) {
				return false;
			}
			float back = 0.2f * Motion.WIRE;
			if (across && speed.x != 0) {
				speed.x = at.x > bounds[0] ? -back : back;
				speed.z = back / 2;
			} else if (!across && speed.y != 0) {
				speed.y = at.y > bounds[2] ? -back : back;
				speed.z = back / 2;
			}
			return true;
		}

		public boolean lies() {
			return motion.lies();
		}

		/** Minecraft yaw of the nose. */
		public float yaw() {
			return yaw(1);
		}

		/** The same between two ticks. */
		public float yaw(float partial) {
			Vector3f nose = motion.pose(partial).transformDirection(new Vector3f(0, 1, 0));
			return SampPlayer.yaw((float) Math.toDegrees(Math.atan2(-nose.x, nose.y)));
		}

		/** The server marks it as a goal. */
		public boolean objective() {
			return objective;
		}

		public boolean siren() {
			return siren;
		}

		/** What hangs on the hook. */
		public @Nullable Vehicle trailer() {
			return trailer;
		}

		/** Where the hook is, in the axes of the vehicle. */
		public float[] coupling() {
			return type.id() == VehicleModel.TOWTRUCK ? shell.hook(type.point("misc_a"), type.point("misc_b")) : type.bar(trailer == null ? 0 : trailer.model.id(), 0);
		}

		public boolean railed() {
			return motion.railed();
		}

		/** Metres in a tick, in Minecraft axes. */
		public Vec3 velocity() {
			return world(motion.velocity).scale(Motion.TICK);
		}

		private boolean lost() {
			return health <= 0 || sinking >= SUNK_TICKS;
		}

		private void damage(int panels, int doors, int lights, int tyres) {
			shell.panels = panels;
			shell.doors = doors;
			shell.lights = lights;
			shell.tyres = tyres;
		}

		private int[] damage() {
			return new int[] {shell.panels, shell.doors, shell.lights, shell.tyres};
		}
	}

	private final GtaMap map;
	private final Physics physics;
	private final Rails rails;
	private boolean gearKey;
	private final Map<Integer, Vehicle> vehicles = new HashMap<>();

	/** Another vehicle within reach of the one that is moved now. */
	private record Met(Vehicle vehicle, Around.Other body) {
	}

	private final List<Met> met = new ArrayList<>();
	private BiPredicate<Vehicle, Integer> occupants = (vehicle, seat) -> false;
	private @Nullable Vehicle ridden;
	private int seat;
	private Controls controls = Controls.NONE;
	private boolean horn;
	/** Engines start only by order of the server. */
	private boolean manual;
	private boolean ghosts;
	private int area;
	private int ticks;
	/** The moment the last tick stands for, by nanoTime. Ticks come unevenly or two at once, but each moves the world by the same time. */
	private long clock = System.nanoTime();
	/** The vehicle this player was the last to drive; its loss is reported to the server. */
	private int last = NOBODY;
	private int inspected = NOBODY;
	private int[] damage = {};
	private byte[] towed = {};
	private boolean exploded;
	private final List<Vec3> blasts = new ArrayList<>();
	/** Lamp posts, fences and the like, which vehicles knock over. */
	private @Nullable Props props;
	private boolean jacked;
	/** Tick at which the player has sat down. */
	private int since;
	/** The passenger leans out with a weapon. */
	private boolean leaning;

	public Traffic(GtaMap map, Physics physics) {
		this.map = map;
		this.physics = physics;
		try {
			rails = new Rails(map.root);
		} catch (IOException error) {
			throw new UncheckedIOException(error);
		}
	}

	/** Tells who sits where. */
	public void occupants(BiPredicate<Vehicle, Integer> seats) {
		occupants = seats;
	}

	public void props(Props all) {
		props = all;
	}

	public void manual(boolean on) {
		manual = on;
	}

	// ---------- messages ----------

	public boolean handle(int id, Bits in) {
		switch (id) {
			case 164 -> create(in);
			case 165 -> remove(in.u16());
			case 91 -> {
				int kind = in.u8();
				float[] velocity = in.vector();
				if (kind == 0 && ridden != null && seat == 0) {
					ridden.motion.velocity.set(velocity).mul(Motion.WIRE);
				}
			}
			case 26 -> {
				in.u16();
				Vehicle vehicle = vehicles.get(in.u16());
				if (vehicle != null) {
					open(vehicle, in.u8() != 0 ? 1 : 0);
				}
			}
			case 154 -> {
				in.u16();
				Vehicle vehicle = vehicles.get(in.u16());
				if (vehicle != null) {
					open(vehicle, 0);
				}
			}
			case 96 -> {
				in.u16();
				int event = in.u32();
				Vehicle vehicle = vehicles.get(in.u32() & 0xFFFF);
				if (vehicle != null) {
					tune(vehicle, event, in.u32(), in.u32());
				}
			}
			case 148 -> {
				Vehicle trailer = vehicles.get(in.u16());
				Vehicle tractor = vehicles.get(in.u16());
				if (trailer != null && tractor != null) {
					hitch(tractor, trailer);
				}
			}
			case 167 -> ghosts = in.bit();
			case 24, 57, 65, 70, 98, 106, 123, 147, 149, 159, 160, 161 -> {
				Vehicle vehicle = vehicles.get(in.u16());
				if (vehicle != null) {
					change(vehicle, id, in);
				}
			}
			default -> {
				return false;
			}
		}
		return true;
	}

	private void change(Vehicle vehicle, int id, Bits in) {
		switch (id) {
			case 24 -> parameters(vehicle, in.raw(16));
			case 57 -> vehicle.shell.remove(in.u16());
			case 65 -> vehicle.interior = in.u8();
			case 70 -> sit(vehicle, in.u8());
			case 98 -> vehicle.shell.tyres = in.u8();
			case 106 -> {
				int panels = in.u32();
				vehicle.damage(panels, in.u32(), in.u8(), in.u8());
			}
			case 123 -> {
				int length = in.u8();
				if (length <= 32) {
					vehicle.shell.plate(new String(in.raw(length), Bits.TEXT));
				}
			}
			case 147 -> health(vehicle, in.real());
			case 149 -> unhitch(vehicle);
			case 159 -> {
				vehicle.motion.place(in.vector());
				vehicle.put = 0;
			}
			case 160 -> vehicle.motion.face(in.real());
			default -> {
				vehicle.objective = in.u8() != 0;
				vehicle.locked = in.u8() != 0;
			}
		}
	}

	private void create(Bits in) {
		int index = in.u16();
		GtaMap.Model model = map.models.get(in.u32());
		float[] position = in.vector();
		float angle = in.real();
		int first = in.u8();
		int second = in.u8();
		float health = in.f32();
		if (model == null || !model.vehicle() || index >= LIMIT) {
			return;
		}
		remove(index);
		Vehicle vehicle = new Vehicle(map, physics, rails, index, model, position, angle, health);
		vehicles.put(index, vehicle);
		vehicle.motion.drop();
		vehicle.interior = in.u8();
		int doors = in.u32();
		vehicle.damage(in.u32(), doors, in.u8(), in.u8());
		vehicle.horned = in.u8() != 0;
		byte[] parts = in.raw(14);
		int paintjob = in.u8();
		int primary = in.u32();
		int secondary = in.u32();
		if ((byte) first != -1 || (byte) second != -1) {
			vehicle.shell.paint(first, second);
		}
		if (vehicle.type.kind == Kind.CAR) {
			for (byte part : parts) {
				if (part != 0) {
					vehicle.shell.add((part & 255) + 999);
				}
			}
			if (paintjob != 0) {
				vehicle.shell.paintjob(paintjob - 1);
			}
		}
		if (primary != -1 || secondary != -1) {
			vehicle.shell.paint(primary, secondary);
		}
		Integer carriage = TRAINS.get(model.id());
		if (carriage != null) {
			Vehicle ahead = vehicle;
			for (int i = 1; i <= CARRIAGES; i++) {
				Vehicle next = new Vehicle(map, physics, rails, index + i, map.models.get(carriage), position, angle, health);
				remove(index + i);
				vehicles.put(index + i, next);
				if (!ahead.motion.pull(next.motion)) {
					next.motion.place(vector(ahead.local(new float[] {0, ahead.type.low[1] - next.type.high[1], 0})));
				}
				next.motion.rest();
				hitch(ahead, next);
				ahead = next;
			}
		}
	}

	private static float[] vector(Vector3f v) {
		return new float[] {v.x, v.y, v.z};
	}

	private void remove(int index) {
		Vehicle gone = vehicles.remove(index);
		if (gone == null) {
			return;
		}
		solid(gone, false);
		unhitch(gone);
		if (gone.tractor != null) {
			unhitch(gone.tractor);
		}
		if (gone == ridden) {
			ridden = null;
		}
		if (TRAINS.containsKey(gone.model.id())) {
			for (int i = 1; i <= CARRIAGES; i++) {
				remove(index + i);
			}
		}
	}

	private static void tune(Vehicle vehicle, int event, int first, int second) {
		switch (event) {
			case 1 -> {
				if (vehicle.type.kind == Kind.CAR && (first & 255) <= 3) {
					vehicle.shell.paintjob(first & 255);
				}
			}
			case 2 -> vehicle.shell.add(first & 0xFFFF);
			case 3 -> vehicle.shell.paint(first, second);
			default -> {
				// Entering and leaving a tuning shop changes nothing here.
			}
		}
	}

	/** Values above one leave the state as it is. */
	private static void parameters(Vehicle vehicle, byte[] p) {
		vehicle.engine = state(p[0], vehicle.engine);
		vehicle.lamps = state(p[1], vehicle.lamps);
		vehicle.alarm = state(p[2], vehicle.alarm > 0 ? 1 : 0) == 1 ? p[2] == 1 ? ALARM : vehicle.alarm : 0;
		vehicle.locked = state(p[3], vehicle.locked ? 1 : 0) == 1;
		vehicle.objective = state(p[6], vehicle.objective ? 1 : 0) == 1;
		vehicle.siren = state(p[7], vehicle.siren ? 1 : 0) == 1;
		int[][] lids = {{4, BONNET}, {5, BOOT}, {8, 2}, {9, 3}, {10, 4}, {11, 5}};
		for (int[] lid : lids) {
			if (p[lid[0]] == 0 || p[lid[0]] == 1) {
				vehicle.shell.open(lid[1], p[lid[0]] == 1);
			}
		}
		for (int i = 0; i < 4; i++) {
			if (p[12 + i] == 0 || p[12 + i] == 1) {
				vehicle.shell.window(FIRST_SEAT_DOOR + i, p[12 + i] == 0);
			}
		}
	}

	private static int state(byte wanted, int current) {
		return wanted == 0 || wanted == 1 ? wanted : current;
	}

	private static void health(Vehicle vehicle, float value) {
		vehicle.health = value;
		vehicle.shell.wrecked = value <= 0;
		if (value >= FIRE) {
			vehicle.burning = 0;
		}
	}

	/** Packets about vehicles without a driver; the vehicle comes first. */
	void sync(int id, Bits in, long arrived) {
		Vehicle vehicle = vehicles.get(in.u16());
		if (vehicle == null || vehicle == ridden && seat == 0) {
			return;
		}
		if (id == 210) {
			float[] position = in.vector();
			float w = in.real();
			vehicle.motion.report(position, new Quaternionf(-in.real(), -in.real(), -in.real(), w), in.vector(), arrived, clock);
			vehicle.freed = 0;
			return;
		}
		in.u8();
		if (vehicle.driven || vehicle.tractor != null) {
			return;
		}
		Vector3f right = new Vector3f(in.vector());
		Vector3f nose = new Vector3f(in.vector());
		float[] position = in.vector();
		float[] velocity = in.vector();
		in.vector();
		vehicle.loose = false;
		vehicle.motion.report(position, new Quaternionf().setFromNormalized(new Matrix3f(right, nose, right.cross(nose, new Vector3f()))), velocity, arrived, clock);
		health(vehicle, in.real());
	}

	/** The rest of a driver packet after the number of the vehicle. */
	void driven(int id, Bits in, long arrived) {
		int leftRight = in.i16();
		in.u16();
		int keys = in.u16();
		float[] q = in.quaternion();
		float[] position = in.vector();
		float[] velocity = in.velocity();
		int health = in.u16();
		in.u8();
		int weapon = in.u8() & 63;
		boolean siren = in.bit();
		boolean gearUp = in.bit();
		int extra = in.bit() ? in.u32() : 0;
		int trailer = in.bit() ? in.u16() : 0;
		Vehicle vehicle = vehicles.get(id);
		if (vehicle != null && vehicle == ridden && seat == 0) {
			jacked = ticks - since > THROWN_OUT;
			return;
		}
		if (vehicle == null) {
			return;
		}
		// The quaternion of the protocol is inverted.
		vehicle.motion.report(position, new Quaternionf(-q[1], -q[2], -q[3], q[0]), velocity, arrived, clock);
		vehicle.loose = false;
		if (vehicle.type.kind.twoWheeled()) {
			vehicle.motion.leaning(Math.clamp(-Float.intBitsToFloat(extra), -1, 1));
		}
		vehicle.keys = keys;
		vehicle.weapon = weapon;
		vehicle.steering = Math.clamp(leftRight / (float) STICK, -1, 1);
		vehicle.siren = siren;
		vehicle.shell.gearUp = gearUp && vehicle.type.kind == Kind.PLANE;
		health(vehicle, health);
		Vehicle behind = trailer == 0 ? null : vehicles.get(trailer);
		if (behind != vehicle.trailer && !TRAINS.containsKey(vehicle.model.id())) {
			unhitch(vehicle);
			if (behind != null && behind != vehicle) {
				hitch(vehicle, behind);
			}
		}
	}

	// ---------- places ----------

	public @Nullable Vehicle vehicle(int id) {
		return vehicles.get(id);
	}

	public Collection<Vehicle> all() {
		return vehicles.values();
	}

	public @Nullable Vehicle ridden() {
		return ridden;
	}

	public int seat() {
		return seat;
	}

	public void sit(Vehicle vehicle, int place) {
		ridden = vehicle;
		seat = place;
		since = ticks;
		jacked = false;
		horn = false;
		controls = Controls.NONE;
		vehicle.loose = false;
		solid(vehicle, false);
	}

	public boolean leaning() {
		return leaning;
	}

	/** The passenger leans out with a weapon or gets back. */
	public void lean(boolean on) {
		leaning = on;
	}

	/** True once, when another player has taken the wheel from this one. */
	public boolean jacked() {
		boolean result = jacked && ridden != null && seat == 0;
		jacked = false;
		return result;
	}

	/** Number of seats together with the driver's. */
	public static int seats(Vehicle vehicle) {
		VehicleModel type = vehicle.type;
		boolean back = type.point("ped_backseat") != null;
		if (type.kind.twoWheeled()) {
			return back ? 2 : 1;
		}
		int model = vehicle.model.id();
		if (TOYS.contains(model)) {
			return 1;
		}
		if (BUSES.contains(model)) {
			return BUS_SEATS;
		}
		// The original counts the doors of a car.
		boolean doors = type.kind != Kind.CAR || type.point("door_lr_dummy") != null || type.point("door_rr_dummy") != null;
		return back && doors ? 4 : Math.abs(type.seat(1)[0]) > 0.1f ? 2 : 1;
	}

	/** The nearest vehicle within reach. */
	public @Nullable Vehicle nearest(Vec3 feet) {
		Vehicle best = null;
		double limit = ENTER_REACH;
		for (Vehicle vehicle : vehicles.values()) {
			double distance = feet.distanceTo(vehicle.centre(1));
			if (distance < limit && !vehicle.locked && !vehicle.lost() && vehicle.interior == area && vehicle.type.kind != Kind.TRAILER) {
				limit = distance;
				best = vehicle;
			}
		}
		return best;
	}

	/** Somebody lifts a bike that lies on its side. */
	public void raise(Vehicle vehicle, int time) {
		vehicle.raising = time;
		vehicle.loose = false;
		solid(vehicle, false);
	}

	/** How the own rider has been thrown off in the last tick, or null. */
	public Saddle.@Nullable Toss toss() {
		if (ridden == null || seat == 0) {
			return ridden == null ? null : ridden.motion.toss();
		}
		// The passenger goes with the driver, whose client has told only that he is on foot now.
		Vector3f speed = new Vector3f(ridden.motion.velocity).div(Motion.WIRE);
		return ridden.type.kind.twoWheeled() && !ridden.driven && ridden.lies() ? new Saddle.Toss(null, new Vector3d(speed)) : null;
	}

	/** The rider or the passenger flies off; the bike goes on alone. */
	public void unseat() {
		Vehicle vehicle = ridden;
		if (vehicle == null) {
			return;
		}
		leave();
		vehicle.motion.topple();
		vehicle.passable = DOOR_TIME * 2;
	}

	/** Leaves the vehicle; returns where the player stands, or null when on foot. */
	public @Nullable Vec3 leave() {
		Vehicle vehicle = ridden;
		if (vehicle == null) {
			return null;
		}
		ridden = null;
		vehicle.lifting = false;
		if (seat == 0) {
			last = vehicle.id;
			vehicle.loose = true;
		}
		vehicle.passable = DOOR_TIME;
		VehicleModel type = vehicle.type;
		float side = left(seat) ? type.low[0] - BESIDE : type.high[0] + BESIDE;
		Vector3f out = vehicle.local(new float[] {side, type.seat(seat)[1], 0});
		double floor = physics.floor(out.x, -out.y, out.z + 1);
		return new Vec3(out.x, Double.isNaN(floor) || floor < out.z - 4 ? out.z - SampPlayer.CENTRE : floor, -out.y);
	}

	private static boolean left(int place) {
		return place == 0 || place == 2;
	}

	/** The clips for a seat. */
	public Seating.Way way(Animations animations, Vehicle vehicle, int place) {
		return vehicle.type.seating.way(animations, left(place), place > 1);
	}

	/** Where a body stands that a clip brings from the given point of its way to the seat: on the floor beside the vehicle. */
	public Vec3 door(Vehicle vehicle, int place, float[] way) {
		vehicle.passable = DOOR_TIME * 3;
		float[] offset = vehicle.type.seat(place);
		offset[0] -= way[0];
		offset[1] -= way[1];
		Vec3 at = vehicle.point(offset);
		if (vehicle.lies()) {
			Quaternionf up = new Quaternionf();
			Vector3f stands = vehicle.motion.standing(up);
			at = Vehicle.world(up.transform(new Vector3f(offset)).add(stands));
		}
		double floor = physics.floor(at.x, at.z, at.y + 1);
		return Double.isNaN(floor) || floor < at.y - 4 ? at.add(0, -SampPlayer.CENTRE, 0) : new Vec3(at.x, floor, at.z);
	}

	/** The pose of somebody on a seat between two ticks. */
	public Acting.@Nullable Frame seated(Acting acting, Vehicle vehicle, int place, float partial) {
		Matrix4f pose = vehicle.motion.pose(partial);
		Vector3f nose = pose.transformDirection(new Vector3f(0, 1, 0));
		Quaternionf turn = new Quaternionf().rotationZ((float) Math.atan2(nose.x, nose.y)).mul(pose.getNormalizedRotation(new Quaternionf()));
		float lock = vehicle.type.handling.steeringLock();
		float steer = place != 0 || lock <= 0 ? 0 : Math.clamp(-vehicle.motion.steer(partial) / lock, -1, 1);
		// The model looks along its negative third axis with the second one down.
		return acting.seated(vehicle.type.seating, place == 0, vehicle.speed(), steer, new Quaternionf(-turn.x, -turn.z, -turn.y, turn.w));
	}

	/** Swings the door of a seat open for a moment. */
	public void open(Vehicle vehicle, int place) {
		if (!vehicle.type.kind.twoWheeled() && place < 4) {
			vehicle.shell.openFor(FIRST_SEAT_DOOR + place, DOOR_TIME);
		}
	}

	/** Feet of a body on the seat. */
	public Vec3 seat(Vehicle vehicle, int place) {
		return seat(vehicle, place, 1);
	}

	/** The same between two ticks. */
	public Vec3 seat(Vehicle vehicle, int place, float partial) {
		Vector3f p = vehicle.motion.pose(partial).transformPosition(new Vector3f(vehicle.type.seat(place)));
		return new Vec3(p.x, p.z - HIPS * SampPlayer.seated(vehicle.type, place), -p.y);
	}

	/** After the entities have moved: the body goes from tick to tick exactly as its vehicle does, or it would shake in the seat. */
	public void fasten(LivingEntity body, Vehicle vehicle, int place) {
		Vec3 before = seat(vehicle, place, 0);
		body.setPos(seat(vehicle, place, 1));
		body.xo = body.xOld = before.x;
		body.yo = body.yOld = before.y;
		body.zo = body.zOld = before.z;
		body.yBodyRotO = vehicle.yaw(0);
		body.yBodyRot = body.yBodyRotO + Mth.wrapDegrees(vehicle.yaw(1) - body.yBodyRotO);
	}

	/** Whoever leaves this vehicle falls or swims instead of rolling over the ground. */
	public boolean aloft(Vehicle vehicle) {
		Kind kind = vehicle.type.kind;
		Vector3f at = vehicle.motion.at;
		return kind == Kind.BOAT || (kind == Kind.HELI || kind == Kind.PLANE) && !(physics.floor(at.x, -at.y, at.z) > at.z - ALOFT);
	}

	// ---------- movement ----------

	/** Moves every vehicle except the one this player drives. */
	public void tick() {
		ticks++;
		long ahead = System.nanoTime() - clock - TICK_NANOS;
		clock += TICK_NANOS + (Math.abs(ahead) > CLOCK_LIMIT ? ahead : ahead / CLOCK_SHARE);
		for (Vehicle vehicle : vehicles.values()) {
			vehicle.motion.begin();
			vehicle.shell.tick();
			vehicle.passable = Math.max(0, vehicle.passable - 1);
			vehicle.freed++;
			vehicle.alarm = Math.max(0, vehicle.alarm - 1);
			vehicle.driven = vehicle == ridden && seat == 0 || occupants.test(vehicle, 0);
			boolean driver = vehicle.driven;
			if (vehicle == ridden && seat == 0 || vehicle.tractor != null && !reported(vehicle)) {
				smoke(vehicle);
				continue;
			}
			if (vehicle.raising > 0) {
				vehicle.motion.raise(vehicle.raising--);
				continue;
			}
			if (!driver) {
				vehicle.motion.leaning(Float.NaN);
			}
			if (++vehicle.put == HANGING && !driver && !vehicle.loose && hangs(vehicle)) {
				vehicle.loose = true;
			}
			if (vehicle.loose && !driver) {
				move(vehicle, Controls.NONE, false, List.of());
				soak(vehicle);
				vehicle.loose = !vehicle.motion.still();
			} else {
				vehicle.motion.follow(driver ? vehicle.steering : 0, driver && running(vehicle));
			}
			smoke(vehicle);
		}
		for (Vehicle vehicle : vehicles.values()) {
			if (vehicle.tractor == null && vehicle.trailer != null && !(vehicle == ridden && seat == 0)) {
				tow(vehicle);
			}
		}
		for (Vehicle vehicle : vehicles.values()) {
			boolean towed = vehicle.tractor != null && (vehicle.tractor == ridden || vehicle.motion.distance() > 0);
			boolean blocks = vehicle.passable == 0 && vehicle != ridden && !vehicle.loose && vehicle.raising == 0 && !towed && vehicle.interior == area
					&& !(ghosts && ridden != null && vehicle.driven);
			if (vehicle.solid && vehicle.motion.distance() > 0) {
				vehicle.settle();
				physics.changed(vehicle.body);
			}
			solid(vehicle, blocks);
		}
	}

	/** Whether an empty vehicle was put over the ground: it falls on its wheels as any other thing. */
	private boolean hangs(Vehicle vehicle) {
		Kind kind = vehicle.type.kind;
		if (kind == Kind.BOAT || kind == Kind.TRAIN || vehicle.tractor != null || vehicle.motion.silent() < HANGING) {
			return false;
		}
		// Its own body must not count as the ground.
		solid(vehicle, false);
		Vector3f at = vehicle.motion.at;
		return at.z - vehicle.type.ride - physics.floor(at.x, -at.y, at.z) > HOVER;
	}

	private void solid(Vehicle vehicle, boolean on) {
		if (vehicle.solid == on) {
			return;
		}
		vehicle.solid = on;
		if (on) {
			vehicle.settle();
			physics.add(vehicle.body);
		} else {
			physics.remove(vehicle.body);
		}
	}

	/** Trailers of other drivers are reported apart; the freshest report wins over the hitch. */
	private static boolean reported(Vehicle trailer) {
		return trailer.freed < SUNK_TICKS / 3;
	}

	/** The engine is heard: somebody drives, or the server has switched it on. */
	public boolean sounds(Vehicle vehicle) {
		return switch (vehicle.type.kind) {
			case BICYCLE -> vehicle.driven && !vehicle.lost();
			// The rotor and the propeller run down, the carriages have no driver of their own.
			case HELI, PLANE -> !vehicle.lost() && vehicle.motion.power() > 0.05f;
			case TRAIN -> !vehicle.lost() && (vehicle.driven || vehicle.motion.distance() > 0);
			default -> running(vehicle) && (vehicle.driven || vehicle.engine == 1);
		};
	}

	/** The horn is heard: the driver holds the key, or the alarm goes on and off. */
	public boolean honks(Vehicle vehicle) {
		boolean held = vehicle == ridden && seat == 0 ? horn
				: vehicle.type.kind != Kind.HELI && vehicle.type.kind != Kind.PLANE && (vehicle.keys() & HORN) != 0;
		return !vehicle.lost() && (held || vehicle.alarm % ALARM_BEAT > ALARM_BEAT / 2);
	}

	/** The pedals of the driver: 1 for gas, -1 for the brake, 0 for none. */
	public int gas(Vehicle vehicle) {
		if (vehicle == ridden && seat == 0) {
			return controls.throttle();
		}
		return (vehicle.keys() & ACCELERATE) != 0 ? 1 : (vehicle.keys() & BRAKE) != 0 ? -1 : 0;
	}

	/** In the same interior as the player. */
	public boolean here(Vehicle vehicle) {
		return vehicle.interior == area;
	}

	/** What the own driver does. */
	public Controls controls() {
		return controls;
	}

	private boolean running(Vehicle vehicle) {
		return (vehicle.engine == UNSET ? !manual : vehicle.engine == 1) && !vehicle.lost();
	}

	/**
	 * Moves the ridden vehicle by the driver's keys: -1, 0 or 1. up brakes with the hand or lifts an aircraft, down is the horn or lets
	 * an aircraft sink, look turns an aircraft to the right, lean is back or ahead on a bike and in the air. A driver who is leaving stops
	 * the vehicle first.
	 */
	public void drive(int throttle, boolean both, int steering, boolean up, boolean down, int look, int lean, boolean leaving) {
		Vehicle v = ridden;
		if (v == null || seat != 0) {
			return;
		}
		boolean flying = v.type.kind == Kind.HELI || v.type.kind == Kind.PLANE;
		if (leaving) {
			controls = new Controls(0, false, 0, v.type.kind == Kind.HELI ? -1 : 0, !flying, 0, 0);
		} else {
			controls = new Controls(throttle, both, steering, flying ? (up ? 1 : 0) - (down ? 1 : 0) : 0, !flying && up, flying ? look : 0, flying ? 0 : lean);
		}
		horn(down);
		List<Towed> behind = new ArrayList<>();
		for (Vehicle ahead = v; ahead.trailer != null; ahead = ahead.trailer) {
			boolean fresh = !ahead.trailer.aligned;
			ahead.trailer.aligned = true;
			solid(ahead.trailer, false);
			if (fresh && v.type.kind != Kind.TRAIN && !ahead.motion.near(ahead.trailer.motion, HITCH_REACH, 0)) {
				ahead.motion.hitch(ahead.trailer.motion);
			}
			behind.add(new Towed(ahead.trailer.motion, ahead.lowered()));
		}
		Wings wings = v.motion.wings();
		if (wings != null) {
			wings.gear(v.shell.gearUp, TICK_STEPS);
		}
		Impact impact = move(v, controls, running(v), behind);
		if (impact != null) {
			crash(v, impact);
		}
		soak(v);
		if (v.type.kind == Kind.TRAIN) {
			for (Vehicle ahead = v; ahead.trailer != null && ahead.motion.pull(ahead.trailer.motion); ahead = ahead.trailer) {
				continue;
			}
		}
		for (Vehicle ahead = v; ahead.trailer != null; ahead = ahead.trailer) {
			if (ahead.trailer.motion == v.motion.broken()) {
				ahead.trailer.loose = true;
				unhitch(ahead);
				break;
			}
		}
		if (v.trailer == null && v.freed > UNHITCHED && TRACTORS.contains(v.model.id())) {
			couple(v, HITCH_REACH, true);
		}
	}

	private @Nullable Impact move(Vehicle v, Controls wanted, boolean engine, List<Towed> behind) {
		met.clear();
		Impact impact = v.motion.move(wanted, engine, v.shell.tyres, this::surround, behind);
		Vehicle hit = null;
		for (Met other : met) {
			if (!other.body.struck) {
				continue;
			}
			hit = other.vehicle;
			// A vehicle of another player goes where that player reports it.
			if (!hit.driven || hit == ridden && seat == 0) {
				hit.motion.struck(other.body);
				hit.loose = !hit.driven && hit.tractor == null;
			}
		}
		if (impact != null && impact.speed() > KNOCK && (v.blow == null || v.blow.speed < impact.speed())) {
			// The ear tells only the ground from the walls.
			Vector3f side = new Vector3f(impact.side());
			boolean flat = Math.abs(side.z) > 0.7f;
			side.set(flat ? 0 : side.x, flat ? 0 : side.y, flat ? side.z : 0).normalize();
			v.blow = new Blow(impact.speed(), side, impact.vehicle() ? hit : null, impact.surface());
		}
		return impact;
	}

	/** Everything within a box that a vehicle can touch. */
	private void surround(Around around, Motion self, Vector3f low, Vector3f high) {
		Set<GtaMap.Placement> bodies = new HashSet<>();
		Vehicle own = null;
		for (Vehicle vehicle : vehicles.values()) {
			bodies.add(vehicle.body);
			own = vehicle.motion == self ? vehicle : own;
		}
		physics.fill(around, low, high, placement -> !bodies.contains(placement) && (props == null || !props.has(placement)));
		if (props != null && own != null && own.interior == area) {
			props.surround(around, low, high);
		}
		for (Vehicle other : vehicles.values()) {
			Vector3f at = other.motion.at;
			float reach = other.type.reach();
			if (other.type.collision == null || at.x + reach < low.x || at.x - reach > high.x || at.y + reach < low.y || at.y - reach > high.y
					|| at.z + reach < low.z || at.z - reach > high.z || !touches(own, other)) {
				continue;
			}
			Around.Other body = other.motion.other();
			around.add(body);
			if (body != null) {
				met.add(new Met(other, body));
			}
			Collision collision = other.type.collision;
			Transform t = other.transform();
			float[] v = collision.triangles;
			for (int i = collision.spheres.length / 4 * Collision.SPHERE * 9; i < v.length; i += 9) {
				around.triangle(t.worldX(v[i], v[i + 1], v[i + 2]), t.worldY(v[i], v[i + 1], v[i + 2]), t.worldZ(v[i], v[i + 1], v[i + 2]),
						t.worldX(v[i + 3], v[i + 4], v[i + 5]), t.worldY(v[i + 3], v[i + 4], v[i + 5]), t.worldZ(v[i + 3], v[i + 4], v[i + 5]),
						t.worldX(v[i + 6], v[i + 7], v[i + 8]), t.worldY(v[i + 6], v[i + 7], v[i + 8]), t.worldZ(v[i + 6], v[i + 7], v[i + 8]),
						collision.surfaces[i / 9] & 255);
			}
			float[] balls = collision.spheres;
			for (int i = 0; i < balls.length; i += 4) {
				around.ball(t.worldX(balls[i], balls[i + 1], balls[i + 2]), t.worldY(balls[i], balls[i + 1], balls[i + 2]),
						t.worldZ(balls[i], balls[i + 1], balls[i + 2]), balls[i + 3]);
			}
		}
	}

	private boolean touches(Vehicle own, Vehicle other) {
		if (other == own || own == null || other.interior != own.interior || other.trailer == own || other.tractor == own
				|| ghosts && own.driven && other.driven) {
			return false;
		}
		if (TRACTORS.contains(own.model.id()) && other.type.kind == Kind.TRAILER && own.motion.near(other.motion, HITCH_ROOM, 0)) {
			// The coupling is under the nose of the trailer.
			return false;
		}
		// Created one inside another they would throw each other away.
		return other.motion.turn.transformInverse(new Vector3f(own.motion.at).sub(other.motion.at)).length() >= other.type.high[0];
	}

	/** Whether the own vehicle leaves the ground. */
	public boolean flying() {
		return ridden != null && (ridden.type.kind == Kind.HELI || ridden.type.kind == Kind.PLANE);
	}

	/** The horn key of the driver: held it sounds, and every press switches the siren, lets a trailer go or works the hook of a tow truck. */
	public void horn(boolean pressed) {
		boolean able = ridden != null && seat == 0 && ridden.type.kind != Kind.HELI && ridden.type.kind != Kind.PLANE;
		boolean tapped = able && pressed && !horn;
		horn = able && pressed;
		if (tapped) {
			siren();
			hook();
		}
	}

	/** The key of the landing gear; only aircraft in flight draw it in. */
	public void gear(boolean pressed) {
		if (pressed && !gearKey && ridden != null && seat == 0 && ridden.type.kind == Kind.PLANE && ridden.type.point("gear_l") != null
				&& aloft(ridden)) {
			ridden.shell.gearUp = !ridden.shell.gearUp;
		}
		gearKey = pressed;
	}

	/** The keys of the arm of a tow truck, which also turn the nozzles of the Hydra: 1 lifts it, -1 lets it down. */
	public void arm(int direction) {
		if (ridden != null && seat == 0) {
			if (ridden.model.id() == HYDRA && ridden.motion.wings() != null) {
				ridden.motion.wings().nozzles(direction, TICK_STEPS);
			}
			ridden.lifting = direction != 0;
			ridden.shell.lift(direction);
		}
	}

	/** Switches the siren of the driven vehicle if it has one. */
	public void siren() {
		if (ridden != null && seat == 0 && ridden.horned) {
			ridden.siren = !ridden.siren;
		}
	}

	/** Lets the trailer of the driven vehicle go, or fastens a car to a tow truck. */
	private void hook() {
		Vehicle v = ridden;
		if (v.trailer != null) {
			unhitch(v);
		} else if (v.model.id() == VehicleModel.TOWTRUCK) {
			couple(v, TOW_REACH, false);
		}
	}

	/** Vehicles in a train and in water deeper than their roof. */
	private void soak(Vehicle v) {
		Kind kind = v.type.kind;
		if (kind == Kind.BOAT || kind == Kind.TRAIN || v.model.name().equals("vortex") || v.model.name().equals("skimmer")) {
			return;
		}
		double depth = physics.water(v.motion.at.x, -v.motion.at.y) - v.motion.at.z;
		if (depth > WATERLINE && depth < 60) {
			v.motion.drown();
			v.sinking++;
		} else if (v.sinking < SUNK_TICKS) {
			v.sinking = 0;
		}
	}

	/** What a blow does to the vehicle of this player: CAutomobile::VehicleDamage, 0x6A7650, and CBike::VehicleDamage, 0x6B8EC0. */
	private void crash(Vehicle v, Impact impact) {
		float force = impact.hurt() * v.type.damage();
		if (force > 0) {
			health(v, Math.max(0, v.health - force * (v.type.kind.twoWheeled() ? BIKE_HARM : CAR_HARM)));
		}
		Vector3f side = impact.side();
		if (v.type.kind != Kind.CAR || impact.speed() < SPARK) {
			return;
		}
		sparks(v, side, impact.speed());
		if (force < BREAKS) {
			return;
		}
		if (side.y > 0.6f) {
			panel(v, 5);
			lid(v, BONNET);
			if (force > 2 * BREAKS) {
				v.shell.lights |= side.x < 0 ? 1 : 4;
				panel(v, 4);
			}
		} else if (side.y < -0.6f) {
			panel(v, 6);
			lid(v, BOOT);
		} else if (Math.abs(side.x) > 0.6f) {
			panel(v, side.x < 0 ? 0 : 1);
			lid(v, side.x < 0 ? 2 : 3);
		}
	}

	/**
	 * A bullet or a blast, as in CVehicle::InflictDamage: the health loses the raw damage, aircraft take less from bullets. A vehicle
	 * of another driver is left to the reports of that driver.
	 */
	public void hit(Vehicle v, Vec3 at, float damage, boolean blast) {
		if (v.health <= 0 || v.driven && !(v == ridden && seat == 0)) {
			return;
		}
		boolean aircraft = v.type.kind == Kind.HELI || v.type.kind == Kind.PLANE;
		health(v, Math.max(0, v.health - damage * (aircraft && !blast ? AIRCRAFT_SHARE : 1)));
		for (int i = 0; i < WHEELS.length && !blast; i++) {
			float[] wheel = v.type.point(WHEELS[i]);
			if (wheel != null && v.point(wheel).distanceTo(at) < WHEEL_REACH) {
				v.shell.tyres |= 1 << i;
			}
		}
		if (v.health <= 0 && !v.driven) {
			explode(v);
		}
	}

	/** Panels go from whole over dented and loose to lost. */
	private static void panel(Vehicle v, int number) {
		int next = Math.min(3, (v.shell.panels >>> number * 4 & 15) + 1);
		v.shell.panels = v.shell.panels & ~(15 << number * 4) | next << number * 4;
	}

	/** Doors go from closed to dented, then they do not close, then they are lost. */
	private static void lid(Vehicle v, int number) {
		int next = Math.min(4, Math.max((v.shell.doors >>> number * 8 & 255) + 1, 2));
		v.shell.doors = v.shell.doors & ~(255 << number * 8) | next << number * 8;
	}

	private void smoke(Vehicle v) {
		wheels(v);
		fumes(v);
		if (!v.driven && v.health < FIRE && v.health > 0 && ++v.burning >= BURN_TICKS) {
			health(v, 0);
			explode(v);
		}
		ClientLevel level = Minecraft.getInstance().level;
		if (level == null || v.health >= SMOKE || v.health <= 0 || v.interior != area || ticks % 2 != 0) {
			return;
		}
		float[] engine = v.type.point("engine");
		Vec3 at = v.point(engine == null ? new float[] {0, v.type.high[1] * 0.7f, 0.3f} : engine);
		level.addParticle(ParticleTypes.LARGE_SMOKE, at.x, at.y, at.z, 0, 0.08, 0);
		if (v.health < FIRE) {
			level.addParticle(ParticleTypes.FLAME, at.x, at.y, at.z, 0, 0.04, 0);
		}
	}

	/** Smoke of sliding tyres, water from a wet road, sand, earth and grass from soft ground. */
	private void wheels(Vehicle v) {
		ClientLevel level = Minecraft.getInstance().level;
		Vector3f speed = v.motion.velocity;
		if (level == null || !Atmosphere.on() || v.interior != area || speed.lengthSquared() < SPRAY * SPRAY || v.type.kind == Kind.BOAT
				|| v.type.kind == Kind.TRAIN || v.motion.position(1).distance(own()) > PARTICLES || aloft(v)) {
			return;
		}
		Vector3f ahead = v.motion.turn.transform(new Vector3f(0, 1, 0));
		boolean slides = new Vector3f(ahead).mul(-ahead.dot(speed)).add(speed).lengthSquared() > SLIDE * SLIDE;
		boolean wet = area == 0 && Samp.session() != null && Samp.session().sky().rain();
		float half = v.type.kind.twoWheeled() ? 0 : v.type.high[0] * 0.8f;
		for (int side = half == 0 ? 1 : -1; side <= 1; side += 2) {
			Vec3 at = v.point(new float[] {side * half, v.type.low[1] * 0.6f, 0});
			double floor = physics.floor(at.x, at.z, at.y);
			if (!(at.y - floor < GROUNDED)) {
				continue;
			}
			BlockState soft = map.ground(physics.surface()) == null ? null : switch (map.ground(physics.surface())) {
				case SAND -> Blocks.SAND.defaultBlockState();
				case GRASS -> Blocks.GRASS_BLOCK.defaultBlockState();
				case DIRT -> Blocks.DIRT.defaultBlockState();
				case GRAVEL -> Blocks.GRAVEL.defaultBlockState();
			};
			if (soft != null) {
				for (int i = 0; i < CLODS; i++) {
					level.addParticle(new BlockParticleOption(ParticleTypes.BLOCK, soft), at.x, floor + 0.1, at.z, -speed.x * 0.15, 1.5, speed.y * 0.15);
				}
			} else if (slides) {
				level.addParticle(ParticleTypes.POOF, at.x, floor + 0.15, at.z, speed.x * 0.004, 0.03, -speed.y * 0.004);
			}
			if (wet) {
				for (int i = 0; i < SPLASHES; i++) {
					level.addParticle(ParticleTypes.SPLASH, at.x, floor + 0.1, at.z, -speed.x * 0.01, 0.15, speed.y * 0.01);
				}
			}
		}
	}

	/** Exhaust of a slow vehicle, steam of a damaged engine and embers of a burning one. */
	private void fumes(Vehicle v) {
		ClientLevel level = Minecraft.getInstance().level;
		if (level == null || !Atmosphere.on() || v.interior != area || ticks % 3 != 0 || v.health <= 0
				|| v.motion.position(1).distance(own()) > PARTICLES) {
			return;
		}
		float[] pipe = v.type.point("exhaust");
		if (pipe != null && v.driven && running(v) && v.motion.velocity.length() < IDLE) {
			Vec3 at = v.point(pipe);
			level.addParticle(ParticleTypes.SMOKE, at.x, at.y, at.z, 0, 0.01, 0);
		}
		if (v.health < STEAM && v.type.kind != Kind.BICYCLE) {
			float[] engine = v.type.point("engine");
			Vec3 at = v.point(engine == null ? new float[] {0, v.type.high[1] * 0.7f, 0.3f} : engine);
			if (v.health >= SMOKE) {
				level.addParticle(ParticleTypes.CLOUD, at.x, at.y, at.z, 0, 0.05, 0);
			} else if (v.health < FIRE) {
				level.addParticle(ParticleTypes.LAVA, at.x, at.y, at.z, 0, 0, 0);
			}
		}
	}

	/** The eye in axes of the game. */
	private static Vector3f own() {
		Vec3 eye = Minecraft.getInstance().gameRenderer.mainCamera().position();
		return new Vector3f((float) eye.x, (float) -eye.z, (float) eye.y);
	}

	/** Sparks where the body has struck something. */
	private static void sparks(Vehicle v, Vector3f side, float force) {
		ClientLevel level = Minecraft.getInstance().level;
		if (level == null || !Atmosphere.on()) {
			return;
		}
		Vec3 at = v.point(new float[] {side.x * v.type.high[0], side.y * v.type.high[1], 0});
		var random = level.getRandom();
		for (int i = 0; i < Math.min(SPARKS, 3 + force * 2); i++) {
			level.addParticle(ParticleTypes.CRIT, at.x, at.y, at.z, random.nextGaussian() * 0.5, random.nextDouble() * 0.6, random.nextGaussian() * 0.5);
		}
	}

	// ---------- trailers ----------

	private static void hitch(Vehicle tractor, Vehicle trailer) {
		unhitch(tractor);
		if (trailer.tractor != null) {
			unhitch(trailer.tractor);
		}
		tractor.trailer = trailer;
		trailer.tractor = tractor;
		trailer.loose = false;
		trailer.freed = UNHITCHED;
		trailer.aligned = false;
	}

	private static void unhitch(Vehicle tractor) {
		if (tractor.trailer != null) {
			tractor.trailer.tractor = null;
			tractor.trailer = null;
			tractor.freed = 0;
		}
	}

	/** Fastens the nearest vehicle that stands right behind. */
	private void couple(Vehicle tractor, float reach, boolean trailers) {
		for (Vehicle other : vehicles.values()) {
			if (other != tractor && other.tractor == null && !other.driven && other.type.kind != Kind.TRAIN
					&& (!trailers || other.type.kind == Kind.TRAILER) && tractor.motion.near(other.motion, reach, trailers ? 0 : tractor.lowered())) {
				hitch(tractor, other);
				return;
			}
		}
	}

	/** For a driver whose trailer is not reported: its front hangs on the hook, its wheels follow over the road. */
	private void tow(Vehicle tractor) {
		Vehicle trailer = tractor.trailer;
		if (tractor.motion.distance() == 0 && !tractor.lifting && trailer.aligned) {
			trailer.motion.rest();
		} else if (!reported(trailer)) {
			trailer.aligned = true;
			solid(trailer, false);
			if (trailer.type.kind == Kind.TRAIN && tractor.motion.pull(trailer.motion)) {
				if (trailer.trailer != null) {
					tow(trailer);
				}
				return;
			}
			Vector3f hook = tractor.local(tractor.type.bar(trailer.model.id(), 0));
			float[] bar = trailer.type.hitch();
			// A car on the hook of a tow truck rolls on its rear wheels.
			float axles = trailer.type.axles - (trailer.type.kind == Kind.TRAILER || trailer.type.kind == Kind.TRAIN ? 0 : trailer.type.wheelbase / 2);
			Vector3f wheels = trailer.local(new float[] {0, axles, 0});
			if (trailer.type.kind != Kind.TRAIN) {
				double road = physics.floor(wheels.x, -wheels.y, wheels.z + 1);
				if (!Double.isNaN(road) && road > wheels.z - 4) {
					wheels.z = (float) road + trailer.type.ride;
				}
			}
			Vector3f way = new Vector3f(hook).sub(wheels);
			float length = way.length();
			if (length > 0.1f) {
				Quaternionf turn = new Quaternionf().rotateZ((float) Math.atan2(-way.x, way.y)).rotateX((float) Math.asin(way.z / length));
				trailer.motion.hold(hook.sub(turn.transform(new Vector3f(bar))), turn);
			}
		}
		if (trailer.trailer != null) {
			tow(trailer);
		}
	}

	// ---------- reports to the server ----------

	/** Driver state in the client form. The keys of the driver are those the original game would need for the same movement. */
	public Bits driverSync(int leftRight, int upDown, int keys, int health, int armour, int weapon) {
		Vehicle v = ridden;
		Kind kind = v.type.kind;
		int pressed = keys & ~(HORN | ACCELERATE | BRAKE | HANDBRAKE) | (horn ? HORN : 0) | (controls.handbrake() ? HANDBRAKE : 0);
		int forward = kind == Kind.HELI ? controls.lift() : controls.throttle();
		pressed |= controls.both() ? ACCELERATE | BRAKE : forward > 0 ? ACCELERATE : forward < 0 ? BRAKE : 0;
		int stick = kind == Kind.HELI ? -controls.throttle() * STICK : kind == Kind.PLANE ? controls.lift() * STICK : upDown + controls.lean() * STICK;
		Vector3f speed = v.motion.reported();
		Quaternionf q = v.motion.turn;
		Vector3f at = v.motion.at;
		int extra = kind.twoWheeled() ? Float.floatToRawIntBits(Math.clamp(-v.motion.lean(), -1, 1))
				: kind == Kind.TRAIN ? Float.floatToRawIntBits(v.motion.forward() / Motion.WIRE)
				: v.model.id() == HYDRA && v.motion.wings() != null ? v.motion.wings().nozzles() * 0x10001 : 0;
		return new Bits().u8(200).u16(v.id).u16(leftRight).u16(stick).u16(pressed)
				.f32(q.w).f32(-q.x).f32(-q.y).f32(-q.z).f32(at.x).f32(at.y).f32(at.z).f32(speed.x).f32(speed.y).f32(speed.z)
				.f32(v.health).u8(health).u8(armour).u8(weapon).u8(v.siren ? 1 : 0).u8(v.shell.gearUp ? 1 : 0)
				.u16(v.trailer == null || kind == Kind.TRAIN ? 0 : v.trailer.id).u32(extra);
	}

	public Bits passengerSync(Vec3 feet, int health, int armour, int weapon, int leftRight, int upDown, int keys, boolean cuffed) {
		return new Bits().u8(211).u16(ridden.id).u8(seat | (leaning ? LEANING : 0) | (cuffed ? CUFFED : 0)).u8(weapon).u8(health).u8(armour).u16(leftRight).u16(upDown).u16(keys)
				.f32((float) feet.x).f32((float) -feet.z).f32((float) (feet.y + SampPlayer.CENTRE));
	}

	/** Everything besides the driver and passenger packets. True once, when the vehicle has exploded with the player in it. */
	public boolean report(Link link, Vec3 player) {
		if (ridden != null && seat == 0) {
			inspect(link, ridden);
			if (ridden.trailer != null && ridden.type.kind != Kind.TRAIN) {
				Bits packet = trailerSync(ridden.trailer);
				if (!Arrays.equals(packet.bytes(), towed)) {
					towed = packet.bytes();
					link.sync(packet);
				}
			}
			if (ridden.health < FIRE && ridden.health > 0 && ++ridden.burning >= BURN_TICKS) {
				health(ridden, 0);
			}
			if (ridden.health <= 0 && !exploded) {
				explode(ridden);
				exploded = true;
				return true;
			}
		} else if (ridden != null && ridden.health <= 0) {
			// Everybody inside dies with the vehicle.
			if (!exploded) {
				exploded = true;
				return true;
			}
		} else {
			exploded = false;
		}
		int sent = 0;
		for (Vehicle vehicle : vehicles.values()) {
			if ((vehicle.loose || vehicle.raising > 0) && !vehicle.driven && sent < SYNC_LIMIT && ticks - vehicle.synced >= SYNC_TICKS && vehicle.motion.distance() > 0
					&& player.distanceTo(vehicle.centre(1)) <= SYNC_RANGE) {
				vehicle.synced = ticks;
				link.sync(unoccupiedSync(vehicle));
				sent++;
			}
		}
		Vehicle lost = vehicles.get(last);
		if (lost != null && lost != ridden && lost.lost()) {
			link.rpc(136, new Bits().u16(last));
			last = NOBODY;
		}
		return false;
	}

	/** Damage is reported only while the same vehicle is driven. */
	private void inspect(Link link, Vehicle v) {
		int[] now = v.damage();
		if (inspected == v.id && !Arrays.equals(now, damage)) {
			link.rpc(106, new Bits().u16(v.id).u32(now[0]).u32(now[1]).u8(now[2]).u8(now[3]));
		}
		inspected = v.id;
		damage = now;
	}

	private Bits unoccupiedSync(Vehicle v) {
		Vector3f right = v.motion.turn.transform(new Vector3f(1, 0, 0));
		Vector3f nose = v.motion.turn.transform(new Vector3f(0, 1, 0));
		Bits out = new Bits().u8(209).u16(v.id).u8(v == ridden ? seat : 0);
		for (Vector3f value : new Vector3f[] {right, nose, v.motion.at, v.motion.reported(), v.motion.turning()}) {
			out.f32(value.x).f32(value.y).f32(value.z);
		}
		return out.f32(v.health);
	}

	private static Bits trailerSync(Vehicle v) {
		Quaternionf q = v.motion.turn;
		Bits out = new Bits().u8(210).u16(v.id).f32(v.motion.at.x).f32(v.motion.at.y).f32(v.motion.at.z)
				.f32(q.w).f32(-q.x).f32(-q.y).f32(-q.z);
		for (Vector3f value : new Vector3f[] {v.motion.reported(), v.motion.turning()}) {
			out.f32(value.x).f32(value.y).f32(value.z);
		}
		return out;
	}

	private void explode(Vehicle v) {
		blasts.add(v.centre(1));
	}

	/** Places where vehicles have blown up since the last call. */
	public List<Vec3> blasts() {
		List<Vec3> all = List.copyOf(blasts);
		blasts.clear();
		return all;
	}


	// ---------- frame ----------

	public void collect(Collection<SampObject.Custom> visible, float partial, boolean night) {
		for (Vehicle vehicle : vehicles.values()) {
			Matrix4f pose = vehicle.motion.pose(partial);
			Shell.put(vehicle.placement.transform, pose);
			if (vehicle.interior != area) {
				continue;
			}
			boolean on = vehicle.lamps == UNSET ? night && vehicle.driven && running(vehicle) : vehicle.lamps == 1;
			vehicle.shell.lamps(on && !vehicle.lost(), vehicle.siren || vehicle.alarm > 0);
			vehicle.shell.collect(visible, pose, vehicle.motion, partial);
			GtaMap.Model arrow = vehicle.objective ? map.models.get(MARKER) : null;
			if (arrow != null) {
				if (vehicle.marker == null) {
					vehicle.marker = new SampObject.Custom(arrow, arrow.distance());
				}
				Vector3f at = vehicle.motion.position(partial);
				vehicle.marker.transform.position(at.x, at.y, at.z + vehicle.type.high[2] + 1.2f);
				visible.add(vehicle.marker);
			}
		}
	}

	/** Interior the player is in. */
	public void area(int current) {
		area = current;
	}

	public void clear() {
		vehicles.values().forEach(vehicle -> solid(vehicle, false));
		vehicles.clear();
		ridden = null;
		last = NOBODY;
		inspected = NOBODY;
		ghosts = false;
		area = 0;
	}
}
