package com.sour.duoglide.core.layout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 最近任务 B 布局单测：头部按钮 / 轮播位姿 / 卡片操作 / 页脚 / Dock 命中。 */
class RecentsMetricsTest {

    private val w = 1280f
    private val h = 960f

    @Test
    fun headerButtons_andDockGeometry() {
        val close = RecentsMetrics.headerCloseRect(w)
        val all = RecentsMetrics.closeAllRect(w)
        val drawer = RecentsMetrics.headerDrawerRect(w)
        assertEquals(68f, close.r - close.l, 0.01f)
        assertTrue(all.r < close.l && drawer.r < all.l)
        assertEquals(72f, all.b - all.t, 0.01f)
        assertEquals(w - RecentsMetrics.PAD_R, close.r, 0.01f)

        val dock = RecentsMetrics.dockRect(w, h)
        assertEquals(128f, dock.b - dock.t, 0.01f)
        assertEquals(h - RecentsMetrics.PAD_BOTTOM, dock.b, 0.01f)
        val app0 = RecentsMetrics.dockAppRect(0, h)
        val app6 = RecentsMetrics.dockAppRect(6, h)
        assertEquals(92f, app0.r - app0.l, 0.01f)
        assertTrue(app6.l > app0.l && app6.r <= dock.r)
        val dd = RecentsMetrics.dockDrawerRect(w, h)
        assertEquals(86f, dd.b - dd.t, 0.01f)
        assertTrue(dd.l > app6.r)
        // 页脚位于 Dock 之上，舞台位于页脚之上
        assertTrue(RecentsMetrics.stageBottom(h) < RecentsMetrics.footerTop(h))
        assertTrue(RecentsMetrics.footerTop(h) + RecentsMetrics.FOOTER_ROW_H < dock.t)
    }

    @Test
    fun hitTest_emptyStateDockAndHeader() {
        val closeRect = RecentsMetrics.headerCloseRect(w)
        val hit = RecentsMetrics.hitTest(closeRect.centerX, closeRect.centerY, w, h, 0, 0, 0f, 0f, true, dockCount = 7)
        assertEquals(RecentsMetrics.HIT_HEADER_CLOSE, hit.kind)
        val closeAll = RecentsMetrics.closeAllRect(w)
        assertEquals(RecentsMetrics.HIT_CLOSE_ALL, RecentsMetrics.hitTest(closeAll.centerX, closeAll.centerY, w, h, 0, 0, 0f, 0f, true, dockCount = 7).kind)
        val hd = RecentsMetrics.headerDrawerRect(w)
        val dh = RecentsMetrics.hitTest(hd.centerX, hd.centerY, w, h, 0, 0, 0f, 0f, true, dockCount = 7)
        assertEquals(RecentsMetrics.HIT_OPEN_DRAWER, dh.kind)
        assertEquals(0, dh.index)

        val home = RecentsMetrics.emptyHomeRect(w, h)
        assertEquals(RecentsMetrics.HIT_EMPTY_HOME, RecentsMetrics.hitTest(home.centerX, home.centerY, w, h, 0, 0, 0f, 0f, true, dockCount = 7).kind)

        val dockApp = RecentsMetrics.dockAppRect(2, h)
        val da = RecentsMetrics.hitTest(dockApp.centerX, dockApp.centerY, w, h, 0, 0, 0f, 0f, true, dockCount = 7)
        assertEquals(RecentsMetrics.HIT_DOCK_APP, da.kind)
        assertEquals(2, da.index)
        val dd = RecentsMetrics.dockDrawerRect(w, h)
        val dr = RecentsMetrics.hitTest(dd.centerX, dd.centerY, w, h, 0, 0, 0f, 0f, true, dockCount = 7)
        assertEquals(RecentsMetrics.HIT_OPEN_DRAWER, dr.kind)
        assertEquals(1, dr.index)
        // Dock 第 8 个位置（count=7 时未绘制）→ 不命中的应用
        val app7 = RecentsMetrics.dockAppRect(7, h)
        val d7 = RecentsMetrics.hitTest(app7.centerX, app7.centerY, w, h, 0, 0, 0f, 0f, true, dockCount = 7)
        assertEquals(RecentsMetrics.HIT_NONE, d7.kind)
    }

    @Test
    fun hitTest_carouselCardActionsAndFooter() {
        val sel = 1
        val count = 5
        val pose = RecentsMetrics.CardPose()
        val cx = w / 2f
        val cy = RecentsMetrics.emptyStageCy(h) + RecentsMetrics.CY[0]
        fun hitLocal(lx: Float, ly: Float) = RecentsMetrics.hitTest(
            cx + lx, cy + ly, w, h, count, sel, sel.toFloat(), 0f, true, pose, dockCount = 7,
        )
        assertEquals(RecentsMetrics.HIT_ACTIVE_CARD, hitLocal(0f, -100f).kind)
        assertEquals(sel, hitLocal(0f, -100f).taskIndex)
        assertEquals(RecentsMetrics.HIT_ACTION_OPEN, hitLocal(RecentsMetrics.ACTION_OPEN[0] + 6f, RecentsMetrics.ACTION_TOP + 4f).kind)
        assertEquals(RecentsMetrics.HIT_ACTION_MOVE, hitLocal(RecentsMetrics.ACTION_MOVE[0] + 6f, RecentsMetrics.ACTION_TOP + 4f).kind)
        assertEquals(RecentsMetrics.HIT_ACTION_CLOSE, hitLocal(RecentsMetrics.ACTION_CLOSE[0] + 6f, RecentsMetrics.ACTION_TOP + 4f).kind)

        // 侧卡（右侧 1 位）命中 → side card index 2
        val side = RecentsMetrics.hitTest(
            cx + RecentsMetrics.CX[1], cy + RecentsMetrics.CY[1], w, h, count, sel, sel.toFloat(), 0f, true, pose, dockCount = 7,
        )
        assertEquals(RecentsMetrics.HIT_SIDE_CARD, side.kind)
        assertEquals(2, side.taskIndex)

        // 页脚上一张 / 下一张 / 圆点
        val prev = RecentsMetrics.footerPrevRect(h)
        assertEquals(RecentsMetrics.HIT_PREV, RecentsMetrics.hitTest(prev.centerX, prev.centerY, w, h, count, sel, 1f, 0f, true, pose, dockCount = 7).kind)
        val next = RecentsMetrics.footerNextRect(w, h)
        assertEquals(RecentsMetrics.HIT_NEXT, RecentsMetrics.hitTest(next.centerX, next.centerY, w, h, count, sel, 1f, 0f, true, pose, dockCount = 7).kind)
        val dot3 = RecentsMetrics.dotRect(3, h)
        val dh = RecentsMetrics.hitTest(dot3.centerX, dot3.centerY, w, h, count, sel, 1f, 0f, true, pose, dockCount = 7)
        assertEquals(RecentsMetrics.HIT_DOT, dh.kind)
        assertEquals(3, dh.index)
    }

    @Test
    fun poseInterpolation_andSwipeRules() {
        val p0 = RecentsMetrics.CardPose()
        RecentsMetrics.poseFor(0, 0f, 0f, p0)
        assertEquals(1f, p0.scale, 0.001f)
        assertEquals(1f, p0.alpha, 0.001f)
        assertTrue(p0.visible)

        RecentsMetrics.poseFor(1, 0f, 0f, p0)
        assertEquals(RecentsMetrics.CX[1], p0.cx, 0.01f)
        assertEquals(0.8f, p0.scale, 0.001f)
        assertEquals(0.74f, p0.alpha, 0.001f)

        // 0.5 处为线性插值
        RecentsMetrics.poseFor(0, 0.5f, 0f, p0)
        assertTrue(p0.cx < 0f && p0.scale in 0.8f..1f)

        assertEquals(0, RecentsMetrics.targetAfterSwipe(0, 5, 10f))
        assertEquals(1, RecentsMetrics.targetAfterSwipe(0, 5, -80f))
        assertEquals(3, RecentsMetrics.targetAfterSwipe(4, 5, 80f))
        assertEquals(0, RecentsMetrics.targetAfterSwipe(0, 5, 80f))
        assertTrue(RecentsMetrics.isHorizontalDrag(30f, 4f))
        assertFalse(RecentsMetrics.isHorizontalDrag(8f, 4f))
        assertTrue(RecentsMetrics.isVerticalDrag(4f, 30f))
    }
}
