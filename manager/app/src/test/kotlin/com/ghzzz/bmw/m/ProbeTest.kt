@file:Suppress("DEPRECATION")

package com.ghzzz.bmw.m

import android.content.ComponentName
import android.content.Intent
import android.content.pm.*
import android.os.Bundle
import com.ghzzz.bmw.contract.Entry
import com.ghzzz.bmw.contract.ModuleSpec
import com.ghzzz.bmw.contract.QuickLaunch
import com.ghzzz.bmw.contract.WristBack
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ProbeTest {
    private val app = RuntimeEnvironment.getApplication()
    private val pm = shadowOf(app.packageManager)
    private val probe = ModuleProbe(app)
    private val quick = QuickLaunch.spec
    private val gate = quick.entry as Entry.SignedSettings
    private val external = ModuleSpec("sample", "测试", "com.ghzzz.bmw.fixture", Entry.Launcher)
    private val fixture = external.packageName
    private val sig = Signature("0102")
    private val wrist = WristBack.spec

    private fun wristTarget(permission: String? = null, exported: Boolean = true): Scan {
        val pkg = wrist.packageName
        val name = "com.ghzzz.bmw.fixture.LauncherAlias"
        install(pkg, name, permission = permission, exported = exported, signer = Signature("aabb"))
        val query = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(pkg)
        pm.addResolveInfoForIntent(query, ResolveInfo().apply {
            activityInfo = app.packageManager.getActivityInfo(ComponentName(pkg, name), 0)
        })
        return probe.inspect(wrist)
    }

    @Test @Config(sdk = [30, 34, 35]) fun wristLaunchDoesNotCarryDataOrBorrowPrivileges() {
        assertEquals(wrist, catalog[wrist.id])
        val scan = wristTarget()
        assertEquals(Status.READY, scan.status)
        assertEquals(7L, scan.installed?.code)
        assertNull(scan.contractVersion)
        val intent = requireNotNull(scan.request(scan, true, false))
        assertEquals(ComponentName(wrist.packageName, "com.ghzzz.bmw.fixture.LauncherAlias"), intent.component)
        assertEquals(Intent.ACTION_MAIN, intent.action)
        assertEquals(setOf(Intent.CATEGORY_LAUNCHER), intent.categories)
        assertEquals(Intent.FLAG_ACTIVITY_NEW_TASK, intent.flags)
        assertNull(intent.clipData)
        assertNull(intent.data)
        assertNull(intent.extras)
        assertNull(scan.request(scan, false, false))
        assertNull(scan.request(scan, true, true))
    }

    @Test fun wristPageOnlyWhenStillMissingAndAllowed() {
        val missing = probe.inspect(wrist)
        val view = requireNotNull(missing.request(missing, true, true))
        assertEquals(Intent.ACTION_VIEW, view.action)
        assertEquals(wrist.officialPage.toString(), view.dataString)
        assertTrue(view.hasCategory(Intent.CATEGORY_BROWSABLE))
        assertNull(view.extras)
        assertNull(missing.request(missing, false, true))
        assertNull(missing.request(wristTarget(), true, true))
    }

    @Test fun wristInstallOrEntryChangedDuringTap() {
        val ready = wristTarget()
        val info = requireNotNull(ready.installed)
        for (other in listOf(info.copy(uid = info.uid + 1), info.copy(code = 8),
            info.copy(version = "new"), info.copy(installedAt = 12345), info.copy(updatedAt = 23456))) {
            assertNull(ready.request(ready.copy(installed = other), true, false))
        }
        assertNull(ready.request(ready.copy(component = ComponentName(wrist.packageName, "test.Other")), true, false))
        val different = ready.copy(component = ComponentName("test.other", "test.Other"))
        assertNull(different.request(different, true, false))
        pm.removePackage(wrist.packageName)
        assertNull(ready.request(probe.inspect(wrist), true, false))
    }

    @Test fun permissionGuardedLauncherBlockedEvenIfManagerHasPermission() {
        shadowOf(app).grantPermissions(gate.permission)
        val scan = wristTarget(permission = gate.permission)
        assertEquals(Status.PROTECTED, scan.status)
        assertNull(scan.request(scan, true, false))
        assertNull(scan.request(scan, true, true))
    }

    @Test fun privateLauncherIsNotInvoked() {
        val scan = wristTarget(exported = false)
        assertEquals(Status.PRIVATE, scan.status)
        assertNull(scan.request(scan, true, false))
    }

    @Test fun noLauncherIsNotAnAbsentPackage() {
        install(wrist.packageName, "test.Other")
        val scan = probe.inspect(wrist)
        assertEquals(Status.NO_ENTRY, scan.status)
        assertEquals("1.2.3", scan.installed?.version)
        assertNull(scan.request(scan, true, true))
    }

    private fun install(pkg: String, name: String, permission: String? = null, version: Int = 1,
                        signer: Signature = sig, exported: Boolean = true, suspended: Boolean = false) {
        val owner = PackageInfo().apply {
            packageName = pkg
            versionName = "1.2.3"
            longVersionCode = 7
            signatures = arrayOf(signer)
            applicationInfo = ApplicationInfo().apply {
                packageName = pkg
                enabled = true
                if (suspended) flags = flags or ApplicationInfo.FLAG_SUSPENDED
                metaData = Bundle().apply { putInt(gate.metadata, version) }
            }
            activities = arrayOf(ActivityInfo().apply {
                packageName = pkg
                this.name = name
                this.permission = permission
                this.exported = exported
                enabled = true
            })
        }
        owner.activities!!.single().applicationInfo = owner.applicationInfo
        pm.installPackage(owner)
    }

    private fun signed(version: Int = 1, same: Boolean = true, granted: Boolean = true,
                       owner: String = quick.packageName, protection: Int = PermissionInfo.PROTECTION_SIGNATURE,
                       permission: String? = gate.permission, exported: Boolean = true, suspended: Boolean = false): Scan {
        val self = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_SIGNATURES)
        self.signatures = arrayOf(sig)
        pm.installPackage(self)
        install(quick.packageName, gate.activity, permission, version, if (same) sig else Signature("0304"),
            exported, suspended)
        pm.addPermissionInfo(PermissionInfo().apply {
            name = gate.permission
            packageName = owner
            protectionLevel = protection
        })
        if (granted) shadowOf(app).grantPermissions(gate.permission)
        else shadowOf(app).denyPermissions(gate.permission)
        return probe.inspect(quick)
    }

    @Test fun absentOnlyOffersManualPage() {
        val scan = probe.inspect(quick)
        assertEquals(Status.MISSING, scan.status)
        assertNull(scan.request(scan, true, false))
        assertNull(scan.request(scan, false, true))
        assertEquals(quick.officialPage.toString(), scan.request(scan, true, true)?.dataString)
        val other = probe.inspect(external)
        assertNull(other.request(other, true, true))
    }

    @Test @Config(sdk = [30, 34, 35]) fun signedSettingsIsExplicitAndEmpty() {
        val scan = signed()
        assertEquals(Status.READY, scan.status)
        val intent = requireNotNull(scan.request(scan, true, false))
        assertEquals(ComponentName(quick.packageName, gate.activity), intent.component)
        assertNull(intent.action)
        assertNull(intent.data)
        assertNull(intent.clipData)
        assertNull(intent.extras)
        assertEquals(0, intent.flags)
        assertNull(scan.request(scan, true, true))
    }

    @Test fun wrongSigner() = assertEquals(Status.SIGNATURE, signed(same = false).status)
    @Test fun noContract() = assertEquals(Status.CONTRACT, signed(version = 0).status)
    @Test fun unknownContract() = assertEquals(Status.CONTRACT, signed(version = 2).status)
    @Test fun wrongOwner() = assertEquals(Status.PERMISSION, signed(owner = "test.other").status)
    @Test fun weakPermission() = assertEquals(Status.PERMISSION, signed(protection = PermissionInfo.PROTECTION_NORMAL).status)
    @Test fun noGrant() = assertEquals(Status.PERMISSION, signed(granted = false).status)
    @Test fun noActivityGuard() = assertEquals(Status.PERMISSION, signed(permission = null).status)
    @Test fun notExported() = assertEquals(Status.PRIVATE, signed(exported = false).status)
    @Test fun suspendedPackage() = assertEquals(Status.SUSPENDED, signed(suspended = true).status)

    @Test fun changesAndLocalDisableBlockPendingRequests() {
        val scan = signed()
        assertEquals(Status.READY, scan.status)
        assertNull(scan.request(scan, false, false))
        assertNull(scan.request(scan.copy(installed = scan.installed!!.copy(updatedAt = 2)), true, false))
        assertNull(scan.request(Scan(quick, Status.MISSING), true, false))
        for (reason in Status.entries - Status.READY) {
            val denied = scan.copy(status = reason)
            assertNull(denied.request(denied, true, false))
        }
    }

    @Test fun publicSettingsStayInDeclaredPackage() {
        install(fixture, "$fixture.Settings")
        val spec = external.copy(entry = Entry.PublicSettings("$fixture.Settings"))
        val scan = probe.inspect(spec)
        assertEquals(Status.READY, scan.status)
        assertEquals(ComponentName(fixture, "$fixture.Settings"), scan.request(scan, true, false)?.component)
        assertEquals(Status.NO_ENTRY, probe.inspect(external.copy(entry = Entry.PublicSettings("wrong.Activity"))).status)
    }

    @Test fun publicCannotReusePrivilegedPermission() {
        install(fixture, "$fixture.Settings", gate.permission)
        val scan = probe.inspect(external.copy(entry = Entry.PublicSettings("$fixture.Settings")))
        assertEquals(Status.PERMISSION, scan.status)
    }

    @Test fun noGuessWhenMultipleLauncherEntriesAreVisible() {
        val name = "$fixture.Home"
        install(fixture, name)
        val home = app.packageManager.getActivityInfo(ComponentName(fixture, name), 0)
        val query = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(fixture)
        for (suffix in listOf(".Home", ".Second")) {
            pm.addResolveInfoForIntent(query, ResolveInfo().apply {
                activityInfo = ActivityInfo(home).apply { this.name = fixture + suffix }
            })
        }
        val result = probe.inspect(external)
        assertEquals(Status.AMBIGUOUS, result.status)
        assertNull(result.request(result, true, false))
    }

    @Test fun recheckingDoesNotTurnASettingsTapIntoAnInstallRequest() {
        val current = signed()
        val missing = Scan(quick, Status.MISSING)
        assertNull(current.request(missing, true, false))
        assertNull(missing.request(current, true, true))
        assertNull(current.request(current.copy(component = ComponentName(fixture, "$fixture.Home")), true, false))
    }

    @Test fun launcherIsExplicitAndRechecked() {
        val name = "$fixture.Home"
        install(fixture, name)
        val component = ComponentName(fixture, name)
        val query = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(fixture)
        pm.addResolveInfoForIntent(query, ResolveInfo().apply {
            activityInfo = app.packageManager.getActivityInfo(component, 0)
        })
        val scan = probe.inspect(external)
        assertEquals(Status.READY, scan.status)
        assertEquals("1.2.3", scan.installed?.version)
        val launch = requireNotNull(scan.request(scan, true, false))
        assertEquals(component, launch.component)
        assertEquals(Intent.ACTION_MAIN, launch.action)
        assertTrue(launch.hasCategory(Intent.CATEGORY_LAUNCHER))
        assertNull(launch.extras)
        pm.removePackage(fixture)
        assertNull(scan.request(probe.inspect(external), true, false))
    }
}
