package com.sour.duoglide.core.display

import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.util.DisplayMetrics
import android.view.Display

/**
 * 探测并跟踪非默认显示（双屏掌机的下屏）。
 *
 * Retroid Pocket Duo（Android 16）：上屏 display 0（1920×1080@120Hz），
 * 下屏 display 2（1280×960@120Hz / 320dpi）。displayId 不写死：默认取面积最大的
 * 非默认显示，也支持设置页覆盖。
 */
class DisplayWatcher(context: Context) {

    data class LowerDisplay(
        val displayId: Int,
        val width: Int,
        val height: Int,
        val densityDpi: Int,
        val state: Int,
        val refreshRate: Float,
    )

    private val displayManager: DisplayManager =
        context.applicationContext.getSystemService(DisplayManager::class.java)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var listener: ((LowerDisplay?) -> Unit)? = null
    private var overrideDisplayId: Int? = null
    private var registered = false

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = dispatch()
        override fun onDisplayRemoved(displayId: Int) = dispatch()
        override fun onDisplayChanged(displayId: Int) = dispatch()
    }

    fun start(onChange: (LowerDisplay?) -> Unit) {
        listener = onChange
        if (!registered) {
            displayManager.registerDisplayListener(displayListener, mainHandler)
            registered = true
        }
        dispatch()
    }

    fun stop() {
        if (registered) {
            displayManager.unregisterDisplayListener(displayListener)
            registered = false
        }
        listener = null
    }

    /** 设置页可覆盖探测结果（null = 自动）。 */
    fun setOverride(displayId: Int?) {
        overrideDisplayId = displayId
        dispatch()
    }

    fun current(): LowerDisplay? {
        val overrideId = overrideDisplayId
        if (overrideId != null) {
            val d = displayManager.getDisplay(overrideId)
            if (d != null && d.displayId != Display.DEFAULT_DISPLAY) return d.readLower()
        }
        val candidates = displayManager.displays.filter { it.displayId != Display.DEFAULT_DISPLAY }
        if (candidates.isEmpty()) return null
        // 面积相同（模拟器多虚拟显示）时优先密度更高的显示，真实双屏设备不受影响
        val best = candidates.maxWithOrNull(
            compareBy<Display> { it.area() }.thenBy { it.densityDpiCompat() }
        ) ?: candidates.first()
        return best.readLower()
    }

    private fun dispatch() {
        listener?.invoke(current())
    }

    private fun Display.densityDpiCompat(): Int {
        val m = DisplayMetrics()
        @Suppress("DEPRECATION")
        getRealMetrics(m)
        return m.densityDpi
    }

    private fun Display.area(): Long {
        val m = DisplayMetrics()
        @Suppress("DEPRECATION")
        getRealMetrics(m)
        return m.widthPixels.toLong() * m.heightPixels.toLong()
    }

    private fun Display.readLower(): LowerDisplay {
        val m = DisplayMetrics()
        @Suppress("DEPRECATION")
        getRealMetrics(m)
        return LowerDisplay(
            displayId = displayId,
            width = m.widthPixels,
            height = m.heightPixels,
            densityDpi = m.densityDpi,
            state = state,
            refreshRate = refreshRate,
        )
    }
}
