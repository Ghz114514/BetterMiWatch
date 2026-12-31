package com.ghzzz.bmw.nativeprefs

import android.content.pm.ApplicationInfo
import android.os.Bundle
import com.xiaomi.miwear.settings.MainSettingsActivity.MainSettingsFragment
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModuleInterface
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowBuild
import org.robolectric.shadows.ShadowProcess

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ModernEntryTest {
    private val bindings = mutableListOf<Pair<Method, XposedInterface.Hooker>>()
    private val logs = mutableListOf<String>()
    private var closed = 0
    private var rejectResume = false
    private inline fun <reified T> fake(crossinline f: (String, Array<out Any?>) -> Any?): T =
        Proxy.newProxyInstance(javaClass.classLoader, arrayOf(T::class.java)) { _, method, args ->
            f(method.name, args ?: emptyArray())
        } as T

    private fun builder(method: Method): XposedInterface.HookBuilder {
        if (rejectResume && method.name == "onResume") error("optional")
        lateinit var self: XposedInterface.HookBuilder
        self = fake { name, args ->
            when (name) {
                "setExceptionMode" -> { assertEquals(XposedInterface.ExceptionMode.PROTECTIVE, args[0]); self }
                "intercept" -> {
                    bindings += method to args[0] as XposedInterface.Hooker
                    fake<XposedInterface.HookHandle> { op, _ -> if (op == "unhook") closed++; null }
                }
                else -> error(name)
            }
        }
        return self
    }

    private fun module(proc: String = Xiaomi.PKG): SettingsHook {
        val m = SettingsHook()
        // Simulate only the SDK's framework side. This call does not exist in the module.
        m.attachFramework(fake<XposedInterface> { name, args ->
            when (name) {
                "hook" -> builder(args[0] as Method)
                "log" -> { logs.add(args[2] as String); null }
                else -> error(name)
            }
        }) {}
        m.onModuleLoaded(fake<XposedModuleInterface.ModuleLoadedParam> { name, _ ->
            when (name) { "getProcessName" -> proc; "isSystemServer" -> false; else -> error(name) }
        })
        return m
    }
    private fun ready(first: Boolean = true, pkg: String = Xiaomi.PKG) =
        fake<XposedModuleInterface.PackageReadyParam> { name, _ ->
            when (name) {
                "getPackageName" -> pkg
                "getClassLoader" -> javaClass.classLoader
                "isFirstPackage" -> first
                "getApplicationInfo" -> ApplicationInfo().apply {
                    packageName = pkg; processName = pkg; uid = 1000
                    enabled = true; flags = ApplicationInfo.FLAG_SYSTEM
                }
                else -> error(name)
            }
        }

    @Test fun readyUsesOnlyFirstTrustedPackageAndBindsOnce() {
        ShadowBuild.setDevice("grasslte")
        ShadowProcess.setUid(1000)
        module("wrong").onPackageReady(ready())
        val m = module()
        m.onPackageReady(ready(false))
        m.onPackageReady(ready(pkg = "android"))
        ShadowProcess.setUid(2001)
        m.onPackageReady(ready())
        assertTrue(bindings.isEmpty())
        ShadowProcess.setUid(1000)
        m.onPackageReady(ready())
        m.onPackageReady(ready())
        assertEquals(listOf("onCreatePreferences","onResume"),bindings.map { it.first.name })
        assertTrue(bindings.all { it.first.declaringClass == MainSettingsFragment::class.java })
        val page = MainSettingsFragment()
        var proceeded = 0
        for ((_, callback) in bindings) {
            val result = callback.intercept(fake<XposedInterface.Chain> { name, _ ->
                when (name) { "proceed" -> { proceeded++; null }; "getThisObject" -> page; else -> error(name) }
            })
            assertNull(result)
        }
        assertEquals(2, proceeded)
        assertTrue(logs.none { "row-added" in it })
    }

    @Test fun hostFailurePropagatesOnceAndAfterFailureCannotChangeResult() {
        val m = module()
        var after = 0
        var proceeded = 0
        val primary = MainSettingsFragment::class.java.getDeclaredMethod("onCreatePreferences",
            Bundle::class.java, String::class.java)
        val handle = m.bind(primary) { _, _ -> after++; error("injected failure") }
        val failure = IllegalStateException("original")
        val token = Any()
        val callback = bindings.first().second
        val caught = runCatching {
            callback.intercept(fake<XposedInterface.Chain> { _, _ -> proceeded++; throw failure })
        }.exceptionOrNull()
        assertSame(failure, caught)
        assertEquals(0, after)
        assertSame(token, callback.intercept(fake<XposedInterface.Chain> { name, _ ->
            if (name == "proceed") { proceeded++; token } else MainSettingsFragment()
        }))
        assertEquals(2, proceeded)
        assertEquals(1, after)
        handle.close()
        assertEquals(2, closed)
    }

    @Test fun optionalResumeFailureKeepsCreationHook() {
        rejectResume = true
        val handle = module().bind(MainSettingsFragment::class.java.getDeclaredMethod(
            "onCreatePreferences", Bundle::class.java, String::class.java)) { _, _ -> }
        assertEquals("onCreatePreferences", bindings.single().first.name)
        handle.close()
        assertEquals(1, closed)
    }
}
