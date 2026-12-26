package run.samp.net;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.SocketAddress;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;

import run.samp.net.raknet.Bits;
import run.samp.net.raknet.Datagram;
import run.samp.net.raknet.Delivery;
import run.samp.net.raknet.Tables;

/** Minimal SA-MP peer for the client test: accepts one client and plays a fixed scene. */
public final class FakeServer implements AutoCloseable {
	private static final int COOKIE = 0x1234;
	private static final int FOOT_BYTES = 68;
	private static final int DRIVER_BYTES = 62;
	private static final String CHALLENGE = "abc";

	public final List<String> log = new CopyOnWriteArrayList<>();
	/** Movement packets by number, and messages with 1000 added to theirs. */
	public final Map<Integer, List<byte[]>> received = new ConcurrentHashMap<>();
	public volatile float[] lastPosition;
	public volatile int syncs;
	/** Body of the last movement packet on foot. */
	public volatile byte[] foot;
	public volatile float[] spectated;
	public volatile int stats;
	public volatile int drunk;
	public volatile int vehicle = -1;
	/** Body of the last packet of the driver. */
	public volatile byte[] driving;
	public volatile float[] vehiclePosition;

	/** For the fight: the way hits are measured, no running player, and what the client has sent. */
	public volatile int compensation;
	public volatile boolean still;
	/** Empty when everybody may enter. */
	public volatile String password = "";
	/** An empty world without the usual scene. */
	public volatile boolean empty;
	public volatile int keys;
	public volatile int health;
	public final List<byte[]> bullets = new CopyOnWriteArrayList<>();
	public final List<byte[]> inventories = new CopyOnWriteArrayList<>();
	public final List<byte[]> aims = new CopyOnWriteArrayList<>();
	public final List<String> damage = new CopyOnWriteArrayList<>();

	private final DatagramSocket socket;
	private final Delivery delivery = new Delivery();
	private final Queue<Runnable> pushed = new ConcurrentLinkedQueue<>();
	private SocketAddress client;
	private volatile boolean running = true;
	private long sceneStart;

	public FakeServer() throws IOException {
		socket = new DatagramSocket(0, InetAddress.getLoopbackAddress());
		socket.setSoTimeout(5);
		Thread thread = new Thread(this::run, "Fake SA-MP server");
		thread.setDaemon(true);
		thread.start();
	}

	public int port() {
		return socket.getLocalPort();
	}

	private void run() {
		byte[] buffer = new byte[4096];
		while (running) {
			try {
				for (Runnable task = pushed.poll(); task != null; task = pushed.poll()) {
					task.run();
				}
				if (client != null) {
					scene();
					for (byte[] out : delivery.poll(System.nanoTime() / 1_000_000, 200)) {
						socket.send(new DatagramPacket(out, out.length, client));
					}
				}
				DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
				socket.receive(packet);
				receive(packet);
			} catch (SocketTimeoutException idle) {
				// Nothing arrived.
			} catch (IOException | RuntimeException error) {
				if (running) {
					log.add("error " + error);
				}
			}
		}
	}

	private void receive(DatagramPacket packet) throws IOException {
		byte[] wire = Arrays.copyOf(packet.getData(), packet.getLength());
		if (wire.length > 4 && wire[0] == 'S' && wire[1] == 'A' && wire[2] == 'M' && wire[3] == 'P') {
			byte[] reply = new Bits().raw(Arrays.copyOf(wire, 11)).u8(password.isEmpty() ? 0 : 1).u16(37).u16(500).string32("Тестовый сервер")
					.string32("freeroam").string32("Russian").bytes();
			socket.send(new DatagramPacket(reply, reply.length, packet.getSocketAddress()));
			return;
		}
		byte[] data = Tables.decrypt(wire, port());
		if (data.length == 3 && data[0] == 24) {
			int cookie = (data[1] & 255 | (data[2] & 255) << 8) ^ 0x6969;
			byte[] reply = cookie == COOKIE ? new byte[] {25, 0} : new byte[] {26, (byte) COOKIE, (byte) (COOKIE >> 8)};
			socket.send(new DatagramPacket(reply, reply.length, packet.getSocketAddress()));
			return;
		}
		client = packet.getSocketAddress();
		for (Bits message : delivery.receive(Datagram.decode(data))) {
			handle(message);
		}
	}

	/** Text in the code of the string compressor, without its length. */
	private static Bits packed(String text) {
		Bits packed = new Bits();
		List<String> codes = Huffman.CODES;
		for (byte symbol : text.getBytes(Bits.TEXT)) {
			String[] code = codes.get(symbol & 255).split(" ");
			packed.bits(Integer.parseInt(code[0]), Integer.parseInt(code[1]));
		}
		return packed;
	}

	private void handle(Bits in) {
		int id = in.u8();
		received.computeIfAbsent(id, key -> new CopyOnWriteArrayList<>()).add(in.bytes());
		switch (id) {
			case 11 -> {
				byte[] rest = in.bytes();
				String given = rest.length < 2 ? "" : new String(rest, 1, rest.length - 1, Bits.TEXT).replace("\0", "");
				delivery.send(given.equals(password) ? new Bits().u8(12).string8(CHALLENGE) : new Bits().u8(37), Datagram.RELIABLE, 0);
			}
			case 12 -> {
				String answer = in.string8();
				log.add("auth " + answer.equals("4597211CAB0D1A5B6D39E461B0C598D005D95090"));
				delivery.send(new Bits().u8(34).raw(new byte[] {127, 0, 0, 1}).u16(1000).u16(0).u32(777), Datagram.RELIABLE, 0);
			}
			case 6 -> delivery.send(new Bits().u8(9).raw(in.raw(4)).u32(0), Datagram.UNRELIABLE, 0);
			case 20 -> {
				int rpc = in.u8();
				int bits = in.compressed(4);
				rpc(rpc, new Bits(in.copy(bits), bits));
			}
			case 207 -> {
				foot = in.raw(FOOT_BYTES);
				Bits body = new Bits(foot);
				body.raw(4);
				keys = body.u16();
				lastPosition = body.vector();
				body.raw(16);
				health = body.u8();
				syncs++;
			}
			case 200 -> {
				driving = in.raw(DRIVER_BYTES);
				Bits body = new Bits(driving);
				vehicle = body.u16();
				body.raw(22);
				vehiclePosition = body.vector();
			}
			case 206 -> bullets.add(in.bytes());
			case 204 -> inventories.add(in.bytes());
			case 203 -> aims.add(in.bytes());
			case 205 -> {
				in.u32();
				drunk = in.u32();
				stats++;
			}
			case 212 -> {
				in.raw(6);
				spectated = in.vector();
			}
			case 32 -> log.add("left");
			default -> {
			}
		}
	}

	public void rpc(int id, Bits body, boolean send) {
		Bits out = new Bits().u8(20).u8(id).compressed(body.bits(), 4).append(body.bytes(), body.bits());
		delivery.send(out, Datagram.RELIABLE_ORDERED, 0);
	}

	/** Sends a message from the thread of the test. */
	public void push(int id, Bits body) {
		pushed.add(() -> rpc(id, body, true));
	}

	/** Sends a movement packet from the thread of the test. */
	public void packet(Bits body) {
		pushed.add(() -> delivery.send(body, Datagram.UNRELIABLE_SEQUENCED, 1));
	}

	/** A text as the string compressor of RakNet writes it, after what the message has before it. */
	public static Bits compressed(Bits out, String text) {
		Bits packed = packed(text);
		return out.compressed(packed.bits(), 2).append(packed.bytes(), packed.bits());
	}

	/** Dialog with a compressed text. */
	public static Bits dialog(int id, int style, String title, String first, String second, String text) {
		Bits packed = packed(text);
		return new Bits().u16(id).u8(style).string8(title).string8(first).string8(second).compressed(packed.bits(), 2)
				.append(packed.bytes(), packed.bits());
	}

	private static final class Huffman {
		static final List<String> CODES;

		static {
			try (InputStream in = FakeServer.class.getResourceAsStream("/samp/huffman.txt")) {
				CODES = new String(in.readAllBytes(), StandardCharsets.US_ASCII).lines().toList();
			} catch (IOException error) {
				throw new UncheckedIOException(error);
			}
		}
	}

	private void rpc(int id, Bits in) {
		received.computeIfAbsent(1000 + id, key -> new CopyOnWriteArrayList<>()).add(in.bytes());
		switch (id) {
			case 25 -> {
				int version = in.u32();
				in.u8();
				String name = in.string8();
				int challenge = in.u32();
				log.add("join " + version + " " + !name.isEmpty() + " " + (challenge == (777 ^ 4057)));
				rpc(139, init(compensation), true);
				rpc(137, new Bits().u16(5).u32(0xFF8800FF).u8(0).string8("Carl_Johnson"), true);
			}
			case 128 -> {
				log.add("class " + in.u32());
				rpc(128, spawn(new Bits().u8(1)), true);
			}
			case 129 -> rpc(129, new Bits().u32(1), true);
			case 52 -> {
				log.add("spawned");
				if (empty) {
					return;
				}
				sceneStart = System.nanoTime();
				rpc(32, vector(new Bits().u16(5).u8(255).u32(0), 2495, -1678, 13.4f).f32(180).u32(0xFF8800FF).u8(4).raw(new byte[22]), true);
				rpc(171, vector(new Bits().u16(1).u32(105), 2491, -1680, 13.35f).f32(200).f32(100).u8(1), true);
				rpc(173, animation(1, "BEACH", "ParkSit_M_loop"), true);
				rpc(171, vector(new Bits().u16(2).u32(106), 2493, -1681.5f, 13.35f).f32(180).f32(100).u8(1), true);
				rpc(173, animation(2, "DANCING", "dnce_M_b"), true);
				rpc(171, vector(new Bits().u16(3).u32(107), 2499, -1681.5f, 13.35f).f32(180).f32(100).u8(1), true);
				rpc(173, animation(3, "ped", "handsup"), true);
				rpc(113, vector(vector(vector(new Bits().u16(5).u32(0).bit(true).u32(19064).u32(2), 0.12f, 0.04f, 0), 0, 90, 90), 1.3f, 1.3f, 1.3f)
						.u32(0).u32(0), true);
				rpc(113, vector(vector(vector(new Bits().u16(0).u32(0).bit(true).u32(19064).u32(2), 0.12f, 0.04f, 0), 0, 90, 90), 1.3f, 1.3f, 1.3f)
						.u32(0).u32(0), true);
				rpc(22, new Bits().u32(30).u32(100), true);
				rpc(44, vector(vector(new Bits().u16(3).u32(1225), 2497, -1680, 13.0f), 0, 0, 0).f32(300).u8(0).u16(0xFFFF).u16(0xFFFF).u8(0), true);
				rpc(95, vector(new Bits().u32(7).u32(1240).u32(1), 2495.3f, -1684.5f, 13.4f), true);
				vehicle(20, 411, 2489, -1684, 13.1f, 60, 3);
				vehicle(21, 562, 2505, -1684, 13.1f, 20, 6);
				rpc(108, new Bits().u16(1).f32(2380).f32(-1760).f32(2560).f32(-1640).u32(0x8000C000), true);
				rpc(108, new Bits().u16(2).f32(2560).f32(-1760).f32(2700).f32(-1600).u32(0x80C000C0), true);
				rpc(56, vector(new Bits().u8(1), 2520, -1660, 13).u8(30).u32(-1).u8(1), true);
				rpc(107, vector(new Bits(), 2499, -1674, 13.3f).f32(1.5f), true);
				rpc(36, vector(new Bits().u16(4).u32(0xFFCC00FF), 2491, -1680, 14.6f).f32(40).u8(0).u16(0xFFFF).u16(0xFFFF)
						.compressed(packed("Sweet\n{FFFFFF}talk").bits(), 2).append(packed("Sweet\n{FFFFFF}talk").bytes(), packed("Sweet\n{FFFFFF}talk").bits()), true);
				rpc(18, new Bits().u32(1500), true);
				rpc(133, new Bits().u8(2), true);
				rpc(60, new Bits().u32(95_000), true);
				rpc(55, new Bits().u16(5).u16(5).u8(24), true);
				rpc(59, new Bits().u16(5).u32(0xFFFFFFFF).f32(30).u32(60_000).string8("йоу"), true);
				rpc(93, new Bits().u32(0x00FF00FF).string32("Привет из {FF0000}SA-MP"), true);
				rpc(101, new Bits().u16(5).string8("йо, Гроув-стрит"), true);
			}
			case 101 -> log.add("chat " + in.string8());
			case 50 -> {
				String command = in.string32();
				log.add("command " + command);
				if (command.equals("/interior")) {
					rpc(156, new Bits().u8(17), true);
					rpc(12, vector(new Bits(), -25.88f, -185.87f, 1003.55f), true);
				} else if (command.equals("/street")) {
					rpc(156, new Bits().u8(0), true);
					rpc(12, vector(new Bits(), 2495.3f, -1687.2f, 13.5f), true);
				}
			}
			case 62 -> log.add("dialog " + in.u16() + " " + in.u8() + " " + in.i16() + " " + in.string8());
			case 26 -> log.add("enter " + in.u16() + " " + in.u8());
			case 154 -> log.add("exit " + in.u16());
			case 119 -> log.add("map " + Math.round(in.f32()) + " " + Math.round(in.f32()));
			case 118 -> log.add("interior " + in.u8());
			case 131 -> log.add("pickup " + in.u32());
			case 83 -> log.add("textdraw " + in.u16());
			case 132 -> log.add("menu row " + in.u8());
			case 140 -> log.add("menu exit");
			case 53 -> log.add("death " + in.u8() + " " + in.u16());
			case 115 -> {
				log.add("rpc 115");
				damage.add((in.bit() ? "take " : "give ") + wound(in));
			}
			case 177 -> damage.add((in.bit() ? "bad " : "actor ") + wound(in));
			default -> log.add("rpc " + id);
		}
	}

	/** Start of a game mode with one class. */
	public static Bits init() {
		return init(0);
	}

	private static Bits init(int compensation) {
		return new Bits().bit(true).bit(false).bit(false).bit(false).f32(0).bit(false).f32(70).bit(false).bit(true).bit(false)
				.u32(1).u16(0).bit(true).u32(1).u8(12).u8(1).f32(0.008f).bit(false).u32(0).bit(false).raw(new byte[16]).u32(compensation)
				.string8("Тестовый сервер").raw(new byte[212]).u32(0);
	}

	public static Bits spawn(Bits out) {
		return vector(out.u8(255).u32(0).u8(0), 2495.3f, -1687.2f, 13.5f).f32(0).raw(new byte[24]);
	}

	public static Bits vector(Bits out, float x, float y, float z) {
		return out.f32(x).f32(y).f32(z);
	}

	private void vehicle(int id, int model, float x, float y, float z, float angle, int colour) {
		rpc(164, vector(new Bits().u16(id).u32(model), x, y, z).f32(angle).u8(colour).u8(1).f32(1000).raw(new byte[27]).u32(-1).u32(-1), true);
	}

	private static Bits animation(int id, String library, String name) {
		return new Bits().u16(id).string8(library).string8(name).f32(4.1f).bit(!name.equals("handsup")).bit(false).bit(false)
				.bit(name.equals("handsup")).u32(0);
	}

	private static String wound(Bits in) {
		return in.u16() + " " + Math.round(in.f32() * 100) / 100f + " " + in.u32() + " " + in.u32();
	}

	/** A movement packet of another player who stands and presses the given keys. */
	public void foot(int player, float x, float y, float z, float angle, int pressed, int weapon) {
		foot(player, x, y, z, angle, pressed, weapon, 0);
	}

	/** The same with the packed number of a clip. */
	public void foot(int player, float x, float y, float z, float angle, int pressed, int weapon, int clip) {
		pushed.add(() -> {
			Bits out = new Bits().u8(207).u16(player).bit(false).bit(false).u16(pressed);
			vector(out, x, y, z);
			double half = Math.toRadians(angle) / 2;
			float turn = (float) -Math.sin(half);
			out.bit(Math.cos(half) < 0).bit(false).bit(false).bit(turn < 0).u16(0).u16(0).u16((int) (Math.abs(turn) * 65535));
			out.u8(0xA7).u8(weapon).u8(0).f32(0).bit(false).bit(clip != 0);
			if (clip != 0) {
				out.u32(clip);
			}
			delivery.send(out, Datagram.UNRELIABLE_SEQUENCED, 1);
		});
	}

	/** The camera of another player. */
	public void look(int player, int mode, float[] front) {
		pushed.add(() -> {
			Bits out = vector(vector(new Bits().u8(203).u16(player).u8(mode), front[0], front[1], front[2]), 0, 0, 0);
			delivery.send(out.f32(0).u8(0xBF).u8(198), Datagram.UNRELIABLE_SEQUENCED, 1);
		});
	}

	/** A bullet of another player. */
	public void shoot(int player, int kind, int id, float[] from, float[] point, float[] offset, int weapon) {
		pushed.add(() -> {
			Bits out = new Bits().u8(206).u16(player).u8(kind).u16(id);
			for (float[] v : new float[][] {from, point, offset}) {
				vector(out, v[0], v[1], v[2]);
			}
			delivery.send(out.u8(weapon), Datagram.UNRELIABLE_SEQUENCED, 0);
		});
	}

	private long lastFrame;

	/** The other player runs along the street and jumps. */
	private void scene() {
		long now = System.nanoTime();
		if (still || sceneStart == 0 || now - lastFrame < 40_000_000) {
			return;
		}
		lastFrame = now;
		double t = (now - sceneStart) / 1e9;
		float x = (float) (2495 + 4 * Math.sin(t));
		float jump = (float) Math.max(0, Math.sin(t * 4));
		Bits out = new Bits().u8(207).u16(5).bit(false).bit(true).u16(-128 & 0xFFFF).u16(8);
		vector(out, x, -1678, 13.4f + jump);
		double half = Math.toRadians(Math.cos(t) > 0 ? 270 : 90) / 2;
		float z = (float) -Math.sin(half);
		out.bit(Math.cos(half) < 0).bit(false).bit(false).bit(z < 0).u16(0).u16(0).u16((int) (Math.abs(z) * 65535));
		out.u8(0xF0).u8(30).u8(0).f32(0).bit(false).bit(false);
		delivery.send(out, Datagram.UNRELIABLE_SEQUENCED, 1);
	}

	@Override
	public void close() {
		running = false;
		socket.close();
	}
}
