package run.samp.client.ui.hud;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import org.jspecify.annotations.Nullable;

import run.samp.client.session.Session;
import run.samp.client.ui.Look;
import run.samp.client.ui.Notice;
import run.samp.client.ui.Words;

/** The map of the pause menu: dragged by the mouse, zoomed by the wheel, with zones, icons and players. The right button puts a mark. */
public final class MapScreen extends Screen {
	private static final float EDGE = 3000;
	private static final float MOST_ZOOM = 12;
	private static final float SAME = 30;
	/** The paper around the picture. */
	private static final int EDGE_WIDTH = 14;
	private static final int PAPER = 2;

	private final Hud hud;
	private final Session session;
	private final @Nullable Screen parent;
	private float east;
	private float north;
	private float zoom = 2.5f;
	private float @Nullable [] mark;

	public MapScreen(Hud hud, Session session, @Nullable Screen parent) {
		super(Component.literal(Words.of("map")));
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
		Look.paper(graphics, 0, 0, width, height, PAPER);
		float edge = EDGE_WIDTH * gui();
		hud.map(graphics, new Radar.View(w, h, w - edge, h - edge, east, north, scale(), 0, false), minecraft.player);
		String help = Words.of("map.help");
		graphics.text(font, help, (width - font.width(help)) / 2, height - EDGE_WIDTH + 2, Look.TITLE, false);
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
			Notice.show(Notice.Kind.WAYPOINT, Words.of("notice.waypoint"), Math.round(mark[0]) + ", " + Math.round(mark[1]));
		} else {
			Notice.show(Notice.Kind.WAYPOINT, Words.of("notice.no_waypoint"), "");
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
