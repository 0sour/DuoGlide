package com.sour.duoglide.core.layout

import kotlin.math.abs
import kotlin.math.floor

/**
 * 最近任务中心布局度量（设计像素 1280×960，Android 16 **Material 3 Expressive**）。
 *
 * 设计真源：`原型/性能检测台/recents.html` —— 舞台 padding `18 36 24`、顶栏 72
 * （48×48 品牌标 + 32px 标题 + 20px 计数副标题 / 应用抽屉 · 全部关闭 · 主题 · ✕）
 * + 居中放大轮播（**500×548**、圆角 34）+ 页脚翻页按钮与变长胶囊指示点 +
 * 最近应用 Dock（**96** 高、圆角 34）。
 *
 * 所有坐标都是「设计像素」，与 `GestureController` 的 `designW / designH` 同一坐标系；
 * 本对象保持纯 Kotlin（无 android.graphics 依赖），可在 JVM 单测中直接断言。
 */
object RecentsMetrics {

    // ==================================================================
    // 页面留白
    // ==================================================================

    const val PAD_L = 36f
    const val PAD_R = 36f
    const val PAD_TOP = 18f
    const val PAD_BOTTOM = 24f

    // ==================================================================
    // 顶栏（y = 18 .. 90，高 72）
    // ==================================================================

    /** 顶栏高度：18 .. 90。 */
    const val HEADER_H = 72f
    const val HEADER_BTN_H = 58f
    const val HEADER_BTN_BOTTOM = PAD_TOP + HEADER_H // 90
    const val HEADER_GAP = 10f
    const val CLOSE_BTN = 58f
    const val MOON_BTN = 58f
    const val CLOSE_ALL_W = 172f
    const val DRAWER_BTN_W = 188f

    /** 品牌标 52×52 · 圆角 16 · 渐变 primary → heroBg2。 */
    const val BRAND_SIZE = 52f
    const val BRAND_RADIUS = 16f
    const val BRAND_GAP = 14f
    /** 标题左边界 = 页留白 + 品牌标 + 14。 */
    const val TITLE_X = PAD_L + BRAND_SIZE + BRAND_GAP // 102

    /** 标题「最近任务」基线（32px Display 800 · letterSpacing -0.025em）。 */
    const val TITLE_BASELINE = 66f
    /** 副标题与标题基线对齐，间距 14。 */
    const val TITLE_SUB_GAP = 14f
    const val SUB_BASELINE = 66f

    /** 旧的计数胶囊度量（保留兼容：已由 20px 副标题取代）。 */
    const val COUNT_PILL_L = 200f
    const val COUNT_PILL_H = 40f

    // ==================================================================
    // 舞台
    // ==================================================================

    const val STAGE_TOP = PAD_TOP + HEADER_H // 90
    /** 舞台与页脚之间的呼吸留白。 */
    const val STAGE_GAP = 8f

    // ==================================================================
    // 卡片（500×548，圆角 34，padding 20 20 18，column gap 14）
    // ==================================================================

    const val CARD_W = 500f
    const val CARD_H = 548f
    const val CARD_HALF_W = CARD_W / 2f // 250
    const val CARD_HALF_H = CARD_H / 2f // 274
    const val CARD_RADIUS = 34f
    const val CARD_PAD = 20f
    const val CARD_PAD_BOTTOM = 18f
    const val CARD_GAP = 14f
    /** 卡片内容左右边界（卡片局部坐标）。 */
    const val CARD_INNER_L = -CARD_HALF_W + CARD_PAD // -230
    const val CARD_INNER_R = CARD_HALF_W - CARD_PAD // 230

    // ---- 卡头（高 62：62 图标 + 名称/元信息 + 屏幕徽标） ----

    const val HEAD_TOP = -254f
    const val HEAD_BOTTOM = -192f
    const val HEAD_ICON = 62f
    const val HEAD_ICON_RADIUS = 20f
    const val HEAD_ICON_L = CARD_INNER_L // -230
    const val HEAD_TEXT_X = -152f
    const val HEAD_NAME_BASELINE = -226f
    const val HEAD_META_BASELINE = -200f
    const val SCREEN_PILL_H = 38f

    // ---- 截图预览区（flex 1，圆角 24） ----

    const val SHOT_L = CARD_INNER_L // -230
    const val SHOT_R = CARD_INNER_R // 230
    const val SHOT_TOP = -178f
    const val SHOT_BOTTOM = 178f
    const val SHOT_RADIUS = 24f
    const val SHOT_TAG_L = SHOT_L + 14f
    const val SHOT_TAG_R = SHOT_R - 14f
    const val SHOT_TAG_BOTTOM = SHOT_BOTTOM - 14f

    // ==================================================================
    // 底部 M3 三段连通操作条（高 64，卡片局部坐标）
    // ==================================================================

    const val ACTION_TOP = 192f
    const val ACTION_BOTTOM = 256f
    const val ACTION_H = ACTION_BOTTOM - ACTION_TOP // 64
    /** 外端全圆角（h/2），内端 14。 */
    const val ACTION_CAP = ACTION_H / 2f // 32
    const val ACTION_INNER = 14f

    /** 打开 ≈ 40%（460 × 0.40 = 184）。 */
    val ACTION_OPEN = floatArrayOf(CARD_INNER_L, ACTION_TOP, -46f, ACTION_BOTTOM)
    /** 移到上/下屏 ≈ 42%（193）。 */
    val ACTION_MOVE = floatArrayOf(-46f, ACTION_TOP, 147f, ACTION_BOTTOM)
    /** × 关闭 = 余下 83。 */
    val ACTION_CLOSE = floatArrayOf(147f, ACTION_TOP, CARD_INNER_R, ACTION_BOTTOM)

    // ==================================================================
    // 页脚（翻页按钮 + 变长胶囊指示点 + 提示）
    // ==================================================================

    const val FOOTER_ROW_H = 56f
    const val NAV_BTN = 52f
    /** 指示点的触控宽度。 */
    const val DOT_HIT_W = 44f
    /** 指示点组居中于「上一张」按钮与右侧提示文字之间（5 点 = 220 宽：286..506）。 */
    const val DOTS_START_X = 286f
    /** 当前点拉长后的尺寸（28×10 主色胶囊）。 */
    const val DOT_ACTIVE_W = 28f
    const val DOT_ACTIVE_H = 10f
    /** 其余圆点直径。 */
    const val DOT_IDLE_D = 10f
    const val HINT_RIGHT_MARGIN = 22f

    // ==================================================================
    // 最近应用 Dock（116 高，圆角 34，与 recents.html 112px 对齐并适配实机触控）
    // ==================================================================

    const val DOCK_H = 116f
    const val DOCK_MARGIN_TOP = 18f
    const val DOCK_RADIUS = 34f
    const val DOCK_PAD_L = 22f
    const val DOCK_PAD_R = 22f
    const val DOCK_LABEL_W = 96f
    const val DOCK_SEP_GAP = 18f
    const val DOCK_SEP_H = 44f
    const val DOCK_APP_SIZE = 80f
    const val DOCK_APP_RADIUS = 24f
    const val DOCK_APP_GAP = 16f
    const val DOCK_DRAWER_W = 204f
    const val DOCK_DRAWER_H = 74f
    /** 运行指示点（18px 圆点 + 3px 卡片底描边）。 */
    const val DOCK_RUN_W = 18f
    const val DOCK_RUN_H = 18f

    /** Dock 内应用图标起始 X：左留白 + 「最近应用」标签 + 分隔线 + 18+18。 */
    const val DOCK_APPS_X = PAD_L + DOCK_PAD_L + DOCK_LABEL_W + DOCK_SEP_GAP * 2f + 1f

    // ==================================================================
    // 手势判定
    // ==================================================================

    const val DRAG_FACTOR = 0.58f
    const val SWITCH_THRESHOLD_PX = 56f
    const val DISMISS_SWIPE_PX = 96f
    const val AXIS_X_MIN = 12f
    const val AXIS_Y_MIN = 14f
    const val AXIS_RATIO = 1.2f

    /**
     * 轮播位姿关键帧（下标 = |index - selPos| 的整数部分）：
     * 主卡 1.0、两侧 0.80 / 0.78 透明度，轻盈退后。
     * 500 宽卡片 + 398 位移 → 左卡 x 42..442，不越出 36..1244。
     */
    val CX = floatArrayOf(0f, 398f, 690f, 950f)
    val SCALE = floatArrayOf(1f, 0.80f, 0.62f, 0.52f)
    val CY = floatArrayOf(0f, 18f, 44f, 64f)
    val OPACITY = floatArrayOf(1f, 0.78f, 0f, 0f)

    // ==================================================================
    // 命中类型（与 GestureController 一一对应，值不可变更）
    // ==================================================================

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
    /** 顶栏主题按钮（moon）——**新增**，需 GestureController 接线。 */
    const val HIT_THEME = 15

    data class RRect(val l: Float, val t: Float, val r: Float, val b: Float) {
        fun contains(x: Float, y: Float): Boolean = x >= l && x <= r && y >= t && y <= b
        val centerX: Float get() = (l + r) / 2f
        val centerY: Float get() = (t + b) / 2f
        val width: Float get() = r - l
        val height: Float get() = b - t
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

    // ==================================================================
    // 顶栏矩形
    // ==================================================================

    /** 品牌标（48×48 · 圆角 16）。 */
    fun brandRect(): RRect {
        val t = PAD_TOP + (HEADER_H - BRAND_SIZE) / 2f
        return RRect(PAD_L, t, PAD_L + BRAND_SIZE, t + BRAND_SIZE)
    }

    fun headerCloseRect(w: Float): RRect =
        RRect(w - PAD_R - CLOSE_BTN, HEADER_BTN_BOTTOM - HEADER_BTN_H, w - PAD_R, HEADER_BTN_BOTTOM)

    /** 52×52 圆形主题按钮（moon），紧贴 ✕ 左侧。 */
    fun headerMoonRect(w: Float): RRect {
        val close = headerCloseRect(w)
        val r = close.l - HEADER_GAP
        return RRect(r - MOON_BTN, HEADER_BTN_BOTTOM - HEADER_BTN_H, r, HEADER_BTN_BOTTOM)
    }

    fun closeAllRect(w: Float): RRect {
        val moon = headerMoonRect(w)
        val r = moon.l - HEADER_GAP
        return RRect(r - CLOSE_ALL_W, HEADER_BTN_BOTTOM - HEADER_BTN_H, r, HEADER_BTN_BOTTOM)
    }

    fun headerDrawerRect(w: Float): RRect {
        val ca = closeAllRect(w)
        val r = ca.l - HEADER_GAP
        return RRect(r - DRAWER_BTN_W, HEADER_BTN_BOTTOM - HEADER_BTN_H, r, HEADER_BTN_BOTTOM)
    }

    // ==================================================================
    // Dock 矩形
    // ==================================================================

    fun dockRect(w: Float, h: Float): RRect {
        val b = h - PAD_BOTTOM
        return RRect(PAD_L, b - DOCK_H, w - PAD_R, b)
    }

    fun dockCy(h: Float): Float = h - PAD_BOTTOM - DOCK_H / 2f

    /** Dock 内分隔线 X（「最近应用」标签右侧）。 */
    fun dockSepX(): Float = PAD_L + DOCK_PAD_L + DOCK_LABEL_W + DOCK_SEP_GAP

    fun dockAppRect(i: Int, h: Float): RRect {
        val cy = dockCy(h)
        val l = DOCK_APPS_X + i * (DOCK_APP_SIZE + DOCK_APP_GAP)
        val half = DOCK_APP_SIZE / 2f
        return RRect(l, cy - half, l + DOCK_APP_SIZE, cy + half)
    }

    fun dockDrawerRect(w: Float, h: Float): RRect {
        val r = w - PAD_R - DOCK_PAD_R
        val cy = dockCy(h)
        return RRect(r - DOCK_DRAWER_W, cy - DOCK_DRAWER_H / 2f, r, cy + DOCK_DRAWER_H / 2f)
    }

    // ==================================================================
    // 页脚矩形
    // ==================================================================

    fun footerTop(h: Float): Float = h - PAD_BOTTOM - DOCK_H - DOCK_MARGIN_TOP - FOOTER_ROW_H

    fun stageBottom(h: Float): Float = footerTop(h) - STAGE_GAP

    fun stageRect(w: Float, h: Float): RRect = RRect(PAD_L, STAGE_TOP, w - PAD_R, stageBottom(h))

    private fun navTop(h: Float): Float = footerTop(h) + (FOOTER_ROW_H - NAV_BTN) / 2f

    fun footerPrevRect(h: Float): RRect {
        val top = navTop(h)
        return RRect(PAD_L, top, PAD_L + NAV_BTN, top + NAV_BTN)
    }

    fun footerNextRect(w: Float, h: Float): RRect {
        val top = navTop(h)
        return RRect(w - PAD_R - NAV_BTN, top, w - PAD_R, top + NAV_BTN)
    }

    fun dotRect(i: Int, h: Float): RRect {
        val top = footerTop(h)
        val l = DOTS_START_X + i * DOT_HIT_W
        return RRect(l, top, l + DOT_HIT_W, top + FOOTER_ROW_H)
    }

    // ==================================================================
    // 空态
    // ==================================================================

    fun emptyStageCy(h: Float): Float = (STAGE_TOP + stageBottom(h)) / 2f

    /** 空态图标底座中心（112×112 圆角 34 的卡片）。 */
    fun emptyIconCenter(w: Float, h: Float): Pair<Float, Float> = w / 2f to (emptyStageCy(h) - 104f)

    fun emptyHomeRect(w: Float, h: Float): RRect {
        val cy = emptyStageCy(h)
        return RRect(w / 2f - 110f, cy + 56f, w / 2f + 110f, cy + 122f)
    }

    // ==================================================================
    // 轮播位姿
    // ==================================================================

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

    // ==================================================================
    // 手势规则
    // ==================================================================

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

    // ==================================================================
    // 命中测试
    // ==================================================================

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
        if (headerMoonRect(w).contains(x, y)) return Hit(HIT_THEME)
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
