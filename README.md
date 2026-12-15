<h1 align="center"><img src="docs/images/logo-wordmark.png" alt="SMEdit3" width="440"></h1>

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

## Features

**Blueprints**
- Opens and saves the current `.smd3` blueprint format (32³ / v6 and v7), and opens older blueprints too, migrating them the way the game does
- Keeps everything the editor doesn't touch: logic/control connections, rails, docks, AI, cargo, text, mod blocks (`modmappings.smbmm`), and the blueprint's type and classification
- Docked children (turrets, docked ships, nested docks) load where they sit on their rails and save back, including on Save As
- Finds your StarMade install automatically, with block colors sampled from the game's own textures

**Scenes**
- Open several blueprints into one scene: each opened blueprint is added beside the others, and you pick which one to edit while the rest stay visible around it
- Scene outliner to rename, hide, group, export or delete objects
- Import more blueprints into the current scene from the outliner
- Save the whole scene as a `.smedit` file and open it again later, with every object, group and dock intact

**Editing**
- Brush panel: block and brush shape, size, fill mode and symmetry
- Move gizmo, multi-level undo/redo, layers and scene panels
- Modern block shapes (wedges, corners, tetras, heptas), with LOD models for non-cube blocks
- Rail docking: dock any ship onto a rail, undock, set turret aim and rotator angles, drag docked objects from rail to rail, or dock a blueprint straight from the library
- Cross-sections: show only a slab of the model along X, Y or Z, edit inside it, and export each layer as a PNG
- Built-in tools for generating, filling, hulling, smoothing, mirroring, replacing, painting text and images, and more

**Logic, weapons and displays**
- Block inspector: click a block to see what it controls and what controls it, plus its weapon setup and rail
- Logic linking: link the selection to a block (the editor's C → V), unlink, or select everything a block is linked to
- Weapon linking: link and unlink a weapon computer's modules, and set its support and effect computers; like the game, a computer used as support or effect leaves the core's hotbar and returns when freed
- Display editor: edit display module text with a live preview, the game's full tag list, color and font-size pickers, and its character limit

**Viewing**
- Vulkan renderer (MoltenVK on macOS) with OpenGL and software fallbacks
- Perspective, orthographic and first-person cameras, plus axis-aligned 2D views
- Dockable panels with layout presets, restored on startup
- Customizable key bindings for menu commands, tools, operations and the fly camera (Preferences › Keymap), with SMEdit, Blender-like and Maya-like presets and conflict warnings
- Control hints for the active tool in the status bar
- Snap steps for the Move tool (Shift for fine steps, Ctrl to drag freely, step sizes in Preferences › Snapping), plus keys to nudge one block, turn an entity 90°, rotate the brush's block orientation and cycle the slab step

**Import and export**
- Mesh import with voxelization and shape refinement (slopes and corners, not stair-steps)
- StarMade templates (`.smtpl`), OBJ, DAE and image export

**Scripting and plugins**
- Python 3 scripting with a Blender-style console and the `smedit` API (GraalPy, downloaded on first use)
- Script editor, startup scripts, and script-defined menu items
- Plugin discovery via `ServiceLoader` (`META-INF/services`)

**Distribution**
- `.msi` / `.deb` installers bundling Java 25, an in-app updater, and in-app bug reporting
- Documentation site with tutorials, plus architecture and StarMade-compatibility references

## License

Apache License 2.0 - See [LICENSE](LICENSE) file for details.
