package com.sour.duoglide.service

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.content.SharedPreferences
import android.util.Log
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import com.sour.duoglide.core.display.DisplayWatcher
import com.sour.duoglide.core.prefs.Prefs
import com.sour.duoglide.gesture.GestureController

/**
 * 无障碍服务：探测下屏并挂载 / 卸载手势 overlay（M1）。
 *
 * - 只在 displayId : 宽 : 高 : dpi 发生变化时重建控制器（刷新率 / 状态抖动不重建）
 * - 下屏不存在或熄屏 / Doze：不挂载
 * - 调试热区开关通过 SharedPreferences 监听即时生效
 */
class GestureAccessibilityService : AccessibilityService() {

    private var displayWatcher: DisplayWatcher? = null
    private var controller: GestureController? = null
    private var mountedKey: String? = null
    private var prefs: SharedPreferences? = null
    private var listening = false
    private var released = false

    private val onDisplayChanged: (DisplayWatcher.LowerDisplay?) -> Unit = { lower -> sync(lower) }

    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { sp, key ->
        if (key == null || key == Prefs.KEY_DEBUG_HOTZONES) {
            controller?.setDebugHotzones(sp.getBoolean(Prefs.KEY_DEBUG_HOTZONES, false))
        }
        if (key == null || key == KEY_DEBUG_PRIMARY_OVERLAY) {
            sync(displayWatcher?.current())
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        released = false
        val watcher = displayWatcher ?: DisplayWatcher(this).also { displayWatcher = it }
        prefs = getSharedPreferences(Prefs.FILE, MODE_PRIVATE).also {
            it.registerOnSharedPreferenceChangeListener(prefsListener)
            listening = true
        }
        watcher.start(onDisplayChanged)
    }

    private fun sync(lower: DisplayWatcher.LowerDisplay?) {
        if (!isUsable(lower)) {
            teardown()
            return
        }
        var l = lower ?: return
        // 调试（仅 debug 构建）：无真实双屏的模拟器上把 overlay 临时挂到主屏 1280×960@320 进行验证
        if (com.sour.duoglide.BuildConfig.DEBUG && Prefs.getBool(this, KEY_DEBUG_PRIMARY_OVERLAY, false)) {
            l = DisplayWatcher.LowerDisplay(0, 1280, 960, 320, Display.STATE_ON, 60f)
        }
        val key = "${l.displayId}:${l.width}x${l.height}x${l.densityDpi}"
        if (key == mountedKey && controller != null) return
        teardown()
        val c = GestureController.create(this, l)
        if (c == null) {
            Log.w(TAG, "gesture overlay attach failed on display ${l.displayId}")
            return
        }
        controller = c
        mountedKey = key
    }

    private fun isUsable(lower: DisplayWatcher.LowerDisplay?): Boolean {
        if (lower == null) return false
        return when (lower.state) {
            Display.STATE_OFF, Display.STATE_DOZE, Display.STATE_DOZE_SUSPEND -> false
            else -> true
        }
    }

    private fun teardown() {
        controller?.destroy()
        controller = null
        mountedKey = null
    }

    private fun release() {
        // onUnbind 与 onDestroy 可能先后到达：只做一次，避免重复 stop / 反注册
        if (released) return
        released = true
        displayWatcher?.stop()
        if (listening) {
            prefs?.unregisterOnSharedPreferenceChangeListener(prefsListener)
            listening = false
        }
        teardown()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // 不读取屏幕内容：M1 仅手势，事件回调留空
    }

    override fun onInterrupt() {
        // 无待中断的反馈
    }

    override fun onUnbind(intent: Intent?): Boolean {
        release()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        release()
        super.onDestroy()
    }

    private companion object {
        const val TAG = "DuoGlide"
        const val KEY_DEBUG_PRIMARY_OVERLAY = "debug_primary_overlay"
    }
}
