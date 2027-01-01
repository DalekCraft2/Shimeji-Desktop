package com.group_finity.mascot.platform.wayland.protocol;

import com.group_finity.mascot.platform.wayland.jna.WaylandCaller;
import com.group_finity.mascot.platform.wayland.jna.WaylandLib;
import com.sun.jna.Pointer;

/**
 * JNA wrapper for the {@code wl_compositor} Wayland interface.
 * <p>
 * Creates {@code wl_surface} and {@code wl_region} objects.
 */
public class WaylandCompositor {
    private final WaylandLib lib;
    private final WaylandCaller caller;
    private final Pointer compositor;

    public WaylandCompositor(WaylandLib lib, WaylandCaller caller, Pointer compositor) {
        this.lib = lib;
        this.caller = caller;
        this.compositor = compositor;
    }

    /**
     * Creates a new {@code wl_surface}.
     *
     * @return the new surface proxy
     */
    public Pointer createSurface() {
        Pointer surfaceIface = WaylandLib.symbol("wl_surface_interface");
        return caller.call(compositor,
                WaylandConstants.WL_COMPOSITOR_CREATE_SURFACE,
                surfaceIface,
                lib.wl_proxy_get_version(compositor));
    }

    /**
     * Creates a new {@code wl_region}.
     *
     * @return the new region proxy
     */
    public Pointer createRegion() {
        Pointer regionIface = WaylandLib.symbol("wl_region_interface");
        return caller.call(compositor,
                WaylandConstants.WL_COMPOSITOR_CREATE_REGION,
                regionIface,
                lib.wl_proxy_get_version(compositor));
    }

    /**
     * Destroys the compositor proxy.
     */
    public void destroy() {
        lib.wl_proxy_destroy(compositor);
    }

    public Pointer getProxy() {
        return compositor;
    }
}
