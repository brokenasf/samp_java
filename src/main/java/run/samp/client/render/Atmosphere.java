package run.samp.client.render;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalDouble;

import com.mojang.blaze3d.buffers.Std140Builder;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.textures.FilterMode;

import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.MappableRingBuffer;
import net.minecraft.client.renderer.RenderPassLayouts;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryUtil;

import run.samp.client.Samp;
import run.samp.client.mixin.LivingEntityRendererInvoker;
import run.samp.client.world.SampObject;
import run.samp.gta.map.GtaMap;
import run.samp.gta.map.Transform;
import run.samp.gta.vehicle.Look;

/** Shadows, haze, lamps, wet ground, bloom and the colour grading over the finished world. Render thread only. */
public final class Atmosphere implements AutoCloseable {
	/** What the player chose; OFF draws and costs nothing. */
	public enum Quality {
		OFF, LOW, HIGH
	}

	private static final String KEY = "effects";
	private static Quality quality = Quality.HIGH;

	/** Half the side of both squares around the eye that have shadows and of the one with the roofs, metres. */
	static final float[] REACH = {22, 110, 60};
	/** Casters this far towards the light still count. */
	private static final float DEPTH = 260;
	/** Smaller things cast no shadow in the far square. */
	private static final float SMALL = 1.2f;
	private static final int LAMPS = 32;
	private static final int FEW_LAMPS = 12;
	private static final float LAMP_DISTANCE = 130;
	private static final float GLOW_DISTANCE = 450;
	private static final int SCENE_BYTES = 3 * 64 + 10 * 16 + LAMPS * 3 * 16;
	private static final float BODY_DISTANCE = 70;
	private static final int[] QUAD = {0, 1, 2, 0, 2, 3};
	private static final int GREEN = 0;
	private static final int YELLOW = 1;
	private static final int RED = 2;
	private static final float SIGNAL_DISTANCE = 200;
	/** Number of the square with the roofs. */
	static final int ROOFS = 2;
	private static final int ROOF_SIDE = 1024;
	/** The roofs are drawn again after so many metres or nanoseconds. */
	private static final double ROOF_STEP = 12;
	private static final long ROOF_AGE = 3_000_000_000L;

	/** What water and glass need for the same light. */
	static final BindGroupLayout SURFACE = BindGroupLayout.builder().withUniform("Scene", UniformType.UNIFORM_BUFFER)
			.withUniform("ShadowSampler", UniformType.COMBINED_IMAGE_SAMPLER).build();
	private static final BindGroupLayout SCENE = BindGroupLayout.builder().withUniform("Scene", UniformType.UNIFORM_BUFFER).build();
	private static final RenderPipeline SHADOW = RenderPipeline.builder().withLocation(Samp.id("pipeline/shadow"))
			.withVertexShader(Samp.id("core/shadow")).withFragmentShader(Samp.id("core/shadow"))
			.withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS).withBindGroupLayout(BindGroupLayouts.SAMPLER0)
			.withVertexBinding(0, MapRenderer.VERTEX).withVertexBinding(1, MapRenderer.INSTANCE)
			.withPrimitiveTopology(PrimitiveTopology.TRIANGLES).withCull(false)
			.withDepthStencilState(new DepthStencilState(CompareOp.LESS_THAN_OR_EQUAL, true)).build();
	private static final RenderPipeline LIGHT = screen("scene", "scene").withVertexShader(Samp.id("core/scene"))
			.withBindGroupLayout(BindGroupLayouts.PROJECTION).withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
			.withBindGroupLayout(SCENE).withBindGroupLayout(samplers("ColorSampler", "DepthSampler", "ShadowSampler", "RoofSampler")).build();
	private static final RenderPipeline GLOW = RenderPipeline.builder().withLocation(Samp.id("pipeline/glow"))
			.withVertexShader(Samp.id("core/glow")).withFragmentShader(Samp.id("core/glow"))
			.withBindGroupLayout(BindGroupLayouts.PROJECTION).withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
			.withVertexBinding(0, MapRenderer.VERTEX).withVertexBinding(1, MapRenderer.INSTANCE)
			.withPrimitiveTopology(PrimitiveTopology.TRIANGLES).withCull(false)
			.withColorTargetState(new ColorTargetState(BlendFunction.ADDITIVE))
			.withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false)).build();
	private static final RenderPipeline BRIGHT = screen("bright", "bloom").withShaderDefine("BRIGHT")
			.withBindGroupLayout(samplers("ColorSampler")).build();
	private static final RenderPipeline SIDEWAYS = screen("bloom_x", "bloom").withShaderDefine("SIDEWAYS")
			.withBindGroupLayout(samplers("ColorSampler")).build();
	private static final RenderPipeline UPWARDS = screen("bloom_y", "bloom").withBindGroupLayout(samplers("ColorSampler")).build();
	private static final RenderPipeline GRADE = screen("grade", "grade").withBindGroupLayout(SCENE)
			.withBindGroupLayout(samplers("ColorSampler", "BloomSampler", "DepthSampler", "ShadowSampler")).build();

	private static RenderPipeline.Builder screen(String name, String shader) {
		return RenderPipeline.builder().withLocation(Samp.id("pipeline/" + name))
				.withVertexShader("core/screentriangle").withFragmentShader(Samp.id("core/" + shader))
				.withPrimitiveTopology(PrimitiveTopology.TRIANGLES).withColorTargetState(ColorTargetState.DEFAULT);
	}

	private static BindGroupLayout samplers(String... names) {
		BindGroupLayout.Builder builder = BindGroupLayout.builder();
		for (String name : names) {
			builder.withUniform(name, UniformType.COMBINED_IMAGE_SAMPLER);
		}
		return builder.build();
	}

	/** beam: where a headlight points, null for lamps that shine all around. glow: size of the flare. power and flare: how bright the ground and the lamp itself are. */
	private record Lamp(Vector3f place, float reach, Vector3f colour, float glow, float power, float flare, @Nullable Vector3f beam) {
	}

	private final MapRenderer renderer;
	private final GtaMap map;
	private final Weather weather;
	private final GpuBuffer body;
	private final List<Lamp> lamps = new ArrayList<>();
	private final Matrix4f[] squares = {new Matrix4f(), new Matrix4f(), new Matrix4f()};
	private final Vector3f[] centres = {new Vector3f(), new Vector3f(), new Vector3f()};
	private final Matrix3f turn = new Matrix3f();
	private final Matrix3f down = new Matrix3f().setLookAlong(0, -1, 0, 0, 0, 1);
	/** Where and when the roofs were drawn last. */
	private @Nullable Vec3 roofed;
	private long roofTime;
	private boolean roofDue;
	private @Nullable RenderTarget roofs;
	/** The arms of the player are in sight; where they are. */
	private boolean hands;
	private final Vector3f grip = new Vector3f();
	private final Vector3f sun = new Vector3f(0, 1, 0);
	private float strength;
	private boolean indoors;
	private Vec3 eye = Vec3.ZERO;
	private @Nullable MappableRingBuffer uniforms;
	private @Nullable MappableRingBuffer instances;
	private @Nullable MappableRingBuffer bodies;
	/** Places of the vertices of the people of this frame, and their number. */
	private float[] corners = new float[3 * 4096];
	private int people;
	private int flares;
	private @Nullable RenderTarget shadows;
	private @Nullable RenderTarget copy;
	private final @Nullable RenderTarget[] bloom = new RenderTarget[2];
	private boolean ready;

	Atmosphere(MapRenderer renderer, GtaMap map, Weather weather) {
		this.renderer = renderer;
		this.map = map;
		this.weather = weather;
		ByteBuffer data = MemoryUtil.memAlloc(6 * MapRenderer.VERTEX_BYTES);
		for (int corner : new int[] {0, 1, 3, 0, 3, 2}) {
			vertex(data, (corner & 1) * 2 - 1, (corner & 2) - 1, 0);
		}
		body = RenderSystem.getDevice().createBuffer(() -> "San Andreas figures", GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_COPY_DST, data.flip());
		MemoryUtil.memFree(data);
	}

	private static void vertex(ByteBuffer out, float x, float y, float z) {
		out.putFloat(x).putFloat(y).putFloat(z).putFloat(0).putFloat(0).putInt(-1).putInt(0).putInt(0);
	}

	// ---------- choice ----------

	/** Takes the choice of the settings. */
	public static void load() {
		quality = parse(Samp.setting(KEY, "high"));
		if (quality == null) {
			quality = Quality.HIGH;
		}
	}

	public static Quality quality() {
		return quality;
	}

	public static boolean on() {
		return quality != Quality.OFF;
	}

	private static @Nullable Quality parse(String text) {
		for (Quality value : Quality.values()) {
			if (value.name().equalsIgnoreCase(text.strip())) {
				return value;
			}
		}
		return null;
	}

	/** Answers the local command /effects with the key of a line; null when the text is something else. */
	public static @Nullable String command(String text) {
		String[] words = text.strip().split("\\s+");
		if (!words[0].equalsIgnoreCase("/effects")) {
			return null;
		}
		Quality chosen = words.length == 2 ? parse(words[1]) : null;
		if (chosen == null) {
			return "sampworld.effects.usage";
		}
		quality = chosen;
		Samp.store(KEY, chosen.name().toLowerCase(Locale.ROOT));
		return "sampworld.effects." + chosen.name().toLowerCase(Locale.ROOT);
	}

	// ---------- frame ----------

	/** Looks where the light comes from; call before the renderer chooses its objects. */
	void begin(CameraRenderState camera) {
		eye = camera.pos;
		lamps.clear();
		people = 0;
		flares = 0;
		indoors = weather.indoors();
		Vector3f towards = weather.sun();
		boolean day = towards.y > 0;
		sun.set(towards).mul(day ? 1 : -1);
		float clear = 1 - weather.grey();
		strength = clear * clear * Math.clamp((sun.y - 0.03f) / 0.15f, 0, 1) * (day ? 0.85f : 0.3f);
		sun.z += 0.28f;
		sun.y = Math.max(sun.y, 0.16f);
		sun.normalize();
		turn.setLookAlong(new Vector3f(sun).negate(), new Vector3f(0, 0, 1));
		Vector3f ahead = new Vector3f(0, 0, -1).rotate(camera.orientation);
		hands = camera.isFirstPerson && Minecraft.getInstance().gameRenderer.getAppliedPostEffects().isEmpty();
		grip.set(ahead).mul(0.35f).add(0, -0.3f, 0);
		roofDue = weather.wet() > 0.01f && !indoors
				&& (roofed == null || roofed.distanceToSqr(eye) > ROOF_STEP * ROOF_STEP || System.nanoTime() - roofTime > ROOF_AGE);
		if (roofDue) {
			roofed = eye;
			roofTime = System.nanoTime();
		}
		if (roofed != null) {
			squares[ROOFS].identity().scale(1 / REACH[ROOFS], 1 / REACH[ROOFS], -1 / DEPTH).mul(new Matrix4f(down))
					.translate(eye.subtract(roofed).toVector3f());
		}
		for (int i = 0; i < 2; i++) {
			// The centre moves by whole texels, otherwise the edges crawl.
			float texel = REACH[i] * 2 / resolution();
			double shift = REACH[i] * 0.55;
			double x = eye.x + ahead.x * shift;
			double y = eye.y + ahead.y * shift * 0.3;
			double z = eye.z + ahead.z * shift;
			double u = turn.m00 * x + turn.m10 * y + turn.m20 * z;
			double v = turn.m01 * x + turn.m11 * y + turn.m21 * z;
			double eyeU = turn.m00 * eye.x + turn.m10 * eye.y + turn.m20 * eye.z;
			double eyeV = turn.m01 * eye.x + turn.m11 * eye.y + turn.m21 * eye.z;
			float offsetU = (float) (eyeU - Math.floor(u / texel) * texel);
			float offsetV = (float) (eyeV - Math.floor(v / texel) * texel);
			centres[i].set(-offsetU, -offsetV, 0);
			squares[i].identity().scale(1 / REACH[i], 1 / REACH[i], -1 / DEPTH).translate(offsetU, offsetV, 0).mul(new Matrix4f(turn));
		}
	}

	private static int resolution() {
		return quality == Quality.HIGH ? 2048 : 1024;
	}

	/** Whether shadows fall at all now. */
	boolean casts() {
		return on() && !indoors && strength > 0.004f;
	}

	/** Whether a square is drawn in this frame. */
	boolean wants(int square) {
		return square == ROOFS ? roofDue : casts();
	}

	/** Whether an object throws a shadow into one of the squares. */
	boolean casts(int square, Transform t, float radius) {
		if (square != 0 && radius < SMALL) {
			return false;
		}
		Vector3f at = (square == ROOFS ? down : turn).transform(new Vector3f((float) (t.x - eye.x), (float) (t.z - eye.y), (float) (-t.y - eye.z))).sub(centres[square]);
		float side = REACH[square] + radius;
		return Math.abs(at.x) < side && Math.abs(at.y) < side && Math.abs(at.z) < DEPTH + radius;
	}

	/** Lamps of an object of the map; each has a place, a colour, the size of its glow and its reach. */
	void shine(List<float[]> lights, Transform t) {
		// The light of interiors is painted on their walls already.
		float burning = indoors ? 0 : weather.lamps();
		for (float[] light : lights) {
			if (light[8] > 0) {
				signal(light, t);
				continue;
			}
			if (burning < 0.01f) {
				continue;
			}
			Vector3f place = place(t, light[0], light[1], light[2]);
			if (place.lengthSquared() < GLOW_DISTANCE * GLOW_DISTANCE) {
				lamps.add(new Lamp(place, Math.clamp(light[7] * 1.6f, 14, 34), new Vector3f(light[3], light[4], light[5]), light[6], burning, burning, null));
			}
		}
	}

	/**
	 * One of the three lamps of a traffic light, if it is its turn. Both cycles are those of 0x49D350 and 0x49D3A0: 32.8 seconds,
	 * one for the lights along each of the two directions.
	 */
	private void signal(float[] light, Transform t) {
		int time = (int) (System.currentTimeMillis() / 2 & 0x3FFF);
		double angle = (Math.toDegrees(Math.atan2(t.m[4], t.m[3])) + 360) % 360;
		int lit;
		if (angle > 60 && angle < 150 || angle > 240 && angle < 330) {
			lit = time < 5000 ? GREEN : time < 6000 ? YELLOW : RED;
		} else {
			lit = time < 6000 || time >= 12000 ? RED : time < 11000 ? GREEN : YELLOW;
		}
		int own = light[4] < 0.1f ? RED : light[3] < 0.1f ? GREEN : YELLOW;
		Vector3f place = place(t, light[0], light[1], light[2]);
		if (own != lit || place.length() > SIGNAL_DISTANCE) {
			return;
		}
		// Every lamp looks away from the pole; from behind its box hides it.
		Vector3f front = place(t, light[0], light[1] + Math.signum(light[1]), light[2]).sub(place);
		if (front.dot(place) < 0) {
			lamps.add(new Lamp(place, 7, new Vector3f(light[3], light[4], light[5]), 0.45f, 0.5f, 1, null));
		}
	}

	private Vector3f place(Transform t, float x, float y, float z) {
		return new Vector3f((float) (t.worldX(x, y, z) - eye.x), (float) (t.worldZ(x, y, z) - eye.y), (float) (-t.worldY(x, y, z) - eye.z));
	}

	private void vehicles(Collection<SampObject.Custom> objects) {
		for (SampObject.Custom object : objects) {
			Look look = object.model.look();
			if (look == null || look.lit() == 0 || !look.part().equals(Look.BODY) && !look.part().equals(Look.WHOLE)) {
				continue;
			}
			float[] front = map.vehicle(object.model).point("headlights");
			float[] rear = map.vehicle(object.model).point("taillights");
			Transform t = object.transform;
			Vector3f ahead = place(t, 0, 1, -0.12f).sub(place(t, 0, 0, 0)).normalize();
			for (int lamp = 0; lamp < 4; lamp++) {
				float[] at = lamp < 2 ? front : rear;
				if (at == null || (look.lit() >> lamp & 1) == 0 || (look.lights() >> lamp & 1) != 0) {
					continue;
				}
				Vector3f place = place(t, lamp % 2 == 0 ? -at[0] : at[0], at[1], at[2]);
				if (place.lengthSquared() < GLOW_DISTANCE * GLOW_DISTANCE) {
					lamps.add(lamp < 2 ? new Lamp(place, 30, new Vector3f(1, 0.95f, 0.8f), 0.7f, 0.55f * weather.lamps(), weather.lamps(), ahead)
							: new Lamp(new Vector3f(ahead).mul(-0.5f).add(place), 3.5f, new Vector3f(0.9f, 0.05f, 0.03f), 0.4f, 0.3f * weather.lamps(), weather.lamps(), null));
				}
			}
		}
	}

	/** Writes what the passes of this frame read; call after the renderer has chosen its objects. */
	void finish(Collection<SampObject.Custom> objects, CameraRenderState camera) {
		if (weather.lamps() > 0.01f) {
			vehicles(objects);
		}
		if (casts()) {
			figures();
		}
		lamps.sort(Comparator.comparingDouble(lamp -> lamp.place.lengthSquared()));
		flares = !indoors ? lamps.size() : 0;
		int size = (1 + flares) * MapRenderer.INSTANCE_BYTES;
		if (instances == null || instances.size() < size) {
			if (instances != null) {
				instances.close();
			}
			instances = new MappableRingBuffer(() -> "San Andreas glow", GpuBuffer.USAGE_MAP_WRITE | GpuBuffer.USAGE_VERTEX, size * 2);
		} else {
			instances.rotate();
		}
		try (GpuBufferSlice.MappedView view = instances.currentBuffer().map(false, true)) {
			ByteBuffer out = view.data();
			// The bodies are written in place already.
			MapRenderer.put(out, new Transform().position((float) eye.x, (float) -eye.z, (float) eye.y), eye, 0);
			for (int i = 0; i < flares; i++) {
				Lamp lamp = lamps.get(i);
				float far = lamp.place.length();
				float facing = lamp.beam == null ? 1 : Math.clamp(-lamp.beam.dot(lamp.place) / Math.max(far, 0.1f) * 1.4f, 0, 1);
				float fade = 1 - Math.clamp((far / GLOW_DISTANCE - 0.6f) / 0.4f, 0, 1);
				// Far flares grow a little, or they would fall between the pixels.
				out.putFloat(lamp.place.x).putFloat(lamp.place.y).putFloat(lamp.place.z).putFloat(lamp.glow * 1.3f + far * 0.006f);
				out.putFloat(0).putFloat(0).putFloat(0).putFloat(0).putFloat(0).putFloat(0).putFloat(0).putFloat(0);
				out.putFloat(lamp.colour.x).putFloat(lamp.colour.y).putFloat(lamp.colour.z).putFloat(facing * fade * lamp.flare * clear(far));
			}
		}
		write();
		ready = true;
	}

	/** Everybody near, also those behind the back, in the pose in which Minecraft draws them. */
	private void figures() {
		Minecraft client = Minecraft.getInstance();
		if (client.level == null || Samp.session() == null) {
			return;
		}
		float partial = client.getDeltaTracker().getGameTimeDeltaPartialTick(true);
		for (Entity entity : client.level.entitiesForRendering()) {
			if (entity instanceof AbstractClientPlayer player && !player.isInvisible() && !player.isSpectator()
					&& (player != client.player || Samp.session().bodyVisible())
					&& player.getPosition(partial).distanceToSqr(eye) < BODY_DISTANCE * BODY_DISTANCE) {
				figure(client.getEntityRenderDispatcher().getRenderer(player), player, partial);
			}
		}
		if (people == 0) {
			return;
		}
		int size = people * MapRenderer.VERTEX_BYTES;
		if (bodies == null || bodies.size() < size) {
			if (bodies != null) {
				bodies.close();
			}
			bodies = new MappableRingBuffer(() -> "San Andreas bodies", GpuBuffer.USAGE_MAP_WRITE | GpuBuffer.USAGE_VERTEX, size * 2);
		} else {
			bodies.rotate();
		}
		try (GpuBufferSlice.MappedView view = bodies.currentBuffer().map(false, true)) {
			ByteBuffer out = view.data();
			for (int i = 0; i < people; i++) {
				// Buffers of models are in axes of the game.
				vertex(out, corners[i * 3], -corners[i * 3 + 2], corners[i * 3 + 1]);
			}
		}
	}

	@SuppressWarnings("unchecked")
	private void figure(EntityRenderer<?, ?> found, AbstractClientPlayer player, float partial) {
		if (!(found instanceof AvatarRenderer<?> any)) {
			return;
		}
		AvatarRenderer<AbstractClientPlayer> body = (AvatarRenderer<AbstractClientPlayer>) any;
		AvatarRenderState state = body.createRenderState(player, partial);
		LivingEntityRendererInvoker renderer = (LivingEntityRendererInvoker) body;
		Vec3 at = new Vec3(state.x, state.y, state.z).add(body.getRenderOffset(state)).subtract(eye);
		PoseStack pose = new PoseStack();
		pose.translate(at.x, at.y, at.z);
		pose.scale(state.scale, state.scale, state.scale);
		renderer.sampworld$turn(state, pose, state.bodyRot, state.scale);
		pose.scale(-1, -1, 1);
		renderer.sampworld$scale(state, pose);
		pose.translate(0, -1.501f, 0);
		body.getModel().setupAnim(state);
		Vector3f corner = new Vector3f();
		body.getModel().root().visit(pose, (place, path, index, cube) -> {
			// The second layer of the skin hugs the first one.
			if (path.endsWith("hat") || path.endsWith("jacket") || path.endsWith("sleeve") || path.endsWith("pants")) {
				return;
			}
			if ((people + cube.polygons.length * 6) * 3 > corners.length) {
				corners = Arrays.copyOf(corners, corners.length * 2);
			}
			for (ModelPart.Polygon side : cube.polygons) {
				for (int k : QUAD) {
					ModelPart.Vertex vertex = side.vertices()[k];
					place.pose().transformPosition(vertex.worldX(), vertex.worldY(), vertex.worldZ(), corner);
					corners[people * 3] = corner.x;
					corners[people * 3 + 1] = corner.y;
					corners[people * 3 + 2] = corner.z;
					people++;
				}
			}
		});
	}

	/** What the air leaves of a light so far away. */
	private float clear(float far) {
		float fog = Math.clamp((far - weather.fogStart()) / Math.max(1, weather.fogEnd() - weather.fogStart()), 0, 1);
		return (1 - fog) * (float) Math.exp(-far * (0.018f * weather.sand() + 0.012f * weather.mist()));
	}

	private void write() {
		if (uniforms == null) {
			uniforms = new MappableRingBuffer(() -> "San Andreas scene", GpuBuffer.USAGE_MAP_WRITE | GpuBuffer.USAGE_UNIFORM, SCENE_BYTES);
		} else {
			uniforms.rotate();
		}
		Vector3f towards = weather.sun();
		float day = Math.clamp((towards.y + 0.05f) / 0.12f, 0, 1);
		float high = Math.clamp(towards.y / 0.55f, 0, 1);
		Vector3f warm = new Vector3f(1, 0.62f, 0.34f).lerp(new Vector3f(1, 0.97f, 0.9f), (float) Math.sqrt(high));
		Vector3f light = weather.light();
		float grey = Math.max(0.01f, light.x * 0.299f + light.y * 0.587f + light.z * 0.114f);
		boolean fine = quality == Quality.HIGH;
		List<Lamp> near = lamps.stream().filter(lamp -> lamp.place.length() < LAMP_DISTANCE).limit(fine ? LAMPS : FEW_LAMPS).toList();
		try (GpuBufferSlice.MappedView view = uniforms.currentBuffer().map(false, true)) {
			Std140Builder out = Std140Builder.intoBuffer(view.data());
			for (Matrix4f square : squares) {
				out.putMat4f(new Matrix4f().translation(0.5f, 0.5f, 0.5f).scale(0.5f).mul(square));
			}
			out.putVec4(sun.x, sun.y, sun.z, strength);
			out.putVec4(new Vector4f(towards, MapRenderer.cubic() ? 0 : 1 - weather.grey()));
			out.putVec4(warm.x, warm.y, warm.z, day);
			out.putVec4(new Vector4f(weather.skyTop(), weather.wet()));
			out.putVec4(new Vector4f(weather.skyBottom(), weather.grey()));
			out.putVec4(new Vector4f(light.div(grey), 0.7f));
			out.putVec4((float) (eye.x % 1000), System.nanoTime() / 1_000_000 % 600_000 / 1000f, (float) (eye.z % 1000), (float) eye.y);
			// Low sun lights more dust.
			out.putVec4((1 + 0.9f * weather.grey()) * (1 + 0.8f * (1 - high) * day) * (1 + 5 * weather.mist()), indoors ? 0 : weather.flash(), near.isEmpty() ? 0 : 1, weather.sand());
			out.putVec4(near.size(), fine ? 1 : 0, 1f / resolution(), indoors ? 1 : 0);
			out.putVec4(hands ? 1 : 0, grip.x, grip.y, grip.z);
			for (Lamp lamp : near) {
				// Lamps far away come in slowly.
				float fade = lamp.power * (1 - Math.clamp((lamp.place.length() / LAMP_DISTANCE - 0.7f) / 0.3f, 0, 1));
				out.putVec4(new Vector4f(lamp.place, lamp.reach));
				out.putVec4(new Vector4f(new Vector3f(lamp.colour).mul(fade), lamp.beam == null ? 0 : 1));
				out.putVec4(lamp.beam == null ? new Vector4f() : new Vector4f(lamp.beam, 0));
			}
		}
	}

	private static RenderTarget sized(@Nullable RenderTarget old, String name, int width, int height, boolean depth) {
		if (old != null && old.width == width && old.height == height) {
			return old;
		}
		if (old != null) {
			old.destroyBuffers();
		}
		return new TextureTarget(name, width, height, depth ? null : GpuFormat.RGBA8_UNORM, depth ? GpuFormat.D32_FLOAT : null);
	}

	private void shadows() {
		int side = resolution();
		shadows = sized(shadows, "San Andreas shadows", side * 2, side, true);
		RenderSystem.getDevice().createCommandEncoder().clearDepthTexture(shadows.getDepthTexture(), 1);
		if (!casts()) {
			return;
		}
		try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(() -> "San Andreas shadows",
				RenderPassLayouts.DEPTH_ONLY, shadows.getDepthTextureView())) {
			for (int i = 0; i < 2; i++) {
				pass.setViewport(i * side, 0, side, side);
				cast(pass, i);
				if (people > 0) {
					renderer.blank(pass);
					pass.setVertexBuffer(0, bodies.currentBuffer().slice());
					pass.setVertexBuffer(1, instances.currentBuffer().slice());
					pass.draw(people, 1, 0, 0);
				}
			}
		}
	}

	/** The highest surfaces around, seen from above; what lies lower stays dry. */
	private void roofs() {
		if (roofs != null && !roofDue) {
			return;
		}
		roofs = sized(roofs, "San Andreas roofs", ROOF_SIDE, ROOF_SIDE, true);
		RenderSystem.getDevice().createCommandEncoder().clearDepthTexture(roofs.getDepthTexture(), 1);
		if (!roofDue) {
			return;
		}
		try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(() -> "San Andreas roofs",
				RenderPassLayouts.DEPTH_ONLY, roofs.getDepthTextureView())) {
			cast(pass, ROOFS);
		}
	}

	private void cast(RenderPass pass, int square) {
		boolean unit = RenderSystem.getDevice().getDeviceInfo().isZZeroToOne();
		Matrix4f matrix = unit ? new Matrix4f().translation(0, 0, 0.5f).scale(1, 1, 0.5f).mul(squares[square]) : squares[square];
		pass.setPipeline(RenderSystem.getCompiledPipeline(SHADOW, pass.activeSubpass()));
		pass.setUniform("DynamicTransforms", RenderSystem.getDynamicUniforms().writeTransform(matrix, new Vector4f(1), new Vector3f(),
				new Matrix4f()));
		renderer.drawShadows(pass, square);
	}

	/** Whether this frame has effects. */
	boolean active() {
		return on() && ready;
	}

	/** The light for a pipeline with {@link #SURFACE}. */
	void bind(RenderPass pass) {
		pass.setUniform("Scene", uniforms.currentBuffer());
		pass.setUniform("ShadowSampler", shadows.getDepthTextureView(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
	}

	private RenderTarget copied(RenderTarget target) {
		copy = sized(copy, "San Andreas copy", target.width, target.height, false);
		copy.copyColorFrom(target);
		return copy;
	}

	/** Light and air over the opaque world, before water and glass. */
	void world(RenderTarget target) {
		if (!active()) {
			return;
		}
		shadows();
		roofs();
		RenderTarget before = copied(target);
		var nearest = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
		try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(() -> "San Andreas light",
				RenderPassLayouts.COLOR_ONLY, target.getColorTextureView())) {
			RenderSystem.bindDefaultUniforms(pass);
			pass.setPipeline(RenderSystem.getCompiledPipeline(LIGHT, pass.activeSubpass()));
			transforms(pass);
			pass.setUniform("Scene", uniforms.currentBuffer());
			pass.setUniform("ColorSampler", before.getColorTextureView(), nearest);
			pass.setUniform("DepthSampler", target.getDepthTextureView(), nearest);
			pass.setUniform("ShadowSampler", shadows.getDepthTextureView(), nearest);
			pass.setUniform("RoofSampler", roofs.getDepthTextureView(), nearest);
			pass.draw(3, 1, 0, 0);
		}
	}

	private static void transforms(RenderPass pass) {
		pass.setUniform("DynamicTransforms", RenderSystem.getDynamicUniforms().writeTransform(RenderSystem.getModelViewMatrixCopy(),
				new Vector4f(1), new Vector3f(), new Matrix4f()));
	}

	/** Flares of the lamps, over everything transparent. */
	void glow(RenderTarget target) {
		if (!on() || !ready || flares == 0) {
			return;
		}
		try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(() -> "San Andreas glow",
				RenderPassLayouts.COLOR_DEPTH, target.getColorTextureView(), Optional.empty(), target.getDepthTextureView(), OptionalDouble.empty())) {
			RenderSystem.bindDefaultUniforms(pass);
			pass.setPipeline(RenderSystem.getCompiledPipeline(GLOW, pass.activeSubpass()));
			transforms(pass);
			pass.setVertexBuffer(0, body.slice());
			pass.setVertexBuffer(1, instances.currentBuffer().slice(MapRenderer.INSTANCE_BYTES,
					(long) flares * MapRenderer.INSTANCE_BYTES));
			pass.draw(6, flares, 0, 0);
		}
	}

	/** Bloom and colours of the finished picture with the hands, before the interface. */
	public void grade(RenderTarget target) {
		if (!on() || !ready) {
			return;
		}
		RenderTarget before = copied(target);
		boolean fine = quality == Quality.HIGH;
		if (fine) {
			for (int i = 0; i < 2; i++) {
				bloom[i] = sized(bloom[i], "San Andreas bloom " + i, Math.max(1, target.width / 4), Math.max(1, target.height / 4), false);
			}
			filter(BRIGHT, before, bloom[0]);
			filter(SIDEWAYS, bloom[0], bloom[1]);
			filter(UPWARDS, bloom[1], bloom[0]);
		}
		var linear = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
		try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(() -> "San Andreas colours",
				RenderPassLayouts.COLOR_ONLY, target.getColorTextureView())) {
			pass.setPipeline(RenderSystem.getCompiledPipeline(GRADE, pass.activeSubpass()));
			pass.setUniform("Scene", uniforms.currentBuffer());
			pass.setUniform("ColorSampler", before.getColorTextureView(), linear);
			var nearest = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
			pass.setUniform("DepthSampler", target.getDepthTextureView(), nearest);
			pass.setUniform("ShadowSampler", shadows.getDepthTextureView(), nearest);
			pass.setUniform("BloomSampler", (fine ? bloom[0] : before).getColorTextureView(), linear);
			pass.draw(3, 1, 0, 0);
		}
	}

	private static void filter(RenderPipeline pipeline, RenderTarget from, RenderTarget to) {
		try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(() -> "San Andreas bloom",
				RenderPassLayouts.COLOR_ONLY, to.getColorTextureView())) {
			pass.setPipeline(RenderSystem.getCompiledPipeline(pipeline, pass.activeSubpass()));
			pass.setUniform("ColorSampler", from.getColorTextureView(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
			pass.draw(3, 1, 0, 0);
		}
	}

	@Override
	public void close() {
		body.close();
		for (MappableRingBuffer buffer : new MappableRingBuffer[] {uniforms, instances, bodies}) {
			if (buffer != null) {
				buffer.close();
			}
		}
		for (RenderTarget target : new RenderTarget[] {shadows, roofs, copy, bloom[0], bloom[1]}) {
			if (target != null) {
				target.destroyBuffers();
			}
		}
	}
}
