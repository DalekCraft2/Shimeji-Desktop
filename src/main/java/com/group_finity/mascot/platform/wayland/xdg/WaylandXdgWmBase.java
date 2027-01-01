package com.group_finity.mascot.platform.wayland.xdg;

import com.group_finity.mascot.platform.wayland.jna.WaylandCaller;
import com.group_finity.mascot.platform.wayland.jna.WaylandLib;
import com.group_finity.mascot.platform.wayland.protocol.WaylandConstants;
import com.sun.jna.Callback;
import com.sun.jna.CallbackReference;
import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * JNA wrapper for the {@code xdg_wm_base} Wayland interface.
 * <p>
 * Creates {@code xdg_surface} objects from {@code wl_surface} objects and
 * handles the {@code ping} / {@code pong} handshake required by the
 * xdg-shell protocol.
 */
public class WaylandXdgWmBase {
    private static final Logger log = LoggerFactory.getLogger(WaylandXdgWmBase.class);

    public interface PingHandler {
        void onPing(int serial);
    }

    public interface PingCallback extends Callback {
        void ping(Pointer data, Pointer wmBase, int serial);
    }

    private final WaylandLib lib;
    private final WaylandCaller caller;
    private final Pointer wmBase;
    private final int version;

    private PingCallback pingCallback;
    private Memory listenerMemory;
    private PingHandler pingHandler;

    public WaylandXdgWmBase(WaylandLib lib, WaylandCaller caller, Pointer wmBase, int version) {
        this.lib = lib;
        this.caller = caller;
        this.wmBase = wmBase;
        this.version = version;
    }

    /**
     * Sets the handler for {@code xdg_wm_base.ping} events. The handler should
     * respond with {@link #pong(int)}.
     */
    public void setPingHandler(PingHandler handler) {
        this.pingHandler = handler;
    }

    /**
     * Registers the ping listener. Must be called after binding.
     */
    public void addPingListener() {
        pingCallback = new PingCallback() {
            @Override
            public void ping(Pointer data, Pointer wmBasePtr, int serial) {
                PingHandler h = pingHandler;
                if (h != null) {
                    try {
                        h.onPing(serial);
                    } catch (Throwable t) {
                        log.warn("Error handling xdg_wm_base ping", t);
                    }
                }
            }
        };

        listenerMemory = new Memory(Native.POINTER_SIZE);
        listenerMemory.setPointer(0, CallbackReference.getFunctionPointer(pingCallback));

        int result = lib.wl_proxy_add_listener(wmBase, listenerMemory, null);
        if (result != 0) {
            throw new IllegalStateException(
                    "wl_proxy_add_listener failed for xdg_wm_base (result=" + result + ")");
        }
    }

    /**
     * Creates an {@code xdg_surface} for the given surface.
     *
     * @param surface the {@code wl_surface} to turn into an xdg surface
     * @return the new xdg surface proxy
     */
    public Pointer getXdgSurface(Pointer surface) {
        return caller.call(wmBase,
                WaylandConstants.XDG_WM_BASE_GET_XDG_SURFACE,
                XdgShellInterfaces.XDG_SURFACE,
                version,
                null, surface);
    }

    /**
     * Responds to a {@code xdg_wm_base.ping} event.
     *
     * @param serial the serial from the ping event
     */
    public void pong(int serial) {
        caller.call(wmBase,
                WaylandConstants.XDG_WM_BASE_PONG,
                null,
                version,
                serial);
    }

    /**
     * Destroys the wm base object.
     */
    public void destroy() {
        caller.callWithFlags(wmBase,
                WaylandConstants.XDG_WM_BASE_DESTROY,
                null,
                lib.wl_proxy_get_version(wmBase),
                WaylandConstants.WL_MARSHAL_FLAG_DESTROY);
    }

    public Pointer getProxy() {
        return wmBase;
    }
}
