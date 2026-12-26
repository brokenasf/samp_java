package run.samp.client;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.UnknownHostException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.CompletableFuture;

import com.mojang.blaze3d.platform.InputConstants;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelExtractionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.loader.api.FabricLoader;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.AlertScreen;
import net.minecraft.client.gui.screens.GenericMessageScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPreset;
import net.minecraft.world.level.storage.LevelStorageSource;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import run.samp.client.render.Atmosphere;
import run.samp.client.render.MapRenderer;
import run.samp.client.session.Session;
import run.samp.client.sound.MenuMusic;
import run.samp.client.ui.LoadingArt;
import run.samp.client.ui.Words;
import run.samp.client.ui.hud.Hud;
import run.samp.gta.map.GtaMap;
import run.samp.net.query.Query;
import run.samp.net.raknet.Identity;

/** Entry point: turns a samp:// address into a session inside an empty private level. */
public final class Samp implements ClientModInitializer {
	public static final Logger LOG = LoggerFactory.getLogger("sampworld");
	private static final String NICK = "nick.";
	private static final String LEVEL = "samp-session";
	private static final ResourceKey<WorldPreset> PRESET = ResourceKey.create(Registries.WORLD_PRESET, id("san_andreas"));
	private static final Path CONFIG = FabricLoader.getInstance().getConfigDir().resolve("sampworld.properties");

	/** The vanilla "swap hands" key, F, takes the driver's seat. */
	public static final KeyMapping PASSENGER = new KeyMapping("key.sampworld.passenger", InputConstants.KEY_G, KeyMapping.Category.GAMEPLAY);
	public static final KeyMapping MAP = new KeyMapping("key.sampworld.map", InputConstants.KEY_M, KeyMapping.Category.GAMEPLAY);

	private static final List<Identifier> INDICATORS = List.of(VanillaHudElements.CROSSHAIR, VanillaHudElements.HOTBAR,
			VanillaHudElements.ARMOR_BAR, VanillaHudElements.HEALTH_BAR, VanillaHudElements.FOOD_BAR, VanillaHudElements.AIR_BAR,
			VanillaHudElements.INFO_BAR, VanillaHudElements.INFO_BAR_FOREGROUND, VanillaHudElements.EXPERIENCE_LEVEL,
			VanillaHudElements.HELD_ITEM_TOOLTIP);

	private static @Nullable Session session;
	/** From the choice of a server to the end of its session. */
	private static boolean joining;
	private static @Nullable CompletableFuture<GtaMap> map;

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath("sampworld", path);
	}

	/** Null outside a SA-MP server. */
	public static @Nullable Session session() {
		return session;
	}

	/** While a server is being joined or left, the loading screens show the pictures of the game. */
	public static boolean joining() {
		return joining;
	}

	@Override
	public void onInitializeClient() {
		Path game = gamePath();
		if (game != null) {
			LoadingArt.load(game);
			MenuMusic.load(game);
		}
		Atmosphere.load();
		MapRenderer.load();
		KeyMappingHelper.registerKeyMapping(PASSENGER);
		KeyMappingHelper.registerKeyMapping(MAP);
		ClientTickEvents.START_CLIENT_TICK.register(client -> {
			if (session != null) {
				session.startTick();
			}
		});
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			if (session != null) {
				session.tick();
			}
		});
		LevelExtractionEvents.END_EXTRACTION.register(context -> {
			if (session != null) {
				session.prepare(context.levelState().cameraRenderState);
			}
		});
		LevelRenderEvents.AFTER_OPAQUE_TERRAIN.register(context -> {
			if (session != null) {
				session.draw(context.renderPass());
			}
		});
		LevelRenderEvents.AFTER_RENDER_PASS.register(context -> {
			if (session != null) {
				session.drawBlended(context.gameRenderer().mainRenderTarget());
			}
		});
		HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT, id("overlay"), graphics -> {
			if (session != null) {
				session.draw(graphics);
			}
		});
		for (Identifier indicator : INDICATORS) {
			HudElementRegistry.replaceElement(indicator, vanilla -> graphics -> {
				// The crosshair stays on foot; the rest is replaced by the indicators of the game.
				if (session == null || indicator.equals(VanillaHudElements.CROSSHAIR) && !session.bare() && !session.riding()
						&& Minecraft.getInstance().options.getCameraType().isFirstPerson() && !session.combat().scoped()) {
					vanilla.extractRenderState(graphics);
				}
			});
		}
		HudElementRegistry.replaceElement(VanillaHudElements.CHAT, vanilla -> graphics -> {
			graphics.pose().pushMatrix();
			if (session != null) {
				graphics.pose().translate(0, -Hud.radarSpace(Minecraft.getInstance()));
			}
			vanilla.extractRenderState(graphics);
			graphics.pose().popMatrix();
		});
		ClientSendMessageEvents.ALLOW_CHAT.register(text -> session == null || session.say(text));
		ClientSendMessageEvents.ALLOW_COMMAND.register(text -> session == null || session.say("/" + text));
	}

	/** Closes the session after its level is gone. */
	public static void end() {
		if (session != null) {
			session.close();
			session = null;
			joining = false;
		}
	}

	/** Loads the game files once per launch, off the render thread. */
	private static CompletableFuture<GtaMap> map(Path root) {
		if (map == null || map.isCompletedExceptionally()) {
			map = CompletableFuture.supplyAsync(() -> {
				try {
					return new GtaMap(root);
				} catch (IOException error) {
					throw new java.io.UncheckedIOException(error);
				}
			});
		}
		return map;
	}

	/** Opens the server; problems are shown over the given screen. */
	public static void connect(Screen parent, String address, String nick) {
		connect(parent, address, nick, "");
	}

	/** The password goes to the server only and is kept nowhere. */
	public static void connect(Screen parent, String address, String nick, String password) {
		Minecraft client = Minecraft.getInstance();
		InetSocketAddress target = Query.parse(address);
		Path root = gamePath();
		if (target == null || root == null) {
			fail(parent, target == null ? Words.of("address")
					: Words.of("no_game", CONFIG));
			return;
		}
		store(NICK + address, nick);
		store(NICK + "last", nick);
		joining = true;
		LoadingArt.restart();
		client.gui.setScreen(new GenericMessageScreen(Component.literal(Words.of("loading"))));
		map(root).thenApplyAsync(loaded -> {
			try {
				return new Session(loaded, Query.resolve(target), nick, password, key());
			} catch (UnknownHostException error) {
				throw new java.io.UncheckedIOException(Words.of("unknown_address", target.getHostString()), error);
			}
		}).whenCompleteAsync((created, error) -> {
			if (error != null) {
				LOG.error("Cannot open {}", address, error);
				fail(parent, (error.getCause() != null ? error.getCause() : error).getMessage());
				return;
			}
			end();
			joining = true;
			session = created;
			open(client, parent);
		}, client);
	}

	private static void open(Minecraft client, Screen parent) {
		LevelStorageSource levels = client.getLevelSource();
		if (levels.levelExists(LEVEL)) {
			try (LevelStorageSource.LevelStorageAccess old = levels.createAccess(LEVEL)) {
				old.deleteLevel();
			} catch (IOException error) {
				LOG.warn("Cannot delete the previous session level", error);
			}
		}
		LevelSettings settings = new LevelSettings("SA-MP", GameType.ADVENTURE,
				new LevelSettings.DifficultySettings(Difficulty.PEACEFUL, false, true), true, WorldDataConfiguration.DEFAULT);
		client.createWorldOpenFlows().createFreshLevel(LEVEL, settings, new WorldOptions(0, false, false),
				registries -> registries.lookupOrThrow(Registries.WORLD_PRESET).getOrThrow(PRESET).value().createWorldDimensions(), parent);
	}

	public static void fail(Screen parent, String reason) {
		joining = false;
		Minecraft client = Minecraft.getInstance();
		client.gui.setScreen(new AlertScreen(() -> client.gui.setScreen(parent), Component.literal("SA-MP"), Component.literal(reason)));
	}

	// ---------- settings ----------

	private static Properties settings() {
		Properties result = new Properties();
		if (Files.isRegularFile(CONFIG)) {
			try (var in = Files.newBufferedReader(CONFIG)) {
				result.load(in);
			} catch (IOException error) {
				LOG.warn("Cannot read {}", CONFIG, error);
			}
		}
		return result;
	}

	public static String setting(String name, String other) {
		return settings().getProperty(name, other);
	}

	public static void store(String name, String value) {
		Properties settings = settings();
		settings.setProperty(name, value);
		try (var out = Files.newBufferedWriter(CONFIG)) {
			settings.store(out, null);
		} catch (IOException error) {
			LOG.warn("Cannot write {}", CONFIG, error);
		}
	}

	/** The nickname used on this server before, or on any other. */
	public static String nick(String address) {
		Properties settings = settings();
		return settings.getProperty(NICK + address, settings.getProperty(NICK + "last", ""));
	}

	/** The configured folder, or the one registered by the SA-MP installer. */
	private static @Nullable Path gamePath() {
		String configured = settings().getProperty("gta");
		if (configured != null) {
			Path path = Path.of(configured);
			return Files.isRegularFile(path.resolve("models/gta3.img")) ? path : null;
		}
		try {
			Process query = new ProcessBuilder("reg", "query", "HKCU\\Software\\SAMP", "/v", "gta_sa_exe").redirectErrorStream(true).start();
			for (String line : new String(query.getInputStream().readAllBytes(), Charset.forName("IBM866")).lines().toList()) {
				int at = line.indexOf("REG_SZ");
				if (at >= 0) {
					Path path = Path.of(line.substring(at + 6).strip()).getParent();
					if (path != null && Files.isRegularFile(path.resolve("models/gta3.img"))) {
						return path;
					}
				}
			}
		} catch (IOException error) {
			LOG.debug("No registry", error);
		}
		return null;
	}

	/** Random installation id the protocol requires; stays the same between launches. */
	private static String key() {
		String key = settings().getProperty("id");
		if (key == null) {
			byte[] random = new byte[20];
			new SecureRandom().nextBytes(random);
			key = Identity.key(random);
			store("id", key);
		}
		return key;
	}
}
