package smc.smedit.logic.macro;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import smc.smedit.data.SparseMatrix;
import smc.smedit.plugins.BuiltinPlugins;
import smc.smedit.plugins.all.macro.MacroRecordPlugin;
import smc.smedit.ship.data.Block;

/** Runs real Python macros on the pinned GraalPy jars (Gradle passes their paths in). */
class MacroPythonTest {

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
    void recordedMacroRunsATool() throws Exception {
        BuiltinPlugins.register();
        SparseMatrix<Block> grid = new SparseMatrix<>();
        grid.set(8, 8, 8, new Block((short) 1)); // ship core: Move keeps it in place
        grid.set(8, 8, 12, new Block((short) 5));

        // Exactly what the recorder writes, so recorded macros stay valid Python.
        String script = MacroRecordPlugin.header("Shift", "Test", "ship modify 50", "Quote \"\"\" in text")
                + "assert 'modMove' in smedit.tools()\n"
                + "grid = smedit.run(" + MacroRecordPlugin.pythonString("modMove") + ", grid, 0, 0, 2)\n";
        Object result = MacroLogic.eval(script, "shift.py", props(grid));

        assertTrue(result instanceof SparseMatrix, "macro should return the tool's grid, got " + result);
        @SuppressWarnings("unchecked")
        SparseMatrix<Block> moved = (SparseMatrix<Block>) result;
        assertNull(moved.get(8, 8, 12), "Move should shift the hull block");
        assertEquals(1, moved.get(8, 8, 8).getBlockID(), "Move keeps the core where it was");
    }

    @Test
    void recorderWritesValidPythonLiterals() {
        assertEquals("None", MacroRecordPlugin.pythonLiteral(new Object(), null));
        assertEquals("None", MacroRecordPlugin.pythonLiteral(null, "x"));
        assertEquals("True", MacroRecordPlugin.pythonLiteral(Boolean.TRUE, "true"));
        assertEquals("42", MacroRecordPlugin.pythonLiteral(42, "42"));
        assertEquals("\"2.5\"", MacroRecordPlugin.pythonLiteral(2.5, "2.5"));
        assertEquals("\"a\\\"b\\\\c\\nd\"", MacroRecordPlugin.pythonLiteral("a\"b\\c\nd", null));
    }

    @Test
    void pythonErrorsNameTheLine() {
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> MacroLogic.eval("x = 1\ny = not_defined\n", "bad.py", props(new SparseMatrix<>())));
        assertTrue(e.getMessage().contains("NameError"), e.getMessage());
        assertTrue(e.getMessage().contains("line 2"), e.getMessage());
    }

    @Test
    void unknownToolsSayHowToListThem() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> MacroLogic.eval("grid = smedit.run('noSuchTool', grid)", "t.py", props(new SparseMatrix<>())));
        assertTrue(e.getMessage().contains("smedit.tools()"), e.getMessage());
    }

    @Test
    void macroThatLeavesGridAloneReturnsIt() throws Exception {
        SparseMatrix<Block> grid = new SparseMatrix<>();
        assertNotNull(MacroLogic.eval("import math\nn = math.sqrt(4)\n", "noop.py", props(grid)));
    }

    private static Map<String, Object> props(SparseMatrix<Block> grid) {
        Map<String, Object> props = new HashMap<>();
        props.put("grid", grid);
        return props;
    }
}
