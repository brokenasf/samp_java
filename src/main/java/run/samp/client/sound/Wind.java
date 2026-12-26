package run.samp.client.sound;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;

import org.jspecify.annotations.Nullable;

import run.samp.client.world.Traffic;
import run.samp.client.world.vehicle.Motion;
import run.samp.gta.vehicle.VehicleModel;

/** Wind around the one who rides: the sound of Minecraft for wings, with its loudness by the speed. */
final class Wind {
	/** What the body of a closed vehicle leaves of it. */
	private static final float CLOSED = 0.35f;
	private static final float FAINT = 0.01f;
	private static final float STEP = 0.05f;

	private static final class Rush extends AbstractTickableSoundInstance {
		private float wanted;

		Rush() {
			super(SoundEvents.ELYTRA_FLYING, SoundSource.PLAYERS, SoundInstance.createUnseededRandom());
			looping = true;
			relative = true;
			attenuation = Attenuation.NONE;
			volume = 0;
		}

		@Override
		public void tick() {
			volume += Math.clamp(wanted - volume, -STEP, STEP);
			pitch = 1 + Math.max(0, volume - 0.8f);
			if (wanted == 0 && volume <= 0) {
				stop();
			}
		}

		float heard() {
			return volume;
		}

		@Override
		public boolean canStartSilent() {
			return true;
		}
	}

	private @Nullable Rush rush;

	/** Loudness at a speed in metres per second, as for wings. */
	static float loudness(double speed, boolean open) {
		double way = speed * Motion.TICK;
		float loud = (float) Math.min(1, way * way / 4) * (open ? 1 : CLOSED);
		return loud < FAINT ? 0 : loud;
	}

	void tick(Traffic.@Nullable Vehicle ridden) {
		float wanted = ridden == null ? 0
				: loudness(ridden.motion().distance() / Motion.TICK, ridden.type.kind.twoWheeled() || ridden.type.kind == VehicleModel.Kind.BOAT);
		if (rush != null && (rush.isStopped() || !Minecraft.getInstance().getSoundManager().isActive(rush))) {
			rush = null;
		}
		if (rush == null && wanted > 0) {
			rush = new Rush();
			Minecraft.getInstance().getSoundManager().play(rush);
		}
		if (rush != null) {
			rush.wanted = wanted;
		}
	}

	/** Test hook. */
	float loudness() {
		return rush == null ? 0 : rush.heard();
	}

	void end() {
		if (rush != null) {
			Minecraft.getInstance().getSoundManager().stop(rush);
			rush = null;
		}
	}
}
