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
        clearPressed()
    }
}
