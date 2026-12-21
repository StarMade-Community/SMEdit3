# Python scripting

New to it? Start with the [first-script tutorial](tutorials/first-script.md).

SMEdit has a Python 3 console and API, similar to Blender's. You can type
commands in the **Python** panel or run `.py` script files. Anything you can do
from the menus can be scripted, along with block-by-block edits that no menu
tool covers.

## Python support (one-time download)

SMEdit runs Python on [GraalPy](https://graalpy.org/), a Python 3 that runs
inside Java. It's about 160 MB, so it isn't included in the installer. The first
time you open the **Python** panel (**Window → Python**), it offers to download
it:

- **Download Python** fetches it from Maven Central, with a progress bar. Every
  file is checked against a checksum built into SMEdit before it's used.

It's stored in `<StarMade folder>/third-party/SMEdit/python/`. Delete that
folder to free the space; the panel offers the download again.

## The console

The **Python** panel sits in a tab next to **Console** at the bottom of the
window. Type a line and press Enter. Expressions print their value, and
variables stay around between commands.

- **Tab** completes names (`smedit.ops.mod_` then Tab lists every Modify tool).
- **Up / Down** recall earlier commands.
- **Run Script…** runs a `.py` file in the same Python session.
- **Stop** interrupts a command or script that's taking too long.

Three names are ready to use: `smedit` (the API), `C` (short for
`smedit.context`) and `D` (short for `smedit.data`).

```python
>>> C.object
<Object 'My Ship': 1520 blocks>
>>> C.grid[0, 0, 0]
1
>>> smedit.blocks.name(1)
'SHIP_CORE'
```

Each command or script is a single undo step: **Edit → Undo** reverses
everything it changed in the active object.

## The `smedit` API

| Name | What it is |
|------|------------|
| `smedit.context.object` | The object you're editing (the active one in the Scene panel). |
| `smedit.context.grid` | Its blocks, as a `Grid`. |
| `smedit.context.selection` | Selected cells as a list of `(x, y, z)`. Assign a list to change it. |
| `smedit.data.objects` | Every object in the scene. |
| `smedit.data.new_object(name)` | Adds an empty object. |
| `smedit.ops.<tool>(...)` | Runs a menu tool (see below). |
| `smedit.blocks.<NAME>` | A block id by name, e.g. `smedit.blocks.GREY_STANDARD_ARMOR`. `smedit.blocks.name(id)` goes the other way. |

`help(smedit)`, `help(smedit.Grid)` and `help(smedit.ops.mod_move)` show the
details in the console.

### Grids

A `Grid` holds one object's blocks, addressed by `(x, y, z)`:

```python
g = C.grid
g[0, 0, 0]                                   # block id, or None if empty
g[0, 0, 5] = smedit.blocks.GREY_STANDARD_ARMOR
del g[0, 0, 5]                               # or: g[0, 0, 5] = None
len(g)                                       # number of blocks
g.bounds                                     # ((min x, y, z), (max x, y, z))
for (x, y, z), block in g.items():
    ...
g.block(0, 0, 0)                             # the Block itself: orientation, hit points
```

### Objects

```python
for obj in D.objects:
    print(obj.name, len(obj.grid), obj.visible)
obj.name = "Escort"
obj.visible = False
obj.activate()       # make it the one you're editing
obj.remove()
```

### Tools

`smedit.ops` holds every tool from the menus. A tool's name is its menu
(`edit`, `file`, `gen`, `mod`, `paint` or `view`) followed by its name in
snake_case, e.g. `mod_move`, `edit_harden`, `paint_stripes`.
`dir(smedit.ops)` lists them all.

Settings are the fields of the tool's dialog. Pass them in the order the dialog
shows them, or by name; `help(smedit.ops.<tool>)` lists them with their current
values. Settings you leave out keep their defaults.

```python
smedit.ops.mod_move(0, 0, 2)                 # runs on the active object
smedit.ops.edit_harden()
smedit.ops.paint_camo(style="Digital", scale=1.5, turn=30)
smedit.ops.file_import_3d_model(file="/path/to/model.obj")   # adds a new object
```

A tool normally edits the active object, as the menu does. Pass `grid=` to run
it on another grid; the active object is left alone and the tool's result is
returned.

## An example script

Save this as `armor_stripe.py` and use **Run Script…**:

```python
import smedit

g = smedit.context.grid
changed = 0
for (x, y, z), block in g.items():
    if block == smedit.blocks.GREY_STANDARD_ARMOR and z % 4 == 0:
        g[x, y, z] = smedit.blocks.BLACK_STANDARD_ARMOR
        changed += 1
print("Painted", changed, "blocks black")
```

Scripts are ordinary Python 3, so loops, functions and the standard library
(`math`, `random`, `json` and so on) all work. Each script starts with a fresh
set of variables, but it shares the console's Python session.

## The script editor

**Scripts → Script Editor…** opens a small editor for writing scripts without
leaving SMEdit. **Run** (or Ctrl/Cmd+Enter) runs the text in the console's
Python session, so you don't have to save first; output appears in the Python
console. Ctrl/Cmd+S saves and Ctrl/Cmd+Z undoes.

## Startup scripts and menu items

Every `.py` file in SMEdit's `scripts/startup` folder runs, in name order, when
SMEdit starts (**Scripts → Open Startup Scripts Folder** opens it). Use them
together with `smedit.menu_item` to add your own entries to the Scripts menu:

```python
import smedit

def armor_count():
    g = smedit.context.grid
    n = sum(1 for _, b in g.items() if b == smedit.blocks.GREY_STANDARD_ARMOR)
    print(n, "grey armor blocks")

smedit.menu_item("Count Grey Armor", armor_count)
```

Each menu item runs as one undo step, like a console command.

!!! warning "Only run scripts you trust"
    As in Blender, scripts have the same access to your computer as SMEdit
    itself: they can read and write files and call any Java code.

!!! note "Macros"
    Earlier versions of SMEdit had macros (recorded tool sequences, saved as
    JavaScript and later Python). Scripting replaces them. A recorded Python
    macro's `smedit.run("modMove", grid, 0, 0, 2)` lines become
    `smedit.ops.mod_move(0, 0, 2)`.
