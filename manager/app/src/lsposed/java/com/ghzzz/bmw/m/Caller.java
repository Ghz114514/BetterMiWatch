package com.ghzzz.bmw.m;
import android.content.pm.PackageManager;
import com.ghzzz.bmw.nativeprefs.Bridge;
import com.ghzzz.bmw.nativeprefs.Xiaomi;

final class Caller {
    static final String PKG = Xiaomi.PKG, ACTIVITY = Xiaomi.HOME, PERMISSION = Bridge.PERMISSION;
    static boolean allowed(PackageManager pm, int uid) throws Exception {
        return Xiaomi.valid(pm, uid);
    }
}
