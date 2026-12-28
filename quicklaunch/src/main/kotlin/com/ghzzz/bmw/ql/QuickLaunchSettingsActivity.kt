package com.ghzzz.bmw.ql

import android.content.*
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.widget.Toast
import com.ghzzz.bmw.ql.domain.*
import com.ghzzz.bmw.ql.apps.AppEntry
import com.ghzzz.bmw.ql.storage.Snapshot
import com.ghzzz.bmw.ql.ui.*
import kotlinx.coroutines.*
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

class QuickLaunchSettingsActivity : WatchActivity() {
    private enum class Page { HOME, ORDER, PICK, ITEM, ACTIONS, APPEARANCE, HELP, TRACE, RESET }
    private data class Route(val page: Page, val item: String = "", var offset: Int = 0)
    private val pages = mutableListOf(Route(Page.HOME))
    private val route get() = pages.last()
    private var menu: RoundMenu? = null
    private var cfg = QuickConfig()
    private var rows: List<AppEntry> = emptyList()
    private var byId: Map<String,AppEntry> = emptyMap()
    private var loading: Job? = null
    private var drawing: Job? = null
    private val saving = AtomicBoolean(false)
    private var needsRefresh = false
    private var valid = false
    private var loadState: Snapshot? = null
    private var observed = false
    private var scrollFraction = 0f
    private var showHint = false
    private val changed = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            services.art.trim()
            reload()
        }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        showHint = intent.getBooleanExtra("showPicker", false)
        if (showHint) pages.add(Route(Page.PICK))
        showStatus("正在读取应用")
    }
    override fun onStart() {
        super.onStart()
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
        registerReceiver(changed, filter)
        observed = true
        reload()
    }
    override fun onStop() {
        if (observed) { unregisterReceiver(changed); observed = false }
        if (valid) route.offset = menu?.scroller?.scrollY ?: 0
        super.onStop()
    }

    private fun showStatus(message: String) {
        menu = RoundMenu(this).also {
            it.header("快捷启动")
            it.note(message)
            setContentView(it)
        }
    }

    private fun reload() {
        if (saving.get()) { needsRefresh = true; return }
        if (valid) route.offset = menu?.scroller?.scrollY ?: 0
        loading?.cancel()
        loading = ui.launch {
            try {
                val data = services.preferences.read()
                val installed = if (data is Snapshot.Valid) withContext(Dispatchers.IO) { services.apps.all() }
                    else emptyList()
                loadState = data
                if (data is Snapshot.Valid) cfg = data.value
                rows = installed
                byId = rows.associateBy { it.id }
                valid = data is Snapshot.Valid
            } catch (c: CancellationException) { throw c }
              catch (_: Exception) { valid = false; loadState = null }
            render()
        }
    }

    private fun push(page: Page, item: String = "") {
        if (saving.get()) return
        route.offset = menu?.scroller?.scrollY ?: 0
        pages.add(Route(page,item))
        render()
    }

    override fun navigateBack() {
        if (pages.size == 1) finish()
        else {
            pages.removeAt(pages.lastIndex)
            render()
        }
    }
    private fun root() {
        pages.subList(1, pages.size).clear()
        pages.first().offset = 0
        render()
    }

    private fun message(text: String) {
        if (!isFinishing) Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
    }

    private fun save(pop: Boolean = false, change: (QuickConfig) -> QuickConfig) {
        if (!valid || !saving.compareAndSet(false,true)) return
        val original = route
        val base = cfg
        loading?.cancel()
        val operation = services.disk.async { runCatching { services.preferences.updateSettings(base, change) } }
        ui.launch {
            val updated = operation.await().getOrNull()
            saving.set(false)
            if (updated == null) {
                message("配置有变动，已重新读取")
                reload()
                return@launch
            }
            cfg = updated
            if (needsRefresh) { needsRefresh = false; reload(); return@launch }
            if (pop && route === original) navigateBack()
            else {
                route.offset = menu?.scroller?.scrollY ?: 0
                render()
            }
        }
    }

    private fun recover(backup: Boolean) {
        if (!saving.compareAndSet(false,true)) return
        val op = services.disk.async { runCatching { services.preferences.recover(backup) } }
        ui.launch {
            if (op.await().isFailure) message("未能恢复，已保留原配置")
            saving.set(false)
            pages.clear(); pages.add(Route(Page.HOME)); reload()
        }
    }

    private fun available(): List<AppEntry> {
        val allowed = cfg.items.filter { target ->
            byId[target.component]?.let { target.isSameInstall(it.target,it.history) } == true
        }.map { it.component }.toSet()
        return cfg.order(allowed).mapNotNull { byId[it.component] }
    }

    private fun render() {
        if (isFinishing || isDestroyed) return
        drawing?.cancel()
        val current = RoundMenu(this)
        menu = current
        val pictures = mutableListOf<Pair<GlassRow,AppEntry>>()
        var preview: android.widget.FrameLayout? = null
        val usable = available()
        val mapping = usable.associateBy { it.id }
        val currentMaterial = cfg.material
        val trace = if (BuildConfig.PROBE) services.traceLines() else emptyList()
        val title = if (route.page == Page.HOME) "快捷启动" else ""
        fun entry(item: AppEntry, detail: String?, click: () -> Unit) {
            pictures.add(current.row(item.label,detail,icon = true,action = click) to item)
        }
        with(current) {
            if (!valid) {
                header("快捷启动")
                when (loadState) {
                    Snapshot.Broken -> {
                        if (route.page == Page.RESET) {
                            note("重置后需要重新选择应用。原文件会单独保留。")
                            row("确认重置", tone = Palette.DANGER) { recover(false) }
                        } else {
                            note("配置无法读取，未覆盖原文件")
                            row("恢复上一次配置", primary = true) { recover(true) }
                            row("重置选项") { push(Page.RESET) }
                        }
                    }
                    is Snapshot.Newer -> note("配置来自更新版本，请先更新快捷启动")
                    else -> { note("暂时无法读取配置"); row("重试") { reload() } }
                }
            } else when (route.page) {
                Page.HOME -> {
                    header(title)
                    if (usable.isNotEmpty()) {
                        preview = android.widget.FrameLayout(context)
                        addPart(preview!!, 85f)
                    }
                    if (showHint && usable.isNotEmpty()) note("点图标打开应用\n长按面板空白回到设置")
                    if (cfg.items.isEmpty()) row("添加应用", primary = true) { push(Page.PICK) }
                    else row("管理应用", "${usable.size} 个可用 · 共 ${cfg.items.size} 个", Palette.ACCENT) { push(Page.ORDER) }
                    row("启用快启", if (cfg.enabled) "已开启" else "已关闭，入口将打开设置") {
                        save { it.copy(enabled = !it.enabled) }
                    }
                    row("操作设置", "首选、表冠和自动关闭") { push(Page.ACTIONS) }
                    row("柔光玻璃", materialTitle(cfg.material)) { push(Page.APPEARANCE) }
                    row("使用说明", if (BuildConfig.PROBE) "A 路由验证版" else "独立版") { push(Page.HELP) }
                    if (BuildConfig.PROBE) row("入口诊断", "仅保留本次进程的记录") { push(Page.TRACE) }
                    row("完成", primary = true) { finish() }
                }
                Page.ORDER -> {
                    header("应用顺序")
                    if (cfg.items.size < QuickConfig.LIMIT) row("添加应用", primary = true) { push(Page.PICK) }
                    else note("已达 12 项上限")
                    cfg.items.forEachIndexed { i, saved ->
                        val app = mapping[saved.component]
                        val open = { push(Page.ITEM, saved.component) }
                        if (app == null) row("不可用", saved.packageName, Palette.DANGER, action = open)
                        else {
                            val first = cfg.startPolicy == StartPolicy.FIXED && usable.firstOrNull()?.id == app.id
                            entry(app, "第 ${i+1} 位" + if (first) "  ·  首选" else "", open)
                        }
                    }
                    if (cfg.items.isEmpty()) note("尚未添加应用")
                }
                Page.PICK -> {
                    header("选择应用")
                    row("完成 · ${cfg.items.size}/12", primary = true) { root() }
                    if (rows.isEmpty()) note("暂无可添加的应用")
                    val chosen = cfg.items.associateBy { it.component }
                    val duplicates = rows.groupingBy { it.label }.eachCount()
                    rows.forEach { app ->
                        val old = chosen[app.id]
                        val active = old != null && app.id in mapping
                        val detail = when {
                            active -> "已添加 · 点击管理"
                            old != null -> "应用已更换 · 重新选择"
                            (duplicates[app.label] ?: 0) > 1 -> app.id
                            else -> null
                        }
                        entry(app, detail) {
                            when {
                                active -> push(Page.ITEM, app.id)
                                old != null -> save { c -> c.copy(items = c.items.map { if (it == old) app.target else it }) }
                                cfg.items.size >= QuickConfig.LIMIT -> message("最多可以选择 12 个应用")
                                else -> save { it.add(app.target) }
                            }
                        }
                    }
                    row("完成选择", primary = true) { root() }
                }
                Page.ITEM -> {
                    val id = route.item
                    val i = cfg.items.indexOfFirst { it.component == id }
                    header("管理应用")
                    if (i < 0) note("该项已移除")
                    else {
                        val app = mapping[id]
                        note(app?.label ?: cfg.items[i].packageName)
                        if (app != null) row("设为首选", primary = true) {
                            save(true) { it.copy(startPolicy = StartPolicy.FIXED, preferred = id) }
                        }
                        if (i > 0) row("上移一位") { save { it.move(id,-1) } }
                        if (i < cfg.items.lastIndex) row("下移一位") { save { it.move(id,1) } }
                        row("从快启移除", tone = Palette.DANGER) { save(true) { it.remove(id) } }
                    }
                }
                Page.ACTIONS -> {
                    header("操作设置")
                    val policyTitle = when (cfg.startPolicy) {
                        StartPolicy.FIXED -> "固定首选或第一项"
                        StartPolicy.LAST -> "记住上次打开"
                        StartPolicy.POSITION -> "记住上次滚动位置"
                    }
                    row("首选策略", policyTitle) {
                        save { c ->
                            val choices = StartPolicy.entries
                            c.copy(startPolicy = choices[(c.startPolicy.ordinal + 1) % choices.size])
                        }
                    }
                    row("表冠方向", if (cfg.crownReversed) "反向" else "默认") { save { it.copy(crownReversed = !it.crownReversed) } }
                    row("刻度振动", if (cfg.haptics) "跟随系统" else "已关闭") { save { it.copy(haptics = !it.haptics) } }
                    row("自动关闭", "${cfg.idleMs / 1000} 秒") {
                        save { c ->
                            val values = QuickConfig.IDLE_VALUES
                            c.copy(idleMs = values[(values.indexOf(c.idleMs) + 1) % values.size])
                        }
                    }
                    val supported = BuildConfig.PROBE && LauncherGate.matchesVersion()
                    val mode = if (supported) "自动检测 · 下键或点按" else "自动检测 · 当前仅点按"
                    row("打开方式", if (cfg.confirmMode == ConfirmMode.AUTO) mode else "仅点按") {
                        save { it.copy(confirmMode = if (it.confirmMode == ConfirmMode.TOUCH) ConfirmMode.AUTO else ConfirmMode.TOUCH) }
                    }
                    note(if (supported) "从下键进入并停稳后，再单击下键打开右上应用。验证未通过时请点按。"
                        else "当前版本或系统仅支持点图标确认。")
                }
                Page.APPEARANCE -> {
                    header("柔光玻璃")
                    if (usable.isNotEmpty()) {
                        preview = android.widget.FrameLayout(context)
                        addPart(preview!!, 84f)
                    }
                    Glass.entries.forEach { mode ->
                        row(materialTitle(mode), if (cfg.material == mode) "已选择" else null,
                            if (cfg.material == mode) Palette.ACCENT else Palette.TEXT) {
                            save { it.copy(material = mode) }
                        }
                    }
                }
                Page.HELP -> {
                    header("使用说明")
                    note("在系统按键设置里，将下键单击指定为「${getString(R.string.app_name)}」。")
                    note("转动表冠或沿弧滑动。右上方是当前选择，点任意图标即可打开。")
                    note("轻点空白关闭，长按空白进入设置。系统双击仍按原设置执行。")
                    note("在管理应用里调整顺序、指定首选。打开方式以当前固件验证结果为准。")
                    note("在操作设置里点按首选策略，可选固定首选、上次打开或上次滚动位置。记住位置时，即使没打开应用，下次也会回到上次选中的图标。")
                    note("版本 " + BuildConfig.VERSION_NAME)
                }
                Page.TRACE -> {
                    header("入口诊断")
                    note("从新到旧 · 时间为进程启动后的毫秒数")
                    if (trace.isEmpty()) note("暂无入口事件")
                    trace.forEach { note(it) }
                }
                Page.RESET -> note("当前配置正常")
            }
            if (!valid || route.page != Page.HOME) row(if (pages.size == 1) "关闭" else "返回") { navigateBack() }
        }
        setContentView(current)
        val y = route.offset
        current.post { if (menu === current) current.scroller.scrollTo(0,y) }
        val theme = services.artTheme
        drawing = ui.launch {
            preview?.let { holder ->
                val tray = runCatching { withContext(Dispatchers.Default) {
                    services.art.prepare(usable, currentMaterial, theme)
                } }.getOrNull()
                if (tray != null && menu === current) holder.addView(TrayPreview(this@QuickLaunchSettingsActivity,tray))
            }
            for ((view,item) in pictures) {
                ensureActive()
                val image = withContext(Dispatchers.IO) { services.art.icon(item,theme) }
                if (menu !== current) return@launch
                view.imageView?.setImageBitmap(image.bitmap)
            }
        }
    }

    private fun materialTitle(m: Glass) = when (m) {
        Glass.NORMAL -> "普通"
        Glass.SOFT -> "弱光"
        Glass.HIGH_CONTRAST -> "高对比度"
        Glass.CLASSIC -> "经典深色"
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        val amount = event.wheel()
        val list = menu?.scroller
        if (amount != null && amount.isFinite() && list != null) {
            scrollFraction += amount.coerceIn(-8f,8f) * dp(40f) * if (cfg.crownReversed) 1 else -1
            val pixels = scrollFraction.roundToInt()
            scrollFraction -= pixels
            list.scrollBy(0,pixels)
            return true
        }
        return super.dispatchGenericMotionEvent(event)
    }
}
