package run.samp.client.sound;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

import com.mojang.blaze3d.audio.SoundBuffer;

import net.minecraft.resources.Identifier;

import org.jspecify.annotations.Nullable;

import run.samp.client.Samp;
import run.samp.gta.audio.SoundBanks;

/** Samples of the installed game that are played again and again; each is read once, on another thread. */
public final class Samples {
	private static final Map<Long, CompletableFuture<Optional<SoundBanks.Sample>>> read = new ConcurrentHashMap<>();
	private static volatile @Nullable SoundBanks banks;

	private Samples() {
	}

	static void open(Path root) {
		if (banks == null) {
			banks = new SoundBanks(root);
		}
	}

	/** Null until the sample is in memory, and for good when the game has none. */
	static SoundBanks.@Nullable Sample get(int bank, int index) {
		return future(bank, index).getNow(Optional.empty()).orElse(null);
	}

	private static CompletableFuture<Optional<SoundBanks.Sample>> future(int bank, int index) {
		return read.computeIfAbsent((long) bank << 32 | index, key -> CompletableFuture.supplyAsync(() -> {
			SoundBanks from = banks;
			try {
				return Optional.ofNullable(from == null ? null : from.sample(bank, index));
			} catch (IOException | RuntimeException error) {
				Samp.LOG.warn("No sample {} in bank {}", index, bank, error);
				return Optional.empty();
			}
		}));
	}

	/** What Minecraft asks for instead of a file of its resource packs; null when the name is not ours. */
	public static @Nullable CompletableFuture<SoundBuffer> buffer(Identifier file) {
		int[] number = Voice.parse(file);
		return number == null ? null : future(number[0], number[1]).thenApply(found -> {
			SoundBanks.Sample sample = found.orElseThrow();
			SoundBuffer buffer = new SoundBuffer(Voice.data(sample), Voice.format(sample));
			((LoopPoint) buffer).sampworld$loop(sample.loop());
			return buffer;
		});
	}
}
