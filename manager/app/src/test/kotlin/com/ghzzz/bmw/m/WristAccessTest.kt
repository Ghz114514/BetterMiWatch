package com.ghzzz.bmw.m

import com.ghzzz.bmw.contract.WristBack
import org.junit.Assert.assertEquals
import org.junit.Test

class WristAccessTest {
    @Test fun exactPackageOnly() {
        assertEquals(WristAccess.NOT_LISTED, wristAccessFrom { sequenceOf("dev.round.wristback.other") })
        assertEquals(WristAccess.NOT_LISTED, wristAccessFrom { emptySequence() })
    }

    @Test fun matchStopsReadingAndDoesNotPersist() {
        assertEquals(WristAccess.LISTED, wristAccessFrom {
            sequence { yield("other.package"); yield(WristBack.PACKAGE); error("unexpected read") }
        })
        assertEquals(WristAccess.NOT_LISTED, wristAccessFrom { emptySequence() })
    }

    @Test fun restrictedOrIncompleteListStaysUnknown() {
        assertEquals(WristAccess.UNKNOWN, wristAccessFrom { throw SecurityException() })
        assertEquals(WristAccess.UNKNOWN, wristAccessFrom { sequenceOf(null) })
        assertEquals(WristAccess.UNKNOWN, wristAccessFrom { sequenceOf(" ") })
        assertEquals(WristAccess.LISTED, wristAccessFrom { sequenceOf(null, WristBack.PACKAGE) })
    }
}
