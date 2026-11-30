# Macros

A macro is a Python script that runs SMEdit tools in sequence, for example
"move the ship, then harden its hull". You can record one by using the tools as
normal, or write one by hand.

## Python support (one-time download)

Macros run on [GraalPy](https://graalpy.org/), a Python 3 that runs inside
Java. It's about 160 MB, so SMEdit doesn't include it in the installer. The
first time you run a macro, SMEdit asks to download it:

- **Download** fetches it from Maven Central, with a progress bar. Every file
  is checked against a checksum built into SMEdit before it's used.
- **No** cancels the macro. SMEdit asks again next time.

It's stored in `<StarMade folder>/third-party/SMEdit/python/`. Delete that
folder to free the space; SMEdit downloads it again if you run another macro.

## Recording a macro

1. **Operations → Macro → Record…** and fill in a name, author, description and
   where the macro should appear in the menus.
2. Use tools as normal. Each one is recorded with the settings you chose.
3. **Operations → Macro → Stop Recording** saves the macro to
   `<StarMade folder>/third-party/SMEdit/Plugins/macros/<name>.py`.

The macro then appears in the **Operations** menu like any other tool.

## Running a macro

- Saved macros appear in the **Operations** menu, grouped by the menu you chose when recording.
- **Operations → Macro → Run…** runs any `.py` macro file.

## Writing a macro by hand

A recorded macro looks like this:

```python
# Name: Shift and harden
# Author: You
# Classification: ship modify 50
"""DescriptionStart
Moves the ship 2 blocks along the fore/aft axis, then hardens the hull.
DescriptionEnd"""

grid = smedit.run("modMove", grid, 0, 0, 2)
grid = smedit.run("editHarden", grid)
```

- The `# Name:`, `# Author:` and `# Classification:` lines and the
  `DescriptionStart`/`DescriptionEnd` block tell SMEdit how to list the macro.
  The classification is the object type (`all`, `ship`, `station`, `shop`,
  `planet` or `floatingrock`), the menu (`edit`, `file`, `generate`,
  `modify`, `paint` or `view`) and an optional sort priority.
- `grid` holds the blocks being edited. Whatever `grid` holds when the macro
  ends is the result.
- `smedit.run(tool, grid, settings...)` runs a tool. The settings are in the
  order the tool's dialog shows them. `None` keeps a setting's default.
- Tool names are the menu (`edit`, `file`, `gen`, `mod`, `paint` or `view`)
  followed by the tool's name without spaces, like `modMove` or `editHarden`.
  `smedit.tools()` lists them all.

Macros are ordinary Python 3, so loops, functions and the standard library
(`math`, `random` and so on) all work. A macro can call any public method on
the objects SMEdit gives it, so only run macros you trust.

If a macro fails, SMEdit shows the Python error and the line it happened on.

!!! note "Older JavaScript macros"
    Earlier versions of SMEdit wrote macros in JavaScript (`.js`). Java no
    longer includes a JavaScript engine, so those can't run; record them again
    or rewrite them in Python.
