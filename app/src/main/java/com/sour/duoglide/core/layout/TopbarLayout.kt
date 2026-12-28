package com.sour.duoglide.core.layout

import com.sour.duoglide.core.system.SystemState
import kotlin.math.max

/**
 * 所有 M3 控制中心布局共用的命中结果载体（零分配：调用方持有一个实例反复复用）。
 *
 * - [kind]：[TopbarLayout.HIT_NAV] / [PerfBenchLayout.HIT_PERF_SEG] 等布局自有常量
 * - [index]：同一组内的序号（导航段 0..2、快捷磁贴 0..6、列表行 0..n）
 * - [value]：业务语义值（目标页 0|1|2、风扇模式 0|1|4|5、刷新率 60|120…）
 */
class Hit {
    var kind = 0
    var index = 0
    var value = 0

    fun set(k: Int, i: Int, v: Int) {
        kind = k
        index = i
        value = v
    }

    fun clear() {
        kind = 0
        index = 0
        value = 0
    }

    val hit: Boolean get() = kind != 0
}

/**
 * 控制中心公共顶栏布局（1280×960 设计坐标）。
 *
 * 与 `原型/性能检测台/index.html` 的 `.stage` / `.topbar` **逐像素对齐**：
 *
 * ```
 * .stage  { padding: 18px 36px 28px }   → 内容区从 y = 18 开始
 * .topbar { height: 72px; margin-bottom: 16px }
 *         → 顶栏占 y 18..90，垂直中线 y = 54；页面主体从 y = 106 开始
 * ```
 *
 * ```
 * ┌─────────── y=18 ──────────────────────────────────────────────┐
 * │ [▣44] DuoGlide │ 20:52      [性能][控制][通知]      [实时·暂停][◐][✕] │ 72 高
 * └─────────── y=90 ──────────────────────────────────────────────┘
 * ```
 *
 * - 左（x = [PAD] 36）：44×44 品牌标 `brandMark` → 14 → 26px 品牌字 `brandX`
 *   → 14 → 1×22 分隔线 `brandSep` → 14 → 22px 等宽时钟 `clockX`
 * - 中：**按字体实测宽度动态推导**的胶囊导航条 `navContainer`（高 64、内 padding 5、
 *   gap 4，垂直居中于 y = 54，绝对居中于 w/2），内含 3 颗 52 高 tab `nav[i]`
 * - 右（right = w - [PAD]，从右往左、间距 [GAP] 10）：`close` 52 → `themeBtn` 52
 *   → `samplePill`（高 52，宽度按「实时 · 暂停」/「采样已暂停」两种文案实测取大者）
 *
 * 徽标宽度会改变第三颗 tab（通知）的宽度，因此 [setUnread] 单独负责导航条重排；
 * 采样药丸的左右两态宽度由 [sampleLiveW] / [samplePausedW] 暴露给画笔。
 *
 * 全部热区 ≥ 44px。纯 Kotlin，文字宽度由外部 `measure` 注入，可 JVM 单测。
 */
class TopbarLayout {

    var w = 1280f
        private set
    var height = HEIGHT
        private set

    /* ------------------------------ 左侧 ------------------------------ */

    /** 44×44 品牌标（圆角 15 的双屏图标托盘）。 */
    val brandMark = BRect()

    /** 品牌字左边界（= brandMark.right + 14）。 */
    var brandX = PAD
        private set
    var brandBaseline = CENTER_Y + 9f
        private set
    var brandText = BRAND_TEXT
        private set

    /** 品牌与时钟之间的 1×22 分隔线（垂直居中于 y = 54）。 */
    val brandSep = BRect()

    var clockX = 0f
        private set
    var clockBaseline = CENTER_Y + 8f
        private set
    var clockText = ""
        private set

    /* ------------------------------ 中部 ------------------------------ */

    val navContainer = BRect()
    val nav = Array(3) { BRect() }
    var navLabelBaseline = CENTER_Y + 8f
        private set

    /* ------------------------------ 右侧 ------------------------------ */

    val samplePill = BRect()

    /** 运行态 8×8 状态圆点（呼吸光晕由画笔追加）。 */
    val sampleDot = BRect()
    var sampleTextX = 0f
        private set
    var sampleBaseline = CENTER_Y + 7f
        private set

    /** 运行态「实时 · 暂停」药丸宽度（右对齐于 [samplePill].right）。 */
    var sampleLiveW = 0f
        private set

    /** 暂停态药丸宽度（右对齐于 [samplePill].right）。 */
    var samplePausedW = 0f
        private set

    /** 运行态尾部 pause 图标的中心 x。 */
    var samplePauseIconX = 0f
        private set

    /** 暂停态头部 pause 图标的中心 x。 */
    var samplePausedIconX = 0f
        private set
    var samplePausedTextX = 0f
        private set

    /** 暂停态实际采用的文案（宽度不足时退回短文案）。 */
    var samplePausedLabel = S_PAUSED
        private set

    val themeBtn = BRect()
    val close = BRect()

    /* --------------------------- 旧字段（兼容） --------------------------- */

    /*
     * 旧契约保留：状态灯与电量被收成零尺寸（不可见），时钟字段指向左上角时钟。
     */
    val chips = Array(3) { BRect() }
    val batteryBar = BRect()
    var batteryTextRight = 0f
        private set
    var batteryTextBaseline = 0f
        private set
    var clockTimeX = 0f
        private set
    var clockTimeBaseline = 0f
        private set
    var clockDateX = 0f
        private set
    var clockDateBaseline = 0f
        private set

    /** 复用探针，保证 [hitNav] 兼容入口零分配。 */
    private val probe = Hit()

    /* ----------------------------- 重排缓存 ----------------------------- */
    private var builtW = 1280f
    private var builtTime = ""
    private var builtBattery = ""
    private var builtBadgeText = ""

    /* ================================ 构建 ================================ */

    /** 新入口：只要宽度与时钟文本。 */
    fun build(w: Float, timeText: String, measure: (String, Float, Int) -> Float) =
        build(w, "", timeText, "", measure)

    /** 兼容入口：电量 / 日期文案仍被接收，但不再产生可见块。 */
    fun build(
        w: Float,
        batteryText: String,
        timeText: String,
        dateText: String,
        measure: (String, Float, Int) -> Float,
    ) {
        this.w = w
        this.clockText = timeText
        this.builtW = w
        this.builtTime = timeText
        this.builtBattery = batteryText

        /* -------------------- 左侧：品牌标 → 品牌字 → 分隔线 → 时钟 -------------------- */
        brandMark.set(PAD, CENTER_Y - BRAND_MARK / 2f, PAD + BRAND_MARK, CENTER_Y + BRAND_MARK / 2f)
        // 品牌字有 -0.025em 字距，测量闭包不带字距：按字距补偿后再定位分隔线。
        val nameW = measure(brandText, BRAND_SIZE, FONT_SANS_BOLD) -
            BRAND_SIZE * 0.025f * (brandText.length - 1).coerceAtLeast(0)
        brandX = brandMark.right + LEFT_GAP
        brandBaseline = CENTER_Y + 9f
        val sepX = brandX + nameW + LEFT_GAP
        brandSep.set(sepX, CENTER_Y - 11f, sepX + 1f, CENTER_Y + 11f)
        clockX = brandSep.right + LEFT_GAP
        clockBaseline = CENTER_Y + 8f

        /* ------------------------- 右侧：关闭 / 主题 / 采样 ------------------------- */
        val right = w - PAD
        val btnTop = CENTER_Y - CIRCLE / 2f
        close.set(right - CIRCLE, btnTop, right, btnTop + CIRCLE)
        themeBtn.set(close.left - GAP - CIRCLE, btnTop, close.left - GAP, btnTop + CIRCLE)

        /* ------------------------- 中部：动态宽度胶囊导航 ------------------------- */
        buildNav(w, measure, if (builtBadgeText.isEmpty()) "" else builtBadgeText)
        buildSample(w, measure)

        /* ------------------------- 旧字段（不可见占位） ------------------------- */
        for (i in 0 until 3) chips[i].set(0f, 0f, 0f, 0f)
        batteryBar.set(0f, 0f, 0f, 0f)
        batteryTextRight = 0f
        batteryTextBaseline = 0f
        clockTimeX = clockX
        clockTimeBaseline = clockBaseline
        clockDateX = clockX
        clockDateBaseline = clockBaseline + 20f
    }

    /**
     * 未读数变化时重排导航条（徽标宽度直接决定第三颗 tab 的宽度）。
     *
     * 只在「有无徽标 / 徽标文案」变化时重算：稳态每帧调用零开销。
     */
    fun setUnread(count: Int, badgeText: String, measure: (String, Float, Int) -> Float) {
        val text = if (count > 0) badgeText else ""
        if (text == builtBadgeText) return
        builtBadgeText = text
        buildNav(builtW, measure, text)
        // 采样药丸的短文案判定依赖 navContainer.right，导航条变了要跟着重排。
        buildSample(builtW, measure)
    }

    /** 导航条：3 颗 tab 的内容宽度实测 + 内 padding 5 / gap 4，整条绝对居中。 */
    private fun buildNav(w: Float, measure: (String, Float, Int) -> Float, badgeText: String) {
        val hasBadge = badgeText.isNotEmpty()
        val badgeW = if (hasBadge) {
            max(NAV_BADGE_MIN_W, measure(badgeText, NAV_BADGE_FONT, FONT_SANS_BOLD) + NAV_BADGE_PAD * 2f)
        } else {
            0f
        }

        val tabW = FloatArray(3)
        var total = NAV_PAD * 2f + NAV_GAP * 2f + 2f
        for (i in 0 until 3) {
            var tw = NAV_TAB_PAD * 2f + NAV_ICON + NAV_ICON_GAP +
                measure(NAV_LABELS[i], NAV_FONT, FONT_SANS_BOLD)
            if (i == 2 && hasBadge) tw += NAV_ICON_GAP + badgeW
            tabW[i] = tw
            total += tw
        }

        val navLeft = (w - total) / 2f
        navContainer.set(navLeft, NAV_TOP, navLeft + total, NAV_TOP + NAV_H)
        val tabTop = CENTER_Y - NAV_BTN_H / 2f
        var x = navLeft + NAV_PAD
        for (i in 0 until 3) {
            nav[i].set(x, tabTop, x + tabW[i], tabTop + NAV_BTN_H)
            x += tabW[i] + NAV_GAP
        }
        navLabelBaseline = CENTER_Y + 8f
    }

    /** 采样药丸：两种文案各算一次宽度，取大者作为热区；绘制时按当前态右对齐。 */
    private fun buildSample(w: Float, measure: (String, Float, Int) -> Float) {
        val right = themeBtn.left - GAP
        val liveTextW = measure(S_LIVE, SAMPLE_FONT, FONT_SANS_BOLD)
        sampleLiveW = PILL_PAD_L + DOT + PILL_GAP + liveTextW + PILL_GAP + PILL_ICON + PILL_PAD_R

        val longW = PILL_PAD_L + PILL_ICON + PILL_GAP + measure(S_PAUSED, SAMPLE_FONT, FONT_SANS_BOLD) + PILL_PAD_R
        val shortW = PILL_PAD_L + PILL_ICON + PILL_GAP + measure(S_PAUSED_SHORT, SAMPLE_FONT, FONT_SANS_BOLD) + PILL_PAD_R
        // 长文案若会顶到导航条（留 24px 呼吸）就退回「已暂停」。
        samplePausedLabel = if (right - longW > navContainer.right + 24f) S_PAUSED else S_PAUSED_SHORT
        samplePausedW = if (samplePausedLabel == S_PAUSED) longW else shortW

        val pillW = max(sampleLiveW, samplePausedW)
        val top = CENTER_Y - SAMPLE_H / 2f
        samplePill.set(right - pillW, top, right, top + SAMPLE_H)

        // 运行态：dot + 文案 + 尾部 pause 图标
        val liveLeft = right - sampleLiveW
        sampleDot.set(
            liveLeft + PILL_PAD_L, CENTER_Y - DOT / 2f,
            liveLeft + PILL_PAD_L + DOT, CENTER_Y + DOT / 2f,
        )
        sampleTextX = liveLeft + PILL_PAD_L + DOT + PILL_GAP
        sampleBaseline = CENTER_Y + 7f
        samplePauseIconX = right - PILL_PAD_R - PILL_ICON / 2f

        // 暂停态：头部 pause 图标 + 文案
        val pausedLeft = right - samplePausedW
        samplePausedIconX = pausedLeft + PILL_PAD_L + PILL_ICON / 2f
        samplePausedTextX = pausedLeft + PILL_PAD_L + PILL_ICON + PILL_GAP
    }

    /* ================================ 命中 ================================ */

    /**
     * 统一命中：导航 → 采样药丸 → 主题 → 关闭（四者几何互不重叠，顺序仅决定优先级）。
     *
     * @return 是否命中任何可交互块；未命中时 `out.kind == [HIT_NONE]`
     */
    fun hitTest(x: Float, y: Float, out: Hit): Boolean {
        out.clear()
        for (i in 0 until 3) {
            if (nav[i].contains(x, y)) {
                out.set(HIT_NAV, i, NAV_PAGES[i])
                return true
            }
        }
        if (samplePill.contains(x, y)) {
            out.set(HIT_SAMPLE, 0, 0)
            return true
        }
        if (themeBtn.contains(x, y)) {
            out.set(HIT_THEME, 0, 0)
            return true
        }
        if (close.contains(x, y)) {
            out.set(HIT_CLOSE, 0, 0)
            return true
        }
        return false
    }

    /**
     * 兼容入口：返回命中的目标页（[PagerRules.PAGE_PERF] / [PagerRules.PAGE_CONTROL] /
     * [PagerRules.PAGE_NOTIFS]），未命中返回 -1。
     */
    fun hitNav(x: Float, y: Float, hit: ConsoleLayout.Hit? = null): Int {
        if (!hitTest(x, y, probe) || probe.kind != HIT_NAV) return -1
        if (hit != null) {
            hit.kind = HIT_NAV
            hit.index = probe.index
            hit.value = probe.value
        }
        return probe.value
    }

    fun hitClose(x: Float, y: Float): Boolean = close.contains(x, y)

    companion object {
        const val PAD = 36f
        const val PAD_L = PAD
        const val PAD_R = PAD

        /** 顶栏底边（`.topbar` 18 + 72）。 */
        const val HEIGHT = 90f

        /** 页面主体起点（18 + 72 + 16），性能台等页面按它排版。 */
        const val CONTENT_TOP = 106f

        /** 顶栏视觉中线（18 + 72/2）。 */
        const val CENTER_Y = 54f

        /* -------------------------------- 左侧 -------------------------------- */
        const val BRAND_MARK = 50f
        const val BRAND_TEXT = "DuoGlide"
        const val BRAND_SIZE = 28f

        /** `.brand-cluster` 的 gap：14。 */
        const val LEFT_GAP = 14f

        /* -------------------------------- 中部 -------------------------------- */
        /** 设计稿估算宽度；运行时按字体实测动态推导（见 [buildNav]）。 */
        const val NAV_W = 424f
        const val NAV_H = 68f
        const val NAV_TOP = 20f
        const val NAV_BTN_H = 58f
        const val NAV_PAD = 5f
        const val NAV_GAP = 4f

        /** `.nav-tab`：左右 padding 26、图标 24、图标文字间距 9、文字 23。 */
        const val NAV_TAB_PAD = 26f
        const val NAV_ICON = 24f
        const val NAV_ICON_GAP = 9f
        const val NAV_FONT = 23f

        /** `.nav-badge`：min-width 26、高 26、左右 7、18px Display 800。 */
        const val NAV_BADGE_MIN_W = 26f
        const val NAV_BADGE_PAD = 7f
        const val NAV_BADGE_FONT = 18f

        /* -------------------------------- 右侧 -------------------------------- */
        /** `.circle-btn`：58×58。 */
        const val CLOSE = 58f
        const val THEME = 58f
        const val CIRCLE = 58f
        const val GAP = 10f

        /** `.sample-pill`：高 58、左 padding 18、右 padding 20、gap 10。 */
        const val SAMPLE_H = 58f
        const val SAMPLE_FONT = 21f
        const val PILL_PAD_L = 18f
        const val PILL_PAD_R = 20f
        const val PILL_GAP = 10f
        const val PILL_ICON = 20f

        /** `.sample-dot`：8px。 */
        const val DOT = 8f

        /** 设计稿估算宽度（实际按文案实测，见 [buildSample]）。 */
        const val SAMPLE_W = 176f

        /** 采样药丸文案（与 `syncSampling()` 一致）。 */
        const val S_LIVE = "实时 · 暂停"
        const val S_PAUSED = "采样已暂停"
        const val S_PAUSED_SHORT = "已暂停"

        /* ------------------------------- 命中种类 ------------------------------- */
        const val HIT_NONE = 0
        const val HIT_NAV = 1
        const val HIT_SAMPLE = 2
        const val HIT_THEME = 3
        const val HIT_CLOSE = 4

        /* --------------------------------- 字体 --------------------------------- */
        const val FONT_SANS = 0
        const val FONT_SANS_BOLD = 1
        const val FONT_MONO = 3
        const val FONT_MONO_BOLD = 4

        /** 导航页码（下标即导航段序号）。 */
        val NAV_PAGES = intArrayOf(PagerRules.PAGE_PERF, PagerRules.PAGE_CONTROL, PagerRules.PAGE_NOTIFS)
        val NAV_LABELS = arrayOf("性能", "控制", "通知")

        /** 旧画笔使用的序号前缀（已不使用，保留兼容）。 */
        val NAV_IDX = arrayOf("01", "02", "03")

        fun statusFor(page: Int): SystemState? = null
    }
}
