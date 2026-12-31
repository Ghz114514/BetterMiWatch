package com.ghzzz.bmw.m

import android.content.ComponentName
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.ResolveInfo
import android.content.pm.Signature
import android.content.pm.SigningInfo
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
class ProjectionMasterSwitchTest {
    private val app=RuntimeEnvironment.getApplication()
    private val p=app.getSharedPreferences("home_projection_v1",0)
    private val pm=app.packageManager
    private val saved="saved_selection_set_v3"
    private val enabled="projection_enabled_v3"
    private val mirror="selected_set_v2"
    private val key="selected"
    @Before fun reset(){assertTrue(p.edit().clear().commit())}
    private fun snapshot()=ProjectionConfig.snapshot(app)
    @Suppress("DEPRECATION")
    private fun install(pkg:String,uid:Int):ProjectionSelections.Entry{
        val cert=Signature(byteArrayOf(1,2,3,4,5))
        val info=ApplicationInfo().apply{packageName=pkg;this.uid=uid;enabled=true}
        val activity=ActivityInfo().apply{
            packageName=pkg;name=pkg+".Main";applicationInfo=info;exported=true;enabled=true
        }
        val signed=SigningInfo().apply{ shadowOf(this).setSignatures(arrayOf(cert)) }
        val data=PackageInfo().apply{
            packageName=pkg;applicationInfo=info;activities=arrayOf(activity)
            signingInfo=signed;signatures=arrayOf(cert)
        }
        shadowOf(pm).installPackage(data)
        shadowOf(pm).setPackagesForUid(uid,pkg)
        val launcher=Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        shadowOf(pm).addResolveInfoForIntent(Intent(launcher).setPackage(pkg),ResolveInfo().apply{activityInfo=activity})
        shadowOf(pm).addResolveInfoForIntent(launcher,ResolveInfo().apply{activityInfo=activity})
        val component=ComponentName(pkg,activity.name)
        val queried=pm.getPackageInfo(pkg,android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES)
        assertEquals(pkg,queried.packageName)
        assertEquals(uid,queried.applicationInfo!!.uid)
        assertEquals(listOf(pkg),pm.getPackagesForUid(uid)!!.toList())
        val routes=pm.queryIntentActivities(Intent(launcher).setPackage(pkg),0)
        assertEquals("fixture launcher count",1,routes.size)
        assertEquals(component.className,routes.single().activityInfo.name)
        assertEquals(uid,routes.single().activityInfo.applicationInfo.uid)
        assertNotNull("fixture signer object",queried.signingInfo)
        assertArrayEquals("fixture signer bytes",arrayOf(cert),queried.signingInfo!!.apkContentsSigners)
        val identity=ProjectionConfig.identity(pm,component)
        assertNotNull("fixture must pass real identity verification",identity)
        return ProjectionSelections.Entry(component,identity!!)
    }
    private fun legacy(entries:List<ProjectionSelections.Entry>,rev:Long=3){
        val encoded=ProjectionSelections.encode(entries)!!
        assertTrue(p.edit().putString(mirror,encoded)
            .putString(key,entries.singleOrNull()?.component()?.flattenToString()?:"")
            .putLong("desired_revision",rev).putLong("confirmed_revision",rev).commit())
    }
    @Test fun newDefaultOffAndSavedSelectionSurvivesIndependentDisableEnable(){
        assertFalse(snapshot().enabled());assertEquals(0L,snapshot().revision())
        val a=install("app.master.a",10042)
        val b=install("app.master.b",10043)
        assertTrue(ProjectionConfig.toggle(app,a.component()))
        assertFalse(snapshot().enabled());assertEquals(listOf(a),snapshot().entries())
        assertEquals(emptyList<ProjectionSelections.Entry>(),snapshot().effective())
        assertTrue(snapshot().servesCurrent());assertEquals(0L,snapshot().revision())
        assertFalse(snapshot().pending());assertEquals("",p.getString(mirror,null))
        assertEquals("",p.getString(key,null));assertNotNull(ProjectionConfig.launch(pm,a))
        assertTrue(ProjectionConfig.setEnabled(app,true));assertEquals(1L,snapshot().revision())
        assertTrue(snapshot().pending());assertEquals(listOf(a),snapshot().effective())
        assertEquals(ProjectionSelections.encode(listOf(a)),p.getString(mirror,null))
        assertTrue(ProjectionConfig.setEnabled(app,false));assertEquals(2L,snapshot().revision())
        assertEquals(listOf(a),snapshot().entries());assertTrue(snapshot().effective().isEmpty())
        assertEquals("",p.getString(mirror,null));assertEquals("",p.getString(key,null))
        assertTrue(ProjectionConfig.toggle(app,b.component()))
        assertEquals(listOf(a,b),snapshot().entries());assertEquals(2L,snapshot().revision())
        assertTrue(snapshot().pending());assertTrue(snapshot().servesCurrent())
        val export=ProjectionConfig.snapshotForExport(app)
        assertEquals(2L,export.revision());assertTrue(export.servesCurrent());assertTrue(export.effective().isEmpty())
        assertTrue(ProjectionConfig.setEnabled(app,true));assertEquals(3L,snapshot().revision())
        assertEquals(listOf(a,b),snapshot().effective())
        assertTrue(ProjectionConfig.setEnabled(app,false));assertEquals(4L,snapshot().revision())
        assertTrue(ProjectionConfig.set(app,null))
        assertFalse(snapshot().enabled());assertTrue(snapshot().entries().isEmpty())
        assertEquals(4L,snapshot().revision());assertTrue(snapshot().pending())
    }
    @Test fun oldNonemptyMigratesOnAndOffEditsNeverClearPendingOrProof(){
        val a=install("app.master.a",10042)
        val b=install("app.master.b",10043)
        legacy(listOf(a,b))
        assertTrue(snapshot().enabled());assertEquals(listOf(a,b),snapshot().effective())
        assertEquals(3L,snapshot().revision());assertFalse(snapshot().pending())
        assertTrue(ProjectionConfig.setEnabled(app,false));val rev=snapshot().revision()
        assertEquals(4L,rev)
        assertTrue(snapshot().pending());assertTrue(snapshot().mustKeepSettings())
        assertEquals(BuildConfig.HOME_EXPERIMENT,ProjectionConfig.managerSettingsMustRemain(app))
        ProjectionConfig.recordReceipt(app,rev-1,32100,50,true)
        val attempt=ProjectionConfig.beginRoot(app)!!
        ProjectionConfig.selfExited(app,attempt,32100,90)
        assertTrue(snapshot().rootConfirmedCurrent())
        assertTrue(ProjectionConfig.toggle(app,b.component()))
        assertEquals(rev,snapshot().revision());assertEquals(listOf(a),snapshot().entries())
        assertTrue(snapshot().pending());assertTrue(snapshot().rootConfirmedCurrent())
        ProjectionConfig.recordReceipt(app,rev,32100,100,true)
        assertTrue(snapshot().pending())
        ProjectionConfig.recordReceipt(app,rev-1,32101,101,true)
        assertTrue(snapshot().pending())
        ProjectionConfig.recordReceipt(app,rev,32101,102,true)
        assertFalse(snapshot().pending())
        assertFalse(snapshot().mustKeepSettings());assertFalse(ProjectionConfig.managerSettingsMustRemain(app))
        assertEquals(listOf(a),snapshot().entries());assertTrue(snapshot().effective().isEmpty())
    }
    @Test fun conflictingLegacyEditsFailOpenAndAreNeverSilentlyAdopted(){
        val a=install("app.master.a",10042)
        val b=install("app.master.b",10043)
        legacy(listOf(a))
        assertTrue(ProjectionConfig.setEnabled(app,false))
        legacy(listOf(b),5) // simulate an explicit edit via older application
        val conflict=snapshot()
        assertTrue(conflict.legacyConflict());assertFalse(conflict.coherent())
        assertFalse(conflict.servesCurrent());assertTrue(conflict.effective().isEmpty());assertTrue(conflict.pending())
        assertEquals(listOf(a),conflict.entries())
        assertFalse(ProjectionConfig.setEnabled(app,true))
        assertTrue(ProjectionConfig.legacyChoiceAvailable(app))
        assertEquals(ProjectionSelections.encode(listOf(a)),p.getString(saved,null))
        assertTrue(ProjectionConfig.resolveLegacy(app,false))
        assertFalse(snapshot().enabled());assertEquals(listOf(a),snapshot().entries())
        assertEquals("",p.getString(mirror,null));assertEquals(6L,snapshot().revision())
        legacy(listOf(b),7)
        assertTrue(ProjectionConfig.resolveLegacy(app,true))
        assertEquals(listOf(b),snapshot().entries());assertFalse(snapshot().enabled())
        assertTrue(snapshot().effective().isEmpty());assertEquals(8L,snapshot().revision())
    }
    @Test fun unavailableIdentitiesWhileOffPreservedAndMalformedStorageFailsOpen(){
        val a=ProjectionSelections.Entry(ComponentName("app.not.installed","app.not.installed.Main"),"A".repeat(64))
        legacy(listOf(a))
        assertTrue(snapshot().enabled());assertFalse(snapshot().valid());assertFalse(snapshot().servesCurrent())
        assertTrue(ProjectionConfig.setEnabled(app,false))
        assertFalse(snapshot().enabled());assertEquals(listOf(a),snapshot().entries())
        assertFalse(snapshot().valid());assertTrue(snapshot().servesCurrent())
        assertTrue(snapshot().effective().isEmpty());assertFalse(ProjectionConfig.setEnabled(app,true))
        val raw=p.getString(saved,null)
        assertTrue(p.edit().putString(mirror,"invalid").commit())
        assertTrue(snapshot().legacyConflict());assertFalse(snapshot().servesCurrent())
        assertFalse(ProjectionConfig.legacyChoiceAvailable(app))
        assertEquals(raw,p.getString(saved,null))
        assertTrue(ProjectionConfig.resolveLegacy(app,false));assertEquals(listOf(a),snapshot().entries())
        assertTrue(p.edit().putString(saved,"malformed").commit())
        assertFalse(snapshot().coherent());assertTrue(snapshot().effective().isEmpty());assertFalse(snapshot().servesCurrent())
        assertFalse(ProjectionConfig.setEnabled(app,true));assertEquals("malformed",p.getString(saved,null))
        assertTrue(ProjectionConfig.set(app,null));assertEquals("",p.getString(saved,null))
    }
}
