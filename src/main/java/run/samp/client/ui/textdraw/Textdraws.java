package run.samp.client.ui.textdraw;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.mojang.blaze3d.platform.Window;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.util.Util;

import org.jspecify.annotations.Nullable;

import run.samp.client.Samp;
import run.samp.client.world.Skins;
import run.samp.gta.map.GtaMap;
import run.samp.gta.model.Sprites;
import run.samp.gta.model.Texture;
import run.samp.net.message.HudMessages.Selection;
import run.samp.net.message.HudMessages.Textdraw;
import run.samp.net.message.HudMessages;

/** Textdraws of the server on the 640x448 screen of the game, stretched to the window. */
public final class Textdraws implements AutoCloseable {
	public static final float GRID_WIDTH = 640;
	public static final float GRID_HEIGHT = 448;
	private static final int SPRITE = 4;
	private static final int PREVIEW = 5;
	private static final int PICTURES = 192;
	/** Padding of a text box in window pixels. */
	private static final float PADDING = 4;
	private static final int LONGEST_TOKEN = 24;
	private static final Pattern KEY_CODE = Pattern.compile("~k~~([^~]+)~");
	/** Everything in a text that leaves no trace on the screen. */
	private static final Pattern BLANK = Pattern.compile("(~[^~]*~|[_\\s])*");
	private static final int[] AROUND = {-1, 0, 1, 0, 0, -1, 0, 1, -1, -1, 1, -1, -1, 1, 1, 1};
	private static final Pattern SPRITE_NAME = Pattern.compile("([^:\\\\/]+):([^:\\\\/]+)");

	private record Box(float left, float top, float right, float bottom) {
		static Box of(float x0, float y0, float x1, float y1) {
			return new Box(Math.min(x0, x1), Math.min(y0, y1), Math.max(x0, x1), Math.max(y0, y1));
		}

		boolean solid() {
			return right - left > 1 && bottom - top > 1;
		}

		boolean meets(Box other) {
			return left < other.right && other.left < right && top < other.bottom && other.top < bottom;
		}

		Box with(@Nullable Box other) {
			return other == null ? this
					: new Box(Math.min(left, other.left), Math.min(top, other.top), Math.max(right, other.right), Math.max(bottom, other.bottom));
		}

		boolean contains(float x, float y) {
			return x >= left && x < right && y >= top && y < bottom;
		}
	}

	/** One textdraw with its geometry for the current window size. */
	private static final class Item {
		final Textdraw draw;
		float sx;
		float sy;
		Lettering.@Nullable Layout layout;
		Box box = new Box(0, 0, 0, 0);
		/** Clickable area; an inverted one catches nothing, as in the original client. */
		Box target = box;
		/** What is really painted; null when nothing can be seen. */
		@Nullable Box ink;

		Item(Textdraw draw) {
			this.draw = draw;
		}
	}

	private final GtaMap map;
	private final Sprites sprites;
	private final Lettering letters;
	private final Skins skins;
	private final TreeMap<Integer, Item> items = new TreeMap<>();
	private final Map<String, CompletableFuture<Picture.@Nullable Source>> loading = new HashMap<>();
	private final Map<String, Picture> pictures = new HashMap<>();
	private Selection selection = new Selection(false, 0);

	public Textdraws(GtaMap map, Sprites sprites, Lettering letters, Skins skins) {
		this.map = map;
		this.sprites = sprites;
		this.letters = letters;
		this.skins = skins;
	}

	public void show(Textdraw draw) {
		items.put(draw.id(), new Item(draw));
	}

	public void hide(int id) {
		items.remove(id);
	}

	public void text(int id, String text) {
		Item item = items.get(id);
		if (item != null && !item.draw.text().equals(text)) {
			items.put(id, new Item(item.draw.with(text)));
		}
	}

	public void select(Selection value) {
		selection = value;
	}

	public boolean selecting() {
		return selection.enabled();
	}

	public void clear() {
		items.clear();
		selection = new Selection(false, 0);
	}

	/** Test hook: every visible picture is loaded. */
	public boolean settled() {
		return loading.values().stream().allMatch(CompletableFuture::isDone);
	}

	@Override
	public void close() {
		pictures.values().forEach(Picture::close);
		pictures.clear();
		loading.clear();
	}

	/** The topmost selectable textdraw under the point in window pixels. */
	public int hit(float x, float y) {
		int hit = HudMessages.NO_TEXTDRAW;
		for (Item item : items.values()) {
			if (item.draw.selectable() && item.target.contains(x, y)) {
				hit = item.draw.id();
			}
		}
		return hit;
	}

	/** Whether something visible lies in an area given in window pixels. */
	public boolean covers(float left, float top, float right, float bottom) {
		fit();
		Box area = new Box(left, top, right, bottom);
		return items.values().stream().anyMatch(item -> item.ink != null && item.ink.meets(area));
	}

	/** Texts by number of the textdraws that can be seen now. */
	public Map<Integer, String> texts() {
		fit();
		Map<Integer, String> texts = new HashMap<>();
		items.forEach((id, item) -> {
			if (item.draw.style() < SPRITE && item.ink != null) {
				texts.put(id, item.draw.text());
			}
		});
		return texts;
	}

	/** Measures what is new or was made for another size of the window. */
	private void fit() {
		Window window = Minecraft.getInstance().getWindow();
		float sx = window.getWidth() / GRID_WIDTH;
		float sy = window.getHeight() / GRID_HEIGHT;
		for (Item item : items.values()) {
			if (item.sx != sx || item.sy != sy) {
				measure(item, sx, sy);
				item.ink = ink(item);
			}
		}
	}

	private static @Nullable Box ink(Item item) {
		Textdraw draw = item.draw;
		if (draw.style() >= SPRITE) {
			return draw.colour() >>> 24 == 0 ? null : Box.of(item.box.left, item.box.top, item.box.right, item.box.bottom);
		}
		if (item.layout == null) {
			return null;
		}
		Box ink = draw.box() && item.box.solid() && draw.boxColour() >>> 24 != 0 ? item.box : null;
		if (draw.colour() >>> 24 == 0 || BLANK.matcher(draw.text()).matches()) {
			return ink;
		}
		float y = draw.y() * item.sy;
		for (Lettering.Line line : item.layout.lines()) {
			float x = left(draw, draw.x() * item.sx, line.width);
			ink = new Box(x, y, x + line.width, y + item.layout.rise() * Lettering.PITCH).with(ink);
			y += item.layout.rise() * Lettering.PITCH;
		}
		return ink;
	}

	/** The pointer is in window pixels; null when the selection has no cursor now. */
	public void draw(GuiGraphicsExtractor graphics, float @Nullable [] pointer) {
		fit();
		if (pictures.size() > PICTURES) {
			evict();
		}
		int hovered = pointer == null || !selecting() ? HudMessages.NO_TEXTDRAW : hit(pointer[0], pointer[1]);
		for (Item item : items.values()) {
			Textdraw draw = item.draw;
			if (draw.style() >= SPRITE) {
				picture(graphics, item, draw.id() == hovered ? selection.colour() : draw.colour());
			} else if (item.layout != null && draw.box() && item.box.solid()) {
				Quads.fill(graphics, item.box.left, item.box.top, item.box.right, item.box.bottom, draw.boxColour());
			}
		}
		for (Item item : items.values()) {
			if (item.layout != null) {
				letters(graphics, item, item.draw.id() == hovered, selection.colour());
			}
		}
	}

	// ---------- geometry ----------

	private void measure(Item item, float sx, float sy) {
		item.sx = sx;
		item.sy = sy;
		Textdraw draw = item.draw;
		float x = draw.x() * sx;
		float y = draw.y() * sy;
		float width = draw.lineWidth() * sx;
		if (draw.style() >= SPRITE) {
			item.box = Box.of(x, y, x + width, y + draw.lineHeight() * sy);
			item.target = new Box(x, y, x + width, y + draw.lineHeight() * sy);
			return;
		}
		float rise = draw.letterHeight() * sy / 2;
		if (draw.text().isEmpty() || rise <= 0) {
			return;
		}
		float centre = draw.lineHeight() * sx;
		float limit = draw.centred() ? centre : draw.right() ? Math.abs(x - width) : width - x;
		boolean limited = limit > 1 && (!draw.right() || width > 0);
		item.layout = letters.layout(parse(draw.text()), draw.style(), Math.max(0, draw.letterWidth()) * sx, rise, draw.proportional(),
				draw.outline(), limited ? limit : Float.POSITIVE_INFINITY);
		List<Lettering.Line> lines = item.layout.lines();
		float bottom = y + rise * Lettering.PITCH * lines.size() + PADDING;
		if (draw.centred()) {
			item.box = Box.of(x - centre / 2 - PADDING, y - PADDING, x + centre / 2 + PADDING, bottom);
		} else if (draw.right()) {
			item.box = Box.of(width - PADDING, y - PADDING, x + PADDING, bottom);
		} else {
			item.box = Box.of(x - PADDING, y - PADDING, width + PADDING, bottom);
		}
		item.target = draw.right() ? new Box(2 * x - width, y, x, y + centre)
				: draw.centred() ? new Box(x - centre / 2, y, x + centre / 2, y + width) : new Box(x, y, width, y + centre);
	}

	private static float left(Textdraw draw, float x, float width) {
		return draw.centred() ? x - width / 2 : draw.right() ? x - width : x;
	}

	// ---------- drawing ----------

	private static void letters(GuiGraphicsExtractor graphics, Item item, boolean hovered, int hover) {
		Textdraw draw = item.draw;
		Quads quads = Lettering.batch(item.layout);
		if (draw.outline() > 0) {
			for (int i = 0; i < AROUND.length; i += 2) {
				pass(quads, item, AROUND[i] * draw.outline() * item.sx, AROUND[i + 1] * draw.outline() * item.sy, draw.background(), true);
			}
		} else if (draw.shadow() > 0) {
			pass(quads, item, draw.shadow() * item.sx, draw.shadow() * item.sy, draw.background(), true);
		}
		pass(quads, item, 0, 0, hovered ? hover : draw.colour(), false);
		quads.draw(graphics);
	}

	private static void pass(Quads quads, Item item, float dx, float dy, int argb, boolean forced) {
		float x = item.draw.x() * item.sx + dx;
		float y = item.draw.y() * item.sy + dy;
		for (Lettering.Line line : item.layout.lines()) {
			Lettering.paint(quads, item.layout, line, left(item.draw, x, line.width), y, argb, forced);
			y += item.layout.rise() * Lettering.PITCH;
		}
	}

	private void picture(GuiGraphicsExtractor graphics, Item item, int argb) {
		String key = key(item.draw);
		Picture picture = key == null ? null : pictures.get(key);
		if (picture == null && key != null) {
			CompletableFuture<Picture.@Nullable Source> source = loading.computeIfAbsent(key, k -> load(k, item.draw));
			Picture.Source ready = source.isDone() ? source.join() : null;
			if (ready != null) {
				picture = new Picture(key, ready);
				pictures.put(key, picture);
				loading.remove(key);
			}
		}
		Box box = item.box;
		if (picture == null) {
			if (item.draw.style() == PREVIEW) {
				Quads.fill(graphics, box.left, box.top, box.right, box.bottom, item.draw.background());
			}
			return;
		}
		boolean mirrored = item.draw.lineWidth() < 0;
		boolean flipped = item.draw.lineHeight() < 0;
		Quads quads = new Quads(picture);
		quads.add(box.left, box.top, box.right, box.bottom, mirrored ? 1 : 0, flipped ? 1 : 0, mirrored ? 0 : 1, flipped ? 0 : 1, argb);
		quads.draw(graphics);
	}

	private static @Nullable String key(Textdraw draw) {
		if (draw.style() == PREVIEW) {
			float[] angles = draw.rotation();
			return "model " + draw.model() + " " + angles[0] + " " + angles[1] + " " + angles[2] + " " + draw.zoom() + " " + draw.background()
					+ " " + draw.firstColour() + " " + draw.secondColour();
		}
		return SPRITE_NAME.matcher(draw.text()).matches() ? draw.text().toLowerCase(Locale.ROOT) : null;
	}

	private CompletableFuture<Picture.@Nullable Source> load(String key, Textdraw draw) {
		return CompletableFuture.supplyAsync(() -> {
			if (draw.style() == PREVIEW) {
				return ModelPreview.render(map, skins, draw);
			}
			Matcher name = SPRITE_NAME.matcher(key);
			Texture sprite = name.matches() ? sprites.find(name.group(1), name.group(2)) : null;
			return sprite == null ? null : new Picture.Source(sprite);
		}, Util.backgroundExecutor()).handle((picture, error) -> {
			if (picture == null) {
				Samp.LOG.warn("Textdraw picture {} is missing", key, error);
			}
			return picture;
		});
	}

	private void evict() {
		Set<String> shown = new HashSet<>();
		for (Item item : items.values()) {
			if (item.draw.style() >= SPRITE) {
				shown.add(key(item.draw));
			}
		}
		pictures.entrySet().removeIf(entry -> {
			if (shown.contains(entry.getKey())) {
				return false;
			}
			entry.getValue().close();
			return true;
		});
	}

	// ---------- text ----------

	private static List<List<Lettering.Run>> parse(String source) {
		String text = valid(source);
		List<List<Lettering.Run>> lines = new ArrayList<>();
		List<Lettering.Run> line = new ArrayList<>();
		StringBuilder run = new StringBuilder();
		int colour = Lettering.BASE;
		for (int i = 0; i < text.length(); i++) {
			char c = text.charAt(i);
			int end = c == '~' ? text.indexOf('~', i + 1) : -1;
			String token = end < 0 ? "" : text.substring(i + 1, end).toLowerCase(Locale.ROOT);
			if (c == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') {
				continue;
			}
			if (c == '\n' || c == '\r' || token.equals("n")) {
				flush(line, run, colour);
				lines.add(line);
				line = new ArrayList<>();
			} else if (end < 0) {
				run.append(c == '_' ? ' ' : c);
			} else if (token.equals("h")) {
				flush(line, run, colour);
				colour = colour < 0 ? colour - 1 : Lettering.brighter(colour);
			} else if (colour(token) >= 0) {
				flush(line, run, colour);
				colour = colour(token);
			} else if (token.equals("<") || token.equals(">")) {
				run.append(token);
			} else if (token.equals("k") && text.startsWith("~", end + 1) && text.indexOf('~', end + 2) > 0) {
				int close = text.indexOf('~', end + 2);
				run.append(control(text.substring(end + 2, close)));
				end = close;
			} else {
				run.append(text, i, end + 1);
			}
			i = Math.max(i, end);
		}
		flush(line, run, colour);
		lines.add(line);
		return lines;
	}

	static void flush(List<Lettering.Run> line, StringBuilder run, int colour) {
		if (!run.isEmpty()) {
			line.add(new Lettering.Run(run.toString(), colour));
			run.setLength(0);
		}
	}

	/** The game replaces a text with broken marks. */
	private static String valid(String text) {
		int open = -1;
		boolean keys = false;
		for (int i = 0; i < text.length(); i++) {
			if (text.charAt(i) == '~') {
				if (open < 0) {
					open = i;
					keys |= text.regionMatches(true, i + 1, "k", 0, 1);
				} else {
					open = -1;
				}
			} else if (open >= 0 && i - open >= LONGEST_TOKEN) {
				return "Error: unmatched tilde";
			}
		}
		return open >= 0 ? "Error: unmatched tilde" : keys && text.length() > 255 ? "Error: can't use k-codes in long string" : text;
	}

	private static int colour(String token) {
		return switch (token) {
			case "r" -> 0xB4191D;
			case "g" -> 0x36682C;
			case "b" -> 0x323C7F;
			case "w", "s" -> 0xE1E1E1;
			case "y" -> 0xE2C063;
			case "p" -> 0xA86EFC;
			case "l" -> 0;
			default -> -1;
		};
	}

	/** A chat line with the names of the keys in place of their codes, as ChatPrepareMessage does it. */
	public static String named(String text) {
		return text.length() < 400 ? KEY_CODE.matcher(text).replaceAll(code -> Matcher.quoteReplacement(control(code.group(1)))) : text;
	}

	/** Name of the key bound to an action of the game. */
	static String control(String action) {
		Options options = Minecraft.getInstance().options;
		KeyMapping mapping = switch (action.toUpperCase(Locale.ROOT)) {
			case "PED_JUMPING", "VEHICLE_HANDBRAKE" -> options.keyJump;
			case "VEHICLE_ENTER_EXIT" -> options.keySwapOffhand;
			case "PED_LOCK_TARGET" -> options.keyUse;
			case "PED_LOOKBEHIND" -> options.keyPickItem;
			case "PED_FIREWEAPON" -> options.keyAttack;
			case "GO_FORWARD", "VEHICLE_ACCELERATE" -> options.keyUp;
			case "GO_BACK", "VEHICLE_BRAKE" -> options.keyDown;
			case "GO_LEFT", "VEHICLE_STEERLEFT" -> options.keyLeft;
			case "GO_RIGHT", "VEHICLE_STEERRIGHT" -> options.keyRight;
			default -> null;
		};
		// Keys that are fixed while playing on a server.
		String fixed = switch (action.toUpperCase(Locale.ROOT)) {
			case "PED_SPRINT" -> "LSHIFT";
			case "PED_DUCK" -> "C";
			case "SNEAK_ABOUT", "VEHICLE_FIREWEAPON" -> "LALT";
			case "VEHICLE_FIREWEAPON_ALT" -> "LCTRL";
			case "CONVERSATION_YES" -> "Y";
			case "CONVERSATION_NO" -> "N";
			case "GROUP_CONTROL_BWD", "VEHICLE_HORN" -> "H";
			case "VEHICLE_LOOKLEFT" -> "Q";
			case "VEHICLE_LOOKRIGHT" -> "E";
			case "TOGGLE_SUBMISSIONS" -> "2";
			case "VEHICLE_TURRETUP" -> "NUM8";
			case "VEHICLE_TURRETDOWN" -> "NUM2";
			case "VEHICLE_TURRETLEFT" -> "NUM4";
			case "VEHICLE_TURRETRIGHT" -> "NUM6";
			default -> "[" + action + "]";
		};
		return mapping == null ? fixed : mapping.getTranslatedKeyMessage().getString();
	}
}
