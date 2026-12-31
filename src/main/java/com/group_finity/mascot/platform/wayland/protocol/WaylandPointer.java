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
 * JNA wrapper for the {@code wl_pointer} Wayland interface.
 * <p>
 * Binds to the core pointer events (enter, leave, motion, button, axis) and
 * forwards them to a {@link Handler}. Coordinates are converted from Wayland
 * fixed-point (24.8) to logical surface-local doubles.
 */
public class WaylandPointer {
    private static final Logger log = LoggerFactory.getLogger(WaylandPointer.class);

    public interface Handler {
        void enter(int serial, Pointer surface, double surfaceX, double surfaceY);

        void leave(int serial, Pointer surface);

        void motion(int time, double surfaceX, double surfaceY);

        void button(int serial, int time, int button, int state);

        void axis(int time, int axis, double value);
    }

    // Core wl_pointer event callbacks (version 1, so only the original 5 events).
    public interface EnterCallback extends Callback {
        void enter(Pointer data, Pointer pointer, int serial, Pointer surface, int surfaceX, int surfaceY);
    }

    public interface LeaveCallback extends Callback {
        void leave(Pointer data, Pointer pointer, int serial, Pointer surface);
    }

    public interface MotionCallback extends Callback {
        void motion(Pointer data, Pointer pointer, int time, int surfaceX, int surfaceY);
    }

    public interface ButtonCallback extends Callback {
        void button(Pointer data, Pointer pointer, int serial, int time, int button, int state);
    }

    public interface AxisCallback extends Callback {
        void axis(Pointer data, Pointer pointer, int time, int axis, int value);
    }

    private final WaylandLib lib;
    private final WaylandCaller caller;
    private final Pointer pointer;
    private final int version;

    private EnterCallback enterCallback;
    private LeaveCallback leaveCallback;
    private MotionCallback motionCallback;
    private ButtonCallback buttonCallback;
    private AxisCallback axisCallback;
    private Memory listenerMemory;

    private volatile Handler handler;

    public WaylandPointer(WaylandLib lib, WaylandCaller caller, Pointer pointer, int version) {
        this.lib = lib;
        this.caller = caller;
        this.pointer = pointer;
        this.version = version;
    }

    public void setHandler(Handler handler) {
        this.handler = handler;
    }

    /**
     * Registers the pointer listener. Must be called once after obtaining the
     * pointer proxy.
     */
    public void addListener() {
        enterCallback = new EnterCallback() {
            @Override
            public void enter(Pointer data, Pointer pointerPtr, int serial, Pointer surface,
                              int surfaceX, int surfaceY) {
                Handler h = handler;
                if (h != null) {
                    try {
                        h.enter(serial, surface, fixedToDouble(surfaceX), fixedToDouble(surfaceY));
                    } catch (Throwable t) {
                        log.warn("Error while handling wl_pointer.enter", t);
                    }
                }
            }
        };
        leaveCallback = new LeaveCallback() {
            @Override
            public void leave(Pointer data, Pointer pointerPtr, int serial, Pointer surface) {
                Handler h = handler;
                if (h != null) {
                    try {
                        h.leave(serial, surface);
                    } catch (Throwable t) {
                        log.warn("Error while handling wl_pointer.leave", t);
                    }
                }
            }
        };
        motionCallback = new MotionCallback() {
            @Override
            public void motion(Pointer data, Pointer pointerPtr, int time, int surfaceX, int surfaceY) {
                Handler h = handler;
                if (h != null) {
                    try {
                        h.motion(time, fixedToDouble(surfaceX), fixedToDouble(surfaceY));
                    } catch (Throwable t) {
                        log.warn("Error while handling wl_pointer.motion", t);
                    }
                }
            }
        };
        buttonCallback = new ButtonCallback() {
            @Override
            public void button(Pointer data, Pointer pointerPtr, int serial, int time, int button, int state) {
                Handler h = handler;
                if (h != null) {
                    try {
                        h.button(serial, time, button, state);
                    } catch (Throwable t) {
                        log.warn("Error while handling wl_pointer.button", t);
                    }
                }
            }
        };
        axisCallback = new AxisCallback() {
            @Override
            public void axis(Pointer data, Pointer pointerPtr, int time, int axis, int value) {
                Handler h = handler;
                if (h != null) {
                    try {
                        h.axis(time, axis, fixedToDouble(value));
                    } catch (Throwable t) {
                        log.warn("Error while handling wl_pointer.axis", t);
                    }
                }
            }
        };

        listenerMemory = new Memory(5L * Native.POINTER_SIZE);
        listenerMemory.setPointer(0L * Native.POINTER_SIZE,
                CallbackReference.getFunctionPointer(enterCallback));
        listenerMemory.setPointer(1L * Native.POINTER_SIZE,
                CallbackReference.getFunctionPointer(leaveCallback));
        listenerMemory.setPointer(2L * Native.POINTER_SIZE,
                CallbackReference.getFunctionPointer(motionCallback));
        listenerMemory.setPointer(3L * Native.POINTER_SIZE,
                CallbackReference.getFunctionPointer(buttonCallback));
        listenerMemory.setPointer(4L * Native.POINTER_SIZE,
                CallbackReference.getFunctionPointer(axisCallback));

        int result = lib.wl_proxy_add_listener(pointer, listenerMemory, null);
        if (result != 0) {
            throw new IllegalStateException(
                    "wl_proxy_add_listener failed for wl_pointer (result=" + result + ")");
        }
    }

    private static double fixedToDouble(int value) {
        return value / 256.0;
    }

    public Pointer getProxy() {
        return pointer;
    }

    public void destroy() {
        if (pointer == null) {
            return;
        }
        if (version >= 3) {
            caller.callWithFlags(pointer,
                    WaylandConstants.WL_POINTER_RELEASE,
                    null,
                    version,
                    WaylandConstants.WL_MARSHAL_FLAG_DESTROY);
        } else {
            lib.wl_proxy_destroy(pointer);
        }
    }
}
