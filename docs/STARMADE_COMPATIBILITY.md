# StarMade format compatibility

How SMEdit reads and writes StarMade's blueprint formats, checked against
StarMade master. For the code layout, see [Architecture](ARCHITECTURE.md).

## Blueprint folder

A blueprint is a folder, found by its `header.smbph`.

| File | Format | SMEdit |
|---|---|---|
| `header.smbph` | v5: bounds, block counts, type and classification | read and written |
| `logic.smbpl` | v0: control-element map (wiring) | read, kept on save |
| `meta.smbpm` | v5: docks, rails, AI, cargo, manager state | kept byte-for-byte |
| `DATA/<uid>.<x>.<y>.<z>.smd3` | 32³ segments, serializer v6 or v7 | read and written |
| `DATA/*.smd2` | 16³ segments (very old builds) | read only |
| `modmappings.smbmm` | mod namespace → block-id map | kept on save |
| `ATTACHED_n/` | docked children, each a blueprint | read and written (see [Rail docking](#rail-docking)) |

## Block data (`.smd3`)

- **v7** (`SegmentData4Byte`): each block is a 4-byte int — type 0–12 (13 bits,
  ≤8191), hp 13–19, active 20, orientation 21–25, extra 26–31 (ore-resource
  index). The segment payload is an **LZ4 block** of 32768 little-endian ints;
  the `int` before it is a dummy value (StarMade writes 22), so the real length
  comes from the index table. The index table can also hold offset **-1**
  ("empty, no slot").
- **v6** (`SegmentDataIntArray`): 3-byte blocks — type 0–10 (≤2047), hp 11–17,
  active 18, orientation 19–23 — with zlib Deflate per segment. 3-byte data
  keeps a rock's ore index in its orientation bits; for blocks with a
  `ResourceInjection` it is moved to *extra* on read (as the game's
  `migrateOreOrientationToExtra` does) and back on write.
- Compact record types 3 = SINGLE and 4 = BITMAP use the layout of their record
  version (a v6 BITMAP has 11-bit types).
- **Older `.smd3` files** (most community blueprints): the container's first
  byte is 2 or 3 (same layout as v6) and records inside are v2–v7. They are read
  the way the game migrates them (`RemoteSegment` → `SegmentData3Byte` →
  `SegmentDataIntArray`): v2 records are big-endian 3 bytes (type 0–10, hp
  11–18, **inactive** bit 19, orientation 20–23), with corner/tetra/hepta/
  normal24 orientation `(o + (active ? 0 : 16)) % 24`; v3–v5 use the v6 layout;
  v2–v4 HP is reset to full (the game's v4→v5 `repairAll`). macOS `._*`
  AppleDouble files in `DATA/` are skipped. Checked against 197 old blueprints
  (4.9M blocks): all load. The ~1.8% of ids missing from `BlockConfig.xml` are
  removed legacy blocks (old weapon-effect modules).

`Smd3Logic` writes v7, or v6 when it overwrites a v6 blueprint, so older game
builds can still open it. Fixture: `Isanth Type-BVR-10-SG` (v7) in
`default-blueprints.zip`.

## Block definitions

Block metadata comes from the install at runtime, not from tables in SMEdit:
names, HP, textures, controller links and hull families are read from
`data/config/BlockConfig.xml` and `BlockTypes.properties` (`BlockGroups`).
Fixed references in code use the generated `Blocks` enum.

- **Shapes** are a per-block `BlockStyle` (`NORMAL, WEDGE, CORNER, SPRITE,
  TETRA, HEPTA, NORMAL24`) plus the orientation, not separate block ids. The
  shape predicates used by smoothing and the brush read the style, and
  NORMAL24's 24 orientations are drawn (`ORIENT_MAP_24`).
- **Colors** are sampled from each block's texture in the install's `Default`
  pack and cached in `third-party/SMEdit/Cache/block-colors.properties`, rebuilt
  when the install changes.
- **Hit points and active state** are stored per block; the type's default is
  used only when unset.
- **Mod blocks** aren't in the install's config, so they render without
  textures; their names come from `modmappings.smbmm` (`BlockGroups.MOD_NAMES`).
- Importer mappings (`schematic_map.xml`, `color_map.xml`) use StarMade type
  names (e.g. `GREY_STANDARD_ARMOR`) resolved against the install.

## Header, logic and meta

- **Logic**: the control map is read from `logic.smbpl` and belongs to the
  scene object, so wiring survives edits and is written back on save. A new or
  imported object has none and is saved with an empty map.
- **Meta** (`BlueprintMeta`): v4+ `meta.smbpm` is read and written back
  byte-for-byte — docks, rails, AI, cargo, rail dockers and the manager tag
  (inventories, text, power, …). Checked against 2140 real blueprints: all
  round-trip exactly. Pre-v4 meta gets an empty default on save.
- **Drafts** (`DraftLogic`) are the manager tag's `container[23]`: a byte array in
  the format of the game's `Draft.encode`, in half blocks from the core's centre.
  The game refuses more than 8192 corners in all or 64 in one polygon. They are
  shown in the viewport (View › Drafts), written by Operations › Import › 3D Model as Draft,
  and move along when the core is relocated; rotating, mirroring or scaling
  leaves them as they are. A meta without manager data gets a container with the
  members the game writes for an empty entity.
- **Block text** is the only other part of the meta that is rewritten: the manager
  tag's text member (`container[6]`, a struct of
  `{long getIndex4(pos, orientation), String}`). Other entries are copied as-is,
  including older builds' duplicates keyed by block *type* instead of
  orientation. Text editing needs every manager member before it to be
  skippable; `SERIALIZABLE` factories 3 (long set) and 6 (long→transform map)
  are, others make that blueprint's text read-only. Manager state for blocks an
  edit removed is left in place.
- **Tags** (`.ent`, meta): read and written, including the newer
  `VECTOR4f`, `MATRIX4f`, `NOTHING`, `MATRIX3f` and unnamed struct members (type
  byte = −ordinal, no name).
- **Blueprint type**: ships, stations, shops, asteroids and planets keep their
  type and classification (e.g. Mining, Shipyard) through open and save.

## Save format choice and migration

Save As → Blueprint, the outliner's Export and Export/Template ask which
generation to write: 4-byte (`.smd3` v7 / template v8) or 3-byte (`.smd3` v6 /
template v5, for builds before `SegmentData4Byte`, e.g. 0.305.x). The default
is the install's: `StarMade.jar` is checked for `SegmentData4Byte.class` (no jar
→ 4-byte). Blocks whose ids are too large for the format (>2047 in 3-byte) or
missing from the install's `BlockConfig.xml` (mod-mapped ids excepted) are
listed, and can be stripped from the saved copy. The status bar shows the open
blueprint's data version.

**File ▸ Migrate Blueprints…** (`BlueprintMigration`) converts a whole
blueprints folder into a separate output folder: each blueprint (and its docked
`ATTACHED_n` children) is copied byte-for-byte, then only its block data is
rewritten — under the data files' existing names — plus the header when blocks
were stripped. A blueprint with a child that can't be converted is skipped
whole. A report is written to `migration-report.txt`. Checked against the 127
blueprints of a 0.305.17 install (v2/v3/v6 and `.smd2` data → v6): all convert;
5 lose removed legacy modules (ids 40, 335, 417, 418, 421).

## Templates (`.smtpl`)

`TemplateLogic` reads `CopyArea` v4–v8 and writes v8 (or v5 for 3-byte saves):
blocks, logic connections and text. The connection map is keyed by the
*controlled* block (relative `ElementCollection.getIndex`) with a list of its
controllers; SMEdit's `Logic` is the other way round (controller → groups by
controlled type), so it is inverted both ways. Text is keyed by the plain
relative index. Inventory filters and stencils are written empty and skipped on
read. v1–v3 are rejected; v4–v5 ore moves between orientation and extra as in `.smd3` v6.
Pasting text needs an entity loaded from a blueprint, since text lives in that
blueprint's meta.

## Ship core

The core sits at **(16,16,16)** (`Ship.core` = `SEG_HALF`³). Only ships get a
core: tools that re-place it don't add one to stations or shops. **Change Entity
Type** adds the core when converting to a ship (reporting a block it
overwrote), and removes it, plus the wiring it heads, otherwise; a rail-docked
child must stay a ship. **Move Core** (relocate the core) shifts wiring, block text,
docked children's rail tags and the entity's own dock on its parent with the
hull (checked on 1069 real rail tags). Not moved: other manager state keyed by
position (inventories, factory settings) and pre-rail DOCKING sections — Move
says so when present.

## Rail docking

**Loading.** The `ATTACHED_n` children a meta's dock/rail sections name are
read recursively (`BlueprintLogic.readChildren`) and opened as scene objects
docked to their parent. `RailPose` reads each child's rail tag and ports
`RailRelation.getBlockTransform`/`getTrans` and the 24 NORMAL24 `Oriencube`
algorithms, so children are shown where the game docks them, turret aim and
rail movement included. Checked against 470 children in 98 real blueprints: 468
dockers land exactly on the tag's recorded `railDockerPosOnRail` (the other 2
have a stale contact; the game also recomputes from the blocks).

**Saving.** `SceneLogic.writeBlueprintTree` writes children back into their
folders on Save, Save As, Export and in `.smedit` scenes. Dock sections are
dropped when the child folder they name is missing from the save folder, since
the game would fail to load the parent; the rail section is rebuilt from its
child entries instead, and an unchanged meta is still written back
byte-for-byte. When a dock in a tree changed, the root's rail-section bounds
become the box around the whole docked tree (zeros for a docked entity, as the
game writes). The game's own value comes from its physics shape, so it differs
by collision margins; untouched blueprints keep it byte for byte.

**Editing.** The Scene panel's Dock section shows the active child's rail and
docker, and can:

- **Undock** a child (it keeps its place and leaves the parent's rail section).
- **Set a Turret Axis dock's aim.** The aim is the tag's turret matrix, patched
  in place. Every saved aim in a real install (69) is a turn about the docker's
  Y axis, which is the rail's axis, so one angle covers yaw docks and the pitch
  dock of a two-axis turret's barrels.
- **Set a rotator's angle.** That's the number on a display module beside an
  active activation module linked to the rotator, or beside the rotator
  (`RailController.calcRotationDecision`). SMEdit edits the one there or places
  one in a free cell beside the rotator, and says so when there is no room. The
  rotated pose isn't previewed: the game turns the child when the rotator fires.
- **Dock to rail…** outlines every free rail in the scene and docks on the one
  clicked, with a box previewing where the object lands. Dragging a docked
  object with the Move tool snaps it to the nearest free rail (within 3 blocks),
  and moving a parent takes its docked children along.
- **Dock blueprint here…** loads a blueprint (with its own children, wiring and
  meta) as a new object and outlines only its free rails; Esc removes it again.
  Rail outlines draw through the hull, since rails are often recessed.

Docking writes a rail tag in the game's own encoding (`RailTag`; every rail tag
in a real install re-encodes byte for byte). A re-dock keeps the old tag's
entity ids, flags and own-children list; a fresh one uses placeholder ids, which
the game replaces on spawn (`modifyDockingRequestNames`). The docker is the one
the object already docks by, else the one nearest the rail. A parent with no
rail section gets one. Dock edits undo and redo with Ctrl+Z, in one timeline
with block edits (`EditHistory`), across objects.

A "free rail" follows `isRailDockable`: a turret axis, a rotator, or an
orientable cube that isn't a 3D (LOD) model, a docker, a shipyard anchor or
module, or a pickup point. A mod can only add a rail type in Java code, so a
mod turret rail that isn't orientable is missed.

## Not handled

- Inventory items inside `meta.smbpm` are copied as-is, not edited.
- *Synthesizing* a control map for new or imported objects; wiring is only kept
  from a loaded blueprint.
