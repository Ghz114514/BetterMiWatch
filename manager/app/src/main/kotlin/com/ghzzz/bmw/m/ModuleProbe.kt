package com.ghzzz.bmw.m

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.PermissionInfo
import android.net.Uri
import com.ghzzz.bmw.contract.Entry
import com.ghzzz.bmw.contract.ModuleSpec

internal enum class Status(val label: String, val advice: String) {
    READY("可用", "入口检查通过"),
    MISSING("未安装", "请先安装对应应用，再回到这里。"),
    DISABLED("应用已停用", "请在系统中启用应用。"),
    SUSPENDED("系统已暂停", "请检查系统限制。"),
    SIGNATURE("签名不符", "请核对两款应用的签名。卸载会清除设置。"),
    CONTRACT("接口不兼容", "请核对双方支持的设置接口版本。"),
    PERMISSION("权限不符", "请核对安装包来源和设置权限。"),
    PROTECTED("入口需权限", "管理器不能代为授权。请从应用列表打开。"),
    NO_ENTRY("缺少入口", "未找到约定的入口，请核对应用版本。"),
    ENTRY_OFF("入口已停用", "请检查目标应用的入口设置。"),
    PRIVATE("入口未公开", "此版本不允许外部打开。"),
    AMBIGUOUS("存在多个入口", "请从应用列表选择。"),
    UNKNOWN("检查失败", "请稍后重新检查。")
}

internal data class Installed(
    val version: String, val code: Long, val installedAt: Long, val updatedAt: Long, val uid: Int
)

internal data class Scan(
    val spec: ModuleSpec,
    val status: Status,
    val installed: Installed? = null,
    val contractVersion: Int? = null,
    val component: ComponentName? = null
) {
    /** Revalidate the displayed snapshot on tap. A changed install needs another user gesture. */
    fun request(current: Scan, enabled: Boolean, official: Boolean): Intent? {
        if (!enabled || this != current) return null
        if (official) {
            if (status != Status.MISSING) return null
            val page = spec.officialPage ?: return null
            return Intent(Intent.ACTION_VIEW, Uri.parse(page.toASCIIString())).addCategory(Intent.CATEGORY_BROWSABLE)
        }
        if (status != Status.READY || installed == null || component?.packageName != spec.packageName) return null
        return when (val entry = spec.entry) {
            Entry.Launcher -> Intent.makeMainActivity(component).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            is Entry.PublicSettings -> Intent().setComponent(component).takeIf { component.className == entry.activity }
            is Entry.SignedSettings -> Intent().setComponent(component).takeIf {
                component.className == entry.activity && contractVersion == entry.contractVersion
            }
        }
    }
}

/** All lookups are current-user, package scoped. No result or intent is persisted. */
internal class ModuleProbe(private val context: Context) {
    private val pm = context.packageManager
    private val manager = context.packageName

    fun inspect(spec: ModuleSpec): Scan = try {
        checkPackage(spec)
    } catch (_: RuntimeException) {
        Scan(spec, Status.UNKNOWN)
    }

    @Suppress("DEPRECATION") // The int flag overloads also work on API 30.
    private fun checkPackage(spec: ModuleSpec): Scan {
        val pkg = spec.packageName
        val info = try {
            val metadata = if (spec.entry is Entry.SignedSettings) PackageManager.GET_META_DATA else 0
            pm.getPackageInfo(pkg, metadata or PackageManager.MATCH_DISABLED_COMPONENTS)
        } catch (_: PackageManager.NameNotFoundException) {
            return Scan(spec, Status.MISSING)
        }
        val app = info.applicationInfo ?: return Scan(spec, Status.UNKNOWN)
        if (app.packageName != pkg || pkg == manager) return Scan(spec, Status.UNKNOWN)
        val version = info.versionName.orEmpty().take(40).filterNot {
            it.isISOControl() || it.category == CharCategory.FORMAT
        }.trim().ifEmpty { info.longVersionCode.toString() }
        val installed = Installed(version, info.longVersionCode, info.firstInstallTime, info.lastUpdateTime, app.uid)
        val entry = spec.entry
        val contract = (entry as? Entry.SignedSettings)?.let {
            app.metaData?.getInt(it.metadata, 0) ?: 0
        }
        fun result(status: Status, target: ComponentName? = null) = Scan(spec, status, installed, contract, target)

        if (!app.enabled) return result(Status.DISABLED)
        if (app.flags and ApplicationInfo.FLAG_SUSPENDED != 0) return result(Status.SUSPENDED)
        if (entry is Entry.SignedSettings) {
            if (pm.checkSignatures(manager, pkg) != PackageManager.SIGNATURE_MATCH) return result(Status.SIGNATURE)
            if (contract != entry.contractVersion) return result(Status.CONTRACT)
            val permission = try {
                pm.getPermissionInfo(entry.permission, 0)
            } catch (_: PackageManager.NameNotFoundException) {
                return result(Status.PERMISSION)
            }
            if (permission.packageName != pkg || permission.protection != PermissionInfo.PROTECTION_SIGNATURE ||
                permission.protectionFlags != 0 ||
                context.checkSelfPermission(entry.permission) != PackageManager.PERMISSION_GRANTED
            ) return result(Status.PERMISSION)
        }

        val activity = when (entry) {
            is Entry.SignedSettings -> entry.activity
            is Entry.PublicSettings -> entry.activity
            Entry.Launcher -> {
                val query = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(pkg)
                fun candidates(flags: Int) = pm.queryIntentActivities(query, flags)
                    .mapNotNull { it.activityInfo }.filter { it.packageName == pkg }
                val visible = candidates(0)
                val matches = visible.filter { it.exported && it.enabled && it.permission == null }
                    .map { it.name }.distinct()
                if (matches.isEmpty()) {
                    // Disabled results are diagnostic only. Never use them to construct a launch.
                    return result(when {
                        visible.any { it.enabled && it.exported && it.permission != null } -> Status.PROTECTED
                        visible.any { it.enabled && !it.exported } -> Status.PRIVATE
                        visible.isNotEmpty() || candidates(PackageManager.MATCH_DISABLED_COMPONENTS).isNotEmpty() ->
                            Status.ENTRY_OFF
                        else -> Status.NO_ENTRY
                    })
                }
                if (matches.size > 1) return result(Status.AMBIGUOUS)
                matches.single()
            }
        }
        val target = ComponentName(pkg, activity)
        val ai: ActivityInfo = try {
            pm.getActivityInfo(target, 0)
        } catch (_: PackageManager.NameNotFoundException) {
            return try {
                pm.getActivityInfo(target, PackageManager.MATCH_DISABLED_COMPONENTS)
                result(Status.ENTRY_OFF)
            } catch (_: PackageManager.NameNotFoundException) {
                result(Status.NO_ENTRY)
            }
        }
        if (ai.packageName != pkg || ai.name != activity || ai.applicationInfo.uid != app.uid) {
            return result(Status.UNKNOWN)
        }
        if (!ai.exported) return result(Status.PRIVATE)
        if (!ai.enabled || !ai.applicationInfo.enabled) return result(Status.ENTRY_OFF)
        // Public integrations cannot spend the manager's signature permission or pivot to a protected entry.
        if (ai.permission != (entry as? Entry.SignedSettings)?.permission) return result(Status.PERMISSION)
        return result(Status.READY, target)
    }
}
