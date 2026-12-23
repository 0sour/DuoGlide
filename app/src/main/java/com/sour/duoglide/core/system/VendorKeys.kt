package com.sour.duoglide.core.system

import kotlin.math.roundToInt

/**
 * Retroid Pocket Duo 厂商设置键与取值语义（纯 Kotlin，可 JVM 单测）。
 *
 * 取值来自实机核对 + BDSA 设备文档：
 * - performance_mode: 0 标准 / 1 性能 / 2 高性能
 * - fan_mode: 4 智能 / 1 安静 / 5 强冷（sport）/ 0 关闭（6=自定义暂不暴露）
 * - min_refresh_rate / peak_refresh_rate: "120" / "60"（60.000004 模式）
 * - screen_focus_lock 0/1/2 + enable_system_key_focus_lock：0 自动 / 1 锁上屏 / 2 锁下屏
 * - dual_screen_brightness_level: 0..100（双屏亮度）
 */
object VendorKeys {

    // Settings.Global / Secure / System 键名
    const val WIFI_ON = "wifi_on"
    const val BLUETOOTH_ON = "bluetooth_on"
    const val ZEN_MODE = "zen_mode"
    const val AIRPLANE_MODE_ON = "airplane_mode_on"
    const val ACCELEROMETER_ROTATION = "accelerometer_rotation"
    const val PERFORMANCE_MODE = "performance_mode"
    const val FAN_MODE = "fan_mode"
    const val MIN_REFRESH_RATE = "min_refresh_rate"
    const val PEAK_REFRESH_RATE = "peak_refresh_rate"
    const val SCREEN_FOCUS_LOCK = "screen_focus_lock"
    const val ENABLE_SYSTEM_KEY_FOCUS_LOCK = "enable_system_key_focus_lock"
    const val DUAL_SCREEN_BRIGHTNESS_LEVEL = "dual_screen_brightness_level"
    const val SCREEN_BRIGHTNESS = "screen_brightness"
    const val DUAL_SCREEN_DISPLAY_MODE = "dual_screen_display_mode"

    const val FAN_SMART = 4
    const val FAN_QUIET = 1
    const val FAN_SPORT = 5
    const val FAN_OFF = 0

    /** 快捷开关磁贴数量（固定 8 项）与更多磁贴数量（7 项）。 */
    const val QUICK_TILE_COUNT = 8
    const val MORE_TILE_COUNT = 7

    val PERF_LABELS = arrayOf("标准", "性能", "高性能")
    val FAN_VALUES = intArrayOf(FAN_SMART, FAN_QUIET, FAN_SPORT, FAN_OFF)
    val FAN_LABELS = arrayOf("智能", "安静", "强冷", "关闭")
    val FOCUS_LABELS = arrayOf("自动", "锁上屏", "锁下屏")

    // ---- 性能模式（0..2 循环） ----
    fun normalizePerf(v: Int): Int = if (v in 0..2) v else 0

    fun nextPerf(v: Int): Int = (normalizePerf(v) + 1) % 3

    fun perfLabel(v: Int): String = PERF_LABELS[normalizePerf(v)]

    // ---- 风扇（智能 → 安静 → 强冷 → 关闭） ----
    fun normalizeFan(v: Int): Int = if (v in FAN_VALUES) v else FAN_SMART

    fun nextFan(v: Int): Int {
        val idx = FAN_VALUES.indexOf(normalizeFan(v))
        return FAN_VALUES[(idx + 1) % FAN_VALUES.size]
    }

    fun fanLabel(v: Int): String = FAN_LABELS[FAN_VALUES.indexOf(normalizeFan(v))]

    // ---- 刷新率（120 ↔ 60） ----
    fun refreshHzFromRate(rate: Float): Int = if (rate >= 90f) 120 else 60

    fun nextRefresh(hz: Int): Int = if (hz >= 90) 60 else 120

    fun refreshLabel(hz: Int): String = if (hz >= 90) "120 Hz" else "60 Hz"

    // ---- 焦点锁 ----
    fun normalizeFocus(v: Int): Int = if (v in 0..2) v else 0

    fun nextFocus(v: Int): Int = (normalizeFocus(v) + 1) % 3

    fun focusLabel(v: Int): String = FOCUS_LABELS[normalizeFocus(v)]

    /** 焦点锁档位 → (screen_focus_lock, enable_system_key_focus_lock)。 */
    fun focusSettings(mode: Int): Pair<Int, Int> = when (normalizeFocus(mode)) {
        1 -> 1 to 1
        2 -> 2 to 1
        else -> 0 to 0
    }

    /** 从两个系统键恢复当前焦点锁档位（仅当 enable=1 且 lock 为 1/2 时视为锁定）。 */
    fun focusFromSettings(screenFocusLock: Int, enableSystemKeyFocusLock: Int): Int = when {
        enableSystemKeyFocusLock == 1 && screenFocusLock == 1 -> 1
        enableSystemKeyFocusLock == 1 && screenFocusLock == 2 -> 2
        else -> 0
    }

    /** 0..100 双屏亮度 → 主屏 screen_brightness（0..255）。 */
    fun brightnessToScreenSetting(percent: Int): Int =
        (percent.coerceIn(0, 100) * 255 / 100f).roundToInt().coerceIn(0, 255)

    /** 可用内存（MB）→ 展示文本，如 "可用 3.9 GB"。 */
    fun formatAvailMemory(mb: Long): String {
        val safe = mb.coerceAtLeast(0)
        return if (safe >= 1024) {
            val tenths = (safe * 10 / 1024)
            "可用 ${tenths / 10}.${tenths % 10} GB"
        } else {
            "可用 $safe MB"
        }
    }

    /** 释放量（KB）→ "已清理 181 MB"（MB 取整；< 1 MB 显示 KB）。 */
    /** 不带前缀的可用内存短文本："3.4 GB" / "820 MB"。 */
    fun formatAvailMemoryShort(mb: Long): String {
        val safe = mb.coerceAtLeast(0)
        return if (safe >= 1024) {
            val tenths = (safe * 10 / 1024)
            "${tenths / 10}.${tenths % 10} GB"
        } else {
            "$safe MB"
        }
    }

    fun formatFreedMemory(freedKb: Long): String {
        val safe = freedKb.coerceAtLeast(0)
        return if (safe >= 1024) "已清理 ${safe / 1024} MB" else "已清理 $safe KB"
    }
}
