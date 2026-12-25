package run.samp.client.ui;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/** Cursor over the textdraws of the server. */
public class SelectScreen extends Screen {
	private final Overlay overlay;

	SelectScreen(Overlay overlay) {
		this(overlay, Words.of("select.title"));
	}

	SelectScreen(Overlay overlay, String title) {
		super(Component.literal(title));
		this.overlay = overlay;
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		if (super.mouseReleased(event)) {
			return true;
		}
		if (event.isLeftMouse()) {
			overlay.click(event.x(), event.y());
		}
		return event.isLeftMouse();
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (minecraft.options.keyChat.matches(event)) {
			minecraft.gui.openChatScreen(ChatComponent.ChatMethod.MESSAGE);
			return true;
		}
		if (minecraft.options.keyCommand.matches(event)) {
			minecraft.gui.openChatScreen(ChatComponent.ChatMethod.COMMAND);
			return true;
		}
		return super.keyPressed(event);
	}

	@Override
	public void onClose() {
		overlay.escape();
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics) {
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
