package run.samp.gta.io;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.Predicate;

/** IMG v2 archives searched as one directory; the first archive holding a name wins. */
public final class Archive {
	private static final int SECTOR = 2048;

	private record Entry(FileChannel file, long offset, int size) {
	}

	private final Map<String, Entry> entries = new HashMap<>();

	public void add(Path path) throws IOException {
		if (!Files.isRegularFile(path)) {
			return;
		}
		FileChannel file = FileChannel.open(path);
		ByteBuffer head = read(file, 0, 8);
		if (head.getInt() != 0x32524556) {
			throw new IOException(path + " is not an IMG v2 archive");
		}
		int count = head.getInt();
		ByteBuffer directory = read(file, 8, count * 32);
		for (int i = 0; i < count; i++) {
			long offset = Integer.toUnsignedLong(directory.getInt()) * SECTOR;
			int streamed = Short.toUnsignedInt(directory.getShort());
			int plain = Short.toUnsignedInt(directory.getShort());
			String name = text(directory, 24);
			entries.putIfAbsent(name, new Entry(file, offset, (streamed != 0 ? streamed : plain) * SECTOR));
		}
	}

	/** Null when no archive has the file. */
	public ByteBuffer read(String name) {
		Entry entry = entries.get(name);
		if (entry == null) {
			return null;
		}
		try {
			return read(entry.file, entry.offset, entry.size);
		} catch (IOException error) {
			throw new java.io.UncheckedIOException(error);
		}
	}

	public Iterable<String> names(Predicate<String> filter) {
		return entries.keySet().stream().filter(filter).sorted().toList();
	}

	private static ByteBuffer read(FileChannel file, long at, int size) throws IOException {
		ByteBuffer data = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN);
		while (data.hasRemaining() && file.read(data, at + data.position()) > 0) {
		}
		return data.flip();
	}

	/** Fixed-size zero-terminated name, lower case. */
	public static String text(ByteBuffer data, int size) {
		byte[] raw = new byte[size];
		data.get(raw);
		int length = 0;
		while (length < size && raw[length] != 0) {
			length++;
		}
		return new String(raw, 0, length, StandardCharsets.ISO_8859_1).toLowerCase(Locale.ROOT);
	}
}
