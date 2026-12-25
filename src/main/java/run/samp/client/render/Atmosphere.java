package run.samp.client.render;

import java.nio.ByteBuffer;
import java.util.ArrayList;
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
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.MappableRingBuffer;
import net.minecraft.client.renderer.RenderPassLayouts;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryUtil;

import run.samp.client.Samp;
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

	/** Half the side of both squares around the eye that have shadows, metres; the shader repeats them. */
	static final float[] REACH = {22, 110};
	/** Casters this far towards the light still count. */
	private static final float DEPTH = 260;
	/** Smaller things cast no shadow in the far square. */
	private static final float SMALL = 1.2f;
	private static final int LAMPS = 32;
	private static final int FEW_LAMPS = 12;
	private static final float LAMP_DISTANCE = 130;
	private static final float GLOW_DISTANCE = 450;
	private static final int SCENE_BYTES = 2 * 64 + 9 * 16 + LAMPS * 3 * 16;
	/** Bodies of people as boxes: centre and half sizes; x to the side, y ahead, z up from the feet. */
	private static final float[][] BODY = {
			{-0.12f, 0, 0.38f, 0.1f, 0.11f, 0.38f}, {0.12f, 0, 0.38f, 0.1f, 0.11f, 0.38f}, {0, 0, 1.08f, 0.23f, 0.13f, 0.34f},
			{-0.31f, 0, 1.06f, 0.08f, 0.1f, 0.34f}, {0.31f, 0, 1.06f, 0.08f, 0.1f, 0.34f}, {0, 0, 1.6f, 0.13f, 0.14f, 0.17f}};
	private static final int BODY_VERTICES = BODY.length * 36;
	private static final float BODY_DISTANCE = 70;

	private static final BindGroupLayout SCENE = BindGroupLayout.builder().withUniform("Scene", UniformType.UNIFORM_BUFFER).build();
	private static final RenderPipeline SHADOW = RenderPipeline.builder().withLocation(Samp.id("pipeline/shadow"))
			.withVertexShader(Samp.id("core/shadow")).withFragmentShader(Samp.id("core/shadow"))
			.withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS).withBindGroupLayout(BindGroupLayouts.SAMPLER0)
			.withVertexBinding(0, MapRenderer.VERTEX).withVertexBinding(1, MapRenderer.INSTANCE)
			.withPrimitiveTopology(PrimitiveTopology.TRIANGLES).withCull(false)
			.withDepthStencilState(new DepthStencilState(CompareOp.LESS_THAN_OR_EQUAL, true)).build();
	private static final RenderPipeline LIGHT = screen("scene", "scene").withVertexShader(Samp.id("core/scene"))
			.withBindGroupLayout(BindGroupLayouts.PROJECTION).withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
			.withBindGroupLayout(SCENE).withBindGroupLayout(samplers("ColorSampler", "DepthSampler", "ShadowSampler")).build();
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
			.withBindGroupLayout(samplers("ColorSampler", "BloomSampler")).build();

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

	/** beam: where a headlight points, null for lamps that shine all around. glow: size of the flare. power: share of the light that reaches the ground. */
	private record Lamp(Vector3f place, float reach, Vector3f colour, float glow, float power, @Nullable Vector3f beam) {
	}

	private final MapRenderer renderer;
	private final GtaMap map;
	private final Weather weather;
	private final GpuBuffer body;
	private final List<Lamp> lamps = new ArrayList<>();
	private final Matrix4f[] squares = {new Matrix4f(), new Matrix4f()};
	private final Vector3f[] centres = {new Vector3f(), new Vector3f()};
	private final Matrix3f turn = new Matrix3f();
	private final Vector3f sun = new Vector3f(0, 1, 0);
	private float strength;
	private boolean indoors;
	private Vec3 eye = Vec3.ZERO;
	private @Nullable MappableRingBuffer uniforms;
	private @Nullable MappableRingBuffer instances;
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
		ByteBuffer data = MemoryUtil.memAlloc((BODY_VERTICES + 6) * MapRenderer.VERTEX_BYTES);
		for (float[] box : BODY) {
			for (int side = 0; side < 6; side++) {
				for (int corner : new int[] {0, 1, 3, 0, 3, 2}) {
					float[] at = new float[3];
					at[side / 2] = (side & 1) * 2 - 1;
					at[(side / 2 + 1) % 3] = (corner & 1) * 2 - 1;
					at[(side / 2 + 2) % 3] = (corner & 2) - 1;
					vertex(data, box[0] + at[0] * box[3], box[1] + at[1] * box[4], box[2] + at[2] * box[5]);
				}
			}
		}
		for (int corner : new int[] {0, 1, 3, 0, 3, 2}) {
			vertex(data, (corner & 1) * 2 - 1, (corner & 2) - 1, 0);
		}
		body = RenderSystem.getDevice().createBuffer(() -> "San Andreas figures", GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_COPY_DST, data.flip());
		MemoryUtil.memFree(data);
	}

	private static void vertex(ByteBuffer out, float x, float y, float z) {
		out.putFloat(x).putFloat(y).putFloat(z).putFloat(0).putFloat(0).putInt(-1).putInt(0);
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

	/** Whether an object throws a shadow into one of the squares. */
	boolean casts(int square, Transform t, float radius) {
		if (square == 1 && radius < SMALL) {
			return false;
		}
		Vector3f at = turn.transform(new Vector3f((float) (t.x - eye.x), (float) (t.z - eye.y), (float) (-t.y - eye.z))).sub(centres[square]);
		float side = REACH[square] + radius;
		return Math.abs(at.x) < side && Math.abs(at.y) < side && Math.abs(at.z) < DEPTH + radius;
	}

	/** Lamps of an object of the map; each has a place, a colour, the size of its glow and its reach. */
	void shine(List<float[]> lights, Transform t) {
		if (weather.lamps() < 0.01f && !indoors) {
			return;
		}
		for (float[] light : lights) {
			Vector3f place = place(t, light[0], light[1], light[2]);
			if (place.lengthSquared() < GLOW_DISTANCE * GLOW_DISTANCE) {
				lamps.add(new Lamp(place, Math.clamp(light[7] * 1.6f, 14, 34), new Vector3f(light[3], light[4], light[5]), light[6], 1, null));
			}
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
					lamps.add(lamp < 2 ? new Lamp(place, 30, new Vector3f(1, 0.95f, 0.8f), 0.7f, 0.55f, ahead)
							: new Lamp(new Vector3f(ahead).mul(-0.5f).add(place), 3.5f, new Vector3f(0.9f, 0.05f, 0.03f), 0.4f, 0.3f, null));
				}
			}
		}
	}

	/** Writes what the passes of this frame read; call after the renderer has chosen its objects. */
	void finish(Collection<SampObject.Custom> objects, CameraRenderState camera) {
		float shine = Math.max(weather.lamps(), indoors ? 0.35f : 0);
		if (weather.lamps() > 0.01f) {
			vehicles(objects);
		}
		List<Transform> figures = new ArrayList<>();
		Minecraft client = Minecraft.getInstance();
		if (casts() && client.level != null) {
			float partial = client.getDeltaTracker().getGameTimeDeltaPartialTick(true);
			for (Entity entity : client.level.entitiesForRendering()) {
				if (entity instanceof LivingEntity living && !living.isPassenger() && !living.isSpectator()) {
					Vec3 at = living.getPosition(partial);
					if (at.distanceToSqr(eye) < BODY_DISTANCE * BODY_DISTANCE) {
						float yaw = Mth.rotLerp(partial, living.yBodyRotO, living.yBodyRot);
						figures.add(new Transform().angles(0, 0, 180 - yaw).position((float) at.x, (float) -at.z, (float) at.y));
					}
				}
			}
		}
		people = figures.size();
		lamps.sort(Comparator.comparingDouble(lamp -> lamp.place.lengthSquared()));
		flares = shine > 0.01f && !indoors ? lamps.size() : 0;
		int size = Math.max(1, people + flares) * MapRenderer.INSTANCE_BYTES;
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
			for (Transform figure : figures) {
				MapRenderer.put(out, figure, eye, 0);
			}
			for (int i = 0; i < flares; i++) {
				Lamp lamp = lamps.get(i);
				float far = lamp.place.length();
				float facing = lamp.beam == null ? 1 : Math.clamp(-lamp.beam.dot(lamp.place) / Math.max(far, 0.1f) * 1.4f, 0, 1);
				float fade = 1 - Math.clamp((far / GLOW_DISTANCE - 0.6f) / 0.4f, 0, 1);
				// Far flares grow a little, or they would fall between the pixels.
				out.putFloat(lamp.place.x).putFloat(lamp.place.y).putFloat(lamp.place.z).putFloat(lamp.glow * 1.3f + far * 0.006f);
				out.putFloat(0).putFloat(0).putFloat(0).putFloat(0).putFloat(0).putFloat(0).putFloat(0).putFloat(0);
				out.putFloat(lamp.colour.x).putFloat(lamp.colour.y).putFloat(lamp.colour.z).putFloat(facing * fade * shine);
			}
		}
		write(shine);
		ready = true;
	}

	private void write(float shine) {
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
			out.putVec4(new Vector4f(towards, 1 - weather.grey()));
			out.putVec4(warm.x, warm.y, warm.z, day);
			out.putVec4(new Vector4f(weather.skyTop(), weather.wet()));
			out.putVec4(new Vector4f(weather.skyBottom(), weather.grey()));
			out.putVec4(new Vector4f(light.div(grey), 0.7f));
			out.putVec4((float) (eye.x % 1000), System.nanoTime() / 1_000_000 % 600_000 / 1000f, (float) (eye.z % 1000), (float) eye.y);
			// Low sun lights more dust.
			out.putVec4((1 + 0.9f * weather.grey()) * (1 + 0.8f * (1 - high) * day) * (1 + 5 * weather.mist()), indoors ? 0 : weather.flash(), shine, weather.sand());
			out.putVec4(near.size(), fine ? 1 : 0, 1f / resolution(), indoors ? 1 : 0);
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
		boolean unit = RenderSystem.getDevice().getDeviceInfo().isZZeroToOne();
		try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(() -> "San Andreas shadows",
				RenderPassLayouts.DEPTH_ONLY, shadows.getDepthTextureView())) {
			for (int i = 0; i < 2; i++) {
				pass.setViewport(i * side, 0, side, side);
				Matrix4f matrix = unit ? new Matrix4f().translation(0, 0, 0.5f).scale(1, 1, 0.5f).mul(squares[i]) : squares[i];
				pass.setPipeline(RenderSystem.getCompiledPipeline(SHADOW, pass.activeSubpass()));
				pass.setUniform("DynamicTransforms", RenderSystem.getDynamicUniforms().writeTransform(matrix, new Vector4f(1), new Vector3f(),
						new Matrix4f()));
				renderer.drawShadows(pass, i);
				if (people > 0) {
					renderer.blank(pass);
					pass.setVertexBuffer(0, body.slice());
					pass.setVertexBuffer(1, instances.currentBuffer().slice());
					pass.draw(BODY_VERTICES, people, 0, 0);
				}
			}
		}
	}

	private RenderTarget copied(RenderTarget target) {
		copy = sized(copy, "San Andreas copy", target.width, target.height, false);
		copy.copyColorFrom(target);
		return copy;
	}

	/** Light and air over the opaque world, before water and glass. */
	void world(RenderTarget target) {
		if (!on() || !ready) {
			return;
		}
		shadows();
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
			pass.setVertexBuffer(1, instances.currentBuffer().slice((long) people * MapRenderer.INSTANCE_BYTES,
					(long) flares * MapRenderer.INSTANCE_BYTES));
			pass.draw(6, flares, BODY_VERTICES, 0);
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
		for (MappableRingBuffer buffer : new MappableRingBuffer[] {uniforms, instances}) {
			if (buffer != null) {
				buffer.close();
			}
		}
		for (RenderTarget target : new RenderTarget[] {shadows, copy, bloom[0], bloom[1]}) {
			if (target != null) {
				target.destroyBuffers();
			}
		}
	}
}
