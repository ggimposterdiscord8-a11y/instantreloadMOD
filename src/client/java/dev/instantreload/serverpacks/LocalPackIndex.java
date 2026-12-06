package dev.instantreload.serverpacks;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

/**
 * SHA-1 index of every {@code .zip} in {@code resourcepacks/} and {@code server_downloaded_packs/}.
 *
 * <p>Hashing a big zip is slow, so results are cached on disk keyed by (folder, name, size, mtime). After the first
 * run only new or changed files are re-hashed.
 */
public final class LocalPackIndex {
	private static final Type CACHE_TYPE = new TypeToken<Map<String, String>>() { }.getType();
	private static final Gson GSON = new Gson();
	private static volatile LocalPackIndex instance;

	private final Path packsDir;
	private final Path stagingDir;
	private final Path cacheFile;

	private final Map<String, String> hashCache = new HashMap<>();
	private volatile Map<String, Path> bySha1 = Map.of();
	private volatile CompletableFuture<Void> inFlight = CompletableFuture.completedFuture(null);
	private boolean cacheLoaded;

	public LocalPackIndex(Path packsDir, Path stagingDir, Path cacheFile) {
		this.packsDir = packsDir;
		this.stagingDir = stagingDir;
		this.cacheFile = cacheFile;
	}

	public static void install(LocalPackIndex index) {
		instance = index;
	}

	/** @return the installed index, or null before the mod initialised. */
	public static LocalPackIndex instance() {
		return instance;
	}

	public Path packsDir() {
		return this.packsDir;
	}

	public Path stagingDir() {
		return this.stagingDir;
	}

	/** Re-scan on a background thread. Safe to call repeatedly; scans are serialised. */
	public synchronized CompletableFuture<Void> refreshAsync() {
		CompletableFuture<Void> previous = this.inFlight;
		CompletableFuture<Void> next = previous.handle((v, t) -> null).thenRunAsync(() -> {
			try {
				this.refreshNow();
			} catch (IOException | RuntimeException ignored) {
				// Index is best-effort; a failed scan only means fewer skips.
			}
		});
		this.inFlight = next;
		return next;
	}

	/** Blocks up to {@code millis} for any in-flight scan. */
	public void awaitIdle(long millis) {
		try {
			this.inFlight.get(millis, TimeUnit.MILLISECONDS);
		} catch (Exception ignored) {
			// timeout or failure: use whatever we have
		}
	}

	public synchronized Map<String, Path> refreshNow() throws IOException {
		this.loadCache();

		Map<String, Path> result = new HashMap<>();
		Map<String, String> usedKeys = new TreeMap<>();

		// Staging first so a copy in resourcepacks/ wins (that is the one that can be enabled).
		this.scan(this.stagingDir, "staging", result, usedKeys);
		this.scan(this.packsDir, "packs", result, usedKeys);

		// Drop cache entries for files that no longer exist.
		boolean changed = this.hashCache.keySet().retainAll(usedKeys.keySet());

		for (Map.Entry<String, String> entry : usedKeys.entrySet()) {
			if (!entry.getValue().equals(this.hashCache.get(entry.getKey()))) {
				this.hashCache.put(entry.getKey(), entry.getValue());
				changed = true;
			}
		}

		if (changed) {
			this.saveCache();
		}

		this.bySha1 = Map.copyOf(result);
		return this.bySha1;
	}

	private void scan(Path dir, String tag, Map<String, Path> result, Map<String, String> usedKeys) throws IOException {
		if (!Files.isDirectory(dir)) {
			return;
		}

		List<Path> zips = new ArrayList<>();

		try (Stream<Path> stream = Files.list(dir)) {
			stream.filter(p -> p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".zip")).forEach(zips::add);
		}

		for (Path zip : zips) {
			try {
				BasicFileAttributes attrs = Files.readAttributes(zip, BasicFileAttributes.class);

				if (!attrs.isRegularFile()) {
					continue;
				}

				String key = tag + "/" + zip.getFileName() + "|" + attrs.size() + "|" + attrs.lastModifiedTime().toMillis();
				String sha1 = this.hashCache.get(key);

				if (sha1 == null) {
					sha1 = PackHashes.sha1(zip);
				}

				usedKeys.put(key, sha1);
				result.put(sha1, zip);
			} catch (IOException ignored) {
				// unreadable file: skip it
			}
		}
	}

	public Optional<Path> find(String sha1) {
		return Optional.ofNullable(this.bySha1.get(sha1.toLowerCase(Locale.ROOT)));
	}

	/** Registers a file we just created so duplicates are detected before the next full scan. */
	public synchronized void add(String sha1, Path file) {
		Map<String, Path> copy = new HashMap<>(this.bySha1);
		copy.put(sha1.toLowerCase(Locale.ROOT), file);
		this.bySha1 = Map.copyOf(copy);
	}

	private void loadCache() {
		if (this.cacheLoaded) {
			return;
		}

		this.cacheLoaded = true;

		if (!Files.isRegularFile(this.cacheFile)) {
			return;
		}

		try (Reader reader = Files.newBufferedReader(this.cacheFile, StandardCharsets.UTF_8)) {
			Map<String, String> loaded = GSON.fromJson(reader, CACHE_TYPE);

			if (loaded != null) {
				this.hashCache.putAll(loaded);
			}
		} catch (IOException | RuntimeException ignored) {
			// corrupt cache: rebuild
		}
	}

	private void saveCache() {
		try {
			Path parent = this.cacheFile.getParent();

			if (parent != null) {
				Files.createDirectories(parent);
			}

			try (Writer writer = Files.newBufferedWriter(this.cacheFile, StandardCharsets.UTF_8)) {
				GSON.toJson(this.hashCache, CACHE_TYPE, writer);
			}
		} catch (IOException ignored) {
			// cache is an optimisation only
		}
	}
}
