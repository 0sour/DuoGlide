package com.sour.duoglide.core.layout

import kotlin.math.abs

/**
 * 控制中心横向分页规则（设计坐标 1280×960，纯 Kotlin，可 JVM 单测）。
 *
 * Android 16 Material 3 Expressive 定稿页序（从左到右）：
 *
 * | 页 | 常量 | 内容 |
 * |----|------|------|
 * | 0 | [PAGE_PERF] | 性能检测台（默认页） |
 * | 1 | [PAGE_CONTROL] | 全部控制 |
 * | 2 | [PAGE_NOTIFS] | 通知中心 |
 * | 3 | [PAGE_UTILITY] | 独立实用工具页（只能由工具入口按钮切入，**不参与 0..2 左右滑动**） |
 *
 * 滑动：|dx| < [SWIPE_RELEASE_PX] 视为未达阈值 → 停留原页；page 0 只能左滑、page 2 只能右滑，
 * 到达两端后继续滑保持原页（不回弹、不循环）。
 *
 * `PAGE_MAIN` / `PAGE_CONSOLE` 是 Phase 2A 的向后兼容别名（旧调用点仍按 0 / 1 解释），
 * Phase 2B 接入完成后统一使用新名字。
 */
object PagerRules {

    /* ============================== 页面序号 ============================== */

    const val PAGE_PERF = 0
    const val PAGE_MAIN = PAGE_PERF
    const val PAGE_CONTROL = 1
    const val PAGE_CONSOLE = PAGE_CONTROL
    const val PAGE_NOTIFS = 2
    const val PAGE_UTILITY = 3

    /** 参与左右滑动的页数（0..2），不含独立实用工具页。 */
    const val PAGE_COUNT = 3

    val PAGE_LABELS = arrayOf("性能", "控制", "通知")

    /* ======================= 旧「全部控制」标签（兼容） ======================= */

    /*
     * 页 1 内部的次级标签体系已被 M3 全量布局取代；[ConsoleLayout] 与旧画笔仍按这组常量绘制，
     * 为保证 Phase 2A 中间态可编译、可回滚而保留（Phase 2B 清理）。
     */

    const val TAB_SCREEN = 0
    const val TAB_PERF = 1
    const val TAB_DISPLAY = 2
    const val TAB_TOOLS = 3
    const val TAB_COUNT = 4

    val TAB_LABELS = arrayOf("屏幕", "性能", "显示", "工具")

    /* ============================== 手势阈值 ============================== */

    /** 水平手势起手阈值：|dx| > 16 且 |dx| > 1.25|dy|。 */
    const val SWIPE_START_PX = 16f
    const val SWIPE_AXIS_RATIO = 1.25f
    const val SCROLL_START_PX = 14f

    /** 松手判定阈值：|dx| < 72 回弹原页，>= 72 翻页。 */
    const val SWIPE_RELEASE_PX = 72f

    /** 拖动跟手系数（拖动时页面位移 = dx × 0.26）。 */
    const val PAGE_DRAG_FACTOR = 0.26f

    /** 翻页目标。`tab` 仅为旧标签体系保留，M3 三页导航不再使用。 */
    class Nav(val page: Int, val tab: Int = TAB_SCREEN) {
        val changed: Boolean get() = page != PAGE_PERF || tab != TAB_SCREEN
        fun sameAs(other: Nav): Boolean = page == other.page && tab == other.tab
        override fun toString(): String = "Nav(page=$page, tab=$tab)"
    }

    fun shouldStartHorizontal(dx: Float, dy: Float): Boolean =
        abs(dx) > SWIPE_START_PX && abs(dx) > abs(dy) * SWIPE_AXIS_RATIO

    fun shouldStartVertical(dx: Float, dy: Float): Boolean =
        abs(dy) > SCROLL_START_PX && abs(dy) > abs(dx) * SWIPE_AXIS_RATIO

    /** 页序吸附到 0..2（实用工具页 3 不参与横向滑动，原样返回）。 */
    fun clampPage(page: Int): Int = if (page == PAGE_UTILITY) PAGE_UTILITY else page.coerceIn(PAGE_PERF, PAGE_NOTIFS)

    /**
     * 松手后按起始页与总位移 dx 计算目标页。
     *
     * - |dx| < [SWIPE_RELEASE_PX] → 原页
     * - page 0 左滑 → 1（右滑停留 0）
     * - page 1 左滑 → 2、右滑 → 0
     * - page 2 右滑 → 1（左滑停留 2）
     * - page 3（实用工具）无横向翻页语义 → 停留
     */
    fun resolveSwipe(page: Int, tab: Int, dx: Float): Nav {
        if (abs(dx) < SWIPE_RELEASE_PX) return Nav(page, tab)
        val target = when (page) {
            PAGE_PERF -> if (dx < 0f) PAGE_CONTROL else PAGE_PERF
            PAGE_CONTROL -> if (dx < 0f) PAGE_NOTIFS else PAGE_PERF
            PAGE_NOTIFS -> if (dx < 0f) PAGE_NOTIFS else PAGE_CONTROL
            else -> page
        }
        return Nav(target, tab)
    }

    /** 只要目标页的简写入口（M3 三页导航 / 手势层最常用）。 */
    fun resolveSwipePage(page: Int, dx: Float): Int = resolveSwipe(page, TAB_SCREEN, dx).page

    /** 切标签时的入场方向：新标签序号 >= 旧序号为 +1（从右滑入）。 */
    fun tabDirection(from: Int, to: Int): Int = if (to >= from) 1 else -1

    /** 翻页方向：目标页在右侧为 +1，用于入场动画平移方向。 */
    fun pageDirection(from: Int, to: Int): Int = if (to >= from) 1 else -1

    /** 页切换时是否要收起展开态（进入非性能台页面一律收起）。 */
    fun shouldCollapseForPage(page: Int): Boolean = page != PAGE_PERF
}
