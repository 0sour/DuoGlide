package com.sour.duoglide.core.system

/**
 * 控制栏展示用的系统状态快照（主线程读写）。
 * 所有展示用字符串在 [updateLabels] 里一次性更新，onDraw 只读不分配。
 */
class SystemState {

    var wifiOn = false
    var btOn = false
    var dndOn = false
    var airplaneOn = false
    var autoRotate = true
    var muted = false

    var batteryLevel = 0
    var batteryCharging = false

    /** 0..100 双屏亮度（主页面滑杆）。 */
    var brightness = 70

    /** 0..100 主屏 / 副屏亮度（全部控制 → 屏幕）。 */
    var brightnessUpper = 70
    var brightnessLower = 70

    /** 0..100 媒体音量（主页面滑杆 + 主屏音量 + 媒体音量共用 STREAM_MUSIC）。 */
    var volume = 55

    /** 0..100 副屏音量（厂商 secondary_screen_volume_level 0..15 映射）。 */
    var volumeLower = 0

    /** 双屏模式：0 双屏同显 / 1 仅上屏 / 2 仅下屏。 */
    var screenMode = 0

    /** 0 标准 / 1 性能 / 2 高性能。 */
    var perfMode = 0

    /** 4 智能 / 1 安静 / 5 强冷 / 0 关闭。 */
    var fanMode = VendorKeys.FAN_SMART

    var refreshHz = 120

    /** 0 自动 / 1 锁上屏 / 2 锁下屏。 */
    var focusLock = 0

    var availMemMb = 0L
    var totalMemMb = 0L

    /** 后台（不可见）标准任务数（清理内存行提示用）。 */
    var bgTaskCount = 0

    /** 色温 / 饱和度校准值（本地保存；饱和度经全局 color_display 近似生效）。 */
    var tempUpper = 6500
    var tempLower = 6900
    var satUpper = 100
    var satLower = 96

    /** 0 自动 / 1 扬声器 / 2 蓝牙耳机。 */
    var audioRoute = 0

    /** 录屏设置：目标 0 双屏拼接 / 1 上屏 / 2 下屏；30/60 fps；内录 / 麦克风。 */
    var recordTarget = 0
    var recordFps = 60
    var recordInternal = true
    var recordMic = false

    /* ---------- 预生成的展示字符串（避免 onDraw 分配） ---------- */
    var timeText = "--:--"
    var dateText = ""
    var batteryText = "--%"
    var brightnessText = "70%"
    var volumeText = "55%"

    var brightnessUpperText = "70%"
    var brightnessLowerText = "70%"
    var volumeLowerText = "0%"
    var tempUpperText = "6500K"
    var tempLowerText = "6900K"
    var satUpperText = "100%"
    var satLowerText = "96%"
    var cleanNoteText = "后台 0 个 · 可用 --"
    var recordNoteText = "双屏拼接 · 内录"
    var availMemText = "-- GB"
    var memCapText = "当前可用内存 · 后台 0 个应用"
    var memRatio = 0.5f

    val quickSubs = arrayOf(
        "已关闭", "已关闭", "已关闭", "已关闭",
        "自动旋转", "响铃", "保存到相册", "双屏拼接 · 内录",
    )

    val moreSubs = arrayOf(
        "标准", "智能", "120 Hz", "自动", "可用 --", "上 / 下屏独立", "自动",
    )

    /** 快捷磁贴 0..7 的目标开关态。 */
    fun quickOn(i: Int): Boolean = when (i) {
        0 -> wifiOn
        1 -> btOn
        2 -> dndOn
        3 -> airplaneOn
        4 -> autoRotate
        5 -> muted
        else -> false
    }

    fun updateLabels() {
        quickSubs[0] = if (wifiOn) "已开启" else "已关闭"
        quickSubs[1] = if (btOn) "已开启" else "已关闭"
        quickSubs[2] = if (dndOn) "已开启" else "已关闭"
        quickSubs[3] = if (airplaneOn) "已开启" else "已关闭"
        quickSubs[4] = if (autoRotate) "自动旋转" else "已锁定"
        quickSubs[5] = if (muted) "静音" else "响铃"
        quickSubs[6] = "保存到相册"

        moreSubs[0] = VendorKeys.perfLabel(perfMode)
        moreSubs[1] = VendorKeys.fanLabel(fanMode)
        moreSubs[2] = VendorKeys.refreshLabel(refreshHz)
        moreSubs[3] = VendorKeys.focusLabel(focusLock)
        moreSubs[4] = VendorKeys.formatAvailMemory(availMemMb)
        moreSubs[5] = "上 / 下屏独立"
        moreSubs[6] = audioRouteLabel(audioRoute)

        batteryText = "$batteryLevel%"
        brightnessText = "$brightness%"
        volumeText = "$volume%"
        brightnessUpperText = "$brightnessUpper%"
        brightnessLowerText = "$brightnessLower%"
        volumeLowerText = "$volumeLower%"
        tempUpperText = "${tempUpper}K"
        tempLowerText = "${tempLower}K"
        satUpperText = "$satUpper%"
        satLowerText = "$satLower%"
        availMemText = VendorKeys.formatAvailMemoryShort(availMemMb)
        memCapText = "当前可用内存 · 后台 $bgTaskCount 个应用"
        memRatio = if (totalMemMb > 0L) (availMemMb.toFloat() / totalMemMb.toFloat()).coerceIn(0f, 1f) else 0.5f
        cleanNoteText = "后台 $bgTaskCount 个 · $availMemText"

        val target = when (recordTarget) {
            1 -> "上屏"
            2 -> "下屏"
            else -> "双屏拼接"
        }
        val audio = when {
            recordInternal && recordMic -> "内录 + 麦克风"
            recordInternal -> "内录"
            recordMic -> "麦克风"
            else -> "无声"
        }
        recordNoteText = "$target · $audio"
        quickSubs[7] = recordNoteText
    }

    companion object {
        fun audioRouteLabel(route: Int): String = when (route) {
            1 -> "扬声器"
            2 -> "蓝牙耳机"
            else -> "自动"
        }
    }
}
