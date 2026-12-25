package run.samp.client.world.combat;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import javax.sound.sampled.AudioFormat;

import net.fabricmc.fabric.api.client.sound.v1.FabricSoundInstance;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractSoundInstance;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.AudioStream;
import net.minecraft.client.sounds.SoundBufferLibrary;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.client.sounds.WeighedSoundEvents;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.valueproviders.ConstantFloat;
import net.minecraft.world.phys.Vec3;

import org.lwjgl.BufferUtils;
import org.jspecify.annotations.Nullable;

import run.samp.client.Samp;

/** Shots of the installed game: 16-bit samples of the weapon bank in audio/SFX/GENRL. */
final class Noises {
	private static final int BANK = 143;
	private static final int LOOKUP_ENTRY = 12;
	private static final int HEADER = 0x12C4;
	private static final int RATE = 22_050;
	private static final int DISTANCE = 90;
	private static final float TAIL = 0.5f;
	/** The report and the echo of a weapon, by its number. */
	private static final Map<Integer, int[]> SHOTS = Map.ofEntries(Map.entry(22, new int[] {52, 6, 8}), Map.entry(23, new int[] {76, 24}),
			Map.entry(24, new int[] {52, 6, 8}), Map.entry(25, new int[] {73, 21, 23}), Map.entry(26, new int[] {73, 21, 23}),
			Map.entry(27, new int[] {73, 21, 23}), Map.entry(28, new int[] {29, 0, 2}), Map.entry(29, new int[] {29, 17, 2}),
			Map.entry(30, new int[] {33, 3, 5}), Map.entry(31, new int[] {33, 3, 5}), Map.entry(32, new int[] {29, 0, 2}),
			Map.entry(33, new int[] {52, 26, 23}), Map.entry(34, new int[] {52, 26, 23}), Map.entry(38, new int[] {29, 0, 2}));

	private final Path root;
	private final Map<Integer, float[]> samples = new HashMap<>();
	private final Map<Integer, byte[]> mixed = new HashMap<>();
	private boolean broken;

	Noises(Path root) {
		this.root = root;
	}

	void shot(int weapon, Vec3 at) {
		byte[] sound = broken ? null : mixed.computeIfAbsent(weapon, this::mix);
		if (sound != null) {
			Minecraft.getInstance().getSoundManager().play(new Shot(at, sound));
		}
	}

	private byte @Nullable [] mix(int weapon) {
		int[] parts = SHOTS.get(weapon);
		if (parts == null) {
			return null;
		}
		try {
			if (samples.isEmpty()) {
				load();
			}
		} catch (IOException | RuntimeException error) {
			broken = true;
			Samp.LOG.warn("Weapon sounds cannot be read", error);
			return null;
		}
		int length = 0;
		for (int part : parts) {
			length = Math.max(length, samples.get(part).length);
		}
		float[] sum = new float[length];
		for (int i = 0; i < parts.length; i++) {
			float[] sample = samples.get(parts[i]);
			float volume = i > 0 && i == parts.length - 1 ? TAIL : 1;
			for (int j = 0; j < sample.length; j++) {
				sum[j] += sample[j] * volume;
			}
		}
		ByteBuffer out = ByteBuffer.allocate(length * 2).order(ByteOrder.LITTLE_ENDIAN);
		for (float value : sum) {
			out.putShort((short) Math.clamp(value * 0.7f, Short.MIN_VALUE, Short.MAX_VALUE));
		}
		return out.array();
	}

	/** Reads the bank and brings every sample to one rate. */
	private void load() throws IOException {
		ByteBuffer lookup = ByteBuffer.wrap(Files.readAllBytes(root.resolve("audio/CONFIG/BankLkup.dat"))).order(ByteOrder.LITTLE_ENDIAN);
		int start = lookup.getInt(BANK * LOOKUP_ENTRY + 4);
		int size = lookup.getInt(BANK * LOOKUP_ENTRY + 8);
		ByteBuffer bank = ByteBuffer.allocate(HEADER + size).order(ByteOrder.LITTLE_ENDIAN);
		try (FileChannel file = FileChannel.open(root.resolve("audio/SFX/GENRL"))) {
			while (bank.hasRemaining() && file.read(bank, start + bank.position()) > 0) {
				// The next part of the bank.
			}
		}
		int count = bank.getShort(0);
		for (int i = 0; i < count; i++) {
			int entry = 4 + i * LOOKUP_ENTRY;
			int from = bank.getInt(entry);
			int to = i + 1 < count ? bank.getInt(entry + LOOKUP_ENTRY) : size;
			double step = Short.toUnsignedInt(bank.getShort(entry + 8)) / (double) RATE;
			int points = (to - from) / 2;
			float[] sample = new float[(int) (points / step)];
			for (int j = 0; j < sample.length; j++) {
				double at = j * step;
				int first = Math.min((int) at, points - 1);
				int second = Math.min(first + 1, points - 1);
				float part = (float) (at - first);
				sample[j] = bank.getShort(HEADER + from + first * 2) * (1 - part) + bank.getShort(HEADER + from + second * 2) * part;
			}
			samples.put(i, sample);
		}
	}

	/** One shot in the world. */
	private static final class Shot extends AbstractSoundInstance implements FabricSoundInstance {
		private final byte[] data;

		Shot(Vec3 at, byte[] data) {
			super(Samp.id("shot"), SoundSource.PLAYERS, SoundInstance.createUnseededRandom());
			this.data = data;
			x = at.x;
			y = at.y;
			z = at.z;
			pitch = 0.98f + random.nextFloat() * 0.04f;
		}

		@Override
		public boolean resolveAndSelectSound(SoundManager manager) {
			soundEvent = new WeighedSoundEvents(null);
			sound = new Sound(FabricSoundInstance.EMPTY_SOUND, ConstantFloat.of(1), ConstantFloat.of(1), 1, Sound.Type.FILE, true, false, DISTANCE);
			return true;
		}

		@Override
		public CompletableFuture<AudioStream> getAudioStream(SoundBufferLibrary loader, Identifier id, boolean looping) {
			return CompletableFuture.completedFuture(new Samples(data));
		}
	}

	private static final class Samples implements AudioStream {
		private static final AudioFormat FORMAT = new AudioFormat(RATE, 16, 1, true, false);
		private final byte[] data;
		private int position;

		Samples(byte[] data) {
			this.data = data;
		}

		@Override
		public AudioFormat getFormat() {
			return FORMAT;
		}

		@Override
		public ByteBuffer read(int expected) {
			int count = Math.min(expected, data.length - position);
			ByteBuffer out = BufferUtils.createByteBuffer(count).put(data, position, count).flip();
			position += count;
			return out;
		}

		@Override
		public void close() {
			// Nothing to release: the samples stay in memory.
		}
	}
}
