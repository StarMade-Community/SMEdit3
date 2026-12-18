package smc.smedit.logic.script;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import smc.smedit.data.SparseMatrix;
import smc.smedit.logic.SelectionModel;
import smc.smedit.logic.StarMadeLogic;
import smc.smedit.plugins.BuiltinPlugins;
import smc.smedit.ship.data.Block;
import smc.smedit.vecmath.Point3i;

/** Runs the console and scripts on the pinned GraalPy jars (Gradle passes their paths in). */
class ScriptingTest {

    private final StringBuilder out = new StringBuilder();
    private final StringBuilder err = new StringBuilder();
    private ScriptEngine py;

    @TempDir
    Path tmp;

    @BeforeEach
    void setUp() {
        BuiltinPlugins.register();
        SparseMatrix<Block> grid = new SparseMatrix<>();
        grid.set(8, 8, 8, new Block((short) 1)); // ship core: Move keeps it in place
        grid.set(8, 8, 12, new Block((short) 5));
        StarMadeLogic.setModel(grid);
        py = new ScriptEngine(new ScriptHost(null), out::append, err::append);
    }

    @AfterEach
    void tearDown() {
        py.close();
    }

    /** Runs console lines; returns stdout and fails on anything written to stderr. */
    private String console(String... lines) throws Exception {
        out.setLength(0);
        for (String l : lines) {
            py.push(l);
        }
        assertEquals("", err.toString());
        return out.toString().trim();
    }

    @Test
    void lockPinsEveryJarWithAChecksum() {
        List<PythonRuntime.Jar> jars = PythonRuntime.lock();
        assertEquals(15, jars.size());
        for (PythonRuntime.Jar j : jars) {
            assertTrue(j.sha256().matches("[0-9a-f]{64}"), j.fileName());
            assertTrue(j.size() > 0, j.fileName());
            assertTrue(j.url().startsWith("https://repo1.maven.org/maven2/org/graalvm/"), j.url());
        }
        assertTrue(PythonRuntime.downloadSize() > 100L * 1024 * 1024);
    }

    @Test
    void consoleEchoesAndKeepsVariables() throws Exception {
        assertEquals("4", console("x = 2", "x * 2"));
        assertTrue(py.push("for i in range(2):"), "an open block needs more lines");
        assertTrue(py.push("    print(i)"));
        assertFalse(py.push(""), "a blank line ends the block");
        assertEquals("0\n1", out.toString().trim().substring(out.toString().trim().length() - 3));
    }

    @Test
    void readsAndEditsTheActiveGrid() throws Exception {
        assertEquals("1 None 2", console("g = C.grid", "print(g[8, 8, 8], g[0, 0, 0], len(g))"));
        console("g[1, 2, 3] = smedit.blocks.GREY_STANDARD_ARMOR", "del g[8, 8, 12]");
        SparseMatrix<Block> grid = StarMadeLogic.getModel();
        assertEquals(5, grid.get(1, 2, 3).getBlockID());
        assertNull(grid.get(8, 8, 12));
        assertEquals("[((1, 2, 3), 5), ((8, 8, 8), 1)]", console("sorted(g.items())"));
        assertEquals("((1, 2, 3), (8, 8, 12))", console("g.bounds")); // bounds don't shrink on delete
        assertEquals("'GREY_STANDARD_ARMOR'", console("smedit.blocks.name(5)"));
    }

    @Test
    void opsRunToolsOnTheActiveGrid() throws Exception {
        assertEquals("True", console("'mod_move' in dir(smedit.ops)"));
        assertEquals("True", console("'mod_move_core' in dir(smedit.ops)"));
        console("smedit.ops.mod_move(0, 0, 2)");
        SparseMatrix<Block> moved = StarMadeLogic.getModel();
        assertNull(moved.get(8, 8, 12), "Move should shift the hull block");
        assertEquals(1, moved.get(8, 8, 8).getBlockID(), "Move keeps the core where it was");
    }

    @Test
    void selectCoreSelectsTheCoreInBlocksMode() throws Exception {
        SparseMatrix<Block> grid = new SparseMatrix<>();
        grid.set(16, 16, 16, new Block((short) 1));
        grid.set(16, 16, 17, new Block((short) 5));
        StarMadeLogic.setModel(grid);
        SelectionModel sel = StarMadeLogic.getInstance().getSelection();
        sel.setMode(SelectionModel.Mode.ENTITY);
        console("smedit.ops.edit_select_core()");
        assertEquals(SelectionModel.Mode.BLOCKS, sel.getMode());
        assertEquals(List.of(new Point3i(16, 16, 16)), sel.getSelected());
    }

    @Test
    void opsTakeSettingsByName() throws Exception {
        String help = Tools.describe("mod_move");
        String first = help.substring(help.indexOf("\n  ") + 3, help.indexOf(':', help.indexOf("\n  ")));
        console("smedit.ops.mod_move(" + first + "=0)");
        err.setLength(0);
        py.push("smedit.ops.mod_move(no_such_setting=1)");
        assertTrue(err.toString().contains("help(smedit.ops.mod_move)"), err.toString());
    }

    @Test
    void toolNamesAreUniqueSnakeCase() {
        List<String> names = Tools.names();
        assertTrue(names.size() > 20, names.toString());
        assertEquals(names.size(), new HashSet<>(names).size());
        for (String n : names) {
            assertTrue(n.matches("[a-z][a-z0-9_]*"), n);
        }
        assertEquals("select_copy_to", Tools.snake("Select/Copy To..."));
        assertEquals("import_3d_model", Tools.snake("Import/3D Model..."));
        assertEquals("giants_causeway", Tools.snake("Giant's Causeway"));
    }

    @Test
    void menuItemsAndEditorSourceRun() throws Exception {
        List<String> labels = new ArrayList<>();
        ScriptHost host = new ScriptHost(null);
        host.setMenuSink(labels::add);
        try (ScriptEngine e = new ScriptEngine(host, out::append, err::append)) {
            e.runSource("import smedit\nsmedit.menu_item('Say hi', lambda: print('hi'))\n", "<editor>");
            assertEquals(List.of("Say hi"), labels);
            out.setLength(0);
            e.runMenuItem("Say hi");
            assertEquals("hi", out.toString().trim());
            assertEquals("", err.toString());
            e.runSource("x = 1\ny = nope\n", "<editor>");
            assertTrue(err.toString().contains("line 2"), err.toString());
        }
    }

    @Test
    void helpShowsAToolsSettings() throws Exception {
        assertTrue(console("help(smedit.ops.mod_move)").contains("Settings, in order:"));
    }

    @Test
    void errorsArePrintedWithTheLine() throws Exception {
        py.push("not_defined");
        assertTrue(err.toString().contains("NameError"), err.toString());
        err.setLength(0);
        File f = tmp.resolve("bad.py").toFile();
        Files.writeString(f.toPath(), "x = 1\ny = not_defined\n");
        py.runFile(f);
        assertTrue(err.toString().contains("line 2"), err.toString());
        err.setLength(0);
        py.push("smedit.ops.no_such_tool");
        assertTrue(err.toString().contains("dir(smedit.ops)"), err.toString());
    }

    @Test
    void scriptsRunInAFreshNamespaceWithStdlib() throws Exception {
        File f = tmp.resolve("s.py").toFile();
        Files.writeString(f.toPath(), "import math, smedit\nprint(int(math.sqrt(16)), __name__)\n");
        py.runFile(f);
        assertEquals("4 __main__", out.toString().trim());
        assertEquals("", err.toString());
    }

    @Test
    void completesNames() throws Exception {
        assertTrue(py.complete("smedit.ops.mod_mo").contains("smedit.ops.mod_move("), py.complete("smedit.ops.mod_mo").toString());
    }

    @Test
    void interruptStopsALoop() throws Exception {
        console("x = 1");
        Thread t = new Thread(() -> {
            try {
                Thread.sleep(1500);
            } catch (InterruptedException ignored) {
                // test ends anyway
            }
            py.interrupt();
        });
        t.start();
        py.push("while True: pass");
        py.push("");
        t.join();
        assertTrue(err.toString().contains("Stopped."), err.toString());
        err.setLength(0);
        assertEquals("1", console("x"), "the session survives a stop");
    }
}
