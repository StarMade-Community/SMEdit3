# SMEdit3

A Java desktop editor for **StarMade** blueprints — ships, stations, and planets.
Open a blueprint, view and edit its blocks in 2D/3D, and save it back in the
current StarMade format.

## Highlights

- Opens modern and older StarMade blueprints, and saves them in the current
  format, keeping wiring, rails, docks, AI, cargo and text.
- Docked turrets and ships load on their rails, and can be docked, undocked
  and aimed in the editor.
- Cross-sections: show, edit and export one slab of a ship at a time.
- Vulkan rendering with an OpenGL fallback (uses the discrete GPU on
  hybrid-graphics laptops).
- Seamless 3D-model import: one **Import/3D Model** tool auto-detects OBJ, VRML,
  DAE, and Binvox and voxelizes meshes in-house (no external binvox download),
  with a configurable block-conversion palette.
- Plugin-driven tools: export (OBJ, DAE, images), smoothing, hull generation,
  fill, rotate, mirror, painting, Minecraft-schematic import, and more.
- Python 3 scripting, Blender-style: a console panel, a script editor and an
  `smedit` API that reads and edits blocks, runs any menu tool and adds your
  own menu items.

## Get started

- [Installing & updating](installing.md) — download, install and keep SMEdit
  up to date.
- [Getting Started](getting-started.md) — build from source and point SMEdit at
  your StarMade folder.
- [Tutorials](tutorials/index.md) — step-by-step guides.
- [Python scripting](scripting.md) — the Python console and the `smedit` API.

## For contributors

- [Architecture](ARCHITECTURE.md) — how the code is organized.
- [StarMade compatibility](STARMADE_COMPATIBILITY.md) — how SMEdit maps to the
  current StarMade blueprint format.
