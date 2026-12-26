package run.samp.client.render;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import net.minecraft.client.Minecraft;
import net.minecraft.world.attribute.EnvironmentAttribute;
import net.minecraft.world.attribute.EnvironmentAttributes;

import org.joml.Vector3f;
import org.joml.Vector4f;
import org.joml.Vector4fc;
import org.jspecify.annotations.Nullable;

import run.samp.client.Samp;
import run.samp.client.ui.Words;

/** Weather and hour of the server, or those the player chose, and the colours data/timecyc.dat gives them. Render thread only. */
public final class Weather {
	/** Height of the clouds over the cubes, metres: above the towers, low enough to be seen as blocks. */
	private static final float CLOUDS = 260;
	private static final int LAST_KIND = 45;
	private static final int LAST_HOUR = 23;
	/** Hours of the eight rows of every weather; the last one closes the circle. */
	private static final int[] HOURS = {0, 5, 6, 7, 12, 19, 20, 22, 24};
	private static final int TIMES = HOURS.length - 1;
	private static final float[] DAYLIGHT = {0.5f, 0.5f, 0.75f, 1, 1, 0.92f, 0.72f, 0.55f};
	private static final int COLUMNS = 51;
	private static final Set<Integer> OVERCAST = Set.of(4, 7, 9, 12, 15, 19, 20);
	private static final Set<Integer> RAIN = Set.of(8, 16);
	/** The map is drawn this much farther than in the original, so its fog moves away as well. */
	private static final float REACH = 2.375f;
	/** Share of the colour filter of the game that reaches the models. */
	private static final float FILTER = 0.25f;
	/** Seconds in which most of a change happens. */
	private static final float CHANGE = 2.5f;

	private static final double INDOOR_HEIGHT = 900;
	private static final float RISE = 5.5f;
	private static final float DAY = 15;

	private static final int TOP = 0;
	private static final int BOTTOM = 3;
	private static final int WATER = 6;
	private static final int LIGHT = 10;
	private static final int FOG_START = 13;
	private static final int FOG_END = 14;
	private static final int GREY = 15;
	private static final int WET = 16;
	private static final int SAND = 17;
	private static final int MIST = 18;
	private static final int SIZE = 19;
	private static final int SANDSTORM = 19;
	private static final int FOGGY = 9;

	private final List<float[]> rows = new ArrayList<>();
	private int serverKind;
	private int serverHour = 12;
	private int ownKind = -1;
	private int ownHour = -1;
	private float @Nullable [] now;
	private long last;
	/** Hour with its minutes, 0 to 24. */
	private float clock = 12;
	private boolean indoors;
	private long strike;
	private float power;

	public Weather(Path root) {
		try {
			for (String line : Files.readString(root.resolve("data/timecyc.dat"), StandardCharsets.ISO_8859_1).split("\\R")) {
				int comment = line.indexOf("//");
				String text = (comment < 0 ? line : line.substring(0, comment)).strip();
				if (!text.isEmpty()) {
					rows.add(row(text.split("[\\s,]+")));
				}
			}
		} catch (IOException | RuntimeException error) {
			Samp.LOG.warn("No colours of the weather", error);
			rows.clear();
		}
	}

	/** One row of the original file misses two numbers of the lower sky. */
	private static float[] row(String[] words) {
		int missing = Math.max(0, COLUMNS - words.length);
		float[] row = new float[COLUMNS];
		for (int i = 0; i < COLUMNS; i++) {
			row[i] = Float.parseFloat(words[i <= 12 ? i : Math.max(12, i - missing)]);
		}
		return row;
	}

	// ---------- choice ----------

	public void server(int kind) {
		serverKind = kind;
	}

	public void serverHour(int hour) {
		serverHour = hour;
	}

	public int kind() {
		return ownKind < 0 ? serverKind : ownKind;
	}

	public int hour() {
		return ownHour < 0 ? serverHour : ownHour;
	}

	public boolean rain() {
		return RAIN.contains(kind());
	}

	/** Answers the local commands /sw and /st; null when the text is something else and belongs to the server. */
	public @Nullable String command(String text) {
		String[] words = text.strip().split("\\s+");
		boolean weather = words[0].equalsIgnoreCase("/sw");
		if (!weather && !words[0].equalsIgnoreCase("/st")) {
			return null;
		}
		int value = -1;
		if (words.length > 1) {
			value = words.length == 2 && words[1].matches("\\d{1,2}") ? Integer.parseInt(words[1]) : -1;
			if (value < 0 || value > (weather ? LAST_KIND : LAST_HOUR)) {
				return weather ? Words.of("weather.usage")
						: Words.of("hour.usage");
			}
		}
		if (weather) {
			ownKind = value;
			return value < 0 ? Words.of("weather.server", serverKind) : Words.of("weather.own", value);
		}
		ownHour = value;
		return value < 0 ? Words.of("hour.server", serverHour) : Words.of("hour.own", value);
	}

	// ---------- colours ----------

	/** Moves the colours towards the chosen weather; call once a frame. */
	public void update(int minute) {
		long time = System.nanoTime();
		float seconds = Math.min(1, (time - last) / 1e9f);
		last = time;
		clock = hour() + (ownHour < 0 ? minute / 60f : 0);
		if (rows.size() < TIMES) {
			return;
		}
		float[] target = colours(kind(), clock);
		if (now == null) {
			now = target;
			return;
		}
		float share = 1 - (float) Math.exp(-seconds * 2 / CHANGE);
		for (int i = 0; i < SIZE; i++) {
			now[i] += (target[i] - now[i]) * share;
		}
	}

	private float[] colours(int kind, float hour) {
		// The game has 23 kinds; larger numbers read past its table there and repeat it here.
		int first = kind % (rows.size() / TIMES) * TIMES;
		int slot = 0;
		while (hour >= HOURS[slot + 1]) {
			slot++;
		}
		float part = (hour - HOURS[slot]) / (HOURS[slot + 1] - HOURS[slot]);
		int following = (slot + 1) % TIMES;
		float[] result = colours(rows.get(first + slot), DAYLIGHT[slot]);
		float[] next = colours(rows.get(first + following), DAYLIGHT[following]);
		for (int i = 0; i < SIZE; i++) {
			result[i] += (next[i] - result[i]) * part;
		}
		result[WET] = RAIN.contains(kind) ? 1 : 0;
		result[SAND] = kind == SANDSTORM ? 1 : 0;
		result[MIST] = kind == FOGGY ? 1 : 0;
		result[GREY] = result[WET] > 0 || OVERCAST.contains(kind) ? 1 : 0;
		for (int c = 0; c < 3; c++) {
			result[LIGHT + c] *= 1 - 0.14f * result[GREY] - 0.08f * result[WET];
		}
		return result;
	}

	private static float[] colours(float[] row, float daylight) {
		float[] out = new float[SIZE];
		for (int c = 0; c < 3; c++) {
			out[TOP + c] = row[9 + c] / 255;
			out[BOTTOM + c] = row[12 + c] / 255;
		}
		for (int c = 0; c < 4; c++) {
			out[WATER + c] = Math.min(1, row[36 + c] / 255);
		}
		float grey = Math.max(1, (row[41] + row[45]) * 0.3f + (row[42] + row[46]) * 0.59f + (row[43] + row[47]) * 0.11f);
		for (int c = 0; c < 3; c++) {
			out[LIGHT + c] = daylight * (1 + FILTER * ((row[41 + c] + row[45 + c]) / grey - 1));
		}
		float far = Math.max(150, row[27]);
		out[FOG_START] = Math.min(row[28], far * 0.6f) * REACH;
		out[FOG_END] = far * REACH;
		return out;
	}

	private Vector3f colour(int at) {
		return new Vector3f(now[at], now[at + 1], now[at + 2]);
	}

	/**
	 * Interiors keep their light at any hour: gta_sa.exe mixes only the day and night colours of the models by the clock,
	 * and models of interiors have no night colours. Servers also build interiors high over the map, in area 0.
	 */
	public void area(int area, double height) {
		indoors = area != 0 || height > INDOOR_HEIGHT;
	}

	public boolean indoors() {
		return indoors;
	}

	/** Colour the light gives to a white wall. */
	public Vector3f light() {
		if (indoors) {
			return new Vector3f(1);
		}
		return now == null ? new Vector3f(1) : colour(LIGHT);
	}

	public Vector3f skyTop() {
		return now == null ? new Vector3f(0.4f, 0.6f, 0.9f) : colour(TOP);
	}

	public Vector3f skyBottom() {
		return now == null ? new Vector3f(0.7f, 0.8f, 1) : colour(BOTTOM);
	}

	public Vector4f water() {
		return now == null ? new Vector4f(0.35f, 0.66f, 0.66f, 0.94f) : new Vector4f(colour(WATER), now[WATER + 3]);
	}

	public float fogStart() {
		return now == null ? 0 : now[FOG_START];
	}

	public float fogEnd() {
		return now == null ? 1900 : now[FOG_END];
	}

	/** 1 when clouds hide the sun. */
	public float grey() {
		return now == null ? 0 : now[GREY];
	}

	public float wet() {
		return now == null ? 0 : now[WET];
	}

	/** Degrees the sun has turned from its highest point: it rises at half past five and sets at half past eight. */
	private float turn() {
		float day = clock - RISE;
		if (day >= 0 && day <= DAY) {
			return -90 + 180 * day / DAY;
		}
		return 90 + 180 * ((clock - RISE - DAY + 24) % 24) / (24 - DAY);
	}

	/** Direction to the sun in axes of Minecraft; the moon stands opposite. */
	public Vector3f sun() {
		if (indoors) {
			return new Vector3f(0.3f, 0.95f, 0);
		}
		double turn = Math.toRadians(turn());
		return new Vector3f((float) -Math.sin(turn), (float) Math.cos(turn), 0);
	}

	/** How bright the lamps of the streets burn. */
	public float lamps() {
		float dark = clock > 12 ? (clock - 19) / 1.2f : (6.8f - clock) / 0.8f;
		return Math.max(Math.clamp(dark, 0f, 1f), 0.35f * wet());
	}

	/** 1 in the middle of the night, 0 by day. */
	private float dark() {
		return Math.clamp(-(float) Math.cos(Math.toRadians(turn())) / 0.25f + 0.5f, 0f, 1f);
	}

	/** Share of the night colours of the models: gta_sa.exe mixes them in from eight to nine in the evening and out from six to seven. */
	public float night() {
		return indoors ? 0 : clock > 12 ? Math.clamp(clock - 20, 0f, 1f) : Math.clamp(7 - clock, 0f, 1f);
	}

	/** Lightning of this moment, 0 to 1. */
	public float flash() {
		long time = System.nanoTime();
		if (wet() < 0.5f || Minecraft.getInstance().options.hideLightningFlash().get()) {
			return 0;
		}
		if (strike == 0 || time - strike > 1_000_000_000L) {
			strike = time + (long) ((6 + Math.random() * 16) * 1e9);
			power = 0.35f + (float) Math.random() * 0.45f;
		}
		float since = (time - strike) / 1e9f;
		if (since < 0) {
			return 0;
		}
		// Two flickers, the second one fades.
		return power * (since < 0.07f ? 1 : since < 0.13f ? 0.25f : (float) Math.exp(-(since - 0.13f) * 7));
	}

	/** 1 in a sandstorm. */
	public float sand() {
		return now == null || indoors ? 0 : now[SAND];
	}

	/** 1 in the foggy weather. */
	public float mist() {
		return now == null ? 0 : now[MIST];
	}

	/** What the sky of Minecraft has to use instead of its own value; null keeps that. */
	public @Nullable Object attribute(EnvironmentAttribute<?> attribute, @Nullable Object own) {
		if (now == null) {
			return null;
		}
		if (Atmosphere.on() && (attribute == EnvironmentAttributes.SUN_ANGLE || attribute == EnvironmentAttributes.MOON_ANGLE)) {
			return turn() + (attribute == EnvironmentAttributes.SUN_ANGLE ? 0 : 180);
		}
		// People and hands take the light of Minecraft.
		if (indoors && attribute == EnvironmentAttributes.SKY_LIGHT_FACTOR) {
			return 1f;
		}
		if (indoors && attribute == EnvironmentAttributes.SKY_LIGHT_COLOR) {
			return new Vector3f(1);
		}
		if (attribute == EnvironmentAttributes.SKY_COLOR) {
			return colour(TOP);
		}
		if (attribute == EnvironmentAttributes.FOG_COLOR) {
			return colour(BOTTOM);
		}
		if (attribute == EnvironmentAttributes.CLOUD_HEIGHT && MapRenderer.cubic()) {
			return CLOUDS;
		}
		if (attribute == EnvironmentAttributes.CLOUD_COLOR) {
			// Dark at night and in the rain.
			float bright = (1 - 0.7f * dark()) * (1 - 0.45f * wet());
			return new Vector4f(colour(LIGHT).mul(0.6f).add(colour(BOTTOM).mul(0.4f)).mul(bright), 0.8f);
		}
		if (attribute == EnvironmentAttributes.FOG_START_DISTANCE) {
			return now[FOG_START];
		}
		if (attribute == EnvironmentAttributes.FOG_END_DISTANCE) {
			return now[FOG_END];
		}
		if (attribute == EnvironmentAttributes.SUNRISE_SUNSET_COLOR && own instanceof Vector4fc glow) {
			return new Vector4f(glow).mul(1, 1, 1, 1 - now[GREY]);
		}
		return null;
	}
}
