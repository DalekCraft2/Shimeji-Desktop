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
 * JNA wrapper for the {@code wl_seat} Wayland interface.
 * <p>
 * Watches {@code wl_seat.capabilities} and creates a {@link WaylandPointer}
 * when the seat advertises pointer capability.
 */
public class WaylandSeat {
    private static final Logger log = LoggerFactory.getLogger(WaylandSeat.class);

    public interface CapabilitiesCallback extends Callback {
        void capabilities(Pointer data, Pointer seat, int capabilities);
    }

    private final WaylandLib lib;
    private final WaylandCaller caller;
    private final Pointer seat;
    private final int version;

    private CapabilitiesCallback capabilitiesCallback;
    private Memory listenerMemory;

    private WaylandPointer.Handler pointerHandler;
    private WaylandPointer pointer;

    public WaylandSeat(WaylandLib lib, WaylandCaller caller, Pointer seat, int version) {
        this.lib = lib;
        this.caller = caller;
        this.seat = seat;
        this.version = version;
    }

    public synchronized void setPointerHandler(WaylandPointer.Handler handler) {
        this.pointerHandler = handler;
        if (pointer != null) {
            pointer.setHandler(handler);
        }
    }

    public synchronized WaylandPointer getPointer() {
        return pointer;
    }

    /**
     * Registers the seat listener. Must be called after binding and before the
     * display event loop starts.
     */
    public void addListener() {
        capabilitiesCallback = new CapabilitiesCallback() {
            @Override
            public void capabilities(Pointer data, Pointer seatPtr, int capabilities) {
                if ((capabilities & WaylandConstants.WL_SEAT_CAPABILITY_POINTER) != 0) {
                    ensurePointer();
                }
            }
        };

        // Version 1 seat only has the capabilities event.
        listenerMemory = new Memory(Native.POINTER_SIZE);
        listenerMemory.setPointer(0, CallbackReference.getFunctionPointer(capabilitiesCallback));

        int result = lib.wl_proxy_add_listener(seat, listenerMemory, null);
        if (result != 0) {
            throw new IllegalStateException(
                    "wl_proxy_add_listener failed for wl_seat (result=" + result + ")");
        }
    }

    private synchronized void ensurePointer() {
        if (pointer != null) {
            return;
        }
        Pointer pointerIface = WaylandLib.symbol("wl_pointer_interface");
        if (pointerIface == null) {
            log.warn("WaylandSeat: wl_pointer_interface symbol not found");
            return;
        }
        Pointer pointerProxy = caller.call(seat,
                WaylandConstants.WL_SEAT_GET_POINTER,
                pointerIface,
                version);
        if (pointerProxy == null) {
            log.warn("WaylandSeat: wl_seat.get_pointer returned null");
            return;
        }
        WaylandPointer newPointer = new WaylandPointer(lib, caller, pointerProxy, version);
        newPointer.setHandler(pointerHandler);
        newPointer.addListener();
        pointer = newPointer;
    }

    public Pointer getProxy() {
        return seat;
    }

    public void destroy() {
        synchronized (this) {
            if (pointer != null) {
                pointer.destroy();
                pointer = null;
            }
        }
        if (seat != null) {
            if (version >= 5) {
                caller.callWithFlags(seat,
                        WaylandConstants.WL_SEAT_RELEASE,
                        null,
                        version,
                        WaylandConstants.WL_MARSHAL_FLAG_DESTROY);
            } else {
                lib.wl_proxy_destroy(seat);
            }
        }
    }
}
