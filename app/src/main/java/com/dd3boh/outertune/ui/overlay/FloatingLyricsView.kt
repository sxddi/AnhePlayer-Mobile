package com.dd3boh.outertune.ui.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import com.dd3boh.outertune.lyrics.OverlayLyricLine
import com.dd3boh.outertune.lyrics.indexAt

/**
 * 桌面悬浮歌词窗：固定宽度、可配置字号/颜色/背景/对齐/位置。
 * 主行单行显示，超长歌词使用系统跑马灯向左滚动；不使用描边。
 */
class FloatingLyricsView(private val context: Context) {

    data class Style(
        val fontSizeSp: Float = 17f,
        val color: Int = Color.WHITE,
        val leftAlign: Boolean = false,
        val hideTranslation: Boolean = false,
        val showNextLine: Boolean = false,
        val widthDp: Int = 240,
        val xPercent: Float = 50f,
        val yPx: Int = 0,
        /** 背景遮罩不透明度 0-255，0 为完全透明 */
        val backgroundAlpha: Int = 51,
    )

    private val windowManager =
        context.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    private val container = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        val padH = dp(10)
        val padV = dp(3)
        setPadding(padH, padV, padH, padV)
        background = GradientDrawable().apply {
            cornerRadius = dp(14).toFloat()
            setColor(0x33000000)
        }
    }

    private val lineView = TextView(context).apply {
        includeFontPadding = false
        // 状态栏只有一行的高度：超长歌词不再折行，改为向左匀速滚动
        isSingleLine = true
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.MARQUEE
        marqueeRepeatLimit = -1
        isSelected = true
        setTextColor(Color.WHITE)
    }

    private val translationView = TextView(context).apply {
        includeFontPadding = false
        isSingleLine = true
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        setTextColor(Color.WHITE)
    }

    private val nextView = TextView(context).apply {
        includeFontPadding = false
        isSingleLine = true
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        setTextColor(Color.WHITE)
    }

    private var lp: WindowManager.LayoutParams? = null
    private var attached = false
    private var style = Style()
    private var lines: List<OverlayLyricLine> = emptyList()
    private var currentIndex = -1

    init {
        container.addView(lineView, LinearLayout.LayoutParams(-1, -2))
        container.addView(
            translationView,
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(1) },
        )
        container.addView(
            nextView,
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(3) },
        )
        translationView.visibility = View.GONE
        nextView.visibility = View.GONE
    }

    fun setStyle(style: Style) {
        val changedWidth = this.style.widthDp != style.widthDp ||
            this.style.xPercent != style.xPercent ||
            this.style.yPx != style.yPx
        this.style = style
        applyStyle()
        if (attached && changedWidth) updateLayoutParams()
    }

    private fun applyStyle() {
        // 背景遮罩：透明度可调，0 时完全无背景
        (container.background as? GradientDrawable)?.setColor(
            withAlpha(0xFF000000.toInt(), style.backgroundAlpha.coerceIn(0, 255) / 255f)
        )
        lineView.setTextSize(TypedValue.COMPLEX_UNIT_SP, style.fontSizeSp)
        lineView.setTextColor(style.color)
        lineView.gravity = if (style.leftAlign) Gravity.START or Gravity.CENTER_VERTICAL else Gravity.CENTER
        container.gravity = if (style.leftAlign) Gravity.START else Gravity.CENTER_HORIZONTAL

        translationView.setTextSize(TypedValue.COMPLEX_UNIT_SP, style.fontSizeSp * 0.82f)
        translationView.setTextColor(withAlpha(style.color, 0.78f))
        translationView.gravity = if (style.leftAlign) Gravity.START else Gravity.CENTER

        nextView.setTextSize(TypedValue.COMPLEX_UNIT_SP, style.fontSizeSp * 0.86f)
        nextView.setTextColor(withAlpha(style.color, 0.5f))
        nextView.gravity = if (style.leftAlign) Gravity.START else Gravity.CENTER
    }

    fun setLines(lines: List<OverlayLyricLine>) {
        this.lines = lines
        currentIndex = -1
        render(force = true)
    }

    fun setPosition(positionMs: Long) {
        val index = lines.indexAt(positionMs)
        if (index != currentIndex) {
            currentIndex = index
            render(force = false)
        }
    }

    private fun render(force: Boolean) {
        if (!attached) return
        val line = lines.getOrNull(currentIndex)
        if (line == null) {
            container.visibility = View.INVISIBLE
            return
        }
        container.visibility = View.VISIBLE

        fun apply() {
            lineView.text = line.text
            lineView.isSelected = true
            val translation = line.translation
            if (!style.hideTranslation && !translation.isNullOrBlank()) {
                translationView.text = translation
                translationView.visibility = View.VISIBLE
            } else {
                translationView.visibility = View.GONE
            }
            val next = lines.getOrNull(currentIndex + 1)
            if (style.showNextLine && next != null) {
                nextView.text = next.text
                nextView.visibility = View.VISIBLE
            } else {
                nextView.visibility = View.GONE
            }
        }

        if (force) {
            container.alpha = 1f
            apply()
        } else {
            container.animate().cancel()
            container.animate().alpha(0f).setDuration(90).withEndAction {
                apply()
                container.animate().alpha(1f).setDuration(140).start()
            }.start()
        }
    }

    fun show() {
        // 系统可能在不通知进程的情况下移除悬浮窗：只要视图已脱离窗口，就重新挂载。
        if (attached) {
            if (container.isAttachedToWindow) return
            runCatching { windowManager.removeView(container) }
            attached = false
        }
        if (!context.canDrawOverlaysCompat()) return
        val params = WindowManager.LayoutParams(
            dp(style.widthDp),
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
            x = computeX(dp(style.widthDp))
            y = computeY()
        }
        lp = params
        runCatching {
            windowManager.addView(container, params)
            attached = true
            applyStyle()
            render(force = true)
        }.onFailure { attached = false }
    }

    fun hide() {
        if (!attached && !container.isAttachedToWindow) return
        runCatching { windowManager.removeView(container) }
        attached = false
        lp = null
    }

    /** 仅当视图真正挂在窗口上才算显示，避免系统静默移除后误判。 */
    fun isShowing() = attached && container.isAttachedToWindow

    private fun updateLayoutParams() {
        val params = lp ?: return
        params.width = dp(style.widthDp)
        params.x = computeX(params.width)
        params.y = computeY()
        runCatching { windowManager.updateViewLayout(container, params) }
    }

    private fun computeX(widthPx: Int): Int {
        val screenWidth = context.resources.displayMetrics.widthPixels
        val percent = style.xPercent.coerceIn(0f, 100f) / 100f
        return ((screenWidth - widthPx) * percent).toInt().coerceAtLeast(0)
    }

    // 顶部即状态栏：yPx 为相对状态栏顶部的偏移，可为负值继续上移
    private fun computeY(): Int = style.yPx

    @SuppressLint("RtlHardcoded")
    private fun overlayWindowType(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

    private fun withAlpha(color: Int, factor: Float): Int {
        val alpha = (Color.alpha(color) * factor).toInt().coerceIn(0, 255)
        return Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color))
    }

    private fun dp(value: Number): Int =
        (value.toFloat() * context.resources.displayMetrics.density).toInt()
}
