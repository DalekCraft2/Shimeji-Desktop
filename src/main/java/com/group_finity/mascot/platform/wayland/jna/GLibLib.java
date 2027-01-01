package com.group_finity.mascot.platform.wayland.jna;

import com.sun.jna.Callback;
import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.NativeLong;
import com.sun.jna.Pointer;
import com.sun.jna.ptr.PointerByReference;

import java.util.Collections;

/**
 * Minimal JNA bindings for GLib ({@code libglib-2.0}), used for GVariant
 * parsing and the GLib main loop.
 * <p>
 * Only the functions needed by {@linkplain GioLib GIO D-Bus} are declared.
 */
public interface GLibLib extends Library {
    GLibLib INSTANCE = Native.load("glib-2.0", GLibLib.class, Collections.singletonMap(
            Library.OPTION_STRING_ENCODING, "UTF-8"));

    interface Source extends Callback {
        int invoke(Pointer data);
    }

    /** Trivial GLib call used to force library initialization before D-Bus calls. */
    String g_get_user_name();

    Pointer g_variant_parse(Pointer type, String text, Pointer limit, Pointer end,
            PointerByReference error);

    Pointer g_variant_type_new(String signature);

    void g_variant_type_free(Pointer type);

    Pointer g_variant_get_child_value(Pointer variant, NativeLong index);

    Pointer g_variant_lookup_value(Pointer variant, String key, Pointer expectedType);

    Pointer g_variant_get_string(Pointer variant, Pointer length);

    int g_variant_get_int32(Pointer variant);

    int g_variant_get_uint32(Pointer variant);

    void g_variant_unref(Pointer variant);

    void g_error_free(Pointer error);

    void g_strfreev(Pointer strings);

    Pointer g_main_loop_new(Pointer context, int running);

    void g_main_loop_run(Pointer loop);

    void g_main_loop_quit(Pointer loop);

    void g_main_loop_unref(Pointer loop);

    int g_timeout_add(int interval, Source callback, Pointer data);

    int g_idle_add(Source callback, Pointer data);

    int g_source_remove(int id);

    static String text(Pointer pointer) {
        return pointer == null ? null : pointer.getString(0, "UTF-8");
    }
}
