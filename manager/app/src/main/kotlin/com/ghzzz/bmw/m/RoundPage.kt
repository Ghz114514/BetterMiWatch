package com.ghzzz.bmw.m

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.InputDevice
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.ImageView
import android.widget.EditText
import android.text.InputType
import android.text.InputFilter
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.min
import kotlin.math.roundToInt

private const val BLUE = 0xff4788ff.toInt()
private const val MUTED = 0xff999999.toInt()
private const val DISABLED = 0xff777777.toInt()
private const val INK = 0xff222222.toInt()
private fun Context.dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()

/** A shortcut opens the already-validated public route, not a permission or system mutation. */
internal data class RoundShortcut(
    val title: String,
    val description: String,
    val fallbackSymbol: Int,
    val appIcon: Drawable? = null,
    val action: (() -> Unit)? = null
)

/** A native scroll container, so touch, accessibility scrolling and the crown share one offset. */
internal class RoundPage @JvmOverloads constructor(context: Context, home: Boolean = false) : ScrollView(context) {
    private val column = LinearLayout(context)
    private val crown=CrownMotion()
    private val diameter = resources.configuration.run { min(screenWidthDp, screenHeightDp) }
    private val rowWidth = context.dp((diameter * .84f).roundToInt())
    private val narrow = diameter < 216 || resources.configuration.fontScale > 1.1f
    private val indicator = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = context.dp(2).toFloat()
    }

    init {
        isVerticalScrollBarEnabled = false
        overScrollMode = OVER_SCROLL_NEVER
        isFocusableInTouchMode = true
        column.orientation = LinearLayout.VERTICAL
        column.gravity = Gravity.CENTER_HORIZONTAL
        column.setPadding(0, context.dp(if (home) 18 else 31), 0, context.dp(74))
        addView(column, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        setOnScrollChangeListener { _, _, _, _, _ -> fitEdges() }
    }

    fun crownScroll(event:MotionEvent):Boolean {
        if(event.action!=MotionEvent.ACTION_SCROLL||!event.isFromSource(InputDevice.SOURCE_ROTARY_ENCODER))return false
        val delta=crown.distance(event.getAxisValue(MotionEvent.AXIS_SCROLL),resources.displayMetrics.density)
        if(delta!=0){
            val before=scrollY
            scrollBy(0,delta)
            if(crown.tick(before,scrollY,SystemClock.elapsedRealtime()))
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
        return true
    }

    override fun onDrawForeground(canvas: Canvas) {
        super.onDrawForeground(canvas)
        val range = column.height - height
        if (range <= 0 || !resources.configuration.isScreenRound) return
        val inset = context.dp(4).toFloat()
        val top = scrollY + inset
        val bottom = scrollY + height - inset
        val sweep = (32f * height / column.height).coerceAtLeast(6f)
        indicator.color = 0xff393939.toInt()
        canvas.drawArc(inset, top, width - inset, bottom, -16f, 32f, false, indicator)
        indicator.color = 0xffededed.toInt()
        canvas.drawArc(inset, top, width - inset, bottom, -16f + (32f - sweep) * scrollY / range,
            sweep, false, indicator)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        fitEdges()
    }

    // Compress only items near the bezel. Text reflows at the system font size in the center.
    private fun fitEdges() {
        if (height <= 0 || !resources.configuration.isScreenRound) return
        // Rows are laid out in ascending vertical order. Only fit visible/nearby
        // children, including those about to enter during a fast crown turn.
        // No full list pass or new frame callback for every rotary event.
        val overscan = height / 3
        val lower = scrollY - overscan
        val upper = scrollY + height + overscan
        var low = 0
        var high = column.childCount
        while (low < high) {
            val middle = (low + high) ushr 1
            if (column.getChildAt(middle).bottom < lower) low = middle + 1 else high = middle
        }
        for (i in low until column.childCount) {
            val child = column.getChildAt(i)
            if (child.top > upper) break
            val distance = kotlin.math.abs(child.top + child.height / 2f - scrollY - height / 2f) / (height / 2f)
            val edge = ((distance - .36f) / .64f).coerceIn(0f, 1f)
            val scale = if (child.width >= rowWidth) 1f - .19f * edge * edge else 1f
            if(kotlin.math.abs(child.scaleX-scale)>.002f)child.scaleX=scale
            if(kotlin.math.abs(child.scaleY-scale)>.002f)child.scaleY=scale
            val alpha=if (child.width < rowWidth && child.top - scrollY >= 0 &&
                child.bottom - scrollY <= height) 1f else 1f - .58f * edge * edge * edge
            if(kotlin.math.abs(child.alpha-alpha)>.002f)child.alpha=alpha
        }
    }

    private fun add(view: View, width: Int, top: Int, height: Int = WRAP_CONTENT) {
        column.addView(view, LinearLayout.LayoutParams(width, height).apply { topMargin = context.dp(top) })
    }

    private fun label(value: String, sp: Float, color: Int, medium: Boolean = false) =
        TextView(context).apply {
            text = value
            textSize = sp
            setTextColor(color)
            gravity = Gravity.CENTER
            includeFontPadding = false
            if (medium) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }

    private fun icon(res: Int) = ImageView(context).apply {
        setImageResource(res)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun brand() = add(icon(R.drawable.ic_manager), context.dp(26), 0, context.dp(26))

    fun heading(value: String, home: Boolean = false) {
        val title = label(value, 20f, Color.WHITE, true)
        title.minHeight = context.dp(28)
        title.isAccessibilityHeading = true
        add(title, (rowWidth * .94f).toInt(), if (home) 4 else 0)
    }

    /** Category caption distinct from page titles, with the OS4 list's left alignment. */
    fun section(value: String, gap: Int = 18) {
        val title = label(value, 14f, MUTED).apply {
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            setPadding(context.dp(if (narrow) 12 else 16), 0, context.dp(12), 0)
            minHeight = context.dp(18)
            isAccessibilityHeading = true
        }
        add(title, rowWidth, gap)
    }

    /** Three equal, independently focusable controls inside the circular viewport. */
    fun shortcutRow(developer: RoundShortcut, baka: RoundShortcut, dirtyFrag: RoundShortcut) {
        val strip = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isBaselineAligned = false
        }
        for ((index, item) in listOf(developer, baka, dirtyFrag).withIndex()) {
            val tile = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                minimumHeight = context.dp(62)
                setPadding(context.dp(2), context.dp(7), context.dp(2), context.dp(7))
                contentDescription = item.description
                importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
                pill(20, item.action)
            }
            val image = icon(item.fallbackSymbol).apply {
                item.appIcon?.let { setImageDrawable(it) }
                alpha = if (item.action != null) 1f else .45f
                scaleType = ImageView.ScaleType.FIT_CENTER
            }
            tile.addView(image, LinearLayout.LayoutParams(context.dp(26), context.dp(26)))
            val title = label(item.title, 12f, if (item.action != null) Color.WHITE else DISABLED).apply {
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            tile.addView(title, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                topMargin = context.dp(4)
            })
            strip.addView(tile, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f).apply {
                if (index > 0) marginStart = context.dp(4)
            })
        }
        add(strip, rowWidth, 8)
    }

    fun note(value: String, accent: Boolean = false, gap: Int = 10):TextView {
        val v=label(value, 13f, if (accent) 0xff88b6ff.toInt() else MUTED)
        add(v, (rowWidth * .89f).toInt(), gap)
        return v
    }
    /** A centered QR square inside the circular safe width; optional tap opens its larger viewer. */
    fun codePreview(bitmap: android.graphics.Bitmap, description: String, open: () -> Unit) {
        val square = context.dp((diameter * .69f).roundToInt())
        val image = ImageView(context).apply {
            setImageBitmap(bitmap)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = description + "，点击放大"
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
            isFocusable = true
            setOnClickListener { open() }
        }
        add(image, square, 12, square)
    }

    fun urlField(value:String,enabled:Boolean=true):EditText{
        val field=EditText(context).apply{
            inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setSingleLine(false);maxLines=3;minLines=2
            setTextColor(Color.WHITE);setHintTextColor(MUTED);textSize=14f
            hint="粘贴官方 OTA HTTPS 链接"
            filters=arrayOf(InputFilter.LengthFilter(512))
            setText(value);setPadding(context.dp(12),context.dp(9),context.dp(12),context.dp(9))
            background=GradientDrawable().apply{setColor(INK);cornerRadius=context.dp(20).toFloat()}
            isEnabled=enabled
            importantForAutofill=View.IMPORTANT_FOR_AUTOFILL_NO
        }
        add(field,rowWidth,8)
        return field
    }

    private fun View.pill(radius: Int, action: (() -> Unit)?, danger: Boolean = false) {
        val shape = GradientDrawable().apply {
            setColor(if (danger) 0xffa52d35.toInt() else INK)
            cornerRadius = context.dp(radius).toFloat()
        }
        background = RippleDrawable(ColorStateList.valueOf(0x40ffffff), shape, null)
        isEnabled = action != null
        isFocusable = action != null
        if (action != null) setOnClickListener { action() }
    }

    fun button(value: String, danger: Boolean = false, action: (() -> Unit)?): TextView {
        val text = label(value, 16f, when {
            action == null -> DISABLED
            danger -> Color.WHITE
            else -> 0xff90bcff.toInt()
        }, true)
        text.minHeight = context.dp(48)
        text.pill(28, action, danger)
        add(text, (rowWidth * .76f).toInt(), 10)
        return text
    }

    fun row(title: String, subtitle: String? = null, symbol: Int? = null, checked: Boolean? = null,
            secondary: (() -> Unit)? = null, action: (() -> Unit)?) {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = context.dp(64)
            setPadding(context.dp(if (narrow) 12 else 16), context.dp(10), context.dp(12), context.dp(10))
            contentDescription = listOfNotNull(title, subtitle).joinToString("，")
            pill(32, action)
            if (checked != null) accessibilityDelegate = object : AccessibilityDelegate() {
                override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.className = "android.widget.Switch"
                    info.isCheckable = true
                    info.isChecked = checked
                }
            }
        }
        if (symbol != null && !narrow) {
            row.addView(icon(symbol), LinearLayout.LayoutParams(context.dp(32), context.dp(32)).apply {
                marginEnd = context.dp(9)
            })
        }
        val lines = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            addView(label(title, 18f, if (action != null) Color.WHITE else MUTED).apply { gravity = Gravity.START })
            if (subtitle != null) addView(label(subtitle, 14f, if (action != null) MUTED else DISABLED).apply {
                gravity = Gravity.START
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, context.dp(2), 0, 0)
            })
        }
        row.addView(lines, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        if (checked != null) row.addView(Indicator(context, checked).apply {
            if (action == null) alpha = .55f
        }, context.dp(40), context.dp(24))
        else if (action != null) row.addView(icon(R.drawable.ic_next), context.dp(14), context.dp(14))
        if(secondary!=null&&action!=null){
            val launch=label("打开",14f,Color.WHITE,true).apply {
                val shape=GradientDrawable().apply {setColor(0xff3868b5.toInt());cornerRadius=context.dp(24).toFloat()}
                background=RippleDrawable(ColorStateList.valueOf(0x40ffffff),shape,null)
                minHeight=context.dp(48)
                contentDescription="打开$title"
                isFocusable=true
                filterTouchesWhenObscured=true
                setOnTouchListener{_,event->event.flags and MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED!=0}
                setOnClickListener{secondary()}
                visibility=View.GONE
            }
            row.addView(launch,LinearLayout.LayoutParams(context.dp(48),context.dp(48)).apply{marginStart=context.dp(4)})
            val threshold=ViewConfiguration.get(context).scaledTouchSlop
            var x=0f;var y=0f;var horizontal=false;var tracking=false
            fun showOpen(){launch.visibility=View.VISIBLE}
            row.setOnLongClickListener{showOpen();true}
            row.setOnTouchListener{v,event->
                when(event.actionMasked){
                    MotionEvent.ACTION_DOWN->{x=event.rawX;y=event.rawY;tracking=true;horizontal=false;false}
                    MotionEvent.ACTION_MOVE->{
                        val dx=event.rawX-x;val dy=event.rawY-y
                        if(tracking&&!horizontal&&kotlin.math.abs(dx)>threshold*2&&kotlin.math.abs(dx)>kotlin.math.abs(dy)*1.5f){
                            horizontal=true
                            v.parent?.requestDisallowInterceptTouchEvent(true)
                            val cancel=MotionEvent.obtain(event);cancel.action=MotionEvent.ACTION_CANCEL
                            v.onTouchEvent(cancel);cancel.recycle()
                            v.isPressed=false
                        }
                        horizontal
                    }
                    MotionEvent.ACTION_UP->{
                        val handled=horizontal
                        if(handled){
                            if(event.rawX-x<0)showOpen() else launch.visibility=View.GONE
                            v.parent?.requestDisallowInterceptTouchEvent(false)
                        }
                        tracking=false;horizontal=false;handled
                    }
                    MotionEvent.ACTION_CANCEL->{tracking=false;horizontal=false;v.parent?.requestDisallowInterceptTouchEvent(false);false}
                    else->false
                }
            }
            row.accessibilityDelegate=object:AccessibilityDelegate(){
                private val openAction=0x01020001
                override fun onInitializeAccessibilityNodeInfo(host:View,info:AccessibilityNodeInfo){
                    super.onInitializeAccessibilityNodeInfo(host,info)
                    if(checked!=null){info.className="android.widget.Switch";info.isCheckable=true;info.isChecked=checked}
                    info.addAction(AccessibilityNodeInfo.AccessibilityAction(openAction,"打开$title"))
                }
                override fun performAccessibilityAction(host:View,id:Int,args:android.os.Bundle?):Boolean{
                    if(id==openAction){secondary();return true}
                    return super.performAccessibilityAction(host,id,args)
                }
            }
        }
        add(row, rowWidth, 8)
    }

    private class Indicator(context: Context, val checked: Boolean) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun onDraw(canvas: Canvas) {
            val r = height * .5f
            paint.color = if (checked) BLUE else 0xff5c5c5c.toInt()
            canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), r, r, paint)
            paint.color = Color.WHITE
            canvas.drawCircle(if (checked) width - r else r, r, r - context.dp(2), paint)
        }
    }
}
