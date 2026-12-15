package smc.smedit.ui.keymap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

import javax.swing.AbstractAction;
import javax.swing.KeyStroke;

import org.junit.jupiter.api.Test;

import smc.smedit.ui.tool.EditorTool;

class KeymapTest {

    private static Keymap fresh() {
        Keymap km = new Keymap();
        BuiltinCommands.registerToolsAndCamera(km);
        // Every other command any preset binds (menu actions live in RenderFrame), as a
        // plain trigger, so the conflict checks cover them all.
        for (KeymapPreset p : KeymapPreset.values()) {
            for (String id : p.all().keySet()) {
                if (km.command(id) == null) {
                    km.register(Command.trigger(id, id, "Menu", new AbstractAction() {
                        @Override
                        public void actionPerformed(ActionEvent e) {
                        }
                    }));
                }
            }
        }
        return km;
    }

    @Test
    void parseFormatRoundTrip() {
        List<KeyStroke> ks = KeyStrokes.parseList("menu shift Z|F5|NUMPAD1");
        assertEquals(3, ks.size());
        assertEquals(KeyEvent.VK_Z, ks.get(0).getKeyCode());
        assertTrue((ks.get(0).getModifiers() & InputEvent.SHIFT_DOWN_MASK) != 0);
        assertEquals(ks, KeyStrokes.parseList(KeyStrokes.format(ks)));
        assertTrue(KeyStrokes.parseList("none").isEmpty());
        assertTrue(KeyStrokes.parseList("bogus stroke").isEmpty());
        assertEquals("none", KeyStrokes.format(List.of()));
    }

    @Test
    void plainKeys() {
        assertTrue(KeyStrokes.isPlain(KeyStrokes.parse("V")));
        assertTrue(KeyStrokes.isPlain(KeyStrokes.parse("shift A")));
        assertFalse(KeyStrokes.isPlain(KeyStrokes.parse("ctrl Z")));
        assertFalse(KeyStrokes.isPlain(KeyStrokes.parse("F2")));
    }

    @Test
    void everyPresetParsesAndHasNoInternalConflicts() {
        Keymap km = fresh();
        for (KeymapPreset p : KeymapPreset.values()) {
            Map<String, String> raw = new HashMap<>();
            p.define(raw);
            raw.forEach((id, spec) -> assertEquals(spec.split("\\|").length, p.defaults(id).size(),
                    p + " " + id + " has an unparseable key: " + spec));
            for (Command c : km.commands()) {
                for (KeyStroke ks : p.defaults(c.id())) {
                    assertTrue(Keymap.conflicts(km.commands(), p::defaults, c, ks).isEmpty(),
                            p + ": " + c.id() + " " + ks + " conflicts");
                }
            }
        }
    }

    @Test
    void defaultPresetKeepsTodaysKeys() {
        KeymapPreset d = KeymapPreset.DEFAULT;
        assertEquals(List.of(KeyStrokes.parse("V")), d.defaults(CommandIds.tool(EditorTool.SELECT)));
        assertTrue(d.defaults(CommandIds.tool(EditorTool.ERASE)).isEmpty());
        assertEquals(List.of(KeyStrokes.parse("W")), d.defaults(CommandIds.CAMERA_FORWARD));
        assertEquals(List.of(KeyStrokes.parse("menu Z")), d.defaults(CommandIds.EDIT_UNDO));
    }

    @Test
    void overridesWinAndPersistOnlyDifferences() {
        Keymap km = fresh();
        String paint = CommandIds.tool(EditorTool.PAINT);
        Map<String, List<KeyStroke>> o = new HashMap<>();
        o.put(paint, List.of(KeyStrokes.parse("K")));
        o.put(CommandIds.tool(EditorTool.SELECT), KeymapPreset.DEFAULT.defaults(CommandIds.tool(EditorTool.SELECT)));
        o.put(CommandIds.CAMERA_UP, List.of());
        km.apply(KeymapPreset.DEFAULT, o);

        assertEquals(List.of(KeyStrokes.parse("K")), km.bindings(paint));
        assertTrue(km.bindings(CommandIds.CAMERA_UP).isEmpty());
        assertEquals(2, km.overrides().size(), "an override equal to the default is dropped");

        Properties props = new Properties();
        props.setProperty(Keymap.PROP_PREFIX + "stale", "X");
        km.store(props);
        assertNull(props.getProperty(Keymap.PROP_PREFIX + "stale"));
        assertEquals("none", props.getProperty(Keymap.PROP_PREFIX + CommandIds.CAMERA_UP));

        Keymap back = fresh();
        props.setProperty(Keymap.PROP_PRESET, "blender");
        back.load(props);
        assertEquals(KeymapPreset.BLENDER, back.preset());
        assertEquals(List.of(KeyStrokes.parse("K")), back.bindings(paint));
        assertEquals(KeymapPreset.BLENDER.defaults(CommandIds.tool(EditorTool.MOVE)),
                back.bindings(CommandIds.tool(EditorTool.MOVE)));
    }

    @Test
    void holdKeysClaimTheirShiftVariant() {
        Command fly = Command.hold("f", "f", "Camera");
        Command tool = Command.trigger("t", "t", "Tools", null);
        KeyStroke w = KeyStrokes.parse("W");
        assertTrue(Keymap.clash(tool, w, fly, w));
        assertTrue(Keymap.clash(tool, KeyStrokes.parse("shift W"), fly, w));
        assertFalse(Keymap.clash(tool, KeyStrokes.parse("ctrl W"), fly, w));
        assertFalse(Keymap.clash(tool, KeyStrokes.parse("shift W"), tool, w));
    }

    @Test
    void conflictDetectionFindsTheOtherCommand() {
        Keymap km = fresh();
        Command erase = km.command(CommandIds.tool(EditorTool.ERASE));
        List<Keymap.Conflict> c = Keymap.conflicts(km.commands(), km::bindings, erase, KeyStrokes.parse("E"));
        assertEquals(1, c.size());
        assertEquals(CommandIds.CAMERA_UP, c.get(0).command().id());
    }

    @Test
    void snapStepCommandsAreBoundInEveryPreset() {
        for (KeymapPreset p : KeymapPreset.values()) {
            for (String id : new String[]{CommandIds.BRUSH_ROTATE, CommandIds.BRUSH_SLAB_STEP,
                    CommandIds.NUDGE_X_POS, CommandIds.NUDGE_Y_NEG, CommandIds.ENTITY_ROTATE_Y_POS}) {
                assertFalse(p.defaults(id).isEmpty(), p + " leaves " + id + " unbound");
            }
        }
    }

    @Test
    void heldCommandLookup() {
        Keymap km = fresh();
        assertEquals(CommandIds.CAMERA_FORWARD, km.heldCommand(KeyEvent.VK_W, 0));
        assertEquals(CommandIds.CAMERA_FORWARD, km.heldCommand(KeyEvent.VK_W, InputEvent.SHIFT_DOWN_MASK));
        assertNull(km.heldCommand(KeyEvent.VK_W, InputEvent.CTRL_DOWN_MASK));
        assertTrue(km.isHeld(CommandIds.CAMERA_FORWARD, Set.of(KeyEvent.VK_W)));
        km.apply(KeymapPreset.MAYA, Map.of());
        assertEquals(CommandIds.CAMERA_FORWARD, km.heldCommand(KeyEvent.VK_UP, 0));
        assertNull(km.heldCommand(KeyEvent.VK_W, 0));
        assertEquals(CommandIds.tool(EditorTool.MOVE), km.triggerFor(KeyStrokes.parse("W")).id());
    }
}
