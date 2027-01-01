package com.ghzzz.bmw.m

import android.content.ComponentName
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager

/** Read-only public launcher inventory. It does not participate in selection or projection. */
internal data class VisibleLauncherEntry(val component: ComponentName, val label: String, val reason: String)
internal data class VisibleLauncherInventory(val entries: List<VisibleLauncherEntry> = emptyList(), val readable: Boolean = true) {
    companion object {
        @Suppress("DEPRECATION")
        fun read(pm: PackageManager, choices: List<ProjectionConfig.Candidate>): VisibleLauncherInventory {
            return try {
                val routes = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                val allowed = choices.map { it.component() }.toSet()
                val entries = routes.mapNotNull { route ->
                    val a = route.activityInfo ?: return@mapNotNull null
                    if (a.packageName.isNullOrBlank() || a.name.isNullOrBlank()) return@mapNotNull null
                    val c = ComponentName(a.packageName, a.name)
                    if (c in allowed) return@mapNotNull null
                    val label = runCatching { route.loadLabel(pm)?.toString() }.getOrNull()?.takeIf { it.isNotBlank() } ?: c.packageName
                    val flags = a.applicationInfo?.flags ?: 0
                    val reason = when {
                        !ProjectionConfig.packageAllowed(c.packageName) ||
                            flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0 ->
                            "系统、权限或恢复入口"
                        a.targetActivity != null -> "桌面入口别名尚未验证"
                        else -> "入口身份或可恢复性尚未验证"
                    }
                    VisibleLauncherEntry(c, label, reason)
                }.distinctBy { it.component }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.label })
                VisibleLauncherInventory(entries)
            } catch (_: Exception) { VisibleLauncherInventory(readable = false) }
        }
    }
}
