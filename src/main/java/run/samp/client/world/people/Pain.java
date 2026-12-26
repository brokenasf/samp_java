package run.samp.client.world.people;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.phys.Vec3;

import org.jspecify.annotations.Nullable;

import run.samp.client.sound.Sliders;

/** A hit as Minecraft shows it: the body is red for half a second and cries, and the view of the own player tilts. */
public final class Pain {
	/** Ticks between the cries of somebody who burns. */
	private static final int LASTING = 20;

	private Pain() {
	}

	/** Those who are red already are left alone, or a burst would hold the view at the beginning of the tilt. */
	public static void show(AbstractClientPlayer body, @Nullable Vec3 from) {
		if (body.hurtTime > 0 || body.isDeadOrDying()) {
			return;
		}
		body.animateHurt(from == null ? 0 : (float) Math.toDegrees(Math.atan2(from.z - body.getZ(), from.x - body.getX())) - body.getYRot());
		var random = body.getRandom();
		((ClientLevel) body.level()).playLocalSound(body.getX(), body.getY(), body.getZ(), SoundEvents.PLAYER_HURT, Sliders.PEOPLE, 1,
				(random.nextFloat() - random.nextFloat()) * 0.2f + 1, false);
	}

	/** For harm in every tick, which would never let the view rest. */
	public static void last(AbstractClientPlayer body) {
		if (body.tickCount % LASTING == 0) {
			show(body, null);
		}
	}
}
