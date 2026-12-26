package run.samp.client.world.people;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;

import org.jspecify.annotations.Nullable;

import run.samp.client.ui.Words;
import run.samp.client.world.Acting;
import run.samp.client.world.SampPlayer;
import run.samp.gta.map.GtaMap;
import run.samp.gta.map.GtaMap.Placement;
import run.samp.gta.map.Transform;

/**
 * Machines with drinks and snacks. SA-MP runs the script of the game, vending_machine.scm, for seven models: its main.scm gives them to it at
 * 0xC329. Only machines of the map have it, 0x59EAC0: not those that a server has removed, and not the objects of a server. The stands with
 * fast food have lost their script, junkfud.scm: nothing starts it.
 */
public final class Vending {
	/** What the script does to the player. */
	public interface Host {
		int money();

		void spend(int sum);

		void sound(int number);

		void feed(int health, int most);
	}

	/** Models and whether they sell snacks; the others sell drinks. */
	private static final Map<Integer, Boolean> MACHINES = Map.of(1302, false, 1209, false, 1977, true, 1775, false, 1776, true, 956, true, 955, false);
	private static final String LIBRARY = "vending";
	/** The box around the place in front of a machine, metres. */
	private static final double WIDE = 0.6;
	private static final double TALL = 1;
	/** Metres in a tick of the way to the exact place. */
	private static final double SLIDE = 0.4 / 20;
	/** Ticks after a meal before the machine takes the next coin. */
	private static final int PAUSE = 30;
	private static final int DRINK = 42600;
	private static final int SNACK = 42601;
	private static final int REFUSAL = 1053;
	private static final int HEALTH = 30;
	private static final int MOST = 100;
	private static final int REMINDER = 20;

	private final List<Placement> machines = new ArrayList<>();
	private final Host host;
	private @Nullable Placement near;
	/** Clips that are still to come, or null when nobody eats. */
	private @Nullable List<String> clips;
	private Vec3 place = Vec3.ZERO;
	private int wait;
	private int ticks;

	public Vending(GtaMap map, Host host) {
		this.host = host;
		for (Placement placement : map.placements) {
			if (MACHINES.containsKey(placement.model.id())) {
				machines.add(placement);
			}
		}
	}

	/** The player is held by the clips. */
	public boolean busy() {
		return clips != null;
	}

	/** The key of the vehicle doors belongs to the machine. */
	public boolean waits() {
		return near != null || busy();
	}

	private static Vec3 before(Placement machine, float x, float y, float z) {
		Transform t = machine.transform;
		return new Vec3(t.worldX(x, y, z), t.worldZ(x, y, z), -t.worldY(x, y, z));
	}

	/** Test hook: a machine with drinks outside and the place of the feet in front of it. */
	public @Nullable Vec3 any() {
		return machines.stream().filter(machine -> machine.inside(0) && !machine.removed && !MACHINES.get(machine.model.id())).findFirst().map(machine -> before(machine, 0, -1, 0)).orElse(null);
	}

	/** The key has been pressed at the machine. */
	public void press(LocalPlayer player, OwnPlayer body, Acting acting) {
		if (near == null || busy() || !player.onGround() || !acting.quiet()) {
			return;
		}
		if (host.money() <= 0) {
			host.sound(REFUSAL);
			return;
		}
		boolean snack = MACHINES.get(near.model.id());
		Transform t = near.transform;
		place = before(near, 0.2f, -1, 0);
		body.turned(SampPlayer.yaw((float) Math.toDegrees(Math.atan2(-t.m[3], t.m[4]))));
		acting.task(LIBRARY, "vend_use", 4, false, false, false, true, -1);
		clips = new ArrayList<>(snack ? List.of("vend_eat_p") : List.of("vend_use_pt2", "vend_drink2_p"));
		ticks = length(acting, "vend_use");
		host.spend(1);
		host.sound(snack ? SNACK : DRINK);
	}

	private static int length(Acting acting, String clip) {
		return Math.max(1, Math.round(acting.animations().find(LIBRARY, clip).duration * 20));
	}

	/** The way of this tick: along the ground to the place in front of the machine. */
	public Vec3 way(LocalPlayer player) {
		Vec3 left = place.subtract(player.position()).horizontal();
		return left.length() > SLIDE ? left.normalize().scale(SLIDE) : left;
	}

	/** Every tick; free: the player walks and nothing holds them. */
	public void tick(LocalPlayer player, Acting acting, boolean free, int area) {
		wait = Math.max(0, wait - 1);
		if (clips != null) {
			// Clips that the server has ended feed as well.
			if (--ticks > 0 && !acting.quiet()) {
				return;
			}
			if (!clips.isEmpty() && !acting.quiet()) {
				String next = clips.removeFirst();
				acting.task(LIBRARY, next, 4, false, false, false, false, -1);
				ticks = length(acting, next);
				return;
			}
			clips = null;
			near = null;
			wait = PAUSE;
			host.feed(HEALTH, MOST);
			return;
		}
		Placement last = near;
		near = null;
		if (free && wait == 0) {
			for (Placement machine : machines) {
				Vec3 way = before(machine, 0, -1, 0.5f).subtract(player.position()).subtract(0, SampPlayer.CENTRE, 0);
				if (!machine.removed && machine.inside(area) && Math.abs(way.x) < WIDE && Math.abs(way.z) < WIDE && Math.abs(way.y) < TALL) {
					near = machine;
				}
			}
		}
		if (near != null && (near != last || player.tickCount % REMINDER == 0)) {
			Minecraft client = Minecraft.getInstance();
			String key = client.options.keySwapOffhand.getTranslatedKeyMessage().getString();
			client.gui.hud.setOverlayMessage(Component.literal(Words.of(MACHINES.get(near.model.id()) ? "vending.snack" : "vending.drink", key)), false);
		}
	}

	/** Something else has happened to the player. */
	public void cancel() {
		clips = null;
		near = null;
	}
}
