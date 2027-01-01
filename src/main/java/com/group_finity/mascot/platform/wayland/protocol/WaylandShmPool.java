package com.group_finity.mascot.platform.wayland.protocol;

import com.group_finity.mascot.platform.wayland.jna.WaylandCaller;
import com.group_finity.mascot.platform.wayland.jna.WaylandLib;
import com.sun.jna.Pointer;

/**
 * JNA wrapper for the {@code wl_shm_pool} Wayland interface.
 * <p>
 * Creates {@code wl_buffer} objects from shared memory.
 */
public class WaylandShmPool implements AutoCloseable {
    private final WaylandLib lib;
    private final WaylandCaller caller;
    private final Pointer pool;

    public WaylandShmPool(WaylandLib lib, WaylandCaller caller, Pointer pool) {
        this.lib = lib;
        this.caller = caller;
        this.pool = pool;
    }

    /**
     * Creates a new buffer from this pool.
     *
     * @param offset  offset into the pool, in bytes
     * @param width   buffer width in pixels
     * @param height  buffer height in pixels
     * @param stride  stride (bytes per row)
     * @param format  pixel format (e.g. {@link WaylandConstants#WL_SHM_FORMAT_ARGB8888})
     * @return the new buffer proxy
     */
    public Pointer createBuffer(int offset, int width, int height, int stride, int format) {
        Pointer bufferIface = WaylandLib.symbol("wl_buffer_interface");
        return caller.call(pool,
                WaylandConstants.WL_SHM_POOL_CREATE_BUFFER,
                bufferIface,
                lib.wl_proxy_get_version(pool),
                null, offset, width, height, stride, format);
    }

    /**
     * Destroys the shm pool proxy.
     */
    public void destroy() {
        caller.callWithFlags(pool,
                WaylandConstants.WL_SHM_POOL_DESTROY,
                null,
                lib.wl_proxy_get_version(pool),
                WaylandConstants.WL_MARSHAL_FLAG_DESTROY);
    }

    @Override
    public void close() {
        destroy();
    }

    public Pointer getProxy() {
        return pool;
    }
}
