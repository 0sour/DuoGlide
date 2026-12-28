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

    // ------------------------------------------------------------------
    // Phase 1 · Material 3 Expressive 重构新增项
    // 注意：以上历史 key 全部保留，勿删改（旧页面仍在使用）。
    // ------------------------------------------------------------------

    /** 主题模式：0 跟随系统 / 1 浅色 / 2 深色。 */
    const val KEY_THEME_MODE = "ui_theme_mode"

    /** 动态主题色板 id：emerald / cobalt / terracotta / iris / rose / graphite。 */
    const val KEY_PALETTE_ID = "ui_palette_id"

    /** 性能采样间隔（毫秒）：500 或 1000。 */
    const val KEY_PERF_INTERVAL_MS = "perf_interval_ms"

    /** 温度预警阈值（摄氏度）：55 / 60 / 65。 */
    const val KEY_THERMAL_WARN_C = "perf_thermal_warn_c"

    /** 内存白名单（逗号分隔的包名）。 */
    const val KEY_MEM_WHITELIST = "perf_mem_whitelist"

    /** 截图后是否自动复制到剪贴板。 */
    const val KEY_SHOT_COPY_CLIPBOARD = "shot_copy_clipboard"

    /** 打开控制台时是否立即刷新一次数据。 */
    const val KEY_REFRESH_ON_OPEN = "refresh_on_open"

    /** 双屏亮度是否联动。 */
    const val KEY_BRIGHTNESS_LINKED = "brightness_linked"

    // ---- 主题取值常量（供 UI / 测试引用，避免魔法数字） ----
    const val THEME_MODE_SYSTEM = 0
    const val THEME_MODE_LIGHT = 1
    const val THEME_MODE_DARK = 2

    const val PALETTE_EMERALD = "emerald"
    const val PALETTE_COBALT = "cobalt"
    const val PALETTE_TERRACOTTA = "terracotta"
    const val PALETTE_IRIS = "iris"
    const val PALETTE_ROSE = "rose"
    const val PALETTE_GRAPHITE = "graphite"
    const val DEFAULT_PALETTE = PALETTE_EMERALD

    // ---- 可选值（设置页只允许这些取值，越界回落到默认） ----
    const val PERF_INTERVAL_FAST = 500
    const val PERF_INTERVAL_SLOW = 1000
    const val THERMAL_WARN_COOL = 55
    const val THERMAL_WARN_NORMAL = 60
    const val THERMAL_WARN_HOT = 65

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

    // ------------------------------------------------------------------
    // CSV 集合读写（用于内存白名单等以逗号分隔的字符串集合）
    // ------------------------------------------------------------------

    /** 读取以逗号分隔的字符串集合；自动去空白、去空项、去重。 */
    fun getStringSetCsv(context: Context, key: String): Set<String> {
        val raw = getString(context, key, "")
        if (raw.isBlank()) return emptySet()
        val out = LinkedHashSet<String>()
        for (part in raw.split(',')) {
            val v = part.trim()
            if (v.isNotEmpty()) out.add(v)
        }
        return out
    }

    /** 写入以逗号分隔的字符串集合；排序保证同一集合序列化结果稳定。 */
    fun setStringSetCsv(context: Context, key: String, set: Set<String>) {
        val csv = set.asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .sorted()
            .joinToString(",")
        setString(context, key, csv)
    }

    // ---- 内存白名单 ----

    fun memWhitelist(context: Context): Set<String> = getStringSetCsv(context, KEY_MEM_WHITELIST)

    fun setMemWhitelist(context: Context, set: Set<String>) {
        setStringSetCsv(context, KEY_MEM_WHITELIST, set)
    }

    /** 加入一个包名（已存在则无操作，避免无谓写盘）。 */
    fun addMemWhitelist(context: Context, pkg: String) {
        val p = pkg.trim()
        if (p.isEmpty()) return
        val now = memWhitelist(context)
        if (p in now) return
        setMemWhitelist(context, now + p)
    }

    /** 移除一个包名（不存在则无操作）。 */
    fun removeMemWhitelist(context: Context, pkg: String) {
        val p = pkg.trim()
        if (p.isEmpty()) return
        val now = memWhitelist(context)
        if (p !in now) return
        setMemWhitelist(context, now - p)
    }

    // ------------------------------------------------------------------
    // 主题 / 性能偏好便捷读写
    // ------------------------------------------------------------------

    /** 当前色板 id；空值或脏数据回落到 emerald（具体合法性由 M3Palettes.byId 兜底）。 */
    fun paletteId(context: Context): String {
        val v = getString(context, KEY_PALETTE_ID, DEFAULT_PALETTE).trim()
        return if (v.isEmpty()) DEFAULT_PALETTE else v
    }

    fun setPaletteId(context: Context, id: String) {
        val v = id.trim()
        setString(context, KEY_PALETTE_ID, if (v.isEmpty()) DEFAULT_PALETTE else v)
    }

    /** 主题模式：0 跟随系统 / 1 浅色 / 2 深色；越界回落到跟随系统。 */
    fun themeMode(context: Context): Int {
        val v = getInt(context, KEY_THEME_MODE, THEME_MODE_SYSTEM)
        return if (v == THEME_MODE_LIGHT || v == THEME_MODE_DARK) v else THEME_MODE_SYSTEM
    }

    fun setThemeMode(context: Context, mode: Int) {
        val v = if (mode == THEME_MODE_LIGHT || mode == THEME_MODE_DARK) mode else THEME_MODE_SYSTEM
        setInt(context, KEY_THEME_MODE, v)
    }

    /** 采样间隔毫秒，仅接受 500 / 1000，越界回落到 500。 */
    fun perfIntervalMs(context: Context): Int {
        val v = getInt(context, KEY_PERF_INTERVAL_MS, PERF_INTERVAL_FAST)
        return if (v == PERF_INTERVAL_SLOW) PERF_INTERVAL_SLOW else PERF_INTERVAL_FAST
    }

    /** 温度预警阈值，仅接受 55 / 60 / 65，越界回落到 60。 */
    fun thermalWarnC(context: Context): Int {
        return when (getInt(context, KEY_THERMAL_WARN_C, THERMAL_WARN_NORMAL)) {
            THERMAL_WARN_COOL -> THERMAL_WARN_COOL
            THERMAL_WARN_HOT -> THERMAL_WARN_HOT
            else -> THERMAL_WARN_NORMAL
        }
    }

    fun shotCopyClipboard(context: Context): Boolean =
        getBool(context, KEY_SHOT_COPY_CLIPBOARD, true)

    fun refreshOnOpen(context: Context): Boolean =
        getBool(context, KEY_REFRESH_ON_OPEN, true)

    fun brightnessLinked(context: Context): Boolean =
        getBool(context, KEY_BRIGHTNESS_LINKED, true)
}
