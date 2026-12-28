package com.sour.duoglide.core.layout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 最近任务 M3 Expressive 布局单测：顶栏按钮 / 轮播位姿 / 卡片操作条 / 页脚 / Dock 命中。
 * 坐标断言与 `原型/性能检测台/recents.html`（1280×960）逐条对齐。
 */
class RecentsMetricsTest {

    private val w = 1280f
    private val h = 960f

    @Test
    fun headerButtons_andDockGeometry() {
        val close = RecentsMetrics.headerCloseRect(w)
        val all = RecentsMetrics.closeAllRect(w)
        val drawer = RecentsMetrics.headerDrawerRect(w)

        // 顶栏：y = 18 .. 90（高 72），58×58 圆形关闭键贴右
        assertEquals(RecentsMetrics.CLOSE_BTN, close.r - close.l, 0.01f)
        assertEquals(RecentsMetrics.CLOSE_BTN, close.b - close.t, 0.01f)
        assertEquals(RecentsMetrics.PAD_TOP + RecentsMetrics.HEADER_H, close.b, 0.01f)
        assertEquals(90f, close.b, 0.01f)
        assertEquals(w - RecentsMetrics.PAD_R, close.r, 0.01f)

        // 四个顶栏控件等高、自右向左排列且互不重叠：✕ → 主题(moon) → 全部关闭 → 应用抽屉
        assertEquals(RecentsMetrics.HEADER_BTN_H, all.b - all.t, 0.01f)
        assertEquals(RecentsMetrics.HEADER_BTN_H, drawer.b - drawer.t, 0.01f)
        assertTrue(all.r < close.l)
        assertTrue(drawer.r < all.l)
        assertTrue(drawer.l > RecentsMetrics.COUNT_PILL_L)
        // ✕ 与「全部关闭」之间还夹着 52 的 moon，故间距 = 52 + 10 + 10
        assertEquals(RecentsMetrics.MOON_BTN + RecentsMetrics.HEADER_GAP * 2f, close.l - all.r, 0.01f)
        assertEquals(RecentsMetrics.HEADER_GAP, all.l - drawer.r, 0.01f)

        val moon = RecentsMetrics.headerMoonRect(w)
        assertEquals(RecentsMetrics.MOON_BTN, moon.r - moon.l, 0.01f)
        assertEquals(RecentsMetrics.MOON_BTN, moon.b - moon.t, 0.01f)
        assertEquals(RecentsMetrics.HEADER_GAP, close.l - moon.r, 0.01f)
        assertEquals(RecentsMetrics.HEADER_GAP, moon.l - all.r, 0.01f)
        // 新增：主题按钮命中 HIT_THEME
        assertEquals(
            RecentsMetrics.HIT_THEME,
            RecentsMetrics.hitTest(moon.centerX, moon.centerY, w, h, 0, 0, 0f, 0f, true, dockCount = 7).kind,
        )
        // 品牌标 52 位于 36..88，标题从 102 起
        val brand = RecentsMetrics.brandRect()
        assertEquals(RecentsMetrics.PAD_L, brand.l, 0.01f)
        assertEquals(RecentsMetrics.PAD_L + RecentsMetrics.BRAND_SIZE, brand.r, 0.01f)
        assertEquals(88f, brand.r, 0.01f)
        assertEquals(RecentsMetrics.PAD_L + RecentsMetrics.BRAND_SIZE + RecentsMetrics.BRAND_GAP, RecentsMetrics.TITLE_X, 0.01f)
        assertEquals(102f, RecentsMetrics.TITLE_X, 0.01f)

        // Dock：116 高、圆角 34、贴底 24（y 820..936）
        val dock = RecentsMetrics.dockRect(w, h)
        assertEquals(RecentsMetrics.DOCK_H, dock.b - dock.t, 0.01f)
        assertEquals(116f, dock.b - dock.t, 0.01f)
        assertEquals(820f, dock.t, 0.01f)
        assertEquals(936f, dock.b, 0.01f)
        assertEquals(h - RecentsMetrics.PAD_BOTTOM, dock.b, 0.01f)
        assertEquals(RecentsMetrics.PAD_L, dock.l, 0.01f)

        val app0 = RecentsMetrics.dockAppRect(0, h)
        val app6 = RecentsMetrics.dockAppRect(6, h)
        assertEquals(RecentsMetrics.DOCK_APP_SIZE, app0.r - app0.l, 0.01f)
        // 首个图标位于「最近应用」标签与分隔线之后
        assertEquals(
            RecentsMetrics.DOCK_PAD_L + RecentsMetrics.DOCK_LABEL_W + RecentsMetrics.DOCK_SEP_GAP * 2f + 1f,
            app0.l - dock.l,
            0.01f,
        )
        assertTrue(app6.l > app0.l)
        assertTrue(app6.r <= dock.r)
        // 运行中指示点 18×18
        assertEquals(18f, RecentsMetrics.DOCK_RUN_W, 0.01f)
        assertEquals(18f, RecentsMetrics.DOCK_RUN_H, 0.01f)

        val dd = RecentsMetrics.dockDrawerRect(w, h)
        assertEquals(RecentsMetrics.DOCK_DRAWER_H, dd.b - dd.t, 0.01f)
        assertEquals(74f, dd.b - dd.t, 0.01f)
        assertTrue(dd.l > app6.r)
        assertTrue(dd.r < dock.r)

        // 页脚位于 Dock 之上，舞台位于页脚之上
        assertEquals(dock.t - RecentsMetrics.DOCK_MARGIN_TOP - RecentsMetrics.FOOTER_ROW_H, RecentsMetrics.footerTop(h), 0.01f)
        assertTrue(RecentsMetrics.stageBottom(h) < RecentsMetrics.footerTop(h))
        assertTrue(RecentsMetrics.footerTop(h) + RecentsMetrics.FOOTER_ROW_H < dock.t)
        assertEquals(
            RecentsMetrics.NAV_BTN,
            RecentsMetrics.footerPrevRect(h).b - RecentsMetrics.footerPrevRect(h).t,
            0.01f,
        )
    }

    @Test
    fun cardInternals_stayInsideCard() {
        // 卡片 500×548（圆角 34），内部区域自上而下不重叠且不越界
        assertEquals(500f, RecentsMetrics.CARD_W, 0.01f)
        assertEquals(548f, RecentsMetrics.CARD_H, 0.01f)
        assertEquals(34f, RecentsMetrics.CARD_RADIUS, 0.01f)
        assertEquals(RecentsMetrics.CARD_W / 2f, RecentsMetrics.CARD_HALF_W, 0.01f)
        assertEquals(RecentsMetrics.CARD_H / 2f, RecentsMetrics.CARD_HALF_H, 0.01f)
        assertTrue(RecentsMetrics.HEAD_TOP >= -RecentsMetrics.CARD_HALF_H)
        assertTrue(RecentsMetrics.HEAD_BOTTOM < RecentsMetrics.SHOT_TOP)
        assertTrue(RecentsMetrics.SHOT_BOTTOM < RecentsMetrics.ACTION_TOP)
        assertEquals(
            18f,
            RecentsMetrics.CARD_HALF_H - RecentsMetrics.ACTION_BOTTOM,
            0.01f,
        )
        // 截图区在卡片左右留白内（卡片内边距 20）
        assertEquals(-RecentsMetrics.CARD_HALF_W + RecentsMetrics.CARD_PAD, RecentsMetrics.SHOT_L, 0.01f)
        assertEquals(RecentsMetrics.CARD_HALF_W - RecentsMetrics.CARD_PAD, RecentsMetrics.SHOT_R, 0.01f)

        // 连接操作条：高 64，三段贴合（Connected），右端与卡片内容右边界对齐
        assertEquals(RecentsMetrics.ACTION_H, RecentsMetrics.ACTION_BOTTOM - RecentsMetrics.ACTION_TOP, 0.01f)
        assertEquals(64f, RecentsMetrics.ACTION_BOTTOM - RecentsMetrics.ACTION_TOP, 0.01f)
        assertEquals(0f, RecentsMetrics.ACTION_MOVE[0] - RecentsMetrics.ACTION_OPEN[2], 0.01f)
        assertEquals(0f, RecentsMetrics.ACTION_CLOSE[0] - RecentsMetrics.ACTION_MOVE[2], 0.01f)
        assertEquals(RecentsMetrics.SHOT_R, RecentsMetrics.ACTION_CLOSE[2], 0.01f)
        assertEquals(RecentsMetrics.SHOT_L, RecentsMetrics.ACTION_OPEN[0], 0.01f)
    }

    @Test
    fun hitTest_emptyStateDockAndHeader() {
        val closeRect = RecentsMetrics.headerCloseRect(w)
        val hit = RecentsMetrics.hitTest(closeRect.centerX, closeRect.centerY, w, h, 0, 0, 0f, 0f, true, dockCount = 7)
        assertEquals(RecentsMetrics.HIT_HEADER_CLOSE, hit.kind)

        val closeAll = RecentsMetrics.closeAllRect(w)
        assertEquals(
            RecentsMetrics.HIT_CLOSE_ALL,
            RecentsMetrics.hitTest(closeAll.centerX, closeAll.centerY, w, h, 0, 0, 0f, 0f, true, dockCount = 7).kind,
        )
        val hd = RecentsMetrics.headerDrawerRect(w)
        val dh = RecentsMetrics.hitTest(hd.centerX, hd.centerY, w, h, 0, 0, 0f, 0f, true, dockCount = 7)
        assertEquals(RecentsMetrics.HIT_OPEN_DRAWER, dh.kind)
        assertEquals(0, dh.index)

        val home = RecentsMetrics.emptyHomeRect(w, h)
        assertEquals(
            RecentsMetrics.HIT_EMPTY_HOME,
            RecentsMetrics.hitTest(home.centerX, home.centerY, w, h, 0, 0, 0f, 0f, true, dockCount = 7).kind,
        )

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
        assertTrue(d7.index == -1)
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
        assertEquals(
            RecentsMetrics.HIT_ACTION_OPEN,
            hitLocal(RecentsMetrics.ACTION_OPEN[0] + 6f, RecentsMetrics.ACTION_TOP + 4f).kind,
        )
        assertEquals(
            RecentsMetrics.HIT_ACTION_MOVE,
            hitLocal(RecentsMetrics.ACTION_MOVE[0] + 6f, RecentsMetrics.ACTION_TOP + 4f).kind,
        )
        assertEquals(
            RecentsMetrics.HIT_ACTION_CLOSE,
            hitLocal(RecentsMetrics.ACTION_CLOSE[0] + 6f, RecentsMetrics.ACTION_TOP + 4f).kind,
        )

        // 侧卡（右侧 1 位，scale 0.80）命中 → taskIndex 2
        val side = RecentsMetrics.hitTest(
            cx + RecentsMetrics.CX[1], cy + RecentsMetrics.CY[1], w, h, count, sel, sel.toFloat(), 0f, true, pose, dockCount = 7,
        )
        assertEquals(RecentsMetrics.HIT_SIDE_CARD, side.kind)
        assertEquals(2, side.taskIndex)

        // 卡片外侧的空白 → 空白区（关闭面板）
        assertEquals(
            RecentsMetrics.HIT_BLANK,
            RecentsMetrics.hitTest(cx, cy - 300f, w, h, count, sel, sel.toFloat(), 0f, true, pose, dockCount = 7).kind,
        )

        // 页脚上一张 / 下一张 / 圆点
        val prev = RecentsMetrics.footerPrevRect(h)
        assertEquals(
            RecentsMetrics.HIT_PREV,
            RecentsMetrics.hitTest(prev.centerX, prev.centerY, w, h, count, sel, 1f, 0f, true, pose, dockCount = 7).kind,
        )
        val next = RecentsMetrics.footerNextRect(w, h)
        assertEquals(
            RecentsMetrics.HIT_NEXT,
            RecentsMetrics.hitTest(next.centerX, next.centerY, w, h, count, sel, 1f, 0f, true, pose, dockCount = 7).kind,
        )
        val dot3 = RecentsMetrics.dotRect(3, h)
        val dh = RecentsMetrics.hitTest(dot3.centerX, dot3.centerY, w, h, count, sel, 1f, 0f, true, pose, dockCount = 7)
        assertEquals(RecentsMetrics.HIT_DOT, dh.kind)
        assertEquals(3, dh.index)

        // 选中项不显示「上一张」可用态
        assertEquals(
            RecentsMetrics.HIT_NONE,
            RecentsMetrics.hitTest(prev.centerX, prev.centerY, w, h, count, 0, 0f, 0f, true, pose, dockCount = 7).kind,
        )
    }

    @Test
    fun footerIndicator_expressiveCapsule() {
        // 变长胶囊：当前 28×10，其余 10×10 圆点
        assertEquals(28f, RecentsMetrics.DOT_ACTIVE_W, 0.01f)
        assertEquals(10f, RecentsMetrics.DOT_ACTIVE_H, 0.01f)
        assertEquals(10f, RecentsMetrics.DOT_IDLE_D, 0.01f)
        // 指示点从「上一张」按钮右侧起排，触控宽度均匀
        val d0 = RecentsMetrics.dotRect(0, h)
        val d1 = RecentsMetrics.dotRect(1, h)
        assertTrue(d0.l > RecentsMetrics.footerPrevRect(h).r)
        assertEquals(RecentsMetrics.DOT_HIT_W, d1.l - d0.l, 0.01f)
    }

    @Test
    fun poseInterpolation_andSwipeRules() {
        val p0 = RecentsMetrics.CardPose()
        RecentsMetrics.poseFor(0, 0f, 0f, p0)
        assertEquals(1f, p0.scale, 0.001f)
        assertEquals(1f, p0.alpha, 0.001f)
        assertTrue(p0.visible)
        assertEquals(0f, p0.cx, 0.01f)

        RecentsMetrics.poseFor(1, 0f, 0f, p0)
        assertEquals(RecentsMetrics.CX[1], p0.cx, 0.01f)
        assertEquals(0.8f, p0.scale, 0.001f)
        assertEquals(0.78f, p0.alpha, 0.001f)
        assertTrue(p0.visible)

        // 退后卡略微下沉，形成层次
        assertTrue(RecentsMetrics.CY[1] > RecentsMetrics.CY[0])

        // 0.5 处为线性插值
        RecentsMetrics.poseFor(0, 0.5f, 0f, p0)
        assertTrue(p0.cx < 0f && p0.scale in 0.8f..1f)

        // 拖拽位移叠加到中心位置
        RecentsMetrics.poseFor(0, 0f, 40f, p0)
        assertEquals(40f, p0.cx, 0.01f)

        // 更远的卡片完全不参与绘制
        RecentsMetrics.poseFor(3, 0f, 0f, p0)
        assertFalse(p0.visible)

        assertEquals(0, RecentsMetrics.targetAfterSwipe(0, 5, 10f))
        assertEquals(1, RecentsMetrics.targetAfterSwipe(0, 5, -80f))
        assertEquals(3, RecentsMetrics.targetAfterSwipe(4, 5, 80f))
        assertEquals(0, RecentsMetrics.targetAfterSwipe(0, 5, 80f))
        assertTrue(RecentsMetrics.isHorizontalDrag(30f, 4f))
        assertFalse(RecentsMetrics.isHorizontalDrag(8f, 4f))
        assertTrue(RecentsMetrics.isVerticalDrag(4f, 30f))

        // 下拉关闭阈值
        assertEquals(96f, RecentsMetrics.DISMISS_SWIPE_PX, 0.01f)
    }
}
