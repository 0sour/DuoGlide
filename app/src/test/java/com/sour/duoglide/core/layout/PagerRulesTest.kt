package com.sour.duoglide.core.layout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 控制中心分页规则单测：0 = 性能检测台 / 1 = 全部控制 / 2 = 通知中心，
 * 3 = 独立实用工具页（不参与 0..2 左右滑动）。
 */
class PagerRulesTest {

    /* ------------------------------- 页序常量 ------------------------------- */

    @Test
    fun pageOrder_isPerfControlNotifs() {
        assertEquals(0, PagerRules.PAGE_PERF)
        assertEquals(1, PagerRules.PAGE_CONTROL)
        assertEquals(2, PagerRules.PAGE_NOTIFS)
        assertEquals(3, PagerRules.PAGE_UTILITY)
        // 向后兼容别名
        assertEquals(PagerRules.PAGE_PERF, PagerRules.PAGE_MAIN)
        assertEquals(PagerRules.PAGE_CONTROL, PagerRules.PAGE_CONSOLE)
        // 只有 0..2 参与滑动
        assertEquals(3, PagerRules.PAGE_COUNT)
        assertEquals(PagerRules.PAGE_COUNT, PagerRules.PAGE_LABELS.size)
        assertEquals("性能", PagerRules.PAGE_LABELS[0])
        assertEquals("控制", PagerRules.PAGE_LABELS[1])
        assertEquals("通知", PagerRules.PAGE_LABELS[2])
    }

    /* ------------------------------- 手势识别 ------------------------------- */

    @Test
    fun horizontalAndVerticalStart_useAxisRatio() {
        assertTrue(PagerRules.shouldStartHorizontal(20f, 0f))
        assertTrue(PagerRules.shouldStartHorizontal(-20f, 10f))
        assertFalse(PagerRules.shouldStartHorizontal(10f, 0f))
        // |dx| = 20 不大于 1.25 × 20 = 25 → 不算水平
        assertFalse(PagerRules.shouldStartHorizontal(20f, 20f))
        assertTrue(PagerRules.shouldStartHorizontal(40f, 20f))

        assertFalse(PagerRules.shouldStartVertical(0f, 10f))
        assertTrue(PagerRules.shouldStartVertical(0f, -20f))
        assertFalse(PagerRules.shouldStartVertical(20f, 20f))
    }

    /* -------------------------------- 松手翻页 -------------------------------- */

    @Test
    fun releaseThreshold_belowStaysOnPage() {
        assertEquals(PagerRules.PAGE_PERF, PagerRules.resolveSwipe(PagerRules.PAGE_PERF, 0, 50f).page)
        assertEquals(PagerRules.PAGE_PERF, PagerRules.resolveSwipe(PagerRules.PAGE_PERF, 0, -71.9f).page)
        assertEquals(PagerRules.PAGE_PERF, PagerRules.resolveSwipe(PagerRules.PAGE_PERF, 0, 71.9f).page)
        // 恰好 72 视为翻页
        assertEquals(PagerRules.PAGE_CONTROL, PagerRules.resolveSwipe(PagerRules.PAGE_PERF, 0, -72f).page)
    }

    @Test
    fun page0_onlySwipesLeft() {
        assertEquals(PagerRules.PAGE_CONTROL, PagerRules.resolveSwipe(0, 0, -100f).page)
        assertEquals(PagerRules.PAGE_PERF, PagerRules.resolveSwipe(0, 0, 100f).page)
        assertEquals(PagerRules.PAGE_CONTROL, PagerRules.resolveSwipe(0, 0, -600f).page)
    }

    @Test
    fun page1_swipesBothWays() {
        assertEquals(PagerRules.PAGE_NOTIFS, PagerRules.resolveSwipe(1, 0, -100f).page)
        assertEquals(PagerRules.PAGE_PERF, PagerRules.resolveSwipe(1, 0, 100f).page)
        assertEquals(PagerRules.PAGE_NOTIFS, PagerRules.resolveSwipe(1, 0, -80f).page)
        assertEquals(PagerRules.PAGE_PERF, PagerRules.resolveSwipe(1, 0, 80f).page)
    }

    @Test
    fun page2_onlySwipesRight() {
        assertEquals(PagerRules.PAGE_CONTROL, PagerRules.resolveSwipe(2, 0, 100f).page)
        assertEquals(PagerRules.PAGE_NOTIFS, PagerRules.resolveSwipe(2, 0, -100f).page)
    }

    @Test
    fun utilityPage_neverSwipes() {
        assertEquals(PagerRules.PAGE_UTILITY, PagerRules.resolveSwipe(PagerRules.PAGE_UTILITY, 0, -300f).page)
        assertEquals(PagerRules.PAGE_UTILITY, PagerRules.resolveSwipe(PagerRules.PAGE_UTILITY, 0, 300f).page)
    }

    @Test
    fun tabField_isPreservedForBackwardCompatibility() {
        assertEquals(2, PagerRules.resolveSwipe(1, 2, -100f).tab)
        assertEquals(3, PagerRules.resolveSwipe(2, 3, 100f).tab)
        assertEquals(0, PagerRules.resolveSwipe(0, 0, -100f).tab)
    }

    @Test
    fun resolveSwipePage_shortcutMatchesNav() {
        for (page in 0..3) {
            for (dx in intArrayOf(-300, -72, -10, 0, 10, 72, 300)) {
                assertEquals(
                    PagerRules.resolveSwipe(page, 0, dx.toFloat()).page,
                    PagerRules.resolveSwipePage(page, dx.toFloat()),
                )
            }
        }
    }

    @Test
    fun clampPage_keepsRangeAndUtility() {
        assertEquals(PagerRules.PAGE_PERF, PagerRules.clampPage(-4))
        assertEquals(PagerRules.PAGE_PERF, PagerRules.clampPage(0))
        assertEquals(PagerRules.PAGE_NOTIFS, PagerRules.clampPage(2))
        assertEquals(PagerRules.PAGE_NOTIFS, PagerRules.clampPage(9))
        // 实用工具页不是「越界」，原样保留
        assertEquals(PagerRules.PAGE_UTILITY, PagerRules.clampPage(PagerRules.PAGE_UTILITY))
    }

    /* ------------------------------ 方向与收起 ------------------------------ */

    @Test
    fun directionHelpers() {
        assertEquals(1, PagerRules.tabDirection(0, 1))
        assertEquals(1, PagerRules.tabDirection(1, 1))
        assertEquals(-1, PagerRules.tabDirection(3, 0))

        assertEquals(1, PagerRules.pageDirection(0, 2))
        assertEquals(1, PagerRules.pageDirection(1, 1))
        assertEquals(-1, PagerRules.pageDirection(2, 0))
    }

    @Test
    fun collapseForPage_onlyPerformanceBenchKeepsExpanded() {
        assertFalse(PagerRules.shouldCollapseForPage(PagerRules.PAGE_PERF))
        assertTrue(PagerRules.shouldCollapseForPage(PagerRules.PAGE_CONTROL))
        assertTrue(PagerRules.shouldCollapseForPage(PagerRules.PAGE_NOTIFS))
        assertTrue(PagerRules.shouldCollapseForPage(PagerRules.PAGE_UTILITY))
    }

    @Test
    fun thresholdsAndDragFactorAreStable() {
        assertEquals(16f, PagerRules.SWIPE_START_PX, 0.0001f)
        assertEquals(1.25f, PagerRules.SWIPE_AXIS_RATIO, 0.0001f)
        assertEquals(14f, PagerRules.SCROLL_START_PX, 0.0001f)
        assertEquals(72f, PagerRules.SWIPE_RELEASE_PX, 0.0001f)
        assertEquals(0.26f, PagerRules.PAGE_DRAG_FACTOR, 0.0001f)
    }

    /* ------------------------- 旧标签常量（Phase 2B 清理） ------------------------- */

    @Test
    fun legacyTabConstantsStayStableForConsolePainter() {
        assertEquals(0, PagerRules.TAB_SCREEN)
        assertEquals(1, PagerRules.TAB_PERF)
        assertEquals(2, PagerRules.TAB_DISPLAY)
        assertEquals(3, PagerRules.TAB_TOOLS)
        assertEquals(4, PagerRules.TAB_COUNT)
        assertEquals(4, PagerRules.TAB_LABELS.size)
    }

    @Test
    fun navChangedOnlyWhenLeavingPage0() {
        assertFalse(PagerRules.Nav(PagerRules.PAGE_PERF).changed)
        assertTrue(PagerRules.Nav(PagerRules.PAGE_CONTROL).changed)
        assertTrue(PagerRules.Nav(PagerRules.PAGE_NOTIFS).changed)
        assertTrue(PagerRules.Nav(PagerRules.PAGE_PERF, PagerRules.TAB_PERF).changed)
        assertTrue(PagerRules.Nav(1, 0).sameAs(PagerRules.Nav(1, 0)))
        assertNotEquals(PagerRules.Nav(1, 0), PagerRules.Nav(2, 0))
    }
}
