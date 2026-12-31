package com.ghzzz.bmw.nativeprefs;

import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import java.security.MessageDigest;
import java.util.Objects;

/** V2 is a single explicit navigation request. No reply, exported preferences or write commands. */
public final class Bridge {
    private Bridge() {}
    public static final String MANAGER = "com.ghzzz.bmw.m";
    public static final String ENTRY = MANAGER + ".SettingsEntryActivity";
    public static final String ACTION = MANAGER + ".OPEN_MANAGER_V2";
    public static final String CONTRACT = "bmw.settingsEntry";
    public static final int VERSION = 2;
    public static final String SIGNER = "4C04A837258EAF5C8793914BDFE6C042D2BF2CD200035EB29CCEDB659CC6BF33";
    public static final String PERMISSION = "android.permission.WRITE_SECURE_SETTINGS";

    public static Intent open(String manager) {
        return new Intent(ACTION).setClassName(manager, ENTRY);
    }

    public static boolean accepts(Intent intent, String manager) {
        if (intent == null || !ACTION.equals(intent.getAction())
                || !new ComponentName(manager, ENTRY).equals(intent.getComponent())
                || intent.getPackage() != null || intent.getSelector() != null || intent.getData() != null
                || intent.getType() != null || intent.getClipData() != null || intent.getCategories() != null
                // Android adds this bit for our excludeFromRecents activity, even to a zero-flag launch.
                || (intent.getFlags() & ~Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS) != 0) return false;
        return intent.getExtras() == null || intent.getExtras().isEmpty();
    }

    // 0.3.7 PackageTrust.signer + exact, dropping only the package-version restriction.
    public static boolean signer(Signature[] current, String sha256) throws Exception {
        if (current == null || current.length != 1 || current[0] == null || sha256.length() != 64) return false;
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(current[0].toByteArray());
        for (int i = 0; i < digest.length; ++i) {
            int j = i * 2;
            if ((digest[i] & 255) != Integer.parseInt(sha256.substring(j, j + 2), 16)) return false;
        }
        return true;
    }

    @SuppressWarnings("deprecation")
    public static PackageInfo signed(PackageManager pm, String pkg, String certificate)
            throws Exception {
        PackageInfo pi = pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES);
        ApplicationInfo app = pi.applicationInfo;
        if (!pkg.equals(pi.packageName) || app == null || !pkg.equals(app.packageName)
                || !app.enabled || (app.flags & ApplicationInfo.FLAG_SUSPENDED) != 0
                || pi.signingInfo == null || pi.signingInfo.hasMultipleSigners()
                || !signer(pi.signingInfo.getApkContentsSigners(), certificate)) throw new SecurityException();
        return pi;
    }

    public static boolean component(ActivityInfo ai, String pkg, String name, int uid, String permission) {
        return ai != null && ai.applicationInfo != null && ai.applicationInfo.uid == uid
                && pkg.equals(ai.applicationInfo.packageName) && pkg.equals(ai.packageName)
                && pkg.equals(ai.processName) && name.equals(ai.name) && ai.targetActivity == null
                && ai.enabled && ai.exported && Objects.equals(permission, ai.permission);
    }

    public static PackageInfo manager(PackageManager pm, String pkg, String permission) throws Exception {
        PackageInfo pi = signed(pm, pkg, SIGNER);
        ActivityInfo route = pm.getActivityInfo(new ComponentName(pkg, ENTRY), PackageManager.GET_META_DATA);
        if (!pkg.equals(pi.applicationInfo.processName)
                || !component(route, pkg, ENTRY, pi.applicationInfo.uid, permission)
                || route.metaData == null || route.metaData.getInt(CONTRACT) != VERSION)
            throw new SecurityException();
        return pi;
    }
}
