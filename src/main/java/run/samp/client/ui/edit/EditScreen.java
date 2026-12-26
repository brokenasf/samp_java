package run.samp.client.ui.edit;

import java.util.EnumMap;
import java.util.Map;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import org.jspecify.annotations.Nullable;

import run.samp.client.ui.Look;
import run.samp.client.ui.Words;
import run.samp.gta.map.Transform;

/** Three axes with handles over the edited object, and the buttons of the editor. */
final class EditScreen extends WorldScreen {
	private static final int[] COLOURS = {0xFF9999CC, 0xFFCC9999, 0xFF99CC99};
	private static final String[] LETTERS = {"X", "Y", "Z"};
	private static final Identifier BACK = Identifier.withDefaultNamespace("widget/button");
	private static final Identifier HOVERED = Identifier.withDefaultNamespace("widget/button_highlighted");
	private static final Identifier HELD = Identifier.withDefaultNamespace("widget/button_disabled");
	/** Length of an axis for every metre to the camera. */
	private static final float LENGTH = 0.125f;
	/** Half of a handle in units of the interface. */
	private static final int HANDLE = 7;
	private static final int BUTTON = 64;
	private static final int GAP = 4;

	private final Map<Editor.Mode, Button> modes = new EnumMap<>(Editor.Mode.class);
	/** Both ends of each axis in window pixels, the handle first. */
	private final float @Nullable [][][] axes = new float[3][][];
	private int held = -1;
	/** The held axis lies across the window, and its handle is on the left or upper end. */
	private boolean across;
	private boolean reversed;

	EditScreen(Editor editor) {
		super(editor, Words.of("edit.title"));
	}

	@Override
	protected void init() {
		modes.clear();
		int count = editor.accessory() ? 5 : 4;
		int x = (width - count * (BUTTON + GAP) + GAP) / 2;
		x = mode(Words.of("edit.move"), Editor.Mode.MOVE, x);
		x = mode(Words.of("edit.turn"), Editor.Mode.TURN, x);
		if (editor.accessory()) {
			x = mode(Words.of("edit.scale"), Editor.Mode.SCALE, x);
		}
		button(Words.of("edit.save"), x, editor::save);
		button(Words.of("edit.cancel"), x + BUTTON + GAP, editor::close);
		mark();
	}

	private int mode(String text, Editor.Mode mode, int x) {
		modes.put(mode, button(text, x, () -> {
			editor.mode(mode);
			mark();
		}));
		return x + BUTTON + GAP;
	}

	private Button button(String text, int x, Runnable action) {
		return addRenderableWidget(Button.builder(Component.literal(text), b -> action.run()).bounds(x, height - 40, BUTTON, 20).build());
	}

	/** The button of the current mode looks pressed. */
	private void mark() {
		modes.forEach((mode, button) -> button.active = mode != editor.mode());
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics) {
		super.extractRenderState(graphics);
		graphics.centeredText(font, Words.of("edit.help"), width / 2, height - 14, -1);
		place();
		int hovered = handle(minecraft.mouseHandler.getScaledXPos(minecraft.getWindow()), minecraft.mouseHandler.getScaledYPos(minecraft.getWindow()));
		for (int axis = 0; axis < 3; axis++) {
			if (axes[axis] != null) {
				line(graphics, axes[axis][0], axes[axis][1], COLOURS[axis]);
			}
		}
		for (int axis = 0; axis < 3; axis++) {
			if (axes[axis] != null) {
				int x = Math.round(axes[axis][0][0] / gui());
				int y = Math.round(axes[axis][0][1] / gui());
				Look.sprite(graphics, axis == held ? HELD : held < 0 && axis == hovered ? HOVERED : BACK, x - HANDLE, y - HANDLE, 2 * HANDLE, 2 * HANDLE);
				graphics.centeredText(font, LETTERS[axis], x, y - 4, COLOURS[axis]);
			}
		}
	}

	private void place() {
		Transform frame = editor.frame();
		for (int axis = 0; axis < 3; axis++) {
			float length = frame == null ? 0 : (float) editor.away(frame) * LENGTH;
			float[] a = frame == null ? null : end(frame, axis, length);
			float[] b = frame == null ? null : end(frame, axis, -length);
			axes[axis] = a == null || b == null ? null : new float[][] {a, b};
		}
	}

	float @Nullable [] handle(int axis) {
		return axes[axis] == null ? null : axes[axis][0];
	}

	/** Number of the handle under a point of the interface, or -1. */
	private int handle(double x, double y) {
		for (int axis = 0; axis < 3; axis++) {
			float[][] ends = axes[axis];
			if (ends != null && Math.abs(ends[0][0] / gui() - x) <= HANDLE && Math.abs(ends[0][1] / gui() - y) <= HANDLE) {
				return axis;
			}
		}
		return -1;
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean twice) {
		if (super.mouseClicked(event, twice)) {
			return true;
		}
		held = event.isLeftMouse() ? handle(event.x(), event.y()) : -1;
		if (held < 0) {
			return false;
		}
		float[] a = axes[held][0];
		float[] b = axes[held][1];
		across = Math.abs(a[0] - b[0]) > Math.abs(a[1] - b[1]);
		reversed = across ? a[0] < b[0] : a[1] < b[1];
		return true;
	}

	/** A handle follows its axis on the window; a rotation wants the mouse to go across it, as in the original. */
	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
		if (held < 0 || !event.isLeftMouse()) {
			return super.mouseDragged(event, dx, dy);
		}
		double way = across != (editor.mode() == Editor.Mode.TURN) ? dx : dy;
		if (way != 0 && editor.frame() != null) {
			editor.drag(held, (float) (reversed ? -way : way) * gui());
		}
		return true;
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		if (event.isLeftMouse()) {
			held = -1;
		}
		return super.mouseReleased(event);
	}

	@Override
	public boolean mouseScrolled(double x, double y, double dx, double dy) {
		editor.zoom(dy);
		return true;
	}

	@Override
	public void removed() {
		super.removed();
		held = -1;
	}
}
