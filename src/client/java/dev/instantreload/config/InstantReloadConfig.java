package dev.instantreload.config;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

/** Tiny Gson POJO stored in {@code config/instantreload.json}. Unknown/missing keys fall back to defaults. */
public final class InstantReloadConfig {
	/** Reload only the systems a changed pack touches (Done button, /instantreload). */
	public boolean smartReload = true;
	/** Skip the ~2 second fade-out of the loading overlay after a smart reload. */
	public boolean fastOverlay = true;
	/** Copy every server resource pack into {@code server_downloaded_packs/}. */
	public boolean captureServerPacks = true;
	/** If a server asks for a pack you already have enabled locally, skip downloading and reloading it. */
	public boolean skipAlreadyLoadedServerPacks = true;
	/** On game start, move {@code server_downloaded_packs/} into {@code resourcepacks/}. */
	public boolean moveCapturedPacksOnStartup = true;
	/** Extra logging (reload plans, hash matches). */
	public boolean debugLogging = false;

	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static volatile InstantReloadConfig instance = new InstantReloadConfig();

	public static InstantReloadConfig get() {
		return instance;
	}

	public static synchronized InstantReloadConfig load(Path configDir) {
		Path file = configDir.resolve("instantreload.json");
		InstantReloadConfig loaded = null;

		if (Files.isRegularFile(file)) {
			try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
				loaded = GSON.fromJson(reader, InstantReloadConfig.class);
			} catch (IOException | RuntimeException ignored) {
				// Corrupt file: fall through and rewrite defaults.
			}
		}

		if (loaded == null) {
			loaded = new InstantReloadConfig();
		}

		// Always rewrite so newly added options show up in the file.
		try {
			Files.createDirectories(configDir);

			try (Writer writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
				GSON.toJson(loaded, writer);
			}
		} catch (IOException ignored) {
			// Read-only config dir: keep running with in-memory values.
		}

		instance = loaded;
		return loaded;
	}
}
