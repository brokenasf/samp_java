package run.samp.client.world.tuning;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.jspecify.annotations.Nullable;

import run.samp.client.world.Traffic;
import run.samp.client.world.vehicle.Shell;
import run.samp.gta.map.GtaMap;
import run.samp.gta.vehicle.Catalogue;
import run.samp.gta.vehicle.Catalogue.Part;
import run.samp.net.message.HudMessages.Column;
import run.samp.net.message.HudMessages.Menu;
import run.samp.net.raknet.Bits;

/**
 * The tuning shops. In the original the script CARMOD1 of SA-MP's own script.img runs them, and its opcode 0x09C6 sends RPC 96.
 * The server hears of the visit, of every paintjob that is tried on or given back, of bought parts and of the colours.
 */
public final class Tuning {
	private static final int EVENT = 96;
	private static final int PAINTJOB = 1;
	private static final int COMPONENT = 2;
	private static final int COLOURS = 3;
	private static final int VISIT = 4;

	private static final int PAINTJOB_PRICE = 500;
	private static final int COLOUR_PRICE = 150;
	private static final int SOUND_REFUSED = 1055;
	private static final int SOUND_PART = 1133;
	private static final int SOUND_PAINT = 1134;

	/** Ticks: a second of fading and two of waiting for the interior. */
	private static final int FADE = 20;
	private static final int LOADING = 40;
	private static final float INSIDE_HEADING = 90;
	/** Metres at which the door of a shop lets a car in and shuts behind it. */
	private static final float DOOR_OPENS = 11;
	private static final float DOOR_SHUTS = 15;

	/** The menus of the shop on the grid of the game. */
	private static final float MENU_X = 29;
	private static final float MENU_Y = 145;
	private static final float NAME_WIDTH = 160;
	private static final float PRICE_WIDTH = 46;
	/** Vehicles with two colours by the script, 0x5CE7; 566 is in neither of its lists and gets two as well. */
	private static final Set<Integer> TWO_COLOURS = Set.of(422, 423, 424, 429, 442, 466, 467, 471, 479, 480, 483, 489, 491, 492, 494, 495, 496, 502,
			503, 504, 517, 522, 525, 536, 541, 554, 557, 566, 567, 573, 575, 576, 583, 603);
	/** The first colour of the menu paints both places of these, 0x2D68. */
	private static final Set<Integer> BOTH_AT_ONCE = Set.of(542, 549);

	/** The rest of the client as the shops need it. */
	public interface Host {
		void send(int id, Bits body);

		int money();

		void spend(int sum);

		/** Alive and not watching anybody. */
		boolean playing();

		void freeze(boolean on);

		void area(int area);

		/** Null gives the camera back. */
		void camera(float @Nullable [] view);

		void sound(int number);

		void say(String text);
	}

	/** What is on the screen: a list, or a table of colours when palette is given. */
	public record Page(Menu menu, int @Nullable [] palette) {
	}

	private enum Stage {
		IDLE, ENTERING, ARRIVING, SHOPPING, LEAVING, OUTSIDE, AWAY
	}

	private enum Step {
		SECTIONS, ITEMS, OFFER, PLACES, TABLE
	}

	private final Traffic traffic;
	private final Host host;
	private final Catalogue catalogue;
	private final Map<String, float[]> cameras = new HashMap<>();
	private final Map<String, String> names = new HashMap<>();
	private final Map<Site, GtaMap.Placement> doors = new HashMap<>();
	private final Map<Site, Boolean> opened = new HashMap<>();
	private final int[] palette;

	private Stage stage = Stage.IDLE;
	private int timer;
	/** The driver has already been told that the shop does not take the car. */
	private boolean refused;
	private @Nullable Site site;
	private Traffic.@Nullable Vehicle car;
	private float[] entered = {};
	private Shell.@Nullable Outfit owned;

	private Step step = Step.SECTIONS;
	private final EnumMap<Section, List<Part>> stock = new EnumMap<>(Section.class);
	private List<Section> sections = List.of();
	private @Nullable Section section;
	private int item;
	private boolean second;
	private @Nullable Page page;

	public Tuning(GtaMap map, Traffic traffic, Host host) throws IOException {
		this.traffic = traffic;
		this.host = host;
		catalogue = new Catalogue(map);
		palette = catalogue.colours();
		for (String line : resource("tuning_cameras.txt")) {
			String[] f = line.split(" ");
			if (!line.startsWith("#")) {
				float[] view = new float[6];
				for (int i = 0; i < view.length; i++) {
					view[i] = Float.parseFloat(f[2 + i]);
				}
				cameras.put(f[0] + f[1], view);
			}
		}
		for (String line : resource("tuning_parts.txt")) {
			String[] f = line.split(" ", 2);
			names.put(f[0], f[1]);
		}
		for (Site shop : Site.ALL) {
			map.placements.stream().filter(placement -> placement.model.id() == shop.door()).findFirst().ifPresent(door -> doors.put(shop, door));
		}
	}

	private static List<String> resource(String name) {
		try (InputStream in = Tuning.class.getResourceAsStream("/samp/" + name)) {
			return new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().toList();
		} catch (IOException error) {
			throw new UncheckedIOException(error);
		}
	}

	// ---------- visit ----------

	/** From the moment the screen goes dark until the driver has the car back. */
	public boolean busy() {
		return stage != Stage.IDLE && stage != Stage.AWAY;
	}

	/** How dark the screen is, from 0 to 1. */
	public float darkness() {
		float share = Math.min(1, timer / (float) FADE);
		return switch (stage) {
			case ENTERING, LEAVING -> share;
			case ARRIVING -> timer <= LOADING ? 1 : 1 - (timer - LOADING) / (float) FADE;
			case OUTSIDE -> 1 - share;
			default -> 0;
		};
	}

	public void tick() {
		Traffic.Vehicle driven = host.playing() && traffic.seat() == 0 ? traffic.ridden() : null;
		if (stage != Stage.IDLE && driven != car) {
			clear();
		}
		if (stage != Stage.ARRIVING && stage != Stage.SHOPPING) {
			doors(driven);
		}
		timer++;
		switch (stage) {
			case IDLE -> look(driven);
			case ENTERING -> {
				if (timer >= FADE) {
					enter();
				}
			}
			case ARRIVING -> {
				if (timer >= LOADING + FADE) {
					go(Stage.SHOPPING);
					showSections();
				}
			}
			case LEAVING -> {
				if (timer >= FADE) {
					leaveShop();
				}
			}
			case OUTSIDE -> {
				if (timer >= FADE) {
					host.freeze(false);
					go(Stage.AWAY);
				}
			}
			case AWAY -> {
				if (!site.holds(car.position(), Site.REACH)) {
					sendColours();
					go(Stage.IDLE);
				}
			}
			default -> {
			}
		}
	}

	private void go(Stage next) {
		stage = next;
		timer = 0;
	}

	private void doors(Traffic.@Nullable Vehicle driven) {
		float[] at = driven == null ? null : driven.position();
		doors.forEach((shop, door) -> {
			boolean open = opened.getOrDefault(shop, false);
			boolean near = at != null && Math.hypot(at[0] - door.transform.x, at[1] - door.transform.y) < (open ? DOOR_SHUTS : DOOR_OPENS)
					&& Math.abs(at[2] - door.transform.z) < DOOR_OPENS;
			// A door that the server has removed stays away.
			if (near != open && (open || !door.removed)) {
				door.removed = near;
				opened.put(shop, near);
			}
		});
	}

	private void look(Traffic.@Nullable Vehicle driven) {
		Site here = null;
		if (driven != null) {
			for (Site shop : Site.ALL) {
				here = shop.holds(driven.position(), shop.height()) ? shop : here;
			}
		}
		if (here == null) {
			refused = false;
			return;
		}
		if (refused || driven.speed() > 0) {
			return;
		}
		int wanted = catalogue.shop(driven.model);
		if (wanted != here.shop()) {
			refused = true;
			host.say(wanted == 0 ? "Эту машину нельзя тюнинговать" : "Здесь эту машину не тюнингуют");
			return;
		}
		site = here;
		car = driven;
		host.freeze(true);
		go(Stage.ENTERING);
	}

	private void enter() {
		entered = site.outside(car.position());
		event(VISIT, 1, site.shop());
		host.area(site.shop());
		car.place(site.inside(), INSIDE_HEADING, site.shop());
		view("base");
		stock.clear();
		for (Part part : catalogue.parts(car.model, site.shop())) {
			Section kind = Section.of(part.name());
			if (kind != null) {
				stock.computeIfAbsent(kind, key -> new ArrayList<>()).add(part);
			}
		}
		sections = new ArrayList<>();
		if (catalogue.paintjobs(car.model) > 0) {
			sections.add(Section.PAINTJOBS);
		}
		sections.add(Section.COLOURS);
		sections.addAll(stock.keySet());
		go(Stage.ARRIVING);
	}

	private void leaveShop() {
		event(VISIT, 0, 0);
		host.area(0);
		car.place(entered, site.heading(), 0);
		host.camera(null);
		go(Stage.OUTSIDE);
	}

	/** The visit breaks off: the car is gone, the player died or left the server. */
	public void clear() {
		if (busy()) {
			host.freeze(false);
			host.camera(null);
		}
		page = null;
		car = null;
		site = null;
		go(Stage.IDLE);
	}

	/** Forgets the doors as well, because the map becomes whole again. */
	public void reset() {
		clear();
		opened.clear();
	}

	private void event(int kind, int first, int other) {
		host.send(EVENT, new Bits().u32(car.id).u32(first).u32(other).u32(kind));
	}

	private void sendColours() {
		Shell.Outfit now = car.shell().outfit();
		event(COLOURS, now.primary(), now.secondary());
	}

	private void view(String camera) {
		host.camera(cameras.get(site.shop() + camera));
	}

	// ---------- menus ----------

	public @Nullable Page page() {
		return page;
	}

	private void list(String title, List<String> rows, boolean @Nullable [] free, @Nullable List<Integer> costs) {
		boolean[] enabled = new boolean[rows.size()];
		Arrays.fill(enabled, true);
		List<Column> columns = new ArrayList<>();
		columns.add(new Column(NAME_WIDTH, "Улучшения", rows));
		if (costs != null) {
			columns.add(new Column(PRICE_WIDTH, "Цена", costs.stream().map(cost -> "$" + cost).toList()));
		}
		page = new Page(new Menu(0, title, MENU_X, MENU_Y, true, free == null ? enabled : free, columns), null);
	}

	private void showSections() {
		step = Step.SECTIONS;
		owned = car.shell().outfit();
		view("base");
		list(switch (site.shop()) {
			case 1 -> "TransFender";
			case 2 -> "Loco Low Co.";
			default -> "Wheel Arch Angels";
		}, sections.stream().map(kind -> kind.title).toList(), null, null);
	}

	/** What the car already has cannot be chosen. */
	private void showItems() {
		step = Step.ITEMS;
		view(section.camera);
		List<String> rows = new ArrayList<>();
		List<Integer> costs = new ArrayList<>();
		boolean[] free;
		if (section == Section.PAINTJOBS) {
			free = new boolean[catalogue.paintjobs(car.model)];
			for (int i = 0; i < free.length; i++) {
				free[i] = owned.paintjob() != i;
				rows.add("Работа " + (i + 1));
				costs.add(PAINTJOB_PRICE);
			}
		} else {
			List<Part> parts = stock.get(section);
			free = new boolean[parts.size()];
			for (int i = 0; i < free.length; i++) {
				free[i] = !owned.has(parts.get(i).id());
				rows.add(name(parts.get(i)));
				costs.add(parts.get(i).price());
			}
		}
		list(section.title, rows, free, costs);
	}

	private String name(Part part) {
		return names.getOrDefault(part.name(), part.name());
	}

	private void showPlaces() {
		step = Step.PLACES;
		view(section.camera);
		boolean two = TWO_COLOURS.contains(car.model.id());
		list(section.title, two ? List.of("Цвет машины 1", "Цвет машины 2") : List.of("Цвет машины 1"), null,
				two ? List.of(COLOUR_PRICE, COLOUR_PRICE) : List.of(COLOUR_PRICE));
	}

	public void choose(int row) {
		if (stage != Stage.SHOPPING) {
			return;
		}
		switch (step) {
			case SECTIONS -> {
				section = sections.get(row);
				if (section == Section.COLOURS) {
					showPlaces();
				} else {
					showItems();
				}
			}
			case ITEMS -> tryOn(row);
			case OFFER -> buy();
			case PLACES -> {
				second = row == 1;
				step = Step.TABLE;
				page = new Page(new Menu(0, section.title, MENU_X, MENU_Y, true, new boolean[0], List.of()), palette);
				hover(0);
			}
			case TABLE -> {
				hover(row);
				buyColour();
			}
		}
	}

	/** The server sees a paintjob as soon as it is tried on; a part only when it is bought. */
	private void tryOn(int row) {
		item = row;
		step = Step.OFFER;
		if (section == Section.PAINTJOBS) {
			car.shell().paintjob(row);
			event(PAINTJOB, row, 0);
			list(section.title, List.of("Работа " + (row + 1)), null, List.of(PAINTJOB_PRICE));
		} else {
			Part part = stock.get(section).get(row);
			car.shell().add(part.id());
			list(section.title, List.of(name(part)), null, List.of(part.price()));
		}
		sendColours();
	}

	private boolean pay(int price) {
		if (host.money() < price) {
			host.sound(SOUND_REFUSED);
			host.say("У вас недостаточно денег");
			return false;
		}
		host.spend(price);
		return true;
	}

	private void buy() {
		if (section == Section.PAINTJOBS) {
			if (pay(PAINTJOB_PRICE)) {
				painted();
			}
			return;
		}
		Part part = stock.get(section).get(item);
		if (pay(part.price())) {
			host.sound(SOUND_PART);
			event(COMPONENT, part.id(), 0);
			showSections();
		}
	}

	private void buyColour() {
		Shell.Outfit now = car.shell().outfit();
		if (now.primary() == owned.primary() && now.secondary() == owned.secondary()) {
			host.sound(SOUND_REFUSED);
			host.say("Ваша машина уже такого цвета");
		} else if (pay(COLOUR_PRICE)) {
			painted();
		}
	}

	/** New paint comes with a repair. */
	private void painted() {
		host.sound(SOUND_PAINT);
		car.repair();
		showSections();
	}

	/** Shows a colour of the table on the car. */
	public void hover(int cell) {
		if (stage != Stage.SHOPPING || step != Step.TABLE) {
			return;
		}
		int colour = palette[cell];
		boolean both = BOTH_AT_ONCE.contains(car.model.id());
		car.shell().paint(second ? owned.primary() : colour, second || both ? colour : owned.secondary());
	}

	public void back() {
		if (stage != Stage.SHOPPING) {
			return;
		}
		switch (step) {
			case SECTIONS -> {
				page = null;
				go(Stage.LEAVING);
			}
			case ITEMS, PLACES -> showSections();
			case OFFER -> {
				car.shell().wear(owned);
				if (section == Section.PAINTJOBS) {
					event(PAINTJOB, owned.paintjob(), 0);
				}
				showItems();
			}
			case TABLE -> {
				car.shell().wear(owned);
				if (owned.paintjob() >= 0) {
					event(PAINTJOB, owned.paintjob(), 0);
				}
				showPlaces();
			}
		}
	}
}
