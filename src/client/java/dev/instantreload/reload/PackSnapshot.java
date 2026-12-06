package dev.instantreload.reload;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * The resource pack stack as of one reload, with a per-{@link Category} content digest for every pack in
 * {@code resourcepacks/}. Comparing two snapshots tells us <em>which kinds</em> of content changed.
 *
 * <p>Built-in packs (vanilla, mod resources) cannot change while the game runs, so they are {@link Kind#STATIC}.
 * Anything we cannot read is {@link Kind#UNKNOWN}, which always forces a full reload. This class has no Minecraft
 * dependency.
 */
public final class PackSnapshot {
	public enum Kind {
		STATIC, CONTENT, UNKNOWN
	}

	public record PackState(String id, Kind kind, Map<Category, Long> digests) {
	}

	/** @param everything true when we cannot tell what changed (so the caller must reload everything). */
	public record Diff(boolean everything, Set<Category> categories) {
		public boolean isEmpty() {
			return !this.everything && this.categories.isEmpty();
		}
	}

	private record Cached(long size, long mtime, Map<Category, Long> digests) {
	}

	private static final Map<Path, Cached> ZIP_CACHE = new ConcurrentHashMap<>();

	private final List<PackState> packs;

	private PackSnapshot(List<PackState> packs) {
		this.packs = packs;
	}

	public List<PackState> packs() {
		return this.packs;
	}

	/** @param packIds pack ids in stack order, e.g. {@code vanilla}, {@code file/My Pack.zip} */
	public static PackSnapshot capture(List<String> packIds, Path resourcePacksDir) {
		List<PackState> states = new ArrayList<>(packIds.size());
		Path root = resourcePacksDir.toAbsolutePath().normalize();

		for (String id : packIds) {
			if (!id.startsWith("file/")) {
				states.add(new PackState(id, Kind.STATIC, Map.of()));
				continue;
			}

			Path path = root.resolve(id.substring("file/".length())).normalize();
			Map<Category, Long> digests = path.startsWith(root) ? digestFilePack(path) : null;
			states.add(digests == null
					? new PackState(id, Kind.UNKNOWN, Map.of())
					: new PackState(id, Kind.CONTENT, digests));
		}

		return new PackSnapshot(List.copyOf(states));
	}

	public static Diff diff(PackSnapshot prev, PackSnapshot cur) {
		Map<String, PackState> before = byId(prev);
		Map<String, PackState> after = byId(cur);
		EnumSet<Category> dirty = EnumSet.noneOf(Category.class);
		Set<String> allIds = new HashSet<>(before.keySet());
		allIds.addAll(after.keySet());

		for (String id : allIds) {
			PackState a = before.get(id);
			PackState b = after.get(id);

			// Present on only one side: everything it contains is added or removed.
			if (a == null || b == null) {
				PackState only = a != null ? a : b;

				if (only.kind() != Kind.CONTENT) {
					return new Diff(true, Set.of());
				}

				dirty.addAll(only.digests().keySet());
				continue;
			}

			if (a.kind() == Kind.UNKNOWN || b.kind() == Kind.UNKNOWN || a.kind() != b.kind()) {
				return new Diff(true, Set.of());
			}

			if (a.kind() == Kind.CONTENT) {
				Set<Category> keys = EnumSet.noneOf(Category.class);
				keys.addAll(a.digests().keySet());
				keys.addAll(b.digests().keySet());

				for (Category category : keys) {
					if (!Objects.equals(a.digests().get(category), b.digests().get(category))) {
						dirty.add(category);
					}
				}
			}
		}

		// Priority changes: compare the relative order of packs present on both sides.
		List<String> orderBefore = common(prev, after.keySet());
		List<String> orderAfter = common(cur, before.keySet());

		if (!orderBefore.equals(orderAfter)) {
			for (int i = 0; i < orderAfter.size(); i++) {
				String id = orderAfter.get(i);

				if (i < orderBefore.size() && orderBefore.get(i).equals(id)) {
					continue;
				}

				PackState state = after.get(id);

				if (state.kind() != Kind.CONTENT) {
					return new Diff(true, Set.of());
				}

				dirty.addAll(state.digests().keySet());
			}
		}

		return new Diff(false, dirty);
	}

	private static Map<String, PackState> byId(PackSnapshot snapshot) {
		Map<String, PackState> map = new HashMap<>();

		for (PackState state : snapshot.packs) {
			map.put(state.id(), state);
		}

		return map;
	}

	private static List<String> common(PackSnapshot snapshot, Set<String> otherIds) {
		List<String> ids = new ArrayList<>();

		for (PackState state : snapshot.packs) {
			if (otherIds.contains(state.id())) {
				ids.add(state.id());
			}
		}

		return ids;
	}

	/**
	 * Maps a path inside a pack to the kind of content it is.
	 *
	 * @return null for entries that cannot affect client resources (pack.png, data/, licenses ...).
	 */
	public static Category classify(String entryName) {
		String n = entryName.replace('\\', '/');
		int assets = n.startsWith("assets/") ? 0 : n.indexOf("/assets/");

		if (assets < 0) {
			// filter/overlay blocks in pack.mcmeta change which files are visible, so treat as unknown.
			return n.equals("pack.mcmeta") ? Category.OTHER : null;
		}

		String afterAssets = n.substring(assets == 0 ? "assets/".length() : assets + "/assets/".length());
		int slash = afterAssets.indexOf('/');

		if (slash < 0) {
			return null; // e.g. assets/.mcassetsroot
		}

		String rest = afterAssets.substring(slash + 1);

		if (rest.isEmpty()) {
			return null;
		}

		if (rest.startsWith("lang/")) {
			return Category.LANG;
		}

		if (rest.equals("sounds.json") || rest.startsWith("sounds/")) {
			return Category.SOUNDS;
		}

		if (rest.startsWith("texts/")) {
			return Category.TEXTS;
		}

		if (rest.startsWith("font/")) {
			return Category.FONT;
		}

		// A file directly in assets/<ns>/ (gpu_warnlist.json, regional_compliancies.json ...): unknown consumer.
		if (rest.indexOf('/') < 0) {
			return Category.OTHER;
		}

		return Category.VISUAL;
	}

	private static Map<Category, Long> digestFilePack(Path path) {
		try {
			BasicFileAttributes attrs = Files.readAttributes(path, BasicFileAttributes.class);

			if (attrs.isDirectory()) {
				return digestDirectory(path);
			}

			if (attrs.isRegularFile() && path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".zip")) {
				return digestZip(path, attrs);
			}
		} catch (IOException | RuntimeException ignored) {
			// fall through: unknown
		}

		return null;
	}

	private static Map<Category, Long> digestZip(Path path, BasicFileAttributes attrs) throws IOException {
		long size = attrs.size();
		long mtime = attrs.lastModifiedTime().toMillis();
		Cached cached = ZIP_CACHE.get(path);

		if (cached != null && cached.size() == size && cached.mtime() == mtime) {
			return cached.digests();
		}

		Map<Category, Long> digests = new EnumMap<>(Category.class);

		try (ZipFile zip = new ZipFile(path.toFile())) {
			var entries = zip.entries();

			while (entries.hasMoreElements()) {
				ZipEntry entry = entries.nextElement();

				if (entry.isDirectory()) {
					continue;
				}

				Category category = classify(entry.getName());

				if (category != null) {
					// CRC + size, not mtime: re-saving an identical zip must not look like a change.
					digests.merge(category, entryHash(entry.getName(), entry.getCrc(), entry.getSize()), Long::sum);
				}
			}
		}

		ZIP_CACHE.put(path, new Cached(size, mtime, digests));
		return digests;
	}

	private static Map<Category, Long> digestDirectory(Path dir) throws IOException {
		Map<Category, Long> digests = new EnumMap<>(Category.class);

		try (Stream<Path> stream = Files.walk(dir)) {
			for (Path file : (Iterable<Path>) stream::iterator) {
				BasicFileAttributes attrs = Files.readAttributes(file, BasicFileAttributes.class);

				if (!attrs.isRegularFile()) {
					continue;
				}

				String relative = dir.relativize(file).toString().replace('\\', '/');
				Category category = classify(relative);

				if (category != null) {
					digests.merge(category, entryHash(relative, attrs.size(), attrs.lastModifiedTime().toMillis()), Long::sum);
				}
			}
		}

		return digests;
	}

	private static long entryHash(String name, long a, long b) {
		return mix(((long) name.hashCode() << 32) ^ mix(a) ^ (mix(b) * 31L));
	}

	private static long mix(long value) {
		long x = value + 0x9E3779B97F4A7C15L;
		x = (x ^ (x >>> 30)) * 0xBF58476D1CE4E5B9L;
		x = (x ^ (x >>> 27)) * 0x94D049BB133111EBL;
		return x ^ (x >>> 31);
	}
}
