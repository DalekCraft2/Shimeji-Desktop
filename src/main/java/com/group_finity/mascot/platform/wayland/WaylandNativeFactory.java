/*
 * Created by asdfman
 * https://github.com/asdfman/linux-shimeji
 */
package com.group_finity.mascot.platform.wayland;

import com.group_finity.mascot.environment.Environment;
import com.group_finity.mascot.platform.NativeFactory;
import com.group_finity.mascot.platform.TranslucentWindow;
import com.group_finity.mascot.platform.wayland.gnome.GnomeOverlayClient;
import com.group_finity.mascot.platform.wayland.jna.WaylandCaller;
import com.group_finity.mascot.platform.wayland.jna.WaylandLib;
import com.group_finity.mascot.platform.wayland.jna.WaylandLibc;
import com.group_finity.mascot.platform.wayland.protocol.WaylandCompositor;
import com.group_finity.mascot.platform.wayland.protocol.WaylandConstants;
import com.group_finity.mascot.platform.wayland.protocol.WaylandLayerShell;
import com.group_finity.mascot.platform.wayland.protocol.WaylandOutput;
import com.group_finity.mascot.platform.wayland.protocol.WaylandSeat;
import com.group_finity.mascot.platform.wayland.protocol.WaylandShm;
import com.group_finity.mascot.platform.wayland.protocol.WaylandSubcompositor;
import com.group_finity.mascot.platform.wayland.protocol.WlrLayerShellInterfaces;
import com.group_finity.mascot.platform.wayland.xdg.WaylandXdgWmBase;
import com.group_finity.mascot.platform.wayland.xdg.XdgOutputInterfaces;
import com.group_finity.mascot.platform.wayland.xdg.XdgShellInterfaces;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.sun.jna.Pointer;

import java.util.ArrayList;
import java.util.List;

/**
 * An implementation of {@link NativeFactory} that supports accessing the
 * Wayland native environment and creating translucent windows that are
 * specialized for Wayland compositors.
 * <p>
 * Two backends are supported:
 * <ul>
 *   <li>Layer shell ({@code zwlr_layer_shell_v1}): used when available
 *       (KDE Wayland, Sway, wlroots-based compositors).</li>
 *   <li>GNOME Shell ({@code xdg_shell} + Shimeji Overlay extension): used when
 *       layer shell is unavailable but {@code xdg_wm_base}, {@code wl_subcompositor},
 *       and the GNOME extension D-Bus service are present.</li>
 * </ul>
 * X11 remains the fallback when no Wayland backend is available.
 *
 * @author asdfman
 */
public class WaylandNativeFactory extends NativeFactory {
    private static final Logger log = LoggerFactory.getLogger(WaylandNativeFactory.class);

    /**
     * Whether a Wayland display connection and required globals were successfully established.
     */
    private boolean waylandAvailable = false;

    /**
     * Whether GNOME Shell protocol was detected ({@code xdg_wm_base} + {@code wl_subcompositor}
     * present). The D-Bus extension probe is deferred to {@link #waylandAvailable()} to avoid
     * calling GLib during Java static class initialization.
     */
    private boolean gnomeShellProtocolAvailable = false;

    /**
     * Whether the D-Bus extension probe has been attempted. Ensures we only probe once.
     */
    private boolean gnomeProbeAttempted = false;

    /**
     * Whether GNOME Shell was detected but the Shimeji Overlay extension D-Bus service
     * is not available. Set during {@link #waylandAvailable()} so {@link Main} can inform
     * the user before falling back to X11.
     */
    private static volatile boolean gnomeShellDetectedButExtensionMissing = false;

    /**
     * The Wayland environment instance, or {@code null} if Wayland is unavailable.
     *
     * @see #getEnvironment()
     */
    private Environment environment = null;

    // Wayland resources retained for lazy GNOME backend initialization in probeGnomeExtension()
    private WaylandLib lib;
    private WaylandLibc libc;
    private WaylandCaller caller;
    private Pointer display;
    private WaylandCompositor compositor;
    private WaylandShm shm;
    private WaylandSeat seat;
    private WaylandSubcompositor subcompositor;
    private WaylandXdgWmBase wmBase;
    private List<WaylandOutput> outputs;

    /**
     * Constructor: Attempt to open a Wayland connection, discover and bind the required
     * globals (compositor, shm), and initialize the environment on top of that.
     * Tries the layer-shell backend first, then the GNOME Shell backend.
     * If any step fails, {@link #waylandAvailable()} will return {@code false}.
     */
    public WaylandNativeFactory() {
        if (System.getenv("WAYLAND_DISPLAY") == null) {
            return;
        }

        lib = WaylandLib.INSTANCE;
        libc = WaylandLibc.INSTANCE;
        caller = new WaylandCaller(lib, 8);
        display = null;
        WaylandRegistryListener listener = null;
        compositor = null;
        shm = null;
        WaylandLayerShell shell = null;
        seat = null;
        Pointer xdgOutputManager = null;
        int xdgOutputManagerVersion = 0;
        outputs = new ArrayList<>();
        subcompositor = null;
        wmBase = null;

        try {
            log.info("WaylandNativeFactory: connecting to Wayland display {}...",
                    System.getenv("WAYLAND_DISPLAY"));
            display = lib.wl_display_connect(null);
            if (display == null) {
                log.warn("WaylandNativeFactory: wl_display_connect returned null");
                return;
            }
            caller.setDisplay(display);

            Pointer registryIface = WaylandLib.symbol("wl_registry_interface");
            if (registryIface == null) {
                log.warn("WaylandNativeFactory: could not find wl_registry_interface symbol");
                lib.wl_display_disconnect(display);
                return;
            }

            // wl_display_get_registry: opcode 1, returns a new wl_registry proxy.
            int displayVersion = lib.wl_proxy_get_version(display);
            if (displayVersion <= 0) {
                displayVersion = WaylandConstants.WL_DISPLAY_VERSION;
            }
            Pointer registryProxy = caller.call(display,
                    WaylandConstants.WL_DISPLAY_GET_REGISTRY,
                    registryIface, displayVersion);
            if (registryProxy == null) {
                log.warn("WaylandNativeFactory: wl_display_get_registry returned null");
                lib.wl_display_disconnect(display);
                return;
            }

            listener = new WaylandRegistryListener(lib, caller, registryProxy);
            listener.start();

            int rtResult = listener.roundtrip(display);
            if (rtResult < 0) {
                log.warn("WaylandNativeFactory: registry roundtrip failed");
                listener.stop();
                lib.wl_proxy_destroy(registryProxy);
                lib.wl_display_disconnect(display);
                return;
            }

            WaylandRegistryListener.Global compGlobal = listener.getGlobal("wl_compositor");
            WaylandRegistryListener.Global shmGlobal = listener.getGlobal("wl_shm");
            WaylandRegistryListener.Global shellGlobal = listener.getGlobal("zwlr_layer_shell_v1");

            if (compGlobal == null || shmGlobal == null) {
                log.warn("WaylandNativeFactory: missing required globals " +
                                "(wl_compositor={}, wl_shm={})",
                        compGlobal, shmGlobal);
                listener.stop();
                lib.wl_proxy_destroy(registryProxy);
                lib.wl_display_disconnect(display);
                return;
            }

            // Bind wl_compositor
            Pointer compIface = WaylandLib.symbol("wl_compositor_interface");
            Pointer compProxy = bindGlobal(caller, registryProxy, compIface,
                    compGlobal, Math.min(compGlobal.version, WaylandConstants.WL_COMPOSITOR_VERSION));
            if (compProxy == null) {
                log.warn("WaylandNativeFactory: wl_compositor bind failed");
                listener.stop();
                lib.wl_proxy_destroy(registryProxy);
                lib.wl_display_disconnect(display);
                return;
            }
            compositor = new WaylandCompositor(lib, caller, compProxy);

            // Bind wl_shm
            Pointer shmIface = WaylandLib.symbol("wl_shm_interface");
            Pointer shmProxy = bindGlobal(caller, registryProxy, shmIface,
                    shmGlobal, Math.min(shmGlobal.version, WaylandConstants.WL_SHM_VERSION));
            if (shmProxy == null) {
                log.warn("WaylandNativeFactory: wl_shm bind failed");
                compositor.destroy();
                listener.stop();
                lib.wl_proxy_destroy(registryProxy);
                lib.wl_display_disconnect(display);
                return;
            }
            shm = new WaylandShm(lib, caller, shmProxy);

            // Bind zwlr_layer_shell_v1 if available (layer-shell backend).
            if (shellGlobal != null) {
                Pointer shellIface = WlrLayerShellInterfaces.LAYER_SHELL;
                int shellVersion = Math.min(shellGlobal.version, WaylandConstants.ZWLR_LAYER_SHELL_V1_VERSION);
                Pointer shellProxy = bindGlobal(caller, registryProxy,
                        shellIface, shellGlobal, shellVersion);
                if (shellProxy != null) {
                    shell = new WaylandLayerShell(lib, caller, shellProxy);
                }
            }

            // Bind wl_seat and listen for pointer capability.
            WaylandRegistryListener.Global seatGlobal = listener.getGlobal("wl_seat");
            if (seatGlobal != null) {
                Pointer seatIface = WaylandLib.symbol("wl_seat_interface");
                if (seatIface != null) {
                    int seatVersion = Math.min(seatGlobal.version, WaylandConstants.WL_SEAT_VERSION);
                    Pointer seatProxy = bindGlobal(caller, registryProxy,
                            seatIface, seatGlobal, seatVersion);
                    if (seatProxy != null) {
                        seat = new WaylandSeat(lib, caller, seatProxy, seatVersion);
                        seat.addListener();
                    }
                }
            }

            // Bind zxdg_output_manager_v1, if exposed.
            WaylandRegistryListener.Global xdgManagerGlobal =
                    listener.getGlobal("zxdg_output_manager_v1");
            if (xdgManagerGlobal != null) {
                xdgOutputManagerVersion = Math.min(xdgManagerGlobal.version,
                        WaylandConstants.ZXDG_OUTPUT_MANAGER_V1_VERSION);
                xdgOutputManager = bindGlobal(caller, registryProxy,
                        XdgOutputInterfaces.MANAGER, xdgManagerGlobal, xdgOutputManagerVersion);
            }

            // Bind wl_subcompositor, needed by the GNOME backend.
            WaylandRegistryListener.Global subcompositorGlobal =
                    listener.getGlobal("wl_subcompositor");
            if (subcompositorGlobal != null) {
                Pointer subIface = WaylandLib.symbol("wl_subcompositor_interface");
                if (subIface != null) {
                    int subVersion = Math.min(subcompositorGlobal.version,
                            WaylandConstants.WL_SUBCOMPOSITOR_VERSION);
                    Pointer subProxy = bindGlobal(caller, registryProxy,
                            subIface, subcompositorGlobal, subVersion);
                    if (subProxy != null) {
                        subcompositor = new WaylandSubcompositor(lib, caller, subProxy);
                    }
                }
            }

            // Bind xdg_wm_base, needed by the GNOME backend.
            // xdg_wm_base_interface is generated by wayland-scanner into client
            // binaries and is not exported by libwayland-client, so we use the
            // hand-built interface struct from XdgShellInterfaces instead.
            WaylandRegistryListener.Global wmBaseGlobal =
                    listener.getGlobal("xdg_wm_base");
            if (wmBaseGlobal != null) {
                int wmBaseVersion = Math.min(wmBaseGlobal.version,
                        WaylandConstants.XDG_WM_BASE_VERSION);
                Pointer wmBaseProxy = bindGlobal(caller, registryProxy,
                        XdgShellInterfaces.XDG_WM_BASE, wmBaseGlobal, wmBaseVersion);
                if (wmBaseProxy != null) {
                    wmBase = new WaylandXdgWmBase(lib, caller, wmBaseProxy, wmBaseVersion);
                    wmBase.addPingListener();
                }
            }

            // Bind every wl_output global and subscribe to its properties.
            Pointer wlOutputIface = WaylandLib.symbol("wl_output_interface");
            if (wlOutputIface != null) {
                for (WaylandRegistryListener.Global outputGlobal : listener.getGlobals("wl_output")) {
                    int outputVersion = Math.min(outputGlobal.version, WaylandConstants.WL_OUTPUT_VERSION);
                    Pointer outputProxy = bindGlobal(caller, registryProxy,
                            wlOutputIface, outputGlobal, outputVersion);
                    if (outputProxy == null) {
                        continue;
                    }
                    WaylandOutput output = new WaylandOutput(lib, caller, outputProxy, outputVersion);
                    output.addListener();
                    if (xdgOutputManager != null) {
                        output.attachXdgOutput(caller, xdgOutputManager, xdgOutputManagerVersion);
                    }
                    outputs.add(output);
                }
            }

            // Dispatch output properties (and xdg-output logical geometry).
            if (!outputs.isEmpty() || xdgOutputManager != null) {
                if (lib.wl_display_roundtrip(display) < 0) {
                    log.warn("WaylandNativeFactory: output roundtrip failed");
                }
            }

            listener.stop();
            lib.wl_proxy_destroy(registryProxy);

            // Record whether GNOME Shell protocol is available (xdg_wm_base +
            // wl_subcompositor). The D-Bus extension probe is deferred to
            // waylandAvailable() to avoid calling GLib during Java static
            // class initialization.
            gnomeShellProtocolAvailable = wmBase != null && subcompositor != null;

            // Prefer layer-shell when available (works on most compositors).
            if (shell != null) {
                LayerShellEnvironment env = new LayerShellEnvironment(
                        lib, libc, caller, display, compositor, shm, shell, outputs, seat);
                env.startEventLoop();
                environment = env;
                waylandAvailable = true;
                log.info("WaylandNativeFactory: Wayland layer-shell backend initialized successfully");
            }
            // GNOME Shell backend: requires xdg_wm_base + wl_subcompositor.
            // D-Bus extension probe is deferred to waylandAvailable() which
            // decides whether to use GNOME backend or fall back to X11.
            else if (gnomeShellProtocolAvailable) {
                // waylandAvailable stays false; probeGnomeExtension() will
                // decide in waylandAvailable().
                log.info("WaylandNativeFactory: GNOME Shell protocol available; " +
                        "D-Bus extension probe deferred to waylandAvailable()");
            } else {
                log.warn("WaylandNativeFactory: neither layer-shell nor GNOME backend available");
                lib.wl_display_disconnect(display);
                return;
            }

            log.info("WaylandNativeFactory: Wayland initialized successfully");
        } catch (Throwable t) {
            log.error("WaylandNativeFactory: fatal error during initialization", t);
            if (display != null) {
                try {
                    lib.wl_display_disconnect(display);
                } catch (Throwable ignored) {
                }
            }
        }
    }

    /**
     * Binds a global via {@code wl_registry.bind}.
     * <p>
     * Request signature is {@code "usun"}: name (uint), interface (string),
     * version (uint), id (new_id). The new_id slot in the arguments array must
     * be present as a placeholder; libwayland stores the created proxy there.
     *
     * @param caller        the Wayland protocol caller
     * @param registry      the wl_registry proxy
     * @param targetIface   the bound interface's {@code wl_interface} address
     * @param global        the discovered global
     * @param version       the interface version to bind
     * @return the bound proxy, or {@code null} on failure
     */
    private static Pointer bindGlobal(WaylandCaller caller, Pointer registry, Pointer targetIface,
                                      WaylandRegistryListener.Global global, int version) {
        if (targetIface == null) {
            log.warn("WaylandNativeFactory: no interface symbol for {}", global.interfaceName);
            return null;
        }
        return caller.call(registry,
                WaylandConstants.WL_REGISTRY_BIND,
                targetIface,
                version,
                global.name, global.interfaceName, version, null);
    }

    /**
     * Whether Wayland is available on this system.
     * <p>
     * If the GNOME Shell protocol is available but the D-Bus extension probe
     * has not yet been attempted, performs the probe now (deferred from the
     * constructor to avoid calling GLib during Java static class
     * initialization). If the extension service is unavailable, falls back to
     * {@code false} so {@link NativeFactory} can select X11 instead.
     *
     * @return {@code true} if a Wayland backend is available
     */
    public boolean waylandAvailable() {
        if (gnomeShellProtocolAvailable && !gnomeProbeAttempted) {
            probeGnomeExtension();
        }
        return waylandAvailable;
    }

    /**
     * Probes for the Shimeji Overlay extension D-Bus service and, if found,
     * initializes the GNOME Shell environment. If the service is absent, sets
     * {@code waylandAvailable} to {@code false} and logs guidance for the user.
     */
    private void probeGnomeExtension() {
        if (!gnomeShellProtocolAvailable || gnomeProbeAttempted) {
            return;
        }
        gnomeProbeAttempted = true;
        GnomeOverlayClient localDbus = null;
        try {
            localDbus = GnomeOverlayClient.connect();
            if (localDbus == null) {
                gnomeShellDetectedButExtensionMissing = true;
                if (!waylandAvailable) {
                    log.warn("WaylandNativeFactory: GNOME Shell detected (xdg_wm_base + " +
                            "wl_subcompositor present) but the Shimeji Overlay extension " +
                            "D-Bus service ({}) is not available. Install the extension " +
                            "(shimeji-overlay@group-finity) and enable it in GNOME Extensions, " +
                            "then restart the session. Falling back to X11.",
                            GnomeOverlayClient.SERVICE);
                    waylandAvailable = false;
                    disconnectDisplay();
                    java.awt.EventQueue.invokeLater(() -> com.group_finity.mascot.Main.showError("""
                        GNOME Shell was detected, but the Shimeji Overlay extension is not active.

                        To enable native GNOME Wayland support:
                        1. Run Shimeji once with: --install-gnome-extension --enable
                        2. Log out of your GNOME session and log back in so GNOME Shell loads the extension
                        3. Launch Shimeji again (if needed, verify "Shimeji Overlay" is enabled in GNOME Extensions)

                        Falling back to X11/XWayland for this session."""));
                }
                return;
            }
            log.info("WaylandNativeFactory: GNOME extension service found");
            gnomeShellDetectedButExtensionMissing = false;

            // Only switch to GNOME backend if layer-shell did not already succeed.
            if (!waylandAvailable) {
                GNOMEShellEnvironment env = new GNOMEShellEnvironment(
                        lib, libc, caller, display, compositor, shm, seat, subcompositor,
                        wmBase, outputs, localDbus);
                env.init();
                environment = env;
                waylandAvailable = true;
                log.info("WaylandNativeFactory: GNOME Shell backend initialized successfully");
            }
        } catch (Throwable t) {
            log.error("WaylandNativeFactory: GNOME backend initialization failed", t);
            if (localDbus != null) {
                try {
                    localDbus.close();
                } catch (Throwable ignored) {
                }
            }
            if (!waylandAvailable) {
                waylandAvailable = false;
                disconnectDisplay();
            }
        }
    }

    private void disconnectDisplay() {
        if (display != null) {
            try {
                lib.wl_display_disconnect(display);
            } catch (Throwable ignored) {
            }
            display = null;
            caller.setDisplay(null);
        }
    }

    @Override
    public Environment getEnvironment() {
        if (gnomeShellProtocolAvailable && environment == null && !gnomeProbeAttempted) {
            probeGnomeExtension();
        }
        return environment;
    }

    /**
     * Whether GNOME Shell was detected but the Shimeji Overlay extension D-Bus
     * service is not available. Callers (e.g. {@link Main}) can use this to
     * inform the user to install the extension before falling back to X11.
     *
     * @return {@code true} if GNOME Shell was detected but the extension is missing
     */
    public static boolean gnomeExtensionMissing() {
        return gnomeShellDetectedButExtensionMissing;
    }

    @Override
    public TranslucentWindow newTranslucentWindow() {
        if (gnomeShellProtocolAvailable && environment == null && !gnomeProbeAttempted) {
            probeGnomeExtension();
        }
        if (!waylandAvailable || environment == null) {
            log.warn("WaylandNativeFactory: newTranslucentWindow called but Wayland is not available");
            return null;
        }
        if (environment instanceof LayerShellEnvironment) {
            LayerShellEnvironment env = (LayerShellEnvironment) environment;
            return new WaylandTranslucentWindow(env);
        } else if (environment instanceof GNOMEShellEnvironment) {
            GNOMEShellEnvironment env = (GNOMEShellEnvironment) environment;
            return env.createMascotWindow();
        }
        return null;
    }
}
