package run.samp.net.raknet;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

/** Constant tables of the SA-MP 0.3.7 protocol, exported from the Rust client. */
public final class Tables {
	private static final byte[] PAD = HexFormat.of().parseHex("73a9b8b5c18c1c1c1c1cdadbdc07c8a89801800c");
	private static final byte[] ENCODE = new byte[256];
	private static final byte[] DECODE = HexFormat.of().parseHex(lines("cipher").getFirst());
	private static final Map<String, String> AUTH = new HashMap<>();
	/** Binary tree: two children per node, leaves are ~byte. */
	private static final int[] TREE = new int[1024];

	static {
		for (int i = 0; i < 256; i++) {
			ENCODE[DECODE[i] & 255] = (byte) i;
		}
		for (String line : lines("auth")) {
			String[] pair = line.split(" ");
			AUTH.put(pair[0], pair[1]);
		}
		int nodes = 1;
		int symbol = 0;
		for (String line : lines("huffman")) {
			String[] code = line.split(" ");
			int bits = Integer.parseInt(code[0]);
			int node = 0;
			for (int shift = Integer.parseInt(code[1]) - 1; shift >= 0; shift--) {
				int slot = node * 2 + (bits >>> shift & 1);
				if (shift == 0) {
					TREE[slot] = ~symbol;
				} else {
					if (TREE[slot] == 0) {
						TREE[slot] = nodes++;
					}
					node = TREE[slot];
				}
			}
			symbol++;
		}
	}

	private Tables() {
	}

	private static List<String> lines(String name) {
		try (InputStream in = Tables.class.getResourceAsStream("/samp/" + name + ".txt")) {
			return new String(in.readAllBytes(), StandardCharsets.US_ASCII).lines().toList();
		} catch (IOException error) {
			throw new UncheckedIOException(error);
		}
	}

	/** Client datagrams are permuted; server datagrams are plain. */
	static byte[] encrypt(byte[] plain, int port) {
		byte[] out = new byte[plain.length + 1];
		byte mask = (byte) (port ^ 0xCC);
		for (int i = 0; i < plain.length; i++) {
			out[0] ^= (byte) (plain[i] & 0xAA);
			out[i + 1] = (byte) (ENCODE[plain[i] & 255] ^ ((i & 1) == 1 ? mask : 0));
		}
		return out;
	}

	/** Server side of {@link #encrypt}. */
	public static byte[] decrypt(byte[] wire, int port) {
		byte[] out = new byte[wire.length - 1];
		byte mask = (byte) (port ^ 0xCC);
		byte sum = 0;
		for (int i = 0; i < out.length; i++) {
			out[i] = DECODE[(wire[i + 1] ^ ((i & 1) == 1 ? mask : 0)) & 255];
			sum ^= (byte) (out[i] & 0xAA);
		}
		if (sum != wire[0]) {
			throw new Bits.WireException("datagram checksum");
		}
		return out;
	}

	/** Reply to the server's connection challenge. */
	static String answer(String challenge) {
		String known = AUTH.get(challenge);
		if (known != null) {
			return known;
		}
		try {
			byte[] digest = MessageDigest.getInstance("SHA-1").digest(challenge.getBytes(StandardCharsets.ISO_8859_1));
			byte[] out = new byte[20];
			for (int i = 0; i < 20; i++) {
				out[i] = (byte) (digest[i / 4 * 4 + 3 - i % 4] ^ PAD[i]);
			}
			return HexFormat.of().withUpperCase().formatHex(out);
		} catch (NoSuchAlgorithmException error) {
			throw new IllegalStateException(error);
		}
	}

	/** Compressed dialog text. */
	public static String text(Bits in, int limit) {
		int bits = in.compressed(2);
		byte[] out = new byte[limit];
		int length = 0;
		int node = 0;
		for (int i = 0; i < bits; i++) {
			int next = TREE[node * 2 + (in.bit() ? 1 : 0)];
			if (next >= 0) {
				node = next;
				continue;
			}
			if (length == limit) {
				throw new Bits.WireException("text is too long");
			}
			out[length++] = (byte) ~next;
			node = 0;
		}
		return new String(out, 0, length, Bits.TEXT);
	}
}
