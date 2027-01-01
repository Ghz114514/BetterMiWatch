package com.ghzzz.bmw.m
import org.junit.Assert.*
import org.junit.Test
class CrownMotionTest {
    @Test fun acceleratesOnlyRotaryAndAccumulatesFraction(){
        val c=CrownMotion()
        assertEquals(-70,c.distance(1f,1f))
        assertEquals(140,c.distance(-1f,2f))
        assertEquals(0,c.distance(Float.NaN,1f))
        val fractions=List(4){c.distance(.025f,1f)}
        assertEquals(-7,fractions.sum())
        assertTrue(fractions.all{it in -2..-1})
        assertEquals(-280,CrownMotion().distance(4f,1f))
        assertEquals(-348,CrownMotion().distance(100f,1f))
        assertEquals(348,CrownMotion().distance(-100f,1f))
    }
    @Test fun ticksOnlyForMovementWithThrottle(){
        val c=CrownMotion()
        assertFalse(c.tick(0,0,0))
        assertTrue(c.tick(0,42,1))
        assertFalse(c.tick(42,84,20))
        assertFalse(c.tick(84,84,90))
        assertTrue(c.tick(84,42,91))
        assertFalse(c.tick(42,0,120))
    }
}