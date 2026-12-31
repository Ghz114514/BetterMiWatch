package com.ghzzz.bmw.contract

import java.net.URI

/** Compiled-in descriptors only. Never accept a descriptor, URI or component from an Intent. */
sealed interface Entry {
    data class SignedSettings(
        val activity: String, val permission: String, val metadata: String, val contractVersion: Int
    ) : Entry

    data class PublicSettings(val activity: String) : Entry
    data object Launcher : Entry
}

private val qualified = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")
private val identifier = Regex("[a-z][a-z0-9_]{0,47}")

data class ModuleSpec(
    val id: String,
    val title: String,
    val packageName: String,
    val entry: Entry,
    val officialPage: URI? = null
) {
    init {
        require(identifier.matches(id) && title.isNotBlank())
        require(qualified.matches(packageName))
        when (entry) {
            is Entry.SignedSettings -> {
                require(qualified.matches(entry.activity) && qualified.matches(entry.permission))
                require(entry.permission.startsWith("$packageName."))
                require(entry.metadata.isNotBlank() && entry.contractVersion > 0)
            }
            is Entry.PublicSettings -> require(qualified.matches(entry.activity))
            Entry.Launcher -> Unit
        }
        officialPage?.let {
            require(it.scheme == "https" && !it.host.isNullOrBlank() && it.userInfo == null &&
                it.port == -1 && it.fragment == null && it.query == null && it.normalize() == it &&
                it.rawPath.matches(Regex("[A-Za-z0-9_./~-]*")) && ".." !in it.path.split('/'))
        }
    }
}

object QuickLaunch {
    const val PACKAGE = "com.ghzzz.bmw.ql"
    val spec = ModuleSpec(
        "quick_launch", "快捷启动", PACKAGE,
        Entry.SignedSettings(
            "$PACKAGE.QuickLaunchSettingsActivity", "$PACKAGE.permission.OPEN_SETTINGS",
            "quicklaunch.settingsContract", 1
        ),
        URI("https://github.com/Ghz114514/BetterMiWatch/releases/tag/v0.3.4-beta")
    )
}

/** Public app launcher only. A package match is not proof of publisher or gesture state. */
object WristBack {
    const val PACKAGE = "dev.round.wristback"
    val spec = ModuleSpec(
        "wristback", "腕返", PACKAGE, Entry.Launcher,
        URI("https://github.com/valorubk/WristBack/releases")
    )
}

class ModuleRegistry(managerPackage: String, entries: List<ModuleSpec>) {
    val modules = entries.toList()
    private val byId = modules.associateBy { it.id }

    init {
        require(modules.size == byId.size && modules.map { it.packageName }.distinct().size == modules.size)
        modules.forEach {
            require(it.packageName != managerPackage)
            if (it.packageName == QuickLaunch.PACKAGE || it.id == QuickLaunch.spec.id) {
                require(it == QuickLaunch.spec) { "Quick Launch requires the signed settings contract" }
            }
            if (it.packageName == WristBack.PACKAGE || it.id == WristBack.spec.id) {
                require(it == WristBack.spec) { "WristBack only supports its public launcher" }
            }
        }
    }

    operator fun get(id: String): ModuleSpec? = byId[id]
}
