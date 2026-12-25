package run.samp.client.ui.edit;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import run.samp.client.ui.textdraw.Patch;
import run.samp.gta.map.Transform;

/** A free cursor over the world: the right button turns the camera, the movement keys walk. */
public abstract class WorldScreen extends Screen {
	private static final int RIGHT_BUTTON = 1;
	private static final float THICK = 1.5f;

	final Editor editor;

	WorldScreen(Editor editor, String title) {
		super(Component.literal(title));
		this.editor = editor;
	}

	/** Window pixels in a unit of the interface. */
	float gui() {
		return minecraft.getWindow().getGuiScale();
	}

	/** Point of the window at the given distance along an axis of the object; null behind the camera. */
	float[] end(Transform at, int axis, float metres) {
		int c = axis * 3;
		float length = (float) Math.sqrt(at.m[c] * at.m[c] + at.m[c + 1] * at.m[c + 1] + at.m[c + 2] * at.m[c + 2]);
		float part = length == 0 ? 0 : metres / length;
		return editor.project(at.x + at.m[c] * part, at.y + at.m[c + 1] * part, at.z + at.m[c + 2] * part, minecraft.getWindow().getWidth(),
				minecraft.getWindow().getHeight());
	}

	static void line(GuiGraphicsExtractor graphics, float[] a, float[] b, int argb) {
		float dx = b[0] - a[0];
		float dy = b[1] - a[1];
		float length = (float) Math.sqrt(dx * dx + dy * dy);
		if (length > 0) {
			float nx = -dy / length * THICK;
			float ny = dx / length * THICK;
			Patch.draw(graphics, new float[] {a[0] - nx, a[1] - ny, 0, 0, b[0] - nx, b[1] - ny, 0, 0, b[0] + nx, b[1] + ny, 0, 0, a[0] + nx, a[1] + ny, 0, 0},
					null, argb, null);
		}
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
		if (event.button() == RIGHT_BUTTON) {
			editor.look(dx * gui(), dy * gui());
			return true;
		}
		return super.mouseDragged(event, dx, dy);
	}

	private boolean walk(KeyEvent event, boolean down) {
		for (KeyMapping key : new KeyMapping[] {minecraft.options.keyUp, minecraft.options.keyDown, minecraft.options.keyLeft, minecraft.options.keyRight}) {
			if (key.matches(event)) {
				key.setDown(down);
				return true;
			}
		}
		return false;
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (minecraft.options.keyChat.matches(event)) {
			minecraft.gui.openChatScreen(ChatComponent.ChatMethod.MESSAGE);
			return true;
		}
		if (minecraft.options.keyCommand.matches(event)) {
			minecraft.gui.openChatScreen(ChatComponent.ChatMethod.COMMAND);
			return true;
		}
		return walk(event, true) || super.keyPressed(event);
	}

	@Override
	public boolean keyReleased(KeyEvent event) {
		return walk(event, false) || super.keyReleased(event);
	}

	@Override
	public void removed() {
		KeyMapping.releaseAll();
	}

	/** The overlay takes the screen away on its next tick. */
	@Override
	public void onClose() {
		editor.close();
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics) {
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
