package run.samp.gta.audio;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.jspecify.annotations.Nullable;

/** Reads the samples of audio/SFX and the music of audio/streams. Safe from any thread. */
public final class SoundBanks {
	/**
	 * One sample: signed 16-bit mono. loop: the point from which it goes round, -1 when it ends; headroom: decibels by which it is louder
	 * in the file than it should be.
	 */
	public record Sample(short[] points, int rate, int loop, float headroom) {
	}

	private static final int LOOKUP_ENTRY = 12;
	private static final int BANK_HEADER = 0x12C4;
	private static final int TRACK_HEADER = 8068;
	private static final byte[] TRACK_KEY = {(byte) 0xEA, 0x3A, (byte) 0xC4, (byte) 0xA1, (byte) 0x9A, (byte) 0xA8, 0x14, (byte) 0xF3, 0x48,
			(byte) 0xB0, (byte) 0xD7, 0x23, (byte) 0x9D, (byte) 0xE8, (byte) 0xFF, (byte) 0xF1};

	private final Path audio;

	public SoundBanks(Path root) {
		audio = root.resolve("audio");
	}

	/** Null when the bank has no such sample. */
	public @Nullable Sample sample(int bank, int index) throws IOException {
		ByteBuffer lookup = config("BankLkup.dat");
		if (bank < 0 || (bank + 1) * LOOKUP_ENTRY > lookup.capacity()) {
			return null;
		}
		String pak = name("PakFiles.dat", 52, lookup.get(bank * LOOKUP_ENTRY) & 0xFF);
		long start = Integer.toUnsignedLong(lookup.getInt(bank * LOOKUP_ENTRY + 4));
		int size = lookup.getInt(bank * LOOKUP_ENTRY + 8);
		try (FileChannel file = FileChannel.open(audio.resolve("SFX").resolve(pak))) {
			ByteBuffer header = read(file, start, BANK_HEADER);
			int count = header.getShort(0);
			if (index < 0 || index >= count) {
				return null;
			}
			int entry = 4 + index * LOOKUP_ENTRY;
			int from = header.getInt(entry);
			int to = index + 1 < count ? header.getInt(entry + LOOKUP_ENTRY) : size;
			short[] points = new short[(to - from) / 2];
			read(file, start + BANK_HEADER + from, points.length * 2).asShortBuffer().get(points);
			return new Sample(points, Short.toUnsignedInt(header.getShort(entry + 8)), header.getInt(entry + 4), header.getShort(entry + 10) / 100f);
		}
	}

	/** A music track as an Ogg Vorbis file; null when there is none. */
	public @Nullable InputStream track(int number) throws IOException {
		ByteBuffer lookup = config("TrakLkup.dat");
		if (number < 0 || (number + 1) * LOOKUP_ENTRY > lookup.capacity()) {
			return null;
		}
		String pak = name("StrmPaks.dat", 16, lookup.get(number * LOOKUP_ENTRY) & 0xFF);
		long start = Integer.toUnsignedLong(lookup.getInt(number * LOOKUP_ENTRY + 4)) + TRACK_HEADER;
		int size = lookup.getInt(number * LOOKUP_ENTRY + 8);
		Path path = audio.resolve("streams").resolve(pak);
		// Some installations leave the stations out as empty files.
		if (pak.isEmpty() || !Files.isRegularFile(path) || Files.size(path) < start + 4) {
			return null;
		}
		try (FileChannel file = FileChannel.open(path)) {
			byte[] data = read(file, start, (int) Math.min(size, file.size() - start)).array();
			for (int i = 0; i < data.length; i++) {
				data[i] ^= TRACK_KEY[(int) ((start + i) % TRACK_KEY.length)];
			}
			return new ByteArrayInputStream(data);
		}
	}

	private ByteBuffer config(String name) throws IOException {
		return ByteBuffer.wrap(Files.readAllBytes(audio.resolve("CONFIG").resolve(name))).order(ByteOrder.LITTLE_ENDIAN);
	}

	private String name(String file, int stride, int index) throws IOException {
		byte[] names = Files.readAllBytes(audio.resolve("CONFIG").resolve(file));
		if ((index + 1) * stride > names.length) {
			return "";
		}
		int end = index * stride;
		while (end < (index + 1) * stride && names[end] != 0) {
			end++;
		}
		return new String(names, index * stride, end - index * stride, StandardCharsets.US_ASCII);
	}

	private static ByteBuffer read(FileChannel file, long from, int size) throws IOException {
		ByteBuffer data = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN);
		while (data.hasRemaining()) {
			if (file.read(data, from + data.position()) < 0) {
				throw new IOException("The sound archive is cut short");
			}
		}
		return data.flip();
	}
}
