package run.samp.client.ui.edit;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.phys.Vec3;

import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.jspecify.annotations.Nullable;

import run.samp.client.session.ServerCamera;
import run.samp.client.session.Session;
import run.samp.client.world.Costume;
import run.samp.client.world.Objects;
import run.samp.client.world.People;
import run.samp.client.world.SampObject;
import run.samp.gta.map.Transform;
import run.samp.net.raknet.Bits;

/** Choosing an object with the mouse, and moving an object or an accessory of the own player. */
public final class Editor {
	enum Mode {
		MOVE, TURN, SCALE
	}

	private static final int SELECT = 27;
	private static final int EDIT_ACCESSORY = 116;
	private static final int EDIT_OBJECT = 117;
	/** Answers of the editor. */
	private static final int CANCEL = 0;
	private static final int SAVE = 1;
	private static final int UPDATE = 2;
	/** Milliseconds between two reports of an object that is being moved. */
	private static final long PAUSE = 250;
	private static final int NOTHING = 0xFFFF;
	/** Metres and degrees per window pixel, as in the original; an accessory moves ten times slower than an object. */
	private static final float METRES = 0.01f;
	private static final float SMALL = 0.001f;
	private static final float DEGREES = 0.1f;
	private static final double NEAREST = 1;
	private static final double FARTHEST = 6;

	private final Session session;
	private final Objects objects;
	private final People people;
	private final Matrix4f projection = new Matrix4f();
	private Vec3 eye = Vec3.ZERO;
	private @Nullable Screen screen;
	private Mode mode = Mode.MOVE;
	/** The object in work, or -1 for an accessory. */
	private int object;
	private boolean owned;
	private int slot;
	private long reported;
	/** The camera that goes round the player while an accessory is edited. */
	private float yaw;
	private float pitch;
	private double distance;

	public Editor(Session session, Objects objects, People people) {
		this.session = session;
		this.objects = objects;
		this.people = people;
	}

	// ---------- the server ----------

	public void select() {
		close();
		screen = new PickScreen(this);
	}

	public void editObject(boolean owned, int id) {
		forget();
		if (objects.get(id) != null) {
			this.owned = owned;
			object = id;
			objects.held = id;
			start();
		}
	}

	public void editAccessory(int slot) {
		forget();
		if (accessoryAt(slot) != null) {
			object = -1;
			this.slot = slot;
			yaw = Minecraft.getInstance().player.getYRot() + 180;
			pitch = 10;
			distance = 2.5;
			start();
		}
	}

	private void start() {
		mode = Mode.MOVE;
		screen = new EditScreen(this);
	}

	/** Leaves without saving; the server is told so about an edit, but not about a choice. */
	public void close() {
		finish(CANCEL);
	}

	void save() {
		finish(SAVE);
	}

	private void finish(int answer) {
		if (screen() instanceof EditScreen) {
			if (object >= 0) {
				report(answer);
			} else {
				answer(answer, accessoryAt(slot));
			}
		}
		forget();
	}

	/** Forgets the work without a word to the server. */
	public void forget() {
		screen = null;
		objects.held = -1;
	}

	private void answer(int answer, Costume.Item item) {
		Bits out = new Bits().u32(answer).u32(slot).u32(item.placement().model.id()).u32(item.bone());
		for (float[] values : new float[][] {item.offset(), item.turn(), item.scale()}) {
			out.f32(values[0]).f32(values[1]).f32(values[2]);
		}
		session.transmit(EDIT_ACCESSORY, out.u32(item.colours()[0]).u32(item.colours()[1]));
	}

	private void report(int answer) {
		long now = System.nanoTime() / 1_000_000;
		if (answer == UPDATE && now - reported < PAUSE) {
			return;
		}
		reported = now;
		session.transmit(EDIT_OBJECT, new Bits().bit(owned).u16(object).u32(answer).raw(objects.placement(object)));
	}

	/** The screen that belongs over the world now; what is edited may have been taken away by the server. */
	public @Nullable Screen screen() {
		if (screen instanceof EditScreen && (object >= 0 ? objects.get(object) == null : accessoryAt(slot) == null)) {
			forget();
		}
		return screen;
	}

	/** The own person is another one after the server has let the player in, so nothing of it is kept here. */
	private Costume.@Nullable Item accessoryAt(int slot) {
		return people.own.costume.accessory(slot);
	}

	// ---------- the work ----------

	boolean accessory() {
		return object < 0;
	}

	Mode mode() {
		return mode;
	}

	void mode(Mode mode) {
		this.mode = mode;
	}

	/** Axes of the handles; only the directions of the columns matter. */
	@Nullable Transform frame() {
		if (!(screen() instanceof EditScreen)) {
			return null;
		}
		if (object >= 0) {
			return objects.get(object).placement.transform;
		}
		Costume.Item item = accessoryAt(slot);
		Transform placed = item.placement().transform;
		// An accessory moves along the axes of its bone.
		return mode == Mode.MOVE ? item.joint().position(placed.x, placed.y, placed.z) : placed;
	}

	void drag(int axis, float pixels) {
		if (object >= 0) {
			if (mode == Mode.MOVE) {
				objects.shift(object, axis, pixels * METRES);
			} else {
				objects.turn(object, axis, pixels * DEGREES);
			}
			report(UPDATE);
			return;
		}
		Costume.Item item = accessoryAt(slot);
		switch (mode) {
			case MOVE -> item.offset()[axis] += pixels * SMALL;
			case TURN -> item.turn()[axis] = SampObject.normal(item.turn()[axis] + pixels * DEGREES);
			case SCALE -> item.scale()[axis] = Math.max(0, item.scale()[axis] + pixels * SMALL);
		}
	}

	// ---------- choice ----------

	/** Number of the object under a point of the window, or 65535. */
	int under(double x, double y, int width, int height) {
		Matrix4f inverse = projection.invert(new Matrix4f());
		Vector4f far = inverse.transform(new Vector4f((float) (x / width * 2 - 1), (float) (1 - y / height * 2), 0.5f, 1));
		return objects.pick(eye, new Vec3(far.x / far.w, far.y / far.w, far.z / far.w).normalize());
	}

	@Nullable SampObject object(int id) {
		return objects.get(id);
	}

	void choose(int id) {
		SampObject chosen = objects.get(id);
		if (id != NOTHING && chosen != null) {
			Transform at = chosen.placement.transform;
			session.transmit(SELECT, new Bits().u32(0).u16(id).u32(chosen.placement.model.id()).f32(at.x).f32(at.y).f32(at.z));
		}
	}

	// ---------- camera ----------

	public void prepare(CameraRenderState camera) {
		projection.set(camera.projectionMatrix).mul(camera.viewRotationMatrix);
		eye = camera.pos;
	}

	/** Window pixels of a point in the axes of the game; null behind the camera. */
	float @Nullable [] project(float x, float y, float z, int width, int height) {
		Vector4f p = projection.transform(new Vector4f((float) (x - eye.x), (float) (z - eye.y), (float) (-y - eye.z), 1));
		return p.w <= 0.05f ? null : new float[] {(p.x / p.w + 1) / 2 * width, (1 - p.y / p.w) / 2 * height};
	}

	/** Test hook: window pixels of a handle, or null. */
	public float @Nullable [] handle(int axis) {
		return screen instanceof EditScreen edit ? edit.handle(axis) : null;
	}

	/** Test hook: window pixels of an object, or null. */
	public float @Nullable [] spot(int id, int width, int height) {
		SampObject seen = objects.get(id);
		return seen == null ? null : project(seen.placement.transform.x, seen.placement.transform.y, seen.placement.transform.z, width, height);
	}

	double away(Transform at) {
		return eye.distanceTo(new Vec3(at.x, at.z, -at.y));
	}

	/** The camera round the own body, or null when the editor does not need it. */
	public ServerCamera.@Nullable View view(Vec3 point) {
		return screen instanceof EditScreen && object < 0 ? ServerCamera.View.behind(point, yaw, pitch, distance) : null;
	}

	/** Turns the camera by window pixels. */
	void look(double dx, double dy) {
		if (screen instanceof EditScreen && object < 0) {
			yaw += (float) dx * 0.3f;
			pitch = Math.clamp(pitch + (float) dy * 0.3f, -80, 80);
		} else if (Minecraft.getInstance().player != null) {
			Minecraft.getInstance().player.turn(dx, dy);
		}
	}

	void zoom(double steps) {
		distance = Math.clamp(distance * Math.pow(0.85, steps), NEAREST, FARTHEST);
	}
}
