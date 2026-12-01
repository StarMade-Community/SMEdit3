SMEdit3
=======

[![Build](https://github.com/StarMade-Community/SMEdit3/actions/workflows/build.yml/badge.svg)](https://github.com/StarMade-Community/SMEdit3/actions/workflows/build.yml)

A Java-based GUI editor for editing entities (ships, stations, planets) for the game StarMade.
Original SMEdit by bobbybighoof, tambry, and csnewman.

## Requirements

- **Java 25** or higher
- 4GB RAM recommended

## Building

```bash
./gradlew build
```

## Running

```bash
./gradlew run
```

## Releasing

Push a `v`-prefixed version tag. [release.yml](.github/workflows/release.yml) then builds the fat jar plus `.dmg` / `.msi` / `.deb` installers (each bundling Java 25) and publishes them as a GitHub Release:

```bash
git tag v3.0.1 && git push origin v3.0.1
```

## Roadmap

### Completed
- ✅ Gradle build system
- ✅ Java 25 upgrade (matches StarMade master)
- ✅ Consolidated to standard Gradle structure (single module)
- ✅ Consolidated library folders into Gradle/Maven dependencies (LWJGL 3.3.6, FlatLaf, JUnit); removed the vendored LWJGL SDK and other dead code
- ✅ Builds and runs on Java 25 — **Vulkan renderer** (MoltenVK on macOS) with OpenGL and software fallbacks, with automatic discrete-GPU offload on hybrid-graphics laptops
- ✅ StarMade install auto-discovery + manual folder picker
- ✅ Reads **and writes** the current `.smd3` blueprint format (32³ / v6) plus v5 header/meta and v0 logic — opens and saves modern blueprints
- ✅ Preserves a ship's logic/control-element connections on round-trip save
- ✅ Block colors sampled from the game's own textures and cached to disk
- ✅ Reworked plugin system — the in-tree tools (edit/import/export/generate/select) are registered and surfaced in the menus
- ✅ UI style modernization — FlatLaf dark theme
- ✅ Test suite + CI — JUnit coverage of the format/save/plugin core (with bundled blueprint fixtures), GitHub Actions build, and a published docs site
- ✅ Improved documentation — MkDocs site plus architecture and StarMade-compatibility references
- ✅ Modern block shapes (wedges, corners, tetras, heptas) read from `BlockConfig.xml`, with LOD models for non-cube blocks
- ✅ Byte-for-byte preservation of modern `meta.smbpm` — rails, docks, AI, cargo and text survive a save
- ✅ Editing tools — brush panel (block/brush shape, size, fill mode, symmetry), move gizmo, multi-level undo/redo, layers and scene panels
- ✅ Camera options — reset, first-person mode, orthographic projection
- ✅ Panel layout presets / workspaces, with the last layout restored on startup
- ✅ Plugin discovery via `ServiceLoader` (`META-INF/services`)
- ✅ Model importing — mesh voxelization with shape refinement (slopes/corners instead of stair-steps)
- ✅ Template import/export (StarMade `.smtpl`)
- ✅ Python 3 scripting — Blender-style console and `smedit` API (GraalPy, downloaded on first use), replacing macros
- ✅ Release pipeline — `.dmg` / `.msi` / `.deb` installers, in-app auto-updater, and in-app bug reporting
- ✅ Dead-code cleanup — ~5k lines of unused legacy JGL rendering classes removed
- ✅ Blueprint type detection — ships, stations, shops, asteroids and planets keep their type and classification (e.g. Mining, Shipyard) through open and save
- ✅ Mod blocks — `modmappings.smbmm` travels with the blueprint on save, and mod block names show in the block info panel
- ✅ Axis-aligned 2D views (front/back/top/bottom/sides) under View → 2D View
- ✅ Typed plugin classifications — `EntityType` / `Subtype` enums and a `Classification` record replace the `int[][]` arrays
- ✅ Startup loads the StarMade install off the Swing EDT
- ✅ Logging — `System.out`/`printStackTrace` calls routed through `java.util.logging` (outside the vendored vecmath)

### In Progress / Planned
- 🟡 Editable rail docking (rails are preserved, but not modeled or editable)
- 🟡 View/edit/export cross-sections
- 🟡 Modernize UI assets
- 🟡 Python scripting extras — startup scripts, script-defined menu items, a built-in script editor

## License

Apache License 2.0 - See [LICENSE](LICENSE) file for details.
