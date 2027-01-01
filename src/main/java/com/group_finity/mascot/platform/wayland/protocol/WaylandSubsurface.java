package com.group_finity.mascot.platform.wayland.protocol;

import com.group_finity.mascot.platform.wayland.jna.WaylandCaller;
import com.group_finity.mascot.platform.wayland.jna.WaylandLib;
import com.sun.jna.Pointer;

/**
 * JNA wrapper for the {@code wl_subsurface} Wayland interface.
 * <p>
 * Associates a child surface with a parent surface, allowing the child to be
 * positioned relative to the parent and stacked above/below siblings.
 */
public class WaylandSubsurface {
    private final WaylandLib lib;
    private final WaylandCaller caller;
    private final Pointer subsurface;

    public WaylandSubsurface(WaylandLib lib, WaylandCaller caller, Pointer subsurface) {
        this.lib = lib;
        this.caller = caller;
        this.subsurface = subsurface;
    }

    /**
     * Sets the position of the subsurface relative to the parent surface origin.
     *
     * @param x the x position
     * @param y the y position
     */
    public void setPosition(int x, int y) {
        caller.call(subsurface,
                WaylandConstants.WL_SUBSURFACE_SET_POSITION,
                null,
                WaylandConstants.WL_SUBSURFACE_VERSION,
                x, y);
    }

    /**
     * Places the subsurface above its sibling in the stacking order.
     *
     * @param sibling the sibling subsurface
     */
    public void placeAbove(Pointer sibling) {
        caller.call(subsurface,
                WaylandConstants.WL_SUBSURFACE_PLACE_ABOVE,
                null,
                WaylandConstants.WL_SUBSURFACE_VERSION,
                sibling);
    }

    /**
     * Places the subsurface below its sibling in the stacking order.
     *
     * @param sibling the sibling subsurface
     */
    public void placeBelow(Pointer sibling) {
        caller.call(subsurface,
                WaylandConstants.WL_SUBSURFACE_PLACE_BELOW,
                null,
                WaylandConstants.WL_SUBSURFACE_VERSION,
                sibling);
    }

    /**
     * Marks the subsurface as synchronized: its buffer will only be displayed
     * when the parent surface commits.
     */
    public void setSync() {
        caller.call(subsurface,
                WaylandConstants.WL_SUBSURFACE_SET_SYNC,
                null,
                WaylandConstants.WL_SUBSURFACE_VERSION);
    }

    /**
     * Marks the subsurface as desynchronized: its buffer is displayed
     * immediately on commit.
     */
    public void setDesync() {
        caller.call(subsurface,
                WaylandConstants.WL_SUBSURFACE_SET_DESYNC,
                null,
                WaylandConstants.WL_SUBSURFACE_VERSION);
    }

    /**
     * Destroys the subsurface role and releases its proxy.
     */
    public void destroy() {
        caller.callWithFlags(subsurface,
                WaylandConstants.WL_SUBSURFACE_DESTROY,
                null,
                lib.wl_proxy_get_version(subsurface),
                WaylandConstants.WL_MARSHAL_FLAG_DESTROY);
    }

    public Pointer getProxy() {
        return subsurface;
    }
}
