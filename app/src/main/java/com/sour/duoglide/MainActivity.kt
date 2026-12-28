package com.sour.duoglide

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.os.Bundle
import android.view.WindowInsets
import android.view.WindowInsetsController
import com.sour.duoglide.settings.SettingsView

/**
 * 设置与主题（Material 3 Expressive，1280×960 自绘画布）。
 * 由下屏控制台「设置」按钮以 display 2 启动；返回 / 完成即回到控制台。
 *
 * DEBUG 构建下额外支持可选的 intent extra，方便在模拟器里一键截取每个分区 / 每套主题色的验收图：
 * - `debug_section`   Int    0..6  直接打开指定分区
 * - `debug_palette`   String emerald / cobalt / terracotta / iris / rose / graphite
 * - `debug_theme_mode` Int   0 跟随系统 / 1 日间浅色 / 2 夜间深色
 * - `debug_open_guide` Boolean 启动后直接展开 5 步权限引导弹层
 *
 * 例：`adb shell am start -n com.sour.duoglide/.MainActivity --ei debug_section 1 --es debug_palette iris`
 */
class MainActivity : Activity() {

    private lateinit var settingsView: SettingsView
    /** DEBUG 验收广播（release 下不注册）：切换分区 / 主题色 / 日夜 / 引导。 */
    private var debugReceiver: BroadcastReceiver? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        window.setDecorFitsSystemWindows(false)
        runCatching {
            window.insetsController?.hide(WindowInsets.Type.systemBars())
            window.insetsController?.systemBarsBehavior =
                WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        // 兼容旧调试开关：把存在的布尔 extra 直接写进 Prefs
        if (BuildConfig.DEBUG && intent != null) {
            for (k in DEBUG_EXTRAS) {
                if (intent.hasExtra(k)) {
                    com.sour.duoglide.core.prefs.Prefs.setBool(this, k, intent.getBooleanExtra(k, false))
                }
            }
        }
        settingsView = SettingsView(this)
        setContentView(settingsView)
        if (BuildConfig.DEBUG) {
            applyDebugExtras()
            val rx = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context?, intent: Intent?) {
                    val i = intent ?: return
                    if (i.hasExtra(EXTRA_DEBUG_PALETTE)) settingsView.debugPalette(i.getStringExtra(EXTRA_DEBUG_PALETTE))
                    if (i.hasExtra(EXTRA_DEBUG_THEME_MODE)) settingsView.debugThemeMode(i.getIntExtra(EXTRA_DEBUG_THEME_MODE, 0))
                    if (i.hasExtra(EXTRA_DEBUG_SECTION)) settingsView.debugSection(i.getIntExtra(EXTRA_DEBUG_SECTION, 0))
                    if (i.getBooleanExtra(EXTRA_DEBUG_OPEN_GUIDE, false)) settingsView.debugOpenGuide()
                }
            }
            debugReceiver = rx
            runCatching {
                registerReceiver(rx, IntentFilter("com.sour.duoglide.DEBUG_SETTINGS"), Context.RECEIVER_EXPORTED)
            }
        }
        hideSystemBars()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (BuildConfig.DEBUG) applyDebugExtras()
    }

    /** 仅 DEBUG：按 intent extra 预设分区 / 主题色 / 日夜模式 / 引导弹层。 */
    private fun applyDebugExtras() {
        val i = intent ?: return
        if (i.hasExtra(EXTRA_DEBUG_PALETTE)) settingsView.debugPalette(i.getStringExtra(EXTRA_DEBUG_PALETTE))
        if (i.hasExtra(EXTRA_DEBUG_THEME_MODE)) settingsView.debugThemeMode(i.getIntExtra(EXTRA_DEBUG_THEME_MODE, 0))
        if (i.hasExtra(EXTRA_DEBUG_SECTION)) settingsView.debugSection(i.getIntExtra(EXTRA_DEBUG_SECTION, 0))
        if (i.getBooleanExtra(EXTRA_DEBUG_OPEN_GUIDE, false)) settingsView.debugOpenGuide()
    }

    private fun hideSystemBars() {
        runCatching {
            window.insetsController?.hide(WindowInsets.Type.systemBars())
            window.insetsController?.systemBarsBehavior =
                WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    override fun onResume() {
        super.onResume()
        hideSystemBars()
        settingsView.onResume()
    }

    override fun onPause() {
        super.onPause()
        settingsView.onPause()
    }

    override fun onDestroy() {
        debugReceiver?.let { runCatching { unregisterReceiver(it) } }
        debugReceiver = null
        settingsView.destroy()
        super.onDestroy()
    }

    private companion object {
        const val EXTRA_DEBUG_PRIMARY_OVERLAY = "debug_primary_overlay"
        const val EXTRA_DEBUG_SECTION = "debug_section"
        const val EXTRA_DEBUG_PALETTE = "debug_palette"
        const val EXTRA_DEBUG_THEME_MODE = "debug_theme_mode"
        const val EXTRA_DEBUG_OPEN_GUIDE = "debug_open_guide"
        val DEBUG_EXTRAS = arrayOf(EXTRA_DEBUG_PRIMARY_OVERLAY, "debug_sample_recents")
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        // 返回键 = 关闭设置页
        finish()
    }
}
