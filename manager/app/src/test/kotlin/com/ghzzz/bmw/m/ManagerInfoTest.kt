package com.ghzzz.bmw.m

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import java.security.MessageDigest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w240dp-h240dp-round-watch-xhdpi")
class ManagerInfoTest {
    private fun views(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(views(view.getChildAt(i)))
    }

    private fun row(activity: Activity, title: String): View =
        views(activity.window.decorView).single { it.contentDescription?.startsWith(title + "，") == true }

    private fun verifyProjectPage(intent: Intent, expectedUrl: String, code: InfoCode): List<String> {
        assertEquals(ShortcutProjectActivity::class.java.name, intent.component?.className)
        val ctl = Robolectric.buildActivity(ShortcutProjectActivity::class.java, intent).setup()
        val activity = ctl.get()
        val page = views(activity.window.decorView).filterIsInstance<RoundPage>().first()
        val column = page.getChildAt(0) as ViewGroup
        val visit = row(activity, "跳转访问")
        assertSame("first actual action", visit, column.getChildAt(1))
        val preview = views(page).single { it.contentDescription == code.description + "，点击放大" }
        assertSame("QR directly under visit action", preview, column.getChildAt(2))
        assertTrue(preview is android.widget.ImageView)
        assertNotNull((preview as android.widget.ImageView).drawable)
        assertTrue(visit.performClick())
        val browser = shadowOf(activity).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, browser.action)
        assertEquals(setOf(Intent.CATEGORY_BROWSABLE), browser.categories)
        assertEquals(expectedUrl, browser.dataString)
        assertNull(browser.extras)
        assertTrue(preview.performClick())
        val scan = shadowOf(activity).nextStartedActivity
        assertEquals(InfoCodeActivity.route(activity, code).component, scan.component)
        assertTrue(scan.extras!!.keySet().any { scan.getStringExtra(it) == code.name })
        val texts = views(activity.window.decorView).filterIsInstance<TextView>().map { it.text.toString() }.toList()
        assertTrue(texts.any { it == expectedUrl })
        ctl.pause().stop().destroy()
        return texts
    }

    @Test fun aboutUsesSecondaryPagesAndOpensSeparateAppreciationView() {
        val ctl = Robolectric.buildActivity(AboutActivity::class.java).setup()
        val activity = ctl.get()
        val texts = views(activity.window.decorView).filterIsInstance<TextView>().map { it.text.toString() }.toList()
        assertTrue(texts.any { it.contains("一千兆赫（1Ghz）") })
        assertTrue(texts.any { it.contains("Vibe Coding") && it.contains("AI") })
        assertTrue(texts.any { it == "版本 " + BuildConfig.VERSION_NAME })
        assertTrue(row(activity, "GitHub").performClick())
        val github = shadowOf(activity).nextStartedActivity
        assertNull(github.data)
        verifyProjectPage(github, "https://github.com/Ghz114514/BetterMiWatch", InfoCode.SOURCE)
        assertTrue(row(activity, "哔哩哔哩").performClick())
        val bili = shadowOf(activity).nextStartedActivity
        assertNull(bili.data)
        verifyProjectPage(bili, "https://space.bilibili.com/1199808099", InfoCode.BILIBILI)
        assertFalse(texts.any { it == "哔哩哔哩扫码" })
        row(activity, "微信赞赏").performClick()
        assertEquals(InfoCodeActivity.route(activity, InfoCode.APPRECIATION).component,
            shadowOf(activity).nextStartedActivity.component)
        ctl.pause().stop().destroy()
    }

    @Test fun missingBakaSuProjectScreenHasBrowserAndScanRoutes() {
        val ctx = RuntimeEnvironment.getApplication()
        val texts = verifyProjectPage(ShortcutProjectActivity.route(ctx, ShortcutProject.BAKASU),
            "https://github.com/Baka-SU/BakaSU", InfoCode.BAKASU)
        assertTrue(texts.any { it == "当前未安装" })
    }

    @Test fun wearDirtyFragOnlyHasUserProvidedProjectNavigation() {
        val ctx = RuntimeEnvironment.getApplication()
        val texts = verifyProjectPage(ShortcutProjectActivity.route(ctx, ShortcutProject.WEAR_DIRTY_FRAG),
            "https://github.com/Star-ZER0/WearDirtyFrag", InfoCode.WEAR_DIRTY_FRAG)
        assertTrue(texts.any { it.contains("不执行提权或下载、安装操作") })
        assertTrue(texts.any { it == "当前未安装" })
    }

    @Test fun whizukuAndInstallerXMissingProjectPagesUseUserLinks() {
        val ctx = RuntimeEnvironment.getApplication()
        assertEquals(ShortcutProject.WHIZUKU, ShortcutProject.find(InstalledShortcut.SHIZUKU))
        assertEquals(ShortcutProject.INSTALLER_X, ShortcutProject.find(InstalledShortcut.INSTALLER_X))
        for ((project, url, code) in listOf(
            Triple(ShortcutProject.WHIZUKU, "https://github.com/PianoEthan/Whizuku", InfoCode.WHIZUKU),
            Triple(ShortcutProject.INSTALLER_X, "https://github.com/wxxsfxyzm/installerx-revived", InfoCode.INSTALLER_X)
        )) {
            val texts = verifyProjectPage(ShortcutProjectActivity.route(ctx, project), url, code)
            assertTrue(texts.any { it == "当前未安装" })
        }
    }


    @Test fun noBrowserShowsCopyOptionWithoutCrashingOrOpeningAlternative() {
        val ctl = Robolectric.buildActivity(NoBrowserInfoActivity::class.java).setup()
        val activity = ctl.get()
        activity.openLink(ManagerLink.BAKASU)
        val dialog = ShadowDialog.getLatestDialog()
        assertTrue(dialog.isShowing)
        assertTrue(views(dialog.window!!.decorView).filterIsInstance<TextView>().any { it.text == "复制链接" })
        assertNull(shadowOf(activity).nextStartedActivity)
        dialog.dismiss()
        ctl.pause().stop().destroy()
    }

    @Test fun originalDonationAssetIsUnmodifiedAndViewingActivitiesArePrivate() {
        val app = RuntimeEnvironment.getApplication()
        val bytes = app.resources.openRawResource(R.raw.about_appreciation).use { it.readBytes() }
        assertEquals(260440, bytes.size)
        val sha = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it.toInt() and 255) }
        assertEquals("a8d41a5979c4f19c8004f1e561ff8bb2b8211ea150022a89fb4c8caa173620f6", sha)
        for (type in listOf(AboutActivity::class.java, ShortcutProjectActivity::class.java, InfoCodeActivity::class.java)) {
            @Suppress("DEPRECATION")
            val info = app.packageManager.getActivityInfo(ComponentName(app, type), 0)
            assertFalse(info.exported)
        }
    }

    @Test fun codeUsesNearMaximumCenteredSafeSquare() {
        val size = codeSide(480, 480, true)
        assertTrue(size >= 320)
        assertTrue(size * kotlin.math.sqrt(2.0) < 480.0)
        assertEquals(165, codeSide(240, 480, true))
        assertEquals(393, codeSide(480, 480, false))
        assertEquals(576, InfoCode.APPRECIATION.crop!!.width())
        assertEquals(576, InfoCode.APPRECIATION.crop!!.height())
    }
}

class NoBrowserInfoActivity : ManagerInfoActivity() {
    override fun startActivity(intent: Intent) {
        if (intent.action == Intent.ACTION_VIEW) throw ActivityNotFoundException("No fixture browser")
        super.startActivity(intent)
    }
}
