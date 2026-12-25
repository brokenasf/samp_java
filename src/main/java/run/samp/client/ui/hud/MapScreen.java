package run.samp.client.ui.hud;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import org.jspecify.annotations.Nullable;

import run.samp.client.session.Session;

/** The map of the pause menu: dragged by the mouse, zoomed by the wheel, with zones, icons and players. The right button puts a mark. */
public final class MapScreen extends Screen {
	private static final float EDGE = 3000;
	private static final float MOST_ZOOM = 12;
	private static final float SAME = 30;

	private final Hud hud;
	private final Session session;
	private final @Nullable Screen parent;
	private float east;
	private float north;
	private float zoom = 2.5f;
	private float @Nullable [] mark;

	public MapScreen(Hud hud, Session session, @Nullable Screen parent) {
		super(Component.literal("Карта"));
		this.hud = hud;
		this.session = session;
		this.parent = parent;
		mark = hud.waypoint();
		if (minecraft.player != null) {
			east = (float) minecraft.player.getX();
			north = (float) -minecraft.player.getZ();
		}
	}

	/** Window pixels per metre. */
	private float scale() {
		return minecraft.getWindow().getHeight() / (2 * EDGE) * zoom;
	}

	private float gui() {
		return minecraft.getWindow().getGuiScale();
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics) {
		super.extractRenderState(graphics);
		if (minecraft.player == null) {
			return;
		}
		float w = minecraft.getWindow().getWidth() / 2f;
		float h = minecraft.getWindow().getHeight() / 2f;
		hud.map(graphics, new Radar.View(w, h, w, h, east, north, scale(), 0, false), minecraft.player);
		graphics.centeredText(font, "Мышь — двигать, колесо — масштаб, правая кнопка — метка, Esc — назад", width / 2, height - 14, -1);
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
		float metres = gui() / scale();
		east = Math.clamp(east - (float) dx * metres, -EDGE, EDGE);
		north = Math.clamp(north + (float) dy * metres, -EDGE, EDGE);
		return true;
	}

	@Override
	public boolean mouseScrolled(double x, double y, double dx, double dy) {
		float[] before = place(x, y);
		zoom = Math.clamp(zoom * (float) Math.pow(1.2, dy), 1, MOST_ZOOM);
		float[] after = place(x, y);
		east = Math.clamp(east + before[0] - after[0], -EDGE, EDGE);
		north = Math.clamp(north + before[1] - after[1], -EDGE, EDGE);
		return true;
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean twice) {
		if (!event.isRightMouse()) {
			return super.mouseClicked(event, twice);
		}
		float[] at = place(event.x(), event.y());
		// The second click on the mark takes it away, as in the original menu.
		mark = mark != null && Math.hypot(mark[0] - at[0], mark[1] - at[1]) * scale() < SAME ? null : at;
		hud.waypoint(mark);
		if (mark != null) {
			session.marked(mark[0], mark[1]);
		}
		return true;
	}

	/** Game axes under a point of the interface. */
	private float[] place(double x, double y) {
		return new float[] {east + (float) (x - width / 2.0) * gui() / scale(), north - (float) (y - height / 2.0) * gui() / scale()};
	}

	@Override
	public void onClose() {
		minecraft.gui.setScreen(parent);
	}
}
