package com.group_finity.mascot.platform.wayland;

import com.group_finity.mascot.platform.wayland.jna.WaylandCaller;
import com.group_finity.mascot.platform.wayland.jna.WaylandLib;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.sun.jna.Callback;
import com.sun.jna.CallbackReference;
import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Listens for {@code wl_registry.global} events to discover Wayland globals
 * (compositor, shm, layer shell, etc.) and their names/versions.
 */
public class WaylandRegistryListener {
    private static final Logger log = LoggerFactory.getLogger(WaylandRegistryListener.class);

    final WaylandLib lib;
    final WaylandCaller caller;
    final Pointer registry;
    private final Map<Integer, Global> globals = new LinkedHashMap<>();

    /** Typed JNA callbacks; kept strongly referenced so their native trampolines stay valid. */
    private GlobalCallback globalCallback;
    private GlobalRemoveCallback globalRemoveCallback;
    private Memory listenerMemory;

    /**
     * Native {@code wl_registry.global} callback.
     */
    public interface GlobalCallback extends Callback {
        void global(Pointer data, Pointer registry, int name, Pointer iface, int version);
    }

    /**
     * Native {@code wl_registry.global_remove} callback.
     */
    public interface GlobalRemoveCallback extends Callback {
        void globalRemove(Pointer data, Pointer registry, int name);
    }

    /**
     * A discovered Wayland global.
     */
    public static class Global {
        public final int name;
        public final String interfaceName;
        public final int version;

        public Global(int name, String interfaceName, int version) {
            this.name = name;
            this.interfaceName = interfaceName;
            this.version = version;
        }

        @Override
        public String toString() {
            return interfaceName + "@" + version + " (name=" + name + ")";
        }
    }

    /**
     * Creates a listener for the registry.
     *
     * @param lib      the Wayland JNA library
     * @param caller   the Wayland protocol caller
     * @param registry the registry proxy
     */
    public WaylandRegistryListener(WaylandLib lib, WaylandCaller caller, Pointer registry) {
        this.lib = lib;
        this.caller = caller;
        this.registry = registry;
    }

    /**
     * Starts listening for global events. Must be called before {@link #roundtrip(Pointer)}.
     */
    public void start() {
        globalCallback = new GlobalCallback() {
            @Override
            public void global(Pointer data, Pointer registry, int name, Pointer iface, int version) {
                if (iface == null) {
                    return;
                }
                String interfaceName = iface.getString(0, "UTF-8");
                globals.put(name, new Global(name, interfaceName, version));
            }
        };
        globalRemoveCallback = new GlobalRemoveCallback() {
            @Override
            public void globalRemove(Pointer data, Pointer registry, int name) {
                globals.remove(name);
            }
        };

        Pointer globalPtr = CallbackReference.getFunctionPointer(globalCallback);
        Pointer removePtr = CallbackReference.getFunctionPointer(globalRemoveCallback);

        listenerMemory = new Memory(2L * Native.POINTER_SIZE);
        listenerMemory.setPointer(0, globalPtr);
        listenerMemory.setPointer(Native.POINTER_SIZE, removePtr);

        int addResult = lib.wl_proxy_add_listener(registry, listenerMemory, null);
        if (addResult != 0) {
            throw new IllegalStateException(
                    "wl_proxy_add_listener failed for wl_registry (result=" + addResult + ")");
        }
    }

    /**
     * Dispatches pending events to receive global announcements.
     *
     * @param display the Wayland display
     * @return 0 on success, -1 on error
     */
    public int roundtrip(Pointer display) {
        return lib.wl_display_roundtrip(display);
    }

    /**
     * Gets the discovered global for the specified interface name.
     *
     * @param interfaceName the Wayland interface name (e.g. "wl_compositor")
     * @return the global, or {@code null} if not found
     */
    public Global getGlobal(String interfaceName) {
        for (Global global : globals.values()) {
            if (global.interfaceName.equals(interfaceName)) {
                return global;
            }
        }
        return null;
    }

    /**
     * Gets all discovered globals for the specified interface name, in the
     * order they were advertised by the compositor.
     *
     * @param interfaceName the Wayland interface name (e.g. "wl_output")
     * @return all matching globals (possibly empty)
     */
    public List<Global> getGlobals(String interfaceName) {
        List<Global> result = new ArrayList<>();
        for (Global global : globals.values()) {
            if (global.interfaceName.equals(interfaceName)) {
                result.add(global);
            }
        }
        return result;
    }

    /**
     * Stops listening and cleans up.
     */
    public void stop() {
        if (listenerMemory != null) {
            listenerMemory.clear();
        }
        // Keep callback references alive until the proxy is destroyed by the
        // caller; clearing the fields is safe afterwards.
        globalCallback = null;
        globalRemoveCallback = null;
    }
}
