package run.samp.client.sound;

import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;

import net.minecraft.client.Minecraft;
import net.minecraft.client.sounds.AudioStream;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.sounds.Musics;
import net.minecraft.sounds.SoundSource;

import org.jspecify.annotations.Nullable;

import run.samp.client.Samp;
import run.samp.gta.audio.SoundBanks;

/**
 * The theme of San Andreas from the installed game, instead of the menu music of Minecraft, from the first loading on. The game itself
 * plays one of four ten-second pieces of this theme while it loads (event 0x32 at 0x4DEB29, bank 82) and nothing in its menu.
 */
public final class MenuMusic {
	/** The whole theme, in audio/streams/BEATS. */
	private static final int THEME = 176;
	/** The track is recorded far louder than the music of Minecraft. */
	private static final float VOLUME = 0.5f;
	private static final int FADE_TICKS = 20;

	private static volatile @Nullable SoundBanks banks;
	private static @Nullable Theme theme;

	private MenuMusic() {
	}

	/** Without the track the music of Minecraft stays. */
	public static void load(Path root) {
		Thread.ofVirtual().name("GTA theme").start(() -> {
			SoundBanks found = new SoundBanks(root);
			try (AudioStream check = Sounds.looped(found, THEME)) {
				banks = found;
			} catch (IOException | RuntimeException error) {
				Samp.LOG.warn("No theme of the game", error);
			}
		});
	}

	public static boolean ready() {
		return banks != null;
	}

	/** Once in a tick; true when the theme takes the place of the music Minecraft would play now. */
	public static boolean tick(Minecraft client) {
		SoundBanks from = banks;
		if (from == null) {
			return false;
		}
		boolean menu = client.getSituationalMusic() == Musics.MENU;
		boolean wanted = menu && !Samp.joining();
		SoundManager sounds = client.getSoundManager();
		if (theme != null && !sounds.isActive(theme)) {
			theme = null;
		}
		if (theme != null) {
			theme.wanted = wanted;
		} else if (wanted) {
			theme = new Theme(from);
			sounds.play(theme);
		}
		return menu;
	}

	/** Test hook: loudness of the theme before the sliders, zero when it is not played. */
	public static float loudness() {
		return theme != null && Minecraft.getInstance().getSoundManager().isActive(theme) ? theme.getVolume() : 0;
	}

	private static final class Theme extends Sounds.Playing {
		private boolean wanted = true;

		Theme(SoundBanks banks) {
			super(null, 0, VOLUME, SoundSource.MUSIC, () -> CompletableFuture.supplyAsync(() -> Sounds.looped(banks, THEME)));
		}

		@Override
		public void tick() {
			volume = Math.clamp(volume + (wanted ? VOLUME : -VOLUME) / FADE_TICKS, 0, VOLUME);
			if (volume == 0) {
				stop();
			}
		}
	}
}
