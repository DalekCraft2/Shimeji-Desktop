package com.group_finity.mascot.platform.wayland.protocol;

import com.group_finity.mascot.platform.wayland.jna.WaylandCaller;
import com.group_finity.mascot.platform.wayland.jna.WaylandLib;
import com.group_finity.mascot.platform.wayland.xdg.XdgOutputInterfaces;
import com.sun.jna.Callback;
import com.sun.jna.CallbackReference;
import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;

import java.awt.Rectangle;

/**
 * JNA wrapper for the {@code wl_output} Wayland interface, optionally enhanced
 * with {@code zxdg_output_v1} for logical (compositor-space) geometry.
 * <p>
 * The compositor sends output properties through listener events. Logical
 * coordinates from {@code zxdg_output_v1} are preferred when available because
 * {@code wl_output} mode/scale cannot express fractional scaling; otherwise the
 * bounds are derived from {@code wl_output.geometry}, {@code mode}, {@code scale}
 * and {@code transform}.
 */
public class WaylandOutput {
    private final WaylandLib lib;
    private final WaylandCaller caller;
    private final Pointer output;
    private final int version;

    // wl_output callbacks (strong references keep native trampolines alive)
    public interface GeometryCallback extends Callback {
        void geometry(Pointer data, Pointer output, int x, int y,
                      int physicalWidth, int physicalHeight, int subpixel,
                      Pointer make, Pointer model, int transform);
    }

    public interface ModeCallback extends Callback {
        void mode(Pointer data, Pointer output, int flags, int width, int height, int refresh);
    }

    public interface DoneCallback extends Callback {
        void done(Pointer data, Pointer output);
    }

    public interface ScaleCallback extends Callback {
        void scale(Pointer data, Pointer output, int factor);
    }

    public interface NameCallback extends Callback {
        void name(Pointer data, Pointer output, Pointer name);
    }

    public interface DescriptionCallback extends Callback {
        void description(Pointer data, Pointer output, Pointer description);
    }

    // zxdg_output_v1 callbacks
    public interface XdgLogicalPositionCallback extends Callback {
        void logicalPosition(Pointer data, Pointer xdgOutput, int x, int y);
    }

    public interface XdgLogicalSizeCallback extends Callback {
        void logicalSize(Pointer data, Pointer xdgOutput, int width, int height);
    }

    public interface XdgDoneCallback extends Callback {
        void done(Pointer data, Pointer xdgOutput);
    }

    public interface XdgNameCallback extends Callback {
        void name(Pointer data, Pointer xdgOutput, Pointer name);
    }

    public interface XdgDescriptionCallback extends Callback {
        void description(Pointer data, Pointer xdgOutput, Pointer description);
    }

    private GeometryCallback geometryCallback;
    private ModeCallback modeCallback;
    private DoneCallback doneCallback;
    private ScaleCallback scaleCallback;
    private NameCallback nameCallback;
    private DescriptionCallback descriptionCallback;
    private Memory outputListenerMemory;

    private XdgLogicalPositionCallback xdgLogicalPositionCallback;
    private XdgLogicalSizeCallback xdgLogicalSizeCallback;
    private XdgDoneCallback xdgDoneCallback;
    private XdgNameCallback xdgNameCallback;
    private XdgDescriptionCallback xdgDescriptionCallback;
    private Memory xdgListenerMemory;
    private Pointer xdgOutput;
    private int xdgOutputVersion;

    private volatile int geometryX;
    private volatile int geometryY;
    private volatile int transform;
    private volatile int modeWidth;
    private volatile int modeHeight;
    private volatile int scale = 1;
    private volatile String name = "";
    private volatile String description = "";

    private volatile boolean hasLogicalPosition;
    private volatile boolean hasLogicalSize;
    private volatile int logicalX;
    private volatile int logicalY;
    private volatile int logicalWidth;
    private volatile int logicalHeight;

    private volatile Runnable onChange;

    public WaylandOutput(WaylandLib lib, WaylandCaller caller, Pointer output, int version) {
        this.lib = lib;
        this.caller = caller;
        this.output = output;
        this.version = version;
    }

    /**
     * Registers the wl_output event listener. Must be called once after binding.
     */
    public void addListener() {
        geometryCallback = new GeometryCallback() {
            @Override
            public void geometry(Pointer data, Pointer outputPtr, int x, int y,
                                 int physicalWidth, int physicalHeight, int subpixel,
                                 Pointer make, Pointer model, int transform) {
                geometryX = x;
                geometryY = y;
                WaylandOutput.this.transform = transform;
            }
        };
        modeCallback = new ModeCallback() {
            @Override
            public void mode(Pointer data, Pointer outputPtr, int flags, int width, int height, int refresh) {
                modeWidth = width;
                modeHeight = height;
            }
        };
        doneCallback = new DoneCallback() {
            @Override
            public void done(Pointer data, Pointer outputPtr) {
                notifyChanged();
            }
        };
        scaleCallback = new ScaleCallback() {
            @Override
            public void scale(Pointer data, Pointer outputPtr, int factor) {
                if (factor > 0) {
                    scale = factor;
                }
            }
        };
        nameCallback = new NameCallback() {
            @Override
            public void name(Pointer data, Pointer outputPtr, Pointer namePtr) {
                if (namePtr != null) {
                    name = namePtr.getString(0, "UTF-8");
                }
            }
        };
        descriptionCallback = new DescriptionCallback() {
            @Override
            public void description(Pointer data, Pointer outputPtr, Pointer descriptionPtr) {
                if (descriptionPtr != null) {
                    description = descriptionPtr.getString(0, "UTF-8");
                }
            }
        };

        outputListenerMemory = new Memory(6L * Native.POINTER_SIZE);
        outputListenerMemory.setPointer(0L * Native.POINTER_SIZE,
                CallbackReference.getFunctionPointer(geometryCallback));
        outputListenerMemory.setPointer(1L * Native.POINTER_SIZE,
                CallbackReference.getFunctionPointer(modeCallback));
        outputListenerMemory.setPointer(2L * Native.POINTER_SIZE,
                CallbackReference.getFunctionPointer(doneCallback));
        outputListenerMemory.setPointer(3L * Native.POINTER_SIZE,
                CallbackReference.getFunctionPointer(scaleCallback));
        outputListenerMemory.setPointer(4L * Native.POINTER_SIZE,
                CallbackReference.getFunctionPointer(nameCallback));
        outputListenerMemory.setPointer(5L * Native.POINTER_SIZE,
                CallbackReference.getFunctionPointer(descriptionCallback));

        int result = lib.wl_proxy_add_listener(output, outputListenerMemory, null);
        if (result != 0) {
            throw new IllegalStateException(
                    "wl_proxy_add_listener failed for wl_output (result=" + result + ")");
        }
    }

    /**
     * Creates and attaches a {@code zxdg_output_v1} for this output, switching
     * geometry reporting to logical compositor coordinates.
     *
     * @param caller         the Wayland protocol caller
     * @param manager        the bound {@code zxdg_output_manager_v1} proxy
     * @param managerVersion the version of the manager proxy
     */
    public void attachXdgOutput(WaylandCaller caller, Pointer manager, int managerVersion) {
        if (manager == null) {
            return;
        }
        Pointer proxy = caller.call(manager,
                XdgOutputInterfaces.GET_XDG_OUTPUT,
                XdgOutputInterfaces.OUTPUT,
                managerVersion,
                null, output);
        if (proxy == null) {
            return;
        }
        xdgOutput = proxy;
        xdgOutputVersion = Math.min(managerVersion, XdgOutputInterfaces.MAX_VERSION);

        xdgLogicalPositionCallback = new XdgLogicalPositionCallback() {
            @Override
            public void logicalPosition(Pointer data, Pointer xdgPtr, int x, int y) {
                logicalX = x;
                logicalY = y;
                hasLogicalPosition = true;
            }
        };
        xdgLogicalSizeCallback = new XdgLogicalSizeCallback() {
            @Override
            public void logicalSize(Pointer data, Pointer xdgPtr, int width, int height) {
                logicalWidth = width;
                logicalHeight = height;
                hasLogicalSize = true;
                notifyChanged();
            }
        };
        xdgDoneCallback = new XdgDoneCallback() {
            @Override
            public void done(Pointer data, Pointer xdgPtr) {
                notifyChanged();
            }
        };
        xdgNameCallback = new XdgNameCallback() {
            @Override
            public void name(Pointer data, Pointer xdgPtr, Pointer namePtr) {
                if (namePtr != null && name.isEmpty()) {
                    name = namePtr.getString(0, "UTF-8");
                }
            }
        };
        xdgDescriptionCallback = new XdgDescriptionCallback() {
            @Override
            public void description(Pointer data, Pointer xdgPtr, Pointer descriptionPtr) {
                if (descriptionPtr != null && description.isEmpty()) {
                    description = descriptionPtr.getString(0, "UTF-8");
                }
            }
        };

        xdgListenerMemory = new Memory(5L * Native.POINTER_SIZE);
        xdgListenerMemory.setPointer(0L * Native.POINTER_SIZE,
                CallbackReference.getFunctionPointer(xdgLogicalPositionCallback));
        xdgListenerMemory.setPointer(1L * Native.POINTER_SIZE,
                CallbackReference.getFunctionPointer(xdgLogicalSizeCallback));
        xdgListenerMemory.setPointer(2L * Native.POINTER_SIZE,
                CallbackReference.getFunctionPointer(xdgDoneCallback));
        xdgListenerMemory.setPointer(3L * Native.POINTER_SIZE,
                CallbackReference.getFunctionPointer(xdgNameCallback));
        xdgListenerMemory.setPointer(4L * Native.POINTER_SIZE,
                CallbackReference.getFunctionPointer(xdgDescriptionCallback));

        int result = lib.wl_proxy_add_listener(xdgOutput, xdgListenerMemory, null);
        if (result != 0) {
            throw new IllegalStateException(
                    "wl_proxy_add_listener failed for zxdg_output_v1 (result=" + result + ")");
        }
    }

    /**
     * Sets a callback invoked whenever the compositor reports updated output
     * properties.
     */
    public void setOnChange(Runnable onChange) {
        this.onChange = onChange;
    }

    private void notifyChanged() {
        Runnable cb = onChange;
        if (cb != null) {
            cb.run();
        }
    }

    /**
     * Returns the output's bounds in global compositor (logical) coordinates.
     */
    public Rectangle getBounds() {
        if (hasLogicalPosition && hasLogicalSize && logicalWidth > 0 && logicalHeight > 0) {
            return new Rectangle(logicalX, logicalY, logicalWidth, logicalHeight);
        }

        int width = modeWidth;
        int height = modeHeight;
        if (width > 0 && height > 0) {
            // wl_output.transform: 90, 270 and their flipped variants swap axes.
            if (transform == 1 || transform == 3 || transform == 5 || transform == 7) {
                int tmp = width;
                width = height;
                height = tmp;
            }
            int factor = Math.max(1, scale);
            width = Math.max(1, width / factor);
            height = Math.max(1, height / factor);
            return new Rectangle(geometryX, geometryY, width, height);
        }

        return new Rectangle(geometryX, geometryY, 0, 0);
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public Pointer getProxy() {
        return output;
    }

    public void destroy() {
        if (xdgOutput != null) {
            caller.callWithFlags(xdgOutput,
                    0, // zxdg_output_v1.destroy
                    null,
                    Math.max(1, xdgOutputVersion),
                    WaylandConstants.WL_MARSHAL_FLAG_DESTROY);
            xdgOutput = null;
        }
        if (output != null) {
            if (version >= 3) {
                caller.callWithFlags(output,
                        WaylandConstants.WL_OUTPUT_RELEASE,
                        null,
                        version,
                        WaylandConstants.WL_MARSHAL_FLAG_DESTROY);
            } else {
                lib.wl_proxy_destroy(output);
            }
        }
    }
}
