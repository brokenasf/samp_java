package run.samp.client.world.people;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceKey;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.level.block.sounds.BlockSoundSet;
import net.minecraft.world.level.block.sounds.BlockSoundSets;

import org.jspecify.annotations.Nullable;

import run.samp.client.sound.Sliders;
import run.samp.client.world.Physics;
import run.samp.gta.map.GtaMap;

/**
 * The steps, landings and strokes of the peds with the sounds of Minecraft. There are no blocks to ask, so the surface of the game under
 * the feet names the block that sounds most like it.
 */
public final class Footsteps {
	/** The way of the legs, as the model of Minecraft counts it, from one touch of the ground to the next. */
	private static final float STRIDE = (float) (Math.PI / 0.6662);
	/** Sounds of this volume are not heard from farther away in Minecraft. */
	private static final double HEARD = 16;
	/** Sounds of other players in one tick; a crowd would take all the channels of the sound engine. */
	private static final int CROWD = 3;
	private static final double WET = 0.1;
	/** Volumes and the pitch of Minecraft. */
	private static final float STEP = 0.15f;
	private static final float FALL = 0.5f;
	private static final float FALL_PITCH = 0.75f;
	private static final float STROKE = 0.1f;
	private static final float SPLASH = 0.3f;

	/** Names of data/surfinfo.dat; the first match counts, and what is left sounds like stone. */
	private record Kind(Pattern names, ResourceKey<BlockSoundSet> sounds) {
		Kind(String names, ResourceKey<BlockSoundSet> sounds) {
			this(Pattern.compile(names), sounds);
		}
	}

	private static final List<Kind> KINDS = List.of(
			new Kind("concrete|plastic|^rock", BlockSoundSets.STONE),
			new Kind("grass|meadow|vegetation|flower|hedge|bushy|corn|hay|woodland|wooddense|forr?est|mountain|riveredge|cactus", BlockSoundSets.GRASS),
			new Kind("carpet|cloth|cardboard|bin_bag|^ped$|gore", BlockSoundSets.WOOL),
			new Kind("mud_wet|marsh", BlockSoundSets.MUD),
			new Kind("glass", BlockSoundSets.GLASS),
			new Kind("metal|scaffold|lamp_post|girder|hydrant|container|vendor|^car|garage_door", BlockSoundSets.METAL),
			new Kind("wood|floorboard|bedroomfloor|livingrmfloor|desk|shelf|table|^door$|jetty", BlockSoundSets.WOOD),
			new Kind("sand|desert", BlockSoundSets.SAND),
			new Kind("gravel|dirt|mud|rubble|railtrack|waste|dump|junkyard|buildingsite|riverbed|roadside|underwater", BlockSoundSets.GRAVEL));

	/** What one ped did at the last tick. */
	public static final class Trace {
		private @Nullable Gait gait;
		private int stride;
	}

	private final Physics physics;
	private final List<ResourceKey<BlockSoundSet>> grounds = new ArrayList<>();
	private int crowd;

	public Footsteps(GtaMap map, Physics physics) {
		this.physics = physics;
		for (String name : map.surfaces) {
			grounds.add(KINDS.stream().filter(kind -> kind.names.matcher(name).find()).findFirst().map(Kind::sounds).orElse(BlockSoundSets.STONE));
		}
	}

	/** Before the peds of a tick. */
	public void begin() {
		crowd = 0;
	}

	/** One tick of a ped; no gait means that its feet do nothing, as on a seat or in a clip of the whole body. */
	public void tick(AbstractClientPlayer body, @Nullable Gait gait, Trace trace) {
		Gait before = trace.gait;
		int stride = (int) (body.walkAnimation.position() / STRIDE);
		boolean touch = stride != trace.stride;
		trace.gait = gait;
		trace.stride = stride;
		if (gait == null || before == null) {
			return;
		}
		if (flies(before) && !flies(gait) && gait != Gait.HOVER) {
			if (gait.swimming()) {
				play(body, SoundEvents.PLAYER_SPLASH, SPLASH, 1);
			} else {
				land(body, before == Gait.FALL, gait == Gait.COLLAPSE);
			}
		} else if (touch && gait.swimming() && gait != Gait.TREAD) {
			play(body, SoundEvents.PLAYER_SWIM, STROKE, 1);
		} else if (touch && (gait == Gait.WALK || gait == Gait.RUN || gait == Gait.SPRINT)) {
			step(body);
		}
	}

	private static boolean flies(Gait gait) {
		return gait == Gait.LAUNCH || gait == Gait.GLIDE || gait == Gait.DROP || gait == Gait.FALL;
	}

	private void step(AbstractClientPlayer body) {
		if (physics.water(body.getX(), body.getZ()) - body.getY() > WET) {
			play(body, SoundEvents.PLAYER_SWIM, STEP, 1);
			return;
		}
		BlockSoundSet sounds = ground(body);
		if (sounds != null) {
			sounds.stepSound().ifPresent(sound -> play(body, sound.value(), sounds.volume() * STEP, sounds.pitch()));
		}
	}

	private void land(AbstractClientPlayer body, boolean hard, boolean broken) {
		BlockSoundSet sounds = hard ? ground(body) : null;
		if (sounds == null) {
			step(body);
			return;
		}
		if (body != Minecraft.getInstance().player) {
			// Minecraft lets only the own player hurt itself, and knows no ground for it.
			play(body, broken ? SoundEvents.PLAYER_BIG_FALL : SoundEvents.PLAYER_SMALL_FALL, 1, 1);
		}
		sounds.fallSound().ifPresent(sound -> play(body, sound.value(), sounds.volume() * FALL, sounds.pitch() * FALL_PITCH));
	}

	/** Null when nothing is under the feet. */
	private @Nullable BlockSoundSet ground(AbstractClientPlayer body) {
		int surface = physics.surface(body.getX(), body.getZ(), body.getY());
		if (surface < 0) {
			return null;
		}
		ResourceKey<BlockSoundSet> key = surface < grounds.size() ? grounds.get(surface) : BlockSoundSets.STONE;
		return body.level().registryAccess().get(key).map(Holder::value).orElse(null);
	}

	private void play(AbstractClientPlayer body, SoundEvent sound, float volume, float pitch) {
		Minecraft client = Minecraft.getInstance();
		if (body != client.player && (body.position().distanceToSqr(client.gameRenderer.mainCamera().position()) > HEARD * HEARD || crowd++ >= CROWD)) {
			return;
		}
		((ClientLevel) body.level()).playLocalSound(body.getX(), body.getY(), body.getZ(), sound, Sliders.PEOPLE, volume, pitch, false);
	}
}
