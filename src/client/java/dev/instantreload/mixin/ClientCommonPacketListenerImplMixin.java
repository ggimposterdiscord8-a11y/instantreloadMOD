package dev.instantreload.mixin;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.network.protocol.common.ClientboundResourcePackPushPacket;

import dev.instantreload.InstantReloadMod;
import dev.instantreload.config.InstantReloadConfig;
import dev.instantreload.serverpacks.ServerPackSkipper;
import dev.instantreload.serverpacks.ServerPackTracker;

@Mixin(ClientCommonPacketListenerImpl.class)
public abstract class ClientCommonPacketListenerImplMixin {
	@Shadow
	@Final
	protected Minecraft minecraft;

	@Inject(method = "handleResourcePackPush", at = @At("HEAD"), cancellable = true)
	private void instantreload$onPush(ClientboundResourcePackPushPacket packet, CallbackInfo ci) {
		// Vanilla re-queues packets that arrive off-thread; wait for the main-thread pass.
		if (!this.minecraft.packetProcessor().isSameThread()) {
			return;
		}

		try {
			if (InstantReloadConfig.get().captureServerPacks) {
				ServerPackTracker.record(packet.id(), packet.url(), packet.hash(), packet.required());
			}

			if (ServerPackSkipper.tryHandleLocally((ClientCommonPacketListenerImpl) (Object) this, this.minecraft, packet.id(), packet.hash())) {
				ci.cancel();
			}
		} catch (Throwable t) {
			// Never break joining a server because of us: fall back to vanilla handling.
			InstantReloadMod.LOGGER.warn("Instant Reload could not inspect a server resource pack request", t);
		}
	}
}
