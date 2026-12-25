package run.samp.gta.vehicle;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;

import run.samp.gta.map.GtaMap;

/** The railways of the game: two rings and two lines with ends. */
public final class Rails {
	/** Trains farther than this from every line are not on rails. */
	private static final float REACH = 8;
	/** The ends of a ring are not farther apart than this. */
	private static final float GAP = 100;

	/** One line; places on it are metres from its first point, and beyond the ends it goes straight on. */
	public static final class Line {
		private final Vector3f[] points;
		private final float[] starts;
		private final float length;
		private final boolean ring;

		private Line(List<Vector3f> list) {
			points = list.toArray(Vector3f[]::new);
			starts = new float[points.length];
			ring = list.getFirst().distance(list.getLast()) < GAP;
			float sum = 0;
			for (int i = 0; i < points.length; i++) {
				starts[i] = sum;
				sum += points[i].distance(next(i));
			}
			length = ring ? sum : starts[points.length - 1];
		}

		private Vector3f next(int point) {
			return points[(point + 1) % points.length];
		}

		public Vector3f at(float place) {
			float wrapped = ring ? (place % length + length) % length : place;
			int found = java.util.Arrays.binarySearch(starts, wrapped);
			int i = Math.clamp(found >= 0 ? found : -found - 2, 0, points.length - (ring ? 1 : 2));
			float way = points[i].distance(next(i));
			return points[i].lerp(next(i), way == 0 ? 0 : (wrapped - starts[i]) / way, new Vector3f());
		}

		/** Where something that has got to this place stops: the ends of the line. */
		public float limit(float place) {
			return ring ? place : Math.clamp(place, 0, length);
		}
	}

	/** A place on a line. */
	public record Spot(Line line, float place) {
	}

	private final List<Line> lines = new ArrayList<>();

	public Rails(Path root) throws IOException {
		for (String name : new String[] {"tracks", "tracks2", "tracks3", "tracks4"}) {
			List<Vector3f> points = new ArrayList<>();
			for (String text : GtaMap.lines(root.resolve("data/Paths/" + name + ".dat"))) {
				String[] f = text.split("\\s+");
				if (f.length >= 3) {
					points.add(new Vector3f(Float.parseFloat(f[0]), Float.parseFloat(f[1]), Float.parseFloat(f[2])));
				}
			}
			if (points.size() > 1) {
				lines.add(new Line(points));
			}
		}
	}

	/** The nearest place on any line, or null far from all of them. */
	public @Nullable Spot nearest(Vector3f from) {
		Spot best = null;
		float limit = REACH;
		for (Line line : lines) {
			for (int i = 0; i < line.points.length - (line.ring ? 0 : 1); i++) {
				Vector3f start = line.points[i];
				Vector3f way = new Vector3f(line.next(i)).sub(start);
				float square = way.lengthSquared();
				float share = square == 0 ? 0 : Math.clamp(new Vector3f(from).sub(start).dot(way) / square, 0, 1);
				float distance = new Vector3f(start).fma(share, way).distance(from);
				if (distance < limit) {
					limit = distance;
					best = new Spot(line, line.starts[i] + share * (float) Math.sqrt(square));
				}
			}
		}
		return best;
	}
}
