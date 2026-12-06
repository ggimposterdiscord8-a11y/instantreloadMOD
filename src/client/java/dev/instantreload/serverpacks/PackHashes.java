package dev.instantreload.serverpacks;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** SHA-1 helpers. Servers identify resource packs by the SHA-1 of the zip, so we do too. */
public final class PackHashes {
	private PackHashes() {
	}

	/** @return lowercase hex SHA-1 of the file's bytes. */
	public static String sha1(Path file) throws IOException {
		MessageDigest digest;

		try {
			digest = MessageDigest.getInstance("SHA-1");
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException("SHA-1 is required by the Java platform", e);
		}

		try (InputStream in = Files.newInputStream(file)) {
			byte[] buffer = new byte[1 << 16];
			int read;

			while ((read = in.read(buffer)) != -1) {
				digest.update(buffer, 0, read);
			}
		}

		return HexFormat.of().formatHex(digest.digest());
	}

	/** @return true for a 40 character hex string (the only hash format the vanilla protocol verifies). */
	public static boolean isSha1Hex(String value) {
		if (value == null || value.length() != 40) {
			return false;
		}

		for (int i = 0; i < 40; i++) {
			if (Character.digit(value.charAt(i), 16) < 0) {
				return false;
			}
		}

		return true;
	}
}
