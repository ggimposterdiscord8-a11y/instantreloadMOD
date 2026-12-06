package dev.instantreload.serverpacks;

import java.lang.reflect.Constructor;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ServerboundResourcePackPacket;

import dev.instantreload.InstantReloadMod;
import dev.instantreload.config.InstantReloadConfig;

/**
 * If a server asks for a pack that is already installed in {@code resourcepacks/} <em>and enabled</em>, tell the
 * server it is loaded and skip both the download and the reload.
 */
public final class ServerPackSkipper {
	private ServerPackSkipper() {
	}

	/** @return true if the push was fully handled and vanilla must not process it. */
	public static boolean tryHandleLocally(ClientCommonPacketListenerImpl listener, Minecraft mc, UUID id, String hash) {
		if (!InstantReloadConfig.get().skipAlreadyLoadedServerPacks || !PackHashes.isSha1Hex(hash)) {
			return false;
		}

		LocalPackIndex index = LocalPackIndex.instance();

		if (index == null) {
			return false;
		}

		index.awaitIdle(1_500L);
		Optional<Path> local = index.find(hash.toLowerCase(Locale.ROOT));

		if (local.isEmpty()) {
			return false;
		}

		Path file = local.get();
		Path parent = file.toAbsolutePath().normalize().getParent();

		// Only a pack inside resourcepacks/ can be enabled; a copy still in the staging folder cannot.
		if (parent == null || !parent.equals(index.packsDir().toAbsolutePath().normalize())) {
			return false;
		}

		String packId = "file/" + file.getFileName();

		if (!mc.getResourcePackRepository().getSelectedIds().contains(packId)) {
			return false;
		}

		List<Packet<?>> responses = buildResponses(id);

		if (responses == null) {
			InstantReloadMod.LOGGER.warn("Cannot build resource pack responses on this version; using vanilla download for {}", packId);
			return false;
		}

		for (Packet<?> response : responses) {
			listener.send(response);
		}

		InstantReloadMod.LOGGER.info("Server pack {} is already enabled as {}; skipped download and reload", id, packId);
		return true;
	}

	/**
	 * Builds ACCEPTED, DOWNLOADED, SUCCESSFULLY_LOADED. Done reflectively so that a renamed enum constant disables this
	 * one feature instead of breaking the whole mod; nothing is sent unless all three can be built.
	 */
	private static List<Packet<?>> buildResponses(UUID id) {
		try {
			Class<?> actionClass = null;

			for (Class<?> nested : ServerboundResourcePackPacket.class.getDeclaredClasses()) {
				if (nested.isEnum() && nested.getSimpleName().equals("Action")) {
					actionClass = nested;
				}
			}

			if (actionClass == null) {
				return null;
			}

			Constructor<?> constructor = ServerboundResourcePackPacket.class.getConstructor(UUID.class, actionClass);
			List<Packet<?>> packets = new ArrayList<>();

			for (String wanted : new String[] {"ACCEPTED", "DOWNLOADED", "SUCCESSFULLY_LOADED"}) {
				Object constant = null;

				for (Object candidate : actionClass.getEnumConstants()) {
					if (((Enum<?>) candidate).name().equals(wanted)) {
						constant = candidate;
					}
				}

				if (constant == null) {
					return null;
				}

				packets.add((Packet<?>) constructor.newInstance(id, constant));
			}

			return packets;
		} catch (ReflectiveOperationException | RuntimeException e) {
			return null;
		}
	}
}
