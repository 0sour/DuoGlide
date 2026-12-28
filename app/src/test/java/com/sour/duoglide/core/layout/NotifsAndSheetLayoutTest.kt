package com.sour.duoglide.core.layout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 通知列表页与录屏设置弹层 B 布局单测。 */
class NotifsAndSheetLayoutTest {

    private val measure: (String, Float, Int) -> Float = { s, size, _ -> s.length * size * 0.72f }

    @Test
    fun notifsList_cardsAndHits() {
        val lay = NotifsLayout()
        lay.build(1280f, 960f, NotifsLayout.MODE_LIST, 4, "4 条", measure)
        assertEquals(4, lay.cards.size)
        // 单行正文卡高 = 22×2 + 24 + 4 + 26 + 4 + 29
        assertEquals(
            NotifsLayout.CARD_PAD_V * 2f + NotifsLayout.META_H + NotifsLayout.TITLE_GAP * 2f +
                NotifsLayout.CARD_TITLE_H + NotifsLayout.DESC_LH,
            NotifsLayout.CARD_H,
            0.01f,
        )
        assertEquals(131f, NotifsLayout.CARD_H, 0.01f)
        for (i in lay.cards.indices) {
            assertEquals("card$i 高", NotifsLayout.CARD_H, lay.cards[i].height(), 0.01f)
            assertEquals("card$i 宽", lay.leftR - lay.leftL, lay.cards[i].width(), 0.01f)
        }
        // 卡片不重叠、按顺序向下
        for (i in 1 until lay.cards.size) {
            assertTrue(lay.cards[i].top > lay.cards[i - 1].bottom)
            assertEquals(
                "卡片间距 16",
                NotifsLayout.CARD_GAP,
                lay.cards[i].top - lay.cards[i - 1].bottom,
                0.01f,
            )
        }
        val hit = ConsoleLayout.Hit()
        // 头部全部清除
        assertTrue(lay.hitHeader(lay.clearAll.centerX(), lay.clearAll.centerY(), hit))
        assertEquals(NotifsLayout.HIT_CLEAR_ALL, hit.kind)
        // 卡片主体
        val c0 = lay.cards[0]
        assertTrue(lay.hitBody(c0.left + 120f, c0.top + 30f, hit))
        assertEquals(NotifsLayout.HIT_CARD, hit.kind)
        assertEquals(0, hit.index)
        // 右上关闭键 48×48
        val dismiss = BRect()
        assertTrue(lay.dismissRect(0, dismiss))
        assertEquals(NotifsLayout.DISMISS, dismiss.width(), 0.01f)
        assertEquals(NotifsLayout.DISMISS, dismiss.height(), 0.01f)
        assertTrue(lay.hitBody(c0.right - 40f, c0.centerY(), hit))
        assertEquals(NotifsLayout.HIT_DISMISS, hit.kind)
        assertEquals(0, hit.index)
        assertEquals(0f, lay.maxScroll, 0.01f)
    }

    @Test
    fun notifsScroll_whenManyRows() {
        val lay = NotifsLayout()
        lay.build(1280f, 960f, NotifsLayout.MODE_LIST, 12, "12 条", measure)
        assertEquals(12, lay.cards.size)
        assertTrue(lay.maxScroll > 300f)
    }

    @Test
    fun notifsPermissionAndEmptyModes() {
        val perm = NotifsLayout()
        perm.build(1280f, 960f, NotifsLayout.MODE_PERMISSION, 0, "未授权", measure)
        assertEquals(NotifsLayout.MODE_PERMISSION, perm.mode)
        assertEquals(0, perm.cards.size)
        val hit = ConsoleLayout.Hit()
        assertTrue(perm.hitBody(perm.grant.centerX(), perm.grant.centerY(), hit))
        assertEquals(NotifsLayout.HIT_GRANT, hit.kind)
        assertFalse(perm.hitHeader(perm.clearAll.centerX(), perm.clearAll.centerY(), hit))

        val empty = NotifsLayout()
        empty.build(1280f, 960f, NotifsLayout.MODE_EMPTY, 0, "0 条", measure)
        assertEquals(NotifsLayout.MODE_EMPTY, empty.mode)
        assertFalse(empty.hitBody(empty.centerX, 500f, hit))
    }
}
