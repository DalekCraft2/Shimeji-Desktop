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
 * {@code xdg_wm_base} (version 6), {@code xdg_surface} (version 6), and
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

    /** {@code xdg_wm_base_interface} (version 6). */
    public static final Pointer XDG_WM_BASE;

    /** {@code xdg_surface_interface} (version 6). */
    public static final Pointer XDG_SURFACE;

    /** {@code xdg_toplevel_interface} (version 6). */
    public static final Pointer XDG_TOPLEVEL;

    static {
        Pointer wlSurface = require(WaylandLib.symbol("wl_surface_interface"));
        Pointer wlSeat = require(WaylandLib.symbol("wl_seat_interface"));
        Pointer wlOutput = require(WaylandLib.symbol("wl_output_interface"));

        // Allocate the interface structs first so that messages can refer to
        // interfaces that are declared later (including self-references).
        WlInterface wmBase = new WlInterface();
        WlInterface surface = new WlInterface();
        WlInterface toplevel = new WlInterface();
        WlInterface positioner = new WlInterface();
        WlInterface popup = new WlInterface();
        KEEPALIVE.add(wmBase);
        KEEPALIVE.add(surface);
        KEEPALIVE.add(toplevel);
        KEEPALIVE.add(positioner);
        KEEPALIVE.add(popup);

        Pointer wmBasePtr = wmBase.getPointer();
        Pointer surfacePtr = surface.getPointer();
        Pointer toplevelPtr = toplevel.getPointer();
        Pointer positionerPtr = positioner.getPointer();
        Pointer popupPtr = popup.getPointer();

        // Placeholder interfaces referenced only by unused request types.
        writeInterface(positioner, "xdg_positioner", 6, new Msg[0], new Msg[0]);
        writeInterface(popup, "xdg_popup", 6, new Msg[0], new Msg[0]);

        // xdg_wm_base (version 6)
        Msg[] wmBaseRequests = {
                new Msg("destroy", ""),
                new Msg("create_positioner", "n", positionerPtr),
                new Msg("get_xdg_surface", "no", surfacePtr, wlSurface),
                new Msg("pong", "u", (Pointer) null),
        };
        Msg[] wmBaseEvents = {
                new Msg("ping", "u", (Pointer) null),
        };
        writeInterface(wmBase, "xdg_wm_base", 6, wmBaseRequests, wmBaseEvents);

        // xdg_surface (version 6)
        Msg[] surfaceRequests = {
                new Msg("destroy", ""),
                new Msg("get_toplevel", "n", toplevelPtr),
                new Msg("get_popup", "n?oo", popupPtr, surfacePtr, positionerPtr),
                new Msg("set_window_geometry", "iiii",
                        (Pointer) null, (Pointer) null, (Pointer) null, (Pointer) null),
                new Msg("ack_configure", "u", (Pointer) null),
        };
        Msg[] surfaceEvents = {
                new Msg("configure", "u", (Pointer) null),
        };
        writeInterface(surface, "xdg_surface", 6, surfaceRequests, surfaceEvents);

        // xdg_toplevel (version 6)
        Msg[] toplevelRequests = {
                new Msg("destroy", ""),
                new Msg("set_parent", "?o", toplevelPtr),
                new Msg("set_title", "s", (Pointer) null),
                new Msg("set_app_id", "s", (Pointer) null),
                new Msg("show_window_menu", "ouii",
                        wlSeat, (Pointer) null, (Pointer) null, (Pointer) null),
                new Msg("move", "ou",
                        wlSeat, (Pointer) null),
                new Msg("resize", "ouu",
                        wlSeat, (Pointer) null, (Pointer) null),
                new Msg("set_max_size", "ii", (Pointer) null, (Pointer) null),
                new Msg("set_min_size", "ii", (Pointer) null, (Pointer) null),
                new Msg("set_maximized", ""),
                new Msg("unset_maximized", ""),
                new Msg("set_fullscreen", "?o", wlOutput),
                new Msg("unset_fullscreen", ""),
                new Msg("set_minimized", ""),
        };
        Msg[] toplevelEvents = {
                new Msg("configure", "iia",
                        (Pointer) null, (Pointer) null, (Pointer) null),
                new Msg("close", ""),
                new Msg("configure_bounds", "ii", (Pointer) null, (Pointer) null),
                new Msg("wm_capabilities", "a", (Pointer) null),
        };
        writeInterface(toplevel, "xdg_toplevel", 6, toplevelRequests, toplevelEvents);

        XDG_WM_BASE = wmBasePtr;
        XDG_SURFACE = surfacePtr;
        XDG_TOPLEVEL = toplevelPtr;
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

    private static void writeInterface(WlInterface iface, String name, int version,
                                       Msg[] methods, Msg[] events) {
        iface.name = cstring(name);
        iface.version = version;
        iface.methodCount = methods == null ? 0 : methods.length;
        iface.methods = buildMessages(methods);
        iface.eventCount = events == null ? 0 : events.length;
        iface.events = buildMessages(events);
        iface.write();
    }
}
