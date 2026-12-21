# SMEdit3 — Architecture

A map of the code for contributors. For how SMEdit reads and writes StarMade's
blueprint format, see [StarMade compatibility](STARMADE_COMPATIBILITY.md).

SMEdit3 is a Java **Swing + LWJGL 3** desktop editor for StarMade blueprints
(ships, stations, planets). It reads and writes StarMade's blueprint folders and
provides a 3D voxel editor, a scene of docked objects, a plugin-driven set of
tools (smooth, hull, fill, import/export, …) and Python scripting.

- About 100,000 lines across 424 Java files, in one Gradle module on a Java 25
  toolchain.
- All source is under `src/main/java/smc/smedit/`.

---

## 1. Package map

| Package | Role |
|---|---|
| `smc.smedit` | `SMEdit`, the entry point |
| `smc.smedit.data` | Domain model: `StarMade` app bean, `SparseMatrix<Block>` block store, `BlockGroups` (block metadata loaded from the install), the generated `Blocks` enum, `EditHistory` / `UndoBuffer` |
| `smc.smedit.ship.data` / `ship.logic` | Blueprint file formats: `.smd3` segments (`Smd3Logic`), v5 header/logic/meta (`Smbp5Logic`), `BlueprintMeta` (meta kept byte-for-byte), rail tags and poses (`RailTag`, `RailPose`), templates (`TemplateLogic`), save-format choice; plus geometry helpers (`SmoothLogic`, `HullLogic`, …) |
| `smc.smedit.ent` | StarMade's `Tag` format (`.ent` files and meta) |
| `smc.smedit.scene` | The scene: objects, their transforms and rail docks (`Scene`, `SceneObject`, `SceneModel`, `SceneLogic`) |
| `smc.smedit.logic` | App logic: `StarMadeLogic` (app-state singleton), `BlueprintLogic`, `BlueprintMigration`, `LayerModel` (layer visibility and cross-sections), `SelectionModel`, `SliceExport` |
| `smc.smedit.logic.script` | Python scripting on GraalPy (§5) |
| `smc.smedit.mods` | Plugin interfaces (`IBlocksPlugin`, `IStarMadePluginFactory`, `Classification`, …) |
| `smc.smedit.plugins` / `factories` | The built-in tools (§4) |
| `smc.smedit.ui` | Swing UI: `RenderFrame` (main window), panels (brush, layers, scene, inspector, Python), actions, the JavaBeans property-editor framework for tool dialogs |
| `smc.smedit.ui.tool` | Editor tools on the left rail (`ToolController`, `EditorTool`) and dock picking |
| `smc.smedit.ui.lwjgl` | The hardware viewport: meshing, picking (`RaycastPicker`), move gizmo |
| `smc.smedit.util.lwjgl` | Viewport host, render thread and the Vulkan/OpenGL `RenderDevice`s — the main code touching `org.lwjgl.*` |
| `smc.smedit.util.jgl` | A small scene-graph library the viewport and the OBJ/DAE exporters build on |
| `smc.smedit.util.voxel` | Mesh voxelization and shape refinement for model import |
| `smc.smedit.util` | `Paths`, `GlobalConfiguration`, `GpuOffload`, `Updater`, `ThemeManager` |
| `smc.smedit.vecmath` | Vendored copy of Sun `javax.vecmath` (§6) |
| `smc.smedit.log` | `java.util.logging` handlers that route logs to the Console panel |

---

## 2. Application lifecycle

1. `smc.smedit.SMEdit.main()` installs the crash handler (`BugReport`), then
   `GpuOffload.preferDiscreteGpu()` (Linux dGPU re-exec, see §3) on the main
   thread, before any AWT init.
2. Everything else runs on the EDT: the saved look-and-feel is applied, then
   `Paths.validateCurrentDirectory()` finds the StarMade install — saved
   `starmade.home` → current dir → a bounded list of common install locations →
   a folder picker ([StarMadeDirChooser](https://github.com/StarMade-Community/SMEdit3/blob/master/src/main/java/smc/smedit/ui/StarMadeDirChooser.java)).
   Cancelling quits. A valid install has `StarMade.jar`.
3. `EditorLauncher.launch` runs `StarMadeLogic.setBaseDir()` on a worker thread
   (registers the plugins, discovers external plugin jars, loads the block
   config — about a second), then `startup()` builds the window on the EDT,
   starts the update check, and opens the first blueprint in the install's
   `blueprints-default`, if any.

Settings live in the in-app **Settings** dialog and are saved to `~/.josm`.
SMEdit's own folders hang off `<starmade.home>/third-party/SMEdit/`
(`Plugins/`, `Logs/`, `Cache/`, `Settings/`, `resources/`, `Screenshots/`,
`python/`, `scripts/`).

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

- [`Backend`](https://github.com/StarMade-Community/SMEdit3/blob/master/src/main/java/smc/smedit/util/lwjgl/win/Backend.java) is
  `{OPENGL, VULKAN}`, default `VULKAN`, read from the `renderer` pref
  (Preferences → Performance → *Viewport renderer*, applied on restart) and
  overridden by `-Dsmedit.renderer=vulkan|opengl` (`./gradlew run` forwards
  `-Dsmedit.*`). It is a *request*; `JGLCanvas#getActiveBackend()` says what
  actually runs.
- [`JGLCanvas`](https://github.com/StarMade-Community/SMEdit3/blob/master/src/main/java/smc/smedit/util/lwjgl/win/JGLCanvas.java) tries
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
[`RenderDevice`](https://github.com/StarMade-Community/SMEdit3/blob/master/src/main/java/smc/smedit/util/lwjgl/win/RenderDevice.java)
seam (`beginFrame` / `draw(JGLObj, mvp)` / `endFrame` / `dispose`):

- [`DrawLogic`](https://github.com/StarMade-Community/SMEdit3/blob/master/src/main/java/smc/smedit/util/lwjgl/win/DrawLogic.java) walks
  the scene graph with a CPU JOML matrix stack (like StarMade's `GlUtil`) in GL
  clip conventions. It also publishes the block group's matrices to
  `PickMatrices`, so picking, marquee and gizmo hit tests
  (`RaycastPicker`, JOML `project`/`unproject` in place of GLU) don't depend on
  the backend. The pick viewport is the canvas size in AWT pixels with a
  bottom-left origin; `JGLCanvas` re-fires AWT mouse events with Y flipped to
  match.
- [`MeshData`](https://github.com/StarMade-Community/SMEdit3/blob/master/src/main/java/smc/smedit/util/lwjgl/win/MeshData.java) flattens
  a `JGLObj` into one interleaved layout (pos, uv, rgba) with 32-bit indices.
  GL_QUADS become triangle pairs and wireframe becomes a line list of polygon
  edges. It also derives the old fixed-function state (tint = the old `glColor`,
  blend, on-top/no depth test). Its `Cache` re-uploads when an object's buffers
  change or it's `touch()`ed (the in-place glass sort does this), and frees
  meshes that haven't been drawn for 120 frames.
- One unlit shader, colour = texel × vertex colour × tint (GL_MODULATE). The
  editor never enabled GL lighting or fog, so neither is emulated. Lines are 1px
  (wide lines aren't available in GL core or MoltenVK).
- [`GLRenderDevice`](https://github.com/StarMade-Community/SMEdit3/blob/master/src/main/java/smc/smedit/util/lwjgl/win/GLRenderDevice.java):
  GL 3.3 core (4.1 core on macOS), VAO/VBO per mesh, inline GLSL.
- [`VulkanRenderDevice`](https://github.com/StarMade-Community/SMEdit3/blob/master/src/main/java/smc/smedit/util/lwjgl/win/VulkanRenderDevice.java):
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
([GpuOffload.java](https://github.com/StarMade-Community/SMEdit3/blob/master/src/main/java/smc/smedit/util/GpuOffload.java)) — NVIDIA
via `__NV_PRIME_RENDER_OFFLOAD`/`__GLX_VENDOR_LIBRARY_NAME=nvidia`, AMD via
`DRI_PRIME=1` — because those GLX vars must be set before the GL context is
created (a running JVM can't change its own environment for native libs). It
detects GPUs from `/sys/bus/pci/devices` (no external commands). macOS switches
automatically; Windows uses the driver profile. Opt out with `-igpu` or
`SMEDIT_NO_GPU_OFFLOAD=1`. Verified: this routes LWJGL onto the NVIDIA driver
(`GL_RENDERER: NVIDIA …`) instead of the Intel iGPU.
---

## 4. Plugin system

- **Interfaces** (`smc.smedit.mods`): `IStarMadePlugin` (metadata,
  `newParameterBean()`, `getClassifications()` → `List<Classification>` of
  (`EntityType`, `Subtype`) pairs, built with `Classification.of(...)` /
  `everywhere(...)`), `IBlocksPlugin` (adds
  `modify(SparseMatrix<Block>, params, StarMade, callback)`), and
  `IStarMadePluginFactory` (`getPlugins()`).
- **Built-ins** are listed in `META-INF/services` and registered by
  [`BuiltinPlugins`](https://github.com/StarMade-Community/SMEdit3/blob/master/src/main/java/smc/smedit/plugins/BuiltinPlugins.java)
  through `ServiceLoader` — 43 `IBlocksPlugin`s and 3 factories. Each is
  registered in its own `try/catch`, so one bad plugin can't stop the rest.
  It runs from `StarMadeLogic.setBaseDir`, after the base dir is set, because the
  factories parse the block config in their constructors.
- **External plugin jars** in `<home>/Plugins/*.jar` are found by
  `StarMadeLogic.discoverPlugins` through their `MANIFEST.MF` `BlocksPlugins` /
  `PluginFactories` attributes and loaded with a `URLClassLoader`.
- **Factories** (materials, vegetation, view filters) build plugins from XML
  definitions packaged as resources; each yields nothing, rather than failing,
  if its file is missing.

Each tool is a triad: `XxxPlugin` + `XxxParameters` + `XxxParametersBeanInfo`
(the last drives the auto-generated Swing dialog). The tools cover selection,
editing (harden/smooth/soften), fill and decks, hulls, move/rotate/scale/
reflect, painting (stripes/ombre/camo/text/image), terrain generators, a unified
**Import/3D Model** importer (OBJ, VRML, DAE and Binvox, voxelized in-house by
`smc.smedit.util.voxel`), Minecraft `.schematic` and template import, and OBJ,
DAE, image and template export.

---

## 5. Python scripting

Python 3 scripting (user guide: [scripting.md](scripting.md)) replaced the old
macro recorder. Users get a Blender-style console panel and an `smedit` module;
scripts drive the same `IBlocksPlugin`s the menus do.

```
PythonConsolePanel (Swing, ui/)          ScriptingTest (tests)
        │  push(line) / runFile / runSource / runMenuItem / complete / interrupt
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
| `PythonConsolePanel` | The dock panel (`"python"`, tabbed with Console). Runs Python on a single daemon thread so long scripts don't freeze the UI; shows the download button until `PythonRuntime.isInstalled()`. Also owns the **Scripts** menu: the `ScriptEditor` window, startup scripts (`<home>/scripts/startup/*.py`, run in name order once Python is installed) and items registered with `smedit.menu_item` (the label goes to Java through `ScriptHost.addMenuItem`; the function stays in Python's `smedit._menu`, so a hard session reset drops them until restart). |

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

## 6. Known limitations

- **Vendored `javax.vecmath`.** `smc.smedit.vecmath` is about 30k lines (41
  files). Every class is still referenced, and trimming it further means
  risky cross-type surgery for no functional gain, so it stays as-is.
- **External plugin jars** are still instantiated with `Class.newInstance()`
  from manifest attributes; built-ins use `ServiceLoader`.
- **Legacy provenance.** Many files from the original SMEdit carry a misspelled
  `@Auther Jo Jaquinta` tag and some deprecated APIs.
- **Retina + Vulkan on macOS** renders at 1× and is upscaled (see §3).

---

## 7. Tests & CI

`src/test/java` holds a JUnit 5 suite covering the formats (`.smd3`, v5
header/logic/meta, templates, tags, save-format choice and migration), loading
and saving real blueprints from the bundled `default-blueprints.zip` fixtures,
docked children and rail editing, the scene, plugin registration, cross-sections,
scripting, the updater, bug reports, and mesh voxelization. Tests that need a
StarMade install skip themselves when there isn't one, so CI stays green.

GitHub Actions runs `./gradlew build` on every push
(`.github/workflows/build.yml`), publishes this docs site (`docs.yml`), and builds
the release installers on demand (`release.yml`).

---

## 8. Build & run

- `build.gradle`: `java` + `application` plugins, Java 25 toolchain, version
  from `-PreleaseVersion` (default `3.0.0`). Main dependencies: LWJGL 3.3.6
  (natives for Windows, Linux and macOS bundled), `lwjgl3-awt`, JOML, lz4-java,
  FlatLaf, Modern Docking, and Ikonli (Feather icons). GraalPy is not a
  dependency; it is downloaded at runtime (§5).
- `./gradlew run` starts the editor; `./gradlew build` builds and tests the fat
  jar; `./gradlew compileShaders` rebuilds the Vulkan `.spv` files (needs `glslc`).
- Packaging: see the README's *Releasing* section. Installer icons are in
  `packaging/`.
