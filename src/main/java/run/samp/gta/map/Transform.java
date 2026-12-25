package run.samp.gta.map;

/** Rigid placement in game axes (x east, y north, z up). Columns: right, up, at. */
public final class Transform {
	/** m[column * 3 + row]. */
	public final float[] m = {1, 0, 0, 0, 1, 0, 0, 0, 1};
	public float x;
	public float y;
	public float z;

	public Transform position(float x, float y, float z) {
		this.x = x;
		this.y = y;
		this.z = z;
		return this;
	}

	public Transform quaternion(float qx, float qy, float qz, float qw) {
		float n = (float) Math.sqrt(qx * qx + qy * qy + qz * qz + qw * qw);
		if (n > 0) {
			qx /= n;
			qy /= n;
			qz /= n;
			qw /= n;
		}
		m[0] = 1 - 2 * (qy * qy + qz * qz);
		m[1] = 2 * (qx * qy + qz * qw);
		m[2] = 2 * (qx * qz - qy * qw);
		m[3] = 2 * (qx * qy - qz * qw);
		m[4] = 1 - 2 * (qx * qx + qz * qz);
		m[5] = 2 * (qy * qz + qx * qw);
		m[6] = 2 * (qx * qz + qy * qw);
		m[7] = 2 * (qy * qz - qx * qw);
		m[8] = 1 - 2 * (qx * qx + qy * qy);
		return this;
	}

	/** SA-MP object angles in degrees. */
	public Transform angles(float rx, float ry, float rz) {
		double sx = Math.sin(Math.toRadians(rx));
		double cx = Math.cos(Math.toRadians(rx));
		double sy = Math.sin(Math.toRadians(ry));
		double cy = Math.cos(Math.toRadians(ry));
		double sz = Math.sin(Math.toRadians(rz));
		double cz = Math.cos(Math.toRadians(rz));
		m[0] = (float) (cz * cy - sz * sx * sy);
		m[1] = (float) (cz * sx * sy + sz * cy);
		m[2] = (float) (-cx * sy);
		m[3] = (float) (-sz * cx);
		m[4] = (float) (cz * cx);
		m[5] = (float) sx;
		m[6] = (float) (sz * sx * cy + cz * sy);
		m[7] = (float) (sz * sy - cz * sx * cy);
		m[8] = (float) (cx * cy);
		return this;
	}

	public float worldX(float a, float b, float c) {
		return m[0] * a + m[3] * b + m[6] * c + x;
	}

	public float worldY(float a, float b, float c) {
		return m[1] * a + m[4] * b + m[7] * c + y;
	}

	public float worldZ(float a, float b, float c) {
		return m[2] * a + m[5] * b + m[8] * c + z;
	}
}
