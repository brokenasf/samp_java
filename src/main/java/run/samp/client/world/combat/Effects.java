package run.samp.client.world.combat;

import java.nio.file.Path;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import org.jspecify.annotations.Nullable;

import run.samp.client.render.Chunk;
import run.samp.client.sound.Sliders;

/** Flashes, tracers, marks and noise of a fight. Lines may only be drawn from the client tick. */
final class Effects {
	private static final int FLASH = 0xFFFFE08A;
	private static final int TRACER = 0x90FFE8B0;
	private static final int SHELL = 0xFF30352A;
	private static final int FLASH_TIME = 60;
	private static final int TRACER_TIME = 70;
	private static final double TRACER_FROM = 0.05;
	private static final int FIRE = 1;

	private static final Block[] GROUND = {Blocks.DIRT, Blocks.COARSE_DIRT, Blocks.GRAVEL, Blocks.STONE, Blocks.COBBLESTONE};
	private static final Block[] WRECK = {Blocks.IRON_BLOCK, Blocks.COAL_BLOCK, Blocks.BLACKSTONE, Blocks.MAGMA_BLOCK, Blocks.GLASS};

	private final Noises noises;

	Effects(Path root) {
		noises = new Noises(root);
	}

	private static ClientLevel level() {
		return Minecraft.getInstance().level;
	}

	/** Kind is what the bullet has hit, or null when it has flown away. */
	void shot(int weapon, Vec3 muzzle, Vec3 end, Ballistics.@Nullable Kind kind, boolean own) {
		noises.shot(weapon, muzzle);
		Gizmos.point(muzzle, FLASH, own ? 14 : 18).persistForMillis(FLASH_TIME).fadeOut();
		Gizmos.line(muzzle.lerp(end, TRACER_FROM), end, TRACER, 1.5f).persistForMillis(TRACER_TIME).fadeOut();
		if (kind == Ballistics.Kind.PLAYER || kind == Ballistics.Kind.ACTOR) {
			blow(end);
		} else if (kind != null) {
			for (int i = 0; i < 3; i++) {
				spray(ParticleTypes.CRIT, end, 0.15);
			}
			spray(ParticleTypes.SMOKE, end, 0.02);
		}
	}

	/** A hit into a body. */
	void blow(Vec3 at) {
		for (int i = 0; i < 3; i++) {
			spray(ParticleTypes.DAMAGE_INDICATOR, at, 0.1);
		}
	}

	void trail(Vec3 from, Vec3 to, @Nullable SimpleParticleType smoke) {
		Gizmos.point(to, SHELL, 10).persistForMillis(50);
		if (smoke != null) {
			spray(smoke, from, 0.02);
		}
	}

	/** Kinds of the original: 1 and 3 burn, the others tear. */
	void explosion(Vec3 at, int kind, boolean vehicle) {
		boolean fire = kind == FIRE || kind == 3;
		if (!fire) {
			level().addParticle(ParticleTypes.EXPLOSION_EMITTER, at.x, at.y, at.z, 0, 0, 0);
		}
		for (int i = 0; i < (fire ? 60 : 12); i++) {
			spray(fire ? ParticleTypes.FLAME : ParticleTypes.LARGE_SMOKE, at.add(0, 0.3, 0), fire ? 0.12 : 0.08);
		}
		if (vehicle) {
			Chunk.burst(level(), at, WRECK, 34, 0.15f, 0.55f, 0.75, 0.4f);
		} else if (!fire) {
			Chunk.burst(level(), at, GROUND, 26, 0.12f, 0.35f, 0.6, 0.2f);
		}
		level().playLocalSound(at.x, at.y, at.z, fire ? SoundEvents.FIRECHARGE_USE : SoundEvents.GENERIC_EXPLODE.value(), Sliders.WEAPONS, 4, 1, false);
	}

	void fire(Vec3 at) {
		spray(ParticleTypes.FLAME, at.add((Math.random() - 0.5) * 0.8, Math.random() * 0.6, (Math.random() - 0.5) * 0.8), 0.02);
		if (Math.random() < 0.3) {
			spray(ParticleTypes.LARGE_SMOKE, at.add(0, 1, 0), 0.02);
		}
	}

	/** Puffs of tear gas around the shell. */
	void gas(Vec3 at, double reach) {
		for (int i = 0; i < 3; i++) {
			var random = level().getRandom();
			spray(ParticleTypes.CLOUD, at.add(random.nextGaussian() * reach / 2, random.nextDouble() * 2, random.nextGaussian() * reach / 2), 0.02);
		}
	}

	/** The jet of a flamethrower, a spray can or an extinguisher. */
	void jet(int weapon, Vec3 from, Vec3 way, double length) {
		SimpleParticleType type = weapon == Guns.FLAMETHROWER ? ParticleTypes.FLAME : weapon == Guns.SPRAYCAN ? ParticleTypes.WITCH : ParticleTypes.CLOUD;
		for (int i = 0; i < 6; i++) {
			double far = Math.random() * length;
			spray(type, from.add(way.scale(far)), 0.01 + far * 0.01);
		}
	}

	private static void spray(SimpleParticleType type, Vec3 at, double speed) {
		var random = level().getRandom();
		level().addParticle(type, at.x, at.y, at.z, random.nextGaussian() * speed, random.nextGaussian() * speed, random.nextGaussian() * speed);
	}
}
