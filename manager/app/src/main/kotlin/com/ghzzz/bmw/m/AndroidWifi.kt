package com.ghzzz.bmw.m

import android.Manifest
import android.annotation.SuppressLint
import android.annotation.TargetApi
import android.content.Context
import android.content.pm.PackageManager
import android.net.wifi.SupplicantState
import android.net.wifi.WifiAvailableChannel
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import java.util.concurrent.Executor

internal fun Context.hasNearbyAccess() = Build.VERSION.SDK_INT >= 34 &&
    checkSelfPermission(Manifest.permission.NEARBY_WIFI_DEVICES) == PackageManager.PERMISSION_GRANTED

internal suspend fun inspectWifi(context: Context, channels: Boolean): WifiSnapshot {
    try {
        val app = context.applicationContext
        if (!app.packageManager.hasSystemFeature(PackageManager.FEATURE_WIFI)) {
            return WifiSnapshot.missing(Unavailable.NO_RADIO)
        }
        if (app.checkSelfPermission(Manifest.permission.ACCESS_WIFI_STATE) != PackageManager.PERMISSION_GRANTED) {
            return WifiSnapshot.missing(Unavailable.DENIED)
        }
        val wifi = app.getSystemService(WifiManager::class.java)
            ?: return WifiSnapshot.missing(Unavailable.NO_SERVICE)
        return observeWifi(AndroidWifi(wifi), channels, Build.VERSION.SDK_INT, channels && app.hasNearbyAccess())
    } catch (e: CancellationException) {
        throw e
    } catch (_: SecurityException) {
        return WifiSnapshot.missing(Unavailable.DENIED)
    } catch (_: RuntimeException) {
        return WifiSnapshot.missing(Unavailable.UNKNOWN)
    }
}

private class AndroidWifi(private val wifi: WifiManager) : WifiSource {
    override fun frameworkCapability() = wifi.is5GHzBandSupported
    override fun radio() = when (wifi.wifiState) {
        WifiManager.WIFI_STATE_ENABLED -> Radio.ON
        WifiManager.WIFI_STATE_DISABLED -> Radio.OFF
        WifiManager.WIFI_STATE_ENABLING, WifiManager.WIFI_STATE_DISABLING -> Radio.CHANGING
        else -> Radio.UNKNOWN
    }

    // One snapshot of the primary link, including API 30. No network listener or network request.
    @Suppress("DEPRECATION")
    override fun linkMHz(): Reading<Int> {
        val link = wifi.connectionInfo ?: return Reading.Missing(Unavailable.UNKNOWN)
        return when (link.supplicantState) {
            SupplicantState.COMPLETED -> if (link.frequency > 0) Reading.Value(link.frequency)
                else Reading.Missing(Unavailable.UNKNOWN)
            SupplicantState.DISCONNECTED, SupplicantState.INACTIVE, SupplicantState.INTERFACE_DISABLED ->
                Reading.Missing(Unavailable.DISCONNECTED)
            else -> Reading.Missing(Unavailable.UNKNOWN)
        }
    }

    // Public WifiManager documentation defines WIFI_BAND_5_GHZ_WITH_DFS = 6.
    // The framework decides which channels are allowed. Neither list is used for tuning.
    // The enum contains only the two read-only diagnostic bands.

    @TargetApi(34)
    @SuppressLint("MissingPermission") // Guarded by observeWifi and caught separately for each query.
    override fun allowed(band: WifiBand) = wifi.getAllowedChannels(band.band, WifiAvailableChannel.OP_MODE_STA)
        .map { it.frequencyMhz }.distinct().count { it in band.frequencies }

    @TargetApi(34)
    @SuppressLint("MissingPermission")
    override fun usable(band: WifiBand) = wifi.getUsableChannels(band.band, WifiAvailableChannel.OP_MODE_STA)
        .map { it.frequencyMhz }.distinct().count { it in band.frequencies }

    @TargetApi(34)
    @SuppressLint("MissingPermission")
    override suspend fun cachedObservation(): Reading<Boolean> {
        // Only the small callback promise survives a late reply. It holds no Activity or view.
        val result = CompletableDeferred<Reading<Boolean>>()
        wifi.getChannelData(Executor { it.run() }) { rows ->
            result.complete(try { scanSummary(rows) } catch (_: RuntimeException) {
                Reading.Missing(Unavailable.UNKNOWN)
            })
        }
        return result.await()
    }
}

@TargetApi(34)
internal fun scanSummary(rows: List<Bundle>): Reading<Boolean> {
    var hasData = false
    for (row in rows) {
        val mhz = row.getInt(WifiManager.CHANNEL_DATA_KEY_FREQUENCY_MHZ, -1)
        val count = row.getInt(WifiManager.CHANNEL_DATA_KEY_NUM_AP, -1)
        if (mhz <= 0 || count < 0) continue
        hasData = true
        if (mhz in WifiSnapshot.FIVE_GHZ && count > 0) return Reading.Value(true)
    }
    return if (hasData) Reading.Value(false) else Reading.Missing(Unavailable.EMPTY)
}
