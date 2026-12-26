package run.samp.client.sound;

import java.nio.ByteBuffer;
import java.util.concurrent.CompletableFuture;

import javax.sound.sampled.AudioFormat;

import net.fabricmc.fabric.api.client.sound.v1.FabricSoundInstance;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.AudioStream;
import net.minecraft.client.sounds.SoundBufferLibrary;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.client.sounds.WeighedSoundEvents;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.valueproviders.ConstantFloat;
import net.minecraft.world.phys.Vec3;

import org.lwjgl.BufferUtils;

import run.samp.client.Samp;
import run.samp.gta.audio.SoundBanks;

/**
 * One sample of the game at a place that moves. Its loudness and speed are set from outside in every tick, distance included, by the
 * rules of the game. A sample lies in the sound memory once for all who play it: Minecraft has few channels for streams, so only a
 * sample that goes on from its middle takes one.
 */
final class Voice extends AbstractTickableSoundInstance implements FabricSoundInstance {
	/** Quieter is not heard at all. */
	static final float SILENT = -60;
	private static final String FOLDER = "sfx/";

	final int bank;
	final int index;
	private final SoundBanks.Sample sample;
	private boolean ending;

	/** Without a place the sound is around the listener. */
	Voice(int bank, int index, SoundBanks.Sample sample, boolean around) {
		super(SoundEvent.createVariableRangeEvent(Samp.id("sfx")), SoundSource.PLAYERS, SoundInstance.createUnseededRandom());
		this.bank = bank;
		this.index = index;
		this.sample = sample;
		looping = sample.loop() == 0;
		attenuation = Attenuation.NONE;
		relative = around;
		volume = 0;
	}

	/** decibels: on the scale of the game, with the distance; the room the sample leaves over itself is taken away here. */
	void set(Vec3 at, float decibels, float speed) {
		if (!relative) {
			x = at.x;
			y = at.y;
			z = at.z;
		}
		float loud = decibels - sample.headroom();
		volume = loud < SILENT ? 0 : (float) Math.min(1, Math.pow(10, loud / 20));
		pitch = speed;
	}

	/** Length at the speed of 1. */
	float seconds() {
		return sample.points().length / (float) sample.rate();
	}

	void start() {
		Minecraft.getInstance().getSoundManager().play(this);
	}

	/** Goes silent now and stops at the next tick, so that nothing clicks. */
	void end() {
		ending = true;
	}

	boolean playing() {
		return !ending && !isStopped() && Minecraft.getInstance().getSoundManager().isActive(this);
	}

	@Override
	public void tick() {
		if (ending && volume == 0) {
			stop();
		} else if (ending) {
			volume = 0;
		}
	}

	@Override
	public boolean canStartSilent() {
		return true;
	}

	@Override
	public boolean resolveAndSelectSound(SoundManager manager) {
		soundEvent = new WeighedSoundEvents(null);
		sound = new Sound(Samp.id(FOLDER + bank + "/" + index), ConstantFloat.of(1), ConstantFloat.of(1), 1, Sound.Type.FILE, sample.loop() > 0, false, 16);
		return true;
	}

	/** The sample behind a file name made above, or null when the name is of another kind. */
	static int[] parse(Identifier file) {
		String path = file.getPath();
		int from = path.indexOf(FOLDER);
		if (!file.getNamespace().equals(Samp.id("").getNamespace()) || from < 0) {
			return null;
		}
		String[] numbers = path.substring(from + FOLDER.length(), path.lastIndexOf('.')).split("/");
		return new int[] {Integer.parseInt(numbers[0]), Integer.parseInt(numbers[1])};
	}

	@Override
	public CompletableFuture<AudioStream> getAudioStream(SoundBufferLibrary loader, Identifier id, boolean looping) {
		return CompletableFuture.completedFuture(new Endless(sample));
	}

	static AudioFormat format(SoundBanks.Sample sample) {
		return new AudioFormat(sample.rate(), 16, 1, true, false);
	}

	static ByteBuffer data(SoundBanks.Sample sample) {
		ByteBuffer out = BufferUtils.createByteBuffer(sample.points().length * 2);
		out.asShortBuffer().put(sample.points());
		return out;
	}

	/** Begins at the beginning and goes round from the loop point. */
	private static final class Endless implements AudioStream {
		private final SoundBanks.Sample sample;
		private int at;

		Endless(SoundBanks.Sample sample) {
			this.sample = sample;
		}

		@Override
		public AudioFormat getFormat() {
			return format(sample);
		}

		@Override
		public ByteBuffer read(int expected) {
			ByteBuffer out = BufferUtils.createByteBuffer(expected & ~1);
			while (out.hasRemaining()) {
				out.putShort(sample.points()[at]);
				at = at + 1 < sample.points().length ? at + 1 : sample.loop();
			}
			return out.flip();
		}

		@Override
		public void close() {
			// Nothing to release.
		}
	}
}
