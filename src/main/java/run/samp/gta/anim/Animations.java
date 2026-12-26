package run.samp.gta.anim;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.jspecify.annotations.Nullable;

import run.samp.gta.io.Archive;

/** Clips of the installed game by library and name; libraries are read on first use. */
public final class Animations {
	private static final String BASE = "ped";

	/** Arms of the special actions "cuffed" and "carry", which the original client sets without a clip. */
	private static final float[][] CUFFED = {{31, -0.6683f, 0.1805f, -0.7216f, -0.0125f}, {32, 0.0419f, 0.5284f, 0.0766f, 0.8445f},
			{33, -0.0998f, 0.5562f, 0.2921f, 0.7716f}, {34, -0.5221f, -0.3865f, -0.4405f, 0.6197f}, {21, 0.6402f, -0.1337f, -0.7548f, -0.0510f},
			{22, 0.0143f, -0.5073f, 0.1135f, 0.8541f}, {23, 0.1274f, -0.5505f, 0.3303f, 0.7560f}, {24, 0.5798f, 0.4646f, -0.2425f, 0.6238f}};
	private static final float[][] CARRYING = {{31, -0.6432f, -0.0740f, -0.7482f, -0.1446f}, {32, -0.1306f, 0.5489f, -0.1104f, 0.8182f},
			{33, 0, 0, -0.6211f, 0.7837f}, {34, -0.9869f, -0.0742f, 0.0269f, -0.1409f}, {21, 0.6473f, 0.0884f, -0.7404f, -0.1580f},
			{22, 0.1783f, -0.5778f, -0.0679f, 0.7936f}, {23, 0, 0, -0.5709f, 0.8210f}, {24, -0.9629f, -0.0369f, -0.0142f, 0.2669f}};

	public final Animation cuffed = Animation.still("cuffed", CUFFED);
	public final Animation carrying = Animation.still("carrying", CARRYING);
	public final Skeleton skeleton;
	/** The standing pose, which fills the bones a clip does not move. */
	public final Animation.Pose idle = new Animation.Pose();
	private final Archive archive = new Archive();
	private final Map<String, Map<String, Animation>> libraries = new HashMap<>();
	/** "library:name" in the order of the protocol, which counts from one. */
	private final List<String> names;
	/** Numbers by the name alone: the first library that has it. */
	private final Map<String, Integer> first = new HashMap<>();

	public Animations(Path root) throws IOException {
		for (String name : new String[] {"anim/anim.img", "SAMP/SAMP.img", "models/gta3.img"}) {
			archive.add(root.resolve(name));
		}
		skeleton = Skeleton.read(archive.read("bmyst.dff"));
		libraries.put(BASE, Animation.read(ByteBuffer.wrap(Files.readAllBytes(root.resolve("anim/ped.ifp"))).order(ByteOrder.LITTLE_ENDIAN)));
		find(BASE, "idle_stance").sample(0, false, idle);
		try (InputStream in = Animations.class.getResourceAsStream("/samp/animations.txt")) {
			names = new String(in.readAllBytes(), StandardCharsets.US_ASCII).toLowerCase(Locale.ROOT).lines().toList();
		}
		for (int i = 0; i < names.size(); i++) {
			first.putIfAbsent(names.get(i).split(":")[1], i + 1);
		}
	}

	/** Null when the game has no such clip. */
	public @Nullable Animation find(String library, String name) {
		return libraries.computeIfAbsent(library.toLowerCase(Locale.ROOT), this::load).get(name.toLowerCase(Locale.ROOT));
	}

	private Map<String, Animation> load(String library) {
		ByteBuffer data = archive.read(library + ".ifp");
		if (data == null) {
			return Map.of();
		}
		try {
			return Animation.read(data);
		} catch (IOException error) {
			throw new UncheckedIOException(library, error);
		}
	}

	/** The clip by its number in movement packets. */
	public @Nullable Animation find(int index) {
		if (index < 1 || index > names.size()) {
			return null;
		}
		String[] name = names.get(index - 1).split(":");
		return find(name[0], name[1]);
	}

	/** "library:name" of a clip by its number in movement packets, or null. */
	public @Nullable String name(int index) {
		return index < 1 || index > names.size() ? null : names.get(index - 1);
	}

	/** Number of a clip that the game itself has begun; the original looks for it by the name alone, 0x9CFD0. */
	public int movement(String name) {
		return first.getOrDefault(name.toLowerCase(Locale.ROOT), 0);
	}

	/** Number of the clip in movement packets, or 0. */
	public int index(String library, String name) {
		return names.indexOf((library + ":" + name).toLowerCase(Locale.ROOT)) + 1;
	}
}
