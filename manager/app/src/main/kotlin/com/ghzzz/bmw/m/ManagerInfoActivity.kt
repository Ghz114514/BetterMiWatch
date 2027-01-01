package com.ghzzz.bmw.m

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Color
import android.graphics.Rect
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast

internal enum class ManagerLink(val url: String) {
    SOURCE("https://github.com/Ghz114514/BetterMiWatch"),
    BILIBILI("https://space.bilibili.com/1199808099"),
    BAKASU("https://github.com/Baka-SU/BakaSU"),
    WEAR_DIRTY_FRAG("https://github.com/Star-ZER0/WearDirtyFrag"),
    WHIZUKU("https://github.com/PianoEthan/Whizuku"),
    INSTALLER_X("https://github.com/wxxsfxyzm/installerx-revived");

    fun browserIntent(): Intent? {
        if (url.isEmpty()) return null
        return Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)
    }
}

internal enum class ShortcutProject(val title: String, val packageName: String, val link: ManagerLink?, val code: InfoCode?) {
    BAKASU("BakaSU", InstalledShortcut.BAKASU, ManagerLink.BAKASU, InfoCode.BAKASU),
    WEAR_DIRTY_FRAG("WearDirtyFrag", InstalledShortcut.WEAR_DIRTY_FRAG, ManagerLink.WEAR_DIRTY_FRAG, InfoCode.WEAR_DIRTY_FRAG),
    WHIZUKU("Whizuku", InstalledShortcut.SHIZUKU, ManagerLink.WHIZUKU, InfoCode.WHIZUKU),
    INSTALLER_X("InstallerX Revived", InstalledShortcut.INSTALLER_X, ManagerLink.INSTALLER_X, InfoCode.INSTALLER_X);

    companion object {
        fun find(packageName: String) = entries.firstOrNull { it.packageName == packageName }
    }
}

abstract class ManagerInfoActivity : Activity() {
    private lateinit var page: RoundPage
    private var linkDialog: RoundConfirmDialog? = null

    internal fun showPage(configure: RoundPage.() -> Unit) {
        page = RoundPage(this).apply(configure)
        setContentView(page)
        page.requestFocus()
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean =
        (::page.isInitialized && page.crownScroll(event)) || super.dispatchGenericMotionEvent(event)

    internal fun openLink(link: ManagerLink) {
        val route = link.browserIntent() ?: return
        try {
            startActivity(route)
            return
        } catch (_: ActivityNotFoundException) {
            // Some watches do not provide a browser.
        } catch (_: SecurityException) {
            // The system can disallow leaving the current profile or app.
        }
        if (isFinishing || linkDialog?.isShowing == true) return
        val dialog = RoundConfirmDialog(this, "无法打开网页", "系统没有可用的浏览器或不允许打开链接。", "复制链接") { current ->
            current.dismiss()
            try {
                val clipboard = getSystemService(ClipboardManager::class.java)
                if (clipboard == null) Toast.makeText(this, "剪贴板不可用", Toast.LENGTH_SHORT).show()
                else {
                    clipboard.setPrimaryClip(ClipData.newPlainText("项目链接", link.url))
                    Toast.makeText(this, "链接已复制", Toast.LENGTH_SHORT).show()
                }
            } catch (_: SecurityException) {
                Toast.makeText(this, "剪贴板不可用", Toast.LENGTH_SHORT).show()
            }
        }
        linkDialog = dialog
        dialog.setOnDismissListener { if (linkDialog === dialog) linkDialog = null }
        dialog.show()
    }

    override fun onDestroy() {
        linkDialog?.dismiss()
        super.onDestroy()
    }
}

class AboutActivity : ManagerInfoActivity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        showPage {
            brand()
            heading("关于 BetterMiWatch", home = true)
            note("版本 " + BuildConfig.VERSION_NAME)
            section("作者与项目")
            note("一千兆赫（1Ghz）", accent = true)
            note("Vibe Coding 作品\n由 AI 辅助生成与开发")
            row("GitHub", "源码与问题反馈") {
                startActivity(ShortcutProjectActivity.route(this@AboutActivity, ManagerLink.SOURCE))
            }
            row("哔哩哔哩", "一千兆赫的主页") {
                startActivity(ShortcutProjectActivity.route(this@AboutActivity, ManagerLink.BILIBILI))
            }
            section("支持作者")
            row("微信赞赏", "自愿支持 · 查看赞赏码") {
                startActivity(InfoCodeActivity.route(this@AboutActivity, InfoCode.APPRECIATION))
            }
        }
    }
}

class ShortcutProjectActivity : ManagerInfoActivity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val id = intent.getStringExtra(PROJECT)
        val project = id?.let(ShortcutProject::find)
        val about = when (id) {
            ManagerLink.SOURCE.name -> ManagerLink.SOURCE
            ManagerLink.BILIBILI.name -> ManagerLink.BILIBILI
            else -> null
        }
        val link = project?.link ?: about
        val title = project?.title ?: when (about) {
            ManagerLink.SOURCE -> "BetterMiWatch GitHub"
            ManagerLink.BILIBILI -> "哔哩哔哩"
            else -> null
        }
        val code = project?.code ?: when (about) {
            ManagerLink.SOURCE -> InfoCode.SOURCE
            ManagerLink.BILIBILI -> InfoCode.BILIBILI
            else -> null
        }
        if (title == null || link == null || code == null) {
            finish()
            return
        }
        showPage {
            heading(title)
            row("跳转访问", "使用手表浏览器") { openLink(link) }
            val full = { startActivity(InfoCodeActivity.route(this@ShortcutProjectActivity, code)) }
            val image = code.image(this@ShortcutProjectActivity)
            if (image != null) codePreview(image, code.description, full)
            else row("查看二维码", "手机扫码访问", action = full)
            note("手机扫码 · 点击放大", gap = 5)
            note(link.url)
            if (project != null) note("当前未安装")
            if (project == ShortcutProject.WEAR_DIRTY_FRAG || project == ShortcutProject.WHIZUKU || project == ShortcutProject.INSTALLER_X)
                note("第三方项目 · 仅提供项目链接，不执行提权或下载、安装操作。")
            button("返回") { finish() }
        }
    }

    internal companion object {
        const val PROJECT = "com.ghzzz.bmw.m.shortcut_project"
        fun route(context: Context, project: ShortcutProject) =
            Intent(context, ShortcutProjectActivity::class.java).putExtra(PROJECT, project.packageName)
        fun route(context: Context, about: ManagerLink) =
            Intent(context, ShortcutProjectActivity::class.java).putExtra(PROJECT, about.name)
    }
}

internal enum class InfoCode(val resource: Int, val title: String, val description: String, val crop: Rect? = null) {
    APPRECIATION(R.raw.about_appreciation, "微信扫一扫", "一千兆赫的微信赞赏码",
        Rect(403, 216, 979, 792)),
    SOURCE(R.raw.about_bmw_qr, "手机扫码", "BetterMiWatch GitHub 项目二维码"),
    BAKASU(R.raw.about_bakasu_qr, "手机扫码", "BakaSU 官方 GitHub 项目二维码"),
    BILIBILI(R.raw.about_bilibili_qr, "手机扫码", "一千兆赫的哔哩哔哩主页二维码"),
    WEAR_DIRTY_FRAG(R.raw.about_dirtyfrag_qr, "手机扫码", "WearDirtyFrag 项目主页二维码"),
    WHIZUKU(R.raw.about_whizuku_qr, "手机扫码", "Whizuku 项目主页二维码"),
    INSTALLER_X(R.raw.about_installerx_qr, "手机扫码", "InstallerX Revived 项目主页二维码");

    @Suppress("DEPRECATION") // The compatible stream overload also works on Android 11.
    fun image(context: Context): Bitmap? = try {
        context.resources.openRawResource(resource).use { input ->
            val area = crop
            if (area == null) BitmapFactory.decodeStream(input)
            else {
                // Decode only the original white square. The source PNG is bundled without edits.
                val decoder = BitmapRegionDecoder.newInstance(input, false) ?: return@use null
                try {
                    if (area.left >= 0 && area.top >= 0 && area.right <= decoder.width &&
                        area.bottom <= decoder.height) decoder.decodeRegion(area, null) else null
                } finally {
                    decoder.recycle()
                }
            }
        }
    } catch (_: Exception) {
        null
    }
}

class InfoCodeActivity : ManagerInfoActivity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val code = InfoCode.entries.firstOrNull { it.name == intent.getStringExtra(CODE) }
        if (code == null) {
            finish()
            return
        }
        val bitmap = code.image(this)
        if (bitmap == null) {
            showPage { heading("无法显示二维码"); note("请返回后重试。"); button("返回") { finish() } }
            return
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(CodePage(this, code, bitmap) { finish() })
    }

    internal companion object {
        private const val CODE = "com.ghzzz.bmw.m.info_code"
        fun route(context: Context, code: InfoCode) =
            Intent(context, InfoCodeActivity::class.java).putExtra(CODE, code.name)
    }
}

internal fun codeSide(width: Int, height: Int, round: Boolean): Int =
    (minOf(width, height).coerceAtLeast(0) * if (round) .69f else .82f).toInt()

private class CodePage(context: Context, code: InfoCode, bitmap: Bitmap, exit: () -> Unit) : FrameLayout(context) {
    private fun text(value: String) = TextView(context).apply {
        text = value
        setTextColor(Color.WHITE)
        textSize = 13f
        gravity = Gravity.CENTER
        includeFontPadding = false
    }

    private val title = text(code.title)
    private val back = text("返回").apply {
        setTextColor(0xff90bcff.toInt())
        isFocusable = true
        setOnClickListener { exit() }
    }
    private val codeView = ImageView(context).apply {
        setImageBitmap(bitmap)
        scaleType = ImageView.ScaleType.FIT_CENTER
        contentDescription = code.description
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    init {
        setBackgroundColor(Color.BLACK)
        addView(codeView, LayoutParams(0, 0, Gravity.CENTER))
        addView(title, LayoutParams(0, 0, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        addView(back, LayoutParams(0, 0, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = MeasureSpec.getSize(heightMeasureSpec)
        val round = resources.configuration.isScreenRound
        val side = codeSide(width, height, round)
        codeView.layoutParams.width = side
        codeView.layoutParams.height = side
        for (caption in listOf(title, back)) {
            caption.layoutParams.width = (width * if (round) .55f else .90f).toInt()
            caption.layoutParams.height = (height - side).coerceAtLeast(0) / 2
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}
