package com.group_finity.mascot.platform.wayland.protocol;

import com.group_finity.mascot.platform.wayland.jna.WaylandCaller;
import com.group_finity.mascot.platform.wayland.jna.WaylandLib;
import com.sun.jna.Pointer;

/**
 * JNA wrapper for the {@code wl_region} Wayland interface.
 * <p>
 * Describes a region of a surface, used for input regions or opaque regions.
 */
public class WaylandRegion {
    private final WaylandLib lib;
    private final WaylandCaller caller;
    private final Pointer region;

    public WaylandRegion(WaylandLib lib, WaylandCaller caller, Pointer region) {
        this.lib = lib;
        this.caller = caller;
        this.region = region;
    }

    /**
     * Adds a rectangle to the region.
     *
     * @param x      the x coordinate
     * @param y      the y coordinate
     * @param width  the width
     * @param height the height
     */
    public void add(int x, int y, int width, int height) {
        caller.call(region,
                WaylandConstants.WL_REGION_ADD,
                null,
                WaylandConstants.WL_REGION_VERSION,
                x, y, width, height);
    }

    /**
     * Destroys the region proxy.
     */
    public void destroy() {
        caller.callWithFlags(region,
                WaylandConstants.WL_REGION_DESTROY,
                null,
                lib.wl_proxy_get_version(region),
                WaylandConstants.WL_MARSHAL_FLAG_DESTROY);
    }

    public Pointer getProxy() {
        return region;
    }
}
