package com.ghzzz.bmw.nativeprefs;

import android.os.Bundle;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/** Process guard shared with the instrumentation fixture. No application or loader retained. */
public final class Install {
    public interface Bind { void after(Method method) throws Throwable; }
    private boolean installed;

    public synchronized boolean once(boolean enabled, boolean first, String expected, String pkg,
            String process, ClassLoader loader, String fragment, Bind bind) {
        if (installed || !enabled || !first || !expected.equals(pkg) || !expected.equals(process)
                || loader == null) return false;
        try {
            Class<?> type = Class.forName(fragment, false, loader);
            Method method = type.getDeclaredMethod("onCreatePreferences", Bundle.class, String.class);
            if (method.getReturnType() != void.class || !Modifier.isPublic(method.getModifiers())
                    || Modifier.isStatic(method.getModifiers()) || Modifier.isAbstract(method.getModifiers())) return false;
            bind.after(method);
            installed = true;
            return true;
        } catch (Throwable ignored) { return false; }
    }
}
