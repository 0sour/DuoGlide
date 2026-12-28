package com.sour.duoglide.overlay

import com.sour.duoglide.core.layout.SheetLayouts
import com.sour.duoglide.core.notify.NotificationStore
import com.sour.duoglide.core.perf.RunningAppMem

/**
 * 控制栏交互态（与 SystemState 数据态分开，避免每次刷新状态都重置动画/按压）。
 *
 * Phase 2A：加入 Android 16 M3 Expressive 性能台 / 全部控制 / 通知中心所需的交互字段，
 * 以及 7 个模态弹层（[SheetLayouts]）的开关、滚动与多选状态。
 *
 * 旧字段全部保留并标注 `Phase 2B`——当前画笔（Topbar / Console / ControlPanel / Notifs /
 * RecordSheet / Utility）仍按旧契约读写它们，等 2B 切换到新布局后一并删除，避免中间态编译中断。
 */
class PanelUiState {

    /* ======================= 旧字段（Phase 2B 清理） ======================= */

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

    /** 当前页：0 性能台 / 1 全部控制 / 2 通知中心 / 3 独立实用工具（见 PagerRules）。 */
    var page = 0

    /** 横向分页拖动跟手位移（已乘 0.26）。 */
    var pageDragPx = 0f

    /** 分页入场动画：from 页 → page，pageAnim 0..1（200ms）。 */
    var pageFrom = 0
    var pageAnim = 1f
    var pageAnimating = false

    /** 旧「全部控制」标签（Phase 2B 清理：M3 全量布局不再分标签）。 */
    var tab = 0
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

    /** 全部控制按下态（旧 ConsoleLayout.HIT_*）。 */
    var pressedConsoleKind = 0
    var pressedConsoleIndex = -1
    var pressedConsoleValue = 0

    /** 通知页按下态：kind 1 卡片 / 2 关闭按钮 / 3 头部 / 6 授予权限。 */
    var pressedNotifKind = 0
    var pressedNotifIndex = -1

    /** 旧录屏设置弹层（Phase 2B 由 [activeSheet] + [SheetLayouts.SHEET_RECORD] 取代）。 */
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

    /* ----------------------------- 实用工具页 ----------------------------- */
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

    /* ----------------------------- 顶栏按压态 ----------------------------- */
    var pressedNav = -1       // 被按下的页导航目标页（0/1/2），-1 无
    var pressedClose = false  // 顶栏关闭按钮按下

    /* =========================== M3 Expressive（2A 新增） =========================== */

    /** 顶栏采样药丸：暂停/继续按下与当前采样暂停态（文案与图标由画笔读 SystemState 决定）。 */
    var pressedSample = false
    var samplePaused = false

    /** 顶栏主题切换按钮按下。 */
    var pressedTheme = false

    /**
     * 通用按压脉冲（任意 [com.sour.duoglide.core.layout.Hit] 命中的块）：
     * [pressedHitKind] / [pressedHitIndex] / [pressedHitValue] 记录按下目标，
     * [pressPulse] 为 0..1 的释放脉冲（FAST 弹簧：0.955 → 1）。
     */
    var pressedHitKind = 0
    var pressedHitIndex = -1
    var pressedHitValue = 0
    var pressPulse = 0f

    /* --------------------------- 性能检测台（页 0） --------------------------- */

    /** 曲线类型：0 = 帧率 FPS / 1 = 帧时间 ms。 */
    var perfMetricTab = 0

    /** 性能台滑杆按下：0 无 / 1.. 见 PerfBenchLayout.HIT_*。 */
    var perfSliderActive = -1

    /* ---------------------------- 全部控制（页 1） ---------------------------- */

    /** 亮度通道：0 双屏 / 1 上屏 / 2 下屏。 */
    var briChannel = 0

    /** 亮度滑杆拖动中的比例 0..1（-1 = 未拖动）。 */
    var briDragRatio = -1f

    /** 音量通道：0 主屏 / 1 下屏。 */
    var volChannel = 0

    /** 音量滑杆拖动中的比例 0..1（-1 = 未拖动）。 */
    var volDragRatio = -1f

    /** 7 张快捷磁贴的开关色过渡值 0..1（0 关 / 1 开）。 */
    val quickTileAnim = FloatArray(7)

    /* ---------------------------- 通知中心（页 2） ---------------------------- */

    // 复用 notifsScrollY / notifsGranted / notifsRows，见上。

    /* ------------------------------ 模态弹层 ------------------------------ */

    /** 当前打开的弹层（[SheetLayouts.SHEET_*]）；[SheetLayouts.SHEET_NONE] = 无。 */
    var activeSheet = SheetLayouts.SHEET_NONE

    /** 弹层入场动画 0..1（背板透明度与卡片缩放/位移共用）。 */
    var sheetAnim = 0f

    /** 弹层列表滚动量（MEM / WIFI / BT 共用，切换弹层时归零）。 */
    var sheetScrollY = 0f

    /* ------------------------------ 内存弹层 ------------------------------ */

    /** 运行应用内存列表（采样线程发布，主线程只读）。 */
    var memApps: List<RunningAppMem> = emptyList()

    /** 内存列表加载中（UI 显示骨架/转圈，不显示 0）。 */
    var memLoading = false

    /** 勾选待清理的包名。 */
    val memSelectedPkgs = HashSet<String>()

    /** 加入白名单（永不清理）的包名。 */
    val memWhitelistPkgs = HashSet<String>()

    /* ------------------------------ 性能选项 ------------------------------ */

    /** 温度告警阈值 °C（用户设置，影响「热态」胶囊与颜色）。 */
    var thermalWarnC = 60

    /** 采样间隔 ms（性能台「实时 · 500 ms」标签）。 */
    var perfIntervalMs = 500

    /* ============ Wave 2A · 动效渲染层状态（Painter 只读消费，GestureController 驱动） ============ */

    /*
     * 约定
     * ----
     * - 本组字段全部是**连续浮点**（0..1 / 0..N 的「滑动位置」），Painter 只在绘制时读一次，
     *   不写回、不判断「是否在动画」：位置到哪就画到哪，因此静止时天然零额外帧。
     * - 默认值刻意对齐 `SystemState` 的出厂设置，**Wave 3 接线前**首帧即为正确形态；
     *   `-1f` 是「尚未初始化」哨兵：Painter 直接取实时数据，绝不出现进度条归零的回归。
     * - 全部零分配：只有 Float / Int 字段与一个 `FloatArray(4)`（构造期创建一次）。
     */

    /**
     * 顶栏 3 段导航滑动胶囊的连续位置：`0f` 性能 / `1f` 控制 / `2f` 通知。
     *
     * 由 `EXPRESSIVE_SPATIAL` 驱动；[TopbarPainter] 在相邻两颗 nav 之间插值出**唯一一颗**
     * `primary` 实心胶囊，并让图标与文字按各自接近度平滑变色。
     */
    var navIndicatorPos = 0f

    /**
     * 通用按压脉冲 `0f..1f`（`EXPRESSIVE_FAST` 驱动）：按下趋向 1、松手回弹 0。
     *
     * 配合 [pressedHitKind] / [pressedNav] / [pressedClose] / [pressedSample] / [pressedTheme] /
     * [pressedMedia] 使用：Painter 统一走 `MotionMath.pressScale(pressAnim, …)`，
     * 取代过去僵硬的「瞬间 0.95 跳变」。
     */
    var pressAnim = 0f

    /* --------------------------- 性能台（页 0） --------------------------- */

    /** Hero 右上「帧率 | 帧时间」切换药丸的滑动位置：`0f` = FPS / `1f` = ms。 */
    var perfMetricAnim = 0f

    /** 性能模式胶囊位置 `0f..2f`（标准 / 性能 / 高性能）。 */
    var perfModeAnim = 0f

    /** 风扇模式胶囊位置 `0f..3f`（0 关闭 / 1 安静 / 2 智能 / 3 强冷），性能台与温度弹层共用。 */
    var fanModeAnim = 2f

    /** 刷新率胶囊位置：`0f` = 60 Hz / `1f` = 120 Hz。 */
    var refreshAnim = 1f

    /** 内存分段条平滑值 `0f..1f`；`< 0f` 表示尚未初始化，Painter 直接取实时 `memPercent / 100f`。 */
    var ramBarAnim = -1f

    /** 4 个热区条平滑值（CPU / GPU / 电池 / 机身）；`< 0f` 的槽位直接取实时计算值。 */
    val thermalBarAnim = FloatArray(4) { -1f }

    /* ---------------------------- 全部控制（页 1） ---------------------------- */

    /** 亮度渠道胶囊位置 `0f..2f`（双屏 / 上屏 / 下屏）。 */
    var briChannelAnim = 0f

    /** 音量渠道胶囊位置 `0f..1f`（主屏 / 下屏）。 */
    var volChannelAnim = 0f

    /** 音频输出路由胶囊位置 `0f..2f`（自动 / 扬声器 / 蓝牙）。 */
    var audioRouteAnim = 0f

    /** 媒体播放键形态变形：`0f` = 暂停（正圆）↔ `1f` = 播放中（圆角方胶囊）。 */
    var mediaPlayMorph = 0f

    /** 拖动粗胶囊滑块时手柄的光晕强度 `0f..1f`（配 [briDragRatio] / [volDragRatio] 使用）。 */
    var sliderThumbAnim = 0f

    /* ------------------------- 弹层内开关与分段（连续浮点） ------------------------- */

    /** Wi-Fi 弹层主开关进度 `0f..1f`（原布尔跳变，现连续跟随）。 */
    var sheetWifiSwitchAnim = 0f

    /** 蓝牙弹层主开关进度 `0f..1f`。 */
    var sheetBtSwitchAnim = 0f

    /** 截屏弹层「同步至剪贴板」开关进度 `0f..1f`。 */
    var sheetShotCopyAnim = 1f

    /** 录屏弹层「系统内录」开关进度 `0f..1f`。 */
    var sheetRecInternalAnim = 1f

    /** 录屏弹层「录制麦克风」开关进度 `0f..1f`。 */
    var sheetRecMicAnim = 0f

    /** 录屏弹层「录制画面」胶囊位置 `0f..2f`（仅上屏 / 仅下屏 / 双屏拼接）。 */
    var sheetRecTargetAnim = 0f

    /**
     * 录屏弹层「视频帧率」胶囊位置语义：`0f` = 30 fps / `1f` = 60 fps。
     *
     * 弹层里的分段顺序是「60 fps → 30 fps」，因此画笔用 `1f - sheetRecFpsAnim` 换算成格位。
     */
    var sheetRecFpsAnim = 1f

    /* --------------------------- 实用工具页（UtilityPainter 消费） --------------------------- */

    /** 标签滑动胶囊：`0f` = 触控板 / `1f` = 软键盘。 */
    var utilTabPos = 0f

    /** 指针速度胶囊位置 `0f..2f`（慢 / 标准 / 快）。 */
    var utilSpeedAnim = 1f

    /** 自然滚动开关进度 `0f..1f`。 */
    var utilNaturalAnim = 1f

    /** 触控反馈开关进度 `0f..1f`。 */
    var utilHapticAnim = 1f

    /** 最近按下的虚拟键松手柔和衰减 `1f → 0f`（与 [utilLastKeyIndex] 配合，< 0 不绘制）。 */
    var utilKeyFade = 0f

    /** 最近按下的虚拟键下标；`-1` 表示无。 */
    var utilLastKeyIndex = -1

    /** 清空全部交互态（切换面板/退出时调用，不动数据态）。 */
    fun resetPressed() {
        pressedHitKind = 0
        pressedHitIndex = -1
        pressedHitValue = 0
        pressedNav = -1
        pressedClose = false
        pressedSample = false
        pressedTheme = false
        pressedTile = -1
        pressedButton = -1
        pressedMedia = -1
        perfSliderActive = -1
        briDragRatio = -1f
        volDragRatio = -1f
        sheetPressed = 0
        sheetPressedValue = 0
        // 按压脉冲没有「按住」来源了，立即归零，避免退出面板后残留一次回弹。
        pressAnim = 0f
    }
}
