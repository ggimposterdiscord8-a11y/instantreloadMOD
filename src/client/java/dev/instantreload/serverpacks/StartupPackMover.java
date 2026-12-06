package dev.instantreload.serverpacks;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * Moves captured server packs from {@code server_downloaded_packs/} into {@code resourcepacks/}.
 *
 * <p>Pure {@code java.nio}: no Minecraft classes, so it is safe to run from the PreLaunch entrypoint before the game
 * has scanned the resource pack folder.
 */
public final class StartupPackMover {
	private StartupPackMover() {
	}

	/**
	 * @return how many packs were moved into {@code packsDir}. Staged packs that are byte-identical to one already in
	 *         {@code packsDir} are deleted instead of duplicated.
	 */
	public static int moveAll(Path stagingDir, Path packsDir, Consumer<String> log) throws IOException {
		if (!Files.isDirectory(stagingDir)) {
			return 0;
		}

		List<Path> staged = new ArrayList<>();

		try (Stream<Path> stream = Files.list(stagingDir)) {
			stream.filter(p -> Files.isRegularFile(p) && p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".zip"))
					.sorted()
					.forEach(staged::add);
		}

		if (staged.isEmpty()) {
			return 0;
		}

		Files.createDirectories(packsDir);

		// Group existing zips by size so we only hash plausible duplicates.
		Map<Long, List<Path>> existingBySize = new HashMap<>();

		try (Stream<Path> stream = Files.list(packsDir)) {
			for (Path p : (Iterable<Path>) stream::iterator) {
				if (Files.isRegularFile(p) && p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".zip")) {
					existingBySize.computeIfAbsent(Files.size(p), k -> new ArrayList<>()).add(p);
				}
			}
		}

		int moved = 0;

		for (Path file : staged) {
			String sha1 = PackHashes.sha1(file);
			boolean duplicate = false;

			for (Path candidate : existingBySize.getOrDefault(Files.size(file), List.of())) {
				if (PackHashes.sha1(candidate).equals(sha1)) {
					duplicate = true;
					break;
				}
			}

			if (duplicate) {
				Files.delete(file);
				log.accept("Server pack " + file.getFileName() + " is already in resourcepacks/, removed the staged copy");
				continue;
			}

			Path target = uniqueTarget(packsDir, file.getFileName().toString());

			try {
				Files.move(file, target, StandardCopyOption.ATOMIC_MOVE);
			} catch (AtomicMoveNotSupportedException e) {
				Files.move(file, target);
			}

			existingBySize.computeIfAbsent(Files.size(target), k -> new ArrayList<>()).add(target);
			moved++;
			log.accept("Moved server pack " + file.getFileName() + " -> resourcepacks/" + target.getFileName());
		}

		return moved;
	}

	private static Path uniqueTarget(Path dir, String name) {
		Path target = dir.resolve(name);

		if (!Files.exists(target)) {
			return target;
		}

		int dot = name.lastIndexOf('.');
		String stem = dot < 0 ? name : name.substring(0, dot);
		String ext = dot < 0 ? "" : name.substring(dot);

		for (int i = 2; ; i++) {
			target = dir.resolve(stem + " (" + i + ")" + ext);

			if (!Files.exists(target)) {
				return target;
			}
		}
	}
}
