package com.ghzzz.bmw.m
import android.content.ComponentName
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
class ProjectionSelectionsTest {
    private val signer="A".repeat(64)
    private fun item(pkg:String,cls:String="$pkg.Main",hash:String=signer)=ProjectionSelections.Entry(ComponentName(pkg,cls),hash)
    @Test fun deterministicBoundedEncodingAndEmpty(){
        val a=item("app.demo.a");val b=item("app.demo.b")
        val encoded=ProjectionSelections.encode(listOf(b,a))
        assertNotNull(encoded)
        assertEquals(listOf(a,b),ProjectionSelections.decode(encoded))
        assertEquals(emptyList<ProjectionSelections.Entry>(),ProjectionSelections.decode(""))
        val many=(0..55).map{item("app.demo.$it")}
        assertEquals(56,ProjectionSelections.decode(ProjectionSelections.encode(many))!!.size)
        assertEquals(17,ProjectionSelections.decode(ProjectionSelections.encode(many.take(17)))!!.size)
        val over=(0..1300).map{item("app.demo.$it","app.demo.$it."+"X".repeat(210))}
        assertNull(ProjectionSelections.encode(over))
        assertNull(ProjectionSelections.decode("X".repeat(ProjectionSelections.MAX_CHARS+1)))
    }
    @Test fun wristBackCanBeEvaluatedButCannotBypassNormalIdentity(){
        val entry=item("dev.round.wristback")
        assertTrue(ProjectionConfig.packageAllowed(entry.component().packageName))
        assertNotNull(ProjectionSelections.encode(listOf(entry)))
        val pm=RuntimeEnvironment.getApplication().packageManager
        assertFalse(ProjectionConfig.verify(pm,listOf(entry)))
        assertNull(ProjectionConfig.launch(pm,entry))
    }
    @Test fun privilegedManagersOemToolsAndSystemManagersAreCandidates(){
        // Third-party root/framework managers, preinstalled OEM/system managers and alias launchers
        // all share the same candidate rule now; only the platform package and unrelated own
        // packages stay out before identity verification.
        for(pkg in listOf("com.topjohnwu.magisk","me.weishu.kernelsu","com.rifsxd.ksunext","me.bmax.apatch",
            "org.lsposed.manager","org.lsposed.other","moe.shizuku.privileged.api","rikka.appops",
            "com.example.magiskhelper","com.example.rootmanager","com.example.xposed.tools",
            "com.android.settings","com.xiaomi.miwear.home","com.xiaomi.miwear.settings",
            "com.miui.securitycenter","com.google.android.gms","app.demo.any")){
            assertTrue(pkg,ProjectionConfig.packageAllowed(pkg))
        }
        for(pkg in listOf("android","com.ghzzz.unrelated")){
            assertFalse(pkg,ProjectionConfig.packageAllowed(pkg))
        }
        assertTrue(ProjectionConfig.packageAllowed(OwnProjectionRoutes.MANAGER))
        assertTrue(ProjectionConfig.packageAllowed(OwnProjectionRoutes.QUICK))
    }
    @Test fun rejectsDuplicatesMalformedProtectedAndUnknownSigner(){
        val a=item("app.demo.a")
        assertNull(ProjectionSelections.encode(listOf(a,a)))
        assertNull(ProjectionSelections.encode(listOf(a,item("app.demo.a","app.demo.a.Other"))))
        assertNull(ProjectionSelections.encode(listOf(item("android"))))
        assertNull(ProjectionSelections.encode(listOf(item("com.ghzzz.other"))))
        assertNull(ProjectionSelections.encode(listOf(item("com.ghzzz.bmw.ql"))))
        assertNull(ProjectionSelections.encode(listOf(item("app.demo.a",hash="bad"))))
        assertNull(ProjectionSelections.decode("app.demo.a/.Main|$signer"))
        assertNull(ProjectionSelections.decode(ProjectionSelections.encode(listOf(a))+"\n"))
        val pm=RuntimeEnvironment.getApplication().packageManager
        assertFalse(ProjectionConfig.verify(pm,listOf(a)))
        assertNull(ProjectionConfig.launch(pm,a))
    }
}