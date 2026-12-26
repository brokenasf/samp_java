package run.samp.client.ui.hud;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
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

import run.samp.client.ui.Look;
import run.samp.client.ui.NameTags;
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
	/** Rows between a name and the text over it, and the height of a name with both bars. */
	private static final int GAP = 3;
	private static final int NAME = 22;
	/** Letters in a line of a bubble, and the shortest line that ends at a space. */
	private static final int BUBBLE_WIDTH = 36;
	private static final int BUBBLE_SHORT = 24;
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

	private record Bubble(People.Person player, String[] lines, int rgb, float distance, long until) {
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
				People.Person player = people.player(in.u16());
				int rgba = in.u32();
				float distance = in.real();
				int time = in.u32();
				if (player != null) {
					bubbles.put(player.id, new Bubble(player, wrap(in.string8()), rgba >>> 8, distance, System.nanoTime() + time * 1_000_000L));
				}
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

	/** Breaks a bubble into lines as the original does. */
	private static String[] wrap(String text) {
		List<String> lines = new ArrayList<>();
		for (String line : text.split("\n", -1)) {
			while (line.length() > BUBBLE_WIDTH) {
				int space = line.lastIndexOf(' ', BUBBLE_WIDTH);
				int end = space < BUBBLE_SHORT ? BUBBLE_WIDTH : space;
				lines.add(line.substring(0, end));
				line = line.substring(end).stripLeading();
			}
			lines.add(line);
		}
		return lines.toArray(String[]::new);
	}

	void draw(GuiGraphicsExtractor graphics) {
		float partial = Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(true);
		for (Label label : labels.values()) {
			Vec3 at = anchor(label, partial);
			if (at == null || at.distanceToSqr(eye) > label.distance * label.distance) {
				continue;
			}
			if (!label.behindWalls && --label.checkIn <= 0) {
				label.checkIn = SIGHT_FRAMES;
				label.visible = physics.sight(eye, at) > 0.97;
			}
			if (label.behindWalls || label.visible) {
				write(graphics, at, label.lines, label.rgb, label.player == NOBODY ? null : people.player(label.player), false);
			}
		}
		long now = System.nanoTime();
		bubbles.values().removeIf(bubble -> bubble.until < now);
		bubbles.forEach((id, bubble) -> {
			People.Person person = bubble.player;
			// The number may already belong to someone else.
			if (person.body != null && person == people.player(id)) {
				Vec3 head = person.body.getEyePosition(partial);
				double far = head.distanceTo(eye);
				if (far < bubble.distance) {
					write(graphics, NameTags.over(head, far), bubble.lines, bubble.rgb, person, true);
				}
			}
		});
	}

	private @Nullable Vec3 anchor(Label label, float partial) {
		float[] o = label.offset;
		if (label.player != NOBODY) {
			People.Person person = people.player(label.player);
			return person == null || person.body == null ? null : person.body.getPosition(partial).add(o[0], HEAD + o[2], -o[1]);
		}
		if (label.vehicle != NOBODY) {
			Traffic.Vehicle vehicle = traffic.vehicle(label.vehicle);
			return vehicle == null ? null : vehicle.point(o);
		}
		return new Vec3(o[0], o[2], -o[1]);
	}

	/** Texts over a player make room for the name: a bubble always stands on it, a label moves only when it would cover it. */
	private void write(GuiGraphicsExtractor graphics, Vec3 at, String[] lines, int rgb, People.@Nullable Person person, boolean bubble) {
		Vector4f p = projection.transform(new Vector4f((float) (at.x - eye.x), (float) (at.y - eye.y), (float) (at.z - eye.z), 1));
		if (p.w <= 0.1f) {
			return;
		}
		int x = Math.round((p.x / p.w + 1) / 2 * graphics.guiWidth());
		int y = Math.round((1 - p.y / p.w) / 2 * graphics.guiHeight()) - lines.length * LINE / (bubble ? 1 : 2);
		if (person != null && person.nameTop != People.NO_NAME) {
			int over = person.nameTop - GAP - lines.length * LINE;
			if (bubble || y > over && y < person.nameTop + NAME) {
				y = over;
				person.nameTop = over;
			}
		}
		Font font = Minecraft.getInstance().font;
		int colour = rgb;
		for (String line : lines) {
			Component text = Text.parse(line, colour);
			Look.tag(graphics, font, text, x, y);
			colour = Text.last(line, colour);
			y += LINE;
		}
	}

	void clear() {
		labels.clear();
		bubbles.clear();
	}
}
