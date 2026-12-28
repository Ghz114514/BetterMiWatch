package com.ghzzz.bmw.ql.ui

import android.content.Context
import android.graphics.*
import android.graphics.drawable.Drawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.*
import android.widget.*
import com.ghzzz.bmw.ql.dp
import kotlin.math.*

object Palette {
    const val TEXT = 0xfff6f7fa.toInt()
    const val MUTED = 0xffb7bdc7.toInt()
    const val ACCENT = 0xff8df4df.toInt()
    const val DANGER = 0xffff938d.toInt()
    const val INK = 0xff11342f.toInt()
}

/** Local lighting for settings only. The launcher panel never paints an opaque background. */
open class NightSurface(context: Context) : FrameLayout(context) {
    private val wash = Paint()
    init {
        setWillNotDraw(false)
        clipChildren = true
    }
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        if (w > 0 && h > 0) wash.shader = RadialGradient(w * .20f, h * .045f, max(w,h)*.94f,
            intArrayOf(0xff3a404c.toInt(),0xff171b24.toInt(),0xff08090d.toInt()),
            floatArrayOf(0f,.48f,1f), Shader.TileMode.CLAMP)
    }
    override fun onDraw(c: Canvas) {
        c.drawRect(0f,0f,width.toFloat(),height.toFloat(),wash)
    }
}

fun Context.label(textValue: String, sp: Float, color: Int = Palette.TEXT, bold: Boolean = false,
                  align: Int = Gravity.CENTER): TextView = TextView(this).apply {
    text = textValue
    gravity = align
    setTextColor(color)
    setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
    typeface = Typeface.create(if (bold) "sans-serif-medium" else "sans-serif", Typeface.NORMAL)
    includeFontPadding = false
    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
}

private fun Context.pill(primary: Boolean): Drawable {
    val fill = GradientDrawable(GradientDrawable.Orientation.TL_BR,
        if (primary) intArrayOf(0xffcefff5.toInt(), 0xff93f3df.toInt(), 0xff7be5d6.toInt())
        else intArrayOf(0xd3434853.toInt(), 0xdc30343e.toInt(), 0xe021252d.toInt())).apply {
        cornerRadius = dp(if (primary) 32f else 21f).toFloat()
        setStroke(1, if (primary) 0xbfffffff.toInt() else 0x28ffffff)
    }
    return RippleDrawable(ColorStateList.valueOf(if (primary) 0x30000000 else 0x28ffffff), fill, null)
}

class WelcomeView(context: Context, missing: Boolean, open: () -> Unit, close: () -> Unit) : NightSurface(context) {
    init {
        val mark = ImageView(context).apply {
            setImageResource(com.ghzzz.bmw.ql.R.drawable.ic_quick_launch)
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        addView(mark)
        addView(context.label(if (missing) "应用不可用" else "快捷启动", 19f, bold = true))
        addView(context.label(if (missing) "重新选择已安装的应用" else "下键唤起 · 表冠切换", 12f, Palette.MUTED))
        addView(context.label(if (missing) "管理应用" else "添加应用", 16f, Palette.INK, true).apply {
            background = context.pill(true)
            isFocusable = true
            setOnClickListener { open() }
        })
        addView(context.label("关闭", 12f, Palette.MUTED).apply {
            isFocusable = true
            setOnClickListener { close() }
        })
    }
    private fun sizeAt(index: Int, w: Int, h: Int) {
        getChildAt(index).measure(MeasureSpec.makeMeasureSpec(w,MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(h,MeasureSpec.EXACTLY))
    }
    override fun onMeasure(w: Int, h: Int) {
        val dw = MeasureSpec.getSize(w)
        val dh = MeasureSpec.getSize(h)
        setMeasuredDimension(dw,dh)
        val s = min(dw,dh) / 480f
        sizeAt(0,(98*s).roundToInt(),(98*s).roundToInt())
        sizeAt(1,(395*s).roundToInt(),(64*s).roundToInt())
        sizeAt(2,(423*s).roundToInt(),(56*s).roundToInt())
        sizeAt(3,(302*s).roundToInt(),(96*s).roundToInt())
        sizeAt(4,(158*s).roundToInt(),(92*s).roundToInt())
    }
    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val centers = intArrayOf(91, 179, 231, 320, 415)
        val s = min(width,height) / 480f
        for (i in centers.indices) {
            val v = getChildAt(i)
            val x = (width - v.measuredWidth) / 2
            val y = ((height - v.measuredHeight) / 2f + (centers[i] - 240) * s).roundToInt()
            v.layout(x,y,x+v.measuredWidth,y+v.measuredHeight)
        }
    }
}

/** The actual tray drawn at a smaller scale. No live app launch or rotary listener. */
class TrayPreview(context: Context, private val tray: Tray) : View(context) {
    private val renderer = ArcRenderer()
    private val center = ArcGeometryForPreview(tray.faces.size)
    private class ArcGeometryForPreview(n: Int) {
        val left = com.ghzzz.bmw.ql.domain.ArcGeometry.x(
            com.ghzzz.bmw.ql.domain.ArcGeometry.end(n)) - 62f
        val width = 454f - left
        val bottom = com.ghzzz.bmw.ql.domain.ArcGeometry.y(
            com.ghzzz.bmw.ql.domain.ArcGeometry.end(n).coerceAtMost(90f)) + 62f
    }
    override fun onDraw(canvas: Canvas) {
        val k = min(width / center.width, height / (center.bottom - 264f))
        canvas.save()
        canvas.translate(width / 2f, height / 2f)
        canvas.scale(k,k)
        canvas.translate(-center.left - center.width * .5f, -(264f + center.bottom) / 2f)
        renderer.draw(canvas, tray, 0f)
        canvas.restore()
    }
}

class GlassRow(context: Context, title: String, detail: String?, tone: Int, primary: Boolean,
               showImage: Boolean, val action: () -> Unit) : LinearLayout(context) {
    val imageView: ImageView? = if (showImage) ImageView(context) else null
    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = context.dp(if (detail == null) 48f else 54f)
        val side = context.dp(if (showImage) 11f else 15f)
        setPadding(side, context.dp(7f), side, context.dp(7f))
        background = context.pill(primary)
        isFocusable = true
        contentDescription = listOfNotNull(title, detail).joinToString("，")
        setOnClickListener { action() }
        imageView?.let {
            addView(it, LayoutParams(context.dp(25f),context.dp(25f)).apply { marginEnd = context.dp(7f) })
        }
        val group = LinearLayout(context).apply {
            orientation = VERTICAL
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }
        val align = if (primary) Gravity.CENTER else Gravity.START or Gravity.CENTER_VERTICAL
        group.addView(context.label(title,15f, if (primary) Palette.INK else tone, true,align).apply {
            maxLines = 2; ellipsize = TextUtils.TruncateAt.END
        }, LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.WRAP_CONTENT))
        if (detail != null) group.addView(context.label(detail,11.5f, Palette.MUTED,false,align).apply {
            maxLines = 2; ellipsize = TextUtils.TruncateAt.END
        }, LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.WRAP_CONTENT).apply { topMargin = context.dp(2f) })
        addView(group,LayoutParams(0,LayoutParams.WRAP_CONTENT,1f))
    }
    override fun getAccessibilityClassName() = Button::class.java.name
}

class RoundMenu(context: Context) : NightSurface(context) {
    val scroller = ScrollView(context)
    private val column = LinearLayout(context)
    private val position = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; style = Paint.Style.STROKE }
    private val dial = RectF()
    private var oldSize = -1
    init {
        scroller.isVerticalScrollBarEnabled = false
        scroller.overScrollMode = OVER_SCROLL_NEVER
        column.orientation = LinearLayout.VERTICAL
        column.gravity = Gravity.CENTER_HORIZONTAL
        scroller.addView(column, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(scroller, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        scroller.setOnScrollChangeListener { _,_,_,_,_ -> updateEdges() }
    }

    fun header(text: String) {
        addPart(context.label(text,17f,Palette.TEXT,true).apply { isAccessibilityHeading = true }, 32f)
    }
    fun note(text: String) {
        addPart(context.label(text,12f,Palette.MUTED).apply {
            setPadding(context.dp(7f), context.dp(4f), context.dp(7f), context.dp(4f))
        })
    }
    fun addPart(v: View, heightDp: Float? = null) {
        column.addView(v, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT,
            heightDp?.let { context.dp(it) } ?: LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = context.dp(6f)
            })
    }
    fun row(title: String, detail: String? = null, tone: Int = Palette.TEXT,
            primary: Boolean = false, icon: Boolean = false, action: () -> Unit): GlassRow {
        val view = GlassRow(context,title,detail,tone,primary,icon,action)
        addPart(view)
        return view
    }
    override fun onMeasure(w: Int, h: Int) {
        val side = min(MeasureSpec.getSize(w),MeasureSpec.getSize(h))
        if (oldSize != side) {
            oldSize = side
            val pad = ((MeasureSpec.getSize(w) - min(side * .775f,context.dp(216f).toFloat())) * .5f).roundToInt()
            column.setPadding(pad, (side * .104f).toInt(), pad, (side * .39f).toInt())
        }
        super.onMeasure(w,h)
    }

    override fun onLayout(changed: Boolean,l: Int,t: Int,r: Int,b: Int) {
        super.onLayout(changed,l,t,r,b)
        updateEdges()
    }

    private fun updateEdges() {
        val half = height / 2f
        val radius = min(width,height) * .475f
        for (i in 0 until column.childCount) {
            val child = column.getChildAt(i)
            val dy = abs(child.y + child.height * .5f - scroller.scrollY - half)
            if (dy > half + child.height * .5f) continue
            val away = (dy + child.height * .5f).coerceAtMost(radius)
            val chord = 2f * sqrt(max(0f,radius * radius - away * away))
            // Keep the text legible on the approach to the centre.
            val fit = (chord / child.width.coerceAtLeast(1)).coerceIn(.78f,1f)
            child.scaleX = fit
            child.scaleY = fit
            child.alpha = (1f - max(0f,dy / radius - .65f) * 1.7f).coerceIn(.24f,1f)
        }
        invalidate()
    }
    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        val max = column.height - height
        if (max < 1) return
        val r = min(width,height)*.5f - context.dp(3f)
        dial.set(width*.5f-r,height*.5f-r,width*.5f+r,height*.5f+r)
        position.strokeWidth = context.dp(2.5f).toFloat()
        position.color = 0x45ffffff
        canvas.drawArc(dial,-15f,30f,false,position)
        val part = (30f*height/column.height).coerceIn(4f,30f)
        position.color = 0xefffffff.toInt()
        canvas.drawArc(dial,-15f + (30f-part)*scroller.scrollY/max,part,false,position)
    }
}
