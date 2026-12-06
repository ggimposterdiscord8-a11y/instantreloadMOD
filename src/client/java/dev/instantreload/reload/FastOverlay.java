package dev.instantreload.reload;

import java.lang.reflect.Field;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.LoadingOverlay;

import dev.instantreload.config.InstantReloadConfig;

/**
 * Vanilla keeps the loading overlay on screen for about two seconds of fade-out <em>after</em> a reload is already
 * finished. For smart reloads we remove it the moment the fade-out starts (which is when vanilla has already run its
 * post-reload callback), so the Done button feels instant.
 */
public final class FastOverlay {
	private static final long TIMEOUT_MILLIS = 30_000L;
	private static long armedAt;
	private static Field fadeOutStart;
	private static boolean reflectionFailed;

	private FastOverlay() {
	}

	public static void arm() {
		armedAt = System.currentTimeMillis();
	}

	public static void tick(Minecraft mc) {
		if (armedAt == 0L) {
			return;
		}

		if (!InstantReloadConfig.get().fastOverlay || System.currentTimeMillis() - armedAt > TIMEOUT_MILLIS) {
			armedAt = 0L;
			return;
		}

		Object overlay = mc.gui.overlay();

		if (!(overlay instanceof LoadingOverlay loading)) {
			return; // not shown yet (or already gone)
		}

		long started = readFadeOutStart(loading);

		if (started == Long.MIN_VALUE) {
			armedAt = 0L; // field not found: leave vanilla behaviour alone
			return;
		}

		if (started != -1L) {
			mc.gui.setOverlay(null);
			armedAt = 0L;
		}
	}

	/** @return the overlay's fadeOutStart, or Long.MIN_VALUE if it cannot be read. */
	private static long readFadeOutStart(LoadingOverlay overlay) {
		if (reflectionFailed) {
			return Long.MIN_VALUE;
		}

		try {
			if (fadeOutStart == null) {
				Field field = LoadingOverlay.class.getDeclaredField("fadeOutStart");
				field.setAccessible(true);
				fadeOutStart = field;
			}

			return fadeOutStart.getLong(overlay);
		} catch (ReflectiveOperationException | RuntimeException e) {
			reflectionFailed = true;
			return Long.MIN_VALUE;
		}
	}
}
