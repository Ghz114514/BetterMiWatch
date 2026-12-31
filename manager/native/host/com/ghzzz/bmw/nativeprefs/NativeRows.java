package com.ghzzz.bmw.nativeprefs;

import android.app.Activity;
import android.app.ActivityOptions;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Parcel;
import android.os.ResultReceiver;

import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Objects;

/** Lives only as long as the current screen. No hooks into general Activity or Preference methods. */
public final class NativeRows {
    public abstract static class Profile {
        final String home, manager, preference, row, toggle, permission;
        protected Profile(String home, String manager, String preference, String row, String toggle, String permission) {
            this.home = home; this.manager = manager; this.preference = preference;
            this.row = row; this.toggle = toggle; this.permission = permission;
        }
        public abstract boolean trusted(Activity a) throws Exception;
    }
    private static final String ROOT = "com.ghzzz.bmw.m.entry.v1";
    private final Activity activity;
    private final Object fragment, screen;
    private final Profile profile;
    private final ClassLoader loader;
    private final Class<?> pref;
    private final Method find, add, remove;
    private Object root, quick, wrist;
    private boolean currentQuick, currentWrist;
    private int generation;

    private NativeRows(Activity a, Object f, Object s, Profile p) throws Exception {
        activity = a; fragment = f; screen = s; profile = p;
        loader = f.getClass().getClassLoader();
        pref = type(p.preference);
        find = s.getClass().getMethod("findPreference", CharSequence.class);
        add = s.getClass().getMethod("addPreference", pref);
        remove = s.getClass().getMethod("removePreference", pref);
    }

    public static boolean attach(Object fragment, Profile p) {
        try {
            if (Build.VERSION.SDK_INT < 34 || Looper.myLooper() != Looper.getMainLooper()) return false;
            Activity a = (Activity) fragment.getClass().getMethod("getActivity").invoke(fragment);
            if (a == null || a.isFinishing() || a.isDestroyed() || !a.getClass().getName().equals(p.home)
                    || !p.trusted(a)) return false;
            Object screen = fragment.getClass().getMethod("getPreferenceScreen").invoke(fragment);
            NativeRows rows = new NativeRows(a, fragment, screen, p);
            if (rows.find.invoke(screen, ROOT) != null || !rows.managerReady()) return false;
            return rows.install();
        } catch (Throwable ignored) { return false; }
    }

    private Class<?> type(String name) throws ClassNotFoundException {
        return Class.forName(name, false, loader);
    }

    private boolean managerReady() throws Exception {
        PackageInfo manager = Bridge.signed(activity.getPackageManager(), profile.manager, Bridge.SIGNER);
        return manager.getLongVersionCode() == 5;
    }

    private boolean reviewReady() {
        try {
            if (profile.permission != null && activity.checkSelfPermission(profile.permission)
                    != PackageManager.PERMISSION_GRANTED) return false;
            ActivityInfo info = activity.getPackageManager().getActivityInfo(
                    new ComponentName(profile.manager, Bridge.REVIEW), 0);
            return info.exported && info.enabled && Objects.equals(profile.permission, info.permission);
        } catch (Throwable ignored) { return false; }
    }

    private Object item(String cls, String key, String title, String summary) throws Exception {
        Object row = type(cls).asSubclass(pref).getConstructor(Context.class).newInstance(activity);
        pref.getMethod("setPersistent", boolean.class).invoke(row, false);
        pref.getMethod("setKey", String.class).invoke(row, key);
        pref.getMethod("setTitle", CharSequence.class).invoke(row, title);
        summary(row, summary);
        return row;
    }

    private void summary(Object row, String text) throws Exception {
        pref.getMethod("setSummary", CharSequence.class).invoke(row, text);
    }

    private void listen(Object row, String id) throws Exception {
        boolean click = Bridge.READ.equals(id);
        String name = click ? "OnPreferenceClickListener" : "OnPreferenceChangeListener";
        Class<?> listener = type(pref.getName() + "$" + name);
        String callback = click ? "onPreferenceClick" : "onPreferenceChange";
        Method target = click ? listener.getMethod(callback, pref) : listener.getMethod(callback, pref, Object.class);
        if (target.getReturnType() != boolean.class) throw new NoSuchMethodException();
        Object proxy = Proxy.newProxyInstance(loader, new Class<?>[] {listener}, (self, method, args) -> {
            if (method.getName().equals("equals")) return self == args[0];
            if (method.getName().equals("hashCode")) return System.identityHashCode(self);
            if (method.getName().equals("toString")) return name;
            if (target.equals(method) && args[0] == row) {
                boolean old = Bridge.QUICK.equals(id) ? currentQuick : currentWrist;
                if (click || Boolean.valueOf(!old).equals(args[1])) request(id, old);
            }
            return click; // No optimistic switch change. Only accept manager readback.
        });
        pref.getMethod("set" + name, listener).invoke(row, proxy);
    }

    private boolean install() throws Exception {
        root = item(profile.row, ROOT, "BetterMiWatch", reviewReady() ? "查看管理器入口开关" : "打开独立管理器");
        listen(root, Bridge.READ);
        try {
            if (Boolean.TRUE.equals(add.invoke(screen, root))) return true;
        } catch (Throwable ignored) { }
        detach(root);
        return false;
    }

    private boolean live() throws Exception {
        return !activity.isDestroyed() && !activity.isFinishing()
                && fragment.getClass().getMethod("getActivity").invoke(fragment) == activity
                && fragment.getClass().getMethod("getPreferenceScreen").invoke(fragment) == screen
                && find.invoke(screen, ROOT) == root;
    }

    private void request(String id, boolean from) {
        try {
            if (!live() || !profile.trusted(activity) || !managerReady()) return;
            int token = ++generation;
            if (Build.VERSION.SDK_INT >= 34 && reviewReady()) {
                try {
                    Intent request = new Intent(Bridge.ACTION).setClassName(profile.manager, Bridge.REVIEW)
                            .putExtra(Bridge.KEY, id).putExtra(Bridge.FROM, from)
                            .putExtra(Bridge.REPLY, new Reply(this, token).transport());
                    activity.startActivityForResult(request, 0x4b37,
                            ActivityOptions.makeBasic().setShareIdentityEnabled(true).toBundle());
                    return;
                } catch (Throwable ignored) { }
            }
            standalone();
        } catch (Throwable ignored) { /* Missing/untrusted package: never redirect elsewhere. */ }
    }

    private void standalone() {
        try {
            if (live() && managerReady()) activity.startActivity(new Intent()
                    .setClassName(profile.manager, Bridge.MAIN));
        } catch (Throwable ignored) { }
    }

    private static final class Reply extends ResultReceiver {
        private final WeakReference<NativeRows> ref;
        private final int token;
        Reply(NativeRows rows, int generation) {
            super(new Handler(Looper.getMainLooper()));
            ref = new WeakReference<>(rows); token = generation;
        }
        // Cross the boundary with the framework Parcelable, never a host class name.
        ResultReceiver transport() {
            Parcel parcel = Parcel.obtain();
            try {
                writeToParcel(parcel, 0);
                parcel.setDataPosition(0);
                return ResultReceiver.CREATOR.createFromParcel(parcel);
            } finally { parcel.recycle(); }
        }
        @Override protected void onReceiveResult(int code, Bundle data) {
            NativeRows rows = ref.get();
            ref.clear();
            if (rows == null || code != Activity.RESULT_OK || data == null || token != rows.generation) return;
            try {
                if (!rows.live() || !rows.managerReady() || !rows.profile.trusted(rows.activity)) return;
                boolean q = data.getBoolean(Bridge.QUICK), w = data.getBoolean(Bridge.WRIST);
                if (q != data.getBoolean(Bridge.QUICK, true) || w != data.getBoolean(Bridge.WRIST, true)) return;
                rows.display(q, w);
            } catch (Throwable ignored) { }
        }
    }

    private Object toggle(String id, String title, boolean value) throws Exception {
        Object row = item(profile.toggle, ROOT + "." + id, title, "仅影响管理器");
        listen(row, id);
        check(row, value);
        return row;
    }

    private static void check(Object row, boolean value) throws Exception {
        row.getClass().getMethod("setChecked", boolean.class).invoke(row, value);
    }

    private void display(boolean q, boolean w) {
        try {
            currentQuick = q; currentWrist = w;
            if (quick == null) {
                if (find.invoke(screen, ROOT + "." + Bridge.QUICK) != null
                        || find.invoke(screen, ROOT + "." + Bridge.WRIST) != null) return;
                quick = toggle(Bridge.QUICK, "快捷启动入口", q);
                wrist = toggle(Bridge.WRIST, "腕返入口", w);
                if (!Boolean.TRUE.equals(add.invoke(screen, quick)) || !Boolean.TRUE.equals(add.invoke(screen, wrist)))
                    throw new IllegalStateException();
            } else {
                check(quick, q); check(wrist, w);
            }
            summary(root, "刷新或打开管理器");
        } catch (Throwable failed) {
            detach(wrist); detach(quick); wrist = quick = null;
            standalone();
        }
    }

    private void detach(Object row) {
        try {
            if (row != null) remove.invoke(screen, row);
        } catch (Throwable ignored) { }
    }
}
