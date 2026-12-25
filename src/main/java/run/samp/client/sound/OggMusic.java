package run.samp.client.sound;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import com.jcraft.jogg.Packet;
import com.jcraft.jogg.Page;
import com.jcraft.jogg.StreamState;
import com.jcraft.jogg.SyncState;
import com.jcraft.jorbis.Block;
import com.jcraft.jorbis.Comment;
import com.jcraft.jorbis.DspState;
import com.jcraft.jorbis.Info;

/**
 * Ogg Vorbis from the web. A listener joins a station in the middle of its music, so the first pages after the headers miss a part, and
 * a new song may begin a new stream inside; the reader of Minecraft gives up on both.
 */
final class OggMusic {
	private static final int CHUNK = 8192;
	private static final int HEADERS = 3;

	private final InputStream in;
	private final SyncState sync = new SyncState();
	private final Page page = new Page();
	private final Packet packet = new Packet();
	private StreamState stream;
	private Info info;
	private Comment comment;
	private DspState dsp;
	private Block block;
	private int headers;
	int rate;
	int channels;

	OggMusic(InputStream in) {
		this.in = in;
		sync.init();
	}

	/** The next samples, 16-bit little endian; null at the end. The rate and the channels are known after the first of them. */
	byte[] read() throws IOException {
		while (true) {
			int result = stream == null ? 0 : stream.packetout(packet);
			if (result == 1) {
				byte[] samples = decode();
				if (samples != null) {
					return samples;
				}
			} else if (result == 0 && !page()) {
				return null;
			}
			// A negative result is a gap in the packets: go on with the next one.
		}
	}

	private boolean page() throws IOException {
		while (sync.pageout(page) != 1) {
			int at = sync.buffer(CHUNK);
			int count = in.read(sync.data, at, CHUNK);
			if (count < 0) {
				return false;
			}
			sync.wrote(count);
		}
		if (page.bos() != 0) {
			stream = new StreamState();
			stream.init(page.serialno());
			info = new Info();
			info.init();
			comment = new Comment();
			comment.init();
			headers = 0;
		}
		if (stream != null) {
			stream.pagein(page);
		}
		return true;
	}

	private byte[] decode() throws IOException {
		if (headers < HEADERS) {
			if (info.synthesis_headerin(comment, packet) < 0) {
				throw new IOException("Not Vorbis");
			}
			if (++headers == HEADERS) {
				dsp = new DspState();
				dsp.synthesis_init(info);
				block = new Block(dsp);
				rate = info.rate;
				channels = info.channels;
			}
			return null;
		}
		if (block.synthesis(packet) != 0) {
			return null;
		}
		dsp.synthesis_blockin(block);
		float[][][] pcm = new float[1][][];
		int[] from = new int[channels];
		int count = dsp.synthesis_pcmout(pcm, from);
		if (count <= 0) {
			return null;
		}
		ByteBuffer out = ByteBuffer.allocate(count * channels * 2).order(ByteOrder.LITTLE_ENDIAN);
		for (int i = 0; i < count; i++) {
			for (int c = 0; c < channels; c++) {
				out.putShort((short) Math.clamp(Math.round(pcm[0][c][from[c] + i] * 32767), Short.MIN_VALUE, Short.MAX_VALUE));
			}
		}
		dsp.synthesis_read(count);
		return out.array();
	}
}
