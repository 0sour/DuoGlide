package com.sour.duoglide.overlay

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import com.sour.duoglide.core.layout.RecordSheetLayout
import com.sour.duoglide.core.system.SystemState

/**
 * 录屏设置弹层自绘（840px 居中 + 全屏遮罩，方向 B · 钛银仪表）。
 * 打开期间面板隐藏，仅显示遮罩 + 弹层；设置实时持久化；「开始录制」为 M6 占位。
 */
class RecordSheetPainter {

    val layout = RecordSheetLayout()
    private var builtW = -1f
    private var builtH = -1f
    private val pairs = ArrayList<Pair<String, Int>>(3)
    private val rects = ArrayList<RectF>(4)
    private val segPool = Array(4) { RectF() }
    private val container = RectF()

    fun ensureLayout(w: Float, h: Float) {
        if (w == builtW && h == builtH) return
        builtW = w
        builtH = h
        layout.build(w, h) { s, size, font -> measure(s, size, font) }
    }

    private fun measure(s: String, size: Float, font: Int): Float = when (font) {
        com.sour.duoglide.core.layout.ConsoleLayout.FONT_SANS_BOLD -> BTheme.measure(s, size, BTheme.tfSansBold)
        else -> BTheme.measure(s, size, BTheme.tfSans)
    }

    fun draw(c: Canvas, ui: PanelUiState, state: SystemState, w: Float, h: Float) {
        // 遮罩
        BTheme.fillRect(c, 0f, 0f, w, h, BTheme.INK, 0f, 0.58f)

        val s = layout.sheet
        BTheme.drawLightCard(c, s.l, s.t, s.r, s.b, 18f, border = BTheme.LINE_STRONG, bottomShadow = 4f, softShadow = true)
        BTheme.drawCornerScrews(c, s.l, s.t, s.r, s.b, 16f, dark = false, size = 16f)

        val innerL = layout.rowsL
        val innerR = layout.rowsR
        BTheme.drawText(c, "录屏", innerL, layout.headerTitleBaseline, 40f, BTheme.INK, BTheme.tfSansBold)
        BTheme.drawIconBtn(c, layout.close.l, layout.close.t, 60f, Icons.CLOSE, 27f, pressed = ui.sheetPressed == RecordSheetLayout.HIT_CLOSE, dark = true)
        BTheme.rule(c, innerL, innerR, layout.headerDividerY, BTheme.LINE_STRONG, 1.5f)

        val rowH = 114f
        for (i in 0 until 4) {
            val top = layout.rowsTop + i * rowH
            if (i > 0) BTheme.rule(c, innerL, innerR, top, BTheme.LINE_SOFT, 1f)
            BTheme.drawText(c, ROW_LABELS[i], innerL, top + rowH / 2f + 9.5f, 28f, BTheme.INK, BTheme.tfSansBold)
        }

        drawSeg(c, layout.targetButtons, ui, RecordSheetLayout.HIT_TARGET, state.recordTarget)
        drawSeg(c, layout.fpsButtons, ui, RecordSheetLayout.HIT_FPS, state.recordFps)

        // 开关：按下时下移 1px
        val aSw = layout.audioSwitch
        val aPressed = ui.sheetPressed == RecordSheetLayout.HIT_AUDIO
        BTheme.drawSwitch(c, aSw.l, aSw.t + if (aPressed) 1f else 0f, state.recordInternal, aSw.w, aSw.h)
        val mSw = layout.micSwitch
        val mPressed = ui.sheetPressed == RecordSheetLayout.HIT_MIC
        BTheme.drawSwitch(c, mSw.l, mSw.t + if (mPressed) 1f else 0f, state.recordMic, mSw.w, mSw.h)

        BTheme.drawButton(
            c, layout.cancel.l, layout.cancel.t, layout.cancel.r, layout.cancel.b, "取消",
            fontSize = 26f, ghost = true, pressed = ui.sheetPressed == RecordSheetLayout.HIT_CANCEL, radius = 12f,
        )
        BTheme.drawButton(
            c, layout.start.l, layout.start.t, layout.start.r, layout.start.b, "开始录制",
            icon = Icons.REC, iconSize = 26f, fontSize = 26f, primary = true,
            pressed = ui.sheetPressed == RecordSheetLayout.HIT_START, radius = 12f,
        )
    }

    private fun drawSeg(c: Canvas, buttons: List<com.sour.duoglide.core.layout.ConsoleLayout.SegButton>, ui: PanelUiState, hitKind: Int, active: Int) {
        if (buttons.isEmpty()) return
        pairs.clear(); rects.clear()
        var pressedIdx = -1
        for (i in buttons.indices) {
            val b = buttons[i]
            pairs.add(b.label to b.value)
            val pr = segPool[i]
            pr.set(b.rect.l, b.rect.t, b.rect.r, b.rect.b)
            rects.add(pr)
            if (ui.sheetPressed == hitKind && ui.sheetPressedValue == b.value) pressedIdx = i
        }
        val first = buttons.first().rect
        val last = buttons.last().rect
        container.set(first.l - 5f, first.t - 5f, last.r + 5f, last.b + 5f)
        BTheme.drawSegmented(c, pairs, rects, container, active, pressedIdx, fontSize = 24f)
    }

    private companion object {
        val ROW_LABELS = arrayOf("目标屏幕", "帧率", "系统内录", "麦克风")
    }
}
