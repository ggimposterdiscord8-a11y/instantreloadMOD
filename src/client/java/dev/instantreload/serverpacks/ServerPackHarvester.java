package dev.instantreload.serverpacks;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * Copies the server resource packs vanilla just downloaded into {@code server_downloaded_packs/}.
 *
 * <p>We do not hook vanilla's downloader (its internals change between versions). Instead we look in vanilla's cache
 * folders for zip files that either match a hash the server sent, or were written since the connection started.
 */
public final class ServerPackHarvester {
	/** Vanilla may reuse a cached file without touching it, so allow a little slack before the connection start. */
	private static final long RECENT_SLACK_MILLIS = 5_000L;

	public record Params(
			List<Path> cacheDirs,
			Path stagingDir,
			LocalPackIndex index,
			Set<String> wantedHashes,
			boolean acceptUnknownRecent,
			long sinceMillis,
			String serverLabel,
			Consumer<String> log) {
	}

	private ServerPackHarvester() {
	}

	/** @return the files created in the staging folder. */
	public static List<Path> harvest(Params p) throws IOException {
		List<Path> created = new ArrayList<>();
		p.index().refreshNow();

		for (Path dir : p.cacheDirs()) {
			if (!Files.isDirectory(dir)) {
				continue;
			}

			List<Path> files = new ArrayList<>();

			try (Stream<Path> stream = Files.walk(dir, 4)) {
				stream.filter(Files::isRegularFile).forEach(files::add);
			}

			for (Path file : files) {
				try {
					Path copy = consider(p, file);

					if (copy != null) {
						created.add(copy);
					}
				} catch (IOException e) {
					p.log().accept("Could not capture " + file.getFileName() + ": " + e.getMessage());
				}
			}
		}

		return created;
	}

	private static Path consider(Params p, Path file) throws IOException {
		BasicFileAttributes attrs = Files.readAttributes(file, BasicFileAttributes.class);

		if (attrs.size() < 100) {
			return null;
		}

		String fileName = file.getFileName().toString().toLowerCase(Locale.ROOT);
		int dot = fileName.indexOf('.');
		String base = dot < 0 ? fileName : fileName.substring(0, dot);

		boolean nameMatchesHash = p.wantedHashes().contains(base);
		boolean recent = attrs.lastModifiedTime().toMillis() >= p.sinceMillis() - RECENT_SLACK_MILLIS;

		if (!nameMatchesHash && !recent) {
			return null;
		}

		if (!PackMeta.hasMeta(file)) {
			return null;
		}

		String sha1 = PackHashes.sha1(file);
		boolean wanted = p.wantedHashes().contains(sha1) || (recent && p.acceptUnknownRecent());

		if (!wanted || p.index().find(sha1).isPresent()) {
			return null;
		}

		Optional<PackMeta> meta = PackMeta.read(file);
		Files.createDirectories(p.stagingDir());

		Path target = p.stagingDir().resolve(PackNames.fileName(meta, p.serverLabel(), sha1));
		Path tmp = p.stagingDir().resolve(target.getFileName() + ".part");

		Files.copy(file, tmp, StandardCopyOption.REPLACE_EXISTING);
		Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);

		p.index().add(sha1, target);
		p.log().accept("Captured server pack \"" + meta.map(PackMeta::description).orElse("?") + "\" as " + target.getFileName());

		return target;
	}
}
