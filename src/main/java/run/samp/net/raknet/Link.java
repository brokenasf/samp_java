package run.samp.net.raknet;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.net.PortUnreachableException;
import java.net.SocketTimeoutException;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;

/** One RakNet connection to a SA-MP server, running on its own thread. */
public final class Link implements AutoCloseable {
	/** Called on the network thread. */
	public interface Listener {
		void connected(int token);

		void rpc(int id, Bits body);

		/** The stream still starts with the packet id. */
		void packet(int id, Bits body);

		/** The last call for this link; the reason is a key of the texts, the detail goes into it. */
		void closed(String reason, String detail);
	}

	private enum State {
		OPENING, CONNECTING, CONNECTED, CLOSED
	}

	private static final long TIMEOUT = 10_000;
	private static final int COOKIE_KEY = 0x6969;

	private final InetSocketAddress server;
	private final String password;
	private final Listener listener;
	private final Delivery delivery = new Delivery();
	private final ConcurrentLinkedQueue<Runnable> tasks = new ConcurrentLinkedQueue<>();
	private final DatagramSocket socket;
	private final Thread thread;
	private volatile State state = State.OPENING;
	private volatile boolean stopping;
	private volatile int ping;
	private String reason = "link.closed";
	private String detail = "";
	private int cookie;
	private long retry = 300;

	public Link(InetSocketAddress server, String password, Listener listener) throws IOException {
		this.server = server;
		this.password = password;
		this.listener = listener;
		socket = new DatagramSocket();
		socket.connect(server);
		socket.setSoTimeout(5);
		thread = new Thread(this::run, "SA-MP " + server);
		thread.setDaemon(true);
	}

	public void start() {
		thread.start();
	}

	public int ping() {
		return ping;
	}

	public void rpc(int id, Bits body) {
		Bits message = new Bits().u8(20).u8(id).compressed(body.bits(), 4).append(body.bytes(), body.bits());
		if (body.bits() == 0) {
			message.compressed(0, 4);
		}
		send(message, switch (id) {
			case 25, 50, 101, 118, 119, 128, 129 -> Datagram.RELIABLE;
			case 26, 96, 154 -> Datagram.RELIABLE_SEQUENCED;
			default -> Datagram.RELIABLE_ORDERED;
		}, 0);
	}

	/** Periodic report that may be lost. */
	public void report(Bits packet) {
		send(packet, Datagram.UNRELIABLE, 0);
	}

	/** Bullets are ordered apart from the movement. */
	public void bullet(Bits packet) {
		send(packet, Datagram.UNRELIABLE_SEQUENCED, 0);
	}

	/** Movement state: only the newest packet matters. */
	public void sync(Bits packet) {
		send(packet, Datagram.UNRELIABLE_SEQUENCED, 1);
	}

	private void send(Bits message, int reliability, int channel) {
		tasks.add(() -> {
			if (state == State.CONNECTED) {
				delivery.send(message, reliability, channel);
			}
		});
	}

	@Override
	public void close() {
		stopping = true;
	}

	private void run() {
		try {
			loop();
		} catch (IOException | RuntimeException error) {
			reason = "link.error";
			detail = String.valueOf(error.getMessage());
		} finally {
			state = State.CLOSED;
			socket.close();
			listener.closed(reason, detail);
		}
	}

	private void loop() throws IOException {
		long started = now();
		long heard = started;
		long nextOpen = 0;
		long nextPing = 0;
		byte[] buffer = new byte[65536];
		while (state != State.CLOSED && !stopping) {
			long now = now();
			if (now - (state == State.CONNECTED ? heard : started) >= TIMEOUT) {
				reason = state == State.CONNECTED ? "link.lost" : "link.silent";
				return;
			}
			if (state == State.OPENING && now >= nextOpen) {
				nextOpen = now + 1000;
				transmit(new byte[] {24, (byte) (cookie ^ COOKIE_KEY), (byte) ((cookie ^ COOKIE_KEY) >> 8)});
			}
			if (state == State.CONNECTED && now >= nextPing) {
				nextPing = now + 1000;
				control(new Bits().u8(6).u32((int) now), Datagram.UNRELIABLE);
			}
			for (Runnable task = tasks.poll(); task != null; task = tasks.poll()) {
				task.run();
			}
			if (state != State.OPENING) {
				flush();
			}
			DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
			try {
				socket.receive(packet);
			} catch (SocketTimeoutException | PortUnreachableException idle) {
				continue;
			}
			byte[] data = Arrays.copyOf(buffer, packet.getLength());
			if (state == State.OPENING) {
				int known = cookie;
				open(data);
				if (known != cookie) {
					nextOpen = 0;
				}
				heard = now();
				continue;
			}
			if (data.length < 2 || data[0] == 25 && data.length == 2 || data[0] == 26 && data.length == 3) {
				continue;
			}
			List<Bits> messages;
			try {
				messages = delivery.receive(Datagram.decode(data));
			} catch (Bits.WireException malformed) {
				continue;
			}
			heard = now();
			for (Bits message : messages) {
				if (message.bits() >= 8) {
					receive(message);
				}
			}
		}
		if (state == State.CONNECTED) {
			control(new Bits().u8(32), Datagram.RELIABLE_ORDERED);
			flush();
		}
	}

	private static long now() {
		return System.nanoTime() / 1_000_000;
	}

	private void transmit(byte[] plain) throws IOException {
		byte[] wire = Tables.encrypt(plain, server.getPort());
		try {
			socket.send(new DatagramPacket(wire, wire.length));
		} catch (PortUnreachableException ignored) {
			// The server may come back before the timeout.
		}
	}

	private void flush() throws IOException {
		for (byte[] datagram : delivery.poll(now(), retry)) {
			transmit(datagram);
		}
	}

	private void control(Bits message, int reliability) {
		delivery.send(message, reliability, 0);
	}

	private void open(byte[] data) {
		if (data.length == 3 && data[0] == 26) {
			cookie = data[1] & 255 | (data[2] & 255) << 8;
		} else if (data.length <= 2 && data.length > 0 && data[0] == 25) {
			state = State.CONNECTING;
			Bits request = new Bits().u8(11);
			if (!password.isEmpty()) {
				request.raw(password.getBytes(Bits.TEXT)).u8(0);
			}
			control(request, Datagram.RELIABLE);
		} else if (data.length > 0 && data.length <= 2) {
			reject(data[0]);
		}
	}

	private void reject(int id) {
		String text = switch (id) {
			case 29 -> "link.rejected";
			case 31 -> "link.full";
			case 35, 36 -> "link.banned";
			case 37 -> "link.password";
			default -> null;
		};
		if (text != null) {
			reason = text;
			state = State.CLOSED;
		}
	}

	private void receive(Bits message) {
		byte[] data = message.bytes();
		int id = data[0] & 255;
		switch (id) {
			case 12 -> {
				if (state == State.CONNECTING && data.length >= 2 && (data[1] & 255) == data.length - 2) {
					int end = data.length > 2 && data[data.length - 1] == 0 ? data.length - 1 : data.length;
					String answer = Tables.answer(new String(data, 2, end - 2, Bits.TEXT));
					control(new Bits().u8(12).string8(answer), Datagram.RELIABLE);
				}
			}
			case 34 -> {
				if (state == State.CONNECTING && data.length == 13) {
					state = State.CONNECTED;
					Bits in = new Bits(data);
					in.raw(9);
					int token = in.u32();
					control(new Bits().u8(30).raw(server.getAddress().getAddress()).u16(server.getPort()), Datagram.RELIABLE);
					control(new Bits().u8(41), Datagram.RELIABLE);
					listener.connected(token);
				}
			}
			case 6 -> {
				if (data.length == 5) {
					control(new Bits().u8(9).raw(Arrays.copyOfRange(data, 1, 5)).u32((int) now()), Datagram.UNRELIABLE);
				}
			}
			case 9 -> {
				if (data.length == 9) {
					Bits in = new Bits(data);
					in.u8();
					int trip = (int) now() - in.u32();
					if (trip >= 0 && trip < TIMEOUT) {
						ping = trip;
						retry = Math.clamp(trip * 3L, 90, 3000);
					}
				}
			}
			case 10 -> control(new Bits().u8(41), Datagram.RELIABLE);
			case 32 -> {
				reason = "link.ended";
				state = State.CLOSED;
			}
			case 33 -> {
				reason = "link.lost";
				state = State.CLOSED;
			}
			case 29, 31, 35, 36, 37 -> reject(id);
			case 20 -> dispatch(message);
			case 40 -> {
				if (data.length > 5 && data[5] == 20) {
					message.raw(5);
					dispatch(message);
				}
			}
			default -> {
				if (state == State.CONNECTED) {
					listener.packet(id, message);
				}
			}
		}
	}

	private void dispatch(Bits message) {
		if (state != State.CONNECTED) {
			return;
		}
		int id;
		Bits body;
		try {
			message.u8();
			id = message.u8();
			int bits = message.compressed(4);
			body = new Bits(message.copy(bits), bits);
		} catch (Bits.WireException malformed) {
			return;
		}
		listener.rpc(id, body);
	}
}
