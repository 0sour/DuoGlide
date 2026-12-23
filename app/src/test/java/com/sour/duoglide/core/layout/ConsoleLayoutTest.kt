package com.sour.duoglide.core.layout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 全部控制页 B 布局单测（1280×960）：头部 4 标签、四个标签页控件与命中。 */
class ConsoleLayoutTest {

    private val measure: (String, Float, Int) -> Float = { s, size, _ -> s.length * size * 0.72f }

    private fun build(tab: Int): ConsoleLayout {
        val lay = ConsoleLayout()
        lay.build(1280f, 960f, tab, measure)
        return lay
    }

    @Test
    fun headerTabsHitTesting() {
        val lay = build(PagerRules.TAB_SCREEN)
        val hit = ConsoleLayout.Hit()
        for (i in 0 until PagerRules.TAB_COUNT) {
            val r = lay.tabs[i]
            assertTrue(lay.hitHeader(r.centerX(), r.centerY(), hit))
            assertEquals(ConsoleLayout.HIT_TAB, hit.kind)
            assertEquals(i, hit.index)
        }
        assertTrue(!lay.hitHeader(100f, 130f, hit))
        // 标签在头部内右侧排列且互不重叠
        for (i in 1 until PagerRules.TAB_COUNT) assertTrue(lay.tabs[i].left > lay.tabs[i - 1].right)
        assertEquals(114f, lay.headTop, 0.01f)
    }

    @Test
    fun screenTab_threeGroupsAndSixSliders() {
        val lay = build(PagerRules.TAB_SCREEN)
        assertEquals(3, lay.groups.size)
        val seg = lay.segs.first { it.id == ConsoleLayout.SEG_SCREEN_MODE }
        assertEquals(3, seg.buttons.size)
        val hit = ConsoleLayout.Hit()
        val btn = seg.buttons[1]
        // seg.buttons 位于 bodyTop 之下；hitBody 使用内容坐标
        assertTrue(lay.hitBody(btn.rect.l + 4f, btn.rect.t + 4f, hit))
        assertEquals(ConsoleLayout.HIT_SEG, hit.kind)
        assertEquals(ConsoleLayout.SEG_SCREEN_MODE, hit.index)
        assertEquals(1, hit.value)

        // 亮度 3 + 音量 3 = 6 个滑杆，左右两列
        assertEquals(6, lay.sliders.size)
        val bright = lay.sliders.first { it.id == ConsoleLayout.SL_BRIGHT_DUAL }
        val volume = lay.sliders.first { it.id == ConsoleLayout.SL_VOL_MEDIA }
        assertTrue(bright.row.r < volume.row.l)
        val s = lay.sliders.first { it.id == ConsoleLayout.SL_BRIGHT_DUAL }
        assertEquals(50, s.valueAt((s.trackL + s.trackR) / 2f))
        assertTrue(lay.hitBody(s.row.l + 8f, s.cy, hit))
        assertEquals(ConsoleLayout.HIT_SLIDER, hit.kind)
    }

    @Test
    fun perfTab_memoryReadoutAndCleanAction() {
        val lay = build(PagerRules.TAB_PERF)
        assertEquals(2, lay.groups.size)
        assertEquals(4, lay.segs.size) // 性能 / 风扇 / 刷新率 / 焦点锁
        assertEquals(ConsoleLayout.SEG_PERF, lay.segs[0].id)
        assertEquals(4, lay.segs.first { it.id == ConsoleLayout.SEG_FAN }.buttons.size)
        val clean = lay.actions.first { it.id == ConsoleLayout.ACT_CLEAN }
        assertNotNull(clean)
        assertTrue(lay.memReadout.width() > 400f && lay.memReadout.height() > 400f)
        assertTrue(lay.memBar.top > lay.memReadout.centerY()) // 进度条位于读数块中下部
        assertTrue(lay.memBar.bottom < lay.memReadout.bottom)
        val hit = ConsoleLayout.Hit()
        assertTrue(lay.hitBody(clean.button.centerX(), clean.button.centerY(), hit))
        assertEquals(ConsoleLayout.HIT_ACTION, hit.kind)
        assertEquals(ConsoleLayout.ACT_CLEAN, hit.index)
    }

    @Test
    fun displayTab_fourSlidersResetAndInfo() {
        val lay = build(PagerRules.TAB_DISPLAY)
        assertEquals(2, lay.groups.size)
        assertEquals(4, lay.sliders.size)
        val reset = lay.actions.first { it.id == ConsoleLayout.ACT_RESET_DISPLAY }
        assertTrue(reset.button.top < lay.bodyTop + 100f)
        val hit = ConsoleLayout.Hit()
        assertTrue(lay.hitBody(reset.button.centerX(), reset.button.centerY(), hit))
        assertEquals(ConsoleLayout.HIT_ACTION, hit.kind)
        assertEquals(ConsoleLayout.ACT_RESET_DISPLAY, hit.index)
        val sat = lay.sliders.first { it.id == ConsoleLayout.SL_SAT_UPPER }
        assertEquals(0, sat.minV)
        assertEquals(100, sat.maxV)
        assertTrue(lay.infoContent.width() > 300f && lay.infoContent.height() > 300f)
    }

    @Test
    fun toolsTab_audioSegAndTwoActions() {
        val lay = build(PagerRules.TAB_TOOLS)
        assertEquals(2, lay.groups.size)
        assertEquals(1, lay.segs.size)
        assertEquals(ConsoleLayout.SEG_AUDIO, lay.segs[0].id)
        assertEquals(3, lay.segs[0].buttons.size)
        assertEquals(2, lay.actions.size)
        val rec = lay.actions.first { it.id == ConsoleLayout.ACT_RECORD }
        val drawer = lay.actions.first { it.id == ConsoleLayout.ACT_DRAWER }
        assertTrue(drawer.button.top > rec.button.top)
        val hit = ConsoleLayout.Hit()
        assertTrue(lay.hitBody(drawer.button.centerX(), drawer.button.centerY(), hit))
        assertEquals(ConsoleLayout.HIT_ACTION, hit.kind)
        assertEquals(ConsoleLayout.ACT_DRAWER, hit.index)
    }
}
