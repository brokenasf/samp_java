package run.samp.client.ui.hud;

import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

/**
 * Finds a countdown among the textdraws of the server: SA-MP has no message for one. Only a time that has gone down by a second
 * several times in a row counts, so that clocks and other numbers never do.
 */
final class Countdown {
	/** What the bar shows; part goes from 1 to 0. */
	record Bar(String text, float part) {
	}

	private static final Pattern BREAK = Pattern.compile("~n~", Pattern.CASE_INSENSITIVE);
	private static final Pattern CODE = Pattern.compile("~[^~]*~");
	private static final Pattern TIME = Pattern.compile("(?<![\\d:])(?:(\\d{1,2}):(?=[0-5]\\d:))?(\\d{1,2}):([0-5]\\d)(?![\\d:])");
	private static final int NEEDED = 3;
	/** A second may be skipped on the way. */
	private static final int MOST_STEP = 2;
	private static final double LATE = 0.6;
	private static final double STOPPED = 3;
	private static final int LONGEST = 28;

	private static final class Track {
		String raw = "";
		String shown = "";
		int value = -1;
		int first;
		int steps;
		long changed;
		long began;

		void read(String text, long now) {
			raw = text;
			String plain = CODE.matcher(BREAK.matcher(text).replaceAll("\n")).replaceAll("").replace('_', ' ').strip();
			Matcher time = TIME.matcher(plain);
			if (!time.find()) {
				value = -1;
				return;
			}
			int next = (time.group(1) == null ? 0 : Integer.parseInt(time.group(1)) * 3600) + Integer.parseInt(time.group(2)) * 60
					+ Integer.parseInt(time.group(3));
			shown = plain.length() <= LONGEST && plain.indexOf('\n') < 0 ? plain : time.group();
			if (time.find()) {
				value = -1;
				return;
			}
			if (next != value) {
				step(next, now);
			}
		}

		private void step(int next, long now) {
			int step = value - next;
			double passed = (now - changed) / 1e9;
			if (value < 0 || step < 1 || step > MOST_STEP) {
				start(next, now);
			} else if (Math.abs(passed - step) <= LATE || steps >= NEEDED && passed <= STOPPED) {
				steps++;
			} else {
				// It stood still until now, or runs at another speed.
				start(value, now);
			}
			value = next;
			changed = now;
		}

		private void start(int from, long now) {
			first = from;
			steps = 0;
			began = now;
		}

		boolean runs(long now) {
			return steps >= NEEDED && value > 0 && (now - changed) / 1e9 <= STOPPED;
		}
	}

	private final Map<Integer, Track> tracks = new HashMap<>();

	/** Takes the visible texts by number; null when none of them counts down. Of several the one that began last is shown. */
	@Nullable Bar follow(Map<Integer, String> texts, long now) {
		tracks.keySet().retainAll(texts.keySet());
		Track best = null;
		for (Map.Entry<Integer, String> entry : texts.entrySet()) {
			Track track = tracks.computeIfAbsent(entry.getKey(), id -> new Track());
			if (!track.raw.equals(entry.getValue())) {
				track.read(entry.getValue(), now);
			}
			if (track.runs(now) && (best == null || track.began > best.began)) {
				best = track;
			}
		}
		return best == null ? null : new Bar(best.shown, best.value / (float) best.first);
	}

	void clear() {
		tracks.clear();
	}
}
