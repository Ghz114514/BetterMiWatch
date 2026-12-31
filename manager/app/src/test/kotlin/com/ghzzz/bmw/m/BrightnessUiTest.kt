package com.ghzzz.bmw.m

import android.hardware.Sensor
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.Display
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowSensor
import org.robolectric.shadows.ShadowSensorManager
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w240dp-h240dp-round-watch-xhdpi")
@LooperMode(LooperMode.Mode.PAUSED)
class BrightnessUiTest {
    private fun children(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(children(view.getChildAt(i)))
    }

    private class Fixture(sensorPresent: Boolean = true) {
        val ctl: ActivityController<BrightnessActivity> =
            Robolectric.buildActivity(BrightnessActivity::class.java).create().start()
        val activity = ctl.get()
        val sensor = ShadowSensor.newInstance(Sensor.TYPE_LIGHT)
        val sensors = shadowOf(activity.getSystemService(SensorManager::class.java)!!)
        val display = shadowOf(activity.getSystemService(DisplayManager::class.java)!!.getDisplay(Display.DEFAULT_DISPLAY)!!)
        val power = shadowOf(activity.getSystemService(PowerManager::class.java)!!)
        init {
            if (sensorPresent) sensors.addSensor(sensor)
            display.setState(Display.STATE_ON)
            power.setIsInteractive(true)
            Settings.System.putInt(activity.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC)
            Settings.System.putInt(activity.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 173)
            ctl.resume().visible().windowFocusChanged(true)
        }
        fun startView(): TextView = texts().single { it.text == "开始 20 秒测量" }
        fun cancelView(): TextView = texts().single { it.text == "取消测量" }
        fun texts() = views(activity.window.decorView).filterIsInstance<TextView>()
        private fun views(view: View): Sequence<View> = sequence {
            yield(view)
            if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(views(view.getChildAt(i)))
        }
        fun start() {
            assertTrue(activity.hasWindowFocus())
            assertTrue(startView().performClick())
            assertEquals(1, sensors.listeners.size)
        }
        fun dispose() { ctl.pause().stop().destroy() }
    }

    @Test fun opensWithoutListenerAndOnlyReadsSettings() {
        val f = Fixture()
        assertTrue(f.sensors.listeners.isEmpty())
        assertTrue(f.texts().any { it.text.contains("自动") && it.text.contains("173") && it.text.contains("非当前实际输出") })
        f.start()
        f.cancelView().performClick()
        assertTrue(f.sensors.listeners.isEmpty())
        assertEquals(173, Settings.System.getInt(f.activity.contentResolver, Settings.System.SCREEN_BRIGHTNESS))
        assertEquals(Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC,
            Settings.System.getInt(f.activity.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE))
        f.dispose()
    }

    @Test fun focusLossAndPauseStopWithoutAutoRestart() {
        val f = Fixture()
        f.start()
        f.ctl.windowFocusChanged(false)
        assertTrue(f.sensors.listeners.isEmpty())
        f.ctl.windowFocusChanged(true)
        assertTrue(f.sensors.listeners.isEmpty())
        f.start()
        f.ctl.pause()
        assertTrue(f.sensors.listeners.isEmpty())
        f.ctl.resume().windowFocusChanged(true)
        assertTrue(f.sensors.listeners.isEmpty())
        f.dispose()
    }

    @Test fun timeoutEndsEvenWithoutSensorEvents() {
        val f = Fixture()
        f.start()
        shadowOf(Looper.getMainLooper()).idleFor(20, TimeUnit.SECONDS)
        assertTrue(f.sensors.listeners.isEmpty())
        assertTrue(f.texts().any { it.text.contains("测量结束") && it.text.contains("未收到") })
        f.dispose()
    }

    @Test fun screenOffOrRemovalStopsTheRead() {
        val f = Fixture()
        f.start()
        val listener = f.sensors.listeners.single() as DisplayManager.DisplayListener
        f.power.setIsInteractive(false)
        f.display.setState(Display.STATE_OFF)
        listener.onDisplayChanged(Display.DEFAULT_DISPLAY)
        assertTrue(f.sensors.listeners.isEmpty())
        // A stale callback must not begin another session.
        listener.onDisplayAdded(Display.DEFAULT_DISPLAY)
        assertTrue(f.sensors.listeners.isEmpty())
        f.dispose()
    }

    @Test fun invalidEventStopsAndLateSessionCannotAffectNewMeasurement() {
        val f = Fixture()
        f.start()
        val old = f.sensors.listeners.single()
        val e = ShadowSensorManager.createSensorEvent(1, Sensor.TYPE_LIGHT)
        e.sensor = f.sensor
        e.timestamp = 100_000_000L
        e.values[0] = Float.NaN
        old.onSensorChanged(e)
        assertTrue(f.sensors.listeners.isEmpty())
        f.start()
        old.onSensorChanged(e)
        assertEquals(1, f.sensors.listeners.size)
        f.dispose()
        assertTrue(f.sensors.listeners.isEmpty())
    }

    @Test fun failedRegistrationDoesNotLeaveListener() {
        val f = Fixture()
        f.sensors.setForceListenersToFail(true)
        f.startView().performClick()
        assertTrue(f.sensors.listeners.isEmpty())
        assertTrue(f.texts().any { it.text.contains("无法开始") })
        f.dispose()
    }

    @Test fun noLightSensorMakesSamplingUnavailable() {
        val f = Fixture(false)
        assertFalse(f.startView().isEnabled)
        assertTrue(f.sensors.listeners.isEmpty())
        assertTrue(f.texts().any { it.text.contains("默认光感 · 不可用") })
        f.dispose()
    }
}
