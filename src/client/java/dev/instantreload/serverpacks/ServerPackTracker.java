package dev.instantreload.serverpacks;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

/** Remembers which server packs were requested during the current connection. */
public final class ServerPackTracker {
	public record Seen(UUID id, String url, String hash, boolean required) {
	}

	private static final List<Seen> SEEN = new CopyOnWriteArrayList<>();
	private static volatile long sessionStartMillis = System.currentTimeMillis();

	private ServerPackTracker() {
	}

	public static void beginSession() {
		SEEN.clear();
		sessionStartMillis = System.currentTimeMillis();
	}

	public static void record(UUID id, String url, String hash, boolean required) {
		SEEN.add(new Seen(id, url, hash == null ? "" : hash, required));
	}

	public static List<Seen> seen() {
		return List.copyOf(SEEN);
	}

	public static long sessionStartMillis() {
		return sessionStartMillis;
	}
}
