package dev.instantreload.reload;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import net.minecraft.client.Minecraft;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.resources.PreparableReloadListener;
import net.minecraft.server.packs.resources.ReloadInstance;
import net.minecraft.server.packs.resources.ResourceManager;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import dev.instantreload.config.InstantReloadConfig;

/**
 * Coordinates "smart" resource reloads.
 *
 * <p>A smart plan is only ever applied to reloads we <em>know</em> are caused by resource pack changes: the Resource
 * Packs screen's Done button, and {@code /instantreload}. Every other reload (language change, mipmap/graphics
 * options, F3+T, server packs, game start) stays a normal vanilla full reload, because in those cases the packs did
 * not change but the listeners still have to run.
 *
 * <p>All state is touched from the client thread only.
 */
public final class SmartReload {
	private static final Logger LOGGER = LoggerFactory.getLogger("instantreload");

	public enum Source {
		PACK_SCREEN, COMMAND
	}

	private record Ticket(Source source) {
	}

	private record Stash(Thread thread, PackSnapshot snapshot, boolean smart) {
	}

	private record Pending(ReloadInstance instance, PackSnapshot snapshot) {
	}

	private static Path resourcePacksDir = Path.of("resourcepacks");
	private static Ticket ticket;
	private static Stash stash;
	private static Pending pending;
	/** State of the pack stack after the last reload that finished successfully; null = unknown. */
	private static PackSnapshot snapshot;
	private static String lastSummary = "full reload";

	private SmartReload() {
	}

	public static void init(Path packsDir) {
		resourcePacksDir = packsDir;
	}

	/** The next client reload created this tick may be narrowed to what changed. */
	public static void armTicket(Source source) {
		if (InstantReloadConfig.get().smartReload) {
			ticket = new Ticket(source);
		}
	}

	public static String lastSummary() {
		return lastSummary;
	}

	/** Called from {@code SimpleReloadInstance.create} before listeners are sorted and started. */
	public static List<PreparableReloadListener> filter(List<PreparableReloadListener> listeners, ResourceManager manager) {
		Minecraft mc = Minecraft.getInstance();

		// Only the client's own resource reload: not the integrated server's data reload.
		if (mc == null || !mc.isSameThread() || !ReloadFilter.containsClientListener(listeners)) {
			return listeners;
		}

		Ticket used = ticket;
		ticket = null;
		PackSnapshot current;

		try {
			List<String> ids = manager.listPacks().map(PackResources::packId).toList();
			current = PackSnapshot.capture(ids, resourcePacksDir);
		} catch (RuntimeException e) {
			LOGGER.warn("Could not snapshot resource packs; doing a normal reload", e);
			snapshot = null;
			stash = null;
			lastSummary = "full reload";
			return listeners;
		}

		// A previous reload is still running, so we do not know the true "before" state.
		PackSnapshot previous = pending == null ? snapshot : null;
		List<PreparableReloadListener> result = listeners;
		boolean smart = false;

		if (used == null) {
			lastSummary = "full reload";
		} else if (previous == null) {
			lastSummary = "full reload (no earlier state to compare with)";
		} else {
			PackSnapshot.Diff diff = PackSnapshot.diff(previous, current);

			if (diff.everything()) {
				lastSummary = "full reload (could not tell what changed)";
			} else {
				ReloadFilter.Result plan = ReloadFilter.apply(diff.categories(), listeners);
				result = plan.listeners();
				smart = true;
				lastSummary = describe(diff.categories(), plan);

				if (InstantReloadConfig.get().debugLogging) {
					LOGGER.info("Smart reload ({}): changed={}, ran={}, skipped={}", used.source(), diff.categories(), plan.ran(), plan.skipped());
				}
			}
		}

		if (pending != null) {
			snapshot = null;
		}

		stash = new Stash(Thread.currentThread(), current, smart);
		return result;
	}

	/** Called when {@code SimpleReloadInstance.create} returned. */
	public static void onCreated(ReloadInstance instance) {
		Stash s = stash;
		stash = null;

		if (s == null || s.thread() != Thread.currentThread()) {
			return;
		}

		pending = new Pending(instance, s.snapshot());

		if (s.smart() && InstantReloadConfig.get().fastOverlay) {
			FastOverlay.arm();
		}
	}

	public static void onEndTick(Minecraft mc) {
		ticket = null;
		Pending p = pending;

		if (p != null && p.instance().isDone()) {
			pending = null;

			try {
				p.instance().checkExceptions();
				snapshot = p.snapshot();
			} catch (Throwable t) {
				// A failed reload makes vanilla roll back to default packs: our idea of "current" is wrong now.
				snapshot = null;
			}
		}
	}

	private static String describe(Set<Category> changed, ReloadFilter.Result plan) {
		if (plan.skipped().isEmpty()) {
			return "reloading everything (render assets changed)";
		}

		if (changed.isEmpty()) {
			return "nothing changed, only mod reloaders ran";
		}

		return "changed " + changed.toString().toLowerCase() + ", skipped " + plan.skipped().size() + " of "
				+ (plan.ran().size() + plan.skipped().size()) + " reloaders";
	}
}
