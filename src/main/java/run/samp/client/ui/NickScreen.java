package run.samp.client.ui;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;

import org.jspecify.annotations.Nullable;

import run.samp.client.Samp;

/** Asks for the SA-MP nickname before joining; remembers it for every server. */
public final class NickScreen extends Screen {
	private static final int LIMIT = 24;
	private static final int SHORTEST = 3;

	private final Screen parent;
	private final String address;
	private @Nullable EditBox input;
	private @Nullable Button join;

	public NickScreen(Screen parent, String address) {
		super(Component.literal(Words.of("nick.title")));
		this.parent = parent;
		this.address = address;
	}

	@Override
	protected void init() {
		String nick = input == null ? Samp.nick(address) : input.getValue();
		int middle = height / 2;
		join = addRenderableWidget(Button.builder(Component.literal(Words.of("nick.join")), b -> join()).bounds(width / 2 - 104, middle + 24, 100, 20).build());
		addRenderableWidget(Button.builder(Component.literal(Words.of("edit.cancel")), b -> onClose()).bounds(width / 2 + 4, middle + 24, 100, 20).build());
		input = new EditBox(font, width / 2 - 104, middle - 10, 208, 20, title);
		input.setMaxLength(LIMIT);
		input.setHint(Component.literal(Words.of("nick.hint")));
		input.setResponder(text -> join.active = valid(text));
		input.setValue(nick);
		join.active = valid(nick);
		addRenderableWidget(input);
		setInitialFocus(input);
	}

	/** Characters the original client allows. */
	private static boolean valid(String nick) {
		return nick.length() >= SHORTEST && nick.matches("[0-9A-Za-z_\\[\\]$=@().]+");
	}

	/** Fills the field; used by the client test. */
	public void enter(String nick) {
		input.setValue(nick);
		join();
	}

	private void join() {
		String nick = input.getValue();
		if (valid(nick)) {
			Samp.connect(parent, address, nick);
		}
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (event.isConfirmation()) {
			join();
			return true;
		}
		return super.keyPressed(event);
	}

	@Override
	public void onClose() {
		minecraft.gui.setScreen(parent);
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics) {
		super.extractRenderState(graphics);
		graphics.centeredText(font, title, width / 2, height / 2 - 44, -1);
		graphics.centeredText(font, address, width / 2, height / 2 - 28, 0xFFA0A0A0);
	}
}
