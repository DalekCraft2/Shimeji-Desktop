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
 * {@code zxdg_output_manager_v1} / {@code zxdg_output_v1} protocol from
 * {@code xdg-output-unstable-v1}.
 * <p>
 * These interfaces describe outputs in the compositor's logical coordinate
 * space, including fractional scaling where {@code wl_output.mode} and
 * {@code wl_output.scale} do not give the logical size directly.
 */
public final class XdgOutputInterfaces {

    private XdgOutputInterfaces() {
    }

    /** Maximum supported version of {@code zxdg_output_manager_v1} / {@code zxdg_output_v1}. */
    public static final int MAX_VERSION = 3;

    public static final int GET_XDG_OUTPUT = 1;

    /** Keeps all native memory alive for the lifetime of the process. */
    private static final List<Object> KEEPALIVE = new ArrayList<>();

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

    /** {@code zxdg_output_manager_v1_interface} */
    public static final Pointer MANAGER;

    /** {@code zxdg_output_v1_interface} */
    public static final Pointer OUTPUT;

    static {
        Pointer wlOutput = WaylandLib.symbol("wl_output_interface");
        if (wlOutput == null) {
            throw new IllegalStateException("required Wayland interface symbol not found: wl_output_interface");
        }

        // zxdg_output_manager_v1
        Msg[] managerRequests = {
                new Msg("destroy", ""),
                new Msg("get_xdg_output", "no", null, wlOutput),
        };
        MANAGER = buildInterface("zxdg_output_manager_v1", MAX_VERSION,
                managerRequests, new Msg[0]);

        // zxdg_output_v1
        Msg[] outputRequests = {
                new Msg("destroy", ""),
        };
        Msg[] outputEvents = {
                new Msg("logical_position", "ii", (Pointer) null, (Pointer) null),
                new Msg("logical_size", "ii", (Pointer) null, (Pointer) null),
                new Msg("done", ""),
                new Msg("name", "2s", (Pointer) null),
                new Msg("description", "2s", (Pointer) null),
        };
        OUTPUT = buildInterface("zxdg_output_v1", MAX_VERSION,
                outputRequests, outputEvents);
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
