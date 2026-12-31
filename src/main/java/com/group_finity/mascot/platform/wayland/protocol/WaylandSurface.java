package com.group_finity.mascot.platform.wayland.protocol;

import com.group_finity.mascot.platform.wayland.jna.WaylandCaller;
import com.group_finity.mascot.platform.wayland.jna.WaylandLib;
import com.sun.jna.Pointer;

/**
 * JNA wrapper for the {@code wl_surface} Wayland interface.
 * <p>
 * A rectangular area that can display content. Buffers are attached to a
 * surface and committed to display them on the screen.
 */
public class WaylandSurface {
    private final WaylandLib lib;
    private final WaylandCaller caller;
    private final Pointer surface;

    public WaylandSurface(WaylandLib lib, WaylandCaller caller, Pointer surface) {
        this.lib = lib;
        this.caller = caller;
        this.surface = surface;
    }

    /**
     * Attaches a buffer to the surface.
     *
     * @param buffer the buffer proxy, or {@code null} to clear
     * @param x      the x offset of the buffer
     * @param y      the y offset of the buffer
     */
    public void attach(Pointer buffer, int x, int y) {
        caller.call(surface,
                WaylandConstants.WL_SURFACE_ATTACH,
                null,
                WaylandConstants.WL_COMPOSITOR_VERSION,
                buffer, x, y);
    }

    /**
     * Marks a region of the surface as damaged (needs redraw).
     *
     * @param x      the x coordinate
     * @param y      the y coordinate
     * @param width  the width
     * @param height the height
     */
    public void damage(int x, int y, int width, int height) {
        caller.call(surface,
                WaylandConstants.WL_SURFACE_DAMAGE,
                null,
                WaylandConstants.WL_COMPOSITOR_VERSION,
                x, y, width, height);
    }

    /**
     * Sets the input region for the surface. Pointer events outside this
     * region are not delivered to the surface.
     *
     * @param region the region proxy, or {@code null} for the entire surface
     */
    public void setInputRegion(Pointer region) {
        caller.call(surface,
                WaylandConstants.WL_SURFACE_SET_INPUT_REGION,
                null,
                WaylandConstants.WL_COMPOSITOR_VERSION,
                region);
    }

    /**
     * Submits all pending state to the compositor.
     */
    public void commit() {
        caller.call(surface,
                WaylandConstants.WL_SURFACE_COMMIT,
                null,
                WaylandConstants.WL_COMPOSITOR_VERSION);
    }

    /**
     * Destroys the surface proxy.
     */
    public void destroy() {
        caller.callWithFlags(surface,
                WaylandConstants.WL_SURFACE_DESTROY,
                null,
                lib.wl_proxy_get_version(surface),
                WaylandConstants.WL_MARSHAL_FLAG_DESTROY);
    }

    public Pointer getProxy() {
        return surface;
    }
}
