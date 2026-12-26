package run.samp.client.sound;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import com.sun.net.httpserver.HttpServer;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.sounds.AudioStream;
import net.minecraft.client.sounds.JOrbisAudioStream;
import net.minecraft.network.chat.Component;

import run.samp.client.Samp;
import run.samp.client.ui.ClassScreen;
import run.samp.gta.audio.SoundBanks;
import run.samp.net.FakeServer;
import run.samp.net.raknet.Bits;

/** Sounds of the installed game and music from a local web server; nobody listens, only the samples are looked at. */
public final class SoundTest implements FabricClientGameTest {
	private static final int LOUD = 1000;

	@Override
	public void runTest(ClientGameTestContext context) {
		if (System.getenv("SAMP_QUICK") != null || System.getenv("SAMP_LIVE") != null) {
			return;
		}
		try (FakeServer server = new FakeServer()) {
			HttpServer web = web();
			String address = "http://127.0.0.1:" + web.getAddress().getPort();
			try (AudioStream music = WebStream.open(address + "/list.m3u").get(20, TimeUnit.SECONDS)) {
				check(music.getFormat().getChannels() == 2 && music.getFormat().getSampleRate() == 44_100, "format " + music.getFormat());
				check(peak(music.read(1 << 17)) > LOUD, "the tone is silent");
			}
			context.waitFor(client -> MenuMusic.loudness() > 0.4f, 200);
			try (AudioStream theme = Sounds.looped(new SoundBanks(Path.of(Samp.setting("gta", "F:/GTA_SAMP"))), 176)) {
				check(peak(theme.read(1 << 20)) > LOUD, "the theme is silent");
			}
			context.runOnClient(client -> Samp.connect(new TitleScreen(), "samp://127.0.0.1:" + server.port(), "Carl_Tester"));
			context.waitFor(client -> client.gui.screen() instanceof ClassScreen, 1200);
			check(context.computeOnClient(client -> MenuMusic.loudness()) == 0, "the theme goes on in the server");
			banks(Samp.session().map().root);
			for (int number : new int[] {1056, 1130, 1137, 1159, 1187, 2001}) {
				server.push(16, FakeServer.vector(new Bits().u32(number), 2495, -1687, 13));
			}
			context.waitTicks(20);
			check(context.computeOnClient(client -> Samp.session().sounds().playing()) == 2, "the music or the speech of the game does not play");
			// The words of the mission end by themselves, so only the stream may be heard after this.
			server.push(16, FakeServer.vector(new Bits().u32(0), 0, 0, 0));
			server.push(41, FakeServer.vector(new Bits().string8(address + "/tone.mp3"), 2495, -1687, 13).f32(50).u8(1));
			context.waitTicks(40);
			check(context.computeOnClient(client -> Samp.session().sounds().playing()) == 1, "the stream does not play");
			server.push(42, new Bits());
			server.push(16, FakeServer.vector(new Bits().u32(0), 0, 0, 0));
			context.waitTicks(20);
			check(context.computeOnClient(client -> Samp.session().sounds().playing()) == 0, "the music did not stop");
			web.stop(0);
		} catch (Exception error) {
			throw new IllegalStateException(error);
		}
		context.runOnClient(client -> client.disconnectFromWorld(Component.literal("done")));
		context.waitFor(client -> client.level == null && client.getSingleplayerServer() == null && Samp.session() == null, 400);
		context.setScreen(TitleScreen::new);
		context.waitFor(client -> MenuMusic.loudness() > 0.4f, 200);
	}

	private static void banks(Path root) throws IOException {
		SoundBanks banks = new SoundBanks(root);
		for (int[] effect : new int[][] {{59, 6}, {59, 27}, {60, 0}, {143, 40}, {39, 20}, {74, 7}, {44, 1}, {52, 4}, {147, 1}}) {
			SoundBanks.Sample sample = banks.sample(effect[0], effect[1]);
			check(sample != null && sample.points().length > 100 && sample.rate() >= 8000 && sample.rate() <= 48_000,
					"sample " + effect[0] + " " + effect[1]);
		}
		for (int track : new int[] {141, 145, 161, 172}) {
			try (JOrbisAudioStream music = new JOrbisAudioStream(banks.track(track))) {
				check(peak(music.read(1 << 18)) > LOUD / 10, "track " + track + " is silent");
			}
		}
	}

	private static HttpServer web() throws IOException {
		HttpServer web = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		byte[] tone;
		try (InputStream in = SoundTest.class.getResourceAsStream("/sound/tone.mp3")) {
			tone = in.readAllBytes();
		}
		int port = web.getAddress().getPort();
		serve(web, "/tone.mp3", tone);
		serve(web, "/list.m3u", ("#EXTM3U\nhttp://127.0.0.1:" + port + "/tone.mp3\n").getBytes(StandardCharsets.UTF_8));
		web.start();
		return web;
	}

	private static void serve(HttpServer web, String path, byte[] data) {
		web.createContext(path, exchange -> {
			exchange.sendResponseHeaders(200, data.length);
			exchange.getResponseBody().write(data);
			exchange.close();
		});
	}

	private static int peak(ByteBuffer samples) {
		int peak = 0;
		while (samples.remaining() >= 2) {
			peak = Math.max(peak, Math.abs(samples.getShort()));
		}
		return peak;
	}

	private static void check(boolean condition, String what) {
		if (!condition) {
			throw new AssertionError(what);
		}
	}
}
