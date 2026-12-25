package run.samp.client.mixin;

import net.minecraft.client.multiplayer.resolver.ServerAddress;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import run.samp.net.query.Query;

@Mixin(ServerAddress.class)
abstract class ServerAddressMixin {
	/** Lets the server editor save samp://host:port. */
	@Inject(method = "isValidAddress", at = @At("HEAD"), cancellable = true)
	private static void sampworld$accept(String address, CallbackInfoReturnable<Boolean> result) {
		if (Query.isSamp(address)) {
			result.setReturnValue(Query.parse(address) != null);
		}
	}
}
