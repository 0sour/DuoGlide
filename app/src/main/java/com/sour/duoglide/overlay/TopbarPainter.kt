package com.sour.duoglide.overlay

import android.graphics.Canvas
import android.graphics.Paint
import com.sour.duoglide.core.layout.TopbarLayout
import com.sour.duoglide.core.system.SystemState

/**
 * 控制台公共顶栏（炭黑面板 + 品牌 + 页导航 + 时钟 / 状态灯 / 电量 / 关闭）。
 * 对应 `B-Titanium.html` 的 `.console-topbar`，在所有页面（通知 / 控制台 / 全部控制）上方绘制。
 */
class TopbarPainter {

    val layout = TopbarLayout()
    private var builtW = -1f
    private var builtBattery = ""
    private var builtTime = ""
    private var builtDate = ""

    fun ensure(w: Float, state: SystemState) {
        if (w == builtW && state.batteryText == builtBattery && state.timeText == builtTime && state.dateText == builtDate) return
        builtW = w
        builtBattery = state.batteryText
        builtTime = state.timeText
        builtDate = state.dateText
        layout.build(w, state.batteryText, state.timeText, state.dateText) { s, size, font -> measure(s, size, font) }
    }

    private fun measure(s: String, size: Float, font: Int): Float = when (font) {
        TopbarLayout.FONT_SANS_BOLD -> BTheme.measure(s, size, BTheme.tfSansBold, 0.1f)
        TopbarLayout.FONT_MONO_BOLD -> BTheme.measure(s, size, BTheme.tfMonoBold)
        TopbarLayout.FONT_MONO -> BTheme.measure(s, size, BTheme.tfMono, 0.18f)
        else -> BTheme.measure(s, size, BTheme.tfSans)
    }

    fun draw(c: Canvas, ui: PanelUiState, state: SystemState) {
        val w = layout.w
        // 炭黑面板 + 竖向拉丝 + 噪点
        BTheme.drawDarkSurface(c, 0f, 0f, w, 100f, gradient = false)
        // 底部边线 + 顶部高光
        BTheme.fillRect(c, 0f, 98.5f, w, 100f, 0xFF0C0C0A.toInt(), 0f, 0.95f)
        BTheme.fillRect(c, 0f, 0f, w, 1.5f, 0x26FFFFFF, 0f, 1f)

        // 左右螺栓（对应 topbar 两端 radial 螺钉）
        drawBolt(c, 16f, 50f)
        drawBolt(c, w - 16f, 50f)

        // 品牌图标
        BTheme.drawDarkKey(c, 26f, 24f, 78f, 76f, 12f, primary = true)
        Icons.draw(c, Icons.BOLT, 52f, 50f, 30f, BTheme.ACCENT_INK)
        BTheme.drawText(c, "DUOGLIDE", 92f, 47f, 24f, 0xFFF5F2E9.toInt(), BTheme.tfSansBold, letterSpacing = 0.1f)
        BTheme.drawText(c, "PERFORMANCE CONSOLE", 92f, 69f, 10.5f, 0xFF9C978B.toInt(), BTheme.tfMono, letterSpacing = 0.12f)

        // 页导航
        val nc = layout.navContainer
        BTheme.fillRect(c, nc.left, nc.top, nc.right, nc.bottom, 0xFF131311.toInt(), 12f)
        BTheme.strokeRect(c, nc.left, nc.top, nc.right, nc.bottom, 0xFF34332D.toInt(), 12f, 1.5f)
        BTheme.fillRect(c, nc.left + 10f, nc.top + 1.5f, nc.right - 10f, nc.top + 4f, 0x66000000, 2f)
        for (i in 0 until 3) {
            val r = layout.nav[i]
            val page = TopbarLayout.NAV_PAGES[i]
            val active = page == ui.page
            val pressed = ui.pressedNav == page
            val dy = if (pressed) 2f else 0f
            if (active) {
                BTheme.drawDarkKey(c, r.left, r.top, r.right, r.bottom, 9f, primary = true, pressed = pressed)
            } else if (pressed) {
                BTheme.fillRect(c, r.left, r.top + 1f, r.right, r.bottom + 1f, 0xFF262622.toInt(), 9f)
            }
            val idx = TopbarLayout.NAV_IDX[i]
            val label = TopbarLayout.NAV_LABELS[i]
            val idxW = BTheme.measure(idx, 13f, BTheme.tfMonoBold)
            val labelW = BTheme.measure(label, 24f, BTheme.tfSansBold)
            val total = idxW + 8f + labelW
            val x = r.centerX() - total / 2f
            val base = r.centerY() + 8.5f + dy
            BTheme.drawText(c, idx, x, base, 13f, if (active) BTheme.alpha(BTheme.ACCENT_INK, 0.72f) else 0xFF7F7B70.toInt(), BTheme.tfMonoBold)
            BTheme.drawText(c, label, x + idxW + 8f, base, 24f, if (active) BTheme.ACCENT_INK else 0xFFA5A094.toInt(), BTheme.tfSansBold)
        }

        // 时钟 / 日期
        BTheme.drawText(c, state.timeText, layout.clockTimeX, layout.clockTimeBaseline, 30f, 0xFFF5F2E9.toInt(), BTheme.tfMonoBold)
        BTheme.drawText(c, state.dateText, layout.clockDateX, layout.clockDateBaseline, 16f, 0xFF9C978B.toInt(), BTheme.tfSans)

        // 状态灯
        val icons = intArrayOf(Icons.WIFI, Icons.BT, Icons.MOON)
        val on = booleanArrayOf(state.wifiOn, state.btOn, state.dndOn)
        for (i in 0 until 3) {
            val r = layout.chips[i]
            val a = if (on[i]) 1f else 0.42f
            BTheme.fillRect(c, r.left, r.top, r.right, r.bottom, 0xFF2C2C27.toInt(), 9f, a)
            BTheme.strokeRect(c, r.left, r.top, r.right, r.bottom, 0xFF3E3D36.toInt(), 9f, 1.5f, a)
            Icons.draw(c, icons[i], r.centerX(), r.centerY(), 21f, BTheme.alpha(0xFFD6D2C7.toInt(), a))
            val lx = r.right - 8f
            val ly = r.bottom - 8f
            if (on[i]) {
                BTheme.fillRect(c, lx - 5f, ly - 5f, lx + 5f, ly + 5f, BTheme.alpha(BTheme.GREEN_2, 0.35f), 5f)
                BTheme.fillRect(c, lx - 2.8f, ly - 2.8f, lx + 2.8f, ly + 2.8f, BTheme.GREEN_2, 2.8f)
            } else {
                BTheme.fillRect(c, lx - 2.8f, ly - 2.8f, lx + 2.8f, ly + 2.8f, 0xFF6D6A60.toInt(), 2.8f)
            }
        }

        // 电量
        val b = layout.batteryBar
        BTheme.fillRect(c, b.left, b.top, b.right, b.bottom, 0xFF131311.toInt(), 4f)
        BTheme.strokeRect(c, b.left, b.top, b.right, b.bottom, 0xFF8D887C.toInt(), 4f, 2f)
        BTheme.fillRect(c, b.right + 1.5f, b.centerY() - 3.5f, b.right + 4.5f, b.centerY() + 3.5f, 0xFF8D887C.toInt(), 1.5f)
        val ratio = (state.batteryLevel / 100f).coerceIn(0f, 1f)
        if (ratio > 0.005f) {
            BTheme.fillRect(c, b.left + 3f, b.top + 3f, b.left + 3f + (b.width() - 6f) * ratio, b.bottom - 3f, BTheme.ACCENT_2, 1.5f)
            BTheme.fillRect(c, b.left + 3f, b.top + 3f, b.left + 3f + (b.width() - 6f) * ratio, b.top + 6f, 0x40FFFFFF, 1.5f)
        }
        BTheme.drawText(c, state.batteryText, layout.batteryTextRight, layout.batteryTextBaseline, 22f, 0xFFF2EFE6.toInt(), BTheme.tfMonoBold, Paint.Align.RIGHT)

        // 关闭
        BTheme.drawIconBtn(c, layout.close.left, layout.close.top, TopbarLayout.CLOSE, Icons.CLOSE, 29f, pressed = ui.pressedClose, dark = true)
    }

    private fun drawBolt(c: Canvas, x: Float, y: Float) {
        BTheme.fillRect(c, x - 5.2f, y - 5.2f, x + 5.2f, y + 5.2f, 0xFF1B1B18.toInt(), 5.2f)
        BTheme.fillRect(c, x - 2.8f, y - 2.8f, x + 2.8f, y + 2.8f, 0xFF6B695F.toInt(), 2.8f)
        BTheme.fillRect(c, x - 1.2f, y - 1.2f, x + 1.2f, y + 1.2f, 0xFF3A3932.toInt(), 1.2f)
    }
}
