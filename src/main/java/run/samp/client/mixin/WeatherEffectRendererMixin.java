package run.samp.client.mixin;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.WeatherEffectRenderer;
import net.minecraft.world.level.levelgen.Heightmap;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import run.samp.client.Samp;
import run.samp.client.render.Atmosphere;

/** Rain stops at the roofs and bridges of the game. */
@Mixin(WeatherEffectRenderer.class)
abstract class WeatherEffectRendererMixin {
	@Redirect(method = "extractRenderState", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/multiplayer/ClientLevel;getHeight(Lnet/minecraft/world/level/levelgen/Heightmap$Types;II)I"))
	private int sampworld$roof(ClientLevel level, Heightmap.Types kind, int x, int z) {
		int own = level.getHeight(kind, x, z);
		return Samp.session() == null || !Atmosphere.on() ? own : Math.max(own, Samp.session().cover(x, z));
	}
}
