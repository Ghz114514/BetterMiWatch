package com.ghzzz.bmw.m

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock

/** Compatibility repair. Never disable any component; the real manager is the only launcher. */
internal object LauncherVisibility {
    private const val OWNER = "com.ghzzz.bmw.m"
    private const val ALIAS = "$OWNER.SettingsLauncher"
    private const val MAIN = "$OWNER.ManagerActivity"
    private var verifiedUntil = -1L

    // Preserve the existing authenticated native route's one-shot token, not the old hide action.
    fun verifiedRoute(now: Long = SystemClock.elapsedRealtime()) {
        verifiedUntil = now + 10_000L
    }
    fun discardRoute() { verifiedUntil = -1L }
    fun consumeRoute(now: Long = SystemClock.elapsedRealtime()): Boolean {
        val until = verifiedUntil
        discardRoute()
        return until >= 0L && now <= until
    }

    /** The older app wrote only DISABLED. Do not modify unrelated externally disabled states. */
    fun legacyRepairState(actual: Int?): Boolean = actual == PackageManager.COMPONENT_ENABLED_STATE_DISABLED

    /** Allow the optional Settings row to be switched off only when the canonical launcher is real. */
    fun canonicalAvailable(context: Context): Boolean {
        if (context.packageName != OWNER) return false
        return try {
            val pm = context.packageManager
            val main = ComponentName(OWNER, MAIN)
            val app = pm.getApplicationInfo(OWNER, 0)
            val ai = pm.getActivityInfo(main, 0)
            val state = pm.getComponentEnabledSetting(main)
            app.enabled && app.uid == context.applicationInfo.uid &&
                ai.applicationInfo?.uid == app.uid && ai.packageName == OWNER && ai.name == MAIN &&
                ai.targetActivity == null && ai.enabled && ai.exported && ai.permission == null &&
                (state == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT ||
                    state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED) &&
                pm.getLaunchIntentForPackage(OWNER)?.component == main
        } catch (_: Exception) { false }
    }

    @JvmStatic
    fun recover(context: Context): Boolean = recover(context, BuildConfig.SETTINGS_ENTRY)

    internal fun recover(context: Context, enabledVariant: Boolean): Boolean {
        if (!enabledVariant || context.packageName != OWNER) return false
        return try {
            val pm = context.packageManager
            val legacy = ComponentName(OWNER, ALIAS)
            val info = pm.getActivityInfo(legacy, PackageManager.MATCH_DISABLED_COMPONENTS)
            // Exact older alias, our package, the same target, and our own UID.
            if (info.name != ALIAS || info.packageName != OWNER || !info.exported ||
                info.targetActivity != MAIN || info.applicationInfo?.uid != context.applicationInfo.uid)
                return false
            val current = pm.getComponentEnabledSetting(legacy)
            if (!legacyRepairState(current)) return false
            pm.setComponentEnabledSetting(legacy, PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
                PackageManager.DONT_KILL_APP)
            pm.getComponentEnabledSetting(legacy) == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
        } catch (_: Exception) { false }
    }
}