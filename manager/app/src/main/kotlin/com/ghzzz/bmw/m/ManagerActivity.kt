package com.ghzzz.bmw.m

import android.app.Activity
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.os.PatternMatcher
import android.view.InputDevice
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.Toast
import android.window.OnBackInvokedDispatcher
import com.ghzzz.bmw.contract.Entry
import com.ghzzz.bmw.contract.QuickLaunch
import com.ghzzz.bmw.contract.WristBack
import kotlinx.coroutines.*
import kotlin.math.roundToInt

class ManagerActivity : Activity() {
    private val ui = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val probe by lazy { ModuleProbe(applicationContext) }
    private val gates by lazy { EntryGates(applicationContext) }
    private var scans = emptyList<Scan>()
    /** Read-only shortcut state is refreshed with module state, off the UI thread. */
    private data class ShortcutRoutes(
        val developer: Boolean = false,
        val baka: InstalledShortcut.Availability = InstalledShortcut.Availability(),
        val dirty: InstalledShortcut.Availability = InstalledShortcut.Availability(),
        val shizuku: InstalledShortcut.Availability = InstalledShortcut.Availability(),
        val installer: InstalledShortcut.Availability = InstalledShortcut.Availability()
    )
    private var shortcuts = ShortcutRoutes()
    private val shortcutPackages = setOf(InstalledShortcut.BAKASU, InstalledShortcut.WEAR_DIRTY_FRAG, InstalledShortcut.SHIZUKU, InstalledShortcut.INSTALLER_X,
        DeveloperSettingsRoute.TARGET.packageName)
    private var selected: String? = null
    private var managing = false
    private var active = false
    private var loading: Job? = null
    private var opening: Job? = null
    private var checking: Job? = null
    private var wristAccess: WristAccess? = null
    private var displayedAccess: WristAccess? = null
    private var displayedGates = emptyList<Boolean>()
    private var displayedEntry: Boolean? = null

    private var displayedReloadStatus = ReloadStatus.IDLE
    private var displayedRootRevision = -1
    private var reloadDialog: RoundConfirmDialog? = null
    private val reloadConsent = ReloadConsent()

    private lateinit var page: RoundPage
    private var homeY = 0
    private var manageY = 0
    private var restoredOffset: Int? = null

    private val changes = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val pkg = intent.data?.schemeSpecificPart ?: return
            if (catalog.modules.none { it.packageName == pkg } && pkg !in shortcutPackages) return
            // An update sends REMOVED, ADDED, REPLACED. Only ADDED represents the new install.
            if (intent.action == Intent.ACTION_PACKAGE_REMOVED && intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) {
                opening?.cancel()
                return
            }
            refresh(pkg)
        }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        LauncherVisibility.consumeRoute()
        LauncherVisibility.recover(this)
        // Only internal navigation from our own saved state. Never route on incoming extras or URI.
        selected = state?.getString("module")?.takeIf { catalog[it] != null }
        managing = state?.getBoolean("managing") == true && catalog.modules.size > 1
        homeY = state?.getInt("homeY") ?: 0
        manageY = state?.getInt("manageY") ?: 0
        restoredOffset = state?.getInt("offset")
        if (Build.VERSION.SDK_INT >= 33) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) { back() }
        }
        page = RoundPage(this, true).apply { brand(); heading(getString(R.string.app_name), true); note("正在检查入口") }
        setContentView(page)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Never infer a verified entry from Intent fields.
        LauncherVisibility.consumeRoute()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("module", selected)
        outState.putBoolean("managing", managing)
        outState.putInt("homeY", if (!managing && selected == null) page.scrollY else homeY)
        outState.putInt("manageY", if (managing && selected == null) page.scrollY else manageY)
        outState.putInt("offset", page.scrollY)
    }

    override fun onResume() {
        super.onResume()
        active = true
        registerReceiver(changes, IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
            catalog.modules.forEach { addDataSchemeSpecificPart(it.packageName, PatternMatcher.PATTERN_LITERAL) }
            shortcutPackages.forEach { addDataSchemeSpecificPart(it, PatternMatcher.PATTERN_LITERAL) }
        })
        refresh()
    }

    override fun onPause() {
        active = false
        reloadConsent.cancel()
        RootReloadClient.cancel()
        reloadDialog?.dismiss()
        reloadDialog = null
        unregisterReceiver(changes)
        loading?.cancel()
        opening?.cancel()
        clearDiagnostic()
        super.onPause()
    }

    override fun onDestroy() {
        ui.cancel()
        super.onDestroy()
    }

    private fun clearDiagnostic() {
        checking?.cancel()
        wristAccess = null
    }

    private fun refresh(changed: String? = null) {
        opening?.cancel()
        clearDiagnostic()
        val firstLoad = scans.isEmpty()
        val previous = scans.takeIf { it.isNotEmpty() && loading?.isActive != true && changed != null }
        loading?.cancel()
        loading = ui.launch {
            val (updated, updatedShortcuts) = withContext(Dispatchers.IO) {
                // Warm preferences once, without copying the entire map on every resume.
                if (firstLoad) gates.read(QuickLaunch.spec.id)
                val modules = catalog.modules.mapIndexed { index, spec ->
                    ensureActive()
                    if (previous != null && spec.packageName != changed) previous[index] else probe.inspect(spec)
                }
                ensureActive()
                val pm = packageManager
                modules to ShortcutRoutes(
                    DeveloperSettingsRoute.resolve(pm) != null,
                    InstalledShortcut.inspect(pm, InstalledShortcut.BAKASU),
                    InstalledShortcut.inspect(pm, InstalledShortcut.WEAR_DIRTY_FRAG),
                    InstalledShortcut.inspect(pm, InstalledShortcut.SHIZUKU),
                    InstalledShortcut.inspect(pm, InstalledShortcut.INSTALLER_X)
                )
            }
            // Recheck on every resume. Only retain the view when its captured Scan values
            // (including install, UID and component), gate states and diagnostic still match.
            if (updated == scans && updatedShortcuts == shortcuts && restoredOffset == null && displayedAccess == wristAccess &&
                displayedGates == updated.map(::enabled) &&
                (!managing || selected != null || (displayedEntry == SettingsEntryState.read(this@ManagerActivity) &&
                    displayedReloadStatus == ScopeReloadClient.status && displayedRootRevision == RootReloadClient.revision))) return@launch
            scans = updated
            shortcuts = updatedShortcuts
            render(restoredOffset ?: page.scrollY)
            restoredOffset = null
        }
    }

    @Deprecated("Pre-33 back navigation")
    override fun onBackPressed() = back()

    private fun back() {
        opening?.cancel()
        clearDiagnostic()
        when {
            selected != null -> {
                selected = null
                render(if (managing) manageY else homeY)
            }
            managing -> {
                managing = false
                render(homeY)
            }
            else -> finish()
        }
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if(::page.isInitialized && page.crownScroll(event))return true
        return super.dispatchGenericMotionEvent(event)
    }

    private fun enabled(scan: Scan) = gates.read(scan.spec.id)

    private fun detail(scan: Scan) {
        opening?.cancel()
        if (managing) manageY = page.scrollY else homeY = page.scrollY
        selected = scan.spec.id
        render(0)
    }

    private fun render(offset: Int) {
        if (!active || scans.isEmpty()) return
        val current = scans.find { it.spec.id == selected }
        val newPage = RoundPage(this, current == null && !managing)
        if (current != null) newPage.details(current) else with(newPage) {
            if (managing) heading("管理与诊断") else {
                brand()
                heading(getString(R.string.app_name), true)
                fun installedShortcut(title: String, fullTitle: String, pkg: String, fallback: Int,
                                      availability: InstalledShortcut.Availability): RoundShortcut {
                    val route = availability.route
                    val project = ShortcutProject.find(pkg)?.takeIf { availability.missing }
                    val drawable = route?.let {
                        try { packageManager.getActivityIcon(it.component) } catch (_: RuntimeException) { null }
                        catch (_: android.content.pm.PackageManager.NameNotFoundException) { null }
                    }
                    val summary = when {
                        route != null -> "打开 · " + route.actualLabel
                        project != null -> "未安装 · 查看项目"
                        availability.missing -> "未安装"
                        else -> "公开入口不可用"
                    }
                    return RoundShortcut(title, "$fullTitle，$summary", fallback, drawable,
                        action = if (route == null && project == null) null else { {
                            opening?.cancel()
                            if (active && hasWindowFocus() && reloadUnlocked(this@ManagerActivity)) {
                                val pm = packageManager
                                val next = if (route != null) InstalledShortcut.open(pm, pkg, route)
                                else if (project != null && InstalledShortcut.inspect(pm, pkg).missing)
                                    ShortcutProjectActivity.route(this@ManagerActivity, project)
                                else null
                                if (next == null) message("应用入口已变化")
                                else try { startActivity(next) } catch (_: RuntimeException) { message("系统未允许打开该入口") }
                            }
                        } })
                }
                val dev=RoundShortcut("开发者",if(shortcuts.developer)"开发者选项，原生系统设置" else "开发者选项，当前系统入口不可用",
                    R.drawable.ic_shortcut_developer,
                    action=if(!shortcuts.developer)null else {{
                        opening?.cancel()
                        if(active&&hasWindowFocus()&&reloadUnlocked(this@ManagerActivity)){
                            val current=DeveloperSettingsRoute.resolve(packageManager)
                            if(current==null)message("系统入口已变化")
                            else try{startActivity(current)}catch(_:RuntimeException){message("开发者选项暂不可打开")}
                        }
                    }})
                val config = resources.configuration
                val compact = minOf(config.screenWidthDp, config.screenHeightDp) < 216 || config.fontScale > 1.1f
                shortcutRow(dev,
                    installedShortcut("BakaSU", "BakaSU", InstalledShortcut.BAKASU, R.drawable.ic_shortcut_root, shortcuts.baka),
                    installedShortcut(if (compact) "WDF" else "DirtyFrag", "WearDirtyFrag",
                        InstalledShortcut.WEAR_DIRTY_FRAG, R.drawable.ic_shortcut_frag, shortcuts.dirty))
                val shizuku = installedShortcut("Whizuku", "Whizuku", InstalledShortcut.SHIZUKU,
                    R.drawable.ic_shortcut_root, shortcuts.shizuku)
                shortcutRow(shizuku,
                    installedShortcut("InstallerX", "InstallerX Revived", InstalledShortcut.INSTALLER_X,
                        R.drawable.ic_launch, shortcuts.installer))
                section("应用扩展", gap = 16)
            }
            for (scan in scans) {
                val icon = when (scan.spec) {
                    QuickLaunch.spec -> R.drawable.ic_launch
                    WristBack.spec -> R.drawable.ic_return
                    else -> R.drawable.ic_manager
                }
                val summary = when {
                    !enabled(scan) -> "入口已关闭"
                    scan.status != Status.READY -> scan.status.label
                    scan.spec.entry == Entry.Launcher -> "打开 · ${scan.installed?.version}"
                    else -> "设置 · ${scan.installed?.version}"
                }
                row(scan.spec.title, summary, icon) {
                    if (managing || !enabled(scan) || scan.status != Status.READY) detail(scan)
                    else open(scan)
                }
            }
            if (managing && BuildConfig.SETTINGS_ENTRY) {
                settingsEntry()
                note("已恢复管理器桌面入口\nLSPosed 和系统设置可继续打开")
            }
            if (managing) scopeReloadRow()
            if (!managing) section("系统功能", gap = 20)
            if (!managing) row("系统手动更新", "下载与原生更新", R.drawable.ic_system_update) {
                opening?.cancel()
                if (active && hasWindowFocus()) startActivity(Intent(this@ManagerActivity, OtaActivity::class.java))
            }
            if (!managing) row("自动亮度", "光感与亮度状态", R.drawable.ic_brightness) {
                opening?.cancel()
                if (active && hasWindowFocus()) startActivity(Intent(this@ManagerActivity, BrightnessActivity::class.java))
            }
            if (!managing) row("5 GHz Wi-Fi", "频段与信道诊断", R.drawable.ic_wifi) {
                opening?.cancel()
                if (active && hasWindowFocus()) startActivity(Intent(this@ManagerActivity, WifiActivity::class.java))
            }
            if (!managing && BuildConfig.HOME_EXPERIMENT) row("隐藏桌面应用", "整理桌面显示", R.drawable.ic_hidden_apps) {
                opening?.cancel()
                if (active && hasWindowFocus()) startActivity(Intent(this@ManagerActivity, ProjectionSettingsActivity::class.java))
            }
            if (!managing) section("管理", gap = 20)
            if (!managing) row("管理与诊断") {
                if (scans.size == 1) detail(scans.single()) else {
                    opening?.cancel()
                    homeY = page.scrollY
                    managing = true
                    render(0)
                }
            }
            if (!managing) row("关于") {
                opening?.cancel()
                if (active && hasWindowFocus()) startActivity(Intent(this@ManagerActivity, AboutActivity::class.java))
            }
        }
        page = newPage
        displayedAccess = wristAccess
        displayedGates = scans.map(::enabled)
        displayedReloadStatus = ScopeReloadClient.status
        displayedRootRevision = RootReloadClient.revision
        setContentView(newPage)
        newPage.requestFocus()
        if (offset > 0) newPage.post { newPage.scrollTo(0, offset) }
    }

    private fun RoundPage.scopeReloadRow() {
        if (!BuildConfig.SETTINGS_ENTRY) {
            row("重启作用域内应用", "独立版未声明作用域", action = null)
            return
        }
        val busy = ScopeReloadClient.busy || RootReloadClient.busy
        row("重启作用域 · 设置", ScopeReloadClient.label(ReloadTarget.SETTINGS),
            action = if (busy) null else { { reviewScopeReload(ReloadTarget.SETTINGS) } })
        if (ScopeReloadClient.enabled(ReloadTarget.HOME)) {
            row("重启作用域 · 桌面", ScopeReloadClient.label(ReloadTarget.HOME),
                action = if (busy) null else { { reviewScopeReload(ReloadTarget.HOME) } })
            note("优先使用应用重启")
        } else note("小米设置 · 仅已加载的主进程\n不会重启手表或其他应用")
        if (RootReloadClient.enabled(ReloadTarget.SETTINGS)) {
            row("Root 重启 · 设置", RootReloadClient.label(ReloadTarget.SETTINGS),
                action = if (busy) null else { { reviewScopeReload(ReloadTarget.SETTINGS,true) } })
            row("Root 重启 · 桌面", RootReloadClient.label(ReloadTarget.HOME),
                action = if (busy) null else { { reviewScopeReload(ReloadTarget.HOME,true) } })
            note("Hook 未加载时可尝试 Root 重启指定进程，首次需授权。")
        }
        when (ScopeReloadClient.status) {
            ReloadStatus.ACCEPTED -> note("请重新打开对应页面，确认重启结果。")
            ReloadStatus.NOT_ACCEPTED, ReloadStatus.TIMEOUT, ReloadStatus.UNAVAILABLE,
            ReloadStatus.ERROR -> note("先打开对应页面再试。如仍未注入，请重启手表。")
            else -> Unit
        }
    }

    private fun reviewScopeReload(target: ReloadTarget, root: Boolean = false) {
        val foreground = active && !isFinishing && hasWindowFocus() && reloadUnlocked(this)
        val enabled = if (root) RootReloadClient.enabled(target) else ScopeReloadClient.enabled(target)
        if (!reloadConsent.review(enabled, foreground, ScopeReloadClient.busy || RootReloadClient.busy)) return
        val dialog = RoundConfirmDialog(
            this, (if(root) "Root 精确重启" else "重启")+target.title+"？",
            if(root) "仅在你确认、正常 Root 授权和前台解锁后，核验 "+target.pkg+
                " 的唯一普通主进程，一次性结束该进程。若授权界面切换导致取消，请回到管理器再确认；不会强停整包或触及其他共享进程。"
                else "仅请求已注入的 "+target.pkg+" 主进程自行退出。当前页面可能关闭，请手动重新打开。不是 Root 重启，不会重启手表或其他应用。",
            "确认重载", danger = root
        ) { current ->
            val visible = active && !isFinishing && current.isShowing &&
                current.window?.decorView?.hasWindowFocus() == true && reloadUnlocked(this)
            val allowed = reloadConsent.confirm(enabled, visible, ScopeReloadClient.busy || RootReloadClient.busy)
            current.dismiss()
            if (allowed) {
                if (root) RootReloadClient.start(this@ManagerActivity, target, true,
                    { active && !isFinishing },
                    { active && !isFinishing && hasWindowFocus() && reloadUnlocked(this@ManagerActivity) }) {
                        if (active && !isFinishing && managing && selected == null) render(page.scrollY)
                        if (active && !isFinishing && !RootReloadClient.busy) message(RootReloadClient.label(target))
                    }
                else ScopeReloadClient.start(applicationContext, true, target) {
                    if (active && !isFinishing && managing && selected == null) render(page.scrollY)
                    if (active && !isFinishing && !ScopeReloadClient.busy) message(ScopeReloadClient.label(target))
                }
            }
        }
        reloadDialog = dialog
        dialog.setOnDismissListener {
            reloadConsent.cancel()
            if (reloadDialog === dialog) reloadDialog = null
        }
        try {
            dialog.show()
        } catch (_: RuntimeException) {
            reloadConsent.cancel()
            dialog.dismiss()
            message("无法打开确认，请稍后重试")
        }
    }

    private fun RoundPage.settingsEntry() {
        val on = SettingsEntryState.read(this@ManagerActivity)
        displayedEntry = on
        if (on == null) {
            row("设置首页入口", "无法读取", action = null)
            return
        }

        if (on && (!LauncherVisibility.canonicalAvailable(this@ManagerActivity) || ProjectionConfig.managerSettingsMustRemain(this@ManagerActivity))) {
            row("设置首页入口", "请保留可用恢复入口 · 隐藏或待重载时不可关闭", checked = true, action = null)
            return
        }
        row("设置首页入口", if (on) "允许显示" else "已关闭", checked = on) {
            if (active && hasWindowFocus()) {
                if (!SettingsEntryState.flip(this@ManagerActivity, on)) message("入口状态已变化，请重试")
                render(page.scrollY)
            }
        }
        note("需在 LSPosed 启用管理器\n重新进入系统设置后生效")
    }

    private fun RoundPage.details(scan: Scan) {
        val spec = scan.spec
        val on = enabled(scan)
        heading(spec.title)
        row("管理器入口", if (on) "已开启" else "已关闭", checked = on) {
            opening?.cancel()
            gates.flip(spec.id, on)
            render(page.scrollY)
        }
        val issue = scan.status
        val web = spec.officialPage
        when {
            issue == Status.READY && on -> {
                row(if (spec.entry == Entry.Launcher) "打开应用" else "打开设置", scan.installed?.version) { open(scan) }
            }
            issue == Status.MISSING && on && web != null -> {
                if (spec == WristBack.spec) note("未安装 · 需单独安装腕返")
                row("查看发布页", web.host) { open(scan, official = true) }
                if (spec == WristBack.spec) note("手表打不开网页时\n可在电脑上访问 GitHub\nvalorubk/WristBack")
            }
            issue != Status.READY -> note(issue.label + "\n" + issue.advice)
        }
        if (spec == WristBack.spec) {
            note("关闭入口不影响腕返运行")
            if (issue == Status.READY) {
                row("检查无障碍", wristAccess?.label ?: "无障碍状态") { checkWristAccess() }
                note("请在腕返中授权并测试返回手势。", gap = 6)
            }
            note("WristBack · @valorubk")
        } else if (spec == QuickLaunch.spec && scan.installed != null) {
            note("入口开关只影响管理器\n快启开关在快启设置中")
        } else if (scan.installed != null) note("入口开关只影响管理器")
        note("入口诊断", accent = true, gap = 19)
        note(issue.advice.takeIf { issue == Status.READY } ?: issue.label, gap = 5)
        note(spec.packageName)
        scan.installed?.let { note("版本 ${it.version} (${it.code})", gap = 3) }
        if (spec.entry is Entry.SignedSettings) {
            val contract = scan.contractVersion?.takeIf { it > 0 }?.let { "v$it" } ?: "未检测到"
            note("设置接口 $contract", gap = 3)
            if (issue == Status.READY) note("同签名 · 已授权", gap = 3)
        } else note("外部应用 · 仅按包名识别")
        note("管理器 ${BuildConfig.VERSION_NAME}", gap = 12)
        button("重新检查") {
            refresh()
            page.scrollTo(0, 0)
        }
    }

    private fun message(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

    private fun checkWristAccess() {
        if (!active || !hasWindowFocus() || checking?.isActive == true) return
        val origin = page
        checking = ui.launch {
            val result = withContext(Dispatchers.IO) { readWristAccess(applicationContext) }
            if (active && origin === page && !isFinishing && hasWindowFocus()) {
                wristAccess = result
                render(page.scrollY)
            }
        }
    }

    private fun open(displayed: Scan, official: Boolean = false) {
        if (!active || opening?.isActive == true || !enabled(displayed)) return
        val origin = page
        opening = ui.launch {
            val latest = withContext(Dispatchers.IO) { probe.inspect(displayed.spec) }
            if (!active || isFinishing || origin !== page || !hasWindowFocus() ||
                getSystemService(KeyguardManager::class.java).isKeyguardLocked) return@launch
            val request = displayed.request(latest, enabled(displayed), official)
            if (request == null) {
                message("入口有变化，请重新确认")
                refresh()
                return@launch
            }
            try {
                startActivity(request)
            } catch (_: RuntimeException) {
                message(if (official) "请在电脑上查看项目发布页" else "无法打开，请检查入口")
                refresh()
            }
        }
    }
}
