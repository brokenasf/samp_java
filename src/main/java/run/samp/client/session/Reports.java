package run.samp.client.session;

import java.util.Arrays;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Util;
import net.minecraft.world.phys.Vec3;

import run.samp.client.world.People;
import run.samp.client.world.SampPlayer;
import run.samp.client.world.Traffic;
import run.samp.client.world.combat.Combat;
import run.samp.client.world.people.OwnPlayer;
import run.samp.net.message.Messages;
import run.samp.net.raknet.Bits;
import run.samp.net.raknet.Link;

/** What the client tells the server about its own player every tick. */
final class Reports {
	private static final int IDLE_TICKS = 10;
	private static final int REPORT_TICKS = 20;
	private static final long TICK = 50;
	private static final int SPRINT = 8;
	private static final int JUMP = 32;
	private static final int FIRE = 4;
	/** How often the aim is reported: rarely at rest and often in a fight, in ticks. */
	private static final int FIGHT_TICKS = 2;
	private static final int FIGHT_KEYS = 0x84;
	private static final int CROUCH = 2;
	private static final int WALK = 1024;
	private static final int HANDBRAKE = 128;
	private static final int STICK = 128;

	private final Minecraft client = Minecraft.getInstance();
	private final Link link;
	private int idle;
	private int reportIn;
	private int aimIn;
	private byte[] last = {};
	/** Milliseconds between the movement packets, set by the server. */
	private int footRate = 30;
	private int carRate = 30;
	private long sent;

	Reports(Link link) {
		this.link = link;
	}

	void rules(Messages.Init init) {
		footRate = init.footRate();
		carRate = init.carRate();
	}

	static int axis(KeyMapping positive, KeyMapping negative) {
		return (positive.isDown() ? 1 : 0) - (negative.isDown() ? 1 : 0);
	}

	private int leftRight() {
		return axis(client.options.keyRight, client.options.keyLeft) * STICK;
	}

	/** Walking, or sitting in a vehicle. */
	void playing(LocalPlayer player, Traffic traffic, People.Person own, OwnPlayer body, Combat combat, float health, float armour, int money) {
		if (--reportIn <= 0) {
			reportIn = REPORT_TICKS;
			link.report(new Bits().u8(205).u32(money).u32(body.drunk()));
		}
		move(player, traffic, own, body, combat, health, armour);
		// The original sends the aim right after the movement.
		boolean fights = (combat.keys() & FIGHT_KEYS) != 0 && traffic.ridden() == null || combat.leaning();
		if (--aimIn <= 0 || fights && aimIn > FIGHT_TICKS) {
			aimIn = fights ? FIGHT_TICKS : REPORT_TICKS;
			aim(combat);
		}
	}

	/** The driver who dies sends the last state of the vehicle before the message about the death. */
	void lost(Traffic traffic, People.Person own, float armour) {
		link.sync(traffic.driverSync(leftRight(), 0, 0, 0, whole(armour), own.costume.weapon()));
	}

	/** The original drops the fraction. */
	private static int whole(float value) {
		return Math.clamp((int) value, 0, 255);
	}

	private void move(LocalPlayer player, Traffic traffic, People.Person own, OwnPlayer body, Combat combat, float health, float armour) {
		int life = whole(health);
		int shield = whole(armour);
		// The original leaves out the packets that would come faster than the server wants.
		long now = Util.getMillis();
		if (traffic.ridden() != null) {
			if (now - sent + TICK / 2 < carRate) {
				return;
			}
			sent = now;
			int keys = (client.options.keyUp.isDown() ? SPRINT : 0) | (client.options.keyDown.isDown() ? JUMP : 0)
					| (client.options.keyJump.isDown() ? HANDBRAKE : 0) | (Keys.horn() ? CROUCH : 0) | Keys.extra(true) | combat.keys();
			int upDown = axis(client.options.keyDown, client.options.keyUp) * STICK;
			Bits packet = traffic.seat() == 0 ? traffic.driverSync(leftRight(), 0, keys, life, shield, own.costume.weapon() | Keys.answer())
					: traffic.passengerSync(player.position(), life, shield, own.costume.weapon() | Keys.answer(), leftRight(), upDown, keys);
			byte[] bytes = packet.bytes();
			// The original is silent as long as nothing changes.
			if (!Arrays.equals(bytes, last)) {
				last = bytes;
				link.sync(packet);
			}
			return;
		}
		if (now - sent + TICK / 2 < footRate) {
			return;
		}
		sent = now;
		// The keys count also while a clip holds the player: servers end their animations by them. The original sprints with the space bar,
		// and their hints name it.
		boolean sprint = client.options.keySprint.isDown() || own.acting.busy() && client.options.keyJump.isDown();
		int keys = (sprint ? SPRINT : 0) | (client.options.keyJump.isDown() ? JUMP : 0)
				| combat.keys() | (player.isShiftKeyDown() ? CROUCH : 0) | (Keys.walking() ? WALK : 0) | Keys.extra(false);
		double half = Math.toRadians(180 - player.getYRot()) / 2;
		Bits packet = Messages.foot(new Messages.Foot(leftRight(), axis(client.options.keyDown, client.options.keyUp) * STICK, keys,
				new float[] {(float) player.getX(), (float) -player.getZ(), (float) (player.getY() + SampPlayer.CENTRE)},
				new float[] {(float) Math.cos(half), 0, 0, (float) -Math.sin(half)}, life, shield, own.costume.weapon() | Keys.answer(),
				body.action(player.isShiftKeyDown()), body.velocity(), body.surface(), body.offset(), own.acting.packed()));
		byte[] bytes = packet.bytes();
		if (Arrays.equals(bytes, last) && ++idle < IDLE_TICKS) {
			return;
		}
		idle = 0;
		last = bytes;
		link.sync(packet);
	}

	/** The real camera: its mode, direction and place, the pitch of the weapon, the zoom and the state of the weapon. */
	private void aim(Combat combat) {
		Combat.Look look = combat.look();
		Vec3 front = Vec3.directionFromRotation(look.pitch(), look.yaw());
		link.sync(new Bits().u8(203).u8(combat.cameraMode()).f32((float) front.x).f32((float) -front.z).f32((float) front.y)
				.f32((float) look.eye().x).f32((float) -look.eye().z).f32((float) look.eye().y).f32(combat.aimHeight()).u8(combat.zoomAndWeapon())
				.u8((client.getWindow().getWidth() * 255 / Math.max(1, client.getWindow().getHeight())) & 255));
	}

	/** The original client reports the place of the camera, by which servers stream the world. */
	void spectating(LocalPlayer player) {
		if (++idle < 2) {
			return;
		}
		idle = 0;
		int keys = (client.options.keySprint.isDown() ? SPRINT : 0) | (client.options.keyJump.isDown() ? JUMP : 0)
				| (client.options.keyAttack.isDown() ? FIRE : 0) | (client.options.keyShift.isDown() ? CROUCH : 0);
		link.sync(new Bits().u8(212).u16(leftRight()).u16(axis(client.options.keyDown, client.options.keyUp) * STICK).u16(keys)
				.f32((float) player.getX()).f32((float) -player.getZ()).f32((float) player.getY()));
	}
}
