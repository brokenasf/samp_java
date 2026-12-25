package run.samp.client;

import java.io.IOException;
import java.util.List;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.Window;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.network.chat.Component;

import run.samp.client.ui.ClassScreen;
import run.samp.client.ui.edit.Editor;
import run.samp.client.ui.edit.WorldScreen;
import run.samp.net.FakeServer;
import run.samp.net.raknet.Bits;

/** The editor of objects and accessories: what is dragged with the mouse and what the server hears about it. */
public final class EditorTest implements FabricClientGameTest {
	private static final int SELECT = 27;
	private static final int CLOSE = 28;
	private static final int ACCESSORY = 116;
	private static final int OBJECT = 117;
	private static final int BARREL = 70;
	private static final int MODEL = 1225;
	private static final float X = 2495.3f;
	private static final float Y = -1683.2f;
	private static final float Z = 13.5f;
	/** The hat that the server gives at the spawn. */
	private static final int HAT = 19064;

	private record Answer(boolean owned, int object, int status, float[] position, float[] angles) {
	}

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
			context.runOnClient(client -> Samp.connect(new TitleScreen(), "samp://127.0.0.1:" + server.port(), "Carl_Tester"));
			context.waitFor(client -> client.gui.screen() instanceof ClassScreen, 1200);
			context.runOnClient(client -> Samp.session().requestSpawn());
			context.waitFor(client -> server.log.contains("spawned"), 200);
			context.runOnClient(client -> client.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON));
			context.waitTicks(60);
			server.push(44, FakeServer.vector(FakeServer.vector(new Bits().u16(BARREL).u32(MODEL), X, Y, Z), 0, 0, 0).f32(300).u8(0).u16(0xFFFF)
					.u16(0xFFFF).u8(0));
			context.runOnClient(client -> {
				client.player.setYRot(180);
				client.player.setXRot(15);
			});
			context.waitTicks(20);
			object();
			accessory();
			choice();
		} catch (IOException error) {
			throw new IllegalStateException(error);
		}
		context.runOnClient(client -> client.disconnectFromWorld(Component.literal("done")));
		context.waitFor(client -> client.level == null && client.getSingleplayerServer() == null && Samp.session() == null, 400);
		context.setScreen(TitleScreen::new);
	}

	private void object() {
		server.push(OBJECT, new Bits().bit(false).u16(BARREL));
		opened();
		context.takeScreenshot("editor-object");
		drag(0, 100, 0);
		context.takeScreenshot("editor-moved");
		check(answers().stream().anyMatch(answer -> answer.status == 2), "no running updates");
		context.clickScreenButton("sampworld.edit.turn");
		context.waitTicks(3);
		drag(0, 0, 50);
		context.takeScreenshot("editor-turned");
		context.clickScreenButton("sampworld.edit.save");
		closed();
		check(server.received.get(1000 + OBJECT).getLast().length == 31, "wrong length of the answer 117");
		Answer saved = answers().getLast();
		check(!saved.owned && saved.object == BARREL && saved.status == 1, "wrong answer " + saved);
		near(saved.position[0], X + 1, 0.05f, "x");
		near(saved.position[1], Y, 0.01f, "y");
		near(saved.position[2], Z, 0.01f, "z");
		near(saved.angles[0], 5, 0.3f, "angle x");
		near(saved.angles[1], 0, 0.01f, "angle y");

		server.push(OBJECT, new Bits().bit(true).u16(BARREL));
		opened();
		context.getInput().pressKey(InputConstants.KEY_ESCAPE);
		closed();
		Answer cancelled = answers().getLast();
		check(cancelled.owned && cancelled.status == 0, "wrong answer " + cancelled);
		int before = answers().size();
		server.push(OBJECT, new Bits().bit(false).u16(BARREL));
		opened();
		server.push(CLOSE, new Bits());
		closed();
		check(answers().size() == before + 1 && answers().getLast().status == 0, "the server closed the editor without an answer");
	}

	private void accessory() {
		server.push(ACCESSORY, new Bits().u32(0));
		opened();
		context.takeScreenshot("editor-accessory");
		drag(0, 40, 40);
		context.clickScreenButton("sampworld.edit.scale");
		context.waitTicks(3);
		drag(1, 60, 60);
		context.takeScreenshot("editor-scaled");
		context.clickScreenButton("sampworld.edit.save");
		closed();
		byte[] body = server.received.get(1000 + ACCESSORY).getLast();
		check(body.length == 60, "wrong length of the answer 116: " + body.length);
		Bits in = new Bits(body);
		check(in.u32() == 1 && in.u32() == 0 && in.u32() == HAT && in.u32() == 2, "wrong answer 116");
		float[] offset = in.vector();
		float[] turn = in.vector();
		float[] scale = in.vector();
		check(Math.abs(offset[0] - 0.12f) > 0.02f, "the accessory was not moved: " + offset[0]);
		near(offset[1], 0.04f, 1e-4f, "offset y");
		near(turn[1], 90, 1e-3f, "turn y");
		near(scale[0], 1.3f, 1e-4f, "scale x");
		check(Math.abs(scale[1] - 1.3f) > 0.03f, "the accessory was not scaled: " + scale[1]);
	}

	private void choice() {
		server.push(SELECT, new Bits());
		opened();
		float[] at = context.computeOnClient(client -> editor().spot(BARREL, client.getWindow().getWidth(), client.getWindow().getHeight()));
		cursor(at);
		context.takeScreenshot("editor-choice");
		context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
		context.waitTicks(10);
		check(server.received.containsKey(1000 + SELECT), "the choice was not sent");
		Bits in = new Bits(server.received.get(1000 + SELECT).getLast());
		check(in.u32() == 0 && in.u16() == BARREL && in.u32() == MODEL, "wrong answer 27");
		near(in.vector()[0], X + 1, 0.05f, "x of the chosen object");
		server.push(CLOSE, new Bits());
		closed();
	}

	// ---------- tools ----------

	private static Editor editor() {
		return Samp.session().editor();
	}

	private List<Answer> answers() {
		return server.received.getOrDefault(1000 + OBJECT, List.of()).stream().map(body -> {
			Bits in = new Bits(body);
			return new Answer(in.bit(), in.u16(), in.u32(), in.vector(), in.vector());
		}).toList();
	}

	private void opened() {
		context.waitFor(client -> client.gui.screen() instanceof WorldScreen, 100);
		context.waitTicks(5);
	}

	private void closed() {
		context.waitFor(client -> client.gui.screen() == null, 100);
		context.waitTicks(10);
	}

	/** Moves the cursor to window pixels. */
	private void cursor(float[] at) {
		check(at != null, "nothing to point at");
		double[] point = context.computeOnClient(client -> {
			Window window = client.getWindow();
			return new double[] {(double) at[0] * window.getScreenWidth() / window.getWidth(), (double) at[1] * window.getScreenHeight() / window.getHeight()};
		});
		context.getInput().setCursorPos(point[0], point[1]);
		context.waitTicks(3);
	}

	/** Straight to the screen: Minecraft passes drags on only while its window has the focus, which a test cannot count on. */
	private void drag(int axis, int dx, int dy) {
		cursor(context.computeOnClient(client -> editor().handle(axis)));
		int steps = 10;
		for (int i = 0; i <= steps + 1; i++) {
			int step = i;
			context.runOnClient(client -> {
				double gui = client.getWindow().getGuiScale();
				MouseButtonEvent event = new MouseButtonEvent(client.mouseHandler.getScaledXPos(client.getWindow()),
						client.mouseHandler.getScaledYPos(client.getWindow()), new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0));
				if (step == 0) {
					check(client.gui.screen().mouseClicked(event, false), "the handle was not caught");
				} else if (step <= steps) {
					client.gui.screen().mouseDragged(event, dx / gui / steps, dy / gui / steps);
				} else {
					client.gui.screen().mouseReleased(event);
				}
			});
			context.waitTicks(1);
		}
		context.waitTicks(3);
	}

	private static void near(float value, float wanted, float error, String what) {
		check(Math.abs(value - wanted) <= error, what + " is " + value + " instead of " + wanted);
	}

	private static void check(boolean condition, String what) {
		if (!condition) {
			throw new AssertionError(what);
		}
	}
}
