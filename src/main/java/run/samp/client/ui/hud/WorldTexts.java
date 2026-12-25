package run.samp.client.ui.hud;

import java.util.HashMap;
import java.util.Map;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;

import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.jspecify.annotations.Nullable;

import run.samp.client.ui.Text;
import run.samp.client.world.People;
import run.samp.client.world.Physics;
import run.samp.client.world.Traffic;
import run.samp.net.message.HudMessages;
import run.samp.net.raknet.Bits;

/** 3D text labels and chat bubbles: they hang in the world, but are drawn flat at a constant size. */
final class WorldTexts {
	private static final int NOBODY = 0xFFFF;
	private static final int LINE = 9;
	private static final double HEAD = 2.3;
	/** A label is checked for walls once in so many frames. */
	private static final int SIGHT_FRAMES = 10;

	private static final class Label {
		final String[] lines;
		final int rgb;
		final float[] offset;
		final float distance;
		final boolean behindWalls;
		final int player;
		final int vehicle;
		boolean visible;
		int checkIn;

		Label(String text, int rgb, float[] offset, float distance, boolean behindWalls, int player, int vehicle) {
			lines = text.split("\n", -1);
			this.rgb = rgb;
			this.offset = offset;
			this.distance = distance;
			this.behindWalls = behindWalls;
			this.player = player;
			this.vehicle = vehicle;
		}
	}

	private record Bubble(String text, int rgb, float distance, long until) {
	}

	private final People people;
	private final Traffic traffic;
	private final Physics physics;
	private final Map<Integer, Label> labels = new HashMap<>();
	private final Map<Integer, Bubble> bubbles = new HashMap<>();
	private final Matrix4f projection = new Matrix4f();
	private Vec3 eye = Vec3.ZERO;

	WorldTexts(People people, Traffic traffic, Physics physics) {
		this.people = people;
		this.traffic = traffic;
		this.physics = physics;
	}

	/** False when the message belongs to someone else. */
	boolean handle(int id, Bits in) {
		switch (id) {
			case 36 -> {
				int index = in.u16();
				int rgba = in.u32();
				float[] position = in.vector();
				float distance = in.real();
				// The flag asks for a check of walls, in spite of its name in the original source.
				boolean checked = in.u8() != 0;
				int player = in.u16();
				int vehicle = in.u16();
				labels.put(index, new Label(HudMessages.compressed(in, 2048), rgba >>> 8, position, distance, !checked, player, vehicle));
			}
			case 58 -> labels.remove(in.u16());
			case 59 -> {
				int player = in.u16();
				int rgba = in.u32();
				float distance = in.real();
				int time = in.u32();
				bubbles.put(player, new Bubble(in.string8(), rgba >>> 8, distance, System.nanoTime() + time * 1_000_000L));
			}
			default -> {
				return false;
			}
		}
		return true;
	}

	void prepare(CameraRenderState camera) {
		projection.set(camera.projectionMatrix).mul(camera.viewRotationMatrix);
		eye = camera.pos;
	}

	void draw(GuiGraphicsExtractor graphics) {
		for (Label label : labels.values()) {
			Vec3 at = anchor(label);
			if (at == null || at.distanceToSqr(eye) > label.distance * label.distance) {
				continue;
			}
			if (!label.behindWalls && --label.checkIn <= 0) {
				label.checkIn = SIGHT_FRAMES;
				label.visible = physics.sight(eye, at) > 0.97;
			}
			if (label.behindWalls || label.visible) {
				write(graphics, at, label.lines, label.rgb);
			}
		}
		long now = System.nanoTime();
		bubbles.values().removeIf(bubble -> bubble.until < now);
		bubbles.forEach((id, bubble) -> {
			People.Person person = people.player(id);
			if (person != null && person.body != null) {
				Vec3 at = person.body.position().add(0, HEAD + 0.2, 0);
				if (at.distanceToSqr(eye) < bubble.distance * bubble.distance) {
					write(graphics, at, new String[] {bubble.text}, bubble.rgb);
				}
			}
		});
	}

	private @Nullable Vec3 anchor(Label label) {
		float[] o = label.offset;
		if (label.player != NOBODY) {
			People.Person person = people.player(label.player);
			return person == null || person.body == null ? null : person.body.position().add(o[0], HEAD + o[2], -o[1]);
		}
		if (label.vehicle != NOBODY) {
			Traffic.Vehicle vehicle = traffic.vehicle(label.vehicle);
			return vehicle == null ? null : vehicle.point(o);
		}
		return new Vec3(o[0], o[2], -o[1]);
	}

	private void write(GuiGraphicsExtractor graphics, Vec3 at, String[] lines, int rgb) {
		Vector4f p = projection.transform(new Vector4f((float) (at.x - eye.x), (float) (at.y - eye.y), (float) (at.z - eye.z), 1));
		if (p.w <= 0.1f) {
			return;
		}
		int x = Math.round((p.x / p.w + 1) / 2 * graphics.guiWidth());
		int y = Math.round((1 - p.y / p.w) / 2 * graphics.guiHeight()) - lines.length * LINE / 2;
		Font font = Minecraft.getInstance().font;
		int colour = rgb;
		for (String line : lines) {
			Component text = Text.parse(line, colour);
			graphics.centeredText(font, text, x, y, -1);
			colour = Text.last(line, colour);
			y += LINE;
		}
	}

	void clear() {
		labels.clear();
		bubbles.clear();
	}
}
