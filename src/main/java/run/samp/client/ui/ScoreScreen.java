package run.samp.client.ui;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import run.samp.client.session.Session;
import run.samp.client.world.People;
import run.samp.net.raknet.Bits;

/** Players of the server with numbers, scores and pings; a double click tells the server about one of them. */
final class ScoreScreen extends Screen {
	private static final int REQUEST = 155;
	private static final int CLICK = 23;
	private static final long RENEW = 3000;
	private static final int WIDTH = 360;
	private static final int HEAD = 34;
	private static final int ROW = 12;
	/** Left edges of the number, name, score and ping. */
	private static final int[] COLUMNS = {8, 44, 240, 310};
	private static final String[] TITLES = {"score.id", "score.name", "score.score", "score.ping"};
	private static final int BACK = 0xC0101418;
	private static final int LINE = 0x30FFFFFF;
	private static final int TITLE = 0xFF95B0D0;
	private static final int GREY = 0xFFBEBEBE;

	private final Session session;
	private final People people;
	private final String server;
	private long asked;
	private int first;

	ScoreScreen(Session session, People people, String server) {
		super(Component.literal(Words.of("score.title")));
		this.session = session;
		this.people = people;
		this.server = server;
	}

	/** The own player first, the others by numbers, as in the original. */
	private List<People.Person> rows() {
		List<People.Person> rows = new ArrayList<>(people.players());
		rows.removeIf(person -> person.bot || person == people.own);
		rows.sort(Comparator.comparingInt(person -> person.id));
		rows.addFirst(people.own);
		return rows;
	}

	private int left() {
		return (width - WIDTH) / 2;
	}

	private int top() {
		return height / 10;
	}

	private int visible() {
		return Math.max(1, (height - 2 * top() - HEAD) / ROW);
	}

	@Override
	public void tick() {
		long now = System.currentTimeMillis();
		if (now - asked > RENEW) {
			asked = now;
			session.transmit(REQUEST, new Bits());
		}
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics) {
		super.extractRenderState(graphics);
		double mouseX = minecraft.mouseHandler.getScaledXPos(minecraft.getWindow());
		double mouseY = minecraft.mouseHandler.getScaledYPos(minecraft.getWindow());
		List<People.Person> rows = rows();
		int left = left();
		int top = top();
		int shown = Math.min(visible(), rows.size());
		first = Math.clamp(first, 0, rows.size() - shown);
		graphics.fill(left, top, left + WIDTH, top + HEAD + visible() * ROW + 4, BACK);
		graphics.text(font, font.plainSubstrByWidth(server, WIDTH - 110), left + 8, top + 7, GREY);
		String count = Words.of("score.count", rows.size());
		graphics.text(font, count, left + WIDTH - 8 - font.width(count), top + 7, GREY);
		for (int i = 0; i < TITLES.length; i++) {
			graphics.text(font, Words.of(TITLES[i]), left + COLUMNS[i], top + HEAD - 12, TITLE);
		}
		for (int i = 0; i < shown; i++) {
			People.Person person = rows.get(first + i);
			int y = top + HEAD + i * ROW;
			if (row(mouseX, mouseY) == i) {
				graphics.fill(left, y, left + WIDTH, y + ROW, LINE);
			}
			int colour = 0xFF000000 | person.colour;
			String[] cells = {String.valueOf(Math.max(0, person.id)), person.name, String.valueOf(person.score), String.valueOf(person.ping)};
			for (int c = 0; c < cells.length; c++) {
				graphics.text(font, cells[c], left + COLUMNS[c], y + 2, colour);
			}
		}
	}

	private int row(double x, double y) {
		double at = y - top() - HEAD;
		return x < left() || x > left() + WIDTH || at < 0 || at >= visible() * ROW ? -1 : (int) (at / ROW);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean twice) {
		int row = first + row(event.x(), event.y());
		List<People.Person> rows = rows();
		if (twice && event.isLeftMouse() && row >= first && row < rows.size()) {
			session.transmit(CLICK, new Bits().u16(rows.get(row).id).u8(0));
			onClose();
			return true;
		}
		return super.mouseClicked(event, twice);
	}

	@Override
	public boolean mouseScrolled(double x, double y, double across, double along) {
		first -= (int) Math.signum(along) * 3;
		return true;
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (minecraft.options.keyPlayerList.matches(event)) {
			onClose();
			return true;
		}
		return super.keyPressed(event);
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics) {
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
