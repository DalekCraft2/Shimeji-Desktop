package com.group_finity.mascot.platform.wayland.gnome;

import com.group_finity.mascot.platform.wayland.jna.WaylandCaller;
import com.group_finity.mascot.platform.wayland.jna.WaylandLib;
import com.group_finity.mascot.platform.wayland.jna.WaylandLibc;
import com.group_finity.mascot.platform.wayland.protocol.WaylandBuffer;
import com.group_finity.mascot.platform.wayland.protocol.WaylandCompositor;
import com.group_finity.mascot.platform.wayland.protocol.WaylandConstants;
import com.group_finity.mascot.platform.wayland.protocol.WaylandRegion;
import com.group_finity.mascot.platform.wayland.protocol.WaylandShm;
import com.group_finity.mascot.platform.wayland.protocol.WaylandSubcompositor;
import com.group_finity.mascot.platform.wayland.protocol.WaylandSurface;
import com.group_finity.mascot.platform.wayland.protocol.WaylandXdgSurface;
import com.group_finity.mascot.platform.wayland.protocol.WaylandXdgToplevel;
import com.group_finity.mascot.platform.wayland.protocol.WaylandXdgWmBase;
import com.sun.jna.Pointer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * One transparent {@code xdg_toplevel} host window per Wayland output, used by
 * the GNOME Shell backend.
 * <p>
 * The host covers the monitor's work area and is positioned by the GNOME Shell
 * extension over D-Bus. Mascot windows are {@code wl_subsurface} children of
 * the host's {@code wl_surface}, so mascot movement stays inside Wayland
 * without per-frame D-Bus traffic.
 * <p>
 * The host surface has an empty input region so clicks on empty areas pass
 * through to windows underneath.
 */
public class GNOMEOverlayHost implements WaylandXdgSurface.ConfigureHandler,
        WaylandXdgToplevel.ConfigureHandler,
        WaylandXdgToplevel.CloseHandler {
    private static final Logger log = LoggerFactory.getLogger(GNOMEOverlayHost.class);

    private static final int TITLE_MAX = 32;

    private final WaylandLib lib;
    private final WaylandLibc libc;
    private final WaylandCaller caller;
    private final WaylandCompositor compositor;
    private final WaylandShm shm;
    private final WaylandXdgWmBase wmBase;
    private final WaylandSubcompositor subcompositor;
    private final GnomeOverlayClient dbus;

    private final Pointer surface;
    private final WaylandSurface waylandSurface;
    private final WaylandXdgSurface xdgSurface;
    private final WaylandXdgToplevel xdgToplevel;

    private final Rectangle monitorBounds;
    private final String title;
    private final String appId;

    private WaylandBuffer buffer;

    private final Map<Integer, GNOMEWaylandWindow> mascots = new ConcurrentHashMap<>();

    private volatile boolean configured = false;
    private volatile boolean mapped = false;
    private volatile boolean visible = false;
    private volatile Rectangle workArea = null;
    private volatile int width = 0;
    private volatile int height = 0;

    private int configureSerial = 0;

    public GNOMEOverlayHost(WaylandLib lib, WaylandLibc libc, WaylandCaller caller,
                            WaylandCompositor compositor, WaylandShm shm,
                            WaylandXdgWmBase wmBase, WaylandSubcompositor subcompositor,
                            GnomeOverlayClient dbus, Rectangle monitorBounds) {
        this.lib = lib;
        this.libc = libc;
        this.caller = caller;
        this.compositor = compositor;
        this.shm = shm;
        this.wmBase = wmBase;
        this.subcompositor = subcompositor;
        this.dbus = dbus;
        this.monitorBounds = monitorBounds;

        this.title = "Shimeji overlay " + makeTitle();
        this.appId = "shimeji";

        Pointer surfaceProxy = compositor.createSurface();
        if (surfaceProxy == null) {
            throw new IllegalStateException("wl_compositor.create_surface returned null");
        }
        this.surface = surfaceProxy;
        this.waylandSurface = new WaylandSurface(lib, caller, surfaceProxy);

        Pointer xdgSurfaceProxy = wmBase.getXdgSurface(surfaceProxy);
        if (xdgSurfaceProxy == null) {
            throw new IllegalStateException("xdg_wm_base.get_xdg_surface returned null");
        }
        this.xdgSurface = new WaylandXdgSurface(lib, caller, xdgSurfaceProxy,
                WaylandConstants.XDG_SURFACE_VERSION);
        this.xdgSurface.setConfigureHandler(this);
        this.xdgSurface.addConfigureListener();

        Pointer toplevelProxy = xdgSurface.getToplevel();
        if (toplevelProxy == null) {
            throw new IllegalStateException("xdg_surface.get_toplevel returned null");
        }
        this.xdgToplevel = new WaylandXdgToplevel(lib, caller, toplevelProxy,
                WaylandConstants.XDG_TOPLEVEL_VERSION);
        this.xdgToplevel.setHandlers(this, this);
        this.xdgToplevel.addListeners();
    }

    private static String makeTitle() {
        StringBuilder sb = new StringBuilder(TITLE_MAX);
        for (int i = 0; i < TITLE_MAX; i++) {
            sb.append("0123456789abcdef".charAt((int) (Math.random() * 16)));
        }
        return sb.toString();
    }

    /**
     * Initializes the host: sets title/app ID, creates the transparent buffer,
     * sets an empty input region, and commits to trigger the initial configure.
     */
    public synchronized void initialize() {
        xdgToplevel.setTitle(title);
        xdgToplevel.setAppId(appId);

        // Create a transparent buffer covering the work area (or monitor bounds
        // if the extension has not yet reported a work area).
        Rectangle target = getWorkArea();
        width = Math.max(target.width, 1);
        height = Math.max(target.height, 1);
        buffer = new WaylandBuffer(lib, libc, caller, shm, width, height);
        // Buffer is zero-filled (transparent ARGB8888), no need to clear

        // Empty input region on the host: clicks on empty areas pass through
        // to windows underneath. The region is applied by the next commit.
        setEmptyInputRegion();

        // Initial commit without a buffer to trigger the xdg_surface
        // configure handshake. The buffer and window geometry are attached
        // after the configure event is acknowledged in onConfigure().
        waylandSurface.commit();

        configured = true;
        visible = true;

        log.info("GNOMEOverlayHost: created {} on {}x{} at {},{}",
                title, width, height, target.x, target.y);
    }

    private void setEmptyInputRegion() {
        Pointer region = compositor.createRegion();
        if (region != null) {
            waylandSurface.setInputRegion(region);
            new WaylandRegion(lib, caller, region).destroy();
        }
    }

    /**
     * Registers this host with the GNOME Shell extension over D-Bus.
     * Returns the work area reported by the extension.
     */
    public Rectangle registerWithExtension() {
        if (dbus == null) {
            return new Rectangle(monitorBounds);
        }
        try {
            Rectangle work = dbus.register(title,
                    monitorBounds.x, monitorBounds.y,
                    monitorBounds.width, monitorBounds.height);
            workArea = work;
            log.info("GNOMEOverlayHost: registered with extension, work area={}", work);
            return work;
        } catch (Throwable t) {
            log.warn("GNOMEOverlayHost: failed to register with extension", t);
            workArea = new Rectangle(monitorBounds);
            return workArea;
        }
    }

    /**
     * Returns the work area reported by the extension, or the monitor bounds if
     * the extension is not available.
     */
    public Rectangle getWorkArea() {
        return workArea != null ? workArea : new Rectangle(monitorBounds);
    }

    /**
     * Returns the monitor bounds.
     */
    public Rectangle getMonitorBounds() {
        return new Rectangle(monitorBounds);
    }

    /**
     * Adds a mascot window as a subsurface child of this host.
     *
     * @param id     the mascot id
     * @param window the mascot window
     */
    public void addMascot(int id, GNOMEWaylandWindow window) {
        mascots.put(id, window);
    }

    /**
     * Removes a mascot window from this host.
     *
     * @param id the mascot id
     */
    public void removeMascot(int id) {
        mascots.remove(id);
    }

    /**
     * Returns the mascot window for the given id, or null.
     */
    public GNOMEWaylandWindow getMascot(int id) {
        return mascots.get(id);
    }

    /**
     * Returns all mascot windows on this host.
     */
    public java.util.Collection<GNOMEWaylandWindow> getMascots() {
        return new ArrayList<>(mascots.values());
    }

    /**
     * Called when the xdg_surface configure event is received.
     */
    @Override
    public synchronized void onConfigure(int serial) {
        configureSerial = serial;
        xdgSurface.ackConfigure(serial);
        if (!mapped && buffer != null) {
            // First configure: acknowledge it and attach the transparent
            // host buffer. All future changes are committed with buffer intact.
            xdgSurface.setWindowGeometry(0, 0, width, height);
            waylandSurface.attach(buffer.getWlBuffer(), 0, 0);
            waylandSurface.damage(0, 0, width, height);
            waylandSurface.commit();
            mapped = true;
        }
        log.debug("GNOMEOverlayHost: xdg_surface configured serial={}", serial);
    }

    /**
     * Called when the xdg_toplevel configure event is received.
     */
    @Override
    public void onConfigure(int width, int height, int[] states) {
        log.debug("GNOMEOverlayHost: xdg_toplevel configured {}x{}", width, height);
    }

    /**
     * Called when the xdg_toplevel is closed by the compositor.
     */
    @Override
    public void onClose() {
        log.warn("GNOMEOverlayHost: toplevel closed by compositor");
    }

    /**
     * Returns the Wayland surface proxy (parent for subsurfaces).
     */
    public Pointer getSurface() {
        return surface;
    }

    /**
     * Returns the Wayland library.
     */
    public WaylandLib getCompositorLib() {
        return lib;
    }

    /**
     * Returns the C library.
     */
    public WaylandLibc getLibc() {
        return libc;
    }

    /**
     * Returns the Wayland caller.
     */
    public WaylandCaller getCaller() {
        return caller;
    }

    /**
     * Returns the compositor.
     */
    public WaylandCompositor getCompositor() {
        return compositor;
    }

    /**
     * Returns the shm global.
     */
    public WaylandShm getShm() {
        return shm;
    }

    /**
     * Returns the subcompositor for creating subsurfaces.
     */
    public WaylandSubcompositor getSubcompositor() {
        return subcompositor;
    }

    /**
     * Commits pending state on the host surface. Compulsory after changing a
     * synchronized child subsurface's position or committing its surface.
     */
    public synchronized void commitHost() {
        waylandSurface.commit();
    }

    /**
     * Returns the unique overlay title registered with the extension.
     */
    public String getTitle() {
        return title;
    }

    /**
     * Updates the work area reported for this host by the extension. Resizes
     * the transparent host buffer if dimensions changed and repositions child
     * mascot subsurfaces relative to the new work-area origin.
     */
    public synchronized void setWorkArea(Rectangle area) {
        if (area == null) {
            return;
        }
        Rectangle prev = this.workArea;
        this.workArea = new Rectangle(area);
        int newWidth = Math.max(area.width, 1);
        int newHeight = Math.max(area.height, 1);

        boolean sizeChanged = newWidth != width || newHeight != height;
        boolean originChanged = prev == null || prev.x != area.x || prev.y != area.y;

        if (sizeChanged && mapped) {
            WaylandBuffer oldBuffer = buffer;
            width = newWidth;
            height = newHeight;
            buffer = new WaylandBuffer(lib, libc, caller, shm, width, height);
            xdgSurface.setWindowGeometry(0, 0, width, height);
            waylandSurface.attach(buffer.getWlBuffer(), 0, 0);
            waylandSurface.damage(0, 0, width, height);
            waylandSurface.commit();
            if (oldBuffer != null) {
                oldBuffer.close();
            }
        }
        if (originChanged) {
            for (GNOMEWaylandWindow w : mascots.values()) {
                w.repositionForHostWorkArea();
            }
        }
    }

    public void dispose() {
        if (dbus != null) {
            try {
                dbus.unregister(title);
            } catch (Throwable ignored) {
            }
        }
        for (GNOMEWaylandWindow w : new ArrayList<>(mascots.values())) {
            w.dispose();
        }
        mascots.clear();
        if (buffer != null) {
            buffer.close();
            buffer = null;
        }
        xdgToplevel.destroy();
        xdgSurface.destroy();
        waylandSurface.destroy();
    }
}
