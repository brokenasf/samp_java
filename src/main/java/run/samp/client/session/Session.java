package run.samp.client.session;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.renderpearl.api.commands.RenderPass;

import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.PlayerSkin;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.phys.Vec3;

import org.jspecify.annotations.Nullable;

import run.samp.client.Samp;
import run.samp.client.render.Atmosphere;
import run.samp.client.render.Eyes;
import run.samp.client.render.MapRenderer;
import run.samp.client.render.Weather;
import run.samp.client.sound.Sounds;
import run.samp.client.sound.VehicleSounds;
import run.samp.client.ui.LoadingArt;
import run.samp.client.ui.Notice;
import run.samp.client.ui.Overlay;
import run.samp.client.ui.Text;
import run.samp.client.ui.Words;
import run.samp.client.ui.hud.DeathVeil;
import run.samp.client.ui.hud.Hud;
import run.samp.client.ui.edit.Editor;
import run.samp.client.ui.hud.MapScreen;
import run.samp.client.ui.textdraw.Textdraws;
import run.samp.client.world.Ambience;
import run.samp.client.world.Cover;
import run.samp.client.world.Doors;
import run.samp.client.world.Objects;
import run.samp.client.world.People;
import run.samp.client.world.Physics;
import run.samp.client.world.Pickups;
import run.samp.client.world.SampObject;
import run.samp.client.world.SampPlayer;
import run.samp.client.world.Skins;
import run.samp.client.world.Traffic;
import run.samp.client.world.Works;
import run.samp.client.world.combat.Combat;
import run.samp.client.world.props.Props;
import run.samp.client.world.tuning.Sprays;
import run.samp.client.world.tuning.Tuning;
import run.samp.client.world.people.Gaze;
import run.samp.client.world.people.OwnPlayer;
import run.samp.client.world.people.Parachute;
import run.samp.client.world.people.Vending;
import run.samp.client.world.people.Thrown;
import run.samp.client.world.people.Pain;
import run.samp.gta.anim.Animations;
import run.samp.gta.anim.Walks;
import run.samp.gta.map.GtaMap;
import run.samp.gta.model.Sprites;
import run.samp.gta.vehicle.Saddle;
import run.samp.net.message.HudMessages;
import run.samp.net.message.Messages;
import run.samp.net.raknet.Bits;
import run.samp.net.raknet.Link;

/** State of one SA-MP connection. Everything except the network callbacks runs on the client thread. */
public final class Session implements Link.Listener, Combat.Host, AutoCloseable {
	private static final int VERSION = 4057;
	private static final String REVISION = "0.3.7-R5";
	private static final int GREY = 0xA9C4E4;
	private static final int NOBODY = 0xFFFF;
	private static final int BULLET = 206;
	private static final int MAP_MARK = 119;
	/** Reasons of damage and death, and the part of the body, by the numbers of the protocol. */
	private static final int UNKNOWN = 255;
	private static final int FALL = 54;
	private static final int TORSO = 3;
	private static final int DEATH_TICKS = 60;
	private static final int FALLEN = 20;
	private static final double SPECTATE_DISTANCE = 5;
	private static final double CLASS_DISTANCE = 4;
	private static final float CLASS_PITCH = 10;
	/** Where the original client looks while there is nobody to spectate. */
	private static final ServerCamera.View NOWHERE = ServerCamera.View.towards(ServerCamera.point(50, 50, 50), ServerCamera.point(60, 60, 50));
	private static final double WALK_DISTANCE = 3.6;
	/** Over the right shoulder while aiming. */
	private static final double AIM_DISTANCE = 1.9;
	private static final double AIM_SIDE = 0.45;
	private static final float CHASE_PITCH = 8;
	/** The head turns so far to the side and so much in a tick; it looks ahead when the camera is farther behind. */
	private static final float NECK = 70;
	private static final float NECK_BEHIND = 120;
	private static final float NECK_STEP = 12;
	private static final double GAME_GRAVITY = 0.008;
	/** Metres per tick, every tick. */
	private static final double GRAVITY = 0.05;
	private static final int CHECK_CLOCK = 0x48;

	private enum Stage {
		JOINING, SELECTING, SPAWNING, PLAYING, DEAD
	}

	private final Minecraft client = Minecraft.getInstance();
	private final GtaMap map;
	private final InetSocketAddress server;
	private final String nick;
	private final String password;
	private final String key;
	private final Queue<Runnable> events = new ConcurrentLinkedQueue<>();
	private final Physics physics;
	private final Objects objects;
	private final People people;
	private final OwnPlayer body;
	private final Gaze gaze;
	private final Pickups pickups;
	private final Skins skins;
	private final Traffic traffic;
	private final Boarding boarding;
	private final Thrown thrown;
	private final Parachute parachute;
	private final Vending vending;
	private final Props props;
	private final Combat combat;
	private final Sounds sounds;
	private final VehicleSounds engines;
	private final Tuning tuning;
	private final Doors doors;
	private final Sprays sprays;
	private final Works works;
	private final List<SampObject.Custom> visible = new ArrayList<>();
	private @Nullable MapRenderer renderer;
	private final Cover cover;
	private final Ambience ambience;
	private @Nullable Link link;
	private @Nullable Reports reports;
	/** The server has let the player in at least once. */
	private boolean entered;
	private Stage stage = Stage.JOINING;
	private Messages.@Nullable Spawn spawn;
	private int classes;
	private int selected;
	private final Sprites sprites;
	private final ServerCamera camera = new ServerCamera();
	private @Nullable Overlay overlay;
	/** The class is requested once every time the selection opens. */
	private boolean browsing;
	/** The server moved the player during the class selection. */
	private boolean placed;
	/** The server has accepted a class, so the next death ends with a spawn. */
	private boolean permitted;
	/** The server wants the class selection after the next death. */
	private boolean reselect;
	private int deathTicks;
	/** Why and by whom the player has died. */
	private Combat.Death fate = new Combat.Death(UNKNOWN, NOBODY);
	private boolean spectating;
	/** Player or vehicle to spectate, or -1. */
	private int watchedPlayer = -1;
	private int watchedVehicle = -1;
	private boolean controllable = true;
	private int area;
	private int hour = 12;
	private final Weather sky;
	private int minute;
	private double gravity = GRAVITY;
	/** Yaw of the ridden vehicle at the last tick. */
	private float course;
	/** How far the head of the seated player is turned from the way the vehicle points. */
	private float neck;
	private float health = 100;
	private float armour;
	private int money;
	private Vec3 anchor = new Vec3(2495.3, 12.5, 1687.0);
	private boolean closed;

	public Session(GtaMap map, InetSocketAddress server, String nick, String password, String key) {
		this.password = password;
		this.map = map;
		this.server = server;
		this.nick = nick;
		this.key = key;
		sky = new Weather(map.root);
		physics = new Physics(map);
		pickups = new Pickups(map);
		skins = new Skins(map.root);
		cover = new Cover(physics);
		ambience = new Ambience(cover, sky);
		traffic = new Traffic(map, physics);
		boarding = new Boarding(traffic);
		objects = new Objects(map, physics);
		props = new Props(map, physics, objects, traffic);
		traffic.props(props);
		thrown = new Thrown(physics);
		try {
			sprites = new Sprites(map);
			Animations animations = new Animations(map.root);
			sounds = new Sounds(map.root, line -> show(Component.literal(line)));
			engines = new VehicleSounds(map, traffic, physics);
			people = new People(map, animations, new Walks(map.root, animations), traffic, objects, physics, nick);
			combat = new Combat(map, animations, physics, objects, people, traffic, props, this);
			body = new OwnPlayer(people, traffic, objects, physics);
			parachute = new Parachute(people, physics, traffic, combat, sounds::play);
			people.opened = place -> sounds.near(1039, place);
			vending = new Vending(map, new Meal());
			gaze = new Gaze(people, traffic, objects, physics);
			tuning = new Tuning(map, traffic, new Shopping());
			sprays = new Sprays(map, traffic, new Shopping());
			works = new Works(map, physics, objects);
			doors = new Doors(map, physics, objects, people, traffic);
		} catch (IOException error) {
			throw new java.io.UncheckedIOException(error);
		}
		traffic.occupants(people::occupied);
	}

	// ---------- network thread ----------

	@Override
	public void connected(int token) {
		int challenge = token ^ VERSION;
		link.rpc(25, new Bits().u32(VERSION).u8(1).string8(nick).u32(challenge).string8(key).string8(REVISION).u32(challenge));
		events.add(() -> Notice.show(Notice.Kind.CONNECTION, Words.of("notice.connected"), Words.of("notice.joining")));
	}

	@Override
	public void rpc(int id, Bits body) {
		events.add(() -> guarded("rpc " + id, () -> handle(id, body)));
	}

	@Override
	public void packet(int id, Bits body) {
		long arrived = System.nanoTime();
		events.add(() -> guarded("packet " + id, () -> {
			int kind = body.u8();
			if (kind == BULLET) {
				combat.bullet(body);
			} else {
				people.sync(kind, body, arrived);
			}
		}));
	}

	@Override
	public void closed(String key, String detail) {
		String reason = Words.of(key, detail);
		events.add(() -> {
			if (!closed) {
				Samp.LOG.info("{}: {}", server, reason);
				boolean lost = entered;
				ChatComponent chat = client.gui.hud.getChat();
				ChatComponent.State lines = chat.storeState();
				client.disconnectFromWorld(Component.literal(reason));
				if (lost) {
					Notice.show(Notice.Kind.LOST, Words.of("notice.lost"), reason);
				}
				// The end of the world has emptied the chat, but the last lines often tell the reason of a kick.
				chat.restoreState(lines);
				notice(server.getHostString() + ":" + server.getPort() + ": " + reason);
				Samp.fail(new JoinMultiplayerScreen(new TitleScreen()), reason);
			}
		});
	}

	private static void guarded(String what, Runnable action) {
		try {
			action.run();
		} catch (Bits.WireException malformed) {
			Samp.LOG.warn("Malformed {}: {}", what, malformed.getMessage());
		}
	}

	// ---------- frame ----------

	public void prepare(CameraRenderState camera) {
		if (overlay == null) {
			return;
		}
		if (renderer == null) {
			renderer = new MapRenderer(map, sky);
		}
		sky.area(area, camera.pos.y);
		sky.update(minute);
		visible.clear();
		float partial = client.getDeltaTracker().getGameTimeDeltaPartialTick(true);
		traffic.collect(visible, partial, hour < 7 || hour >= 20);
		objects.collect(visible, renderer, traffic, people, partial);
		doors.frame(partial);
		props.collect(visible, renderer, partial);
		works.collect(visible, partial);
		pickups.collect(visible, partial);
		people.collect(visible, partial, (!camera.isFirstPerson || view(1) != null) && bodyVisible(), !embodied());
		if (camera.isFirstPerson && view(1) == null) {
			combat.collect(visible, camera);
		} else {
			combat.rest();
		}
		overlay.prepare(camera);
		renderer.prepare(camera, visible, overlay.hud().markers(), area, hour);
	}

	public void draw(RenderPass pass) {
		if (renderer != null) {
			renderer.draw(pass);
		}
	}

	public void drawBlended(RenderTarget target) {
		if (renderer != null) {
			renderer.drawBlended(target);
		}
	}

	/** The finished picture, before the interface. */
	public void grade(RenderTarget target) {
		if (renderer != null) {
			renderer.atmosphere().grade(target);
		}
	}

	public Weather sky() {
		return sky;
	}

	/** Test hook: every requested model is in video memory. */
	public boolean settled() {
		return renderer != null && renderer.settled() && overlay != null && overlay.settled();
	}

	/** Triangles of the map in memory: smooth ones and those of cubes. */
	public String triangles() {
		return java.util.Arrays.toString(renderer.triangles());
	}

	public void draw(GuiGraphicsExtractor graphics) {
		if (!entered && LoadingArt.wanted()) {
			// The empty world behind is covered until the server has answered.
			LoadingArt.draw(graphics, 1, -1, null);
			return;
		}
		if (mourning()) {
			DeathVeil.draw(graphics, people.player(fate.killer()), fate.reason());
		}
		if (overlay != null) {
			overlay.draw(graphics, bare() || client.player == null ? null : new Hud.Status(health, armour, body.breath(), money, hour, minute, combat));
		}
	}

	/** The own player is dead and waits for the next life. */
	public boolean mourning() {
		return stage == Stage.DEAD && !spectating;
	}

	/** Test hook. */
	public Pickups pickups() {
		return pickups;
	}

	/** The game hides its own indicators behind menus of the server and while the player has no body. */
	public boolean bare() {
		return stage != Stage.PLAYING || spectating || overlay != null && overlay.selecting();
	}

	private float sunk;
	private long sinking;

	/** The camera when it is not in the eyes of the player, otherwise null. */
	public ServerCamera.@Nullable View view(float partial) {
		LocalPlayer player = client.player;
		if (player == null || client.level == null) {
			return null;
		}
		Vec3 eye = player.getEyePosition(partial);
		ServerCamera.View edit = overlay == null ? null : overlay.editor().view(eye);
		if (edit != null) {
			return outside(edit, eye);
		}
		ServerCamera.View view = camera.view(eye, player.getYRot(), player.getXRot());
		if (view != null) {
			return view;
		}
		Traffic.Vehicle own = traffic.ridden();
		if (embodied()) {
			float turned = own == null ? 0 : Mth.wrapDegrees(own.yaw(partial) - course);
			return new ServerCamera.View(Eyes.place(player, partial), player.getViewYRot(partial) + turned, player.getViewXRot(partial));
		}
		if (own != null) {
			// Minecraft's own camera behind the player would turn with the vehicle only once in a tick.
			boolean front = client.options.getCameraType().isMirrored();
			Vec3 middle = own.centre(partial).add(0, own.height(), 0);
			float turned = Mth.wrapDegrees(own.yaw(partial) - course) + (front ? 180 : 0);
			return outside(ServerCamera.View.behind(middle, player.getYRot() + turned, player.getViewXRot(partial) + CHASE_PITCH, own.back()), middle);
		}
		if (own == null && stage == Stage.PLAYING && !spectating && !client.options.getCameraType().isFirstPerson()) {
			if (combat.scoped()) {
				return new ServerCamera.View(eye, player.getViewYRot(partial), player.getViewXRot(partial));
			}
			if (combat.aiming()) {
				Vec3 shoulder = eye.add(Vec3.directionFromRotation(0, player.getViewYRot(partial) + 90).scale(AIM_SIDE));
				return outside(ServerCamera.View.behind(shoulder, player.getViewYRot(partial), player.getViewXRot(partial), AIM_DISTANCE), eye);
			}
			boolean front = client.options.getCameraType().isMirrored();
			float yaw = player.getViewYRot(partial) + (front ? 180 : 0);
			float pitch = player.getViewXRot(partial) * (front ? -1 : 1);
			return outside(ServerCamera.View.behind(eye, yaw, pitch, WALK_DISTANCE), eye);
		}
		if (spectating) {
			People.Person person = people.player(watchedPlayer);
			Traffic.Vehicle vehicle = traffic.vehicle(watchedVehicle);
			Vec3 point = person != null && person.body != null ? person.body.getEyePosition(partial)
					: vehicle != null ? traffic.seat(vehicle, 0).add(0, SampPlayer.CENTRE, 0) : null;
			return point == null ? NOWHERE : ServerCamera.View.behind(point, player.getYRot(), player.getXRot(), SPECTATE_DISTANCE);
		}
		return stage == Stage.PLAYING || stage == Stage.JOINING ? null
				: ServerCamera.View.behind(eye, player.getYRot(), CLASS_PITCH, CLASS_DISTANCE);
	}

	/** From the eyes the player sees the own body while it sits in a vehicle or plays a clip of the whole body; the head itself is not drawn then. */
	public boolean embodied() {
		return stage == Stage.PLAYING && !spectating && !combat.scoped() && client.options.getCameraType().isFirstPerson() && client.player.deathTime == 0
				&& (riding() || people.own.acting.busy());
	}

	/** How far the own eyes are below their usual place while the player crouches, metres. */
	public float sunk(float partial) {
		LocalPlayer player = client.player;
		long now = System.nanoTime();
		float wanted = player == null || !player.isShiftKeyDown() || stage != Stage.PLAYING || riding() ? 0
				: Math.clamp((float) (player.getEyePosition(partial).y - Eyes.place(player, partial).y), 0f, 0.9f);
		sunk += (wanted - sunk) * (1 - (float) Math.exp(-(now - sinking) / 0.07e9));
		sinking = now;
		return sunk;
	}

	/** Brings the camera closer when a wall of the game is in the way. */
	private ServerCamera.View outside(ServerCamera.View view, Vec3 point) {
		double free = physics.view(point, view.position());
		return free >= 1 ? view : new ServerCamera.View(point.lerp(view.position(), free * 0.92), view.yaw(), view.pitch());
	}

	/** Whether a camera away from the eyes shows the player. */
	public boolean bodyVisible() {
		return !spectating && !combat.scoped() && client.player.deathTime < FALLEN;
	}

	/** Height at which rain ends over a column of blocks. */
	public int cover(int x, int z) {
		return cover.height(x, z, client.gameRenderer.mainCamera().position().y);
	}

	public GtaMap map() {
		return map;
	}

	public Sounds sounds() {
		return sounds;
	}

	/** Test hook. */
	public VehicleSounds engines() {
		return engines;
	}

	public Doors doors() {
		return doors;
	}

	public Works works() {
		return works;
	}

	public Tuning tuning() {
		return tuning;
	}

	public Combat combat() {
		return combat;
	}

	/** Test hook. */
	public Parachute parachute() {
		return parachute;
	}

	/** Test hook. */
	public Vending vending() {
		return vending;
	}

	/** Highest floor below a point given in Minecraft axes. */
	public double floor(double x, double z, double from) {
		return physics.floor(x, z, from);
	}

	/** Test hook: name in data/surfinfo.dat of the ground near the height, empty without any. */
	public String ground(double x, double z, double y) {
		int surface = physics.surface(x, z, y);
		return surface < 0 ? "" : map().surfaces.get(surface);
	}

	/** Test hook. */
	public Editor editor() {
		return overlay.editor();
	}

	public int visibleObjects() {
		return renderer == null ? 0 : renderer.visibleObjects();
	}

	// ---------- movement ----------

	/** Replaces block collision for the player; null leaves the vanilla result. */
	public @Nullable Vec3 collide(Entity entity, Vec3 movement) {
		if (entity instanceof ServerPlayer) {
			// The private level has no blocks; vanilla would scan every position along a teleport.
			return movement;
		}
		if (entity != client.player) {
			return null;
		}
		LocalPlayer player = client.player;
		if (thrown.active()) {
			return thrown.way(player);
		}
		if (parachute.flying()) {
			return parachute.way(player, body, controllable);
		}
		if (vending.busy()) {
			return physics.move(player.position(), player.getBbHeight(), vending.way(player), true);
		}
		if (boarding.rolling()) {
			return boarding.roll(player, physics);
		}
		if (boarding.held()) {
			return boarding.way(player);
		}
		if (frozen()) {
			return Vec3.ZERO;
		}
		doors.push(player.position(), player.getBbHeight(), movement);
		return body.collide(player, movement.add(works.ride(player)));
	}

	public Traffic traffic() {
		return traffic;
	}

	public Props props() {
		return props;
	}

	/** How far the camera is from the eyes of somebody who climbs. */
	public Vec3 lift() {
		return body.lift();
	}

	/** Test hook. */
	public OwnPlayer body() {
		return body;
	}

	/** The player has been thrown off a bike and is not on their feet yet. */
	public boolean thrown() {
		return thrown.active();
	}

	public float health() {
		return health;
	}

	/** Part of the way between two points of the game that is free of walls. */
	public double free(float x0, float y0, float z0, float x1, float y1, float z1) {
		return physics.sight(new Vec3(x0, z0, -y0), new Vec3(x1, z1, -y1));
	}

	public People people() {
		return people;
	}

	public People.@Nullable Person person(Entity entity) {
		return people.of(entity);
	}

	/** Null while the skin is being painted. */
	public @Nullable PlayerSkin skin(Entity entity) {
		People.Person person = people.of(entity);
		return person == null ? null : skins.get(person.skin);
	}

	public boolean riding() {
		return traffic.ridden() != null;
	}

	public boolean isLocal(Entity entity) {
		return entity == client.player;
	}

	private boolean frozen() {
		return stage != Stage.PLAYING || spectating || !controllable || traffic.ridden() != null || boarding.held() || thrown.active()
				|| parachute.flying() || vending.busy();
	}

	/** The original ends clips, falls and the way to a vehicle by placing the ped where it stands: CPed::Teleport. */
	private void halt() {
		if (traffic.ridden() != null) {
			return;
		}
		boarding.cancel();
		thrown.cancel(people.own.acting);
		body.flush();
	}

	private void teleport(Vec3 feet) {
		if (boarding.climbing()) {
			// A server that moves the player at once would leave them in the clip of the car door.
			people.own.acting.stop();
		}
		boarding.cancel();
		thrown.cancel(people.own.acting);
		parachute.cancel();
		vending.cancel();
		body.placed(feet);
		anchor = feet;
		LocalPlayer player = client.player;
		if (player != null) {
			player.setPos(feet);
			player.setOldPosAndRot();
			player.setDeltaMovement(Vec3.ZERO);
			player.fallDistance = 0;
		}
	}

	/** Before the entities move: vehicles first, then everyone who sits in them. */
	public void startTick() {
		LocalPlayer player = client.player;
		if (player == null) {
			return;
		}
		Keys.apply(client);
		body.restrain(client.options);
		Keys.note(client.options);
		if (body.hands()) {
			combat.holster();
		}
		boolean alive = stage == Stage.PLAYING && !spectating;
		combat.control(player, alive && controllable && !boarding.held() && !thrown.active() && !parachute.flying() && !vending.busy() && !body.climbs(),
				alive, Keys.extra(traffic.ridden() != null), Keys.horn());
		while (client.options.keySwapOffhand.consumeClick()) {
			if (parachute.flying()) {
				parachute.cut(player, body);
			} else if (alive && vending.waits() && !body.climbs()) {
				if (controllable) {
					vending.press(player, body, people.own.acting);
				}
			} else if (!body.cancel()) {
				board(player, false);
			}
		}
		while (Samp.MAP.consumeClick()) {
			openMap(null);
		}
		while (Samp.PASSENGER.consumeClick()) {
			board(player, true);
		}
		if (boarding.tick(client, player, people.own.acting)) {
			course = traffic.ridden().yaw();
			player.setYRot(course);
		}
		physics.wet = sky.wet();
		traffic.tick();
		ambience.tick();
		if (controllable) {
			traffic.drive(Reports.axis(client.options.keyUp, client.options.keyDown), client.options.keyUp.isDown() && client.options.keyDown.isDown(),
					Reports.axis(client.options.keyRight, client.options.keyLeft),
					client.options.keyJump.isDown(),
					traffic.flying() ? client.options.keyShift.isDown() : Keys.horn(), Keys.look(), Keys.lean(), boarding.leaving());
			traffic.gear(Keys.gear());
			traffic.arm(Keys.arm());
		}
		Saddle.Toss toss = traffic.toss();
		if (toss != null && alive) {
			Traffic.Vehicle bike = traffic.ridden();
			boarding.cancel();
			traffic.unseat();
			people.own.acting.stop();
			body.placed(player.position());
			thrown.begin(player, people.own.acting, toss, bike.yaw());
		}
		Traffic.Vehicle own = traffic.ridden();
		if (own != null) {
			player.setPos(traffic.seat(own, traffic.seat()));
			// The camera turns together with the vehicle, and the mouse looks around it.
			float yaw = own.yaw();
			player.setYRot(player.getYRot() + Mth.wrapDegrees(yaw - course));
			course = yaw;
			player.setYBodyRot(combat.leaning() ? player.getYRot() : yaw);
		}
		if (own != null && traffic.jacked()) {
			teleport(traffic.leave());
			own = null;
			overlay.message("~r~Car Jacked~w~!", 1000, 5);
		}
		if (own != null && boarding.left(own)) {
			Vec3 beside = boarding.beside(people.own.acting, own);
			Vec3 side = traffic.leave();
			teleport(beside == null ? side : beside);
			Vec3 fall = boarding.out(people.own.acting, own);
			if (fall != null) {
				body.push(player, fall);
			}
			own = null;
		}
		SampPlayer.shrink(player, own, traffic.seat());
		player.getAttribute(Attributes.GRAVITY).setBaseValue(gravity);
		if (own != null) {
			player.setSprinting(false);
		}
		people.ride();
		body.before(player, !frozen(), Keys.walking(), boarding.held() || thrown.active());
		combat.slow(player);
	}

	/** Null until the world of the session is there. */
	public @Nullable Overlay overlay() {
		return overlay;
	}

	/** Opens the map of the game over a menu, or on its own when there is none. */
	public void openMap(@Nullable Screen parent) {
		client.gui.setScreen(new MapScreen(overlay.hud(), this, parent));
	}

	/** Tells the server about a mark put on the map. */
	public void marked(float x, float y) {
		double floor = physics.floor(x, -y, 1000);
		link.rpc(MAP_MARK, new Bits().f32(x).f32(y).f32((Double.isNaN(floor) ? 0 : (float) floor) + 2));
	}

	/** Gets into the nearest vehicle or out of the current one. */
	private void board(LocalPlayer player, boolean passenger) {
		if (stage != Stage.PLAYING || spectating || !controllable || thrown.active() || parachute.flying() || vending.busy()) {
			return;
		}
		if (boarding.walking()) {
			return; // A second press does not stop somebody who is already on the way.
		}
		if (!boarding.idle()) {
			boarding.cancel();
			people.own.acting.stop();
			return;
		}
		Traffic.Vehicle own = traffic.ridden();
		if (own != null) {
			boarding.leave();
			parachute.leave();
			traffic.open(own, traffic.seat());
			link.rpc(154, new Bits().u16(own.id));
			return;
		}
		Traffic.Vehicle near = traffic.nearest(player.position());
		if (near == null) {
			return;
		}
		int seat = passenger ? 1 : 0;
		if (seat >= Traffic.seats(near)) {
			return;
		}
		boolean taken = !passenger && people.occupied(near, seat);
		while (passenger && people.occupied(near, seat)) {
			if (++seat >= Traffic.seats(near)) {
				return;
			}
		}
		link.rpc(26, new Bits().u16(near.id).u8(passenger ? 1 : 0));
		boarding.enter(near, seat, taken);
	}

	public void tick() {
		LocalPlayer player = client.player;
		if (player == null || client.level == null) {
			if (link != null && client.level == null) {
				Samp.end();
			}
			return;
		}
		if (link == null) {
			if (client.gui.screen() instanceof LevelLoadingScreen) {
				return; // Vanilla waits for the chunks around the place where the player has appeared.
			}
			start(player);
		}
		for (Runnable event = events.poll(); event != null; event = events.poll()) {
			event.run();
			// The server may have closed the connection just now, and the player is gone with the level.
			if (closed || client.player != player) {
				return;
			}
		}
		if (frozen()) {
			player.setDeltaMovement(Vec3.ZERO);
			if (spectating) {
				player.setPos(view(1).position());
			} else if (stage != Stage.PLAYING) {
				player.setPos(anchor);
			}
		}
		if (traffic.ridden() != null) {
			traffic.fasten(player, traffic.ridden(), traffic.seat());
			look(player);
		}
		people.fasten();
		hurt(body.after(player, !frozen()));
		if (body.crashed() && stage == Stage.PLAYING && health > 0) {
			thrown.crash(player, people.own.acting, body.heading());
		}
		hurt(thrown.tick(player, people.own.acting));
		parachute.ride();
		hurt(parachute.tick(player, body, !frozen()));
		if (parachute.crushed() && stage == Stage.PLAYING) {
			health = 0;
			die(FALL, NOBODY);
		}
		vending.tick(player, people.own.acting, !frozen() && !body.flies(), area);
		if (stage == Stage.PLAYING && !spectating && area == 0
				&& (traffic.ridden() == null ? body.confine(player) : traffic.seat() == 0 && body.confine(traffic.ridden()))) {
			overlay.message("Stay within the ~r~world boundries", 1000, 5);
		}
		if (mourning() && --deathTicks <= 0) {
			revive();
		}
		// Minecraft lays a dead body down by this number, and then it goes up in smoke.
		player.deathTime = mourning() ? Math.min(player.deathTime + 1, FALLEN + 1) : 0;
		if (player.deathTime == FALLEN) {
			player.makePoofParticles();
		}
		if (!selecting()) {
			browsing = false;
		} else if (!browsing && !overlay.asking()) {
			browsing = true;
			requestClass(selected);
		}
		tuning.tick();
		sprays.tick();
		works.tick(player, area);
		doors.tick(spectating ? null : player);
		props.tick(player.position());
		combat.tick(player);
		engines.tick();
		overlay.tick();
		if (spectating && stage != Stage.JOINING) {
			reports.spectating(player, combat);
		} else if (stage == Stage.PLAYING) {
			Bits target = gaze.tick(player.getEyePosition(), player.getLookAngle());
			if (target != null) {
				link.rpc(168, target);
			}
			reports.playing(player, traffic, people.own, body, combat, health, armour, money, boarding.action(), boarding.walking());
			if (traffic.ridden() == null) {
				pickups.touch(player.position(), index -> link.rpc(131, new Bits().u32(index)));
			}
		}
		if (stage != Stage.JOINING && traffic.report(link, player.position()) && stage == Stage.PLAYING) {
			health = 0;
			die(UNKNOWN, NOBODY);
		}
	}

	/** The head of a seated player follows the view as far as a neck goes; Minecraft would turn it to the camera anew in every tick. */
	private void look(LocalPlayer player) {
		float aside = Mth.wrapDegrees(player.getYRot() - player.yBodyRot);
		float wanted = combat.leaning() ? aside : Math.abs(aside) > NECK_BEHIND ? 0 : Math.clamp(aside, -NECK, NECK);
		player.yHeadRotO = player.yBodyRotO + neck;
		neck = combat.leaning() ? wanted : neck + Math.clamp(wanted - neck, -NECK_STEP, NECK_STEP);
		player.yHeadRot = player.yBodyRot + neck;
	}

	private void start(LocalPlayer player) {
		overlay = new Overlay(this, map, sprites, people, traffic, physics, skins);
		teleport(anchor);
		player.getAbilities().invulnerable = true;
		IntegratedServer host = client.getSingleplayerServer();
		if (host != null) {
			host.execute(() -> {
				GameRules rules = host.getGameRules();
				rules.set(GameRules.ADVANCE_TIME, false, host);
				rules.set(GameRules.ADVANCE_WEATHER, false, host);
				rules.set(GameRules.FALL_DAMAGE, false, host);
				rules.set(GameRules.SPAWN_MOBS, false, host);
			});
		}
		time(hour);
		try {
			link = new Link(server, password, this);
			reports = new Reports(link);
			link.start();
			Notice.show(Notice.Kind.CONNECTION, Words.of("notice.connecting"), server.getHostString() + ":" + server.getPort());
		} catch (IOException error) {
			closed("link.error", String.valueOf(error.getMessage()));
		}
	}

	/** Damage without an attacker, by a fall. */
	private void hurt(float damage) {
		if (damage <= 0 || stage != Stage.PLAYING) {
			return;
		}
		// Armour does not help against falls.
		link.rpc(115, new Bits().bit(true).u16(NOBODY).f32(damage).u32(FALL).u32(TORSO));
		combat.fallen();
		Pain.show(client.player, null);
		health = Math.max(0, health - damage);
		if (health <= 0) {
			die(FALL, NOBODY);
		}
	}

	// ---------- actions of the user ----------

	/** Sends a chat line or a command; false keeps it from Minecraft. */
	public boolean say(String text) {
		String effects = Atmosphere.command(text);
		if (effects != null) {
			if (effects.endsWith("usage")) {
				show(Component.translatable(effects));
			} else {
				Notice.show(Notice.Kind.PICTURE, I18n.get(effects), "");
			}
			return false;
		}
		String answer = sky.command(text);
		if (answer != null) {
			weather();
			clock();
			if (answer.equals(Words.of("weather.usage")) || answer.equals(Words.of("hour.usage"))) {
				show(Component.literal(answer));
			} else {
				Notice.show(Notice.Kind.SKY, answer, "");
			}
			return false;
		}
		if (text.equals("/q") || text.equals("/quit")) {
			client.disconnectFromWorld(Component.literal(Words.of("left")));
		} else if (link != null && stage != Stage.JOINING) {
			String line = text.length() > 128 ? text.substring(0, 128) : text;
			if (line.startsWith("/")) {
				link.rpc(50, new Bits().string32(line));
			} else {
				link.rpc(101, new Bits().string8(line));
			}
		}
		return false;
	}

	@Override
	public void send(int id, Bits body) {
		link.rpc(id, body);
	}

	@Override
	public void bullet(Bits body) {
		link.bullet(body);
	}

	@Override
	public void report(Bits body) {
		link.report(body);
	}

	@Override
	public void wound(float damage) {
		float shield = Math.min(armour, damage);
		armour -= shield;
		health -= damage - shield;
		if (health <= 0 && stage == Stage.PLAYING && !spectating) {
			health = 0;
			die(combat.death().reason(), combat.death().killer());
		}
	}

	@Override
	public Combat.Look look() {
		LocalPlayer player = client.player;
		ServerCamera.View view = view(1);
		return view == null ? new Combat.Look(player.getEyePosition(), player.getYRot(), player.getXRot())
				: new Combat.Look(view.position(), view.yaw(), view.pitch());
	}

	public void transmit(int id, Bits body) {
		link.rpc(id, body);
	}

	public int selectedClass() {
		return selected;
	}

	public boolean selecting() {
		return (stage == Stage.SELECTING || stage == Stage.SPAWNING) && !spectating;
	}

	/** The game mode has started. */
	public boolean joined() {
		return stage != Stage.JOINING;
	}

	public void requestClass(int index) {
		selected = Math.floorMod(index, Math.max(1, classes));
		link.rpc(128, new Bits().u32(selected));
	}

	/** Place and angles of an object of the server, 24 bytes. */
	public byte[] placement(int object) {
		return objects.placement(object);
	}

	public Objects objects() {
		return objects;
	}

	public void requestSpawn() {
		if (selecting()) {
			stage = Stage.SPAWNING;
			link.rpc(129, new Bits());
		}
	}

	// ---------- messages ----------

	private void notice(String text) {
		show(Component.literal(text).withColor(GREY));
	}

	private void show(Component text) {
		client.gui.hud.getChat().addClientSystemMessage(text);
	}

	private void enter() {
		if (spawn == null) {
			return;
		}
		stage = Stage.PLAYING;
		controllable = true;
		people.own.acting.stop();
		body.spawned();
		camera.clear();
		health = 100;
		armour = 0;
		combat.spawn(spawn.weapons(), spawn.ammo());
		teleport(SampPlayer.feet(spawn.position()));
		client.player.setYRot(SampPlayer.yaw(spawn.angle()));
		link.rpc(52, new Bits());
	}

	private void area(int value) {
		area = value;
		physics.area(area);
		doors.area(area);
		props.area(area);
		traffic.area(area);
		link.rpc(118, new Bits().u8(area));
	}

	/** What the tuning shops do with the player. */
	private final class Shopping implements Tuning.Host {
		@Override
		public void send(int id, Bits body) {
			link.rpc(id, body);
		}

		@Override
		public int money() {
			return money;
		}

		@Override
		public void spend(int sum) {
			money -= sum;
		}

		@Override
		public boolean playing() {
			return stage == Stage.PLAYING && !spectating;
		}

		@Override
		public float[] position() {
			LocalPlayer player = client.player;
			return new float[] {(float) player.getX(), (float) -player.getZ(), (float) player.getY()};
		}

		@Override
		public void freeze(boolean on) {
			controllable = !on;
		}

		@Override
		public void area(int area) {
			Session.this.area(area);
		}

		@Override
		public void camera(float @Nullable [] view) {
			camera.clear();
			if (view != null) {
				camera.place(Arrays.copyOf(view, 3));
				camera.look(Arrays.copyOfRange(view, 3, 6));
			}
		}

		@Override
		public void sound(int number) {
			sounds.play(number);
		}

		@Override
		public void say(String text) {
			client.gui.hud.setOverlayMessage(Component.literal(text), false);
		}
	}

	/** What the machines with drinks do with the player. */
	private final class Meal implements Vending.Host {
		@Override
		public int money() {
			return money;
		}

		@Override
		public void spend(int sum) {
			money -= sum;
		}

		@Override
		public void sound(int number) {
			sounds.play(number);
		}

		/** SET_CHAR_HEALTH, 0x47E977, never leaves more than the most, even if there was more before. */
		@Override
		public void feed(int more, int most) {
			health = Math.min((int) health + more, most);
		}
	}

	private void gravity(float value) {
		gravity = Math.clamp(value / GAME_GRAVITY * GRAVITY, -0.2, 0.4);
	}

	/** Drops of rain; the colours of every kind are applied by the sky itself. */
	private void weather() {
		String name = sky.rain() ? "rain" : "clear";
		IntegratedServer host = client.getSingleplayerServer();
		if (host != null) {
			host.execute(() -> host.getCommands().performPrefixedCommand(host.createCommandSourceStack().withSuppressedOutput(), "weather " + name));
		}
	}

	private void time(int value) {
		sky.serverHour(value);
		clock();
	}

	private void clock() {
		hour = sky.hour();
		IntegratedServer host = client.getSingleplayerServer();
		if (host != null) {
			int ticks = (hour * 1000 + 18000) % 24000;
			host.execute(() -> host.getCommands().performPrefixedCommand(host.createCommandSourceStack().withSuppressedOutput(), "time set " + ticks));
		}
	}

	private void handle(int id, Bits in) {
		LocalPlayer player = client.player;
		switch (id) {
			case 139 -> {
				Messages.Init init = Messages.init(in);
				people.own(init.player());
				if (!entered) {
					client.options.setCameraType(CameraType.THIRD_PERSON_BACK);
				}
				entered = true;
				combat.begin(init.player(), init.compensation(), init.friendlyFire() != 0);
				traffic.manual(init.manualVehicles());
				classes = init.classes();
				time(init.hour());
				sky.server(init.weather());
				weather();
				gravity(init.gravity());
				people.markers = init.markers() != 0;
				overlay.rules(init);
				reports.rules(init);
				people.cjWalk = init.cjWalk();
				Notice.show(Notice.Kind.CONNECTION, Words.of("notice.server"), init.name());
				select();
			}
			case 130 -> {
				int why = in.u8();
				closed(why >= 1 && why <= 4 ? "refused." + why : "refused", nick);
			}
			case 128 -> {
				if (in.u8() != 0) {
					spawn = Messages.spawn(in);
					people.own.skin = spawn.skin();
					permitted = true;
					if (selecting() && !placed) {
						anchor = SampPlayer.feet(spawn.position());
						face(player, spawn.angle());
					}
				}
			}
			case 68 -> {
				spawn = Messages.spawn(in);
				people.own.skin = spawn.skin();
			}
			case 129 -> {
				int permission = in.u8();
				boolean waiting = stage == Stage.SPAWNING;
				if (waiting) {
					stage = Stage.SELECTING;
				}
				if (permission == 2 || permission != 0 && waiting) {
					enter();
				}
			}
			case 124 -> {
				boolean on = in.u32() != 0;
				boolean ended = spectating && !on;
				spectating = on;
				watchedPlayer = -1;
				watchedVehicle = -1;
				if (on) {
					traffic.leave();
					parachute.cancel();
					vending.cancel();
				} else if (reselect) {
					spawn = null;
					select();
				} else if (ended) {
					enter();
				}
			}
			case 126 -> {
				camera.clear();
				watchedPlayer = in.u16();
				watchedVehicle = -1;
			}
			case 127 -> {
				camera.clear();
				watchedPlayer = -1;
				watchedVehicle = in.u16();
			}
			case 74 -> reselect = true;
			case 71 -> {
				if (traffic.ridden() != null) {
					traffic.open(traffic.ridden(), traffic.seat());
					boarding.leave();
				}
			}
			case 70 -> {
				thrown.cancel(people.own.acting);
				parachute.cancel();
				vending.cancel();
				traffic.handle(id, in);
				if (traffic.ridden() != null) {
					course = traffic.ridden().yaw();
					player.setYRot(course);
				}
			}
			case 157 -> camera.place(in.vector());
			case 158 -> camera.look(in.vector());
			case 162 -> camera.clear();
			case 82 -> camera.move(HudMessages.motion(in));
			case 81 -> {
				SampObject object = objects.get(in.u16());
				if (object != null) {
					camera.attach(object);
				}
			}
			case 40 -> {
				stage = Stage.JOINING;
				spectating = false;
				reselect = false;
				selected = 0;
				reset();
				Notice.show(Notice.Kind.CONNECTION, Words.of("notice.restarting"), Words.of("notice.wait"));
			}
			case 12, 13 -> {
				float[] position = in.vector();
				if (id == 13) {
					double floor = physics.floor(position[0], -position[1], position[2]);
					position[2] = Double.isNaN(floor) ? position[2] : (float) floor + 1.5f;
				}
				traffic.leave();
				teleport(SampPlayer.feet(position));
				body.flush();
				placed = true;
			}
			case 19 -> face(player, in.real());
			case 86 -> {
				People.Person person = people.player(in.u16());
				if (person == people.own && !boarding.leaving() && traffic.ridden() == null) {
					boarding.cancel();
					body.replaced();
				}
				if (person != null) {
					person.acting.command(in);
				}
			}
			case 87 -> {
				People.Person person = people.player(in.u16());
				if (person == people.own) {
					halt();
				} else if (person != null) {
					person.acting.stop();
				}
			}
			case 90 -> {
				float[] v = in.vector();
				body.push(player, new Vec3(v[0], v[2], -v[1]).scale(SampPlayer.WIRE_SPEED));
			}
			case 15 -> {
				controllable = in.u8() != 0;
				if (controllable) {
					halt();
				}
			}
			case 14 -> {
				health = in.f32();
				if (health <= 0 && stage == Stage.PLAYING) {
					if (spectating) {
						// The original spawns the watcher and lets him die at once.
						spectating = false;
						if (!reselect) {
							enter();
						}
						health = 0;
					}
					die(combat.death().reason(), combat.death().killer());
				}
			}
			case 66 -> armour = in.f32();
			case 18 -> money += in.u32();
			case 20 -> money = 0;
			case 156 -> area(in.u8());
			case 94 -> {
				minute = 0;
				time(in.u8() % 24);
			}
			case 29 -> {
				int value = in.u8() % 24;
				minute = in.u8() % 60;
				time(value);
			}
			case 146 -> gravity(in.real());
			case 170 -> gaze.want(in.bit());
			case 152 -> {
				sky.server(in.u8());
				weather();
			}
			case 93 -> {
				int colour = Text.rgb(in.u32());
				show(Text.parse(Textdraws.named(in.string32()), colour));
			}
			case 101 -> {
				People.Person person = people.player(in.u16());
				String text = in.string8();
				MutableComponent line = person == null ? Component.empty() : Component.literal(person.name + ": ").withColor(person.colour);
				show(line.append(Text.parse(text, People.WHITE)));
			}
			case 103 -> {
				// The other questions ask for the memory of the original client, which does not exist here.
				if (in.u8() == CHECK_CLOCK) {
					link.rpc(103, new Bits().u8(CHECK_CLOCK).u32((int) (System.nanoTime() / 1_000_000)).u8(0));
				}
			}
			default -> {
				if (!sounds.handle(id, in) && !overlay.handle(id, in) && !combat.handle(id, in) && !body.handle(id, in) && !people.handle(id, in) && !objects.handle(id, in)
						&& !pickups.handle(id, in) && !traffic.handle(id, in)) {
					Samp.LOG.debug("RPC {} is not supported, {} bits", id, in.bits());
				}
			}
		}
	}

	private void face(LocalPlayer player, float angle) {
		player.setYRot(SampPlayer.yaw(angle));
		player.setYHeadRot(player.getYRot());
		player.setYBodyRot(player.getYRot());
		body.turned(player.getYRot());
	}

	/** Opens the class selection. */
	private void select() {
		stage = Stage.SELECTING;
		permitted = false;
		placed = false;
		browsing = false;
	}

	private void die(int reason, int killer) {
		if (traffic.ridden() != null && traffic.seat() == 0) {
			reports.lost(traffic, people.own, armour);
		}
		traffic.leave();
		thrown.cancel(people.own.acting);
		parachute.cancel();
		vending.cancel();
		link.rpc(53, new Bits().u8(reason).u16(killer));
		body.sober();
		controllable = true;
		anchor = client.player.position();
		stage = Stage.DEAD;
		deathTicks = DEATH_TICKS;
		fate = new Combat.Death(reason, killer);
		if (reselect) {
			spawn = null;
		}
	}

	private void revive() {
		health = 100;
		if (permitted && !reselect && spawn != null) {
			enter();
		} else {
			reselect = false;
			select();
		}
	}

	/** Clears everything that belongs to the current game mode. */
	private void reset() {
		people.clear();
		doors.clear();
		props.clear();
		objects.clear();
		pickups.clear();
		tuning.reset();
		sprays.reset();
		works.clear();
		traffic.clear();
		body.clear();
		gaze.want(false);
		boarding.cancel();
		parachute.cancel();
		vending.cancel();
		combat.clear();
		sounds.clear();
		engines.clear();
		if (overlay != null) {
			overlay.clear();
		}
		camera.clear();
		watchedPlayer = -1;
		watchedVehicle = -1;
		spawn = null;
		permitted = false;
		controllable = true;
	}

	@Override
	public void close() {
		closed = true;
		if (link != null) {
			link.close();
		}
		reset();
		if (renderer != null) {
			renderer.close();
			renderer = null;
		}
		skins.close();
		if (overlay != null) {
			overlay.close();
			overlay = null;
		}
	}
}
