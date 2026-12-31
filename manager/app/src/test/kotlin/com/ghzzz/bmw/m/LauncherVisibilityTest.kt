package com.ghzzz.bmw.m

import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LauncherVisibilityTest {
    private val app = RuntimeEnvironment.getApplication()
    private val pm = app.packageManager
    private val owner = "com.ghzzz.bmw.m"
    private val main = ComponentName(owner, "$owner.ManagerActivity")
    private val alias = ComponentName(owner, "$owner.SettingsLauncher")
    private val application = ApplicationInfo().apply {
        packageName = owner
        processName = owner
        uid = 12345
        enabled = true
    }
    private val ctx = object : ContextWrapper(app) {
        override fun getPackageName() = owner
        override fun getApplicationInfo() = application
    }

    private fun install(aliasTarget: String = main.className) {
        val mainInfo = ActivityInfo().apply {
            name = main.className; packageName = owner; applicationInfo = application
            processName = owner; enabled = true; exported = true
        }
        val aliasInfo = ActivityInfo().apply {
            name = alias.className; packageName = owner; applicationInfo = application
            targetActivity = aliasTarget; processName = owner; enabled = true; exported = true
        }
        shadowOf(pm).installPackage(PackageInfo().apply {
            packageName = owner; applicationInfo = application; activities = arrayOf(mainInfo, aliasInfo)
        })
        val launchQuery = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(owner)
        shadowOf(pm).addResolveInfoForIntent(launchQuery, ResolveInfo().apply { activityInfo = mainInfo })
    }

    @Test fun disabledLegacyAliasCannotBlockCanonicalLauncherAndIsRestored() {
        install()
        pm.setComponentEnabledSetting(alias, PackageManager.COMPONENT_ENABLED_STATE_DISABLED, 0)
        // New manifest's only launcher is the original ManagerActivity, independent of old alias state.
        assertTrue(LauncherVisibility.canonicalAvailable(ctx))
        assertTrue(LauncherVisibility.recover(ctx, true))
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, pm.getComponentEnabledSetting(alias))
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, pm.getComponentEnabledSetting(main))
        assertTrue(LauncherVisibility.canonicalAvailable(ctx))
        assertFalse(LauncherVisibility.recover(ctx, true)) // no repeat writes
    }

    @Test fun freshInstallAndIndependentBuildDoNotModifyComponentState() {
        install()
        assertTrue(LauncherVisibility.canonicalAvailable(ctx))
        assertFalse(LauncherVisibility.recover(ctx, true))
        pm.setComponentEnabledSetting(alias, PackageManager.COMPONENT_ENABLED_STATE_DISABLED, 0)
        assertFalse(LauncherVisibility.recover(ctx, false))
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DISABLED, pm.getComponentEnabledSetting(alias))
        assertTrue(LauncherVisibility.canonicalAvailable(ctx))
    }

    @Test fun rejectsWrongAliasAndExternalDisableDoesNotLeakIntoCanonicalLauncher() {
        install("$owner.WifiActivity")
        pm.setComponentEnabledSetting(alias, PackageManager.COMPONENT_ENABLED_STATE_DISABLED, 0)
        assertFalse(LauncherVisibility.recover(ctx, true))
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DISABLED, pm.getComponentEnabledSetting(alias))
        assertFalse(LauncherVisibility.legacyRepairState(PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER))
        assertFalse(LauncherVisibility.legacyRepairState(PackageManager.COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED))
        pm.setComponentEnabledSetting(main, PackageManager.COMPONENT_ENABLED_STATE_DISABLED, 0)
        assertFalse(LauncherVisibility.canonicalAvailable(ctx))
    }

    @Test fun authenticatedRouteProofIsShortLivedAndSingleUse() {
        LauncherVisibility.discardRoute()
        assertFalse(LauncherVisibility.consumeRoute(100L))
        LauncherVisibility.verifiedRoute(100L)
        assertTrue(LauncherVisibility.consumeRoute(101L))
        assertFalse(LauncherVisibility.consumeRoute(102L))
        LauncherVisibility.verifiedRoute(100L)
        assertFalse(LauncherVisibility.consumeRoute(10_101L))
        LauncherVisibility.verifiedRoute(100L)
        LauncherVisibility.discardRoute()
        assertFalse(LauncherVisibility.consumeRoute(101L))
    }
}