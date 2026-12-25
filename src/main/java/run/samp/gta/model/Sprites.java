package run.samp.gta.model;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;

import run.samp.gta.map.GtaMap;

/** Interface textures of the game: loose dictionaries first, then the archives. Safe from any thread. */
public final class Sprites {
	/** One letter sheet; widths belong to its 208 glyphs. */
	public record Sheet(Texture texture, int[] widths, int fixed) {
	}

	private static final int GLYPHS = 208;
	/** File behind the dictionary name "vehicleprev". */
	private static final String VEHICLES = "vehicles128";
	/** Sheet textures by the font number of fonts.dat. */
	private static final String[] SHEETS = {"font2", "font1"};

	private final GtaMap map;
	private final Map<String, Path> files = new HashMap<>();
	private final Map<String, Map<String, ByteBuffer>> dictionaries = new ConcurrentHashMap<>();

	/** The letter sheets, by the font number of fonts.dat. */
	public final List<Sheet> sheets;

	public Sprites(GtaMap map) throws IOException {
		this.map = map;
		for (String folder : new String[] {"SAMP", "models/txd", "models"}) {
			Path path = map.root.resolve(folder);
			if (Files.isDirectory(path)) {
				try (Stream<Path> list = Files.list(path)) {
					list.forEach(file -> {
						String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
						if (name.endsWith(".txd")) {
							files.putIfAbsent(name.substring(0, name.length() - 4), file);
						}
					});
				}
			}
		}
		if (files.containsKey(VEHICLES)) {
			files.putIfAbsent("vehicleprev", files.get(VEHICLES));
		}
		sheets = readSheets();
	}

	/** Null when the game has no such texture; names are lower case. */
	public @Nullable Texture find(String txd, String name) {
		if (!files.containsKey(txd)) {
			return map.texture(txd, name);
		}
		ByteBuffer raster = dictionaries.computeIfAbsent(txd, this::load).get(name);
		return raster == null ? null : Texture.read(raster);
	}

	private Map<String, ByteBuffer> load(String txd) {
		try {
			return Texture.dictionary(ByteBuffer.wrap(Files.readAllBytes(files.get(txd))).order(ByteOrder.LITTLE_ENDIAN));
		} catch (IOException error) {
			throw new java.io.UncheckedIOException(error);
		}
	}

	private List<Sheet> readSheets() throws IOException {
		int[][] widths = new int[SHEETS.length][GLYPHS];
		int[] fixed = new int[SHEETS.length];
		String section = "";
		int font = 0;
		int glyph = 0;
		for (String line : Files.readAllLines(map.root.resolve("data/fonts.dat"), StandardCharsets.ISO_8859_1)) {
			int comment = line.indexOf('#');
			String text = (comment < 0 ? line : line.substring(0, comment)).strip();
			if (text.isEmpty()) {
				continue;
			}
			if (text.startsWith("[")) {
				section = text;
				glyph = 0;
				continue;
			}
			for (String word : text.split("\\s+")) {
				int value = Integer.parseInt(word);
				switch (section) {
					case "[FONT_ID]" -> font = value;
					case "[PROP]" -> widths[font][glyph++] = value;
					case "[UNPROP]" -> fixed[font] = value;
					default -> {
					}
				}
			}
		}
		Sheet[] sheets = new Sheet[SHEETS.length];
		for (int i = 0; i < sheets.length; i++) {
			Texture texture = find("fonts", SHEETS[i]);
			if (texture == null) {
				throw new IOException("models/fonts.txd has no " + SHEETS[i]);
			}
			sheets[i] = new Sheet(texture, widths[i], fixed[i]);
		}
		return List.of(sheets);
	}
}
