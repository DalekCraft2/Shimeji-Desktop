package com.group_finity.mascot.platform.wayland.jna;

import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;

import com.group_finity.mascot.platform.wayland.jna.WaylandLib;
import com.group_finity.mascot.platform.wayland.protocol.WaylandConstants;

import java.util.ArrayList;
import java.util.List;

/**
 * Helper for making Wayland protocol calls via
 * {@link WaylandLib#wl_proxy_marshal_array_flags(Pointer, int, Pointer, int, int, Pointer)}.
 * <p>
 * Packs Java argument values into a pointer-sized array buffer and dispatches
 * them through the native marshal function. Integer arguments are stored as
 * 32-bit values; pointer and string arguments are stored as native pointers.
 * <p>
 * The argument buffer is always passed to libwayland (never {@code null}),
 * because for constructor requests libwayland writes the new proxy into the
 * argument slot of the {@code new_id} argument, even if the request has no
 * input arguments.
 */
public final class WaylandCaller {
    private final WaylandLib lib;
    private final Memory args;
    private final int maxArgs;
    private Pointer display;

    /**
     * Creates a caller bound to the given Wayland library instance.
     *
     * @param lib     the Wayland JNA library
     * @param maxArgs the maximum number of arguments any single call will pack
     */
    public WaylandCaller(WaylandLib lib, int maxArgs) {
        this.lib = lib;
        this.maxArgs = maxArgs;
        this.args = new Memory((long) maxArgs * Native.POINTER_SIZE);
    }

    /**
     * Sets the display connection used to flush outgoing requests after each
     * marshaled call. Without this, requests made from Swing threads while the
     * event loop thread is blocked in {@code wl_display_dispatch} would remain
     * queued in the client buffer and never reach the compositor.
     *
     * @param display the Wayland display proxy
     */
    public void setDisplay(Pointer display) {
        this.display = display;
    }

    /**
     * Returns the wl_display proxy this caller flushes after each request, or
     * {@code null} if none has been set.
     */
    public Pointer getDisplay() {
        return display;
    }

    /**
     * Calls a Wayland proxy method with the default marshal flags.
     *
     * @param object  the proxy object
     * @param opcode  the method opcode
     * @param iface   the new object's interface for constructor calls, or {@code null}
     * @param version the interface version
     * @param values  the argument values ({@code Integer}, {@code Long},
     *                {@code Pointer}, {@code String}, or {@code null} for a
     *                null pointer / {@code new_id} placeholder)
     * @return the returned proxy (for constructors), or {@code null}
     */
    public Pointer call(Pointer object, int opcode, Pointer iface, int version, Object... values) {
        return callWithFlags(object, opcode, iface, version,
                WaylandConstants.WL_MARSHAL_FLAG_DEFAULT, values);
    }

    /**
     * Calls a Wayland proxy method with explicit marshal flags.
     *
     * @param object  the proxy object
     * @param opcode  the method opcode
     * @param iface   the new object's interface for constructor calls, or {@code null}
     * @param version the interface version
     * @param flags   the marshal flags
     * @param values  the argument values
     * @return the returned proxy (for constructors), or {@code null}
     */
    public synchronized Pointer callWithFlags(Pointer object, int opcode, Pointer iface,
                                              int version, int flags, Object... values) {
        if (values.length > maxArgs) {
            throw new IllegalArgumentException(
                    "Too many Wayland marshal arguments: " + values.length + " > " + maxArgs);
        }

        args.clear();
        List<Memory> temporaries = null;

        for (int i = 0; i < values.length; i++) {
            long offset = (long) i * Native.POINTER_SIZE;
            Object value = values[i];
            if (value == null) {
                args.setPointer(offset, null);
            } else if (value instanceof Integer) {
                args.setInt(offset, (Integer) value);
            } else if (value instanceof Long) {
                args.setLong(offset, (Long) value);
            } else if (value instanceof Pointer) {
                args.setPointer(offset, (Pointer) value);
            } else if (value instanceof String) {
                String s = (String) value;
                byte[] bytes = Native.toByteArray(s, "UTF-8");
                Memory mem = new Memory(bytes.length + 1L);
                mem.write(0, bytes, 0, bytes.length);
                mem.setByte(bytes.length, (byte) 0);
                if (temporaries == null) {
                    temporaries = new ArrayList<>();
                }
                temporaries.add(mem);
                args.setPointer(offset, mem);
            } else {
                throw new IllegalArgumentException(
                        "Unsupported Wayland marshal argument type: " + value.getClass());
            }
        }

        // Note: args is intentionally never null. libwayland writes the newly
        // created proxy into the argument array for 'n' (new_id) arguments.
        Pointer result = lib.wl_proxy_marshal_array_flags(object, opcode, iface, version, flags, args);

        // Flush so requests issued from non-dispatch threads (e.g. the Swing
        // EDT) reach the compositor instead of sitting in libwayland's client
        // buffer while the event-loop thread sleeps in poll(2).
        if (display != null) {
            lib.wl_display_flush(display);
        }
        return result;
    }
}
