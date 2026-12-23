package com.sour.duoglide.overlay

import com.sour.duoglide.core.notify.NotificationStore

/** 控制栏交互态（与 SystemState 数据态分开，避免每次刷新状态都重置动画/按压）。 */
class PanelUiState {

    /** 面板展开系数 0=77%，1=100%。 */
    var expand = 0f
    var expandedLayout = false

    /** 快捷磁贴 0..7 的开关色过渡值 0..1（FAST 弹簧驱动）。 */
    val tileOnAnim = FloatArray(8)

    /** 当前按下的磁贴（0..7 快捷 / 8..14 更多）或按钮（0..3）；-1 无。 */
    var pressedTile = -1
    var pressedButton = -1

    /** 点击释放后的脉冲缩放（FAST 弹簧 0.955 → 1）。 */
    var pulseTile = -1
    var pulseScale = 1f

    /** 正在拖动的滑杆（0 双屏亮度 / 1 媒体音量）；-1 无。 */
    var draggingSlider = -1

    /** 滑杆按下时的拇指放大过渡 0..1（FAST）。 */
    var sliderPressAnim = 0f

    /* ---------- M5：横向分页 / 全部控制 / 通知 / 媒体 / 录屏弹层 ---------- */

    /** 当前页：0 主页面 / 1 全部控制 / 2 通知列表。 */
    var page = 0

    /** 横向分页拖动跟手位移（已乘 0.26）。 */
    var pageDragPx = 0f

    /** 分页入场动画：from 页 → page，pageAnim 0..1（200ms）。 */
    var pageFrom = 0
    var pageAnim = 1f
    var pageAnimating = false

    /** 全部控制当前标签 0 屏幕 / 1 性能 / 2 显示 / 3 工具。 */
    var tab = 0
    /** 标签切换动画的起始标签（淡入新页时先完整绘制旧页，避免露出下层透明窗口）。 */
    var tabFrom = 0
    var tabDir = 1
    var tabAnim = 1f
    var tabAnimating = false

    var consoleScrollY = 0f
    var notifsScrollY = 0f

    /** 全部控制中正在拖动的滑杆（ConsoleLayout.sliders 下标）；-1 无。 */
    var draggingConsoleSlider = -1

    /** 媒体卡按下：-1 无 / 0 上一首 / 1 播放暂停 / 2 下一首。 */
    var pressedMedia = -1

    /** 全部控制按下态：kind 1 头部按钮（0 返回 / 1..4 标签 / 5 关闭）2 分段 3 动作按钮。 */
    var pressedConsoleKind = 0
    var pressedConsoleIndex = -1
    var pressedConsoleValue = 0

    /** 通知页按下态：kind 1 卡片 / 2 关闭按钮 / 3 头部（0 返回 / 1 全部清除 / 2 关闭）/ 6 授予权限。 */
    var pressedNotifKind = 0
    var pressedNotifIndex = -1

    /** 录屏设置弹层打开；按下命中 kind + value（见 RecordSheetLayout.HIT_*）。 */
    var recordSheetOpen = false
    var sheetPressed = 0
    var sheetPressedValue = 0

    /** 媒体进度条拖动预览。 */
    var mediaSeeking = false
    var mediaSeekRatio = 0f

    /** 通知页数据：是否已授予通知使用权 + 展示行。 */
    var notifsGranted = false
    val notifsRows = ArrayList<NotificationStore.NotifRow>()

    /** 覆盖层 toast（任意视图可绘制）。 */
    var toastText = ""
    var toastAlpha = 0f

    /* ---------- 实用工具页（触控板 / 键盘） ---------- */
    var utilTab = 0                 // 0 触控板 / 1 键盘
    var utilTabFrom = 0
    var utilTabDir = 1
    var utilTabAnim = 1f
    var utilTabAnimating = false

    var utilText = ""               // 键盘输入读数（仅内存，不落盘）
    var utilShift = false
    var utilCaps = false
    var utilCtrl = false
    var utilAlt = false
    var utilSpeed = 1               // 0 慢 / 1 标准 / 2 快
    var utilNatural = true
    var utilHaptic = true

    var utilPadActive = false
    var utilPadRippleX = 0f         // 设计坐标（整屏）
    var utilPadRippleY = 0f
    var utilPadRippleAnim = 1f      // 0..1，>=1 不绘制

    var utilPressedKind = 0         // 1 标签 / 2 触控板左右键 / 3 速度分段 / 4 开关 / 5 清空 / 6 键盘键
    var utilPressedIndex = -1

    /* ---------- 顶栏按压态 ---------- */
    var pressedNav = -1       // 被按下的页导航目标页（0/1/2），-1 无
    var pressedClose = false  // 顶栏关闭按钮按下
}
