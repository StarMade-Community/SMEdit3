# Opening a blueprint

This guide loads an existing StarMade blueprint and views its blocks.

## 1. Start SMEdit

Launch SMEdit. The first time, it asks for your StarMade folder if it can't
find it (see [Getting Started](../getting-started.md#first-launch)). It then
opens one of the game's default blueprints, if there is one.

## 2. Open a blueprint

Use **File → Open** and choose a blueprint. SMEdit understands:

- A **blueprint folder** — the directory containing `header.smbph`,
  `logic.smbpl`, `meta.smbpm`, and a `DATA/` folder of `.smd3` region files.
- A single region file (`.smd2` / `.smd3`) or an exported `.sment` archive.

## 3. View and navigate

The ship's blocks render in the main view. Drag to rotate the camera; use the
mouse wheel to zoom.

!!! info "Block colors"
    SMEdit derives each block's color by **averaging its actual StarMade
    texture** (resolved via `data/config/BlockConfig.xml` and the `Default`
    texture pack). The sampled colors are cached to disk
    (`third-party/SMEdit/Cache/block-colors.properties`) and rebuilt
    automatically when your StarMade install changes. If colors look off, check that your StarMade folder is set correctly in
    **Settings**; deleting the cache file forces a rebuild.

## 4. Save

**File → Save** writes the blueprint back in the current StarMade format
(`.smd3` block data plus v5 `header`/`meta` and v0 `logic`), so the game can
load it.

!!! info "What's kept"
    Saving keeps the ship's wiring (weapon computers to modules, logic links),
    its docked turrets and ships, and its rails, AI, cargo and block text. A new
    or imported object has no wiring, so its systems load unlinked. See the
    [compatibility notes](../STARMADE_COMPATIBILITY.md).
