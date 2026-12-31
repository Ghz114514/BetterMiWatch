package com.ghzzz.bmw.m

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

/** Evidence from separate read-only APIs. No network identifiers or network configuration. */
internal enum class Unavailable(val label: String) {
    NO_RADIO("设备未声明 Wi-Fi"), NO_SERVICE("系统服务不可用"), DENIED("权限不足"),
    UNSUPPORTED("接口不支持"), UNKNOWN("未能读取"), TIMEOUT("读取超时"), EMPTY("无扫描记录"),
    OFF("Wi-Fi 已关闭"), DISCONNECTED("未关联"), OLD("需 Android 14 或更新版本")
}

internal sealed interface Reading<out T> {
    data class Value<T>(val value: T) : Reading<T>
    data class Missing(val reason: Unavailable) : Reading<Nothing>
}

internal inline fun <T> Reading<T>.display(format: (T) -> String) = when (this) {
    is Reading.Value -> format(value)
    is Reading.Missing -> reason.label
}

internal enum class Radio { ON, OFF, CHANGING, UNKNOWN }
internal enum class WifiBand(val band: Int, val frequencies: IntRange) {
    CONTROL_24(1, 2412..2484), FIVE_WITH_DFS(6, 5160..5885)
}

internal data class ChannelReport(
    val allowed: Reading<Int>, val usable: Reading<Int>, val seen: Reading<Boolean>, val allowed24: Reading<Int>, val usable24: Reading<Int>
)

internal data class WifiSnapshot(
    val framework: Reading<Boolean>, val radio: Reading<Radio>, val linkMHz: Reading<Int>,
    val channels: ChannelReport? = null
) {
    // Even a live association proves nothing about a reversible band control.
    val switchReason: String get() = when {
        framework == Reading.Missing(Unavailable.NO_RADIO) -> "设备未声明 Wi-Fi 能力"
        framework == Reading.Value(false) && linkMHz is Reading.Value && linkMHz.value in FIVE_GHZ ->
            "框架声明与连接不一致，未验证"
        framework == Reading.Value(false) -> "框架未声明 5 GHz 支持"
        framework == Reading.Missing(Unavailable.DENIED) -> "无法读取 Wi-Fi 权限信息"
        else -> "未验证可恢复的频段开关"
    }

    companion object {
        // Android ScanResult.is5GHz range. This classification does not authorize channel use.
        val FIVE_GHZ = 5160..5885
        fun missing(reason: Unavailable) = Reading.Missing(reason).let { WifiSnapshot(it, it, it) }
    }
}

internal interface WifiSource {
    fun frameworkCapability(): Boolean
    fun radio(): Radio
    fun linkMHz(): Reading<Int>
    fun allowed(band: WifiBand): Int
    fun usable(band: WifiBand): Int
    suspend fun cachedObservation(): Reading<Boolean>
}

private inline fun <T> safely(block: () -> Reading<T>): Reading<T> = try {
    block()
} catch (e: CancellationException) {
    throw e
} catch (_: SecurityException) {
    Reading.Missing(Unavailable.DENIED)
} catch (_: UnsupportedOperationException) {
    Reading.Missing(Unavailable.UNSUPPORTED)
} catch (_: RuntimeException) {
    Reading.Missing(Unavailable.UNKNOWN)
}

internal suspend fun observeWifi(
    source: WifiSource, requestChannels: Boolean, api: Int, nearbyGranted: Boolean,
    timeoutMillis: Long = 1800
): WifiSnapshot {
    val framework = safely { Reading.Value(source.frameworkCapability()) }
    val radio = safely { Reading.Value(source.radio()) }
    val link = when (radio) {
        Reading.Value(Radio.ON) -> safely { source.linkMHz() }
        Reading.Value(Radio.OFF) -> Reading.Missing(Unavailable.OFF)
        else -> Reading.Missing(Unavailable.UNKNOWN)
    }
    val basic = WifiSnapshot(framework, radio, link)
    if (!requestChannels) return basic
    val unavailable = when {
        api < 34 -> Unavailable.OLD
        !nearbyGranted -> Unavailable.DENIED
        else -> null
    }
    if (unavailable != null) {
        val reason = Reading.Missing(unavailable)
        return basic.copy(channels = ChannelReport(reason, reason, reason, reason, reason))
    }
    val allowed = safely { Reading.Value(source.allowed(WifiBand.FIVE_WITH_DFS)) }
    val usable = safely { Reading.Value(source.usable(WifiBand.FIVE_WITH_DFS)) }
    val allowed24 = safely { Reading.Value(source.allowed(WifiBand.CONTROL_24)) }
    val usable24 = safely { Reading.Value(source.usable(WifiBand.CONTROL_24)) }
    val cached = safely {
        withTimeoutOrNull(timeoutMillis) { source.cachedObservation() } ?: Reading.Missing(Unavailable.TIMEOUT)
    }
    return basic.copy(channels = ChannelReport(allowed, usable, cached, allowed24, usable24))
}
