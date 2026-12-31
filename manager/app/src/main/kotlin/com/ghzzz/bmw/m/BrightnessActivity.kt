package com.ghzzz.bmw.m

import android.app.Activity
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.view.Display
import android.view.MotionEvent
import android.widget.TextView
import java.util.Locale

/** Reads public settings and one light sensor only. Never changes brightness or uses a system hook. */
class BrightnessActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var page: RoundPage
    private lateinit var settingsLabel: TextView
    private lateinit var sensorLabel: TextView
    private lateinit var sampleLabel: TextView
    private lateinit var measureButton: TextView
    private var resumed = false
    private var active: Measurement? = null
    private var cleanupUnconfirmed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        page = RoundPage(this).apply {
            heading("自动亮度诊断")
            note("只读诊断 · 不修改亮度", accent = true)
            settingsLabel = note("系统亮度设置 · 读取中")
            sampleLabel = note("未开始测量")
            measureButton = button("开始 20 秒测量") {
                if (active != null) finishMeasurement("已取消") else beginMeasurement()
            }
            note("仅亮屏前台采样；息屏、离开、取消或到时自动结束。短时采样本身可能增加光感工作。")
            sensorLabel = note("默认光感 · 读取中")
            note("以上是应用可见默认 Android 光感，不代表系统亮度控制器实际选用的光感。lx 是环境照度，不是屏幕输出亮度。")
            note("同型号 eSIM 固件离线对比", accent = true, gap = 15)
            note("OS3.0.202 与 OS4.0.202 正常亮度映射表一致。亮度控制器预热 3 秒→1 秒；OS4 正常亮化不再要求慢速与快速光照均过阈值。暗化仍保留双判断。")
            note("实际症状和运行配置尚待验证。本版不提供修改曲线或系统 Hook；不涉及 AOD、MCU、热保护。")
        }
        setContentView(page)
        page.requestFocus()
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        readSettingsAndSensor()
    }

    override fun onPause() {
        resumed = false
        finishMeasurement("已离开前台")
        super.onPause()
    }

    override fun onStop() {
        finishMeasurement("已停止")
        super.onStop()
    }

    override fun onDestroy() {
        finishMeasurement("已停止")
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) finishMeasurement("已离开焦点")
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (::page.isInitialized && page.crownScroll(event)) return true
        return super.dispatchGenericMotionEvent(event)
    }

    private fun systemSetting(name: String): Int? = try {
        Settings.System.getInt(contentResolver, name)
    } catch (_: Exception) { null }

    private fun readSettingsAndSensor() {
        val mode = when (systemSetting(Settings.System.SCREEN_BRIGHTNESS_MODE)) {
            Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC -> "自动"
            Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL -> "手动"
            else -> "未知"
        }
        val value = systemSetting(Settings.System.SCREEN_BRIGHTNESS)?.takeIf { it >= 0 }?.toString() ?: "未知"
        settingsLabel.text = "系统亮度模式 · $mode\n原始亮度设置值 · $value\n非当前实际输出亮度或 nits"
        val sensor = try {
            getSystemService(SensorManager::class.java)?.getDefaultSensor(Sensor.TYPE_LIGHT)
                ?.takeIf { it.type == Sensor.TYPE_LIGHT }
        } catch (_: RuntimeException) { null }
        sensorLabel.text = if (sensor == null) "应用可见默认光感 · 不可用" else try {
            val reporting = when (sensor.reportingMode) {
                Sensor.REPORTING_MODE_CONTINUOUS -> "持续"
                Sensor.REPORTING_MODE_ON_CHANGE -> "变化时"
                Sensor.REPORTING_MODE_ONE_SHOT -> "单次"
                Sensor.REPORTING_MODE_SPECIAL_TRIGGER -> "特殊触发"
                else -> "未知"
            }
            "应用可见默认光感\n名称 · ${sensor.name.take(100)}\n厂商 · ${sensor.vendor.take(100)}\n" +
                "类型 · ${sensor.stringType.take(100)} (${sensor.type})\n" +
                "量程 · ${number(sensor.maximumRange)} lx\n分辨率 · ${number(sensor.resolution)} lx\n上报 · $reporting"
        } catch (_: RuntimeException) { "应用可见默认光感 · 信息不可读" }
        if (active == null) measureButton.isEnabled = sensor != null && !cleanupUnconfirmed
    }

    private fun foregroundOn(): Boolean = try {
        resumed && !isFinishing && !isDestroyed && hasWindowFocus() &&
            getSystemService(PowerManager::class.java)?.isInteractive == true &&
            getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)?.state == Display.STATE_ON
    } catch (_: RuntimeException) { false }

    private fun beginMeasurement() {
        if (active != null || cleanupUnconfirmed || !foregroundOn()) return
        val measurement = try {
            val sensors = getSystemService(SensorManager::class.java)
                ?: throw IllegalStateException()
            val displays = getSystemService(DisplayManager::class.java)
                ?: throw IllegalStateException()
            val light = sensors.getDefaultSensor(Sensor.TYPE_LIGHT)
                ?.takeIf { it.type == Sensor.TYPE_LIGHT } ?: throw IllegalStateException()
            Measurement(sensors, displays, light)
        } catch (_: RuntimeException) {
            sampleLabel.text = "光感不可用；未开始测量"
            return
        }
        active = measurement
        try {
            // No receiver, worker, service, wakelock or polling when the user is not measuring.
            measurement.displays.registerDisplayListener(measurement, main)
            if (!measurement.sensors.registerListener(measurement, measurement.light,
                    LuxWindow.SAMPLE_INTERVAL_US, main)) throw IllegalStateException()
            if (!foregroundOn() || !main.postDelayed(measurement.timeout, LuxWindow.DURATION_MS))
                throw IllegalStateException()
            sampleLabel.text = "测量中 · 20 秒后自动结束\n等待光感上报…"
            measureButton.text = "取消测量"
        } catch (_: RuntimeException) {
            finishMeasurement("无法开始测量")
        }
    }

    private inner class Measurement(
        val sensors: SensorManager,
        val displays: DisplayManager,
        val light: Sensor
    ) : SensorEventListener, DisplayManager.DisplayListener {
        val window = LuxWindow(SystemClock.elapsedRealtime())
        val timeout = Runnable {
            if (active === this) finishMeasurement("测量结束")
        }

        override fun onSensorChanged(event: SensorEvent) {
            if (active !== this) return
            if (!foregroundOn()) {
                finishMeasurement("已离开亮屏前台")
                return
            }
            try {
                if (event.sensor !== light || event.values.isEmpty()) {
                    finishMeasurement("光感数据不可用")
                    return
                }
                when (window.offer(event.timestamp, event.values[0], SystemClock.elapsedRealtime())) {
                    LuxWindow.Offer.EXPIRED -> finishMeasurement("测量结束")
                    LuxWindow.Offer.INVALID -> finishMeasurement("光感数据异常")
                    LuxWindow.Offer.RENDER -> sampleLabel.text = statistics("测量中", window)
                    else -> Unit
                }
            } catch (_: RuntimeException) {
                finishMeasurement("光感读取异常")
            }
        }

        override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayChanged(displayId: Int) {
            if (active === this && displayId == Display.DEFAULT_DISPLAY && !foregroundOn())
                finishMeasurement("已息屏或离开前台")
        }
        override fun onDisplayRemoved(displayId: Int) {
            if (active === this && displayId == Display.DEFAULT_DISPLAY)
                finishMeasurement("显示设备不可用")
        }
    }

    private fun finishMeasurement(reason: String) {
        val measurement = active ?: return
        // Clear identity first so a queued callback cannot update or restart a finished session.
        active = null
        main.removeCallbacks(measurement.timeout)
        var clean = true
        try {
            measurement.sensors.unregisterListener(measurement)
        } catch (_: RuntimeException) {
            clean = false
        }
        try {
            measurement.displays.unregisterDisplayListener(measurement)
        } catch (_: RuntimeException) {
            clean = false
        }
        if (!clean) cleanupUnconfirmed = true
        sampleLabel.text = statistics(reason, measurement.window) +
            if (clean) "" else "\n解除监听未确认；请退出此页"
        measureButton.text = "开始 20 秒测量"
        if (!clean) measureButton.isEnabled = false
    }

    private fun statistics(reason: String, window: LuxWindow): String = if (window.count == 0) {
        "$reason\n未收到有效光照报告"
    } else {
        "$reason · ${window.count} 次报告\n最新 · ${number(window.latest)} lx\n" +
            "最低 / 最高 · ${number(window.minimum)} / ${number(window.maximum)} lx\n" +
            "报告时间跨度 · ${String.format(Locale.ROOT, "%.1f", window.sampleSpanMs / 1000.0)} 秒"
    }

    private fun number(value: Float): String = if (!value.isFinite() || value < 0f) "未知"
        else String.format(Locale.ROOT, "%.4g", value)
}
