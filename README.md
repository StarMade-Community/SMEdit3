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
- Tool rail with Select, Move, Build, Paint, Erase, Picker, Fill (bucket), Line, Box and Sphere tools; the selection acts as a mask for every other tool
- Build orients wedges, corners and slabs from the clicked face, or uses a fixed orientation you rotate with a key
- Line, Box and Sphere drag out with a live preview, and respect hollow fill, brush size, slab and slope modes
- Brush panel: searchable block palette built from the game's block categories, block shape and slab, brush shape, size, fill mode and symmetry
- Multi-material brush: Shift-click to add materials, Ctrl-click to remove, mixed at random per block
- Double-click to flood-select a connected region of the same block
- Move gizmo for the selection or the whole entity, multi-level undo/redo, layers and scene panels
- Modern block shapes (wedges, corners, tetras, heptas), with LOD models for non-cube blocks
- Rail docking: dock any ship onto a rail, undock, set turret aim and rotator angles, drag docked objects from rail to rail, or dock a blueprint straight from the library
- Cross-sections: show only a slab of the model along X, Y or Z, edit inside it, and export each layer as a PNG
- Camo tool: paint hull in slanted bands, woodland or digital camouflage of two to four blocks (armor tiers can be mixed), with scale and rotation; slabs and shapes keep their form
- Built-in tools for generating, filling, hulling, smoothing, mirroring, replacing, painting text and images, and more

**Logic, weapons and displays**
- Block inspector: click a block to see what it controls and what controls it, plus its weapon setup, rail and display text; only the tabs that apply to the block are shown
- Types view: block counts and HP per type (optionally per shape), click a type to select every block of it, and right-click to replace, delete or use it as the brush
- Doors and activation: open or close a door group, all doors or selected doors, and switch lights, logic and activation modules on or off; new doors and lights start as the game places them
- Logic linking: link the selection to a block (the editor's C → V), unlink, or select everything a block is linked to
- Weapon linking: link and unlink a weapon computer's modules, and set its support and effect computers; like the game, a computer used as support or effect leaves the core's hotbar and returns when freed
- Display editor: edit display module text with a live preview, the game's full tag list, color and font-size pickers, and its character limit

**Viewing**
- Vulkan renderer (MoltenVK on macOS) with OpenGL and software fallbacks, with lighting and shadow maps
- Perspective, orthographic and first-person cameras, plus axis-aligned 2D views
- Split and quad viewports (Top, Front, Side and Perspective panes), each with its own camera
- Textured, untextured and wireframe shading, switchable from a quick-action strip in the viewport
- Swappable sky backgrounds, including StarMade-style procedural nebulae
- Render Image: save the current view as a picture
- Dockable panels with layout presets, restored on startup; panel split positions are remembered too
- Customizable key bindings for menu commands, tools, operations and the fly camera (Preferences › Keymap), with SMEdit, Blender-like and Maya-like presets and conflict warnings
- Control hints for the active tool in the status bar
- Snap steps for the Move tool (Shift for fine steps, Ctrl to drag freely, step sizes in Preferences › Snapping), plus keys to nudge one block, turn an entity 90°, rotate the brush's block orientation and cycle the slab step

**Import and export**
- Convert a 3D model (OBJ, VRML, DAE) to a draft for the game's drafting tools, simplified to fit and mirrored where the model is, ready to save as a blueprint
- Mesh import with voxelization and shape refinement (slopes and corners, not stair-steps)
- StarMade templates (`.smtpl`), OBJ, DAE and image export
- Image to Stencil: turn a picture into a design for the game's Paint tool, saved where its Load list finds it (one simplified stencil, or a full-detail set to paste in order)

**Scripting and plugins**
- Python 3 scripting with a Blender-style console and the `smedit` API (GraalPy, downloaded on first use)
- Script editor, startup scripts, and script-defined menu items
- Plugin discovery via `ServiceLoader` (`META-INF/services`)

**Distribution**
- `.msi` / `.deb` installers bundling Java 25, an in-app updater, and in-app bug reporting
- Documentation site with tutorials, plus architecture and StarMade-compatibility references

## License

Apache License 2.0 - See [LICENSE](LICENSE) file for details.
