package run.samp.client.world;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import net.minecraft.util.Util;
import net.minecraft.world.phys.Vec3;

import org.jspecify.annotations.Nullable;

import run.samp.client.Samp;
import run.samp.client.render.MapRenderer;
import run.samp.client.ui.Signs;
import run.samp.gta.map.Collision;
import run.samp.gta.map.GtaMap.Placement;
import run.samp.gta.map.GtaMap;
import run.samp.gta.map.Transform;
import run.samp.gta.model.Texture;
import run.samp.net.message.Messages;
import run.samp.net.raknet.Bits;

/** Objects created by the server and map objects removed by it. */
public final class Objects {
	/** Dictionary name of the textures painted here; no file is called so. */
	private static final String SIGN = "#text";

	/** Reach of the cursor that chooses an object, and the size of one without collision. */
	private static final double PICK = 150;
	private static final double SPOT = 1;
	/** The invisible object, which cannot be chosen. */
	private static final int NOTHING = 19300;

	/** Number of the object in the hands of the editor, or -1: the server cannot move it. */
	public int held = -1;
	private final GtaMap map;
	private final Physics physics;
	private final Map<Integer, SampObject> objects = new HashMap<>();
	/** Texts by the names of their textures, painted in the background. */
	private final Map<MapRenderer.Override, CompletableFuture<@Nullable Texture>> signs = new HashMap<>();

	public Objects(GtaMap map, Physics physics) {
		this.map = map;
		this.physics = physics;
	}

	public Map<Integer, SampObject> all() {
		return objects;
	}

	public @Nullable SampObject get(int id) {
		return objects.get(id);
	}

	/** Number of the object that owns the placement, or -1. */
	public int find(Placement placement) {
		for (Map.Entry<Integer, SampObject> entry : objects.entrySet()) {
			if (entry.getValue().placement == placement) {
				return entry.getKey();
			}
		}
		return -1;
	}

	/** Number of the object that a look meets first, or 65535. */
	public int under(Vec3 eye, Vec3 look, double far) {
		int seen = 0xFFFF;
		double best = far;
		for (Map.Entry<Integer, SampObject> entry : objects.entrySet()) {
			double at = physics.distance(entry.getValue().placement, eye, look, far);
			if (at < best) {
				best = at;
				seen = entry.getKey();
			}
		}
		return seen;
	}

	/** Number of the object that the editor chooses, or 65535: of those on the line the one whose own point is nearest, as in the original. */
	public int pick(Vec3 eye, Vec3 look) {
		int seen = 0xFFFF;
		double best = PICK;
		for (Map.Entry<Integer, SampObject> entry : objects.entrySet()) {
			Placement placement = entry.getValue().placement;
			Vec3 way = new Vec3(placement.transform.x, placement.transform.z, -placement.transform.y).subtract(eye);
			if (way.length() >= best || placement.model.id() == NOTHING) {
				continue;
			}
			Collision collision = map.collision(placement.model);
			double along = way.dot(look);
			boolean hit = collision == null || collision.triangles.length == 0 ? along > 0 && way.distanceTo(look.scale(along)) < SPOT
					: physics.distance(placement, eye, look, PICK) < PICK;
			if (hit) {
				best = way.length();
				seen = entry.getKey();
			}
		}
		return seen;
	}

	public void shift(int id, int axis, float metres) {
		SampObject object = objects.get(id);
		object.shift(axis, metres);
		physics.changed(object.placement);
	}

	public void turn(int id, int axis, float degrees) {
		SampObject object = objects.get(id);
		object.turn(axis, degrees);
		physics.changed(object.placement);
	}

	/** Position and angles of an object as the protocol writes them; zeros without the object. */
	public byte[] placement(int id) {
		SampObject object = objects.get(id);
		Bits out = new Bits();
		for (float value : object == null ? new float[6] : object.state()) {
			out.f32(value);
		}
		return out.bytes();
	}

	/** The object goes somewhere, by itself or with what it hangs on. */
	public boolean moving(int id) {
		SampObject object = objects.get(id);
		if (object == null) {
			return false;
		}
		SampObject.Bond bond = object.bond;
		return bond == null ? object.moving() : bond.to() != SampObject.Bond.Kind.OBJECT || moving(bond.id(), id);
	}

	private boolean moving(int id, int from) {
		SampObject object = objects.get(id);
		return id != from && object != null && object.moving();
	}

	/** False when the message belongs to someone else. */
	public boolean handle(int id, Bits in) {
		switch (id) {
			case 44 -> create(Messages.object(in));
			case 47 -> destroy(objects.remove(in.u16()));
			case 43 -> remove(in.u32(), in.vector(), in.real());
			case 45, 46, 75, 84, 99, 122, 169 -> {
				int number = in.u16();
				SampObject object = objects.get(number);
				if (object != null && (id != 99 || number != held)) {
					change(object, id, in);
				}
			}
			default -> {
				return false;
			}
		}
		return true;
	}

	private void change(SampObject object, int id, Bits in) {
		switch (id) {
			case 45 -> {
				object.position(in.vector());
				physics.changed(object.placement);
			}
			case 46 -> {
				object.angles(in.vector());
				physics.changed(object.placement);
			}
			case 75 -> object.bond = new SampObject.Bond(SampObject.Bond.Kind.PLAYER, in.u16(), in.vector(), turn(in.vector()), true);
			case 99 -> {
				in.vector(); // the server's idea of the start; the original goes on from where the object is
				object.move(in.vector(), in.real(), in.vector());
			}
			case 122 -> object.stop();
			case 169 -> ghost(object);
			default -> paint(object, Messages.material(in));
		}
	}

	/** Model -1 changes the colour only, model 0 means the blank texture. */
	private static MapRenderer.Override key(Messages.Texturing texture) {
		String blank = MapRenderer.Override.BLANK;
		return switch (Integer.signum(texture.model())) {
			case -1 -> new MapRenderer.Override(null, null, texture.colour());
			case 0 -> new MapRenderer.Override(blank, blank, texture.colour());
			default -> new MapRenderer.Override(texture.txd(), texture.texture(), texture.colour());
		};
	}

	private void ghost(SampObject object) {
		object.ghost = true;
		physics.ghost(object.placement);
	}

	private static Transform turn(float[] angles) {
		return new Transform().angles(angles[0], angles[1], angles[2]);
	}

	/** A new material takes the place of the old one of either kind. */
	private void paint(SampObject object, Messages.@Nullable Material material) {
		switch (material) {
			case Messages.Texturing texture -> {
				if (texture.model() <= 0 || map.models.containsKey(texture.model())) {
					object.placement.materials.put(texture.slot(), key(texture));
				}
			}
			case Messages.Lettering text -> {
				MapRenderer.Override key = new MapRenderer.Override(SIGN, text.toString(), 0);
				signs.computeIfAbsent(key, k -> CompletableFuture.supplyAsync(() -> Signs.paint(text), Util.backgroundExecutor()));
				object.placement.materials.put(text.slot(), key);
			}
			case null -> {
			}
		}
	}

	private void create(Messages.Obj data) {
		destroy(objects.remove(data.id()));
		GtaMap.Model model = map.models.get(data.model());
		if (model == null) {
			Samp.LOG.debug("Object model {} is unknown", data.model());
			return;
		}
		SampObject object = new SampObject(model, data.position(), data.angles(), data.distance());
		if (data.vehicle() != Messages.NO_ENTITY) {
			object.bond = new SampObject.Bond(SampObject.Bond.Kind.VEHICLE, data.vehicle(), data.offset(), turn(data.turn()), true);
		} else if (data.object() != Messages.NO_ENTITY) {
			object.bond = new SampObject.Bond(SampObject.Bond.Kind.OBJECT, data.object(), data.offset(), turn(data.turn()), data.turns());
		}
		data.materials().forEach(material -> paint(object, material));
		objects.put(data.id(), object);
		physics.add(object.placement);
		if (data.ghost()) {
			ghost(object);
		}
	}

	private void destroy(@Nullable SampObject object) {
		if (object != null) {
			physics.remove(object.placement);
		}
	}

	/** Every version of a building has its own number: a server that removes a building sends its distant version as well. */
	private void remove(int model, float[] centre, float radius) {
		for (Placement placement : map.placements) {
			float dx = placement.transform.x - centre[0];
			float dy = placement.transform.y - centre[1];
			float dz = placement.transform.z - centre[2];
			if ((model == -1 || placement.model.id() == model) && dx * dx + dy * dy + dz * dz <= radius * radius) {
				placement.removed = true;
				placement.knocked = false;
			}
		}
	}

	private @Nullable Transform carrier(SampObject.Bond bond, Traffic traffic, People people, float partial) {
		return switch (bond.to()) {
			case VEHICLE -> {
				Traffic.Vehicle vehicle = traffic.vehicle(bond.id());
				yield vehicle == null ? null : vehicle.placement.transform;
			}
			case OBJECT -> {
				SampObject object = objects.get(bond.id());
				yield object == null ? null : object.placement.transform;
			}
			case PLAYER -> people.transform(bond.id(), partial);
		};
	}

	/** Moves what is moving and adds everything to the frame; the vehicles have already taken their places. */
	public void collect(Collection<SampObject.Custom> visible, MapRenderer renderer, Traffic traffic, People people, float partial) {
		for (SampObject object : objects.values()) {
			if (!object.placement.removed) {
				visible.add(object.placement);
			}
			if (object.bond == null && object.update()) {
				physics.changed(object.placement);
			}
		}
		for (SampObject object : objects.values()) {
			Transform carrier = object.bond == null ? null : carrier(object.bond, traffic, people, partial);
			if (carrier != null) {
				object.hang(object.bond, carrier);
				physics.changed(object.placement);
			}
			object.placement.materials.values().forEach(key -> prepare(renderer, key));
		}
	}

	private void prepare(MapRenderer renderer, MapRenderer.Override key) {
		CompletableFuture<@Nullable Texture> sign = signs.get(key);
		if (sign == null) {
			renderer.prepare(key);
		} else if (sign.isDone() && !sign.isCompletedExceptionally() && sign.join() != null) {
			renderer.prepare(key, sign.join());
		}
	}

	public void clear() {
		objects.values().forEach(this::destroy);
		objects.clear();
		signs.clear();
		map.placements.forEach(placement -> placement.removed = false);
	}
}
