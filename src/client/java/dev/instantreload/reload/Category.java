package dev.instantreload.reload;

/** Coarse kinds of resource pack content, each mapped to the vanilla systems that consume it. */
public enum Category {
	/** {@code assets/<ns>/lang/**} */
	LANG,
	/** {@code assets/<ns>/sounds.json} and {@code sounds/**} */
	SOUNDS,
	/** {@code assets/<ns>/texts/**} (splashes etc.) */
	TEXTS,
	/** {@code assets/<ns>/font/**} */
	FONT,
	/** Textures, models, blockstates, items, atlases, shaders, particles ... everything render related. */
	VISUAL,
	/** Root-level files, {@code pack.mcmeta} (filters/overlays can change what is visible). Forces a full reload. */
	OTHER
}
