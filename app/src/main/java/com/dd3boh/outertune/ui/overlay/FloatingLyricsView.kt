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
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.dd3boh.outertune.lyrics.OverlayLyricLine
import com.dd3boh.outertune.lyrics.indexAt

/**
 * 桌面悬浮歌词窗：固定宽度、可配置字号/颜色/背景/对齐/位置。
 * 主行单行显示，超长歌词使用系统跑马灯向左滚动；不使用描边。
 *
 * [nbx v54] 换句动画两种可选：
 *  - 淡入淡出（原效果）：整窗淡出→换字→淡入
 *  - 整行滚动（新增）：舞台内当前行上滑消失、下一行从下方滑入当前位置
 *
 * 歌词窗保持触摸穿透（FLAG_NOT_TOUCHABLE），不影响状态栏下拉。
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
        /** [nbx v54] true=整行垂直滚动，false=原淡入淡出 */
        val scrollAnim: Boolean = false,
    )

    /** 一行歌词：主行 + 可选翻译。两行实例交替充当「当前行/下一行」。 */
    private inner class LyricRow {
        val lineView = TextView(context).apply {
            includeFontPadding = false
            isSingleLine = true
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.MARQUEE
            marqueeRepeatLimit = -1
            isSelected = true
            setTextColor(Color.WHITE)
        }
        val translationView = TextView(context).apply {
            includeFontPadding = false
            isSingleLine = true
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(Color.WHITE)
            visibility = View.GONE
        }
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            addView(lineView, LinearLayout.LayoutParams(-1, -2))
            addView(
                translationView,
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(1) },
            )
        }

        fun setLine(line: OverlayLyricLine?) {
            lineView.text = line?.text ?: ""
            lineView.isSelected = true
            val translation = line?.translation
            if (!style.hideTranslation && !translation.isNullOrBlank()) {
                translationView.text = translation
                translationView.visibility = View.VISIBLE
            } else {
                translationView.visibility = View.GONE
            }
        }

        fun applyStyle() {
            lineView.setTextSize(TypedValue.COMPLEX_UNIT_SP, style.fontSizeSp)
            lineView.setTextColor(style.color)
            lineView.gravity =
                if (style.leftAlign) Gravity.START or Gravity.CENTER_VERTICAL else Gravity.CENTER
            root.gravity = if (style.leftAlign) Gravity.START else Gravity.CENTER_HORIZONTAL

            translationView.setTextSize(TypedValue.COMPLEX_UNIT_SP, style.fontSizeSp * 0.82f)
            translationView.setTextColor(withAlpha(style.color, 0.78f))
            translationView.gravity = if (style.leftAlign) Gravity.START else Gravity.CENTER
        }
    }

    private val windowManager =
        context.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    private val rowA = LyricRow()
    private val rowB = LyricRow()
    /** 当前显示在舞台中的行 */
    private var currentRow = rowA
    /** 停在舞台下方、预备滑入的下一行 */
    private var incomingRow = rowB

    /** 裁剪视窗：高度等于一行，超出边界的滑入/滑出被裁掉，形成滚动字幕效果 */
    private val stage = FrameLayout(context).apply {
        clipChildren = true
        clipToPadding = true
        addView(rowA.root, FrameLayout.LayoutParams(-1, -2))
        addView(rowB.root, FrameLayout.LayoutParams(-1, -2))
    }

    private val nextView = TextView(context).apply {
        includeFontPadding = false
        isSingleLine = true
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        setTextColor(Color.WHITE)
    }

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
        addView(stage, LinearLayout.LayoutParams(-1, -2))
        addView(
            nextView,
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(3) },
        )
        nextView.visibility = View.GONE
    }

    private var lp: WindowManager.LayoutParams? = null
    private var attached = false
    private var style = Style()
    private var lines: List<OverlayLyricLine> = emptyList()
    private var currentIndex = -1

    init {
        applyStyle()
    }

    fun setStyle(style: Style) {
        val animChanged = this.style.scrollAnim != style.scrollAnim
        val changedWidth = this.style.widthDp != style.widthDp ||
            this.style.xPercent != style.xPercent ||
            this.style.yPx != style.yPx
        this.style = style
        applyStyle()
        // 动画模式切换时重置舞台，避免两种效果状态串位
        if (attached && animChanged) render(force = true)
        if (attached && changedWidth) updateLayoutParams()
    }

    private fun applyStyle() {
        (container.background as? GradientDrawable)?.setColor(
            withAlpha(0xFF000000.toInt(), style.backgroundAlpha.coerceIn(0, 255) / 255f)
        )
        rowA.applyStyle()
        rowB.applyStyle()
        nextView.setTextSize(TypedValue.COMPLEX_UNIT_SP, style.fontSizeSp * 0.86f)
        nextView.setTextColor(withAlpha(style.color, 0.5f))
        nextView.gravity = if (style.leftAlign) Gravity.START else Gravity.CENTER
        container.gravity = if (style.leftAlign) Gravity.START else Gravity.CENTER_HORIZONTAL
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

    /** 舞台高度（= 一行歌词的像素高度），用于计算滚动位移 */
    private fun stageHeight(): Int {
        val h = stage.height
        if (h > 0) return h
        val factor = if (style.hideTranslation) 1.3f else 1.9f
        return (style.fontSizeSp * context.resources.displayMetrics.scaledDensity * factor)
            .toInt().coerceAtLeast(dp(20))
    }

    private fun cancelAnimations() {
        container.animate().cancel()
        currentRow.root.animate().cancel()
        incomingRow.root.animate().cancel()
        container.alpha = 1f
    }

    private fun render(force: Boolean) {
        if (!attached) return
        val line = lines.getOrNull(currentIndex)
        if (line == null) {
            container.visibility = View.INVISIBLE
            return
        }
        container.visibility = View.VISIBLE
        cancelAnimations()

        if (force) {
            val h = stageHeight()
            // 强制归位：当前行永远在舞台内、下一行永远在舞台外并隐藏，
            // 杜绝首帧两行同时可见造成的「重影」。
            currentRow.root.apply { translationY = 0f; alpha = 1f; visibility = View.VISIBLE }
            incomingRow.root.apply { translationY = h.toFloat(); alpha = 1f; visibility = View.GONE }
            currentRow.setLine(line)
            incomingRow.setLine(lines.getOrNull(currentIndex + 1))
            updateNextHint()
            return
        }

        if (!style.scrollAnim) {
            // 效果一（原样淡入淡出）：只用一行显示，下一行彻底隐藏，
            // 换句时整窗淡出→换字→淡入。两行不同时可见，从根本上消除重影。
            incomingRow.root.visibility = View.GONE
            container.animate().alpha(0f).setDuration(90).withEndAction {
                currentRow.root.apply { translationY = 0f; alpha = 1f; visibility = View.VISIBLE }
                currentRow.setLine(line)
                updateNextHint()
                container.animate().alpha(1f).setDuration(140).start()
            }.start()
            return
        }

        // [nbx v54] 效果二：整行垂直滚动
        // 上一轮渲染后 currentRow 显示的是上一句、incomingRow 预备的正是新句，
        // 因此这里让两行同步上移一个行高即可实现「旧句上滑消失、新句滑入当前位置」。
        val h = stageHeight()
        currentRow.root.apply { translationY = 0f; alpha = 1f; visibility = View.VISIBLE }
        incomingRow.root.apply { translationY = h.toFloat(); alpha = 1f; visibility = View.VISIBLE }
        incomingRow.setLine(line)

        val duration = 320L
        val interpolator = LinearInterpolator()
        currentRow.root.animate()
            .translationY(-h.toFloat())
            .alpha(0f)
            .setDuration(duration)
            .setInterpolator(interpolator)
            .start()
        incomingRow.root.animate()
            .translationY(0f)
            .setDuration(duration)
            .setInterpolator(interpolator)
            .withEndAction {
                // 角色交换：滑入的行成为当前行，滑出的行回到下方预备再下一句
                val outgoing = currentRow
                currentRow = incomingRow
                incomingRow = outgoing
                currentRow.root.apply { translationY = 0f; alpha = 1f; visibility = View.VISIBLE }
                incomingRow.root.apply {
                    translationY = stageHeight().toFloat()
                    alpha = 1f
                    // 预备行隐藏，避免残影；滚动模式下滑入时再显示
                    visibility = View.GONE
                }
                incomingRow.setLine(lines.getOrNull(currentIndex + 2))
                updateNextHint()
            }
            .start()
    }

    /** 底部半透明小字：预览当前句的下一句 */
    private fun updateNextHint() {
        val next = lines.getOrNull(currentIndex + 1)
        if (style.showNextLine && next != null) {
            nextView.text = next.text
            nextView.visibility = View.VISIBLE
        } else {
            nextView.visibility = View.GONE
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
