package run.samp.client.ui;

import java.util.HashMap;
import java.util.Map;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.phys.Vec3;

import org.joml.Matrix4f;
import org.joml.Vector4f;

import run.samp.client.world.People;
import run.samp.client.world.Physics;

/** Names with numbers, health and armour over the heads of other players. */
public final class NameTags {
	/** Above the eyes, and higher with the distance, as in the original. */
	private static final double LIFT = 0.2;
	private static final double LIFT_BY_DISTANCE = 0.0475;
	private static final int SIGHT_FRAMES = 10;
	private static final double CLEAR = 0.97;
	private static final int BAR = 30;
	private static final int BAR_HEIGHT = 4;
	private static final int LINE = 5;
	private static final float FULL = 100;
	private static final int HEALTH = 0xFFB92228;
	private static final int NO_HEALTH = 0xFF4B0B14;
	private static final int ARMOUR = 0xFFC8C8C8;
	private static final int NO_ARMOUR = 0xFF282828;
	private static final int BLACK = 0xFF000000;

	private record Sight(boolean clear, int frame) {
	}

	private final People people;
	private final Physics physics;
	private final Matrix4f projection = new Matrix4f();
	/** Results of the wall checks by player, renewed once in some frames. */
	private final Map<People.Person, Sight> sights = new HashMap<>();
	private Vec3 eye = Vec3.ZERO;
	private boolean enabled = true;
	private float distance = 60;
	private int frame;

	NameTags(People people, Physics physics) {
		this.people = people;
		this.physics = physics;
	}

	void rules(boolean shown, float range) {
		enabled = shown;
		distance = range;
	}

	void prepare(CameraRenderState camera) {
		projection.set(camera.projectionMatrix).mul(camera.viewRotationMatrix);
		eye = camera.pos;
	}

	void draw(GuiGraphicsExtractor graphics) {
		frame++;
		people.players().forEach(person -> person.nameTop = People.NO_NAME);
		if (!enabled) {
			return;
		}
		float partial = Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(true);
		for (People.Person person : people.players()) {
			if (person.body == null || !person.tag || person.bot) {
				continue;
			}
			Vec3 head = person.body.getEyePosition(partial);
			double far = head.distanceTo(eye);
			if (far <= distance && clear(person, head)) {
				tag(graphics, person, over(head, far));
			}
		}
	}

	/** The point over the eyes where the name stands. */
	public static Vec3 over(Vec3 head, double far) {
		return head.add(0, LIFT + far * LIFT_BY_DISTANCE, 0);
	}

	private boolean clear(People.Person person, Vec3 head) {
		Sight sight = sights.get(person);
		if (sight == null || frame - sight.frame >= SIGHT_FRAMES) {
			sight = new Sight(physics.sight(eye, head) > CLEAR, frame);
			sights.put(person, sight);
		}
		return sight.clear;
	}

	private void tag(GuiGraphicsExtractor graphics, People.Person person, Vec3 at) {
		Vector4f p = projection.transform(new Vector4f((float) (at.x - eye.x), (float) (at.y - eye.y), (float) (at.z - eye.z), 1));
		if (p.w <= 0.1f) {
			return;
		}
		int x = Math.round((p.x / p.w + 1) / 2 * graphics.guiWidth());
		int y = Math.round((1 - p.y / p.w) / 2 * graphics.guiHeight());
		Font font = Minecraft.getInstance().font;
		person.nameTop = y - font.lineHeight;
		String name = person.name + " (" + person.id + ")";
		graphics.text(font, name, x - font.width(name) / 2, y - font.lineHeight, BLACK | person.colour);
		if (person.armour > 0) {
			bar(graphics, x, y + 1, person.armour, ARMOUR, NO_ARMOUR);
			y += LINE;
		}
		bar(graphics, x, y + 1, person.health, HEALTH, NO_HEALTH);
		if (person.body.away()) {
			graphics.text(font, "⌛", x - BAR / 2 - font.width("⌛") - 2, y - 2, -1);
		}
	}

	private static void bar(GuiGraphicsExtractor graphics, int x, int y, float value, int full, int empty) {
		int left = x - BAR / 2;
		graphics.fill(left - 1, y - 1, left + BAR + 1, y + BAR_HEIGHT, BLACK);
		graphics.fill(left, y, left + BAR, y + BAR_HEIGHT - 1, empty);
		graphics.fill(left, y, left + Math.round(BAR * Math.clamp(value / FULL, 0, 1)), y + BAR_HEIGHT - 1, full);
	}

	void clear() {
		sights.clear();
	}
}
