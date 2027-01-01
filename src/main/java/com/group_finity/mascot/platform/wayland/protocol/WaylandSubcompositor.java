package com.group_finity.mascot.platform.wayland.protocol;

import com.group_finity.mascot.platform.wayland.jna.WaylandCaller;
import com.group_finity.mascot.platform.wayland.jna.WaylandLib;
import com.sun.jna.Pointer;

/**
 * JNA wrapper for the {@code wl_subcompositor} Wayland interface.
 * <p>
 * Creates {@code wl_subsurface} objects, which associate a child surface with
 * a parent surface for hierarchical positioning.
 */
public class WaylandSubcompositor {
    private final WaylandLib lib;
    private final WaylandCaller caller;
    private final Pointer subcompositor;

    public WaylandSubcompositor(WaylandLib lib, WaylandCaller caller, Pointer subcompositor) {
        this.lib = lib;
        this.caller = caller;
        this.subcompositor = subcompositor;
    }

    /**
     * Creates a new subsurface for the given surface, attached to a parent.
     *
     * @param surface the child surface
     * @param parent  the parent surface
     * @return the new subsurface proxy
     */
    public Pointer getSubsurface(Pointer surface, Pointer parent) {
        Pointer subsurfaceIface = WaylandLib.symbol("wl_subsurface_interface");
        return caller.call(subcompositor,
                WaylandConstants.WL_SUBCOMPOSITOR_GET_SUBSURFACE,
                subsurfaceIface,
                lib.wl_proxy_get_version(subcompositor),
                null, surface, parent);
    }

    /**
     * Destroys the subcompositor proxy.
     */
    public void destroy() {
        lib.wl_proxy_destroy(subcompositor);
    }

    public Pointer getProxy() {
        return subcompositor;
    }
}
