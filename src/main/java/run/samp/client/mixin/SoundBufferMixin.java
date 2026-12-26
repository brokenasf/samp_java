package run.samp.client.mixin;

import java.util.OptionalInt;

import com.mojang.blaze3d.audio.SoundBuffer;

import org.lwjgl.openal.AL10;
import org.lwjgl.openal.AL11;
import org.lwjgl.openal.SOFTLoopPoints;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import run.samp.client.sound.LoopPoint;

@Mixin(SoundBuffer.class)
abstract class SoundBufferMixin implements LoopPoint {
	@Shadow
	private int alBuffer;
	@Shadow
	private boolean hasAlBuffer;
	@Unique
	private int sampworld$loop;

	@Shadow
	public abstract int size();

	@Override
	public void sampworld$loop(int from) {
		sampworld$loop = from;
	}

	/** Samples of the game have a beginning that is heard once; a buffer that no source plays yet can be told so. */
	@Inject(method = "getAlBuffer", at = @At("RETURN"))
	private void sampworld$point(CallbackInfoReturnable<OptionalInt> result) {
		if (sampworld$loop > 0 && hasAlBuffer) {
			if (AL10.alIsExtensionPresent("AL_SOFT_loop_points")) {
				AL11.alBufferiv(alBuffer, SOFTLoopPoints.AL_LOOP_POINTS_SOFT, new int[] {sampworld$loop, size() / 2});
			}
			sampworld$loop = 0;
		}
	}
}
