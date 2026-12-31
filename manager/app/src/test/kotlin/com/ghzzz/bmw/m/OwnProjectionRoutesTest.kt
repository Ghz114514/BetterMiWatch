package com.ghzzz.bmw.m
import android.content.ComponentName
import android.content.Intent
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
class OwnProjectionRoutesTest {
    @Test fun onlyExactSameSignerKnownEntriesAllowed(){
        val m=OwnProjectionRoutes.MANAGER_MAIN
        val q=OwnProjectionRoutes.QUICK_MAIN
        assertTrue(ProjectionConfig.packageAllowed(m.packageName))
        assertTrue(ProjectionConfig.packageAllowed(q.packageName))
        assertFalse(ProjectionConfig.packageAllowed("com.ghzzz.unrelated"))
        assertTrue(OwnProjectionRoutes.storedIdentityAllowed(m,OwnProjectionRoutes.SIGNER))
        assertTrue(OwnProjectionRoutes.storedIdentityAllowed(q,OwnProjectionRoutes.SIGNER))
        assertFalse(OwnProjectionRoutes.storedIdentityAllowed(m,"A".repeat(64)))
        assertFalse(OwnProjectionRoutes.storedIdentityAllowed(ComponentName(q.packageName,q.packageName+".Other"),OwnProjectionRoutes.SIGNER))
        assertNotNull(ProjectionSelections.encode(listOf(ProjectionSelections.Entry(m,OwnProjectionRoutes.SIGNER),ProjectionSelections.Entry(q,OwnProjectionRoutes.SIGNER))))
        assertNull(ProjectionSelections.encode(listOf(ProjectionSelections.Entry(q,"A".repeat(64)))))
    }
    @Test fun quickLaunchUsesSignedSettingsNeverProtectedLauncher(){
        val q=OwnProjectionRoutes.QUICK_MAIN
        assertTrue(OwnProjectionRoutes.launcherPermissionAllowed(q,ScopeReloadProtocol.HOME_RECEIVER_PERMISSION))
        assertFalse(OwnProjectionRoutes.launcherPermissionAllowed(q,"android.permission.WRITE_SECURE_SETTINGS"))
        assertFalse(OwnProjectionRoutes.launcherPermissionAllowed(OwnProjectionRoutes.MANAGER_MAIN,ScopeReloadProtocol.HOME_RECEIVER_PERMISSION))
        assertEquals(OwnProjectionRoutes.QUICK_SETTINGS,OwnProjectionRoutes.openIntent(q).component)
        assertEquals(OwnProjectionRoutes.MANAGER_MAIN,OwnProjectionRoutes.openIntent(OwnProjectionRoutes.MANAGER_MAIN).component)
        assertEquals(Intent.ACTION_MAIN,OwnProjectionRoutes.openIntent(OwnProjectionRoutes.MANAGER_MAIN).action)
        val pm=RuntimeEnvironment.getApplication().packageManager
        assertFalse(OwnProjectionRoutes.recoveryAvailable(pm,q,10042))
        assertFalse(OwnProjectionRoutes.recoveryAvailable(pm,OwnProjectionRoutes.MANAGER_MAIN,10042))
    }
}