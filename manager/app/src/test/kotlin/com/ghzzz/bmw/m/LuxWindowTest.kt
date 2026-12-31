package com.ghzzz.bmw.m

import org.junit.Assert.*
import org.junit.Test

class LuxWindowTest {
    @Test fun validZeroAndExtremaWithoutHistory() {
        val w = LuxWindow(1000)
        assertEquals(LuxWindow.Offer.ACCEPT, w.offer(100_000_000L, 0f, 1000L))
        assertEquals(LuxWindow.Offer.ACCEPT, w.offer(600_000_000L, 10f, 1500L))
        assertEquals(LuxWindow.Offer.RENDER, w.offer(1_100_000_000L, 5f, 2000L))
        assertEquals(3, w.count)
        assertEquals(0f, w.minimum)
        assertEquals(10f, w.maximum)
        assertEquals(5f, w.latest)
        assertEquals(1000L, w.sampleSpanMs)
    }

    @Test fun noInvalidNegativeNanOrMissingTimestamp() {
        val w = LuxWindow(0)
        for (v in listOf(Float.NaN, Float.POSITIVE_INFINITY, -1f))
            assertEquals(LuxWindow.Offer.INVALID, w.offer(1L, v, 0))
        assertEquals(LuxWindow.Offer.INVALID, w.offer(0L, 4f, 0))
        assertEquals(0, w.count)
    }

    @Test fun onlyHalfSecondDataAndOneSecondUi() {
        val w = LuxWindow(0)
        assertEquals(LuxWindow.Offer.ACCEPT, w.offer(1L, 3f, 0))
        assertEquals(LuxWindow.Offer.IGNORE, w.offer(499_999_999L, 7f, 499))
        assertEquals(LuxWindow.Offer.ACCEPT, w.offer(500_000_001L, 8f, 500))
        assertEquals(LuxWindow.Offer.IGNORE, w.offer(400_000_001L, 9f, 600))
        assertEquals(LuxWindow.Offer.RENDER, w.offer(1_000_000_001L, 4f, 1000))
        assertEquals(LuxWindow.Offer.ACCEPT, w.offer(1_500_000_001L, 6f, 1500))
        assertEquals(4, w.count)
    }

    @Test fun hardBoundEvenIfSensorTimestampsAdvanceFasterThanHost() {
        val w = LuxWindow(5)
        repeat(200) { w.offer(1L + it * 500_000_000L, 3f, 6L) }
        assertEquals(LuxWindow.MAX_SAMPLES, w.count)
        assertEquals(LuxWindow.Offer.EXPIRED, w.offer(Long.MAX_VALUE, 9f, 20_005L))
        assertEquals(3f, w.latest)
    }

    @Test fun expiredOrClockReversalDoesNotAcceptData() {
        val w = LuxWindow(1000)
        assertEquals(LuxWindow.Offer.EXPIRED, w.offer(1, 1f, 999))
        assertEquals(LuxWindow.Offer.EXPIRED, w.offer(1, 1f, 21_000))
        assertEquals(0, w.count)
    }
}
