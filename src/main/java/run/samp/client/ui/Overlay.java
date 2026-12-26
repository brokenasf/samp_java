package run.samp.client.ui;

import java.util.HashMap;
import java.util.Map;

import com.mojang.blaze3d.platform.Window;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.network.chat.Component;

import org.jspecify.annotations.Nullable;

import run.samp.client.session.Session;
import run.samp.client.ui.edit.Editor;
import run.samp.client.ui.edit.WorldScreen;
import run.samp.client.ui.hud.Hud;
import run.samp.client.ui.textdraw.GameTexts;
import run.samp.client.ui.textdraw.Lettering;
import run.samp.client.ui.textdraw.Textdraws;
import run.samp.client.world.People;
import run.samp.client.world.Physics;
import run.samp.client.world.Skins;
import run.samp.client.world.Traffic;
import run.samp.client.ui.tuning.ColourScreen;
import run.samp.client.world.tuning.Tuning;
import run.samp.gta.map.GtaMap;
import run.samp.gta.model.Sprites;
import run.samp.net.message.HudMessages.Menu;
import run.samp.net.message.HudMessages.Selection;
import run.samp.net.message.HudMessages;
import run.samp.net.message.Messages;
import run.samp.net.raknet.Bits;

/**
 * Everything the server draws over the world, and the screen that owns the cursor: a dialog, then a menu, then the class selection
 * or the textdraw selection. A closed screen gives way to the next one.
 */
public final class Overlay implements AutoCloseable {
	private static final int CLICK_TEXTDRAW = 83;
	private static final int DIALOG_ANSWER = 62;
	private static final int MENU_ROW = 132;
	private static final int MENU_EXIT = 140;
	private static final int NOTE = 0xA9C4E4;
	private static final int BLACK = 0xFF000000;
	/** Share of the screen under each bar of the film mode. */
	private static final int BARS = 8;

	private final Minecraft client = Minecraft.getInstance();
	private final Session session;
	private final Lettering letters;
	private final Textdraws textdraws;
	private final GameTexts texts;
	private final Hud hud;
	private final NameTags tags;
	private final People people;
	private final Skins skins;
	private final Map<Integer, Menu> menus = new HashMap<>();
	private final Editor editor;
	private final SelectScreen select;
	private final ClassScreen classes;
	private String server = "";
	/** Black bars of the film mode. */
	private boolean wide;
	private @Nullable DialogScreen dialog;
	private @Nullable MenuScreen menu;
	private final GtaMap map;
	/** Page of the tuning shop and the screen that shows it. */
	private Tuning.@Nullable Page page;
	private @Nullable Screen shop;

	public Overlay(Session session, GtaMap map, Sprites sprites, People people, Traffic traffic, Physics physics, Skins skins) {
		this.session = session;
		this.map = map;
		letters = new Lettering(sprites.sheets);
		textdraws = new Textdraws(map, sprites, letters, skins);
		texts = new GameTexts(letters);
		hud = new Hud(map, sprites, textdraws, people, traffic, physics, skins);
		tags = new NameTags(people, physics);
		this.people = people;
		this.skins = skins;
		editor = new Editor(session, session.objects(), people);
		select = new SelectScreen(this);
		classes = new ClassScreen(session, this);
	}

	/** False for messages of other systems. */
	public boolean handle(int id, Bits in) {
		switch (id) {
			case 134 -> textdraws.show(HudMessages.textdraw(in));
			case 135 -> textdraws.hide(HudMessages.textdrawId(in));
			case 105 -> textdraws.text(HudMessages.textdrawId(in), HudMessages.textdrawText(in));
			case CLICK_TEXTDRAW -> {
				Selection selection = HudMessages.selection(in);
				editor.close();
				if (selection.enabled()) {
					textdraws.select(selection);
					tick();
				} else {
					cancel();
				}
			}
			case 61 -> show(Messages.dialog(in));
			case 111 -> wide = in.u8() != 0;
			case 27 -> {
				unselect();
				editor.select();
				tick();
			}
			case 28 -> {
				editor.close();
				tick();
			}
			case 116 -> {
				editor.editAccessory(in.u32());
				tick();
			}
			case 117 -> {
				unselect();
				editor.editObject(in.bit(), in.u16());
				tick();
			}
			// Known messages with nothing to show; docs/protocol.md tells why for each.
			case 33, 48, 64, 92, 102, 104, 112, 125, 150 -> {
			}
			case 73 -> texts.show(HudMessages.gameText(in));
			case 76 -> {
				Menu created = HudMessages.menu(in);
				menus.put(created.id(), created);
			}
			case 77 -> {
				Menu shown = menus.get(HudMessages.menuId(in));
				if (shown != null) {
					menu = new MenuScreen(shown, this::choose, this::leaveMenu);
					tick();
				}
			}
			case 78 -> {
				if (menus.containsKey(HudMessages.menuId(in))) {
					menu = null;
					tick();
				}
			}
			default -> {
				return hud.handle(id, in);
			}
		}
		return true;
	}

	/** The original client ignores a dialog without a title or a text, even one that closes the current. */
	private void show(Messages.Dialog data) {
		if (data.title().isEmpty() || data.body().isEmpty()) {
			return;
		}
		dialog = data.id() < 0 ? null : new DialogScreen(this, data);
		tick();
	}

	private void note(String text) {
		client.gui.hud.getChat().addClientSystemMessage(Component.literal(text).withColor(NOTE));
	}

	private void unselect() {
		if (textdraws.selecting()) {
			cancel();
		}
	}

	public Editor editor() {
		return editor;
	}

	public Hud hud() {
		return hud;
	}

	/** Rules of the game mode that concern the screen. */
	public void rules(Messages.Init init) {
		tags.rules(init.tags(), init.tagDistance());
		server = init.name();
	}

	/** Text of the game itself, in one of the styles of the server texts. */
	public void message(String text, int time, int style) {
		texts.show(new HudMessages.GameText(style, time, text));
	}

	public void prepare(CameraRenderState camera) {
		hud.prepare(camera);
		tags.prepare(camera);
		editor.prepare(camera);
	}

	/** Without a status the indicators of the player are hidden. */
	public void draw(GuiGraphicsExtractor graphics, Hud.@Nullable Status status) {
		// They would cross the words about the death.
		if (!session.mourning()) {
			if (status != null) {
				hud.boards(graphics);
			}
			tags.draw(graphics);
		}
		if (wide) {
			int bar = graphics.guiHeight() / BARS;
			graphics.fill(0, 0, graphics.guiWidth(), bar, BLACK);
			graphics.fill(0, graphics.guiHeight() - bar, graphics.guiWidth(), graphics.guiHeight(), BLACK);
		}
		if (status != null) {
			hud.draw(graphics, status);
		}
		float dark = session.tuning().darkness();
		if (dark > 0) {
			graphics.fill(0, 0, graphics.guiWidth(), graphics.guiHeight(), Math.round(dark * 255) << 24);
		}
		float[] pointer = null;
		if (client.gui.screen() instanceof SelectScreen) {
			Window window = client.getWindow();
			pointer = pixels(client.mouseHandler.getScaledXPos(window), client.mouseHandler.getScaledYPos(window));
		}
		textdraws.draw(graphics, pointer);
		texts.draw(graphics);
	}

	private float[] pixels(double x, double y) {
		float scale = client.getWindow().getGuiScale();
		return new float[] {(float) x * scale, (float) y * scale};
	}

	// ---------- screens ----------

	private @Nullable Screen wanted() {
		return dialog != null ? dialog : menu != null ? menu : shop() != null ? shop : session.selecting() ? classes : editor.screen() != null ? editor.screen()
				: textdraws.selecting() ? select : null;
	}

	private @Nullable Screen shop() {
		Tuning tuning = session.tuning();
		if (page != tuning.page()) {
			page = tuning.page();
			shop = page == null ? null : page.palette() != null ? new ColourScreen(tuning, page, map)
					: new MenuScreen(page.menu(), tuning::choose, tuning::back);
		}
		return shop;
	}

	public boolean asking() {
		return dialog != null;
	}

	public boolean selecting() {
		return textdraws.selecting();
	}

	/**
	 * Keeps the right screen open; the pause menu and the chat are left alone, except that a dialog closes the chat. The loading screen
	 * waits for blocks around the camera, which this world does not have.
	 */
	public void tick() {
		Screen wanted = wanted();
		Screen now = client.gui.screen();
		boolean own = now == null || now instanceof SelectScreen || now instanceof DialogScreen || now instanceof MenuScreen
				|| now instanceof ColourScreen || now instanceof WorldScreen || now instanceof LevelLoadingScreen && session.joined();
		if (now != wanted && (own || wanted != null && wanted == dialog && (now instanceof ChatScreen || now instanceof ScoreScreen))) {
			client.gui.setScreen(wanted);
		} else if (now == null) {
			while (client.options.keyPlayerList.consumeClick()) {
				client.gui.setScreen(new ScoreScreen(session, people, skins, server));
			}
		}
	}

	void answer(Messages.Dialog data, boolean accepted, int item, String input) {
		dialog = null;
		session.transmit(DIALOG_ANSWER, new Bits().u16(data.id()).u8(accepted ? 1 : 0).u16(item).string8(input));
		tick();
	}

	/** Coordinates are in interface pixels. */
	void click(double x, double y) {
		float[] at = pixels(x, y);
		int id = textdraws.selecting() ? textdraws.hit(at[0], at[1]) : HudMessages.NO_TEXTDRAW;
		if (id != HudMessages.NO_TEXTDRAW) {
			session.transmit(CLICK_TEXTDRAW, new Bits().u16(id));
		}
	}

	void escape() {
		if (textdraws.selecting()) {
			cancel();
		} else {
			client.gui.setScreen(new PauseScreen(true));
		}
	}

	/** The original client reports every cancellation, also one asked by the server. */
	private void cancel() {
		textdraws.select(new Selection(false, 0));
		session.transmit(CLICK_TEXTDRAW, new Bits().u16(HudMessages.NO_TEXTDRAW));
		tick();
	}

	void choose(int row) {
		menu = null;
		session.transmit(MENU_ROW, new Bits().u8(row));
		tick();
	}

	void leaveMenu() {
		menu = null;
		session.transmit(MENU_EXIT, new Bits());
		tick();
	}

	// ---------- life ----------

	/** Test hook: every visible picture is loaded. */
	public boolean settled() {
		return textdraws.settled();
	}

	/** Forgets what belongs to the current game mode; an open dialog stays, as in the original client. */
	public void clear() {
		textdraws.clear();
		texts.clear();
		hud.clear();
		tags.clear();
		editor.forget();
		wide = false;
		menus.clear();
		menu = null;
	}

	@Override
	public void close() {
		textdraws.close();
		letters.close();
		hud.close();
	}
}
