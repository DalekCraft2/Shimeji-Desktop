package com.group_finity.mascot.platform.wayland;

import com.group_finity.mascot.platform.wayland.jna.WaylandCaller;
import com.group_finity.mascot.platform.wayland.jna.WaylandLib;
import com.group_finity.mascot.platform.wayland.jna.WaylandLibc;
import com.group_finity.mascot.platform.wayland.protocol.WaylandBuffer;
import com.group_finity.mascot.platform.wayland.protocol.WaylandShm;
import com.group_finity.mascot.platform.wayland.protocol.WaylandSurface;

import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Renders a {@link BufferedImage} to a Wayland surface via shared-memory
 * buffers.
 * <p>
 * Two buffers are kept so a frame can be submitted while the compositor is
 * still using the previous one. A buffer is reused only after the compositor
 * sends its {@code wl_buffer.release} event.
 */
public class WaylandRenderer {
    private static final Logger log = LoggerFactory.getLogger(WaylandRenderer.class);
    private static final int MAX_BUFFERS = 2;

    private final WaylandLib lib;
    private final WaylandLibc libc;
    private final WaylandCaller caller;
    private final WaylandShm shm;
    private final WaylandSurface surface;
    private final List<WaylandBuffer> buffers = new ArrayList<>();

    /**
     * Creates a new renderer for the given surface.
     *
     * @param lib     the Wayland JNA library
     * @param libc    the C library JNA bindings
     * @param caller  the Wayland protocol caller
     * @param shm     the {@code wl_shm} global
     * @param surface the target {@code wl_surface}
     */
    public WaylandRenderer(WaylandLib lib, WaylandLibc libc, WaylandCaller caller,
                           WaylandShm shm, WaylandSurface surface) {
        this.lib = lib;
        this.libc = libc;
        this.caller = caller;
        this.shm = shm;
        this.surface = surface;
    }

    /**
     * Renders an image to the surface. If all buffers are still in use by the
     * compositor, the frame is dropped and {@code false} is returned; the
     * caller is then responsible for committing any geometry changes.
     *
     * @param image the image to render; must be non-null
     * @return {@code true} if the frame was written and committed
     */
    public synchronized boolean render(BufferedImage image) {
        if (image == null) {
            return false;
        }

        int width = image.getWidth();
        int height = image.getHeight();

        // Release buffers whose size no longer matches.
        for (Iterator<WaylandBuffer> it = buffers.iterator(); it.hasNext(); ) {
            WaylandBuffer b = it.next();
            if ((b.getWidth() != width || b.getHeight() != height) && b.isReleased()) {
                b.close();
                it.remove();
            }
        }

        // Find a free buffer of the right size.
        WaylandBuffer chosen = null;
        for (WaylandBuffer b : buffers) {
            if (b.isReleased() && b.getWidth() == width && b.getHeight() == height) {
                chosen = b;
                break;
            }
        }

        // Create a new buffer if there is room.
        if (chosen == null && buffers.size() < MAX_BUFFERS) {
            chosen = new WaylandBuffer(lib, libc, caller, shm, width, height);
            buffers.add(chosen);
            log.debug("new buffer {}x{} total={}", width, height, buffers.size());
        }

        if (chosen == null) {
            return false;
        }

        chosen.writeImage(image);
        chosen.markBusy();

        surface.attach(chosen.getWlBuffer(), 0, 0);
        surface.damage(0, 0, width, height);
        surface.commit();
        return true;
    }

    /**
     * Disposes the renderer and its buffers.
     */
    public synchronized void dispose() {
        for (WaylandBuffer b : buffers) {
            b.close();
        }
        buffers.clear();
    }
}
