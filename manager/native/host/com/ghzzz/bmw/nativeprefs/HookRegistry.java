package com.ghzzz.bmw.nativeprefs;

import java.util.LinkedHashMap;
import java.util.Map;

/** Compiled allowlist for one trusted process. No class names or registration commands from IPC. */
public final class HookRegistry implements AutoCloseable {
    public interface Binding { void close() throws Throwable; }
    public interface Feature {
        boolean supported() throws Throwable;
        Binding install() throws Throwable;
    }
    public enum Result { STARTED, ALREADY_RUNNING, DISABLED, UNSUPPORTED, FAILED, UNKNOWN }
    private final Map<String, Feature> catalog = new LinkedHashMap<>();
    private final Map<String, Binding> active = new LinkedHashMap<>();

    public synchronized boolean register(String id, Feature feature) {
        if (id == null || id.isEmpty() || feature == null || catalog.containsKey(id)) return false;
        catalog.put(id, feature);
        return true;
    }

    public synchronized Result start(String id, boolean enabled) {
        Feature feature = catalog.get(id);
        if (feature == null) return Result.UNKNOWN;
        if (!enabled) { stop(id); return Result.DISABLED; }
        if (active.containsKey(id)) return Result.ALREADY_RUNNING;
        try {
            if (!feature.supported()) return Result.UNSUPPORTED;
            Binding binding = feature.install();
            if (binding == null) return Result.FAILED;
            active.put(id, binding);
            return Result.STARTED;
        } catch (ClassNotFoundException | NoClassDefFoundError e) {
            Trace.note("missing-class"); return Result.FAILED;
        } catch (ReflectiveOperationException e) {
            Trace.note("incompatible-interface"); return Result.FAILED;
        } catch (Throwable ignored) { Trace.note("feature-error"); return Result.FAILED; }
    }

    public synchronized void stop(String id) {
        Binding old = active.remove(id);
        if (old != null) {
            try { old.close(); } catch (Throwable ignored) { /* Isolate the feature's cleanup. */ }
        }
    }

    @Override public synchronized void close() {
        for (String id : active.keySet().toArray(new String[0])) stop(id);
    }
}
