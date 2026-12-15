/**
 * Copyright 2014
 * SMEdit https://github.com/StarMade/SMEdit
 * SMTools https://github.com/StarMade/SMTools
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not
 * use this file except in compliance with the License. You may obtain a copy of
 * the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS, WITHOUT
 * WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the
 * License for the specific language governing permissions and limitations under
 * the License.
 **/
package smc.smedit.ui.lwjgl;

import java.awt.Component;
import java.awt.KeyboardFocusManager;
import java.awt.event.FocusEvent;
import java.awt.event.FocusListener;
import java.awt.event.KeyEvent;
import java.awt.event.KeyListener;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

import javax.swing.Timer;
import javax.swing.text.JTextComponent;

import smc.smedit.ui.keymap.CommandIds;
import smc.smedit.ui.keymap.Keymap;
import smc.smedit.ui.tool.DockPick;
import smc.smedit.vecmath.Point3f;
import smc.smedit.vecmath.logic.TransformEye;

/**
 * Fly-style keyboard camera controls for the OpenGL viewport.
 *
 * <p>Keys are <em>held</em>: a key press adds it to {@link #mPressed} and a
 * timer applies movement every tick until it is released, so holding a key
 * moves continuously (the LWJGL-&gt;AWT bridge only sends one press/one release,
 * never auto-repeats). Forward/back/left/right move relative to the view; up/down
 * move along world vertical (so "up" is always up, whatever angle you've orbited
 * to). Hold Shift to move faster. Which keys those are comes from the
 * {@link Keymap} (W/S/A/D/E/Q by default).
 *
 * <p>One-shot viewport keys (tool shortcuts, camera-mode toggle, undo/redo) are
 * run by the keymap's own dispatcher before this listener sees them.
 */
public class LWJGLKeyEventDispatcher implements KeyListener, FocusListener {

    /** World units per tick (~60 ticks/sec); Shift multiplies this. */
    private static final float STEP = 0.4f;
    private static final float FAST_MULTIPLIER = 4f;

    private final LWJGLRenderPanel mPanel;
    private final Set<Integer> mPressed = Collections.synchronizedSet(new HashSet<>());
    private final Timer mMoveTimer;
    private volatile boolean mShiftDown;

    public LWJGLKeyEventDispatcher(LWJGLRenderPanel panel) {
        mPanel = panel;
        mMoveTimer = new Timer(16, e -> tick());
        mMoveTimer.setCoalesce(true);
    }

    /** True when a text component (search box, console, editable combo) owns focus. */
    private static boolean isTypingInTextField() {
        Component fo = KeyboardFocusManager
                .getCurrentKeyboardFocusManager().getFocusOwner();
        return fo instanceof JTextComponent;
    }

    @Override
    public void keyPressed(KeyEvent e) {
        // Don't drive the camera or steal undo/redo while typing in a text field.
        if (isTypingInTextField()) {
            return;
        }
        mShiftDown = e.isShiftDown();
        int code = e.getKeyCode();
        if (code == KeyEvent.VK_ESCAPE && DockPick.get().isPicking()) {
            DockPick.get().cancel(mPanel);
            return;
        }
        if (Keymap.get().heldCommand(code, e.getModifiersEx()) != null) {
            mPressed.add(code);
            if (!mMoveTimer.isRunning()) {
                mMoveTimer.start();
            }
        }
    }

    @Override
    public void keyReleased(KeyEvent e) {
        mShiftDown = e.isShiftDown();
        mPressed.remove(e.getKeyCode());
        if (mPressed.isEmpty()) {
            mMoveTimer.stop();
        }
    }

    @Override
    public void keyTyped(KeyEvent e) {
    }

    @Override
    public void focusGained(FocusEvent e) {
    }

    @Override
    public void focusLost(FocusEvent e) {
        // Losing viewport focus (e.g. clicking a panel) means LWJGL won't deliver the
        // key releases, so clear held keys to avoid a stuck, endlessly-moving camera.
        mPressed.clear();
        mShiftDown = false;
        mMoveTimer.stop();
    }

    /** Applies one frame of movement for all currently-held keys (runs on the EDT). */
    private void tick() {
        if (mPressed.isEmpty()) {
            mMoveTimer.stop();
            return;
        }
        float step = STEP * (mShiftDown ? FAST_MULTIPLIER : 1f);
        TransformEye cam = mPanel.mUniverse.getCamera();
        Keymap km = Keymap.get();
        Set<Integer> held;
        synchronized (mPressed) {
            held = new HashSet<>(mPressed);
        }

        // View-relative forward/back and strafe.
        if (km.isHeld(CommandIds.CAMERA_FORWARD, held)) {
            cam.moveForward(step);
        }
        if (km.isHeld(CommandIds.CAMERA_BACK, held)) {
            cam.moveForward(-step);
        }
        if (km.isHeld(CommandIds.CAMERA_RIGHT, held)) {
            cam.moveRight(step);
        }
        if (km.isHeld(CommandIds.CAMERA_LEFT, held)) {
            cam.moveRight(-step);
        }
        // World-vertical up/down (independent of where the camera is pointing).
        if (km.isHeld(CommandIds.CAMERA_UP, held) || km.isHeld(CommandIds.CAMERA_DOWN, held)) {
            Point3f loc = cam.getLocation();
            if (km.isHeld(CommandIds.CAMERA_UP, held)) {
                loc.y += step;
            }
            if (km.isHeld(CommandIds.CAMERA_DOWN, held)) {
                loc.y -= step;
            }
            cam.setLocation(loc);
        }
        mPanel.updateTransform();
    }
}
