package run.samp.net.query;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.UnknownHostException;
import java.util.Arrays;

import run.samp.net.raknet.Bits;

/** Server address and the public information request of the server browser. */
public final class Query {
	public static final String SCHEME = "samp://";
	public static final int DEFAULT_PORT = 7777;
	private static final int TIMEOUT = 3000;

	public record Info(boolean password, int players, int capacity, String name, String mode, String language, int ping) {
	}

	private Query() {
	}

	public static boolean isSamp(String address) {
		return address.regionMatches(true, 0, SCHEME, 0, SCHEME.length());
	}

	/** Null when the text is not samp://host[:port]. */
	public static InetSocketAddress parse(String address) {
		if (!isSamp(address)) {
			return null;
		}
		String rest = address.substring(SCHEME.length()).strip();
		int colon = rest.indexOf(':');
		String host = colon < 0 ? rest : rest.substring(0, colon);
		if (!host.matches("[A-Za-z0-9.-]+")) {
			return null;
		}
		try {
			int port = colon < 0 ? DEFAULT_PORT : Integer.parseInt(rest.substring(colon + 1));
			return port > 0 && port < 65536 ? InetSocketAddress.createUnresolved(host, port) : null;
		} catch (NumberFormatException error) {
			return null;
		}
	}

	/** Blocking lookup; SA-MP works over IPv4 only. */
	public static InetSocketAddress resolve(InetSocketAddress address) throws UnknownHostException {
		for (InetAddress found : InetAddress.getAllByName(address.getHostString())) {
			if (found.getAddress().length == 4) {
				return new InetSocketAddress(found, address.getPort());
			}
		}
		throw new UnknownHostException(address.getHostString());
	}

	/** Blocking request; throws SocketTimeoutException when the server is silent. */
	public static Info info(InetSocketAddress server) throws IOException {
		byte[] request = new Bits().raw(new byte[] {'S', 'A', 'M', 'P'}).raw(server.getAddress().getAddress())
				.u16(server.getPort()).u8('i').bytes();
		try (DatagramSocket socket = new DatagramSocket()) {
			socket.connect(server);
			socket.setSoTimeout(TIMEOUT);
			long sent = System.nanoTime();
			socket.send(new DatagramPacket(request, request.length));
			DatagramPacket reply = new DatagramPacket(new byte[2048], 2048);
			socket.receive(reply);
			int ping = (int) ((System.nanoTime() - sent) / 1_000_000);
			byte[] data = Arrays.copyOf(reply.getData(), reply.getLength());
			if (data.length < 11 || !Arrays.equals(data, 0, 11, request, 0, 11)) {
				throw new IOException("unexpected reply");
			}
			Bits in = new Bits(data);
			in.raw(11);
			return new Info(in.u8() != 0, in.u16(), in.u16(), in.string32(), in.string32(), in.string32(), ping);
		} catch (Bits.WireException malformed) {
			throw new IOException(malformed);
		}
	}
}
