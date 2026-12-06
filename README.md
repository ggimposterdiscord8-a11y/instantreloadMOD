# Instant Reload (Fabric, Minecraft 26.3)

Reload only what a changed resource pack actually touches, make the Resource Packs **Done** button near-instant, and
never download or enable the same server resource pack twice. Client-side only. Needs only Fabric API.

## Build

Requires **JDK 25**.

```
./gradlew build          # jar in build/libs/instantreload-1.0.0.jar
./gradlew runClient      # dev client
```

Versions (all from the official `fabric-example-mod` for 26.3): Loom `1.19-SNAPSHOT`, Fabric Loader `0.20.1`,
Fabric API `0.169.0+26.3`, Gradle 9.8.2. Mappings are Mojang's, no remapping (26.x is unobfuscated).

## Features

### Smart reload (Done button and `/instantreload`)
On Done (when your pack selection changed) and on `/instantreload`, the mod compares the pack stack with the state after
the last successful reload, per content kind, using CRC/size for zips and size/mtime for folder packs:

| Changed content in packs | Reloaded |
|---|---|
| `lang/` only | language manager only |
| `sounds.json` / `sounds/` only | sound manager only (no audio engine restart otherwise) |
| `texts/` only | splash texts only |
| `font/` only | fonts only |
| any texture, model, blockstate, item, atlas, shader, particle ... | everything except language, sounds, splashes |
| `pack.mcmeta` / unknown root files / an unreadable pack | full reload |

Reordering packs marks the content kinds of the moved packs as changed. Reloaders added by other mods always run.

**Honest limit:** Minecraft cannot unload one pack's textures from the atlases, so a texture/model change still rebuilds
the whole render side. The big wins are: lang/sound/font/text-only changes, and skipping the ~2 s loading-overlay
fade-out after every smart reload.

Reloads **not** caused by a pack change (language switch, mipmap/graphics options, F3+T, server packs, game start) are
left as normal vanilla full reloads on purpose, because there the listeners must run even though no pack changed.

### `/instantreload`
- `/instantreload` smart reload
- `/instantreload full` vanilla full reload
- `/instantreload importpacks` move captured server packs into `resourcepacks/` now

### Server resource packs
1. **Capture**: every pack a server makes you download is copied to `server_downloaded_packs/` as
   `<pack.mcmeta description> [server] <hash8>.zip`.
2. **Auto-import**: on the next game start (PreLaunch, before Minecraft scans the folder) the files are moved into
   `resourcepacks/`. Duplicates (same SHA-1) are dropped, name clashes get ` (2)`.
3. **Skip**: when a server asks for a pack you already have in `resourcepacks/` *and enabled*, the mod answers the server
   itself (accepted, downloaded, loaded), so there is no download and no reload.

Identity is the **SHA-1 of the zip** (that is what the server sends). `pack.mcmeta` is read for the file name and logs,
but it is not unique (many packs share a description), so it is deliberately not used as the identity.

## Config: `config/instantreload.json`
`smartReload`, `fastOverlay`, `captureServerPacks`, `skipAlreadyLoadedServerPacks`, `moveCapturedPacksOnStartup`,
`debugLogging` (all `true` except `debugLogging`).

## Not verified against a real 26.3 jar
This was written without being able to download Minecraft, so these were checked against the 26.3 sources of Fabric API
and NeoForge but **not run in-game**. At startup the mod logs a WARN for any of the first three that is missing:

- `ClientCommonPacketListenerImpl#handleResourcePackPush(ClientboundResourcePackPushPacket)` (server pack capture/skip)
- `Options#updateResourcePacks` (Done-button smart reload)
- `LoadingOverlay#fadeOutStart` (fast overlay)
- `Minecraft#reloadResourcePacks()` (used by `/instantreload`; a compile error here means it was renamed)
- `ServerboundResourcePackPacket.Action` constants (built reflectively; if absent only the skip feature is disabled)
- vanilla's download cache folder (`downloads/` or `server-resource-packs/`; both are searched)

If a mixin fails to apply, the game log shows it; every injection is `require = 0` so it degrades to vanilla behaviour
instead of crashing. Use `javap -p` on the 26.3 client jar to check any of the above.
