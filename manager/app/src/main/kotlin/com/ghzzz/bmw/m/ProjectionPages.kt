package com.ghzzz.bmw.m

import android.content.ComponentName
import android.os.Bundle

/** The UI renders durable revision state; it never manufactures a Home confirmation. */
internal fun hasProjectionApplyPending(state: ProjectionConfig.Snapshot): Boolean =
    state.revision() >= 0 && state.revision() != state.confirmed()

internal data class ProjectionListedApp(val entry: ProjectionSelections.Entry, val candidate: ProjectionConfig.Candidate?) {
    val component get() = entry.component()
    val label get() = candidate?.label() ?: component.packageName
    val available get() = candidate != null && entry.signer() != null
}

internal class ProjectionUiList(state: ProjectionConfig.Snapshot, candidates: List<ProjectionConfig.Candidate>, inventory: VisibleLauncherInventory = VisibleLauncherInventory()) {
    private val selected = state.entries().map { it.component() }.toHashSet()
    private val routes = candidates.associateBy { it.component() }
    val chosen = state.entries().map { ProjectionListedApp(it, routes[it.component()]) }
        .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { row -> row.label })
    val remaining = candidates.filter { it.component() !in selected }
    val readOnly = inventory.entries.filter { it.component !in selected && it.component !in routes }
    val inventoryReadable = inventory.readable
}

internal class ProjectionNavigation(state: Bundle? = null) {
    var editing: Boolean = state?.getBoolean("projectionEditor") == true
        private set
    private var homeOffset = (state?.getInt("projectionHomeOffset") ?: 0).coerceAtLeast(0)
    val initialOffset = (state?.getInt("projectionOffset") ?: 0).coerceAtLeast(0)

    fun enter(offset: Int) {
        if (!editing) { homeOffset = offset.coerceAtLeast(0); editing = true }
    }

    /** A changed effective list puts the user beside the pending action, not at the bottom. */
    fun back(needsApply: Boolean): Int? {
        if (!editing) return null
        editing = false
        return if (needsApply) 0 else homeOffset
    }

    fun save(state: Bundle, offset: Int) {
        state.putBoolean("projectionEditor", editing)
        state.putInt("projectionHomeOffset", if (editing) homeOffset else offset.coerceAtLeast(0))
        state.putInt("projectionOffset", offset.coerceAtLeast(0))
    }
}

internal data class ProjectionActions(
    val master: (Boolean) -> Unit,
    val reload: () -> Unit,
    val manage: () -> Unit,
    val launch: (ProjectionSelections.Entry) -> Unit,
    val toggle: (ComponentName) -> Unit,
    val clear: () -> Unit,
    val legacy: (Boolean) -> Unit,
    val back: () -> Unit
)

/** Primary screen: master, pending action, launchable selected apps, then list management. */
internal fun RoundPage.projectionHome(
    state: ProjectionConfig.Snapshot,
    apps: ProjectionUiList,
    busy: Boolean,
    reloadSupported: Boolean,
    reloadAvailable: Boolean,
    accepted: Boolean,
    actions: ProjectionActions
) {
    val pending = hasProjectionApplyPending(state)
    heading("隐藏桌面应用")
    row("启用隐藏桌面应用", when {
        !state.coherent() -> "配置不确定 · 安全全显"
        state.enabled() && pending -> "已开启 · 待重载"
        state.enabled() -> "已开启 · 仅隐藏桌面显示"
        pending -> "已关闭 · 待重载恢复"
        else -> "已关闭 · 保留已选名单"
    }, checked = state.enabled() && state.coherent(),
        action = if (busy || !state.coherent() || !state.enabled() && !state.valid()) null
            else {{ actions.master(!state.enabled()) }})
    if (reloadSupported && pending) {
        button("重载桌面以应用", danger = true, action = if (!busy && reloadAvailable) actions.reload else null)
        note(when {
            busy -> "正在等待重载结果，请勿重复操作"
            state.rootConfirmedCurrent() -> "旧进程已确认退出，当前修订尚未确认。请先返回桌面，稍后再查看。"
            accepted -> "已受理；尚未确认旧进程退出或新进程读取。请返回桌面后查看。"
            !state.enabled() && state.coherent() -> "已保存 · 重载后恢复图标"
            else -> "已保存新配置 · 待重载桌面"
        }, gap = 5)
        if (!reloadAvailable) note("请手动重载桌面。")
    }
    if (!state.valid() || !state.coherent()) {
        note("配置异常，默认全显。请检查名单。", accent = true)
    }
    val title = when {
        !state.enabled() -> "保留的选中应用"
        !state.valid() || !state.coherent() -> "已选应用 · 配置未验证"
        pending -> "已选应用 · 待应用"
        else -> "已隐藏应用（配置）"
    }
    section(title)
    if (apps.chosen.isEmpty()) note("尚未选择应用")
    for (app in apps.chosen) {
        val subtitle = when {
            !app.available -> "应用身份或入口不可用"
            OwnProjectionRoutes.QUICK == app.component.packageName -> "打开快启设置"
            !state.enabled() -> "已保留 · 点击打开"
            pending -> "待应用 · 点击打开"
            else -> "点击打开"
        }
        // A normal row, not a switch or long-press/swipe action. Launch is revalidated by caller.
        row(app.label, subtitle, action = if (!busy && app.available) {{ actions.launch(app.entry) }} else null)
    }
    note(if (!state.enabled()) "关闭隐藏不删除名单；新桌面读取配置后可恢复图标与原生编辑。"
        else if (!pending && state.valid() && state.coherent() && state.revision() > 0) "当前配置已确认。实际显示请在桌面检查；存在实际隐藏时桌面仅可浏览。"
        else "名单不等于实际桌面状态。未注入或配置不可用时默认全显。存在实际隐藏时桌面仅可浏览。")
    row("管理隐藏应用", "选择或取消 · " + apps.chosen.size + " 项", action = actions.manage)
}

/** Editor: checkboxes only; the existing conservative selection/recovery checks remain in caller. */
internal fun RoundPage.projectionEditor(
    state: ProjectionConfig.Snapshot,
    apps: ProjectionUiList,
    busy: Boolean,
    legacyChoiceAvailable: Boolean,
    actions: ProjectionActions
) {
    heading("管理隐藏应用")
    note("勾选或取消应用；返回上一级可打开已选应用。")
    if (!state.valid()) note(if (state.legacyConflict())
        "旧版本曾修改有效名单，当前停止过滤。请明确选择保留哪份名单。"
        else "存在无法验证的配置或应用身份。重载后默认全显；开启前请移除失效项或清空。", accent = true)
    if (state.legacyConflict()) {
        button("保留本版名单", action = if (busy) null else {{ actions.legacy(false) }})
        if (legacyChoiceAvailable)
            button("采用旧版名单", action = if (busy) null else {{ actions.legacy(true) }})
    }
    section("已选择 · " + apps.chosen.size + " 项")
    if (apps.chosen.isEmpty()) note("尚未选择应用")
    for (app in apps.chosen) {
        row(app.label, if (app.available) "点击取消" else "身份或应用不可用 · 点击取消",
            checked = true, action = if (busy || !state.coherent()) null else {{ actions.toggle(app.component) }})
    }
    section("其他应用")
    if (apps.remaining.isEmpty()) note("没有其他可选应用")
    for (item in apps.remaining) {
        row(item.label(), item.component().packageName, checked = false,
            action = if (busy || !state.valid()) null else {{ actions.toggle(item.component()) }})
    }
    if (!apps.inventoryReadable) note("系统桌面入口读取失败；当前可选名单不变。")
    if (apps.readOnly.isNotEmpty()) {
        section("其他桌面入口 · " + apps.readOnly.size + " 项")
        note("系统桌面候选入口，仅供查看。")
        for (item in apps.readOnly) {
            row(item.label, "不可隐藏 · " + item.reason, action = null)
        }
    }
    row("清空隐藏名单", "清除选择记录，不卸载应用",
        action = if (busy || apps.chosen.isEmpty() && state.valid()) null else actions.clear)
    button("返回") { actions.back() }
}
