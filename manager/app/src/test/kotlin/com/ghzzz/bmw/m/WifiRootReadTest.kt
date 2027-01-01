package com.ghzzz.bmw.m
import org.junit.Assert.*
import org.junit.Test
class WifiRootReadTest {
    @Test fun allModesAndSta() {
        assertEquals(WifiRootRead.Band(2,false), WifiRootRead.parse("Allowed ch in all modes:\n2412 2417 2412\n",2412..2484))
        assertEquals(WifiRootRead.Band(0,false), WifiRootRead.parse("Allowed ch in all modes:\n\n",5160..5885))
        assertEquals(WifiRootRead.Band(1,true), WifiRootRead.parse("Allowed ch in STA mode:\n5180\n",5160..5885))
    }
    @Test fun malformedNotEmpty() {
        listOf("", "Permission is required.", "Allowed ch in all modes:\nfoo", "Allowed ch in all modes:\n2412", "Allowed ch in STA mode:\nAllowed ch in all modes:").forEach {
            assertNull(WifiRootRead.parse(it,5160..5885))
        }
    }
}
