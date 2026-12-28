package com.sour.duoglide.overlay

import android.graphics.Canvas
import android.graphics.Paint
import com.sour.duoglide.core.anim.MotionMath
import com.sour.duoglide.core.layout.BRect
import com.sour.duoglide.core.layout.PerfBenchLayout
import com.sour.duoglide.core.perf.FpsStatus
import com.sour.duoglide.core.perf.PerfSnapshot
import com.sour.duoglide.core.system.SystemState
import com.sour.duoglide.core.system.VendorKeys
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.min

/**
 * 页 0 · 性能检测台（全 App 的招牌屏）。
 *
 * 视觉真源：`原型/性能检测台/index.html` 的 `#view-perf`（CSS `.hero` / `.metric-grid` /
 * `.thermal-strip` / `.options-panel`），几何全部来自 [PerfBenchLayout]：
 *
 * | 区块 | 几何（1280×960） | 关键手法 |
 * |------|------------------|----------|
 * | Hero 帧率卡 | 106..432（326 高，圆角 38） | 155° 光学渐变 + 左上柔光 + 右下暗角 + 顶部 1px 高光 |
 * | 4 张硬件卡 | 446..632（186 高，圆角 28） | 色调图标托盘 + 大号数值 + 迷你趋势 / 分段内存条 |
 * | 温度检测条 | 646..740（94 高，圆角 28） | 4 热区（区名 / 温度 26px / 7px 热条）+ 趋势入口 |
 * | 性能选项 | 754..932（178 高，圆角 34） | 3 组 M3 Expressive Connected Button Group（60 高） |
 *
 * ## 字号（与设计稿逐项一致，全部 ≥ 20px）
 * Hero 122 / 眉题 22 / 状态 20 / 单位 26 / 规格 22 / 来源 20 / 曲线标题 22 /
 * 切换 20 / 统计标签 20 / 统计值 36 / 卡名 22 / 卡值 38 / 副文案 20 / 区名 20 /
 * 温度值 26 / 面板标题 26 / 分段 22。
 *
 * ## 零分配
 * `draw()` 内只做「读字段 + 调 M3Theme 复用画笔」：
 * - 没有 `new Paint / RectF / Path / LinearGradient`（本类仅一个字段画笔，构造时创建一次）；
 * - 没有 `String.format` / 字符串拼接：数字与单位分两段绘制，必然要拼接的文案
 *   （`42`、`3.4`、`/ 7.2 GB`…）按数值缓存在字段里，只在采样值变化时重建；
 * - 曲线 / 进度 / 胶囊全部走 [M3Theme] 的 Shader 缓存与 Path 复用。
 *
 * ## 动效
 * - `perfMetricAnim`：Hero 右上白底胶囊在「帧率 / 帧时间」之间滑动；
 * - `perfModeAnim` / `fanModeAnim` / `refreshAnim`：3 组联动按钮各有一颗 `primary`
 *   全胶囊在相邻格之间滑行，文字按接近度平滑换色；
 * - `ramBarAnim` / `thermalBarAnim[i]`：内存与 4 热区进度条温柔滑向新值（`< 0f` 取实时值）；
 * - `pressAnim`：所有按压统一走 [MotionMath.pressScale]。
 */
class PerfBenchPainter(val m3: M3Theme = M3Theme()) {

    /** 页 0 几何（1280×960 设计坐标，一屏不滚动）。 */
    val layout = PerfBenchLayout()

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    private var builtW = -1f
    private var builtH = -1f

    /* ----------------------------- 文案缓存 ----------------------------- */
    private var hzKey = Int.MIN_VALUE
    private var hzTextCache = "—"

    private var axisKey = Int.MIN_VALUE
    private var axisTopText = "120"
    private var axisBottomText = "60"

    private var batKey = Int.MIN_VALUE
    private var batTextCache = "—"

    private var summaryKey = Int.MIN_VALUE
    private var summaryCache = ""

    private var cpuKey = Int.MIN_VALUE
    private var cpuNumCache = "—"

    private var gpuKey = Int.MIN_VALUE
    private var gpuNumCache = "—"

    private var memUsedKey = Int.MIN_VALUE
    private var memNumCache = "—"

    private var memTotalKey = Int.MIN_VALUE
    private var memUnitCache = "/ — GB"

    private var pwrKey = Int.MIN_VALUE
    private var pwrNumCache = "—"

    fun syncTheme(paletteId: String, dark: Boolean) {
        m3.apply(paletteId, dark)
    }

    /** 按可用宽高重排（同尺寸直接返回，可每帧调用）。 */
    fun ensureLayout(w: Float, h: Float) {
        if (w == builtW && h == builtH) return
        builtW = w
        builtH = h
        layout.build(w, h)
    }

    fun draw(c: Canvas, w: Float, h: Float, ui: PanelUiState, state: SystemState, perf: PerfSnapshot) {
        ensureLayout(w, h)
        m3.drawStageBackground(c, w, h)
        drawHero(c, ui, perf)
        drawMetricCards(c, ui, perf)
        drawThermalStrip(c, ui, perf)
        drawOptions(c, ui, state)
    }

    /* ==================================================================
     * Hero · 上屏前台帧率
     * ================================================================== */

    private fun drawHero(c: Canvas, ui: PanelUiState, perf: PerfSnapshot) {
        val tk = m3.tokens
        val hero = layout.hero
        m3.drawHeroSurface(c, hero.left, hero.top, hero.right, hero.bottom, HERO_RADIUS)

        val hl = layout.heroLeft
        m3.drawText(
            c, S_EYEBROW, hl.left, layout.eyebrowBaseline, 22f, tk.heroMeta, m3.tfSemiBold,
            letterSpacing = 0.01f,
        )
        drawStatusChip(c, perf)

        // 主数字 122px；中文（静止 / —）退到 76px 并在 132 高读数行里垂直居中
        val fps = perf.fpsText
        val numeric = fps.isNotEmpty() && fps[0] in '0'..'9'
        m3.drawText(
            c, fps, hl.left,
            if (numeric) layout.fpsBaseline else layout.fpsCjkBaseline,
            if (numeric) 122f else 76f, tk.heroOn, m3.tfDisplay,
            letterSpacing = -0.045f, tabular = true,
        )
        if (numeric) {
            val fpsW = m3.measureText(fps, 122f, m3.tfDisplay, -0.045f, true)
            m3.drawText(
                c, S_FPS, hl.left + fpsW + 12f, layout.fpsUnitBaseline, 26f,
                tk.heroMeta, m3.tfBold, letterSpacing = 0.04f,
            )
        }

        drawSpecs(c, perf)

        Icons.draw(c, Icons.INFO, layout.sourceIconX, layout.sourceBaseline - 6f, 17f, tk.heroDim)
        m3.drawText(
            c, perf.fpsNoteText, hl.left + 25f, layout.sourceBaseline,
            20f, tk.heroDim, m3.tfMedium,
        )

        drawHeroRight(c, ui, perf)
    }

    /** 状态玻璃胶囊：稳定 / 波动 / 静止 / 需 Shizuku / 未采集。 */
    private fun drawStatusChip(c: Canvas, perf: PerfSnapshot) {
        val tk = m3.tokens
        val chip = layout.statusChip
        val status = perf.fpsStatus
        val active = status == FpsStatus.ACTIVE
        val stable = active && (perf.jitterMs ?: 99f) < 2.5f
        val warn = status == FpsStatus.NO_SHIZUKU || (active && !stable)

        val label = when (status) {
            FpsStatus.ACTIVE -> if (stable) S_STABLE else S_VARY
            FpsStatus.STATIC -> S_STATIC
            FpsStatus.NO_SHIZUKU -> S_NEED_SHIZUKU
            FpsStatus.UNAVAILABLE -> S_NO_SAMPLE
        }
        val dotColor = when {
            warn -> WARN_DOT
            stable -> STABLE_DOT
            else -> NEUTRAL_DOT
        }
        val textColor = if (warn) WARN_INK else STABLE_INK
        val bg = if (warn) WARN_CHIP_BG else CHIP_BG
        val border = if (warn) WARN_CHIP_BORDER else CHIP_BORDER

        val textW = m3.measureText(label, 20f, m3.tfBold)
        val chipW = 13f + 8f + 8f + textW + 13f
        val chipR = chip.left + chipW
        m3.drawPill(c, chip.left, chip.top, chipR, chip.bottom, bg, border)

        fillPaint.shader = null
        fillPaint.color = dotColor
        fillPaint.alpha = 255
        c.drawCircle(chip.left + 17f, chip.centerY(), 4f, fillPaint)
        m3.drawText(c, label, chip.left + 29f, chip.centerY() + 7f, 20f, textColor, m3.tfBold)

        // Display 0 独立玻璃标签：右对齐于眉题行尾部，避免底部规格行拥挤
        val dispTextW = m3.measureText(S_DISPLAY, 18f, m3.tfMono, 0f, true)
        val dispW = dispTextW + 20f
        val dispR = layout.heroLeft.right
        val dispL = dispR - dispW
        if (dispL > chipR + 8f) {
            m3.drawPill(c, dispL, chip.top + 1f, dispR, chip.bottom - 1f, UNIT_BADGE_BG, TOGGLE_BORDER)
            m3.drawTextCenter(
                c, S_DISPLAY, dispL + dispW * 0.5f, chip.centerY() + 6.5f,
                18f, tk.heroMeta, m3.tfMono, letterSpacing = 0f, tabular = true,
            )
        }
    }

    /** 规格行：`帧时间 8.3 ms │ 目标 120 Hz`（Display 0 已移至眉题行右侧玻璃标签）。 */
    private fun drawSpecs(c: Canvas, perf: PerfSnapshot) {
        val tk = m3.tokens
        val base = layout.specsBaseline
        var x = layout.heroLeft.left

        x = part(c, S_FRAME_TIME, x, base, tk.heroMeta)
        x = part(c, perf.frameTimeText, x, base, tk.heroOn, bold = true)
        x = part(c, S_MS, x, base, tk.heroMeta)

        x = vsep(c, x + 14f, base)
        x = part(c, S_TARGET, x, base, tk.heroMeta)
        x = part(c, refreshLabel(perf.refreshHz), x, base, tk.heroOn, bold = true)
        if (perf.refreshHz > 0) part(c, S_HZ, x, base, tk.heroMeta)
    }

    /** 画一段 22px 文本并返回右边界（等宽数字用 `tnum`）。 */
    private fun part(c: Canvas, s: String, x: Float, base: Float, color: Int, bold: Boolean = false): Float {
        val tf = if (bold) m3.tfBold else m3.tfMedium
        m3.drawText(c, s, x, base, 22f, color, tf, tabular = bold)
        return x + m3.measureText(s, 22f, tf, 0f, bold)
    }

    /** 1×16 半透明白竖线，返回线右侧 x。 */
    private fun vsep(c: Canvas, x: Float, base: Float): Float {
        fillPaint.shader = null
        fillPaint.color = SEP_COLOR
        fillPaint.alpha = 255
        c.drawRect(x, base - 13f, x + 1f, base + 3f, fillPaint)
        return x + 1f + 12f
    }

    /* ------------------------------ Hero 右区 ------------------------------ */

    private fun drawHeroRight(c: Canvas, ui: PanelUiState, perf: PerfSnapshot) {
        val tk = m3.tokens
        val hr = layout.heroRight

        m3.drawText(c, S_LAST30, hr.left, layout.chartTitleBaseline, 22f, tk.heroMeta, m3.tfSemiBold)

        val ub = layout.chartUnitBadge
        val unit = if (ui.perfMetricTab == 0) S_FPS else S_MS_UNIT
        val unitW = m3.measureText(unit, 20f, m3.tfMono, 0f, true) + 20f
        val ux = hr.left + m3.measureText(S_LAST30, 22f, m3.tfSemiBold) + 10f
        m3.drawPill(c, ux, ub.top, ux + unitW, ub.bottom, UNIT_BADGE_BG)
        m3.drawTextCenter(
            c, unit, ux + unitW * 0.5f, ub.centerY() + 7f, 20f, tk.heroDim, m3.tfMono,
            letterSpacing = 0f, tabular = true,
        )

        // 曲线类型切换：玻璃底 + 选中白底深绿字（原型 .chart-tab.is-active）
        val tg = layout.metricToggle
        m3.drawPill(c, tg.left, tg.top, tg.right, tg.bottom, TOGGLE_BG, TOGGLE_BORDER)

        val pos = ui.perfMetricAnim.coerceIn(0f, 1f)
        val t0 = layout.metricTabs[0]
        val t1 = layout.metricTabs[1]
        m3.drawPill(
            c,
            MotionMath.lerp(t0.left, t1.left, pos),
            MotionMath.lerp(t0.top, t1.top, pos),
            MotionMath.lerp(t0.right, t1.right, pos),
            MotionMath.lerp(t0.bottom, t1.bottom, pos),
            TAB_ACTIVE_BG,
        )

        for (i in 0 until 2) {
            val r = layout.metricTabs[i]
            val pressed = ui.pressedHitKind == PerfBenchLayout.HIT_METRIC_TAB && ui.pressedHitIndex == i
            val w = (1f - abs(i - pos)).coerceIn(0f, 1f)
            // 白色胶囊真正盖住这一格才翻深墨字，中途保持亮色（对比度不塌）
            val fg = if (w >= 0.55f) TAB_ACTIVE_FG else tk.heroMeta
            val scale = MotionMath.pressScale(
                if (pressed) ui.pressAnim.coerceIn(0f, 1f) else 0f, PRESS_TAB,
            )
            val save = c.save()
            if (scale < 0.999f) c.scale(scale, scale, r.centerX(), r.centerY())
            m3.drawTextCenter(
                c, PerfBenchLayout.METRIC_TAB_LABELS[i], r.centerX(), r.centerY() + 7f, 20f,
                fg,
                if (w >= 0.55f) m3.tfBold else m3.tfSemiBold,
            )
            c.restoreToCount(save)
        }

        drawChart(c, ui, perf)
        drawStatCards(c, perf)
    }

    private fun drawChart(c: Canvas, ui: PanelUiState, perf: PerfSnapshot) {
        val tk = m3.tokens
        val box = layout.chartBox
        val cr = layout.chartRect
        m3.drawRoundRectRadii(
            c, box.left, box.top, box.right, box.bottom,
            20f, 20f, 20f, 20f, CHART_BG, CHART_BORDER, 1f,
        )

        val isFps = ui.perfMetricTab == 0
        val hz = if (perf.refreshHz > 0) perf.refreshHz else 120
        // 纵轴上界：FPS 取面板刷新率的 1.09 倍（120 线落在距顶 ~9px），帧时间按 60/120Hz 分档
        val maxV = if (isFps) hz * 1.09f else if (hz <= 60) 34f else 22f

        if (isFps) {
            ensureAxis(hz)
            drawRefLine(c, cr, yOf(cr, hz.toFloat(), maxV), axisTopText)
            drawRefLine(c, cr, yOf(cr, (hz / 2).toFloat(), maxV), axisBottomText)
        } else {
            drawRefLine(c, cr, yOf(cr, 16.7f, maxV), S_16_7)
            drawRefLine(c, cr, yOf(cr, 8.3f, maxV), S_8_3)
        }

        val values = if (isFps) perf.fpsHistory else perf.frameTimeHistory
        val count = if (isFps) perf.fpsHistoryCount else perf.frameTimeHistoryCount

        if (count < 2 || values.isEmpty()) {
            m3.drawTextCenter(
                c, S_WAITING, box.centerX(), box.centerY() + 7f,
                20f, tk.heroDim, m3.tfSemiBold,
            )
            return
        }

        m3.drawSmoothSparkline(
            c, cr.left, cr.top, cr.right, cr.bottom, values, count, 0f, maxV, LINE_COLOR,
            fillTopColor = tk.heroChartFillTop,
            fillBottomColor = tk.heroChartFillBottom,
            strokeWidth = 3f,
            drawEndDot = false,
        )

        // 末端亮点：r=10 的 #9CF2CF 28% 光晕 + r=5 纯白圆点（原型 .chart-halo / .chart-dot）
        if (!perf.paused) {
            val last = values[min(count, values.size) - 1]
            val ey = yOf(cr, last, maxV)
            fillPaint.shader = null
            fillPaint.color = DOT_HALO
            fillPaint.alpha = m3.alphaOf(DOT_HALO)
            c.drawCircle(cr.right, ey, 10f, fillPaint)
            fillPaint.color = DOT_CORE
            fillPaint.alpha = 255
            c.drawCircle(cr.right, ey, 5f, fillPaint)
        }
    }

    private fun yOf(cr: BRect, value: Float, maxV: Float): Float {
        val norm = (value / maxV).coerceIn(0f, 1f)
        return cr.bottom - norm * cr.height()
    }

    private fun drawRefLine(c: Canvas, cr: BRect, y: Float, label: String) {
        if (y < cr.top - 1f || y > cr.bottom + 1f) return
        drawDashed(c, cr.left, cr.right, y - 0.6f)
        m3.drawText(
            c, label, layout.chartAxisX, y + 7f, 20f, REF_LABEL,
            m3.tfMono, letterSpacing = 0f, tabular = true,
        )
    }

    /** 细腻虚线：4px 实 + 6px 空（不用 PathEffect，避免任何对象分配）。 */
    private fun drawDashed(c: Canvas, l: Float, r: Float, y: Float) {
        fillPaint.shader = null
        fillPaint.color = DASH_COLOR
        fillPaint.alpha = 255
        var x = l
        while (x < r) {
            val e = if (x + 4f < r) x + 4f else r
            c.drawRect(x, y, e, y + 1.2f, fillPaint)
            x += 10f
        }
    }

    private fun drawStatCards(c: Canvas, perf: PerfSnapshot) {
        val tk = m3.tokens
        for (i in 0 until 3) {
            val r = layout.statCards[i]
            m3.drawRoundRectRadii(
                c, r.left, r.top, r.right, r.bottom,
                22f, 22f, 22f, 22f, tk.heroGlass, tk.heroGlassBorder, 1f,
            )
            m3.drawText(
                c, PerfBenchLayout.STAT_LABELS[i], r.left + 18f, layout.statLabelBaselines[i],
                20f, tk.heroDim, m3.tfMedium,
            )

            val value = when (i) {
                0 -> perf.avgFpsText
                1 -> perf.low1Text
                else -> perf.jitterText
            }
            m3.drawText(
                c, value, r.left + 18f, layout.statValueBaselines[i],
                36f, tk.heroOn, m3.tfDisplay, letterSpacing = -0.03f, tabular = true,
            )
            val vw = m3.measureText(value, 36f, m3.tfDisplay, -0.03f, true)
            m3.drawText(
                c, STAT_UNITS[i], r.left + 18f + vw + 6f, layout.statValueBaselines[i],
                20f, tk.heroDim, m3.tfSemiBold,
            )
        }
    }

    /* ==================================================================
     * 4 张硬件指标卡
     * ================================================================== */

    private fun drawMetricCards(c: Canvas, ui: PanelUiState, perf: PerfSnapshot) {
        val tk = m3.tokens
        for (i in 0 until 4) {
            val r = layout.metricCards[i]
            m3.drawTonalCard(
                c, r.left, r.top, r.right, r.bottom,
                METRIC_RADIUS, tk.surfaceContainerLowest, tk.hairline,
                highlight = true, elevated = true,
            )

            val ir = layout.metricIcons[i]
            m3.drawRoundRectRadii(
                c, ir.left, ir.top, ir.right, ir.bottom,
                12f, 12f, 12f, 12f, trayBg(i),
            )
            Icons.draw(c, METRIC_ICONS[i], ir.centerX(), ir.centerY(), 20f, toneColor(i))

            m3.drawText(
                c, METRIC_TITLES[i], layout.metricTitleX[i], layout.metricTitleBaselines[i],
                22f, tk.onSurface, m3.tfBold,
            )
            drawMetricPill(c, i, perf)
            drawMetricNumber(c, i, perf)
            drawMetricSub(c, i, perf)
            if (i == PerfBenchLayout.MEM_CARD_INDEX) drawMemoryFoot(c, ui, perf) else drawMetricSpark(c, i, perf)
        }
    }

    /** 图标托盘底色：浅色 = 白底 17% 混色，深色 = 卡片底 16% 混色（对应 `--tone-*-bg`）。 */
    private fun trayBg(i: Int): Int {
        val c = toneColor(i)
        return if (m3.isDark) {
            m3.lerpColor(m3.tokens.surfaceContainerLowest, c, 0.16f)
        } else {
            m3.lerpColor(0xFFFFFFFF.toInt(), c, 0.17f)
        }
    }

    /** 图标与趋势线共用同一主色（`--tone-cpu-fg` / `--tone-gpu-fg` / `--tone-pwr-fg`）。 */
    private fun toneColor(i: Int): Int {
        val tk = m3.tokens
        return when (i) {
            0 -> tk.sparkCpu
            1 -> tk.sparkGpu
            2 -> m3.lerpColor(tk.sparkCpu, tk.sparkGpu, 0.55f)
            else -> tk.sparkPwr
        }
    }

    private fun drawMetricPill(c: Canvas, i: Int, perf: PerfSnapshot) {
        val tk = m3.tokens
        val r = layout.metricPills[i]
        val warm = i == PWR_CARD_INDEX
        val text = when (i) {
            0 -> perf.cpuSubText
            1 -> perf.gpuSubText
            2 -> perf.memPercentText
            else -> batteryLabel(perf.batteryPercent)
        }
        val textW = m3.measureText(text, 20f, m3.tfDisplay, 0f, true)
        val pillW = (textW + 22f).coerceAtLeast(52f)
        val pillL = r.right - pillW
        m3.drawPill(
            c, pillL, r.top, r.right, r.bottom,
            if (warm) tk.tertiaryContainer else tk.surfaceContainer,
        )
        m3.drawTextCenter(
            c, text, pillL + pillW * 0.5f, r.centerY() + 7f, 20f,
            if (warm) tk.onTertiaryContainer else tk.onSurfaceVariant,
            m3.tfDisplay, letterSpacing = 0f, tabular = true,
        )
    }

    /** 数值行：38px Display 800 数字 + 20px Medium 单位（两段绘制，不拼接字符串）。 */
    private fun drawMetricNumber(c: Canvas, i: Int, perf: PerfSnapshot) {
        val tk = m3.tokens
        val r = layout.metricCards[i]
        val base = layout.metricNumBaselines[i]

        val num = when (i) {
            0 -> cpuNum(perf)
            1 -> gpuNum(perf)
            2 -> memNum(perf)
            else -> pwrNum(perf)
        }
        val unit = when (i) {
            0 -> S_PCT
            1 -> S_PCT
            2 -> memUnit(perf)
            else -> S_W
        }
        val hasUnit = when (i) {
            0 -> perf.cpuPercent != null
            1 -> perf.gpuPercent != null
            2 -> perf.memTotalGb > 0f
            else -> perf.powerWatts != null
        }

        m3.drawText(
            c, num, r.left + CARD_TEXT_X, base,
            38f, tk.onSurface, m3.tfDisplay, letterSpacing = -0.03f, tabular = true,
        )
        if (hasUnit) {
            val nw = m3.measureText(num, 38f, m3.tfDisplay, -0.03f, true)
            m3.drawText(
                c, unit, r.left + CARD_TEXT_X + nw + 3f, base,
                20f, tk.onSurfaceVariant, m3.tfMedium,
            )
        }
    }

    /** 副文案：分段绘制（不拼接字符串），并裁掉溢出。 */
    private fun drawMetricSub(c: Canvas, i: Int, perf: PerfSnapshot) {
        val tk = m3.tokens
        val card = layout.metricCards[i]
        val base = layout.metricSubBaselines[i]
        val x = card.left + CARD_TEXT_X
        val save = c.save()
        c.clipRect(x, base - 20f, card.right - CARD_TEXT_X, base + 6f)
        when (i) {
            0 -> {
                val cpuLoad = when (val pct = perf.cpuPercent) {
                    null -> S_WHOLE_DEVICE
                    in 0..29 -> S_LOAD_LOW
                    in 30..69 -> S_LOAD_MID
                    else -> S_LOAD_HIGH
                }
                m3.drawText(c, cpuLoad, x, base, 20f, tk.onSurfaceVariant, m3.tfMedium)
            }
            1 -> m3.drawText(
                c, if (perf.gpuModel.isEmpty()) S_GRAPHICS else perf.gpuModel,
                x, base, 20f, tk.onSurfaceVariant, m3.tfMedium,
            )
            2 -> {
                m3.drawText(c, S_AVAIL, x, base, 20f, tk.onSurfaceVariant, m3.tfMedium)
                m3.drawText(
                    c, perf.memAvailText, x + m3.measureText(S_AVAIL, 20f, m3.tfMedium), base,
                    20f, tk.onSurfaceVariant, m3.tfSemiBold,
                )
            }
            else -> {
                val pwrNote = when {
                    perf.powerWatts == null -> S_BATTERY_ONLY
                    perf.isCharging -> S_CHARGING
                    else -> S_DISCHARGING
                }
                m3.drawText(c, pwrNote, x, base, 20f, tk.onSurfaceVariant, m3.tfMedium)
            }
        }
        c.restoreToCount(save)
    }

    private fun drawMetricSpark(c: Canvas, i: Int, perf: PerfSnapshot) {
        val r = layout.metricSparkRects[i]
        val color = toneColor(i)
        val values = when (i) {
            0 -> perf.cpuHistory
            1 -> perf.gpuHistory
            else -> perf.pwrHistory
        }
        val count = when (i) {
            0 -> perf.cpuHistoryCount
            1 -> perf.gpuHistoryCount
            else -> perf.pwrHistoryCount
        }
        if (count < 2) return
        m3.drawSmoothSparkline(
            c, r.left, r.top, r.right, r.bottom, values, count, 0f,
            if (i == PWR_CARD_INDEX) POWER_MAX else 100f, color,
            fillTopColor = m3.withAlpha(color, 0x38),
            fillBottomColor = m3.withAlpha(color, 0x00),
            strokeWidth = 2.4f,
        )
    }

    /** 内存卡底部：M3 分段进度条 + 「详情 ›」44 热区按钮。 */
    private fun drawMemoryFoot(c: Canvas, ui: PanelUiState, perf: PerfSnapshot) {
        val tk = m3.tokens
        val bar = layout.memBarRect
        // 平滑值优先；`< 0f`（尚未初始化）直接取实时占用，首帧就不会画成空条。
        val memP = if (ui.ramBarAnim >= 0f) {
            ui.ramBarAnim.coerceIn(0f, 1f)
        } else {
            (perf.memPercent / 100f).coerceIn(0f, 1f)
        }
        m3.drawSegmentedProgressBar(c, bar.left, bar.top, bar.right, bar.bottom, memP)

        val btn = layout.memDetailBtn
        val pressed = ui.pressedHitKind == PerfBenchLayout.HIT_MEM_DETAIL &&
            ui.pressedHitIndex == PerfBenchLayout.MEM_CARD_INDEX
        val scale = MotionMath.pressScale(
            if (pressed) ui.pressAnim.coerceIn(0f, 1f) else 0f, PRESS_CHIP,
        )
        val save = c.save()
        if (scale < 0.999f) c.scale(scale, scale, btn.centerX(), btn.centerY())
        m3.drawPill(c, btn.left, btn.top, btn.right, btn.bottom, tk.secondaryContainer)
        drawChevronLabel(c, btn, S_DETAIL, tk.onSecondaryContainer, 20f, 18f)
        c.restoreToCount(save)
    }

    /* ==================================================================
     * 温度检测条
     * ================================================================== */

    private fun drawThermalStrip(c: Canvas, ui: PanelUiState, perf: PerfSnapshot) {
        val tk = m3.tokens
        val strip = layout.thermalStrip
        m3.drawTonalCard(
            c, strip.left, strip.top, strip.right, strip.bottom,
            STRIP_RADIUS, tk.surfaceContainerLowest, tk.hairline,
            highlight = true, elevated = true,
        )

        val label = perf.thermalStateLabel
        val hot = label == S_HOT
        val mild = label == S_MILD
        val cool = label == S_COOL

        val ir = layout.thermalIcon
        m3.drawRoundRectRadii(
            c, ir.left, ir.top, ir.right, ir.bottom, 16f, 16f, 16f, 16f,
            when {
                hot -> tk.errorContainer
                cool -> tk.primaryContainer
                else -> tertiaryTrayBg()
            },
        )
        Icons.draw(
            c, Icons.THERMO, ir.centerX(), ir.centerY(), 24f,
            when {
                hot -> tk.onErrorContainer
                cool -> tk.onPrimaryContainer
                else -> tk.tertiary
            },
        )

        m3.drawText(
            c, S_THERMAL_TITLE, layout.thermalTitleX, layout.thermalTitleBaseline,
            22f, tk.onSurface, m3.tfDisplay, letterSpacing = -0.01f,
        )

        val br = layout.thermalBadge
        val badgeFg = when {
            hot -> tk.error
            mild -> tk.tertiary
            else -> tk.primary
        }
        fillPaint.shader = null
        fillPaint.color = badgeFg
        fillPaint.alpha = 255
        c.drawCircle(br.left + 4f, br.centerY(), 4f, fillPaint)
        m3.drawText(c, label, br.left + 18f, br.centerY() + 7f, 20f, badgeFg, m3.tfBold)

        fillPaint.color = tk.outlineVariant
        fillPaint.alpha = m3.alphaOf(tk.outlineVariant)
        c.drawRect(layout.thermalSepX, strip.centerY() - 24f, layout.thermalSepX + 1f, strip.centerY() + 24f, fillPaint)

        val warnC = if (ui.thermalWarnC > 0) ui.thermalWarnC else 70
        for (i in 0 until 4) drawThermalZone(c, ui, i, perf, warnC)

        val trend = layout.thermalTrendBtn
        val trendPressed = ui.pressedHitKind == PerfBenchLayout.HIT_THERMAL_OPEN
        val trendScale = MotionMath.pressScale(
            if (trendPressed) ui.pressAnim.coerceIn(0f, 1f) else 0f, PRESS_CHIP,
        )
        val save = c.save()
        if (trendScale < 0.999f) c.scale(trendScale, trendScale, trend.centerX(), trend.centerY())
        m3.drawPill(
            c, trend.left, trend.top, trend.right, trend.bottom,
            tk.surfaceContainer, tk.hairline,
        )
        drawChevronLabel(c, trend, S_TREND, tk.onSurface, 20f, 20f)
        c.restoreToCount(save)
    }

    /** 温凉态用 primaryContainer，其余热态用低饱和琥珀托盘（对应 `--tone-pwr-bg`）。 */
    private fun tertiaryTrayBg(): Int {
        val tk = m3.tokens
        return if (m3.isDark) {
            m3.lerpColor(tk.surfaceContainerLowest, tk.sparkPwr, 0.16f)
        } else {
            m3.lerpColor(0xFFFFFFFF.toInt(), tk.sparkPwr, 0.17f)
        }
    }

    private fun drawThermalZone(c: Canvas, ui: PanelUiState, i: Int, perf: PerfSnapshot, warnC: Int) {
        val tk = m3.tokens
        val r = layout.thermalZones[i]
        m3.drawRoundRectRadii(
            c, r.left, r.top, r.right, r.bottom,
            18f, 18f, 18f, 18f, tk.surfaceContainerLow, tk.hairline, 1f,
        )

        val temp = when (i) {
            0 -> perf.cpuTempC
            1 -> perf.gpuTempC
            2 -> perf.batteryTempC
            else -> perf.skinTempC
        }
        val text = when (i) {
            0 -> perf.cpuTempText
            1 -> perf.gpuTempText
            2 -> perf.batTempText
            else -> perf.skinTempText
        }
        val hot = temp != null && temp >= warnC
        val mild = temp != null && temp >= warnC - WARN_SPAN

        val base = r.top + 30f
        m3.drawText(c, PerfBenchLayout.ZONE_LABELS[i], r.left + 14f, base, 20f, tk.onSurfaceVariant, m3.tfSemiBold)
        m3.drawTextRight(
            c, text, r.right - 14f, base, 26f,
            when {
                hot -> tk.error
                mild -> tk.tertiary
                else -> tk.onSurface
            },
            m3.tfDisplay, letterSpacing = -0.02f, tabular = true,
        )

        val barT = r.bottom - 15f
        val barB = barT + 7f
        val barL = r.left + 14f
        val barR = r.right - 14f
        m3.drawPill(c, barL, barT, barR, barB, tk.surfaceContainerHigh)
        if (temp != null) {
            // 平滑值优先；未初始化（< 0f）时取实时温度换算值（25..80°C 映射 0..1）。
            val liveP = ((temp - 25f) / 55f).coerceIn(0f, 1f)
            val p = if (ui.thermalBarAnim[i] >= 0f) {
                ui.thermalBarAnim[i].coerceIn(0f, 1f)
            } else {
                liveP
            }
            if (p > 0.02f) {
                m3.drawPill(
                    c, barL, barT, barL + (barR - barL) * p, barB,
                    when {
                        hot -> HOT_FILL
                        mild -> WARM_FILL
                        else -> tk.primary
                    },
                )
            }
        }
    }

    /* ==================================================================
     * 性能选项面板
     * ================================================================== */

    private fun drawOptions(c: Canvas, ui: PanelUiState, state: SystemState) {
        val tk = m3.tokens
        val op = layout.optionsPanel
        m3.drawTonalCard(
            c, op.left, op.top, op.right, op.bottom,
            OPTIONS_RADIUS, tk.surfaceContainer, tk.hairline,
            highlight = true, elevated = false,
        )

        m3.drawText(
            c, S_OPTIONS_TITLE, layout.optTitleX, layout.optTitleBaseline,
            26f, tk.onSurface, m3.tfDisplay, letterSpacing = -0.02f,
        )
        val titleW = m3.measureText(S_OPTIONS_TITLE, 26f, m3.tfDisplay, -0.02f)
        m3.drawText(
            c, S_OPTIONS_HINT, layout.optTitleX + titleW + 12f, layout.optTitleBaseline,
            20f, tk.onSurfaceVariant, m3.tfMedium,
        )

        // 当前摘要胶囊（主色圆点 + 「性能 · 智能 · 120 Hz」）
        val summary = summaryText(state)
        val textW = m3.measureText(summary, 20f, m3.tfSemiBold)
        val pillW = 14f + 8f + 8f + textW + 14f
        val pillR = layout.profilePill.right
        val pillT = op.top + 14f
        val pillL = pillR - pillW
        m3.drawPill(c, pillL, pillT, pillR, pillT + 36f, tk.surfaceContainerLowest, tk.hairline)
        fillPaint.shader = null
        fillPaint.color = tk.primary
        fillPaint.alpha = 255
        c.drawCircle(pillL + 18f, pillT + 18f, 4f, fillPaint)
        m3.drawText(c, summary, pillL + 34f, pillT + 25f, 20f, tk.onSurfaceVariant, m3.tfSemiBold)

        for (i in 0 until 3) {
            val gr = layout.optGroupLabels[i]
            val cy = gr.centerY()
            Icons.draw(c, GROUP_ICONS[i], gr.left + 9f, cy, 18f, tk.onSurfaceVariant)
            m3.drawText(c, GROUP_LABELS[i], gr.left + 25f, cy + 7f, 20f, tk.onSurfaceVariant, m3.tfSemiBold)
        }

        drawSegmentGroup(
            c, ui, layout.perfSegs, PerfBenchLayout.PERF_LABELS, PerfBenchLayout.HIT_PERF_SEG,
            segmentPos(ui.perfModeAnim, PerfBenchLayout.PERF_VALUES, state.perfMode),
        )
        drawSegmentGroup(
            c, ui, layout.fanSegs, PerfBenchLayout.FAN_LABELS, PerfBenchLayout.HIT_FAN_SEG,
            segmentPos(ui.fanModeAnim, PerfBenchLayout.FAN_VALUES, state.fanMode),
        )
        drawSegmentGroup(
            c, ui, layout.refreshSegs, PerfBenchLayout.REFRESH_LABELS, PerfBenchLayout.HIT_REFRESH_SEG,
            segmentPos(ui.refreshAnim, PerfBenchLayout.REFRESH_VALUES, state.refreshHz),
        )
    }

    /**
     * 连续位置解析：`anim >= 0f` 直接用平滑位置；`< 0f`（未初始化哨兵）退回离散值下标。
     * 零分配（只做整数循环与一次浮点夹取）。
     */
    private fun segmentPos(anim: Float, values: IntArray, value: Int): Float {
        val last = values.size - 1
        if (anim >= 0f) return anim.coerceIn(0f, last.toFloat())
        for (i in values.indices) if (values[i] == value) return i.toFloat()
        return 0f
    }

    /**
     * M3 Expressive 联动按钮组（Connected Button Group）的**滑动指示器**版本。
     *
     * 1. 每格先画「未选中」底托（外圆内方 `surfaceContainerLowest` + `hairline` 描边，60 高）；
     * 2. 再按连续位置插值出一颗**带柔和阴影的 `primary` 全胶囊**（跨过 4px 组内缝隙）；
     * 3. 文字 22px，颜色按 `1f - abs(i - pos)` 从 `onSurfaceVariant` 平滑过渡到 `onPrimary`；
     * 4. 按压统一走 [MotionMath.pressScale]。
     */
    private fun drawSegmentGroup(
        c: Canvas,
        ui: PanelUiState,
        rects: Array<BRect>,
        labels: Array<String>,
        hitKind: Int,
        position: Float,
    ) {
        val tk = m3.tokens
        val last = rects.size - 1
        val pos = position.coerceIn(0f, last.toFloat())

        // 1 · 未选中底托（外圆内方；被选中格随滑动靠近自动圆化并淡出，避免白角露出绿胶囊）
        for (i in rects.indices) {
            val r = rects[i]
            val blend = (1f - abs(i - pos)).coerceIn(0f, 1f)
            m3.drawConnectedSegment(c, r.left, r.top, r.right, r.bottom, i == 0, i == last, false, 1f, blend)
        }

        // 2 · 滑动的 primary 全胶囊（相邻两格插值 + 柔和阴影，不创建任何对象）
        val idx0 = floor(pos).toInt().coerceIn(0, last)
        val idx1 = (idx0 + 1).coerceIn(0, last)
        val frac = (pos - idx0).coerceIn(0f, 1f)
        val ra = rects[idx0]
        val rb = rects[idx1]
        val pl = MotionMath.lerp(ra.left, rb.left, frac)
        val pt = MotionMath.lerp(ra.top, rb.top, frac)
        val pr = MotionMath.lerp(ra.right, rb.right, frac)
        val pb = MotionMath.lerp(ra.bottom, rb.bottom, frac)

        val pressedIdx = if (ui.pressedHitKind == hitKind) ui.pressedHitIndex else -1
        val press = if (pressedIdx == idx0 || pressedIdx == idx1) ui.pressAnim.coerceIn(0f, 1f) else 0f
        val scale = MotionMath.pressScale(press, PRESS_SEG)
        val pcx = (pl + pr) * 0.5f
        val pcy = (pt + pb) * 0.5f
        val cap = (pb - pt) * 0.5f
        val save = c.save()
        if (scale < 0.999f) c.scale(scale, scale, pcx, pcy)
        fillPaint.shader = null
        fillPaint.color = tk.shadowCard
        fillPaint.alpha = SHADOW_ALPHA
        c.drawRoundRect(pl - 1.5f, pt + 3f, pr + 1.5f, pb + 4f, cap, cap, fillPaint)
        fillPaint.alpha = 255
        m3.drawPill(c, pl, pt, pr, pb, tk.primary)
        c.restoreToCount(save)

        // 3 · 文字：按接近度平滑换色 + 轻微按压回弹
        for (i in rects.indices) {
            val r = rects[i]
            val w = (1f - abs(i - pos)).coerceIn(0f, 1f)
            val pressI = if (ui.pressedHitKind == hitKind && ui.pressedHitIndex == i) {
                ui.pressAnim.coerceIn(0f, 1f)
            } else {
                0f
            }
            val ts = MotionMath.pressScale(pressI, PRESS_SEG)
            val sv = c.save()
            if (ts < 0.999f) c.scale(ts, ts, r.centerX(), r.centerY())
            m3.drawTextCenter(
                c, labels[i], r.centerX(), r.centerY() + 8f, 22f,
                m3.lerpColor(tk.onSurfaceVariant, tk.onPrimary, w),
                if (w >= 0.55f) m3.tfBold else m3.tfSemiBold,
            )
            c.restoreToCount(sv)
        }
    }

    /* ================================ 工具 ================================ */

    /** 胶囊内「文字 + ›」居中排布（详情 / 趋势共用）。 */
    private fun drawChevronLabel(c: Canvas, r: BRect, label: String, fg: Int, size: Float, icon: Float) {
        val textW = m3.measureText(label, size, m3.tfBold)
        val total = textW + 6f + icon
        val x = r.centerX() - total * 0.5f
        m3.drawText(c, label, x, r.centerY() + 7f, size, fg, m3.tfBold)
        Icons.draw(c, Icons.CHEVRON_RIGHT, x + textW + 6f + icon * 0.5f, r.centerY(), icon, fg)
    }

    private fun refreshLabel(hz: Int): String {
        if (hz == hzKey) return hzTextCache
        hzKey = hz
        hzTextCache = if (hz <= 0) "—" else hz.toString()
        return hzTextCache
    }

    private fun ensureAxis(hz: Int) {
        if (hz == axisKey) return
        axisKey = hz
        axisTopText = hz.toString()
        axisBottomText = (hz / 2).toString()
    }

    private fun batteryLabel(percent: Int): String {
        if (percent == batKey) return batTextCache
        batKey = percent
        batTextCache = if (percent <= 0) "—" else percent.toString() + S_PCT
        return batTextCache
    }

    /** CPU 数值 `42`（单位 `%` 由排版单独绘制）。 */
    private fun cpuNum(perf: PerfSnapshot): String {
        val v = perf.cpuPercent ?: return "—"
        if (v == cpuKey) return cpuNumCache
        cpuKey = v
        cpuNumCache = perf.cpuText.removeSuffix(S_PCT)
        return cpuNumCache
    }

    private fun gpuNum(perf: PerfSnapshot): String {
        val v = perf.gpuPercent ?: return "—"
        if (v == gpuKey) return gpuNumCache
        gpuKey = v
        gpuNumCache = perf.gpuText.removeSuffix(S_PCT)
        return gpuNumCache
    }

    /** 内存数值 `3.4`（单位 `/ 7.2 GB` 由排版单独绘制）。 */
    private fun memNum(perf: PerfSnapshot): String {
        val key = (perf.memUsedGb * 10f).toInt()
        if (key == memUsedKey) return memNumCache
        memUsedKey = key
        memNumCache = perf.memUsedText.removeSuffix(S_GB)
        return memNumCache
    }

    private fun memUnit(perf: PerfSnapshot): String {
        val key = (perf.memTotalGb * 10f).toInt()
        if (key == memTotalKey) return memUnitCache
        memTotalKey = key
        memUnitCache = S_SLASH + perf.memTotalText
        return memUnitCache
    }

    /** 功率数值 `≈2.9`（单位 `W` 由排版单独绘制）。 */
    private fun pwrNum(perf: PerfSnapshot): String {
        val w = perf.powerWatts ?: return "—"
        val key = (abs(w) * 10f).toInt()
        if (key == pwrKey) return pwrNumCache
        pwrKey = key
        pwrNumCache = perf.pwrText.removeSuffix(S_SPACE_W)
        return pwrNumCache
    }

    /** `性能 · 智能 · 120 Hz`：只在用户改设置时重建一次。 */
    private fun summaryText(state: SystemState): String {
        val key = state.perfMode * 100000 + state.fanMode * 1000 + state.refreshHz
        if (key == summaryKey) return summaryCache
        summaryKey = key
        summaryCache = VendorKeys.perfLabel(state.perfMode) + S_DOT +
            VendorKeys.fanLabel(state.fanMode) + S_DOT +
            refreshLabel(state.refreshHz) + S_HZ
        return summaryCache
    }

    private companion object {
        /** `.hero` 圆角 `var(--r-hero)` = 38。 */
        const val HERO_RADIUS = 38f

        /** `.metric-card` / `.thermal-strip` 圆角 `var(--r-card)` = 28。 */
        const val METRIC_RADIUS = 28f
        const val STRIP_RADIUS = 28f

        /** `.options-panel` 圆角 `var(--r-panel)` = 34。 */
        const val OPTIONS_RADIUS = 34f

        /** 卡内文字左内边距（与 `.metric-card{padding:14px 18px 13px}` 一致）。 */
        const val CARD_TEXT_X = 18f

        /** 功率迷你趋势的纵轴上限（W）。 */
        const val POWER_MAX = 16f

        /** 温度告警前的「偏热」过渡带宽（°C）。 */
        const val WARN_SPAN = 6f

        /* ---------------------------- 按压与阴影 ---------------------------- */

        /** 按压最小缩放：曲线切换 0.95 / 联动按钮 0.95 / 小胶囊 0.95。 */
        const val PRESS_TAB = 0.95f
        const val PRESS_SEG = 0.95f
        const val PRESS_CHIP = 0.95f

        /** 滑动胶囊下的柔和阴影 alpha（单层，避免多次全胶囊重绘）。 */
        const val SHADOW_ALPHA = 46

        const val PWR_CARD_INDEX = 3

        /* ------------------------------ Hero 配色 ------------------------------ */

        /** `.status-chip`：白 14% 底 + 白 16% 边；警告态琥珀 20% 底 + 34% 边。 */
        const val CHIP_BG = 0x24FFFFFF
        const val CHIP_BORDER = 0x29FFFFFF
        const val WARN_CHIP_BG = 0x33FFCE82
        const val WARN_CHIP_BORDER = 0x57FFD696

        /** 玻璃分隔线 / 单位徽标 / 曲线盒 / 切换器（全部取自设计稿半透明值）。 */
        const val SEP_COLOR = 0x3DFFFFFF
        const val UNIT_BADGE_BG = 0x14FFFFFF
        const val CHART_BG = 0x1F000000
        const val CHART_BORDER = 0x17FFFFFF
        const val DASH_COLOR = 0x38FFFFFF
        const val REF_LABEL = 0xB8E1FAEE.toInt()
        const val TOGGLE_BG = 0x2E000000
        const val TOGGLE_BORDER = 0x1FFFFFFF

        /** 曲线主色 + 面积渐变 + 末端亮点（原型 `#F4FFF9` / `#9CF2CF` / 纯白）。 */
        const val LINE_COLOR = 0xFFF4FFF9.toInt()
        const val DOT_HALO = 0x479CF2CF
        const val DOT_CORE = 0xFFFFFFFF.toInt()

        /** `.chart-tab.is-active` 的 #F0FBF5 / #034B37。 */
        const val TAB_ACTIVE_BG = 0xFFF0FBF5.toInt()
        const val TAB_ACTIVE_FG = 0xFF034B37.toInt()

        /** `.tz-fill.is-warm` / `.is-hot`。 */
        const val WARM_FILL = 0xFFD98218.toInt()
        const val HOT_FILL = 0xFFD93829.toInt()

        /** Hero 状态点（12 套主题下都清晰）。 */
        val STABLE_DOT = 0xFF7DF5BD.toInt()
        val WARN_DOT = 0xFFFFC266.toInt()
        val NEUTRAL_DOT = 0xB3FFFFFF.toInt()
        val STABLE_INK = 0xFFE2FCEF.toInt()
        val WARN_INK = 0xFFFFE4BD.toInt()

        /* ------------------------------- 文案 ------------------------------- */
        const val S_DOT = " · "
        const val S_HZ = " Hz"
        const val S_PCT = "%"
        const val S_W = "W"
        const val S_GB = " GB"
        const val S_SPACE_W = " W"
        const val S_SLASH = "/ "

        const val S_EYEBROW = "上屏前台帧率"
        const val S_FPS = "FPS"
        const val S_MS_UNIT = "MS"
        const val S_MS = " ms"
        const val S_FRAME_TIME = "帧时间 "
        const val S_TARGET = "目标 "
        const val S_DISPLAY = "Display 0"
        const val S_LAST30 = "最近 30 秒"
        const val S_WAITING = "等待帧呈现采样…"
        const val S_16_7 = "16.7"
        const val S_8_3 = "8.3"

        const val S_STABLE = "稳定"
        const val S_VARY = "波动"
        const val S_STATIC = "静止"
        const val S_NEED_SHIZUKU = "需 Shizuku"
        const val S_NO_SAMPLE = "未采集"

        const val S_AVAIL = "可用 "
        const val S_GRAPHICS = "图形渲染"
        const val S_WHOLE_DEVICE = "整机采样"
        const val S_LOAD_LOW = "轻度负载"
        const val S_LOAD_MID = "中等负载"
        const val S_LOAD_HIGH = "高负载运行"
        const val S_BATTERY_ONLY = "整机电池侧"
        const val S_CHARGING = "充电中 · 整机电池"
        const val S_DISCHARGING = "放电中 · 整机电池"

        const val S_THERMAL_TITLE = "温度检测"
        const val S_COOL = "温凉"
        const val S_HOT = "高热"
        const val S_MILD = "偏热"
        const val S_TREND = "趋势"

        const val S_OPTIONS_TITLE = "性能选项"
        const val S_OPTIONS_HINT = "写入厂商键值 · 即时生效"
        const val S_DETAIL = "详情"

        val STAT_UNITS = arrayOf("FPS", "FPS", "ms")
        val METRIC_TITLES = arrayOf("CPU", "GPU", "内存", "功率")
        val METRIC_ICONS = intArrayOf(Icons.CHIP, Icons.GPU, Icons.RAM, Icons.BOLT)
        val GROUP_LABELS = arrayOf("性能模式", "风扇模式", "刷新率")
        val GROUP_ICONS = intArrayOf(Icons.BOLT, Icons.FAN, Icons.REFRESH)
    }
}
