# SMEdit3 ↔ StarMade Format Compatibility & Drift

> Status: analysis snapshot, 2026-07. Compares SMEdit3's frozen format
> understanding (circa StarMade ~v0.14, mid-2014) against a current StarMade
> source tree. Companion doc: [ARCHITECTURE.md](ARCHITECTURE.md).
>
> Line citations of the form `File.java:NN` under `src/main/java/` are SMEdit;
> citations prefixed `SM:` are the StarMade source that was compared against.

## Update 2026-11 (StarMade master sync)

- **Segment serializer v7** (`SegmentData4Byte`): blocks are now 4-byte ints —
  type 0–12 (13 bits, ≤8191), hp 13–19, active 20, orientation 21–25, **extra
  26–31** (ore-resource index, moved out of orientation on 2026-08-20). The
  segment payload is an **LZ4 block** of 32768 little-endian ints; the `int`
  before it is a dummy value (StarMade writes 22), so the real length comes from
  the index table. The index table can also hold offset **-1 ("empty, no slot")**.
  Compact record types 3 = SINGLE and 4 = BITMAP use the layout of their record
  version (v7 for v7 records; an older one is migrated by the game from its old
  int-array layout, so a v6 BITMAP has 11-bit types).
  `Smd3Logic` reads v6 and v7 (plus SINGLE/BITMAP) and writes v7 — or v6 when it
  overwrites a v6 blueprint, so older game builds can still open it. `.smd2`
  stays read-only. Fixture: `Isanth Type-BVR-10-SG` (v7) in `default-blueprints.zip`.
- **Older `.smd3` files** (most community blueprints): the container's first byte
  is 2 or 3 (same layout as v6), and records inside are v2–v7. Read the way the
  game migrates them (`RemoteSegment` → `SegmentData3Byte` → `SegmentDataIntArray`):
  v2 records are big-endian 3 bytes (type 0–10, hp 11–18, **inactive** bit 19,
  orientation 20–23), with corner/tetra/hepta/normal24 orientation
  `(o + (active ? 0 : 16)) % 24`; v3–v5 use the v6 layout; v2–v4 HP is reset to
  full (the game's v4→v5 `repairAll`). macOS `._*` AppleDouble files in `DATA/`
  are skipped. Checked against 197 old blueprints (4.9M blocks): all load; the
  ~1.8% of ids missing from `BlockConfig.xml` are removed legacy blocks (old
  weapon-effect modules), which stay in `BlockTypes.properties`.
- `header.smbph` (v5), `meta.smbpm` (v5) and `logic.smbpl` (v0) are unchanged.
- **Tags** (`.ent`, meta): `VECTOR4f`, `MATRIX4f`, `NOTHING`, `MATRIX3f` are now
  read/written, and unnamed struct members (type byte = −ordinal, no name) are
  handled instead of the old byte-skipping hacks.
- **Block table**: `block_types.properties` refreshed (ids up to 1962) and
  `Blocks` regenerated.
- **Templates** (`.smtpl`, `CopyArea` v8 with stencils): `TemplateLogic` reads
  v6–v8 and writes v8 — **blocks, logic connections and text**. The connection
  map is keyed by the *controlled* block (relative `ElementCollection.getIndex`)
  with a list of its controllers; SMEdit's `Logic` is the other way round
  (controller → groups by controlled type), so it is inverted both ways. Text is
  keyed by the plain relative index. Inventory filters and stencils are written
  empty and skipped on read. v1–v5 (3-byte blocks) are rejected, and the pre-v7
  ore-orientation fix-up is not applied. Surfaced as the `Paste template` (edit)
  and `Export/Template` plugins; pasting text needs an entity loaded from a
  blueprint (it lives in that blueprint's meta, below).
- **`meta.smbpm` is now kept on save** (`BlueprintMeta`): v4+ files are read,
  tied to the grid like the control map, and written back byte-for-byte — docks,
  rails, AI, cargo, rail dockers and the manager tag (inventories, text, power,
  …). Checked against 2140 real blueprints: all round-trip exactly. Dock
  sections are dropped when a child `ATTACHED_n` folder they name is missing
  from the save folder (Save As), since the game would fail to load the parent;
  the rail section is rebuilt from its child entries instead, so only the missing
  (or undocked) children are left out, and an unchanged meta is still written
  back byte-for-byte.
  Only the manager tag's text member (`container[6]`, a struct of
  `{long getIndex4(pos, orientation), String}`) is ever rewritten; other
  entries are copied as-is, including older builds' duplicates keyed by block
  *type* instead of orientation. Text editing needs every manager member before
  it to be skippable; `SERIALIZABLE` factories 3 (long set) and 6
  (long→transform map) are, others make that blueprint's text read-only. Pre-v4
  meta still gets the empty default on save. Manager state for blocks an edit
  removed is left in place.
- **Save format choice**: Save As → Blueprint, the outliner's Export and Export/Template ask which
  generation to write — 4-byte (`.smd3` v7 / template v8) or 3-byte (`.smd3` v6 / template v5, for
  builds before `SegmentData4Byte`, e.g. 0.305.x). The default is the install's: `StarMade.jar` in the
  game folder is checked for `SegmentData4Byte.class` (no jar → 4-byte). Blocks with ids too large for
  the format (>2047 in 3-byte) or missing from the install's `BlockConfig.xml` (mod-mapped ids excepted)
  are listed, and can be stripped from the saved copy. Templates v4–v5 are now read too. Not handled:
  inventory items inside `meta.smbpm` (copied as-is), and the pre-2026-08 ore-in-orientation packing
  when writing 3-byte data. The status bar shows the open blueprint's data version.
  **File ▸ Migrate Blueprints…** (`BlueprintMigration`) converts a whole blueprints folder into a
  separate output folder: each blueprint (and its docked `ATTACHED_n` children) is copied byte-for-byte,
  then only its block data is rewritten — under the data files' existing name — plus the header when
  blocks were stripped. A blueprint a child of which can't be converted is skipped whole. A report is
  written to `migration-report.txt`. Checked against the 127 blueprints of a 0.305.17 install (v2/v3/v6
  and `.smd2` data → v6): all convert; 5 lose removed legacy modules (ids 40, 335, 417, 418, 421).
- **Ship core**: the core sits at **(16,16,16)** (`Ship.core` = `SEG_HALF`³; it was (8,8,8) with 16³
  segments). `ShipLogic.core()/ensureCore` use it, and only ships are given a core — plugins that
  re-place the core no longer add one to stations or shops. **Change Entity Type** (any entity) adds the
  core when converting to a ship (reporting a block it overwrote) and removes it, plus the wiring it
  heads, otherwise; a rail-docked child must stay a ship. **Move** (relocate the core) now shifts
  wiring, block text, docked children's rail tags and the entity's own dock on its parent with the
  hull (checked on 1069 real rail tags). Not moved: other manager state keyed by position (inventories,
  factory settings) and pre-rail DOCKING sections — Move says so when present.
- **LWJGL**: StarMade is now LWJGL 3 and no longer ships LWJGL 2 natives; see
  ARCHITECTURE.md.

The sections below are the original 2026-07 analysis (kept as history); the
§7 checklist is kept current.

## TL;DR

SMEdit can still read a modern blueprint's **block placement and block IDs**
(the ID field width is unchanged), but it will **fail to locate/parse current
region files**, and it **corrupts hit-points, orientation, shapes, docking, and
metadata**. The fixes fall into five buckets, none individually huge:

1. Region container: `.smd2`/16³ → **`.smd3`/32³, serializer v6**.
2. Per-block bit layout above the ID changed (HP/active/orientation).
3. Block **shapes** moved from separate IDs → a `BlockStyle` config property.
4. Block **metadata is fully data-driven** from `BlockConfig.xml`; SMEdit's
   hardcoded table is partly stale and mostly incomplete (200 vs 1824 IDs).
5. **Docking** is now rail-based (in `meta.smbpm`); SMEdit drops meta on save.
   *(2026-11: meta is now kept on save — see the update above.)*

The good news: the block **ID field is still 11 bits (≤2047)** and current
vanilla IDs top out at **1824**, so IDs need re-mapping in *meaning*, not
*width*. And SMEdit already loads `BlockConfig.xml`/`BlockTypes.properties` from
the install at runtime — that mechanism is the right hook to build the fix on.

---

## 1. Blueprint folder layout

A blueprint is a directory. The **filenames are unchanged**, but internal
versions advanced and one new file exists:

| File | SMEdit expects | Modern StarMade | Note |
|---|---|---|---|
| `header.smbph` | bounds + block manifest | header **dataVersion 5** | still bounds + counts, wider |
| `logic.smbpl` | controller→group map | **structureVersion 0** | control-element map |
| `meta.smbpm` | docks + native NBT tree | **metaVersion 5** | rails/AI/cargo/wireless |
| `DATA/<uid>.<x>.<y>.<z>.smd2` | 16³ region | **`.smd3`, 32³** | **extension + size changed** |
| `modmappings.smbmm` | — (absent) | **new** | mod namespace → block-id map |

SMEdit locates blueprint dirs by the presence of `header.smbph`
([BlueprintLogic.java:80](../src/main/java/smc/smedit/logic/BlueprintLogic.java)) —
that check still works. It then reads `DATA/*.smd2`, which **no longer exists**
in current blueprints (they are `.smd3`). Confirmed: the default Isanth
blueprints in the current tree ship `DATA/*.smd3`.

---

## 2. Region / segment format (`.smd2` → `.smd3`)

| Aspect | SMEdit (`DataLogic`) | Modern StarMade | Consequence |
|---|---|---|---|
| Extension | `.smd2` | `.smd3` | files not found |
| Segment edge | **16** (`Block[16][16][16]`, `DataLogic.java:156`) | **32** (`Segment.DIM_BITS=5`) | every stride/offset wrong |
| Blocks/segment | 4096 | **32768** | — |
| Serializer version | (implicit, pre-v2 layout) | **v6** (`SegmentDataIntArray`) | header mismatch |
| Per-block size | 3 bytes | 3 bytes | unchanged |
| Compression | zlib Deflate per chunk record | zlib Deflate per segment, int size-prefix | compatible in spirit, different framing |

SMEdit's `.smd2` reader uses an offset/size table `int[16][16][16][2]`, a
timestamp table `long[16][16][16]`, and fixed **5120-byte** chunk records
(`DataLogic.java:120,133,138`). The modern format changes the segment
dimension (16→32) and the serialization version, so the record framing and the
whole super-chunk stride math are wrong for `.smd3`.

**SMEdit super-chunk math to revisit:** `ShipLogic.getSuperChunkOriginFromIndex`
assumes a 256-voxel super-chunk stride (16 chunks × 16). With 32³ segments the
stride and negative-axis handling both change.

---

## 3. Per-block bit layout (the 3-byte value)

Both versions pack each block into 24 bits, **but partition the bits above the
ID differently.** SMEdit's ID extraction still works; everything above it does
not.

| Field | SMEdit (`DataLogic.java:164-169`) | Modern v6 (`SM: SegmentData`) |
|---|---|---|
| block ID | bits **0–10** (`& 0x7ff`, ≤2047) | bits **0–10** (`& 0x7FF`, ≤2047) ✅ same |
| hit points | bits **11–19** (9 bits) | bits **11–17** (7 bits) |
| active | bit **20** | bit **18** |
| orientation | bits **21–23** + bit 20 (4 bits, shares "active") | bits **19–23** (5 bits, up to 24 orientations) |

Notes:
- SMEdit's own layout matches **neither** the current v6 layout **nor** the
  legacy v2 `SegmentData3Byte` (8 HP / 1 active / 4 orient) — it froze on an
  even older split and has a quirk where orientation bit 3 and the "active" bit
  are the same bit (`DataLogic.java:167-169,293`).
- **Because the ID field is unchanged**, SMEdit reading a modern block gets the
  **correct block ID** but a scrambled HP/orientation/active. On write it would
  emit HP/orientation in the wrong bit positions → corrupt geometry.
- Orientation widened to **5 bits** to support 24-orientation shapes
  (CORNER/NORMAL24). SMEdit's 3–4 bit orientation and its hardcoded
  `CornerLogic`(8-value)/`WedgeLogic`(16-value) permutation tables can't express
  the new range.

---

## 4. Block shapes: separate IDs → `BlockStyle` property

This is the deepest model change.

- **SMEdit**: wedge/corner/hepta/tetra/penta and every hull color are
  **separate hardcoded block IDs**, grouped by the 10×9 `HULL_COLOR_MAP` table
  ([BlockTypes.java:386](../src/main/java/smc/smedit/data/BlockTypes.java)); shape
  predicates (`isHull/isWedge/isCorner/...`) and smoothing
  (`SmoothLogic`/`HullLogic`) are pure lookups into that table.
- **Modern StarMade**: shape is a per-block **`BlockStyle`** property
  (`NORMAL, WEDGE, CORNER, SPRITE, TETRA, HEPTA, NORMAL24`) read from a
  `<StyleId>` node in `BlockConfig.xml`; one logical block ID carries its shape
  via style + the 5-bit orientation.

Consequence: SMEdit's entire hardcoded shape/color ID table and the
smoothing/hull logic built on it are obsolete. A modern SMEdit must read
`BlockStyle` from config and treat shape as orientation-space, not identity.

---

## 5. Block ID meanings — partly drifted, mostly incomplete

SMEdit hardcodes ~200–330 `short` constants in `BlockTypes.java`. Modern
StarMade defines **1824 vanilla IDs** (plus mod IDs 1825–2047) in
`BlockConfig.xml` + `BlockTypes.properties`. Spot-check against the current
`BlockTypes.properties`:

| ID | SMEdit constant | Modern name | Verdict |
|---:|---|---|---|
| 1 | `CORE_ID` | `SHIP_CORE` | ✅ stable |
| 2 | `POWER_ID` | `POWER_REACTOR` | ✅ stable |
| 3 | `SHIELD_ID` | `SHIELD_CAPACITOR` | ✅ stable |
| 5 | `HULL_COLOR_GREY_ID` | `GREY_STANDARD_ARMOR` | ✅ stable |
| 8 | `THRUSTER_ID` | `THRUSTER_MODULE` | ✅ stable |
| 15 | `RADAR_JAMMING_ID` | `RADARJAMMER` | ✅ stable |
| 63 | `GLASS_ID` | `GLASS` | ✅ stable |
| **6** | `WEAPON_CONTROLLER_ID` | `CANNON_COMPUTER` | ⚠️ meaning shifted |
| **16** | `WEAPON_ID` | `CANNON_BARREL` | ⚠️ meaning shifted |
| **7** | `DOCK_ID` | `TURRET_DOCKING_UNIT` | ⚠️ docking reworked |
| **38** | `MISSILE_DUMB_CONTROLLER_ID` | `MISSILE_COMPUTER` | ⚠️ meaning shifted |
| **46** | `MISSILE_HEAT_CONTROLLER_ID` | `SHIELD_DRAIN_COMPUTER` | ❌ wrong block |
| **47** | `COCKPIT_ID` | `CAMERA` | ❌ wrong block |
| **65** | `DEATHSTAR_CORE_ID` | `PLACEHOLDER` | ❌ removed |

So it is **not** uniformly stale — many core IDs held, but weapons/missiles/
docking/camera drifted, some point at unrelated blocks, and **everything above
the old ~200 range (≈1600 blocks) is simply absent** from SMEdit's table.

**What SMEdit already does right:** `BlockTypeColors.loadBlockIcons`
([BlockTypeColors.java:687](../src/main/java/smc/smedit/ui/BlockTypeColors.java))
loads `data/config/BlockTypes.properties` + `BlockConfig.xml` from the install
at runtime, populates `BLOCK_NAMES`/`BLOCK_HITPOINTS`/`BLOCK_TEXTURE_IDS`, and
even **reflectively overwrites** the hardcoded `BlockTypes` constants
(`:716-719`) for any constant whose name matches a modern type. That runtime
load is the correct foundation — but it only helps for name-matched constants
and doesn't cover shapes, orientation, or the ~1600 unknown IDs.

---

## 6. Metadata, docking, logic

- **Docking**: SMEdit models the old docking-beam system (`DockEntry`:
  subfolder path + position + block ID, `MetaLogic.java:61-73`). Modern StarMade
  uses **rail docking**, stored in `meta.smbpm` at metaVersion 5. SMEdit's dock
  parsing won't match.
- **Lossy save**: SMEdit's `MetaLogic.make` always writes `unknown2=1`
  ([MetaLogic.java:122](../src/main/java/smc/smedit/ship/logic/MetaLogic.java)) —
  it **drops docks and the entire NBT tag tree on its own save**, even for data
  it read successfully. Any modern metadata (AI, cargo, wireless, rails) would
  be lost on round-trip.
- **Hit points on save** are not the block's real value — they come from
  `BLOCK_HITPOINTS` or default `100` (`Block.java:58-64`), and `Block` stores
  only ID + orientation (`setActive`/`setHitPoints` are no-ops).
- **`modmappings.smbmm`** (mod block-id translation) is unread — mod blocks
  (IDs 1825–2047) won't resolve to correct types without it.

---

## 7. Remediation checklist

Prioritized. Each is scoped to specific SMEdit files.

**Must-fix to read a current blueprint at all**
- [x] **Add `.smd3` segment reading** — done: [Smd3Logic](../src/main/java/smc/smedit/ship/logic/Smd3Logic.java)
      parses the v6 container (16388-byte header, 4096-slot index, 49152-byte
      sectors, per-segment Deflate) into [Smd3Segment](../src/main/java/smc/smedit/ship/data/Smd3Segment.java)
      (32³ blocks). Verified by `Smd3LogicTest` against a synthetic file (exact
      values) **and** the real Isanth fixture (2 segments, sane ids/orientations).
- [x] **Correct per-block bit layout** (type 0–10, hp 11–17, active 18,
      orientation 19–23) — done in `Smd3Logic`; `Block` now stores hp/active
      (was discarding them). The legacy `.smd2` path in `DataLogic` keeps its own
      (older) layout.
- [x] **Wire `.smd3` into the blueprint load path** — done: `DataLogic.readFiles`
      prefers `.smd3` (`Smd3Logic.readData` → `Data`, splitting each 32³ segment
      into 8× 16³ chunks at absolute coords → `ShipLogic.getBlocks`). The model
      keys blocks by absolute position (16-bit packed, negatives OK), so no
      coordinate-origin surgery was needed. `readBlueprint` now reads
      header/logic/meta **best-effort** (they're unused by the load path and
      advanced to v5), so newer metadata can't block opening the blocks.
      Verified end-to-end by `BlueprintLoadTest` against the real Isanth dir.
- [x] **`.smd3` writing** — done: `Smd3Logic.writeFiles`/`writeRegionFile` emit
      the v6 container (index table, 49152-byte sectors, per-segment deflate,
      region grouping by StarMade's slot/region math). `saveBlueprint` now writes
      `.smd3` DATA. Verified by in-memory and multi-region write→read round-trip
      tests. Header and logic are written as v5/v0 by `Smbp5Logic`, and meta is
      written back verbatim by `BlueprintMeta` (see the 2026-11 update), so the
      game opens SMEdit's saves.
- [x] Keep reading legacy `.smd2` for backward compatibility — `DataLogic` still
      reads `.smd2` when no `.smd3` is present.

**Must-fix to render/edit correctly**
- [x] Read `BlockStyle` from `BlockConfig.xml` and treat shape as a property —
      done: `BlockTypeColors` loads `<BlockStyle>` into `BLOCK_STYLE`, and the
      shape predicates in `BlockGroups` (`isWedge`, …) used by `SmoothLogic` and
      the brush read from it instead of hardcoded ID tables.
- [x] Support 24-orientation space for NORMAL24 — done for rendering:
      `BlockTypeColors.declaredSideForFace` maps NORMAL24 orientations
      (`ORIENT_MAP_24`), and `LWJGLRenderLogic` draws the shaped styles.
- [x] Make the runtime `BlockConfig.xml` load authoritative — done: `BlockTypes`
      was deleted. Names, HP, textures, shapes, controller links and hull
      families come from the install (`BlockGroups`), and fixed references use
      the generated `Blocks` enum.

**Must-fix to avoid data loss**
- [x] Stop downgrading meta on save — done: `BlueprintMeta` writes v4+
      `meta.smbpm` back byte-for-byte (docks, rails, AI, cargo, manager tag), with
      only block text rewritten. Pre-v4 meta still gets the empty default.
- [x] Persist real per-block hit points/active instead of the lookup default —
      done: `Block` now stores hp/active (falling back to the type default only
      when unset).
- [x] Read/preserve `modmappings.smbmm` so mod blocks survive a round-trip —
      done: `BlueprintMeta` reads it (plain or deflated) and writes it back with
      the meta, including on Save As. Mod blocks aren't in the install's config,
      so they render without textures; their names show via `BlockGroups.MOD_NAMES`.

**Should-fix**
- [ ] Model rail docking (metaVersion 5) instead of docking beams. **Phase 1
      done:** the `ATTACHED_n` children a meta's dock/rail sections name are read
      recursively (`BlueprintLogic.readChildren`), opened as scene objects docked to
      their parent (`SceneObject.attachedName`), and written back into the same
      folders by `SceneLogic.writeBlueprintTree` (Save As, Export, and `.smedit`
      scenes, which keep every rail section). **Phase 2 done:** `RailPose` reads
      each child's rail tag and ports `RailRelation.getBlockTransform`/`getTrans`
      and the 24 NORMAL24 `Oriencube` algorithms (primary group, secondary Y
      quarter-turns, mirror), so children are shown where the game docks them,
      turret aim and rail movement included. Checked against 470 children in 98
      real blueprints: 468 dockers land exactly on the tag's recorded
      `railDockerPosOnRail` (the other 2 have a stale contact; the game also
      recomputes from the blocks). **Phase 3a done:** the Scene panel's Dock
      section shows the active child's rail and docker, and can undock it (it
      keeps its place and leaves the parent's rail section), set a Turret Axis
      dock's aim and set a rotator's angle. The turret aim is the tag's turret
      matrix, patched in place: every saved aim in a real install (69) is a turn
      about the docker's Y axis, which is the rail's axis, so one angle covers
      yaw docks and the pitch dock of a two-axis turret's barrels. A rotator's
      angle is the number on a display module beside an active activation module
      linked to the rotator, or beside the rotator
      (`RailController.calcRotationDecision`); SMEdit edits the one there or places
      one in a free cell beside the rotator, and says so when there is no room.
      The rotated pose isn't previewed: the game turns the child when the rotator
      is triggered. **Phase 3b done:** "Dock to rail…" (Dock section or the
      object's menu) outlines every free rail in the scene (an orientable block
      that isn't a docker, with an empty cell in front and no other child on it)
      and docks on the one clicked, with a box previewing where the object lands.
      Dragging a docked object with the Move tool snaps it to the nearest free
      rail (within 3 blocks) instead of moving it freely, and moving a parent
      takes its docked children along. Docking writes a rail tag in the game's
      own encoding (`RailTag`; every rail tag in a real install re-encodes byte
      for byte): a re-dock keeps the old tag's entity ids, flags and own-children
      list; a fresh one uses placeholder ids, which the game replaces on spawn
      (`modifyDockingRequestNames`). The docker is the one the object already
      docks by, else the one nearest the rail. A parent with no rail section
      gets one. Dock edits (dock, undock, turret aim, rotator angle and the
      display module it places) undo and redo with Ctrl+Z, in one timeline with
      block edits (`EditHistory`), and across objects. "Free rail" follows
      `isRailDockable`: a turret axis, a rotator, or an orientable cube that
      isn't a 3D (LOD) model, a docker, a shipyard anchor or module, or a pickup
      point; a mod can only add a rail type in Java code, so a mod turret rail
      that isn't orientable is missed. When a dock in a tree changed, saving sets
      the root's rail-section bounds to the box around the whole docked tree
      (zeros for a docked entity, as the game writes); the game's own value comes
      from its physics shape, so it differs by collision margins, and untouched
      blueprints keep it byte for byte. **Phase 3c done:** "Dock blueprint
      here…" (Dock section or the object's menu) loads a blueprint from the
      chooser as a new object, with its own docked children and its wiring and
      meta, then outlines only that object's free rails; clicking one docks it,
      and Esc removes the loaded blueprint again. Rail outlines draw through the
      hull, since rails are often recessed, and a hidden rail is picked by the
      outline nearest the cursor.
- [x] Update importer/exporter block mappings — done: `schematic_map.xml` and
      `color_map.xml` now use StarMade type names (e.g. `GREY_STANDARD_ARMOR`),
      resolved against the live install, rather than frozen numeric IDs.
- [x] Format tests — `Smd3LogicTest` covers `.smd3` read (synthetic exact-value
      + real Isanth), the 32³→model mapping, and read/write round-trips
      (in-memory + multi-region files); `BlueprintLoadTest` opens the real Isanth
      blueprint directory end-to-end. JUnit 5 harness (`src/test/java`,
      `./gradlew test`).

**Verification fixtures available in the StarMade tree**
- `blueprints-default/Isanth Type-PNR-25-{B,C,M}/` — full modern ships with
  `header.smbph` v5, `meta.smbpm` v5, `DATA/*.smd3`.
- `data/config/BlockConfig.xml` (7.2 MB) + `BlockTypes.properties` (1653 entries)
  — the authoritative block table to load at runtime.
