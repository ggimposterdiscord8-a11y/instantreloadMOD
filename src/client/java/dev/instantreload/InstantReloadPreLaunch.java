package dev.instantreload;

import java.io.IOException;
import java.nio.file.Path;

import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;

import dev.instantreload.config.InstantReloadConfig;
import dev.instantreload.serverpacks.StartupPackMover;

/**
 * Runs before Minecraft starts, so packs moved here are already in {@code resourcepacks/} when the game first scans
 * that folder. Must not touch any Minecraft class.
 */
public final class InstantReloadPreLaunch implements PreLaunchEntrypoint {
	@Override
	public void onPreLaunch() {
		try {
			FabricLoader loader = FabricLoader.getInstance();
			InstantReloadConfig config = InstantReloadConfig.load(loader.getConfigDir());

			if (!config.moveCapturedPacksOnStartup) {
				return;
			}

			Path gameDir = loader.getGameDir();
			int moved = StartupPackMover.moveAll(
					gameDir.resolve("server_downloaded_packs"),
					gameDir.resolve("resourcepacks"),
					message -> System.out.println("[instantreload] " + message));

			if (moved > 0) {
				System.out.println("[instantreload] Moved " + moved + " server pack(s) into resourcepacks/");
			}
		} catch (IOException | RuntimeException e) {
			// Never block game start over this.
			System.err.println("[instantreload] Could not move server packs: " + e);
		}
	}
}
