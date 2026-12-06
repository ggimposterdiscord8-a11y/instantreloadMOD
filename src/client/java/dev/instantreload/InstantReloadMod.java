package dev.instantreload;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.LoadingOverlay;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.protocol.common.ClientboundResourcePackPushPacket;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientConfigurationConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;

import dev.instantreload.command.InstantReloadCommand;
import dev.instantreload.config.InstantReloadConfig;
import dev.instantreload.reload.FastOverlay;
import dev.instantreload.reload.SmartReload;
import dev.instantreload.serverpacks.LocalPackIndex;
import dev.instantreload.serverpacks.ServerPackHarvester;
import dev.instantreload.serverpacks.ServerPackTracker;

public final class InstantReloadMod implements ClientModInitializer {
	public static final String MOD_ID = "instantreload";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	private static final ExecutorService HARVEST_THREAD = Executors.newSingleThreadExecutor(runnable -> {
		Thread thread = new Thread(runnable, "InstantReload-Harvest");
		thread.setDaemon(true);
		return thread;
	});

	@Override
	public void onInitializeClient() {
		InstantReloadConfig config = InstantReloadConfig.load(FabricLoader.getInstance().getConfigDir());
		Path gameDir = FabricLoader.getInstance().getGameDir();
		Path packsDir = gameDir.resolve("resourcepacks");
		Path stagingDir = gameDir.resolve("server_downloaded_packs");

		SmartReload.init(packsDir);

		LocalPackIndex index = new LocalPackIndex(packsDir, stagingDir, FabricLoader.getInstance().getConfigDir().resolve("instantreload-hash-cache.json"));
		LocalPackIndex.install(index);
		index.refreshAsync();

		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			SmartReload.onEndTick(client);
			FastOverlay.tick(client);
		});

		// A new connection: forget packs from the previous one and refresh the local hash index in the background so the
		// "already have it" check is ready by the time the server's pack request arrives.
		ClientConfigurationConnectionEvents.INIT.register((listener, client) -> {
			ServerPackTracker.beginSession();
			index.refreshAsync();
		});

		ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> harvest(handler, gameDir, index));
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> harvest(handler, gameDir, index));

		ClientCommandRegistrationCallback.EVENT.register((dispatcher, buildContext) -> InstantReloadCommand.register(dispatcher));

		selfCheck();
		LOGGER.info("Instant Reload ready (smartReload={}, captureServerPacks={})", config.smartReload, config.captureServerPacks);
	}

	private static void harvest(ClientPacketListener handler, Path gameDir, LocalPackIndex index) {
		if (!InstantReloadConfig.get().captureServerPacks || ServerPackTracker.seen().isEmpty()) {
			return;
		}

		ServerData server = handler.getServerData();
		String label = server == null ? "" : (server.ip != null && !server.ip.isBlank() ? server.ip : server.name);

		Set<String> hashes = new HashSet<>();
		boolean unknownHash = false;

		for (ServerPackTracker.Seen seen : ServerPackTracker.seen()) {
			if (seen.hash().length() == 40) {
				hashes.add(seen.hash().toLowerCase());
			} else {
				unknownHash = true;
			}
		}

		List<Path> cacheDirs = new ArrayList<>();
		cacheDirs.add(gameDir.resolve("downloads"));
		cacheDirs.add(gameDir.resolve("server-resource-packs"));

		ServerPackHarvester.Params params = new ServerPackHarvester.Params(
				cacheDirs, index.stagingDir(), index, hashes, unknownHash,
				ServerPackTracker.sessionStartMillis(), label, LOGGER::info);

		HARVEST_THREAD.execute(() -> {
			try {
				ServerPackHarvester.harvest(params);
			} catch (Exception e) {
				LOGGER.warn("Could not capture server resource packs", e);
			}
		});
	}

	/** Logs (once, at startup) which Minecraft internals we depend on are missing, so a version drift is easy to spot. */
	private static void selfCheck() {
		try {
			ClientCommonPacketListenerImpl.class.getDeclaredMethod("handleResourcePackPush", ClientboundResourcePackPushPacket.class);
		} catch (NoSuchMethodException e) {
			LOGGER.warn("ClientCommonPacketListenerImpl#handleResourcePackPush(ClientboundResourcePackPushPacket) not found: server pack capture and skipping are inactive");
		}

		boolean hasUpdate = false;

		for (var method : net.minecraft.client.Options.class.getDeclaredMethods()) {
			hasUpdate |= method.getName().equals("updateResourcePacks");
		}

		if (!hasUpdate) {
			LOGGER.warn("Options#updateResourcePacks not found: the Done button will use vanilla reloads (/instantreload still works)");
		}

		try {
			LoadingOverlay.class.getDeclaredField("fadeOutStart");
		} catch (NoSuchFieldException e) {
			LOGGER.warn("LoadingOverlay#fadeOutStart not found: the fast overlay is inactive");
		}
	}
}
