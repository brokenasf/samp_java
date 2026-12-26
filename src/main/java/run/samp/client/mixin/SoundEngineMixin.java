package run.samp.client.mixin;

import java.util.List;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.sounds.SoundBufferLibrary;
import net.minecraft.client.sounds.SoundEngine;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import run.samp.client.sound.MenuMusic;

/** Minecraft starts its sound at the end of the first loading; the theme of the game is heard during it, so the device opens earlier. */
@Mixin(SoundEngine.class)
abstract class SoundEngineMixin {
	@Shadow
	private boolean loaded;
	@Shadow
	@Final
	private SoundBufferLibrary soundBuffers;
	@Shadow
	@Final
	private List<Sound> preloadQueue;
	/** The first loading is still going on. */
	@Unique
	private boolean sampworld$first = true;
	@Unique
	private boolean sampworld$early;

	@Shadow
	private void loadLibrary() {
	}

	@Inject(method = "tick", at = @At("HEAD"))
	private void sampworld$early(boolean paused, CallbackInfo callback) {
		if (sampworld$first && MenuMusic.ready()) {
			sampworld$first = false;
			loadLibrary();
			sampworld$early = loaded;
		}
	}

	/** The end of the first loading keeps the open device, and the music with it. */
	@WrapOperation(method = "reload", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/sounds/SoundEngine;destroy()V"))
	private void sampworld$keep(SoundEngine engine, Operation<Void> original) {
		sampworld$first = false;
		if (sampworld$early) {
			sampworld$early = false;
			soundBuffers.preload(preloadQueue).thenRun(preloadQueue::clear);
		} else {
			original.call(engine);
		}
	}
}
