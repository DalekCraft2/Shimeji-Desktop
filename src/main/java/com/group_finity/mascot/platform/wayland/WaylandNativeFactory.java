/*
 * Created by asdfman
 * https://github.com/asdfman/linux-shimeji
 */
package com.group_finity.mascot.platform.wayland;

import com.group_finity.mascot.environment.Environment;
import com.group_finity.mascot.platform.NativeFactory;
import com.group_finity.mascot.platform.TranslucentWindow;
import com.group_finity.mascot.platform.wayland.jna.WaylandCaller;
import com.group_finity.mascot.platform.wayland.jna.WaylandLib;
import com.group_finity.mascot.platform.wayland.jna.WaylandLibc;
import com.group_finity.mascot.platform.wayland.protocol.WaylandCompositor;
import com.group_finity.mascot.platform.wayland.protocol.WaylandConstants;
import com.group_finity.mascot.platform.wayland.protocol.WaylandLayerShell;
import com.group_finity.mascot.platform.wayland.protocol.WaylandOutput;
import com.group_finity.mascot.platform.wayland.protocol.WaylandSeat;
import com.group_finity.mascot.platform.wayland.protocol.WaylandShm;
import com.group_finity.mascot.platform.wayland.protocol.WlrLayerShellInterfaces;
import com.group_finity.mascot.platform.wayland.protocol.XdgOutputInterfaces;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.sun.jna.Pointer;

import java.util.ArrayList;
import java.util.List;

/**
 * An implementation of {@link NativeFactory} that supports accessing the
 * Wayland native environment and creating translucent windows that are
 * specialized for Wayland compositors.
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
     * The Wayland environment instance, or {@code null} if Wayland is unavailable.
     *
     * @see #getEnvironment()
     */
    private Environment environment = null;

    /**
     * Constructor: Attempt to open a Wayland connection, discover and bind the required
     * globals (compositor, shm, layer shell), and initialize the environment on top of that.
     * If any step fails, {@link #waylandAvailable()} will return {@code false}.
     */
    public WaylandNativeFactory() {
        if (System.getenv("WAYLAND_DISPLAY") == null) {
            return;
        }

        WaylandLib lib = WaylandLib.INSTANCE;
        WaylandLibc libc = WaylandLibc.INSTANCE;
        WaylandCaller caller = new WaylandCaller(lib, 8);
        Pointer display = null;
        WaylandRegistryListener listener = null;
        WaylandCompositor compositor = null;
        WaylandShm shm = null;
        WaylandLayerShell shell = null;
        WaylandSeat seat = null;
        Pointer xdgOutputManager = null;
        int xdgOutputManagerVersion = 0;
        List<WaylandOutput> outputs = new ArrayList<>();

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

            if (compGlobal == null || shmGlobal == null || shellGlobal == null) {
                log.warn("WaylandNativeFactory: missing required globals " +
                                "(wl_compositor={}, wl_shm={}, zwlr_layer_shell_v1={})",
                        compGlobal, shmGlobal, shellGlobal);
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

            // Bind zwlr_layer_shell_v1 (interface struct constructed in native memory)
            Pointer shellProxy = bindGlobal(caller, registryProxy,
                    WlrLayerShellInterfaces.LAYER_SHELL, shellGlobal,
                    Math.min(shellGlobal.version, WaylandConstants.ZWLR_LAYER_SHELL_V1_VERSION));
            if (shellProxy == null) {
                log.warn("WaylandNativeFactory: zwlr_layer_shell_v1 bind failed");
                shm.destroy();
                compositor.destroy();
                listener.stop();
                lib.wl_proxy_destroy(registryProxy);
                lib.wl_display_disconnect(display);
                return;
            }
            shell = new WaylandLayerShell(lib, caller, shellProxy);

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

            // Bind zxdg_output_manager_v1, if exposed, to obtain logical output
            // geometry in compositor coordinates (scaling/fractional scaling aware).
            WaylandRegistryListener.Global xdgManagerGlobal =
                    listener.getGlobal("zxdg_output_manager_v1");
            if (xdgManagerGlobal != null) {
                xdgOutputManagerVersion = Math.min(xdgManagerGlobal.version,
                        WaylandConstants.ZXDG_OUTPUT_MANAGER_V1_VERSION);
                xdgOutputManager = bindGlobal(caller, registryProxy,
                        XdgOutputInterfaces.MANAGER, xdgManagerGlobal, xdgOutputManagerVersion);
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

            LayerShellEnvironment env = new LayerShellEnvironment(
                    lib, libc, caller, display, compositor, shm, shell, outputs, seat);
            env.startEventLoop();
            environment = env;
            waylandAvailable = true;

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
     *
     * @return {@code true} if a Wayland connection and required globals were established
     */
    public boolean waylandAvailable() {
        return waylandAvailable;
    }

    @Override
    public Environment getEnvironment() {
        return environment;
    }

    @Override
    public TranslucentWindow newTranslucentWindow() {
        if (!waylandAvailable || environment == null) {
            log.warn("WaylandNativeFactory: newTranslucentWindow called but Wayland is not available");
            return null;
        }
        LayerShellEnvironment env = (LayerShellEnvironment) environment;
        return new WaylandTranslucentWindow(env);
    }
}
