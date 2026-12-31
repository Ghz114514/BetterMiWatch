@file:Suppress("DEPRECATION")

package com.ghzzz.bmw.nativeprefs

import android.app.Activity
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.Signature
import android.net.Uri
import android.os.Bundle
import android.preference.Preference
import android.preference.PreferenceScreen
import com.ghzzz.bmw.nativeprefs.HookRegistry.Result.*
import com.ghzzz.bmw.ql.nativeprefs.AttachGuard
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowBuild
import java.security.MessageDigest

@Suppress("DEPRECATION", "UNUSED_PARAMETER")
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class HookFoundationTest {
    private val pkg = Xiaomi.PKG
    private val loader = javaClass.classLoader!!
    private val profile = object : NativeRows.Profile("host.Main", Bridge.MANAGER, Preference::class.java.name,
        Preference::class.java.name, null, null) {
        override fun trusted(a: Activity) = false
    }
    open class Page {
        fun onCreatePreferences(b: Bundle?, key: String?) {}
        fun getActivity(): Activity? = null
        fun getPreferenceScreen(): PreferenceScreen? = null
    }
    class Inherited : Page()
    class ReturnChanged { fun onCreatePreferences(b: Bundle?, key: String?) = true }
    open class NonFinal { open fun onCreatePreferences(b: Bundle?, key: String?) {} }
    class BadScreen {
        fun onCreatePreferences(b: Bundle?, key: String?) {}
        fun getActivity(): Activity? = null
        fun getPreferenceScreen(): Any? = null
    }

    @Test fun noOtaLabelIsAnIdentityOrARejection() {
        ShadowBuild.setDevice("grasslte")
        for (label in listOf("OS4.0.196.0.VOFAECNXM", "OS4.0.202.0.VOFAECNXM", "next", "")) {
            ShadowBuild.setVersionIncremental(label)
            assertTrue(Xiaomi.platform())
            assertFalse(Xiaomi.valid(RuntimeEnvironment.getApplication().packageManager, 2000))
            assertFalse(runCatching { Xiaomi.valid(RuntimeEnvironment.getApplication().packageManager, 1000) }
                .getOrDefault(false))
        }
        ShadowBuild.setDevice("unknown")
        assertFalse(Xiaomi.platform())
    }
    @Test @Config(sdk = [34]) fun apiFloorIsIndependentOfOta() {
        ShadowBuild.setDevice("grasslte")
        ShadowBuild.setVersionIncremental("OS4.0.202.0.VOFAECNXM")
        assertFalse(Xiaomi.platform())
    }
    private fun host() = ApplicationInfo().also {
        it.uid = 1000; it.enabled = true; it.packageName = pkg; it.processName = pkg
        it.flags = ApplicationInfo.FLAG_SYSTEM
    }
    @Test fun systemIdentityAndProcessAreNotInterchangeable() {
        assertTrue(Xiaomi.systemApp(host(), 1000))
        assertFalse(Xiaomi.systemApp(host(), 101000))
        for (wrong in listOf(null, host().apply { uid = 2000 }, host().apply { processName += ":other" },
            host().apply { packageName = "android" }, host().apply { enabled = false },
            host().apply { flags = 0 }, host().apply { flags = flags or ApplicationInfo.FLAG_SUSPENDED }))
            assertFalse(Xiaomi.systemApp(wrong, 1000))
    }
    @Test fun signerRequiresExactlyOneCurrentDigest() {
        val bytes = byteArrayOf(9, 14, 21)
        val current = Signature(bytes)
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        assertTrue(Bridge.signer(arrayOf(current), digest))
        assertFalse(Bridge.signer(arrayOf(current, current), digest))
        assertFalse(Bridge.signer(arrayOf(current), Bridge.SIGNER))
        assertFalse(Bridge.signer(arrayOf(current), "invalid"))
        assertFalse(Bridge.signer(null, digest))
    }
    @Test fun noAliasPermissionChangeOrForeignComponent() {
        fun verify(a: ActivityInfo) = Bridge.component(a,pkg,Xiaomi.HOME,1000,null)
        fun info() = ActivityInfo().also {
            it.applicationInfo = host(); it.name = Xiaomi.HOME; it.packageName = pkg
            it.processName = pkg; it.enabled = true; it.exported = true
        }
        assertTrue(verify(info()))
        for (bad in listOf(info().apply { targetActivity = Xiaomi.HOME },info().apply { permission = "unknown" },
            info().apply { name = "other" },info().apply { processName += ":worker" },
            info().apply { applicationInfo!!.uid = 1020 },info().apply { exported = false }, info().apply { enabled = false }))
            assertFalse(verify(bad))
    }
    @Test fun onlyAnEmptyFixedNavigationRequest() {
        fun open() = Bridge.open(Bridge.MANAGER)
        assertTrue(Bridge.accepts(open(),Bridge.MANAGER))
        for (bad in listOf(null, Intent(), open().setAction(Bridge.MANAGER+".REVIEW_GATES_V1"),
            open().putExtra("gate","quick_launch"),open().putExtra("reply",Bundle()),
            open().setData(Uri.parse("test:blocked")),open().addCategory(Intent.CATEGORY_DEFAULT),
            open().setClassName(Bridge.MANAGER,Bridge.MANAGER+".ManagerActivity"),
            open().addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)))
            assertFalse(Bridge.accepts(bad,Bridge.MANAGER))
    }
    @Test fun platformRecentsBitDoesNotAllowGrantOrTaskFlags() {
        val request = Bridge.open(Bridge.MANAGER).addFlags(Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
        assertTrue(Bridge.accepts(request,Bridge.MANAGER))
        assertFalse(Bridge.accepts(Intent(request).addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION),Bridge.MANAGER))
        assertFalse(Bridge.accepts(Intent(request).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),Bridge.MANAGER))
    }
    @Test fun upstreamGuardRequiresDeclaredFinalMethodAndOneBinding() {
        val guard = AttachGuard()
        var count = 0
        fun bind(c: Class<*>, name: String = pkg, first: Boolean = true) =
            guard.install(pkg,pkg,name,first,loader,c.name) { count++ }
        assertFalse(bind(Page::class.java, first = false))
        assertFalse(bind(Page::class.java, pkg + ":other"))
        assertFalse(bind(Inherited::class.java))
        assertFalse(bind(NonFinal::class.java))
        assertFalse(bind(ReturnChanged::class.java))
        assertFalse(guard.install(pkg,pkg,pkg,true,loader,Page::class.java.name) { throw LinkageError() })
        assertTrue(bind(Page::class.java))
        assertFalse(bind(Page::class.java))
        assertEquals(1,count)
    }
    @Test fun missingOrIncompatibleFeatureCannotBlockPeerOrRestart() {
        val r = HookRegistry()
        var bound = 0
        var closed = 0
        fun feature(name: String, proc: String = pkg) = Install(pkg,pkg,proc,true,loader,name,profile) { _, _ ->
            bound++
            HookRegistry.Binding { closed++ }
        }
        assertTrue(r.register("home",feature(Page::class.java.name)))
        assertFalse(r.register("home",feature("other")))
        r.register("bad",feature(BadScreen::class.java.name))
        r.register("missing",feature("unknown.Missing"))
        r.register("proc",feature(Page::class.java.name,"system_server"))
        assertEquals(UNKNOWN,r.start("unknown",true))
        assertEquals(DISABLED,r.start("home",false))
        assertEquals(UNSUPPORTED,r.start("proc",true))
        assertEquals(FAILED,r.start("bad",true))
        assertEquals(FAILED,r.start("missing",true))
        assertEquals(0,bound)
        assertEquals(STARTED,r.start("home",true))
        assertEquals(ALREADY_RUNNING,r.start("home",true))
        assertEquals(1,bound)
        assertEquals(DISABLED,r.start("home",false))
        assertEquals(1,closed)
        assertEquals(STARTED,r.start("home",true))
        r.close(); r.close()
        assertEquals(2,closed)
    }
    @Test fun failedBindingAndUnhookAreIsolated() {
        val r = HookRegistry()
        var n = 0
        var healthyClosed = false
        r.register("flaky", object : HookRegistry.Feature {
            override fun supported() = true
            override fun install(): HookRegistry.Binding {
                if (++n == 1) throw LinkageError()
                return HookRegistry.Binding { throw IllegalStateException() }
            }
        })
        r.register("ok",object : HookRegistry.Feature {
            override fun supported() = true
            override fun install() = HookRegistry.Binding { healthyClosed = true }
        })
        assertEquals(FAILED,r.start("flaky",true))
        assertEquals(STARTED,r.start("flaky",true))
        assertEquals(STARTED,r.start("ok",true))
        r.close()
        assertTrue(healthyClosed)
    }
}
