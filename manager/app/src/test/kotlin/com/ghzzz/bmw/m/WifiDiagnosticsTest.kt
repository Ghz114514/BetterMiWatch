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
        override fun frameworkCapability(): Boolean { history.add("framework"); return capability() }
        override fun radio(): Radio { history.add("radio"); return state }
        override fun linkMHz(): Reading<Int> { history.add("link"); return Reading.Value(frequency) }
        override fun allowed(band: WifiBand): Int { history.add("allowed"+band.band); return if(band==WifiBand.CONTROL_24) 11 else permissions() }
        override fun usable(band: WifiBand): Int { history.add("usable"+band.band); return if(band==WifiBand.CONTROL_24) 9 else usableChannels() }
        override suspend fun cachedObservation(): Reading<Boolean> { history.add("cache"); return cache() }
    }

    private val source = Fake()
    private fun read(details: Boolean = true, api: Int = 34, grant: Boolean = true) =
        runBlocking { observeWifi(source, details, api, grant, 150) }

    @Test fun noBackgroundOrAutomaticScanReads() {
        val result = read(details = false)
        assertEquals(listOf("framework", "radio", "link"), source.history)
        assertNull(result.channels)
        assertEquals(Reading.Value(2412), result.linkMHz)
    }

    @Test fun declinedPermissionKeepsBasicInfoOnly() {
        val result = read(grant = false)
        assertEquals(Reading.Value(true), result.framework)
        assertEquals(Reading.Missing(Unavailable.DENIED), result.channels?.allowed)
        assertEquals(Reading.Missing(Unavailable.DENIED), result.channels?.allowed24)
        assertEquals(Reading.Missing(Unavailable.DENIED), result.channels?.usable24)
        assertEquals(listOf("framework", "radio", "link"), source.history)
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
        assertEquals(listOf("framework", "radio", "link", "allowed6", "usable6", "allowed1", "usable1", "cache"), source.history)
    }

    @Test fun conflictingEvidenceStaysUnverified() {
        source.frequency = 5745
        source.capability = { false }
        assertTrue(read().switchReason.contains("不一致"))
    }

    @Test fun chipsetNegativeDoesNotIgnoreActualAssociation() {
        source.capability = { false }
        val result = read()
        assertTrue(result.switchReason.contains("未声明"))
        assertEquals(Reading.Value(2412), result.linkMHz)
    }

    @Test fun usableAndAllowedAreDistinct() {
        source.usableChannels = { 0 }
        val result = read().channels!!
        assertEquals(Reading.Value(8), result.allowed)
        assertEquals(Reading.Value(0), result.usable)
        assertEquals(Reading.Value(11), result.allowed24)
        assertEquals(Reading.Value(9), result.usable24)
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
        assertEquals(Reading.Missing(Unavailable.UNKNOWN), result.framework)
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
