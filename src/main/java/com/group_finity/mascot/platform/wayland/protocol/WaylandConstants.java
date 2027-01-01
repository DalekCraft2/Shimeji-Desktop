package com.group_finity.mascot.platform.wayland.protocol;

/**
 * Wayland protocol constants: interface opcodes, interface versions, and enum values.
 * <p>
 * Values are taken from the wayland-protocols specifications:
 * {@code wayland.xml} and layer-shell {@code unstable/v1}.
 */
public interface WaylandConstants {

    // ------------------------------------------------------------------
    // Interface versions
    // ------------------------------------------------------------------

    int WL_DISPLAY_VERSION         = 1;
    int WL_REGISTRY_VERSION        = 1;
    int WL_CALLBACK_VERSION        = 1;
    int WL_COMPOSITOR_VERSION      = 4;
    int WL_SHM_VERSION             = 1;
    int WL_BUFFER_VERSION          = 1;
    int WL_SHM_POOL_VERSION        = 1;
    int WL_REGION_VERSION          = 1;
    int WL_SUBCOMPOSITOR_VERSION   = 1;
    int WL_SUBSURFACE_VERSION      = 1;
    int WL_OUTPUT_VERSION          = 4;
    int WL_SEAT_VERSION            = 1;
    int WL_POINTER_VERSION         = 1;
    int ZXDG_OUTPUT_MANAGER_V1_VERSION = 3;
    int ZXDG_OUTPUT_V1_VERSION     = 3;
    int ZWLR_LAYER_SHELL_V1_VERSION = 4;
    int ZWLR_LAYER_SURFACE_V1_VERSION = 4;

    // ------------------------------------------------------------------
    // wl_display opcodes
    // ------------------------------------------------------------------

    int WL_DISPLAY_GET_SYNC     = 0;
    int WL_DISPLAY_GET_REGISTRY = 1;

    // ------------------------------------------------------------------
    // wl_registry opcodes
    // ------------------------------------------------------------------

    int WL_REGISTRY_BIND = 0;

    // ------------------------------------------------------------------
    // wl_output opcodes
    // ------------------------------------------------------------------

    int WL_OUTPUT_RELEASE = 0;

    // ------------------------------------------------------------------
    // wl_seat opcodes and enums
    // ------------------------------------------------------------------

    int WL_SEAT_GET_POINTER  = 0;
    int WL_SEAT_GET_KEYBOARD = 1;
    int WL_SEAT_GET_TOUCH    = 2;
    int WL_SEAT_RELEASE      = 3;

    int WL_SEAT_CAPABILITY_POINTER  = 1 << 0;
    int WL_SEAT_CAPABILITY_KEYBOARD = 1 << 1;
    int WL_SEAT_CAPABILITY_TOUCH    = 1 << 2;

    // ------------------------------------------------------------------
    // wl_pointer opcodes and enums
    // ------------------------------------------------------------------

    int WL_POINTER_SET_CURSOR = 0;
    int WL_POINTER_RELEASE    = 1;

    int WL_POINTER_BUTTON_STATE_RELEASED = 0;
    int WL_POINTER_BUTTON_STATE_PRESSED  = 1;

    // Linux evdev button codes (linux/input-event-codes.h)
    int BTN_LEFT   = 0x110;
    int BTN_RIGHT  = 0x111;
    int BTN_MIDDLE = 0x112;

    // ------------------------------------------------------------------
    // wl_callback opcodes
    // ------------------------------------------------------------------

    int WL_CALLBACK_DONE = 0;

    // ------------------------------------------------------------------
    // wl_compositor opcodes
    // ------------------------------------------------------------------

    int WL_COMPOSITOR_CREATE_SURFACE = 0;
    int WL_COMPOSITOR_CREATE_REGION  = 1;

    // ------------------------------------------------------------------
    // wl_shm opcodes
    // ------------------------------------------------------------------

    int WL_SHM_CREATE_POOL = 0;
    int WL_SHM_RELEASE     = 1;

    // ------------------------------------------------------------------
    // wl_shm_pool opcodes
    // ------------------------------------------------------------------

    int WL_SHM_POOL_CREATE_BUFFER = 0;
    int WL_SHM_POOL_DESTROY       = 1;
    int WL_SHM_POOL_RESIZE        = 2;

    // ------------------------------------------------------------------
    // wl_buffer opcodes
    // ------------------------------------------------------------------

    int WL_BUFFER_DESTROY = 0;

    // ------------------------------------------------------------------
    // wl_surface opcodes
    // ------------------------------------------------------------------

    int WL_SURFACE_DESTROY          = 0;
    int WL_SURFACE_ATTACH           = 1;
    int WL_SURFACE_DAMAGE           = 2;
    int WL_SURFACE_FRAME            = 3;
    int WL_SURFACE_SET_OPAQUE_REGION = 4;
    int WL_SURFACE_SET_INPUT_REGION = 5;
    int WL_SURFACE_COMMIT           = 6;

    // ------------------------------------------------------------------
    // wl_region opcodes
    // ------------------------------------------------------------------

    int WL_REGION_DESTROY   = 0;
    int WL_REGION_ADD       = 1;
    int WL_REGION_SUBTRACT  = 2;

    // ------------------------------------------------------------------
    // wl_subcompositor opcodes
    // ------------------------------------------------------------------

    int WL_SUBCOMPOSITOR_DESTROY        = 0;
    int WL_SUBCOMPOSITOR_GET_SUBSURFACE = 1;

    // ------------------------------------------------------------------
    // wl_subsurface opcodes
    // ------------------------------------------------------------------

    int WL_SUBSURFACE_DESTROY      = 0;
    int WL_SUBSURFACE_SET_POSITION = 1;
    int WL_SUBSURFACE_PLACE_ABOVE  = 2;
    int WL_SUBSURFACE_PLACE_BELOW  = 3;
    int WL_SUBSURFACE_SET_SYNC     = 4;
    int WL_SUBSURFACE_SET_DESYNC   = 5;

    // ------------------------------------------------------------------
    // zwlr_layer_shell_v1 opcodes
    // ------------------------------------------------------------------

    int ZWLR_LAYER_SHELL_V1_GET_LAYER_SURFACE = 0;
    int ZWLR_LAYER_SHELL_V1_DESTROY           = 1;

    // ------------------------------------------------------------------
    // zwlr_layer_surface_v1 opcodes
    // ------------------------------------------------------------------

    int ZWLR_LAYER_SURFACE_V1_SET_SIZE                = 0;
    int ZWLR_LAYER_SURFACE_V1_SET_ANCHOR              = 1;
    int ZWLR_LAYER_SURFACE_V1_SET_EXCLUSIVE_ZONE      = 2;
    int ZWLR_LAYER_SURFACE_V1_SET_MARGIN              = 3;
    int ZWLR_LAYER_SURFACE_V1_SET_KEYBOARD_INTERACTIVITY = 4;
    int ZWLR_LAYER_SURFACE_V1_GET_POPUP               = 5;
    int ZWLR_LAYER_SURFACE_V1_ACK_CONFIGURE           = 6;
    int ZWLR_LAYER_SURFACE_V1_DESTROY                 = 7;
    int ZWLR_LAYER_SURFACE_V1_SET_LAYER               = 8;

    // ------------------------------------------------------------------
    // wl_shm pixel formats (wayland-scanner enum values)
    // ------------------------------------------------------------------

    int WL_SHM_FORMAT_ARGB8888 = 0;
    int WL_SHM_FORMAT_XRGB8888 = 1;

    // ------------------------------------------------------------------
    // zwlr_layer_shell_v1 layer enum
    // ------------------------------------------------------------------

    int ZWLR_LAYER_SHELL_V1_LAYER_BACKGROUND = 0;
    int ZWLR_LAYER_SHELL_V1_LAYER_BOTTOM     = 1;
    int ZWLR_LAYER_SHELL_V1_LAYER_TOP        = 2;
    int ZWLR_LAYER_SHELL_V1_LAYER_OVERLAY    = 3;

    // ------------------------------------------------------------------
    // zwlr_layer_surface_v1 anchor enum (bitmask)
    // ------------------------------------------------------------------

    int ZWLR_LAYER_SURFACE_V1_ANCHOR_NONE  = 0;
    int ZWLR_LAYER_SURFACE_V1_ANCHOR_TOP   = 1 << 0;
    int ZWLR_LAYER_SURFACE_V1_ANCHOR_BOTTOM= 1 << 1;
    int ZWLR_LAYER_SURFACE_V1_ANCHOR_LEFT  = 1 << 2;
    int ZWLR_LAYER_SURFACE_V1_ANCHOR_RIGHT = 1 << 3;

    // ------------------------------------------------------------------
    // wl_proxy marshal flags
    // ------------------------------------------------------------------

    int WL_MARSHAL_FLAG_DEFAULT = 0;
    int WL_MARSHAL_FLAG_DESTROY = 1;

    /** Alias kept for existing call sites. */
    int WL_PROXY_MARSHAL_FLAG_DEFAULT = WL_MARSHAL_FLAG_DEFAULT;

    // ------------------------------------------------------------------
    // xdg_shell opcodes (xdg-shell.xml, stable)
    // ------------------------------------------------------------------

    int XDG_WM_BASE_VERSION            = 6;
    int XDG_SURFACE_VERSION            = 6;
    int XDG_TOPLEVEL_VERSION           = 6;

    // xdg_wm_base opcodes
    int XDG_WM_BASE_DESTROY            = 0;
    int XDG_WM_BASE_CREATE_POSITIONER  = 1;
    int XDG_WM_BASE_GET_XDG_SURFACE    = 2;
    int XDG_WM_BASE_PONG               = 3;

    // xdg_wm_base events
    int XDG_WM_BASE_PING               = 0;

    // xdg_surface opcodes
    int XDG_SURFACE_DESTROY            = 0;
    int XDG_SURFACE_GET_TOPLEVEL       = 1;
    int XDG_SURFACE_GET_POPUP          = 2;
    int XDG_SURFACE_SET_WINDOW_GEOMETRY = 3;
    int XDG_SURFACE_ACK_CONFIGURE      = 4;

    // xdg_surface events
    int XDG_SURFACE_CONFIGURE          = 0;

    // xdg_toplevel opcodes
    int XDG_TOPLEVEL_DESTROY           = 0;
    int XDG_TOPLEVEL_SET_PARENT        = 1;
    int XDG_TOPLEVEL_SET_TITLE         = 2;
    int XDG_TOPLEVEL_SET_APP_ID        = 3;
    int XDG_TOPLEVEL_SHOW_WINDOW_MENU  = 4;
    int XDG_TOPLEVEL_MOVE              = 5;
    int XDG_TOPLEVEL_RESIZE            = 6;
    int XDG_TOPLEVEL_SET_MAX_SIZE      = 7;
    int XDG_TOPLEVEL_SET_MIN_SIZE      = 8;
    int XDG_TOPLEVEL_SET_MAXIMIZED     = 9;
    int XDG_TOPLEVEL_UNSET_MAXIMIZED   = 10;
    int XDG_TOPLEVEL_SET_FULLSCREEN    = 11;
    int XDG_TOPLEVEL_UNSET_FULLSCREEN  = 12;
    int XDG_TOPLEVEL_SET_MINIMIZED     = 13;

    // xdg_toplevel events
    int XDG_TOPLEVEL_CONFIGURE         = 0;
    int XDG_TOPLEVEL_CLOSE             = 1;
    int XDG_TOPLEVEL_CONFIGURE_BOUNDS  = 2;
    int XDG_TOPLEVEL_WM_CAPABILITIES   = 3;
}
