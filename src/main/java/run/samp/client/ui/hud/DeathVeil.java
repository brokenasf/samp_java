package run.samp.client.ui.hud;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;

import org.jspecify.annotations.Nullable;

import run.samp.client.ui.Words;
import run.samp.client.world.People;

/** The death screen of Minecraft without its buttons: the server decides about the next life, and the chat stays free. */
public final class DeathVeil {
	/** The colours and rows of the vanilla screen. */
	private static final int TOP = 0x60500000;
	private static final int BOTTOM = 0xA0803030;
	private static final int TITLE = 30;
	private static final int CAUSE = 85;

	private DeathVeil() {
	}

	/** Reason is a weapon or one of the other causes in the numbers of the protocol. */
	public static void draw(GuiGraphicsExtractor graphics, People.@Nullable Person killer, int reason) {
		var font = Minecraft.getInstance().font;
		int width = graphics.guiWidth();
		graphics.fillGradient(0, 0, width, graphics.guiHeight(), TOP, BOTTOM);
		graphics.pose().pushMatrix();
		graphics.pose().scale(2);
		graphics.centeredText(font, Words.of("death"), width / 4, TITLE, -1);
		graphics.pose().popMatrix();
		Component cause = cause(killer, reason);
		if (cause != null) {
			graphics.centeredText(font, cause, width / 2, CAUSE, -1);
		}
	}

	private static @Nullable Component cause(People.@Nullable Person killer, int reason) {
		if (killer == null) {
			return known("sampworld.death." + reason);
		}
		Component name = Component.literal(killer.name).withColor(killer.colour);
		Component weapon = known("sampworld.weapon." + reason);
		return weapon == null ? Component.translatable("sampworld.death.by", name) : Component.translatable("sampworld.death.with", name, weapon);
	}

	private static @Nullable Component known(String key) {
		return Language.getInstance().has(key) ? Component.translatable(key) : null;
	}
}
