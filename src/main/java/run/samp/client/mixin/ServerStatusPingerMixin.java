package run.samp.client.mixin;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.UnknownHostException;
import java.util.List;

import net.minecraft.SharedConstants;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.ServerStatusPinger;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.status.ServerStatus;
import net.minecraft.server.network.EventLoopGroupHolder;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import run.samp.client.ui.Words;
import run.samp.net.query.Query;

@Mixin(ServerStatusPinger.class)
abstract class ServerStatusPingerMixin {
	/** Runs on the pinger thread of the server list. */
	@Inject(method = "pingServer", at = @At("HEAD"), cancellable = true)
	private void sampworld$query(ServerData data, Runnable onSave, Runnable onPong, EventLoopGroupHolder group, CallbackInfo call)
			throws UnknownHostException {
		InetSocketAddress address = Query.parse(data.ip);
		if (address == null) {
			return;
		}
		call.cancel();
		InetSocketAddress server = Query.resolve(address);
		try {
			Query.Info info = Query.info(server);
			data.motd = Component.literal((info.password() ? Words.of("ping.locked") : "") + info.name() + "\n" + info.mode() + " | " + info.language());
			data.players = new ServerStatus.Players(info.capacity(), info.players(), List.of());
			data.status = ServerStatusPinger.formatPlayerCount(info.players(), info.capacity());
			data.version = Component.literal("SA-MP");
			data.protocol = SharedConstants.getCurrentVersion().protocolVersion();
			data.ping = info.ping();
			onPong.run();
		} catch (IOException silent) {
			throw new IllegalStateException("SA-MP server does not answer", silent);
		}
	}
}
