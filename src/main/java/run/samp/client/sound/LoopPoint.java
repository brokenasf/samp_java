package run.samp.client.sound;

/** A sound buffer that goes round from a point in its middle. */
public interface LoopPoint {
	/** from: the point, counted in single samples of a mono sound. */
	void sampworld$loop(int from);
}
