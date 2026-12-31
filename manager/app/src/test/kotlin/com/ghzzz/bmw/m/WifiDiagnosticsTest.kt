package com.ghzzz.bmw.m

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class WifiDiagnosticsTest {
    private class Fake : WifiSource {
        var history = mutableListOf<String>()
        var capability = { true }
        var state = Radio.ON
        var frequency = 2412
        var permissions: () -> Int = { 8 }
        var usableChannels: () -> Int = { 4 }
        var cache: suspend () -> Reading<Boolean> = { Reading.Value(true) }
        override fun chip(): Boolean { history.add("chip"); return capability() }
        override fun radio(): Radio { history.add("radio"); return state }
        override fun linkMHz(): Reading<Int> { history.add("link"); return Reading.Value(frequency) }
        override fun allowed(): Int { history.add("allowed"); return permissions() }
        override fun usable(): Int { history.add("usable"); return usableChannels() }
        override suspend fun cachedObservation(): Reading<Boolean> { history.add("cache"); return cache() }
    }

    private val source = Fake()
    private fun read(details: Boolean = true, api: Int = 34, grant: Boolean = true) =
        runBlocking { observeWifi(source, details, api, grant, 150) }

    @Test fun noBackgroundOrAutomaticScanReads() {
        val result = read(details = false)
        assertEquals(listOf("chip", "radio", "link"), source.history)
        assertNull(result.channels)
        assertEquals(Reading.Value(2412), result.linkMHz)
    }

    @Test fun declinedPermissionKeepsBasicInfoOnly() {
        val result = read(grant = false)
        assertEquals(Reading.Value(true), result.chip)
        assertEquals(Reading.Missing(Unavailable.DENIED), result.channels?.allowed)
        assertEquals(listOf("chip", "radio", "link"), source.history)
    }

    @Test fun oldPlatformDoesNotCallNewApis() {
        assertEquals(Reading.Missing(Unavailable.OLD), read(api = 33).channels?.usable)
        assertFalse(source.history.contains("cache"))
    }

    @Test fun offDoesNotReadPossiblyStaleLink() {
        source.state = Radio.OFF
        val result = read(false)
        assertEquals(Reading.Missing(Unavailable.OFF), result.linkMHz)
        assertFalse(source.history.contains("link"))
    }

    @Test fun endToEndEvidenceCannotProveReversibleControl() {
        source.frequency = 5180
        val result = read()
        assertEquals(Reading.Value(true), result.channels?.seen)
        assertEquals(Reading.Value(5180), result.linkMHz)
        assertTrue(result.switchReason.contains("未验证"))
        assertEquals(listOf("chip", "radio", "link", "allowed", "usable", "cache"), source.history)
    }

    @Test fun conflictingEvidenceStaysUnverified() {
        source.frequency = 5745
        source.capability = { false }
        assertTrue(read().switchReason.contains("不一致"))
    }

    @Test fun chipsetNegativeDoesNotIgnoreActualAssociation() {
        source.capability = { false }
        val result = read()
        assertTrue(result.switchReason.contains("未上报"))
        assertEquals(Reading.Value(2412), result.linkMHz)
    }

    @Test fun usableAndAllowedAreDistinct() {
        source.usableChannels = { 0 }
        val result = read().channels!!
        assertEquals(Reading.Value(8), result.allowed)
        assertEquals(Reading.Value(0), result.usable)
        assertEquals(Reading.Value(true), result.seen)
    }

    @Test fun permissionRevokedDuringReadDoesNotDiscardSiblings() {
        source.permissions = { throw SecurityException() }
        source.cache = { throw UnsupportedOperationException() }
        val result = read().channels!!
        assertEquals(Reading.Missing(Unavailable.DENIED), result.allowed)
        assertEquals(Reading.Value(4), result.usable)
        assertEquals(Reading.Missing(Unavailable.UNSUPPORTED), result.seen)
    }

    @Test fun vendorFailureIsUnknown() {
        source.capability = { throw IllegalStateException() }
        source.usableChannels = { throw IllegalArgumentException() }
        val result = read()
        assertEquals(Reading.Missing(Unavailable.UNKNOWN), result.chip)
        assertEquals(Reading.Missing(Unavailable.UNKNOWN), result.channels?.usable)
    }

    @Test fun timeoutDoesNotBecomeEmptyScan() {
        source.cache = { awaitCancellation() }
        assertEquals(Reading.Missing(Unavailable.TIMEOUT), read().channels?.seen)
        assertEquals(1, source.history.count { it == "cache" })
    }

    @Test fun cancellationIsNotReportedAsFailure() {
        source.cache = { throw CancellationException() }
        assertThrows(CancellationException::class.java) { read() }
    }
}
