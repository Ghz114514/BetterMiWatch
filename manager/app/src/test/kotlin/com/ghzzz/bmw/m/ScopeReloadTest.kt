package com.ghzzz.bmw.m

import android.content.ComponentName
import android.content.Intent
import android.content.pm.PermissionInfo
import android.net.Uri
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ScopeReloadTest {
    @Test fun requestIsExactOneTargetNoArgumentsOrComponents() {
        val request = ScopeReloadProtocol.request()
        assertEquals("com.xiaomi.miwear.settings", request.getPackage())
        assertTrue(ScopeReloadProtocol.accepts(request))
        assertFalse(ScopeReloadProtocol.accepts(Intent(request).setPackage("com.android.phone")))
        assertFalse(ScopeReloadProtocol.accepts(Intent(request).setAction("other")))
        assertFalse(ScopeReloadProtocol.accepts(Intent(request).putExtra("package", "android")))
        assertFalse(ScopeReloadProtocol.accepts(Intent(request).setData(Uri.parse("file:///data"))))
        assertFalse(ScopeReloadProtocol.accepts(Intent(request).setComponent(ComponentName("android", "Service"))))
        assertFalse(ScopeReloadProtocol.accepts(Intent(request).setFlags(0)))
        assertFalse(ScopeReloadProtocol.accepts(Intent(request).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)))
        assertTrue(ScopeReloadProtocol.accepts(Intent(request).addFlags(Intent.FLAG_EXCLUDE_STOPPED_PACKAGES)))
    }

    @Test fun homeRequestIsSeparateFixedAndCannotSelectOtherProcess() {
        val req = ScopeReloadProtocol.homeRequest()
        assertEquals(ScopeReloadProtocol.HOME, req.getPackage())
        assertTrue(ScopeReloadProtocol.acceptsHome(req))
        assertFalse(ScopeReloadProtocol.accepts(req))
        assertFalse(ScopeReloadProtocol.acceptsHome(ScopeReloadProtocol.request()))
        assertFalse(ScopeReloadProtocol.acceptsHome(Intent(req).setPackage("com.android.phone")))
        assertFalse(ScopeReloadProtocol.acceptsHome(Intent(req).putExtra("pid", 1)))
        assertFalse(ScopeReloadProtocol.acceptsHome(Intent(req).setFlags(0)))
    }

    @Test fun homeMustHaveOwnUidAndExactMainProcess() {
        val pkg = ScopeReloadProtocol.HOME
        assertTrue(ScopeReloadProtocol.homeMainProcess(pkg,pkg,10042,10042,arrayOf(pkg)))
        assertFalse(ScopeReloadProtocol.homeMainProcess(pkg,pkg,1000,1000,arrayOf(pkg)))
        assertFalse(ScopeReloadProtocol.homeMainProcess(pkg,pkg+":remote",10042,10042,arrayOf(pkg)))
        assertFalse(ScopeReloadProtocol.homeMainProcess(pkg,pkg,10042,10043,arrayOf(pkg)))
        assertFalse(ScopeReloadProtocol.homeMainProcess(pkg,pkg,10042,10042,arrayOf(pkg,"com.android.phone")))
        val pm = RuntimeEnvironment.getApplication().packageManager
        assertFalse(ScopeReloadProtocol.homeAvailable(pm))
    }

    @Test fun sharedUidAndForeignProcessRejectedEvenAtSystemUid() {
        val target = ScopeReloadProtocol.TARGET
        assertTrue(ScopeReloadProtocol.ownMainProcess(target, target, 1000))
        assertFalse(ScopeReloadProtocol.ownMainProcess(target, "com.android.phone", 1000))
        assertFalse(ScopeReloadProtocol.ownMainProcess(target, target + ":xiaoai", 1000))
        assertFalse(ScopeReloadProtocol.ownMainProcess("android", target, 1000))
        assertFalse(ScopeReloadProtocol.ownMainProcess(target, target, 100001000))
        assertFalse(ScopeReloadProtocol.ownMainProcess(target, target, 10001))
    }

    @Test fun actualSenderMustBeExactPackageAndUnsharedVerifiedUid() {
        val mgr = ScopeReloadProtocol.OWNER
        assertTrue(ScopeReloadProtocol.senderMatches(10042, mgr, 10042, arrayOf(mgr)))
        assertFalse(ScopeReloadProtocol.senderMatches(-1, null, 10042, arrayOf(mgr)))
        assertFalse(ScopeReloadProtocol.senderMatches(10043, mgr, 10042, arrayOf(mgr)))
        assertFalse(ScopeReloadProtocol.senderMatches(10042, "evil", 10042, arrayOf(mgr)))
        assertFalse(ScopeReloadProtocol.senderMatches(10042, mgr, 10042, arrayOf(mgr, "evil")))
        assertFalse(ScopeReloadProtocol.senderMatches(1000, mgr, 1000, arrayOf(mgr)))
    }

    @Test fun absentSignaturePermissionOrForeignOwnerNeverAuthorizes() {
        val app = RuntimeEnvironment.getApplication()
        val pm = app.packageManager
        assertFalse(ScopeReloadProtocol.ownsPermission(pm))
        shadowOf(pm).addPermissionInfo(PermissionInfo().apply {
            name = ScopeReloadProtocol.PERMISSION
            packageName = "other"
            protectionLevel = PermissionInfo.PROTECTION_SIGNATURE
        })
        assertFalse(ScopeReloadProtocol.ownsPermission(pm))
        shadowOf(pm).addPermissionInfo(PermissionInfo().apply {
            name = ScopeReloadProtocol.PERMISSION
            packageName = ScopeReloadProtocol.OWNER
            protectionLevel = PermissionInfo.PROTECTION_NORMAL
        })
        assertFalse(ScopeReloadProtocol.ownsPermission(pm))
    }

    @Test fun confirmationIsOneShotCancelledOnPauseAndIndependentVersionCannotReview() {
        val gate = ReloadConsent()
        assertFalse(gate.review(false, true, false))
        assertFalse(gate.confirm(true, true, false))
        assertFalse(gate.review(true, false, false))
        assertFalse(gate.review(true, true, true))
        assertTrue(gate.review(true, true, false))
        assertFalse(gate.review(true, true, false))
        assertFalse(gate.confirm(true, false, false))
        assertFalse(gate.confirm(true, true, false))
        assertTrue(gate.review(true, true, false))
        gate.cancel()
        assertFalse(gate.confirm(true, true, false))
        assertTrue(gate.review(true, true, false))
        assertTrue(gate.confirm(true, true, false))
        assertFalse(gate.confirm(true, true, false))
    }

    @Test fun trackerReportsDeniedErrorTimeoutWithoutClaimingReloadAndBlocksDuplicates() {
        val state = ReloadTracker()
        assertNull(state.begin(false, true))
        assertEquals(ReloadStatus.IDLE, state.status)
        assertNull(state.begin(true, false))
        assertEquals(ReloadStatus.UNAVAILABLE, state.status)
        val id = state.begin(true, true)!!
        assertNull(state.begin(true, true))
        assertEquals(ReloadStatus.PENDING, state.status)
        assertTrue(state.finish(id, ReloadStatus.TIMEOUT))
        assertFalse(state.finish(id, ReloadStatus.ACCEPTED))
        val retry = state.begin(true, true)!!
        assertNotEquals(id, retry)
        assertFalse(state.finish(id, ReloadStatus.ACCEPTED))
        assertTrue(state.finish(retry, ReloadStatus.NOT_ACCEPTED))
        val another = state.begin(true, true)!!
        assertTrue(state.finish(another, ReloadStatus.ERROR))
        val accepted = state.begin(true, true)!!
        assertTrue(state.finish(accepted, ReloadStatus.ACCEPTED))
        assertEquals("已受理 · 请重新打开设置", state.status.label)
    }

    @Test fun independentClientNeverDispatchesEvenIfCalledAsConfirmed() {
        assertFalse(BuildConfig.SETTINGS_ENTRY)
        val app = RuntimeEnvironment.getApplication()
        var called = 0
        ScopeReloadClient.start(app, true) { called++ }
        assertEquals(1, called)
        assertEquals(ReloadStatus.UNAVAILABLE, ScopeReloadClient.status)
        assertFalse(shadowOf(app).broadcastIntents.any { it.action == ScopeReloadProtocol.ACTION })
    }
}