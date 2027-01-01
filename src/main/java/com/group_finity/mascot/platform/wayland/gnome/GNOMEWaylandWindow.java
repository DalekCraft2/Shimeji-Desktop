package com.group_finity.mascot.platform.wayland.gnome;

import com.group_finity.mascot.platform.TranslucentWindow;
import com.group_finity.mascot.platform.wayland.GNOMEShellEnvironment;
import com.group_finity.mascot.platform.wayland.WaylandRenderer;
import com.group_finity.mascot.platform.wayland.jna.WaylandCaller;
import com.group_finity.mascot.platform.wayland.jna.WaylandLib;
import com.group_finity.mascot.platform.wayland.jna.WaylandLibc;
import com.group_finity.mascot.platform.wayland.protocol.WaylandBuffer;
import com.group_finity.mascot.platform.wayland.protocol.WaylandCompositor;
import com.group_finity.mascot.platform.wayland.protocol.WaylandRegion;
import com.group_finity.mascot.platform.wayland.protocol.WaylandShm;
import com.group_finity.mascot.platform.wayland.protocol.WaylandSubsurface;
import com.group_finity.mascot.platform.wayland.protocol.WaylandSurface;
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
 * <p>
 * Child surfaces are synchronized subsurfaces: their commits only take effect
 * when the host/parent surface commits, so every geometry, input-region, and
 * buffer change here is followed by a parent commit.
 */
public class GNOMEWaylandWindow extends JComponent implements TranslucentWindow {
    private static final long serialVersionUID = 1L;
    private static final Logger log = LoggerFactory.getLogger(GNOMEWaylandWindow.class);

    private GNOMEOverlayHost host;
    private final WaylandLib lib;
    private final WaylandLibc libc;
    private final WaylandCaller caller;
    private final WaylandCompositor compositor;
    private final WaylandShm shm;

    private final Pointer surface;
    private final WaylandSurface waylandSurface;
    private WaylandSubsurface subsurface;
    private final WaylandRenderer renderer;

    private final int id;

    private volatile BufferedImage pendingImage;
    private BufferedImage lastInputImage;
    private int lastInputWidth = -1;
    private int lastInputHeight = -1;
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
        this.subsurface = createSubsurface(host);

        this.renderer = new WaylandRenderer(lib, libc, caller, shm, waylandSurface);
        setEmptyInputRegion();

        x = 0;
        y = 0;
        this.width = width;
        this.height = height;
        super.setBounds(0, 0, width, height);

        setFocusable(false);
        setOpaque(false);
    }

    private WaylandSubsurface createSubsurface(GNOMEOverlayHost parentHost) {
        Pointer subsurfaceProxy = parentHost.getSubcompositor()
                .getSubsurface(surface, parentHost.getSurface());
        if (subsurfaceProxy == null) {
            throw new IllegalStateException("wl_subcompositor.get_subsurface returned null");
        }
        return new WaylandSubsurface(lib, caller, subsurfaceProxy);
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
     * Returns the host this mascot is currently attached to.
     */
    public GNOMEOverlayHost getHost() {
        return host;
    }

    /**
     * Sets the environment reference so that {@link #setBounds} can trigger
     * host reassignment when the mascot crosses outputs.
     */
    public void setEnvironment(GNOMEShellEnvironment environment) {
        this.environment = environment;
    }

    /**
     * Re-parents this mascot's subsurface onto a different host. Used when a
     * mascot crosses output boundaries.
     */
    public synchronized void setHost(GNOMEOverlayHost newHost) {
        if (disposed || newHost == null || newHost == host) {
            return;
        }
        if (subsurface != null) {
            subsurface.destroy();
            subsurface = null;
        }
        host = newHost;
        subsurface = createSubsurface(newHost);
        applyGeometry(pendingImage != null);
    }

    /**
     * Returns the current x position relative to the host's work area.
     */
    public int getHostX() {
        Rectangle origin = host.getWorkArea();
        return x - origin.x;
    }

    /**
     * Returns the current y position relative to the host's work area.
     */
    public int getHostY() {
        Rectangle origin = host.getWorkArea();
        return y - origin.y;
    }

    /**
     * Updates the subsurface position when the host's work area origin changes.
     */
    public synchronized void repositionForHostWorkArea() {
        if (disposed || subsurface == null || width <= 0 || height <= 0) {
            return;
        }
        Rectangle origin = host.getWorkArea();
        subsurface.setPosition(x - origin.x, y - origin.y);
        host.commitHost();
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
        if (width <= 0 || height <= 0 || pendingImage == null) {
            return;
        }
        applyGeometry(true);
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

        // Reassign to a different host if the mascot crossed outputs. This
        // must happen before geometry is applied so the subsurface position is
        // relative to the correct host monitor origin.
        if (changed && environment != null) {
            environment.reassignWindow(this);
        }

        if (changed || pendingImage != null) {
            applyGeometry(pendingImage != null);
        }
    }

    /**
     * Applies the current bounds and input region to the child surface,
     * optionally rendering the pending image, then commits both the child and
     * the host (parent) surface so the synchronized subsurface state latches.
     */
    private void applyGeometry(boolean render) {
        if (disposed || subsurface == null || width <= 0 || height <= 0) {
            return;
        }
        Rectangle origin = host.getWorkArea();
        subsurface.setPosition(x - origin.x, y - origin.y);
        updateInputRegion();

        boolean rendered = render && pendingImage != null && renderer.render(pendingImage);
        if (!rendered) {
            waylandSurface.commit();
        }
        host.commitHost();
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
            host.commitHost();
            return;
        }

        if (pendingImage != null) {
            applyGeometry(true);
        } else {
            waylandSurface.commit();
            host.commitHost();
        }
    }

    @Override
    public synchronized void dispose() {
        if (disposed) {
            return;
        }
        disposed = true;
        visible = false;
        if (environment != null) {
            environment.unregisterWindow(this);
        } else {
            host.removeMascot(id);
        }
        if (subsurface != null) {
            subsurface.destroy();
            subsurface = null;
        }
        renderer.dispose();
        waylandSurface.destroy();
    }

    @Override
    public void setAlwaysOnTop(boolean onTop) {
        // No-op on Wayland; stacking is handled by subsurface order on the host
    }

    private void setEmptyInputRegion() {
        Pointer region = compositor.createRegion();
        if (region != null) {
            waylandSurface.setInputRegion(region);
            new WaylandRegion(lib, caller, region).destroy();
        }
    }

    /**
     * Updates the input region based on the current image alpha. Transparent
     * pixels pass clicks through to windows underneath.
     */
    private void updateInputRegion() {
        BufferedImage image = pendingImage;
        if (image == null) {
            if (lastInputImage != null) {
                lastInputImage = null;
                lastInputWidth = -1;
                lastInputHeight = -1;
                setEmptyInputRegion();
            }
            return;
        }

        int regionWidth = Math.min(width, image.getWidth());
        int regionHeight = Math.min(height, image.getHeight());
        if (regionWidth <= 0 || regionHeight <= 0) {
            return;
        }
        if (image == lastInputImage && regionWidth == lastInputWidth && regionHeight == lastInputHeight) {
            return;
        }

        Pointer region = compositor.createRegion();
        if (region == null) {
            return;
        }
        WaylandRegion wlRegion = new WaylandRegion(lib, caller, region);

        // Build horizontal runs of opaque pixels
        int[] rgb = new int[regionWidth];
        for (int py = 0; py < regionHeight; py++) {
            int runStart = -1;
            image.getRGB(0, py, regionWidth, 1, rgb, 0, regionWidth);
            for (int px = 0; px <= regionWidth; px++) {
                boolean opaque = px < regionWidth && (rgb[px] >>> 24) != 0;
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
        lastInputImage = image;
        lastInputWidth = regionWidth;
        lastInputHeight = regionHeight;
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

        boolean popupTrigger = button == 3 && event == MouseEvent.MOUSE_PRESSED;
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

    @Override
    public boolean isShowing() {
        return visible && !disposed;
    }

    @Override
    public Point getLocationOnScreen() {
        return new Point(x, y);
    }

    public void setWaylandVisible(boolean visible) {
        setVisible(visible);
    }

    public boolean isWaylandVisible() {
        return visible;
    }
}
