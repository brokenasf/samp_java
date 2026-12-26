package run.samp.client.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.MusicManager;

import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import run.samp.client.sound.MenuMusic;

@Mixin(MusicManager.class)
abstract class MusicManagerMixin {
	@Shadow
	@Final
	private Minecraft minecraft;
	@Shadow
	private @Nullable SoundInstance currentMusic;

	@Shadow
	public abstract void stopPlaying();

	@Inject(method = "tick", at = @At("HEAD"), cancellable = true)
	private void sampworld$theme(CallbackInfo callback) {
		if (MenuMusic.tick(minecraft)) {
			if (currentMusic != null) {
				stopPlaying();
			}
			callback.cancel();
		}
	}
}
