<img src="packaging/SMEdit.png" alt="SMEdit3 icon" width="128" align="right">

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

Run the [Release workflow](.github/workflows/release.yml) manually with a version like `3.0.1`. It builds the fat jar plus `.dmg` / `.msi` / `.deb` installers (each bundling Java 25) and publishes them as GitHub Release `v3.0.1`:

```bash
gh workflow run release.yml -f version=3.0.1
```

Or package and publish from your own machine (this OS's installer only; rerun on another OS to add its installer):

```bash
scripts/release.sh 3.0.1
```

## Features

**Blueprints**
- Opens and saves the current `.smd3` blueprint format (32³ / v6 and v7), and opens older blueprints too, migrating them the way the game does
- Keeps everything the editor doesn't touch: logic/control connections, rails, docks, AI, cargo, text, mod blocks (`modmappings.smbmm`), and the blueprint's type and classification
- Docked children (turrets, docked ships, nested docks) load where they sit on their rails and save back, including on Save As
- Finds your StarMade install automatically, with block colors sampled from the game's own textures

**Editing**
- Brush panel: block and brush shape, size, fill mode and symmetry
- Move gizmo, multi-level undo/redo, layers and scene panels
- Modern block shapes (wedges, corners, tetras, heptas), with LOD models for non-cube blocks
- Rail docking: dock any ship onto a rail, undock, set turret aim and rotator angles, drag docked objects from rail to rail, or dock a blueprint straight from the library
- Cross-sections: show only a slab of the model along X, Y or Z, edit inside it, and export each layer as a PNG
- Built-in tools for generating, filling, hulling, smoothing, mirroring, replacing, painting text and images, and more

**Viewing**
- Vulkan renderer (MoltenVK on macOS) with OpenGL and software fallbacks, and automatic discrete-GPU use on hybrid-graphics laptops
- Perspective, orthographic and first-person cameras, plus axis-aligned 2D views
- Dockable panels with layout presets, restored on startup

**Import and export**
- Mesh import with voxelization and shape refinement (slopes and corners, not stair-steps)
- StarMade templates (`.smtpl`), OBJ, DAE and image export

**Scripting and plugins**
- Python 3 scripting with a Blender-style console and the `smedit` API (GraalPy, downloaded on first use)
- Script editor, startup scripts, and script-defined menu items
- Plugin discovery via `ServiceLoader` (`META-INF/services`)

**Distribution**
- `.dmg` / `.msi` / `.deb` installers bundling Java 25, an in-app updater, and in-app bug reporting
- Documentation site with tutorials, plus architecture and StarMade-compatibility references

## License

Apache License 2.0 - See [LICENSE](LICENSE) file for details.
