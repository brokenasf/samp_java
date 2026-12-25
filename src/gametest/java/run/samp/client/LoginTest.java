package run.samp.client;

import java.io.IOException;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.Window;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;

import org.jspecify.annotations.Nullable;

import run.samp.client.ui.ClassScreen;
import run.samp.client.ui.DialogScreen;
import run.samp.client.ui.MenuScreen;
import run.samp.client.ui.SelectScreen;
import run.samp.net.FakeServer;
import run.samp.net.raknet.Bits;

/** Goes through the login of a typical server: textdraws, dialogs, menus, cameras and spawns. */
public final class LoginTest implements FabricClientGameTest {
	private static final int WHITE = 0xFFFFFFFF;
	private static final int BLACK = 0xFF000000;
	private static final int BUTTON = 12;
	/** The same car as its neighbour, painted differently. */
	private static final int OTHER_COLOURS = 15;

	private ClientGameTestContext context;
	private FakeServer server;

	@Override
	public void runTest(ClientGameTestContext context) {
		if (System.getenv("SAMP_QUICK") != null) {
			return;
		}
		this.context = context;
		try (FakeServer server = new FakeServer()) {
			this.server = server;
			run();
		} catch (IOException error) {
			throw new IllegalStateException(error);
		}
	}

	private void run() {
		context.runOnClient(client -> Samp.connect(new TitleScreen(), "samp://127.0.0.1:" + server.port(), "Carl_Tester"));
		context.waitFor(client -> server.log.stream().anyMatch(line -> line.startsWith("join")), 1200);
		server.push(124, new Bits().u32(1));
		server.push(157, FakeServer.vector(new Bits(), 2520, -1720, 40));
		server.push(158, FakeServer.vector(new Bits(), 2490, -1670, 13).u8(2));
		textdraws();
		select(true);
		await(SelectScreen.class);
		context.waitFor(client -> Samp.session().settled(), 1200);
		context.waitTicks(10);
		cursor(320, 20);
		shot("login-textdraws");
		float[] spectated = server.spectated;
		check(spectated != null && Math.abs(spectated[0] - 2520) < 0.1 && Math.abs(spectated[1] + 1720) < 0.1 && Math.abs(spectated[2] - 40) < 0.1,
				"spectator position");

		cursor(320, 372);
		shot("login-hover");
		context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
		expect("textdraw " + BUTTON);
		cursor(320, 20);
		int before = server.log.size();
		context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
		context.waitTicks(5);
		check(server.log.size() == before, "a click beside the textdraws was sent: " + server.log);

		dialogs();
		chat();
		server.push(105, new Bits().u16(2).u16(6).raw("~g~OK!".getBytes(Bits.TEXT)));
		server.push(135, new Bits().u16(BUTTON));
		menus();

		press(InputConstants.KEY_ESCAPE);
		expect("textdraw 65535");
		check(screen() == null, "selection stayed open");
		select(true);
		await(SelectScreen.class);
		server.log.clear();
		select(false);
		expect("textdraw 65535");
		check(!server.log.contains("class 0"), "class selection opened while spectating");
		spawns();
		context.runOnClient(client -> client.disconnectFromWorld(Component.literal("done")));
		context.waitFor(client -> client.level == null && client.getSingleplayerServer() == null && Samp.session() == null, 400);
		// The test runner postpones the disconnect, so the title screen set by the game is already gone.
		context.setScreen(TitleScreen::new);
	}

	// ---------- textdraws ----------

	private void textdraws() {
		text(1, 17, 1, 0.5f, 2, 300, 0, 60, 40, WHITE, 0x90000000, 1, 0, "Style one: a, b~n~~r~red ~g~green ~b~~h~blue~n~123 $45");
		text(2, 24, 3, 0.6f, 2.4f, 0, 200, 320, 40, 0xFF00C8FF, 0, 0, 2, "00:45~n~_");
		text(3, 24, 2, 0.4f, 1.6f, 0, 300, 320, 110, WHITE, 0, 2, 0, "MACHO AMMO 2026");
		text(4, 28, 0, 0.8f, 2.4f, 0, 0, 620, 60, 0xFFC0FF80, 0, 0, 1, "gothic");
		text(5, 17, 1, 0.3f, 1.2f, 430, 0, 210, 150, 0xFFF0F0F0, 0xA0402000, 0, 1, "Добро пожаловать! ~y~Введите пароль, чтобы продолжить игру на сервере");
		text(6, 8, 1, 0.3f, 1.2f, 0, 0, 320, 210, WHITE, 0, 0, 1, "fixed iii www 111");
		text(7, 16, 1, 0.3f, 1.2f, 640, 0, 20, 420, WHITE, 0, 0, 0, "broken ~r tilde");
		picture(8, 4, 210, 240, 40, 40, 0, WHITE, "LD_BEAT:chit");
		picture(9, 4, 260, 240, 64, 40, 0, WHITE, "ld_tatt:8poker");
		picture(10, 4, 370, 240, -40, 40, 0, 0xFF8080FF, "hud:radar_police");
		picture(11, 5, 380, 230, 60, 60, 1225, WHITE, "_");
		picture(13, 5, 450, 230, 60, 60, 411, WHITE, "_");
		picture(14, 5, 520, 230, 60, 60, 7, WHITE, "_");
		picture(OTHER_COLOURS, 5, 450, 295, 60, 60, 411, WHITE, "_");
		text(16, 16, 1, 0.3f, 1.2f, 640, 0, 20, 400, WHITE, 0, 0, 1, "~k~~CONVERSATION_YES~ ~k~~PED_SPRINT~ ~k~~GROUP_CONTROL_BWD~");
		server.push(134, draw(BUTTON, 25, 2, 0.4f, 1.8f, 20, 120, 320, 360, WHITE, 0xC0208020, 0, 0, true, 0, "MACHO"));
		text(17, 16, 1, 0.3f, 1.2f, 640, 0, 20, 380, 0xFF40A040, 0, 0, 1, "base ~h~brighter ~h~twice ~b~blue ~h~brighter");
	}

	private void text(int id, int flags, int style, float width, float height, float lineWidth, float lineHeight, float x, float y, int colour,
			int box, int outline, int shadow, String text) {
		server.push(134, draw(id, flags, style, width, height, lineWidth, lineHeight, x, y, colour, box, outline, shadow, false, 0, text));
	}

	private void picture(int id, int style, float x, float y, float width, float height, int model, int colour, String text) {
		server.push(134, draw(id, 16, style, 0, 0, width, height, x, y, colour, 0, 0, 0, false, model, text));
	}

	/** Colours are ABGR, as on the wire. */
	private static Bits draw(int id, int flags, int style, float width, float height, float lineWidth, float lineHeight, float x, float y,
			int colour, int box, int outline, int shadow, boolean selectable, int model, String text) {
		byte[] raw = text.getBytes(Bits.TEXT);
		return new Bits().u16(id).u8(flags).f32(width).f32(height).u32(colour).f32(lineWidth).f32(lineHeight).u32(box).u8(shadow).u8(outline)
				.u32(style == 5 ? 0x80404040 : BLACK).u8(style).u8(selectable ? 1 : 0).f32(x).f32(y).u16(model).f32(-10).f32(0).f32(-30).f32(1)
				.u16(id == OTHER_COLOURS ? 6 : 3).u16(1).u16(raw.length).raw(raw);
	}

	private void select(boolean on) {
		server.push(83, new Bits().bit(on).u32(0xFFC000FF));
	}

	// ---------- dialogs ----------

	private void dialogs() {
		dialog(1, 0, "{FF8800}Правила", "Да", "Нет", "Первая строка\n\n{FF0000}Красная\nтоже красная {FFFFFF}белая\tс табуляцией\n"
				+ "Очень длинная строка, которая не помещается в окно и поэтому переносится, сколько бы слов в ней ни было написано автором сервера.");
		shot("dialog-message");
		press(InputConstants.KEY_RETURN);
		expect("dialog 1 1 -1 ");
		await(SelectScreen.class);

		dialog(2, 1, "Имя", "Далее", "", "Введите имя");
		context.getInput().typeChars("Привет CJ");
		shot("dialog-input");
		press(InputConstants.KEY_RETURN);
		expect("dialog 2 1 -1 Привет CJ");

		dialog(3, 3, "Авторизация", "Войти", "Выход", "{FFFFFF}Аккаунт найден.\n\nВведите {00FF00}пароль{FFFFFF}:");
		context.getInput().typeChars("secret");
		shot("dialog-password");
		context.clickScreenButton("Выход");
		expect("dialog 3 0 -1 secret");

		dialog(4, 2, "Список", "Выбрать", "Назад", "{00FF00}Первый\n\nВторой\nТретий");
		press(InputConstants.KEY_DOWN);
		shot("dialog-list");
		press(InputConstants.KEY_RETURN);
		expect("dialog 4 1 1 Второй");

		dialog(5, 4, "Таблица", "Выбрать", "Назад", "{FFFF00}Нож\t$100\nПистолет\t\t$2000");
		shot("dialog-table");
		press(InputConstants.KEY_ESCAPE);
		expect("dialog 5 0 0 Нож");

		StringBuilder rows = new StringBuilder("Оружие\tЦена\tНаличие");
		for (int i = 0; i < 60; i++) {
			rows.append("\nПозиция ").append(i).append("\t$").append(i * 100).append(i % 2 == 0 ? "\t{00FF00}да" : "\t{FF0000}нет");
		}
		dialog(6, 5, "Магазин", "Купить", "Закрыть", rows.toString());
		for (int i = 0; i < 40; i++) {
			press(InputConstants.KEY_DOWN);
		}
		shot("dialog-headers");
		press(InputConstants.KEY_RETURN);
		expect("dialog 6 1 40 Позиция 40");

		dialog(7, 0, "Окно", "OK", "", "Закроется само");
		server.push(61, FakeServer.dialog(-1, 0, " ", " ", " ", " "));
		await(SelectScreen.class);
		context.waitTicks(5);
		check(server.log.stream().noneMatch(line -> line.startsWith("dialog 7")), "a closed dialog was answered");
	}

	private void dialog(int id, int style, String title, String first, String second, String text) {
		server.push(61, FakeServer.dialog(id, style, title, first, second, text));
		await(DialogScreen.class);
		context.waitTicks(3);
	}

	/** The chat opens over the selection, a dialog replaces it, and the selection returns. */
	private void chat() {
		context.getInput().pressKey(options -> options.keyChat);
		await(ChatScreen.class);
		context.waitTicks(5);
		context.getInput().typeChars("привет");
		press(InputConstants.KEY_RETURN);
		expect("chat привет");
		await(SelectScreen.class);
		context.getInput().pressKey(options -> options.keyChat);
		await(ChatScreen.class);
		dialog(8, 0, "Поверх чата", "OK", "", "Текст");
		press(InputConstants.KEY_RETURN);
		expect("dialog 8 1 -1 ");
		await(SelectScreen.class);
	}

	private void menus() {
		Bits menu = new Bits().u8(3).u32(1);
		cell(menu, "Shop").f32(40).f32(200).f32(120).f32(60).u32(1);
		for (int i = 0; i < 12; i++) {
			menu.u32(i == 1 ? 0 : 1);
		}
		cell(menu, "Item").u8(3);
		cell(cell(cell(menu, "Water"), "Sold out"), "Burger");
		cell(menu, "Price").u8(3);
		cell(cell(cell(menu, "$1"), "$2"), "$3");
		server.push(76, menu);
		server.push(77, new Bits().u8(3));
		byte[] text = "~g~Welcome~n~~w~to the server".getBytes(Bits.TEXT);
		server.push(73, new Bits().u32(3).u32(5000).u32(text.length).raw(text));
		await(MenuScreen.class);
		press(InputConstants.KEY_DOWN);
		shot("menu-and-game-text");
		press(InputConstants.KEY_RETURN);
		expect("menu row 2");
		server.push(77, new Bits().u8(3));
		await(MenuScreen.class);
		press(InputConstants.KEY_ESCAPE);
		expect("menu exit");
		await(SelectScreen.class);
	}

	private static Bits cell(Bits out, String text) {
		return out.raw(java.util.Arrays.copyOf(text.getBytes(Bits.TEXT), 32));
	}

	// ---------- spawns ----------

	private void spawns() {
		for (int id = 1; id <= 14; id++) {
			server.push(135, new Bits().u16(id));
		}
		server.push(68, FakeServer.spawn(new Bits()));
		server.push(124, new Bits().u32(0));
		expect("spawned");
		context.waitTicks(20);
		check(screen() == null, "a screen is open after the spawn");
		// From behind the mod has a camera of its own, so the one of the server is looked for from the eyes.
		context.runOnClient(client -> client.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON));
		check(context.computeOnClient(client -> Samp.session().view(1)) == null, "the camera of the login stayed");
		Vec3 feet = context.computeOnClient(client -> client.player.position());
		check(feet.y > 11 && feet.y < 14, "did not land on the street: " + feet);

		server.push(124, new Bits().u32(1));
		server.push(126, new Bits().u16(5).u8(1));
		context.waitTicks(20);
		context.waitFor(client -> Samp.session().settled(), 1200);
		shot("spectate-player");
		server.push(82, FakeServer.vector(FakeServer.vector(new Bits().bit(true), 2480, -1690, 30), 2520, -1690, 30).u32(1000).u8(2));
		server.push(82, FakeServer.vector(FakeServer.vector(new Bits().bit(false), 2495, -1670, 13), 2495, -1670, 13).u32(1).u8(2));
		context.waitTicks(40);
		check(Math.abs(server.spectated[0] - 2520) < 0.1, "the camera did not finish its way: " + server.spectated[0]);
		server.log.clear();
		server.push(124, new Bits().u32(0));
		expect("spawned");

		server.log.clear();
		server.push(74, new Bits());
		server.push(14, new Bits().f32(0));
		expect("death 255 65535");
		expect("class 0");
		await(ClassScreen.class);
		context.waitTicks(10);
		shot("class-after-death");
		press(InputConstants.KEY_ESCAPE);
		check(screen() instanceof PauseScreen, "no pause menu");
		context.runOnClient(client -> client.gui.setScreen(null));
		await(ClassScreen.class);
		press(InputConstants.KEY_RETURN);
		expect("spawned");

		server.log.clear();
		server.push(14, new Bits().f32(0));
		expect("spawned");
		check(!server.log.contains("class 0"), "a known class was requested again");
		server.log.clear();
		server.push(40, new Bits());
		await(null);
		server.push(139, FakeServer.init());
		expect("class 0");
		await(ClassScreen.class);
		server.push(129, new Bits().u32(2));
		expect("spawned");
	}

	// ---------- tools ----------

	/** Moves the cursor to a point of the 640x448 screen. */
	private void cursor(float x, float y) {
		double[] at = context.computeOnClient(client -> {
			Window window = client.getWindow();
			return new double[] {x / 640 * window.getScreenWidth(), y / 448 * window.getScreenHeight()};
		});
		context.getInput().setCursorPos(at[0], at[1]);
		context.waitTicks(3);
	}

	private void press(int key) {
		context.getInput().pressKey(key);
		context.waitTicks(2);
	}

	private void shot(String name) {
		context.waitTicks(3);
		context.takeScreenshot(name);
	}

	/** Waits for a screen of this type, or for no screen at all. */
	private void await(@Nullable Class<? extends Screen> type) {
		for (int i = 0; i < 200 && !shown(type); i++) {
			context.waitTick();
		}
		check(shown(type), "expected " + type + ", got " + screen() + ", the server saw " + server.log);
	}

	private boolean shown(@Nullable Class<? extends Screen> type) {
		return type == null ? screen() == null : type.isInstance(screen());
	}

	private @Nullable Screen screen() {
		return context.computeOnClient(client -> client.gui.screen());
	}

	private void expect(String line) {
		for (int i = 0; i < 200 && !server.log.contains(line); i++) {
			context.waitTick();
		}
		check(server.log.contains(line), "expected '" + line + "', the server saw " + server.log + ", screen " + screen());
	}

	private static void check(boolean condition, String what) {
		if (!condition) {
			throw new AssertionError(what);
		}
	}
}
