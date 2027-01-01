package com.group_finity.mascot.platform.wayland.protocol;

import com.group_finity.mascot.platform.wayland.jna.WaylandLib;
import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.Structure;

import java.util.ArrayList;
import java.util.List;

/**
 * Hand-built native {@code struct wl_interface} definitions for the
 * {@code xdg_shell} protocol from {@code xdg-shell.xml}.
 * <p>
 * Unlike the core {@code wl_*_interface} symbols, the xdg-shell interface
 * structures are not exported by {@code libwayland-client}; they are normally
 * generated into each client binary by {@code wayland-scanner}. Since this
 * port talks to libwayland directly via JNA, the structs are constructed here
 * in native memory with the same names, versions, method signatures, and type
 * arrays as the generated C protocol code.
 * <p>
 * Only the interfaces and messages used by Shimeji are described:
 * {@code xdg_wm_base} (version 1), {@code xdg_surface} (version 6), and
 * {@code xdg_toplevel} (version 6).
 */
public final class XdgShellInterfaces {

    private XdgShellInterfaces() {
    }

    /** Keeps all native memory alive for the lifetime of the process. */
    private static final List<Object> KEEPALIVE = new ArrayList<>();

    /** Native {@code struct wl_message}. */
    @Structure.FieldOrder({"name", "signature", "types"})
    public static class WlMessage extends Structure {
        public Pointer name;
        public Pointer signature;
        public Pointer types;

        public WlMessage() {
        }

        public WlMessage(Pointer p) {
            super(p);
        }
    }

    /** Native {@code struct wl_interface}. */
    @Structure.FieldOrder({"name", "version", "methodCount", "methods", "eventCount", "events"})
    public static class WlInterface extends Structure {
        public Pointer name;
        public int version;
        public int methodCount;
        public Pointer methods;
        public int eventCount;
        public Pointer events;
    }

    private static final class Msg {
        final String name;
        final String signature;
        final Pointer[] types;

        Msg(String name, String signature, Pointer... types) {
            this.name = name;
            this.signature = signature;
            this.types = types;
        }
    }

    /** {@code xdg_wm_base_interface} (version 1). */
    public static final Pointer XDG_WM_BASE;

    /** {@code xdg_surface_interface} (version 6). */
    public static final Pointer XDG_SURFACE;

    /** {@code xdg_toplevel_interface} (version 6). */
    public static final Pointer XDG_TOPLEVEL;

    static {
        Pointer wlSurface = require(WaylandLib.symbol("wl_surface_interface"));

        // xdg_wm_base
        Msg[] wmBaseRequests = {
                new Msg("destroy", ""),
                new Msg("create_positioner", "n"),
                new Msg("get_xdg_surface", "no", wlSurface),
                new Msg("pong", "u"),
        };
        Msg[] wmBaseEvents = {
                new Msg("ping", "u", (Pointer) null),
        };
        XDG_WM_BASE = buildInterface("xdg_wm_base", 1,
                wmBaseRequests, wmBaseEvents);

        // xdg_surface
        Msg[] surfaceRequests = {
                new Msg("destroy", ""),
                new Msg("get_toplevel", "n"),
                new Msg("get_popup", "noo", wlSurface, (Pointer) null),
                new Msg("set_window_geometry", "iiii",
                        (Pointer) null, (Pointer) null, (Pointer) null, (Pointer) null),
                new Msg("ack_configure", "u"),
        };
        Msg[] surfaceEvents = {
                new Msg("configure", "uu",
                        (Pointer) null, (Pointer) null),
        };
        XDG_SURFACE = buildInterface("xdg_surface", 6,
                surfaceRequests, surfaceEvents);

        // xdg_toplevel
        Msg[] toplevelRequests = {
                new Msg("destroy", ""),
                new Msg("set_parent", "o", (Pointer) null),
                new Msg("set_title", "s", (Pointer) null),
                new Msg("set_app_id", "s", (Pointer) null),
                new Msg("show_window_menu", "ouii",
                        (Pointer) null, (Pointer) null, (Pointer) null, (Pointer) null),
                new Msg("move", "ou", (Pointer) null, (Pointer) null),
                new Msg("resize", "ouuuu",
                        (Pointer) null, (Pointer) null, (Pointer) null, (Pointer) null),
                new Msg("set_max_size", "uu", (Pointer) null, (Pointer) null),
                new Msg("set_min_size", "uu", (Pointer) null, (Pointer) null),
                new Msg("set_maximized", ""),
                new Msg("unset_maximized", ""),
                new Msg("set_fullscreen", "o", (Pointer) null),
                new Msg("unset_fullscreen", ""),
                new Msg("set_activation_token", "s", (Pointer) null),
                new Msg("set_minimized", ""),
        };
        Msg[] toplevelEvents = {
                new Msg("configure", "uu",
                        (Pointer) null, (Pointer) null),
                new Msg("close", ""),
        };
        XDG_TOPLEVEL = buildInterface("xdg_toplevel", 6,
                toplevelRequests, toplevelEvents);
    }

    private static Pointer require(Pointer p) {
        if (p == null) {
            throw new IllegalStateException("required Wayland interface symbol not found");
        }
        return p;
    }

    private static Pointer cstring(String s) {
        byte[] bytes = Native.toByteArray(s, "UTF-8");
        Memory mem = new Memory(bytes.length + 1L);
        mem.write(0, bytes, 0, bytes.length);
        mem.setByte(bytes.length, (byte) 0);
        KEEPALIVE.add(mem);
        return mem;
    }

    private static Pointer buildMessages(Msg[] messages) {
        if (messages == null || messages.length == 0) {
            return null;
        }

        int messageSize = new WlMessage().size();
        Memory array = new Memory((long) messages.length * messageSize);
        array.clear();
        KEEPALIVE.add(array);

        for (int i = 0; i < messages.length; i++) {
            Msg m = messages[i];
            WlMessage wm = new WlMessage(array.share((long) i * messageSize));
            wm.name = cstring(m.name);
            wm.signature = cstring(m.signature);

            if (m.types != null && m.types.length > 0) {
                Memory typesMem = new Memory((long) m.types.length * Native.POINTER_SIZE);
                typesMem.clear();
                for (int j = 0; j < m.types.length; j++) {
                    typesMem.setPointer((long) j * Native.POINTER_SIZE, m.types[j]);
                }
                KEEPALIVE.add(typesMem);
                wm.types = typesMem;
            } else {
                wm.types = null;
            }

            wm.write();
        }

        return array;
    }

    private static Pointer buildInterface(String name, int version, Msg[] methods, Msg[] events) {
        WlInterface iface = new WlInterface();
        iface.name = cstring(name);
        iface.version = version;
        iface.methodCount = methods.length;
        iface.methods = buildMessages(methods);
        iface.eventCount = events == null ? 0 : events.length;
        iface.events = buildMessages(events);
        iface.write();
        KEEPALIVE.add(iface);
        return iface.getPointer();
    }
}
