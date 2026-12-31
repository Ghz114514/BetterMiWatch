package com.ghzzz.bmw.m;
import android.content.pm.PackageManager;
import com.ghzzz.bmw.nativeprefs.Bridge;

final class Caller {
    static final String PKG = "com.ghzzz.bmw.hostfixture", ACTIVITY = PKG + ".Home", PERMISSION = null;
    static boolean allowed(PackageManager pm, int uid) throws Exception {
        return Bridge.signed(pm, PKG, Bridge.SIGNER).applicationInfo.uid == uid;
    }
}
