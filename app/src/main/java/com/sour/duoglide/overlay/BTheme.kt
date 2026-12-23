package com.sour.duoglide.overlay

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface

/**
 * 方向 B · TITANIUM INSTRUMENT 设计令牌与绘制原语。
 *
 * 与 `原型/新方向候选/B-Titanium.html` 及 `DuoGlide-设置与引导.html` 的 CSS 令牌一一对应：
 * 暖银阳极氧化铝 + 炭黑 OLED 仪表 + 信号橙 #FF4B1F / #E23E14。
 *
 * 全部绘制在主线程 onDraw 中完成；BitmapShader / 渐变 Paint 在类初始化时一次性创建，onDraw 零分配。
 */
object BTheme {

    // ---------- 设计令牌（与 HTML :root 一致） ----------
    const val INK = 0xFF1C1C19.toInt()
    const val INK_2 = 0xFF615E56.toInt()
    const val INK_3 = 0xFF928D82.toInt()

    const val PAPER = 0xFFFCFBF8.toInt()
    const val PAPER_2 = 0xFFF1EFE9.toInt()
    const val SURFACE_3 = 0xFFE2DED4.toInt()
    const val SLOT = 0xFFDCD8CD.toInt()

    const val DARK = 0xFF22221E.toInt()
    const val DARK_2 = 0xFF2C2C27.toInt()
    const val DARK_LINE = 0xFF3A3933.toInt()
    const val IVORY = 0xFFF2EFE6.toInt()
    const val IVORY_2 = 0xFFB7B2A6.toInt()

    const val ACCENT = 0xFFFF4B1F.toInt()
    const val ACCENT_2 = 0xFFFF7A4D.toInt()
    const val ACCENT_DEEP = 0xFFE23E14.toInt()
    const val ACCENT_DEEP_2 = 0xFFBE300B.toInt()
    const val ACCENT_INK = 0xFFFFF9F2.toInt()

    const val GREEN = 0xFF2F9A64.toInt()
    const val GREEN_2 = 0xFF4FD08A.toInt()
    const val RED = 0xFFE23A2E.toInt()

    // 线条（对应 rgba(28,28,26, .13/.26/.08)）
    const val LINE = 0x211C1C1A
    const val LINE_STRONG = 0x421C1C1A
    const val LINE_SOFT = 0x141C1C1A
    const val LINE_DARK = 0x3A3933

    // ---------- 字体 ----------
    val tfSans: Typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    val tfSansBold: Typeface = Typeface.create("sans-serif", Typeface.BOLD)
    val tfMono: Typeface = Typeface.create("monospace", Typeface.NORMAL)
    val tfMonoBold: Typeface = Typeface.create("monospace", Typeface.BOLD)

    // ---------- 共享画笔（仅主线程绘制使用） ----------
    val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val measurePaint = Paint(Paint.ANTI_ALIAS_FLAG)

    // ---------- 背景图案（拉丝 / 噪点 / 螺钉） ----------
    private val lightBgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val darkBgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val noisePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val screwLight: Bitmap
    private val screwDark: Bitmap
    private val tmpDst = RectF()
    private val clipPath = android.graphics.Path()
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = RadialGradient(
            0.93f, 0.07f, 0.95f,
            intArrayOf(0x38FF4B1F, 0x14FF4B1F, 0x00FF4B1F),
            floatArrayOf(0f, 0.46f, 1f),
            Shader.TileMode.CLAMP,
        )
    }

    // 全屏页面主背景（竖向渐变 + 横向拉丝 + 噪点）
    private val lightGradientPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(0f, 0f, 0f, 960f, 0xFFF0EEE8.toInt(), 0xFFE5E2D9.toInt(), Shader.TileMode.CLAMP)
    }
    private val darkGradientPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(
            0f, 0f, 0f, 88f,
            intArrayOf(0xFF282823.toInt(), 0xFF1D1D1A.toInt(), 0xFF171714.toInt()),
            floatArrayOf(0f, 0.56f, 1f),
            Shader.TileMode.CLAMP,
        )
    }
    private val darkCardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(0f, 0f, 0f, 200f, 0xFF2A2A24.toInt(), 0xFF1D1D19.toInt(), Shader.TileMode.CLAMP)
    }

    init {
        // 横向拉丝：透明 3px + 白 1px（light）
        val light = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
        val lc = Canvas(light)
        lc.drawColor(Color.TRANSPARENT)
        fill.color = Color.argb(34, 255, 255, 255)
        lc.drawRect(0f, 3f, 4f, 4f, fill)
        lightBgPaint.shader = BitmapShader(light, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)

        // 竖向拉丝：透明 2px + 白 1px 极低 alpha（dark）
        val dark = Bitmap.createBitmap(3, 3, Bitmap.Config.ARGB_8888)
        val dc = Canvas(dark)
        dc.drawColor(Color.TRANSPARENT)
        fill.color = Color.argb(8, 255, 255, 255)
        dc.drawRect(0f, 0f, 1f, 3f, fill)
        darkBgPaint.shader = BitmapShader(dark, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)

        // 噪点：64×64 灰度噪点，低透明度叠加
        val noise = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        val np = IntArray(64 * 64)
        var seed = 0x5DEECE66DL
        for (i in np.indices) {
            seed = seed * 6364136223846793005L + 1442695040888963407L
            val v = ((seed ushr 33) and 0xFF).toInt()
            val g = if ((v and 1) == 0) 255 else 0
            np[i] = Color.argb(8 + (v and 7), g, g, g)
        }
        noise.setPixels(np, 0, 64, 0, 0, 64, 64)
        noisePaint.shader = BitmapShader(noise, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        noisePaint.alpha = 255

        screwLight = makeScrew(false)
        screwDark = makeScrew(true)
    }

    private fun makeScrew(dark: Boolean): Bitmap {
        val size = 18
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val cx = size / 2f
        val cy = size / 2f
        if (dark) {
            fill.color = 0xFF151410.toInt(); c.drawCircle(cx + 0.6f, cy + 0.8f, 4.6f, fill)
            fill.color = 0xFF5C594C.toInt(); c.drawCircle(cx - 0.4f, cy - 0.4f, 3.3f, fill)
            fill.color = 0xFF3D3B33.toInt(); c.drawCircle(cx + 0.5f, cy + 0.5f, 2.0f, fill)
        } else {
            fill.color = 0x33FFFFFF; c.drawCircle(cx, cy - 0.6f, 5.2f, fill)
            fill.color = 0xFFB8B2A4.toInt(); c.drawCircle(cx + 0.5f, cy + 0.6f, 4.0f, fill)
            fill.color = 0xFFDAD5C8.toInt(); c.drawCircle(cx - 0.5f, cy - 0.5f, 3.0f, fill)
        }
        return bmp
    }

    // ---------- 工具方法 ----------

    fun alpha(color: Int, a: Float): Int {
        val al = (Color.alpha(color) * a.coerceIn(0f, 1f)).toInt().coerceIn(0, 255)
        return (color and 0x00FFFFFF) or (al shl 24)
    }

    fun lerp(a: Int, b: Int, t: Float): Int {
        if (t <= 0f) return a
        if (t >= 1f) return b
        val inv = 1f - t
        return Color.argb(
            255,
            (Color.red(a) * inv + Color.red(b) * t + 0.5f).toInt(),
            (Color.green(a) * inv + Color.green(b) * t + 0.5f).toInt(),
            (Color.blue(a) * inv + Color.blue(b) * t + 0.5f).toInt(),
        )
    }

    fun measure(str: String, size: Float, tf: Typeface, letterSpacing: Float = 0f): Float {
        measurePaint.textSize = size
        measurePaint.typeface = tf
        measurePaint.letterSpacing = letterSpacing
        return measurePaint.measureText(str)
    }

    fun setFill(color: Int, a: Float = 1f) {
        fill.color = color
        fill.alpha = (Color.alpha(color) * a.coerceIn(0f, 1f)).toInt().coerceIn(0, 255)
    }

    fun setStroke(color: Int, w: Float = 2f, a: Float = 1f) {
        stroke.color = color
        stroke.strokeWidth = w
        stroke.alpha = (Color.alpha(color) * a.coerceIn(0f, 1f)).toInt().coerceIn(0, 255)
    }

    fun setText(size: Float, color: Int, tf: Typeface, align: Paint.Align, letterSpacing: Float = 0f, a: Float = 1f) {
        textPaint.textSize = size
        textPaint.color = color
        textPaint.typeface = tf
        textPaint.textAlign = align
        textPaint.letterSpacing = letterSpacing
        textPaint.alpha = (Color.alpha(color) * a.coerceIn(0f, 1f)).toInt().coerceIn(0, 255)
    }

    fun drawText(c: Canvas, str: String, x: Float, baseline: Float, size: Float, color: Int, tf: Typeface, align: Paint.Align = Paint.Align.LEFT, letterSpacing: Float = 0f, a: Float = 1f) {
        setText(size, color, tf, align, letterSpacing, a)
        c.drawText(str, x, baseline, textPaint)
    }

    /** 浅色钛银面板底：竖向渐变 + 横向拉丝 + 轻噪点。 */
    fun drawLightSurface(c: Canvas, l: Float, t: Float, r: Float, b: Float) {
        c.save()
        c.clipRect(l, t, r, b)
        c.drawRect(l, t, r, b, lightGradientPaint)
        c.drawRect(l, t, r, b, lightBgPaint)
        noisePaint.alpha = 46
        c.drawRect(l, t, r, b, noisePaint)
        noisePaint.alpha = 255
        c.restore()
    }

    /** 深色碳黑面板底（topbar / HUD / 读取面板）：竖向拉丝 + 噪点（零分配）。 */
    fun drawDarkSurface(c: Canvas, l: Float, t: Float, r: Float, b: Float, gradient: Boolean = true) {
        c.save()
        c.clipRect(l, t, r, b)
        if (gradient) {
            setFill(0xFF22221E.toInt())
            c.drawRect(l, t, r, b, fill)
            setFill(0xFF2A2A24.toInt(), 0.85f)
            c.drawRect(l, t, r, t + (b - t) * 0.46f, fill)
        } else {
            c.drawRect(l, t, r, b, darkGradientPaint)
        }
        c.drawRect(l, t, r, b, darkBgPaint)
        noisePaint.alpha = 38
        c.drawRect(l, t, r, b, noisePaint)
        noisePaint.alpha = 255
        c.restore()
    }

    /** 炭黑面板 + 内嵌 3px 描边 + 圆角裁切（HUD / 内存读数 / 引导侧栏等；零分配）。 */
    fun drawDarkCard(c: Canvas, l: Float, t: Float, r: Float, b: Float, radius: Float, glow: Boolean = true) {
        clipPath.reset()
        clipPath.addRoundRect(l, t, r, b, radius, radius, android.graphics.Path.Direction.CW)
        c.save()
        c.clipPath(clipPath)
        drawDarkSurface(c, l, t, r, b, gradient = true)
        if (glow && r > l && b > t) {
            c.save()
            c.translate(l, t)
            c.scale(r - l, b - t)
            c.drawRect(0f, 0f, 1f, 1f, glowPaint)
            c.restore()
        }
        c.restore()
        setStroke(0xFF0E0E0C.toInt(), 2f)
        c.drawRoundRect(l + 1f, t + 1f, r - 1f, b - 1f, radius, radius, stroke)
        setStroke(0xFF181815.toInt(), 5f)
        c.drawRoundRect(l + 4.5f, t + 4.5f, r - 4.5f, b - 4.5f, (radius - 3f).coerceAtLeast(1f), (radius - 3f).coerceAtLeast(1f), stroke)
        setStroke(0x18FFFFFF, 1f)
        c.drawLine(l + radius, t + 2.5f, r - radius, t + 2.5f, stroke)
    }

    /** 四角螺钉（light = 浅色面板上的金属螺钉，dark = 深色面板）。 */
    fun drawCornerScrews(c: Canvas, l: Float, t: Float, r: Float, b: Float, inset: Float = 15f, dark: Boolean = true, size: Float = 16f) {
        val bmp = if (dark) screwDark else screwLight
        val half = size / 2f
        tmpDst.set(l + inset - half, t + inset - half, l + inset + half, t + inset + half); c.drawBitmap(bmp, null, tmpDst, null)
        tmpDst.set(r - inset - half, t + inset - half, r - inset + half, t + inset + half); c.drawBitmap(bmp, null, tmpDst, null)
        tmpDst.set(l + inset - half, b - inset - half, l + inset + half, b - inset + half); c.drawBitmap(bmp, null, tmpDst, null)
        tmpDst.set(r - inset - half, b - inset - half, r - inset + half, b - inset + half); c.drawBitmap(bmp, null, tmpDst, null)
    }

    /** 浅色卡片：顶部高光边 + 竖向浅渐变（两层叠加以低 alpha 提亮）+ 边线 + 底部硬边 + 柔和投影。 */
    fun drawLightCard(c: Canvas, l: Float, t: Float, r: Float, b: Float, radius: Float = 12f, border: Int = LINE_STRONG, bottomShadow: Float = 3f, softShadow: Boolean = true, pressed: Boolean = false, dx: Float = 0f, dy: Float = 0f) {
        val ox = if (pressed) 2f else 0f
        val oy = if (pressed) 2f else 0f
        val nl = l + ox + dx
        val nt = t + oy + dy
        val nr = r + ox + dx
        val nb = b + oy + dy
        val sh = if (pressed) 1f else bottomShadow
        if (softShadow && !pressed) {
            setFill(INK, 0.05f)
            c.drawRoundRect(nl + 1f, nt + 5f, nr + 1f, nb + 8f, radius + 2f, radius + 2f, fill)
        }
        setFill(INK, 0.14f)
        c.drawRoundRect(nl + 1f, nt + sh + 1f, nr + 1f, nb + sh + 1f, radius, radius, fill)
        // 卡面：上半提亮 + 底色
        setFill(0xFFFCFBF8.toInt())
        c.drawRoundRect(nl, nt, nr, nb, radius, radius, fill)
        setFill(0xFFF2F0EA.toInt(), 0.6f)
        c.drawRoundRect(nl + 1f, nt + (nb - nt) * 0.45f, nr - 1f, nb - 1f, (radius - 1f).coerceAtLeast(0.5f), (radius - 1f).coerceAtLeast(0.5f), fill)
        // 顶部 1px 高光
        setStroke(0xE6FFFFFF.toInt(), 1.2f, 0.9f)
        c.drawLine(nl + radius, nt + 1.4f, nr - radius, nt + 1.4f, stroke)
        setStroke(border, 1.5f)
        c.drawRoundRect(nl + 1f, nt + 1f, nr - 1f, nb - 1f, radius - 1f, radius - 1f, stroke)
    }

    /** 深色键帽：高光 + 顶部渐变 + 橙色或深色外沿 + 底部 3px 硬边。 */
    fun drawDarkKey(c: Canvas, l: Float, t: Float, r: Float, b: Float, radius: Float = 10f, primary: Boolean = true, pressed: Boolean = false, dx: Float = 0f, dy: Float = 0f, disabled: Boolean = false) {
        val ox = if (pressed) 0f else 0f
        val oy = if (pressed) 2f else 0f
        val nl = l + dx
        val nt = t + dy + oy
        val nr = r + dx
        val nb = b + dy + oy
        val sh = if (pressed) 1f else 3f
        if (primary) {
            if (!pressed) {
                setFill(0x24FF4B1F, 1f)
                c.drawRoundRect(nl - 1f, nt + 6f, nr + 1f, nb + 10f, radius + 2f, radius + 2f, fill)
            }
            setFill(0xFFA92D09.toInt())
            c.drawRoundRect(nl, nt + sh, nr, nb + sh, radius, radius, fill)
            setFill(if (disabled) 0xFF8E8A80.toInt() else 0xFFEB4418.toInt())
            c.drawRoundRect(nl, nt, nr, nb, radius, radius, fill)
            setFill(0x3DFFFFFF, 1f)
            c.drawRoundRect(nl + 1.5f, nt + 1.5f, nr - 1.5f, nt + (nb - nt) * 0.5f, radius - 1f, radius - 1f, fill)
            setStroke(0xFFC9380F.toInt(), 1.5f, 0.9f)
            c.drawRoundRect(nl + 1f, nt + 1f, nr - 1f, nb - 1f, radius - 1f, radius - 1f, stroke)
        } else {
            setFill(0xFF0D0D0B.toInt(), 0.9f)
            c.drawRoundRect(nl, nt + sh, nr, nb + sh, radius, radius, fill)
            setFill(0xFF2A2A25.toInt())
            c.drawRoundRect(nl, nt, nr, nb, radius, radius, fill)
            setFill(0x1FFFFFFF, 1f)
            c.drawRoundRect(nl + 1.5f, nt + 1.5f, nr - 1.5f, nt + (nb - nt) * 0.45f, radius - 1f, radius - 1f, fill)
            setStroke(0xFF11110E.toInt(), 1.5f)
            c.drawRoundRect(nl + 1f, nt + 1f, nr - 1f, nb - 1f, radius - 1f, radius - 1f, stroke)
            setStroke(0x26FFFFFF, 1f)
            c.drawLine(nl + radius, nt + 2.4f, nr - radius, nt + 2.4f, stroke)
        }
    }

    /** 浅色实体键（ghost 按钮）：浅钛银渐变 + 边线 + 3px 底边 + 顶高光。 */
    fun drawLightKey(c: Canvas, l: Float, t: Float, r: Float, b: Float, radius: Float = 10f, pressed: Boolean = false, dx: Float = 0f, dy: Float = 0f, disabled: Boolean = false, strong: Boolean = true) {
        val oy = if (pressed) 2f else 0f
        val nl = l + dx
        val nt = t + dy + oy
        val nr = r + dx
        val nb = b + dy + oy
        val sh = if (pressed) 1f else 3f
        setFill(INK, if (disabled) 0.12f else 0.2f)
        c.drawRoundRect(nl + 1f, nt + sh + 1f, nr + 1f, nb + sh + 1f, radius, radius, fill)
        setFill(if (strong) 0xFFECEAE3.toInt() else 0xFFF5F3EE.toInt(), if (disabled) 0.55f else 1f)
        c.drawRoundRect(nl, nt, nr, nb, radius, radius, fill)
        if (!disabled) {
            setFill(0xCCFFFFFF.toInt(), 0.9f)
            c.drawRoundRect(nl + 1.5f, nt + 1.5f, nr - 1.5f, nt + (nb - nt) * 0.52f, radius - 1f, radius - 1f, fill)
        }
        setStroke(if (strong) 0x421C1C1A else LINE, 1.5f, if (disabled) 0.5f else 1f)
        c.drawRoundRect(nl + 1f, nt + 1f, nr - 1f, nb - 1f, radius - 1f, radius - 1f, stroke)
        setStroke(0xCCFFFFFF.toInt(), 1f, 0.7f)
        c.drawLine(nl + radius, nt + 2.2f, nr - radius, nt + 2.2f, stroke)
    }

    /** 通用按钮（B 风格），支持主按钮（橙）、次按钮（浅钛银）、深色按钮、禁用、图标、旋转图标 180。 */
    fun drawButton(
        c: Canvas,
        l: Float, t: Float, r: Float, b: Float,
        label: String?,
        icon: Int = -1,
        iconSize: Float = 22f,
        fontSize: Float = 22f,
        primary: Boolean = false,
        ghost: Boolean = false,
        dark: Boolean = false,
        pressed: Boolean = false,
        enabled: Boolean = true,
        radius: Float = 10f,
        iconRotate180: Boolean = false,
        padH: Float = 22f,
        gap: Float = 9f,
    ) {
        if (primary) {
            drawDarkKey(c, l, t, r, b, radius, primary = true, pressed = pressed, disabled = !enabled)
        } else if (dark) {
            drawDarkKey(c, l, t, r, b, radius, primary = false, pressed = pressed)
            if (!enabled) { setFill(INK, 0.35f); c.drawRoundRect(l, t, r, b, radius, radius, fill) }
        } else {
            drawLightKey(c, l, t, r, b, radius, pressed = pressed, disabled = !enabled, strong = !ghost)
        }
        val fg = when {
            !enabled -> alpha(INK, 0.35f)
            primary -> ACCENT_INK
            dark -> IVORY
            else -> INK
        }
        val cx = (l + r) / 2f
        val cy = (t + b) / 2f + (if (pressed) 2f else 0f)
        val tw = if (label != null) measure(label, fontSize, tfSansBold) else 0f
        val contentW = (if (icon != -1) iconSize + (if (label != null) gap else 0f) else 0f) + tw
        var x = cx - contentW / 2f
        if (icon != -1) {
            if (iconRotate180) {
                c.save()
                c.rotate(180f, x + iconSize / 2f, cy)
                Icons.draw(c, icon, x + iconSize / 2f, cy, iconSize, if (primary && icon == Icons.BACK) fg else fg)
                c.restore()
            } else {
                Icons.draw(c, icon, x + iconSize / 2f, cy, iconSize, if (primary && dark && label != null) ACCENT_INK else fg)
            }
            x += iconSize + if (label != null) gap else 0f
        }
        if (label != null) {
            setText(fontSize, fg, tfSansBold, Paint.Align.LEFT)
            c.drawText(label, x, cy + fontSize * 0.35f, textPaint)
        }
    }

    /** 小号深色图标按钮（topbar 关闭、弹层关闭等）。 */
    fun drawIconBtn(c: Canvas, l: Float, t: Float, size: Float, icon: Int, iconSize: Float, pressed: Boolean = false, primary: Boolean = false, dark: Boolean = true) {
        if (primary) drawDarkKey(c, l, t, l + size, t + size, size * 0.22f, primary = true, pressed = pressed)
        else if (dark) drawDarkKey(c, l, t, l + size, t + size, size * 0.22f, primary = false, pressed = pressed)
        else drawLightKey(c, l, t, l + size, t + size, size * 0.22f, pressed = pressed)
        val fg = if (dark || primary) IVORY else INK
        Icons.draw(c, icon, l + size / 2f, t + size / 2f + (if (pressed) 2f else 0f), iconSize, fg)
    }

    /** 分段控件。buttons 为 [label, value]，返回每个按钮的 Rect。 */
    fun drawSegmented(
        c: Canvas,
        buttons: List<Pair<String, Int>>,
        rects: List<RectF>,
        container: RectF,
        activeValue: Int,
        pressedIndex: Int = -1,
        fontSize: Float = 21f,
        small: Boolean = false,
        verticalCenterBaselines: Boolean = true,
    ) {
        val radius = if (small) 9f else 10f
        setFill(SLOT)
        c.drawRoundRect(container.left, container.top, container.right, container.bottom, radius, radius, fill)
        setStroke(0x331C1C1A, 1.5f)
        c.drawRoundRect(container.left + 0.75f, container.top + 0.75f, container.right - 0.75f, container.bottom - 0.75f, radius, radius, stroke)
        for (i in buttons.indices) {
            val r = rects.getOrNull(i) ?: continue
            val active = buttons[i].second == activeValue
            val pressed = i == pressedIndex
            val dy = if (pressed) 1f else 0f
            if (active) {
                setFill(0xFF0D0D0B.toInt(), 0.85f)
                c.drawRoundRect(r.left, r.top + 2f, r.right, r.bottom + 2f, 7f, 7f, fill)
                setFill(0xFF23231F.toInt())
                c.drawRoundRect(r.left, r.top + dy, r.right, r.bottom + dy, 7f, 7f, fill)
                setFill(0x24FFFFFF, 1f)
                c.drawRoundRect(r.left + 1f, r.top + dy + 1f, r.right - 1f, r.top + dy + (r.bottom - r.top) * 0.45f, 6f, 6f, fill)
                // 橙色 LED 底线
                setFill(ACCENT)
                c.drawRoundRect(r.left + (r.right - r.left) * 0.24f, r.bottom + dy - (if (small) 5f else 8f), r.right - (r.right - r.left) * 0.24f, r.bottom + dy - (if (small) 2f else 4f), 2f, 2f, fill)
            } else if (pressed) {
                setFill(0x1AFF4B1F)
                c.drawRoundRect(r.left, r.top, r.right, r.bottom, 7f, 7f, fill)
            }
            setText(
                fontSize,
                if (active) 0xFFF6F2E8.toInt() else INK_2,
                tfSansBold,
                Paint.Align.CENTER,
            )
            val cy = (r.top + r.bottom) / 2f + dy + fontSize * 0.35f
            c.drawText(buttons[i].first, (r.left + r.right) / 2f, cy, textPaint)
        }
    }

    /** 开关（B 款：圆角胶囊 + 滚花圆形滑块）。l,t 为开关本体左上角，默认 104×54（可缩放）。 */
    fun drawSwitch(c: Canvas, l: Float, t: Float, on: Boolean, w: Float = 104f, h: Float = 54f, onAnim: Float = if (on) 1f else 0f) {
        val radius = h / 2f
        val trackColor = lerp(SLOT, ACCENT, onAnim)
        setFill(trackColor)
        c.drawRoundRect(l, t, l + w, t + h, radius, radius, fill)
        if (onAnim < 0.5f) {
            setStroke(0x4D1C1C1A, 1.5f, 1f - onAnim * 2f)
        } else {
            setStroke(0xFFC9380F.toInt(), 1.5f, (onAnim - 0.5f) * 2f)
        }
        c.drawRoundRect(l + 0.75f, t + 0.75f, l + w - 0.75f, t + h - 0.75f, radius, radius, stroke)
        // 滑块
        val knob = h - 10f
        val travel = w - knob - 10f
        val kx = l + 5f + travel * onAnim
        val ky = t + 5f
        setFill(INK, 0.22f)
        c.drawCircle(kx + knob / 2f + 1f, ky + knob / 2f + 2f, knob / 2f, fill)
        setFill(0xFFFCFBF8.toInt())
        c.drawCircle(kx + knob / 2f, ky + knob / 2f, knob / 2f, fill)
        // 滚花：一圈细短线（简化为两圈内圆）
        setStroke(lerp(0x731C1C1A, 0xFFC9380F.toInt(), onAnim), 1.5f)
        c.drawCircle(kx + knob / 2f, ky + knob / 2f, knob / 2f - 1f, stroke)
        setStroke(0x401C1C1A, 1.2f)
        c.drawCircle(kx + knob / 2f, ky + knob / 2f, knob / 2f - 5f, stroke)
    }

    /** 滑杆轨道（B 款：10/12px 刻度轨道 + 橙色进度 + 滚花拇指）。 */
    fun drawSlider(c: Canvas, tl: Float, tr: Float, cy: Float, ratio: Float, thumbScale: Float = 1f, enabled: Boolean = true, trackH: Float = 12f) {
        val rr = ratio.coerceIn(0f, 1f)
        val a = if (enabled) 1f else 0.45f
        // 轨道底
        setFill(0xFFD6D2C7.toInt(), a)
        c.drawRoundRect(tl, cy - trackH / 2f, tr, cy + trackH / 2f, 4f, 4f, fill)
        // 刻度线（顶部）
        setFill(0x421C1C1A, a)
        var x = tl + 9f
        while (x < tr - 4f) {
            c.drawRect(x, cy - trackH / 2f, x + 1.4f, cy - trackH / 2f + 4f, fill)
            x += 11f
        }
        // 橙色进度
        if (rr > 0.002f) {
            setFill(ACCENT, a)
            val pr = tl + (tr - tl) * rr
            c.drawRoundRect(tl, cy - trackH / 2f, pr.coerceAtLeast(tl + 4f), cy + trackH / 2f, 4f, 4f, fill)
            setFill(0x33FFFFFF, a)
            c.drawRect(tl + 3f, cy - trackH / 2f + 1.5f, pr.coerceAtLeast(tl + 6f) - 2f, cy - trackH / 2f + 3.5f, fill)
        }
        setStroke(0x5C1C1C1A, 1.5f, a)
        c.drawRoundRect(tl, cy - trackH / 2f, tr, cy + trackH / 2f, 4f, 4f, stroke)
        // 拇指（34px 基准，滚花同心圆）
        val half = 17f * thumbScale
        val tx = tl + (tr - tl) * rr
        setFill(INK, 0.25f * a)
        c.drawCircle(tx + 1.5f, cy + 2.5f, half, fill)
        setFill(0xFFFBF9F4.toInt(), a)
        c.drawCircle(tx, cy, half, fill)
        setStroke(INK, 2.4f, a)
        c.drawCircle(tx, cy, half, stroke)
        // 滚花/橙色内环
        setStroke(0xFFF4F0E7.toInt(), 3f, a)
        c.drawCircle(tx, cy, half * 0.62f, stroke)
        setStroke(0x4D1C1C1A, 1.2f, a)
        c.drawCircle(tx, cy, half * 0.48f, stroke)
        setFill(ACCENT, a)
        c.drawCircle(tx, cy, half * 0.24f, fill)
    }

    /** 通用分隔线。 */
    fun rule(c: Canvas, l: Float, r: Float, y: Float, color: Int = LINE_SOFT, w: Float = 1f) {
        setStroke(color, w, 1f)
        c.drawLine(l, y, r, y, stroke)
    }

    /** 圆角描边/填充快捷方法。 */
    fun fillRect(c: Canvas, l: Float, t: Float, r: Float, b: Float, color: Int, radius: Float = 0f, a: Float = 1f) {
        setFill(color, a)
        if (radius > 0f) c.drawRoundRect(l, t, r, b, radius, radius, fill) else c.drawRect(l, t, r, b, fill)
    }

    fun strokeRect(c: Canvas, l: Float, t: Float, r: Float, b: Float, color: Int, radius: Float = 0f, w: Float = 2f, a: Float = 1f) {
        setStroke(color, w, a)
        if (radius > 0f) c.drawRoundRect(l + w / 2f, t + w / 2f, r - w / 2f, b - w / 2f, radius, radius, stroke) else c.drawRect(l + w / 2f, t + w / 2f, r - w / 2f, b - w / 2f, stroke)
    }

    /** 图标 + 文本按左对齐布局绘制，返回占用宽度。 */
    fun iconLabel(c: Canvas, icon: Int, label: String, x: Float, baseline: Float, iconSize: Float, fontSize: Float, color: Int, gap: Float = 9f, tf: Typeface = tfSansBold): Float {
        Icons.draw(c, icon, x + iconSize / 2f, baseline - fontSize * 0.33f, iconSize, color)
        setText(fontSize, color, tf, Paint.Align.LEFT)
        c.drawText(label, x + iconSize + gap, baseline, textPaint)
        return iconSize + gap + textPaint.measureText(label)
    }

    /** 省略文本（返回截断后的字符串；调用方缓存结果后可避免每帧分配）。 */
    fun ellipsize(str: String, maxWidth: Float, size: Float, tf: Typeface, letterSpacing: Float = 0f): String {
        if (str.isEmpty()) return str
        val w = measure(str, size, tf, letterSpacing)
        if (w <= maxWidth) return str
        val ell = "…"
        val ellW = measure(ell, size, tf, letterSpacing)
        var len = str.length
        while (len > 1 && measure(str.substring(0, len), size, tf, letterSpacing) + ellW > maxWidth) len--
        return str.substring(0, len) + ell
    }
}
