package com.group_finity.mascot.platform.wayland.jna;

import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.NativeLibrary;
import com.sun.jna.Pointer;

/**
 * Core JNA bindings for {@code libwayland-client}.
 * <p>
 * This loads the native Wayland client library and exposes the low-level
 * display/proxy functions needed to build Wayland protocol bindings.
 * Protocol-specific calls (e.g. {@code wl_compositor_create_surface}) are
 * not exported as standalone symbols by libwayland-client; they go through
 * {@link #wl_proxy_marshal_array_flags(Pointer, int, Pointer, int, int, Pointer)}.
 * <p>
 * Interface structure addresses (e.g. {@code wl_registry_interface}) are
 * obtained via {@link #nl} and {@link NativeLibrary#getGlobalVariableAddress(String)},
 * following the same pattern used by the macOS {@code CarbonExtra} backend.
 */
public interface WaylandLib extends Library {
    WaylandLib INSTANCE = Native.load("wayland-client", WaylandLib.class);

    /**
     * A handle to the loaded {@code libwayland-client} library, used to look up
     * exported data symbols such as {@code wl_registry_interface}. Note that
     * {@link NativeLibrary#getProcess()} does not find these because JNA loads
     * libraries with local symbol visibility on Linux.
     */
    NativeLibrary LIB = NativeLibrary.getInstance("wayland-client");

    // --- wl_display ---

    /**
     * Connects to a Wayland display.
     *
     * @param name display name, or {@code null} for the default
     * @return a {@code wl_display} proxy, or {@code null} on failure
     */
    Pointer wl_display_connect(String name);

    /**
     * Disconnects from a Wayland display.
     *
     * @param display the display proxy
     * @return 0 on success, -1 on error
     */
    int wl_display_disconnect(Pointer display);

    /**
     * Dispatches pending events on the display's default queue.
     *
     * @param display the display proxy
     * @return the number of events dispatched, or -1 on error
     */
    int wl_display_dispatch(Pointer display);

    /**
     * Dispatches pending events on a specific event queue.
     *
     * @param display the display proxy
     * @param queue the event queue
     * @return the number of events dispatched, or -1 on error
     */
    int wl_display_dispatch_queue(Pointer display, Pointer queue);

    /**
     * Flushes pending requests to the compositor.
     *
     * @param display the display proxy
     * @return the number of bytes written, or -1 on error (errno EAGAIN if full)
     */
    int wl_display_flush(Pointer display);

    /**
     * Roundtrip: sends an event and waits for the callback.
     *
     * @param display the display proxy
     * @return 0 on success, -1 on error
     */
    int wl_display_roundtrip(Pointer display);

    /**
     * Gets the file descriptor for the display's socket.
     *
     * @param display the display proxy
     * @return the file descriptor, or -1 on error
     */
    int wl_display_get_fd(Pointer display);

    // --- wl_proxy ---

    /**
     * Adds a listener to a proxy.
     *
     * @param proxy the proxy
     * @param implementation the listener implementation (array of function pointers)
     * @param data user data passed to listener callbacks
     * @return 0 on success, -1 on error
     */
    int wl_proxy_add_listener(Pointer proxy, Pointer implementation, Pointer data);

    /**
     * Gets the version of a proxy's interface.
     *
     * @param proxy the proxy
     * @return the interface version
     */
    int wl_proxy_get_version(Pointer proxy);

    /**
     * Destroys a proxy.
     *
     * @param proxy the proxy
     */
    void wl_proxy_destroy(Pointer proxy);

    /**
     * Gets user data associated with a proxy.
     *
     * @param proxy the proxy
     * @return the user data pointer
     */
    Pointer wl_proxy_get_user_data(Pointer proxy);

    /**
     * Sets user data associated with a proxy.
     *
     * @param proxy the proxy
     * @param data the user data pointer
     */
    void wl_proxy_set_user_data(Pointer proxy, Pointer data);

    /**
     * Marshals a method call with an array of arguments.
     * <p>
     * The {@code arguments} array must be non-null for constructor requests,
     * even when they take no input arguments: libwayland stores the newly
     * created proxy into the array slot corresponding to the {@code new_id}
     * argument.
     *
     * @param object the proxy object
     * @param opcode the method opcode
     * @param iface the new object's interface (for constructor calls), or {@code null}
     * @param version the interface version
     * @param flags marshal flags ({@code 0} or {@code WL_MARSHAL_FLAG_DESTROY})
     * @param arguments pointer to an array of pointer-sized argument values
     * @return the returned proxy (for constructors), or {@code null}
     */
    Pointer wl_proxy_marshal_array_flags(Pointer object, int opcode, Pointer iface,
                                         int version, int flags, Pointer arguments);

    /**
     * Marshals a constructor call with an array of arguments.
     * Note the native argument order: {@code (proxy, opcode, args, interface, version)}.
     *
     * @param object the proxy object
     * @param opcode the method opcode
     * @param arguments pointer to an array of pointer-sized argument values
     * @param iface the new object's interface
     * @param version the interface version
     * @return the returned proxy (for constructors), or {@code null}
     */
    Pointer wl_proxy_marshal_array_constructor_versioned(Pointer object, int opcode,
                                                         Pointer arguments, Pointer iface,
                                                         int version);

    /**
     * Looks up the address of a symbol in libwayland-client.
     * Used to obtain the address of interface structures such as
     * {@code wl_registry_interface} for constructor calls.
     *
     * @param name the symbol name (e.g. {@code wl_registry_interface})
     * @return the symbol address, or {@code null} if not found
     */
    static Pointer symbol(String name) {
        try {
            return LIB.getGlobalVariableAddress(name);
        } catch (Throwable t) {
            // Some interface symbols (e.g. xdg_wm_base_interface) are generated
            // by wayland-scanner into client binaries and are not exported by
            // libwayland-client itself. Return null so callers can skip them.
            return null;
        }
    }
}
