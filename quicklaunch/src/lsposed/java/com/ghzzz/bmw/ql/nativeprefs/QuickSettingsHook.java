package com.ghzzz.bmw.ql.nativeprefs;

import android.os.Process;
import com.ghzzz.bmw.ql.BuildConfig;
import com.ghzzz.bmw.ql.identity.Caller;
import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/** Legacy API entry. No system_server, launcher, key, activity or preference base-class hook. */
public final class QuickSettingsHook implements IXposedHookLoadPackage {
    private static final AttachGuard GUARD = new AttachGuard();

    @Override public void handleLoadPackage(XC_LoadPackage.LoadPackageParam p) {
        try {
            if (!Caller.PKG.equals(p.packageName) || !Caller.platform()
                    || !Caller.systemApp(p.appInfo, Process.myUid())) return;
            GUARD.install(Caller.PKG, p.packageName, p.processName, p.isFirstApplication, p.classLoader,
                    Caller.FRAGMENT, method -> {
                if (XposedBridge.hookMethod(method, new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam call) {
                        try {
                            if (call.hasThrowable() || call.thisObject == null
                                    || call.thisObject.getClass() != method.getDeclaringClass()) return;
                            HomeRows.attach(call.thisObject, new HomeRows.Profile(
                                    Caller.HOME, QuickWire.APP, BuildConfig.VERSION_CODE, BuildConfig.VERSION_NAME,
                                    Caller.PERMISSION, "androidx.preference.Preference",
                                    Caller.PKG + ".RestrictedWearPreference",
                                    Caller.PKG + ".RestrictedWearSwitchPreference",
                                    a -> Caller.allowed(a.getPackageManager(), Process.myUid())));
                        } catch (Throwable ignored) { /* Preserve the original host result, even on linkage errors. */ }
                    }
                }) == null) throw new IllegalStateException();
            });
        } catch (Throwable ignored) { /* No fallback hook outside the verified Settings path. */ }
    }
}
