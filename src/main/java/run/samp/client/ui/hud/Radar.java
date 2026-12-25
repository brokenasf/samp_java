package run.samp.client.ui.hud;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.player.LocalPlayer;

import org.jspecify.annotations.Nullable;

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
	private static final int FRAME = 0xFF000000;
	private static final int CHECKPOINT = 0xFFE03030;
	private static final long FLASH = 500;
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
	private record Icon(float x, float y, int picture, int colour, boolean global) {
	}

	/** A dot of another player in game axes. */
	record Dot(float x, float y, int rgb) {
	}

	private final GtaMap map;
	private final Sprites sprites;
	private final Map<Integer, Zone> zones = new TreeMap<>();
	private final Map<Integer, Icon> icons = new HashMap<>();
	private final Map<String, Picture> pictures = new HashMap<>();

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
				icons.put(index, new Icon(position[0], position[1], picture, 0xFF000000 | rgba >>> 8, style == 1 || style == 3));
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

	/** The square is in window pixels; range is the distance to its side in metres. */
	void draw(GuiGraphicsExtractor graphics, float left, float top, float size, float range, float guiScale, LocalPlayer player,
			List<Dot> dots, float @Nullable [] checkpoint) {
		float half = size / 2;
		float cx = left + half;
		float cy = top + half;
		float scale = half / range;
		float px = (float) player.getX();
		float py = (float) -player.getZ();
		double angle = Math.toRadians(180 - player.getYRot());
		ScreenRectangle clip = new ScreenRectangle(Math.round(left / guiScale), Math.round(top / guiScale), Math.round(size / guiScale),
				Math.round(size / guiScale));
		Quads.fill(graphics, left - 3, top - 3, left + size + 3, top + size + 3, FRAME);
		Quads.fill(graphics, left, top, left + size, top + size, SEA);

		graphics.pose().pushMatrix();
		graphics.pose().translate(cx / guiScale, cy / guiScale);
		graphics.pose().rotate((float) angle);
		float reach = range * 1.5f;
		for (int row = tile(EDGE - py - reach); row <= tile(EDGE - py + reach); row++) {
			for (int column = tile(px + EDGE - reach); column <= tile(px + EDGE + reach); column++) {
				String name = String.format("radar%02d", row * TILES + column);
				Picture picture = picture(name, name);
				if (picture != null) {
					float x = (column * TILE - EDGE - px) * scale;
					float y = (row * TILE - EDGE + py) * scale;
					Quads tile = new Quads(picture);
					tile.add(x, y, x + TILE * scale, y + TILE * scale, 0, 0, 1, 1, -1);
					tile.draw(graphics, clip);
				}
			}
		}
		boolean lit = System.nanoTime() / 1_000_000 / FLASH % 2 == 0;
		Quads areas = new Quads(null);
		for (Zone zone : zones.values()) {
			float[] c = zone.corners;
			areas.add((Math.min(c[0], c[2]) - px) * scale, (py - Math.max(c[1], c[3])) * scale, (Math.max(c[0], c[2]) - px) * scale,
					(py - Math.min(c[1], c[3])) * scale, 0, 0, 0, 0, lit ? zone.flash : zone.colour);
		}
		areas.draw(graphics, clip);
		graphics.pose().popMatrix();

		float dot = size / 40;
		for (Dot other : dots) {
			float[] at = place(other.x - px, other.y - py, angle, scale, half, false);
			if (at != null) {
				square(graphics, cx + at[0], cy + at[1], dot, 0xFF000000 | other.rgb);
			}
		}
		if (checkpoint != null) {
			float[] at = place(checkpoint[0] - px, checkpoint[1] - py, angle, scale, half, true);
			square(graphics, cx + at[0], cy + at[1], dot * 1.5f, CHECKPOINT);
		}
		for (Icon icon : icons.values()) {
			float[] at = place(icon.x - px, icon.y - py, angle, scale, half, icon.global);
			if (at == null) {
				continue;
			}
			Picture picture = icon.picture < ICONS.length && !ICONS[icon.picture].isEmpty() ? picture("hud", "radar_" + ICONS[icon.picture]) : null;
			if (picture == null) {
				square(graphics, cx + at[0], cy + at[1], dot * 1.2f, icon.colour);
			} else {
				sprite(graphics, picture, cx + at[0], cy + at[1], size / 18);
			}
		}
		float[] north = place(0, 1e6f, angle, scale, half, true);
		Picture letter = picture("hud", "radar_north");
		if (letter != null) {
			sprite(graphics, letter, cx + north[0], cy + north[1], size / 22);
		}
		Picture arrow = picture("hud", "radar_centre");
		if (arrow != null) {
			sprite(graphics, arrow, cx, cy, size / 22);
		}
	}

	private static int tile(float distance) {
		return Math.clamp((int) Math.floor(distance / TILE), 0, TILES - 1);
	}

	/** Offset from the centre in pixels, or null outside; east and north are in metres. */
	private static float @Nullable [] place(float east, float north, double angle, float scale, float half, boolean clamp) {
		double sin = Math.sin(angle);
		double cos = Math.cos(angle);
		double x = (east * cos + north * sin) * scale;
		double y = (east * sin - north * cos) * scale;
		double far = Math.max(Math.abs(x), Math.abs(y)) / half;
		if (far > 1) {
			if (!clamp) {
				return null;
			}
			x /= far;
			y /= far;
		}
		return new float[] {(float) x, (float) y};
	}

	private static void square(GuiGraphicsExtractor graphics, float x, float y, float half, int argb) {
		Quads.fill(graphics, x - half - 1, y - half - 1, x + half + 1, y + half + 1, FRAME);
		Quads.fill(graphics, x - half, y - half, x + half, y + half, argb);
	}

	private static void sprite(GuiGraphicsExtractor graphics, Picture picture, float x, float y, float half) {
		Quads quads = new Quads(picture);
		quads.add(x - half, y - half, x + half, y + half, 0, 0, 1, 1, -1);
		quads.draw(graphics);
	}

	void clear() {
		zones.clear();
		icons.clear();
	}

	@Override
	public void close() {
		pictures.values().forEach(Picture::close);
		pictures.clear();
	}
}
