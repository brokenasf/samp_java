package run.samp.net.raknet;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import run.samp.net.raknet.Datagram.Packet;
import run.samp.net.raknet.Datagram.Split;

/** Retransmission, ordering and fragments of the legacy RakNet reliability layer. Single-threaded. */
public final class Delivery {
	private static final int MTU = 576;
	private static final int FRAGMENT = MTU - 64;
	private static final int HEADER = 20;
	private static final int WINDOW = 32768;

	private static final class Sent {
		final Packet packet;
		long at;

		Sent(Packet packet, long at) {
			this.packet = packet;
			this.at = at;
		}
	}

	private final ArrayDeque<Packet> queue = new ArrayDeque<>();
	private final Map<Integer, Sent> pending = new HashMap<>();
	private final TreeSet<Integer> acks = new TreeSet<>();
	private final TreeSet<Long> seen = new TreeSet<>();
	private final int[] orderOut = new int[32];
	private final int[] sequenceOut = new int[32];
	private final int[] orderIn = new int[32];
	private final int[] sequenceIn = new int[32];
	private final List<Map<Integer, Bits>> waiting = new ArrayList<>();
	private final Map<Integer, Packet[]> fragments = new HashMap<>();
	private long highest;
	private int nextNumber;
	private int nextSplit;

	public Delivery() {
		for (int i = 0; i < 32; i++) {
			waiting.add(new HashMap<>());
		}
	}

	public void send(Bits message, int reliability, int channel) {
		byte[] data = message.bytes();
		int count = (data.length + FRAGMENT - 1) / FRAGMENT;
		if (count > 1 && reliability < Datagram.RELIABLE) {
			reliability = reliability == Datagram.UNRELIABLE ? Datagram.RELIABLE : Datagram.RELIABLE_SEQUENCED;
		}
		int order = switch (reliability) {
			case Datagram.RELIABLE_ORDERED -> orderOut[channel]++ & 0xFFFF;
			case Datagram.UNRELIABLE_SEQUENCED, Datagram.RELIABLE_SEQUENCED -> sequenceOut[channel]++ & 0xFFFF;
			default -> 0;
		};
		for (int i = 0; i < count; i++) {
			byte[] part = Arrays.copyOfRange(data, i * FRAGMENT, Math.min(data.length, (i + 1) * FRAGMENT));
			int bits = i + 1 == count ? message.bits() - i * FRAGMENT * 8 : part.length * 8;
			queue.add(new Packet(nextNumber++ & 0xFFFF, reliability, channel, order,
					count > 1 ? new Split(nextSplit & 0xFFFF, i, count) : null, bits, part));
		}
		if (count > 1) {
			nextSplit++;
		}
	}

	private static boolean older(int value, int expected) {
		return (value - expected & 0xFFFF) >= WINDOW;
	}

	public List<Bits> receive(Datagram datagram) {
		for (int[] range : datagram.acks) {
			for (int number = range[0]; number <= range[1]; number++) {
				pending.remove(number);
			}
		}
		List<Bits> result = new ArrayList<>();
		for (Packet packet : datagram.packets) {
			if (packet.reliable()) {
				acks.add(packet.number());
				long serial = highest + (short) (packet.number() - (int) highest);
				if (serial < highest - WINDOW || !seen.add(serial)) {
					continue;
				}
				highest = Math.max(highest, serial);
				seen.headSet(highest - WINDOW).clear();
			}
			int channel = packet.channel();
			if (packet.sequenced() && older(packet.order(), sequenceIn[channel])) {
				continue;
			}
			Bits message = packet.split() == null ? new Bits(packet.data(), packet.bits()) : assemble(packet);
			if (message == null) {
				continue;
			}
			if (packet.sequenced()) {
				sequenceIn[channel] = packet.order() + 1 & 0xFFFF;
				result.add(message);
			} else if (packet.reliability() == Datagram.RELIABLE_ORDERED) {
				if (older(packet.order(), orderIn[channel])) {
					continue;
				}
				Map<Integer, Bits> held = waiting.get(channel);
				held.put(packet.order(), message);
				for (Bits next = held.remove(orderIn[channel]); next != null; next = held.remove(orderIn[channel])) {
					result.add(next);
					orderIn[channel] = orderIn[channel] + 1 & 0xFFFF;
				}
			} else {
				result.add(message);
			}
		}
		return result;
	}

	private Bits assemble(Packet packet) {
		Split split = packet.split();
		Packet[] parts = fragments.computeIfAbsent(split.id(), id -> new Packet[split.count()]);
		if (parts.length != split.count()) {
			throw new Bits.WireException("inconsistent fragments");
		}
		parts[split.index()] = packet;
		for (Packet part : parts) {
			if (part == null) {
				return null;
			}
		}
		fragments.remove(split.id());
		Bits whole = new Bits();
		for (Packet part : parts) {
			whole.append(part.data(), part.bits());
		}
		return new Bits(whole.bytes(), whole.bits());
	}

	/** Plain datagrams that are due now. */
	public List<byte[]> poll(long now, long retry) {
		List<byte[]> result = new ArrayList<>();
		Datagram open = new Datagram();
		int size = 4;
		for (int number : acks) {
			int[] last = open.acks.isEmpty() ? null : open.acks.getLast();
			if (last != null && last[1] + 1 == number) {
				last[1] = number;
				continue;
			}
			open.acks.add(new int[] {number, number});
			size += 5;
			if (size > MTU - 40) {
				result.add(open.encode());
				open = new Datagram();
				size = 4;
			}
		}
		acks.clear();
		List<Packet> due = new ArrayList<>();
		for (Sent sent : pending.values()) {
			if (now - sent.at >= retry) {
				sent.at = now;
				due.add(sent.packet);
			}
		}
		for (Iterator<Packet> it = queue.iterator(); it.hasNext();) {
			Packet packet = it.next();
			it.remove();
			due.add(packet);
			if (packet.reliable()) {
				pending.put(packet.number(), new Sent(packet, now));
			}
		}
		for (Packet packet : due) {
			int cost = HEADER + packet.data().length;
			if (size + cost > MTU - 29 && !(open.acks.isEmpty() && open.packets.isEmpty())) {
				result.add(open.encode());
				open = new Datagram();
				size = 4;
			}
			open.packets.add(packet);
			size += cost;
		}
		if (!open.acks.isEmpty() || !open.packets.isEmpty()) {
			result.add(open.encode());
		}
		return result;
	}
}
