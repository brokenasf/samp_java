package run.samp.client.mixin;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.WeatherEffectRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.Heightmap;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import run.samp.client.Samp;
import run.samp.client.render.Atmosphere;

/** Rain falls although the empty level has a dry biome, and stops at the roofs and bridges of the game. */
@Mixin(WeatherEffectRenderer.class)
abstract class WeatherEffectRendererMixin {
	@Redirect(method = "extractRenderState", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/multiplayer/ClientLevel;getHeight(Lnet/minecraft/world/level/levelgen/Heightmap$Types;II)I"))
	private int sampworld$roof(ClientLevel level, Heightmap.Types kind, int x, int z) {
		int own = level.getHeight(kind, x, z);
		return Samp.session() == null || !Atmosphere.on() ? own : Math.max(own, Samp.session().cover(x, z));
	}

	@Redirect(method = "extractRenderState", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/multiplayer/ClientLevel;getPrecipitationAt(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/biome/Biome$Precipitation;"))
	private Biome.Precipitation sampworld$rain(ClientLevel level, BlockPos place) {
		if (Samp.session() == null) {
			return level.getPrecipitationAt(place);
		}
		return Samp.session().sky().indoors() ? Biome.Precipitation.NONE : Biome.Precipitation.RAIN;
	}
}
