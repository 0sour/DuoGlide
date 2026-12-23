package com.sour.duoglide.core.layout

import com.sour.duoglide.core.system.SystemState

/**
 * 控制台公共顶栏布局（设计像素 1280×960，y 0..88）。
 * 对应原型 `.console-topbar`：品牌 + 页导航（通知 / 控制台 / 全部控制）+ 时钟 + 状态灯 + 电量 + 关闭。
 * 所有页面共用；纯 Kotlin，文字宽度由外部 measure 注入，可单测命中区域。
 */
class TopbarLayout {

    var w = 1280f
        private set
    var height = 88f
        private set

    val close = BRect()
    val navContainer = BRect()
    val nav = Array(3) { BRect() }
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

    fun build(w: Float, batteryText: String, timeText: String, dateText: String, measure: (String, Float, Int) -> Float) {
        this.w = w
        val rightEdge = w - PAD_R

        // 关闭按钮
        close.set(rightEdge - CLOSE, (height - CLOSE) / 2f, rightEdge, (height + CLOSE) / 2f)

        // 电量：bar 44×22 + 8 + 文本
        val batW = measure(batteryText, 22f, FONT_MONO_BOLD)
        val batTextLeft = close.left - 16f - batW
        batteryTextRight = close.left - 16f
        batteryTextBaseline = height / 2f + 8f
        batteryBar.set(batTextLeft - 8f - 44f, height / 2f - 11f, batTextLeft - 8f, height / 2f + 11f)

        // 状态灯 3 × 40，间距 8
        val chipsW = 40f * 3 + 8f * 2
        val chipsLeft = batteryBar.left - 16f - chipsW
        for (i in 0 until 3) {
            val l = chipsLeft + i * 48f
            chips[i].set(l, height / 2f - 20f, l + 40f, height / 2f + 20f)
        }

        // 时钟 + 日期
        val timeW = measure(timeText, 30f, FONT_MONO_BOLD)
        val dateW = measure(dateText, 16f, FONT_SANS)
        val clockRight = chipsLeft - 16f
        clockTimeX = clockRight - dateW - 8f - timeW
        clockTimeBaseline = height / 2f + 10f
        clockDateX = clockRight - dateW
        clockDateBaseline = height / 2f + 6f

        // 页导航：品牌右侧到右侧块之间居中
        val brandRight = PAD_L + 52f + 12f + maxOf(
            measure("DUOGLIDE", 24f, FONT_SANS_BOLD) + 20f,
            measure("PERFORMANCE CONSOLE", 10.5f, FONT_MONO) + 14f,
        )
        val labels = arrayOf("通知", "控制台", "全部控制")
        val idxs = arrayOf("01", "02", "03")
        val widths = FloatArray(3)
        var total = 10f
        for (i in 0 until 3) {
            widths[i] = 18f + measure(idxs[i], 13f, FONT_MONO_BOLD) + 8f + measure(labels[i], 24f, FONT_SANS_BOLD) + 18f
            total += widths[i] + if (i < 2) 4f else 0f
        }
        val availL = brandRight + 14f
        val availR = clockTimeX - 14f
        val centered = availL + (availR - availL - total) / 2f
        val start = centered.coerceIn(availL, maxOf(availL, availR - total))
        navContainer.set(start, (height - 76f) / 2f, start + total, (height + 76f) / 2f)
        var x = start + 5f
        val by = (height - 64f) / 2f
        for (i in 0 until 3) {
            nav[i].set(x, by, x + widths[i], by + 64f)
            x += widths[i] + 4f
        }
    }

    /** 返回命中页面（[PagerRules.PAGE_NOTIFS] / PAGE_MAIN / PAGE_CONSOLE），未命中 -1。 */
    fun hitNav(x: Float, y: Float, hit: ConsoleLayout.Hit? = null): Int {
        val ids = intArrayOf(PagerRules.PAGE_NOTIFS, PagerRules.PAGE_MAIN, PagerRules.PAGE_CONSOLE)
        for (i in 0 until 3) {
            if (nav[i].contains(x, y)) {
                hit?.kind = HIT_NAV
                hit?.index = i
                hit?.value = ids[i]
                return ids[i]
            }
        }
        return -1
    }

    fun hitClose(x: Float, y: Float): Boolean = close.contains(x, y)

    companion object {
        const val PAD_L = 26f
        const val PAD_R = 26f
        const val CLOSE = 64f
        const val HEIGHT = 100f

        const val HIT_NAV = 90
        const val FONT_SANS = 0
        const val FONT_SANS_BOLD = 1
        const val FONT_MONO = 3
        const val FONT_MONO_BOLD = 4

        val NAV_PAGES = intArrayOf(PagerRules.PAGE_NOTIFS, PagerRules.PAGE_MAIN, PagerRules.PAGE_CONSOLE)
        val NAV_LABELS = arrayOf("通知", "控制台", "全部控制")
        val NAV_IDX = arrayOf("01", "02", "03")

        fun statusFor(page: Int): SystemState? = null
    }
}
