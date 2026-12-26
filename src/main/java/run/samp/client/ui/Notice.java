package run.samp.client.ui;

import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.toasts.Toast;
import net.minecraft.client.gui.components.toasts.ToastManager;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;

/** Short messages of the mod itself in the look of advancements. What the server says stays in the chat. */
public final class Notice implements Toast {
	/** A new message takes the place of the shown one of its kind. The pictures are textures: outside a world items may be not ready. */
	public enum Kind {
		CONNECTION("ender_pearl"), LOST("barrier"), WAYPOINT("filled_map"), PICTURE("painting"), SKY("clock_00");

		private final Identifier icon;

		Kind(String item) {
			icon = Identifier.withDefaultNamespace("textures/item/" + item + ".png");
		}
	}

	private static final Identifier BACK = Identifier.withDefaultNamespace("toast/advancement");
	private static final int SHOWN = 4000;
	/** A text of several lines replaces the title after this time, as in the advancements of Minecraft. */
	private static final int TITLE_SHOWN = 1500;
	private static final int TITLE = 0xFFFFFF00;
	private static final int ICON = 16;
	private static final int LEFT = 30;
	private static final int WIDTH = 125;
	private static final int LINE = 9;
	private static final int LINES = 3;

	private final Kind kind;
	private String title = "";
	private String text = "";
	private boolean fresh;
	private long since;
	private Visibility wanted = Visibility.SHOW;

	private Notice(Kind kind) {
		this.kind = kind;
	}

	/** The text may be empty. */
	public static void show(Kind kind, String title, String text) {
		ToastManager toasts = Minecraft.getInstance().gui.toastManager();
		Notice notice = toasts.getToast(Notice.class, kind);
		if (notice == null) {
			notice = new Notice(kind);
			toasts.addToast(notice);
		}
		notice.title = title;
		notice.text = text;
		notice.fresh = true;
	}

	/** Test hook: title and text shown for this kind now, or an empty string. */
	public static String shown(Kind kind) {
		Notice notice = Minecraft.getInstance().gui.toastManager().getToast(Notice.class, kind);
		return notice == null ? "" : notice.title + "|" + notice.text;
	}

	@Override
	public Object getToken() {
		return kind;
	}

	@Override
	public Visibility getWantedVisibility() {
		return wanted;
	}

	@Override
	public void update(ToastManager manager, long visibleFor) {
		if (fresh) {
			since = visibleFor;
			fresh = false;
		}
		wanted = visibleFor - since < SHOWN * manager.getNotificationDisplayTimeMultiplier() ? Visibility.SHOW : Visibility.HIDE;
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, Font font, long visibleFor) {
		Look.sprite(graphics, BACK, 0, 0, width(), height());
		int top = (height() - ICON) / 2;
		graphics.blit(kind.icon, top, top, top + ICON, top + ICON, 0, 1, 0, 1);
		List<FormattedCharSequence> lines = font.split(FormattedText.of(text), WIDTH);
		if (lines.size() == 1) {
			graphics.text(font, title, LEFT, 7, TITLE, false);
			graphics.text(font, lines.getFirst(), LEFT, 18, -1, false);
		} else if (lines.isEmpty() || visibleFor - since < TITLE_SHOWN) {
			write(graphics, font, font.split(FormattedText.of(title), WIDTH), TITLE);
		} else {
			write(graphics, font, lines, -1);
		}
	}

	private void write(GuiGraphicsExtractor graphics, Font font, List<FormattedCharSequence> lines, int argb) {
		int count = Math.min(lines.size(), LINES);
		int y = (height() - count * LINE) / 2 + 1;
		for (int i = 0; i < count; i++) {
			graphics.text(font, lines.get(i), LEFT, y + i * LINE, argb, false);
		}
	}
}
