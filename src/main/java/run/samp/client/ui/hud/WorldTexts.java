package run.samp.client.ui.hud;

import java.util.ArrayList;
import java.util.Comparator;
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
	/** Most lines and fewest letters of a text on a board. */
	private static final int BOARD_LINES = 6;
	private static final int BOARD_LETTERS = 3;

	private static final class Label {
		final String[] lines;
		final int rgb;
		final float[] offset;
		final float distance;
		final boolean behindWalls;
		final int player;
		final int vehicle;
		/** Size and place of a text that may get a board; its empty lines at both ends do not count. */
		final int first;
		final int count;
		final int width;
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
			int from = 0;
			int to = lines.length;
			while (from < to && Text.plain(lines[from]).isBlank()) {
				from++;
			}
			while (to > from && Text.plain(lines[to - 1]).isBlank()) {
				to--;
			}
			first = from;
			count = to - from;
			int widest = 0;
			int letters = 0;
			for (String line : lines) {
				String plain = Text.plain(line);
				widest = Math.max(widest, Minecraft.getInstance().font.width(plain));
				letters += plain.strip().length();
			}
			width = letters < BOARD_LETTERS || player != NOBODY || vehicle != NOBODY ? 0 : widest;
		}

		/** Short and long texts stay plain, or the street becomes a wall of wood. */
		boolean board(GuiGraphicsExtractor graphics) {
			return Board.on() && width > 0 && count <= BOARD_LINES && width <= graphics.guiWidth() / 2;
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
			Vec3 at = label.board(graphics) ? null : anchor(label, partial);
			if (at != null && seen(label, at)) {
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

	private boolean seen(Label label, Vec3 at) {
		if (at.distanceToSqr(eye) > label.distance * label.distance) {
			return false;
		}
		if (!label.behindWalls && --label.checkIn <= 0) {
			label.checkIn = SIGHT_FRAMES;
			label.visible = physics.sight(eye, at) > 0.97;
		}
		return label.behindWalls || label.visible;
	}

	/** Texts on boards, the nearest last. */
	void boards(GuiGraphicsExtractor graphics) {
		record Placed(Label label, Vec3 at, double far) {
		}
		List<Placed> placed = new ArrayList<>();
		for (Label label : labels.values()) {
			Vec3 at = label.board(graphics) ? anchor(label, 0) : null;
			if (at != null && seen(label, at)) {
				placed.add(new Placed(label, at, at.distanceToSqr(eye)));
			}
		}
		placed.sort(Comparator.comparingDouble(Placed::far).reversed());
		placed.forEach(one -> board(graphics, one.at, one.label));
	}

	private void board(GuiGraphicsExtractor graphics, Vec3 at, Label label) {
		int[] point = point(graphics, at);
		if (point == null) {
			return;
		}
		int top = point[1] - label.lines.length * LINE / 2;
		Font font = Minecraft.getInstance().font;
		Board.draw(graphics, point[0] - label.width / 2, top + label.first * LINE, label.width, label.count * LINE - 1);
		int colour = label.rgb;
		for (int i = 0; i < label.lines.length; i++) {
			Component text = Text.parse(label.lines[i], colour);
			graphics.text(font, text, point[0] - font.width(text) / 2, top + i * LINE, -1);
			colour = Text.last(label.lines[i], colour);
		}
	}

	/** The place in units of the interface; null behind the camera. */
	private int @Nullable [] point(GuiGraphicsExtractor graphics, Vec3 at) {
		Vector4f p = projection.transform(new Vector4f((float) (at.x - eye.x), (float) (at.y - eye.y), (float) (at.z - eye.z), 1));
		return p.w <= 0.1f ? null
				: new int[] {Math.round((p.x / p.w + 1) / 2 * graphics.guiWidth()), Math.round((1 - p.y / p.w) / 2 * graphics.guiHeight())};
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
		int[] point = point(graphics, at);
		if (point == null) {
			return;
		}
		int x = point[0];
		int y = point[1] - lines.length * LINE / (bubble ? 1 : 2);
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
