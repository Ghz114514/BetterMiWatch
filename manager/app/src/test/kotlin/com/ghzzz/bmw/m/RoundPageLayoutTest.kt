package com.ghzzz.bmw.m

import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.math.roundToInt

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w240dp-h240dp-round-watch-xhdpi")
class RoundPageLayoutTest {
    private val app = RuntimeEnvironment.getApplication()
    private fun dp(value: Int) = (value * app.resources.displayMetrics.density).roundToInt()

    private fun page(columns: MutableList<String>): RoundPage =
        RoundPage(app, true).apply {
            brand()
            heading("BetterMiWatch", true)
            shortcutRow(
                RoundShortcut("开发者", "开发者选项", R.drawable.ic_shortcut_developer, action = { columns += "developer" }),
                RoundShortcut("BakaSU", "BakaSU", R.drawable.ic_shortcut_root, action = { columns += "baka" }),
                RoundShortcut("WDF", "WearDirtyFrag，不可用", R.drawable.ic_shortcut_frag)
            )
            section("应用扩展", gap = 16)
            row("腕返", "设置") {}
            section("系统功能", gap = 20)
            row("自动亮度", "诊断") {}
            val dim = dp(minOf(resources.configuration.screenWidthDp, resources.configuration.screenHeightDp))
            measure(View.MeasureSpec.makeMeasureSpec(dim, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(dim, View.MeasureSpec.EXACTLY))
            layout(0, 0, dim, dim)
        }

    @Test fun secondShortcutStripHasTwoIndependentTiles() {
        val clicks = mutableListOf<String>()
        val page = RoundPage(app, true).apply {
            brand()
            heading("BetterMiWatch", true)
            shortcutRow(RoundShortcut("Shizuku", "Shizuku", R.drawable.ic_shortcut_root, action = { clicks += "shizuku" }),
                RoundShortcut("InstallerX", "InstallerX Revived", R.drawable.ic_launch, action = { clicks += "installer" }))
            val dim = dp(240)
            measure(View.MeasureSpec.makeMeasureSpec(dim, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(dim, View.MeasureSpec.EXACTLY))
            layout(0, 0, dim, dim)
        }
        val strip = (page.getChildAt(0) as LinearLayout).getChildAt(2) as LinearLayout
        assertEquals(2, strip.childCount)
        for (i in 0..1) {
            assertTrue(strip.getChildAt(i).measuredWidth >= dp(48))
            assertTrue(strip.getChildAt(i).performClick())
        }
        assertEquals(listOf("shizuku", "installer"), clicks)
    }


    private fun verifyThreeIndependentControls() {
        val clicked = mutableListOf<String>()
        val view = page(clicked)
        val column = view.getChildAt(0) as LinearLayout
        val strip = column.getChildAt(2) as LinearLayout
        assertEquals(3, strip.childCount)
        val dev = strip.getChildAt(0)
        val baka = strip.getChildAt(1)
        val dirty = strip.getChildAt(2)
        assertEquals(dev.top, baka.top)
        assertEquals(baka.top, dirty.top)
        assertEquals(dev.bottom, dirty.bottom)
        for (i in 0..2) {
            val tile = strip.getChildAt(i)
            assertTrue("48 dp target width", tile.measuredWidth >= dp(48))
            assertTrue("48 dp target height", tile.measuredHeight >= dp(48))
        }
        assertTrue(dev.right < baka.left)
        assertTrue(baka.right < dirty.left)
        assertTrue(dev.isEnabled)
        assertTrue(baka.isEnabled)
        assertFalse(dirty.isEnabled)
        assertEquals("WearDirtyFrag，不可用", dirty.contentDescription)
        assertTrue(dev.performClick())
        assertTrue(baka.performClick())
        assertFalse(dirty.performClick())
        assertEquals(listOf("developer", "baka"), clicked)
    }

    @Test fun shortcutsShareOneRowAndKeepIndependentActions() = verifyThreeIndependentControls()

    @Test
    @Config(qualifiers = "w192dp-h192dp-round-watch-xhdpi")
    fun compactCircleStillHasThreeTouchTargets() = verifyThreeIndependentControls()

    @Test fun systemCaptionHasARealGroupGapAndNativeAlignment() {
        val column = page(mutableListOf()).getChildAt(0) as LinearLayout
        val wrist = column.getChildAt(4)
        val section = column.getChildAt(5) as TextView
        val next = column.getChildAt(6)
        assertEquals("系统功能", section.text)
        assertTrue(section.top - wrist.bottom >= dp(20))
        assertTrue(next.top - section.bottom >= dp(8))
        assertEquals(Gravity.START, section.gravity and Gravity.RELATIVE_HORIZONTAL_GRAVITY_MASK)
        assertTrue(section.isAccessibilityHeading)
    }
}