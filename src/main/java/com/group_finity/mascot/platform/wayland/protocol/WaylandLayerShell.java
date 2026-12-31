package com.group_finity.mascot.platform.wayland.protocol;

import com.group_finity.mascot.platform.wayland.jna.WaylandCaller;
import com.group_finity.mascot.platform.wayland.jna.WaylandLib;
import com.sun.jna.Pointer;

/**
 * JNA wrapper for the {@code zwlr_layer_shell_v1} Wayland interface.
 * <p>
 * Creates {@code zwlr_layer_surface_v1} objects that are positioned by a
 * compositor's layer shell (e.g. desktop shells, overlays, lock screens).
 */
public class WaylandLayerShell {
    private final WaylandLib lib;
    private final WaylandCaller caller;
    private final Pointer shell;

    public WaylandLayerShell(WaylandLib lib, WaylandCaller caller, Pointer shell) {
        this.lib = lib;
        this.caller = caller;
        this.shell = shell;
    }

    /**
     * Creates a new layer surface for the given surface.
     *
     * @param surface the wl_surface to turn into a layer surface
     * @param output  the output to place the layer surface on, or {@code null}
     * @param layer   the layer (one of {@link WaylandConstants#ZWLR_LAYER_SHELL_V1_LAYER_*})
     * @param namespace a string namespace identifying the surface group
     * @return the new layer surface proxy
     */
    public Pointer getLayerSurface(Pointer surface, Pointer output, int layer, String namespace) {
        return caller.call(shell,
                WaylandConstants.ZWLR_LAYER_SHELL_V1_GET_LAYER_SURFACE,
                WlrLayerShellInterfaces.LAYER_SURFACE,
                lib.wl_proxy_get_version(shell),
                null, surface, output, layer, namespace);
    }

    /**
     * Destroys the layer shell proxy.
     */
    public void destroy() {
        lib.wl_proxy_destroy(shell);
    }

    public Pointer getProxy() {
        return shell;
    }
}
