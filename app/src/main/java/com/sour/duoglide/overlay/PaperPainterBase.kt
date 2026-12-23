package com.sour.duoglide.overlay

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import com.sour.duoglide.core.layout.ConsoleLayout

/**
 * 纸感控件绘制的公共基类（全部控制 / 通知 / 录屏弹层共用）。
 * 与 ControlPanelPainter 保持同一套配色、描边、硬边偏移阴影与字体约定。
 */
open class PaperPainterBase {

    protected val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    protected val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    protected val thumbStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }
    protected val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val measurePaint = Paint(Paint.ANTI_ALIAS_FLAG)

    protected val tfSans: Typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    protected val tfSansBold: Typeface = Typeface.create("sans-serif", Typeface.BOLD)
    protected val tfSerifBold: Typeface = Typeface.create("serif", Typeface.BOLD)
    protected val tfMono: Typeface = Typeface.create("monospace", Typeface.NORMAL)
    protected val tfMonoBold: Typeface = Typeface.create("monospace", Typeface.BOLD)

    protected fun typefaceFor(font: Int): Typeface = when (font) {
        ConsoleLayout.FONT_SANS_BOLD -> tfSansBold
        ConsoleLayout.FONT_SERIF_BOLD -> tfSerifBold
        ConsoleLayout.FONT_MONO -> tfMono
        ConsoleLayout.FONT_MONO_BOLD -> tfMonoBold
        else -> tfSans
    }

    fun measure(str: String, size: Float, font: Int): Float {
        measurePaint.textSize = size
        measurePaint.typeface = typefaceFor(font)
        return measurePaint.measureText(str)
    }

    protected fun setText(size: Float, color: Int, typeface: Typeface, align: Paint.Align, letterSpacing: Float = 0f) {
        text.textSize = size
        text.color = color
        text.typeface = typeface
        text.textAlign = align
        text.letterSpacing = letterSpacing
    }

    protected fun setTextFont(size: Float, color: Int, font: Int, align: Paint.Align, letterSpacing: Float = 0f) {
        setText(size, color, typefaceFor(font), align, letterSpacing)
    }

    protected fun textWidth(str: String): Float = text.measureText(str)

    protected fun lerpColor(a: Int, b: Int, t: Float): Int {
        if (t <= 0f) return a
        if (t >= 1f) return b
        val inv = 1f - t
        val r = (Color.red(a) * inv + Color.red(b) * t + 0.5f).toInt()
        val g = (Color.green(a) * inv + Color.green(b) * t + 0.5f).toInt()
        val bl = (Color.blue(a) * inv + Color.blue(b) * t + 0.5f).toInt()
        return Color.argb(255, r, g, bl)
    }

    /** 纸面卡片：硬边偏移阴影 + 填充 + 2px 墨线描边。 */
    protected fun drawCard(
        c: Canvas,
        l: Float,
        t: Float,
        r: Float,
        b: Float,
        radius: Float,
        shadow: Float,
        bg: Int = COLOR_PAPER_2,
        pressed: Boolean = false,
        dx: Float = 0f,
        dy: Float = 0f,
    ) {
        val sh = if (pressed) 1f else shadow
        val ox = if (pressed) 2f else 0f
        val oy = if (pressed) 2f else 0f
        val nl = l + ox + dx
        val nt = t + oy + dy
        val nr = r + ox + dx
        val nb = b + oy + dy
        fill.color = COLOR_INK
        fill.alpha = 219
        c.drawRoundRect(nl + sh, nt + sh, nr + sh, nb + sh, radius, radius, fill)
        fill.alpha = 255
        fill.color = bg
        c.drawRoundRect(nl, nt, nr, nb, radius, radius, fill)
        stroke.color = COLOR_INK
        c.drawRoundRect(nl + 1f, nt + 1f, nr - 1f, nb - 1f, radius, radius, stroke)
    }

    /** 矩形按钮（ghost / primary / small / disabled）。 */
    protected fun drawButton(
        c: Canvas,
        l: Float,
        t: Float,
        r: Float,
        b: Float,
        label: String?,
        icon: Int = -1,
        iconSize: Float = 34f,
        fontSize: Float = 29f,
        primary: Boolean = false,
        small: Boolean = false,
        pressed: Boolean = false,
        enabled: Boolean = true,
        padH: Float = 24f,
        shadow: Float = if (small) 2f else 3f,
        radius: Float = if (small) 6f else 8f,
        font: Int = ConsoleLayout.FONT_SANS_BOLD,
        iconRotate180: Boolean = false,
        labelAlignLeft: Boolean = false,
        labelLeftX: Float = 0f,
    ) {
        val alpha = if (enabled) 255 else 89
        val sh = if (pressed) 1f else shadow
        val ox = if (pressed) 2f else 0f
        val oy = if (pressed) 2f else 0f
        val nl = l + ox
        val nt = t + oy
        val nr = r + ox
        val nb = b + oy

        fill.color = COLOR_INK
        fill.alpha = (219 * alpha / 255)
        c.drawRoundRect(nl + sh, nt + sh, nr + sh, nb + sh, radius, radius, fill)
        fill.alpha = alpha
        fill.color = if (primary) COLOR_ACCENT else COLOR_PAPER_2
        c.drawRoundRect(nl, nt, nr, nb, radius, radius, fill)
        fill.alpha = 255
        stroke.color = COLOR_INK
        stroke.alpha = alpha
        c.drawRoundRect(nl + 1f, nt + 1f, nr - 1f, nb - 1f, radius, radius, stroke)
        stroke.alpha = 255

        val fg = if (primary) COLOR_ACCENT_INK else COLOR_INK
        val fgA = if (enabled) fg else (fg and 0x00FFFFFF or (89 shl 24))
        val cy = (nt + nb) / 2f
        if (labelAlignLeft) {
            setTextFont(fontSize, fgA, font, Paint.Align.LEFT)
            c.drawText(label ?: "", labelLeftX + ox, cy + fontSize * 0.35f, text)
        } else {
            setTextFont(fontSize, fgA, font, Paint.Align.LEFT)
            val tw = if (label != null) text.measureText(label) else 0f
            val contentW = (if (icon != -1) iconSize + (if (label != null) 14f else 0f) else 0f) + tw
            var x = (nl + nr) / 2f - contentW / 2f
            if (icon != -1) {
                if (iconRotate180) {
                    c.save()
                    c.rotate(180f, x + iconSize / 2f, cy)
                    Icons.draw(c, icon, x + iconSize / 2f, cy, iconSize, fgA)
                    c.restore()
                } else {
                    Icons.draw(c, icon, x + iconSize / 2f, cy, iconSize, fgA)
                }
                x += iconSize + if (label != null) 14f else 0f
            }
            if (label != null) {
                setTextFont(fontSize, fgA, font, Paint.Align.LEFT)
                c.drawText(label, x, cy + fontSize * 0.35f, text)
            }
        }
    }

    /** 92×92 图标按钮（关闭 / 头部）。 */
    protected fun drawIconButton(c: Canvas, l: Float, t: Float, size: Float, icon: Int, iconSize: Float, pressed: Boolean) {
        drawButton(
            c, l, t, l + size, t + size, null,
            icon = icon, iconSize = iconSize, primary = false, small = false,
            pressed = pressed, padH = 0f, shadow = 3f, radius = 8f,
        )
    }

    /** 分段控件（容器 + 按钮数组）；activeValue 匹配选中，pressedIndex/-1 表示按下。 */
    protected fun drawSegmented(
        c: Canvas,
        buttons: List<ConsoleLayout.SegButton>,
        activeValue: Int,
        pressedIndex: Int,
        fontSize: Float = 25f,
    ) {
        if (buttons.isEmpty()) return
        val first = buttons[0]
        val last = buttons[buttons.size - 1]
        val cl = first.rect.l - 6f
        val ct = first.rect.t - 6f
        val cr = last.rect.r + 6f
        val cb = first.rect.b + 6f
        fill.color = COLOR_PAPER
        c.drawRoundRect(cl, ct, cr, cb, 6f, 6f, fill)
        stroke.color = COLOR_INK
        c.drawRoundRect(cl + 1f, ct + 1f, cr - 1f, cb - 1f, 6f, 6f, stroke)
        for (i in buttons.indices) {
            val b = buttons[i]
            val active = b.value == activeValue
            val pressed = pressedIndex == i
            val r = b.rect
            val ox = if (pressed) 1f else 0f
            val oy = if (pressed) 1f else 0f
            if (active) {
                fill.color = COLOR_INK
                c.drawRoundRect(r.l + ox, r.t + oy, r.r + ox, r.b + oy, 4f, 4f, fill)
            } else if (pressed) {
                fill.color = COLOR_ACCENT_SOFT
                c.drawRoundRect(r.l, r.t, r.r, r.b, 4f, 4f, fill)
            }
            setTextFont(fontSize, if (active) COLOR_PAPER_2 else COLOR_INK_2, ConsoleLayout.FONT_SANS_BOLD, Paint.Align.CENTER)
            c.drawText(b.label, (r.l + r.r) / 2f + ox, (r.t + r.b) / 2f + fontSize * 0.36f + oy, text)
        }
    }

    /** 开关（100×56）。 */
    protected fun drawSwitch(c: Canvas, l: Float, t: Float, on: Boolean) {
        val r = l + 100f
        val b = t + 56f
        fill.color = if (on) COLOR_ACCENT else COLOR_PAPER
        c.drawRoundRect(l, t, r, b, 6f, 6f, fill)
        stroke.color = COLOR_INK
        c.drawRoundRect(l + 1f, t + 1f, r - 1f, b - 1f, 6f, 6f, stroke)
        if (on) {
            fill.color = COLOR_PAPER_2
            c.drawRoundRect(l + 4f + 44f, t + 4f, l + 4f + 44f + 40f, t + 44f, 4f, 4f, fill)
            stroke.strokeWidth = 2f
            stroke.color = COLOR_INK
            c.drawRoundRect(l + 4f + 44f + 1f, t + 4f + 1f, l + 4f + 44f + 39f, t + 44f - 1f, 4f, 4f, stroke)
        } else {
            fill.color = COLOR_INK
            c.drawRoundRect(l + 8f, t + 8f, l + 8f + 40f, t + 48f, 4f, 4f, fill)
        }
    }

    /** 滑杆轨道（高 12，圆角 2，2px 墨线描边 + 朱红填充）。 */
    protected fun drawSliderTrack(c: Canvas, tl: Float, tr: Float, cy: Float, ratio: Float) {
        val rr = ratio.coerceIn(0f, 1f)
        fill.color = COLOR_PAPER
        c.drawRoundRect(tl, cy - 6f, tr, cy + 6f, 2f, 2f, fill)
        if (rr > 0.002f) {
            fill.color = COLOR_ACCENT
            c.drawRoundRect(tl + 2f, cy - 4f, tl + 2f + (tr - tl - 4f) * rr, cy + 4f, 1.5f, 1.5f, fill)
        }
        stroke.color = COLOR_INK
        c.drawRoundRect(tl + 1f, cy - 5f, tr - 1f, cy + 5f, 2f, 2f, stroke)
    }

    /** 滑杆拇指（34×34，可放大；阴影 + 朱红 + 3px 墨线）。 */
    protected fun drawSliderThumb(c: Canvas, cx: Float, cy: Float, scale: Float) {
        val half = 17f * scale
        fill.color = COLOR_INK
        fill.alpha = 128
        c.drawRoundRect(cx - half + 2f, cy - half + 2f, cx + half + 2f, cy + half + 2f, 5f, 5f, fill)
        fill.alpha = 255
        fill.color = COLOR_ACCENT
        c.drawRoundRect(cx - half, cy - half, cx + half, cy + half, 5f, 5f, fill)
        thumbStroke.color = COLOR_INK
        c.drawRoundRect(cx - half + 1.5f, cy - half + 1.5f, cx + half - 1.5f, cy + half - 1.5f, 4f, 4f, thumbStroke)
    }

    protected fun drawRuleLine(c: Canvas, l: Float, r: Float, y: Float) {
        stroke.color = COLOR_RULE
        stroke.strokeWidth = 1f
        c.drawLine(l, y, r, y, stroke)
        stroke.strokeWidth = 2f
    }

    companion object {
        val COLOR_INK = 0xFF1D1B17.toInt()
        val COLOR_INK_2 = 0xFF4E4738.toInt()
        val COLOR_INK_3 = 0xFF6B6252.toInt()
        val COLOR_PAPER = 0xFFF4EDDD.toInt()
        val COLOR_PAPER_2 = 0xFFFBF6EA.toInt()
        val COLOR_ACCENT = 0xFFD1442B.toInt()
        val COLOR_ACCENT_INK = 0xFFFFF9ED.toInt()
        val COLOR_ACCENT_SOFT = 0x1AD1442B
        val COLOR_RULE = 0x291D1B17
    }
}
