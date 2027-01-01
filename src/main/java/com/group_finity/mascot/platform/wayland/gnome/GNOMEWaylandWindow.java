package com.group_finity.mascot.platform.wayland.gnome;

import com.group_finity.mascot.platform.TranslucentWindow;
import com.group_finity.mascot.platform.wayland.GNOMEShellEnvironment;
import com.group_finity.mascot.platform.wayland.WaylandRenderer;
import com.group_finity.mascot.platform.wayland.jna.WaylandCaller;
import com.group_finity.mascot.platform.wayland.jna.WaylandLib;
import com.group_finity.mascot.platform.wayland.jna.WaylandLibc;
import com.group_finity.mascot.platform.wayland.protocol.WaylandBuffer;
import com.group_finity.mascot.platform.wayland.protocol.WaylandCompositor;
import com.group_finity.mascot.platform.wayland.protocol.WaylandConstants;
import com.group_finity.mascot.platform.wayland.protocol.WaylandRegion;
import com.group_finity.mascot.platform.wayland.protocol.WaylandShm;
import com.group_finity.mascot.platform.wayland.protocol.WaylandSubcompositor;
import com.group_finity.mascot.platform.wayland.protocol.WaylandSubsurface;
import com.group_finity.mascot.platform.wayland.protocol.WaylandSurface;
import com.sun.jna.Callback;
import com.sun.jna.CallbackReference;
import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.*;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import javax.swing.JComponent;
import javax.swing.SwingUtilities;

/**
 * A mascot window for the GNOME Shell backend.
 * <p>
 * Backed by a child {@code wl_surface} and {@code wl_subsurface} on a
 * {@link GNOMEOverlayHost}. Renders via shared memory and routes native
 * pointer events through {@link #input}.
 */
public class GNOMEWaylandWindow extends JComponent implements TranslucentWindow {
    private static final long serialVersionUID = 1L;
    private static final Logger log = LoggerFactory.getLogger(GNOMEWaylandWindow.class);

    private final GNOMEOverlayHost host;
    private final WaylandLib lib;
    private final WaylandLibc libc;
    private final WaylandCaller caller;
    private final WaylandCompositor compositor;
    private final WaylandShm shm;

    private final Pointer surface;
    private final WaylandSurface waylandSurface;
    private final WaylandSubsurface subsurface;
    private final WaylandRenderer renderer;

    private final int id;

    private volatile BufferedImage pendingImage;
    private int x;
    private int y;
    private int width;
    private int height;
    private boolean visible = true;
    private volatile boolean disposed = false;

    private GNOMEShellEnvironment environment;

    public GNOMEWaylandWindow(GNOMEOverlayHost host, int id, int width, int height) {
        this.host = host;
        this.lib = host.getCompositorLib();
        this.libc = host.getLibc();
        this.caller = host.getCaller();
        this.compositor = host.getCompositor();
        this.shm = host.getShm();
        this.id = id;

        Pointer surfaceProxy = compositor.createSurface();
        if (surfaceProxy == null) {
            throw new IllegalStateException("wl_compositor.create_surface returned null");
        }
        this.surface = surfaceProxy;
        this.waylandSurface = new WaylandSurface(lib, caller, surfaceProxy);

        WaylandSubcompositor subcompositor = host.getSubcompositor();
        Pointer subsurfaceProxy = subcompositor.getSubsurface(surfaceProxy, host.getSurface());
        if (subsurfaceProxy == null) {
            throw new IllegalStateException("wl_subcompositor.get_subsurface returned null");
        }
        this.subsurface = new WaylandSubsurface(lib, caller, subsurfaceProxy);

        this.renderer = new WaylandRenderer(lib, libc, caller, shm, waylandSurface);

        setFocusable(false);
        setOpaque(false);

        setBounds(0, 0, width, height);
    }

    public WaylandLib getLib() {
        return lib;
    }

    public WaylandLibc getLibc() {
        return libc;
    }

    public WaylandCaller getCaller() {
        return caller;
    }

    public int getId() {
        return id;
    }

    /**
     * Returns the underlying Wayland surface proxy.
     */
    public Pointer getSurface() {
        return surface;
    }

    /**
     * Sets the environment reference so that {@link #setBounds} can trigger
     * host reassignment when the mascot crosses outputs.
     */
    public void setEnvironment(GNOMEShellEnvironment environment) {
        this.environment = environment;
    }

    /**
     * Positions this mascot on the host at the given coordinates (relative to
     * the host surface origin).
     */
    public void setPosition(int x, int y) {
        if (disposed) {
            return;
        }
        this.x = x;
        this.y = y;
        subsurface.setPosition(x, y);
        waylandSurface.commit(); // commit parent so subsurface position applies
    }

    /**
     * Returns the current x position relative to the host.
     */
    public int getHostX() {
        return x;
    }

    /**
     * Returns the current y position relative to the host.
     */
    public int getHostY() {
        return y;
    }

    @Override
    public boolean contains(int px, int py) {
        BufferedImage image = pendingImage;
        if (image == null || px < 0 || py < 0 || px >= width || py >= height
                || px >= image.getWidth() || py >= image.getHeight()) {
            return false;
        }
        return (image.getRGB(px, py) >>> 24) != 0;
    }

    @Override
    public Component asComponent() {
        return this;
    }

    @Override
    public synchronized void setImage(BufferedImage image) {
        pendingImage = image;
    }

    @Override
    public synchronized void updateImage() {
        if (disposed || !visible) {
            return;
        }
        if (width <= 0 || height <= 0) {
            return;
        }
        if (pendingImage != null) {
            if (!renderer.render(pendingImage)) {
                waylandSurface.commit();
            }
        }
    }

    @Override
    public synchronized void setBounds(int x, int y, int width, int height) {
        if (disposed) {
            return;
        }
        boolean changed = this.x != x || this.y != y || this.width != width || this.height != height;
        super.setBounds(x, y, width, height);
        this.x = x;
        this.y = y;
        this.width = width;
        this.height = height;

        if (width <= 0 || height <= 0) {
            return;
        }

        if (changed) {
            // Update the subsurface position and input region
            subsurface.setPosition(x, y);
            updateInputRegion();
            waylandSurface.commit();
        }

        // Reassign to a different host if the mascot crossed outputs
        if (environment != null) {
            environment.reassignWindow(this);
        }

        if (pendingImage != null && renderer.render(pendingImage)) {
            // rendered and committed
        } else {
            waylandSurface.commit();
        }
    }

    @Override
    public synchronized void setVisible(boolean visible) {
        if (this.visible == visible) {
            super.setVisible(visible);
            return;
        }
        this.visible = visible;
        super.setVisible(visible);

        if (disposed) {
            return;
        }

        if (!visible) {
            waylandSurface.attach(null, 0, 0);
            waylandSurface.commit();
            return;
        }

        if (pendingImage != null) {
            if (!renderer.render(pendingImage)) {
                waylandSurface.commit();
            }
        }
    }

    @Override
    public synchronized void dispose() {
        if (disposed) {
            return;
        }
        disposed = true;
        visible = false;
        host.removeMascot(id);
        subsurface.destroy();
        renderer.dispose();
        waylandSurface.destroy();
        lib.wl_proxy_destroy(surface);
    }

    @Override
    public void setAlwaysOnTop(boolean onTop) {
        // No-op on Wayland; stacking is handled by subsurface order on the host
    }

    /**
     * Updates the input region based on the current image alpha.
     * Transparent pixels pass clicks through to windows underneath.
     */
    private void updateInputRegion() {
        BufferedImage image = pendingImage;
        if (image == null) {
            return;
        }

        Pointer region = compositor.createRegion();
        if (region == null) {
            return;
        }
        WaylandRegion wlRegion = new WaylandRegion(lib, caller, region);

        // Build horizontal runs of opaque pixels
        int[] rgb = new int[width];
        for (int py = 0; py < height; py++) {
            int runStart = -1;
            image.getRGB(0, py, width, 1, rgb, 0, width);
            for (int px = 0; px <= width; px++) {
                boolean opaque = px < width && (rgb[px] >>> 24) != 0;
                if (opaque && runStart < 0) {
                    runStart = px;
                } else if (!opaque && runStart >= 0) {
                    wlRegion.add(runStart, py, px - runStart, 1);
                    runStart = -1;
                }
            }
        }

        waylandSurface.setInputRegion(region);
        wlRegion.destroy();
        waylandSurface.commit();
    }

    /**
     * Called by native pointer handling when a pointer event occurs on this
     * surface. Dispatches a Swing MouseEvent to this component.
     */
    public synchronized boolean input(String type, int globalX, int globalY, int localX, int localY, int button) {
        if (disposed || !visible) {
            return false;
        }

        boolean requireHit = "PRESS".equals(type) || "MOVE".equals(type) || "ENTER".equals(type);
        if (requireHit && !contains(localX, localY)) {
            return false;
        }

        int event;
        int changed = MouseEvent.NOBUTTON;
        int modifiers = 0;

        switch (button) {
            case 1: modifiers |= MouseEvent.BUTTON1_MASK; break;
            case 2: modifiers |= MouseEvent.BUTTON2_MASK; break;
            case 3: modifiers |= MouseEvent.BUTTON3_MASK; break;
            default: break;
        }

        switch (type) {
            case "PRESS":
                event = MouseEvent.MOUSE_PRESSED;
                changed = button;
                break;
            case "RELEASE":
                event = MouseEvent.MOUSE_RELEASED;
                changed = button;
                break;
            case "DRAG":
                event = MouseEvent.MOUSE_DRAGGED;
                break;
            case "MOVE":
            case "ENTER":
                event = MouseEvent.MOUSE_MOVED;
                break;
            case "EXIT":
                event = MouseEvent.MOUSE_EXITED;
                break;
            default:
                event = MouseEvent.MOUSE_MOVED;
                break;
        }

        boolean popupTrigger = button == 3
                && (event == MouseEvent.MOUSE_PRESSED || event == MouseEvent.MOUSE_RELEASED);
        int clickCount = changed != MouseEvent.NOBUTTON ? 1 : 0;
        MouseEvent mouse = new MouseEvent(
                this, event, System.currentTimeMillis(), modifiers,
                localX, localY, globalX, globalY, clickCount, popupTrigger, changed);
        SwingUtilities.invokeLater(() -> {
            if (!disposed) {
                dispatchEvent(mouse);
            }
        });
        return true;
    }

    public void setWaylandVisible(boolean visible) {
        setVisible(visible);
    }

    public boolean isWaylandVisible() {
        return visible;
    }
}
