package run.samp.client.ui;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.stream.IntStream;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.Window;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.client.CameraType;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;

import run.samp.client.Samp;
import run.samp.client.ui.edit.WorldScreen;
import run.samp.client.ui.hud.MapScreen;
import run.samp.client.ui.tuning.ColourScreen;
import run.samp.client.world.combat.Arsenal;
import run.samp.client.world.tuning.Tuning;
import run.samp.net.FakeServer;
import run.samp.net.message.HudMessages;
import run.samp.net.raknet.Bits;

/** Pictures of the interface in the look of Minecraft, and the choice of weapons in its slots. */
public final class LookTest implements FabricClientGameTest {
	private static final int KATANA = 8;
	private static final int GRENADE = 16;
	private static final int DEAGLE = 24;
	private static final int SHOTGUN = 25;
	private static final int M4 = 31;
	private static final int SNIPER = 34;
	private static final int CAR = 20;
	private static final int OTHER = 5;
	/** Place of the weapon in the packet on foot, below the two bits of the answer keys. */
	private static final int WEAPON = 36;

	private ClientGameTestContext context;
	private FakeServer server;

	@Override
	public void runTest(ClientGameTestContext context) {
		if (System.getenv("SAMP_QUICK") != null || System.getenv("SAMP_LIVE") != null) {
			return;
		}
		this.context = context;
		try (FakeServer server = new FakeServer()) {
			this.server = server;
			server.still = true;
			run();
		} catch (IOException error) {
			throw new IllegalStateException(error);
		}
	}

	private void run() {
		context.setScreen(() -> new NickScreen(new TitleScreen(), "samp://127.0.0.1:" + server.port()));
		shot("look-nick");
		context.runOnClient(client -> Samp.connect(new TitleScreen(), "samp://127.0.0.1:" + server.port(), "Look_Tester"));
		context.waitFor(client -> client.gui.screen() instanceof ClassScreen, 1200);
		context.runOnClient(client -> Samp.session().requestSpawn());
		context.waitFor(client -> server.log.contains("spawned"), 200);
		context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
		context.waitTicks(20);
		context.waitFor(client -> Samp.session().settled(), 1200);

		weapons();
		covered();
		people();
		dialogs();
		menu();
		editor();
		colours();
		map();
		car();
		sea();
		context.runOnClient(client -> client.disconnectFromWorld(Component.literal("done")));
		context.waitFor(client -> client.level == null && client.getSingleplayerServer() == null && Samp.session() == null, 400);
		context.setScreen(TitleScreen::new);
	}

	// ---------- weapons ----------

	private void weapons() {
		server.push(21, new Bits());
		int[][] given = {{KATANA, 1}, {DEAGLE, 21}, {SHOTGUN, 30}, {M4, 500}, {GRENADE, 3}};
		for (int[] weapon : given) {
			give(weapon[0], weapon[1]);
		}
		server.push(14, new Bits().f32(65));
		server.push(66, new Bits().f32(45));
		server.push(30, new Bits().u8(1));
		server.push(133, new Bits().u8(3));
		context.waitTicks(4);
		check(weapon() == GRENADE, "the last given weapon is held: " + weapon());
		context.getInput().pressKey(options -> options.keyHotbarSlots[1]);
		sent(KATANA);
		context.getInput().scroll(-1);
		sent(DEAGLE);
		context.getInput().pressKey(options -> options.keyHotbarSlots[4]);
		sent(M4);
		context.getInput().pressKey(options -> options.keyHotbarSlots[8]);
		context.waitTicks(3);
		check(weapon() == M4, "an empty slot changes nothing");
		shot("look-hud");

		server.push(15, new Bits().u8(0));
		context.waitTicks(4);
		context.getInput().pressKey(options -> options.keyHotbarSlots[1]);
		context.waitTicks(3);
		check(weapon() == M4, "a frozen player has changed the weapon");
		server.push(15, new Bits().u8(1));

		for (int[] weapon : new int[][] {{4, 1}, {28, 900}, {SNIPER, 12}, {35, 4}, {41, 2500}, {12, 1}, {46, 1}}) {
			give(weapon[0], weapon[1]);
		}
		server.push(14, new Bits().f32(176));
		server.push(66, new Bits().f32(100));
		server.push(67, new Bits().u32(M4));
		context.waitTicks(25);
		int most = context.computeOnClient(client -> Samp.session().combat().arsenal.row().size());
		check(most == Arsenal.SHOWN, "slots shown: " + most);
		shot("look-hud-full");
	}

	private void give(int weapon, int ammo) {
		server.push(22, new Bits().u32(weapon).u32(ammo));
	}

	private int weapon() {
		return context.computeOnClient(client -> Samp.session().combat().arsenal.weapon());
	}

	/** The weapon is in the hand and in the packets to the server. */
	private void sent(int weapon) {
		context.waitTicks(6);
		check(weapon() == weapon, "expected the weapon " + weapon + ", held " + weapon());
		check((server.foot[WEAPON] & 63) == weapon, "the server was told about " + (server.foot[WEAPON] & 63) + ", not " + weapon);
	}

	/** A textdraw in the place of the slots hides them until the weapon changes. */
	private void covered() {
		server.push(134, box(1, 250, 390, 425));
		context.waitTicks(45);
		shot("look-textdraw");
		context.getInput().pressKey(options -> options.keyHotbarSlots[2]);
		shot("look-textdraw-change");
		server.push(135, new Bits().u16(1));
	}

	private static Bits box(int id, float left, float right, float y) {
		byte[] raw = "Speed 120".getBytes(Bits.TEXT);
		return new Bits().u16(id).u8(17).f32(0.3f).f32(1.4f).u32(-1).f32(right).f32(0).u32(0x90000000).u8(0).u8(1).u32(0xFF000000).u8(1).u8(0)
				.f32(left).f32(y).u16(0).f32(0).f32(0).f32(0).f32(1).u16(0).u16(0).u16(raw.length).raw(raw);
	}

	// ---------- people ----------

	private void people() {
		for (int id = 6; id < 40; id++) {
			server.push(137, new Bits().u16(id).u32(0x3388FFFF + id * 0x05030000).u8(0).string8("Player_Number" + id));
		}
		server.push(55, new Bits().u16(OTHER).u16(7).u8(M4));
		server.push(55, new Bits().u16(8).u16(OTHER).u8(KATANA));
		server.push(55, new Bits().u16(0xFFFF).u16(9).u8(54));
		server.push(59, new Bits().u16(OTHER).u32(0xFFFF00FF).f32(30).u32(60_000).string8("Пойдём на Гроув, там все свои и никто не мешает"));
		for (int i = 0; i < 4; i++) {
			server.foot(OTHER, 2495.3f, -1683, 13.4f, 180, 0, DEAGLE);
			context.waitTicks(3);
		}
		context.runOnClient(client -> {
			client.player.setYRot(180);
			client.player.setXRot(-8);
		});
		context.waitFor(client -> Samp.session().settled(), 400);
		shot("look-names");
		context.getInput().pressKey(options -> options.keyPlayerList);
		await(ScoreScreen.class);
		cursor(320, 200);
		shot("look-players");
		press(InputConstants.KEY_ESCAPE);
	}

	// ---------- windows ----------

	private void dialogs() {
		dialog(1, 0, "{FF8800}Правила", "Да", "Нет", "Первая строка\n\n{FF0000}Красная\nтоже красная {FFFFFF}белая\tс табуляцией\n"
				+ "Очень длинная строка, которая не помещается в окно и поэтому переносится, сколько бы слов в ней ни было написано автором сервера.");
		dialog(2, 1, "Имя", "Далее", "", "Введите имя");
		dialog(3, 3, "Авторизация", "Войти", "Выход", "{FFFFFF}Аккаунт найден.\n\nВведите {00FF00}пароль{FFFFFF}:");
		dialog(4, 2, "Список", "Выбрать", "Назад", "{00FF00}Первый\n\nВторой\nТретий");
		dialog(5, 4, "Таблица", "Выбрать", "Назад", "{FFFF00}Нож\t$100\nПистолет\t\t$2000");
		StringBuilder rows = new StringBuilder("Оружие\tЦена\tНаличие");
		for (int i = 0; i < 60; i++) {
			rows.append("\nПозиция ").append(i).append("\t$").append(i * 100).append(i % 2 == 0 ? "\t{00FF00}да" : "\t{FF0000}нет");
		}
		dialog(6, 5, "Магазин", "Купить", "Закрыть", rows.toString());
	}

	private void dialog(int id, int style, String title, String first, String second, String text) {
		server.push(61, FakeServer.dialog(id, style, title, first, second, text));
		await(DialogScreen.class);
		if (style == 1 || style == 3) {
			context.getInput().typeChars("secret");
		}
		cursor(320, 230);
		shot("look-dialog-" + style);
		press(InputConstants.KEY_RETURN);
		context.waitFor(client -> server.log.stream().anyMatch(line -> line.startsWith("dialog " + id + " 1 ")), 100);
	}

	private void menu() {
		Bits menu = new Bits().u8(3).u32(1);
		cell(menu, "Shop").f32(40).f32(150).f32(120).f32(60).u32(1);
		for (int i = 0; i < 12; i++) {
			menu.u32(i == 1 ? 0 : 1);
		}
		cell(menu, "Item").u8(3);
		cell(cell(cell(menu, "Water"), "Sold out"), "Burger");
		cell(menu, "Price").u8(3);
		cell(cell(cell(menu, "$1"), "$2"), "$3");
		server.push(76, menu);
		server.push(77, new Bits().u8(3));
		await(MenuScreen.class);
		press(InputConstants.KEY_DOWN);
		shot("look-menu");
		press(InputConstants.KEY_RETURN);
		context.waitFor(client -> server.log.contains("menu row 2"), 100);
	}

	private static Bits cell(Bits out, String text) {
		return out.raw(Arrays.copyOf(text.getBytes(Bits.TEXT), 32));
	}

	private void editor() {
		server.push(117, new Bits().bit(false).u16(3));
		await(WorldScreen.class);
		shot("look-editor");
		press(InputConstants.KEY_ESCAPE);
		context.waitTicks(3);
	}

	/** The table of the tuning shop, drawn without the shop. */
	private void colours() {
		context.setScreen(() -> {
			int[] palette = IntStream.range(0, 64).toArray();
			HudMessages.Menu menu = new HudMessages.Menu(0, "Colours", 40, 120, true, new boolean[12], List.of());
			ColourScreen colours = new ColourScreen(Samp.session().tuning(), new Tuning.Page(menu, palette), Samp.session().map());
			return new Screen(Component.literal("colours")) {
				@Override
				protected void init() {
					colours.init(width, height);
				}

				@Override
				public void extractRenderState(GuiGraphicsExtractor graphics) {
					colours.extractRenderState(graphics);
				}
			};
		});
		shot("look-colours");
		press(InputConstants.KEY_ESCAPE);
	}

	private void map() {
		context.getInput().pressKey(options -> Samp.MAP);
		await(MapScreen.class);
		context.waitTicks(5);
		cursor(400, 150);
		context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_RIGHT);
		shot("look-map");
		press(InputConstants.KEY_ESCAPE);
	}

	// ---------- other places ----------

	private void car() {
		server.push(70, new Bits().u16(CAR).u8(0));
		context.waitTicks(15);
		int held = weapon();
		context.getInput().pressKey(options -> options.keyHotbarSlots[2]);
		context.getInput().scroll(-1);
		context.waitTicks(3);
		check(weapon() == held, "the driver has changed the weapon");
		context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_BACK));
		shot("look-car");
		context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
		server.push(71, new Bits());
		context.waitTicks(50);
	}

	private void sea() {
		server.push(12, FakeServer.vector(new Bits(), 3100, -1900, -8));
		context.waitTicks(2);
		context.getInput().holdKeyFor(InputConstants.KEY_C, 100);
		shot("look-breath");
	}

	// ---------- tools ----------

	/** Moves the cursor to a point of the 640x448 screen. */
	private void cursor(float x, float y) {
		double[] at = context.computeOnClient(client -> {
			Window window = client.getWindow();
			return new double[] {x / 640 * window.getScreenWidth(), y / 448 * window.getScreenHeight()};
		});
		context.getInput().setCursorPos(at[0], at[1]);
		context.waitTicks(2);
	}

	private void press(int key) {
		context.getInput().pressKey(key);
		context.waitTicks(2);
	}

	private void shot(String name) {
		context.waitTicks(3);
		context.takeScreenshot(name);
	}

	private void await(Class<? extends Screen> type) {
		context.waitFor(client -> type.isInstance(client.gui.screen()), 200);
		context.waitTicks(2);
	}

	private static void check(boolean condition, String what) {
		if (!condition) {
			throw new AssertionError(what);
		}
	}
}
