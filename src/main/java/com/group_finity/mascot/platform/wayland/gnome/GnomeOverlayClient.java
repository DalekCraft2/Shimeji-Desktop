package com.group_finity.mascot.platform.wayland.gnome;

import com.group_finity.mascot.platform.wayland.jna.GioLib;
import com.group_finity.mascot.platform.wayland.jna.GLibLib;
import com.sun.jna.Pointer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Client for the Shimeji GNOME Shell extension D-Bus service.
 * <p>
 * Exposes the same protocol as NeuroPet's {@code org.neuropet.GnomeOverlay}
 * but with Shimeji-specific identifiers:
 * <ul>
 *   <li>Service: {@code org.shimeji.GnomeOverlay}</li>
 *   <li>Path: {@code /org/shimeji/GnomeOverlay}</li>
 * </ul>
 * <p>
 * Methods:
 * <ul>
 *   <li>{@code Register(title, x, y, width, height)} → {@code (workX, workY, workWidth, workHeight)}</li>
 *   <li>{@code SetKeyboard(title, enabled)}</li>
 *   <li>{@code Unregister(title)}</li>
 * </ul>
 * Signals:
 * <ul>
 *   <li>{@code OpenControls}</li>
 *   <li>{@code MenuEscape}</li>
 *   <li>{@code WorkArea(title, x, y, width, height)}</li>
 * </ul>
 * <p>
 * A dedicated GLib main loop thread dispatches D-Bus signals. Callbacks that
 * touch Swing are marshaled to the EDT.
 */
public final class GnomeOverlayClient implements AutoCloseable {
    private static final Logger log = LoggerFactory.getLogger(GnomeOverlayClient.class);

    public static final String SERVICE = "org.shimeji.GnomeOverlay";
    public static final String PATH = "/org/shimeji/GnomeOverlay";

    private final GnomeSessionBus bus;
    private final List<ControlsListener> controlsListeners = new CopyOnWriteArrayList<>();
    private final List<MenuEscapeListener> escapeListeners = new CopyOnWriteArrayList<>();
    private final List<WorkAreaListener> workAreaListeners = new CopyOnWriteArrayList<>();
    private final Map<String, Rectangle> registeredOverlays = new ConcurrentHashMap<>();

    private volatile boolean closed = false;
    private Thread mainLoopThread;

    private GnomeOverlayClient(GnomeSessionBus bus) {
        this.bus = bus;
    }

    /**
     * Connects to the session bus and probes for the GNOME extension service.
     *
     * @return a new client, or {@code null} if the extension service is not available
     */
    public static GnomeOverlayClient connect() {
        try {
            GnomeSessionBus bus = GnomeSessionBus.connect();
            String owner = bus.owner(SERVICE);
            if (owner == null || owner.isEmpty()) {
                bus.close();
                return null;
            }
            GnomeOverlayClient client = new GnomeOverlayClient(bus);
            client.start();
            return client;
        } catch (Throwable t) {
            log.warn("Could not connect to GNOME Shell extension service {}", SERVICE, t);
            return null;
        }
    }

    /**
     * Whether the service owner is currently available.
     */
    public boolean isAvailable() {
        return !closed && bus != null;
    }

    /**
     * Adds a listener for the {@code OpenControls} signal.
     */
    public void addControlsListener(ControlsListener listener) {
        controlsListeners.add(listener);
    }

    /**
     * Removes a listener for the {@code OpenControls} signal.
     */
    public void removeControlsListener(ControlsListener listener) {
        controlsListeners.remove(listener);
    }

    /**
     * Adds a listener for the {@code MenuEscape} signal.
     */
    public void addMenuEscapeListener(MenuEscapeListener listener) {
        escapeListeners.add(listener);
    }

    /**
     * Removes a listener for the {@code MenuEscape} signal.
     */
    public void removeMenuEscapeListener(MenuEscapeListener listener) {
        escapeListeners.remove(listener);
    }

    /**
     * Adds a listener for the {@code WorkArea} signal.
     */
    public void addWorkAreaListener(WorkAreaListener listener) {
        workAreaListeners.add(listener);
    }

    /**
     * Removes a listener for the {@code WorkArea} signal.
     */
    public void removeWorkAreaListener(WorkAreaListener listener) {
        workAreaListeners.remove(listener);
    }

    /**
     * Registers an overlay window with the extension.
     *
     * @param title  the overlay window title (must match {@code Shimeji overlay <hex>})
     * @param x      the monitor x coordinate
     * @param y      the monitor y coordinate
     * @param width  the monitor width
     * @param height the monitor height
     * @return the work area rectangle reported by the extension
     */
    public Rectangle register(String title, int x, int y, int width, int height) {
        if (!isAvailable()) {
            throw new IllegalStateException("GNOME extension service not available");
        }
        try (GnomeSessionBus.Variant reply = bus.call(SERVICE, PATH, SERVICE, "Register",
                "(" + GnomeSessionBus.quote(title) + ", " + x + ", " + y + ", " + width + ", " + height + ")",
                2000)) {
            Rectangle work = new Rectangle(reply.intAt(0), reply.intAt(1), reply.intAt(2), reply.intAt(3));
            registeredOverlays.put(title, work);
            return work;
        }
    }

    /**
     * Unregisters an overlay window.
     *
     * @param title the overlay window title
     */
    public void unregister(String title) {
        if (!isAvailable()) {
            return;
        }
        try {
            bus.call(SERVICE, PATH, SERVICE, "Unregister",
                    "(" + GnomeSessionBus.quote(title) + ",)", 2000);
        } catch (Throwable t) {
            log.warn("Failed to unregister overlay {}", title, t);
        } finally {
            registeredOverlays.remove(title);
        }
    }

    /**
     * Tells the extension whether keyboard input is enabled for an overlay.
     * When enabled, GNOME forwards Escape key events to the client while the
     * menu is open.
     *
     * @param title   the overlay window title
     * @param enabled whether keyboard mode is enabled
     */
    public void setKeyboard(String title, boolean enabled) {
        if (!isAvailable()) {
            return;
        }
        try {
            bus.call(SERVICE, PATH, SERVICE, "SetKeyboard",
                    "(" + GnomeSessionBus.quote(title) + ", " + enabled + ")", 2000);
        } catch (Throwable t) {
            log.warn("Failed to set keyboard mode for {}", title, t);
        }
    }

    private void start() {
        bus.subscribe(null, SERVICE, null, PATH, null,
                (conn, sender, path, iface, signal, args, data) -> {
                    if (closed) {
                        return;
                    }
                    switch (signal) {
                        case "OpenControls":
                            for (ControlsListener l : controlsListeners) {
                                l.onControls();
                            }
                            break;
                        case "MenuEscape":
                            for (MenuEscapeListener l : escapeListeners) {
                                l.onMenuEscape();
                            }
                            break;
                        case "WorkArea":
                            try (GnomeSessionBus.Variant name = GnomeSessionBus.Variant.child(args, 0);
                                 GnomeSessionBus.Variant vx = GnomeSessionBus.Variant.child(args, 1);
                                 GnomeSessionBus.Variant vy = GnomeSessionBus.Variant.child(args, 2);
                                 GnomeSessionBus.Variant vw = GnomeSessionBus.Variant.child(args, 3);
                                 GnomeSessionBus.Variant vh = GnomeSessionBus.Variant.child(args, 4)) {
                                String title = name.string();
                                Rectangle area = new Rectangle(
                                        vx.integer(), vy.integer(), vw.integer(), vh.integer());
                                registeredOverlays.put(title, area);
                                for (WorkAreaListener l : workAreaListeners) {
                                    l.onWorkArea(title, area);
                                }
                            }
                            break;
                        default:
                            break;
                    }
                });

        bus.watchOwner(SERVICE, () -> {
            log.warn("GNOME Shell extension service {} went away", SERVICE);
            closed = true;
            for (ControlsListener l : controlsListeners) {
                l.onServiceGone();
            }
        });

        mainLoopThread = new Thread(() -> {
            try {
                runMainLoop();
            } catch (Throwable t) {
                log.warn("GNOME D-Bus main loop exited", t);
            }
        }, "GnomeOverlay-DBus");
        mainLoopThread.setDaemon(true);
        mainLoopThread.start();
    }

    private void runMainLoop() {
        Pointer loop = GLibLib.INSTANCE.g_main_loop_new(null, 0);
        if (loop == null) {
            log.warn("Could not create GLib main loop for D-Bus");
            return;
        }
        GLibLib.INSTANCE.g_main_loop_run(loop);
        GLibLib.INSTANCE.g_main_loop_unref(loop);
    }

    @Override
    public void close() {
        closed = true;
        for (String title : new ArrayList<>(registeredOverlays.keySet())) {
            unregister(title);
        }
        if (bus != null) {
            bus.close();
        }
        if (mainLoopThread != null) {
            mainLoopThread.interrupt();
        }
    }

    /** Listener for the {@code OpenControls} signal. */
    @FunctionalInterface
    public interface ControlsListener {
        void onControls();

        /** Called when the extension service goes away. */
        default void onServiceGone() {
        }
    }

    /** Listener for the {@code MenuEscape} signal. */
    @FunctionalInterface
    public interface MenuEscapeListener {
        void onMenuEscape();
    }

    /** Listener for the {@code WorkArea} signal. */
    @FunctionalInterface
    public interface WorkAreaListener {
        void onWorkArea(String title, Rectangle workArea);
    }
}
