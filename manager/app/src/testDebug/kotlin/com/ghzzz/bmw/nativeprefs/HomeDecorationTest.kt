package com.ghzzz.bmw.nativeprefs

import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class HomeDecorationTest {
    open class Pref(val key: String, private var order: Int = Int.MAX_VALUE, private val shown: Boolean = true) {
        var installedIcon: Drawable? = null
        fun getOrder() = order
        fun setOrder(value: Int) { order = value }
        fun isVisible() = shown
        fun setIcon(value: Drawable) { installedIcon = value }
    }
    class Screen(vararg val rows: Pref, private val nested: Pref? = null) : Pref("home") {
        fun findPreference(key: CharSequence): Pref? = rows.firstOrNull { it.key == key } ?: nested?.takeIf { it.key == key }
        fun getPreferenceCount() = rows.size
        fun getPreference(index: Int): Pref = rows[index]
    }
    private val decoration = HomeDecoration(Pref::class.java, Screen::class.java)

    @Test fun actualAnchorAndGapSetOnlyOwnOrder() {
        val anchor = Pref(HomeDecoration.DEVICE_KEY, 0)
        val wifi = Pref("pref_wifi", 10)
        val mine = Pref("bmw")
        assertTrue(decoration.place(Screen(anchor, wifi), mine))
        assertEquals(1, mine.getOrder())
        assertEquals(0, anchor.getOrder())
        assertEquals(10, wifi.getOrder())
    }

    @Test fun missingNestedHiddenOrCollidingAnchorDoesNotReorderAnyHostItem() {
        val wifi = Pref("pref_wifi", 10)
        val anchor = Pref(HomeDecoration.DEVICE_KEY, 0)
        val blocked = Pref("someone_else", 1)
        val cases = listOf(Screen(wifi), Screen(wifi, nested = anchor),
            Screen(Pref(HomeDecoration.DEVICE_KEY, 0, false), wifi),
            Screen(anchor, blocked, wifi), Screen(anchor, Pref("tie", 0), wifi),
            Screen(Pref(HomeDecoration.DEVICE_KEY, Int.MAX_VALUE), wifi))
        for (screen in cases) {
            val mine = Pref("bmw")
            assertFalse(decoration.place(screen,mine))
            assertEquals(Int.MAX_VALUE, mine.getOrder())
        }
        assertEquals(0, anchor.getOrder())
        assertEquals(1, blocked.getOrder())
    }

    @Test fun drawableIsAppliedWithoutAResourceIdAndMissingMethodsAreOptional() {
        val mine = Pref("bmw")
        val own = ColorDrawable(Color.BLUE)
        assertTrue(decoration.icon(mine, own))
        assertSame(own, mine.installedIcon)
        assertFalse(decoration.icon(mine, null))
        val unsupported = HomeDecoration(Any::class.java, Any::class.java)
        assertFalse(unsupported.icon(mine, own))
        assertFalse(unsupported.place(Screen(Pref(HomeDecoration.DEVICE_KEY,0)),mine))
    }
}
