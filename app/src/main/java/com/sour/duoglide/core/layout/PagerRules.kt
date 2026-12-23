package com.sour.duoglide.core.layout

import kotlin.math.abs

/**
 * 控制栏横向分页 / 全部控制标签切换规则（与原型 v0.4 JS 一致，纯 Kotlin 可单测）。
 *
 * - 主页面左滑 → 全部控制（页 1），右滑 → 通知列表（页 2）
 * - 通知列表左滑 → 主页面，右滑无操作
 * - 全部控制左滑 → 下一标签，右滑 → 上一标签；首标签右滑 → 主页面
 * - 水平手势：|dx| > 16 且 |dx| > 1.25|dy|；松手阈值 |dx| >= 72；拖动跟手 ×0.26
 */
object PagerRules {

    const val PAGE_MAIN = 0
    const val PAGE_CONSOLE = 1
    const val PAGE_NOTIFS = 2

    const val TAB_SCREEN = 0
    const val TAB_PERF = 1
    const val TAB_DISPLAY = 2
    const val TAB_TOOLS = 3
    const val TAB_COUNT = 4

    val TAB_LABELS = arrayOf("屏幕", "性能", "显示", "工具")

    const val SWIPE_START_PX = 16f
    const val SWIPE_AXIS_RATIO = 1.25f
    const val SCROLL_START_PX = 14f
    const val SWIPE_RELEASE_PX = 72f
    const val PAGE_DRAG_FACTOR = 0.26f

    class Nav(val page: Int, val tab: Int) {
        val changed: Boolean get() = page != PAGE_MAIN || tab != TAB_SCREEN
    }

    fun shouldStartHorizontal(dx: Float, dy: Float): Boolean =
        abs(dx) > SWIPE_START_PX && abs(dx) > abs(dy) * SWIPE_AXIS_RATIO

    fun shouldStartVertical(dx: Float, dy: Float): Boolean =
        abs(dy) > SCROLL_START_PX && abs(dy) > abs(dx) * SWIPE_AXIS_RATIO

    /** 松手后按起始页 / 当前标签与总位移 dx 计算目标 (page, tab)。位移不足阈值返回原值。 */
    fun resolveSwipe(page: Int, tab: Int, dx: Float): Nav {
        if (abs(dx) < SWIPE_RELEASE_PX) return Nav(page, tab)
        return when (page) {
            PAGE_MAIN -> if (dx < 0f) Nav(PAGE_CONSOLE, tab) else Nav(PAGE_NOTIFS, tab)
            PAGE_NOTIFS -> if (dx < 0f) Nav(PAGE_MAIN, tab) else Nav(PAGE_NOTIFS, tab)
            else -> {
                if (dx < 0f) {
                    if (tab < TAB_COUNT - 1) Nav(PAGE_CONSOLE, tab + 1) else Nav(PAGE_CONSOLE, tab)
                } else {
                    if (tab > 0) Nav(PAGE_CONSOLE, tab - 1) else Nav(PAGE_MAIN, tab)
                }
            }
        }
    }

    /** 切标签时的入场方向：新标签序号 >= 旧序号为 +1（从右滑入）。 */
    fun tabDirection(from: Int, to: Int): Int = if (to >= from) 1 else -1

    /** 页切换时是否要收起展开态（进入非主页面一律收起）。 */
    fun shouldCollapseForPage(page: Int): Boolean = page != PAGE_MAIN
}
