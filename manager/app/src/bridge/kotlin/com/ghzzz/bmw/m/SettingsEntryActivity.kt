package com.ghzzz.bmw.m

import android.app.Activity
import android.app.KeyguardManager
import android.content.ComponentName
import android.content.Intent
import android.os.Build
import android.os.Bundle
import com.ghzzz.bmw.nativeprefs.Bridge

/** One-way trampoline. Reconstruct the destination, discard every inbound field and return no data. */
class SettingsEntryActivity : Activity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        try {
            if (state == null && Build.VERSION.SDK_INT >= 34 &&
                callingActivity == ComponentName(Caller.PKG, Caller.ACTIVITY) &&
                callingPackage == Caller.PKG && launchedFromPackage == Caller.PKG &&
                Caller.allowed(packageManager, launchedFromUid) &&
                getSystemService(KeyguardManager::class.java)?.isDeviceLocked == false &&
                Bridge.accepts(intent, packageName) &&
                Bridge.manager(packageManager, packageName, Caller.PERMISSION).applicationInfo?.uid == applicationInfo.uid &&
                SettingsEntryState.read(this) == true) {
                LauncherVisibility.verifiedRoute()
                startActivity(Intent(this, ManagerActivity::class.java))
            }
        } catch (_: Exception) {
            LauncherVisibility.discardRoute()
            // Missing identity, incompatible request or package replaced during the handoff.
        } finally {
            finish()
        }
    }
}
