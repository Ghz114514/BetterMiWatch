package com.ghzzz.bmw.m

import android.content.ComponentName
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager

/** Public launcher routing only. No root, private extras, grants or installation. */
internal object InstalledShortcut {
    const val BAKASU = "com.resukisu.resukisu"
    const val WEAR_DIRTY_FRAG = "cc.star0.wear.dirtyfrag"
    const val SHIZUKU = "moe.shizuku.privileged.api"
    const val INSTALLER_X = "com.rosan.installer.x.revived"
    data class Route(val component: ComponentName, val uid: Int, val updateTime: Long, val actualLabel: String)
    data class Availability(val route: Route? = null, val missing: Boolean = false)
    fun allowed(pkg: String) = pkg == BAKASU || pkg == WEAR_DIRTY_FRAG || pkg == SHIZUKU || pkg == INSTALLER_X
    fun matches(a: ActivityInfo?, pkg: String, uid: Int): Boolean =
        allowed(pkg) && uid > 0 && a != null && a.packageName == pkg && a.name?.isNotBlank() == true &&
            a.enabled && a.exported && a.permission.isNullOrEmpty() && a.applicationInfo?.uid == uid &&
            a.applicationInfo?.enabled == true

    @Suppress("DEPRECATION")
    fun inspect(pm: PackageManager, pkg: String): Availability {
        val unavailable = Availability()
        if (!allowed(pkg)) return unavailable
        val installed = try {
            pm.getPackageInfo(pkg, 0)
        } catch (_: PackageManager.NameNotFoundException) {
            return Availability(missing = true)
        } catch (_: Exception) {
            return unavailable
        }
        return try {
            val app = installed.applicationInfo ?: return unavailable
            if (installed.packageName != pkg || app.packageName != pkg || !app.enabled ||
                app.flags and ApplicationInfo.FLAG_SUSPENDED != 0) return unavailable
            val query = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(pkg)
            val item = pm.queryIntentActivities(query, 0).singleOrNull()?.activityInfo ?: return unavailable
            if (!matches(item, pkg, app.uid)) return unavailable
            Availability(Route(ComponentName(pkg, item.name), app.uid, installed.lastUpdateTime, app.loadLabel(pm).toString().take(80)))
        } catch (_: Exception) {
            unavailable
        }
    }

    fun resolve(pm: PackageManager, pkg: String): Route? = inspect(pm, pkg).route

    fun open(pm: PackageManager, pkg: String, shown: Route): Intent? {
        if (resolve(pm, pkg) != shown) return null
        return Intent.makeMainActivity(shown.component).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
