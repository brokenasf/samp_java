package run.samp.client.ui;

import java.io.IOException;
import java.lang.reflect.Field;
import java.util.List;

import com.mojang.blaze3d.platform.InputConstants;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.AlertScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.options.VideoSettingsScreen;
import net.minecraft.client.multiplayer.chat.GuiMessage;

import run.samp.client.Samp;
import run.samp.client.ui.hud.MapScreen;
import run.samp.net.FakeServer;
import run.samp.net.raknet.Bits;

/** Messages of the mod in the corner, the countdown of the server as the bar of a boss, and boards behind the texts of the world. */
public final class NoticeTest implements FabricClientGameTest {
	private static final int CLOCK = 1;
	private static final int TIMER = 2;
	private static final int NOBODY = 0xFFFF;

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
		context.runOnClient(client -> Samp.connect(new TitleScreen(), "samp://127.0.0.1:" + server.port(), "Notice_Tester"));
		context.waitFor(client -> client.gui.screen() instanceof ClassScreen, 1200);
		context.waitTicks(15);
		check(shown(Notice.Kind.CONNECTION).endsWith("|Тестовый сервер"), "no message about the server: " + shown(Notice.Kind.CONNECTION));
		context.takeScreenshot("notice-joined");
		check(!chat().contains("Тестовый сервер") && !chat().contains("127.0.0.1"), "the chat has it as well: " + chat());
		context.runOnClient(client -> Samp.session().requestSpawn());
		context.waitFor(client -> server.log.contains("spawned"), 200);
		context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
		context.waitTicks(20);
		context.waitFor(client -> Samp.session().settled(), 1200);

		boards();
		countdown();
		waypoint();
		settings();
		kick();
	}

	private void boards() {
		label(10, 0x33FF33FF, 2491, -1677, 15.2f, NOBODY, "{33FF33}Дом №12\n{FFFFFF}Владелец: {FFCC00}Carl_Johnson\n{FFFFFF}Цена: {33FF33}$125000");
		label(11, 0xFFFFFFFF, 2499, -1677, 15.2f, NOBODY, "\n{3399FF}Магазин 24/7\n{FF3333}Закрыто\n");
		label(12, 0xFFCC00FF, 2500, -1675, 14.2f, NOBODY, "[ALT] Войти");
		label(13, 0xFFFFFFFF, 2503, -1675, 16.5f, NOBODY, "Правила\n1. раз\n2. два\n3. три\n4. четыре\n5. пять\n6. шесть\n7. семь");
		label(14, 0xFFFFFFFF, 2488, -1675, 14, NOBODY, "24");
		label(15, 0xFF66CCFF, 0, 0, 0.6f, 5, "Семья Гроув");
		context.runOnClient(client -> {
			client.player.setYRot(180);
			client.player.setXRot(-4);
		});
		for (int i = 0; i < 4; i++) {
			server.foot(5, 2495.3f, -1681, 13.4f, 180, 0, 0);
			context.waitTicks(5);
		}
		context.takeScreenshot("notice-boards");
		context.runOnClient(client -> client.getWindow().setWindowed(1600, 900));
		context.waitTicks(10);
		context.takeScreenshot("notice-boards-large");
		context.runOnClient(client -> client.getWindow().setWindowed(854, 480));
		context.waitTicks(10);
	}

	private void label(int id, int rgba, float x, float y, float z, int player, String text) {
		server.push(36, FakeServer.compressed(FakeServer.vector(new Bits().u16(id).u32(rgba), x, y, z).f32(60).u8(0).u16(player).u16(NOBODY), text));
	}

	private void countdown() {
		server.push(60, new Bits().u32(95_000));
		server.push(134, draw(CLOCK, 100, "12:01"));
		server.push(134, draw(TIMER, 200, "~y~Time: ~w~0:10"));
		context.waitTicks(20);
		for (int i = 1; i <= 5; i++) {
			check(i > 3 || bar() < 0, "a bar after " + (i - 1) + " seconds");
			text(CLOCK, "12:0" + (i + 1));
			text(TIMER, "~y~Time: ~w~0:0" + (10 - i));
			context.waitTicks(20);
		}
		check(Math.abs(bar() - 0.5f) < 0.01f, "half of the countdown is shown as " + bar());
		context.takeScreenshot("notice-countdown");
		server.push(135, new Bits().u16(TIMER));
		context.waitTicks(4);
		check(bar() < 0, "a hidden countdown or the clock has a bar: " + bar());
		// The same at the place of the bar: the textdraw itself is enough there.
		server.push(134, draw(TIMER, 4, "0:20"));
		context.waitTicks(20);
		for (int i = 1; i <= 4; i++) {
			text(TIMER, "0:" + (20 - i));
			context.waitTicks(20);
		}
		check(bar() < 0, "the bar lies on a textdraw");
		server.push(135, new Bits().u16(TIMER));
		server.push(135, new Bits().u16(CLOCK));
	}

	private float bar() {
		return context.computeOnClient(client -> Samp.session().overlay().hud().countdown());
	}

	private void text(int id, String text) {
		byte[] raw = text.getBytes(Bits.TEXT);
		server.push(105, new Bits().u16(id).u16(raw.length).raw(raw));
	}

	/** A centred textdraw without a box in the middle of the screen. */
	private static Bits draw(int id, float y, String text) {
		byte[] raw = text.getBytes(Bits.TEXT);
		return new Bits().u16(id).u8(8 | 16).f32(0.4f).f32(1.6f).u32(-1).f32(0).f32(300).u32(0).u8(0).u8(1).u32(0xFF000000).u8(1).u8(0)
				.f32(320).f32(y).u16(0).f32(0).f32(0).f32(0).f32(1).u16(0).u16(0).u16(raw.length).raw(raw);
	}

	private void waypoint() {
		context.getInput().pressKey(options -> Samp.MAP);
		context.waitForScreen(MapScreen.class);
		context.getInput().setCursorPos(300, 200);
		context.waitTicks(2);
		context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_RIGHT);
		context.getInput().pressKey(InputConstants.KEY_ESCAPE);
		context.waitTicks(15);
		check(shown(Notice.Kind.WAYPOINT).startsWith(context.computeOnClient(client -> Words.of("notice.waypoint"))),
				"no message about the mark: " + shown(Notice.Kind.WAYPOINT));
		context.runOnClient(client -> Samp.session().say("/effects low"));
		context.waitTicks(15);
		context.takeScreenshot("notice-waypoint");
		check(!shown(Notice.Kind.PICTURE).isEmpty(), "no message about the effects");
		context.runOnClient(client -> Samp.session().say("/effects high"));
		context.runOnClient(client -> Samp.session().say("/effects maybe"));
		context.waitTicks(2);
		check(chat().contains("/effects off"), "the usage is not in the chat: " + chat());
	}

	private void settings() {
		context.setScreen(() -> new VideoSettingsScreen(new TitleScreen(), Minecraft.getInstance(),
				Minecraft.getInstance().options));
		context.waitTicks(5);
		context.takeScreenshot("notice-settings");
		context.setScreen(() -> null);
	}

	/** The words of the server before a kick stay in the chat after it. */
	private void kick() {
		String reason = "Вы кикнуты: реклама";
		server.push(93, new Bits().u32(0xFF0000FF).string32(reason));
		context.waitFor(client -> chatNow().contains(reason), 100);
		for (Notice.Kind kind : Notice.Kind.values()) {
			check(!shown(kind).contains(reason), "a line of the server became a message of the mod");
		}
		context.takeScreenshot("notice-kick-line");
		server.packet(new Bits().u8(32));
		context.waitFor(client -> client.gui.screen() instanceof AlertScreen, 400);
		context.waitTicks(20);
		context.takeScreenshot("notice-kicked");
		check(!shown(Notice.Kind.LOST).isEmpty(), "no message about the lost connection");
		check(chat().contains(reason), "the chat has lost the words before the kick: " + chat());
		context.waitFor(client -> client.level == null && client.getSingleplayerServer() == null && Samp.session() == null, 400);
		context.setScreen(TitleScreen::new);
	}

	private String shown(Notice.Kind kind) {
		return context.computeOnClient(client -> Notice.shown(kind));
	}

	private String chat() {
		return context.computeOnClient(client -> chatNow());
	}

	private static String chatNow() {
		StringBuilder all = new StringBuilder();
		try {
			Object state = Minecraft.getInstance().gui.hud.getChat().storeState();
			Field messages = state.getClass().getDeclaredField("messages");
			messages.setAccessible(true);
			for (Object line : (List<?>) messages.get(state)) {
				all.append(((GuiMessage) line).content().getString()).append('\n');
			}
		} catch (ReflectiveOperationException error) {
			throw new IllegalStateException(error);
		}
		return all.toString();
	}

	private static void check(boolean condition, String what) {
		if (!condition) {
			throw new AssertionError(what);
		}
	}
}
