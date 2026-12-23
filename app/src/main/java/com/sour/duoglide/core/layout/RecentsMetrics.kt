package com.sour.duoglide.core.layout

import kotlin.math.abs
import kotlin.math.floor

/**
 * 最近任务中心布局度量（设计像素 1280×960，方向 B · 钛银仪表）。
 * 对应 `B-Titanium.html`：头部（TASK SWITCHER / 最近任务 / 应用抽屉 / 全部关闭 / ✕）+
 * 居中放大轮播 + 页脚（前后按钮 / 圆点 / 提示）+ 最近应用 Dock（7 个 72px 图标 + 应用抽屉键）。
 */
object RecentsMetrics {

    const val PAD_L = 30f
    const val PAD_R = 30f
    const val PAD_TOP = 22f
    const val PAD_BOTTOM = 16f

    const val HEADER_CONTENT_H = 106f
    const val HEADER_DIVIDER_Y = PAD_TOP + HEADER_CONTENT_H + 12f // 140
    const val STAGE_TOP = HEADER_DIVIDER_Y + 10f // 150

    const val HEADER_BTN_H = 72f
    const val HEADER_BTN_BOTTOM = HEADER_DIVIDER_Y - 12f // 128
    const val CLOSE_BTN = 68f
    const val CLOSE_ALL_W = 158f
    const val DRAWER_BTN_W = 200f
    const val HEADER_GAP = 12f

    const val FOOTER_ROW_H = 64f
    const val FOOTER_PAD_TOP = 8f
    const val NAV_BTN = 64f
    const val DOT_HIT_W = 46f
    const val DOTS_START_X = PAD_L + NAV_BTN + 12f
    const val HINT_RIGHT_MARGIN = 14f

    const val DOCK_H = 128f
    const val DOCK_MARGIN_TOP = 12f
    const val DOCK_PAD_L = 22f
    const val DOCK_PAD_R = 16f
    const val DOCK_LABEL_W = 132f
    const val DOCK_APP_SIZE = 92f
    const val DOCK_APP_GAP = 14f
    const val DOCK_DRAWER_W = 218f
    const val DOCK_DRAWER_H = 86f

    const val CARD_W = 470f
    const val CARD_H = 548f
    const val CARD_HALF_W = CARD_W / 2f
    const val CARD_HALF_H = CARD_H / 2f

    const val DRAG_FACTOR = 0.58f
    const val SWITCH_THRESHOLD_PX = 56f
    const val DISMISS_SWIPE_PX = 96f
    const val AXIS_X_MIN = 12f
    const val AXIS_Y_MIN = 14f
    const val AXIS_RATIO = 1.2f

    val CX = floatArrayOf(0f, 398f, 690f, 950f)
    val SCALE = floatArrayOf(1f, 0.8f, 0.62f, 0.52f)
    val CY = floatArrayOf(-4f, 22f, 44f, 60f)
    val OPACITY = floatArrayOf(1f, 0.74f, 0.32f, 0f)

    /** 卡片局部坐标（以卡片中心为原点）：打开 / 移到另一屏 / 关闭（高 64）。 */
    const val ACTION_TOP = 196f
    const val ACTION_BOTTOM = 260f
    val ACTION_OPEN = floatArrayOf(-220f, ACTION_TOP, -12f, ACTION_BOTTOM)
    val ACTION_MOVE = floatArrayOf(0f, ACTION_TOP, 148f, ACTION_BOTTOM)
    val ACTION_CLOSE = floatArrayOf(160f, ACTION_TOP, 220f, ACTION_BOTTOM)

    const val HIT_NONE = 0
    const val HIT_HEADER_CLOSE = 1
    const val HIT_CLOSE_ALL = 2
    const val HIT_PREV = 3
    const val HIT_NEXT = 4
    const val HIT_DOT = 5
    const val HIT_ACTION_OPEN = 6
    const val HIT_ACTION_MOVE = 7
    const val HIT_ACTION_CLOSE = 8
    const val HIT_ACTIVE_CARD = 9
    const val HIT_SIDE_CARD = 10
    const val HIT_BLANK = 11
    const val HIT_EMPTY_HOME = 12
    const val HIT_OPEN_DRAWER = 13
    const val HIT_DOCK_APP = 14

    data class RRect(val l: Float, val t: Float, val r: Float, val b: Float) {
        fun contains(x: Float, y: Float): Boolean = x >= l && x <= r && y >= t && y <= b
        val centerX: Float get() = (l + r) / 2f
        val centerY: Float get() = (t + b) / 2f
    }

    data class Hit(val kind: Int, val index: Int = -1, val taskIndex: Int = -1)

    class CardPose {
        var cx = 0f
        var cy = 0f
        var scale = 1f
        var alpha = 1f
        var d = 0f
        var visible = false
    }

    fun headerCloseRect(w: Float): RRect = RRect(w - PAD_R - CLOSE_BTN, HEADER_BTN_BOTTOM - CLOSE_BTN, w - PAD_R, HEADER_BTN_BOTTOM)

    fun closeAllRect(w: Float): RRect {
        val close = headerCloseRect(w)
        val r = close.l - HEADER_GAP
        return RRect(r - CLOSE_ALL_W, HEADER_BTN_BOTTOM - HEADER_BTN_H, r, HEADER_BTN_BOTTOM)
    }

    fun headerDrawerRect(w: Float): RRect {
        val ca = closeAllRect(w)
        val r = ca.l - HEADER_GAP
        return RRect(r - DRAWER_BTN_W, HEADER_BTN_BOTTOM - HEADER_BTN_H, r, HEADER_BTN_BOTTOM)
    }

    fun dockRect(w: Float, h: Float): RRect {
        val b = h - PAD_BOTTOM
        return RRect(PAD_L, b - DOCK_H, w - PAD_R, b)
    }

    fun dockCy(h: Float): Float = h - PAD_BOTTOM - DOCK_H / 2f

    fun dockAppRect(i: Int, h: Float): RRect {
        val cy = dockCy(h)
        val l = PAD_L + DOCK_PAD_L + DOCK_LABEL_W + 16f + i * (DOCK_APP_SIZE + DOCK_APP_GAP)
        return RRect(l, cy - DOCK_APP_SIZE / 2f, l + DOCK_APP_SIZE, cy + DOCK_APP_SIZE / 2f)
    }

    fun dockDrawerRect(w: Float, h: Float): RRect {
        val r = w - PAD_R - DOCK_PAD_R
        val cy = dockCy(h)
        return RRect(r - DOCK_DRAWER_W, cy - DOCK_DRAWER_H / 2f, r, cy + DOCK_DRAWER_H / 2f)
    }

    fun footerTop(h: Float): Float = h - PAD_BOTTOM - DOCK_H - DOCK_MARGIN_TOP - FOOTER_ROW_H

    fun stageBottom(h: Float): Float = footerTop(h) - FOOTER_PAD_TOP

    fun stageRect(w: Float, h: Float): RRect = RRect(PAD_L, STAGE_TOP, w - PAD_R, stageBottom(h))

    fun footerPrevRect(h: Float): RRect {
        val top = footerTop(h)
        return RRect(PAD_L, top, PAD_L + NAV_BTN, top + FOOTER_ROW_H)
    }

    fun footerNextRect(w: Float, h: Float): RRect {
        val top = footerTop(h)
        return RRect(w - PAD_R - NAV_BTN, top, w - PAD_R, top + FOOTER_ROW_H)
    }

    fun dotRect(i: Int, h: Float): RRect {
        val top = footerTop(h)
        val l = DOTS_START_X + i * DOT_HIT_W
        return RRect(l, top, l + DOT_HIT_W, top + FOOTER_ROW_H)
    }

    fun emptyStageCy(h: Float): Float = (STAGE_TOP + stageBottom(h)) / 2f

    fun emptyHomeRect(w: Float, h: Float): RRect {
        val cy = emptyStageCy(h)
        return RRect(w / 2f - 108f, cy + 86f, w / 2f + 108f, cy + 152f)
    }

    fun emptyIconCenter(w: Float, h: Float): Pair<Float, Float> = w / 2f to (emptyStageCy(h) - 88f)

    fun poseFor(index: Int, selPos: Float, dragPx: Float, out: CardPose) {
        val d = index - selPos
        out.d = d
        val ad = abs(d)
        val sign = if (d < 0f) -1f else 1f
        val k = ad.coerceAtMost(3f)
        val i0 = floor(k).toInt().coerceIn(0, 3)
        val i1 = (i0 + 1).coerceAtMost(3)
        val f = k - i0
        out.cx = lerp(CX[i0], CX[i1], f) * sign + dragPx
        out.cy = lerp(CY[i0], CY[i1], f)
        out.scale = lerp(SCALE[i0], SCALE[i1], f)
        out.alpha = lerp(OPACITY[i0], OPACITY[i1], f).coerceIn(0f, 1f)
        out.visible = ad < 2f && out.alpha > 0.005f
    }

    fun cardCenterX(w: Float, pose: CardPose): Float = w / 2f + pose.cx

    fun cardCenterY(h: Float, pose: CardPose): Float = emptyStageCy(h) + pose.cy

    fun isHorizontalDrag(dx: Float, dy: Float): Boolean =
        abs(dx) > AXIS_X_MIN && abs(dx) > abs(dy) * AXIS_RATIO

    fun isVerticalDrag(dx: Float, dy: Float): Boolean =
        abs(dy) > AXIS_Y_MIN && abs(dy) > abs(dx) * AXIS_RATIO

    fun targetAfterSwipe(sel: Int, count: Int, dxTotal: Float): Int {
        if (count <= 0) return 0
        val delta = when {
            dxTotal <= -SWITCH_THRESHOLD_PX -> 1
            dxTotal >= SWITCH_THRESHOLD_PX -> -1
            else -> 0
        }
        return (sel + delta).coerceIn(0, count - 1)
    }

    fun hitTest(
        x: Float,
        y: Float,
        w: Float,
        h: Float,
        count: Int,
        sel: Int,
        selPos: Float,
        dragPx: Float,
        loaded: Boolean,
        poseScratch: CardPose = CardPose(),
        dockCount: Int = 7,
    ): Hit {
        if (headerCloseRect(w).contains(x, y)) return Hit(HIT_HEADER_CLOSE)
        if (closeAllRect(w).contains(x, y)) return Hit(HIT_CLOSE_ALL)
        if (headerDrawerRect(w).contains(x, y)) return Hit(HIT_OPEN_DRAWER, index = 0)

        // Dock（无论任务是否加载完成都可点击）
        val dock = dockRect(w, h)
        if (dock.contains(x, y)) {
            if (dockDrawerRect(w, h).contains(x, y)) return Hit(HIT_OPEN_DRAWER, index = 1)
            for (i in 0 until dockCount) {
                if (dockAppRect(i, h).contains(x, y)) return Hit(HIT_DOCK_APP, index = i)
            }
            return Hit(HIT_NONE)
        }

        if (!loaded) return Hit(HIT_NONE)

        val rowTop = footerTop(h)
        val stage = stageRect(w, h)

        if (count == 0) {
            if (emptyHomeRect(w, h).contains(x, y)) return Hit(HIT_EMPTY_HOME)
            return Hit(HIT_NONE)
        }

        if (y >= rowTop && y <= rowTop + FOOTER_ROW_H) {
            if (sel > 0 && footerPrevRect(h).contains(x, y)) return Hit(HIT_PREV)
            if (sel < count - 1 && footerNextRect(w, h).contains(x, y)) return Hit(HIT_NEXT)
            for (i in 0 until count) {
                if (dotRect(i, h).contains(x, y)) return Hit(HIT_DOT, index = i)
            }
            return Hit(HIT_NONE)
        }

        if (!stage.contains(x, y)) return Hit(HIT_NONE)

        val stageCy = emptyStageCy(h)
        val activeCx = w / 2f + dragPx
        val activeCy = stageCy + CY[0]
        if (abs(dragPx) < 0.5f && x >= activeCx - CARD_HALF_W && x <= activeCx + CARD_HALF_W &&
            y >= activeCy - CARD_HALF_H && y <= activeCy + CARD_HALF_H
        ) {
            val lx = x - activeCx
            val ly = y - activeCy
            if (containsRect(ACTION_OPEN, lx, ly)) return Hit(HIT_ACTION_OPEN, taskIndex = sel)
            if (containsRect(ACTION_MOVE, lx, ly)) return Hit(HIT_ACTION_MOVE, taskIndex = sel)
            if (containsRect(ACTION_CLOSE, lx, ly)) return Hit(HIT_ACTION_CLOSE, taskIndex = sel)
            return Hit(HIT_ACTIVE_CARD, taskIndex = sel)
        }

        val candidates = ArrayList<Int>(count)
        for (i in 0 until count) if (i != sel) candidates.add(i)
        candidates.sortBy { abs(it - sel) }
        for (i in candidates) {
            poseFor(i, selPos, dragPx, poseScratch)
            if (!poseScratch.visible) continue
            val cx = w / 2f + poseScratch.cx
            val cy = stageCy + poseScratch.cy
            val hw = CARD_HALF_W * poseScratch.scale
            val hh = CARD_HALF_H * poseScratch.scale
            if (x >= cx - hw && x <= cx + hw && y >= cy - hh && y <= cy + hh) {
                return Hit(HIT_SIDE_CARD, taskIndex = i)
            }
        }
        return Hit(HIT_BLANK)
    }

    fun containsRect(r: FloatArray, x: Float, y: Float): Boolean =
        x >= r[0] && x <= r[2] && y >= r[1] && y <= r[3]

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t
}
