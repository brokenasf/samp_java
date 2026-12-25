package run.samp.client.ui;

import com.mojang.blaze3d.platform.InputConstants;

import net.minecraft.client.gui.components.Button;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;

import run.samp.client.session.Session;

/** Class selection before the spawn; the textdraws of the server stay clickable. */
public final class ClassScreen extends SelectScreen {
	private final Session session;

	ClassScreen(Session session, Overlay overlay) {
		super(overlay, Words.of("class.title"));
		this.session = session;
	}

	@Override
	protected void init() {
		button("<", -90, 30, () -> turn(-1));
		button(Words.of("class.spawn"), -55, 110, session::requestSpawn);
		button(">", 60, 30, () -> turn(1));
	}

	private void button(String text, int x, int size, Runnable action) {
		addRenderableWidget(Button.builder(Component.literal(text), b -> action.run()).bounds(width / 2 + x, height - 40, size, 20).build());
	}

	private void turn(int step) {
		session.requestClass(session.selectedClass() + step);
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (event.key() == InputConstants.KEY_RETURN || event.key() == InputConstants.KEY_NUMPADENTER) {
			session.requestSpawn();
			return true;
		}
		if (event.isLeft() || event.isRight()) {
			turn(event.isLeft() ? -1 : 1);
			return true;
		}
		return super.keyPressed(event);
	}
}
