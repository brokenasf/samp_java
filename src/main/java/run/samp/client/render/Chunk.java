package run.samp.client.render;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.renderer.state.level.QuadParticleRenderState;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.Vec3;

import org.joml.Quaternionf;
import org.joml.Vector3f;

import run.samp.client.Samp;

/** A small cube of a block that flies, tumbles, falls to the ground of the map and shrinks away. */
public final class Chunk extends SingleQuadParticle {
	/** Turns a square that faces south towards each side of a cube. */
	private static final Quaternionf[] SIDES = {new Quaternionf(), new Quaternionf().rotationY(Mth.PI), new Quaternionf().rotationY(Mth.HALF_PI),
			new Quaternionf().rotationY(-Mth.HALF_PI), new Quaternionf().rotationX(-Mth.HALF_PI), new Quaternionf().rotationX(Mth.HALF_PI)};
	private static final int SHRINKS = 12;
	private static final float BOUNCE = 0.35f;

	private final Quaternionf turned = new Quaternionf();
	private final Quaternionf before = new Quaternionf();
	private final Vector3f axis;
	private float spin;
	private final float half;
	private final float u;
	private final float v;
	private final boolean smokes;
	private boolean lies;

	private Chunk(ClientLevel level, Vec3 at, Vec3 speed, Block block, float side, boolean smokes) {
		super(level, at.x, at.y, at.z, Minecraft.getInstance().getModelManager().getBlockStateModelSet().getParticleMaterial(block.defaultBlockState()).sprite());
		setParticleSpeed(speed.x, speed.y, speed.z);
		this.smokes = smokes;
		half = side / 2;
		quadSize = half;
		gravity = 1;
		friction = 0.98f;
		hasPhysics = false;
		lifetime = 45 + random.nextInt(40);
		axis = new Vector3f(random.nextFloat() - 0.5f, random.nextFloat() - 0.5f, random.nextFloat() - 0.5f).normalize();
		spin = 0.2f + random.nextFloat() * 0.5f;
		turned.rotationAxis(random.nextFloat() * Mth.TWO_PI, axis);
		before.set(turned);
		u = random.nextInt(3) / 4f;
		v = random.nextInt(3) / 4f;
	}

	/** Throws cubes out of a place. speed: metres in a tick of the fastest. */
	public static void burst(ClientLevel level, Vec3 at, Block[] blocks, int count, float least, float most, double speed, float burning) {
		var random = level.getRandom();
		for (int i = 0; i < count; i++) {
			double angle = random.nextDouble() * Math.PI * 2;
			double far = Math.sqrt(random.nextDouble());
			Vec3 way = new Vec3(Math.cos(angle) * far, 0.35 + random.nextDouble() * 0.9, Math.sin(angle) * far).scale(speed * (0.4 + 0.6 * random.nextDouble()));
			Vec3 from = at.add(way.normalize().scale(0.4));
			Minecraft.getInstance().particleEngine.add(new Chunk(level, from, way, blocks[random.nextInt(blocks.length)],
					least + random.nextFloat() * (most - least), random.nextFloat() < burning));
		}
	}

	@Override
	public void tick() {
		before.set(turned);
		super.tick();
		if (lies || removed || Samp.session() == null) {
			return;
		}
		double floor = Samp.session().floor(x, z, Math.max(y, yo) + 0.5);
		if (!Double.isNaN(floor) && y - half < floor && yo + 0.5 > floor) {
			setPos(x, floor + half, z);
			yd = -yd * BOUNCE;
			xd *= 0.6;
			zd *= 0.6;
			spin *= 0.5f;
			if (Math.abs(yd) < 0.08) {
				// Rests on one of its sides.
				lies = true;
				gravity = 0;
				setParticleSpeed(0, 0, 0);
				turned.rotationY(random.nextFloat() * Mth.TWO_PI);
				before.set(turned);
				return;
			}
		}
		turned.rotateAxis(spin, axis);
		if (smokes && age % 2 == 0) {
			level.addParticle(random.nextBoolean() ? ParticleTypes.SMOKE : ParticleTypes.FLAME, x, y, z, 0, 0.01, 0);
		}
	}

	@Override
	public void extract(QuadParticleRenderState state, Camera camera, float partial) {
		Vec3 eye = camera.position();
		float size = half * Math.clamp((lifetime - age - partial) / SHRINKS, 0f, 1f);
		float cx = (float) (Mth.lerp(partial, xo, x) - eye.x);
		float cy = (float) (Mth.lerp(partial, yo, y) - eye.y) - (lies ? half - size : 0);
		float cz = (float) (Mth.lerp(partial, zo, z) - eye.z);
		Quaternionf now = before.slerp(turned, partial, new Quaternionf());
		Vector3f normal = new Vector3f();
		Quaternionf side = new Quaternionf();
		for (Quaternionf turn : SIDES) {
			now.mul(turn, side);
			side.transform(normal.set(0, 0, 1));
			// Light from above, as blocks have it.
			int shade = Math.round(255 * (0.78f + 0.22f * normal.y - 0.08f * Math.abs(normal.x)));
			state.add(getLayer(), cx + normal.x * size, cy + normal.y * size, cz + normal.z * size, side.x, side.y, side.z, side.w, size,
					getU0(), getU1(), getV0(), getV1(), 0xFF000000 | shade << 16 | shade << 8 | shade, getLightCoords(partial));
		}
	}

	@Override
	protected float getU0() {
		return sprite.getU(u);
	}

	@Override
	protected float getU1() {
		return sprite.getU(u + 0.25f);
	}

	@Override
	protected float getV0() {
		return sprite.getV(v);
	}

	@Override
	protected float getV1() {
		return sprite.getV(v + 0.25f);
	}

	@Override
	protected Layer getLayer() {
		return Layer.bySprite(sprite);
	}
}
