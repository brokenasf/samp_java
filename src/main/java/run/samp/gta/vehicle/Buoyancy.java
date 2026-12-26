package run.samp.gta.vehicle;

import org.joml.Vector3d;

/** The water carries a body at nine points: cBuoyancy::ProcessBuoyancy, 0x6C3030, on water without waves. */
final class Buoyancy {
	static final double[] FULL = {1, 1, 1, 1, 1, 1, 1, 1, 1};
	private final double[] low;
	private final double[] high;
	/** How full the body is at every point: rows from the stern to the bow. */
	private final double[] shape;
	private final double carries;
	private final double damping;
	/** What the last step has given: the push upwards, the part of the body under water, and the middle of that part. */
	double lift;
	double sunk;
	final Vector3d middle = new Vector3d();

	Buoyancy(Handling handling, double[] low, double[] high, double[] shape) {
		this.low = low;
		this.high = high;
		this.shape = shape;
		carries = handling.mass() * 0.8 / (handling.submerged() * 100);
		damping = handling.wheels().damping();
	}

	/** height: of the origin over the water. Turns the body and tells how strongly it is lifted. */
	void act(Body body, double height, double time) {
		lift = 0;
		sunk = 0;
		middle.zero();
		double halfX = (high[0] - low[0]) / 2;
		double halfY = (high[1] - low[1]) / 2;
		double tall = high[2] - low[2];
		double most = Math.max(tall / 2, Math.max(halfX, halfY));
		int wet = 0;
		for (int column = 0; column < 3; column++) {
			for (int row = 0; row < 3; row++) {
				double x = low[0] + column * halfX;
				double y = low[1] + row * halfY;
				double level = -height - body.right.z * x - body.nose.z * y;
				if (level < low[2]) {
					continue;
				}
				level = Math.min(level, high[2]);
				double full = shape[row * 3 + column];
				double deep = Math.abs(level - low[2]) - (1 - full);
				if (deep < 0) {
					continue;
				}
				deep = deep * full * deep * full;
				sunk += deep;
				wet++;
				middle.mul(1 - 1.0 / wet).add(new Vector3d(halfX / most * x, halfY / most * y, tall / 2 / most * (level + low[2]) / 2).mul(deep / wet));
				Vector3d point = body.whole(new Vector3d(x, y, 0));
				double force = deep / (9 * tall) * carries * time * Math.max(0, 1 - body.speed(point).z * damping);
				lift += force;
				body.turn(new Vector3d(0, 0, force), point);
			}
		}
		sunk /= 9 * tall;
	}
}
