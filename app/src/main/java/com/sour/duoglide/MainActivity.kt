package com.sour.duoglide

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.view.WindowInsets
import android.view.WindowInsetsController
import com.sour.duoglide.settings.SettingsView

/**
 * 设置与引导（方向 B · 钛银仪表，1280×960 自绘画布）。
 * 由下屏控制台「设置」按钮以 display 2 启动；返回 / 完成即回到控制台。
 */
class MainActivity : Activity() {

    private lateinit var settingsView: SettingsView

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
        if (BuildConfig.DEBUG && intent != null) {
            for (k in DEBUG_EXTRAS) {
                if (intent.hasExtra(k)) {
                    com.sour.duoglide.core.prefs.Prefs.setBool(this, k, intent.getBooleanExtra(k, false))
                }
            }
        }
        settingsView = SettingsView(this)
        setContentView(settingsView)
        hideSystemBars()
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
        settingsView.destroy()
        super.onDestroy()
    }

    private companion object {
        const val EXTRA_DEBUG_PRIMARY_OVERLAY = "debug_primary_overlay"
        val DEBUG_EXTRAS = arrayOf(EXTRA_DEBUG_PRIMARY_OVERLAY, "debug_sample_recents")
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        // 返回键 = 关闭设置页
        finish()
    }
}
