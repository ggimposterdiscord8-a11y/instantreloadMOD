package dev.instantreload.serverpacks;

import java.util.Locale;
import java.util.Optional;

/** Builds readable, filesystem-safe file names for captured server packs. */
public final class PackNames {
	private static final int MAX_PART = 40;

	private PackNames() {
	}

	/** e.g. {@code "Cool Textures [play.example.net] 1a2b3c4d.zip"}. */
	public static String fileName(Optional<PackMeta> meta, String serverLabel, String sha1) {
		String base = clean(meta.map(PackMeta::description).orElse(""));

		if (base.isEmpty()) {
			base = "server pack";
		}

		String server = clean(serverLabel);
		String shortHash = sha1.toLowerCase(Locale.ROOT).substring(0, Math.min(8, sha1.length()));

		StringBuilder name = new StringBuilder(base);

		if (!server.isEmpty()) {
			name.append(" [").append(server).append(']');
		}

		return name.append(' ').append(shortHash).append(".zip").toString();
	}

	static String clean(String raw) {
		if (raw == null) {
			return "";
		}

		String s = raw.replaceAll("\u00A7.", "")
				.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_")
				.replaceAll("\\s+", " ")
				.strip();

		if (s.length() > MAX_PART) {
			s = s.substring(0, MAX_PART).strip();
		}

		// Windows dislikes trailing dots and spaces.
		while (!s.isEmpty() && (s.endsWith(".") || s.endsWith(" "))) {
			s = s.substring(0, s.length() - 1);
		}

		return s;
	}
}
