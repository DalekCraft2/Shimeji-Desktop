package com.group_finity.mascot.platform.wayland;

import com.group_finity.mascot.environment.AbstractEnvironment;
import com.group_finity.mascot.environment.Area;
import com.group_finity.mascot.platform.TranslucentWindow;
import com.group_finity.mascot.platform.wayland.jna.WaylandCaller;
import com.group_finity.mascot.platform.wayland.jna.WaylandLib;
import com.group_finity.mascot.platform.wayland.jna.WaylandLibc;
import com.group_finity.mascot.platform.wayland.gnome.GNOMEOverlayHost;
import com.group_finity.mascot.platform.wayland.gnome.GNOMEWaylandWindow;
import com.group_finity.mascot.platform.wayland.gnome.GnomeOverlayClient;
import com.group_finity.mascot.platform.wayland.protocol.WaylandCompositor;
import com.group_finity.mascot.platform.wayland.protocol.WaylandConstants;
import com.group_finity.mascot.platform.wayland.protocol.WaylandOutput;
import com.group_finity.mascot.platform.wayland.protocol.WaylandPointer;
import com.group_finity.mascot.platform.wayland.protocol.WaylandSeat;
import com.group_finity.mascot.platform.wayland.protocol.WaylandShm;
import com.group_finity.mascot.platform.wayland.protocol.WaylandSubcompositor;
import com.group_finity.mascot.platform.wayland.protocol.WaylandXdgWmBase;
import com.sun.jna.Pointer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.Point;
import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * An implementation of {@link AbstractEnvironment} for GNOME Shell with the
 * Shimeji Overlay extension.
 * <p>
 * Creates one transparent {@code xdg_toplevel} host per Wayland output, with
 * one {@code wl_subsurface} child per mascot. The host windows are positioned
 * by the GNOME Shell extension over D-Bus, and work areas are reported back
 * through {@code WorkArea} signals.
 * <p>
 * Active-window enumeration is not supported on Wayland from the client side,
 * so {@link #getActiveWindow()} returns an empty invisible area, matching the
 * existing layer-shell backend.
 */
public class GNOMEShellEnvironment extends AbstractEnvironment implements WaylandPointer.Handler {
    private static final Logger log = LoggerFactory.getLogger(GNOMEShellEnvironment.class);

    private final WaylandLib lib;
    private final WaylandLibc libc;
    private final WaylandCaller caller;
    private final Pointer display;
    private final WaylandCompositor compositor;
    private final WaylandShm shm;
    private final WaylandSeat seat;
    private final WaylandSubcompositor subcompositor;
    private final WaylandXdgWmBase wmBase;
    private final GnomeOverlayClient dbus;

    private final Map<Pointer, GNOMEOverlayHost> hostsBySurface = new ConcurrentHashMap<>();
    private final Map<Pointer, GNOMEWaylandWindow> mascotSurfaces = new ConcurrentHashMap<>();
    private final List<GNOMEOverlayHost> hosts = new ArrayList<>();
    private int nextMascotId = 1;

    private volatile Point pointerGlobal;
    private int pointerLocalX;
    private int pointerLocalY;
    private int pointerGlobalX;
    private int pointerGlobalY;
    private GNOMEWaylandWindow pointerFocus;
    private GNOMEWaylandWindow capturedWindow;
    private int pressedButtons;

    private final Area activeWindow = new Area();
    private String activeWindowTitle = "";

    private volatile boolean eventLoopRunning = false;
    private Thread eventLoopThread;

    private volatile boolean disposed = false;

    private GNOMEControlsCallback controlsCallback;
    private GNOMEMenuEscapeCallback menuEscapeCallback;

    GNOMEShellEnvironment(WaylandLib lib, WaylandLibc libc, WaylandCaller caller,
                          Pointer display, WaylandCompositor compositor, WaylandShm shm,
                          WaylandSeat seat, WaylandSubcompositor subcompositor,
                          WaylandXdgWmBase wmBase, List<WaylandOutput> outputs,
                          GnomeOverlayClient dbus) {
        this.lib = lib;
        this.libc = libc;
        this.caller = caller;
        this.display = display;
        this.compositor = compositor;
        this.shm = shm;
        this.seat = seat;
        this.subcompositor = subcompositor;
        this.wmBase = wmBase;
        this.dbus = dbus;

        if (seat != null) {
            seat.setPointerHandler(this);
        }

        // Create one host per output
        for (WaylandOutput output : outputs) {
            Rectangle bounds = output.getBounds();
            if (bounds == null || bounds.width <= 0 || bounds.height <= 0) {
                continue;
            }
            GNOMEOverlayHost host = new GNOMEOverlayHost(
                    lib, libc, caller, compositor, shm, wmBase, subcompositor, dbus, bounds);
            host.initialize();
            Rectangle workArea = host.registerWithExtension();
            hostsBySurface.put(host.getSurface(), host);
            hosts.add(host);
            log.info("GNOMEShellEnvironment: host on output {} -> work area {}", bounds, workArea);
        }

        // Set up D-Bus signal listeners
        if (dbus != null) {
            dbus.addWorkAreaListener((title, area) -> {
                java.awt.EventQueue.invokeLater(() -> updateWorkAreaFromSignal(title, area));
            });
            dbus.addControlsListener(() -> {
                java.awt.EventQueue.invokeLater(this::fireControls);
            });
            dbus.addMenuEscapeListener(() -> {
                java.awt.EventQueue.invokeLater(this::fireMenuEscape);
            });
        }
    }

    private void updateWorkAreaFromSignal(String title, Rectangle area) {
        // The WorkArea signal includes the overlay title. Find the host whose
        // mascot owns this overlay title. Since titles are unique per host,
        // we scan all hosts' mascots.
        for (GNOMEOverlayHost host : hosts) {
            for (GNOMEWaylandWindow w : host.getMascots()) {
                // We don't store the overlay title on the window; skip automatic
                // per-host work area updates from signals. The environment
                // recomputes work areas on tick from host data.
            }
        }
    }

    private void fireControls() {
        GNOMEControlsCallback callback = controlsCallback;
        if (callback != null) {
            callback.onControls();
        }
    }

    private void fireMenuEscape() {
        GNOMEMenuEscapeCallback callback = menuEscapeCallback;
        if (callback != null) {
            callback.onMenuEscape();
        }
    }

    /**
     * Registers a mascot window on the host whose output it overlaps most.
     *
     * @param window the mascot window
     */
    public void registerWindow(GNOMEWaylandWindow window) {
        if (disposed) {
            return;
        }
        GNOMEOverlayHost target = findHostForBounds(window.getBounds());
        if (target == null) {
            log.warn("GNOMEShellEnvironment: no host for mascot at {}", window.getBounds());
            return;
        }
        // Position relative to the host's monitor origin
        Rectangle monitor = target.getMonitorBounds();
        window.setPosition(window.getX() - monitor.x, window.getY() - monitor.y);
        target.addMascot(window.getId(), window);
        mascotSurfaces.put(window.getSurface(), window);
        hostsBySurface.put(window.getSurface(), target); // track surface→host too
        log.debug("GNOMEShellEnvironment: registered mascot {} on host {}", window.getId(), target.getWorkArea());
    }

    /**
     * Unregisters a mascot window from its host.
     */
    public void unregisterWindow(GNOMEWaylandWindow window) {
        if (disposed) {
            return;
        }
        mascotSurfaces.remove(window.getSurface());
        hostsBySurface.remove(window.getSurface());
        for (GNOMEOverlayHost host : hosts) {
            if (host.getMascot(window.getId()) != null) {
                host.removeMascot(window.getId());
                break;
            }
        }
        if (pointerFocus == window) {
            pointerFocus = null;
        }
        if (capturedWindow == window) {
            capturedWindow = null;
            pressedButtons = 0;
        }
    }

    /**
     * Moves a mascot window to a different host if it has crossed outputs.
     * Called whenever the mascot's bounds change.
     */
    public void reassignWindow(GNOMEWaylandWindow window) {
        if (disposed) {
            return;
        }
        GNOMEOverlayHost targetHost = findHostForBounds(window.getBounds());
        if (targetHost == null) {
            return;
        }
        GNOMEOverlayHost currentHost = null;
        for (GNOMEOverlayHost host : hosts) {
            if (host.getMascot(window.getId()) != null) {
                currentHost = host;
                break;
            }
        }
        if (targetHost != currentHost) {
            if (currentHost != null) {
                currentHost.removeMascot(window.getId());
            }
            mascotSurfaces.remove(window.getSurface());
            Rectangle monitor = targetHost.getMonitorBounds();
            window.setPosition(window.getX() - monitor.x, window.getY() - monitor.y);
            targetHost.addMascot(window.getId(), window);
            mascotSurfaces.put(window.getSurface(), window);
            log.debug("GNOMEShellEnvironment: moved mascot {} to host {}", window.getId(), targetHost.getWorkArea());
        }
    }

    /**
     * Returns the next unique mascot id.
     */
    int nextMascotId() {
        return nextMascotId++;
    }

    /**
     * Creates a new mascot window and assigns it to the most appropriate host.
     * The window is initially placed on the first host; it will be reassigned
     * when {@link #reassignWindow(GNOMEWaylandWindow)} is called with actual
     * bounds.
     *
     * @return a new mascot window, or {@code null} if no host is available
     */
    public GNOMEWaylandWindow createMascotWindow() {
        if (disposed || hosts.isEmpty()) {
            return null;
        }
        int id = nextMascotId();
        GNOMEOverlayHost host = hosts.get(0); // initial host; reassigned on first setBounds
        GNOMEWaylandWindow window = new GNOMEWaylandWindow(host, id, 1, 1);
        window.setEnvironment(this);
        registerWindow(window);
        return window;
    }

    private GNOMEOverlayHost findHostForBounds(Rectangle bounds) {
        if (hosts.isEmpty()) {
            return null;
        }
        GNOMEOverlayHost best = null;
        int bestOverlap = 0;
        for (GNOMEOverlayHost host : hosts) {
            Rectangle monitor = host.getMonitorBounds();
            Rectangle intersection = bounds.intersection(monitor);
            int overlap = intersection.width * intersection.height;
            if (overlap > bestOverlap) {
                bestOverlap = overlap;
                best = host;
            }
        }
        return best;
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
        if (hosts.isEmpty()) {
            return new Rectangle(0, 0, 0, 0);
        }
        Rectangle union = new Rectangle(hosts.get(0).getMonitorBounds());
        for (int i = 1; i < hosts.size(); i++) {
            union = union.union(hosts.get(i).getMonitorBounds());
        }
        return union;
    }

    /**
     * Returns the host for the given surface proxy, or null.
     */
    GNOMEOverlayHost getHost(Pointer surface) {
        return hostsBySurface.get(surface);
    }

    /**
     * Returns all hosts.
     */
    List<GNOMEOverlayHost> getHosts() {
        return new ArrayList<>(hosts);
    }

    void startEventLoop() {
        if (eventLoopThread != null) {
            return;
        }
        eventLoopRunning = true;
        eventLoopThread = new Thread(() -> {
            while (eventLoopRunning && !disposed) {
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
        startEventLoop();
    }

    @Override
    protected void updateScreenRect() {
        final Map<String, Rectangle> screenRects = new LinkedHashMap<>();
        final Map<String, Rectangle> workAreaRects = new LinkedHashMap<>();
        Rectangle unionBounds = new Rectangle();

        int index = 0;
        for (GNOMEOverlayHost host : hosts) {
            Rectangle bounds = host.getMonitorBounds();
            if (bounds == null || bounds.width <= 0 || bounds.height <= 0) {
                index++;
                continue;
            }

            String id = "xdg:" + index;
            index++;

            screenRects.put(id, bounds);
            unionBounds = unionBounds.union(bounds);

            Rectangle workArea = host.getWorkArea();
            workAreaRects.put(id, workArea);
        }

        if (screenRects.isEmpty()) {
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

    private void updatePointerPosition(GNOMEWaylandWindow focus, int localX, int localY) {
        pointerLocalX = localX;
        pointerLocalY = localY;
        if (focus != null) {
            int mx = 0, my = 0;
            for (GNOMEOverlayHost h : hosts) {
                if (h.getMascot(focus.getId()) != null) {
                    mx = h.getMonitorBounds().x;
                    my = h.getMonitorBounds().y;
                    break;
                }
            }
            pointerGlobalX = mx + focus.getHostX() + localX;
            pointerGlobalY = my + focus.getHostY() + localY;
        } else {
            pointerGlobalX = localX;
            pointerGlobalY = localY;
        }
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

    private int hostOffsetX(GNOMEWaylandWindow w) {
        for (GNOMEOverlayHost h : hosts) {
            if (h.getMascot(w.getId()) != null) {
                return h.getMonitorBounds().x;
            }
        }
        return 0;
    }

    private int hostOffsetY(GNOMEWaylandWindow w) {
        for (GNOMEOverlayHost h : hosts) {
            if (h.getMascot(w.getId()) != null) {
                return h.getMonitorBounds().y;
            }
        }
        return 0;
    }

    @Override
    public void enter(int serial, Pointer surface, double sx, double sy) {
        if (disposed) {
            return;
        }
        GNOMEWaylandWindow w = mascotSurfaces.get(surface);
        pointerFocus = w;
        if (w == null) {
            return;
        }
        int lx = (int) Math.round(sx);
        int ly = (int) Math.round(sy);
        updatePointerPosition(w, lx, ly);
        if (capturedWindow != null) {
            int mx = hostOffsetX(capturedWindow);
            int my = hostOffsetY(capturedWindow);
            int tx = pointerGlobalX - capturedWindow.getHostX() - mx;
            int ty = pointerGlobalY - capturedWindow.getHostY() - my;
            capturedWindow.input("DRAG", pointerGlobalX, pointerGlobalY, tx, ty, heldButton());
        } else {
            w.input("ENTER", pointerGlobalX, pointerGlobalY, lx, ly, 0);
        }
    }

    @Override
    public void leave(int serial, Pointer surface) {
        if (disposed) {
            return;
        }
        GNOMEWaylandWindow w = pointerFocus;
        if (w != null) {
            w.input("EXIT", pointerGlobalX, pointerGlobalY, pointerLocalX, pointerLocalY, 0);
        }
        pointerFocus = null;
    }

    @Override
    public void motion(int time, double sx, double sy) {
        if (disposed) {
            return;
        }
        GNOMEWaylandWindow focus = pointerFocus;
        if (focus == null) {
            return;
        }
        int lx = (int) Math.round(sx);
        int ly = (int) Math.round(sy);
        updatePointerPosition(focus, lx, ly);

        GNOMEWaylandWindow target = capturedWindow != null ? capturedWindow : focus;
        int tx;
        int ty;
        if (target == focus) {
            tx = lx;
            ty = ly;
        } else {
            int mx = hostOffsetX(target);
            int my = hostOffsetY(target);
            tx = pointerGlobalX - target.getHostX() - mx;
            ty = pointerGlobalY - target.getHostY() - my;
        }
        target.input(capturedWindow != null ? "DRAG" : "MOVE",
                pointerGlobalX, pointerGlobalY, tx, ty, heldButton());
    }

    @Override
    public void button(int serial, int time, int button, int state) {
        if (disposed) {
            return;
        }
        int awtButton = awtButtonForEvdev(button);
        if (awtButton == 0) {
            return;
        }
        int bit = buttonBit(awtButton);
        if (state == WaylandConstants.WL_POINTER_BUTTON_STATE_PRESSED) {
            GNOMEWaylandWindow target = pointerFocus != null ? pointerFocus : capturedWindow;
            if (target == null) {
                return;
            }
            int mx = hostOffsetX(target);
            int my = hostOffsetY(target);
            int lx = pointerGlobalX - target.getHostX() - mx;
            int ly = pointerGlobalY - target.getHostY() - my;
            boolean accepted = target.input("PRESS", pointerGlobalX, pointerGlobalY, lx, ly, awtButton);
            if (accepted) {
                pressedButtons |= bit;
                capturedWindow = target;
            }
        } else {
            if ((pressedButtons & bit) == 0) {
                return;
            }
            GNOMEWaylandWindow target = capturedWindow != null ? capturedWindow : pointerFocus;
            if (target != null) {
                int mx = hostOffsetX(target);
                int my = hostOffsetY(target);
                int lx = pointerGlobalX - target.getHostX() - mx;
                int ly = pointerGlobalY - target.getHostY() - my;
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
        disposed = true;
        eventLoopRunning = false;
        if (eventLoopThread != null) {
            eventLoopThread.interrupt();
            eventLoopThread = null;
        }
        if (dbus != null) {
            dbus.close();
        }
        for (GNOMEOverlayHost host : hosts) {
            host.dispose();
        }
        hosts.clear();
        hostsBySurface.clear();
        mascotSurfaces.clear();
        super.dispose();
    }

    public void setControlsCallback(GNOMEControlsCallback callback) {
        this.controlsCallback = callback;
    }

    public void setMenuEscapeCallback(GNOMEMenuEscapeCallback callback) {
        this.menuEscapeCallback = callback;
    }

    @FunctionalInterface
    public interface GNOMEControlsCallback {
        void onControls();
    }

    @FunctionalInterface
    public interface GNOMEMenuEscapeCallback {
        void onMenuEscape();
    }
}
