package run.samp.client.world;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

import org.jspecify.annotations.Nullable;

import run.samp.client.ui.Text;
import run.samp.client.world.people.Canopy;
import run.samp.client.world.people.Footsteps;
import run.samp.client.world.people.Gaze;
import run.samp.client.world.people.Parachute;
import run.samp.gta.anim.Animations;
import run.samp.gta.anim.Walks;
import run.samp.gta.map.GtaMap;
import run.samp.gta.map.Transform;
import run.samp.net.message.Messages;
import run.samp.net.raknet.Bits;

/** Players and actors of the server. */
public final class People {
	private static final int NO_TEAM = 255;
	public static final int WHITE = 0xFFFFFF;

	/** What the renderer takes along with the state of a body. */
	public static final RenderStateDataKey<Acting.Frame> FRAME = RenderStateDataKey.create(() -> "SA-MP animation");
	/** Present when the camera is inside the head. */
	public static final RenderStateDataKey<Boolean> HEADLESS = RenderStateDataKey.create(() -> "SA-MP eyes");
	public static final RenderStateDataKey<Costume> COSTUME = RenderStateDataKey.create(() -> "SA-MP accessories");
	/** Crouching has no clip of its own among the special actions. */
	private static final int DUCK = 1;
	public static final int NO_NAME = Integer.MAX_VALUE;
	/** Colours of the players that the server gives none, by their ids. */
	private static final int[] COLOURS = colours();
	private static final int NAME_LIMIT = 24;
	private static final int OBJECTS = 2000;
	private static final int SURFACES = 4100;
	private static final float SURFACE_REACH = 100;
	private static final int SCORE_BYTES = 10;

	public static final class Person {
		public final int id;
		public String name;
		public int colour = WHITE;
		/** The server draws the name over the head and the dot on the radar only for visible players. */
		public boolean tag = true;
		private int shade = 255;
		/** A bot of the server: it has no name over the head and no line in the list of players. */
		public boolean bot;
		public float health = 100;
		public float armour;
		private int stuff;
		public int score;
		public int ping;
		/** Where a player without a body is on the map: x and y of the game. */
		private float @Nullable [] marker;
		public int skin;
		public int team = NO_TEAM;
		/** Pressed keys of the last movement packet. */
		public int keys;
		/** Number of the vehicle around the player, or -1. */
		public int vehicle = -1;
		public int seat;
		/** A passenger who has leaned out with a weapon. */
		public boolean leaning;
		public @Nullable SampPlayer body;
		/** Row of the screen where the name over the head begins, or {@link #NO_NAME}; texts over the head go above it. */
		public int nameTop = NO_NAME;

		public final Acting acting;
		public final Costume costume;
		public final Canopy canopy;

		private Person(int id, String name, Acting acting, Costume costume, Canopy canopy) {
			this.canopy = canopy;
			this.id = id;
			this.name = name;
			this.acting = acting;
			this.costume = costume;
		}

		/** Shows what the special action puts into the hand or on the back. */
		public void stuff(int action) {
			if (stuff != Acting.stuff(action)) {
				stuff = Acting.stuff(action);
				costume.hold(stuff, Acting.grip(action));
			}
		}

		/** The body goes with everything on it: nothing may pass to the next one. */
		private void strip() {
			hide(body);
			body = null;
			acting.stop();
			costume.clear();
			canopy.clear();
			stuff = 0;
			armour = 0;
			keys = 0;
			vehicle = -1;
			nameTop = NO_NAME;
		}

		private void colour(int rgba) {
			colour = Text.rgb(rgba);
			shade = rgba & 255;
		}

		private float @Nullable [] dot() {
			return shade == 0 ? null : body == null ? marker : new float[] {(float) body.getX(), (float) -body.getZ(), (float) body.getY() + 1};
		}

		/** Colour of the mark on the radar with the transparency that the server gave. */
		public int mark() {
			return shade << 24 | colour & 0xFFFFFF;
		}
	}

	private final Traffic traffic;
	private final Objects objects;
	final Physics physics;
	private final Map<Integer, Person> players = new HashMap<>();
	/** Two bodies of the game touch at this distance, metres. */
	private static final double TOUCH = 0.7;
	private final Map<Integer, Person> actors = new HashMap<>();
	private final GtaMap map;
	private final Animations animations;
	private final Walks walks;
	public boolean cjWalk;
	/** The player of this client, whose body belongs to Minecraft. */
	public Person own;
	public final Footsteps footsteps;
	/** Hears where another player has opened a parachute. */
	public Consumer<Vec3> opened = place -> {
	};
	/** The game mode shows players on the radar. */
	public boolean markers = true;

	public People(GtaMap map, Animations animations, Walks walks, Traffic traffic, Objects objects, Physics physics, String nick) {
		this.map = map;
		this.animations = animations;
		this.walks = walks;
		this.traffic = traffic;
		this.objects = objects;
		this.physics = physics;
		footsteps = new Footsteps(map, physics);
		own = person(-1, nick);
	}

	/** Number of the skin for a portrait, or -1 for a player who has not been seen yet. */
	public int face(Person person) {
		return person != own && person.body == null && person.skin == 0 ? -1 : person.skin;
	}

	/** The walk of the skin, or that of CJ when the server wants it for everybody; see CPed::SetModelIndex. */
	public Walks.Style style(Person person) {
		return cjWalk ? walks.player : walks.of(person.skin);
	}

	public boolean woman(Person person) {
		return walks.woman(person.skin);
	}

	private Person person(int id, String name) {
		Person person = new Person(id, name, new Acting(animations), new Costume(map), new Canopy(map));
		if (id >= 0 && id < COLOURS.length) {
			person.colour(COLOURS[id]);
		}
		return person;
	}

	private static int[] colours() {
		try (InputStream in = People.class.getResourceAsStream("/samp/colours.txt")) {
			return new String(in.readAllBytes(), StandardCharsets.US_ASCII).lines().mapToInt(line -> Integer.parseUnsignedInt(line, 16)).toArray();
		} catch (IOException error) {
			throw new UncheckedIOException(error);
		}
	}

	/** The server has given the number of the own player. */
	public void own(int id) {
		Person known = person(id, own.name);
		known.skin = own.skin;
		own = known;
	}

	/** The one who wears the body, or null for anything else. */
	public @Nullable Person of(Entity entity) {
		if (entity == Minecraft.getInstance().player) {
			return own;
		}
		return entity instanceof SampPlayer body ? body.owner : null;
	}

	public @Nullable Person player(int id) {
		return id == own.id ? own : players.get(id);
	}

	/** Where to draw the player on the radar in game axes, or null. */
	public float @Nullable [] dot(Person person) {
		return markers ? person.dot() : null;
	}

	/** Number of the actor in the way of a look, or 65535. */
	public int actorAlong(Vec3 eye, Vec3 look, double far, double radius) {
		int seen = 0xFFFF;
		double best = far;
		for (Map.Entry<Integer, Person> entry : actors.entrySet()) {
			double at = Gaze.along(eye, look, entry.getValue().body.position().add(0, SampPlayer.CENTRE, 0), radius);
			if (at < best) {
				best = at;
				seen = entry.getKey();
			}
		}
		return seen;
	}

	public Map<Integer, Person> byId() {
		return players;
	}

	/** Metres that somebody can go this way before touching the body of a player or an actor. */
	public double room(Vec3 from, Vec3 way) {
		double room = Double.MAX_VALUE;
		for (Map<Integer, Person> some : List.of(players, actors)) {
			for (Person person : some.values()) {
				if (person.body == null || person.vehicle >= 0) {
					continue;
				}
				Vec3 rest = person.body.position().subtract(from);
				double ahead = rest.dot(way);
				if (ahead > 0 && Math.abs(rest.y) < 1.5 && rest.subtract(way.scale(ahead)).horizontalDistance() < TOUCH) {
					room = Math.min(room, Math.max(0, ahead - TOUCH));
				}
			}
		}
		return room;
	}

	public Map<Integer, Person> actorsById() {
		return actors;
	}

	public Collection<Person> players() {
		return players.values();
	}

	/** False when the message belongs to someone else. */
	public boolean handle(int id, Bits in) {
		switch (id) {
			case 137 -> {
				int index = in.u16();
				int colour = in.u32();
				boolean bot = in.u8() != 0;
				Person person = person(index, in.string8());
				if (person.name.length() > NAME_LIMIT) {
					return true;
				}
				person.bot = bot;
				if (colour != 0) {
					person.colour(colour);
				}
				leave(players.put(index, person));
			}
			case 138 -> {
				Person person = players.remove(in.u16());
				if (person != null) {
					hide(person.body);
				}
			}
			case 11 -> {
				Person person = player(in.u16());
				String name = in.string8();
				if (person != null && name.length() <= NAME_LIMIT && (person == own || in.u8() == 1)) {
					person.name = name;
				}
			}
			case 72 -> {
				Person person = player(in.u16());
				if (person != null) {
					person.colour(in.u32());
				}
			}
			case 32 -> {
				int index = in.u16();
				in.u8();
				int skin = in.u32();
				float[] position = in.vector();
				float angle = in.real();
				int colour = in.u32();
				Person person = players.get(index);
				if (person == null) {
					return true;
				}
				person.skin = skin;
				if (colour != 0) {
					person.colour(colour);
				}
				person.strip();
				person.marker = null;
				person.health = 100;
				show(person, position, angle);
			}
			case 163 -> {
				Person person = players.get(in.u16());
				if (person != null) {
					person.strip();
				}
			}
			case 69 -> {
				Person person = player(in.u16());
				if (person != null) {
					person.team = in.u8();
				}
			}
			case 80 -> {
				Person person = players.get(in.u16());
				if (person != null) {
					person.tag = in.u8() != 0;
				}
			}
			case 153 -> {
				int index = in.u32();
				Person person = player(index);
				if (person != null) {
					person.skin = in.u32();
				}
			}
			case 166 -> {
				Person person = players.get(in.u16());
				if (person != null && person.body != null) {
					person.acting.stop();
					person.body.die();
				}
			}
			case 178 -> {
				Person actor = actors.get(in.u16());
				if (actor != null && in.real() <= 0) {
					actor.body.die();
				}
			}
			case 173 -> {
				Person actor = actors.get(in.u16());
				if (actor != null) {
					actor.acting.command(in);
				}
			}
			case 174 -> {
				Person actor = actors.get(in.u16());
				if (actor != null) {
					actor.acting.stop();
				}
			}
			case 113 -> {
				Person person = player(in.u16());
				if (person != null) {
					person.costume.change(in);
				}
			}
			case 171 -> {
				int index = in.u16();
				int skin = in.u32();
				leave(actors.remove(index));
				Person actor = person(-1, "Actor" + index);
				actor.skin = skin;
				show(actor, in.vector(), in.real());
				actors.put(index, actor);
			}
			case 172 -> leave(actors.remove(in.u16()));
			case 175 -> {
				Person actor = actors.get(in.u16());
				if (actor != null) {
					actor.body.turn(SampPlayer.yaw(in.real()));
				}
			}
			case 176 -> {
				Person actor = actors.get(in.u16());
				if (actor != null) {
					actor.body.place(in.vector());
				}
			}
			case 155 -> {
				for (int left = in.remaining() / 8 / SCORE_BYTES; left > 0; left--) {
					Person person = player(in.u16());
					int score = in.u32();
					int ping = in.u32();
					if (person != null) {
						person.score = score;
						person.ping = ping;
					}
				}
			}
			default -> {
				return false;
			}
		}
		return true;
	}

	/** Places of far players for the radar. */
	private void markers(Bits in) {
		for (int left = in.u32(); left > 0; left--) {
			Person person = players.get(in.u16());
			float[] at = in.bit() ? new float[] {in.i16(), in.i16(), in.i16()} : null;
			if (person != null) {
				person.marker = at;
			}
		}
	}

	/** Movement packets; the packet id has been read. arrived is the moment of the network thread, by the clock of nanoTime. */
	public void sync(int id, Bits in, long arrived) {
		if (id == 208) {
			markers(in);
			return;
		}
		if (id == 209 || id == 210) {
			in.u16();
			traffic.sync(id, in, arrived);
			return;
		}
		if (id != 207 && id != 200 && id != 211 && id != 203) {
			return;
		}
		Person person = players.get(in.u16());
		if (person == null) {
			return;
		}
		switch (id) {
			case 207 -> {
				person.vehicle = -1;
				person.leaning = false;
				if (person.body != null) {
					Messages.Foot foot = Messages.foot(in);
					person.health = foot.health();
					person.armour = foot.armour();
					person.body.foot(foot);
					person.acting.follow(foot.animation(), foot.action() == DUCK ? 0 : foot.action());
					person.costume.arm(foot.weapon());
					person.acting.tilt = Parachute.tilt(foot.rotation());
					if (person.canopy.follow(foot.animation(), animations.name(foot.animation() & 0xFFFF), foot.weapon() & 63)) {
						opened.accept(person.body.position());
					}
					person.keys = foot.keys();
					person.stuff(foot.action());
				}
			}
			case 203 -> {
				in.u8();
				if (person.body != null) {
					person.body.look(in.vector());
				}
			}
			case 200 -> {
				person.vehicle = in.u16();
				person.seat = 0;
				person.leaning = false;
				traffic.driven(person.vehicle, in, arrived);
				Traffic.Vehicle driven = traffic.vehicle(person.vehicle);
				if (driven != null) {
					person.keys = driven.keys();
					person.costume.arm(driven.weapon());
				}
			}
			default -> {
				person.vehicle = in.u16();
				int flags = in.u8();
				person.seat = flags & 63;
				person.leaning = (flags & 64) != 0;
				person.costume.arm(in.u8() & 63);
				person.health = in.u8();
				person.armour = in.u8();
				in.raw(4);
				person.keys = in.u16();
			}
		}
	}

	/** Keeps passengers and drivers on their seats; the vehicles have already moved. */
	public void ride() {
		footsteps.begin();
		players.values().forEach(person -> person.acting.style = style(person));
		actors.values().forEach(person -> person.acting.style = style(person));
		own.acting.style = style(own);
		for (Person person : players.values()) {
			Traffic.Vehicle vehicle = person.vehicle < 0 ? null : traffic.vehicle(person.vehicle);
			if (vehicle != null && person.body != null) {
				person.acting.stop();
				person.canopy.clear();
				person.body.ride(traffic, vehicle, person.seat);
			}
		}
	}

	/** After the entities have moved. */
	public void fasten() {
		for (Person person : players.values()) {
			Traffic.Vehicle vehicle = person.vehicle < 0 ? null : traffic.vehicle(person.vehicle);
			if (vehicle != null && person.body != null) {
				traffic.fasten(person.body, vehicle, person.seat);
			}
		}
	}

	/** The pose of somebody in a vehicle, null on foot and for those who lean out with a weapon. */
	public Acting.@Nullable Frame seated(Person person, float partial) {
		Traffic.Vehicle vehicle = person == own ? traffic.ridden() : person.vehicle < 0 ? null : traffic.vehicle(person.vehicle);
		if (vehicle == null || (person == own ? traffic.leaning() : person.leaning)) {
			return null;
		}
		return traffic.seated(person.acting, vehicle, person == own ? traffic.seat() : person.seat, partial);
	}

	public boolean occupied(Traffic.Vehicle vehicle) {
		return traffic.ridden() == vehicle || players.values().stream().anyMatch(person -> person.vehicle == vehicle.id);
	}

	public boolean occupied(Traffic.Vehicle vehicle, int seat) {
		return players.values().stream().anyMatch(person -> person.vehicle == vehicle.id && person.seat == seat);
	}

	/** The point of a moving surface, or null when nothing carries the player: vehicles have their own numbers, objects start at 2000. */
	@Nullable Vec3 surface(int id, float[] offset) {
		if (id <= 0 || id >= SURFACES || Math.abs(offset[0]) > SURFACE_REACH || Math.abs(offset[1]) > SURFACE_REACH || Math.abs(offset[2]) > SURFACE_REACH) {
			return null;
		}
		if (id < OBJECTS) {
			Traffic.Vehicle vehicle = traffic.vehicle(id);
			return vehicle == null ? null : vehicle.point(offset);
		}
		SampObject object = objects.get(id - OBJECTS);
		if (object == null) {
			return null;
		}
		Transform t = object.placement.transform;
		return new Vec3(t.worldX(offset[0], offset[1], offset[2]), t.worldZ(offset[0], offset[1], offset[2]), -t.worldY(offset[0], offset[1], offset[2]));
	}

	/** Middle of the body of a player for things that hang on it, or null. */
	@Nullable Transform transform(int id, float partial) {
		Person person = player(id);
		AbstractClientPlayer body = person == null ? null : person == own ? Minecraft.getInstance().player : person.body;
		if (body == null) {
			return null;
		}
		Vec3 at = body.getPosition(partial);
		return new Transform().angles(0, 0, 180 - body.getPreciseBodyRotation(partial))
				.position((float) at.x, (float) -at.z, (float) (at.y + SampPlayer.CENTRE));
	}

	private static ClientLevel level() {
		return Minecraft.getInstance().level;
	}

	private void show(Person person, float[] position, float angle) {
		person.body = new SampPlayer(level(), this, person, position, angle);
		level().addEntity(person.body);
	}

	private static void leave(@Nullable Person person) {
		if (person != null) {
			hide(person.body);
		}
	}

	/** Adds what people wear and hold to the frame. */
	public void collect(Collection<SampObject.Custom> visible, float partial, boolean ownVisible, boolean ownHead) {
		for (Person person : players.values()) {
			if (person.body != null) {
				person.costume.collect(visible, person.body, partial, true);
				person.canopy.collect(visible, person.body.isDeadOrDying() ? null : transform(person.id, partial), person.acting.tilt);
			}
		}
		own.canopy.collect(visible, transform(own.id, partial), own.acting.tilt);
		if (ownVisible) {
			own.costume.collect(visible, Minecraft.getInstance().player, partial, ownHead);
		}
	}

	private static void hide(@Nullable SampPlayer body) {
		if (body != null && level() != null) {
			if (body.isDeadOrDying()) {
				body.makePoofParticles();
			}
			level().removeEntity(body.getId(), Entity.RemovalReason.DISCARDED);
		}
	}

	public void clear() {
		own.acting.special(0);
		players.values().forEach(person -> hide(person.body));
		players.clear();
		actors.values().forEach(People::leave);
		actors.clear();
		own.acting.stop();
		own.costume.clear();
		own.canopy.clear();
	}
}
