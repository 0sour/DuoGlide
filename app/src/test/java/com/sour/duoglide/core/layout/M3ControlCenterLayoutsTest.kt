package com.sour.duoglide.core.layout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Android 16 Material 3 Expressive 控制中心布局回归测试（1280×960 设计坐标）。
 *
 * 覆盖 5 个页面布局 + 7 个弹层，统一校验三件事：
 * 1. 所有矩形严格落在 `0..1280 × 0..960` 内，无负宽高；
 * 2. 关键同级组件零重叠，主要按钮触控高度 ≥ 44px；
 * 3. 每一项命中测试都返回预期的 kind / index / value。
 */
class M3ControlCenterLayoutsTest {

    private val measure: (String, Float, Int) -> Float = { s, size, _ -> s.length * size * 0.6f }

    /* ============================== 断言工具 ============================== */

    private fun assertInside(r: BRect, name: String) {
        assertTrue("$name 左越界: ${r.left}", r.left >= 0f)
        assertTrue("$name 上越界: ${r.top}", r.top >= 0f)
        assertTrue("$name 右越界: ${r.right}", r.right <= 1280f)
        assertTrue("$name 下越界: ${r.bottom}", r.bottom <= 960f)
        assertTrue("$name 负宽: ${r.width()}", r.width() >= 0f)
        assertTrue("$name 负高: ${r.height()}", r.height() >= 0f)
    }

    private fun assertTouch(r: BRect, name: String, minH: Float = 44f) {
        assertTrue("$name 触控高 ${r.height()} < $minH", r.height() >= minH)
    }

    private fun assertOutside(a: BRect, b: BRect, name: String) {
        assertFalse("$name 不应重叠: ${a.left},${a.top},${a.right},${a.bottom} × ${b.left},${b.top},${b.right},${b.bottom}", a.overlaps(b))
    }

    private fun assertLeftOf(a: BRect, b: BRect, name: String) {
        assertTrue("$name: ${a.right} 应 <= ${b.left}", a.right <= b.left)
    }

    /* ================================ 顶栏 ================================ */

    @Test
    fun topbar_geometryAndTouchTargets() {
        val tb = TopbarLayout()
        tb.build(1280f, "20:52", measure)

        assertEquals(1280f, tb.w, 0.01f)
        assertEquals(TopbarLayout.HEIGHT, tb.height, 0.01f)

        // 顶栏：高 72、底边 90（height），视觉中线 54，主体从 106 起
        assertEquals(72f, TopbarLayout.HEIGHT - 18f, 0.01f)
        assertEquals(TopbarLayout.HEIGHT - 36f, TopbarLayout.CENTER_Y, 0.01f)
        assertEquals(54f, TopbarLayout.CENTER_Y, 0.01f)
        assertEquals(90f, tb.height, 0.01f)
        assertEquals(TopbarLayout.HEIGHT + 16f, TopbarLayout.CONTENT_TOP, 0.01f)

        // 左：50 品牌标（36..86）→ 14 → 28px 品牌字（x = 100）→ 分隔线 → 时钟
        assertEquals(TopbarLayout.PAD + TopbarLayout.BRAND_MARK + TopbarLayout.LEFT_GAP, tb.brandX, 0.01f)
        assertEquals(100f, tb.brandX, 0.01f)
        assertEquals(TopbarLayout.PAD, tb.brandMark.left, 0.01f)
        assertEquals(TopbarLayout.PAD + TopbarLayout.BRAND_MARK, tb.brandMark.right, 0.01f)
        assertEquals(TopbarLayout.CENTER_Y, tb.brandMark.centerY(), 0.01f)
        assertTrue("分隔线应在品牌右侧", tb.brandSep.left > tb.brandX)
        assertEquals("分隔线高 22", 22f, tb.brandSep.height(), 0.01f)
        assertEquals("分隔线垂直居中", TopbarLayout.CENTER_Y, tb.brandSep.centerY(), 0.01f)
        assertTrue("时钟应在分隔线右侧", tb.clockX > tb.brandSep.right)
        assertTrue("时钟不得压到导航条", tb.clockX < tb.navContainer.left)

        // 中：宽度按 3 颗 tab 实测文本推导，绝对居中；容器 68 高、内含 58 高 tab
        assertEquals(TopbarLayout.NAV_H, tb.navContainer.height(), 0.01f)
        assertEquals(TopbarLayout.NAV_TOP, tb.navContainer.top, 0.01f)
        assertEquals(TopbarLayout.NAV_TOP + TopbarLayout.NAV_H, tb.navContainer.bottom, 0.01f)
        assertEquals(20f, tb.navContainer.top, 0.01f)
        assertEquals(88f, tb.navContainer.bottom, 0.01f)
        assertEquals(TopbarLayout.CENTER_Y, tb.navContainer.centerY(), 0.01f)
        assertEquals(640f, tb.navContainer.centerX(), 0.01f)
        assertEquals(
            "导航条 = 内边距 + 3 颗 tab + 间隙",
            // 源码在两侧内边距与两段间隙之外还有 2px 呼吸量
            tb.nav[2].right - tb.nav[0].left + TopbarLayout.NAV_PAD * 2f + 2f,
            tb.navContainer.width(),
            0.01f,
        )
        assertEquals(TopbarLayout.NAV_PAD, tb.nav[0].left - tb.navContainer.left, 0.01f)
        // 源码在右侧多留 2px 呼吸量（total = NAV_PAD*2 + NAV_GAP*2 + 2 + ΣtabW）
        assertEquals(TopbarLayout.NAV_PAD + 2f, tb.navContainer.right - tb.nav[2].right, 0.01f)
        assertTrue("动态导航条不应宽于设计估算", tb.navContainer.width() <= TopbarLayout.NAV_W + 0.01f)
        for (i in 0 until 3) {
            val n = tb.nav[i]
            assertEquals("nav$i 应为 52 高", TopbarLayout.NAV_BTN_H, n.height(), 0.01f)
            assertTrue("nav$i 应在容器内", n.left >= tb.navContainer.left && n.right <= tb.navContainer.right)
            assertTrue("nav$i 应在容器内", n.top >= tb.navContainer.top && n.bottom <= tb.navContainer.bottom)
            if (i > 0) assertLeftOf(tb.nav[i - 1], n, "nav 顺序")
            assertTouch(n, "nav$i")
        }

        // 右：samplePill（高 52、宽动态）→ theme(52) → close(52)，间距 10，统一垂直居中
        assertEquals(1244f, tb.close.right, 0.01f)
        assertEquals(TopbarLayout.CIRCLE, tb.close.width(), 0.01f)
        assertEquals(TopbarLayout.CIRCLE, tb.close.height(), 0.01f)
        assertEquals(TopbarLayout.CIRCLE, tb.themeBtn.width(), 0.01f)
        assertEquals(TopbarLayout.CIRCLE, tb.themeBtn.height(), 0.01f)
        assertEquals("药丸宽取两种文案的较大者", maxOf(tb.sampleLiveW, tb.samplePausedW), tb.samplePill.width(), 0.01f)
        assertEquals(TopbarLayout.SAMPLE_H, tb.samplePill.height(), 0.01f)
        assertEquals(TopbarLayout.GAP, tb.close.left - tb.themeBtn.right, 0.01f)
        assertEquals(TopbarLayout.GAP, tb.themeBtn.left - tb.samplePill.right, 0.01f)
        assertLeftOf(tb.themeBtn, tb.close, "theme 在 close 左侧")
        assertLeftOf(tb.samplePill, tb.themeBtn, "sample 在 theme 左侧")
        assertTrue("药丸不得压到导航条", tb.samplePill.left > tb.navContainer.right)
        assertEquals(TopbarLayout.CENTER_Y, tb.close.centerY(), 0.01f)
        assertEquals(tb.close.centerY(), tb.themeBtn.centerY(), 0.01f)
        assertEquals(tb.close.centerY(), tb.samplePill.centerY(), 0.01f)

        // 全部在画布内 + 热区 ≥ 44
        for ((name, r) in listOf(
            "navContainer" to tb.navContainer,
            "nav0" to tb.nav[0],
            "nav1" to tb.nav[1],
            "nav2" to tb.nav[2],
            "brandMark" to tb.brandMark,
            "samplePill" to tb.samplePill,
            "themeBtn" to tb.themeBtn,
            "close" to tb.close,
            "brandSep" to tb.brandSep,
        )) assertInside(r, name)
        for ((name, r) in listOf(
            "nav0" to tb.nav[0],
            "nav1" to tb.nav[1],
            "nav2" to tb.nav[2],
            "samplePill" to tb.samplePill,
            "themeBtn" to tb.themeBtn,
            "close" to tb.close,
        )) assertTouch(r, name)
    }

    @Test
    fun topbar_hitsAndBackwardCompatibleNav() {
        val tb = TopbarLayout()
        tb.build(1280f, "20:52", measure)
        val hit = Hit()

        for (i in 0 until 3) {
            assertTrue(tb.hitTest(tb.nav[i].centerX(), tb.nav[i].centerY(), hit))
            assertEquals(TopbarLayout.HIT_NAV, hit.kind)
            assertEquals(i, hit.index)
            assertEquals(TopbarLayout.NAV_PAGES[i], hit.value)
        }
        tb.hitTest(tb.nav[0].centerX(), tb.nav[0].centerY(), hit)
        assertEquals(PagerRules.PAGE_PERF, hit.value)
        tb.hitTest(tb.nav[1].centerX(), tb.nav[1].centerY(), hit)
        assertEquals(PagerRules.PAGE_CONTROL, hit.value)
        tb.hitTest(tb.nav[2].centerX(), tb.nav[2].centerY(), hit)
        assertEquals(PagerRules.PAGE_NOTIFS, hit.value)

        assertTrue(tb.hitTest(tb.samplePill.centerX(), tb.samplePill.centerY(), hit))
        assertEquals(TopbarLayout.HIT_SAMPLE, hit.kind)
        assertTrue(tb.hitTest(tb.themeBtn.centerX(), tb.themeBtn.centerY(), hit))
        assertEquals(TopbarLayout.HIT_THEME, hit.kind)
        assertTrue(tb.hitTest(tb.close.centerX(), tb.close.centerY(), hit))
        assertEquals(TopbarLayout.HIT_CLOSE, hit.kind)
        assertTrue(tb.hitClose(tb.close.centerX(), tb.close.centerY()))
        assertFalse(tb.hitClose(tb.nav[0].centerX(), tb.nav[0].centerY()))

        // 空白处不命中
        assertFalse(tb.hitTest(900f, 10f, hit))
        assertEquals(TopbarLayout.HIT_NONE, hit.kind)

        // 兼容入口：返回目标页并回填 ConsoleLayout.Hit
        val legacy = ConsoleLayout.Hit()
        assertEquals(PagerRules.PAGE_NOTIFS, tb.hitNav(tb.nav[2].centerX(), tb.nav[2].centerY(), legacy))
        assertEquals(TopbarLayout.HIT_NAV, legacy.kind)
        assertEquals(2, legacy.index)
        assertEquals(-1, tb.hitNav(900f, 10f, legacy))
    }

    /* ============================== 性能检测台 ============================== */

    @Test
    fun perfBench_gridIsNonOverlappingAndFitsOneScreen() {
        val lay = PerfBenchLayout()
        lay.build(1280f, 960f)

        // Hero 卡：y 106..432（高 326），内容区 36..1244
        assertEquals(36f, lay.hero.left, 0.01f)
        assertEquals(1244f, lay.hero.right, 0.01f)
        assertEquals(PerfBenchLayout.TOP, lay.hero.top, 0.01f)
        assertEquals(106f, lay.hero.top, 0.01f)
        assertEquals(PerfBenchLayout.HERO_H, lay.hero.height(), 0.01f)
        assertEquals(326f, lay.hero.height(), 0.01f)
        assertEquals(432f, lay.hero.bottom, 0.01f)
        assertTrue("heroLeft 应在 hero 内", lay.heroLeft.left > lay.hero.left && lay.heroLeft.top > lay.hero.top)
        assertTrue("heroRight 应在 hero 内", lay.heroRight.right < lay.hero.right)
        assertLeftOf(lay.heroLeft, lay.heroRight, "左右分区")
        assertTrue("左右分区等高", kotlin.math.abs(lay.heroLeft.height() - lay.heroRight.height()) < 0.01f)

        // 曲线类型切换
        assertEquals("切换药丸贴 heroRight 顶部", lay.heroRight.top, lay.metricToggle.top, 0.01f)
        assertEquals(lay.heroRight.right, lay.metricToggle.right, 0.01f)
        assertEquals(2, lay.metricTabs.size)
        for (i in 0 until 2) {
            assertTrue("metricTab$i 高 >= 44", lay.metricTabs[i].height() >= 44f)
            assertTrue(lay.metricTabs[i].top >= lay.metricToggle.top && lay.metricTabs[i].bottom <= lay.metricToggle.bottom)
        }
        assertLeftOf(lay.metricTabs[0], lay.metricTabs[1], "metricTab 顺序")

        // 曲线画布 + 右侧刻度留白（chart-box 内 padding 8 14，绘制区高 112）
        assertTrue("曲线画布顶在 175..195", lay.chartRect.top in 175f..200f)
        assertEquals(PerfBenchLayout.CHART_PLOT_H, lay.chartRect.height(), 0.01f)
        assertTrue("曲线画布高 >= 110", lay.chartRect.height() >= 110f)
        assertTrue("曲线画布应在切换药丸下方", lay.chartRect.top >= lay.metricToggle.bottom)
        assertTrue("画布右侧应留刻度区", lay.chartRect.right <= lay.heroRight.right - 60f)
        assertTrue("刻度文字在画布右外侧", lay.chartAxisX > lay.chartRect.right)

        // 3 张等宽统计卡（324..412，高 88）
        for (i in 0 until 3) {
            assertEquals("statCard$i 高", 88f, lay.statCards[i].height(), 0.01f)
            assertEquals("statCard$i 底部对齐 heroRight", lay.heroRight.bottom, lay.statCards[i].bottom, 0.01f)
            if (i > 0) assertLeftOf(lay.statCards[i - 1], lay.statCards[i], "statCard 顺序")
        }

        // 4 张硬件指标卡：290 宽 × 186 高，y 446..632
        for (i in 0 until 4) {
            val c = lay.metricCards[i]
            val expectW = (lay.hero.width() - 3f * PerfBenchLayout.CARD_GAP) / 4f
            assertEquals("metricCard$i 宽", expectW, c.width(), 0.01f)
            assertEquals("metricCard$i 宽", 290f, c.width(), 0.01f)
            assertEquals("metricCard$i 高", PerfBenchLayout.METRIC_H, c.height(), 0.01f)
            assertEquals("metricCard$i 高", 186f, c.height(), 0.01f)
            assertEquals("metricCard$i 顶", PerfBenchLayout.METRICS_TOP, c.top, 0.01f)
            assertEquals("metricCard$i 顶", 446f, c.top, 0.01f)
            if (i > 0) {
                assertEquals("metricCard 间距 16", 16f, c.left - lay.metricCards[i - 1].right, 0.01f)
                assertOutside(lay.metricCards[i - 1], c, "metricCard 相邻")
            }
            // 卡内：图标 / 胶囊 / 趋势区都在卡内且互不重叠
            assertTrue(lay.metricIcons[i].left > c.left)
            assertTrue(lay.metricPills[i].right < c.right)
            assertTrue(lay.metricTitleX[i] > lay.metricIcons[i].right)
            assertTrue("数值基线在标题下方", lay.metricNumBaselines[i] > lay.metricTitleBaselines[i])
            assertTrue("副文案基线在数值下方", lay.metricSubBaselines[i] > lay.metricNumBaselines[i])
            assertTrue(lay.metricSparkRects[i].bottom <= c.bottom)
            if (i != PerfBenchLayout.MEM_CARD_INDEX) {
                assertTrue("spark 高 >= 30", lay.metricSparkRects[i].height() >= 30f)
            }
        }

        // 内存卡底部拆分：分段进度条 + 「详情 ›」（96 宽 × 44 高）
        val memCard = lay.metricCards[PerfBenchLayout.MEM_CARD_INDEX]
        assertEquals(PerfBenchLayout.MEM_DETAIL_W, lay.memDetailBtn.width(), 0.01f)
        assertEquals(96f, lay.memDetailBtn.width(), 0.01f)
        assertTrue("详情按钮热区 >= 44", lay.memDetailBtn.width() >= 44f)
        assertEquals(44f, lay.memDetailBtn.height(), 0.01f)
        assertTrue("memDetailBtn 在卡内", lay.memDetailBtn.right <= memCard.right && lay.memDetailBtn.bottom <= memCard.bottom)
        assertLeftOf(lay.memBarRect, lay.memDetailBtn, "进度条在详情按钮左侧")
        assertEquals(12f, lay.memBarRect.height(), 0.01f)
        assertOutside(lay.memBarRect, lay.memDetailBtn, "进度条与详情按钮")

        // 温度条：y 646..740（高 94）
        assertEquals(PerfBenchLayout.THERMAL_H, lay.thermalStrip.height(), 0.01f)
        assertEquals(94f, lay.thermalStrip.height(), 0.01f)
        assertEquals(PerfBenchLayout.THERMAL_TOP, lay.thermalStrip.top, 0.01f)
        assertEquals(646f, lay.thermalStrip.top, 0.01f)
        assertEquals(740f, lay.thermalStrip.bottom, 0.01f)
        for (i in 0 until 4) {
            assertEquals("zone$i 高", 68f, lay.thermalZones[i].height(), 0.01f)
            assertTrue("zone$i 在温度条内", lay.thermalZones[i].top >= lay.thermalStrip.top && lay.thermalZones[i].bottom <= lay.thermalStrip.bottom)
            if (i > 0) assertLeftOf(lay.thermalZones[i - 1], lay.thermalZones[i], "zone 顺序")
        }
        assertTrue("趋势按钮在温度条右侧", lay.thermalTrendBtn.left > lay.thermalZones[3].right)
        assertTrue(lay.thermalTrendBtn.height() >= 48f)
        assertTrue(lay.thermalTrendBtn.right <= lay.thermalStrip.right)
        assertTrue("温度图标在左区", lay.thermalIcon.right < lay.thermalZones[0].left)
        assertTrue("温度标题在图标右侧", lay.thermalTitleX > lay.thermalIcon.right)

        // 性能选项面板：y 754..932（高 178）
        assertEquals(PerfBenchLayout.OPTIONS_TOP, lay.optionsPanel.top, 0.01f)
        assertEquals(754f, lay.optionsPanel.top, 0.01f)
        assertEquals(PerfBenchLayout.OPTIONS_H, lay.optionsPanel.height(), 0.01f)
        assertEquals(178f, lay.optionsPanel.height(), 0.01f)
        assertEquals(932f, lay.optionsPanel.bottom, 0.01f)
        for (i in 0 until 3) {
            val seg = lay.perfSegs[i]
            assertEquals("perfSeg 高", PerfBenchLayout.SEG_H, seg.height(), 0.01f)
            assertEquals("perfSeg 高", 60f, seg.height(), 0.01f)
            assertEquals("perfSeg 顶", PerfBenchLayout.SEG_TOP, seg.top, 0.01f)
            assertEquals("perfSeg 顶", 844f, seg.top, 0.01f)
            assertTrue("perfSeg 在面板内", seg.bottom <= lay.optionsPanel.bottom && seg.left >= lay.optionsPanel.left)
            if (i > 0) {
                assertEquals("组内 4px 微缝隙", 4f, seg.left - lay.perfSegs[i - 1].right, 0.01f)
            }
        }
        for (i in 0 until 4) {
            assertEquals("fanSeg 高", PerfBenchLayout.SEG_H, lay.fanSegs[i].height(), 0.01f)
            if (i > 0) assertEquals("fan 组内 4px", 4f, lay.fanSegs[i].left - lay.fanSegs[i - 1].right, 0.01f)
        }
        for (i in 0 until 2) {
            assertEquals("refreshSeg 高", PerfBenchLayout.SEG_H, lay.refreshSegs[i].height(), 0.01f)
            if (i > 0) assertEquals("refresh 组内 4px", 4f, lay.refreshSegs[i].left - lay.refreshSegs[i - 1].right, 0.01f)
        }
        // 三组列宽比例 1.06 : 1.42 : 0.76
        val w0 = lay.perfSegs[2].right - lay.perfSegs[0].left
        val w1 = lay.fanSegs[3].right - lay.fanSegs[0].left
        val w2 = lay.refreshSegs[1].right - lay.refreshSegs[0].left
        assertEquals(PerfBenchLayout.COL_RATIO_PERF / PerfBenchLayout.COL_RATIO_FAN, w0 / w1, 0.01f)
        assertEquals(PerfBenchLayout.COL_RATIO_FAN / PerfBenchLayout.COL_RATIO_REFRESH, w1 / w2, 0.01f)
        assertTrue("列间距 20", lay.fanSegs[0].left - lay.perfSegs[2].right >= 20f)
        assertTrue("列间距 20", lay.refreshSegs[0].left - lay.fanSegs[3].right >= 20f)

        // 全部在画布内
        for ((name, r) in perfRects(lay)) assertInside(r, name)
        // 主要按钮 ≥ 44
        assertTouch(lay.memDetailBtn, "memDetailBtn")
        assertTouch(lay.thermalTrendBtn, "thermalTrendBtn")
        for (i in 0 until 2) assertTouch(lay.metricTabs[i], "metricTab$i")
        for (i in 0 until 3) assertTouch(lay.perfSegs[i], "perfSeg$i")
        for (i in 0 until 4) assertTouch(lay.fanSegs[i], "fanSeg$i")
        for (i in 0 until 2) assertTouch(lay.refreshSegs[i], "refreshSeg$i")
    }

    @Test
    fun perfBench_hitsReturnExpectedKindIndexValue() {
        val lay = PerfBenchLayout()
        lay.build(1280f, 960f)
        val hit = Hit()

        assertTrue(lay.hitTest(lay.metricTabs[0].centerX(), lay.metricTabs[0].centerY(), hit))
        assertEquals(PerfBenchLayout.HIT_METRIC_TAB, hit.kind)
        assertEquals(0, hit.value)
        assertTrue(lay.hitTest(lay.metricTabs[1].centerX(), lay.metricTabs[1].centerY(), hit))
        assertEquals(1, hit.value)

        assertTrue(lay.hitTest(lay.memDetailBtn.centerX(), lay.memDetailBtn.centerY(), hit))
        assertEquals(PerfBenchLayout.HIT_MEM_DETAIL, hit.kind)
        assertEquals(PerfBenchLayout.MEM_CARD_INDEX, hit.index)

        // 温度条任意位置（左区图标、热区小块、趋势按钮）都开趋势弹层
        assertTrue(lay.hitTest(lay.thermalStrip.left + 10f, lay.thermalStrip.centerY(), hit))
        assertEquals(PerfBenchLayout.HIT_THERMAL_OPEN, hit.kind)
        assertTrue(lay.hitTest(lay.thermalZones[2].centerX(), lay.thermalZones[2].centerY(), hit))
        assertEquals(PerfBenchLayout.HIT_THERMAL_OPEN, hit.kind)
        assertTrue(lay.hitTest(lay.thermalTrendBtn.centerX(), lay.thermalTrendBtn.centerY(), hit))
        assertEquals(PerfBenchLayout.HIT_THERMAL_OPEN, hit.kind)

        for (i in 0 until 3) {
            assertTrue(lay.hitTest(lay.perfSegs[i].centerX(), lay.perfSegs[i].centerY(), hit))
            assertEquals(PerfBenchLayout.HIT_PERF_SEG, hit.kind)
            assertEquals(i, hit.index)
            assertEquals(PerfBenchLayout.PERF_VALUES[i], hit.value)
        }
        assertEquals(0, lay.hitTest(lay.perfSegs[0].centerX(), lay.perfSegs[0].centerY(), hit).let { hit.value })
        assertEquals(1, lay.hitTest(lay.perfSegs[1].centerX(), lay.perfSegs[1].centerY(), hit).let { hit.value })
        assertEquals(2, lay.hitTest(lay.perfSegs[2].centerX(), lay.perfSegs[2].centerY(), hit).let { hit.value })

        for (i in 0 until 4) {
            assertTrue(lay.hitTest(lay.fanSegs[i].centerX(), lay.fanSegs[i].centerY(), hit))
            assertEquals(PerfBenchLayout.HIT_FAN_SEG, hit.kind)
            assertEquals(i, hit.index)
            assertEquals(PerfBenchLayout.FAN_VALUES[i], hit.value)
        }
        // 智能 = 4 / 强冷 = 5（厂商键值，不是序号）
        assertEquals(1, lay.hitTest(lay.fanSegs[1].centerX(), lay.fanSegs[1].centerY(), hit).let { hit.value })
        assertEquals(4, lay.hitTest(lay.fanSegs[2].centerX(), lay.fanSegs[2].centerY(), hit).let { hit.value })
        assertEquals(5, lay.hitTest(lay.fanSegs[3].centerX(), lay.fanSegs[3].centerY(), hit).let { hit.value })

        for (i in 0 until 2) {
            assertTrue(lay.hitTest(lay.refreshSegs[i].centerX(), lay.refreshSegs[i].centerY(), hit))
            assertEquals(PerfBenchLayout.HIT_REFRESH_SEG, hit.kind)
            assertEquals(PerfBenchLayout.REFRESH_VALUES[i], hit.value)
        }
        assertEquals(60, lay.hitTest(lay.refreshSegs[0].centerX(), lay.refreshSegs[0].centerY(), hit).let { hit.value })
        assertEquals(120, lay.hitTest(lay.refreshSegs[1].centerX(), lay.refreshSegs[1].centerY(), hit).let { hit.value })

        // 空白（面板与画布之间的留白）不命中
        assertFalse(lay.hitTest(700f, 940f, hit))
        assertEquals(PerfBenchLayout.HIT_NONE, hit.kind)
    }

    private fun perfRects(lay: PerfBenchLayout): List<Pair<String, BRect>> {
        val out = ArrayList<Pair<String, BRect>>(40)
        out.add("hero" to lay.hero)
        out.add("heroLeft" to lay.heroLeft)
        out.add("heroRight" to lay.heroRight)
        out.add("statusChip" to lay.statusChip)
        out.add("chartUnitBadge" to lay.chartUnitBadge)
        out.add("metricToggle" to lay.metricToggle)
        out.add("metricTab0" to lay.metricTabs[0])
        out.add("metricTab1" to lay.metricTabs[1])
        out.add("chartRect" to lay.chartRect)
        for (i in 0 until 3) out.add("statCard$i" to lay.statCards[i])
        for (i in 0 until 4) {
            out.add("metricCard$i" to lay.metricCards[i])
            out.add("metricIcon$i" to lay.metricIcons[i])
            out.add("metricPill$i" to lay.metricPills[i])
            out.add("metricSpark$i" to lay.metricSparkRects[i])
        }
        out.add("memBarRect" to lay.memBarRect)
        out.add("memDetailBtn" to lay.memDetailBtn)
        out.add("thermalStrip" to lay.thermalStrip)
        out.add("thermalIcon" to lay.thermalIcon)
        out.add("thermalBadge" to lay.thermalBadge)
        out.add("thermalTrendBtn" to lay.thermalTrendBtn)
        for (i in 0 until 4) out.add("thermalZone$i" to lay.thermalZones[i])
        out.add("optionsPanel" to lay.optionsPanel)
        for (i in 0 until 3) out.add("optGroupLabel$i" to lay.optGroupLabels[i])
        for (i in 0 until 3) out.add("perfSeg$i" to lay.perfSegs[i])
        for (i in 0 until 4) out.add("fanSeg$i" to lay.fanSegs[i])
        for (i in 0 until 2) out.add("refreshSeg$i" to lay.refreshSegs[i])
        return out
    }

    /* ============================== 全部控制 ============================== */

    @Test
    fun controlPage_twoColumnGridFitsOneScreen() {
        val lay = ControlPageLayout()
        lay.build(1280f, 960f)

        // 左栏三卡：36..492（456 宽），高 254 / 312 / 228
        assertEquals(ControlPageLayout.PAD, lay.briCard.left, 0.01f)
        assertEquals(ControlPageLayout.PAD + ControlPageLayout.LEFT_W, lay.briCard.right, 0.01f)
        assertEquals(492f, lay.briCard.right, 0.01f)
        assertEquals(ControlPageLayout.TOP, lay.briCard.top, 0.01f)
        assertEquals(106f, lay.briCard.top, 0.01f)
        assertEquals(ControlPageLayout.BRI_H, lay.briCard.height(), 0.01f)
        assertEquals(254f, lay.briCard.height(), 0.01f)
        assertEquals(ControlPageLayout.VOL_TOP, lay.volCard.top, 0.01f)
        assertEquals(376f, lay.volCard.top, 0.01f)
        assertEquals(ControlPageLayout.VOL_H, lay.volCard.height(), 0.01f)
        assertEquals(312f, lay.volCard.height(), 0.01f)
        assertEquals(ControlPageLayout.MEDIA_TOP, lay.mediaCard.top, 0.01f)
        assertEquals(704f, lay.mediaCard.top, 0.01f)
        assertEquals(ControlPageLayout.MEDIA_H, lay.mediaCard.height(), 0.01f)
        assertEquals(228f, lay.mediaCard.height(), 0.01f)
        assertEquals(932f, lay.mediaCard.bottom, 0.01f)
        assertOutside(lay.briCard, lay.volCard, "亮度卡与音量卡")
        assertOutside(lay.volCard, lay.mediaCard, "音量卡与媒体卡")
        assertEquals("左栏 16px 间距", 16f, lay.volCard.top - lay.briCard.bottom, 0.01f)
        assertEquals("左栏 16px 间距", 16f, lay.mediaCard.top - lay.volCard.bottom, 0.01f)

        // 亮度卡内部
        for (i in 0 until 3) {
            assertEquals("briChannel$i 高", ControlPageLayout.CHAN_BTN_H, lay.briChannels[i].height(), 0.01f)
            assertTrue("briChannel$i 在卡内", lay.briChannels[i].right <= lay.briCard.right)
            if (i > 0) assertLeftOf(lay.briChannels[i - 1], lay.briChannels[i], "briChannel 顺序")
            assertTouch(lay.briChannels[i], "briChannel$i")
            assertEquals("briChannel$i 宽 68", ControlPageLayout.CHAN_BTN_W, lay.briChannels[i].width(), 0.01f)
        }
        assertEquals(ControlPageLayout.SLIDER_H, lay.briSlider.height(), 0.01f)
        assertEquals(54f, lay.briSlider.height(), 0.01f)
        assertEquals(ControlPageLayout.CARD_PAD, lay.briCard.right - lay.briSlider.right, 0.01f)
        // 「屏幕校准」入口已并入右栏工具卡，本页只保留零尺寸兼容字段
        assertEquals(0f, lay.calBtn.width(), 0.01f)
        assertEquals(0f, lay.calBtn.height(), 0.01f)

        // 音量卡内部
        for (i in 0 until 2) {
            assertEquals("volChannel$i 高", ControlPageLayout.CHAN_BTN_H, lay.volChannels[i].height(), 0.01f)
            if (i > 0) assertLeftOf(lay.volChannels[i - 1], lay.volChannels[i], "volChannel 顺序")
            assertLeftOf(lay.volChannels[i], lay.muteBtn, "频道在静音键左侧")
            assertTouch(lay.volChannels[i], "volChannel$i")
        }
        assertEquals(ControlPageLayout.MUTE, lay.muteBtn.width(), 0.01f)
        assertEquals(50f, lay.muteBtn.width(), 0.01f)
        assertEquals(ControlPageLayout.MUTE, lay.muteBtn.height(), 0.01f)
        assertEquals(ControlPageLayout.SLIDER_H, lay.volSlider.height(), 0.01f)
        for (i in 0 until 3) {
            assertEquals("audioRoute$i 高", ControlPageLayout.ROUTE_BTN_H, lay.audioRoutes[i].height(), 0.01f)
            if (i > 0) assertLeftOf(lay.audioRoutes[i - 1], lay.audioRoutes[i], "route 顺序")
            assertTouch(lay.audioRoutes[i], "audioRoute$i")
        }
        assertTrue("路由行在滑杆下方", lay.audioRoutes[0].top > lay.volSlider.bottom)
        assertTrue("路由行在卡内", lay.audioRoutes[2].right <= lay.volCard.right)

        // 媒体卡内部
        assertEquals(ControlPageLayout.SEEK_H, lay.mediaSeekBar.height(), 0.01f)
        assertEquals(ControlPageLayout.SKIP_W, lay.mediaPrev.width(), 0.01f)
        assertEquals(ControlPageLayout.SKIP_H, lay.mediaPrev.height(), 0.01f)
        assertEquals(48f, lay.mediaPrev.height(), 0.01f)
        assertEquals(ControlPageLayout.PLAY, lay.mediaPlay.width(), 0.01f)
        assertEquals(ControlPageLayout.PLAY, lay.mediaPlay.height(), 0.01f)
        assertEquals(62f, lay.mediaPlay.width(), 0.01f)
        assertEquals(ControlPageLayout.SKIP_W, lay.mediaNext.width(), 0.01f)
        // 播放键在媒体卡右上角，上一首/下一首在左下角（不再同一条水平线上）
        assertEquals(lay.mediaCard.right - ControlPageLayout.MEDIA_PAD_X, lay.mediaPlay.right, 0.01f)
        assertEquals(lay.mediaCard.left + ControlPageLayout.MEDIA_PAD_X, lay.mediaPrev.left, 0.01f)
        assertTrue("下一首在上一首右侧", lay.mediaNext.left >= lay.mediaPrev.right)
        assertTrue("播放键在上一首/下一首上方", lay.mediaPlay.bottom <= lay.mediaPrev.top)
        assertTrue("媒体键在进度条下方", lay.mediaPrev.top >= lay.mediaSeekBar.bottom)
        assertTrue("媒体键在卡内", lay.mediaNext.bottom <= lay.mediaCard.bottom)
        for ((name, r) in listOf(
            "mediaSeekBar" to lay.mediaSeekBar,
            "mediaPrev" to lay.mediaPrev,
            "mediaPlay" to lay.mediaPlay,
            "mediaNext" to lay.mediaNext,
        )) assertTouch(r, name)

        // 右栏：快捷开关两行（右列 512..1244，宽 732）
        val rightL = ControlPageLayout.PAD + ControlPageLayout.LEFT_W + ControlPageLayout.COL_GAP
        val rightR = 1280f - ControlPageLayout.PAD
        val rightW = rightR - rightL
        val tileW4 = (rightW - 3f * ControlPageLayout.TILE_GAP) / 4f
        val tileW3 = (rightW - 2f * ControlPageLayout.TILE_GAP) / 3f
        assertEquals(512f, rightL, 0.01f)
        assertEquals(rightL, lay.quickTiles[0].left, 0.01f)
        assertEquals(rightR, lay.quickTiles[3].right, 0.01f)
        assertEquals(172.5f, tileW4, 0.01f)
        assertEquals(234.67f, tileW3, 0.01f)
        for (i in 0 until 4) {
            assertEquals("quickTile$i 宽", tileW4, lay.quickTiles[i].width(), 0.01f)
            assertEquals("quickTile$i 高", ControlPageLayout.QUICK_ROW1_H, lay.quickTiles[i].height(), 0.01f)
            assertEquals(ControlPageLayout.QUICK_ROW1_TOP, lay.quickTiles[i].top, 0.01f)
            if (i > 0) {
                assertEquals("磁贴间距 14", ControlPageLayout.TILE_GAP, lay.quickTiles[i].left - lay.quickTiles[i - 1].right, 0.01f)
                assertOutside(lay.quickTiles[i - 1], lay.quickTiles[i], "quickTile 行内")
            }
        }
        // 第二行三格：视觉顺序 双屏(6) → 焦点(5) → 旋转(4)，矩形按下标回填
        assertEquals(6, ControlPageLayout.QUICK_ROW2_ORDER[0])
        for (k in 0 until 3) {
            val idx = ControlPageLayout.QUICK_ROW2_ORDER[k]
            assertEquals("quickTile$idx 宽", tileW3, lay.quickTiles[idx].width(), 0.01f)
            assertEquals("quickTile$idx 高", ControlPageLayout.QUICK_ROW2_H, lay.quickTiles[idx].height(), 0.01f)
            assertEquals(ControlPageLayout.QUICK_ROW2_TOP, lay.quickTiles[idx].top, 0.01f)
            if (k > 0) {
                val prev = ControlPageLayout.QUICK_ROW2_ORDER[k - 1]
                assertEquals("磁贴间距 14", ControlPageLayout.TILE_GAP, lay.quickTiles[idx].left - lay.quickTiles[prev].right, 0.01f)
                assertOutside(lay.quickTiles[prev], lay.quickTiles[idx], "quickTile 行内")
            }
        }
        assertEquals("两行间距 14", ControlPageLayout.TILE_GAP, lay.quickTiles[4].top - lay.quickTiles[0].bottom, 0.01f)
        // 第 2 行视觉顺序 QUICK_ROW2_ORDER=[6,5,4]，右端是 index 4
        assertEquals(rightR, lay.quickTiles[ControlPageLayout.QUICK_ROW2_ORDER[2]].right, 0.01f)
        assertEquals(
            "第 2 行起点对齐右列左边",
            rightL,
            lay.quickTiles[ControlPageLayout.QUICK_ROW2_ORDER[0]].left,
            0.01f,
        )

        // 右栏：工具 2×4 网格（行高 177）
        for (i in 0 until 8) {
            assertEquals("toolTile$i 宽", tileW4, lay.toolTiles[i].width(), 0.01f)
            assertEquals("toolTile$i 高", ControlPageLayout.TOOL_ROW_H, lay.toolTiles[i].height(), 0.01f)
        }
        assertEquals("工具网格顶 564", ControlPageLayout.TOOLS_GRID_TOP, lay.toolTiles[0].top, 0.01f)
        assertTrue("工具网格不与快捷磁贴重叠", lay.toolTiles[0].top > lay.quickTiles[4].bottom)
        assertEquals("工具网格底对齐 932", 932f, lay.toolTiles[7].bottom, 0.01f)
        for (i in 1 until 4) assertOutside(lay.toolTiles[i - 1], lay.toolTiles[i], "toolTile 行内")
        for (i in 4 until 8) assertOutside(lay.toolTiles[i - 4], lay.toolTiles[i], "toolTile 上下行")
        assertTrue("工具行间距 14", lay.toolTiles[4].top - lay.toolTiles[0].bottom >= 14f)

        // 全部在画布内 + 热区
        for ((name, r) in controlRects(lay)) assertInside(r, name)
        for (i in 0 until 7) assertTouch(lay.quickTiles[i], "quickTile$i")
        for (i in 0 until 8) assertTouch(lay.toolTiles[i], "toolTile$i")
    }

    @Test
    fun controlPage_hitsReturnExpectedKindValue() {
        val lay = ControlPageLayout()
        lay.build(1280f, 960f)
        val hit = Hit()

        for (i in 0 until 3) {
            assertTrue(lay.hitTest(lay.briChannels[i].centerX(), lay.briChannels[i].centerY(), hit))
            assertEquals(ControlPageLayout.HIT_BRI_CHANNEL, hit.kind)
            assertEquals(i, hit.index)
            assertEquals(i, hit.value)
        }
        assertTrue(lay.hitTest(lay.briSlider.centerX(), lay.briSlider.centerY(), hit))
        assertEquals(ControlPageLayout.HIT_BRI_SLIDER, hit.kind)
        assertEquals(50, hit.value)
        // 「屏幕校准」已并入右栏工具卡：卡片右下角不再产生任何命中（calBtn 为零尺寸）
        assertEquals(0f, lay.calBtn.width(), 0.01f)
        assertFalse(lay.hitTest(lay.briCard.right - 4f, lay.briCard.bottom - 4f, hit))
        assertEquals(ControlPageLayout.HIT_NONE, hit.kind)

        for (i in 0 until 2) {
            assertTrue(lay.hitTest(lay.volChannels[i].centerX(), lay.volChannels[i].centerY(), hit))
            assertEquals(ControlPageLayout.HIT_VOL_CHANNEL, hit.kind)
            assertEquals(i, hit.value)
        }
        assertTrue(lay.hitTest(lay.volSlider.centerX(), lay.volSlider.centerY(), hit))
        assertEquals(ControlPageLayout.HIT_VOL_SLIDER, hit.kind)
        assertEquals(50, hit.value)
        assertTrue(lay.hitTest(lay.muteBtn.centerX(), lay.muteBtn.centerY(), hit))
        assertEquals(ControlPageLayout.HIT_MUTE, hit.kind)
        for (i in 0 until 3) {
            assertTrue(lay.hitTest(lay.audioRoutes[i].centerX(), lay.audioRoutes[i].centerY(), hit))
            assertEquals(ControlPageLayout.HIT_AUDIO_ROUTE, hit.kind)
            assertEquals(i, hit.value)
        }

        assertTrue(lay.hitTest(lay.mediaPrev.centerX(), lay.mediaPrev.centerY(), hit))
        assertEquals(ControlPageLayout.HIT_MEDIA_PREV, hit.kind)
        assertTrue(lay.hitTest(lay.mediaPlay.centerX(), lay.mediaPlay.centerY(), hit))
        assertEquals(ControlPageLayout.HIT_MEDIA_PLAY, hit.kind)
        assertTrue(lay.hitTest(lay.mediaNext.centerX(), lay.mediaNext.centerY(), hit))
        assertEquals(ControlPageLayout.HIT_MEDIA_NEXT, hit.kind)
        assertTrue(lay.hitTest(lay.mediaSeekBar.centerX(), lay.mediaSeekBar.centerY(), hit))
        assertEquals(ControlPageLayout.HIT_MEDIA_SEEK, hit.kind)
        assertEquals(50, hit.value)

        for (i in 0 until 7) {
            assertTrue(lay.hitTest(lay.quickTiles[i].centerX(), lay.quickTiles[i].centerY(), hit))
            assertEquals(ControlPageLayout.HIT_QUICK_TILE, hit.kind)
            assertEquals(i, hit.index)
            assertEquals(i, hit.value)
        }
        for (i in 0 until 8) {
            assertTrue(lay.hitTest(lay.toolTiles[i].centerX(), lay.toolTiles[i].centerY(), hit))
            assertEquals(ControlPageLayout.HIT_TOOL_TILE, hit.kind)
            assertEquals(i, hit.index)
        }

        // 滑杆边界与比例换算
        assertEquals(0f, ControlPageLayout.sliderRatio(lay.briSlider, lay.briSlider.left), 0.0001f)
        assertEquals(1f, ControlPageLayout.sliderRatio(lay.briSlider, lay.briSlider.right), 0.0001f)
        assertEquals(0f, ControlPageLayout.sliderRatio(lay.briSlider, lay.briSlider.left - 400f), 0.0001f)
        assertEquals(1f, ControlPageLayout.sliderRatio(lay.briSlider, lay.briSlider.right + 400f), 0.0001f)
        assertEquals(0.25f, ControlPageLayout.sliderRatio(lay.briSlider, lay.briSlider.left + lay.briSlider.width() * 0.25f), 0.0001f)
        assertEquals(0f, ControlPageLayout.sliderRatio(BRect(), 100f), 0.0001f)

        // 顶栏区域不属于本页
        assertFalse(lay.hitTest(640f, 40f, hit))
        assertEquals(ControlPageLayout.HIT_NONE, hit.kind)
    }

    private fun controlRects(lay: ControlPageLayout): List<Pair<String, BRect>> {
        val out = ArrayList<Pair<String, BRect>>(40)
        out.add("briCard" to lay.briCard)
        out.add("briIcon" to lay.briIcon)
        out.add("briSlider" to lay.briSlider)
        out.add("calBtn" to lay.calBtn)
        for (i in 0 until 3) out.add("briChannel$i" to lay.briChannels[i])
        out.add("volCard" to lay.volCard)
        out.add("volIcon" to lay.volIcon)
        out.add("volSlider" to lay.volSlider)
        out.add("muteBtn" to lay.muteBtn)
        for (i in 0 until 2) out.add("volChannel$i" to lay.volChannels[i])
        for (i in 0 until 3) out.add("audioRoute$i" to lay.audioRoutes[i])
        out.add("mediaCard" to lay.mediaCard)
        out.add("mediaArt" to lay.mediaArt)
        out.add("mediaSeekBar" to lay.mediaSeekBar)
        out.add("mediaPrev" to lay.mediaPrev)
        out.add("mediaPlay" to lay.mediaPlay)
        out.add("mediaNext" to lay.mediaNext)
        for (i in 0 until 7) out.add("quickTile$i" to lay.quickTiles[i])
        for (i in 0 until 8) out.add("toolTile$i" to lay.toolTiles[i])
        return out
    }

    /* ============================== 通知中心 ============================== */

    @Test
    fun notifsList_headerAndCardsFit() {
        val lay = NotifsLayout()
        lay.build(1280f, 960f, NotifsLayout.MODE_LIST, 4, "4 条", measure)

        assertEquals(NotifsLayout.MODE_LIST, lay.mode)
        assertEquals(4, lay.cards.size)

        // 两列骨架：左列 36..848（812），右列 868..1244（376），列间距 20
        assertEquals(36f, lay.listClip.left, 0.01f)
        assertEquals(848f, lay.listClip.right, 0.01f)
        assertEquals(NotifsLayout.LIST_TOP, lay.listClip.top, 0.01f)
        assertEquals(178f, lay.listClip.top, 0.01f)
        assertEquals(NotifsLayout.BOTTOM, lay.listClip.bottom, 0.01f)
        assertEquals(lay.leftL, lay.listClip.left, 0.01f)
        assertEquals(lay.leftR, lay.listClip.right, 0.01f)
        assertEquals(lay.leftR + NotifsLayout.COL_GAP, lay.rightL, 0.01f)
        assertEquals(868f, lay.rightL, 0.01f)
        assertEquals(1244f, lay.rightR, 0.01f)
        assertEquals(lay.rightL + NotifsLayout.RIGHT_W, lay.rightR, 0.01f)

        for (i in 0 until 4) {
            // 正文为空时按单行卡处理：131 = 22×2 + 24 + 4 + 26 + 4 + 29
            assertEquals("单行卡高", NotifsLayout.CARD_H, lay.cards[i].height(), 0.01f)
            assertEquals("卡片高 131", 131f, lay.cards[i].height(), 0.01f)
            assertEquals(lay.leftL, lay.cards[i].left, 0.01f)
            assertEquals(lay.leftR, lay.cards[i].right, 0.01f)
            assertTrue("卡片在裁切区内", lay.cards[i].top >= lay.listClip.top)
            if (i > 0) {
                assertEquals("卡片间距 16", NotifsLayout.CARD_GAP, lay.cards[i].top - lay.cards[i - 1].bottom, 0.01f)
                assertOutside(lay.cards[i - 1], lay.cards[i], "通知卡相邻")
            }
        }
        assertEquals("4 张卡不需滚动", 0f, lay.maxScroll, 0.01f)

        // 头行：全部清除胶囊高 54，贴左列右边界
        assertEquals(NotifsLayout.CLEAR_H, lay.clearAll.height(), 0.01f)
        assertEquals(54f, lay.clearAll.height(), 0.01f)
        assertEquals(lay.leftR, lay.clearAll.right, 0.01f)
        assertTrue("头部按钮在头部行内", lay.clearAll.top >= NotifsLayout.HEAD_TOP && lay.clearAll.bottom <= NotifsLayout.HEAD_BOTTOM)
        assertTouch(lay.clearAll, "clearAll")

        // 右列上卡：settingsBtn 现为 sideGrantBtn 的别名，不再位于「全部清除」左侧
        assertEquals(lay.sideGrantBtn.left, lay.settingsBtn.left, 0.01f)
        assertEquals(lay.sideGrantBtn.right, lay.settingsBtn.right, 0.01f)
        assertEquals(lay.sideGrantBtn.top, lay.settingsBtn.top, 0.01f)
        assertEquals(lay.rightL + NotifsLayout.SIDE_PAD, lay.sideGrantBtn.left, 0.01f)
        assertEquals(NotifsLayout.SIDE_ACTION_H, lay.sideGrantBtn.height(), 0.01f)
        assertTouch(lay.sideGrantBtn, "sideGrantBtn")
        assertTrue("两张侧卡上下排列不重叠", lay.sideCardTop.bottom <= lay.sideCardBottom.top)
        assertEquals(lay.rightL, lay.sideCardTop.left, 0.01f)
        assertEquals(lay.rightR, lay.sideCardBottom.right, 0.01f)
        assertEquals(lay.rightR - NotifsLayout.SIDE_PAD, lay.returnPerfBtn.right, 0.01f)
        assertEquals(NotifsLayout.CTA_H, lay.returnPerfBtn.height(), 0.01f)
        // 两个 M3 switch 触控区 64×44
        assertEquals(NotifsLayout.SWITCH_TOUCH_W, lay.dndSwitch.width(), 0.01f)
        assertEquals(NotifsLayout.SWITCH_TOUCH_H, lay.dndSwitch.height(), 0.01f)
        assertEquals(NotifsLayout.SWITCH_TOUCH_H, lay.muteSwitch.height(), 0.01f)
        assertTouch(lay.dndSwitch, "dndSwitch")
        assertTouch(lay.muteSwitch, "muteSwitch")
        assertTouch(lay.returnPerfBtn, "returnPerfBtn")

        for ((name, r) in listOf(
            "listClip" to lay.listClip,
            "clearAll" to lay.clearAll,
            "countChip" to lay.countChip,
            "card0" to lay.cards[0],
            "sideCardTop" to lay.sideCardTop,
            "sideCardBottom" to lay.sideCardBottom,
            "sideGrantBtn" to lay.sideGrantBtn,
            "dndSwitch" to lay.dndSwitch,
            "muteSwitch" to lay.muteSwitch,
            "returnPerfBtn" to lay.returnPerfBtn,
        )) assertInside(r, name)
    }

    @Test
    fun notifsList_hitsAndScroll() {
        val lay = NotifsLayout()
        lay.build(1280f, 960f, NotifsLayout.MODE_LIST, 4, "4 条", measure)
        val hit = Hit()

        assertTrue(lay.hitTest(lay.clearAll.centerX(), lay.clearAll.centerY(), hit))
        assertEquals(NotifsLayout.HIT_CLEAR_ALL, hit.kind)
        assertTrue(lay.hitTest(lay.settingsBtn.centerX(), lay.settingsBtn.centerY(), hit))
        assertEquals(NotifsLayout.HIT_SETTINGS, hit.kind)
        assertTrue(lay.hitTest(lay.dndSwitch.centerX(), lay.dndSwitch.centerY(), hit))
        assertEquals(NotifsLayout.HIT_DND_SWITCH, hit.kind)
        assertTrue(lay.hitTest(lay.muteSwitch.centerX(), lay.muteSwitch.centerY(), hit))
        assertEquals(NotifsLayout.HIT_MUTE_SWITCH, hit.kind)
        assertTrue(lay.hitTest(lay.returnPerfBtn.centerX(), lay.returnPerfBtn.centerY(), hit))
        assertEquals(NotifsLayout.HIT_RETURN_PERF, hit.kind)

        assertTrue(lay.hitTest(lay.cards[0].left + 200f, lay.cards[0].centerY(), hit))
        assertEquals(NotifsLayout.HIT_CARD, hit.kind)
        assertEquals(0, hit.index)

        val dismiss = BRect()
        assertTrue(lay.dismissRect(1, dismiss))
        assertEquals(NotifsLayout.DISMISS, dismiss.width(), 0.01f)
        assertEquals(NotifsLayout.DISMISS, dismiss.height(), 0.01f)
        assertEquals(52f, dismiss.width(), 0.01f)
        assertTrue(lay.hitTest(dismiss.centerX(), dismiss.centerY(), hit))
        assertEquals(NotifsLayout.HIT_DISMISS, hit.kind)
        assertEquals(1, hit.index)

        // 空白头部区域不命中
        assertFalse(lay.hitTest(600f, 134f, hit))
        assertEquals(NotifsLayout.HIT_NONE, hit.kind)

        // 12 张卡：可滚动，滚动后命中行号随内容坐标变化
        val many = NotifsLayout()
        many.build(1280f, 960f, NotifsLayout.MODE_LIST, 12, "12 条", measure)
        assertTrue("12 张卡应可滚动", many.maxScroll > 300f)
        assertTrue(many.hitTest(640f, many.listClip.top + 20f, 140f, hit))
        assertEquals(NotifsLayout.HIT_CARD, hit.kind)
        assertEquals(1, hit.index)
    }

    @Test
    fun notifsPermissionAndEmptyStates() {
        val perm = NotifsLayout()
        perm.build(1280f, 960f, NotifsLayout.MODE_PERMISSION, 0, "未授权", measure)
        assertEquals(NotifsLayout.MODE_PERMISSION, perm.mode)
        assertEquals(0, perm.cards.size)
        assertEquals("授权按钮高 56", NotifsLayout.GRANT_H, perm.grant.height(), 0.01f)
        assertEquals(56f, perm.grant.height(), 0.01f)
        assertTrue("授权按钮在裁切区内", perm.grant.top >= perm.listClip.top && perm.grant.bottom <= perm.listClip.bottom)
        assertEquals(perm.centerX, perm.grant.centerX(), 0.01f)
        assertInside(perm.grant, "grant")
        assertTouch(perm.grant, "grant")

        val hit = Hit()
        assertTrue(perm.hitTest(perm.grant.centerX(), perm.grant.centerY(), hit))
        assertEquals(NotifsLayout.HIT_GRANT, hit.kind)
        // 未授权时「全部清除」不可用（头部不响应）
        assertFalse(perm.hitTest(perm.clearAll.centerX(), perm.clearAll.centerY(), hit))
        // 但右列「管理通知权限与过滤」仍是可用入口（settingsBtn 的新语义）
        assertTrue(perm.hitTest(perm.sideGrantBtn.centerX(), perm.sideGrantBtn.centerY(), hit))
        assertEquals(NotifsLayout.HIT_SETTINGS, hit.kind)
        // 未授权态不产生卡片 / 关闭命中
        assertFalse(perm.hitTest(perm.listClip.centerX(), perm.listClip.centerY(), hit))

        val empty = NotifsLayout()
        empty.build(1280f, 960f, NotifsLayout.MODE_EMPTY, 0, "0 条", measure)
        assertEquals(NotifsLayout.MODE_EMPTY, empty.mode)
        assertFalse(empty.hitTest(empty.centerX, 500f, hit))
        assertEquals(0f, empty.maxScroll, 0.01f)
        assertTrue(empty.emptyPText.isNotEmpty())
        // 空态不绘制授权按钮
        assertEquals(0f, empty.grant.width(), 0.01f)
        assertEquals(0f, empty.grant.height(), 0.01f)
    }

    /* ================================ 弹层 ================================ */

    @Test
    fun sheetMemo_centeredRowsLocksAndFooter() {
        val lay = SheetLayouts()
        lay.build(1280f, 960f, SheetLayouts.SHEET_MEM, 8)
        val hit = Hit()

        // 卡片 1040×744，居中于 640 / 480
        assertEquals(SheetLayouts.MEM_W, lay.card.width(), 0.01f)
        assertEquals(1040f, lay.card.width(), 0.01f)
        assertEquals(SheetLayouts.MEM_H, lay.card.height(), 0.01f)
        assertEquals(744f, lay.card.height(), 0.01f)
        assertEquals(640f, lay.card.centerX(), 0.01f)
        assertEquals(480f, lay.card.centerY(), 0.01f)
        assertInside(lay.card, "mem.card")

        // MEM 专属顶栏关闭键 52×52（其它弹层为 CLOSE = 56）
        assertEquals(SheetLayouts.MEM_CLOSE, lay.closeBtn.width(), 0.01f)
        assertEquals(SheetLayouts.MEM_CLOSE, lay.closeBtn.height(), 0.01f)
        assertTouch(lay.closeBtn, "mem.close")

        // 摘要卡 → 前台网格 → 后台分区头行（含两个 mini 胶囊）→ 后台列表 → 固定底栏
        assertTrue("后台列表在摘要卡下方", lay.listClip.top > lay.memSummary.bottom)
        assertTrue("「全选未锁」在列表上方", lay.memSelectAll.bottom <= lay.listClip.top)
        assertTrue("「取消全选」在列表上方", lay.memSelectNone.bottom <= lay.listClip.top)
        assertEquals("mini 胶囊高 44", SheetLayouts.MEM_MINI_H, lay.memSelectAll.height(), 0.01f)
        assertEquals(SheetLayouts.MEM_MINI_H, lay.memSelectNone.height(), 0.01f)
        assertEquals(SheetLayouts.MEM_MINI_GAP, lay.memSelectNone.left - lay.memSelectAll.right, 0.01f)
        assertTrue("列表在卡片内", lay.listClip.bottom < lay.card.bottom)
        assertEquals(SheetLayouts.MEM_FOOT_H, lay.memCleanNow.height(), 0.01f)
        assertEquals(SheetLayouts.MEM_FOOT_H, lay.memCloseBtn.height(), 0.01f)
        assertTrue("底栏在列表下方", lay.memCleanNow.top > lay.listClip.bottom)
        assertTrue("8 个应用应可滚动", lay.maxScroll > 0f)

        // 后台 2 列网格：卡高 78、行距 90（78 + 12）
        assertEquals(SheetLayouts.MEM_BG_H + SheetLayouts.MEM_BG_GAP, lay.rowHeight(), 0.01f)
        assertEquals(90f, lay.rowHeight(), 0.01f)
        val bgCard = BRect()
        assertTrue(lay.memBgCard(0, 0f, bgCard))
        assertEquals(SheetLayouts.MEM_BG_H, bgCard.height(), 0.01f)
        assertEquals((lay.listClip.width() - SheetLayouts.MEM_GRID_GAP) / 2f, bgCard.width(), 0.01f)
        assertEquals(lay.listClip.top, bgCard.top, 0.01f)
        assertTrue(lay.hitTest(SheetLayouts.SHEET_MEM, bgCard.centerX(), bgCard.centerY(), 0f, 8, hit))
        assertEquals(SheetLayouts.HIT_ROW, hit.kind)
        assertEquals(0, hit.index)

        // 锁按钮 50×50，勾选框 28×28
        val lock = BRect()
        assertTrue(lay.memLockRect(0, 0f, lock))
        assertEquals(SheetLayouts.MEM_LOCK_W, lock.width(), 0.01f)
        assertEquals(50f, lock.width(), 0.01f)
        assertEquals(SheetLayouts.MEM_LOCK_H, lock.height(), 0.01f)
        assertTouch(lock, "mem.lock")
        assertTrue(lay.hitTest(SheetLayouts.SHEET_MEM, lock.centerX(), lock.centerY(), 0f, 8, hit))
        assertEquals(SheetLayouts.HIT_LOCK, hit.kind)
        assertEquals(0, hit.index)

        val check = BRect()
        assertTrue(lay.memCheckRect(0, 0f, check))
        assertEquals(28f, check.width(), 0.01f)
        assertEquals(28f, check.height(), 0.01f)
        assertFalse("勾选框与锁按钮不重叠", check.overlaps(lock))

        assertTrue(lay.hitTest(SheetLayouts.SHEET_MEM, lay.memSelectAll.centerX(), lay.memSelectAll.centerY(), 0f, 8, hit))
        assertEquals(SheetLayouts.HIT_SELECT_ALL, hit.kind)
        assertTrue(lay.hitTest(SheetLayouts.SHEET_MEM, lay.memSelectNone.centerX(), lay.memSelectNone.centerY(), 0f, 8, hit))
        assertEquals(SheetLayouts.HIT_SELECT_NONE, hit.kind)
        assertTrue(lay.hitTest(SheetLayouts.SHEET_MEM, lay.memCleanNow.centerX(), lay.memCleanNow.centerY(), 0f, 8, hit))
        assertEquals(SheetLayouts.HIT_CLEAN_NOW, hit.kind)
        assertTrue(lay.hitTest(SheetLayouts.SHEET_MEM, lay.closeBtn.centerX(), lay.closeBtn.centerY(), 0f, 8, hit))
        assertEquals(SheetLayouts.HIT_CLOSE, hit.kind)
        assertTrue(lay.hitTest(SheetLayouts.SHEET_MEM, 20f, 20f, 0f, 8, hit))
        assertEquals(SheetLayouts.HIT_BACKDROP, hit.kind)

        // 列间隙 / 行间隙都不响应点击
        assertFalse(
            lay.hitTest(
                SheetLayouts.SHEET_MEM,
                bgCard.right + SheetLayouts.MEM_GRID_GAP / 2f,
                bgCard.centerY(), 0f, 8, hit,
            ),
        )
        assertFalse(
            lay.hitTest(
                SheetLayouts.SHEET_MEM,
                bgCard.centerX(),
                bgCard.bottom + SheetLayouts.MEM_BG_GAP / 2f,
                0f, 8, hit,
            ),
        )

        // 滚动一个行距 → 同一屏幕点命中下一张后台卡（ordinal 2）
        assertTrue(lay.hitTest(SheetLayouts.SHEET_MEM, bgCard.centerX(), bgCard.centerY(), 90f, 8, hit))
        assertEquals(SheetLayouts.HIT_ROW, hit.kind)
        assertEquals(lay.memBgAppIndex(2), hit.index)

        // 超出后台行数不命中
        assertFalse(lay.hitTest(SheetLayouts.SHEET_MEM, bgCard.centerX(), bgCard.centerY(), 800f, 8, hit))

        // 画笔每帧回填「后台序号 → ui.memApps 下标」，hitTest 的 index 跟随该映射
        val synced = SheetLayouts()
        synced.build(1280f, 960f, SheetLayouts.SHEET_MEM, 8)
        synced.syncMemRows(2, 6)
        synced.setMemBgIndex(1, 4)
        val mapped = BRect()
        assertTrue(synced.memBgCard(1, 0f, mapped))
        assertTrue(synced.hitTest(SheetLayouts.SHEET_MEM, mapped.centerX(), mapped.centerY(), 0f, 8, hit))
        assertEquals(SheetLayouts.HIT_ROW, hit.kind)
        assertEquals(4, hit.index)

        // 按钮热区
        assertTouch(lay.memSelectAll, "mem.selectAll")
        assertTouch(lay.memSelectNone, "mem.selectNone")
        assertTouch(lay.memCleanNow, "mem.cleanNow")
    }

    @Test
    fun sheetThermal_chartZonesAndFanSegments() {
        val lay = SheetLayouts()
        lay.build(1280f, 960f, SheetLayouts.SHEET_THERMAL, 0)
        val hit = Hit()

        // HTML 设计稿：880×670（居中 → x 200..1080 / y 145..815）；图卡 224（图例行 24 + 12 + 绘图区 156）
        assertEquals(SheetLayouts.THERMAL_W, lay.card.width(), 0.01f)
        assertEquals(880f, lay.card.width(), 0.01f)
        assertEquals(SheetLayouts.THERMAL_H, lay.card.height(), 0.01f)
        assertEquals(670f, lay.card.height(), 0.01f)
        assertEquals(SheetLayouts.THERMAL_CHART_H, lay.chartRect.height(), 0.01f)
        assertEquals(224f, lay.chartRect.height(), 0.01f)
        assertTrue("图表在卡片标题下方", lay.chartRect.top > lay.card.top + 60f)
        assertEquals(lay.card.left + SheetLayouts.THERMAL_PAD, lay.chartRect.left, 0.01f)
        assertEquals(lay.card.right - SheetLayouts.THERMAL_PAD, lay.chartRect.right, 0.01f)
        for (i in 0 until 4) {
            assertEquals("zoneCard$i 高", SheetLayouts.ZONE_H, lay.zoneCards[i].height(), 0.01f)
            assertEquals("zoneCard$i 高 104", 104f, lay.zoneCards[i].height(), 0.01f)
            assertTrue("zoneCard$i 在卡内", lay.zoneCards[i].bottom <= lay.card.bottom)
            assertEquals("fanSeg$i 高", SheetLayouts.THERMAL_SEG_H, lay.fanSegs[i].height(), 0.01f)
            assertEquals("fanSeg$i 高 56", 56f, lay.fanSegs[i].height(), 0.01f)
            assertTouch(lay.fanSegs[i], "fanSeg$i")
            assertInside(lay.zoneCards[i], "zoneCard$i")
            assertInside(lay.fanSegs[i], "fanSeg$i")
        }
        assertOutside(lay.zoneCards[0], lay.zoneCards[1], "热区卡左右")
        assertOutside(lay.zoneCards[0], lay.zoneCards[2], "热区卡上下")
        assertOutside(lay.zoneCards[2], lay.zoneCards[3], "热区卡左右")
        assertEquals("2×2 网格左右同宽", lay.zoneCards[0].width(), lay.zoneCards[1].width(), 0.01f)
        assertEquals("行距 12", SheetLayouts.ZONE_ROW_GAP, lay.zoneCards[2].top - lay.zoneCards[0].bottom, 0.01f)
        for (i in 1 until 4) assertLeftOf(lay.fanSegs[i - 1], lay.fanSegs[i], "风扇段顺序")
        assertTrue("风扇段在热区卡下方", lay.fanSegs[0].top > lay.zoneCards[3].bottom)
        // 底栏「完成」56 高胶囊在最右（HTML .tonal-cta 为实心主色）
        assertEquals(SheetLayouts.THERMAL_DONE_H, lay.thermalDoneBtn.height(), 0.01f)
        assertEquals(56f, lay.thermalDoneBtn.height(), 0.01f)
        assertEquals(lay.card.right - SheetLayouts.THERMAL_PAD, lay.thermalDoneBtn.right, 0.01f)
        assertTrue("风扇段在完成按钮左侧", lay.fanSegs[3].right < lay.thermalDoneBtn.left)
        assertEquals(
            SheetLayouts.HIT_CLOSE,
            lay.hitTest(SheetLayouts.SHEET_THERMAL, lay.thermalDoneBtn.centerX(), lay.thermalDoneBtn.centerY(), 0f, 0, hit).let { hit.kind },
        )

        for (i in 0 until 4) {
            assertTrue(lay.hitTest(SheetLayouts.SHEET_THERMAL, lay.zoneCards[i].centerX(), lay.zoneCards[i].centerY(), 0f, 0, hit))
            assertEquals(SheetLayouts.HIT_ZONE_CARD, hit.kind)
            assertEquals(i, hit.index)
            assertTrue(lay.hitTest(SheetLayouts.SHEET_THERMAL, lay.fanSegs[i].centerX(), lay.fanSegs[i].centerY(), 0f, 0, hit))
            assertEquals(SheetLayouts.HIT_FAN_SEG, hit.kind)
            assertEquals(SheetLayouts.FAN_VALUES[i], hit.value)
        }
        assertEquals(4, lay.hitTest(SheetLayouts.SHEET_THERMAL, lay.fanSegs[2].centerX(), lay.fanSegs[2].centerY(), 0f, 0, hit).let { hit.value })
        assertEquals(5, lay.hitTest(SheetLayouts.SHEET_THERMAL, lay.fanSegs[3].centerX(), lay.fanSegs[3].centerY(), 0f, 0, hit).let { hit.value })
    }
    @Test
    fun sheetWifi_switchRefreshAndRows() {
        val lay = SheetLayouts()
        lay.build(1280f, 960f, SheetLayouts.SHEET_WIFI, 6)
        val hit = Hit()

        // 840×700（居中 → x 220..1060 / y 130..830）
        assertEquals(SheetLayouts.CONN_W, lay.card.width(), 0.01f)
        assertEquals(840f, lay.card.width(), 0.01f)
        assertEquals(SheetLayouts.CONN_H, lay.card.height(), 0.01f)
        assertEquals(700f, lay.card.height(), 0.01f)
        assertEquals(SheetLayouts.CONN_SWITCH_W, lay.masterSwitch.width(), 0.01f)
        assertEquals(60f, lay.masterSwitch.width(), 0.01f)
        assertEquals(SheetLayouts.CONN_SWITCH_H, lay.masterSwitch.height(), 0.01f)
        assertEquals(36f, lay.masterSwitch.height(), 0.01f)
        assertEquals("总开关壳高 58", 58f, lay.masterWrap.height(), 0.01f)
        assertTouch(lay.masterSwitchTouch, "wifi.masterSwitch")
        assertEquals(SheetLayouts.CONN_FOOT_H, lay.refreshBtn.height(), 0.01f)
        assertEquals(SheetLayouts.CONN_FOOT_H, lay.sysSettingsBtn.height(), 0.01f)
        assertEquals("断开按钮 46 高", 46f, lay.disconnectBtn.height(), 0.01f)
        assertTouch(lay.refreshBtn, "wifi.refresh")
        assertTouch(lay.sysSettingsBtn, "wifi.sysSettings")
        assertTouch(lay.disconnectBtn, "wifi.disconnect")
        assertTrue("扫描列表在已连卡下方", lay.listClip.top > lay.connectedCard.bottom)
        assertTrue("列表在卡片内", lay.listClip.bottom <= lay.card.bottom)
        assertTrue("6 个热点需要滚动", lay.maxScroll > 0f)
        assertEquals("已连卡高 92", 92f, lay.connectedCard.height(), 0.01f)

        assertTrue(lay.hitTest(SheetLayouts.SHEET_WIFI, lay.masterSwitch.centerX(), lay.masterSwitch.centerY(), 0f, 6, hit))
        assertEquals(SheetLayouts.HIT_MASTER_SWITCH, hit.kind)
        assertTrue(lay.hitTest(SheetLayouts.SHEET_WIFI, lay.refreshBtn.centerX(), lay.refreshBtn.centerY(), 0f, 6, hit))
        assertEquals(SheetLayouts.HIT_REFRESH, hit.kind)
        assertTrue(lay.hitTest(SheetLayouts.SHEET_WIFI, lay.sysSettingsBtn.centerX(), lay.sysSettingsBtn.centerY(), 0f, 6, hit))
        assertEquals(SheetLayouts.HIT_SYS_SETTINGS, hit.kind)
        assertTrue(lay.hitTest(SheetLayouts.SHEET_WIFI, lay.disconnectBtn.centerX(), lay.disconnectBtn.centerY(), 0f, 6, hit))
        assertEquals(SheetLayouts.HIT_DISCONNECT, hit.kind)

        val row = BRect()
        assertTrue(lay.rowRect(0, 0f, row))
        assertEquals(SheetLayouts.WIFI_ROW_H, row.height(), 0.01f)
        assertEquals(72f, row.height(), 0.01f)
        assertTrue(lay.hitTest(SheetLayouts.SHEET_WIFI, row.centerX(), row.centerY(), 0f, 6, hit))
        assertEquals(SheetLayouts.HIT_ROW, hit.kind)
        assertEquals(0, hit.index)
        // 关闭键 / 背板
        assertTrue(lay.hitTest(SheetLayouts.SHEET_WIFI, lay.closeBtn.centerX(), lay.closeBtn.centerY(), 0f, 6, hit))
        assertEquals(SheetLayouts.HIT_CLOSE, hit.kind)
        assertTrue(lay.hitTest(SheetLayouts.SHEET_WIFI, 640f, 60f, 0f, 6, hit))
        assertEquals(SheetLayouts.HIT_BACKDROP, hit.kind)
        // 已连网络卡本身不是热区（只有断连按钮）
        assertFalse(lay.hitTest(SheetLayouts.SHEET_WIFI, lay.connectedCard.left + 30f, lay.connectedCard.centerY(), 0f, 6, hit))
    }

    @Test
    fun sheetBt_pairAndRows() {
        val lay = SheetLayouts()
        lay.build(1280f, 960f, SheetLayouts.SHEET_BT, 8)
        val hit = Hit()

        // 840×700，底栏左键「配对新设备」52 高
        assertEquals(SheetLayouts.CONN_W, lay.card.width(), 0.01f)
        assertEquals(840f, lay.card.width(), 0.01f)
        assertEquals(SheetLayouts.CONN_FOOT_H, lay.pairBtn.height(), 0.01f)
        assertTouch(lay.pairBtn, "bt.pair")
        assertTouch(lay.masterSwitchTouch, "bt.switch")
        assertEquals(SheetLayouts.CONN_SWITCH_W, lay.masterSwitch.width(), 0.01f)
        assertEquals(SheetLayouts.CONN_SWITCH_H, lay.masterSwitch.height(), 0.01f)
        assertTrue(lay.maxScroll > 0f)
        assertTrue(lay.hitTest(SheetLayouts.SHEET_BT, lay.pairBtn.centerX(), lay.pairBtn.centerY(), 0f, 8, hit))
        assertEquals(SheetLayouts.HIT_PAIR, hit.kind)
        assertTrue(lay.hitTest(SheetLayouts.SHEET_BT, lay.masterSwitch.centerX(), lay.masterSwitch.centerY(), 0f, 8, hit))
        assertEquals(SheetLayouts.HIT_MASTER_SWITCH, hit.kind)

        val row = BRect()
        assertTrue(lay.rowRect(0, 0f, row))
        assertEquals(SheetLayouts.BT_ROW_H, row.height(), 0.01f)
        assertEquals(72f, row.height(), 0.01f)
        assertTrue(lay.hitTest(SheetLayouts.SHEET_BT, row.centerX(), row.centerY(), 0f, 8, hit))
        assertEquals(SheetLayouts.HIT_ROW, hit.kind)
        assertEquals(0, hit.index)
        // 滚动一个行距（72）后同一屏幕点命中后续设备
        assertTrue(lay.hitTest(SheetLayouts.SHEET_BT, row.centerX(), row.centerY(), 72f, 8, hit))
        assertEquals(1, hit.index)
    }

    @Test
    fun sheetShot_targetsAndClipboardSwitch() {
        val lay = SheetLayouts()
        lay.build(1280f, 960f, SheetLayouts.SHEET_SHOT, 0)
        val hit = Hit()

        // HTML 设计稿：880×482，3 张目标卡横向并列（各 226 高、间距 14）
        assertEquals(SheetLayouts.SHOT_W, lay.card.width(), 0.01f)
        assertEquals(880f, lay.card.width(), 0.01f)
        assertEquals(SheetLayouts.SHOT_H, lay.card.height(), 0.01f)
        assertEquals(482f, lay.card.height(), 0.01f)
        for (i in 0 until 3) {
            assertEquals("shotTarget$i 高", SheetLayouts.SHOT_OPT_H, lay.shotTargets[i].height(), 0.01f)
            assertEquals("shotTarget$i 高 226", 226f, lay.shotTargets[i].height(), 0.01f)
            assertTouch(lay.shotTargets[i], "shotTarget$i")
            assertInside(lay.shotTargets[i], "shotTarget$i")
            if (i > 0) {
                assertEquals("截取目标横向排列", lay.shotTargets[i].top, lay.shotTargets[i - 1].top, 0.01f)
                assertLeftOf(lay.shotTargets[i - 1], lay.shotTargets[i], "截取目标顺序")
                assertEquals(SheetLayouts.SHOT_OPT_GAP, lay.shotTargets[i].left - lay.shotTargets[i - 1].right, 0.01f)
            }
            assertTrue("上屏示意在目标卡内", lay.shotTargets[i].contains(lay.shotScrUpper[i].centerX(), lay.shotScrUpper[i].centerY()))
            assertTrue("下屏示意在目标卡内", lay.shotTargets[i].contains(lay.shotScrLower[i].centerX(), lay.shotScrLower[i].centerY()))
            assertTrue("上屏示意在下屏示意上方", lay.shotScrLower[i].top > lay.shotScrUpper[i].bottom)
            assertTrue(lay.hitTest(SheetLayouts.SHEET_SHOT, lay.shotTargets[i].centerX(), lay.shotTargets[i].centerY(), 0f, 0, hit))
            assertEquals(SheetLayouts.HIT_SHOT_TARGET, hit.kind)
            assertEquals(i, hit.value)
        }
        assertEquals(64f, lay.copySwitch.width(), 0.01f)
        assertEquals(40f, lay.copySwitch.height(), 0.01f)
        assertEquals("剪贴板行高 94", 94f, lay.shotClipCard.height(), 0.01f)
        assertEquals(SheetLayouts.SHOT_CLIP_TOP, lay.shotClipCard.top - lay.card.top, 0.01f)
        assertEquals("剪贴板行与目标卡间距 20", 20f, lay.shotClipCard.top - lay.shotTargets[0].bottom, 0.01f)
        assertTouch(lay.copySwitchTouch, "shot.copySwitch")
        assertTrue(lay.hitTest(SheetLayouts.SHEET_SHOT, lay.copySwitch.centerX(), lay.copySwitch.centerY(), 0f, 0, hit))
        assertEquals(SheetLayouts.HIT_COPY_SWITCH, hit.kind)
        assertTrue("截取目标与剪贴板开关不重叠", lay.copySwitch.top > lay.shotTargets[0].bottom)
        assertTrue("剪贴板卡在卡内", lay.shotClipCard.bottom <= lay.card.bottom)
    }
    @Test
    fun sheetRecord_segmentsSwitchesAndActions() {
        val lay = SheetLayouts()
        lay.build(1280f, 960f, SheetLayouts.SHEET_RECORD, 0)
        val hit = Hit()

        // 880×648，4 行各 100 高（行距 12）
        assertEquals(SheetLayouts.REC_W, lay.card.width(), 0.01f)
        assertEquals(880f, lay.card.width(), 0.01f)
        assertEquals(SheetLayouts.REC_H, lay.card.height(), 0.01f)
        assertEquals(648f, lay.card.height(), 0.01f)
        for (i in 0 until 4) {
            assertEquals("recRow$i 高 100", SheetLayouts.REC_ROW_H, lay.recRows[i].height(), 0.01f)
            if (i > 0) assertEquals(SheetLayouts.REC_ROW_GAP, lay.recRows[i].top - lay.recRows[i - 1].bottom, 0.01f)
        }
        for (i in 0 until 3) {
            assertEquals("recTargetSeg$i 高", SheetLayouts.REC_CTL_H, lay.recTargetSegs[i].height(), 0.01f)
            assertEquals("recTargetSeg$i 高 60", 60f, lay.recTargetSegs[i].height(), 0.01f)
            assertTouch(lay.recTargetSegs[i], "recTargetSeg$i")
            if (i > 0) assertLeftOf(lay.recTargetSegs[i - 1], lay.recTargetSegs[i], "画面段顺序")
            assertTrue("画面段在第 1 行内", lay.recRows[0].contains(lay.recTargetSegs[i].centerX(), lay.recTargetSegs[i].centerY()))
        }
        for (i in 0 until 2) {
            assertEquals("recFpsSeg$i 高", SheetLayouts.REC_CTL_H, lay.recFpsSegs[i].height(), 0.01f)
            if (i > 0) assertLeftOf(lay.recFpsSegs[i - 1], lay.recFpsSegs[i], "帧率段顺序")
            assertTrue("帧率段在第 2 行内", lay.recRows[1].contains(lay.recFpsSegs[i].centerX(), lay.recFpsSegs[i].centerY()))
        }
        assertTrue("帧率行在画面行下方", lay.recFpsSegs[0].top > lay.recTargetSegs[0].bottom)
        assertTouch(lay.recInternalSwitchTouch, "rec.internal")
        assertTouch(lay.recMicSwitchTouch, "rec.mic")
        assertTrue("录制内音开关在第 3 行", lay.recRows[2].contains(lay.recInternalSwitch.centerX(), lay.recInternalSwitch.centerY()))
        assertTrue("麦克风开关在第 4 行", lay.recRows[3].contains(lay.recMicSwitch.centerX(), lay.recMicSwitch.centerY()))
        assertEquals(SheetLayouts.REC_FOOT_H, lay.recStartBtn.height(), 0.01f)
        assertEquals(SheetLayouts.REC_FOOT_H, lay.recDoneBtn.height(), 0.01f)
        assertEquals(SheetLayouts.REC_START_W, lay.recStartBtn.width(), 0.01f)
        assertEquals(SheetLayouts.REC_DONE_W, lay.recDoneBtn.width(), 0.01f)
        assertTrue("开始按钮在左下/右下角不重叠", lay.recDoneBtn.right < lay.recStartBtn.left)
        assertTrue("动作按钮在卡内", lay.recStartBtn.bottom <= lay.card.bottom)

        for (i in 0 until 3) {
            assertTrue(lay.hitTest(SheetLayouts.SHEET_RECORD, lay.recTargetSegs[i].centerX(), lay.recTargetSegs[i].centerY(), 0f, 0, hit))
            assertEquals(SheetLayouts.HIT_REC_TARGET, hit.kind)
            assertEquals(i, hit.value)
        }
        for (i in 0 until 2) {
            assertTrue(lay.hitTest(SheetLayouts.SHEET_RECORD, lay.recFpsSegs[i].centerX(), lay.recFpsSegs[i].centerY(), 0f, 0, hit))
            assertEquals(SheetLayouts.HIT_REC_FPS, hit.kind)
            assertEquals(SheetLayouts.REC_FPS_VALUES[i], hit.value)
        }
        assertEquals(60, lay.hitTest(SheetLayouts.SHEET_RECORD, lay.recFpsSegs[0].centerX(), lay.recFpsSegs[0].centerY(), 0f, 0, hit).let { hit.value })
        assertEquals(30, lay.hitTest(SheetLayouts.SHEET_RECORD, lay.recFpsSegs[1].centerX(), lay.recFpsSegs[1].centerY(), 0f, 0, hit).let { hit.value })

        assertTrue(lay.hitTest(SheetLayouts.SHEET_RECORD, lay.recInternalSwitch.centerX(), lay.recInternalSwitch.centerY(), 0f, 0, hit))
        assertEquals(SheetLayouts.HIT_REC_INTERNAL, hit.kind)
        assertTrue(lay.hitTest(SheetLayouts.SHEET_RECORD, lay.recMicSwitch.centerX(), lay.recMicSwitch.centerY(), 0f, 0, hit))
        assertEquals(SheetLayouts.HIT_REC_MIC, hit.kind)
        assertTrue(lay.hitTest(SheetLayouts.SHEET_RECORD, lay.recStartBtn.centerX(), lay.recStartBtn.centerY(), 0f, 0, hit))
        assertEquals(SheetLayouts.HIT_REC_START, hit.kind)
        assertTrue(lay.hitTest(SheetLayouts.SHEET_RECORD, lay.recDoneBtn.centerX(), lay.recDoneBtn.centerY(), 0f, 0, hit))
        assertEquals(SheetLayouts.HIT_REC_DONE, hit.kind)
    }

    @Test
    fun sheetCal_slidersAndActions() {
        val lay = SheetLayouts()
        lay.build(1280f, 960f, SheetLayouts.SHEET_CAL, 0)
        val hit = Hit()

        // HTML 设计稿：880×514，2×2 校准卡（各 141 高）：0/2 上屏在左列，1/3 下屏在右列
        assertEquals(SheetLayouts.CAL_W, lay.card.width(), 0.01f)
        assertEquals(880f, lay.card.width(), 0.01f)
        assertEquals(SheetLayouts.CAL_H, lay.card.height(), 0.01f)
        assertEquals(514f, lay.card.height(), 0.01f)
        for (i in 0 until 4) {
            assertEquals("calCard$i 高", SheetLayouts.CAL_CARD_H, lay.calCards[i].height(), 0.01f)
            assertEquals("calCard$i 高 141", 141f, lay.calCards[i].height(), 0.01f)
            assertInside(lay.calCards[i], "calCard$i")
            assertEquals("calSlider$i 高", SheetLayouts.CAL_TRACK_H, lay.calSliders[i].height(), 0.01f)
            assertEquals("calSlider$i 高 46", 46f, lay.calSliders[i].height(), 0.01f)
            assertTouch(lay.calSliders[i], "calSlider$i")
            assertInside(lay.calSliders[i], "calSlider$i")
            assertTrue("calSlider$i 在所属卡内", lay.calCards[i].contains(lay.calSliders[i].centerX(), lay.calSliders[i].centerY()))
            assertEquals("滑杆左右内边距 22", SheetLayouts.CAL_CARD_PAD_X, lay.calSliders[i].left - lay.calCards[i].left, 0.01f)
        }
        assertEquals("上屏组左右对齐", lay.calCards[0].left, lay.calCards[2].left, 0.01f)
        assertEquals("下屏组左右对齐", lay.calCards[1].left, lay.calCards[3].left, 0.01f)
        assertTrue("上屏组在左列", lay.calCards[1].left > lay.calCards[0].right)
        assertEquals("第二行在上屏组下方", SheetLayouts.CAL_GRID_GAP, lay.calCards[2].top - lay.calCards[0].bottom, 0.01f)
        // 顶栏「恢复默认」54 高胶囊在关闭键左侧
        assertEquals(54f, lay.calResetBtn.height(), 0.01f)
        assertTouch(lay.calResetBtn, "cal.reset")
        assertEquals(lay.closeBtn.left - 12f, lay.calResetBtn.right, 0.01f)
        assertEquals(SheetLayouts.CAL_FOOT_H, lay.calDoneBtn.height(), 0.01f)
        assertTrue("完成按钮在滑杆下方", lay.calDoneBtn.top > lay.calCards[3].bottom)
        assertTrue("动作按钮在卡内", lay.calDoneBtn.bottom <= lay.card.bottom)

        for (i in 0 until 4) {
            assertTrue(lay.hitTest(SheetLayouts.SHEET_CAL, lay.calSliders[i].centerX(), lay.calSliders[i].centerY(), 0f, 0, hit))
            assertEquals(SheetLayouts.HIT_CAL_SLIDER, hit.kind)
            assertEquals(i, hit.index)
            assertEquals(50, hit.value)
        }
        assertTrue(lay.hitTest(SheetLayouts.SHEET_CAL, lay.calResetBtn.centerX(), lay.calResetBtn.centerY(), 0f, 0, hit))
        assertEquals(SheetLayouts.HIT_CAL_RESET, hit.kind)
        assertTrue(lay.hitTest(SheetLayouts.SHEET_CAL, lay.calDoneBtn.centerX(), lay.calDoneBtn.centerY(), 0f, 0, hit))
        assertEquals(SheetLayouts.HIT_CAL_DONE, hit.kind)
        assertTrue(lay.hitTest(SheetLayouts.SHEET_CAL, 10f, 10f, 0f, 0, hit))
        assertEquals(SheetLayouts.HIT_BACKDROP, hit.kind)
        assertEquals(0f, SheetLayouts.sliderRatio(lay.calSliders[0], lay.calSliders[0].left), 0.0001f)
        assertEquals(1f, SheetLayouts.sliderRatio(lay.calSliders[0], lay.calSliders[0].right), 0.0001f)
    }
    @Test
    fun allSheets_rectsStayInsideCanvasAndCloseIsTappable() {
        val types = intArrayOf(
            SheetLayouts.SHEET_MEM,
            SheetLayouts.SHEET_THERMAL,
            SheetLayouts.SHEET_WIFI,
            SheetLayouts.SHEET_BT,
            SheetLayouts.SHEET_SHOT,
            SheetLayouts.SHEET_RECORD,
            SheetLayouts.SHEET_CAL,
        )
        val items = intArrayOf(6, 0, 6, 6, 0, 0, 0)
        val lay = SheetLayouts()
        val hit = Hit()
        for (k in types.indices) {
            val type = types[k]
            lay.build(1280f, 960f, type, items[k])
            assertTrue("SHEET_$type 容器非空", lay.card.width() > 0f && lay.card.height() > 0f)
            assertEquals("SHEET_$type 水平居中", 640f, lay.card.centerX(), 0.01f)
            assertEquals("SHEET_$type 垂直居中", 480f, lay.card.centerY(), 0.01f)
            assertInside(lay.card, "sheet$type.card")
            assertInside(lay.closeBtn, "sheet$type.close")
            assertTouch(lay.closeBtn, "sheet$type.close")
            assertTrue("关闭键在卡内", lay.card.contains(lay.closeBtn.centerX(), lay.closeBtn.centerY()))

            for ((name, r) in sheetRects(lay, type)) assertInside(r, "SHEET_$type.$name")

            assertTrue(lay.hitTest(type, lay.closeBtn.centerX(), lay.closeBtn.centerY(), 0f, items[k], hit))
            assertEquals(SheetLayouts.HIT_CLOSE, hit.kind)
            assertTrue(lay.hitTest(type, 8f, 8f, 0f, items[k], hit))
            assertEquals(SheetLayouts.HIT_BACKDROP, hit.kind)
            // 不匹配的弹层类型不命中
            assertFalse(lay.hitTest(SheetLayouts.SHEET_NONE, 640f, 480f, 0f, 0, hit))
        }
        // 未构建任何弹层时一切为 0
        lay.build(1280f, 960f, SheetLayouts.SHEET_NONE, 0)
        assertEquals(0f, lay.card.width(), 0.01f)
        assertFalse(lay.hitTest(SheetLayouts.SHEET_NONE, 640f, 480f, 0f, 0, hit))
    }

    private fun sheetRects(lay: SheetLayouts, type: Int): List<Pair<String, BRect>> {
        val out = ArrayList<Pair<String, BRect>>(20)
        when (type) {
            SheetLayouts.SHEET_MEM -> {
                out.add("summary" to lay.memSummary)
                out.add("segBar" to lay.memSegBar)
                out.add("listClip" to lay.listClip)
                out.add("selectAll" to lay.memSelectAll)
                out.add("cleanNow" to lay.memCleanNow)
            }
            SheetLayouts.SHEET_THERMAL -> {
                out.add("chartRect" to lay.chartRect)
                for (i in 0 until 4) out.add("zone$i" to lay.zoneCards[i])
                for (i in 0 until 4) out.add("fanSeg$i" to lay.fanSegs[i])
            }
            SheetLayouts.SHEET_WIFI -> {
                out.add("masterSwitch" to lay.masterSwitch)
                out.add("masterSwitchTouch" to lay.masterSwitchTouch)
                out.add("refreshBtn" to lay.refreshBtn)
                out.add("sysSettingsBtn" to lay.sysSettingsBtn)
                out.add("connectedCard" to lay.connectedCard)
                out.add("disconnectBtn" to lay.disconnectBtn)
                out.add("listClip" to lay.listClip)
            }
            SheetLayouts.SHEET_BT -> {
                out.add("masterSwitch" to lay.masterSwitch)
                out.add("refreshBtn" to lay.refreshBtn)
                out.add("pairBtn" to lay.pairBtn)
                out.add("listClip" to lay.listClip)
            }
            SheetLayouts.SHEET_SHOT -> {
                for (i in 0 until 3) out.add("shotTarget$i" to lay.shotTargets[i])
                out.add("copySwitch" to lay.copySwitch)
                out.add("copySwitchTouch" to lay.copySwitchTouch)
            }
            SheetLayouts.SHEET_RECORD -> {
                for (i in 0 until 3) out.add("recTargetSeg$i" to lay.recTargetSegs[i])
                for (i in 0 until 2) out.add("recFpsSeg$i" to lay.recFpsSegs[i])
                out.add("recInternalSwitch" to lay.recInternalSwitch)
                out.add("recInternalSwitchTouch" to lay.recInternalSwitchTouch)
                out.add("recMicSwitch" to lay.recMicSwitch)
                out.add("recMicSwitchTouch" to lay.recMicSwitchTouch)
                out.add("recStartBtn" to lay.recStartBtn)
                out.add("recDoneBtn" to lay.recDoneBtn)
            }
            SheetLayouts.SHEET_CAL -> {
                for (i in 0 until 4) out.add("calSlider$i" to lay.calSliders[i])
                out.add("calResetBtn" to lay.calResetBtn)
                out.add("calDoneBtn" to lay.calDoneBtn)
            }
        }
        return out
    }

    /**
     * 三张列表弹层（内存 2 列网格 / Wi-Fi / 蓝牙）的滚动物理：
     * 上限为正、滚到底时最后一行（或最后一张后台卡）底边正好贴住裁切区底边、仍可点中。
     */
    @Test
    fun sheetLists_scrollStopsExactlyAtLastRow() {
        val lay = SheetLayouts()
        val hit = Hit()
        val row = BRect()

        // 内存弹层：后台 2 列网格，滚到底时最后一张卡的底边贴住裁切区底边
        lay.build(1280f, 960f, SheetLayouts.SHEET_MEM, 8)
        assertTrue("sheet MEM 应有可滚动空间", lay.maxScroll > 0f)
        val lastOrdinal = lay.memBgRows() * 2 - 1
        assertTrue(lay.memBgCard(lastOrdinal, lay.maxScroll, row))
        assertEquals("sheet MEM 末卡高", SheetLayouts.MEM_BG_H, row.height(), 0.01f)
        assertEquals("sheet MEM 末卡底边", lay.listClip.bottom, row.bottom, 0.01f)
        assertTrue(
            "sheet MEM 末卡应可点中",
            lay.hitTest(SheetLayouts.SHEET_MEM, row.centerX(), row.centerY(), lay.maxScroll, 8, hit),
        )
        assertEquals("sheet MEM 末卡 kind", SheetLayouts.HIT_ROW, hit.kind)
        assertEquals("sheet MEM 末卡 index", lastOrdinal, hit.index)

        val sheet = intArrayOf(SheetLayouts.SHEET_WIFI, SheetLayouts.SHEET_BT)
        val rowH = floatArrayOf(SheetLayouts.WIFI_ROW_H, SheetLayouts.BT_ROW_H)
        val count = intArrayOf(9, 9)
        for (c in sheet.indices) {
            lay.build(1280f, 960f, sheet[c], count[c])
            assertTrue("sheet ${sheet[c]} 应有可滚动空间", lay.maxScroll > 0f)

            // 顶部第 0 行紧贴裁切区上沿
            assertTrue(lay.rowRect(0, 0f, row))
            assertEquals("sheet ${sheet[c]} 首行顶边", lay.listClip.top, row.top, 0.01f)

            // 滚到底：末行底边 == 裁切区底边，且行高不变
            assertTrue(lay.rowRect(count[c] - 1, lay.maxScroll, row))
            assertEquals("sheet ${sheet[c]} 末行高", rowH[c], row.height(), 0.01f)
            assertEquals("sheet ${sheet[c]} 末行底边", lay.listClip.bottom, row.bottom, 0.01f)
            assertTrue("sheet ${sheet[c]} 末行必须落在 1280×960 内", row.bottom <= 960f)

            // 滚到底时点末行中心 → 命中该行
            assertTrue(
                "sheet ${sheet[c]} 末行应可点中",
                lay.hitTest(sheet[c], row.centerX(), row.centerY(), lay.maxScroll, count[c], hit),
            )
            assertEquals("sheet ${sheet[c]} 末行 kind", SheetLayouts.HIT_ROW, hit.kind)
            assertEquals("sheet ${sheet[c]} 末行 index", count[c] - 1, hit.index)

            // 超出末行的位置不应命中任何行
            assertFalse(
                "sheet ${sheet[c]} 越界行不命中",
                lay.hitTest(sheet[c], row.centerX(), row.bottom + 4f, lay.maxScroll, count[c], hit) &&
                    hit.kind == SheetLayouts.HIT_ROW,
            )
        }
    }
}
