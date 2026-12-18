"""SMEdit's Python API.

    smedit.context   what you're working on: .object, .grid, .selection
    smedit.data      the scene: .objects, .new_object(name)
    smedit.ops       every menu tool, e.g. smedit.ops.mod_move_core(0, 0, 2)
    smedit.blocks    block ids by name, e.g. smedit.blocks.GREY_STANDARD_ARMOR
    smedit.menu_item(label, fn)   adds a Scripts-menu entry that calls fn()

In the console, C is smedit.context and D is smedit.data.
"""

# _host (ScriptHost) is injected by SMEdit before this module runs.


class Grid:
    """The blocks of one object. grid[x, y, z] is a block id, or None if empty.

    grid[x, y, z] = id       place a block (an id, or a Block from grid.block())
    grid[x, y, z] = None     remove it (or: del grid[x, y, z])
    for (x, y, z), id in grid.items(): ...
    """

    __slots__ = ("_g",)

    def __init__(self, g):
        self._g = g

    def __getitem__(self, p):
        x, y, z = p
        b = self._g.get(x, y, z)
        return None if b is None else int(b.getBlockID())

    def __setitem__(self, p, block):
        x, y, z = p
        _host.touch(self._g)
        if block is None or block == 0:
            self._g.set(x, y, z, None)
        elif isinstance(block, int):
            self._g.set(x, y, z, _host.block(block))
        else:
            self._g.set(x, y, z, block)

    def __delitem__(self, p):
        self[p] = None

    def __contains__(self, p):
        x, y, z = p
        return self._g.contains(x, y, z)

    def __len__(self):
        return self._g.size()

    def __eq__(self, other):
        return isinstance(other, Grid) and self._g.equals(other._g)

    def __hash__(self):
        return self._g.hashCode()

    def __repr__(self):
        return f"<Grid: {len(self)} blocks>"

    def block(self, x, y, z):
        """The Block at (x, y, z) with its orientation, hit points and active state, or None."""
        return self._g.get(x, y, z)

    def items(self):
        """Every ((x, y, z), id) pair. Safe to edit the grid while looping."""
        g = self._g
        for p in g.iteratorNonNull():
            b = g.get(p.x, p.y, p.z)
            if b is not None:
                yield (p.x, p.y, p.z), int(b.getBlockID())

    @property
    def bounds(self):
        """((min x, y, z), (max x, y, z)), or None when empty."""
        b = _host.bounds(self._g)
        return None if b is None else ((b[0], b[1], b[2]), (b[3], b[4], b[5]))


class Object:
    """One object in the scene."""

    __slots__ = ("_o",)

    def __init__(self, o):
        self._o = o

    @property
    def name(self):
        return self._o.getName()

    @name.setter
    def name(self, value):
        _host.rename(self._o, value)

    @property
    def visible(self):
        return self._o.isVisible()

    @visible.setter
    def visible(self, value):
        _host.setVisible(self._o, bool(value))

    @property
    def grid(self):
        return Grid(self._o.getGrid())

    def activate(self):
        """Make this the object you're editing (as clicking it in the Scene panel does)."""
        _host.activate(self._o)

    def remove(self):
        _host.removeObject(self._o)

    def __eq__(self, other):
        return isinstance(other, Object) and self._o.getId() == other._o.getId()

    def __hash__(self):
        return hash(self._o.getId())

    def __repr__(self):
        return f"<Object {self.name!r}: {len(self.grid)} blocks>"


class _Context:
    """What you're working on."""

    @property
    def object(self):
        """The active object, or None."""
        o = _host.activeObject()
        return None if o is None else Object(o)

    @property
    def grid(self):
        """The active object's blocks, or None."""
        g = _host.grid()
        return None if g is None else Grid(g)

    @property
    def selection(self):
        """Selected cells as a list of (x, y, z). Assign a list to change the selection."""
        return [(p.x, p.y, p.z) for p in _host.selection()]

    @selection.setter
    def selection(self, cells):
        _host.select([int(v) for c in cells for v in c])

    def __repr__(self):
        return f"<Context object={self.object!r}>"


class _Data:
    """The scene."""

    @property
    def objects(self):
        return [Object(o) for o in _host.objects()]

    def new_object(self, name=None):
        """Add an empty object to the scene."""
        return Object(_host.newObject(name))

    def __repr__(self):
        return f"<Data: {len(self.objects)} objects>"


def _op(name):
    def op(*settings, grid=None, **named):
        target = grid._g if isinstance(grid, Grid) else grid
        result = _host.runTool(name, target, list(settings), list(named.keys()), list(named.values()))
        return None if result is None else Grid(result)

    op.__name__ = op.__qualname__ = name
    op.__doc__ = (_host.describeTool(name) + "\n\nCall with settings in order or by name. Runs on the active"
                  " object as one undo step, or pass grid= to run on another grid and just get the result.")
    return op


class _Ops:
    """Every menu tool. help(smedit.ops.<tool>) shows its settings."""

    def __getattr__(self, name):
        if name.startswith("_") or not _host.hasTool(name):
            raise AttributeError(f"No tool '{name}'. dir(smedit.ops) lists them.")
        return _op(name)

    def __dir__(self):
        return list(_host.toolNames())

    def __repr__(self):
        return f"<smedit.ops: {len(self.__dir__())} tools>"


class _Blocks:
    """Block ids by name: smedit.blocks.GREY_STANDARD_ARMOR. smedit.blocks.name(id) goes the other way."""

    def __init__(self):
        self.__dict__.update({e.getKey(): int(e.getValue()) for e in _host.blockIds().entrySet()})

    def name(self, block_id):
        return _host.blockName(int(block_id))

    def __repr__(self):
        return f"<smedit.blocks: {len(self.__dict__)} block types>"


_menu = {}


def menu_item(label, fn):
    """Adds `label` to the Scripts menu; choosing it calls fn() as one undo step.
    Registering the same label again replaces its function. Put calls in a
    startup script (the scripts/startup folder) to have them on every launch."""
    if not callable(fn):
        raise TypeError("menu_item needs a function to call")
    _menu[str(label)] = fn
    _host.addMenuItem(str(label))


context = _Context()
data = _Data()
ops = _Ops()
blocks = _Blocks()
