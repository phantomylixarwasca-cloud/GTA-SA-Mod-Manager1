# GTA SA Mod Manager

Independent Android utility for inspecting and managing user-supplied mods for the classic GTA San Andreas Android edition.

The 0.3.x line adds recursive ZIP/RAR classification and read-only inspection of GTA SA OBB packages, preliminary file-header checks, proposed destinations, duplicate/conflict warnings and a local installation plan. The 0.4.x line adds structured modpack modules, save-game management and copyable diagnostics. Version 0.5.0 adds a bounded, reversible installer for CLEO scripts and selected complete Nude CJ `player.img` / TEXDB cache replacements. Version 0.6.0 adds verified DFF and IFP entry replacement inside private rebuilt IMG VER2 copies, using the installed game's OBB as the base and CLEO Android file-swap as the override mechanism. The original OBB and IMG files are never modified. It does not install CLEO itself. The destination is `/sdcard/cleo/sa/` and requires a compatible CLEO Android installation with file-swap support. AML's `mods/` directory is not treated as a generic file-mod folder: AML loads native `.so` plugins there. Recognized PNG source textures are decoded and imported into the matching Android TEXDB cache. Unmatched DFF references, ambiguous IMG names, unsupported formats and incomplete cache groups are rejected or left unresolved rather than copied blindly. OBB files and original IMG/TEXDB containers are never modified. ZIP/RAR analysis and staging are bounded to 512 MiB decompressed and 10,000 entries. Installation backs up replaced files in app-private storage and supports guarded rollback; uninstalling the app removes those private backups. No game assets or credentials are included.

Version 0.7.1 fixes destination inference for explicit mod-author folder names such as "Replace In Gta3.img" and "Import To Gta3.txt". These explicit instructions take precedence over generic names such as "Skins". DFF/IFP resources are assigned to IMG containers. Version 0.7.2 adds the separate TXD-to-TEXDB conversion path, so TXD dictionaries are no longer inserted into an IMG. Recognized source PNG groups for bills, magazines, paintings, poker screens, murals, radar, sex-shop textures and CJ-house textures are routed to their GTA3/GTA_INT TEXDB caches. Ambiguous folders remain unresolved rather than guessed.

The Android debug APK is built on standard public GitHub-hosted Linux runners; see Actions artifacts. Unofficial project; not affiliated with Rockstar Games.

## 0.7.6 — DFF texture audit, per-model isolation and PNG import

The installer now reads material texture names from each DFF and pairs them with same-basename TXD dictionaries and model-scoped PNG source images. When a DFF's texture is supplied by its paired TXD/PNG, the installer generates a deterministic model-specific texture name, rewrites the DFF material reference, and imports the source pixels under that exact name. This prevents unrelated TXD dictionaries from overwriting one another in the shared Android TEXDB namespace. It also corrects known case-only name differences without renaming the original base-game texture entry.

PNG source textures are decoded into RGBA pixels (8-bit RGB/RGBA, palette, grayscale and supported PNG filters), preserving alpha and producing the TEXDB mip chain. The installer maps explicit GTA3/GTA_INT import instructions and conservative known folder groups; ambiguous sources are not guessed.

Before installation, every texture reference found in the selected DFFs is checked against the imported TXD/PNG sources or the base TEXDB cache. A case-only base-cache match is copied into a separate manifest/TOC record with the exact DFF name. If a required texture is missing or cannot be verified across the available GPU cache variants, preparation stops before GTA SA is modified. DFF chunk sizes are recalculated when names change, including recovery of a known malformed clump-STRUCT size found in released mods.

The original OBB/TEXDB files remain untouched. Generated files are staged privately, installed through the existing file-swap mechanism, backed up before replacement and eligible for guarded rollback. The CI debug APK is published as SA-Mod-Manager-0.7.6-debug.apk.

## 0.7.5 — Dynamic TEXDB storage capacity

Removes the arbitrary 1 GiB converted-texture budget. The importer now checks actual usable storage incrementally before appending texture data and again before writing the final manifest, TOCs and optional thumbnails. It also checks available storage before copying each base DAT file. If storage is insufficient, preparation stops with the required and available space reported; original GTA SA OBB/cache files remain untouched.

A hard format boundary remains: each mobile TEXDB DAT is limited to 2 GiB because its TOC uses signed 32-bit offsets and a negative value represents a missing texture. This is a file-format/indexing constraint, not an arbitrary storage budget. ZIP/RAR source staging retains its separate decompression safety limits.

The CI debug APK is published as `SA-Mod-Manager-0.7.5-debug.apk`.

## 0.7.4 — Per-GPU TEXDB size accounting

The TXD importer now applies its 1 GiB conversion budget independently to each GPU cache variant (.dxt, .etc, .pvr). The same texture record is written once per variant, so multiplying the budget calculation by the number of variants incorrectly rejected otherwise-valid multi-variant modpacks. Each DAT file still retains its independent 2 GiB safety limit, and all available GPU variants are preserved.

The CI debug APK is published as `SA-Mod-Manager-0.7.4-debug.apk`.

## 0.7.3 — TEXDB hash-collision fix

The importer now allows distinct texture names to share the same 16-bit TEXDB hash. Each texture remains in its own manifest/TOC slot, and thumbnail records are paired by manifest order. This matches collisions already present in shipped game caches and prevents valid modpacks from being rejected during preparation.

The CI debug APK is published as `SA-Mod-Manager-0.7.3-debug.apk`.

## 0.7.2 — TXD dictionaries converted into mobile TEXDB

TXD files are no longer inserted into gta3.img. The installer decodes supported RenderWare D3D8/D3D9 TXD textures (DXT1/DXT3/DXT5, BGRA/RGB and supported 16-bit/paletted formats), then imports the resulting pixels into the matching Android TEXDB cache (gta3, gta_int, player or cutscene). It updates the cache manifest and the available .dat/.toc variants, plus valid .tmb thumbnail tables. The original OBB and original cache files remain untouched; generated cache files are installed through CLEO Android file-swap and existing destinations are backed up.

The initial mobile cache writer uses RGBA32 records with a complete mip chain for broad format compatibility. This is less storage-efficient than DXT/ETC compression, so the resulting TEXDB overlay can be larger. Unsupported TXD platforms or pixel formats stop preparation with an explicit error rather than silently producing white models. DFF/IFP resources continue to be integrated into private IMG VER2 copies.

## 0.7.1 — Explicit IMG folder mapping and source-texture diagnostics

Recognizes explicit destination hints embedded in folder names, including "Replace In Gta3.img", "Import To Gta3.txt" and "Import To Gta_Int.txt", before considering generic directory labels such as "Skins". This corrects ped-model and TXD assignment for modpacks that explicitly target gta3.img. Explicit conflicts remain unmapped. Image folders for bills, magazines, paintings, poker screens, murals, radar and sex-shop textures are identified as source textures and counted separately from installable files; they are not copied as loose PNG files and still require compatible Android TEXDB conversion. The plan also reports mission SCM/IMG replacements separately without applying them automatically.

## 0.3.0 — Android access diagnostics

Uses the official Shizuku API 13.1.5 and a dedicated non-daemon UserService. The only privileged operation exposed is a bounded diagnostic of the current user's external GTA SA classic directories. No shell command interface, arbitrary path API, or internal private app access. Read-only by default. An explicitly confirmed temporary-file write/read/delete probe is optional; original game files are never overwritten. Android 17 compatibility must be validated on a physical device. Full storage permission is optional and does not override Android's per-app restrictions. See https://github.com/RikkaApps/Shizuku-API for API documentation.


## 0.3.1 — Android_unprotected path discovery

Adds diagnostics for both standard Android/data and Android/obb and the user-confirmed Android_unprotected/data and Android_unprotected/obb layouts. Missing paths are reported as absent rather than permission failures. Scans are bounded to 5,000 entries, samples up to 20 candidate files, and optional write probes create/read/delete only a unique temporary file in existing game data directories. No game files are changed.


## 0.3.2 — Read-only OBB inspector

Adds a Shizuku UserService method that opens the user's GTA SA expansion OBBs as ZIP archives without extracting or modifying them. It reports entry counts and bounded matches for IMG, TXD, DFF, IFP, TEXDB and configuration resources. It samples only the first eight bytes of a small number of IMG entries, caps directory-entry enumeration at 100,000 and limits displayed matches to 100. Original OBBs are never modified.


## 0.3.3 — Nested IMG v2 directory inspection

The OBB inspector now parses the VER2 header and 32-byte directory records of IMG archives contained inside the OBB ZIP entries. It reports nested DFF, TXD, COL, IFP, IPL, IDE and other entry names, counts, and basic sector-range validation. It reads only the IMG header and directory table; it does not extract model or texture payloads and never modifies OBB files. Small TEXDB text metadata samples are displayed for format identification. Parser tests cover valid headers, streaming-size handling, out-of-range entries, invalid signatures and truncated tables.


## 0.3.4 — Android resource container map

Uses the inspected Android OBB layout as the canonical target map for explicit ZIP paths: `anim/anim.img`, `anim/cuts.img`, `texdb/cutscene.img`, `texdb/gta3.img`, `texdb/gta_int.img`, and `texdb/player.img`. Explicit model, collision and animation paths inside these containers are mapped to their Android locations. Standalone DFF files remain review-only until their base container is identified; texture cache groups remain review-only. No OBB is modified and no mod is installed automatically.


Observed Android OBB inventory (device scan, 2026-12-03): `anim/anim.img` (133 IFP), `anim/cuts.img` (444 IFP/CUT/DAT), `texdb/cutscene.img` (317 DFF), `texdb/gta3.img` (13,557 entries), `texdb/gta_int.img` (1,967 entries), and `texdb/player.img` (152 DFF). These are observed containers, not permission to overwrite OBB contents. The installer remains preview-only pending a verified ModLoader destination and a reversible write strategy.

The ZIP classifier maps only explicit known IMG container paths and leaves ambiguous IFP files in review instead of guessing a standalone destination.


## 0.3.5 — ZIP and RAR import

The import picker and catalog now accept `.zip` and single-volume `.rar` packages. ZIP scanning remains streaming. RAR scanning uses Junrar 8.1.2 (Java; RAR formats through RAR7) against a temporary copy in the app cache, then removes that temporary copy after analysis. RAR payloads are decoded sequentially into a bounded discard stream that retains only the first 16 bytes needed for file classification; no archive entries are written to shared storage or to GTA SA.

RAR safeguards: maximum compressed archive 1 GiB; maximum 10,000 entries; maximum 128 MiB per uncompressed entry; maximum 512 MiB total decoded data. Password-protected and multi-volume RARs are reported as unsupported in this version. Broken headers, unknown-size entries, and entries beyond the limits abort analysis. Import remains a preview only and does not modify game files.

Junrar is distributed under the UnRAR license. This application uses it only to read and extract RAR contents for inspection; it does not implement RAR compression or create RAR-compatible archives. The license notice is bundled at `app/src/main/assets/licenses/JUNRAR-UNRAR-LICENSE.txt`.

RAR5 multivolume archives are rejected by inspecting the RAR5 main-volume header, in addition to checking split-entry flags.


## 0.3.6 — Informational assets vs. installable mod files

The ZIP and RAR inspectors now classify common showcase images (for example `Evo1.png` / `Evo2.png`, preview, screenshot, render, cover, logo and thumbnail names) and images inside documentation/preview folders as informational. README, license, changelog, credits and documentation files are also informational. These entries are listed separately as “Material informativo — se omite de la instalación” and excluded from the probable/review/blocked counts and actionable file preview.

Ambiguous root-level images and images in texture folders are not silently discarded: they remain under review as possible source textures. The archive summary still counts all entries and reports the informational total. Both ZIP and RAR inspectors retain this distinction.


## 0.3.7 — DFF/TXD package analysis and OBB inventory matching

The read-only OBB scanner now extracts a compact local index of resource names from the supported IMG VER2 containers: `anim/anim.img`, `anim/cuts.img`, `texdb/gta3.img`, `texdb/gta_int.img`, `texdb/player.img`, and `texdb/cutscene.img`. Only safe directory names with valid sector ranges and DFF/TXD/COL/IFP extensions are stored in app preferences; IMG payloads and OBB files are not extracted or modified. The inventory is returned through the existing Shizuku scan response and stored locally by the app.

ZIP and RAR analysis now validates the top-level RenderWare DFF/TXD chunk type and declared payload length against the actual entry size. It groups a DFF with an exact-basename TXD and numbered TXDs (for example `sentinel1.txd` through `sentinel6.txd`). Numbered files are described only as possible paintjob variants inferred from naming; their actual texture content is not decoded.

For each DFF, the report compares the exact entry name with the saved OBB IMG inventory and reports the container if found. If no inventory or exact match exists, the destination remains unresolved instead of guessing. It explicitly warns that Android TEXDB cache groups (`.dat/.tmb/.toc`) are not interchangeable with standalone RenderWare TXD files. No installation, conversion, IMG rebuild, OBB write, or backup operation is performed in this release.


## 0.3.8 — Direct Android_unprotected access (Shizuku optional)

The default access path now runs inside the app process using ordinary Java file APIs against the user's shared-storage profile. The app checks and displays the Android all-files access state and whether these locations are visible:

- `Android_unprotected/data/com.rockstargames.gtasa`
- `Android_unprotected/obb/com.rockstargames.gtasa`

The primary actions run the direct path diagnostic, the explicitly confirmed temporary write/read/delete probe, and the OBB/IMG v2 scanner without starting Shizuku. The existing `MANAGE_EXTERNAL_STORAGE` declaration is used for the Android special access settings page. The user must grant that permission where Android requires it; this is not silently requested or assumed.

Shizuku is now initialized lazily only when the user deliberately selects one of the clearly labelled optional fallback actions. It is not queried, permission-requested, or bound during normal startup, diagnostics, or direct OBB scans. The app does not automatically write to game files; the only write probe is temporary and requires confirmation.
 
## 0.3.9 — Copyable reports and ModLoader discovery

The ZIP/RAR catalog displays the generic label `GTA SA Modpack` rather than the selected archive filename. Each mod entry offers a full-report copy action so long package analyses can be pasted into a support chat without screenshots. The access diagnostic also labels its clipboard action explicitly.

The package classifier distinguishes source texture images stored under texture/import folders from showcase images and documentation. Explicit import folders and recognized texture groups route supported PNG sources to Android TEXDB conversion; ambiguous groups remain excluded.

Adds a read-only ModLoader probe for `configs/ModLoaderCore.ini` and likely loader/mod directories under the game data tree. It copies the configuration contents into the diagnostic, bounded to 128 KiB and 200 lines, and reports directory candidates as unverified. It does not assume that a folder is an active ModLoader target. No installation, backup, replacement, uninstallation, or OBB/IMG/TEXDB modification is enabled until the actual configuration and supported target are confirmed.


## 0.4.0 — Modpack modules and separate save-game detection

Adds a structure pass over ZIP and RAR entry paths. A common GTA SA Modpack wrapper folder is normalized before grouping. Files under a Photos or Photo directory are excluded entirely from actionable counts and module previews, regardless of extension. Other documentation and recognized showcase assets remain informational.

Files inside Optional/ are grouped by their immediate optional folder. The Nude CJ/CJ BD and Nude CJ/CJ HD folders are exposed as mutually exclusive alternatives and are not selected by default. Remaining reviewable resources form the main-content module, selected by default. The module selector saves a local plan and supports copying the selected plan; it does not install or copy archive files.

Recognized save-game files (including GTASAsfN.b and save extensions inside known save/partida folders) are separated into a dedicated Save Games module. They are not mixed with mod files or selected for mod installation. The archive URI read permission is retained for later, explicit import work. No save-game destination is assumed, and no backup, replacement, restore, export, or game-file write is enabled in this release.


## 0.4.1 — Read-only save-game discovery

Adds a dedicated Save Games panel that searches the user's Android_unprotected game-data tree for recognized GTA SA save files. The search is bounded by depth and entry count, ignores Photos directories, and reports relative paths and file sizes only. It does not read save contents or create, copy, replace, or delete files.

The detected path is evidence for a later explicit import/export workflow; it is not treated as a confirmed install target. Save-game import, export, backup and restore remain disabled until a real destination is verified and the user confirms each write.


## 0.4.2 — Explicit save-game backup, export and restore

Uses the observed Android_unprotected/data/com.rockstargames.gtasa/files/ directory as the save location only after the read-only device scan identified it. The save manager lists standard GTASAsfN.b slots in that existing directory; it does not create an unverified game path. Users can export a selected save through Android's document picker, create local private backups, restore a selected local backup, or import a save file whose name matches GTASAsfN.b.

Before replacing an existing slot, the manager creates a uniquely named private backup and verifies its byte count. Restore writes to a temporary file in the same existing files/ directory and moves it into place only after a bounded copy completes. Local backups are stored under the app's private files directory; uninstalling the app removes them, so export important saves to user-selected storage. Save transfers are limited to 16 MiB, empty files and unsafe names are rejected, and all restore operations require explicit confirmation. The app never edits OBB, IMG or TEXDB files. Close GTA SA before importing or restoring a save. Tests cover discovery, backup, export, overwrite protection, restore, path/name validation and size limits.


## 0.5.0 — Reversible automatic installation (limited subset)

Adds an explicit **Install compatible modules** action after the user selects modules in the plan. The installer reopens the persisted ZIP or single-volume RAR source, stages supported files in the app cache, validates sizes and paths, and only then asks for confirmation. ZIP and RAR use the same fixed destination mapping; archive paths are never used directly as filesystem destinations.

Supported targets under the documented CLEO Android file-swap root `/sdcard/cleo/sa/`:

- `Cleo Mods/*.csa` and `*.csi` scripts.
- `*.fxt` files only when a same-basename `.csa` or `.csi` exists in the selected content.
- In one selected Nude CJ BD or HD alternative: `player.img` maps to `texdb/player.img`; complete `player` / `playerhi` PVR, DXT or ETC cache groups map beneath `texdb/`. The IMG VER2 directory table is checked before writing, and each cache format requires its `.dat`, `.tmb` and `.toc` files.

Everything else remains excluded from this first installer, including loose DFF/TXD models (they require IMG entry injection), source PNG/DDS textures (they require TEXDB conversion), unmatched FXT files, photos, documentation, save games, and unknown resources. No OBB, IMG or TEXDB original is edited. AML's `mods/` folder is reserved for native `.so` plugins and is not used as a destination for loose game assets.

The installer writes only to the CLEO file-swap directory and does not install or verify the CLEO library. The folder may be created if absent; creating it does not prove CLEO is installed or active. Before replacing a target, the app copies the previous file into a unique private backup directory. Writes use temporary files and replace only after size verification. If a transaction fails, already-applied files are rolled back. The app records SHA-256 hashes and the backup manifest; manual changes made after installation are preserved during rollback rather than overwritten. Backups are private to the app and are removed if the app is uninstalled.

This is an initial on-device test path, not a promise that every modpack file is installable. Actual activation depends on the installed CLEO version, the game's file-swap compatibility, and the selected module.


## 0.6.0 — DFF, TXD and IFP resource installation

The installer now uses the saved read-only OBB IMG inventory to resolve exact resource names to one supported base container. Selected DFF and TXD replacements are matched by exact filename to a unique entry in `texdb/gta3.img`, `texdb/gta_int.img`, `texdb/player.img` or `texdb/cutscene.img`. IFP animation replacements are matched to a unique entry in `anim/anim.img` or `anim/cuts.img`. If the same filename exists in multiple containers, or no exact base entry exists, the resource is excluded instead of guessed.

For each affected container, the app reads the IMG VER2 file from a readable ZIP-based OBB, builds a private replacement copy in app cache, replaces only the selected entries, preserves the remaining directory and payload entries, validates offsets and sector ranges, and then installs the rebuilt IMG under the matching relative path in CLEO's file-swap directory. The original OBB and original IMG files are read-only throughout. The resulting full IMG override is backed up and can be reverted using the same SHA-256 guarded rollback manifest as other installed files.

Supported resource types in this release:
- RenderWare `.dff` model replacements with a validated DFF chunk header.
- RenderWare `.txd` texture dictionary replacements with a validated TXD chunk header.
- `.ifp` animation replacements with a recognized `ANPK` or `ANP3` header.

The base container must be uniquely identified by the OBB inventory. This release replaces existing entries only; it does not add new names to an IMG, install standalone new vehicles, infer an ambiguous container, or modify IMG files in place. Source `.png`, `.dds`, `.tga` and other loose images still require conversion to a supported Android texture format and are not installed. The user must run the OBB/IMG inventory scan before importing/using this feature. The generated full IMG overrides can be large; ensure sufficient free storage before confirming installation.


## 0.7.0 — Add new IMG resources

Version 0.7.0 extends the 0.6.0 replacement-only IMG builder. The installer can now add new .dff, .txd and .ifp entries to a rebuilt IMG VER2 directory, as well as replace existing entries. New entries are assigned only when the archive path explicitly identifies a supported IMG container or its folder structure provides a recognized destination hint: Cars/Vehicles and common world assets map to texdb/gta3.img; interior assets map to texdb/gta_int.img; player/CJ/skin assets map to texdb/player.img; animation folders map to anim/anim.img; cutscene animation folders map to anim/cuts.img.

When a resource name already exists in one unique container from the OBB inventory, the installer replaces that entry. When it does not exist, the installer adds a new directory entry to the selected IMG. If a name occurs in multiple containers, or its folder provides no safe destination hint, the resource is excluded rather than guessed. IMG names are limited to 24 single-byte characters by the VER2 directory format. The OBB scanner also recognizes supported IMG paths nested under a prefix inside the OBB.

The install preview now reports the number of DFF/TXD/IFP candidates detected, the number assigned, the saved IMG inventory size, replacements, planned additions and unresolved resources. This release still does not convert PNG/DDS/TGA images into Android TEXDB caches, edit IDE/handling configuration automatically, or guarantee that every modpack-specific dependency is present. Original OBB and IMG files remain read-only.
