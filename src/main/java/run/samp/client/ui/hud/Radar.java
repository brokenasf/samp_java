package run.samp.client.ui.hud;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;

import org.jspecify.annotations.Nullable;

import run.samp.client.ui.textdraw.Patch;
import run.samp.client.ui.textdraw.Picture;
import run.samp.client.ui.textdraw.Quads;
import run.samp.gta.map.GtaMap;
import run.samp.gta.model.Sprites;
import run.samp.gta.model.Texture;
import run.samp.net.raknet.Bits;

/** The map of the game around the player, turned so that the view points up, with zones and icons of the server. */
final class Radar implements AutoCloseable {
	private static final int TILES = 12;
	private static final float TILE = 500;
	private static final float EDGE = 3000;
	private static final int SEA = 0xFF6F8AAF;
	/** The three colours that SA-MP keeps after those of the players, PlayerColors::Get. */
	private static final int EMPTY_VEHICLE = 0x4089A4C4;
	private static final int CHECKPOINT = 0xFFAA0000;
	private static final int OBJECTIVE = 0xFFE2C063;
	/** Metres; empty vehicles farther away have no mark. */
	private static final float VEHICLES = 200;
	/** Differences of height at which a mark becomes an arrow up or down. */
	private static final float ABOVE = 2;
	private static final float BELOW = 4;
	private static final long FLASH = 500;
	private static final int CIRCLE = 48;
	private static final float SEA_EDGE = 20_000;
	/** Icon numbers of the original game; the first and the coloured one have no picture. */
	private static final String[] ICONS = {"", "", "centre", "", "north", "airyard", "ammugun", "barbers", "bigsmoke", "boatyard", "burgershot",
			"bulldozer", "catalinapink", "cesarviapando", "chicken", "cj", "crash1", "diner", "emmetgun", "enemyattack", "fire", "girlfriend",
			"hostpital", "locosyndicate", "maddog", "mafiacasino", "mcstrap", "modgarage", "ogloc", "pizza", "police", "propertyg", "propertyr",
			"race", "ryder", "savegame", "school", "qmark", "sweet", "tattoo", "thetruth", "waypoint", "torenoranch", "triads", "triadscasino",
			"tshirt", "woozie", "zero", "datedisco", "datedrink", "datefood", "truck", "cash", "flag", "gym", "impound", "light", "runway",
			"gangb", "gangp", "gangy", "gangn", "gangg", "spray"};

	private static final class Zone {
		final float[] corners;
		final int colour;
		int flash;

		Zone(float[] corners, int colour) {
			this.corners = corners;
			this.colour = colour;
			flash = colour;
		}
	}

	/** Far icons of the global styles stay on the edge. */
	private record Icon(float x, float y, float z, int picture, int colour, boolean global) {
	}

	/** A mark without a picture in game axes; size is that of the script commands of the game. */
	record Dot(float x, float y, float z, int argb, int size) {
		static Dot player(float[] at, int argb, boolean near) {
			return new Dot(at[0], at[1], at[2], argb, near ? 1 : 2);
		}

		static Dot checkpoint(float[] at) {
			return new Dot(at[0], at[1], at[2], CHECKPOINT, 3);
		}

		/** Null when a vehicle has no mark. */
		static @Nullable Dot vehicle(float x, float y, float z, double distance, boolean occupied, boolean objective) {
			return objective ? new Dot(x, y, z, OBJECTIVE, 3) : occupied || distance >= VEHICLES ? null : new Dot(x, y, z, EMPTY_VEHICLE, 1);
		}
	}

	private final GtaMap map;
	private final Sprites sprites;
	private final Map<Integer, Zone> zones = new TreeMap<>();
	private final Map<Integer, Icon> icons = new HashMap<>();
	private final Map<String, Picture> pictures = new HashMap<>();
	private float @Nullable [] waypoint;

	Radar(GtaMap map, Sprites sprites) {
		this.map = map;
		this.sprites = sprites;
	}

	/** False when the message belongs to someone else. */
	boolean handle(int id, Bits in) {
		switch (id) {
			case 108 -> zones.put(in.u16(), new Zone(new float[] {in.real(), in.real(), in.real(), in.real()}, argb(in.u32())));
			case 120 -> zones.remove(in.u16());
			case 121 -> {
				Zone zone = zones.get(in.u16());
				if (zone != null) {
					zone.flash = argb(in.u32());
				}
			}
			case 85 -> {
				Zone zone = zones.get(in.u16());
				if (zone != null) {
					zone.flash = zone.colour;
				}
			}
			case 56 -> {
				int index = in.u8();
				float[] position = in.vector();
				int picture = in.u8();
				int rgba = in.u32();
				int style = in.u8();
				icons.put(index, new Icon(position[0], position[1], position[2], picture, rgba << 24 | rgba >>> 8, style == 1 || style == 3));
			}
			case 144 -> icons.remove(in.u8());
			default -> {
				return false;
			}
		}
		return true;
	}

	/** Zone colours come as the bytes r, g, b, a. */
	private static int argb(int abgr) {
		return abgr & 0xFF00FF00 | (abgr & 255) << 16 | abgr >>> 16 & 255;
	}

	private @Nullable Picture picture(String txd, String name) {
		return pictures.computeIfAbsent(txd + "/" + name, key -> {
			Texture texture = txd.equals("hud") ? sprites.find(txd, name) : map.texture(txd, name);
			return texture == null ? null : new Picture(key, new Picture.Source(texture));
		});
	}

	/**
	 * What part of the map is shown and where: the middle and half of the sizes in window pixels, the shown point in game axes, pixels per
	 * metre and the turn of the picture. A round view is cut to a circle and keeps far marks on its edge.
	 */
	record View(float cx, float cy, float halfWidth, float halfHeight, float east, float north, float scale, double angle, boolean round) {
		/** Offset of a place from the middle in pixels. */
		float[] offset(float x, float y) {
			double sin = Math.sin(angle);
			double cos = Math.cos(angle);
			float dx = x - east;
			float dy = y - north;
			return new float[] {(float) ((dx * cos + dy * sin) * scale), (float) ((dx * sin - dy * cos) * scale)};
		}

		/** Place in the window, or null outside; far marks may stay on the edge. */
		float @Nullable [] place(float x, float y, boolean keep) {
			float[] at = offset(x, y);
			double far = round ? Math.hypot(at[0], at[1]) / halfWidth : Math.max(Math.abs(at[0]) / halfWidth, Math.abs(at[1]) / halfHeight);
			if (far > 1) {
				if (!keep) {
					return null;
				}
				at[0] /= (float) far;
				at[1] /= (float) far;
			}
			return new float[] {cx + at[0], cy + at[1]};
		}
	}

	/** Corners of the outline of a view around its middle, clockwise. */
	private static float[][] outline(View view) {
		if (!view.round) {
			float w = view.halfWidth;
			float h = view.halfHeight;
			return new float[][] {{-w, -h}, {w, -h}, {w, h}, {-w, h}};
		}
		float[][] corners = new float[CIRCLE][];
		for (int i = 0; i < CIRCLE; i++) {
			double turn = 2 * Math.PI * i / CIRCLE;
			corners[i] = new float[] {(float) Math.cos(turn) * view.halfWidth, (float) Math.sin(turn) * view.halfWidth};
		}
		return corners;
	}

	/** A rectangle of the map, cut by the outline of the view; the picture covers all of it. */
	private static void area(GuiGraphicsExtractor graphics, View view, float[][] outline, float west, float south, float east, float north,
			@Nullable Picture picture, int argb) {
		float[][] places = {{west, north, 0, 0}, {east, north, 1, 0}, {east, south, 1, 1}, {west, south, 0, 1}};
		List<float[]> shape = new ArrayList<>();
		for (float[] place : places) {
			float[] at = view.offset(place[0], place[1]);
			shape.add(new float[] {at[0], at[1], place[2], place[3]});
		}
		for (int i = 0; i < outline.length && !shape.isEmpty(); i++) {
			shape = cut(shape, outline[i], outline[(i + 1) % outline.length]);
		}
		float[] corners = new float[shape.size() * 4];
		for (int i = 0; i < shape.size(); i++) {
			float[] c = shape.get(i);
			corners[i * 4] = view.cx + c[0];
			corners[i * 4 + 1] = view.cy + c[1];
			corners[i * 4 + 2] = c[2];
			corners[i * 4 + 3] = c[3];
		}
		Patch.draw(graphics, corners, picture, argb, null);
	}

	/** Keeps what lies to the right of the line from a to b, which is inside on a clockwise outline with y down. */
	private static List<float[]> cut(List<float[]> shape, float[] a, float[] b) {
		List<float[]> result = new ArrayList<>();
		for (int i = 0; i < shape.size(); i++) {
			float[] from = shape.get(i);
			float[] to = shape.get((i + 1) % shape.size());
			float before = side(from, a, b);
			float after = side(to, a, b);
			if (before >= 0) {
				result.add(from);
			}
			if (before >= 0 != after >= 0) {
				float part = before / (before - after);
				float[] middle = new float[4];
				for (int k = 0; k < 4; k++) {
					middle[k] = from[k] + (to[k] - from[k]) * part;
				}
				result.add(middle);
			}
		}
		return result;
	}

	private static float side(float[] point, float[] a, float[] b) {
		return (b[0] - a[0]) * (point[1] - a[1]) - (b[1] - a[1]) * (point[0] - a[0]);
	}

	/** The map with the zones. */
	void ground(GuiGraphicsExtractor graphics, View view) {
		float[][] outline = outline(view);
		area(graphics, view, outline, -SEA_EDGE, -SEA_EDGE, SEA_EDGE, SEA_EDGE, null, SEA);
		float reach = (float) Math.hypot(view.halfWidth, view.halfHeight) / view.scale;
		for (int row = tile(EDGE - view.north - reach); row <= tile(EDGE - view.north + reach); row++) {
			for (int column = tile(view.east + EDGE - reach); column <= tile(view.east + EDGE + reach); column++) {
				String name = String.format("radar%02d", row * TILES + column);
				Picture picture = picture(name, name);
				if (picture != null) {
					float west = column * TILE - EDGE;
					float north = EDGE - row * TILE;
					area(graphics, view, outline, west, north - TILE, west + TILE, north, picture, -1);
				}
			}
		}
		boolean lit = System.nanoTime() / 1_000_000 / FLASH % 2 == 0;
		for (Zone zone : zones.values()) {
			float[] c = zone.corners;
			area(graphics, view, outline, Math.min(c[0], c[2]), Math.min(c[1], c[3]), Math.max(c[0], c[2]), Math.max(c[1], c[3]), null,
					lit ? zone.flash : zone.colour);
		}
	}

	/** What lies over the map and the ring around it; mark is half the size of an icon in pixels, unit a pixel of the original screen. */
	void marks(GuiGraphicsExtractor graphics, View view, float mark, float unit, LocalPlayer player, List<Dot> dots) {
		for (Dot other : dots) {
			float[] at = view.place(other.x, other.y, true);
			dot(graphics, at[0], at[1], other.size, unit, other.argb, other.z - (float) player.getY() - 1);
		}
		for (Icon icon : icons.values()) {
			float[] at = view.place(icon.x, icon.y, icon.global);
			if (at == null) {
				continue;
			}
			Picture picture = icon.picture < ICONS.length && !ICONS[icon.picture].isEmpty() ? picture("hud", "radar_" + ICONS[icon.picture]) : null;
			if (picture == null) {
				dot(graphics, at[0], at[1], 3, unit, icon.colour, icon.z - (float) player.getY() - 1);
			} else {
				sprite(graphics, picture, at[0], at[1], mark);
			}
		}
		if (waypoint != null) {
			float[] at = view.place(waypoint[0], waypoint[1], true);
			Picture flag = picture("hud", "radar_waypoint");
			if (flag != null) {
				sprite(graphics, flag, at[0], at[1], mark);
			}
		}
		Picture letter = picture("hud", "radar_north");
		if (letter != null && view.round) {
			float[] at = view.place(view.east, view.north + 1e6f, true);
			sprite(graphics, letter, at[0], at[1], mark * 0.85f);
		}
		Picture arrow = picture("hud", "radar_centre");
		float[] own = view.place((float) player.getX(), (float) -player.getZ(), false);
		if (arrow != null && own != null) {
			// On the radar the picture turns, on the big map the arrow does.
			float gui = Minecraft.getInstance().getWindow().getGuiScale();
			graphics.pose().pushMatrix();
			graphics.pose().translate(own[0] / gui, own[1] / gui);
			graphics.pose().rotate((float) (view.angle - Math.toRadians(180 - player.getYRot())));
			sprite(graphics, arrow, 0, 0, mark * 0.9f);
			graphics.pose().popMatrix();
		}
	}

	/** The mark the player has put on the big map, or null. */
	float @Nullable [] waypoint() {
		return waypoint;
	}

	void waypoint(float @Nullable [] place) {
		waypoint = place;
	}

	private static int tile(float distance) {
		return Math.clamp((int) Math.floor(distance / TILE), 0, TILES - 1);
	}

	/** ShowRadarTraceWithHeight, 0x584070: a square, or an arrow when the thing is much higher or lower. */
	private static void dot(GuiGraphicsExtractor graphics, float x, float y, int size, float unit, int argb, float higher) {
		int frame = argb & 0xFF000000;
		if (higher > ABOVE || higher < -BELOW) {
			float up = higher > 0 ? 1 : -1;
			arrow(graphics, x, y, (size + 3) * unit, (size + 2) * unit, up, frame);
			arrow(graphics, x, y, (size + 1) * unit, (size + 1) * unit, up, argb);
			return;
		}
		float outer = (size + 1) * unit;
		float inner = size * unit;
		Quads.fill(graphics, x - outer, y - outer, x + outer, y + outer, frame);
		Quads.fill(graphics, x - inner, y - inner, x + inner, y + inner, argb);
	}

	/** An arrow with its point so far from the middle and as wide to both sides, and its base on the other side. */
	private static void arrow(GuiGraphicsExtractor graphics, float x, float y, float point, float base, float up, int argb) {
		float tip = y - point * up;
		float foot = y + base * up;
		Patch.draw(graphics, up > 0 ? new float[] {x, tip, 0, 0, x + point, foot, 0, 0, x - point, foot, 0, 0}
				: new float[] {x, tip, 0, 0, x - point, foot, 0, 0, x + point, foot, 0, 0}, null, argb, null);
	}

	private static void sprite(GuiGraphicsExtractor graphics, Picture picture, float x, float y, float half) {
		Quads quads = new Quads(picture);
		quads.add(x - half, y - half, x + half, y + half, 0, 0, 1, 1, -1);
		quads.draw(graphics);
	}

	void clear() {
		zones.clear();
		icons.clear();
		waypoint = null;
	}

	@Override
	public void close() {
		pictures.values().forEach(Picture::close);
		pictures.clear();
	}
}
