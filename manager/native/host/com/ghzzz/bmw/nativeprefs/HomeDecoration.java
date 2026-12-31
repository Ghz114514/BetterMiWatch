package com.ghzzz.bmw.nativeprefs;

import android.graphics.drawable.Drawable;
import java.lang.reflect.Method;

/** Best-effort decoration of our own row. Never mutate a host row or require decoration for navigation. */
final class HomeDecoration {
    static final String DEVICE_KEY = "pref_mainSystem";
    private final Method find, count, child, getOrder, setOrder, visible, setIcon;

    HomeDecoration(Class<?> pref, Class<?> group) {
        find = optional(group, "findPreference", pref, CharSequence.class);
        count = optional(group, "getPreferenceCount", int.class);
        child = optional(group, "getPreference", pref, int.class);
        getOrder = optional(pref, "getOrder", int.class);
        setOrder = optional(pref, "setOrder", void.class, int.class);
        visible = optional(pref, "isVisible", boolean.class);
        setIcon = optional(pref, "setIcon", void.class, Drawable.class);
    }

    private static Method optional(Class<?> owner, String name, Class<?> result, Class<?>... args) {
        try { return NativeRows.Contract.exact(owner, name, result, args); }
        catch (Throwable unavailable) { return null; }
    }

    /** Inspect only immediate children of this known Settings home, and our known resource key. */
    boolean place(Object screen, Object row) {
        if (find == null || count == null || child == null || getOrder == null || setOrder == null || visible == null)
            return false;
        try {
            Object anchor = find.invoke(screen, DEVICE_KEY);
            if (anchor == null || !Boolean.TRUE.equals(visible.invoke(anchor))) return false;
            int position = (Integer) getOrder.invoke(anchor);
            if (position >= Integer.MAX_VALUE - 1) return false;
            int size = (Integer) count.invoke(screen);
            if (size <= 0 || size > 128) return false;
            boolean direct = false;
            for (int i = 0; i < size; i++) {
                Object peer = child.invoke(screen, i);
                if (peer == anchor) { direct = true; continue; }
                if (peer == null) return false;
                int other = (Integer) getOrder.invoke(peer);
                // No reliable gap when another row shares either order. Append instead.
                if (other == position || other == position + 1) return false;
            }
            if (!direct) return false;
            // Only our new, unattached row is modified.
            setOrder.invoke(row, position + 1);
            return (Integer) getOrder.invoke(row) == position + 1;
        } catch (Throwable unavailable) { return false; }
    }

    boolean icon(Object row, Drawable drawable) {
        if (setIcon == null || drawable == null) return false;
        try { setIcon.invoke(row, drawable); return true; }
        catch (Throwable unavailable) { return false; }
    }
}
