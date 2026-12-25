package run.samp.net.raknet;

import java.util.ArrayList;
import java.util.List;

/** Acknowledged ranges followed by packets. */
public final class Datagram {
	public static final int UNRELIABLE = 6;
	public static final int UNRELIABLE_SEQUENCED = 7;
	public static final int RELIABLE = 8;
	public static final int RELIABLE_ORDERED = 9;
	static final int RELIABLE_SEQUENCED = 10;

	record Split(int id, int index, int count) {
	}

	record Packet(int number, int reliability, int channel, int order, Split split, int bits, byte[] data) {
		boolean reliable() {
			return reliability >= RELIABLE;
		}

		boolean sequenced() {
			return reliability == UNRELIABLE_SEQUENCED || reliability == RELIABLE_SEQUENCED;
		}

		private boolean numbered() {
			return sequenced() || reliability == RELIABLE_ORDERED;
		}
	}

	final List<int[]> acks = new ArrayList<>();
	final List<Packet> packets = new ArrayList<>();

	byte[] encode() {
		Bits out = new Bits();
		out.bit(!acks.isEmpty());
		if (!acks.isEmpty()) {
			out.compressed(acks.size(), 2);
			for (int[] range : acks) {
				out.bit(range[0] == range[1]).u16(range[0]);
				if (range[0] != range[1]) {
					out.u16(range[1]);
				}
			}
		}
		for (Packet packet : packets) {
			out.u16(packet.number).bits(packet.reliability, 4);
			if (packet.numbered()) {
				out.bits(packet.channel, 5).u16(packet.order);
			}
			out.bit(packet.split != null);
			if (packet.split != null) {
				out.u16(packet.split.id).compressed(packet.split.index, 4).compressed(packet.split.count, 4);
			}
			out.compressed(packet.bits, 2).aligned(packet.data);
		}
		return out.bytes();
	}

	public static Datagram decode(byte[] data) {
		Bits in = new Bits(data);
		Datagram result = new Datagram();
		if (in.bit()) {
			int count = in.compressed(2);
			for (int i = 0; i < count; i++) {
				boolean single = in.bit();
				int min = in.u16();
				int max = single ? min : in.u16();
				if (max < min) {
					throw new Bits.WireException("acknowledged range");
				}
				result.acks.add(new int[] {min, max});
			}
		}
		while (in.remaining() >= 16) {
			int number = in.u16();
			int reliability = in.take(4);
			if (reliability < UNRELIABLE || reliability > RELIABLE_SEQUENCED) {
				throw new Bits.WireException("reliability " + reliability);
			}
			boolean numbered = reliability != UNRELIABLE && reliability != RELIABLE;
			int channel = numbered ? in.take(5) : 0;
			int order = numbered ? in.u16() : 0;
			Split split = null;
			if (in.bit()) {
				split = new Split(in.u16(), in.compressed(4), in.compressed(4));
				if (split.count <= 0 || split.count > 4096 || split.index < 0 || split.index >= split.count) {
					throw new Bits.WireException("fragment");
				}
			}
			int bits = in.compressed(2);
			if (bits == 0) {
				throw new Bits.WireException("empty packet");
			}
			result.packets.add(new Packet(number, reliability, channel, order, split, bits, in.aligned((bits + 7) / 8)));
		}
		return result;
	}
}
