package run.samp.client.ui.edit;

import java.util.Locale;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.MouseButtonEvent;

import run.samp.client.ui.Words;
import run.samp.client.world.SampObject;
import run.samp.gta.map.Transform;

/** Choice of an object of the server: the one under the cursor shows its axes and number. */
final class PickScreen extends WorldScreen {
	private static final int AXES = 0xFFCC9999;
	private static final int LABEL = 0xFFD47B75;

	PickScreen(Editor editor) {
		super(editor, Words.of("pick.title"));
	}

	private int under(double x, double y) {
		return editor.under(x * gui(), y * gui(), minecraft.getWindow().getWidth(), minecraft.getWindow().getHeight());
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics) {
		super.extractRenderState(graphics);
		graphics.centeredText(font, Words.of("pick.help"), width / 2, height - 14, -1);
		int id = under(minecraft.mouseHandler.getScaledXPos(minecraft.getWindow()), minecraft.mouseHandler.getScaledYPos(minecraft.getWindow()));
		SampObject object = editor.object(id);
		if (object == null) {
			return;
		}
		Transform at = object.placement.transform;
		for (int axis = 0; axis < 3; axis++) {
			float[] a = end(at, axis, 1);
			float[] b = end(at, axis, -1);
			if (a != null && b != null) {
				line(graphics, a, b, AXES);
			}
		}
		float[] middle = end(at, 0, 0);
		if (middle != null) {
			int x = Math.round(middle[0] / gui());
			int y = Math.round(middle[1] / gui());
			graphics.centeredText(font, "[id: " + id + ", type: " + object.placement.model.id() + "]", x, y, LABEL);
			graphics.centeredText(font, String.format(Locale.ROOT, "Distance: %.2fm", editor.away(at)), x, y + font.lineHeight, LABEL);
		}
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		if (event.isLeftMouse()) {
			editor.choose(under(event.x(), event.y()));
			return true;
		}
		return super.mouseReleased(event);
	}
}
