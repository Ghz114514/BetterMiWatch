package com.ghzzz.bmw.m

import android.os.Looper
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

    @Test fun firstWifiResumeRetainsTheLoadingPage() {
        val ctl = Robolectric.buildActivity(WifiActivity::class.java).create().start()
        val content = ctl.get().findViewById<ViewGroup>(android.R.id.content)
        val loading = content.getChildAt(0)
        ctl.resume()
        assertSame(loading, content.getChildAt(0))
        ctl.pause().stop().destroy()
    }
}
