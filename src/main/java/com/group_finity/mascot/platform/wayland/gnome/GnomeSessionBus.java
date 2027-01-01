package com.group_finity.mascot.platform.wayland.gnome;

import com.group_finity.mascot.platform.wayland.jna.GioLib;
import com.group_finity.mascot.platform.wayland.jna.GLibLib;
import com.sun.jna.NativeLong;
import com.sun.jna.Pointer;
import com.sun.jna.ptr.PointerByReference;

import java.util.ArrayList;
import java.util.List;

/**
 * A narrow GIO session D-Bus client used by the GNOME Shell integration.
 * <p>
 * Provides synchronous method calls, signal subscriptions, name-owner
 * watching, and GVariant reading. This is a standalone replacement for
 * NeuroPet's {@code com.group_finity.mascot.linux.SessionBus} that does not
 * depend on GTK.
 */
public final class GnomeSessionBus implements AutoCloseable {
    private static final String BUS = "org.freedesktop.DBus";
    private static final String BUS_PATH = "/org/freedesktop/DBus";

    private static final GioLib gio = GioLib.INSTANCE;
    private static final GLibLib glib = GLibLib.INSTANCE;

    private final Pointer connection;
    private final List<Subscription> subscriptions = new ArrayList<>();

    private GnomeSessionBus() {
        PointerByReference error = new PointerByReference();
        connection = gio.g_bus_get_sync(GioLib.G_BUS_TYPE_SESSION, null, error);
        if (connection == null) {
            throw new IllegalStateException("Session D-Bus is unavailable: " + glibText(error));
        }
    }

    /**
     * Opens a connection to the session D-Bus.
     *
     * @return a new session bus connection
     * @throws IllegalStateException if the session bus is unavailable
     */
    public static GnomeSessionBus connect() {
        // Force GLib initialization before calling g_bus_get_sync. Calling
        // g_bus_get_sync before GLib is fully initialized (e.g. during Java
        // static class initialization) causes a GLib assertion failure.
        try {
            glib.g_get_user_name();
        } catch (Throwable ignored) {
        }
        return new GnomeSessionBus();
    }

    /**
     * Calls a D-Bus method synchronously and parses the reply arguments from a
     * compact signature string (e.g. {@code "(siiii)"}).
     *
     * @param service      the D-Bus service name
     * @param path         the object path
     * @param iface        the interface name
     * @param method       the method name
     * @param arguments    a compact variant signature string, or {@code null}
     * @param timeoutMs    call timeout in milliseconds
     * @return a variant reader for the reply, or {@code null} if no reply
     * @throws IllegalStateException if the call fails
     */
    public Variant call(String service, String path, String iface, String method,
                        String arguments, int timeoutMs) {
        PointerByReference error = new PointerByReference();
        Variant parameters = arguments == null ? null : Variant.parse(arguments);
        Pointer result = gio.g_dbus_connection_call_sync(connection, service, path, iface, method,
                parameters == null ? null : parameters.value, null,
                GioLib.G_DBUS_CALL_FLAGS_NONE, timeoutMs, null, error);
        if (result == null) {
            throw new IllegalStateException(iface + "." + method + ": " + glibText(error));
        }
        return new Variant(result);
    }

    private static String glibText(PointerByReference slot) {
        Pointer error = slot.getValue();
        if (error == null) {
            return "unknown error";
        }
        try {
            return GLibLib.text(error.getPointer(8));
        } finally {
            glib.g_error_free(error);
        }
    }

    /**
     * Gets the owner of a D-Bus name, or {@code null} if no one owns it.
     *
     * @param name the bus name
     * @return the owner, or {@code null}
     */
    public String owner(String name) {
        try (Variant result = call(BUS, BUS_PATH, BUS, "GetNameOwner",
                "(" + quote(name) + ",)", 2000)) {
            return result.stringAt(0);
        }
    }

    /**
     * Subscribes to a D-Bus signal.
     *
     * @param sender       the sender name, or {@code null} for any
     * @param iface        the interface name, or {@code null} for any
     * @param signal       the signal name, or {@code null} for any
     * @param path         the object path, or {@code null} for any
     * @param firstArgument the first argument filter, or {@code null}
     * @param callback     the signal callback
     */
    public void subscribe(String sender, String iface, String signal, String path,
                          String firstArgument, GioLib.Signal callback) {
        int id = gio.g_dbus_connection_signal_subscribe(connection, sender, iface, signal, path,
                firstArgument, GioLib.G_DBUS_SIGNAL_FLAGS_NONE, callback, null, null);
        subscriptions.add(new Subscription(id, callback));
    }

    /**
     * Watches a name's owner and runs {@code lost} when ownership changes.
     *
     * @param name the bus name to watch
     * @param lost   the callback invoked when the name loses its owner
     */
    public void watchOwner(String name, Runnable lost) {
        subscribe(BUS, BUS, "NameOwnerChanged", BUS_PATH, name,
                (GioLib.Signal) (conn, sender, path, iface, sig, args, data) -> {
                    try (Variant old = new Variant(glib.g_variant_get_child_value(args, new NativeLong(1)));
                         Variant current = new Variant(glib.g_variant_get_child_value(args, new NativeLong(2)))) {
                        if (old.string().equals(current.string())) {
                            return;
                        }
                        lost.run();
                    }
                });
    }

    @Override
    public void close() {
        for (Subscription sub : subscriptions) {
            gio.g_dbus_connection_signal_unsubscribe(connection, sub.id);
        }
        subscriptions.clear();
        if (connection != null) {
            gio.g_object_unref(connection);
        }
    }

    private static final class Subscription {
        final int id;
        final GioLib.Signal callback;

        Subscription(int id, GioLib.Signal callback) {
            this.id = id;
            this.callback = callback;
        }
    }

    /**
     * A GVariant value read from a D-Bus reply.
     */
    public static final class Variant implements AutoCloseable {
        private final Pointer value;

        private Variant(Pointer value) {
            this.value = value;
        }

        static Variant parse(String text) {
            PointerByReference error = new PointerByReference();
            Pointer parsed = glib.g_variant_parse(null, text, null, null, error);
            if (parsed == null) {
                throw new IllegalStateException("Invalid D-Bus arguments: " + glibText(error));
            }
            return new Variant(parsed);
        }

        public Variant child(int index) {
            return new Variant(glib.g_variant_get_child_value(value, new NativeLong(index)));
        }

        public String string() {
            return GLibLib.text(glib.g_variant_get_string(value, null));
        }

        public int intAt(int index) {
            try (Variant child = child(index)) {
                return child.integer();
            }
        }

        public int integer() {
            return glib.g_variant_get_int32(value);
        }

        public String stringAt(int index) {
            try (Variant child = child(index)) {
                return child.string();
            }
        }

        public static Variant child(Pointer tuple, int index) {
            return new Variant(glib.g_variant_get_child_value(tuple, new NativeLong(index)));
        }

        @Override
        public void close() {
            glib.g_variant_unref(value);
        }
    }

    /**
     * Quotes a string for use in a D-Bus variant signature.
     */
    public static String quote(String value) {
        StringBuilder sb = new StringBuilder();
        sb.append('\'');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '\'': sb.append("\\'"); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default: sb.append(c); break;
            }
        }
        sb.append('\'');
        return sb.toString();
    }
}
