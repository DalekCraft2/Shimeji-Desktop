package com.group_finity.mascot.platform.wayland.protocol;

import com.group_finity.mascot.platform.wayland.jna.WaylandCaller;
import com.group_finity.mascot.platform.wayland.jna.WaylandLib;
import com.sun.jna.Pointer;

/**
 * JNA wrapper for the {@code wl_shm} Wayland interface.
 * <p>
 * Creates shared-memory pools for allocating buffer memory.
 */
public class WaylandShm {
    private final WaylandLib lib;
    private final WaylandCaller caller;
    private final Pointer shm;

    public WaylandShm(WaylandLib lib, WaylandCaller caller, Pointer shm) {
        this.lib = lib;
        this.caller = caller;
        this.shm = shm;
    }

    /**
     * Creates a new shared-memory pool.
     *
     * @param fd   a file descriptor (e.g. from {@code memfd_create}) backing the pool
     * @param size the pool size in bytes
     * @return the new shm pool proxy
     */
    public Pointer createPool(int fd, long size) {
        Pointer poolIface = WaylandLib.symbol("wl_shm_pool_interface");
        return caller.call(shm,
                WaylandConstants.WL_SHM_CREATE_POOL,
                poolIface,
                lib.wl_proxy_get_version(shm),
                null, fd, (int) size);
    }

    /**
     * Destroys a shared-memory pool.
     *
     * @param pool the pool proxy to destroy
     */
    public void destroyPool(Pointer pool) {
        lib.wl_proxy_destroy(pool);
    }

    /**
     * Destroys the shm proxy.
     */
    public void destroy() {
        lib.wl_proxy_destroy(shm);
    }

    public Pointer getProxy() {
        return shm;
    }
}
