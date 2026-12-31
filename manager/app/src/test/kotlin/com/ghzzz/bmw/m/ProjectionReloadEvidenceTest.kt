package com.ghzzz.bmw.m
import org.junit.Assert.*
import org.junit.Test

class ProjectionReloadEvidenceTest {
    @Test fun requestOrEarlyReceiptNotConfirmation() {
        assertFalse(ProjectionReloadEvidence.matches(2,2,123,0,2,124,100))
        assertFalse(ProjectionReloadEvidence.matches(2,2,123,100,2,124,99))
        assertFalse(ProjectionReloadEvidence.matches(2,2,123,100,2,124,100))
    }
    @Test fun strictRevisionAndDifferentProcess() {
        assertFalse(ProjectionReloadEvidence.matches(2,1,123,100,2,124,101))
        assertFalse(ProjectionReloadEvidence.matches(2,2,123,100,1,124,101))
        assertFalse(ProjectionReloadEvidence.matches(2,2,123,100,2,123,101))
        assertFalse(ProjectionReloadEvidence.matches(2,2,123,100,2,0,101))
        assertTrue(ProjectionReloadEvidence.matches(2,2,123,100,2,124,101))
        assertTrue(ProjectionReloadEvidence.matches(2,2,0,100,2,124,101))
    }
}