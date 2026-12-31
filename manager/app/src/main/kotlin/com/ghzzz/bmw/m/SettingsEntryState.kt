package com.ghzzz.bmw.m

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

/** Only the manager's own optional component. Its actual enabled state is the only stored setting. */
internal object SettingsEntryState {
    private fun route(context: Context) = ComponentName(context.packageName, "com.ghzzz.bmw.m.SettingsEntryActivity")

    fun read(context: Context): Boolean? {
        if (!BuildConfig.SETTINGS_ENTRY) return null
        return try {
            when (context.packageManager.getComponentEnabledSetting(route(context))) {
                PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED -> false
                else -> null
            }
        } catch (_: RuntimeException) { null }
    }

    fun flip(context: Context, expected: Boolean): Boolean {
        if (read(context) != expected || (expected && (!LauncherVisibility.canonicalAvailable(context) || ProjectionConfig.managerSettingsMustRemain(context)))) return false
        return try {
            context.packageManager.setComponentEnabledSetting(route(context),
                if (expected) PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                else PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, PackageManager.DONT_KILL_APP)
            read(context) == !expected
        } catch (_: RuntimeException) { false }
    }
}
