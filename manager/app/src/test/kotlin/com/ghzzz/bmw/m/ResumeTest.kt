package com.ghzzz.bmw.m

import android.os.Looper
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.ResolveInfo
import android.view.View
import android.view.ViewGroup
import kotlinx.coroutines.Job
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w240dp-h240dp-round-watch-xhdpi")
@LooperMode(LooperMode.Mode.PAUSED)
class ResumeTest {
    @Test fun unchangedResumeRetainsViewButStillReloadsAndRechecksGates() {
        val ctl = Robolectric.buildActivity(ManagerActivity::class.java).setup()
        val a = ctl.get()
        val content = a.findViewById<ViewGroup>(android.R.id.content)
        val job = a.javaClass.getDeclaredField("loading").apply { isAccessible = true }
        fun refreshed(): Job {
            val task = job.get(a) as Job
            repeat(250) {
                shadowOf(Looper.getMainLooper()).idleFor(5, TimeUnit.MILLISECONDS)
                if (task.isCompleted) {
                    assertFalse(task.isCancelled)
                    return task
                }
                Thread.sleep(4)
            }
            error("Refresh not completed")
        }
        val first = refreshed()
        val original = content.getChildAt(0)
        ctl.pause().resume()
        assertNotSame(first, refreshed())
        assertSame(original, content.getChildAt(0))
        ctl.pause()
        a.getSharedPreferences("entry_gates_v1", 0).edit().putBoolean(catalog.modules.first().id, false).apply()
        ctl.resume()
        refreshed()
        assertNotSame(original, content.getChildAt(0))
        ctl.pause().stop().destroy()
    }

    @Test fun shortcutInstallationRefreshesHomeEvenWhenModuleScansAreUnchanged() {
        val ctl = Robolectric.buildActivity(ManagerActivity::class.java).setup()
        val a = ctl.get()
        val content = a.findViewById<ViewGroup>(android.R.id.content)
        val job = a.javaClass.getDeclaredField("loading").apply { isAccessible = true }
        fun refreshed() {
            val task = job.get(a) as Job
            repeat(250) {
                shadowOf(Looper.getMainLooper()).idleFor(5, TimeUnit.MILLISECONDS)
                if (task.isCompleted) {
                    assertFalse(task.isCancelled)
                    return
                }
                Thread.sleep(4)
            }
            error("Refresh not completed")
        }
        fun shortcut(view: View): View? {
            if (view.contentDescription?.startsWith("BakaSU，") == true) return view
            if (view is ViewGroup) for (i in 0 until view.childCount) {
                shortcut(view.getChildAt(i))?.let { return it }
            }
            return null
        }
        refreshed()
        val old = content.getChildAt(0)
        ctl.windowFocusChanged(true)
        shadowOf(a.getSystemService(android.os.PowerManager::class.java)!!).setIsInteractive(true)
        shadowOf(a.getSystemService(android.app.KeyguardManager::class.java)!!).setIsDeviceLocked(false)
        assertTrue(shortcut(old)!!.isEnabled)
        assertTrue(shortcut(old)!!.contentDescription.contains("未安装"))
        assertTrue(shortcut(old)!!.performClick())
        val missing = shadowOf(a).nextStartedActivity
        assertEquals(ShortcutProjectActivity::class.java.name, missing.component?.className)
        assertEquals(InstalledShortcut.BAKASU, missing.getStringExtra(ShortcutProjectActivity.PROJECT))
        ctl.pause()
        val pkg = InstalledShortcut.BAKASU
        val actual = ActivityInfo().apply {
            packageName = pkg
            name = "$pkg.RealLauncher"
            enabled = true
            exported = true
            applicationInfo = ApplicationInfo().apply {
                packageName = pkg
                uid = 10042
                enabled = true
                nonLocalizedLabel = "BakaSU"
            }
        }
        val pm = a.packageManager
        shadowOf(pm).installPackage(PackageInfo().apply {
            packageName = pkg
            applicationInfo = actual.applicationInfo
            activities = arrayOf(actual)
            lastUpdateTime = 123L
        })
        val query = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(pkg)
        shadowOf(pm).addResolveInfoForIntent(query, ResolveInfo().apply { activityInfo = actual })
        ctl.resume()
        refreshed()
        val current = content.getChildAt(0)
        assertNotSame(old, current)
        ctl.windowFocusChanged(true)
        assertTrue(shortcut(current)!!.isEnabled)
        assertFalse(shortcut(current)!!.contentDescription.contains("未安装"))
        assertTrue(shortcut(current)!!.performClick())
        val installed = shadowOf(a).nextStartedActivity
        assertEquals(Intent.ACTION_MAIN, installed.action)
        assertEquals(actual.name, installed.component?.className)
        assertNull(installed.extras)
        val update = findDescription(current, "系统手动更新，下载与原生更新")
        assertNotNull(update)
        assertTrue(update!!.performClick())
        assertEquals(OtaActivity::class.java.name, shadowOf(a).nextStartedActivity.component?.className)
        val about = findDescription(current, "关于")
        assertNotNull(about)
        assertTrue(about!!.performClick())
        assertEquals(AboutActivity::class.java.name, shadowOf(a).nextStartedActivity.component?.className)
        ctl.pause().stop().destroy()
    }

    private fun findDescription(view: View, description: String): View? {
        if (view.contentDescription?.toString() == description) return view
        if (view is ViewGroup) for (i in 0 until view.childCount) {
            findDescription(view.getChildAt(i), description)?.let { return it }
        }
        return null
    }

    @Test fun firstWifiResumeRetainsTheLoadingPage() {
        val ctl = Robolectric.buildActivity(WifiActivity::class.java).create().start()
        val content = ctl.get().findViewById<ViewGroup>(android.R.id.content)
        val loading = content.getChildAt(0)
        ctl.resume()
        assertSame(loading, content.getChildAt(0))
        ctl.pause().stop().destroy()
    }
}
