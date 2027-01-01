package com.ghzzz.bmw.m

import android.content.ComponentName
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.ResolveInfo
import android.content.pm.Signature
import android.content.pm.SigningInfo
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w240dp-h240dp-round-watch-xhdpi")
class ProjectionPagesTest {
    private val app = RuntimeEnvironment.getApplication()
    private val pm = app.packageManager
    private val p = app.getSharedPreferences("home_projection_v1", 0)
    private fun snapshot() = ProjectionConfig.snapshot(app)
    @Before fun reset() { assertTrue(p.edit().clear().commit()) }

    private fun row(name: String, page: RoundPage): View =
        views(page).first { it.contentDescription?.toString()?.startsWith(name + "，") == true }
    private fun views(view: View): Sequence<View> = sequence {
        yield(view); if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(views(view.getChildAt(i)))
    }
    private fun texts(view: View) = views(view).filterIsInstance<TextView>().map { it.text.toString() }.toList()
    private fun applyButton(page: RoundPage) =
        views(page).filterIsInstance<TextView>().firstOrNull { it.text.toString() == "重载桌面以应用" }

    private class Calls {
        val launches = mutableListOf<ProjectionSelections.Entry>()
        val toggles = mutableListOf<ComponentName>()
        val masters = mutableListOf<Boolean>()
        var reload = 0
        var manage = 0
        var back = 0
        var clear = 0
        var legacy = 0
        val actions = ProjectionActions(
            { masters.add(it) }, { reload++ }, { manage++ }, { launches.add(it) },
            { toggles.add(it) }, { clear++ }, { legacy++ }, { back++ }
        )
    }
    private fun home(s: ProjectionConfig.Snapshot, c: List<ProjectionConfig.Candidate>, calls: Calls,
                     busy: Boolean = false, accepted: Boolean = false, available: Boolean = true) =
        RoundPage(app).apply { projectionHome(s, ProjectionUiList(s, c), busy, true, available, accepted, calls.actions) }
    private fun editor(s: ProjectionConfig.Snapshot, c: List<ProjectionConfig.Candidate>, calls: Calls) =
        RoundPage(app).apply { projectionEditor(s, ProjectionUiList(s, c), false, false, calls.actions) }

    @Suppress("DEPRECATION")
    private fun install(name: String, uid: Int, flags: Int = 0, aliasTarget: String? = null): Pair<ProjectionSelections.Entry, ProjectionConfig.Candidate> {
        val pkg = "app.projection." + name.lowercase()
        val sig = Signature(byteArrayOf(10, 20, 30))
        val ai = ApplicationInfo().apply { packageName = pkg; this.uid = uid; enabled = true; this.flags = flags }
        val act = ActivityInfo().apply {
            packageName = pkg; this.name = pkg + ".Main"; enabled = true; exported = true
            applicationInfo = ai; targetActivity = aliasTarget
        }
        val signed = SigningInfo().apply { shadowOf(this).setSignatures(arrayOf(sig)) }
        shadowOf(pm).installPackage(PackageInfo().apply { packageName = pkg; applicationInfo = ai; activities = arrayOf(act); signingInfo = signed; signatures = arrayOf(sig) })
        shadowOf(pm).setPackagesForUid(uid, pkg)
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        shadowOf(pm).addResolveInfoForIntent(Intent(launcher).setPackage(pkg), ResolveInfo().apply { activityInfo = act })
        shadowOf(pm).addResolveInfoForIntent(launcher, ResolveInfo().apply { activityInfo = act })
        val component = ComponentName(pkg, act.name)
        val cert = ProjectionConfig.identity(pm, component)
        assertNotNull("real pinned identity", cert)
        return ProjectionSelections.Entry(component, cert!!) to ProjectionConfig.Candidate(component, name)
    }

    @Test fun homeHasMasterFirstSelectedAppsAndPlainLaunchLastManagementEntry() {
        val (entry, candidate) = install("Selected", 10042)
        val (_, other) = install("Other", 10043)
        assertTrue(ProjectionConfig.toggle(app, entry.component()))
        val calls = Calls()
        val page = home(snapshot(), listOf(other, candidate), calls)
        val master = row("启用隐藏桌面应用", page)
        val selected = row("Selected", page)
        val manage = row("管理隐藏应用", page)
        val column = page.getChildAt(0) as ViewGroup
        assertSame(master, column.getChildAt(1)) // heading then the first actual option row
        assertSame(manage, column.getChildAt(column.childCount - 1))
        assertTrue(texts(page).any { it == "保留的选中应用" })
        assertFalse(texts(page).any { it == "Other" })
        assertNull(applyButton(page))
        assertTrue(master.createAccessibilityNodeInfo().isCheckable)
        assertFalse(master.createAccessibilityNodeInfo().isChecked)
        assertFalse(selected.createAccessibilityNodeInfo().isCheckable)
        assertFalse(selected.isLongClickable)
        assertFalse(selected.performLongClick())
        assertTrue(selected.performClick())
        assertEquals(listOf(entry), calls.launches)
        assertTrue(calls.toggles.isEmpty())
        assertTrue(manage.performClick())
        assertEquals(1, calls.manage)
        assertTrue(master.performClick())
        assertEquals(listOf(true), calls.masters)
        // Route is still the exact normal launcher, checked using the real existing code.
        val intent = ProjectionConfig.launch(pm, entry)!!
        assertEquals(entry.component(), intent.component)
        assertEquals(Intent.ACTION_MAIN, intent.action)
        assertEquals(setOf(Intent.CATEGORY_LAUNCHER), intent.categories)
        assertNull(intent.extras)
    }

    @Test fun publicLauncherInventoryKeepsUnverifiedEntriesReadOnly() {
        val (_, ordinary) = install("Ordinary", 10042)
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        fun visible(pkg: String, alias: Boolean, system: Boolean): ComponentName {
            val act = ActivityInfo().apply {
                packageName = pkg; name = pkg + ".Entry"
                enabled = true; exported = true
                targetActivity = if (alias) pkg + ".Main" else null
                applicationInfo = ApplicationInfo().apply {
                    packageName = pkg; enabled = true
                    flags = if (system) ApplicationInfo.FLAG_SYSTEM else 0
                }
            }
            shadowOf(pm).addResolveInfoForIntent(launcher, ResolveInfo().apply { activityInfo = act })
            return ComponentName(pkg, act.name)
        }
        val alias = visible("app.inventory.aliasfixture", true, false)
        val system = visible("app.inventory.systemfixture", false, true)
        val inventory = VisibleLauncherInventory.read(pm, listOf(ordinary))
        assertTrue(inventory.readable)
        // These fixtures have no installed package/signature, so they stay visible as read-only
        // regardless of alias or system flags.
        assertTrue(inventory.entries.any { it.component == alias && it.reason == "入口身份或可恢复性尚未验证" })
        assertTrue(inventory.entries.any { it.component == system && it.reason == "入口身份或可恢复性尚未验证" })
        assertFalse(inventory.entries.any { it.component == ordinary.component() })
        assertTrue(snapshot().entries().isEmpty())
    }

    @Test fun systemOemAndAliasPackagesCanBeSelectedAfterRelaxation() {
        val (system, _) = install("SystemManager", 10042, ApplicationInfo.FLAG_SYSTEM)
        val (alias, _) = install("AliasManager", 10043, aliasTarget = "app.projection.aliasmanager.Target")
        assertNotNull(ProjectionConfig.identity(pm, system.component()))
        assertNotNull(ProjectionConfig.identity(pm, alias.component()))
        assertTrue(ProjectionConfig.toggle(app, system.component()))
        assertTrue(ProjectionConfig.toggle(app, alias.component()))
        assertEquals(setOf(system.component(), alias.component()), snapshot().entries().map { it.component() }.toSet())
        assertTrue(ProjectionConfig.verify(pm, snapshot().entries()))
        assertTrue(ProjectionConfig.packageAllowed("com.miui.securitycenter"))
        assertTrue(ProjectionConfig.packageAllowed("com.xiaomi.miwear.settings"))
        assertTrue(ProjectionConfig.packageAllowed("com.android.settings"))
        assertTrue(ProjectionConfig.packageAllowed("com.google.android.gms"))
    }

    @Test fun appWithMultipleLauncherEntriesUsesItsVerifiedRoute() {
        val pkg = "app.projection.multientry"
        val uid = 10045
        val sig = Signature(byteArrayOf(11, 12, 13))
        val ai = ApplicationInfo().apply { packageName = pkg; this.uid = uid; enabled = true }
        val first = ActivityInfo().apply { packageName = pkg; name = pkg + ".Main"; enabled = true; exported = true; applicationInfo = ai }
        val second = ActivityInfo().apply { packageName = pkg; name = pkg + ".Second"; enabled = true; exported = true; applicationInfo = ai }
        val signed = SigningInfo().apply { shadowOf(this).setSignatures(arrayOf(sig)) }
        shadowOf(pm).installPackage(PackageInfo().apply {
            packageName = pkg; applicationInfo = ai; activities = arrayOf(first, second); signingInfo = signed; signatures = arrayOf(sig)
        })
        shadowOf(pm).setPackagesForUid(uid, pkg)
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        shadowOf(pm).addResolveInfoForIntent(Intent(launcher).setPackage(pkg), ResolveInfo().apply { activityInfo = first })
        shadowOf(pm).addResolveInfoForIntent(Intent(launcher).setPackage(pkg), ResolveInfo().apply { activityInfo = second })
        shadowOf(pm).addResolveInfoForIntent(launcher, ResolveInfo().apply { activityInfo = first })
        shadowOf(pm).addResolveInfoForIntent(launcher, ResolveInfo().apply { activityInfo = second })
        val cert = ProjectionConfig.identity(pm, ComponentName(pkg, first.name))
        assertNotNull(cert)
        assertNotNull(ProjectionConfig.identity(pm, ComponentName(pkg, second.name)))
        assertTrue(ProjectionConfig.toggle(app, ComponentName(pkg, first.name)))
        assertTrue(ProjectionConfig.verify(pm, snapshot().entries()))
        val offered = ProjectionConfig.choices(app).filter { it.component().packageName == pkg }
        assertEquals(1, offered.size)
        assertTrue(offered.single().component() == ComponentName(pkg, first.name) || offered.single().component() == ComponentName(pkg, second.name))
    }


    @Test fun readOnlyLauncherEntriesAreVisibleButCannotToggleOrLaunch() {
        val (_, ordinary) = install("Ordinary", 10042)
        val alias = ComponentName("app.inventory.alias", "app.inventory.alias.Launcher")
        val protected = ComponentName("app.inventory.essential", "app.inventory.essential.Main")
        val inventory = VisibleLauncherInventory(listOf(
            VisibleLauncherEntry(alias, "Alias fixture", "桌面入口别名尚未验证"),
            VisibleLauncherEntry(protected, "Essential fixture", "系统、权限或恢复入口")
        ))
        val calls = Calls()
        val page = RoundPage(app).apply {
            projectionEditor(snapshot(), ProjectionUiList(snapshot(), listOf(ordinary), inventory), false, false, calls.actions)
        }
        for (name in listOf("Alias fixture", "Essential fixture")) {
            val target = row(name, page)
            assertFalse(target.createAccessibilityNodeInfo().isCheckable)
            assertFalse(target.isClickable)
            assertFalse(target.performClick())
        }
        assertTrue(calls.toggles.isEmpty())
        assertTrue(calls.launches.isEmpty())
        assertTrue(snapshot().entries().isEmpty())
    }


    @Test fun managementAlwaysPinsSelectedFirstAndClicksDoNotLaunch() {
        val (z, cz) = install("Zulu", 10042)
        val (_, ca) = install("Alpha", 10043)
        val (m, cm) = install("Mango", 10044)
        assertTrue(ProjectionConfig.toggle(app, z.component()))
        assertTrue(ProjectionConfig.toggle(app, m.component()))
        val calls = Calls()
        val page = editor(snapshot(), listOf(ca, cz, cm), calls)
        val labels = texts(page)
        assertTrue(labels.indexOf("Mango") < labels.indexOf("Zulu"))
        assertTrue(labels.indexOf("Zulu") < labels.indexOf("Alpha"))
        assertNull(applyButton(page))
        for (name in listOf("Mango", "Zulu", "Alpha")) {
            val target = row(name, page)
            assertTrue(target.createAccessibilityNodeInfo().isCheckable)
            assertEquals(name != "Alpha", target.createAccessibilityNodeInfo().isChecked)
            assertFalse(target.isLongClickable)
            assertFalse(target.performLongClick())
            assertFalse(target.createAccessibilityNodeInfo().actionList.any { it.label?.toString()?.startsWith("打开") == true })
            assertTrue(target.performClick())
        }
        assertFalse(texts(page).any { it == "打开" || it.contains("左滑") || it.contains("长按") })
        assertTrue(calls.launches.isEmpty())
        assertEquals(listOf(m.component(), z.component(), ca.component()), calls.toggles)
        assertTrue(row("清空隐藏名单", page).performClick())
        assertEquals(1, calls.clear)
    }

    @Test fun desiredRevisionAndProofControlVisibilityAcrossRebuildAndDisable() {
        val (a, c) = install("Selected", 10042)
        val calls = Calls()
        assertTrue(ProjectionConfig.toggle(app, a.component()))
        assertFalse(hasProjectionApplyPending(snapshot()))
        assertTrue(ProjectionConfig.setEnabled(app, true))
        val rev = snapshot().revision()
        assertTrue(hasProjectionApplyPending(snapshot()))
        val first = home(snapshot(), listOf(c), calls)
        assertNotNull(applyButton(first))
        // Still pending after request accepted or unavailable; neither is confirmation.
        val blocked = home(snapshot(), listOf(c), calls, busy = true, accepted = true)
        assertNotNull(applyButton(blocked))
        assertFalse(applyButton(blocked)!!.isEnabled)
        val failed = home(snapshot(), listOf(c), calls, available = false)
        assertNotNull(applyButton(failed))
        assertTrue(hasProjectionApplyPending(snapshot()))
        ProjectionConfig.recordReceipt(app, rev - 1, 45672, 50, true)
        val attempt = ProjectionConfig.beginRoot(app)!!
        ProjectionConfig.selfExited(app, attempt, 45672, 90)
        assertNotNull(applyButton(home(snapshot(), listOf(c), calls)))
        ProjectionConfig.recordReceipt(app, rev, 45672, 100, true)
        assertNotNull(applyButton(home(snapshot(), listOf(c), calls)))
        ProjectionConfig.recordReceipt(app, rev, 45673, 101, true)
        assertFalse(hasProjectionApplyPending(snapshot()))
        assertNull(applyButton(home(snapshot(), listOf(c), calls)))
        // Disable after the actual matching proof: new durable revision, unchanged saved list.
        assertTrue(ProjectionConfig.setEnabled(app, false))
        val disabled = snapshot()
        assertEquals(listOf(a), disabled.entries())
        assertTrue(disabled.effective().isEmpty())
        assertTrue(hasProjectionApplyPending(disabled))
        val rebuilt = home(snapshot(), listOf(c), calls)
        assertTrue(texts(rebuilt).contains("保留的选中应用"))
        assertTrue(texts(rebuilt).any { it.contains("待重载恢复") })
        val control = applyButton(rebuilt)!!
        assertTrue(control.performClick()); assertEquals(1, calls.reload)
        val (_, other) = install("Other", 10043)
        assertTrue(ProjectionConfig.toggle(app, other.component()))
        assertEquals(disabled.revision(), snapshot().revision())
        assertTrue(hasProjectionApplyPending(snapshot()))
        assertNotNull(applyButton(home(snapshot(), listOf(c, other), calls)))
    }

    @Test fun conflictShowsRecoveryWithoutPretendingAnAppliedOrNewRevision() {
        val corrupt = ProjectionConfig.Snapshot(emptyList(), false, 5L, 5L, -1L, false, false, true)
        assertFalse(hasProjectionApplyPending(corrupt))
        val calls = Calls()
        val home = home(corrupt, emptyList(), calls)
        assertNull(applyButton(home))
        assertTrue(texts(home).any { it.contains("默认全显") })
        val editor = editor(corrupt, emptyList(), calls)
        assertTrue(views(editor).filterIsInstance<TextView>().first { it.text == "保留本版名单" }.performClick())
        assertEquals(1, calls.legacy)
        assertFalse(row("清空隐藏名单", editor).createAccessibilityNodeInfo().isCheckable)
    }

    @Test fun navigationRestoresEditorAndReturnsToPendingActionOrPreviousScroll() {
        val nav = ProjectionNavigation()
        assertFalse(nav.editing)
        assertNull(nav.back(false))
        nav.enter(317)
        val saved = Bundle()
        nav.save(saved, 555)
        val restored = ProjectionNavigation(saved)
        assertTrue(restored.editing)
        assertEquals(555, restored.initialOffset)
        assertEquals(317, restored.back(false))
        assertFalse(restored.editing)
        assertNull(restored.back(false))
        restored.enter(317)
        assertEquals(0, restored.back(true))
    }

    @Test fun unavailableSavedAppCanBeRemovedButNeverLaunchedFromHome() {
        val component = ComponentName("app.projection.missing", "app.projection.missing.Main")
        val entry = ProjectionSelections.Entry(component, "A".repeat(64))
        val s = ProjectionConfig.Snapshot(listOf(entry), false, 1L, 0L, -1L, false, true, false)
        val calls = Calls()
        val main = home(s, emptyList(), calls)
        val target = row(component.packageName, main)
        assertFalse(target.isEnabled)
        assertFalse(target.performClick())
        assertTrue(calls.launches.isEmpty())
        val management = editor(s, emptyList(), calls)
        assertTrue(row(component.packageName, management).isEnabled)
        assertTrue(row(component.packageName, management).performClick())
        assertEquals(listOf(component), calls.toggles)
    }
}
