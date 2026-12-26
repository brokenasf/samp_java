package run.samp.client.sound;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;
import java.util.function.Supplier;

import net.fabricmc.fabric.api.client.sound.v1.FabricSoundInstance;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.AudioStream;
import net.minecraft.client.sounds.JOrbisAudioStream;
import net.minecraft.client.sounds.LoopingAudioStream;
import net.minecraft.client.sounds.SoundBufferLibrary;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.client.sounds.WeighedSoundEvents;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.valueproviders.ConstantFloat;
import net.minecraft.world.phys.Vec3;

import org.jspecify.annotations.Nullable;

import run.samp.client.Samp;
import run.samp.client.ui.Words;
import run.samp.gta.audio.SoundBanks;
import run.samp.net.raknet.Bits;

/** Sounds the server asks for: effects and music of the installed game, and music from the web. */
public final class Sounds {
	private static final int SOUND = 16;
	private static final int STREAM = 41;
	private static final int STREAM_END = 42;
	/** Ranges of the numbers in CAudio::Play. */
	private static final int EFFECTS = 1000;
	private static final int SPEECH = 2000;
	private static final int SPEECH_BANK = 147;
	private static final int SPEECH_SAMPLES = 200;
	/** Music that is started by a number among the effects, and the numbers that end it; gta_sa.exe 0x4ECCF0. */
	private static final Map<Integer, Integer> MUSIC = Map.of(1062, 153, 1068, 150, 1076, 141, 1097, 145, 1142, 160, 1181, 172, 1183, 149, 1185, 142,
			1187, 161);
	private static final List<Integer> MUSIC_ENDS = List.of(1063, 1069, 1077, 1098, 1143, 1182, 1184, 1186, 1188);
	private static final int REACH = 40;

	/** A row of samp/sounds.txt. */
	private record Effect(int bank, float volume, float speed, float reach, int[] samples, boolean any) {
	}

	private final SoundBanks banks;
	private final Consumer<String> chat;
	private final Map<Integer, Effect> effects = new HashMap<>();
	private @Nullable Playing music;
	private @Nullable Playing speech;
	private @Nullable Playing stream;

	public Sounds(Path root, Consumer<String> chat) throws IOException {
		banks = new SoundBanks(root);
		this.chat = chat;
		try (InputStream in = Sounds.class.getResourceAsStream("/samp/sounds.txt")) {
			for (String line : new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\n")) {
				if (line.isBlank() || line.startsWith("#")) {
					continue;
				}
				String[] w = line.strip().split(" ");
				boolean any = w[5].contains("-");
				int[] samples = new int[any ? 2 : w.length - 5];
				for (int i = 0; i < samples.length; i++) {
					samples[i] = Integer.parseInt(any ? w[5].split("-")[i] : w[5 + i]);
				}
				effects.put(Integer.parseInt(w[0]), new Effect(Integer.parseInt(w[1]), (float) Math.pow(10, Float.parseFloat(w[2]) / 20),
						Float.parseFloat(w[3]), Float.parseFloat(w[4]), samples, any));
			}
		}
	}

	/** False when the message belongs to someone else. */
	public boolean handle(int id, Bits in) {
		switch (id) {
			case SOUND -> play(in.u32(), in.vector());
			case STREAM -> {
				String url = in.string8();
				float[] at = in.vector();
				float radius = in.real();
				stream(url, in.u8() != 0 ? new Vec3(at[0], at[2], -at[1]) : null, radius);
			}
			case STREAM_END -> stream = end(stream);
			default -> {
				return false;
			}
		}
		return true;
	}

	/** A sound of the game that is heard everywhere. */
	public void play(int number) {
		play(number, new float[3]);
	}

	/** The same at a place. */
	public void near(int number, Vec3 place) {
		play(number, new float[] {(float) place.x, (float) -place.z, (float) place.y});
	}

	/** CAudio::Play: music below 1000, effects of the engine below 2000, then the samples of the missions. */
	private void play(int number, float[] at) {
		Vec3 place = at[0] == 0 && at[1] == 0 && at[2] == 0 ? null : new Vec3(at[0], at[2], -at[1]);
		if (number == 0) {
			speech = end(speech);
			music = end(music);
		} else if (number < 0 || number == 1) {
			return;
		} else if (number < EFFECTS) {
			track(number);
		} else if (number >= SPEECH) {
			speech = end(speech);
			int sample = number - SPEECH;
			speech = start(new Playing(place, REACH, 1, Sliders.SPEECH,
					() -> CompletableFuture.supplyAsync(() -> mix(SPEECH_BANK + sample / SPEECH_SAMPLES, 1, sample % SPEECH_SAMPLES))));
		} else if (MUSIC.containsKey(number)) {
			track(MUSIC.get(number));
		} else if (MUSIC_ENDS.contains(number)) {
			music = end(music);
		} else {
			Effect effect = effects.get(number);
			if (effect != null) {
				int[] samples = effect.any ? new int[] {ThreadLocalRandom.current().nextInt(effect.samples[0], effect.samples[1] + 1)} : effect.samples;
				start(new Playing(effect.reach == 0 ? null : place, REACH * effect.reach, Math.min(1, effect.volume), Sliders.EFFECTS,
						() -> CompletableFuture.supplyAsync(() -> mix(effect.bank, effect.speed, samples))));
			}
		}
	}

	private void track(int number) {
		music = end(music);
		music = start(new Playing(null, 0, 1, Sliders.RADIO, () -> CompletableFuture.supplyAsync(() -> looped(banks, number))));
	}

	/** A track of the game that begins again at its end. */
	static AudioStream looped(SoundBanks banks, int number) {
		try {
			InputStream ogg = banks.track(number);
			if (ogg == null) {
				throw new IOException("The game has no track " + number);
			}
			return new LoopingAudioStream(JOrbisAudioStream::new, ogg);
		} catch (IOException error) {
			throw new java.io.UncheckedIOException(error);
		}
	}

	private void stream(String url, @Nullable Vec3 at, float radius) {
		stream = end(stream);
		if (url.isBlank()) {
			return;
		}
		chat.accept("Audio stream: " + url);
		Playing playing = new Playing(at, radius, 1, Sliders.RADIO, () -> WebStream.open(url).whenComplete((music, error) -> {
			if (error != null) {
				Samp.LOG.warn("Cannot play {}", url, error);
				Minecraft.getInstance().execute(() -> chat.accept(Words.of("stream_failed", url)));
			}
		}));
		playing.fades = at != null;
		stream = start(playing);
	}

	/** Samples of a bank played at once, at the rate of the first. */
	private AudioStream mix(int bank, float speed, int... numbers) {
		try {
			List<SoundBanks.Sample> samples = new ArrayList<>();
			int length = 0;
			for (int number : numbers) {
				SoundBanks.Sample sample = banks.sample(bank, number);
				if (sample == null) {
					throw new IOException("Bank " + bank + " has no sample " + number);
				}
				samples.add(sample);
				length = Math.max(length, sample.points().length);
			}
			ByteBuffer out = ByteBuffer.allocate(length * 2).order(ByteOrder.LITTLE_ENDIAN);
			for (int i = 0; i < length; i++) {
				int sum = 0;
				for (SoundBanks.Sample sample : samples) {
					sum += i < sample.points().length ? sample.points()[i] : 0;
				}
				out.putShort((short) Math.clamp(sum, Short.MIN_VALUE, Short.MAX_VALUE));
			}
			return new Pcm(out.array(), Math.round(samples.getFirst().rate() * speed), 1);
		} catch (IOException error) {
			throw new java.io.UncheckedIOException(error);
		}
	}

	private static Playing start(Playing sound) {
		Minecraft.getInstance().getSoundManager().play(sound);
		return sound;
	}

	private static @Nullable Playing end(@Nullable Playing sound) {
		if (sound != null) {
			Minecraft.getInstance().getSoundManager().stop(sound);
		}
		return null;
	}

	/** How many of the long sounds, music, speech and the stream from the web, are heard now. */
	public int playing() {
		int count = 0;
		for (Playing sound : new Playing[] {music, speech, stream}) {
			count += sound != null && Minecraft.getInstance().getSoundManager().isActive(sound) ? 1 : 0;
		}
		return count;
	}

	/** Ends all music when the server is left or the game mode restarts. */
	public void clear() {
		music = end(music);
		speech = end(speech);
		stream = end(stream);
	}

	/** One sound; without a place it is heard everywhere. */
	static class Playing extends AbstractTickableSoundInstance implements FabricSoundInstance {
		private final Supplier<CompletableFuture<AudioStream>> source;
		private final @Nullable Vec3 at;
		private final float reach;
		/** Music from the web fades evenly to nothing at its radius, as in CAudioStream::Worker. */
		private boolean fades;

		Playing(@Nullable Vec3 at, float reach, float volume, SoundSource category, Supplier<CompletableFuture<AudioStream>> source) {
			super(SoundEvent.createVariableRangeEvent(Samp.id("server")), category, SoundInstance.createUnseededRandom());
			this.source = source;
			this.at = at;
			this.reach = reach;
			this.volume = volume;
			if (at == null) {
				relative = true;
				attenuation = Attenuation.NONE;
			} else {
				x = at.x;
				y = at.y;
				z = at.z;
			}
		}

		@Override
		public void tick() {
			if (fades && at != null && Minecraft.getInstance().player != null) {
				volume = Math.max(0, 1 - (float) Minecraft.getInstance().player.position().distanceTo(at) / reach);
			}
		}

		@Override
		public boolean canStartSilent() {
			return true;
		}

		@Override
		public boolean resolveAndSelectSound(SoundManager manager) {
			if (fades) {
				relative = true;
				attenuation = Attenuation.NONE;
				x = 0;
				y = 0;
				z = 0;
				tick();
			}
			soundEvent = new WeighedSoundEvents(null);
			sound = new Sound(FabricSoundInstance.EMPTY_SOUND, ConstantFloat.of(1), ConstantFloat.of(1), 1, Sound.Type.FILE, true, false,
					Math.max(1, Math.round(reach)));
			return true;
		}

		@Override
		public CompletableFuture<AudioStream> getAudioStream(SoundBufferLibrary loader, Identifier id, boolean looping) {
			return source.get();
		}
	}
}
