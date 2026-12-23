package com.sour.duoglide.overlay

import android.graphics.Bitmap
import com.sour.duoglide.core.apps.AppEntry
import com.sour.duoglide.core.tasks.TaskInfo

/** 最近任务卡片（UI 模型）。位图生命周期：随面板打开创建，关闭时 [RecentsUiState.releaseBitmaps] 回收。 */
class RecentsCard(
    val info: TaskInfo,
    var label: String,
    var displayName: String,
    var meta: String,
    var screenLabel: String,
    var moveLabel: String,
    var tint: Int,
    var icon: Bitmap? = null,
    var shot: Bitmap? = null,
)

/** 最近任务面板交互态（主线程读写；onDraw 只读，零分配）。 */
class RecentsUiState {

    val cards = ArrayList<RecentsCard>()

    /** 首次任务列表是否已返回（未返回前显示「正在读取任务…」，避免误闪空态）。 */
    var loaded = false

    /** 当前选中下标（整数，决定高亮与操作按钮归属）。 */
    var sel = 0

    /** 当前选择位置（浮点，动画驱动；卡片位姿由 index - selPos 连续插值）。 */
    var selPos = 0f

    /** 水平拖拽位移（已乘 0.58）；松手后回弹到 0。 */
    var dragPx = 0f

    /** 头部副标题（预生成，避免 onDraw 拼接字符串）。 */
    var subText = "正在读取任务…"

    /* 最近应用 Dock（数据由控制器刷新） */
    val dockApps = ArrayList<AppEntry>(9)
    val runningPkgs = HashSet<String>()
    var dockShow = true
    var dockSize = 62
    var dockDrawerEntry = true
    var dockRunning = true

    /* 按压态：用于按钮按压反馈 */
    var pressedHeader = -1 // 0 关闭，1 全部关闭，2 应用抽屉
    var pressedPrev = false
    var pressedNext = false
    var pressedDot = -1
    var pressedAction = -1 // 0 打开，1 移到另一屏，2 关闭
    var pressedHome = false // 空态「回到桌面」
    var pressedDock = -1
    var pressedDockDrawer = false

    fun resetForOpen() {
        cards.clear()
        loaded = false
        sel = 0
        selPos = 0f
        dragPx = 0f
        subText = "正在读取任务…"
        pressedHeader = -1
        pressedPrev = false
        pressedNext = false
        pressedDot = -1
        pressedAction = -1
        pressedHome = false
        pressedDock = -1
        pressedDockDrawer = false
    }

    fun clearPressed() {
        if (pressedHeader == -1 && !pressedPrev && !pressedNext && pressedDot == -1 &&
            pressedAction == -1 && !pressedHome && pressedDock == -1 && !pressedDockDrawer
        ) return
        pressedHeader = -1
        pressedPrev = false
        pressedNext = false
        pressedDot = -1
        pressedAction = -1
        pressedHome = false
        pressedDock = -1
        pressedDockDrawer = false
    }

    fun releaseBitmaps() {
        for (card in cards) {
            card.icon?.recycle()
            card.icon = null
            card.shot?.recycle()
            card.shot = null
        }
        cards.clear()
        sel = 0
        selPos = 0f
        dragPx = 0f
        loaded = false
        pressedHeader = -1
        pressedPrev = false
        pressedNext = false
        pressedDot = -1
        pressedAction = -1
        pressedHome = false
        pressedDock = -1
        pressedDockDrawer = false
        dockApps.clear()
        runningPkgs.clear()
    }
}
