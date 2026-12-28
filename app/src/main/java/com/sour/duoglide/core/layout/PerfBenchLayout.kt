package com.sour.duoglide.core.layout

/**
 * 页 0 · 性能检测台布局（1280×960 设计坐标，内容区 x 36..1244 / y 106..932，**一屏不滚动**）。
 *
 * 与 `原型/性能检测台/index.html` 的 `#view-perf` 逐像素对齐：
 *
 * ```
 * .stage   padding: 18px 36px 28px   → 内容区 y 从 18 开始
 * .topbar  height 72 + margin 16    → 主体从 y = 106 开始
 * .perf-layout { height: 826; gap: 14 } → 106 + 826 = 932（底部再留 28）
 * ```
 *
 * | 区块 | y | 高 |
 * |------|-----|-----|
 * | Hero 帧率卡 `.hero` | 106..432 | 326 |
 * | 4 张硬件卡 `.metric-grid` | 446..632 | 186 |
 * | 温度检测条 `.thermal-strip` | 646..740 | 94 |
 * | 性能选项 `.options-panel` | 754..932 | 178 |
 *
 * 每块间隔 14，合计 326 + 14 + 186 + 14 + 94 + 14 + 178 = 826。左右边距 36。
 *
 * Hero 内部：`padding: 20px 30px`、`grid-template-columns: 384px 1fr`、`gap: 26`；
 * 右列固定 48 + 10 + 130 + 10 + 88 = 286 = 326 − 40，严丝合缝。
 */
class PerfBenchLayout {

    var w = 1280f
        private set
    var h = 960f
        private set

    /* ------------------------------ Hero 卡 ------------------------------ */

    val hero = BRect()
    val heroLeft = BRect()
    val heroRight = BRect()

    /** 左区：状态胶囊 / 大号 FPS / 规格行 / 数据来源。 */
    val statusChip = BRect()
    var eyebrowBaseline = 0f
        private set
    var fpsBaseline = 0f
        private set

    /** 中文「静止」在 132 高读数行里的垂直居中基线（76px）。 */
    var fpsCjkBaseline = 0f
        private set
    var fpsUnitX = 0f
        private set
    var fpsUnitBaseline = 0f
        private set
    var specsBaseline = 0f
        private set
    var sourceBaseline = 0f
        private set
    var sourceIconX = 0f
        private set

    /** 右区：曲线标题 + 曲线类型切换药丸。 */
    var chartTitleBaseline = 0f
        private set
    val chartUnitBadge = BRect()
    val metricToggle = BRect()
    val metricTabs = Array(2) { BRect() }

    /** `.chart-box` 外壳（圆角 20 玻璃底）。 */
    val chartBox = BRect()

    /** 曲线绘制区（chart-box 内 padding 8 14，右侧再留刻度）。 */
    val chartRect = BRect()
    var chartAxisX = 0f
        private set

    /** 底部 3 张等宽统计玻璃卡。 */
    val statCards = Array(3) { BRect() }
    val statLabelBaselines = FloatArray(3)
    val statValueBaselines = FloatArray(3)

    /* ---------------------------- 4 张指标卡 ---------------------------- */

    val metricCards = Array(4) { BRect() }
    val metricIcons = Array(4) { BRect() }
    val metricPills = Array(4) { BRect() }
    val metricTitleX = FloatArray(4)
    val metricTitleBaselines = FloatArray(4)
    val metricNumBaselines = FloatArray(4)
    val metricSubBaselines = FloatArray(4)

    /** 底部迷你趋势区（索引 2 的内存卡除外，见 [memBarRect] / [memDetailBtn]）。 */
    val metricSparkRects = Array(4) { BRect() }

    /** 内存卡底部特殊拆分：左 M3 分段进度条 + 右「详情 ›」按钮。 */
    val memBarRect = BRect()
    val memDetailBtn = BRect()

    /* ---------------------------- 温度检测条 ---------------------------- */

    val thermalStrip = BRect()
    val thermalIcon = BRect()
    val thermalBadge = BRect()
    var thermalTitleX = 0f
        private set
    var thermalTitleBaseline = 0f
        private set
    var thermalSepX = 0f
        private set
    val thermalZones = Array(4) { BRect() }
    val thermalTrendBtn = BRect()

    /* ---------------------------- 性能选项面板 ---------------------------- */

    val optionsPanel = BRect()
    var optTitleX = 0f
        private set
    var optTitleBaseline = 0f
        private set
    var optHintX = 0f
        private set

    /** 右上摘要胶囊（绘制时按文本实测右对齐，[right] 为准）。 */
    val profilePill = BRect()
    val optGroupLabels = Array(3) { BRect() }

    /** 性能模式 标准 / 性能 / 高性能。 */
    val perfSegs = Array(3) { BRect() }

    /** 风扇模式 关闭 / 安静 / 智能 / 强冷。 */
    val fanSegs = Array(4) { BRect() }

    /** 刷新率 60 / 120 Hz。 */
    val refreshSegs = Array(2) { BRect() }

    /* ================================ 构建 ================================ */

    fun build(w: Float = 1280f, h: Float = 960f) {
        this.w = w
        this.h = h
        val left = PAD
        val right = w - PAD

        /* --------------------------- Hero FPS 卡 --------------------------- */
        hero.set(left, TOP, right, TOP + HERO_H)
        heroLeft.set(left + HERO_PAD_X, hero.top + HERO_PAD_Y, left + HERO_PAD_X + HERO_LEFT_W, hero.bottom - HERO_PAD_Y)
        heroRight.set(heroLeft.right + HERO_GAP, heroLeft.top, right - HERO_PAD_X, heroLeft.bottom)

        // 左区：36 眉题行 / 132 读数行 / 34 规格行 / 底部来源行
        val ey = heroLeft.top                       // 126
        eyebrowBaseline = ey + 26f                  // 152
        statusChip.set(heroLeft.left + STATUS_OFFSET, ey + 1f, heroLeft.left + STATUS_OFFSET + STATUS_W, ey + 35f)

        val fpsTop = ey + 36f + 6f                  // 168
        fpsBaseline = fpsTop + 100f                 // 268
        fpsCjkBaseline = fpsTop + 93f               // 261
        // 122px 的「120」实测 ≈ 200px（tnum + -0.045 字距），单位锚在 214 留 14px 呼吸
        fpsUnitX = heroLeft.left + 214f
        fpsUnitBaseline = fpsBaseline

        specsBaseline = fpsTop + 132f + 10f + 24f   // 334 → 334/335
        sourceBaseline = heroLeft.bottom - 9f       // 403
        sourceIconX = heroLeft.left + 8.5f

        // 右区：48 曲线头 / 130 曲线盒 / 88 统计卡，gap 10
        val ry = heroRight.top
        chartTitleBaseline = ry + 31f               // 157
        chartUnitBadge.set(heroRight.left + 112f, ry + 13f, heroRight.left + 192f, ry + 41f)

        metricToggle.set(heroRight.right - TOGGLE_W, ry, heroRight.right, ry + TOGGLE_H)
        metricTabs[0].set(metricToggle.left + 2f, metricToggle.top + 2f, metricToggle.left + 2f + TAB_W0, metricToggle.bottom - 2f)
        metricTabs[1].set(metricTabs[0].right + TOGGLE_GAP, metricTabs[0].top, metricTabs[0].right + TOGGLE_GAP + TAB_W1, metricTabs[0].bottom)

        chartBox.set(heroRight.left, ry + TOGGLE_H + 10f, heroRight.right, ry + TOGGLE_H + 10f + CHART_H)
        chartRect.set(
            chartBox.left + CHART_PAD_X,
            chartBox.top + CHART_PAD_Y,
            chartBox.right - CHART_PAD_X - CHART_AXIS_W,
            chartBox.top + CHART_PAD_Y + CHART_PLOT_H,
        )
        chartAxisX = chartRect.right + 10f

        val statTop = chartBox.bottom + 10f         // 324
        val statW = (heroRight.width() - 2f * STAT_GAP) / 3f
        for (i in 0 until 3) {
            val l = heroRight.left + i * (statW + STAT_GAP)
            statCards[i].set(l, statTop, l + statW, heroRight.bottom)
            statLabelBaselines[i] = statTop + 26f
            statValueBaselines[i] = statTop + 66f
        }

        /* --------------------------- 4 张指标卡 --------------------------- */
        val contentW = right - left
        val cardW = (contentW - 3f * CARD_GAP) / 4f
        for (i in 0 until 4) {
            val l = left + i * (cardW + CARD_GAP)
            val t = METRICS_TOP
            val r = l + cardW
            metricCards[i].set(l, t, r, t + METRIC_H)
            // 顶行高 34：36×36 图标托盘（比行高 2px，视觉居中）
            metricIcons[i].set(l + CARD_PAD_X, t + CARD_PAD_Y - 1f, l + CARD_PAD_X + 36f, t + CARD_PAD_Y + 35f)
            metricTitleX[i] = l + CARD_PAD_X + 36f + 10f
            metricTitleBaselines[i] = t + CARD_PAD_Y + 24f
            metricPills[i].set(r - CARD_PAD_X - PILL_W, t + CARD_PAD_Y + 1f, r - CARD_PAD_X, t + CARD_PAD_Y + 33f)
            metricNumBaselines[i] = t + CARD_PAD_Y + 76f
            metricSubBaselines[i] = t + CARD_PAD_Y + 101f
            metricSparkRects[i].set(l + CARD_PAD_X, t + METRIC_H - 51f, r - CARD_PAD_X, t + METRIC_H - 19f)
        }
        // 内存卡（索引 2）底部：分段进度条 + 「详情 ›」44 高热区
        val memCard = metricCards[MEM_CARD_INDEX]
        memDetailBtn.set(
            memCard.right - CARD_PAD_X - MEM_DETAIL_W,
            memCard.bottom - 57f,
            memCard.right - CARD_PAD_X,
            memCard.bottom - 13f,
        )
        memBarRect.set(
            memCard.left + CARD_PAD_X,
            memDetailBtn.centerY() - 6f,
            memDetailBtn.left - 12f,
            memDetailBtn.centerY() + 6f,
        )

        /* --------------------------- 温度检测条 --------------------------- */
        thermalStrip.set(left, THERMAL_TOP, right, THERMAL_TOP + THERMAL_H)
        thermalIcon.set(left + STRIP_PAD_X, thermalStrip.centerY() - 24f, left + STRIP_PAD_X + 48f, thermalStrip.centerY() + 24f)
        thermalTitleX = thermalIcon.right + 12f
        thermalTitleBaseline = thermalStrip.centerY() - 5f
        thermalBadge.set(thermalTitleX, thermalStrip.centerY() + 1f, thermalTitleX + 120f, thermalStrip.centerY() + 27f)
        thermalSepX = thermalTitleX + 106f

        thermalTrendBtn.set(right - STRIP_PAD_X - TREND_W, thermalStrip.centerY() - 26f, right - STRIP_PAD_X, thermalStrip.centerY() + 26f)
        val zoneL = thermalSepX + 19f
        val zoneR = thermalTrendBtn.left - 18f
        val zoneW = (zoneR - zoneL - 3f * ZONE_GAP) / 4f
        for (i in 0 until 4) {
            val l = zoneL + i * (zoneW + ZONE_GAP)
            thermalZones[i].set(l, thermalStrip.centerY() - 34f, l + zoneW, thermalStrip.centerY() + 34f)
        }

        /* --------------------------- 性能选项面板 --------------------------- */
        optionsPanel.set(left, OPTIONS_TOP, right, OPTIONS_TOP + OPTIONS_H)
        optTitleX = left + PANEL_PAD_X
        optTitleBaseline = optionsPanel.top + PANEL_PAD_T + 26f      // 795
        optHintX = optTitleX + 116f
        profilePill.set(optionsPanel.right - PANEL_PAD_X - 300f, optionsPanel.top + PANEL_PAD_T - 1f, optionsPanel.right - PANEL_PAD_X, optionsPanel.top + PANEL_PAD_T + 35f)

        val innerL = optionsPanel.left + PANEL_PAD_X
        val innerR = optionsPanel.right - PANEL_PAD_X
        val unit = (innerR - innerL - 2f * COL_GAP) / COL_RATIO_SUM
        val colW0 = unit * COL_RATIO_PERF
        val colW1 = unit * COL_RATIO_FAN
        val colW2 = unit * COL_RATIO_REFRESH
        val col0L = innerL
        val col1L = col0L + colW0 + COL_GAP
        val col2L = col1L + colW1 + COL_GAP
        val labelTop = optionsPanel.top + PANEL_PAD_T + 34f + 10f      // 813
        for (i in 0 until 3) {
            val l = when (i) { 0 -> col0L; 1 -> col1L; else -> col2L }
            val cw = when (i) { 0 -> colW0; 1 -> colW1; else -> colW2 }
            optGroupLabels[i].set(l, labelTop, l + cw, labelTop + 24f)
        }
        val segTop = labelTop + 31f                                    // 844
        val segBottom = segTop + SEG_H
        val perfW = (colW0 - 2 * SEG_GAP) / 3f
        for (i in 0 until 3) {
            val l = col0L + i * (perfW + SEG_GAP)
            perfSegs[i].set(l, segTop, l + perfW, segBottom)
        }
        val fanW = (colW1 - 3 * SEG_GAP) / 4f
        for (i in 0 until 4) {
            val l = col1L + i * (fanW + SEG_GAP)
            fanSegs[i].set(l, segTop, l + fanW, segBottom)
        }
        val refreshW = (colW2 - SEG_GAP) / 2f
        for (i in 0 until 2) {
            val l = col2L + i * (refreshW + SEG_GAP)
            refreshSegs[i].set(l, segTop, l + refreshW, segBottom)
        }
    }

    /* ================================ 命中 ================================ */

    /**
     * 统一命中。整条 [thermalStrip]（含 4 个热区小块与「趋势 ›」）都返回
     * [HIT_THERMAL_OPEN]——温度详情弹层的入口不区分点在哪。
     */
    fun hitTest(x: Float, y: Float, out: Hit): Boolean {
        out.clear()
        if (metricTabs[0].contains(x, y)) {
            out.set(HIT_METRIC_TAB, 0, 0)
            return true
        }
        if (metricTabs[1].contains(x, y)) {
            out.set(HIT_METRIC_TAB, 1, 1)
            return true
        }
        for (i in 0 until 3) {
            if (perfSegs[i].contains(x, y)) {
                out.set(HIT_PERF_SEG, i, PERF_VALUES[i])
                return true
            }
        }
        for (i in 0 until 4) {
            if (fanSegs[i].contains(x, y)) {
                out.set(HIT_FAN_SEG, i, FAN_VALUES[i])
                return true
            }
        }
        for (i in 0 until 2) {
            if (refreshSegs[i].contains(x, y)) {
                out.set(HIT_REFRESH_SEG, i, REFRESH_VALUES[i])
                return true
            }
        }
        if (memDetailBtn.contains(x, y)) {
            out.set(HIT_MEM_DETAIL, MEM_CARD_INDEX, 0)
            return true
        }
        if (thermalStrip.contains(x, y)) {
            out.set(HIT_THERMAL_OPEN, 0, 0)
            return true
        }
        return false
    }

    companion object {
        const val PAD = 36f

        /** 主体起点：18（stage padding）+ 72（topbar）+ 16（margin）。 */
        const val TOP = 106f
        const val HERO_H = 326f
        const val HERO_LEFT_W = 384f
        const val HERO_GAP = 26f
        const val HERO_PAD_X = 30f
        const val HERO_PAD_Y = 20f

        /** 眉题「上屏前台帧率」22px × 6 字 = 132，+12 间距后接状态胶囊。 */
        const val STATUS_OFFSET = 144f
        const val STATUS_W = 120f

        /** `.chart-toggle`：2px padding + 76 + 2 + 96。 */
        const val TOGGLE_W = 178f
        const val TOGGLE_H = 48f
        const val TOGGLE_GAP = 2f
        const val TAB_W0 = 76f
        const val TAB_W1 = 96f

        const val CHART_H = 130f
        const val CHART_PAD_X = 14f
        const val CHART_PAD_Y = 8f

        /** 曲线绘制区高度（原型 `#fpsChart` 的 `height: 112px`）。 */
        const val CHART_PLOT_H = 112f

        /** 曲线右侧留给 20px 参考数字的宽度。 */
        const val CHART_AXIS_W = 50f
        const val STAT_GAP = 14f

        const val METRICS_TOP = 446f
        const val METRIC_H = 186f
        const val CARD_GAP = 16f
        const val CARD_PAD_X = 18f
        const val CARD_PAD_Y = 14f
        const val PILL_W = 104f
        const val MEM_CARD_INDEX = 2
        const val MEM_DETAIL_W = 96f

        const val THERMAL_TOP = 646f
        const val THERMAL_H = 94f
        const val STRIP_PAD_X = 20f
        const val TREND_W = 102f
        const val ZONE_GAP = 12f

        const val OPTIONS_TOP = 754f
        const val OPTIONS_H = 178f
        const val PANEL_PAD_X = 24f
        const val PANEL_PAD_T = 15f
        const val COL_GAP = 22f
        const val COL_RATIO_PERF = 1.06f
        const val COL_RATIO_FAN = 1.42f
        const val COL_RATIO_REFRESH = 0.76f
        const val COL_RATIO_SUM = COL_RATIO_PERF + COL_RATIO_FAN + COL_RATIO_REFRESH

        /** Connected Button Group：3 组按钮共用同一条 y 基线（高 60）。 */
        const val SEG_TOP = 844f
        const val SEG_H = 60f

        /** 组内微缝隙——Connected Button Group 的标志性 4px。 */
        const val SEG_GAP = 4f

        /* ------------------------------- 命中种类 ------------------------------- */
        const val HIT_NONE = 0
        const val HIT_METRIC_TAB = 1
        const val HIT_MEM_DETAIL = 2
        const val HIT_THERMAL_OPEN = 3
        const val HIT_PERF_SEG = 4
        const val HIT_FAN_SEG = 5
        const val HIT_REFRESH_SEG = 6

        /* ------------------------------- 业务取值 ------------------------------- */
        val PERF_VALUES = intArrayOf(0, 1, 2)
        val FAN_VALUES = intArrayOf(0, 1, 4, 5)
        val REFRESH_VALUES = intArrayOf(60, 120)

        val METRIC_TAB_LABELS = arrayOf("帧率", "帧时间")
        val PERF_LABELS = arrayOf("标准", "性能", "高性能")
        val FAN_LABELS = arrayOf("关闭", "安静", "智能", "强冷")
        val REFRESH_LABELS = arrayOf("60 Hz", "120 Hz")
        val CARD_TITLES = arrayOf("CPU", "GPU", "内存", "功率")
        val ZONE_LABELS = arrayOf("CPU", "GPU", "电池", "机身")
        val STAT_LABELS = arrayOf("平均帧率", "1% Low", "帧抖动")
    }
}
