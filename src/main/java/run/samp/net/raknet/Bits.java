package run.samp.net.raknet;

import java.nio.charset.Charset;
import java.util.Arrays;

/** RakNet 2.52 bit stream: bits go from the high end of every byte, numbers are little-endian. */
public final class Bits {
	public static final Charset TEXT = Charset.forName("windows-1251");

	private byte[] data;
	private int position;
	private int length;

	/** Empty stream for writing. */
	public Bits() {
		data = new byte[64];
	}

	/** Stream for reading. */
	public Bits(byte[] data, int bits) {
		if (bits > data.length * 8) {
			throw new WireException("declared length exceeds data");
		}
		this.data = data;
		length = bits;
	}

	public Bits(byte[] data) {
		this(data, data.length * 8);
	}

	public int bits() {
		return length;
	}

	public byte[] bytes() {
		return Arrays.copyOf(data, (length + 7) / 8);
	}

	public int remaining() {
		return length - position;
	}

	// ---------- writing ----------

	public Bits bit(boolean value) {
		if (length == data.length * 8) {
			data = Arrays.copyOf(data, data.length * 2);
		}
		if (value) {
			data[length >> 3] |= (byte) (0x80 >> (length & 7));
		}
		length++;
		return this;
	}

	public Bits bits(int value, int count) {
		for (int shift = count - 1; shift >= 0; shift--) {
			bit((value >>> shift & 1) != 0);
		}
		return this;
	}

	public Bits u8(int value) {
		return bits(value, 8);
	}

	public Bits u16(int value) {
		return u8(value).u8(value >>> 8);
	}

	public Bits u32(int value) {
		return u16(value).u16(value >>> 16);
	}

	public Bits f32(float value) {
		return u32(Float.floatToRawIntBits(value));
	}

	public Bits raw(byte[] values) {
		for (byte value : values) {
			u8(value);
		}
		return this;
	}

	public Bits string8(String text) {
		byte[] raw = text.getBytes(TEXT);
		return u8(raw.length).raw(raw);
	}

	public Bits string32(String text) {
		byte[] raw = text.getBytes(TEXT);
		return u32(raw.length).raw(raw);
	}

	public Bits append(byte[] source, int count) {
		for (int i = 0; i < count; i++) {
			bit((source[i >> 3] >> (7 - (i & 7)) & 1) != 0);
		}
		return this;
	}

	/** RakNet compressed integer of the given byte size. */
	public Bits compressed(int value, int size) {
		for (int i = size - 1; i > 0; i--) {
			boolean zero = (value >>> i * 8 & 255) == 0;
			bit(zero);
			if (!zero) {
				for (int b = 0; b <= i; b++) {
					u8(value >>> b * 8);
				}
				return this;
			}
		}
		boolean half = (value & 255) < 16;
		return bit(half).bits(value, half ? 4 : 8);
	}

	Bits aligned(byte[] bytes) {
		while ((length & 7) != 0) {
			bit(false);
		}
		return raw(bytes);
	}

	// ---------- reading ----------

	public boolean bit() {
		if (position >= length) {
			throw new WireException("truncated");
		}
		boolean value = (data[position >> 3] >> (7 - (position & 7)) & 1) != 0;
		position++;
		return value;
	}

	int take(int count) {
		int value = 0;
		for (int i = 0; i < count; i++) {
			value = value << 1 | (bit() ? 1 : 0);
		}
		return value;
	}

	public int u8() {
		return take(8);
	}

	public int u16() {
		return u8() | u8() << 8;
	}

	public int i16() {
		return (short) u16();
	}

	public int u32() {
		return u16() | u16() << 16;
	}

	public float f32() {
		return Float.intBitsToFloat(u32());
	}

	/** Coordinates: rejects NaN and infinity. */
	public float real() {
		float value = f32();
		if (!Float.isFinite(value)) {
			throw new WireException("not a finite number");
		}
		return value;
	}

	public float[] vector() {
		return new float[] {real(), real(), real()};
	}

	public byte[] raw(int count) {
		if (count < 0 || count > remaining() / 8) {
			throw new WireException("truncated");
		}
		byte[] out = new byte[count];
		for (int i = 0; i < count; i++) {
			out[i] = (byte) u8();
		}
		return out;
	}

	public String string8() {
		return new String(raw(u8()), TEXT);
	}

	public String string32() {
		return new String(raw(u32()), TEXT);
	}

	public int compressed(int size) {
		for (int i = size - 1; i > 0; i--) {
			if (!bit()) {
				int value = 0;
				for (int b = 0; b <= i; b++) {
					value |= u8() << b * 8;
				}
				return value;
			}
		}
		return take(bit() ? 4 : 8);
	}

	public byte[] copy(int count) {
		if (count < 0 || count > remaining()) {
			throw new WireException("truncated");
		}
		byte[] out = new byte[(count + 7) / 8];
		for (int i = 0; i < count; i++) {
			if (bit()) {
				out[i >> 3] |= (byte) (0x80 >> (i & 7));
			}
		}
		return out;
	}

	byte[] aligned(int count) {
		position = position + 7 & ~7;
		if (count > (length - position) / 8) {
			throw new WireException("truncated");
		}
		byte[] out = Arrays.copyOfRange(data, position >> 3, (position >> 3) + count);
		position += count * 8;
		return out;
	}

	/** Unit quaternion w, x, y, z of the server sync packets. */
	public float[] quaternion() {
		boolean[] negative = {bit(), bit(), bit(), bit()};
		float[] q = new float[4];
		float rest = 1;
		for (int i = 1; i < 4; i++) {
			q[i] = u16() / 65535f;
			rest -= q[i] * q[i];
			q[i] = negative[i] ? -q[i] : q[i];
		}
		q[0] = (float) Math.sqrt(Math.max(0, rest));
		q[0] = negative[0] ? -q[0] : q[0];
		return q;
	}

	/** Direction with a separate length, as in the server sync packets. */
	public float[] velocity() {
		float magnitude = real();
		float[] v = new float[3];
		if (magnitude > 0.00001f) {
			for (int i = 0; i < 3; i++) {
				v[i] = (u16() / 32767.5f - 1) * magnitude;
			}
		}
		return v;
	}

	/** Malformed data from the peer. */
	public static final class WireException extends RuntimeException {
		private static final long serialVersionUID = 1;

		public WireException(String message) {
			super(message);
		}
	}
}
