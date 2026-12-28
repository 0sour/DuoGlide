package com.sour.duoglide.overlay

import com.sour.duoglide.core.apps.AppEntry

/** 应用抽屉交互态（主线程读写；onDraw 只读）。 */
class DrawerUiState {

    /** Dock / 抽屉是否处于激活状态（由控制器管理）。 */
    var active = false

    val apps = ArrayList<AppEntry>()
    val filtered = ArrayList<AppEntry>()

    var loaded = false
    var query = ""
    var filter = 0          // 0 全部 / 1 上屏 / 2 下屏
    var sort = 0            // 0 最近 / 1 名称 / 2 屏幕
    var scrollY = 0f
    var maxScroll = 0f

    var searchFocused = false
    var cols = 6
    var showNames = true
    var showFilters = true
    var showCount = true
    var rememberEnabled = true
    var longPressEnabled = true

    /** 列表顶部计数信息（预生成）。 */
    var subText = ""
    var countText = ""
    var topCount = 0
    var bottomCount = 0

    /** 运行中应用包名（Dock 绿点用，由最近任务列表更新）。 */
    val runningPkgs = HashSet<String>()

    /* 按压态 */
    var pressedKind = 0
    var pressedIndex = -1
    var pressedKey = -1

    /* 长按选屏弹层 */
    var pickerOpen = false
    var pickerEntry: AppEntry? = null

    /* ==================== 动效状态（Wave 2B：控制器写入，onDraw 只读） ==================== */

    /**
     * 流式搜索键盘底部滑入：`0f` 完全收起 ↔ `1f` 完全展开。
     * 画笔侧仍以 [searchFocused] 兜底，控制器未接线时行为与旧版一致（瞬间弹出）。
     */
    var kbAnim = 0f

    /**
     * 长按双屏选择弹层：`0f` 关闭 ↔ `1f` 打开（遮罩渐入 + 卡片 0.94→1 缩放 + 20px 上浮）。
     * 画笔侧仍以 [pickerEntry] 兜底。
     */
    var pickAnim = 0f

    /** 排序 3 段滑动胶囊位置：`0f` 最近 / `1f` 名称 / `2f` 屏幕（连续插值）。 */
    var sortAnim = 0f

    /** 筛选 3 项选中过渡：`0f` 全部 / `1f` 上屏 / `2f` 下屏（连续插值）。 */
    var filterAnim = 0f

    /** 抽屉通用按压脉冲：`0f` 松开 ↔ `1f` 按到底（按钮 / 卡片 / 胶囊共用）。 */
    var pressAnim = 0f

    fun clearPressed() {
        pressedKind = 0
        pressedIndex = -1
        pressedKey = -1
    }

    fun resetTransient() {
        query = ""
        filter = 0
        scrollY = 0f
        searchFocused = false
        pickerOpen = false
        pickerEntry = null
        // 收起时归零瞬时动效，避免下次打开残留「键盘半开 / 弹层半透明」的错帧。
        kbAnim = 0f
        pickAnim = 0f
        pressAnim = 0f
        clearPressed()
    }
}
