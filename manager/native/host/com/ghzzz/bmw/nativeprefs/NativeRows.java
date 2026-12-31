package com.ghzzz.bmw.nativeprefs;

import android.app.Activity;
import android.app.ActivityOptions;
import android.app.Application;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Looper;

import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Iterator;

/** Public host Preference ABI, resolved once per eligible loader. No resources from the module. */
public final class NativeRows implements Application.ActivityLifecycleCallbacks {
    public abstract static class Profile {
        final String home, manager, preference, row, permission;
        // Keep the six-argument constructor for the separate 0.3.7 coexistence fixture.
        protected Profile(String home, String manager, String preference, String row, String unused, String permission) {
            this.home = home; this.manager = manager; this.preference = preference;
            this.row = row; this.permission = permission;
        }
        public abstract boolean trusted(Activity a) throws Exception;
    }

    static final String ROOT = "com.ghzzz.bmw.m.entry.v1";
    static final class Contract {
        final Profile profile;
        final Class<?> page, listener;
        final Method activity, screen, find, add, remove, key, title, summary, persistent, listen, click;
        final Constructor<?> create;
        final HomeDecoration decoration;
        Contract(Class<?> page, Profile p) throws Exception {
            profile = p; this.page = page;
            ClassLoader loader = page.getClassLoader();
            Class<?> pref = Class.forName(p.preference, false, loader);
            Class<?> row = Class.forName(p.row, false, loader).asSubclass(pref);
            listener = Class.forName(p.preference + "$OnPreferenceClickListener", false, loader);
            if (!listener.isInterface() || Modifier.isAbstract(row.getModifiers())
                    || !Modifier.isPublic(row.getModifiers())) throw new NoSuchMethodException();
            create = row.getConstructor(Context.class);
            activity = instance(page, "getActivity");
            screen = instance(page, "getPreferenceScreen");
            Class<?> group = screen.getReturnType();
            if (!Activity.class.isAssignableFrom(activity.getReturnType()) || !pref.isAssignableFrom(group))
                throw new NoSuchMethodException();
            find = exact(group, "findPreference", pref, CharSequence.class);
            add = exact(group, "addPreference", boolean.class, pref);
            remove = exact(group, "removePreference", boolean.class, pref);
            persistent = exact(pref, "setPersistent", void.class, boolean.class);
            key = exact(pref, "setKey", void.class, String.class);
            title = exact(pref, "setTitle", void.class, CharSequence.class);
            summary = exact(pref, "setSummary", void.class, CharSequence.class);
            listen = exact(pref, "setOnPreferenceClickListener", void.class, listener);
            click = exact(listener, "onPreferenceClick", boolean.class, pref);
            decoration = new HomeDecoration(pref, group);
        }
        static Method instance(Class<?> owner, String name, Class<?>... args) throws Exception {
            Method method = owner.getMethod(name, args);
            if (Modifier.isStatic(method.getModifiers())) throw new NoSuchMethodException(name);
            return method;
        }
        static Method exact(Class<?> owner, String name, Class<?> result, Class<?>... args) throws Exception {
            Method method = instance(owner, name, args);
            if (method.getReturnType() != result) throw new NoSuchMethodException(name);
            return method;
        }
    }

    /** The process registry holds no strong reference to a screen or activity. */
    static final class Pages {
        private final Contract api;
        private final ArrayList<WeakReference<NativeRows>> open = new ArrayList<>();
        private boolean closed;
        Pages(Contract api) { this.api = api; }

        boolean created(Object page, boolean failed) {
            if (closed || failed || page == null || page.getClass() != api.page
                    || Build.VERSION.SDK_INT < 34 || Looper.myLooper() != Looper.getMainLooper())
                return Trace.reject("skip-page");
            String stage = "host-activity";
            try {
                Activity a = (Activity) api.activity.invoke(page);
                if (a == null || a.isDestroyed() || a.isFinishing() || !a.getClass().getName().equals(api.profile.home))
                    return Trace.reject(stage);
                stage = "host-trust";
                if (!api.profile.trusted(a)) return Trace.reject(stage);
                if (api.profile.permission != null
                        && a.checkSelfPermission(api.profile.permission) != PackageManager.PERMISSION_GRANTED)
                    return Trace.reject("host-permission");
                stage = "screen";
                Object screen = api.screen.invoke(page);
                if (screen == null) return Trace.reject(stage);
                for (Iterator<WeakReference<NativeRows>> it = open.iterator(); it.hasNext();) {
                    NativeRows prior = it.next().get();
                    if (prior == null || prior.closed) { it.remove(); continue; }
                    if (prior.screen == screen && prior.activity == a && prior.page == page) {
                        // Settings may rebuild the list in place after creating preferences.
                        if (prior.root != null && api.find.invoke(screen, ROOT) == prior.root) return false;
                        return prior.refresh(true);
                    }
                    if (prior.activity == a) { prior.close(); it.remove(); }
                }
                if (api.find.invoke(screen, ROOT) != null) return Trace.reject("existing-key");
                stage = "lifecycle";
                NativeRows rows = new NativeRows(a, page, screen, api);
                a.registerActivityLifecycleCallbacks(rows);
                open.add(new WeakReference<>(rows));
                return rows.refresh(true);
            } catch (Throwable ignored) { return Trace.reject(stage); }
        }

        void close() {
            closed = true;
            for (WeakReference<NativeRows> ref : open) {
                NativeRows rows = ref.get();
                if (rows != null) rows.close();
            }
            open.clear();
        }
    }

    /** Compatibility entry for the existing combined SDK fixture. */
    public static boolean attach(Object page, Profile profile) {
        try { return new Pages(new Contract(page.getClass(), profile)).created(page, false); }
        catch (Throwable ignored) { return false; }
    }

    private final Activity activity;
    private final Object page, screen;
    private final Contract api;
    private Object root;
    private int uid;
    private long update;
    private boolean closed, paused, launching;

    private NativeRows(Activity a, Object page, Object screen, Contract api) {
        activity = a; this.page = page; this.screen = screen; this.api = api;
    }

    private PackageInfo target(boolean justVerified) throws Exception {
        Profile p = api.profile;
        if (closed || activity.isDestroyed() || activity.isFinishing()
                || api.activity.invoke(page) != activity || api.screen.invoke(page) != screen
                || (!justVerified && (!p.trusted(activity) || (p.permission != null
                && activity.checkSelfPermission(p.permission) != PackageManager.PERMISSION_GRANTED))))
            throw new SecurityException();
        return Bridge.manager(activity.getPackageManager(), p.manager, p.permission);
    }

    // 0.3.7 HomeRows append/detach, bound to the pre-checked contract.
    private void append(Object row, String key) throws Exception {
        if (api.find.invoke(screen, key) != null || !Boolean.TRUE.equals(api.add.invoke(screen, row))
                || api.find.invoke(screen, key) != row) throw new IllegalStateException();
    }

    private void detach(Object row, String key) {
        try {
            if (row != null && api.find.invoke(screen, key) == row) api.remove.invoke(screen, row);
        } catch (Throwable ignored) { /* Never remove a foreign row. */ }
    }

    private boolean refresh(boolean justVerified) {
        String stage = "manager-check";
        try {
            PackageInfo pi = target(justVerified);
            stage = "find";
            Object current = api.find.invoke(screen, ROOT);
            if (root != null && root == current && uid == pi.applicationInfo.uid && update == pi.lastUpdateTime)
                return false;
            detach();
            if (api.find.invoke(screen, ROOT) != null) return Trace.reject("existing-key");
            stage = "row-create";
            Object item = api.create.newInstance(activity);
            api.persistent.invoke(item, false);
            api.key.invoke(item, ROOT);
            api.title.invoke(item, "BetterMiWatch");
            // No subtitle. Keep the native title, decoration and click listener below.
            boolean placed = api.decoration.place(screen, item);
            Trace.note(placed ? "row-anchor" : "row-anchor-fallback");
            try {
                if (pi.applicationInfo.icon != 0 && api.decoration.icon(item,
                        activity.getPackageManager().getApplicationIcon(pi.applicationInfo))) Trace.note("row-logo");
                else Trace.note("row-logo-fallback");
            } catch (Throwable unavailable) { Trace.note("row-logo-fallback"); }
            Object listener = Proxy.newProxyInstance(api.page.getClassLoader(), new Class<?>[]{api.listener},
                    (self, method, args) -> {
                        if (api.click.equals(method)) {
                            if (args[0] == item && root == item) open();
                            return true;
                        }
                        if ("equals".equals(method.getName())) return self == args[0];
                        if ("hashCode".equals(method.getName())) return System.identityHashCode(self);
                        return "BetterMiWatch";
                    });
            api.listen.invoke(item, listener);
            uid = pi.applicationInfo.uid; update = pi.lastUpdateTime; root = item;
            stage = "row-append";
            append(item, ROOT);
            Trace.note("row-added");
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            detach(); return Trace.reject("component-disabled-or-invisible");
        } catch (SecurityException e) {
            detach(); return Trace.reject("manager-trust-or-stale");
        } catch (Throwable ignored) { detach(); return Trace.reject(stage); }
    }

    private void open() {
        if (Build.VERSION.SDK_INT < 34 || paused || launching || closed || !activity.hasWindowFocus()) return;
        try {
            PackageInfo pi = target(false);
            if (api.find.invoke(screen, ROOT) != root || uid != pi.applicationInfo.uid || update != pi.lastUpdateTime) {
                refresh(false);
                return;
            }
            launching = true;
            activity.startActivityForResult(Bridge.open(api.profile.manager), 0x4b37,
                    ActivityOptions.makeBasic().setShareIdentityEnabled(true).toBundle());
            Trace.note("open-sent");
        } catch (Throwable ignored) { Trace.note("open-error"); launching = false; detach(); }
    }

    private void detach() {
        Object old = root;
        root = null;
        if (old == null) return;
        try { api.listen.invoke(old, new Object[] {null}); } catch (Throwable ignored) {}
        detach(old, ROOT);
    }

    private void close() {
        closed = true;
        detach();
        try { activity.unregisterActivityLifecycleCallbacks(this); } catch (Throwable ignored) {}
    }

    @Override public void onActivityPaused(Activity a) { paused = true; }
    @Override public void onActivityResumed(Activity a) {
        if (paused && !closed) {
            paused = false; launching = false;
            refresh(false);
        }
    }
    @Override public void onActivityDestroyed(Activity a) { close(); }
    @Override public void onActivityCreated(Activity a, Bundle b) {}
    @Override public void onActivityStarted(Activity a) {}
    @Override public void onActivityStopped(Activity a) {}
    @Override public void onActivitySaveInstanceState(Activity a, Bundle b) {}
}
