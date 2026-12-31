package com.group_finity.mascot.platform.wayland;

import com.group_finity.mascot.environment.AbstractEnvironment;
import com.group_finity.mascot.environment.Area;
import com.group_finity.mascot.platform.wayland.jna.WaylandCaller;
import com.group_finity.mascot.platform.wayland.jna.WaylandLib;
import com.group_finity.mascot.platform.wayland.jna.WaylandLibc;
import com.group_finity.mascot.platform.wayland.protocol.WaylandCompositor;
import com.group_finity.mascot.platform.wayland.protocol.WaylandConstants;
import com.group_finity.mascot.platform.wayland.protocol.WaylandLayerShell;
import com.group_finity.mascot.platform.wayland.protocol.WaylandOutput;
import com.group_finity.mascot.platform.wayland.protocol.WaylandPointer;
import com.group_finity.mascot.platform.wayland.protocol.WaylandSeat;
import com.group_finity.mascot.platform.wayland.protocol.WaylandShm;
import com.sun.jna.Pointer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * An implementation of {@link AbstractEnvironment} for Wayland compositors.
 * <p>
 * Provides screen geometry and cursor position using AWT's X11 backend (which
 * works under XWayland), while the Wayland connection (compositor, shm, layer
 * shell) is held for use by {@link com.group_finity.mascot.platform.wayland.WaylandTranslucentWindow}
 * and the renderer.
 */
class LayerShellEnvironment extends AbstractEnvironment implements WaylandPointer.Handler {
    private static final Logger log = LoggerFactory.getLogger(LayerShellEnvironment.class);

    private final WaylandLib lib;
    private final WaylandLibc libc;
    private final WaylandCaller caller;
    private final Pointer display;
    private final WaylandCompositor compositor;
    private final WaylandShm shm;
    private final WaylandLayerShell shell;
    private final java.util.List<WaylandOutput> outputs;
    private final WaylandSeat seat;

    private final Map<Pointer, WaylandTranslucentWindow> windows = new ConcurrentHashMap<>();
    private volatile Point pointerGlobal;
    private int pointerLocalX;
    private int pointerLocalY;
    private int pointerGlobalX;
    private int pointerGlobalY;
    private WaylandTranslucentWindow pointerFocus;
    private WaylandTranslucentWindow capturedWindow;
    private int pressedButtons;

    /**
     * The area of the active window.
     */
    private final Area activeWindow = new Area();

    /**
     * The title of the active window.
     */
    private String activeWindowTitle = "";

    private volatile boolean eventLoopRunning = false;
    private Thread eventLoopThread;

    LayerShellEnvironment(WaylandLib lib, WaylandLibc libc, WaylandCaller caller,
                          Pointer display, WaylandCompositor compositor, WaylandShm shm,
                          WaylandLayerShell shell, java.util.List<WaylandOutput> outputs,
                          WaylandSeat seat) {
        this.lib = lib;
        this.libc = libc;
        this.caller = caller;
        this.display = display;
        this.compositor = compositor;
        this.shm = shm;
        this.shell = shell;
        this.outputs = java.util.List.copyOf(outputs);
        this.seat = seat;
        if (seat != null) {
            seat.setPointerHandler(this);
        }
    }

    void registerWindow(WaylandTranslucentWindow window) {
        windows.put(window.getSurface().getProxy(), window);
    }

    void unregisterWindow(WaylandTranslucentWindow window) {
        windows.remove(window.getSurface().getProxy(), window);
        if (pointerFocus == window) {
            pointerFocus = null;
        }
        if (capturedWindow == window) {
            capturedWindow = null;
            pressedButtons = 0;
        }
    }

    Rectangle getScreenBounds() {
        screenRectLock.readLock().lock();
        try {
            if (screenRect != null && screenRect.width > 0 && screenRect.height > 0) {
                return new Rectangle(screenRect);
            }
        } finally {
            screenRectLock.readLock().unlock();
        }
        GraphicsEnvironment ge = GraphicsEnvironment.getLocalGraphicsEnvironment();
        GraphicsDevice[] devices = ge.getScreenDevices();
        if (devices.length == 0) {
            return new Rectangle(0, 0, 0, 0);
        }
        Rectangle union = new Rectangle(devices[0].getDefaultConfiguration().getBounds());
        for (int i = 1; i < devices.length; i++) {
            union = union.union(devices[i].getDefaultConfiguration().getBounds());
        }
        return union;
    }

    WaylandLib getLib() {
        return lib;
    }

    WaylandLibc getLibc() {
        return libc;
    }

    WaylandCaller getCaller() {
        return caller;
    }

    WaylandCompositor getCompositor() {
        return compositor;
    }

    WaylandShm getShm() {
        return shm;
    }

    WaylandLayerShell getShell() {
        return shell;
    }

    Pointer getDisplay() {
        return display;
    }

    /**
     * Starts the background thread that dispatches Wayland events from the
     * display connection (buffer releases, layer-surface configures, input, etc.).
     */
    void startEventLoop() {
        if (eventLoopThread != null) {
            return;
        }
        eventLoopRunning = true;
        eventLoopThread = new Thread(() -> {
            while (eventLoopRunning) {
                int result = lib.wl_display_dispatch(display);
                if (result < 0) {
                    if (eventLoopRunning) {
                        log.warn("Wayland event loop: wl_display_dispatch failed (result={})", result);
                    }
                    break;
                }
            }
        }, "Wayland-EventLoop");
        eventLoopThread.setDaemon(true);
        eventLoopThread.start();
    }

    @Override
    public void init() {
        super.init();
    }

    @Override
    protected void updateScreenRect() {
        // Use the compositor's logical output geometry from wl_output /
        // zxdg_output_v1. Those coordinates are what zwlr_layer_surface
        // margins and wl_surface sizes use, unlike AWT/XWayland geometry which
        // may be reported in physical pixels and disagree under fractional
        // scaling.
        final java.util.Map<String, Rectangle> screenRects = new LinkedHashMap<>();
        final java.util.Map<String, Rectangle> workAreaRects = new LinkedHashMap<>();
        Rectangle unionBounds = new Rectangle();

        int index = 0;
        for (WaylandOutput output : outputs) {
            Rectangle bounds = output.getBounds();
            if (bounds == null || bounds.width <= 0 || bounds.height <= 0) {
                index++;
                continue;
            }

            String id = output.getName();
            if (id == null || id.isEmpty()) {
                id = "wl_output:" + index;
            }
            while (screenRects.containsKey(id)) {
                id = id + ":" + index;
            }
            index++;

            screenRects.put(id, bounds);
            unionBounds = unionBounds.union(bounds);

            // Wayland does not expose panel struts / work areas to regular
            // clients, so the full output bounds are the usable work area.
            workAreaRects.put(id, new Rectangle(bounds));
        }

        if (screenRects.isEmpty()) {
            // No output geometry received (e.g. compositor does not expose
            // wl_output): fall back to the AWT implementation.
            super.updateScreenRect();
            return;
        }

        screenRectLock.writeLock().lock();
        try {
            screenRect = unionBounds;
            this.screenRects = screenRects;
            this.workAreaRects = workAreaRects;
        } finally {
            screenRectLock.writeLock().unlock();
        }
    }
    private void updatePointerPosition(WaylandTranslucentWindow focus, int localX, int localY) {
        pointerLocalX = localX;
        pointerLocalY = localY;
        pointerGlobalX = focus.getX() + localX;
        pointerGlobalY = focus.getY() + localY;
        pointerGlobal = new Point(pointerGlobalX, pointerGlobalY);
    }

    private static int awtButtonForEvdev(int button) {
        switch (button) {
            case WaylandConstants.BTN_LEFT: return 1;
            case WaylandConstants.BTN_MIDDLE: return 2;
            case WaylandConstants.BTN_RIGHT: return 3;
            default: return 0;
        }
    }

    private static int buttonBit(int awtButton) {
        return awtButton >= 1 && awtButton <= 3 ? 1 << (awtButton - 1) : 0;
    }

    private int heldButton() {
        if ((pressedButtons & 1) != 0) return 1;
        if ((pressedButtons & 2) != 0) return 2;
        if ((pressedButtons & 4) != 0) return 3;
        return 0;
    }

    @Override
    public void enter(int serial, Pointer surface, double sx, double sy) {
        WaylandTranslucentWindow w = windows.get(surface);
        pointerFocus = w;
        if (w == null) {
            return;
        }
        int lx = (int) Math.round(sx);
        int ly = (int) Math.round(sy);
        updatePointerPosition(w, lx, ly);
        if (capturedWindow != null) {
            int tx = pointerGlobalX - capturedWindow.getX();
            int ty = pointerGlobalY - capturedWindow.getY();
            capturedWindow.input("DRAG", pointerGlobalX, pointerGlobalY, tx, ty, heldButton());
        } else {
            w.input("ENTER", pointerGlobalX, pointerGlobalY, lx, ly, 0);
        }
    }

    @Override
    public void leave(int serial, Pointer surface) {
        WaylandTranslucentWindow w = windows.get(surface);
        if (w != null) {
            w.input("EXIT", pointerGlobalX, pointerGlobalY, pointerLocalX, pointerLocalY, 0);
        }
        if (pointerFocus == w) {
            pointerFocus = null;
        }
    }

    @Override
    public void motion(int time, double sx, double sy) {
        WaylandTranslucentWindow focus = pointerFocus;
        if (focus == null) {
            return;
        }
        int lx = (int) Math.round(sx);
        int ly = (int) Math.round(sy);
        updatePointerPosition(focus, lx, ly);

        WaylandTranslucentWindow target = capturedWindow != null ? capturedWindow : focus;
        int tx;
        int ty;
        if (target == focus) {
            tx = lx;
            ty = ly;
        } else {
            tx = pointerGlobalX - target.getX();
            ty = pointerGlobalY - target.getY();
        }
        target.input(capturedWindow != null ? "DRAG" : "MOVE",
                pointerGlobalX, pointerGlobalY, tx, ty, heldButton());
    }

    @Override
    public void button(int serial, int time, int button, int state) {
        int awtButton = awtButtonForEvdev(button);
        if (awtButton == 0) {
            return;
        }
        int bit = buttonBit(awtButton);
        if (state == WaylandConstants.WL_POINTER_BUTTON_STATE_PRESSED) {
            WaylandTranslucentWindow target = pointerFocus != null ? pointerFocus : capturedWindow;
            if (target == null) {
                return;
            }
            int lx = pointerGlobalX - target.getX();
            int ly = pointerGlobalY - target.getY();
            boolean accepted = target.input("PRESS", pointerGlobalX, pointerGlobalY, lx, ly, awtButton);
            if (accepted) {
                pressedButtons |= bit;
                capturedWindow = target;
            }
        } else {
            if ((pressedButtons & bit) == 0) {
                return;
            }
            WaylandTranslucentWindow target = capturedWindow != null ? capturedWindow : pointerFocus;
            if (target != null) {
                int lx = pointerGlobalX - target.getX();
                int ly = pointerGlobalY - target.getY();
                target.input("RELEASE", pointerGlobalX, pointerGlobalY, lx, ly, awtButton);
            }
            pressedButtons &= ~bit;
            if (pressedButtons == 0) {
                capturedWindow = null;
            }
        }
    }

    @Override
    public void axis(int time, int axis, double value) {
        // Scrolling is not used by mascots.
    }

    @Override
    protected void updateCursor() {
        Point pointer = pointerGlobal;
        if (pointer != null) {
            getCursor().set(pointer);
        } else {
            super.updateCursor();
        }
    }

    @Override
    public void tick() {
        super.tick();

        // On Wayland, we cannot enumerate arbitrary top-level windows from the client side.
        // The active window area is therefore always empty/invisible.
        activeWindow.setRect(-1, -1, 0, 0);
        activeWindow.setVisible(false);
        activeWindowTitle = "";
    }

    @Override
    public Area getActiveWindow() {
        return activeWindow;
    }

    @Override
    public String getActiveWindowTitle() {
        return activeWindowTitle;
    }

    @Override
    public long getActiveWindowId() {
        return 0;
    }

    @Override
    public void moveActiveWindow(final int x, final int y) {
        // Not supported on Wayland from the client side
    }

    @Override
    public void restoreWindows() {
        // Not supported on Wayland from the client side
    }

    @Override
    public void refreshCache() {
        // Nothing to cache on Wayland
    }

    @Override
    public void dispose() {
        eventLoopRunning = false;
        if (eventLoopThread != null) {
            eventLoopThread.interrupt();
            eventLoopThread = null;
        }
        super.dispose();
    }
}
