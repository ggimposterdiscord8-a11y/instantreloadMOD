package dev.instantreload.reload;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import net.minecraft.client.gui.font.FontManager;
import net.minecraft.client.resources.SplashManager;
import net.minecraft.client.resources.language.LanguageManager;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.server.packs.resources.PreparableReloadListener;

/**
 * Decides which vanilla reload listeners must run for a given set of changed content.
 *
 * <p>The rule is deliberately conservative: only listeners whose only inputs we understand
 * (language, sounds, splash texts, fonts) can be skipped. Everything render related is one group that runs whenever
 * any texture/model/etc. changed, and listeners from other mods always run.
 */
final class ReloadFilter {
	enum Kind {
		LANGUAGE, SOUND, SPLASH, FONT, VANILLA_GENERAL, THIRD_PARTY
	}

	record Result(List<PreparableReloadListener> listeners, List<String> ran, List<String> skipped) {
	}

	private ReloadFilter() {
	}

	static Kind kindOf(PreparableReloadListener listener) {
		if (listener instanceof LanguageManager) {
			return Kind.LANGUAGE;
		}

		if (listener instanceof SoundManager) {
			return Kind.SOUND;
		}

		if (listener instanceof SplashManager) {
			return Kind.SPLASH;
		}

		if (listener instanceof FontManager) {
			return Kind.FONT;
		}

		return listener.getClass().getName().startsWith("net.minecraft.") ? Kind.VANILLA_GENERAL : Kind.THIRD_PARTY;
	}

	static boolean shouldRun(Kind kind, Set<Category> changed) {
		boolean general = changed.contains(Category.VISUAL) || changed.contains(Category.OTHER);

		return switch (kind) {
			case LANGUAGE -> changed.contains(Category.LANG);
			case SOUND -> changed.contains(Category.SOUNDS);
			case SPLASH -> changed.contains(Category.TEXTS);
			case FONT -> changed.contains(Category.FONT) || general;
			case VANILLA_GENERAL -> general;
			case THIRD_PARTY -> true;
		};
	}

	static Result apply(Set<Category> changed, List<PreparableReloadListener> listeners) {
		List<PreparableReloadListener> out = new ArrayList<>(listeners.size());
		List<String> ran = new ArrayList<>();
		List<String> skipped = new ArrayList<>();

		for (PreparableReloadListener listener : listeners) {
			Kind kind = kindOf(listener);
			String name = listener.getClass().getSimpleName();

			if (shouldRun(kind, changed)) {
				out.add(listener);
				ran.add(name);
			} else {
				skipped.add(name);
			}
		}

		return new Result(out, ran, skipped);
	}

	static boolean containsClientListener(List<PreparableReloadListener> listeners) {
		for (PreparableReloadListener listener : listeners) {
			if (listener.getClass().getName().startsWith("net.minecraft.client.")) {
				return true;
			}
		}

		return false;
	}
}
