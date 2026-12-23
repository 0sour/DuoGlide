package com.sour.duoglide.core.system

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 厂商键值映射与展示格式单测（对应 RP Duo 实机核对结果）。 */
class VendorKeysTest {

    @Test
    fun performanceMode_cyclesThroughThreeModes() {
        assertEquals(1, VendorKeys.nextPerf(0))
        assertEquals(2, VendorKeys.nextPerf(1))
        assertEquals(0, VendorKeys.nextPerf(2))
        assertEquals(0, VendorKeys.normalizePerf(9))
        assertEquals("标准", VendorKeys.perfLabel(0))
        assertEquals("性能", VendorKeys.perfLabel(1))
        assertEquals("高性能", VendorKeys.perfLabel(2))
        assertEquals("标准", VendorKeys.perfLabel(-1))
    }

    @Test
    fun fanMode_cyclesRealVendorValues() {
        // 智能(4) → 安静(1) → 强冷(5) → 关闭(0) → 智能(4)
        assertEquals(1, VendorKeys.nextFan(4))
        assertEquals(5, VendorKeys.nextFan(1))
        assertEquals(0, VendorKeys.nextFan(5))
        assertEquals(4, VendorKeys.nextFan(0))
        assertEquals("智能", VendorKeys.fanLabel(4))
        assertEquals("安静", VendorKeys.fanLabel(1))
        assertEquals("强冷", VendorKeys.fanLabel(5))
        assertEquals("关闭", VendorKeys.fanLabel(0))
        // 未知值（如自定义 6）归一到智能，再切到安静
        assertEquals(4, VendorKeys.normalizeFan(6))
        assertEquals(1, VendorKeys.nextFan(6))
    }

    @Test
    fun refreshRate_togglesBetween120And60() {
        assertEquals(120, VendorKeys.refreshHzFromRate(120.00001f))
        assertEquals(60, VendorKeys.refreshHzFromRate(60.000004f))
        assertEquals(120, VendorKeys.refreshHzFromRate(90f))
        assertEquals(60, VendorKeys.nextRefresh(120))
        assertEquals(120, VendorKeys.nextRefresh(60))
        assertEquals("120 Hz", VendorKeys.refreshLabel(120))
        assertEquals("60 Hz", VendorKeys.refreshLabel(60))
    }

    @Test
    fun focusLock_mapsToVendorSettingsPair() {
        assertEquals(1, VendorKeys.nextFocus(0))
        assertEquals(2, VendorKeys.nextFocus(1))
        assertEquals(0, VendorKeys.nextFocus(2))
        assertEquals("自动", VendorKeys.focusLabel(0))
        assertEquals("锁上屏", VendorKeys.focusLabel(1))
        assertEquals("锁下屏", VendorKeys.focusLabel(2))

        assertEquals(Pair(0, 0), VendorKeys.focusSettings(0))
        assertEquals(Pair(1, 1), VendorKeys.focusSettings(1))
        assertEquals(Pair(2, 1), VendorKeys.focusSettings(2))

        assertEquals(0, VendorKeys.focusFromSettings(0, 0))
        assertEquals(1, VendorKeys.focusFromSettings(1, 1))
        assertEquals(2, VendorKeys.focusFromSettings(2, 1))
        // enable=0 时不视为锁定（设备当前遗留值 1/0 应读作自动）
        assertEquals(0, VendorKeys.focusFromSettings(1, 0))
        assertEquals(0, VendorKeys.focusFromSettings(2, 0))
    }

    @Test
    fun brightnessPercent_mapsToScreenBrightnessScale() {
        assertEquals(0, VendorKeys.brightnessToScreenSetting(0))
        assertEquals(255, VendorKeys.brightnessToScreenSetting(100))
        assertEquals(163, VendorKeys.brightnessToScreenSetting(64))
        assertEquals(179, VendorKeys.brightnessToScreenSetting(70))
        assertEquals(255, VendorKeys.brightnessToScreenSetting(200))
        assertEquals(0, VendorKeys.brightnessToScreenSetting(-5))
    }

    @Test
    fun memoryFormatting() {
        assertEquals("可用 4.0 GB", VendorKeys.formatAvailMemory(4096))
        assertEquals("可用 3.8 GB", VendorKeys.formatAvailMemory(3993))
        assertEquals("可用 512 MB", VendorKeys.formatAvailMemory(512))
        assertEquals("可用 0 MB", VendorKeys.formatAvailMemory(-10))
        assertEquals("已清理 181 MB", VendorKeys.formatFreedMemory(185344))
        assertEquals("已清理 500 KB", VendorKeys.formatFreedMemory(500))
        assertEquals("已清理 0 KB", VendorKeys.formatFreedMemory(-3))
    }

    @Test
    fun vendorKeyNames_matchDeviceContract() {
        assertEquals("performance_mode", VendorKeys.PERFORMANCE_MODE)
        assertEquals("fan_mode", VendorKeys.FAN_MODE)
        assertEquals("min_refresh_rate", VendorKeys.MIN_REFRESH_RATE)
        assertEquals("peak_refresh_rate", VendorKeys.PEAK_REFRESH_RATE)
        assertEquals("screen_focus_lock", VendorKeys.SCREEN_FOCUS_LOCK)
        assertEquals("enable_system_key_focus_lock", VendorKeys.ENABLE_SYSTEM_KEY_FOCUS_LOCK)
        assertEquals("dual_screen_brightness_level", VendorKeys.DUAL_SCREEN_BRIGHTNESS_LEVEL)
        assertTrue(VendorKeys.QUICK_TILE_COUNT == 8)
        assertTrue(VendorKeys.MORE_TILE_COUNT == 7)
        assertFalse(VendorKeys.PERF_LABELS.size > 3)
    }
}
