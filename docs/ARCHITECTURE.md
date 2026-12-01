# SMEdit3 — Architecture & Code-Health Map

> Status: 2026-07. Reflects the codebase at branch `master` (post Ant→Gradle /
> Java 21 consolidation). Companion doc:
> [STARMADE_COMPATIBILITY.md](STARMADE_COMPATIBILITY.md).
>
> **Progress:** Phases 0, 2, 3, and 4 of the roadmap (§8) are done — the editor
> builds and runs on Java 25, opens **and saves** the modern `.smd3` format, the
> in-tree plugins are wired into the menus, block colors are sampled from the
> game's textures, and there is a JUnit suite + CI. The main deferred item is the
> `smc.smedit.vecmath` trim (Phase 1), kept as-is for now because it is pure
> LOC cleanup with no functional payoff (see §5.4).

SMEdit3 is a legacy Java **Swing + LWJGL 3** desktop editor for StarMade
blueprints (ships, stations, planets). It reads/writes StarMade's on-disk
blueprint folders and provides a 3D voxel editor plus a plugin-driven set of
transforms (smooth, hull, fill, import/export, etc.).

- **~94,000 LOC across 464 Java files**, single Gradle module, Java 25 toolchain.
- All source under `src/main/java/smc/smedit/` — packages `smc.smedit`,
  `smc.smedit.util`, `smc.smedit.vecmath`, `smc.smedit.log`. Renamed from the
  legacy `jo.*` namespace in **Phase 0** (see §8).

---

## 1. Package map

| Package | Files | Role |
|---|---:|---|
| `smc.smedit.data` | 22 | Domain model: `StarMade` app-bean, `SparseMatrix<Block>` block store, `BlockTypes` (hardcoded IDs), hand-rolled `Vector3b/f/i/s` |
| `smc.smedit.ship.data` | 11 | Blueprint file-format model: `Blueprint`, `Header`, `Chunk`, `Data`, `Meta`, `Block`, `DockEntry` |
| `smc.smedit.ship.logic` | 9 | Serialization + geometry: `ShipLogic`, `HeaderLogic`, `DataLogic`, `SmoothLogic`, `HullLogic`, `WedgeLogic`, `CornerLogic` |
| `smc.smedit.ent` | 17 | StarMade entity serialization + native `Tag`/`TagType` format; 7 standalone CLI `main()` tools in `ent.cmd` |
| `smc.smedit.logic` | 11+ | App logic: `StarMadeLogic` (app-state singleton), `BlueprintLogic`, `IOLogic`, `RenderLogic`, `RenderPolyLogic` |
| `smc.smedit.ui` + `smc.smedit.ui.act` | ~90 | Swing UI: `RenderFrame` (main window), render panels, ~50 `AbstractAction`s, JavaBeans property-editor framework for plugin dialogs |
| `smc.smedit.ui.lwjgl` | 5 | Hardware render panel bridging to `smc.smedit.util.jgl` |
| `smc.smedit.plugins` | 121 | 42 `IBlocksPlugin` transforms (import/export/edit/select/paint/terrain), registered by `BuiltinPlugins` |
| `smc.smedit.factories` | 18 | 3 data-driven plugin factories (definition XMLs packaged as resources) |
| `smc.smedit.logic.script` | 5 | Python scripting on GraalPy: runtime download, console/script engine, the `smedit` API bridge (§4a) |
| `smc.smedit.mods` | 5 | Plugin interfaces (`IBlocksPlugin`, `IStarMadePluginFactory`, …) |
| `smc.smedit.util.jgl` | 34 | Bespoke OpenGL-agnostic scene-graph library |
| `smc.smedit.util.lwjgl` | 10 | Viewport host, render thread and the Vulkan/OpenGL `RenderDevice`s — the main code touching `org.lwjgl.*` |
| `smc.smedit.util` | ~10 | `Paths`, `GlobalConfiguration`, `Update`/`HttpClient` (self-update), `OptionScreen` |
| `smc.smedit.vecmath` | 41 | **Vendored copy of Sun `javax.vecmath` (Java 3D 1.2)** — ~30k LOC (Phase-1 dead-file trim done; deeper trim deferred, §5.4) |
| `smc.smedit.log` | 5 | Custom `java.util.logging` handlers (routes logs to the Swing log tab) |

---

## 2. Application lifecycle

The boot path was simplified in **Phase 0**. The old flow downloaded
`jo_sm.jar` from a remote server at startup and reflectively ran a `Boot` class
inside it; that remote-download bootstrap was removed and the in-tree editor is
now launched directly:

1. `smc.smedit.SMEdit.main()` → `GpuOffload.preferDiscreteGpu()` (Linux dGPU
   re-exec, see §3) → `GlobalConfiguration.createDirectories()` → opens
   `OptionScreen`.
2. `smc.smedit.util.OptionScreen` — Swing config dialog (memory, texture pack,
   StarMade game folder), persisted to `~/.josm`. Its **"Start SMEdit"** button
   launches the editor directly.
3. `smc.smedit.ui.RenderFrame` — the actual main editor window. `RenderFrame.main`
   resolves the install folder on the EDT (`resolveHome()`, may prompt), then runs
   `StarMadeLogic.setBaseDir()` on a worker thread (registers the built-in plugins,
   discovers external plugin jars, and loads the block config via the plugin
   factories — ~1s) → `startup()` builds the UI back on the EDT. The viewport renders through Vulkan, falling back
   to OpenGL and then to a software renderer (see §3). Auto-loads a hardcoded default blueprint `"Omen-Navy-Class"`
   ([RenderFrame.java:141](../src/main/java/smc/smedit/ui/RenderFrame.java)).

**Path conventions** (`smc.smedit.util.Paths`): everything hangs off
`<starmade.home>/third-party/SMEdit/` (`Plugins/`, `Logs/`, `Cache/`,
`Settings/`, `resources/`, `Screenshots/`); config file is `~/.josm`.

**StarMade-dir discovery (Phase 0):** `validateCurrentDirectory()` resolves the
install in order — saved `starmade.home` → current dir → a bounded list of
common install locations → a **folder picker**
([StarMadeDirChooser](../src/main/java/smc/smedit/ui/StarMadeDirChooser.java),
with a "use anyway" override). The old unbounded recursive `$HOME` scan was
removed. Validation is now consistent (`StarMade.jar` present, dropping the
extra `CrashAndBugReport.jar` requirement that modern StarMade may not ship). The
OptionScreen also has a **Browse…** button for manual selection. (Minor
follow-up: the resolver still exists in two places — `Paths` and
`StarMadeLogic`/`RenderFrame.resolveHome` — worth consolidating into one.)

---

## 3. Rendering — two independent paths

**The hardware viewport is the default.** `-software`/`-noopengl` force the
software renderer; `-vulkan`/`-opengl` pick the hardware backend for one run.

- **Hardware path (default)**: `LWJGLRenderPanel` → `LWJGLRenderLogic` → builds a
  scene graph in `smc.smedit.util.jgl` → rendered by
  `smc.smedit.util.lwjgl.win.JGLCanvas` on its own "Render Thread".
  `jgl` also feeds the OBJ/DAE exporters.
- **Software path (fallback)**: `AWTRenderPanel` → `RenderPolyLogic` /
  `RenderLogic` → isometric polygons via plain Java2D + `smc.smedit.vecmath`
  matrices. No GPU.

### LWJGL 3 backends: Vulkan first, OpenGL fallback

SMEdit uses **LWJGL 3.3.6**, the version StarMade master ships. Natives for
Windows, Linux, macOS and macOS-arm64 (`lwjgl`, `lwjgl-opengl`, plus MoltenVK
from the macOS `lwjgl-vulkan` natives) are bundled in the fat jar, so a
StarMade install's `native/` folder is no longer used. The 3D surface is
embedded in the Swing dock with
[`lwjgl3-awt`](https://github.com/LWJGLX/lwjgl3-awt) 0.2.4 (its `org.lwjgl`
deps excluded so the BOM wins, as in StarMade).

Backend selection mirrors StarMade's `GraphicsContext.setupGLFW`:

- [`Backend`](../src/main/java/smc/smedit/util/lwjgl/win/Backend.java) is
  `{OPENGL, VULKAN}`, default `VULKAN`, read from the `renderer` pref
  (Preferences → Performance → *Viewport renderer*, applied on restart) and
  overridden by `-Dsmedit.renderer=vulkan|opengl` (`./gradlew run` forwards
  `-Dsmedit.*`). It is a *request*; `JGLCanvas#getActiveBackend()` says what
  actually runs.
- [`JGLCanvas`](../src/main/java/smc/smedit/util/lwjgl/win/JGLCanvas.java) tries
  the requested backend once. Any `Throwable` while bringing Vulkan up (a
  missing loader is an `UnsatisfiedLinkError`) swaps in the GL canvas and shows a
  one-time *Renderer fallback* notice with the reason.
  `-Dsmedit.debugForceVulkanFailure=true` exercises that path.
- There is **no live backend switch**. A lost Vulkan device
  (`RenderDevice.DeviceLostException`), or a GL canvas that can't render, hands
  off to `RenderFrame#switchToSoftwareRenderer`, which swaps in the software view
  (keeping undo history) and shows the error. StarMade exits on device loss
  instead; an editor shouldn't lose the user's work.

The draw code talks to a small
[`RenderDevice`](../src/main/java/smc/smedit/util/lwjgl/win/RenderDevice.java)
seam (`beginFrame` / `draw(JGLObj, mvp)` / `endFrame` / `dispose`):

- [`DrawLogic`](../src/main/java/smc/smedit/util/lwjgl/win/DrawLogic.java) walks
  the scene graph with a CPU JOML matrix stack (like StarMade's `GlUtil`) in GL
  clip conventions. It also publishes the block group's matrices to
  `PickMatrices`, so picking, marquee and gizmo hit tests
  (`RaycastPicker`, JOML `project`/`unproject` in place of GLU) don't depend on
  the backend. The pick viewport is the canvas size in AWT pixels with a
  bottom-left origin; `JGLCanvas` re-fires AWT mouse events with Y flipped to
  match.
- [`MeshData`](../src/main/java/smc/smedit/util/lwjgl/win/MeshData.java) flattens
  a `JGLObj` into one interleaved layout (pos, uv, rgba) with 32-bit indices.
  GL_QUADS become triangle pairs and wireframe becomes a line list of polygon
  edges. It also derives the old fixed-function state (tint = the old `glColor`,
  blend, on-top/no depth test). Its `Cache` re-uploads when an object's buffers
  change or it's `touch()`ed (the in-place glass sort does this), and frees
  meshes that haven't been drawn for 120 frames.
- One unlit shader, colour = texel × vertex colour × tint (GL_MODULATE). The
  editor never enabled GL lighting or fog, so neither is emulated. Lines are 1px
  (wide lines aren't available in GL core or MoltenVK).
- [`GLRenderDevice`](../src/main/java/smc/smedit/util/lwjgl/win/GLRenderDevice.java):
  GL 3.3 core (4.1 core on macOS), VAO/VBO per mesh, inline GLSL.
- [`VulkanRenderDevice`](../src/main/java/smc/smedit/util/lwjgl/win/VulkanRenderDevice.java):
  instance extensions are `VK_KHR_surface` + `AWTVK.getSurfaceExtensionName()`,
  plus `VK_KHR_portability_enumeration` / `get_physical_device_properties2` when
  available. A device needs the swapchain extension and a graphics+present queue
  (`vkGetPhysicalDeviceSurfaceSupportKHR` and `AWTVK.checkSupport`); discrete
  GPUs are preferred, and rejected devices are listed in the error. Pipelines are
  cached per {triangles/lines, blend, depth}. Push constants carry the mvp, with
  GL→Vulkan clip correction applied, plus the tint. Meshes live in host-visible
  buffers and are freed after the frames in flight. Textures get a blitted
  5-level mip chain. Shaders live in `src/main/resources/smc/smedit/shaders/`;
  the compiled `.spv` files are committed, so after editing the GLSL run
  `./gradlew compileShaders` (needs `glslc`). `OUT_OF_DATE`/`SUBOPTIMAL` and size
  changes rebuild the swapchain.

**Docking:** moving dock panels reparents the heavyweight canvas, which destroys
its native peer. The Vulkan device is torn down in `removeNotify` (holding the
render lock until the peer is gone) and rebuilt on the next frame. The GL canvas
gets a new context from `AWTGLCanvas`. A device is only created once the canvas
size has held for ~100 ms, so a transient mid-layout size isn't baked in.

**macOS specifics** (verified on Apple M4, MoltenVK and GL 4.1 Metal):
- Vulkan presents into a bare `CAMetalLayer` that SMEdit sets on AWT's
  per-component JAWT layer. lwjgl3-awt's `MTKView`-backed surface went blank
  after a few seconds because AppKit kept managing it. The render thread has no
  run loop, so `MacOSX.caFlush()` runs after each present; without it the layer
  never shows.
- lwjgl3-awt's GL view sits in an intermediate layer whose content doesn't follow
  resizes, so it overhung neighbouring panels. `JGLCanvas` hands AWT the GL layer
  directly instead.
- AWT only positions these layers on a reshape, so `JGLCanvas` nudges the
  canvas bounds after creating a device.
- Known ceiling: the Metal layer's `contentsScale` stays 1 (not set), so on a
  Retina display the Vulkan view renders at 1× and is upscaled.

**Discrete-GPU offload:** on Linux hybrid-graphics ("Optimus") systems the
editor re-execs itself onto the dedicated GPU at startup
([GpuOffload.java](../src/main/java/smc/smedit/util/GpuOffload.java)) — NVIDIA
via `__NV_PRIME_RENDER_OFFLOAD`/`__GLX_VENDOR_LIBRARY_NAME=nvidia`, AMD via
`DRI_PRIME=1` — because those GLX vars must be set before the GL context is
created (a running JVM can't change its own environment for native libs). It
detects GPUs from `/sys/bus/pci/devices` (no external commands). macOS switches
automatically; Windows uses the driver profile. Opt out with `-igpu` or
`SMEDIT_NO_GPU_OFFLOAD=1`. Verified: this routes LWJGL onto the NVIDIA driver
(`GL_RENDERER: NVIDIA …`) instead of the Intel iGPU.

Maintaining two renderers roughly doubles the rendering surface area
(consolidation is a later cleanup).

---

## 4. Plugin system

- **Interfaces** (`smc.smedit.mods`): `IStarMadePlugin` (metadata, `newParameterBean()`,
  `getClassifications()` → `List<Classification>` of (`EntityType`, `Subtype`) pairs,
  built with `Classification.of(...)` / `everywhere(...)`),
  `IBlocksPlugin` (adds `modify(SparseMatrix<Block>, params, StarMade, callback)`),
  `IStarMadePluginFactory` (`getPlugins()`).
- **✅ In-tree plugins are now registered (Phase 2).** A new
  [`smc.smedit.plugins.BuiltinPlugins`](../src/main/java/smc/smedit/plugins/BuiltinPlugins.java)`.register()`
  instantiates all **42 built-in `IBlocksPlugin`s + 3 factories** directly from
  the application classpath (via method-reference `Supplier`s, so the compiler
  verifies each has a no-arg constructor), each isolated in `try/catch` so one
  bad plugin can't stop the rest. It is called from `StarMadeLogic.setBaseDir`
  **after** the base dir is set (the factories parse the block config in their
  constructors) and is idempotent. This replaces the old model where the plugins
  lived in a separate `JoFileMods.jar` **downloaded at runtime**.
- **External discovery still supported** (`StarMadeLogic.discoverPlugins`): also
  scans `<home>/Plugins/*.jar` for `MANIFEST.MF` `BlocksPlugins`/`PluginFactories`
  attributes and loads them via `URLClassLoader`, so third-party plugin jars keep
  working alongside the built-ins.
- **Factory data files are now packaged.** The three data-driven factories
  (material/vegetation/view-filter) parse an XML that used to live under
  `src/main/java` (never packaged); `build.gradle` now ships `**/*.xml`/`**/*.dae`
  from the source tree as classpath resources, and each factory degrades
  gracefully (empty, no throw) if its definitions file is missing.
- **Remaining modernization (optional, not MVP):** external plugin jars are still
  loaded with `Class.newInstance()` from manifest attributes. Classifications are
  typed (`EntityType`/`Subtype` enums) and built-ins use `ServiceLoader`.

**Plugin inventory** (42 `IBlocksPlugin` + 3 factories): selection ops (all/none/copy/cut/paste/delete); ship edit (harden/smooth/soften);
fill/deck; hull; move/rotate/scale/reflect; paint (stripes/ombre/text/image);
terrain generators (dome/causeway/volcano); a unified **Import/3D Model** importer
(auto-detects OBJ, VRML, DAE, Binvox and voxelizes meshes in-house via
`smc.smedit.util.voxel`, with an install-driven color-conversion palette),
Minecraft `.schematic` import; **exporters** OBJ, DAE, Images. Each plugin ships
as a triad: `XxxPlugin` + `XxxParameters` + `XxxParametersBeanInfo` (the last
drives an auto-generated Swing dialog).

---

## 4a. Python scripting

Python 3 scripting (user guide: [scripting.md](scripting.md)) replaced the old
macro recorder. Users get a Blender-style console panel and an `smedit` module;
scripts drive the same `IBlocksPlugin`s the menus do.

```
PythonConsolePanel (Swing, ui/)          ScriptingTest (tests)
        │  push(line) / runFile / complete / interrupt
        ▼
ScriptEngine ── one GraalPy Context per session (console vars persist)
        │  BOOT: redirect stdout/stderr, load smedit.py as module `smedit`,
        │        code.InteractiveConsole + rlcompleter for the REPL
        ▼
smedit.py (resource) ── Python-side API: Grid, Object, context, data, ops, blocks
        │  calls _host.<method>()
        ▼
ScriptHost ── public Java bridge: grid/scene/selection access, undo, refresh
        │
        ├─ StarMadeLogic / SceneModel / SelectionModel   (app state)
        └─ Tools ── menu tools by script name → IBlocksPlugin.modify
```

| Class | Role |
|---|---|
| `PythonRuntime` | GraalPy is ~160 MB, so it isn't bundled. Downloads the jars pinned in `graalpy.lock` from Maven Central (SHA-256 checked) into `<home>/python/<version>/` and loads them in an isolated `URLClassLoader`. SMEdit has no compile-time GraalPy dependency. |
| `ScriptEngine` | Owns the Python session. Drives the polyglot API by reflection (it lives in the isolated loader). One shared `Engine`; one `Context` built with `allowAllAccess(true)` — scripts are trusted, like Blender's. `interrupt()` is the only thread-safe call. |
| `ScriptHost` | Everything `smedit.py` can call. Each console command / script is one undo step: the first edit to the active grid checkpoints the `UndoBuffer`; at the end the viewport refreshes and `ToolController.fireEdited()` updates the status bar. Scene and selection changes run on the EDT because their listeners update Swing. |
| `Tools` | Maps `IBlocksPlugin`s to script names: menu prefix (`edit`, `file`, `gen`, `mod`, `paint`, `view`) + snake_case name, e.g. `mod_move`. Fills the parameter bean from positional settings (dialog order, `DescribedBeanInfo`) or keyword settings (bean property names); strings go through the dialog's own property editors. A tool's reported error (via its callback) is thrown, so Python sees it. |
| `smedit.py` | The Python API, kept thin: wrappers that make Java objects feel like Python (`grid[x, y, z]`, properties, `help()` text from `Tools.describe`). |
| `PythonConsolePanel` | The dock panel (`"python"`, tabbed with Console). Runs Python on a single daemon thread so long scripts don't freeze the UI; shows the download button until `PythonRuntime.isInstalled()`. |

**Extending the API.** Add a public method to `ScriptHost`, then wrap it in
`smedit.py` so it reads like Python (a property, a method on `Grid`/`Object`).
Only *public* methods on *public* classes are callable from Python. Pass
simple types across the boundary — Python lists arrive as `java.util.List`,
ints as `Number`; return Java collections or arrays and convert in `smedit.py`.
Anything that fires Swing listeners must go through `ScriptHost.onEdt`. Add a
console-level test to `ScriptingTest`.

**Threading.** Python runs on the panel's `python` thread and edits grids in
place, the same way plugins already edit them from `RunnableLogic`'s worker
thread; the renderer may briefly see a half-edited grid until the end-of-command
refresh.

**Tests.** `ScriptingTest` runs real Python. Gradle resolves the `graalpy`
configuration and passes the jar paths as `-Dsmedit.graalpy.classpath`, which
`PythonRuntime` uses instead of the download (only the `test` task does this, so
`jar`/`run`/release builds never fetch GraalPy). The same property works for a
manual run without downloading:
`./gradlew run -Dsmedit.graalpy.classpath=<jars>`.

**Upgrading GraalPy.** Change `graalpyVersion` in `build.gradle`, run
`./gradlew generateGraalPyLock`, and commit the regenerated `graalpy.lock`.
It installs into a new versioned folder, so after updating SMEdit users see the
Python panel's download button again.

---

## 5. Code-health issues (ranked)

1. ✅ **RESOLVED (Phase 0) — entry point.** `mainClass`/manifest now point at the
   real `smc.smedit.SMEdit` (renamed from `jo.sm.edit.SMEdit`); the remote
   `jo_sm.jar`/`Boot` download was removed and `RenderFrame` is launched in-tree.
   `./gradlew run` works on the Java 25 toolchain.
2. ✅ **RESOLVED (Phase 0) — `sys_paths` hack + native loading.** The reflective
   `ClassLoader.sys_paths` mutation (threw on Java 9+) was removed from
   [StarMadeLogic.java](../src/main/java/smc/smedit/logic/StarMadeLogic.java);
   LWJGL 3 natives are now bundled in the jar (see §3), so the
   `org.lwjgl.librarypath` install-natives workaround is gone too.
3. ✅ **RESOLVED (Phase 2) — plugin registration.** The in-tree plugins are now
   wired into the menus via `BuiltinPlugins.register()` (see §4). Classifications are
   now typed enums; external-jar discovery (`Class.newInstance()`, manifest attrs)
   remains as an optional later cleanup.
4. **~30k LOC of vendored `javax.vecmath`** (`smc.smedit.vecmath`, 41 files after the
   Phase-1 dead-file trim). **Deferred:** re-analysis showed no zero-risk deletions
   remain — every class is cross-referenced, and the double-precision cluster is
   reachable from the externally-used float classes, so trimming it means the same
   cross-type-method surgery that previously produced 182 compile errors. It's pure
   LOC cleanup with no functional payoff, so it's parked until after the initial
   release.
5. ✅ **Swing EDT — startup fixed.** `SMEdit.main` now marshals all Swing
   startup (look-and-feel, folder chooser, `OptionScreen`) onto the EDT via
   `SwingUtilities.invokeLater` (`GpuOffload` stays first on the main thread, before
   any AWT init); `RenderFrame.startup()` is reached only from `OptionScreen`'s
   EDT button handler, so the frame is now built/shown on the EDT. The ~1s install
   load (plugin registration + block config) runs on a worker thread before the
   frame is built. The separate LWJGL render thread coexists by design.
6. 🟡 **Logging — critical paths use the framework; bulk sweep pending.** Config/
   startup errors now go through `java.util.logging` (routed to the log tab/file by
   `smc.smedit.log`), and 11 redundant `printStackTrace()`-after-`log.log` calls
   were removed. A wider sweep of the remaining ~260 `System.out/err` prints +
   `printStackTrace()` in non-critical paths is a follow-up.
7. 🟡 **Silent catches — config I/O fixed.** The empty catch blocks in `Paths`
   (settings read/write) and `OptionScreen`, plus the unchecked `mkdirs()` in
   `GlobalConfiguration.createDirectories`, now log a warning. Other empty catches
   in non-critical utilities remain a follow-up.
8. **Duplication & dead code.** `SparseMatrixNew`/`SparseMatrixOld` (vs the used
   `SparseMatrix`), `*Action`/`*Action1` menu-vs-toolbar duplicate pairs,
   `ent.cmd` CLI tools bundled into the GUI jar, ~294 commented-out statements.
9. ✅ **RESOLVED (Phase 0) — LWJGL dependency.** The vendored LWJGL 2.9.1 SDK
   (`jo_sm/lwjgl-2.9.1/`) was deleted. **2026-11:** migrated to LWJGL 3.3.6 with
   bundled natives and a Vulkan-first viewport (see §3).
10. **Pervasive legacy provenance** — 207 files carry a misspelled
    `@Auther Jo Jaquinta`; scattered deprecated APIs (`new Integer/Double`,
    `Class.newInstance`, `java.util.Date`). Cosmetic, but signals a tree that
    never had a lint/format pass.
11. ✅ **RESOLVED (Phase 0) — remote-code-download.** The startup path no longer
    fetches or executes `jo_sm.jar`/`Boot`, and the `jo_sm.jar`/`JoFileMods.jar`
    download in `Paths.validateCurrentDirectory()` was removed. (The `Update`
    self-updater class remains in-tree but unused — dead code to delete in a
    later phase.)
12. ✅ **RESOLVED (Phase 4) — tests + CI.** A JUnit 5 suite now covers the format
    round-trips (`.smd3` read/write, v5 header/logic/meta), blueprint loading,
    block-color approximation, and plugin registration; GitHub Actions builds the
    jar on every push (`.github/workflows/build.yml`) and publishes the docs site
    (`docs.yml`). See §6.

---

## 6. Test coverage & CI ✅

Addressed in Phase 4. `src/test/java` holds a JUnit 5 suite focused on the
highest-risk core — the format bit-packing/chunk-offset code — plus the new
subsystems:

- `ship/logic/Smd3LogicTest`, `Smbp5LogicTest` — `.smd3` and v5 header/logic/meta
  round-trips (including a real Isanth fixture, guarded by `assumeTrue`).
- `logic/BlueprintLoadTest` — end-to-end load of a modern blueprint directory.
- `ui/BlockColorApproxTest` — texture color sampling + on-disk cache invalidation.
- `plugins/BuiltinPluginsTest` — plugin/factory registration and menu queries.

CI runs `./gradlew build` on every push via `.github/workflows/build.yml`. The
install-dependent tests self-skip when no StarMade install is present, so CI
stays green while local runs exercise the full path.

---

## 7. Build & run

- `build.gradle`: `java` + `application` plugins, Java 25 toolchain, group
  `smc.smedit`, version `3.0.0`. **Dependencies** = `org.lwjgl.lwjgl:lwjgl:2.9.3`
  + `:lwjgl_util:2.9.3` from Maven Central (Java classes only; the LWJGL natives
  are loaded at runtime from the StarMade install — see §3), `com.formdev:flatlaf`
  (look-and-feel), and JUnit 5 for tests. A `sourceSets` rule also packages the
  plugin/factory data files (`**/*.xml`, `**/*.dae`) that live under
  `src/main/java` so they resolve as classpath resources at runtime.
- `mainClass` / manifest → `smc.smedit.SMEdit` (the real entry class after the
  Phase-0 rename). `./gradlew run` launches the editor on the Java 25 toolchain.
- Build/run needs a JDK 21 (there may be no `java` on `PATH`; e.g. IntelliJ's
  managed `~/.jdks/temurin-21.*` — set `JAVA_HOME`).
- Some runtime resources (the default `Omen-Navy-Class` blueprint, texture
  packs) are still expected under `<starmade.home>/third-party/SMEdit/` rather
  than bundled — a follow-up now that the remote-download bootstrap is gone.

---

## 8. Suggested modernization roadmap

Ordered so each phase unblocks the next. Items marked 🔴 are prerequisites to a
working build.

**Phase 0 — make it build & run (🔴 blockers) — ✅ DONE**
- ✅ Renamed `jo.* → smc.smedit.*` (464 files, "promote" mapping; entry class is
  now `smc.smedit.SMEdit`, matching `build.gradle`).
- ✅ Dropped the remote `Boot`/`jo_sm.jar` download + the `Update` auto-updater;
  `RenderFrame` is launched in-tree from `OptionScreen`'s "Start SMEdit" button.
- ✅ Removed the `sys_paths` reflection hack; LWJGL natives load from the install
  via `org.lwjgl.librarypath`.
- ✅ LWJGL 2.9.1 → 2.9.3 (Maven) and **OpenGL is now the default renderer** (with
  software fallback), rendering on the **discrete GPU** on Linux hybrid systems
  (`GpuOffload`). `./gradlew run` works on the Java 25 toolchain.
- ✅ StarMade-dir discovery: removed the recursive `$HOME` scan (saved → cwd →
  common locations → folder picker), relaxed validation to `StarMade.jar` only,
  and added a **Browse…** button + folder chooser for manual selection.

**Phase 1 — dependencies & structure (partial)**
- ✅ LWJGL: vendored 2.9.1 replaced by 2.9.3 from Maven Central + install natives
  (done with the Phase-0 OpenGL work). A future LWJGL 3 migration (GLFW
  window/input, affecting `JGLCanvas`/`DrawLogic`/`NodeDrawHandler`) is optional.
- ⏸️ **Deferred: shrink vendored `smc.smedit.vecmath`.** Step 1 done (deleted 21
  dead files, 85→41 files); steps 2-3 (strip double overloads / rewrite
  `TransformInteger`) are parked — re-analysis found no zero-risk deletions left
  and the remaining trim is high-risk cross-type surgery with no functional value
  (see §5.4). Not a release blocker.
- Follow-up: delete remaining dead code (`SparseMatrix{New,Old}`, `*Action1`
  dupes, commented blocks, the unused `Update`/`getDownloadCaches` remnants);
  move `ent.cmd` tools out of the GUI jar.

**Phase 2 — plugin system rework — ✅ DONE**
- ✅ Built-in plugins are compiled into the app and registered directly via
  `BuiltinPlugins.register()` (see §4), replacing the download-a-jar model;
  external plugin jars are still discovered. Factory data files are now packaged.
- Optional later polish: migrate external-jar discovery to `ServiceLoader`
  (✅ classifications are now enums), decouple from concrete
  `SparseMatrix<Block>`.

**Phase 3 — correctness & format — ✅ DONE** (see [STARMADE_COMPATIBILITY.md](STARMADE_COMPATIBILITY.md))
- ✅ Reads **and writes** the current `.smd3` / 32³ / v6 segment format with the
  corrected per-block bit layout, plus v5 `header`/`meta` and v0 `logic`.
- ✅ Block metadata is driven from `BlockConfig.xml` at runtime, and render colors
  are sampled from the game's block textures (cached to disk — see the
  compatibility doc).
- ✅ Logic connections (round-trip): SMEdit reads the modern `logic.smbpl`
  control map correctly (the reader previously mis-parsed the `-1026` disk marker
  and returned empty) and preserves it on save. Loading a ship records its control
  map against the exact grid instance; `saveBlueprint` writes it back only when the
  model is still that grid, so an edited/imported/new grid safely falls back to an
  empty map (a wrong map is worse than an empty one). Verified by a byte-exact
  round-trip (`LogicLogicTest`) and an end-to-end load→save fixture test
  (`BlueprintSaveTest`), both using the bundled `blueprints/` fixtures.
- Remaining: *synthesizing* a control map for edited/new ships (vs. preserving a
  loaded one) still needs the coordinate-space confirmation done in-game; and the
  meta has no `SEG_MANAGER` tag yet.

**Phase 4 — quality & UX (largely done)**
- ✅ JUnit test set (round-trip format tests + subsystem coverage) + GitHub Actions
  CI and docs publishing.
- ✅ FlatLaf dark look-and-feel.
- 🟡 Stability pass (partial): top-level Swing startup moved onto the EDT; config/
  startup I/O errors now logged (no longer swallowed); redundant `printStackTrace`
  removed. Remaining: the bulk `System.out/err`→logger sweep and the non-critical
  empty catches. Further README items (improved camera/2D modes, cross-sections,
  workspace layouts) are post-release. Python scripting shipped (§4a).
