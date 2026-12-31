package com.ghzzz.bmw.contract

import java.net.URI
import org.junit.Assert.*
import org.junit.Test

class RegistryTest {
    private val manager = "com.ghzzz.bmw.m"
    private val sample = ModuleSpec("sample", "应用", "test.sample", Entry.Launcher)
    private fun rejects(block: () -> Unit) {
        assertThrows(IllegalArgumentException::class.java) { block() }
    }

    @Test fun stableKeysAndOrder() {
        val source = mutableListOf(QuickLaunch.spec, sample)
        val registry = ModuleRegistry(manager, source)
        source.clear()
        assertEquals(QuickLaunch.spec, registry.modules.first())
        assertEquals(sample, registry["sample"])
        assertNull(registry["not_registered"])
    }

    @Test fun noDuplicateKeyOrPackage() {
        rejects { ModuleRegistry(manager, listOf(sample, sample.copy(packageName = "com.test"))) }
        rejects { ModuleRegistry(manager, listOf(sample, sample.copy(id = "two"))) }
    }

    @Test fun noSelfOrQuickLaunchFallback() {
        rejects { ModuleRegistry(manager, listOf(sample.copy(packageName = manager))) }
        rejects { ModuleRegistry(manager, listOf(sample.copy(packageName = QuickLaunch.PACKAGE))) }
        rejects { ModuleRegistry(manager, listOf(QuickLaunch.spec.copy(entry = Entry.Launcher))) }
    }

    @Test fun externalLauncherHasItsOwnStableGateAndPage() {
        val registry = ModuleRegistry(manager, listOf(QuickLaunch.spec, WristBack.spec))
        assertEquals(QuickLaunch.spec, registry["quick_launch"])
        val wrist = requireNotNull(registry["wristback"])
        assertEquals("dev.round.wristback", wrist.packageName)
        assertEquals(Entry.Launcher, wrist.entry)
        assertEquals(URI("https://github.com/valorubk/WristBack/releases"), wrist.officialPage)
    }

    @Test fun cannotRedirectWristBackToOtherAppsOrPrivateSettings() {
        val spec = WristBack.spec
        rejects { ModuleRegistry(manager, listOf(spec.copy(packageName = "test.another"))) }
        rejects { ModuleRegistry(manager, listOf(spec.copy(id = "other"))) }
        rejects { ModuleRegistry(manager, listOf(spec.copy(entry = Entry.PublicSettings("test.Settings")))) }
        rejects { ModuleRegistry(manager, listOf(spec.copy(officialPage = URI("https://example.org")))) }
    }

    @Test fun rejectInvalidDescriptors() {
        rejects { sample.copy(id = "../bad") }
        rejects { sample.copy(packageName = "a.b/.Other") }
        rejects { sample.copy(entry = Entry.PublicSettings(".Hidden")) }
        rejects { sample.copy(entry = Entry.SignedSettings("test.Settings", "wrong.owner", "v", 1)) }
    }

    @Test fun httpsPagesOnly() {
        assertEquals("example.org", sample.copy(officialPage = URI("https://example.org/app")).officialPage?.host)
        listOf("http://example.org", "file:///etc/a", "https://a@b.org/", "https://example.org:8081/",
            "https://example.org/?next=bad", "intent://example.org", "https://example.org/../app").forEach {
            rejects { sample.copy(officialPage = URI(it)) }
        }
    }
}
