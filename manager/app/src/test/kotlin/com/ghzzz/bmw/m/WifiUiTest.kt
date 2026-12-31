package com.ghzzz.bmw.m

import android.net.wifi.WifiManager
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WifiUiTest {
    private fun row(frequency: Int, count: Int) = Bundle().apply {
        putInt(WifiManager.CHANNEL_DATA_KEY_FREQUENCY_MHZ, frequency)
        putInt(WifiManager.CHANNEL_DATA_KEY_NUM_AP, count)
    }

    @Test fun onlyFiveGhzObservationsQualify() {
        assertEquals(Reading.Value(true), scanSummary(listOf(row(2412, 2), row(5180, 1))))
        assertEquals(Reading.Value(false), scanSummary(listOf(row(5955, 4), row(5240, 0))))
    }

    @Test fun missingOrMalformedCacheIsNotNegativeEvidence() {
        assertEquals(Reading.Missing(Unavailable.EMPTY), scanSummary(emptyList()))
        assertEquals(Reading.Missing(Unavailable.EMPTY), scanSummary(listOf(Bundle(), row(5180, -1))))
    }

    private fun children(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(children(view.getChildAt(i)))
    }

    @Test @Config(sdk = [30, 34, 35], qualifiers = "w240dp-h240dp-round-watch-xhdpi")
    fun disabledSwitchHasNoActionOrCheckedState() {
        val activity = Robolectric.buildActivity(WifiActivity::class.java).create().get()
        val toggle = children(activity.window.decorView).single {
            it.contentDescription?.startsWith("实验性开关") == true
        }
        assertFalse(toggle.isEnabled)
        assertFalse(toggle.isClickable)
        assertFalse(toggle.performClick())
        val info = toggle.createAccessibilityNodeInfo()
        assertTrue(info.isCheckable)
        assertFalse(info.isChecked)
        assertFalse(info.isEnabled)
        assertFalse(info.isClickable)
    }
}
