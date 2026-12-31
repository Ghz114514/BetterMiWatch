package com.ghzzz.bmw.nativeprefs;

import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import java.security.MessageDigest;

/** V1 is deliberately not an RPC service. Only two local visibility flags may be reviewed. */
public final class Bridge {
    private Bridge() {}
    public static final String MANAGER = "com.ghzzz.bmw.m";
    public static final String REVIEW = MANAGER + ".GateReviewActivity";
    public static final String MAIN = MANAGER + ".ManagerActivity";
    public static final String ACTION = MANAGER + ".REVIEW_GATES_V1";
    public static final String QUICK = "quick_launch", WRIST = "wristback";
    public static final String READ = "show", KEY = "gate", FROM = "expected", REPLY = "reply";
    public static final String SIGNER = "4C04A837258EAF5C8793914BDFE6C042D2BF2CD200035EB29CCEDB659CC6BF33";
    public static final String PERMISSION = "android.permission.WRITE_SECURE_SETTINGS";

    public static PackageInfo signed(PackageManager pm, String pkg, String digest) throws Exception {
        PackageInfo info = pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES);
        if (!pkg.equals(info.packageName) || info.applicationInfo == null || !info.applicationInfo.enabled
                || info.signingInfo == null || info.signingInfo.hasMultipleSigners()) throw new SecurityException();
        Signature[] signs = info.signingInfo.getApkContentsSigners();
        if (signs.length != 1) throw new SecurityException();
        byte[] sha = MessageDigest.getInstance("SHA-256").digest(signs[0].toByteArray());
        for (int i = 0; i < sha.length; ++i)
            if ((sha[i] & 255) != Integer.parseInt(digest.substring(i * 2, i * 2 + 2), 16))
                throw new SecurityException();
        return info;
    }
}
