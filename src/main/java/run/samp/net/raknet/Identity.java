package run.samp.net.raknet;

import java.math.BigInteger;
import java.util.Locale;

/** Client identifier in the form SA-MP servers accept: a multiple of 1001 in hexadecimal. */
public final class Identity {
	private Identity() {
	}

	public static String key(byte[] random) {
		byte[] digits = new byte[21]; // big-endian, leading zero keeps the number positive
		for (int i = 0; i < 20; i++) {
			int v = random[i] & 255;
			int a = v & 3;
			int b = v >> 2 & 3;
			int c = v >> 4 & 3;
			int d = v >> 6;
			digits[20 - i] = (byte) (Math.min(a, b) | Math.max(a, b) << 2 | (Math.min(c, d) | Math.max(c, d) << 2) << 4);
		}
		digits[1] |= 0x0C;
		return new BigInteger(digits).multiply(BigInteger.valueOf(1001)).toString(16).toUpperCase(Locale.ROOT);
	}
}
