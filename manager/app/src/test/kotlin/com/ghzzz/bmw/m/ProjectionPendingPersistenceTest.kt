package com.ghzzz.bmw.m

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
class ProjectionPendingPersistenceTest {
    @Test fun pendingSurvivesPagesAndOnlyMatchingStrictProofClears() {
        val app=RuntimeEnvironment.getApplication()
        val p=app.getSharedPreferences("home_projection_v1",0)
        p.edit().clear().commit()
        assertEquals(0L,ProjectionConfig.snapshot(app).revision())
        assertFalse(ProjectionConfig.snapshot(app).pending())
        // Old experimental version had only a raw selected string; even when app is absent
        // its legacy selection must be conservatively treated as pending on upgrade.
        p.edit().putString("selected","com.example.legacy/.Main").commit()
        assertEquals(1L,ProjectionConfig.snapshot(app).revision())
        assertTrue(ProjectionConfig.snapshot(app).pending())
        assertTrue(ProjectionConfig.set(app,null))
        val revision=ProjectionConfig.snapshot(app).revision()
        assertEquals(2L,revision)
        assertTrue(ProjectionConfig.snapshot(app).pending())
        assertTrue(ProjectionConfig.set(app,null))
        assertEquals(revision,ProjectionConfig.snapshot(app).revision())
        ProjectionConfig.recordReceipt(app,revision-1,120,50,true)
        val attempt=ProjectionConfig.beginRoot(app)!!
        ProjectionConfig.recordReceipt(app,revision,121,99,true)
        ProjectionConfig.rootExited(app,attempt,100)
        assertTrue(ProjectionConfig.snapshot(app).rootConfirmedCurrent())
        assertTrue(ProjectionConfig.snapshot(app).pending())
        ProjectionConfig.recordReceipt(app,revision,122,102,false)
        assertTrue(ProjectionConfig.snapshot(app).pending())
        ProjectionConfig.recordReceipt(app,revision-1,122,103,true)
        assertTrue(ProjectionConfig.snapshot(app).pending())
        ProjectionConfig.recordReceipt(app,revision,120,104,true)
        assertTrue(ProjectionConfig.snapshot(app).pending())
        ProjectionConfig.recordReceipt(app,revision,122,105,true)
        assertFalse(ProjectionConfig.snapshot(app).pending())
        assertEquals(revision,p.getLong("confirmed_revision",-1))
    }
    @Test fun selfExitRequiresReportedOldPidAndNewRevisionReceipt(){
        val app=RuntimeEnvironment.getApplication()
        val p=app.getSharedPreferences("home_projection_v1",0)
        p.edit().clear().putString("selected","com.example.legacy/.Main").commit()
        assertTrue(ProjectionConfig.set(app,null))
        val revision=ProjectionConfig.snapshot(app).revision()
        ProjectionConfig.recordReceipt(app,revision-1,45678,50,true)
        val attempt=ProjectionConfig.beginRoot(app)!!
        ProjectionConfig.recordReceipt(app,revision,45679,90,true)
        ProjectionConfig.selfExited(app,attempt,45680,100)
        assertTrue(ProjectionConfig.snapshot(app).pending())
        assertFalse(ProjectionConfig.snapshot(app).rootConfirmedCurrent())
        ProjectionConfig.selfExited(app,attempt,45678,100)
        assertTrue(ProjectionConfig.snapshot(app).rootConfirmedCurrent())
        assertTrue(ProjectionConfig.snapshot(app).pending())
        ProjectionConfig.recordReceipt(app,revision,45678,105,true)
        assertTrue(ProjectionConfig.snapshot(app).pending())
        ProjectionConfig.recordReceipt(app,revision-1,45679,106,true)
        assertTrue(ProjectionConfig.snapshot(app).pending())
        ProjectionConfig.recordReceipt(app,revision,45679,107,false)
        assertTrue(ProjectionConfig.snapshot(app).pending())
        ProjectionConfig.recordReceipt(app,revision,45679,108,true)
        assertFalse(ProjectionConfig.snapshot(app).pending())
    }
}