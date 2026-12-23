package com.sour.duoglide.core.prefs

import android.content.Context

/**
 * 本地设置（SharedPreferences），不联网、不外传。
 * 控制栏页面（亮度 / 音量 / 色温校准 / 音频路由 / 录屏设置）等数值都保存在这里。
 */
object Prefs {

    const val FILE = "duoglide"
    const val KEY_DEBUG_HOTZONES = "debug_hotzones"

    const val KEY_BRIGHTNESS_UPPER = "brightness_upper"
    const val KEY_BRIGHTNESS_LOWER = "brightness_lower"
    const val KEY_TEMP_UPPER = "color_temp_upper"
    const val KEY_TEMP_LOWER = "color_temp_lower"
    const val KEY_SAT_UPPER = "color_sat_upper"
    const val KEY_SAT_LOWER = "color_sat_lower"
    const val KEY_AUDIO_ROUTE = "audio_route"
    const val KEY_RECORD_TARGET = "record_target"
    const val KEY_RECORD_FPS = "record_fps"
    const val KEY_RECORD_INTERNAL = "record_internal"
    const val KEY_RECORD_MIC = "record_mic"
    const val KEY_RECORD_COUNTDOWN = "record_countdown"
    const val KEY_RECORD_NOISE = "record_noise"
    const val KEY_RECORD_PILL = "record_pill"
    const val KEY_RECORD_BEEP = "record_beep"

    // 应用抽屉 / 启动屏记忆 / 最近应用 Dock
    const val KEY_REMEMBER_SCREEN = "drawer_remember_screen"
    const val KEY_DEFAULT_SCREEN = "drawer_default_screen" // 0 上屏 / 1 下屏 / 2 每次询问
    const val KEY_DRAWER_BADGE_TOGGLE = "drawer_badge_toggle"
    const val KEY_DRAWER_LONG_PRESS = "drawer_long_press"
    const val KEY_DRAWER_CLOSE_ON_LAUNCH = "drawer_close_on_launch"
    const val KEY_DRAWER_COLS = "drawer_cols"
    const val KEY_DRAWER_SORT_DEFAULT = "drawer_sort_default" // 0 最近 / 1 名称 / 2 屏幕
    const val KEY_DRAWER_SHOW_NAMES = "drawer_show_names"
    const val KEY_DRAWER_SHOW_FILTERS = "drawer_show_filters"
    const val KEY_DRAWER_SHOW_COUNT = "drawer_show_count"
    const val KEY_RECENT_APPS = "recent_apps"
    const val KEY_APP_SCREEN_PREFIX = "app_screen_"
    const val KEY_DOCK_SHOW = "dock_show"
    const val KEY_DOCK_SIZE = "dock_size"
    const val KEY_DOCK_COUNT = "dock_count"
    const val KEY_DOCK_RUNNING = "dock_running"
    const val KEY_DOCK_DRAWER_ENTRY = "dock_drawer_entry"

    // 设置页（行为偏好）
    const val KEY_HOLD_MS = "gesture_hold_ms"
    const val KEY_TOP_PULL = "gesture_top_pull"
    const val KEY_PAGER_SWIPE = "pager_swipe"
    const val KEY_NOTIF_MAX = "notif_max"
    const val KEY_NOTIF_SHOW_CONTENT = "notif_show_content"
    const val KEY_NOTIF_CLEAR_CONFIRM = "notif_clear_confirm"
    const val KEY_MEDIA_ALWAYS = "media_always"
    const val KEY_MEDIA_SEEK = "media_seek"

    // 实用工具（触控板 / 键盘）
    const val KEY_UTIL_SPEED = "util_speed"          // 0 慢 / 1 标准 / 2 快
    const val KEY_UTIL_NATURAL = "util_natural_scroll"
    const val KEY_UTIL_HAPTIC = "util_haptic"

    private fun sp(context: Context) =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun debugHotzones(context: Context): Boolean = sp(context).getBoolean(KEY_DEBUG_HOTZONES, false)

    fun setDebugHotzones(context: Context, enabled: Boolean) {
        sp(context).edit().putBoolean(KEY_DEBUG_HOTZONES, enabled).apply()
    }

    fun getInt(context: Context, key: String, def: Int): Int = sp(context).getInt(key, def)

    fun setInt(context: Context, key: String, value: Int) {
        sp(context).edit().putInt(key, value).apply()
    }

    fun getBool(context: Context, key: String, def: Boolean): Boolean = sp(context).getBoolean(key, def)

    fun setBool(context: Context, key: String, value: Boolean) {
        sp(context).edit().putBoolean(key, value).apply()
    }

    fun getString(context: Context, key: String, def: String = ""): String = sp(context).getString(key, def) ?: def

    fun setString(context: Context, key: String, value: String) {
        sp(context).edit().putString(key, value).apply()
    }

    fun remove(context: Context, key: String) {
        sp(context).edit().remove(key).apply()
    }

    /** 重置全部设置（应用数据保持为空；不删除应用本身）。 */
    fun clearAll(context: Context) {
        sp(context).edit().clear().apply()
    }

    fun rememberedScreen(context: Context, pkg: String): Int =
        sp(context).getInt(KEY_APP_SCREEN_PREFIX + pkg, -1)

    fun setRememberedScreen(context: Context, pkg: String, screen: Int) {
        sp(context).edit().putInt(KEY_APP_SCREEN_PREFIX + pkg, screen).apply()
    }

    fun clearRememberedScreens(context: Context) {
        val e = sp(context).edit()
        for (k in sp(context).all.keys) {
            if (k.startsWith(KEY_APP_SCREEN_PREFIX)) e.remove(k)
        }
        e.apply()
    }
}
