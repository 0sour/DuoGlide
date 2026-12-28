package com.sour.duoglide.overlay

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import com.sour.duoglide.core.anim.MotionMath
import com.sour.duoglide.core.layout.BRect
import com.sour.duoglide.core.layout.UtilityLayout
import com.sour.duoglide.core.system.SystemState
import kotlin.math.abs

/**
 * 实用工具页自绘（Android 16 Material 3 Expressive，视觉真源 `原型/性能检测台/utility.html`）。
 *
 * - 页内顶栏 y 18..92：渐变标 + 「实用工具」34 Display + 目标胶囊 / 316×62 双段切换 /
 *   主题色 pill + 54 圆形日夜 + 返回控制台 pill
 * - Tab 0 触控板：796 深色触控板卡（header / 点阵触控面 / foot 手势胶囊）+ 400 右列三张白卡
 *   （鼠标按键 / 手感调校 / 上屏快捷导航）
 * - Tab 1 软键盘：112 深色读数行 + 164「发送回车」+ 132「清空」+ 5 行 55 键键盘盘
 *
 * ## 主题
 * 颜色一律取自 [M3Theme.tokens]，由 [syncTheme] / [syncFromContext] 与 `GestureSurfaceView` 同步，
 * 6 套动态色板 × 日夜深浅自动跟随；渐变、点阵底纹等缓存只在主题真正变化时重建。
 *
 * ## 零分配
 * `draw()` 内不创建任何 `Paint` / `Path` / `RectF` / `Shader` / 字符串：
 * 画笔、Path、点阵 Shader 全部在构造期或 `syncTheme` 内创建一次；
 * 坐标读数用数字字符串表逐位绘制（绝不拼串）；输入读数只在内容或可用宽度变化时重截断（结果缓存）。
 *
 * ## 动效（读 [PanelUiState] 的 `util*Anim` / `pressAnim`）
 * 页内标签、指针速度分段的 `primary` 胶囊按控制器给出的连续位置滑动；开关按连续进度拨动；
 * 键帽按下 0.94 缩放、松手后有 ~140ms 的 `primaryContainer` 余韵；切页走 M3 Shared Axis X。
 * 全部零分配，且字段静止时画面零变化。
 */
class UtilityPainter {

    val layout = UtilityLayout()

    /** Material 3 Expressive 绘制引擎（色板 / 字体 / 圆角卡片 / 联动分段 / 开关）。 */
    val m3 = M3Theme()

    private var builtW = -1f
    private var builtH = -1f
    private var builtTab = -1

    /* ---------- 复用绘制资源（构造期创建一次） ---------- */

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val clipPath = Path()

    /** 点阵颜色（用于判断是否需要重建底纹）。 */
    private var dotColor = 0
    /** 触控面点阵（稀疏白点，间距 28）。 */
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    /* ---------- 品牌标渐变（只在主题真正变化时重建） ---------- */
    private var brandGrad: LinearGradient? = null
    private var brandA = 0
    private var brandB = 0

    /* ---------- 动效兜底状态 ---------- */

    private var naturalWired = false
    private var hapticWired = false

    /* ---------- 读数截断缓存 ---------- */

    private var fitSrc: String? = null
    private var fitMax = -1f
    private var fitOut = ""

    init {
        rebuildDotTile()
    }

    /**
     * 与 `GestureSurfaceView` 同步色板：切换 6 套动态主题色 / 日夜深浅。
     */
    fun syncTheme(paletteId: String, dark: Boolean) {
        if (m3.apply(paletteId, dark)) {
            rebuildDotTile()
            brandA = 0
        }
    }

    /** 直接从 `Prefs` + 系统夜间模式同步主题。 */
    fun syncFromContext(context: Context) {
        if (m3.syncFromContext(context)) {
            rebuildDotTile()
            brandA = 0
        }
    }

    fun ensureLayout(w: Float, h: Float, tab: Int) {
        if (w == builtW && h == builtH && tab == builtTab) return
        builtW = w
        builtH = h
        builtTab = tab
        layout.build(w, h, tab) { s, size, font ->
            m3.measureText(s, size, if (font == UtilityLayout.FONT_SANS_BOLD) m3.tfBold else m3.tfMedium)
        }
    }

    /** 页面入口（`GestureSurfaceView` 现有调用）。 */
    fun draw(c: Canvas, ui: PanelUiState) {
        m3.drawStageBackground(c, layout.w, layout.h)
        if (!ui.utilTabAnimating || ui.utilTabFrom == ui.utilTab) {
            drawTopbar(c, ui)
            if (layout.tab == 0) drawPad(c, ui) else drawKeyboard(c, ui)
            return
        }
        drawTabTransition(c, ui)
    }

    /**
     * 触控板 ⇄ 软键盘切页：M3 **Shared Axis X**（只横移主体，顶栏保持稳定）。
     */
    private fun drawTabTransition(c: Canvas, ui: PanelUiState) {
        val a = ui.utilTabAnim.coerceIn(0f, 1f)
        val dir = if (ui.utilTabDir < 0) -1 else 1
        val incoming = layout.tab == ui.utilTab
        val dx: Float
        var veil = 0f
        if (incoming) {
            dx = MotionMath.sharedAxisOffset(a, SHARED_AXIS_DIST, dir)
        } else {
            dx = -TAB_OUT_DIST * dir * MotionMath.cubicOut((a / TAB_OUT_SPAN).coerceIn(0f, 1f))
            veil = MotionMath.smoothstep(0f, TAB_OUT_SPAN, a) * TAB_VEIL_MAX
        }

        drawTopbar(c, ui)
        val save = c.save()
        if (abs(dx) > 0.05f) c.translate(dx, 0f)
        if (layout.tab == 0) drawPad(c, ui) else drawKeyboard(c, ui)
        c.restoreToCount(save)

        if (veil > 0.004f) {
            fillPaint.shader = null
            fillPaint.color = m3.withAlpha(m3.tokens.surface, veil)
            c.drawRect(0f, layout.bodyTop - 8f, layout.w, layout.h, fillPaint)
        }
    }

    /**
     * 带尺寸与系统状态的重载：尺寸仍以 [ensureLayout] 为准。
     */
    @Suppress("UNUSED_PARAMETER")
    fun draw(c: Canvas, w: Float, h: Float, ui: PanelUiState, state: SystemState) {
        draw(c, ui)
    }

    // ==================================================================
    // 动效工具（零分配）
    // ==================================================================

    private fun pressAmount(ui: PanelUiState, pressed: Boolean): Float {
        if (!pressed) return 0f
        val p = ui.pressAnim.coerceIn(0f, 1f)
        return if (p > 0.005f) p else 1f
    }

    private fun switchProgress(anim: Float, on: Boolean, wired: Boolean): Float = when {
        anim > 0.004f -> anim.coerceIn(0f, 1f)
        wired -> 0f
        on -> 1f
        else -> 0f
    }

    // ==================================================================
    // 页内顶栏（y 18..92）
    // ==================================================================

    private fun drawTopbar(c: Canvas, ui: PanelUiState) {
        val t = m3.tokens

        /* ---------- 左：渐变标 + 标题 + 目标胶囊 ---------- */
        val b = layout.brandMark
        ensureBrandShader(t.primary, t.heroBg2)
        fillPaint.shader = brandGrad
        fillPaint.alpha = 255
        c.drawRoundRect(b.left, b.top, b.right, b.bottom, 16f, 16f, fillPaint)
        fillPaint.shader = null
        Icons.draw(c, Icons.MOUSE, b.centerX(), b.centerY(), 26f, 0xFFFFFFFF.toInt())

        m3.drawText(
            c, UtilityLayout.STR_TITLE, b.right + BRAND_TEXT_GAP, layout.titleBaseline,
            UtilityLayout.TITLE_SIZE, t.onSurface, m3.tfDisplay, weight = 800, letterSpacing = -0.025f,
        )

        val tp = layout.targetPill
        m3.drawPill(c, tp.left, tp.top, tp.right, tp.bottom, t.surfaceContainer)
        val dotX = tp.left + 14f + 4.5f
        fillPaint.color = t.primary
        c.drawCircle(dotX, tp.centerY(), 4.5f, fillPaint)
        m3.drawText(
            c, UtilityLayout.STR_TARGET, dotX + 4.5f + 7f, tp.centerY() + 7.2f,
            20f, t.onSurfaceVariant, m3.tfBold,
        )

        /* ---------- 中：316×62 双段切换药丸 ---------- */
        val mt = layout.modeTabs
        m3.drawPill(
            c, mt.left, mt.top, mt.right, mt.bottom, t.surfaceContainer,
            strokeColor = t.hairline, strokeWidth = 1f,
        )

        val pos = ui.utilTabPos.coerceIn(0f, 1f)
        val a0 = layout.tabs[0]
        val a1 = layout.tabs[1]
        val pl = MotionMath.lerp(a0.left, a1.left, pos)
        val pr = MotionMath.lerp(a0.right, a1.right, pos)
        if (pr - pl > 0.5f) {
            m3.drawPillShadow(c, pl, a0.top, pr, a0.bottom, (a0.bottom - a0.top) * 0.5f, t.primary)
            m3.drawPill(c, pl, a0.top, pr, a0.bottom, t.primary)
        }

        for (i in 0 until 2) {
            val r = layout.tabs[i]
            val active = if (i == 0) pos < 0.5f else pos >= 0.5f
            val pressed = ui.utilPressedKind == PK_TAB && ui.utilPressedIndex == i
            val wSel = MotionMath.smoothstep(SELECT_SOFT_LO, 1f, (1f - abs(pos - i)).coerceIn(0f, 1f))
            val fg = m3.lerpColor(t.onSurfaceVariant, t.onPrimary, wSel)
            val label = UtilityLayout.TAB_LABELS[i]
            val lw = m3.measureText(label, 22f, m3.tfBold)
            val contentW = 22f + 9f + lw
            val sc = MotionMath.pressScale(pressAmount(ui, pressed), PRESS_TAB)
            val save = c.save()
            if (sc < 0.999f) c.scale(sc, sc, r.centerX(), r.centerY())
            val x = r.centerX() - contentW * 0.5f
            Icons.draw(c, TAB_ICONS[i], x + 11f, r.centerY(), 22f, fg)
            m3.drawText(
                c, label, x + 22f + 9f, r.centerY() + 7.4f, 22f, fg,
                if (active) m3.tfBold else m3.tfSemiBold, weight = if (active) 800 else 700,
            )
            c.restoreToCount(save)
        }

        /* ---------- 右：主题色 / 日夜 / 返回控制台 ---------- */
        drawIconPill(c, layout.themeBtn, Icons.PALETTE, UtilityLayout.STR_THEME, t, tonal = false)
        val moon = layout.moonBtn
        m3.drawPill(
            c, moon.left, moon.top, moon.right, moon.bottom, t.surfaceContainer,
            strokeColor = t.hairline, strokeWidth = 1f,
        )
        Icons.draw(c, if (m3.isDark) Icons.SUN else Icons.MOON, moon.centerX(), moon.centerY(), 22f, t.onSurface)
        drawIconPill(c, layout.backConsoleBtn, Icons.BACK, UtilityLayout.STR_BACK_CONSOLE, t, tonal = false)
    }

    private fun drawIconPill(
        c: Canvas,
        r: BRect,
        icon: Int,
        label: String,
        t: M3Tokens,
        tonal: Boolean = true,
    ) {
        val bg = if (tonal) t.secondaryContainer else t.surfaceContainer
        val fg = if (tonal) t.onSecondaryContainer else t.onSurface
        m3.drawPill(
            c, r.left, r.top, r.right, r.bottom, bg,
            strokeColor = if (tonal) 0 else t.hairline, strokeWidth = 1f,
        )
        val lw = m3.measureText(label, 20f, m3.tfBold)
        val contentW = 20f + 8f + lw
        val x = r.centerX() - contentW * 0.5f
        Icons.draw(c, icon, x + 10f, r.centerY(), 20f, fg)
        m3.drawText(c, label, x + 28f, r.centerY() + 7f, 20f, fg, m3.tfBold, weight = 700)
    }

    // ==================================================================
    // Tab 0 · 触控板
    // ==================================================================

    private fun drawPad(c: Canvas, ui: PanelUiState) {
        val t = m3.tokens
        val card = layout.padCard
        if (card.width() <= 0f) return

        /* ---------- 深色触控板卡 ---------- */
        m3.drawMediaSurface(c, card.left, card.top, card.right, card.bottom, 40f)

        // header：亮绿呼吸点 + 标题 + 坐标胶囊
        val hcx = card.left + UtilityLayout.CARD_INNER_X
        val hcy = layout.padHeadCenterY
        val liveA = if (ui.utilPadActive) 1f else 0.85f
        fillPaint.shader = null
        fillPaint.color = m3.withAlpha(t.primaryContainer, 0.22f * liveA)
        c.drawCircle(hcx + 5.5f, hcy, 10f, fillPaint)
        fillPaint.color = m3.withAlpha(t.primaryContainer, liveA)
        c.drawCircle(hcx + 5.5f, hcy, 5.5f, fillPaint)
        m3.drawText(
            c, STR_PAD_TITLE, hcx + 11f + 10f, hcy + 7.2f, 20f,
            m3.withAlpha(t.mediaOn, 0.87f), m3.tfBold, weight = 700,
        )
        drawCoordPill(c, ui, card.right - UtilityLayout.CARD_INNER_X, hcy, t)

        /* ---------- 触控面 ---------- */
        val s = layout.padSurface
        drawPadSurface(c, ui, s, t)

        /* ---------- foot：手势胶囊 + 分辨率 ---------- */
        drawPadFoot(c, card, t)

        /* ---------- 右列 ---------- */
        drawMouseCard(c, ui, t)
        drawOptions(c, ui, t)
        drawNavCard(c, ui, t)
    }

    /** 坐标胶囊：`X 1306 · Y 324`，数字逐位绘制，零拼串。 */
    private fun drawCoordPill(c: Canvas, ui: PanelUiState, right: Float, cy: Float, t: M3Tokens) {
        val s = layout.padSurface
        var px = 1306
        var py = 324
        if (ui.utilPadRippleX > 0f && ui.utilPadRippleY > 0f && s.width() > 0f) {
            px = (((ui.utilPadRippleX - s.left) / s.width()).coerceIn(0f, 1f) * 1920f).toInt()
            py = (((ui.utilPadRippleY - s.top) / s.height()).coerceIn(0f, 1f) * 1080f).toInt()
        }
        val adv = m3.measureText("0", 20f, m3.tfMono, tabular = true)
        val slot = adv * 4f
        val preX = m3.measureText(STR_X_PRE, 20f, m3.tfMono)
        val midX = m3.measureText(STR_Y_MID, 20f, m3.tfMono)
        val wPill = 16f * 2f + preX + slot + midX + slot
        val l = right - wPill
        val top = cy - 19f
        val bottom = cy + 19f

        fillPaint.shader = null
        fillPaint.color = 0x17FFFFFF
        c.drawRoundRect(l, top, right, bottom, 19f, 19f, fillPaint)
        strokePaint.shader = null
        strokePaint.color = 0x24FFFFFF
        strokePaint.strokeWidth = 1f
        c.drawRoundRect(l + 0.5f, top + 0.5f, right - 0.5f, bottom - 0.5f, 18.5f, 18.5f, strokePaint)

        val base = cy + 7.2f
        var x = l + 16f
        m3.drawText(c, STR_X_PRE, x, base, 20f, t.mediaOn, m3.tfMono, tabular = true)
        x += preX
        x = drawNumber(c, px, x, base, slot, t.mediaOn)
        m3.drawText(c, STR_Y_MID, x, base, 20f, t.mediaOn, m3.tfMono, tabular = true)
        x += midX
        drawNumber(c, py, x, base, slot, t.mediaOn)
    }

    /** 4 位定宽数字（右对齐填入 [slotW]，避免胶囊宽度随坐标跳动）。 */
    private fun drawNumber(c: Canvas, value: Int, x: Float, baseline: Float, slotW: Float, color: Int): Float {
        val v = value.coerceIn(0, 9999)
        val adv = m3.measureText("0", 20f, m3.tfMono, tabular = true)
        var digits = 1
        var probe = v
        while (probe >= 10) { probe /= 10; digits++ }
        var cx = x + slotW - digits * adv
        var div = 1
        var i = 1
        while (i < digits) { div *= 10; i++ }
        var d = div
        while (d >= 1) {
            val digit = (v / d) % 10
            m3.drawText(c, DIGITS[digit], cx, baseline, 20f, color, m3.tfMono, tabular = true)
            cx += adv
            d /= 10
        }
        return x + slotW
    }

    private fun drawPadSurface(c: Canvas, ui: PanelUiState, s: BRect, t: M3Tokens) {
        // 比卡片更深的凹面
        fillPaint.shader = null
        fillPaint.color = PAD_WELL
        c.drawRoundRect(s.left, s.top, s.right, s.bottom, 28f, 28f, fillPaint)

        clipPath.reset()
        clipPath.addRoundRect(s.left + 1f, s.top + 1f, s.right - 1f, s.bottom - 1f, 27f, 27f, Path.Direction.CW)
        val save = c.save()
        c.clipPath(clipPath)
        c.drawRect(s.left, s.top, s.right, s.bottom, dotPaint)
        drawPadRipple(c, ui, t)
        c.restoreToCount(save)

        strokePaint.shader = null
        strokePaint.color = if (ui.utilPadActive) t.primary else 0x24FFFFFF
        strokePaint.strokeWidth = 1.5f
        c.drawRoundRect(s.left + 0.75f, s.top + 0.75f, s.right - 0.75f, s.bottom - 0.75f, 27f, 27f, strokePaint)

        drawCorners(c, s)

        // 居中引导组
        val a = if (ui.utilPadActive) 0.25f else 1f
        val cx = s.centerX()
        val cy = s.centerY()
        val pad = 78f
        val iconCy = cy - 92f
        fillPaint.color = m3.withAlpha(0xFFFFFFFF.toInt(), 0.09f * a)
        c.drawRoundRect(cx - pad * 0.5f, iconCy - pad * 0.5f, cx + pad * 0.5f, iconCy + pad * 0.5f, 26f, 26f, fillPaint)
        strokePaint.color = m3.withAlpha(0xFFFFFFFF.toInt(), 0.16f * a)
        strokePaint.strokeWidth = 1f
        c.drawRoundRect(
            cx - pad * 0.5f + 0.5f, iconCy - pad * 0.5f + 0.5f,
            cx + pad * 0.5f - 0.5f, iconCy + pad * 0.5f - 0.5f, 25.5f, 25.5f, strokePaint,
        )
        Icons.draw(c, Icons.MOUSE, cx, iconCy, 34f, m3.withAlpha(0xFFFFFFFF.toInt(), a))

        m3.drawTextCenter(c, STR_HINT_TITLE, cx, cy + 4f, 24f, m3.withAlpha(0xFFFFFFFF.toInt(), a), m3.tfBold, weight = 800)
        m3.drawTextCenter(c, STR_HINT_SUB, cx, cy + 36f, 20f, m3.withAlpha(t.mediaSub, a), m3.tfMedium)
    }

    /** 四角 24px L 形光学对准标（白 22%，2px）。 */
    private fun drawCorners(c: Canvas, s: BRect) {
        val inset = 18f
        val len = 24f
        strokePaint.shader = null
        strokePaint.color = 0x38FFFFFF
        strokePaint.strokeWidth = 2f
        val l = s.left + inset
        val r = s.right - inset
        val tp = s.top + inset
        val bt = s.bottom - inset
        // 左上
        c.drawLine(l, tp, l + len, tp, strokePaint)
        c.drawLine(l, tp, l, tp + len, strokePaint)
        // 右上
        c.drawLine(r, tp, r - len, tp, strokePaint)
        c.drawLine(r, tp, r, tp + len, strokePaint)
        // 左下
        c.drawLine(l, bt, l + len, bt, strokePaint)
        c.drawLine(l, bt, l, bt - len, strokePaint)
        // 右下
        c.drawLine(r, bt, r - len, bt, strokePaint)
        c.drawLine(r, bt, r, bt - len, strokePaint)
    }

    /** 点击波纹（[PanelUiState.utilPadRippleAnim] 0..1）。 */
    private fun drawPadRipple(c: Canvas, ui: PanelUiState, t: M3Tokens) {
        val p = ui.utilPadRippleAnim
        if (p >= 1f) return
        val k = p.coerceIn(0f, 1f)
        val x = ui.utilPadRippleX
        val y = ui.utilPadRippleY
        if (x <= 0f && y <= 0f) return
        val fade = 1f - k
        val rad = 12f + 86f * k

        fillPaint.shader = null
        fillPaint.color = m3.withAlpha(0xFFFFFFFF.toInt(), 0.22f * fade)
        c.drawCircle(x, y, rad, fillPaint)
        strokePaint.shader = null
        strokePaint.color = m3.withAlpha(0xFFFFFFFF.toInt(), 0.9f * fade)
        strokePaint.strokeWidth = 3f
        c.drawCircle(x, y, rad, strokePaint)
        fillPaint.color = m3.withAlpha(t.primaryContainer, 0.5f * fade)
        c.drawCircle(x, y, 5f, fillPaint)
    }

    /** foot：3 个手势胶囊（粗体 + 常规两段文字）+ 分辨率。 */
    private fun drawPadFoot(c: Canvas, card: BRect, t: M3Tokens) {
        val cy = layout.padFootCenterY
        var x = card.left + UtilityLayout.CARD_INNER_X
        for (i in 0 until 3) {
            val bold = CHIP_BOLD[i]
            val rest = CHIP_REST[i]
            val bw = m3.measureText(bold, 20f, m3.tfBold)
            val rw = m3.measureText(rest, 20f, m3.tfMedium)
            val wide = 13f * 2f + bw + 6f + rw
            val top = cy - 18f
            fillPaint.color = 0x14FFFFFF
            c.drawRoundRect(x, top, x + wide, cy + 18f, 18f, 18f, fillPaint)
            strokePaint.color = 0x1CFFFFFF
            strokePaint.strokeWidth = 1f
            c.drawRoundRect(x + 0.5f, top + 0.5f, x + wide - 0.5f, cy + 17.5f, 17.5f, 17.5f, strokePaint)
            val base = cy + 7f
            m3.drawText(c, bold, x + 13f, base, 20f, 0xFFFFFFFF.toInt(), m3.tfBold, weight = 800)
            m3.drawText(c, rest, x + 13f + bw + 6f, base, 20f, t.mediaSub, m3.tfMedium)
            x += wide + 10f
        }
        m3.drawTextRight(
            c, STR_RES, card.right - UtilityLayout.CARD_INNER_X, cy + 7f, 20f,
            m3.withAlpha(t.mediaOn, 0.62f), m3.tfBold, weight = 700,
        )
    }

    /* ---------- 右列 1 · 鼠标按键 ---------- */

    private fun drawMouseCard(c: Canvas, ui: PanelUiState, t: M3Tokens) {
        val card = layout.mouseCard
        if (card.width() <= 0f) return
        m3.drawTonalCard(
            c, card.left, card.top, card.right, card.bottom, 28f,
            t.surfaceContainerLowest, elevated = true,
        )
        val innerL = card.left + UtilityLayout.SIDE_PAD_X
        val innerR = card.right - UtilityLayout.SIDE_PAD_X
        val headBase = card.top + UtilityLayout.SIDE_PAD_Y + 22f
        m3.drawText(c, STR_MOUSE_TITLE, innerL, headBase, 22f, t.onSurface, m3.tfBold, weight = 800)
        m3.drawTextRight(c, STR_DIRECT, innerR, headBase, 20f, t.onSurfaceVariant, m3.tfSemiBold)

        drawBigMouseButton(
            c, layout.padLeft, STR_LEFT, STR_LEFT_SUB,
            bg = t.primary, fg = t.onPrimary,
            pressAmt = pressAmount(ui, ui.utilPressedKind == PK_CLICK && ui.utilPressedIndex == 0),
        )
        drawBigMouseButton(
            c, layout.padRight, STR_RIGHT, STR_RIGHT_SUB,
            bg = t.secondaryContainer, fg = t.onSecondaryContainer,
            pressAmt = pressAmount(ui, ui.utilPressedKind == PK_CLICK && ui.utilPressedIndex == 1),
        )

        drawMiniButton(
            c, layout.midBtn, Icons.FOCUS, STR_MID_CLICK, t,
            pressAmt = pressAmount(ui, ui.utilPressedKind == PK_MID),
        )
        drawMiniButton(
            c, layout.centerBtn, Icons.REFRESH, STR_CENTER_PTR, t,
            pressAmt = pressAmount(ui, ui.utilPressedKind == PK_CENTER),
        )
        // 兼容：手势卡已下线
        val g = layout.gestureCard
        if (g.width() > 0f) m3.drawTonalCard(c, g.left, g.top, g.right, g.bottom, 28f, t.surfaceContainerLowest)
    }

    /** 118 高大按钮：24/800 主标 + 20/600 副标（82% 透明）。 */
    private fun drawBigMouseButton(
        c: Canvas,
        r: BRect,
        title: String,
        sub: String,
        bg: Int,
        fg: Int,
        pressAmt: Float,
    ) {
        val pressed = pressAmt > 0.002f
        val sc = MotionMath.pressScale(pressAmt, PRESS_BTN)
        val save = c.save()
        if (sc < 0.999f) c.scale(sc, sc, r.centerX(), r.centerY())
        m3.drawTonalCard(
            c, r.left, r.top, r.right, r.bottom, 24f,
            if (pressed) m3.lerpColor(bg, m3.tokens.onSurface, 0.06f) else bg,
            0, highlight = false,
        )
        val cy = r.centerY()
        m3.drawTextCenter(c, title, r.centerX(), cy - 6f, 24f, fg, m3.tfBold, weight = 800)
        m3.drawTextCenter(c, sub, r.centerX(), cy + 26f, 20f, fg, m3.tfSemiBold, alpha = 0.82f)
        c.restoreToCount(save)
    }

    /** 50 高 mini 胶囊：icon 18 + 20/700。 */
    private fun drawMiniButton(
        c: Canvas,
        r: BRect,
        icon: Int,
        label: String,
        t: M3Tokens,
        pressAmt: Float,
    ) {
        if (r.width() <= 0f) return
        val pressed = pressAmt > 0.002f
        val sc = MotionMath.pressScale(pressAmt, PRESS_BTN)
        val save = c.save()
        if (sc < 0.999f) c.scale(sc, sc, r.centerX(), r.centerY())
        m3.drawPill(
            c, r.left, r.top, r.right, r.bottom,
            if (pressed) t.secondaryContainer else t.surfaceContainerLow,
        )
        val fg = if (pressed) t.onSecondaryContainer else t.onSurface
        val lw = m3.measureText(label, 20f, m3.tfBold)
        val contentW = 18f + 8f + lw
        val x = r.centerX() - contentW * 0.5f
        Icons.draw(c, icon, x + 9f, r.centerY(), 18f, fg)
        m3.drawText(c, label, x + 26f, r.centerY() + 7f, 20f, fg, m3.tfBold, weight = 700)
        c.restoreToCount(save)
    }

    /* ---------- 右列 2 · 手感调校 ---------- */

    private fun drawOptions(c: Canvas, ui: PanelUiState, t: M3Tokens) {
        val o = layout.optionsCard
        if (o.width() <= 0f) return
        m3.drawTonalCard(c, o.left, o.top, o.right, o.bottom, 28f, t.surfaceContainerLowest, elevated = true)
        val innerL = o.left + UtilityLayout.SIDE_PAD_X
        val innerR = o.right - UtilityLayout.SIDE_PAD_X

        /* 行 1 · 指针速度（三段 Connected） */
        val r1 = layout.speedButtons[0].rect.centerY()
        m3.drawText(c, STR_SPEED, innerL, r1 + 7.4f, 22f, t.onSurface, m3.tfBold, weight = 700)

        val sp = ui.utilSpeedAnim.coerceIn(0f, 2f)
        for (i in 0 until 3) {
            val seg = layout.speedButtons[i].rect
            val pressed = ui.utilPressedKind == PK_SPEED && ui.utilPressedIndex == i
            val blend = (1f - abs(i - sp)).coerceIn(0f, 1f)
            m3.drawConnectedSegment(
                c, seg.left, seg.top, seg.right, seg.bottom,
                isFirst = i == 0, isLast = i == 2, selected = false,
                pressScale = MotionMath.pressScale(pressAmount(ui, pressed), PRESS_SEG),
                selectedBlend = blend,
                unselectedBg = if (m3.isDark) t.surfaceContainerHigh else t.surfaceContainerLow,
                unselectedBorder = false,
            )
        }
        val s0 = sp.toInt().coerceIn(0, 2)
        val s1 = (s0 + 1).coerceAtMost(2)
        val sf = (sp - s0).coerceIn(0f, 1f)
        val sa = layout.speedButtons[s0].rect
        val sb = layout.speedButtons[s1].rect
        val sl = MotionMath.lerp(sa.left, sb.left, sf)
        val sr = MotionMath.lerp(sa.right, sb.right, sf)
        if (sr - sl > 0.5f) m3.drawPill(c, sl, sa.top, sr, sa.bottom, t.primary)
        for (i in 0 until 3) {
            val seg = layout.speedButtons[i].rect
            val w = MotionMath.smoothstep(SELECT_SOFT_LO, 1f, (1f - abs(sp - i)).coerceIn(0f, 1f))
            m3.drawTextCenter(
                c, UtilityLayout.SEG_LABELS[i], seg.centerX(), seg.centerY() + 7.2f, 20f,
                m3.lerpColor(t.onSurfaceVariant, t.onPrimary, w),
                if (w > 0.5f) m3.tfBold else m3.tfSemiBold,
            )
        }

        /* 行 2 · 自然滚动方向 */
        if (ui.utilNaturalAnim > 0.004f) naturalWired = true
        val r2 = layout.naturalRect.centerY()
        hairline(c, innerL, innerR, r2 - UtilityLayout.OPT_ROW * 0.5f, t.hairline)
        m3.drawText(c, STR_NATURAL, innerL, r2 + 7.4f, 22f, t.onSurface, m3.tfBold, weight = 700)
        drawSwitch(c, innerR, r2, switchProgress(ui.utilNaturalAnim, ui.utilNatural, naturalWired))

        /* 行 3 · 点击触感反馈 */
        if (ui.utilHapticAnim > 0.004f) hapticWired = true
        val r3 = layout.hapticRect.centerY()
        hairline(c, innerL, innerR, r3 - UtilityLayout.OPT_ROW * 0.5f, t.hairline)
        m3.drawText(c, STR_HAPTIC, innerL, r3 + 7.4f, 22f, t.onSurface, m3.tfBold, weight = 700)
        drawSwitch(c, innerR, r3, switchProgress(ui.utilHapticAnim, ui.utilHaptic, hapticWired))
    }

    private fun drawSwitch(c: Canvas, right: Float, cy: Float, progress: Float) {
        m3.drawM3Switch(
            c, right - SWITCH_W, cy - SWITCH_H * 0.5f, right, cy + SWITCH_H * 0.5f,
            progress.coerceIn(0f, 1f),
        )
    }

    /* ---------- 右列 3 · 上屏快捷导航 ---------- */

    private fun drawNavCard(c: Canvas, ui: PanelUiState, t: M3Tokens) {
        val card = layout.navCard
        if (card.width() <= 0f) return
        m3.drawTonalCard(c, card.left, card.top, card.right, card.bottom, 28f, t.surfaceContainerLowest, elevated = true)
        val innerL = card.left + UtilityLayout.SIDE_PAD_X
        val innerR = card.right - UtilityLayout.SIDE_PAD_X
        val headBase = card.top + UtilityLayout.SIDE_PAD_Y + 22f
        m3.drawText(c, STR_NAV_TITLE, innerL, headBase, 22f, t.onSurface, m3.tfBold, weight = 800)
        m3.drawTextRight(c, STR_GLOBAL, innerR, headBase, 20f, t.onSurfaceVariant, m3.tfSemiBold)

        for (i in 0 until 4) {
            drawUpperButton(
                c, navRects[i], NAV_ICONS[i], NAV_LABELS[i], t,
                pressAmt = pressAmount(ui, ui.utilPressedKind == PK_UPPER && ui.utilPressedIndex == i),
            )
        }
    }

    private fun drawUpperButton(
        c: Canvas,
        r: BRect,
        icon: Int,
        label: String,
        t: M3Tokens,
        pressAmt: Float,
    ) {
        val pressed = pressAmt > 0.002f
        val sc = MotionMath.pressScale(pressAmt, PRESS_BTN)
        val save = c.save()
        if (sc < 0.999f) c.scale(sc, sc, r.centerX(), r.centerY())
        m3.drawTonalCard(
            c, r.left, r.top, r.right, r.bottom, 24f,
            if (pressed) t.secondaryContainer else t.surfaceContainerLow,
        )
        val fg = if (pressed) t.onSecondaryContainer else t.onSurface
        val iconFg = if (pressed) t.onSecondaryContainer else t.primary
        val lw = m3.measureText(label, 21f, m3.tfBold)
        val contentW = 22f + 9f + lw
        val x = r.centerX() - contentW * 0.5f
        Icons.draw(c, icon, x + 11f, r.centerY(), 22f, iconFg)
        m3.drawText(c, label, x + 31f, r.centerY() + 7.4f, 21f, fg, m3.tfBold, weight = 700)
        c.restoreToCount(save)
    }

    // ==================================================================
    // Tab 1 · 全尺寸软键盘
    // ==================================================================

    private fun drawKeyboard(c: Canvas, ui: PanelUiState) {
        val t = m3.tokens

        /* ---------- 深色读数面 ---------- */
        val rd = layout.kbReadout
        if (rd.width() <= 0f) return
        m3.drawMediaSurface(c, rd.left, rd.top, rd.right, rd.bottom, 28f)
        val innerL = rd.left + 24f
        val innerR = rd.right - 24f
        val topBase = rd.top + 14f + 15f
        m3.drawText(c, STR_READOUT, innerL, topBase, 20f, t.mediaSub, m3.tfBold, weight = 700)
        m3.drawTextRight(c, MOD_BADGES[modIndex(ui)], innerR, topBase, 20f, m3.withAlpha(t.primaryContainer, 0.95f), m3.tfSemiBold)

        val base = rd.bottom - 16f
        val raw = ui.utilText
        if (raw.isEmpty()) {
            m3.drawText(
                c, STR_PLACEHOLDER, innerL, base, READOUT_FONT,
                m3.withAlpha(0xFFFFFFFF.toInt(), 0.42f), m3.tfMedium,
            )
            drawCaret(c, innerL + m3.measureText(STR_PLACEHOLDER, READOUT_FONT, m3.tfMedium) + 5f, base, t)
        } else {
            val shown = fitTail(raw, innerR - innerL - CARET_RESERVE)
            m3.drawText(c, shown, innerL, base, READOUT_FONT, 0xFFFFFFFF.toInt(), m3.tfDisplay, weight = 800)
            val cx = innerL + m3.measureText(shown, READOUT_FONT, m3.tfDisplay) + 5f
            if (cx < innerR - 6f) drawCaret(c, cx, base, t)
        }

        /* ---------- 右侧两颗大按钮 ---------- */
        drawKbAction(
            c, layout.kbSend, Icons.ENTER, STR_SEND, t.primary, t.onPrimary, 0,
            pressAmt = pressAmount(ui, ui.utilPressedKind == PK_SEND),
        )
        drawKbAction(
            c, layout.kbClear, Icons.TRASH, STR_CLEAR, t.surfaceContainerHigh, t.onSurface, t.hairline,
            pressAmt = pressAmount(ui, ui.utilPressedKind == PK_CLEAR),
        )

        /* ---------- 键盘盘（浅绿灰底衬托白色键帽，与 utility.html .kb-deck 一致） ---------- */
        val deck = layout.kbDeck
        m3.drawTonalCard(
            c, deck.left, deck.top, deck.right, deck.bottom, 34f,
            if (m3.isDark) t.surfaceContainerLow else t.surfaceContainer,
            t.hairline, elevated = true,
        )
        for (i in layout.keys.indices) drawKey(c, ui, i)
    }

    private fun drawKbAction(
        c: Canvas,
        r: BRect,
        icon: Int,
        label: String,
        bg: Int,
        fg: Int,
        border: Int,
        pressAmt: Float,
    ) {
        if (r.width() <= 0f) return
        val sc = MotionMath.pressScale(pressAmt, PRESS_BTN)
        val save = c.save()
        if (sc < 0.999f) c.scale(sc, sc, r.centerX(), r.centerY())
        m3.drawTonalCard(c, r.left, r.top, r.right, r.bottom, 28f, bg, border, highlight = false)
        val cy = r.centerY()
        Icons.draw(c, icon, r.centerX(), cy - 12f, 22f, fg)
        m3.drawTextCenter(c, label, r.centerX(), cy + 22f, 20f, fg, m3.tfBold, weight = 800)
        c.restoreToCount(save)
    }

    private fun drawKey(c: Canvas, ui: PanelUiState, index: Int) {
        val t = m3.tokens
        val k = layout.keys[index]
        val r = k.rect
        val pressed = ui.utilPressedKind == PK_KEY && ui.utilPressedIndex == index
        val pressAmt = pressAmount(ui, pressed)
        val latched = when (k.id) {
            "SHIFT" -> ui.utilShift
            "CAPS" -> ui.utilCaps
            "CTRL" -> ui.utilCtrl
            "ALT" -> ui.utilAlt
            else -> false
        }
        val primary = k.style == UtilityLayout.KEY_PRIMARY
        val modifier = k.style == UtilityLayout.KEY_DARK

        var bg = when {
            primary -> t.primary
            latched -> t.primary
            pressed -> t.primaryContainer
            modifier -> t.secondaryContainer
            else -> t.surfaceContainerLowest
        }
        var fg = when {
            primary || latched -> t.onPrimary
            pressed -> t.onPrimaryContainer
            modifier -> t.onSecondaryContainer
            else -> t.onSurface
        }

        // 松手余韵：最近按下的键 ~140ms 内从 primaryContainer 平滑退回底色
        var glow = 0f
        if (!primary && !latched && !pressed && ui.utilLastKeyIndex == index) {
            glow = ui.utilKeyFade.coerceIn(0f, 1f)
            if (glow > 0.01f) {
                bg = m3.lerpColor(bg, t.primaryContainer, glow)
                fg = m3.lerpColor(fg, t.onPrimaryContainer, glow)
            }
        }
        val radius = 20f

        val save = c.save()
        val sc = MotionMath.pressScale(pressAmt, PRESS_KEY)
        if (sc < 0.999f) c.scale(sc, sc, r.centerX(), r.centerY())
        val keyBorder = if (primary || latched || pressed || glow > 0.5f) 0 else t.outlineVariant
        m3.drawTonalCard(
            c, r.left, r.top, r.right, r.bottom, radius, bg,
            keyBorder,
            highlight = !primary && !latched,
            elevated = !pressed,
        )

        val cx = r.centerX()
        val cy = r.centerY()
        when (k.id) {
            "BACK" -> Icons.draw(c, Icons.BACKSPACE, cx, cy, 26f, fg)
            "ENTER" -> {
                val lw = m3.measureText(k.label, 22f, m3.tfBold)
                val contentW = 22f + 8f + lw
                val x0 = cx - contentW * 0.5f
                Icons.draw(c, Icons.ENTER, x0 + 11f, cy, 22f, fg)
                m3.drawText(c, k.label, x0 + 30f, cy + 7.4f, 22f, fg, m3.tfBold, weight = 800)
            }
            "SPACE" -> m3.drawTextCenter(c, k.label, cx, cy + 7.6f, 22f, fg, m3.tfBold, weight = 700)
            "LEFT", "UP", "DOWN", "RIGHT" ->
                m3.drawTextCenter(c, k.label, cx, cy + 9f, 26f, fg, m3.tfSemiBold, weight = 600)
            "ESC", "TAB", "CAPS", "SHIFT", "CTRL", "ALT" ->
                m3.drawTextCenter(c, k.label, cx, cy + 7.4f, 22f, fg, m3.tfBold, weight = 700)
            else -> {
                val isLetter = k.id.length == 1 && k.id[0] in 'A'..'Z'
                val upper = ui.utilCaps != ui.utilShift
                val label = if (isLetter && !upper) k.altLabel else k.label
                m3.drawTextCenter(c, label, cx, cy + 9.6f, 28f, fg, m3.tfBold, weight = 800)
            }
        }

        if (latched && !primary) {
            fillPaint.shader = null
            fillPaint.color = t.onPrimary
            c.drawCircle(r.right - 15f, r.top + 15f, 3.4f, fillPaint)
        }
        c.restoreToCount(save)
    }

    // ==================================================================
    // 通用小工具
    // ==================================================================

    private fun drawCaret(c: Canvas, x: Float, baseline: Float, t: M3Tokens) {
        fillPaint.shader = null
        fillPaint.color = m3.withAlpha(t.primaryContainer, 1f)
        c.drawRoundRect(x, baseline - 26f, x + 3.5f, baseline + 4f, 2f, 2f, fillPaint)
    }

    private fun hairline(c: Canvas, l: Float, r: Float, y: Float, color: Int) {
        strokePaint.shader = null
        strokePaint.color = color
        strokePaint.strokeWidth = 1f
        c.drawLine(l, y, r, y, strokePaint)
    }

    /** 输入读数尾部截断（结果缓存：内容与可用宽度不变时零分配）。 */
    private fun fitTail(text: String, maxW: Float): String {
        if (fitSrc === text && fitMax == maxW) return fitOut
        fitSrc = text
        fitMax = maxW
        fitOut = if (m3.measureText(text, READOUT_FONT, m3.tfDisplay) <= maxW) {
            text
        } else {
            var start = 1
            while (start < text.length - 1 &&
                m3.measureText(text.substring(start), READOUT_FONT, m3.tfDisplay) + CARET_RESERVE > maxW
            ) {
                start++
            }
            "…" + text.substring(start)
        }
        return fitOut
    }

    private fun modIndex(ui: PanelUiState): Int {
        var v = 0
        if (ui.utilCaps) v = v or 1
        if (ui.utilShift) v = v or 2
        if (ui.utilCtrl) v = v or 4
        if (ui.utilAlt) v = v or 8
        return v
    }

    /** 品牌标渐变（`primary → heroBg2`，135°），只在色值变化时重建。 */
    private fun ensureBrandShader(a: Int, b: Int) {
        if (brandGrad != null && a == brandA && b == brandB) return
        brandA = a
        brandB = b
        brandGrad = LinearGradient(0f, 0f, 48f, 48f, a, b, Shader.TileMode.CLAMP)
    }

    /**
     * 重建触控面稀疏点阵（28 间距、1.2px 白 11%）。
     * 只在构造期与主题真正切换时执行 —— `draw()` 内永不分配。
     */
    private fun rebuildDotTile() {
        val color = m3.withAlpha(0xFFFFFFFF.toInt(), DOT_ALPHA)
        if (dotPaint.shader != null && color == dotColor) return
        dotColor = color
        val bmp = Bitmap.createBitmap(DOT_TILE, DOT_TILE, Bitmap.Config.ARGB_8888)
        val bc = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = color
        bc.drawCircle(DOT_TILE * 0.5f, DOT_TILE * 0.5f, DOT_RADIUS, p)
        dotPaint.shader = BitmapShader(bmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
    }

    private companion object {
        /* ---------- 动效常量 ---------- */
        const val PRESS_TAB = 0.96f
        const val PRESS_SEG = 0.94f
        const val PRESS_BTN = 0.95f
        const val PRESS_KEY = 0.94f
        const val SELECT_SOFT_LO = 0.45f

        const val SHARED_AXIS_DIST = 26f
        const val TAB_OUT_DIST = 22f
        const val TAB_OUT_SPAN = 0.42f
        const val TAB_VEIL_MAX = 0.92f

        /* 命中/按压种类（与 GestureController 的 utilPressedKind 对齐） */
        const val PK_TAB = 1
        const val PK_CLICK = 2
        const val PK_SPEED = 3
        const val PK_CLEAR = 5
        const val PK_KEY = 6
        /* 新增按钮（待控制器接线后生效，未接线时不显示按压态） */
        const val PK_MID = 7
        const val PK_CENTER = 8
        const val PK_UPPER = 9
        const val PK_SEND = 10

        const val BRAND_TEXT_GAP = 14f
        const val SWITCH_W = 72f
        const val SWITCH_H = 44f
        const val CARET_RESERVE = 8f
        const val READOUT_FONT = 26f
        /** 虚拟光标在触控面内的相对位置（原型 `.pad-cursor` left 68% / top 30%）。 */
        const val CURSOR_X = 0.68f
        const val CURSOR_Y = 0.30f

        const val DOT_TILE = 28
        const val DOT_RADIUS = 1.7f
        const val DOT_ALPHA = 0.11f

        /** 触控面凹底（`rgba(6,12,9,.42)` 叠在深色渐变上）。 */
        const val PAD_WELL = 0x6B060C09

        val TAB_ICONS = intArrayOf(Icons.MOUSE, Icons.KEYBOARD)
        val DIGITS = arrayOf("0", "1", "2", "3", "4", "5", "6", "7", "8", "9")

        val CHIP_BOLD = arrayOf("单指点按", "双指滑动", "双指轻点")
        val CHIP_REST = arrayOf(" 左键", " 滚动", " 右键")

        val NAV_ICONS = intArrayOf(Icons.BACK, Icons.HOME, Icons.LAYERS, Icons.SHOT)
        val NAV_LABELS = arrayOf("上屏返回", "上屏主页", "多任务", "截取上屏")

        const val STR_PAD_TITLE = "上屏虚拟触控板 · 相对指针直通"
        const val STR_X_PRE = "X "
        const val STR_Y_MID = " · Y "
        const val STR_RES = "1920 × 1080"
        const val STR_HINT_TITLE = "在此滑动 · 移动上屏鼠标指针"
        const val STR_HINT_SUB = "单指点按 = 左键 · 右键点击 = 上下文菜单 · 滚轮 = 滚动上屏"

        const val STR_MOUSE_TITLE = "鼠标按键"
        const val STR_DIRECT = "直送上屏"
        const val STR_LEFT = "左键"
        const val STR_LEFT_SUB = "主点击"
        const val STR_RIGHT = "右键"
        const val STR_RIGHT_SUB = "菜单 / 返回"
        const val STR_MID_CLICK = "中键点击"
        const val STR_CENTER_PTR = "指针居中"

        const val STR_SPEED = "指针速度"
        const val STR_NATURAL = "自然滚动方向"
        const val STR_HAPTIC = "点击触感反馈"

        const val STR_NAV_TITLE = "上屏快捷导航"
        const val STR_GLOBAL = "全局注入"

        const val STR_READOUT = "直射上屏输入框 · 实时键值注入"
        const val STR_PLACEHOLDER = "点击下方按键，字符即时发送至上屏…"
        const val STR_SEND = "发送回车"
        const val STR_CLEAR = "清空"

        val MOD_BADGES = arrayOf(
            "小写模式", "CAPS 锁定", "Shift", "Shift · CAPS",
            "Ctrl", "Ctrl · CAPS", "Ctrl · Shift", "Ctrl · Shift · CAPS",
            "Alt", "Alt · CAPS", "Alt · Shift", "Alt · Shift · CAPS",
            "Ctrl · Alt", "Ctrl · Alt · CAPS", "Ctrl · Alt · Shift", "Ctrl · Alt · Shift · CAPS",
        )
    }

    /** 快捷导航 2×2 按钮（构造期取字段引用，绘制期零分配）。 */
    private val navRects = arrayOf(layout.upperBack, layout.upperHome, layout.upperRecents, layout.upperShot)
}
