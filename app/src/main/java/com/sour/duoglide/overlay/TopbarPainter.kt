package com.sour.duoglide.overlay

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.os.SystemClock
import com.sour.duoglide.core.anim.MotionMath
import com.sour.duoglide.core.layout.BRect
import com.sour.duoglide.core.layout.PagerRules
import com.sour.duoglide.core.layout.TopbarLayout
import com.sour.duoglide.core.perf.PerfSnapshot
import com.sour.duoglide.core.system.SystemState
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max

/**
 * 控制中心公共顶栏（严格对齐 `原型/性能检测台/index.html` 的 `.topbar`）。
 *
 * ```
 * [▣] DuoGlide │ 20:52          [性能][控制][通知]          [● 实时 · 暂停 ⏸][◐][✕]
 *  └─ x=36 ── 44 ── 14 ── 26px ── 14 ── 1×22 ── 14 ── 22px mono ─┘
 * ```
 *
 * | 元素 | 设计稿规格 |
 * |------|-----------|
 * | 品牌标 | 44×44 / 圆角 15 / 145° `primary → heroBg2` 渐变 / 24px 双屏图标 / 顶部 1px 白 24% 微光 |
 * | 品牌字 | 26px Display 800 · 字距 -0.025em · `onSurface` |
 * | 分隔线 | 1×22 · `outlineVariant` · 左留 14 |
 * | 时钟 | 22px Mono 600 · `onSurfaceVariant` · `tnum` |
 * | 导航条 | 高 64 · 全胶囊 · `surfaceContainerHigh` + `hairline` · padding 5 · gap 4 · 绝对居中 |
 * | tab | 高 52 · 左右 24 · 图标 22 + 间距 9 + 字 22（600 / 选中 700） |
 * | 徽标 | min-w 26 · 高 26 · 18px Display 800 · `primaryContainer`（深色选中态 #003828 / #9CF2CF） |
 * | 圆钮 | 52×52 · `surfaceContainer` + `hairline` · 图标 22 |
 * | 采样药丸 | 高 52 · 左 18 / 右 20 · `secondaryContainer` 20px 700 · 8px 圆点（呼吸光晕） |
 *
 * ## 零分配
 * `onDraw` 内不 new 任何对象：唯一需要 Shader 的品牌标渐变在**主题切换时**才重建
 * （[ensureMarkShader]），每帧只更新 [Matrix]；未读数 / 徽标文案按计数缓存。
 */
class TopbarPainter(val m3: M3Theme = M3Theme()) {

    /** 顶栏几何（1280×960 设计坐标，y 18..90）。 */
    val layout = TopbarLayout()

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    /* ---------------------- 品牌标渐变（主题切换才重建） ---------------------- */
    private var markShader: LinearGradient? = null
    private var markPaletteId: String? = null
    private var markDark = false
    private val markMatrix = Matrix()

    /* --------------------------- layout 缓存键 --------------------------- */
    private var builtW = -1f
    private var builtBattery: String? = null
    private var builtTime: String? = null
    private var builtDate: String? = null

    /* ---------------------------- 未读徽标缓存 ---------------------------- */
    private var badgeCount = -1
    private var badgeText = ""

    /** 测量闭包：字段级，避免每次 [ensure] 新建 lambda。 */
    private val measureFn: (String, Float, Int) -> Float = { s, size, font -> measure(s, size, font) }

    /**
     * 同步主题（切色板 / 日夜只需调用一次；同一 [M3Theme] 实例可共享给全部 Painter）。
     */
    fun syncTheme(paletteId: String, dark: Boolean) {
        m3.apply(paletteId, dark)
    }

    /**
     * 保证布局与宽度 / 时钟 / 电量文案一致。
     *
     * 兼容 Phase 2A 的调用约定：`GestureSurfaceView` 每帧都会调用它，
     * 命中缓存时立即返回，因此不会在 `onDraw` 路径上分配对象。
     */
    fun ensure(w: Float, state: SystemState) {
        if (w == builtW &&
            state.batteryText == builtBattery &&
            state.timeText == builtTime &&
            state.dateText == builtDate
        ) {
            return
        }
        builtW = w
        builtBattery = state.batteryText
        builtTime = state.timeText
        builtDate = state.dateText
        layout.build(w, state.batteryText, state.timeText, state.dateText, measureFn)
    }

    /** `TopbarLayout` 的字体枚举 → M3 可变字重（真 weight，不用伪粗体）。 */
    private fun measure(s: String, size: Float, font: Int): Float = when (font) {
        TopbarLayout.FONT_SANS_BOLD -> m3.measureText(s, size, m3.tfBold)
        TopbarLayout.FONT_MONO_BOLD -> m3.measureText(s, size, m3.tfMono, 0f, true)
        TopbarLayout.FONT_MONO -> m3.measureText(s, size, m3.tfMono, 0f, true)
        else -> m3.measureText(s, size, m3.tfMedium)
    }

    /**
     * 绘制顶栏。
     *
     * @param perf 性能快照；`null` / `paused` / 不在性能页时采样药丸显示暂停态
     *             （`tertiaryContainer` + pause 图标 + 「采样已暂停」），
     *             只有「未暂停且停留在性能页」才显示「实时 · 暂停」并播放呼吸光晕。
     */
    fun draw(c: Canvas, ui: PanelUiState, state: SystemState, perf: PerfSnapshot? = null) {
        val unread = if (ui.notifsRows.isEmpty()) 0 else ui.notifsRows.size
        layout.setUnread(unread, if (unread > 0) badgeTextFor(unread) else "", measureFn)
        drawBrandCluster(c, state)
        drawNav(c, ui, unread)
        drawRightCluster(c, ui, perf)
    }

    /* ================================ 左侧 ================================ */

    private fun drawBrandCluster(c: Canvas, state: SystemState) {
        val tk = m3.tokens
        val mk = layout.brandMark

        // 145° 线性渐变：primary → heroBg2（与 CSS linear-gradient(145deg, …) 同向）
        ensureMarkShader()
        val shader = markShader
        if (shader != null && mk.width() > 0f) {
            val len = abs(mk.width() * GRAD_DX) + abs(mk.height() * GRAD_DY)
            markMatrix.setScale(len, 1f)
            markMatrix.postRotate(MARK_ANGLE - 90f)
            markMatrix.postTranslate(
                mk.centerX() - GRAD_DX * len * 0.5f,
                mk.centerY() - GRAD_DY * len * 0.5f,
            )
            shader.setLocalMatrix(markMatrix)
            fillPaint.shader = shader
            fillPaint.alpha = 255
        } else {
            fillPaint.shader = null
            fillPaint.color = tk.primary
            fillPaint.alpha = 255
        }
        c.drawRoundRect(mk.left, mk.top, mk.right, mk.bottom, MARK_RADIUS, MARK_RADIUS, fillPaint)
        fillPaint.shader = null

        // inset 0 1px 0 rgba(255,255,255,0.24)
        fillPaint.color = MARK_SHEEN
        fillPaint.alpha = 255
        c.drawRect(mk.left + MARK_RADIUS * 0.6f, mk.top + 0.9f, mk.right - MARK_RADIUS * 0.6f, mk.top + 1.9f, fillPaint)
        Icons.draw(c, Icons.DUAL_SCREEN, mk.centerX(), mk.centerY(), 26f, tk.onPrimary)

        m3.drawText(
            c, layout.brandText, layout.brandX, layout.brandBaseline,
            TopbarLayout.BRAND_SIZE, tk.onSurface, m3.tfDisplay, letterSpacing = -0.025f,
        )

        val sep = layout.brandSep
        fillPaint.color = tk.outlineVariant
        fillPaint.alpha = m3.alphaOf(tk.outlineVariant)
        c.drawRect(sep.left, sep.top, sep.right, sep.bottom, fillPaint)

        m3.drawText(
            c, state.timeText, layout.clockX, layout.clockBaseline,
            23f, tk.onSurfaceVariant, m3.tfMono, letterSpacing = -0.02f, tabular = true,
        )
    }

    private fun ensureMarkShader() {
        val tk = m3.tokens
        if (markShader != null && markPaletteId == m3.paletteId && markDark == m3.isDark) return
        markPaletteId = m3.paletteId
        markDark = m3.isDark
        markShader = LinearGradient(0f, 0f, 1f, 0f, tk.primary, tk.heroBg2, Shader.TileMode.CLAMP)
    }

    /* ============================== 中部导航 ============================== */

    private fun drawNav(c: Canvas, ui: PanelUiState, unread: Int) {
        val tk = m3.tokens
        val nc = layout.navContainer
        m3.drawPill(c, nc.left, nc.top, nc.right, nc.bottom, tk.surfaceContainerHigh, tk.hairline)

        val badge = if (unread > 0) badgeTextFor(unread) else ""
        val press = ui.pressAnim.coerceIn(0f, 1f)
        val pos = ui.navIndicatorPos.coerceIn(0f, 2f)

        // 1 · 按下目标先铺一层极淡的 surfaceContainer（hover 预染）。
        val pressedIdx = navIndexOf(ui.pressedNav)
        if (pressedIdx >= 0 && press > 0.004f) {
            val pr = layout.nav[pressedIdx]
            m3.drawPill(
                c, pr.left, pr.top, pr.right, pr.bottom,
                m3.withAlpha(tk.surfaceContainer, 0.85f * press),
            )
        }

        // 2 · 唯一一颗滑动 primary 胶囊：连续插值（水银般滑过 性能 ⇄ 控制 ⇄ 通知）。
        val idx0 = floor(pos).toInt().coerceIn(0, 2)
        val idx1 = (idx0 + 1).coerceIn(0, 2)
        val frac = (pos - idx0).coerceIn(0f, 1f)
        val a = layout.nav[idx0]
        val b = layout.nav[idx1]
        val pillL = MotionMath.lerp(a.left, b.left, frac)
        val pillT = MotionMath.lerp(a.top, b.top, frac)
        val pillR = MotionMath.lerp(a.right, b.right, frac)
        val pillB = MotionMath.lerp(a.bottom, b.bottom, frac)
        m3.drawPillShadow(c, pillL, pillT, pillR, pillB, (pillB - pillT) * 0.5f, tk.primary)
        m3.drawPill(c, pillL, pillT, pillR, pillB, tk.primary)

        // 3 · 3 颗导航项：图标 + 文字 + 徽标，颜色按与滑块的接近度平滑过渡。
        for (i in 0 until 3) {
            val r = layout.nav[i]
            val w = (1f - abs(i - pos)).coerceIn(0f, 1f)
            val fg = m3.lerpColor(tk.onSurfaceVariant, tk.onPrimary, w)
            val label = TopbarLayout.NAV_LABELS[i]
            val labelW = m3.measureText(label, TopbarLayout.NAV_FONT, m3.tfBold)
            val showBadge = i == 2 && unread > 0
            val badgeW = if (showBadge) {
                max(
                    TopbarLayout.NAV_BADGE_MIN_W,
                    m3.measureText(badge, TopbarLayout.NAV_BADGE_FONT, m3.tfDisplay, 0f, true) +
                        TopbarLayout.NAV_BADGE_PAD * 2f,
                )
            } else {
                0f
            }
            val gap = if (showBadge) TopbarLayout.NAV_ICON_GAP else 0f
            val total = TopbarLayout.NAV_ICON + TopbarLayout.NAV_ICON_GAP + labelW + gap + badgeW
            val x0 = r.centerX() - total * 0.5f

            val itemPress = if (ui.pressedNav == TopbarLayout.NAV_PAGES[i]) press else 0f
            val scale = MotionMath.pressScale(itemPress, PRESS_NAV)
            val save = c.save()
            if (scale < 0.999f) c.scale(scale, scale, r.centerX(), r.centerY())

            Icons.draw(
                c, NAV_ICONS[i], x0 + TopbarLayout.NAV_ICON * 0.5f, r.centerY(),
                TopbarLayout.NAV_ICON, fg,
            )
            val labelX = x0 + TopbarLayout.NAV_ICON + TopbarLayout.NAV_ICON_GAP
            m3.drawText(c, label, labelX, layout.navLabelBaseline, TopbarLayout.NAV_FONT, fg, m3.tfBold)

            if (showBadge) {
                val bx = labelX + labelW + TopbarLayout.NAV_ICON_GAP
                val bt = r.centerY() - TopbarLayout.NAV_BADGE_MIN_W / 2f
                val darkActive = m3.isDark && w > 0.5f
                val bbg = if (darkActive) BADGE_DARK_BG else tk.primaryContainer
                val bfg = if (darkActive) BADGE_DARK_FG else tk.onPrimaryContainer
                m3.drawPill(c, bx, bt, bx + badgeW, bt + TopbarLayout.NAV_BADGE_MIN_W, bbg)
                m3.drawTextCenter(
                    c, badge, bx + badgeW * 0.5f, r.centerY() + 6.5f,
                    TopbarLayout.NAV_BADGE_FONT, bfg, m3.tfDisplay,
                    letterSpacing = 0f, tabular = true,
                )
            }
            c.restoreToCount(save)
        }
    }

    /** 目标页 → 导航段下标（找不到返回 -1，零分配）。 */
    private fun navIndexOf(page: Int): Int {
        if (page < 0) return -1
        for (i in 0 until 3) if (TopbarLayout.NAV_PAGES[i] == page) return i
        return -1
    }

    /** 徽标文案：仅计数变化时重建（稳态零分配）。 */
    private fun badgeTextFor(n: Int): String {
        if (n == badgeCount) return badgeText
        badgeCount = n
        badgeText = if (n > 99) "99+" else n.toString()
        return badgeText
    }

    /* ================================ 右侧 ================================ */

    private fun drawRightCluster(c: Canvas, ui: PanelUiState, perf: PerfSnapshot?) {
        val tk = m3.tokens
        val live = perf != null && !perf.paused && ui.page == PagerRules.PAGE_PERF
        val sp = layout.samplePill
        val cy = sp.centerY()

        val save = c.save()
        val samplePress = if (ui.pressedSample) ui.pressAnim.coerceIn(0f, 1f) else 0f
        val sampleScale = MotionMath.pressScale(samplePress, PRESS_SAMPLE)
        if (sampleScale < 0.999f) c.scale(sampleScale, sampleScale, sp.centerX(), cy)

        if (live) {
            val left = sp.right - layout.sampleLiveW
            m3.drawPill(c, left, sp.top, sp.right, sp.bottom, tk.secondaryContainer, tk.hairline)

            // 2.2s 呼吸光晕：半径 6 → 10、alpha 0.28 → 0.05（对应 CSS ::after inset -6 + breathe）
            val dotCx = layout.sampleDot.centerX()
            val phase = (SystemClock.uptimeMillis() % BREATH_MS) / BREATH_MS.toFloat()
            val breath = 0.5f - 0.5f * cos(phase * TWO_PI)
            fillPaint.shader = null
            fillPaint.color = tk.primary
            fillPaint.alpha = ((0.28f - 0.23f * breath) * 255f).toInt().coerceIn(0, 255)
            c.drawCircle(dotCx, cy, 6f + 4f * breath, fillPaint)
            fillPaint.color = tk.primary
            fillPaint.alpha = 255
            c.drawCircle(dotCx, cy, TopbarLayout.DOT * 0.5f, fillPaint)

            m3.drawText(
                c, TopbarLayout.S_LIVE, layout.sampleTextX, layout.sampleBaseline,
                TopbarLayout.SAMPLE_FONT, tk.onSecondaryContainer, m3.tfBold,
            )
            Icons.draw(
                c, Icons.PAUSE, layout.samplePauseIconX, cy,
                TopbarLayout.PILL_ICON, tk.onSecondaryContainer,
            )
        } else {
            val left = sp.right - layout.samplePausedW
            m3.drawPill(c, left, sp.top, sp.right, sp.bottom, tk.tertiaryContainer, tk.hairline)
            Icons.draw(
                c, Icons.PAUSE, layout.samplePausedIconX, cy,
                TopbarLayout.PILL_ICON, tk.onTertiaryContainer,
            )
            m3.drawText(
                c, layout.samplePausedLabel, layout.samplePausedTextX, layout.sampleBaseline,
                TopbarLayout.SAMPLE_FONT, tk.onTertiaryContainer, m3.tfBold,
            )
        }
        c.restoreToCount(save)

        drawCircleButton(c, layout.themeBtn, if (m3.isDark) Icons.SUN else Icons.MOON, ui.pressedTheme, ui.pressAnim)
        drawCircleButton(c, layout.close, Icons.CLOSE, ui.pressedClose, ui.pressAnim)
    }

    /** 52×52 圆形按钮：`surfaceContainer` 填充 + `hairline` 描边，按压按 0.92 连续弹性缩放。 */
    private fun drawCircleButton(c: Canvas, r: BRect, icon: Int, pressed: Boolean, pressAnim: Float) {
        val tk = m3.tokens
        val amount = if (pressed) pressAnim.coerceIn(0f, 1f) else 0f
        val scale = MotionMath.pressScale(amount, PRESS_CIRCLE)
        val save = c.save()
        if (scale < 0.999f) c.scale(scale, scale, r.centerX(), r.centerY())
        // 底色是「即时状态色」：按下立刻加深，缩放交给 pressAnim。
        m3.drawPill(
            c, r.left, r.top, r.right, r.bottom,
            if (pressed) tk.surfaceContainerHigh else tk.surfaceContainer,
            tk.hairline,
        )
        Icons.draw(c, icon, r.centerX(), r.centerY(), 25f, tk.onSurfaceVariant)
        c.restoreToCount(save)
    }

    private companion object {
        /** 品牌标：圆角 15、渐变 145°、顶部白色微光。 */
        const val MARK_RADIUS = 15f
        const val MARK_ANGLE = 145f
        const val MARK_SHEEN = 0x3DFFFFFF

        /** CSS 145° 的单位方向（0° 向上、90° 向右）。 */
        val GRAD_DX = kotlin.math.sin(MARK_ANGLE * (Math.PI / 180.0)).toFloat()
        val GRAD_DY = -kotlin.math.cos(MARK_ANGLE * (Math.PI / 180.0)).toFloat()

        /** 深色主题选中态徽标（原型 html[data-theme="dark"] 覆盖值）。 */
        val BADGE_DARK_BG = 0xFF003828.toInt()
        val BADGE_DARK_FG = 0xFF9CF2CF.toInt()

        /** 按压最小缩放：导航 0.95 / 采样药丸 0.95 / 圆形按钮 0.92。 */
        const val PRESS_NAV = 0.95f
        const val PRESS_SAMPLE = 0.95f
        const val PRESS_CIRCLE = 0.92f

        /** 呼吸光晕周期（与原型 `breathe 2.2s` 一致）。 */
        const val BREATH_MS = 2200L
        const val TWO_PI = 6.2831855f

        val NAV_ICONS = intArrayOf(Icons.ACTIVITY, Icons.SLIDERS, Icons.BELL)
    }
}
