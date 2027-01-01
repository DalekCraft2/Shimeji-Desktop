package com.group_finity.mascot.platform.wayland.protocol;

import com.group_finity.mascot.platform.wayland.jna.WaylandCaller;
import com.group_finity.mascot.platform.wayland.jna.WaylandLib;
import com.sun.jna.Callback;
import com.sun.jna.CallbackReference;
import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * JNA wrapper for the {@code xdg_surface} Wayland interface.
 * <p>
 * An {@code xdg_surface} bridges a {@code wl_surface} and an
 * {@code xdg_toplevel}. Configure events must be acknowledged with
 * {@link #ackConfigure(int)} before the surface is mapped.
 */
public class WaylandXdgSurface {
    private static final Logger log = LoggerFactory.getLogger(WaylandXdgSurface.class);

    public interface ConfigureHandler {
        void onConfigure(int serial, int width, int height);
    }

    public interface ConfigureCallback extends Callback {
        void configure(Pointer data, Pointer xdgSurface, int serial, int width, int height);
    }

    private final WaylandLib lib;
    private final WaylandCaller caller;
    private final Pointer xdgSurface;
    private final int version;

    private ConfigureCallback configureCallback;
    private Memory listenerMemory;
    private ConfigureHandler configureHandler;

    public WaylandXdgSurface(WaylandLib lib, WaylandCaller caller, Pointer xdgSurface, int version) {
        this.lib = lib;
        this.caller = caller;
        this.xdgSurface = xdgSurface;
        this.version = version;
    }

    /**
     * Sets the configure handler.
     */
    public void setConfigureHandler(ConfigureHandler handler) {
        this.configureHandler = handler;
    }

    /**
     * Registers the configure listener. Must be called after binding.
     */
    public void addConfigureListener() {
        configureCallback = new ConfigureCallback() {
            @Override
            public void configure(Pointer data, Pointer xdgSurfacePtr, int serial,
                                  int width, int height) {
                ConfigureHandler h = configureHandler;
                if (h != null) {
                    try {
                        h.onConfigure(serial, width, height);
                    } catch (Throwable t) {
                        log.warn("Error handling xdg_surface configure", t);
                    }
                }
            }
        };

        listenerMemory = new Memory(Native.POINTER_SIZE);
        listenerMemory.setPointer(0, CallbackReference.getFunctionPointer(configureCallback));

        int result = lib.wl_proxy_add_listener(xdgSurface, listenerMemory, null);
        if (result != 0) {
            throw new IllegalStateException(
                    "wl_proxy_add_listener failed for xdg_surface (result=" + result + ")");
        }
    }

    /**
     * Creates an {@code xdg_toplevel} for this surface.
     *
     * @return the new xdg toplevel proxy
     */
    public Pointer getToplevel() {
        return caller.call(xdgSurface,
                WaylandConstants.XDG_SURFACE_GET_TOPLEVEL,
                XdgShellInterfaces.XDG_TOPLEVEL,
                version);
    }

    /**
     * Acknowledges a configure event.
     *
     * @param serial the serial from the configure event
     */
    public void ackConfigure(int serial) {
        caller.call(xdgSurface,
                WaylandConstants.XDG_SURFACE_ACK_CONFIGURE,
                null,
                version,
                serial);
    }

    /**
     * Sets the window geometry (opaque region for input/hit-testing).
     *
     * @param x      x coordinate
     * @param y      y coordinate
     * @param width  width
     * @param height height
     */
    public void setWindowGeometry(int x, int y, int width, int height) {
        caller.call(xdgSurface,
                WaylandConstants.XDG_SURFACE_SET_WINDOW_GEOMETRY,
                null,
                version,
                x, y, width, height);
    }

    /**
     * Destroys the xdg surface proxy.
     */
    public void destroy() {
        caller.callWithFlags(xdgSurface,
                WaylandConstants.XDG_SURFACE_DESTROY,
                null,
                lib.wl_proxy_get_version(xdgSurface),
                WaylandConstants.WL_MARSHAL_FLAG_DESTROY);
    }

    public Pointer getProxy() {
        return xdgSurface;
    }
}
