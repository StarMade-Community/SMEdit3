package smc.smedit.util.lwjgl.win;

import java.awt.AWTException;
import java.awt.BorderLayout;
import java.awt.Canvas;
import java.awt.Dimension;
import java.awt.EventQueue;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Rectangle;
import java.awt.event.FocusListener;
import java.awt.event.KeyListener;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseListener;
import java.awt.event.MouseMotionListener;
import java.awt.event.MouseWheelEvent;
import java.awt.event.MouseWheelListener;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingConstants;

import org.lwjgl.awt.AWT;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.awt.AWTGLCanvas;
import org.lwjgl.opengl.awt.GLData;
import org.lwjgl.system.JNI;
import org.lwjgl.system.Platform;
import org.lwjgl.system.macosx.ObjCRuntime;

import smc.smedit.util.jgl.obj.JGLScene;

/**
 * The 3D viewport's host. Holds one heavyweight drawing surface — a Vulkan
 * canvas, or an lwjgl3-awt {@link AWTGLCanvas} — and a render thread that draws
 * the scene into it through a {@link RenderDevice}.
 *
 * <p>Backend selection mirrors StarMade's {@code GraphicsContext.setupGLFW}: the
 * {@link Backend#requested() requested} backend is tried once, at startup, and
 * any {@link Throwable} while bringing Vulkan up (a missing loader is an
 * {@code UnsatisfiedLinkError}) swaps in the GL canvas and reports the reason
 * once through {@link #setFallbackListener}. There is no live backend switch
 * after that: a lost Vulkan device, or a GL canvas that can't render, is handed
 * to {@link #setFatalHandler} (the editor then drops to its software view).
 *
 * <p>Input comes from plain AWT listeners on the surface and is re-fired to this
 * panel's listeners with a bottom-left origin (GL window space, which is what
 * picking unprojects).
 */
@SuppressWarnings("serial")
public class JGLCanvas extends JPanel {

    private static final Logger log = Logger.getLogger(JGLCanvas.class.getName());
    /** ~60 fps cap; GL on macOS presents with a plain glFlush (no vsync wait). */
    private static final long FRAME_NANOS = 16_000_000L;
    /** Consecutive render failures (after a backend once worked) before giving up. */
    private static final int MAX_FAILURES = 3;
    /** Loop iterations (~16ms each) the canvas size must hold before a device is created. */
    private static final int SETTLE_FRAMES = 6;

    private JGLScene mScene;
    private volatile boolean mCloseRequested;
    /** Held while drawing and while a surface loses its native peer. */
    private final Object mLock = new Object();
    private volatile Surface mSurface;
    private volatile Backend mActive;

    /** fps + frame time, refreshed once a second. A strip under the canvas: Swing can't paint over a heavyweight surface. */
    private final JLabel mFps = new JLabel(" ", SwingConstants.RIGHT);

    /** A pending {@link #capture} request, served by the render thread before its next frame. */
    private final AtomicReference<CaptureRequest> mCapture = new AtomicReference<>();

    private record CaptureRequest(int width, int height, Runnable before, Runnable after,
            CompletableFuture<BufferedImage> result) {
    }

    private BiConsumer<Backend, String> mFallbackListener = (b, reason) -> { };
    private Consumer<Throwable> mFatalHandler = t -> { };

    private final List<MouseListener> mMouseListeners = new CopyOnWriteArrayList<>();
    private final List<MouseMotionListener> mMotionListeners = new CopyOnWriteArrayList<>();
    private final List<MouseWheelListener> mWheelListeners = new CopyOnWriteArrayList<>();
    private final List<KeyListener> mKeyListeners = new CopyOnWriteArrayList<>();
    private final List<FocusListener> mFocusListeners = new CopyOnWriteArrayList<>();
    private final MouseAdapter mForward = new MouseAdapter() {
        @Override
        public void mousePressed(MouseEvent e) {
            forward(e);
        }

        @Override
        public void mouseReleased(MouseEvent e) {
            forward(e);
        }

        @Override
        public void mouseClicked(MouseEvent e) {
            forward(e);
        }

        @Override
        public void mouseEntered(MouseEvent e) {
            forward(e);
        }

        @Override
        public void mouseExited(MouseEvent e) {
            forward(e);
        }

        @Override
        public void mouseMoved(MouseEvent e) {
            forward(e);
        }

        @Override
        public void mouseDragged(MouseEvent e) {
            forward(e);
        }

        @Override
        public void mouseWheelMoved(MouseWheelEvent e) {
            forward(e);
        }
    };

    public JGLCanvas() {
        super(new BorderLayout());
        mFps.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 10));
        add(mFps, BorderLayout.SOUTH);
    }

    /** Whether the backend / fps / frame-time line under the viewport shows. */
    /** The drawing surface's size in AWT pixels: what frames are laid out in and mouse events measured against. */
    public Dimension getSurfaceSize() {
        Surface s = mSurface;
        return s == null ? getSize() : s.canvas().getSize();
    }

    public boolean isStatsVisible() {
        return mFps.isVisible();
    }

    public void setStatsVisible(boolean visible) {
        if (mFps.isVisible() != visible) {
            mFps.setVisible(visible);
            revalidate();
        }
    }

    /** Called once (on the EDT) if the requested backend couldn't start: (backend now in use, reason). */
    public void setFallbackListener(BiConsumer<Backend, String> l) {
        mFallbackListener = l;
    }

    /** Called (on the EDT) when no hardware backend can render any more. */
    public void setFatalHandler(Consumer<Throwable> h) {
        mFatalHandler = h;
    }

    /** The backend actually drawing (null until the first frame). */
    public Backend getActiveBackend() {
        return mActive;
    }

    public JGLScene getScene() {
        return mScene;
    }

    public void setScene(JGLScene scene) {
        if (mScene != null && mScene != scene) {
            throw new IllegalArgumentException("Cannot set a new scene!");
        }
        mScene = scene;
        if (scene != null) {
            Backend b = Backend.requested();
            install(b == Backend.VULKAN ? new VulkanSurface() : new GLSurface());
            Thread t = new Thread(this::renderLoop, "Render Thread");
            t.setDaemon(true);
            t.start();
        }
    }

    /**
     * Renders the scene offscreen at {@code width}×{@code height} device pixels
     * (independent of the viewport's size) and completes with the picture, top
     * row first. Runs on the render thread before its next frame; {@code before}
     * and {@code after} run there too, around the offscreen draw (e.g. to hide
     * editor overlays). Completes exceptionally if the backend can't do it; never
     * completes while no hardware backend is drawing (a hidden viewport, or the
     * software view), so callers should time out.
     */
    public CompletableFuture<BufferedImage> capture(int width, int height, Runnable before, Runnable after) {
        CompletableFuture<BufferedImage> f = new CompletableFuture<>();
        CaptureRequest old = mCapture.getAndSet(new CaptureRequest(width, height, before, after, f));
        if (old != null) {
            old.result().cancel(false);
        }
        return f;
    }

    /** Serves a pending capture (render thread, holding the lock). */
    private void serveCapture(Surface s) {
        CaptureRequest req = mCapture.getAndSet(null);
        if (req == null) {
            return;
        }
        if (req.result().isDone()) {
            return;
        }
        try {
            req.before().run();
            try {
                req.result().complete(s.capture(mScene, req.width(), req.height()));
            } finally {
                req.after().run();
            }
        } catch (Throwable t) {
            log.log(Level.WARNING, "Render to image failed", t);
            req.result().completeExceptionally(t);
        }
    }

    public boolean isCloseRequested() {
        return mCloseRequested;
    }

    public void setCloseRequested(boolean closeRequested) {
        mCloseRequested = closeRequested;
    }

    // ------------------------------------------------------------------
    // Render loop and fallback
    // ------------------------------------------------------------------

    private void renderLoop() {
        int failures = 0;
        boolean everDrew = false;
        Dimension lastSize = null;
        int stableFrames = 0;
        int fpsFrames = 0;
        long fpsWindowStart = System.nanoTime();
        long fpsWorkNanos = 0;
        while (!mCloseRequested) {
            long start = System.nanoTime();
            Surface s = mSurface;
            Canvas c = s.canvas();
            // Don't create a device mid-layout: right after a dock (re)parent the
            // canvas passes through transient sizes, and on macOS the native layer
            // made at such a size can end up overhanging the viewport.
            Dimension size = c.getSize();
            stableFrames = size.equals(lastSize) ? stableFrames + 1 : 0;
            lastSize = size;
            boolean settled = s.hasDevice() || stableFrames >= SETTLE_FRAMES;
            try {
                if (settled && c.isDisplayable() && c.getWidth() > 0 && c.getHeight() > 0) {
                    synchronized (mLock) {
                        if (c.isDisplayable()) {
                            for (Runnable r : mScene.getBetweenRenderers()) {
                                r.run();
                            }
                            // Before the on-screen frame, so the pick matrices it
                            // records are the viewport's again straight after.
                            if (s.hasDevice()) {
                                serveCapture(s);
                            }
                            s.render(mScene, c.getWidth(), c.getHeight(), scale(c));
                        }
                    }
                    if (mActive != s.backend()) {
                        mActive = s.backend();
                        log.info("Viewport renderer: " + s.describe());
                    }
                    everDrew = true;
                    failures = 0;
                }
            } catch (RenderDevice.DeviceLostException e) {
                fatal(s, e);
                return;
            } catch (Throwable t) {
                if (s.backend() == Backend.VULKAN && !everDrew) {
                    // StarMade's startVulkan() catch: rebuild the surface for GL,
                    // remember why, and tell the user once.
                    String reason = t.getClass().getSimpleName() + ": " + t.getMessage();
                    log.log(Level.WARNING, "Vulkan unavailable, falling back to OpenGL: " + reason, t);
                    s.dispose();
                    swapSurface(new GLSurface());
                    EventQueue.invokeLater(() -> mFallbackListener.accept(Backend.OPENGL, reason));
                    continue;
                }
                if (!everDrew || ++failures >= MAX_FAILURES) {
                    fatal(s, t);
                    return;
                }
                // e.g. a peer that vanished mid-frame during a dock reparent: retry.
                log.log(Level.WARNING, "Viewport render error; retrying.", t);
            }
            long work = System.nanoTime() - start;
            fpsFrames++;
            fpsWorkNanos += work;
            long window = System.nanoTime() - fpsWindowStart;
            if (window >= 1_000_000_000L) {
                String text = String.format("%s  %.0f fps  %.1f ms/frame ",
                        mActive == null ? "-" : mActive, fpsFrames * 1e9 / window, fpsWorkNanos / 1e6 / fpsFrames);
                EventQueue.invokeLater(() -> mFps.setText(text));
                fpsFrames = 0;
                fpsWorkNanos = 0;
                fpsWindowStart = System.nanoTime();
            }
            long sleep = FRAME_NANOS - work;
            try {
                Thread.sleep(Math.max(1, sleep / 1_000_000L));
            } catch (InterruptedException e) {
                return;
            }
        }
        mSurface.dispose();
    }

    private void fatal(Surface s, Throwable t) {
        log.log(Level.SEVERE, "The " + s.backend() + " viewport can't render; switching to the software view.", t);
        s.dispose();
        mActive = null;
        EventQueue.invokeLater(() -> mFatalHandler.accept(t));
    }

    private void swapSurface(Surface next) {
        try {
            EventQueue.invokeAndWait(() -> {
                remove(mSurface.canvas());
                install(next);
                revalidate();
            });
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** Adds a surface and moves the registered input listeners onto it. EDT only (or before display). */
    private void install(Surface s) {
        Canvas c = s.canvas();
        c.setFocusable(true);
        c.setMinimumSize(getMinimumSize());
        c.addMouseListener(mForward);
        c.addMouseMotionListener(mForward);
        c.addMouseWheelListener(mForward);
        mKeyListeners.forEach(c::addKeyListener);
        mFocusListeners.forEach(c::addFocusListener);
        mSurface = s;
        add(c, BorderLayout.CENTER);
    }

    /**
     * On macOS a new native layer (the Vulkan CAMetalLayer, lwjgl3-awt's GL view)
     * is only placed and sized when AWT next reshapes the canvas; until then it
     * has no frame, or lwjgl3-awt's guess (wrong after a dock reparent). Force a
     * reshape so it lands on the canvas.
     */
    private static void nudgeBounds(Canvas c) {
        if (Platform.get() != Platform.MACOSX) {
            return;
        }
        EventQueue.invokeLater(() -> {
            Rectangle b = c.getBounds();
            c.setBounds(b.x, b.y, b.width, b.height + 1);
            c.setBounds(b);
        });
    }

    /**
     * lwjgl3-awt (macOS) puts its NSOpenGLView's layer inside an intermediate
     * layer that AWT moves but whose content never follows later resizes, so the
     * GL view overhangs neighbouring panels. Hand AWT the GL layer itself instead
     * (as the Vulkan path does with its CAMetalLayer), so every reshape sizes it.
     */
    private static void adoptGLLayer(Canvas c) {
        long msgSend = ObjCRuntime.getLibrary().getFunctionAddress("objc_msgSend");
        try (AWT awt = new AWT(c)) {
            long surfaceLayers = awt.getPlatformInfo();
            long inter = objc(surfaceLayers, "layer", msgSend);
            long sublayers = inter == 0 ? 0 : objc(inter, "sublayers", msgSend);
            long gl = sublayers == 0 ? 0 : objc(sublayers, "firstObject", msgSend);
            if (gl != 0) {
                JNI.callPPPPV(surfaceLayers,
                        ObjCRuntime.sel_getUid("performSelectorOnMainThread:withObject:waitUntilDone:"),
                        ObjCRuntime.sel_getUid("setLayer:"), gl,
                        ObjCRuntime.YES, msgSend);
            }
        } catch (AWTException e) {
            log.log(Level.FINE, "Couldn't re-home the GL layer", e);
        }
    }

    private static long objc(long obj, String sel, long msgSend) {
        return JNI.invokePPP(obj, ObjCRuntime.sel_getUid(sel), msgSend);
    }

    private static float scale(Canvas c) {
        AffineTransform t = c.getGraphicsConfiguration() == null ? null
                : c.getGraphicsConfiguration().getDefaultTransform();
        return t == null ? 1f : (float) t.getScaleX();
    }

    // ------------------------------------------------------------------
    // Input: forward the surface's AWT events, flipped to a bottom-left origin
    // ------------------------------------------------------------------

    private void forward(MouseEvent e) {
        int y = mSurface.canvas().getHeight() - 1 - e.getY();
        if (e instanceof MouseWheelEvent w) {
            MouseWheelEvent f = new MouseWheelEvent(this, w.getID(), w.getWhen(), w.getModifiersEx(),
                    w.getX(), y, w.getClickCount(), w.isPopupTrigger(), w.getScrollType(), w.getScrollAmount(),
                    w.getWheelRotation());
            mWheelListeners.forEach(l -> l.mouseWheelMoved(f));
            return;
        }
        MouseEvent f = new MouseEvent(this, e.getID(), e.getWhen(), e.getModifiersEx(),
                e.getX(), y, e.getClickCount(), e.isPopupTrigger(), e.getButton());
        switch (e.getID()) {
            case MouseEvent.MOUSE_PRESSED -> {
                // Clicking the viewport reclaims keyboard focus (fly keys, tool shortcuts).
                mSurface.canvas().requestFocusInWindow();
                mMouseListeners.forEach(l -> l.mousePressed(f));
            }
            case MouseEvent.MOUSE_RELEASED -> mMouseListeners.forEach(l -> l.mouseReleased(f));
            case MouseEvent.MOUSE_CLICKED -> mMouseListeners.forEach(l -> l.mouseClicked(f));
            case MouseEvent.MOUSE_ENTERED -> mMouseListeners.forEach(l -> l.mouseEntered(f));
            case MouseEvent.MOUSE_EXITED -> mMouseListeners.forEach(l -> l.mouseExited(f));
            case MouseEvent.MOUSE_MOVED -> mMotionListeners.forEach(l -> l.mouseMoved(f));
            case MouseEvent.MOUSE_DRAGGED -> mMotionListeners.forEach(l -> l.mouseDragged(f));
            default -> {
            }
        }
    }

    @Override
    public synchronized void addMouseListener(MouseListener l) {
        mMouseListeners.add(l);
    }

    @Override
    public synchronized void removeMouseListener(MouseListener l) {
        mMouseListeners.remove(l);
    }

    @Override
    public synchronized void addMouseMotionListener(MouseMotionListener l) {
        mMotionListeners.add(l);
    }

    @Override
    public synchronized void removeMouseMotionListener(MouseMotionListener l) {
        mMotionListeners.remove(l);
    }

    @Override
    public synchronized void addMouseWheelListener(MouseWheelListener l) {
        mWheelListeners.add(l);
    }

    @Override
    public synchronized void removeMouseWheelListener(MouseWheelListener l) {
        mWheelListeners.remove(l);
    }

    /** Key and focus listeners attach to the focusable surface itself. */
    @Override
    public synchronized void addKeyListener(KeyListener l) {
        mKeyListeners.add(l);
        if (mSurface != null) {
            mSurface.canvas().addKeyListener(l);
        }
    }

    @Override
    public synchronized void removeKeyListener(KeyListener l) {
        mKeyListeners.remove(l);
        if (mSurface != null) {
            mSurface.canvas().removeKeyListener(l);
        }
    }

    @Override
    public synchronized void addFocusListener(FocusListener l) {
        // JPanel's constructor may register UI focus listeners before our fields exist.
        if (mFocusListeners == null) {
            super.addFocusListener(l);
            return;
        }
        mFocusListeners.add(l);
        if (mSurface != null) {
            mSurface.canvas().addFocusListener(l);
        }
    }

    @Override
    public boolean requestFocusInWindow() {
        return mSurface != null ? mSurface.canvas().requestFocusInWindow() : super.requestFocusInWindow();
    }

    @Override
    public void setMinimumSize(Dimension d) {
        super.setMinimumSize(d);
        if (mSurface != null) {
            mSurface.canvas().setMinimumSize(d);
        }
    }

    // ------------------------------------------------------------------
    // Surfaces
    // ------------------------------------------------------------------

    private interface Surface {
        Canvas canvas();

        Backend backend();

        String describe();

        /** Whether a device is currently live on this surface. */
        boolean hasDevice();

        /** Draws one frame (on the render thread, holding the lock). Throws if the backend can't. */
        void render(JGLScene scene, int width, int height, float scale);

        /** Draws one frame offscreen at width×height and reads it back (render thread, lock held, device live). */
        BufferedImage capture(JGLScene scene, int width, int height);

        void dispose();
    }

    /**
     * Vulkan into a plain Canvas via lwjgl3-awt's AWTVK surface. Docking reparents
     * the canvas, which destroys its native window, so the device is torn down on
     * removeNotify and rebuilt (surface, swapchain, uploads) on the next frame.
     */
    private final class VulkanSurface extends Canvas implements Surface {

        private VulkanRenderDevice mDevice;

        @Override
        public Canvas canvas() {
            return this;
        }

        @Override
        public Backend backend() {
            return Backend.VULKAN;
        }

        @Override
        public boolean hasDevice() {
            return mDevice != null;
        }

        @Override
        public String describe() {
            return "Vulkan (" + (mDevice != null ? mDevice.getDeviceName() : "?") + ")";
        }

        @Override
        public void render(JGLScene scene, int width, int height, float scale) {
            if (mDevice == null) {
                mDevice = new VulkanRenderDevice(this);
                nudgeBounds(this);
            }
            DrawLogic.draw(mDevice, width, height, Math.round(width * scale), Math.round(height * scale),
                    System.currentTimeMillis(), scene);
        }

        @Override
        public BufferedImage capture(JGLScene scene, int width, int height) {
            mDevice.beginCapture(width, height);
            BufferedImage img;
            try {
                DrawLogic.draw(mDevice, width, height, width, height, System.currentTimeMillis(), scene, false);
            } finally {
                img = mDevice.endCapture();
            }
            if (img == null) {
                throw new IllegalStateException("Vulkan drew no frame to capture");
            }
            return img;
        }

        @Override
        public void dispose() {
            synchronized (mLock) {
                if (mDevice != null) {
                    mDevice.dispose();
                    mDevice = null;
                }
            }
        }

        @Override
        public void removeNotify() {
            // Hold the render lock until the peer is gone, or the render thread
            // could build a new device on the dying native window.
            synchronized (mLock) {
                dispose();
                super.removeNotify();
            }
        }

        // Vulkan owns the pixels; don't let AWT clear them.
        @Override
        public void paint(Graphics g) {
        }

        @Override
        public void update(Graphics g) {
        }
    }

    /**
     * OpenGL via lwjgl3-awt's AWTGLCanvas: 3.3 core, or 4.1 core on macOS. A
     * reparent drops the context (AWTGLCanvas recreates it), so the device is
     * rebuilt in initGL.
     */
    private final class GLSurface extends AWTGLCanvas implements Surface {

        private GLRenderDevice mDevice;
        private boolean mSurfaceCreated;
        private JGLScene mFrameScene;
        private int mW;
        private int mH;
        private float mScale;
        private String mRenderer = "?";
        /** True while drawing into a capture framebuffer: the device's endFrame must not swap. */
        private boolean mOffscreen;

        GLSurface() {
            super(glData());
        }

        private static GLData glData() {
            GLData d = new GLData();
            d.swapInterval = 1;
            d.depthSize = 24;
            if (Platform.get() == Platform.MACOSX) {
                // lwjgl3-awt maps majorVersion >= 4 (profile unset) to the 4.1 core profile.
                d.majorVersion = 4;
                d.minorVersion = 1;
            } else {
                d.majorVersion = 3;
                d.minorVersion = 3;
                d.profile = GLData.Profile.CORE;
            }
            return d;
        }

        @Override
        public Canvas canvas() {
            return this;
        }

        @Override
        public Backend backend() {
            return Backend.OPENGL;
        }

        @Override
        public boolean hasDevice() {
            return mDevice != null;
        }

        @Override
        public String describe() {
            return "OpenGL (" + mRenderer + ")";
        }

        @Override
        public void render(JGLScene scene, int width, int height, float scale) {
            mFrameScene = scene;
            mW = width;
            mH = height;
            mScale = scale;
            render();
        }

        @Override
        public void initGL() {
            mSurfaceCreated = true;
            mDevice = new GLRenderDevice(() -> {
                if (!mOffscreen) {
                    swapBuffers();
                }
            });
            if (Platform.get() == Platform.MACOSX) {
                adoptGLLayer(this);
            }
            nudgeBounds(this);
            mRenderer = GL11C.glGetString(GL11C.GL_VERSION)
                    + ", " + GL11C.glGetString(GL11C.GL_RENDERER);
        }

        @Override
        public BufferedImage capture(JGLScene scene, int width, int height) {
            BufferedImage[] out = new BufferedImage[1];
            RuntimeException[] err = new RuntimeException[1];
            runInContext(() -> {
                try {
                    out[0] = GLCapture.render(width, height, () -> {
                        mOffscreen = true;
                        try {
                            DrawLogic.draw(mDevice, width, height, width, height, System.currentTimeMillis(), scene, false);
                        } finally {
                            mOffscreen = false;
                        }
                    });
                } catch (RuntimeException e) {
                    err[0] = e;
                }
            });
            if (err[0] != null) {
                throw err[0];
            }
            return out[0];
        }

        @Override
        public void paintGL() {
            DrawLogic.draw(mDevice, mW, mH, Math.round(mW * mScale), Math.round(mH * mScale),
                    System.currentTimeMillis(), mFrameScene);
        }

        @Override
        public void dispose() {
            synchronized (mLock) {
                if (mDevice != null && mSurfaceCreated && isDisplayable()) {
                    runInContext(mDevice::dispose);
                }
                mDevice = null;
            }
        }

        @Override
        public void removeNotify() {
            // The context dies with the peer; its GL objects go with it.
            synchronized (mLock) {
                mDevice = null;
                super.removeNotify();
            }
        }

        // lwjgl3-awt 0.2.4 frees the JAWT surface unconditionally, which NPEs if the
        // canvas goes away before its first render() (StarMade's workaround).
        @Override
        public void disposeCanvas() {
            if (mSurfaceCreated) {
                mSurfaceCreated = false;
                super.disposeCanvas();
            }
        }
    }
}
