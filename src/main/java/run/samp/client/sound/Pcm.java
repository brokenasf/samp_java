package run.samp.client.sound;

import java.nio.ByteBuffer;

import javax.sound.sampled.AudioFormat;

import net.minecraft.client.sounds.AudioStream;

import org.lwjgl.BufferUtils;

/** A ready sound in memory, 16-bit little endian. */
record Pcm(byte[] data, int rate, int channels, int[] position) implements AudioStream {
	Pcm(byte[] data, int rate, int channels) {
		this(data, rate, channels, new int[1]);
	}

	@Override
	public AudioFormat getFormat() {
		return new AudioFormat(rate, 16, channels, true, false);
	}

	@Override
	public ByteBuffer read(int expected) {
		int count = Math.min(expected, data.length - position[0]);
		ByteBuffer out = BufferUtils.createByteBuffer(count).put(data, position[0], count).flip();
		position[0] += count;
		return out;
	}

	@Override
	public void close() {
		// Nothing to release.
	}
}
