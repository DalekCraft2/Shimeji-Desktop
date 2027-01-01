package com.group_finity.mascot.platform.wayland.jna;

import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.NativeLong;
import com.sun.jna.Pointer;

/**
 * JNA bindings for the C library ({@code libc}), used by {@code WaylandBuffer}
 * to create shared-memory pools via {@code memfd_create} and {@code mmap}.
 */
public interface WaylandLibc extends Library {
    WaylandLibc INSTANCE = Native.load("c", WaylandLibc.class);

    /**
     * Creates an anonymous file in memory.
     *
     * @param name  the name for the file
     * @param flags creation flags ({@code 1} = {@code MFD_CLOEXEC})
     * @return a file descriptor, or -1 on error
     */
    int memfd_create(String name, int flags);

    /**
     * Truncates a file to a specified length.
     *
     * @param fd     the file descriptor
     * @param length the new length
     * @return 0 on success, -1 on error
     */
    int ftruncate(int fd, NativeLong length);

    /**
     * Maps a file into memory.
     *
     * @param addr  preferred address, or {@code null}
     * @param length the length of the mapping
     * @param prot   desired memory protection ({@code PROT_READ \| PROT_WRITE})
     * @param flags  mapping type ({@code MAP_SHARED})
     * @param fd     the file descriptor
     * @param offset the offset into the file
     * @return the mapped address, or {@code MAP_FAILED} on error
     */
    Pointer mmap(Pointer addr, NativeLong length, int prot, int flags, int fd, NativeLong offset);

    /**
     * Unmaps a memory region.
     *
     * @param addr   the mapped address
     * @param length the length of the mapping
     * @return 0 on success, -1 on error
     */
    int munmap(Pointer addr, NativeLong length);

    /**
     * Closes a file descriptor.
     *
     * @param fd the file descriptor
     * @return 0 on success, -1 on error
     */
    int close(int fd);
}
