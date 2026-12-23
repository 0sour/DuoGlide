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
        assertEquals(134f, NotifsLayout.CARD_H, 0.01f)
        // 卡片不重叠、按顺序向下
        for (i in 1 until lay.cards.size) {
            assertTrue(lay.cards[i].top > lay.cards[i - 1].bottom)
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
        // 右下关闭按钮 54×54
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

    @Test
    fun recordSheet_targetFpsSwitchesAndButtons() {
        val lay = RecordSheetLayout()
        lay.build(1280f, 960f, measure)
        assertEquals(900f, lay.sheet.w, 0.01f)
        assertEquals(1280f - 900f, lay.sheet.l * 2f, 0.01f)
        assertEquals(3, lay.targetButtons.size)
        assertEquals(2, lay.fpsButtons.size)
        // 分段按钮位于弹层内右侧
        for (b in lay.targetButtons) assertTrue(b.rect.r <= lay.rowsR + 0.01f && b.rect.r > lay.rowsR - 200f)
        val hit = ConsoleLayout.Hit()
        // 目标「下屏」
        val down = lay.targetButtons[2]
        assertTrue(lay.hit(down.rect.l + 4f, down.rect.t + 4f, hit))
        assertEquals(RecordSheetLayout.HIT_TARGET, hit.kind)
        assertEquals(2, hit.value)
        // 帧率 30
        val fps30 = lay.fpsButtons[1]
        assertTrue(lay.hit(fps30.rect.l + 4f, fps30.rect.t + 4f, hit))
        assertEquals(RecordSheetLayout.HIT_FPS, hit.kind)
        assertEquals(30, hit.value)
        // 内录 / 麦克风开关
        assertTrue(lay.hit(lay.audioSwitch.l + 10f, lay.audioSwitch.t + 10f, hit))
        assertEquals(RecordSheetLayout.HIT_AUDIO, hit.kind)
        assertTrue(lay.hit(lay.micSwitch.l + 10f, lay.micSwitch.t + 10f, hit))
        assertEquals(RecordSheetLayout.HIT_MIC, hit.kind)
        // 取消 / 开始
        assertTrue(lay.hit(lay.cancel.centerX(), lay.cancel.centerY(), hit))
        assertEquals(RecordSheetLayout.HIT_CANCEL, hit.kind)
        assertTrue(lay.hit(lay.start.centerX(), lay.start.centerY(), hit))
        assertEquals(RecordSheetLayout.HIT_START, hit.kind)
        // 关闭按钮
        assertTrue(lay.hit(lay.close.l + 5f, lay.close.t + 5f, hit))
        assertEquals(RecordSheetLayout.HIT_CLOSE, hit.kind)
        // 弹层外
        assertFalse(lay.hit(40f, 40f, hit))
        assertEquals(RecordSheetLayout.HIT_OUTSIDE, hit.kind)
    }
}
