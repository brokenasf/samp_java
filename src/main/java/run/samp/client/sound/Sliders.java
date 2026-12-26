package run.samp.client.sound;

import net.minecraft.sounds.SoundSource;

/**
 * Which volume slider of Minecraft rules which sounds. A server has no blocks, creatures or weather of Minecraft, so their sliders are free;
 * the language files of the mod name them in the settings.
 */
public final class Sliders {
	public static final SoundSource VEHICLES = SoundSource.BLOCKS;
	public static final SoundSource WEAPONS = SoundSource.HOSTILE;
	public static final SoundSource WIND = SoundSource.WEATHER;
	public static final SoundSource PEOPLE = SoundSource.PLAYERS;
	/** Effects that the server plays. */
	public static final SoundSource EFFECTS = SoundSource.AMBIENT;
	/** Music and radio of the server. */
	public static final SoundSource RADIO = SoundSource.RECORDS;
	public static final SoundSource SPEECH = SoundSource.VOICE;
	public static final SoundSource MENU = SoundSource.MUSIC;

	private Sliders() {
	}
}
