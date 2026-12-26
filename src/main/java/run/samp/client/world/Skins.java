package run.samp.client.world;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

import com.mojang.blaze3d.platform.NativeImage;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.ExternalTextureProvider;
import net.minecraft.client.renderer.texture.TextureResources;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.core.ClientAsset;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;
import net.minecraft.world.entity.player.PlayerModelType;
import net.minecraft.world.entity.player.PlayerSkin;

import org.jspecify.annotations.Nullable;

import run.samp.client.Samp;
import run.samp.gta.skin.Figurine;
import run.samp.gta.skin.SkinBaker;

/** Player skins painted from GTA peds, one texture for every ped seen so far. Used from the render thread only. */
public final class Skins implements AutoCloseable {
	/** Peds of the game without clothes keep the usual Minecraft skin. */
	private static final Set<Integer> UNDRESSED = Set.of(145, 178);

	private static final class Slot {
		private @Nullable PlayerSkin skin;
		private @Nullable TextureResources texture;
	}

	private final CompletableFuture<SkinBaker> baker;
	private final Map<Integer, Slot> slots = new HashMap<>();
	/** Asked for from any thread. */
	private final Map<Integer, Figurine> figurines = new ConcurrentHashMap<>();
	private boolean closed;

	public Skins(Path game) {
		baker = CompletableFuture.supplyAsync(() -> {
			try {
				return new SkinBaker(game);
			} catch (IOException error) {
				throw new UncheckedIOException(error);
			}
		}, Util.backgroundExecutor());
	}

	/** Null until the skin is painted, or when the game has no usable files for it. */
	public @Nullable PlayerSkin get(int id) {
		if (UNDRESSED.contains(id)) {
			return null;
		}
		Slot slot = slots.get(id);
		if (slot == null && !closed) {
			slot = new Slot();
			slots.put(id, slot);
			paint(id, slot);
		}
		return slot == null ? null : slot.skin;
	}

	/** The skin for a portrait: that of Minecraft while there is no better one, and for a negative number. */
	public PlayerSkin portrait(int id) {
		PlayerSkin skin = id < 0 ? null : get(id);
		return skin == null ? DefaultPlayerSkin.getDefaultSkin() : skin;
	}

	/** The figure for a picture; null when the skin has none. Waits for the files, so not for the render thread. */
	public @Nullable Figurine figurine(int id) {
		return UNDRESSED.contains(id) ? null : figurines.computeIfAbsent(id, skin -> {
			try {
				return Figurine.of(baker.join().bake(skin));
			} catch (IOException error) {
				throw new UncheckedIOException(error);
			}
		});
	}

	private void paint(int id, Slot slot) {
		baker.thenApplyAsync(ready -> {
			try {
				return ready.bake(id);
			} catch (IOException error) {
				throw new UncheckedIOException(error);
			}
		}, Util.backgroundExecutor()).thenAcceptAsync(skin -> upload(id, slot, skin), Minecraft.getInstance()).exceptionally(error -> {
			Samp.LOG.warn("Skin {} is not painted", id, error);
			return null;
		});
	}

	private void upload(int id, Slot slot, SkinBaker.Skin skin) {
		if (closed) {
			return;
		}
		Identifier path = path(id);
		try (NativeImage image = new NativeImage(skin.size(), skin.size(), false)) {
			image.getPixelBytes().put(skin.rgba());
			slot.texture = TextureResources.from2dImage(path::toString, image);
		}
		Minecraft.getInstance().getTextureManager().registerProvider(path, new ExternalTextureProvider(slot.texture));
		slot.skin = PlayerSkin.insecure(new ClientAsset.ResourceTexture(path, path), null, null,
				skin.slim() ? PlayerModelType.SLIM : PlayerModelType.WIDE);
	}

	private static Identifier path(int id) {
		return Samp.id("skin/" + id);
	}

	/** Frees the textures; nobody may be drawn with them any more. */
	@Override
	public void close() {
		closed = true;
		slots.forEach((id, slot) -> {
			if (slot.texture != null) {
				Minecraft.getInstance().getTextureManager().release(path(id));
				slot.texture.close();
			}
		});
		slots.clear();
	}
}
