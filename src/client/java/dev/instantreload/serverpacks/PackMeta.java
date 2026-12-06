package dev.instantreload.serverpacks;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Optional;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

/**
 * What we learn from a pack's {@code pack.mcmeta}: a plain-text description and the pack format.
 *
 * <p>Note: {@code pack.mcmeta} is <em>not</em> unique (plenty of packs share the same description), so it is used for
 * naming and display only. Identity is the SHA-1 of the zip, which is also what servers send.
 */
public record PackMeta(String description, int packFormat) {
	private static final Gson GSON = new Gson();

	/** @return true if the file is a readable zip that contains a {@code pack.mcmeta}. */
	public static boolean hasMeta(Path zip) {
		try (ZipFile file = new ZipFile(zip.toFile())) {
			return file.getEntry("pack.mcmeta") != null;
		} catch (IOException | RuntimeException e) {
			return false;
		}
	}

	public static Optional<PackMeta> read(Path zip) {
		try (ZipFile file = new ZipFile(zip.toFile())) {
			ZipEntry entry = file.getEntry("pack.mcmeta");

			if (entry == null) {
				return Optional.empty();
			}

			String json;

			try (InputStream in = file.getInputStream(entry)) {
				json = new String(in.readAllBytes(), StandardCharsets.UTF_8);
			}

			return parse(json);
		} catch (IOException | RuntimeException e) {
			return Optional.empty();
		}
	}

	/** Parses {@code pack.mcmeta} text. Tolerant of a BOM and of text-component descriptions. */
	public static Optional<PackMeta> parse(String json) {
		try {
			if (!json.isEmpty() && json.charAt(0) == '\uFEFF') {
				json = json.substring(1);
			}

			JsonElement root = GSON.fromJson(json, JsonElement.class);

			if (root == null || !root.isJsonObject()) {
				return Optional.empty();
			}

			JsonElement packElement = root.getAsJsonObject().get("pack");

			if (packElement == null || !packElement.isJsonObject()) {
				return Optional.empty();
			}

			JsonObject pack = packElement.getAsJsonObject();
			String description = plainText(pack.get("description")).strip();
			int format = intOr(pack.get("pack_format"), intOr(pack.get("min_format"), -1));

			return Optional.of(new PackMeta(description, format));
		} catch (RuntimeException e) {
			return Optional.empty();
		}
	}

	private static int intOr(JsonElement element, int fallback) {
		try {
			if (element != null && element.isJsonPrimitive()) {
				return element.getAsInt();
			}

			// New-style [major, minor] format arrays.
			if (element != null && element.isJsonArray() && element.getAsJsonArray().size() > 0) {
				return element.getAsJsonArray().get(0).getAsInt();
			}
		} catch (RuntimeException ignored) {
			// fall through
		}

		return fallback;
	}

	/** Flattens a JSON text component to plain text, dropping section-sign formatting codes. */
	static String plainText(JsonElement element) {
		StringBuilder out = new StringBuilder();
		append(element, out);
		return out.toString().replaceAll("\u00A7.", "").replaceAll("\\s+", " ");
	}

	private static void append(JsonElement element, StringBuilder out) {
		if (element == null || element.isJsonNull()) {
			return;
		}

		if (element.isJsonPrimitive()) {
			JsonPrimitive primitive = element.getAsJsonPrimitive();
			out.append(primitive.getAsString());
		} else if (element.isJsonArray()) {
			JsonArray array = element.getAsJsonArray();

			for (JsonElement child : array) {
				append(child, out);
			}
		} else if (element.isJsonObject()) {
			JsonObject object = element.getAsJsonObject();

			if (object.has("text")) {
				append(object.get("text"), out);
			} else if (object.has("translate")) {
				append(object.get("translate"), out);
			}

			if (object.has("extra")) {
				append(object.get("extra"), out);
			}
		}
	}
}
