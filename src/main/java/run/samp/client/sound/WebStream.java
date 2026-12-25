package run.samp.client.sound;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.concurrent.CompletableFuture;

import javax.sound.sampled.AudioFormat;

import javazoom.jl.decoder.Bitstream;
import javazoom.jl.decoder.Decoder;
import javazoom.jl.decoder.Header;
import javazoom.jl.decoder.JavaLayerException;
import javazoom.jl.decoder.SampleBuffer;

import net.minecraft.client.sounds.AudioStream;

import org.lwjgl.BufferUtils;

/** Music from an address given by the server: MP3 or Ogg Vorbis, a file or an endless station. Decoded on its own thread. */
final class WebStream implements AudioStream {
	private static final Duration PATIENCE = Duration.ofSeconds(10);
	private static final int PLAYLIST = 8192;
	/** Seconds kept decoded, and needed before the start. */
	private static final int AHEAD = 6;
	private static final int START = 2;

	private final CompletableFuture<AudioStream> ready = new CompletableFuture<>();
	private final ArrayDeque<byte[]> parts = new ArrayDeque<>();
	private AudioFormat format = new AudioFormat(44_100, 16, 2, true, false);
	private int kept;
	private int taken;
	private boolean ended;
	private volatile boolean closed;

	/** Completes when enough is decoded, or fails when the address gives no music. */
	static CompletableFuture<AudioStream> open(String url) {
		WebStream stream = new WebStream();
		Thread.ofVirtual().name("SA-MP audio stream").start(() -> stream.run(url));
		return stream.ready;
	}

	private void run(String url) {
		try (HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).connectTimeout(PATIENCE).build()) {
			BufferedInputStream in = get(client, url);
			String inner = playlist(in);
			if (inner != null) {
				in.close();
				in = get(client, inner);
			}
			try (BufferedInputStream music = in) {
				music.mark(4);
				boolean ogg = new String(music.readNBytes(4), StandardCharsets.ISO_8859_1).equals("OggS");
				music.reset();
				if (ogg) {
					ogg(music);
				} else {
					mp3(music);
				}
			}
			client.shutdownNow();
		} catch (IOException | JavaLayerException | RuntimeException error) {
			ready.completeExceptionally(error);
		} catch (InterruptedException error) {
			Thread.currentThread().interrupt();
		} finally {
			finish();
		}
	}

	private static BufferedInputStream get(HttpClient client, String url) throws IOException, InterruptedException {
		URI address = URI.create(url.strip().replace(" ", "%20"));
		if (!"http".equalsIgnoreCase(address.getScheme()) && !"https".equalsIgnoreCase(address.getScheme())) {
			throw new IOException("Not a web address");
		}
		HttpResponse<InputStream> response = client.send(HttpRequest.newBuilder(address).timeout(PATIENCE).header("User-Agent", "SA-MP/0.3").build(),
				HttpResponse.BodyHandlers.ofInputStream());
		if (response.statusCode() != 200) {
			response.body().close();
			throw new IOException("Answer " + response.statusCode());
		}
		return new BufferedInputStream(response.body(), 1 << 16);
	}

	/** The first address of an M3U or PLS list, or null for music itself. */
	private static String playlist(BufferedInputStream in) throws IOException {
		in.mark(PLAYLIST);
		String head = new String(in.readNBytes(12), StandardCharsets.ISO_8859_1).toLowerCase(java.util.Locale.ROOT);
		if (!head.startsWith("#extm3u") && !head.startsWith("[playlist]") && !head.startsWith("http")) {
			in.reset();
			return null;
		}
		in.reset();
		for (String line : new String(in.readNBytes(PLAYLIST), StandardCharsets.UTF_8).split("\\R")) {
			int at = line.indexOf("http");
			if (at == 0 || at > 0 && line.regionMatches(true, 0, "file", 0, 4)) {
				return line.substring(at);
			}
		}
		throw new IOException("Empty playlist");
	}

	private void ogg(InputStream in) throws IOException, InterruptedException {
		OggMusic music = new OggMusic(in);
		int channels = 0;
		for (byte[] part = music.read(); part != null && !closed; part = music.read()) {
			if (channels == 0) {
				channels = music.channels;
				format = new AudioFormat(music.rate, 16, channels, true, false);
			} else if (channels != music.channels || format.getSampleRate() != music.rate) {
				throw new IOException("The next song has another format");
			}
			add(part);
		}
	}

	private void mp3(InputStream in) throws JavaLayerException, InterruptedException {
		Bitstream bits = new Bitstream(in);
		Decoder decoder = new Decoder();
		boolean first = true;
		while (!closed) {
			Header header = bits.readFrame();
			if (header == null) {
				if (first) {
					throw new IllegalStateException("No music at the address");
				}
				return;
			}
			SampleBuffer frame = (SampleBuffer) decoder.decodeFrame(header, bits);
			if (first) {
				format = new AudioFormat(frame.getSampleFrequency(), 16, frame.getChannelCount(), true, false);
				first = false;
			}
			ByteBuffer bytes = ByteBuffer.allocate(frame.getBufferLength() * 2).order(ByteOrder.LITTLE_ENDIAN);
			bytes.asShortBuffer().put(frame.getBuffer(), 0, frame.getBufferLength());
			add(bytes.array());
			bits.closeFrame();
		}
	}

	private int second() {
		return (int) format.getSampleRate() * format.getFrameSize();
	}

	private synchronized void add(byte[] part) throws InterruptedException {
		while (kept > AHEAD * second() && !closed) {
			wait(200);
		}
		parts.add(part);
		kept += part.length;
		if (kept >= START * second()) {
			ready.complete(this);
		}
	}

	private synchronized void finish() {
		ended = true;
		if (kept > 0) {
			ready.complete(this);
		}
	}

	@Override
	public AudioFormat getFormat() {
		return format;
	}

	/** Never waits for the network: a pause in it is heard as silence. */
	@Override
	public synchronized ByteBuffer read(int expected) {
		int frame = format.getFrameSize();
		if (kept == 0) {
			return ended ? BufferUtils.createByteBuffer(0) : BufferUtils.createByteBuffer(second() / 5 / frame * frame);
		}
		int count = Math.min(expected, kept) / frame * frame;
		ByteBuffer out = BufferUtils.createByteBuffer(count);
		while (out.hasRemaining()) {
			byte[] part = parts.element();
			int size = Math.min(part.length - taken, out.remaining());
			out.put(part, taken, size);
			taken += size;
			if (taken == part.length) {
				parts.remove();
				taken = 0;
			}
		}
		kept -= count;
		notifyAll();
		return out.flip();
	}

	@Override
	public void close() {
		closed = true;
	}
}
