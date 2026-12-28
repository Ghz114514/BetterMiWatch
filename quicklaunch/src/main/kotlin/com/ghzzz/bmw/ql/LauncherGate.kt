package com.ghzzz.bmw.ql

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.PermissionInfo
import android.os.Build
import android.provider.Settings

/** The gate on the activity is enforced by Android before this process can receive an Intent.
 * Extras and getReferrer() are untrusted routing hints and can only rule out a candidate. */
internal object LauncherGate {
    const val HOME = "com.xiaomi.miwear.home"
    const val PERMISSION = "$HOME.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"
    const val REASON = "reason"
    const val POWER = "miwear.intent.extra.QUICK_LAUNCH_FROM_POWER_KEY"

    // The audited 480px power-key animation provides a 100px launch rectangle, extending
    // beyond the right edge. This is a filter for unwanted deliveries, never a proof of origin.
    fun rejection(activity: Activity, i: Intent, reentry: Boolean): String? = runCatching {
        when {
            reentry -> "REENTRY"
            i.action != Intent.ACTION_MAIN || i.categories != setOf(Intent.CATEGORY_LAUNCHER) -> "ACTION"
            i.component != ComponentName(activity, QuickEntryActivity::class.java) -> "COMPONENT"
            i.`package` != null && i.`package` != activity.packageName -> "PACKAGE"
            i.flags != (Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS) -> "FLAGS"
            i.data != null || i.type != null || i.identifier != null -> "DATA"
            i.clipData != null || i.selector != null -> "NESTED"
            i.sourceBounds != android.graphics.Rect(401,302,501,402) -> "BOUNDS"
            i.extras?.keySet() != setOf(REASON, POWER) -> "FIELDS"
            i.getStringExtra(REASON) != "single_click_power_key" || !i.getBooleanExtra(POWER, false) -> "VALUE"
            else -> null
        }
    }.getOrElse { "UNREADABLE" }

    fun referrerKind(a: Activity): String = runCatching {
        when (a.referrer?.toString()) {
            "android-app://android" -> "OS"
            "android-app://$HOME" -> "HOME"
            null -> "NONE"
            else -> "OTHER"
        }
    }.getOrDefault("INVALID")

    fun matchesVersion(): Boolean = Build.VERSION.SDK_INT == 35 &&
        Build.DEVICE == "grasslte" && Build.VERSION.INCREMENTAL == "OS4.0.196.0.VOFAECNXM"

    @Suppress("DEPRECATION")
    fun check(app: QuickLaunchApp): Boolean {
        if (!BuildConfig.PROBE || !matchesVersion()) return false
        val pm = app.packageManager
        val result = runCatching {
            val gate = pm.getPermissionInfo(PERMISSION, 0)
            val home = pm.getPackageInfo(HOME, 0)
            val entry = pm.getActivityInfo(ComponentName(app, QuickEntryActivity::class.java), 0)
            val system = (home.applicationInfo?.flags ?: 0) and ApplicationInfo.FLAG_SYSTEM != 0
            when {
                entry.permission != PERMISSION || !entry.enabled || !entry.exported -> "ENTRY"
                gate.packageName != HOME || gate.protection != PermissionInfo.PROTECTION_SIGNATURE ||
                    gate.protectionFlags != 0 -> "OWNER"
                !system || home.longVersionCode != 601003L -> "HOME"
                pm.checkSignatures(HOME, "android") != PackageManager.SIGNATURE_MATCH -> "SIGNER"
                pm.checkPermission(PERMISSION, HOME) != PackageManager.PERMISSION_GRANTED -> "HOLDER"
                !bound(app) -> "MAPPING"
                else -> "OK"
            }
        }.getOrElse { if (it is SecurityException) "DENIED" else "ERROR" }
        app.record("HOME_GATE $result")
        return result == "OK"
    }

    fun bound(app: Context): Boolean {
        val resolver = app.contentResolver
        val pkg = Settings.Global.getString(resolver, "single_press_on_power_target_package")
        val full = Settings.Global.getString(resolver, "single_press_on_power_target_activity")
        return pkg == app.packageName && full == ComponentName(app, QuickEntryActivity::class.java).flattenToString()
    }
}
