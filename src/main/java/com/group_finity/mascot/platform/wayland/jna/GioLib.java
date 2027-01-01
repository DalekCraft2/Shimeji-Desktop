package com.group_finity.mascot.platform.wayland.jna;

import com.sun.jna.Callback;
import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.NativeLong;
import com.sun.jna.Pointer;
import com.sun.jna.ptr.PointerByReference;

import java.util.Collections;

/**
 * Minimal JNA bindings for GIO ({@code libgio-2.0}), used for session D-Bus
 * calls and signal subscriptions.
 * <p>
 * Only the functions needed by {@linkplain com.group_finity.mascot.platform.wayland.gnome.GnomeSessionBus
 * GnomeSessionBus} are declared.
 */
public interface GioLib extends Library {
    GioLib INSTANCE = Native.load("gio-2.0", GioLib.class, Collections.singletonMap(
            Library.OPTION_STRING_ENCODING, "UTF-8"));

    int G_BUS_TYPE_STARTER = -1;
    int G_BUS_TYPE_NONE = 0;
    int G_BUS_TYPE_SYSTEM = 1;
    int G_BUS_TYPE_SESSION = 2;
    int G_DBUS_CALL_FLAGS_NONE = 0;
    int G_DBUS_SIGNAL_FLAGS_NONE = 0;

    interface Signal extends Callback {
        void invoke(Pointer connection, String sender, String path, String iface,
                    String signal, Pointer parameters, Pointer data);
    }

    Pointer g_bus_get_sync(int busType, Pointer cancellable, PointerByReference error);

    Pointer g_dbus_connection_call_sync(Pointer connection, String bus, String path, String iface,
            String method, Pointer parameters, Pointer replyType, int flags, int timeout,
            Pointer cancellable, PointerByReference error);

    int g_dbus_connection_signal_subscribe(Pointer connection, String sender, String iface,
            String signal, String path, String firstArgument, int flags, Signal callback,
            Pointer data, Pointer destroy);

    void g_dbus_connection_signal_unsubscribe(Pointer connection, int subscriptionId);

    void g_object_unref(Pointer value);
}
