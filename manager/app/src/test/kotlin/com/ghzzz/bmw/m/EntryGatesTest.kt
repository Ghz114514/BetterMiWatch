package com.ghzzz.bmw.m

import android.app.Application
import com.ghzzz.bmw.contract.QuickLaunch
import com.ghzzz.bmw.contract.WristBack
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EntryGatesTest {
    private val ctx: Application get() = RuntimeEnvironment.getApplication()

    @Test fun staleAndReplayedRequestsNeverInvertTheNewValue() {
        val a = EntryGates(ctx)
        val b = EntryGates(ctx)
        val id = QuickLaunch.spec.id
        assertTrue(a.read(id))
        assertTrue(a.flip(id, true))
        assertFalse(b.read(id))
        assertFalse(b.flip(id, true))
        assertFalse(b.read(id))
        assertTrue(b.flip(id, false))
        assertTrue(a.read(id))
    }

    @Test fun onlyKnownLocalGatesChange() {
        val g = EntryGates(ctx)
        assertFalse(g.flip("wifi", true))
        assertFalse(g.flip("", true))
        assertTrue(g.flip(WristBack.spec.id, true))
        assertTrue(g.read(QuickLaunch.spec.id))
        assertFalse(ctx.getSharedPreferences("entry_gates_v1", 0).contains("wifi"))
        assertThrows(IllegalArgumentException::class.java) { g.read("wifi") }
    }
}
