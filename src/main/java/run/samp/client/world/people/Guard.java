package run.samp.client.world.people;

import net.minecraft.world.phys.Vec3;

import run.samp.client.world.SampPlayer;
import run.samp.client.world.combat.Stance;

/**
 * The fight stance of the own player, CTaskSimpleFight and CTaskSimplePlayerOnFoot::PlayerControlFighter, 0x687530: it begins with a blow on
 * the spot or with a block and lasts two seconds after the last of them.
 */
final class Guard {
	/** Metres per second of the clips FightSH_*: 1.85 in two thirds of a second ahead and back, 1.8 to the sides. */
	private static final double AHEAD = 1.85 * 1.5;
	private static final double ASIDE = 1.8 * 1.5;
	private static final int LASTS = 2 * SampPlayer.TICKS;

	private boolean active;
	private boolean struck;
	private int idle;
	private Gait gait = Gait.GUARD;

	boolean active() {
		return active;
	}

	Gait gait() {
		return gait;
	}

	void stop() {
		active = false;
	}

	/**
	 * One tick.
	 *
	 * @param able   on the feet, upright and with nothing else to do
	 * @param slow   not running
	 * @param target the key of the aim is held: the body steps back and aside instead of turning away
	 * @param block  the keys of the block
	 * @param ahead  1 forward and -1 back
	 * @param right  1 to the right and -1 to the left
	 */
	void tick(Stance stance, boolean able, boolean slow, boolean sprint, boolean target, boolean block, int ahead, int right) {
		boolean strikes = stance.strikes();
		boolean fresh = strikes && !struck;
		struck = strikes;
		able &= stance.cold();
		boolean blocks = able && block && !strikes;
		stance.block(blocks);
		if (!able) {
			active = false;
			return;
		}
		active |= fresh && slow || blocks;
		if (!active) {
			return;
		}
		boolean moves = ahead != 0 || right != 0;
		idle = strikes || blocks || target && moves ? 0 : idle + 1;
		if (!strikes && (sprint || idle >= LASTS || !blocks && !target && ahead < 0)) {
			active = false;
			return;
		}
		gait = blocks ? Gait.BLOCK : strikes || !moves ? Gait.GUARD
				: ahead > 0 ? Gait.SHUFFLE_AHEAD : ahead < 0 ? Gait.SHUFFLE_BACK : right < 0 ? Gait.SHUFFLE_LEFT : Gait.SHUFFLE_RIGHT;
	}

	/** Metres per second into the direction of the keys; the clips share the way between them by their weights, 0x61CA6C. */
	double speed(Vec3 keys) {
		if (!gait.shuffles()) {
			return 0;
		}
		double x = Math.abs(keys.x);
		double z = Math.abs(keys.z);
		return Math.hypot(x * ASIDE, z * AHEAD) / (x + z);
	}
}
