package com.ghzzz.bmw.m

import android.os.Binder
import android.os.Bundle
import android.os.Process
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
class HomeExitEvidenceTest {
    @Test fun missingMalformedOrLocalBinderCannotBeExitProof(){
        val manager=Process.myPid()
        assertNull(HomeExitEvidence.parse(null,0,manager))
        assertNull(HomeExitEvidence.parse(Bundle(),0,manager))
        val wrong=Bundle().apply{
            putInt(ScopeReloadProtocol.HOME_EXIT_PID,2345);putBinder(ScopeReloadProtocol.HOME_EXIT_TOKEN,Binder())
        }
        assertNull(HomeExitEvidence.parse(wrong,0,manager)) // Local Binder cannot be remote process death.
        wrong.putString("arbitrary","ignored")
        assertNull(HomeExitEvidence.parse(wrong,0,manager))
        val missing=Bundle().apply{putInt(ScopeReloadProtocol.HOME_EXIT_PID,2345)}
        assertNull(HomeExitEvidence.parse(missing,0,manager))
        assertFalse(HomeExitEvidence.validPid(manager,0,manager))
        assertFalse(HomeExitEvidence.validPid(2345,2346,manager))
        assertFalse(HomeExitEvidence.validPid(2345,-1,manager))
        assertFalse(HomeExitEvidence.validPid(1,0,manager))
        assertTrue(HomeExitEvidence.validPid(2345,0,manager))
        assertTrue(HomeExitEvidence.validPid(2345,2345,manager))
    }
    @Test fun timeoutOrCancellationEndsObservationOnce(){
        val timedOut=ExitOnce()
        assertTrue(timedOut.finish())
        assertFalse(timedOut.finish()) // late death cannot complete timed-out attempt.
        val died=ExitOnce()
        assertTrue(died.finish())
        assertFalse(died.finish()) // duplicate response or cancel ignored.
    }
}