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
 * JNA wrapper for the {@code xdg_toplevel} Wayland interface.
 * <p>
 * An {@code xdg_toplevel} is a regular top-level window. It can be titled,
 * sized, maximized, fullscreened, and closed by the compositor.
 */
public class WaylandXdgToplevel {
    private static final Logger log = LoggerFactory.getLogger(WaylandXdgToplevel.class);

    public interface ConfigureHandler {
        void onConfigure(int width, int height, int[] states);
    }

    public interface CloseHandler {
        void onClose();
    }

    public interface ConfigureCallback extends Callback {
        void configure(Pointer data, Pointer toplevel, int width, int height, Pointer states);
    }

    public interface CloseCallback extends Callback {
        void close(Pointer data, Pointer toplevel);
    }

    public interface ConfigureBoundsCallback extends Callback {
        void configureBounds(Pointer data, Pointer toplevel, int width, int height);
    }

    public interface WmCapabilitiesCallback extends Callback {
        void wmCapabilities(Pointer data, Pointer toplevel, Pointer capabilities);
    }

    private final WaylandLib lib;
    private final WaylandCaller caller;
    private final Pointer toplevel;
    private final int version;

    private ConfigureCallback configureCallback;
    private CloseCallback closeCallback;
    private ConfigureBoundsCallback configureBoundsCallback;
    private WmCapabilitiesCallback wmCapabilitiesCallback;
    private Memory listenerMemory;

    private ConfigureHandler configureHandler;
    private CloseHandler closeHandler;

    public WaylandXdgToplevel(WaylandLib lib, WaylandCaller caller, Pointer toplevel, int version) {
        this.lib = lib;
        this.caller = caller;
        this.toplevel = toplevel;
        this.version = version;
    }

    /**
     * Sets the configure and close handlers.
     */
    public void setHandlers(ConfigureHandler configureHandler, CloseHandler closeHandler) {
        this.configureHandler = configureHandler;
        this.closeHandler = closeHandler;
    }

    /**
     * Registers the configure and close listeners. Must be called after binding.
     */
    public void addListeners() {
        configureCallback = new ConfigureCallback() {
            @Override
            public void configure(Pointer data, Pointer toplevelPtr, int width,
                                  int height, Pointer states) {
                ConfigureHandler h = configureHandler;
                if (h != null) {
                    try {
                        h.onConfigure(width, height, parseStates(states));
                    } catch (Throwable t) {
                        log.warn("Error handling xdg_toplevel configure", t);
                    }
                }
            }
        };
        closeCallback = new CloseCallback() {
            @Override
            public void close(Pointer data, Pointer toplevelPtr) {
                CloseHandler h = closeHandler;
                if (h != null) {
                    try {
                        h.onClose();
                    } catch (Throwable t) {
                        log.warn("Error handling xdg_toplevel close", t);
                    }
                }
            }
        };
        configureBoundsCallback = new ConfigureBoundsCallback() {
            @Override
            public void configureBounds(Pointer data, Pointer toplevelPtr,
                                        int width, int height) {
                log.debug("xdg_toplevel configure_bounds {}x{}", width, height);
            }
        };
        wmCapabilitiesCallback = new WmCapabilitiesCallback() {
            @Override
            public void wmCapabilities(Pointer data, Pointer toplevelPtr, Pointer capabilities) {
                log.debug("xdg_toplevel wm_capabilities");
            }
        };

        listenerMemory = new Memory(4L * Native.POINTER_SIZE);
        listenerMemory.setPointer(0, CallbackReference.getFunctionPointer(configureCallback));
        listenerMemory.setPointer(Native.POINTER_SIZE,
                CallbackReference.getFunctionPointer(closeCallback));
        listenerMemory.setPointer(2L * Native.POINTER_SIZE,
                CallbackReference.getFunctionPointer(configureBoundsCallback));
        listenerMemory.setPointer(3L * Native.POINTER_SIZE,
                CallbackReference.getFunctionPointer(wmCapabilitiesCallback));

        int result = lib.wl_proxy_add_listener(toplevel, listenerMemory, null);
        if (result != 0) {
            throw new IllegalStateException(
                    "wl_proxy_add_listener failed for xdg_toplevel (result=" + result + ")");
        }
    }

    /**
     * Reads the {@code enum wl_output_transform} / {@code xdg_toplevel_state}
     * values out of a Wayland {@code struct wl_array} of 32-bit integers.
     */
    private static int[] parseStates(Pointer states) {
        if (states == null) {
            return new int[0];
        }
        long byteSize = Native.SIZE_T_SIZE == 8
                ? states.getLong(0)
                : states.getInt(0) & 0xffffffffL;
        Pointer data = states.getPointer(2L * Native.SIZE_T_SIZE);
        int count = (int) (byteSize / 4L);
        int[] result = new int[count];
        if (count > 0 && data != null) {
            data.read(0, result, 0, count);
        }
        return result;
    }

    /**
     * Sets the title of the toplevel window.
     *
     * @param title the window title
     */
    public void setTitle(String title) {
        caller.call(toplevel,
                WaylandConstants.XDG_TOPLEVEL_SET_TITLE,
                null,
                version,
                title);
    }

    /**
     * Sets the application ID of the toplevel window.
     *
     * @param appId the application ID
     */
    public void setAppId(String appId) {
        caller.call(toplevel,
                WaylandConstants.XDG_TOPLEVEL_SET_APP_ID,
                null,
                version,
                appId);
    }

    /**
     * Destroys the toplevel proxy.
     */
    public void destroy() {
        caller.callWithFlags(toplevel,
                WaylandConstants.XDG_TOPLEVEL_DESTROY,
                null,
                lib.wl_proxy_get_version(toplevel),
                WaylandConstants.WL_MARSHAL_FLAG_DESTROY);
    }

    public Pointer getProxy() {
        return toplevel;
    }
}
