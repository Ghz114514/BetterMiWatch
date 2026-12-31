package com.ghzzz.bmw.m

import android.Manifest
import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.view.InputDevice
import android.view.MotionEvent
import kotlinx.coroutines.*
import kotlin.math.roundToInt

/** A non-exported, read-only experiment. No preference represents the state of the radio. */
class WifiActivity : Activity() {
    private val ui = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var page: RoundPage
    private var reading: Job? = null
    private var pendingResult = false
    private var resumed = false
    private var loadingChannels: Boolean? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        show(null)
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        read(pendingResult)
        pendingResult = false
    }

    override fun onPause() {
        resumed = false
        reading?.cancel()
        super.onPause()
    }

    override fun onDestroy() {
        ui.cancel()
        super.onDestroy()
    }

    private fun read(channels: Boolean) {
        reading?.cancel()
        val app = applicationContext
        show(null, channels)
        reading = ui.launch {
            val result = withContext(Dispatchers.IO) { inspectWifi(app, channels) }
            if (resumed && !isFinishing) show(result)
        }
    }

    private fun checkChannels() {
        if (!resumed || !hasWindowFocus() || Build.VERSION.SDK_INT < 34) return
        if (hasNearbyAccess()) {
            read(true)
        } else {
            try {
                requestPermissions(arrayOf(Manifest.permission.NEARBY_WIFI_DEVICES), NEARBY)
            } catch (_: RuntimeException) {
                read(true)
            }
        }
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        if (code != NEARBY) return
        // Grant and denial both take this route. Re-read actual grants, never trust a stale result.
        if (resumed) read(true) else pendingResult = true
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if(::page.isInitialized && page.crownScroll(event))return true
        return super.dispatchGenericMotionEvent(event)
    }

    private fun show(snapshot: WifiSnapshot?, readingChannels: Boolean = false) {
        // onCreate already installed the initial loading page before the first onResume.
        if (snapshot == null && loadingChannels == readingChannels) return
        loadingChannels = if (snapshot == null) readingChannels else null
        page = RoundPage(this).apply {
            heading("5 GHz Wi-Fi")
            // No approved firmware/control pair. The switch is genuinely disabled for every result.
            row("实验性开关", "关闭 · 未验证", checked = false, action = null)
            if (snapshot == null) {
                note(if (readingChannels) "正在读取信道统计" else "正在读取系统状态")
                return@apply
            }
            note(snapshot.switchReason)
            val report = snapshot.channels
            if (report != null) {
                note("5 GHz 信道", accent = true)
                if (report.allowed == Reading.Missing(Unavailable.DENIED) &&
                    report.usable == report.allowed && report.seen == report.allowed) {
                    note("未获附近设备权限\n无法检查信道和扫描记录")
                } else {
                    note("系统允许 · " + report.allowed.display { "$it 个" }, gap = 5)
                    note("当前可用 · " + report.usable.display { "$it 个" }, gap = 3)
                    note("上次扫描 · " + report.seen.display { if (it) "发现 5 GHz" else "未见 5 GHz" }, gap = 3)
                    note("扫描记录可能已过期")
                }
            }
            note("设备诊断", accent = true, gap = 15)
            note("芯片上报 · " + snapshot.chip.display { if (it) "支持" else "不支持" }, gap = 5)
            note("无线网络 · " + snapshot.radio.display {
                when (it) {
                    Radio.ON -> "已开启"
                    Radio.OFF -> "已关闭"
                    Radio.CHANGING -> "切换中"
                    Radio.UNKNOWN -> "未知"
                }
            }, gap = 3)
            note("当前关联 · " + snapshot.linkMHz.display { "$it MHz" }, gap = 3)
            note("主板、驱动与固件未验证\n芯片上报不能确认可连接")
            if (snapshot.chip != Reading.Missing(Unavailable.NO_RADIO) &&
                snapshot.chip != Reading.Missing(Unavailable.NO_SERVICE)) {
                if (Build.VERSION.SDK_INT >= 34) {
                    note("仅读取信道和上次扫描统计\n需要附近设备权限")
                    button("检查信道") { checkChannels() }
                } else {
                    note("信道诊断需 Android 14\n或更新版本")
                }
            }
            button("刷新状态") { read(false) }
        }
        setContentView(page)
        page.requestFocus()
    }

    private companion object { const val NEARBY = 51 }
}
