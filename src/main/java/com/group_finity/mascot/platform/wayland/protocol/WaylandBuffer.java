package com.group_finity.mascot.platform.wayland.protocol;

import com.group_finity.mascot.platform.wayland.jna.WaylandCaller;
import com.group_finity.mascot.platform.wayland.jna.WaylandLib;
import com.group_finity.mascot.platform.wayland.jna.WaylandLibc;
import com.sun.jna.Callback;
import com.sun.jna.CallbackReference;
import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.NativeLong;
import com.sun.jna.Pointer;

/**
 * A Wayland {@code wl_buffer} backed by shared memory.
 * <p>
 * Creates an anonymous file via {@code memfd_create}, maps it into memory,
 * creates a {@code wl_shm_pool} and a {@code wl_buffer} from it, and provides
 * direct write access to the pixel buffer. A release listener tracks when the
 * compositor is done with the buffer so it can be safely reused.
 */
public class WaylandBuffer implements AutoCloseable {
    private static final int MFD_CLOEXEC = 1;
    private static final int PROT_READ = 1;
    private static final int PROT_WRITE = 2;
    private static final int MAP_SHARED = 1;

    /** Wayland ARGB8888 pixel format. */
    private static final int FORMAT_ARGB8888 = WaylandConstants.WL_SHM_FORMAT_ARGB8888;

    private final WaylandLib lib;
    private final WaylandLibc libc;
    private final WaylandCaller caller;
    private final int width;
    private final int height;
    private final int stride;
    private final long size;
    private final int fd;
    private final Pointer pixels;
    private final Pointer wlBuffer;

    /** Set to {@code true} when the compositor has released the buffer. */
    private volatile boolean released = true;

    /** Native {@code wl_buffer.release} callback. */
    public interface ReleaseCallback extends Callback {
        void release(Pointer data, Pointer buffer);
    }

    /** Keeps the release callback alive so its native trampoline stays valid. */
    private ReleaseCallback releaseCallback;
    /** Keeps the listener memory alive. */
    private Memory listenerMemory;

    /**
     * Creates a new shared-memory buffer.
     *
     * @param lib    the Wayland JNA library
     * @param libc   the C library JNA bindings
     * @param caller the Wayland protocol caller
     * @param shm    the {@code wl_shm} global
     * @param width  buffer width in pixels
     * @param height buffer height in pixels
     */
    public WaylandBuffer(WaylandLib lib, WaylandLibc libc, WaylandCaller caller, WaylandShm shm, int width, int height) {
        this.lib = lib;
        this.libc = libc;
        this.caller = caller;
        this.width = width;
        this.height = height;
        this.stride = width * 4; // ARGB8888: 4 bytes per pixel
        this.size = (long) stride * height;

        // Create an anonymous memory file
        this.fd = libc.memfd_create("shimeji-sprite", MFD_CLOEXEC);
        if (fd < 0) {
            throw new IllegalStateException("memfd_create failed");
        }

        // Size the file
        if (libc.ftruncate(fd, new NativeLong(size)) != 0) {
            libc.close(fd);
            throw new IllegalStateException("ftruncate failed");
        }

        // Map the file into memory
        this.pixels = libc.mmap(null, new NativeLong(size), PROT_READ | PROT_WRITE, MAP_SHARED, fd, new NativeLong(0));
        long addr = Pointer.nativeValue(pixels);
        if (pixels == null || addr == -1L || addr == 0xffffffffL) {
            libc.close(fd);
            throw new IllegalStateException("mmap failed");
        }

        // Create a shm pool from the file descriptor
        Pointer pool = shm.createPool(fd, size);
        if (pool == null) {
            libc.munmap(pixels, new NativeLong(size));
            libc.close(fd);
            throw new IllegalStateException("wl_shm_pool creation failed");
        }

        // Create a wl_buffer from the pool, then destroy the pool
        WaylandShmPool poolWrapper = new WaylandShmPool(lib, caller, pool);
        Pointer buffer = poolWrapper.createBuffer(0, width, height, stride, FORMAT_ARGB8888);
        poolWrapper.destroy(); // This is the resource release point

        if (buffer == null) {
            libc.munmap(pixels, new NativeLong(size));
            libc.close(fd);
            throw new IllegalStateException("wl_buffer creation failed");
        }

        this.wlBuffer = buffer;

        // Register a release listener so we know when the compositor is done
        addReleaseListener();
    }

    /**
     * Writes ARGB pixels from a {@link java.awt.image.BufferedImage} into the
     * shared-memory buffer.
     *
     * @param image the source image; must match this buffer's dimensions
     */
    public void writeImage(java.awt.image.BufferedImage image) {
        if (image.getWidth() != width || image.getHeight() != height) {
            throw new IllegalArgumentException(
                    "Image dimensions " + image.getWidth() + "x" + image.getHeight()
                            + " do not match buffer " + width + "x" + height);
        }

        int[] rgb = new int[width * height];
        image.getRGB(0, 0, width, height, rgb, 0, width);

        // Java's getRGB returns 0xAARRGGBB on little-endian systems, which
        // matches Wayland's ARGB8888 fourcc layout.
        for (int i = 0; i < rgb.length; i++) {
            pixels.setInt(i * 4, rgb[i]);
        }
    }

    /**
     * Returns the underlying {@code wl_buffer} proxy.
     *
     * @return the buffer proxy
     */
    public Pointer getWlBuffer() {
        return wlBuffer;
    }

    /**
     * Returns the mapped pixel memory address.
     *
     * @return the pixel memory pointer
     */
    public Pointer getPixels() {
        return pixels;
    }

    /**
     * Returns the buffer width.
     *
     * @return width in pixels
     */
    public int getWidth() {
        return width;
    }

    /**
     * Returns the buffer height.
     *
     * @return height in pixels
     */
    public int getHeight() {
        return height;
    }

    /**
     * Returns the buffer stride (bytes per row).
     *
     * @return stride in bytes
     */
    public int getStride() {
        return stride;
    }

    /**
     * Returns whether the compositor has released this buffer and it is safe
     * to reuse.
     *
     * @return {@code true} if released
     */
    public boolean isReleased() {
        return released;
    }

    /**
     * Marks the buffer as released (called by the release listener).
     */
    void markReleased() {
        released = true;
    }

    /**
     * Marks the buffer as busy (called before submitting to the compositor).
     */
    public void markBusy() {
        released = false;
    }

    /**
     * Registers the {@code wl_buffer.release} event listener.
     */
    private void addReleaseListener() {
        releaseCallback = new ReleaseCallback() {
            @Override
            public void release(Pointer data, Pointer buffer) {
                markReleased();
            }
        };

        Pointer cbPtr = CallbackReference.getFunctionPointer(releaseCallback);

        // wl_buffer has a single event (release), so the listener array has one entry
        listenerMemory = new Memory(Native.POINTER_SIZE);
        listenerMemory.setPointer(0, cbPtr);

        int result = lib.wl_proxy_add_listener(wlBuffer, listenerMemory, null);
        if (result != 0) {
            throw new IllegalStateException(
                    "failed to add Wayland buffer release listener (result=" + result + ")");
        }
    }

    private boolean closed;

    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        if (wlBuffer != null) {
            caller.callWithFlags(wlBuffer,
                    WaylandConstants.WL_BUFFER_DESTROY,
                    null,
                    lib.wl_proxy_get_version(wlBuffer),
                    WaylandConstants.WL_MARSHAL_FLAG_DESTROY);
        }
        if (pixels != null) {
            libc.munmap(pixels, new NativeLong(size));
        }
        if (fd >= 0) {
            libc.close(fd);
        }
    }
}
