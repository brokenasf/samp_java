package run.samp.client.mixin;

import java.util.Map;
import java.util.concurrent.CompletableFuture;

import com.mojang.blaze3d.audio.SoundBuffer;

import net.minecraft.client.sounds.SoundBufferLibrary;
import net.minecraft.resources.Identifier;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import run.samp.client.sound.Samples;

@Mixin(SoundBufferLibrary.class)
abstract class SoundBufferLibraryMixin {
	@Shadow
	@Final
	private Map<Identifier, CompletableFuture<SoundBuffer>> cache;

	/** Samples of the installed game lie beside those of the resource packs and leave the memory with them. */
	@Inject(method = "getCompleteBuffer", at = @At("HEAD"))
	private void sampworld$sample(Identifier location, CallbackInfoReturnable<CompletableFuture<SoundBuffer>> result) {
		if (!cache.containsKey(location)) {
			CompletableFuture<SoundBuffer> own = Samples.buffer(location);
			if (own != null) {
				cache.put(location, own);
			}
		}
	}
}
