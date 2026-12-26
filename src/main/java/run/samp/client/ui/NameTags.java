package run.samp.client.ui;

import java.util.HashMap;
import java.util.Map;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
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
	private static final int LINE = 6;
	/** The bars of Minecraft bosses, cut to the width of a name. */
	private static final int BOSS_WIDTH = 182;
	private static final int BOSS_HEIGHT = 5;
	private static final float FULL = 100;
	private static final String HEALTH = "boss_bar/red_";
	private static final String ARMOUR = "boss_bar/white_";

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
		Look.tag(graphics, font, Component.literal(name).withColor(person.colour & 0xFFFFFF), x, y - font.lineHeight);
		if (person.armour > 0) {
			bar(graphics, x, y + 1, person.armour, ARMOUR);
			y += LINE;
		}
		bar(graphics, x, y + 1, person.health, HEALTH);
		if (person.body.away()) {
			graphics.text(font, "⌛", x - BAR / 2 - font.width("⌛") - 2, y, -1);
		}
	}

	private static void bar(GuiGraphicsExtractor graphics, int x, int y, float value, String kind) {
		part(graphics, x - BAR / 2, y, BAR, kind + "background");
		part(graphics, x - BAR / 2, y, Math.round(BAR * Math.clamp(value / FULL, 0, 1)), kind + "progress");
	}

	private static void part(GuiGraphicsExtractor graphics, int x, int y, int width, String sprite) {
		if (width > 0) {
			graphics.blitSprite(GuiPipeline.TEXTURED, Identifier.withDefaultNamespace(sprite), BOSS_WIDTH, BOSS_HEIGHT, 0, 0, x, y, width, BOSS_HEIGHT);
		}
	}

	void clear() {
		sights.clear();
	}
}
