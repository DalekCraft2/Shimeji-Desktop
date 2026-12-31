package com.group_finity.mascot.platform.wayland.protocol;

import com.group_finity.mascot.platform.wayland.jna.WaylandCaller;
import com.group_finity.mascot.platform.wayland.jna.WaylandLib;
import com.sun.jna.Pointer;

/**
 * JNA wrapper for the {@code zwlr_layer_surface_v1} Wayland interface.
 * <p>
 * A surface positioned by the layer shell. Configuration events (size,
 * exclusive zone) are received through the {@code configure} event, which must
 * be acknowledged with {@link #ackConfigure(int, int, int)} before the surface
 * is displayed.
 */
public class WaylandLayerSurface {
    private final WaylandLib lib;
    private final WaylandCaller caller;
    private final Pointer layerSurface;

    public WaylandLayerSurface(WaylandLib lib, WaylandCaller caller, Pointer layerSurface) {
        this.lib = lib;
        this.caller = caller;
        this.layerSurface = layerSurface;
    }

    /**
     * Sets the preferred size of the layer surface.
     *
     * @param width  preferred width
     * @param height preferred height
     */
    public void setSize(int width, int height) {
        caller.call(layerSurface,
                WaylandConstants.ZWLR_LAYER_SURFACE_V1_SET_SIZE,
                null,
                WaylandConstants.ZWLR_LAYER_SURFACE_V1_VERSION,
                width, height);
    }

    /**
     * Sets which edges of the output the layer surface should be anchored to.
     *
     * @param anchor a bitmask of {@link WaylandConstants#ZWLR_LAYER_SURFACE_V1_ANCHOR_*}
     */
    public void setAnchor(int anchor) {
        caller.call(layerSurface,
                WaylandConstants.ZWLR_LAYER_SURFACE_V1_SET_ANCHOR,
                null,
                WaylandConstants.ZWLR_LAYER_SURFACE_V1_VERSION,
                anchor);
    }

    /**
     * Sets the exclusive zone. A positive value reserves that many pixels along
     * the anchored edges; -1 means no exclusive zone.
     *
     * @param zone the exclusive zone size in pixels, or -1
     */
    public void setExclusiveZone(int zone) {
        caller.call(layerSurface,
                WaylandConstants.ZWLR_LAYER_SURFACE_V1_SET_EXCLUSIVE_ZONE,
                null,
                WaylandConstants.ZWLR_LAYER_SURFACE_V1_VERSION,
                zone);
    }

    /**
     * Sets the layer of the surface.
     *
     * @param layer one of {@link WaylandConstants#ZWLR_LAYER_SHELL_V1_LAYER_*}
     */
    public void setLayer(int layer) {
        caller.call(layerSurface,
                WaylandConstants.ZWLR_LAYER_SURFACE_V1_SET_LAYER,
                null,
                WaylandConstants.ZWLR_LAYER_SURFACE_V1_VERSION,
                layer);
    }

    /**
     * Sets whether the surface receives keyboard focus.
     *
     * @param enabled {@code 1} to enable, {@code 0} to disable
     */
    public void setKeyboardInteractivity(int enabled) {
        caller.call(layerSurface,
                WaylandConstants.ZWLR_LAYER_SURFACE_V1_SET_KEYBOARD_INTERACTIVITY,
                null,
                WaylandConstants.ZWLR_LAYER_SURFACE_V1_VERSION,
                enabled);
    }

    /**
     * Sets the margin between the layer surface and the anchored edges.
     *
     * @param top    top margin
     * @param right  right margin
     * @param bottom bottom margin
     * @param left   left margin
     */
    public void setMargin(int top, int right, int bottom, int left) {
        caller.call(layerSurface,
                WaylandConstants.ZWLR_LAYER_SURFACE_V1_SET_MARGIN,
                null,
                WaylandConstants.ZWLR_LAYER_SURFACE_V1_VERSION,
                top, right, bottom, left);
    }

    /**
     * Acknowledges a {@code configure} event with the given serial.
     *
     * @param serial the configure serial from the event
     */
    public void ackConfigure(int serial) {
        caller.call(layerSurface,
                WaylandConstants.ZWLR_LAYER_SURFACE_V1_ACK_CONFIGURE,
                null,
                WaylandConstants.ZWLR_LAYER_SURFACE_V1_VERSION,
                serial);
    }

    /**
     * Destroys the layer surface proxy.
     */
    public void destroy() {
        caller.callWithFlags(layerSurface,
                WaylandConstants.ZWLR_LAYER_SURFACE_V1_DESTROY,
                null,
                lib.wl_proxy_get_version(layerSurface),
                WaylandConstants.WL_MARSHAL_FLAG_DESTROY);
    }

    public Pointer getProxy() {
        return layerSurface;
    }
}
