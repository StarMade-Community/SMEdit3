# Your first Python script

This guide uses the Python console to look at a ship, change some blocks, and
then turns that into a script you can run again. The full API is in
[Python scripting](../scripting.md).

## 1. Open the Python panel

Open a blueprint (see [Opening a blueprint](opening-a-blueprint.md)), then click
the **Python** tab next to **Console** at the bottom of the window. If it isn't
there, use **Window → Python**.

The first time, the panel offers **Download Python (160 MB)**. Click it and wait
for the progress bar; this only happens once.

![Python panel](../images/python-console.png)

!!! tip "Give it some room"
    The panel starts short. Drag the divider above it upward to see more
    output.

## 2. Look at your ship

Click the input line at the bottom of the panel and type each line, pressing
Enter after each one. The first command takes a few seconds while Python starts.

```python
>>> C.object
<Object 'Isanth Type-PNR-25-M': 3122 blocks>
>>> len(C.grid)
3122
>>> C.grid.bounds
((2, 11, 3), (30, 18, 37))
```

(Your ship's name and numbers will differ.)

`C` is short for `smedit.context`: what you're working on. `C.grid` holds the
active object's blocks, and `bounds` gives the corners of the box they fill.

Count the blocks of each type:

```python
>>> from collections import Counter
>>> counts = Counter(block for _, block in C.grid.items())
>>> for b, n in counts.most_common(3):
...     print(smedit.blocks.name(b), n)
...
```

This prints your ship's three most common block types and how many of each
there are. (The `...` lines are explained in the next step.)

## 3. Change some blocks

Repaint every grey armor block on the ship's top layer black:

```python
>>> g = C.grid
>>> top = g.bounds[1][1]
>>> for (x, y, z), block in g.items():
...     if y == top and block == smedit.blocks.GREY_STANDARD_ARMOR:
...         g[x, y, z] = smedit.blocks.BLACK_STANDARD_ARMOR
...
```

The `...` prompt means Python is waiting for the rest of the block. Press Enter
on an empty line to run it. The viewport updates when the command finishes.

Don't like it? **Edit → Undo** (or the Undo toolbar button) reverses the whole
command in one step.

## 4. Use a menu tool

Every tool in the menus is in `smedit.ops`. Type `smedit.ops.mod_` and press
**Tab** to list the Modify tools, then look at one:

```python
>>> help(smedit.ops.mod_move)
```

`help` lists the tool's settings in the order its dialog shows them. Run it
with settings in that order, or by name:

```python
>>> smedit.ops.mod_move(0, 0, 2)
```

## 5. Save it as a script

Put the steps in a file, for example `paint_top.py`:

```python
import smedit

g = smedit.context.grid
top = g.bounds[1][1]
painted = 0
for (x, y, z), block in g.items():
    if y == top and block == smedit.blocks.GREY_STANDARD_ARMOR:
        g[x, y, z] = smedit.blocks.BLACK_STANDARD_ARMOR
        painted += 1
print("Painted", painted, "blocks")
```

In the Python panel, click **Run Script…** and choose the file. (Or write it
in **Scripts → Script Editor…** and press **Run**, without saving first.) Its output
appears in the panel, and as in the console, Undo reverses the whole run.

If a script runs too long or gets stuck in a loop, click **Stop**.

## Next steps

- [Python scripting](../scripting.md) covers the whole API: objects, selection
  and running tools on other grids.
