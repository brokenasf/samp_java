package run.samp.gta.vehicle;

import org.joml.Vector3d;
import org.jspecify.annotations.Nullable;

/** When a blow throws the rider of a bike or a quad off: DamageKnockOffRider, 0x6B5A10. The skill of the rider is taken as nothing. */
public final class Saddle {
	private static final int SANCHEZ = 468;
	public static final int QUAD = 471;
	/** 0x8594DC and, for a player, 0x858F34. */
	private static final double PLAYER = 800 * 0.75;
	private static final double THROWS = 75;
	/** A player who turns faster than this, 0x871348, in radians for a step, or rolls back so many times faster than the reverse gear goes, 0x859028. */
	private static final double WHIRL = 0.3;
	private static final double BACKWARDS = 3.5;
	/** CalcForcesAndAnims, 0x4B012A: part of the blow that the rider takes along, and the leap for 70 kilograms. */
	private static final double KEEPS = 0.3;
	private static final double KEEPS_BMX = 0.2;
	private static final double LEAP = 3 / 70.0;
	private static final double LEAP_MORE = 2 / 70.0;
	private static final double LEAP_BMX_MORE = 3 / 70.0;

	/** side: of the blow in the axes of the bike, null when the rider has lost hold without one; speed: of the rider for a step, in the world. */
	public record Toss(@Nullable Vector3d side, Vector3d speed) {
	}

	private Saddle() {
	}

	/** After a step: null while the rider keeps the saddle. */
	public static @Nullable Toss after(Chassis bike, Body.@Nullable Blow blow, int model, boolean bicycle) {
		if (blow != null && force(bike, blow, model) > THROWS) {
			Vector3d way = bike.whole(blow.side());
			double push = (bicycle ? KEEPS_BMX : KEEPS) * blow.force() / bike.mass;
			return new Toss(blow.side(), new Vector3d(bike.velocity).add(way.x * push, way.y * push, leap(bicycle)));
		}
		boolean back = bike.wheels() > 0 && bike.velocity.dot(bike.nose) < BACKWARDS * bike.bottom();
		if (bike.spin.length() > WHIRL || back || bike.fallen()) {
			return new Toss(null, new Vector3d(bike.velocity).add(0, 0, leap(bicycle)));
		}
		return null;
	}

	private static double leap(boolean bicycle) {
		return LEAP + Math.random() * (bicycle ? LEAP_BMX_MORE : LEAP_MORE);
	}

	private static double force(Chassis bike, Body.Blow blow, int model) {
		double fell = blow.force() / bike.mass * PLAYER;
		// The side is where the thing is, the normal of the original looks from there.
		double across = Math.abs(blow.side().x);
		double along = Math.abs(blow.side().y);
		double over = -blow.side().z;
		double front = 0.6;
		if (along > 0.85) {
			double climb = -bike.whole(blow.side()).z;
			climb = climb < 0.85 ? 0 : climb;
			front = 7 * climb * climb + 0.6;
		}
		if (bike.over.z < 0) {
			front = 5;
		}
		double below = 0.05;
		double above = 1.5;
		if (model == SANCHEZ || model == QUAD) {
			front *= 0.65;
			below *= 0.75;
			above *= model == QUAD ? 2 : 1;
		}
		return fell <= 10 ? 0 : fell * (along * front + Math.max(0, over) * below + across * 0.45 - Math.min(0, over) * above);
	}
}
