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
    private var rootReading: Job? = null
    private var rootResult: WifiRootRead.Result? = null
    private var rootBusy = false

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
        rootReading?.cancel()
        rootBusy = false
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

    private fun readRoot(snapshot: WifiSnapshot) {
        if (!resumed || !hasWindowFocus() || rootBusy) return
        rootBusy = true
        rootResult = null
        show(snapshot)
        rootReading = ui.launch {
            val result = try { runInterruptible(Dispatchers.IO) { WifiRootRead.inspect() } }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { WifiRootRead.Result(null, null) }
            rootBusy = false
            if (resumed && !isFinishing) {
                rootResult = result
                show(snapshot)
            }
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
            note("只读诊断 · 不提供频段切换", accent = true)
            if (snapshot == null) {
                note(if (readingChannels) "正在读取信道统计" else "正在读取系统状态")
                return@apply
            }
            note(snapshot.switchReason)
            val report = snapshot.channels
            if (report != null) {
                note("5 GHz · STA 请求的系统信道", accent = true)
                if (report.allowed == Reading.Missing(Unavailable.DENIED) &&
                    report.usable == report.allowed && report.seen == report.allowed && report.allowed24 == report.allowed && report.usable24 == report.allowed) {
                    note("未获附近设备权限\n无法检查信道和扫描记录")
                } else {
                    note("系统允许 · " + report.allowed.display { "$it 个" }, gap = 5)
                    note("当前可用 · " + report.usable.display { "$it 个" }, gap = 3)
                    note("上次扫描 · " + report.seen.display { if (it) "发现 5 GHz" else "未见 5 GHz" }, gap = 3)
                    note("2.4 GHz · 对照", accent = true)
                    note("系统允许 · " + report.allowed24.display { "$it 个" }, gap = 5)
                    note("当前可用 · " + report.usable24.display { "$it 个" }, gap = 3)
                    note("系统信道结果不等于实际关联成功；扫描记录可能已过期")
                }
            }
            note("设备诊断", accent = true, gap = 15)
            note("框架声明 · " + snapshot.framework.display { if (it) "支持 5 GHz" else "不支持 5 GHz" }, gap = 5)
            note("无线网络 · " + snapshot.radio.display {
                when (it) {
                    Radio.ON -> "已开启"
                    Radio.OFF -> "已关闭"
                    Radio.CHANGING -> "切换中"
                    Radio.UNKNOWN -> "未知"
                }
            }, gap = 3)
            note("当前关联 · " + snapshot.linkMHz.display { "$it MHz" }, gap = 3)
            note("框架资源本身可返回支持，并非芯片能力证据。已取证的202 设置本来请求双频扫描；驱动实测全禁用 5 GHz，不能据此判断整机射频支持。")
            if (snapshot.framework != Reading.Missing(Unavailable.NO_RADIO) &&
                snapshot.framework != Reading.Missing(Unavailable.NO_SERVICE)) {
                if (Build.VERSION.SDK_INT >= 34) {
                    note("仅读取信道和上次扫描统计\n需要附近设备权限")
                    button("检查信道") { checkChannels() }
                } else {
                    note("信道诊断需 Android 14\n或更新版本")
                }
            }
            note("驱动信道", accent = true, gap = 15)
            note("手动 Root 只读查询，不扫描、不改频段。驱动可能只报告所有模式，而非 STA。")
            if (rootBusy) note("等待 Root 授权及信道输出")
            rootResult?.let { r ->
                fun bandText(b: WifiRootRead.Band?) = b?.let {
                    "${it.count} 个 · " + if (it.sta) "STA" else "all modes"
                } ?: "未能读取"
                note("2.4 GHz · " + bandText(r.low), gap = 4)
                note("5 GHz · " + bandText(r.high), gap = 3)
                if ((r.low?.count ?: 0) > 0 && r.high?.count == 0)
                    note("实际驱动未提供可用 5 GHz 信道，设置开关无法解决。")
            }
            if (!rootBusy) button("Root 检查驱动信道") { readRoot(snapshot) }
            note("实机进一步核查（不自动执行）", accent = true, gap = 15)
            note("已连接的手机 Termux / ADB 中执行如下两条只读命令：\n" +
                "adb shell cmd wifi get-allowed-channel -b 1\n" +
                "adb shell cmd wifi get-allowed-channel -b 6")
            note("STA mode 是客户端模式报告；all modes 仅为回退列表。权限不足、无输出或异常均不能证明硬件不支持。")
            button("刷新状态") { read(false) }
        }
        setContentView(page)
        page.requestFocus()
    }

    private companion object { const val NEARBY = 51 }
}
