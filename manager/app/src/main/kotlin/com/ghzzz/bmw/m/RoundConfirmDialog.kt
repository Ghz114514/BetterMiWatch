package com.ghzzz.bmw.m

import android.app.Activity
import android.app.Dialog
import android.os.Bundle
import android.view.InputDevice
import android.view.MotionEvent
import android.view.WindowManager
import kotlin.math.roundToInt

/** Same circular scrolling page as manager settings. No platform AlertDialog styling. */
internal class RoundConfirmDialog(
    private val owner: Activity,
    private val titleText: String,
    private val detail: String,
    private val positive: String,
    private val danger: Boolean = false,
    private val confirm: (RoundConfirmDialog) -> Unit
) : Dialog(owner, R.style.ManagerTheme) {
    private lateinit var content: RoundPage
    private var delivered = false
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        setCancelable(true)
        setCanceledOnTouchOutside(false)
        window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        content = RoundPage(owner).apply {
            heading(titleText)
            note(detail)
            val accept = button(positive, danger) {
                if (!delivered && isShowing && window?.decorView?.hasWindowFocus() == true &&
                    !owner.isFinishing && reloadUnlocked(owner)) {
                    delivered = true
                    confirm(this@RoundConfirmDialog)
                }
            }
            accept.filterTouchesWhenObscured = true
            accept.setOnTouchListener { _, event ->
                event.flags and MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED != 0
            }
            button("取消") { dismiss() }
        }
        setContentView(content)
    }
    override fun onStart() {
        super.onStart()
        window?.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
        content.requestFocus()
    }
    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if(::content.isInitialized && content.crownScroll(event))return true
        return super.dispatchGenericMotionEvent(event)
    }
}