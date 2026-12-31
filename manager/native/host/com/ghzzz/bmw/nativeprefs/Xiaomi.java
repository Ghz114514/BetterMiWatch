package com.ghzzz.bmw.nativeprefs;

import android.content.ComponentName;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;

/** The one supported Settings host. Validate the installed component and current signer, not OTA text. */
public final class Xiaomi {
    private Xiaomi() {}
    public static final String PKG = "com.xiaomi.miwear.settings";
    public static final String HOME = PKG + ".MainSettingsActivity";
    public static final String FRAGMENT = HOME + "$MainSettingsFragment";
    private static final String CERT = "ACD34B850C0F3D743E4E22F564A711AC4EF5DF9464296D490BFDCCE237C4E9FF";

    public static boolean platform() {
        return Build.VERSION.SDK_INT >= 35 && "grasslte".equals(Build.DEVICE);
    }

    public static boolean systemApp(ApplicationInfo app, int uid) {
        return uid == 1000 && app != null && app.uid == uid && app.enabled && PKG.equals(app.packageName)
                && PKG.equals(app.processName) && (app.flags & ApplicationInfo.FLAG_SYSTEM) != 0
                && (app.flags & ApplicationInfo.FLAG_SUSPENDED) == 0;
    }

    public static boolean valid(PackageManager pm, int uid) throws Exception {
        if (!platform() || uid != 1000) return false;
        PackageInfo info = Bridge.signed(pm, PKG, CERT);
        return systemApp(info.applicationInfo, uid)
                && pm.checkPermission(Bridge.PERMISSION, PKG) == PackageManager.PERMISSION_GRANTED
                && Bridge.component(pm.getActivityInfo(new ComponentName(PKG, HOME), 0), PKG, HOME, uid, null);
    }
}
