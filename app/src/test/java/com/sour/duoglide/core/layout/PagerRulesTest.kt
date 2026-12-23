package com.sour.duoglide.core.layout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PagerRulesTest {

    @Test
    fun horizontalStartThreshold() {
        assertTrue(PagerRules.shouldStartHorizontal(20f, 0f))
        assertTrue(PagerRules.shouldStartHorizontal(-20f, 10f))
        assertFalse(PagerRules.shouldStartHorizontal(10f, 0f))
        assertFalse(PagerRules.shouldStartHorizontal(20f, 20f))
        assertFalse(PagerRules.shouldStartVertical(0f, 10f))
        assertTrue(PagerRules.shouldStartVertical(0f, -20f))
    }

    @Test
    fun mainPageSwipe() {
        assertEquals(PagerRules.PAGE_CONSOLE, PagerRules.resolveSwipe(0, 0, -100f).page)
        assertEquals(PagerRules.PAGE_NOTIFS, PagerRules.resolveSwipe(0, 0, 100f).page)
        assertEquals(0, PagerRules.resolveSwipe(0, 0, 50f).page)
        assertEquals(0, PagerRules.resolveSwipe(0, 0, -71.9f).page)
        assertEquals(PagerRules.PAGE_CONSOLE, PagerRules.resolveSwipe(0, 0, -72f).page)
    }

    @Test
    fun notifsPageSwipe() {
        val left = PagerRules.resolveSwipe(2, 0, -120f)
        assertEquals(PagerRules.PAGE_MAIN, left.page)
        val right = PagerRules.resolveSwipe(2, 0, 120f)
        assertEquals(PagerRules.PAGE_NOTIFS, right.page)
    }

    @Test
    fun consoleTabCycling() {
        assertEquals(1, PagerRules.resolveSwipe(1, 0, -90f).tab)
        assertEquals(PagerRules.PAGE_CONSOLE, PagerRules.resolveSwipe(1, 0, -90f).page)
        // 首标签右滑回主页面
        val first = PagerRules.resolveSwipe(1, 0, 90f)
        assertEquals(PagerRules.PAGE_MAIN, first.page)
        // 末标签左滑保持
        val last = PagerRules.resolveSwipe(1, 3, -90f)
        assertEquals(PagerRules.PAGE_CONSOLE, last.page)
        assertEquals(3, last.tab)
        // 中间标签左 / 右
        assertEquals(2, PagerRules.resolveSwipe(1, 1, -90f).tab)
        assertEquals(0, PagerRules.resolveSwipe(1, 1, 90f).tab)
    }

    @Test
    fun miscRules() {
        assertEquals(1, PagerRules.tabDirection(0, 1))
        assertEquals(1, PagerRules.tabDirection(1, 1))
        assertEquals(-1, PagerRules.tabDirection(3, 0))
        assertFalse(PagerRules.shouldCollapseForPage(0))
        assertTrue(PagerRules.shouldCollapseForPage(1))
        assertTrue(PagerRules.shouldCollapseForPage(2))
        assertEquals(0.26f, PagerRules.PAGE_DRAG_FACTOR, 0.0001f)
    }
}
