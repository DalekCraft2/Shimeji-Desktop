package com.group_finity.mascot.platform.wayland.protocol;

import com.group_finity.mascot.platform.wayland.jna.WaylandCaller;
import com.group_finity.mascot.platform.wayland.jna.WaylandLib;
import com.sun.jna.Pointer;

/**
 * JNA wrapper for the {@code wl_registry} Wayland interface.
 * <p>
 * Used to discover and bind to global objects advertised by the compositor
 * (compositor, shm, layer shell, subcompositor, outputs, etc.).
 */
public class WaylandRegistry {
    private final WaylandLib lib;
    private final WaylandCaller caller;
    private final Pointer registry;

    public WaylandRegistry(WaylandLib lib, WaylandCaller caller, Pointer registry) {
        this.lib = lib;
        this.caller = caller;
        this.registry = registry;
    }

    /**
     * Binds to a global object advertised by the registry.
     *
     * @param name    the global name from a {@code wl_registry.global} event
     * @param iface   the interface structure address (e.g. {@code wl_compositor_interface})
     * @param version the interface version to bind
     * @return the bound proxy object
     */
    public Pointer bind(int name, Pointer iface, String interfaceName, int version) {
        return caller.call(registry,
                WaylandConstants.WL_REGISTRY_BIND,
                iface,
                version,
                name, interfaceName, version, null);
    }

    /**
     * Destroys the registry proxy.
     */
    public void destroy() {
        lib.wl_proxy_destroy(registry);
    }

    public Pointer getProxy() {
        return registry;
    }
}
