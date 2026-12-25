package run.samp.client.world;

import net.minecraft.client.Minecraft;
import net.minecraft.client.particle.Particle;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ParticleStatus;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import run.samp.client.render.Atmosphere;
import run.samp.client.render.Weather;

/** Particles of Minecraft around the player that belong to the weather: drops on the ground and flying sand. */
public final class Ambience {
	private static final int DROPS = 30;
	private static final int GRAINS = 14;
	private static final double NEAR = 12;
	/** The wind of the sandstorm, blocks in a tick; the shader drives its clouds the same way. */
	private static final double WIND_X = 0.68;
	private static final double WIND_Z = 0.51;

	private final Minecraft client = Minecraft.getInstance();
	private final Cover cover;
	private final Weather weather;

	public Ambience(Cover cover, Weather weather) {
		this.cover = cover;
		this.weather = weather;
	}

	public void tick() {
		if (client.level == null || !Atmosphere.on() || weather.indoors()) {
			return;
		}
		Vec3 eye = client.gameRenderer.mainCamera().position();
		var random = client.level.getRandom();
		if (weather.rain()) {
			for (int i = 0; i < DROPS; i++) {
				// Close to the middle of a column, where its height is known: otherwise drops come through the walls.
				int column = (int) Math.floor(eye.x + (random.nextDouble() - 0.5) * 2 * NEAR);
				int row = (int) Math.floor(eye.z + (random.nextDouble() - 0.5) * 2 * NEAR);
				double x = column + 0.3 + random.nextDouble() * 0.4;
				double z = row + 0.3 + random.nextDouble() * 0.4;
				float ground = cover.ground(column, row, eye.y);
				if (Math.abs(ground - eye.y) < NEAR) {
					client.level.addParticle(ParticleTypes.RAIN, x, ground + 0.05, z, 0, 0, 0);
				}
			}
		}
		ParticleStatus wanted = client.options.particles().get();
		int grains = wanted == ParticleStatus.MINIMAL ? 0 : Math.round(GRAINS * weather.sand() * (wanted == ParticleStatus.ALL ? 1 : 0.5f));
		for (int i = 0; i < grains; i++) {
			// Grains start against the wind and fly past the eye.
			double x = eye.x + (random.nextDouble() - 0.75) * 2 * NEAR;
			double z = eye.z + (random.nextDouble() - 0.7) * 2 * NEAR;
			Particle grain = client.particleEngine.createParticle(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.SAND.defaultBlockState()),
					x, eye.y - 1 + random.nextDouble() * 5, z, 0, 0, 0);
			if (grain != null) {
				grain.setParticleSpeed(WIND_X * (0.7 + random.nextDouble() * 0.6), 0.1 * random.nextDouble(), WIND_Z * (0.7 + random.nextDouble() * 0.6));
			}
		}
	}
}
