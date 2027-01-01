package com.group_finity.mascot.platform.wayland;

import com.group_finity.mascot.platform.TranslucentWindow;
import com.group_finity.mascot.platform.wayland.jna.WaylandLib;
import com.group_finity.mascot.platform.wayland.jna.WaylandLibc;
import com.group_finity.mascot.platform.wayland.jna.WaylandCaller;
import com.group_finity.mascot.platform.wayland.protocol.WaylandConstants;
import com.group_finity.mascot.platform.wayland.protocol.WaylandLayerShell;
import com.group_finity.mascot.platform.wayland.protocol.WaylandLayerSurface;
import com.group_finity.mascot.platform.wayland.protocol.WaylandShm;
import com.group_finity.mascot.platform.wayland.protocol.WaylandSurface;
import com.group_finity.mascot.platform.wayland.protocol.WaylandCompositor;

import java.awt.*;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import javax.swing.JComponent;
import javax.swing.SwingUtilities;

import com.sun.jna.Callback;
import com.sun.jna.CallbackReference;
import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A {@link TranslucentWindow} implementation for native Wayland.
 * <p>
 * Instead of an AWT {@link java.awt.Window}, this renders mascot images to a
 * layer-shell surface via shared-memory buffers. The surface is positioned at
 * the mascot's bounds using layer-shell size and margin state. Mouse events
 * from the Wayland compositor are dispatched to this component through
 * {@link #input}.
 */
class WaylandTranslucentWindow extends JComponent implements TranslucentWindow {
    private static final long serialVersionUID = 1L;
    private static final Logger log = LoggerFactory.getLogger(WaylandTranslucentWindow.class);

    /** Native {@code zwlr_layer_surface_v1.configure} callback. */
    public interface ConfigureCallback extends Callback {
        void configure(Pointer data, Pointer layerSurface, int serial, int width, int height);
    }

    /** Native {@code zwlr_layer_surface_v1.closed} callback. */
    public interface ClosedCallback extends Callback {
        void closed(Pointer data, Pointer layerSurface);
    }

    private final LayerShellEnvironment environment;
    private final WaylandLib lib;
    private final WaylandLibc libc;
    private final WaylandCaller caller;
    private final WaylandCompositor compositor;
    private final WaylandShm shm;
    private final WaylandLayerShell shell;
    private final WaylandSurface surface;
    private final WaylandRenderer renderer;

    private WaylandLayerSurface layerSurface;
    private Pointer layerSurfaceProxy;
    private ConfigureCallback configureCallback;
    private ClosedCallback closedCallback;
    private Memory layerListenerMemory;

    private volatile BufferedImage pendingImage;
    private int x;
    private int y;
    private int width;
    private int height;
    private boolean visible = true;
    private volatile boolean disposed;
    private boolean configured;
    private boolean awaitingConfigure;

    WaylandTranslucentWindow(LayerShellEnvironment environment) {
        this.environment = environment;
        this.lib = environment.getLib();
        this.libc = environment.getLibc();
        this.caller = environment.getCaller();
        this.compositor = environment.getCompositor();
        this.shm = environment.getShm();
        this.shell = environment.getShell();

        Pointer surfaceProxy = compositor.createSurface();
        if (surfaceProxy == null) {
            throw new IllegalStateException("wl_compositor.create_surface returned null");
        }
        this.surface = new WaylandSurface(lib, caller, surfaceProxy);
        this.renderer = new WaylandRenderer(lib, libc, caller, shm, surface);

        setFocusable(false);
        setOpaque(false);

        environment.registerWindow(this);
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
        if (layerSurface == null) {
            if (width > 0 && height > 0 && isOnScreen()) {
                createLayerSurface();
            } else {
                return;
            }
        }
        if (configured && pendingImage != null) {
            if (!renderer.render(pendingImage)) {
                // Geometry may have changed while the buffer was busy.
                surface.commit();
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
        if (layerSurface == null) {
            if (isOnScreen()) {
                createLayerSurface();
            }
            return;
        }

        if (!changed) {
            return;
        }

        applyGeometry();

        if (configured) {
            if (visible && pendingImage != null && renderer.render(pendingImage)) {
                // render() committed geometry and the new frame together
            } else {
                // Apply the new layer-surface margins/size even if no frame was drawn.
                surface.commit();
            }
        }
        // Before the initial configure event we only queue state; the commit
        // performed after acknowledge applies it together with the first frame.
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
            if (layerSurface != null && configured) {
                // Unmap the layer surface by attaching a null buffer.
                surface.attach(null, 0, 0);
                surface.commit();
                configured = false;
                awaitingConfigure = false;
            }
            return;
        }

        // Becoming visible
        if (layerSurface == null) {
            if (width > 0 && height > 0 && isOnScreen()) {
                createLayerSurface();
            }
            return;
        }
        if (!configured && !awaitingConfigure) {
            // Remap: commit without a buffer to receive a fresh configure event.
            applyGeometry();
            awaitingConfigure = true;
            surface.commit();
        } else if (configured && pendingImage != null) {
            if (!renderer.render(pendingImage)) {
                surface.commit();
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
        environment.unregisterWindow(this);
        if (layerSurface != null) {
            layerSurface.destroy();
            layerSurface = null;
            layerSurfaceProxy = null;
        }
        renderer.dispose();
        surface.destroy();
    }

    @Override
    public void setAlwaysOnTop(boolean onTop) {
        // No-op on Wayland; layer shell handles stacking via layer/anchor
    }

    /**
     * Sets the bounds of this window and configures the underlying Wayland
     * surface accordingly.
     */
    void setWaylandBounds(int x, int y, int width, int height) {
        setBounds(x, y, width, height);
    }

    /**
     * Returns whether the window bounds intersect the screen area. Off-screen
     * surfaces are not mapped/rendered because the compositor would never
     * paint them and therefore never release their buffers.
     */
    private boolean isOnScreen() {
        if (width <= 0 || height <= 0) {
            return false;
        }
        Rectangle screen = environment.getScreenBounds();
        return x + width > screen.x && x < screen.x + screen.width
                && y + height > screen.y && y < screen.y + screen.height;
    }

    /**
     * Creates the layer-shell surface and performs the initial commit without
     * a buffer so the compositor sends a {@code configure} event.
     */
    private void createLayerSurface() {
        Pointer proxy = shell.getLayerSurface(surface.getProxy(), null,
                WaylandConstants.ZWLR_LAYER_SHELL_V1_LAYER_OVERLAY, "shimeji");
        if (proxy == null) {
            log.warn("WaylandTranslucentWindow: get_layer_surface returned null");
            return;
        }
        layerSurfaceProxy = proxy;
        layerSurface = new WaylandLayerSurface(lib, caller, proxy);
        addLayerSurfaceListener();

        layerSurface.setAnchor(WaylandConstants.ZWLR_LAYER_SURFACE_V1_ANCHOR_TOP
                | WaylandConstants.ZWLR_LAYER_SURFACE_V1_ANCHOR_LEFT);
        layerSurface.setExclusiveZone(-1);
        layerSurface.setKeyboardInteractivity(0);
        applyGeometry();

        awaitingConfigure = true;
        configured = false;
        surface.commit();
    }

    private void applyGeometry() {
        if (layerSurface == null) {
            return;
        }
        layerSurface.setSize(Math.max(width, 1), Math.max(height, 1));
        layerSurface.setMargin(y, 0, 0, x);
    }

    private void addLayerSurfaceListener() {
        configureCallback = new ConfigureCallback() {
            @Override
            public void configure(Pointer data, Pointer surfacePtr, int serial, int w, int h) {
                onConfigure(serial, w, h);
            }
        };
        closedCallback = new ClosedCallback() {
            @Override
            public void closed(Pointer data, Pointer surfacePtr) {
                synchronized (WaylandTranslucentWindow.this) {
                    log.warn("WaylandTranslucentWindow: layer surface closed by compositor");
                }
            }
        };

        Pointer configurePtr = CallbackReference.getFunctionPointer(configureCallback);
        Pointer closedPtr = CallbackReference.getFunctionPointer(closedCallback);

        layerListenerMemory = new Memory(2L * Native.POINTER_SIZE);
        layerListenerMemory.setPointer(0, configurePtr);
        layerListenerMemory.setPointer(Native.POINTER_SIZE, closedPtr);

        int result = lib.wl_proxy_add_listener(layerSurfaceProxy, layerListenerMemory, null);
        if (result != 0) {
            throw new IllegalStateException(
                    "wl_proxy_add_listener failed for layer surface (result=" + result + ")");
        }
    }

    private void onConfigure(int serial, int w, int h) {
        synchronized (this) {
            if (disposed || layerSurface == null) {
                return;
            }
            layerSurface.ackConfigure(serial);
            awaitingConfigure = false;
            configured = true;
            if (visible && pendingImage != null && isOnScreen() && renderer.render(pendingImage)) {
                // rendered and committed
            } else {
                // Apply acknowledge and any pending geometry without a buffer.
                surface.commit();
            }
        }
    }

    /**
     * Called by native Wayland input handling when a pointer event occurs on
     * this surface. Dispatches a {@link MouseEvent} to this component.
     *
     * @param type   the event type string ("PRESS", "RELEASE", "DRAG", "MOVE", "ENTER", "EXIT")
     * @param x      the global x coordinate
     * @param y      the global y coordinate
     * @param sx     the x coordinate relative to the surface
     * @param sy     the y coordinate relative to the surface
     * @param button the mouse button (1=left, 2=middle, 3=right)
     * @return whether the event was accepted and dispatched
     */
    synchronized boolean input(String type, int x, int y, int sx, int sy, int button) {
        if (disposed || !visible) {
            return false;
        }

        // Click-through: hover and press events on transparent pixels are
        // dropped. Drag and release events are delivered even when the pointer
        // has left the surface bounds during an implicit grab.
        boolean requireHit = "PRESS".equals(type) || "MOVE".equals(type) || "ENTER".equals(type);
        if (requireHit && !contains(sx, sy)) {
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
                sx, sy, x, y, clickCount, popupTrigger, changed);
        SwingUtilities.invokeLater(() -> {
            if (!disposed) {
                dispatchEvent(mouse);
            }
        });
        return true;
    }

    /**
     * Marks this window as visible.
     */
    void setWaylandVisible(boolean visible) {
        setVisible(visible);
    }

    /**
     * Returns whether this window is visible.
     */
    synchronized boolean isWaylandVisible() {
        return visible;
    }

    /**
     * Returns the Wayland surface proxy.
     *
     * @return the surface proxy
     */
    WaylandSurface getSurface() {
        return surface;
    }

    @Override
    public boolean isShowing() {
        return visible && super.isShowing();
    }

    @Override
    public Point getLocationOnScreen() {
        return new Point(x, y);
    }
}
