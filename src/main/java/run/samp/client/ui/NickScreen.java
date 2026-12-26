package run.samp.client.ui;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.concurrent.CompletableFuture;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Util;

import org.jspecify.annotations.Nullable;

import run.samp.client.Samp;
import run.samp.net.query.Query;

/** Asks for the SA-MP nickname before joining and remembers it for every server; asks for a password when the server has one. */
public final class NickScreen extends Screen {
	private static final int LIMIT = 24;
	private static final int SHORTEST = 3;
	private static final int LONGEST_PASSWORD = 64;

	private final Screen parent;
	private final String address;
	private @Nullable EditBox input;
	private @Nullable EditBox secret;
	private @Nullable Button join;
	private boolean locked;

	public NickScreen(Screen parent, String address) {
		super(Component.literal(Words.of("nick.title")));
		this.parent = parent;
		this.address = address;
		CompletableFuture.supplyAsync(() -> {
			try {
				InetSocketAddress server = Query.parse(address);
				return server != null && Query.info(Query.resolve(server)).password();
			} catch (IOException silent) {
				return false; // The server will tell by itself when the password is missing.
			}
		}, Util.ioPool()).thenAcceptAsync(this::lock, Minecraft.getInstance());
	}

	private void lock(boolean needed) {
		if (needed && !locked) {
			locked = true;
			if (input != null) {
				rebuildWidgets();
			}
		}
	}

	@Override
	protected void init() {
		String nick = input == null ? Samp.nick(address) : input.getValue();
		String word = secret == null ? "" : secret.getValue();
		int middle = height / 2;
		int below = locked ? 28 : 0;
		join = addRenderableWidget(Button.builder(Component.literal(Words.of("nick.join")), b -> join()).bounds(width / 2 - 104, middle + 24 + below, 100, 20).build());
		addRenderableWidget(Button.builder(Component.literal(Words.of("edit.cancel")), b -> onClose()).bounds(width / 2 + 4, middle + 24 + below, 100, 20).build());
		input = new EditBox(font, width / 2 - 104, middle - 10, 208, 20, title);
		input.setMaxLength(LIMIT);
		input.setHint(Component.literal(Words.of("nick.hint")));
		input.setResponder(text -> join.active = valid(text));
		input.setValue(nick);
		join.active = valid(nick);
		addRenderableWidget(input);
		if (locked) {
			secret = new EditBox(font, width / 2 - 104, middle + 18, 208, 20, Component.literal(Words.of("nick.password")));
			secret.setMaxLength(LONGEST_PASSWORD);
			secret.setHint(Component.literal(Words.of("nick.password")));
			secret.addFormatter((text, from) -> FormattedCharSequence.forward("*".repeat(text.length()), Style.EMPTY));
			secret.setValue(word);
			addRenderableWidget(secret);
		}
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

	/** The same with the password; used by the client test. */
	public void enter(String nick, String password) {
		fill(nick, password);
		join();
	}

	/** Only types; used by the client test. */
	public void fill(String nick, String password) {
		input.setValue(nick);
		secret.setValue(password);
	}

	/** Whether the server has said that it wants a password. */
	public boolean locked() {
		return locked;
	}

	private void join() {
		String nick = input.getValue();
		if (valid(nick)) {
			Samp.connect(parent, address, nick, secret == null ? "" : secret.getValue());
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
	public void extractBackground(GuiGraphicsExtractor graphics) {
		super.extractBackground(graphics);
		Look.panel(graphics, width / 2 - 114, height / 2 - 48, 228, locked ? 130 : 102);
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics) {
		super.extractRenderState(graphics);
		graphics.text(font, title, width / 2 - 104, height / 2 - 40, Look.TITLE, false);
		graphics.text(font, font.plainSubstrByWidth(address, 208), width / 2 - 104, height / 2 - 26, Look.TITLE, false);
	}
}
