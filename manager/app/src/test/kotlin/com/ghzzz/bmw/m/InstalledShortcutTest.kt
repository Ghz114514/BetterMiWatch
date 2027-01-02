package com.ghzzz.bmw.m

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
@Config(sdk=[35])
class InstalledShortcutTest {
    private val pm=RuntimeEnvironment.getApplication().packageManager
    private fun activity(pkg:String,name:String,permission:String?=null)=ActivityInfo().apply{
        packageName=pkg;this.name=name;enabled=true;exported=true;this.permission=permission
        applicationInfo=ApplicationInfo().apply{packageName=pkg;uid=10042;enabled=true}
    }
    @Test fun shizukuShortcutOnlyOpensItsPublicLauncher() {
        val pkg = InstalledShortcut.SHIZUKU
        assertTrue(InstalledShortcut.inspect(pm, pkg).missing)
        val actual = activity(pkg, pkg + ".Launcher").apply { targetActivity = pkg + ".Main" }
        shadowOf(pm).installPackage(PackageInfo().apply {
            packageName = pkg; applicationInfo = actual.applicationInfo; activities = arrayOf(actual)
            lastUpdateTime = 123L
        })
        val query = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(pkg)
        shadowOf(pm).addResolveInfoForIntent(query, ResolveInfo().apply { activityInfo = actual })
        val route = InstalledShortcut.resolve(pm, pkg)!!
        val request = InstalledShortcut.open(pm, pkg, route)!!
        assertEquals(Intent.ACTION_MAIN, request.action)
        assertEquals(setOf(Intent.CATEGORY_LAUNCHER), request.categories)
        assertEquals(actual.name, request.component?.className)
        assertNull(request.extras)
        assertTrue(ProjectionConfig.packageAllowed(pkg))
        assertFalse(InstalledShortcut.matches(activity(pkg, pkg + ".Private", "android.permission.WRITE_SECURE_SETTINGS"), pkg, 10042))
    }


    @Test fun installerXShortcutOnlyOpensItsPublicLauncher() {
        val pkg = InstalledShortcut.INSTALLER_X
        assertTrue(InstalledShortcut.inspect(pm, pkg).missing)
        val actual = activity(pkg, pkg + ".Launcher").apply { targetActivity = pkg + ".Main" }
        shadowOf(pm).installPackage(PackageInfo().apply {
            packageName = pkg; applicationInfo = actual.applicationInfo; activities = arrayOf(actual)
            lastUpdateTime = 123L
        })
        val query = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(pkg)
        shadowOf(pm).addResolveInfoForIntent(query, ResolveInfo().apply { activityInfo = actual })
        val route = InstalledShortcut.resolve(pm, pkg)!!
        val request = InstalledShortcut.open(pm, pkg, route)!!
        assertEquals(Intent.ACTION_MAIN, request.action)
        assertEquals(setOf(Intent.CATEGORY_LAUNCHER), request.categories)
        assertEquals(actual.name, request.component?.className)
        assertNull(request.data)
        assertNull(request.extras)
        assertFalse(InstalledShortcut.matches(activity(pkg, pkg + ".Private", "android.permission.INSTALL_PACKAGES"), pkg, 10042))
    }


    @Test fun onlyKnownPackagesAndExactEnabledPublicLauncher(){
        val pkg=InstalledShortcut.BAKASU
        val actual=activity(pkg,pkg+".RealLauncher")
        shadowOf(pm).installPackage(PackageInfo().apply{
            packageName=pkg;applicationInfo=actual.applicationInfo;activities=arrayOf(actual)
            lastUpdateTime=123L
        })
        val query=Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(pkg)
        shadowOf(pm).addResolveInfoForIntent(query,ResolveInfo().apply{activityInfo=actual})
        val route=InstalledShortcut.resolve(pm,pkg)!!
        assertEquals(actual.name,route.component.className)
        val request=InstalledShortcut.open(pm,pkg,route)!!
        assertEquals(Intent.ACTION_MAIN,request.action)
        assertEquals(setOf(Intent.CATEGORY_LAUNCHER),request.categories)
        assertEquals(route.component,request.component)
        assertNull(request.extras)
        assertNull(InstalledShortcut.resolve(pm,"com.unknown"))
        assertNull(InstalledShortcut.resolve(pm,InstalledShortcut.WEAR_DIRTY_FRAG)) // not installed fixture
        assertFalse(InstalledShortcut.matches(actual.apply{exported=false},pkg,10042))
        assertFalse(InstalledShortcut.matches(activity(pkg,pkg+".Protected","android.permission.WRITE_SECURE_SETTINGS"),pkg,10042))
        assertFalse(InstalledShortcut.matches(activity(pkg,pkg+".Disabled").apply{enabled=false},pkg,10042))
        val other=activity(pkg,pkg+".Second")
        shadowOf(pm).addResolveInfoForIntent(query,ResolveInfo().apply{activityInfo=other})
        assertNull(InstalledShortcut.resolve(pm,pkg))
        assertNull(InstalledShortcut.open(pm,pkg,route))
    }
}