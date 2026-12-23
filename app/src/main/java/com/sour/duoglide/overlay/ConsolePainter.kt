package com.sour.duoglide.overlay

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import com.sour.duoglide.core.layout.ConsoleLayout
import com.sour.duoglide.core.layout.PagerRules
import com.sour.duoglide.core.system.SystemState
import kotlin.math.max

/**
 * 全部控制页（页 1）自绘（方向 B · 钛银仪表，对应 `B-Titanium.html` 的 `.cp-console`）。
 * 头部：CONTROL DECK / 全部控制 + 4 标签；内容：屏幕 / 性能 / 显示 / 工具。
 */
class ConsolePainter {

    val layout = ConsoleLayout()
    private var builtW = -1f
    private var builtH = -1f
    private var builtTab = -1

    private val pairs = ArrayList<Pair<String, Int>>(4)
    private val rects = ArrayList<RectF>(4)
    private val segPool = Array(4) { RectF() }
    private val segContainer = RectF()

    fun ensureLayout(w: Float, h: Float, tab: Int) {
        if (w == builtW && h == builtH && tab == builtTab) return
        builtW = w
        builtH = h
        builtTab = tab
        layout.build(w, h, tab) { s, size, font -> measure(s, size, font) }
    }

    private fun measure(s: String, size: Float, font: Int): Float = when (font) {
        ConsoleLayout.FONT_SANS_BOLD -> BTheme.measure(s, size, BTheme.tfSansBold)
        ConsoleLayout.FONT_MONO -> BTheme.measure(s, size, BTheme.tfMono)
        ConsoleLayout.FONT_MONO_BOLD -> BTheme.measure(s, size, BTheme.tfMonoBold)
        else -> BTheme.measure(s, size, BTheme.tfSans)
    }

    fun draw(c: Canvas, ui: PanelUiState, state: SystemState) {
        val w = layout.w
        val h = layout.h
        BTheme.drawLightSurface(c, 0f, 0f, w, h)
        drawHeader(c, ui)

        // 内容区（支持滚动）
        c.save()
        c.clipRect(layout.bodyL, layout.bodyTop, layout.bodyR, layout.bodyBottom)
        c.translate(0f, -ui.consoleScrollY)
        for (g in layout.groups) {
            drawGroup(c, g, ui, state)
        }
        c.restore()

        val maxScroll = layout.maxScroll
        if (maxScroll > 0.5f) {
            val bodyH = layout.bodyBottom - layout.bodyTop
            val contentH = bodyH + maxScroll
            val thumbH = max(44f, bodyH * bodyH / contentH)
            val thumbY = layout.bodyTop + (bodyH - thumbH) * (ui.consoleScrollY / maxScroll).coerceIn(0f, 1f)
            BTheme.fillRect(c, layout.bodyR - 8f, thumbY, layout.bodyR, thumbY + thumbH, BTheme.INK_3, 4f, 0.7f)
        }
    }

    private fun drawHeader(c: Canvas, ui: PanelUiState) {
        val l = layout.bodyL
        val top = layout.headTop
        BTheme.drawText(c, "CONTROL DECK", l, top + 14f, 15f, BTheme.INK_2, BTheme.tfMono, letterSpacing = 0.18f)
        BTheme.drawText(c, "全部控制", l, top + 60f, 46f, BTheme.INK, BTheme.tfSansBold)
        val icons = intArrayOf(Icons.SLIDERS, Icons.BOLT, Icons.DROP, Icons.AUDIO)
        for (i in 0 until PagerRules.TAB_COUNT) {
            val r = layout.tabs[i]
            val active = i == ui.tab
            val pressed = ui.pressedConsoleKind == PK_HEADER && ui.pressedConsoleIndex == 1 + i
            if (active) {
                BTheme.drawDarkKey(c, r.left, r.top, r.right, r.bottom, 11f, primary = false, pressed = pressed)
            } else {
                BTheme.drawLightKey(c, r.left, r.top, r.right, r.bottom, 11f, pressed = pressed, strong = true)
            }
            val label = PagerRules.TAB_LABELS[i]
            val labelW = BTheme.measure(label, 24f, BTheme.tfSansBold)
            val contentW = 24f + 9f + labelW
            val x = r.centerX() - contentW / 2f
            val cy = r.centerY() + (if (pressed) 2f else 0f)
            val fg = if (active) 0xFFF6F2E8.toInt() else BTheme.INK_2
            Icons.draw(c, icons[i], x + 12f, cy, 24f, if (active) BTheme.ACCENT else BTheme.INK_2)
            BTheme.drawText(c, label, x + 24f + 9f, cy + 8.5f, 24f, fg, BTheme.tfSansBold)
        }
        BTheme.rule(c, l, layout.bodyR, layout.headDividerY, BTheme.LINE_STRONG, 1.5f)
    }

    private fun drawGroup(c: Canvas, g: ConsoleLayout.Group, ui: PanelUiState, state: SystemState) {
        val r = g.rect
        BTheme.drawLightCard(c, r.l, r.t, r.r, r.b, 14f, border = BTheme.LINE_STRONG, bottomShadow = 2f, softShadow = true)
        val innerL = r.l + 24f
        // 标题：01 / + 标题
        val num = GROUP_NUMS[(g.number - 1).coerceIn(0, GROUP_NUMS.size - 1)]
        BTheme.drawText(c, num, innerL, g.titleBaseline, 16f, BTheme.ACCENT, BTheme.tfMonoBold, letterSpacing = 0.04f)
        val numW = BTheme.measure(num, 16f, BTheme.tfMonoBold, 0.04f)
        BTheme.drawText(c, g.title, innerL + numW + 12f, g.titleBaseline, 30f, BTheme.INK, BTheme.tfSansBold)

        if (g.headAction >= 0 && g.headAction < layout.actions.size) {
            val a = layout.actions[g.headAction]
            BTheme.drawButton(
                c, a.button.l, a.button.t, a.button.r, a.button.b, a.buttonLabel,
                fontSize = 23f, pressed = ui.pressedConsoleKind == PK_ACTION && ui.pressedConsoleIndex == a.id, radius = 11f,
            )
        }

        when (g.kind) {
            ConsoleLayout.GK_MEMORY -> drawMemoryReadout(c, state)
            ConsoleLayout.GK_INFO -> drawInfoGroup(c, state)
        }

        for (item in g.items) {
            when (item.kind) {
                ConsoleLayout.ROW_SEG -> drawSegRow(c, layout.segs[item.index], item.divider, ui, state)
                ConsoleLayout.ROW_SLIDER -> drawSliderRow(c, layout.sliders[item.index], item.divider, ui, state)
                ConsoleLayout.ROW_ACTION -> drawActionRow(c, layout.actions[item.index], item.divider, ui, state)
            }
        }
    }

    private fun drawSegRow(c: Canvas, seg: ConsoleLayout.SegGroup, divider: Boolean, ui: PanelUiState, state: SystemState) {
        val row = seg.row
        if (divider) BTheme.rule(c, row.l, row.r, row.t, BTheme.LINE_SOFT, 1f)
        val cy = row.t + row.h / 2f
        BTheme.drawText(c, seg.label, row.l, cy + 9f, 27f, BTheme.INK, BTheme.tfSansBold)
        pairs.clear()
        rects.clear()
        for (i in seg.buttons.indices) {
            val b = seg.buttons[i]
            pairs.add(b.label to b.value)
            val pr = segPool[i]
            pr.set(b.rect.l, b.rect.t, b.rect.r, b.rect.b)
            rects.add(pr)
        }
        val first = seg.buttons.first()
        val last = seg.buttons.last()
        segContainer.set(first.rect.l - 5f, first.rect.t - 5f, last.rect.r + 5f, last.rect.b + 5f)
        val active = activeSegValue(seg.id, state)
        var pressedIdx = -1
        if (ui.pressedConsoleKind == PK_SEG && ui.pressedConsoleIndex == seg.id) {
            for (i in seg.buttons.indices) if (seg.buttons[i].value == ui.pressedConsoleValue) { pressedIdx = i; break }
        }
        BTheme.drawSegmented(c, pairs, rects, segContainer, active, pressedIdx, fontSize = 23f)
    }

    private fun drawSliderRow(c: Canvas, s: ConsoleLayout.SliderRow, divider: Boolean, ui: PanelUiState, state: SystemState) {
        val row = s.row
        if (divider) BTheme.rule(c, row.l, row.r, row.t, BTheme.LINE_SOFT, 1f)
        BTheme.drawText(c, s.label, row.l, s.cy + 8.5f, 24f, BTheme.INK_2, BTheme.tfSansBold)
        val value = sliderValue(s.id, state)
        val scale = if (ui.draggingConsoleSlider == layout.sliders.indexOf(s)) {
            1f + 0.15f * ui.sliderPressAnim.coerceIn(0f, 1f)
        } else 1f
        BTheme.drawSlider(c, s.trackL, s.trackR, s.cy, s.ratioOf(value), scale, trackH = 14f)
        BTheme.drawText(c, sliderText(s.id, state), row.r, s.cy + 9f, 25f, BTheme.INK, BTheme.tfMonoBold, Paint.Align.RIGHT)
    }

    private fun drawActionRow(c: Canvas, a: ConsoleLayout.ActionRow, divider: Boolean, ui: PanelUiState, state: SystemState) {
        val row = a.row
        if (divider) BTheme.rule(c, row.l, row.r, row.t, BTheme.LINE_SOFT, 1f)
        val cy = row.t + row.h / 2f
        BTheme.drawText(c, a.label, row.l, cy + 9f, 27f, BTheme.INK, BTheme.tfSansBold)
        val labelW = BTheme.measure(a.label, 27f, BTheme.tfSansBold)
        val note = when (a.noteKind) {
            ConsoleLayout.NOTE_CLEAN -> state.cleanNoteText
            ConsoleLayout.NOTE_RECORD -> state.recordNoteText
            ConsoleLayout.NOTE_STATIC -> a.note
            else -> ""
        }
        if (note.isNotEmpty()) {
            val noteX = if (a.id == ConsoleLayout.ACT_CLEAN) row.l else row.l + labelW + 12f
            val noteBase = if (a.id == ConsoleLayout.ACT_CLEAN) row.l + 0f else cy + 7f
            if (a.id != ConsoleLayout.ACT_CLEAN) {
                BTheme.drawText(c, note, noteX, noteBase, 19f, BTheme.INK_2, BTheme.tfMono)
            }
        }
        BTheme.drawButton(
            c,
            a.button.l, a.button.t, a.button.r, a.button.b, a.buttonLabel,
            icon = if (a.icon != 0) a.icon else -1, iconSize = 22f, fontSize = 23f,
            primary = a.id == ConsoleLayout.ACT_CLEAN,
            pressed = ui.pressedConsoleKind == PK_ACTION && ui.pressedConsoleIndex == a.id,
            radius = 11f,
        )
    }

    private fun drawMemoryReadout(c: Canvas, state: SystemState) {
        val r = layout.memReadout
        BTheme.drawDarkCard(c, r.left, r.top, r.right, r.bottom, 12f, glow = true)
        BTheme.drawCornerScrews(c, r.left, r.top, r.right, r.bottom, 15f, dark = true, size = 15f)
        val innerL = r.left + 22f
        val cy = r.centerY()
        val text = state.availMemText
        val num = text.substringBefore(' ').ifEmpty { text }
        val unit = text.substringAfter(' ', "GB")
        BTheme.drawText(c, num, innerL, cy - 14f, 72f, 0xFFF6F2E8.toInt(), BTheme.tfMonoBold)
        val numW = BTheme.measure(num, 72f, BTheme.tfMonoBold)
        BTheme.drawText(c, unit, innerL + numW + 8f, cy - 14f, 26f, 0xFF9D988B.toInt(), BTheme.tfMonoBold)
        BTheme.drawText(c, state.memCapText, innerL, cy + 20f, 19f, 0xFF969184.toInt(), BTheme.tfMono)
        val bar = layout.memBar
        val barW = bar.width()
        BTheme.fillRect(c, bar.left, bar.centerY() - 5f, bar.right, bar.centerY() + 5f, 0xFF161613.toInt(), 2f)
        BTheme.strokeRect(c, bar.left, bar.centerY() - 5f, bar.right, bar.centerY() + 5f, 0xFF3A3933.toInt(), 2f, 1.5f)
        val w = (barW - 4f) * state.memRatio.coerceIn(0f, 1f)
        if (w > 1f) {
            BTheme.fillRect(c, bar.left + 2f, bar.centerY() - 3.5f, bar.left + 2f + w, bar.centerY() + 3.5f, BTheme.ACCENT, 1.5f)
            BTheme.fillRect(c, bar.left + 2f, bar.centerY() - 3.5f, bar.left + 2f + w, bar.centerY() - 1.5f, 0x40FF9C7D, 1f)
        }
    }

    private fun drawInfoGroup(c: Canvas, state: SystemState) {
        val items = if (layout.tab == PagerRules.TAB_DISPLAY) DISPLAY_INFO else TOOLS_INFO
        val area = layout.infoContent
        val linesList = ArrayList<InfoBlock>(3)
        var totalH = 0f
        for (i in items.indices) {
            val it = items[i]
            val descLines = wrap(it.desc, area.width(), 20f, BTheme.tfSans)
            val em = when {
                it.em == null -> null
                layout.tab == PagerRules.TAB_DISPLAY -> "近似值 ${(state.satUpper + state.satLower + 1) / 2}%"
                else -> it.em
            }
            val h = 16f + 28f + 4f + descLines.size * 30f + (if (em != null) 34f else 0f) + 12f
            linesList.add(InfoBlock(it.title, descLines, em))
            totalH += h
        }
        var y = area.top + ((area.height() - totalH) / 2f).coerceAtLeast(0f)
        for (i in linesList.indices) {
            val b = linesList[i]
            if (i > 0) BTheme.rule(c, area.left, area.right, y, BTheme.LINE_SOFT, 1f)
            y += 16f
            BTheme.drawText(c, b.title, area.left, y + 23f, 24f, BTheme.INK, BTheme.tfSansBold)
            y += 28f + 4f
            for (line in b.lines) {
                BTheme.drawText(c, line, area.left, y + 22f, 20f, BTheme.INK_2, BTheme.tfSans)
                y += 30f
            }
            if (b.em != null) {
                BTheme.drawText(c, b.em, area.left, y + 23f, 23f, BTheme.ACCENT_DEEP, BTheme.tfMonoBold)
                y += 34f
            }
            y += 12f
        }
        @Suppress("UNUSED_VARIABLE") val unused = state
    }

    private class InfoBlock(val title: String, val lines: List<String>, val em: String?)

    private data class InfoItem(val title: String, val desc: String, val em: String? = null)

    private fun wrap(text: String, maxWidth: Float, size: Float, tf: android.graphics.Typeface): List<String> {
        if (text.isEmpty()) return emptyList()
        val out = ArrayList<String>(2)
        var rest = text
        while (rest.isNotEmpty()) {
            var n = rest.length
            while (n > 1 && BTheme.measure(rest.substring(0, n), size, tf) > maxWidth) n--
            val next = rest.getOrNull(n)
            if (next != null && n > 1 && next in "。，、；：！？）》」』”’") n++
            out.add(rest.substring(0, n))
            rest = rest.substring(n)
        }
        return out
    }

    companion object {
        const val PK_HEADER = 1
        const val PK_SEG = 2
        const val PK_ACTION = 3

        private val GROUP_NUMS = arrayOf("01 /", "02 /", "03 /", "04 /", "05 /", "06 /", "07 /", "08 /", "09 /")

        private val DISPLAY_INFO = listOf(
            InfoItem("全局饱和度近似", "系统仅开放全局饱和度，写入值为上下屏饱和度平均值。", "近似值 --%"),
            InfoItem("单屏色温", "系统未开放单屏色温写入，数值保存在本机设置，重开后保持。"),
            InfoItem("恢复默认", "上屏 6500K · 下屏 6900K · 上屏 100% · 下屏 96%，并停用全局饱和度近似。"),
        )
        private val TOOLS_INFO = listOf(
            InfoItem("顶部下拉", "随时呼出性能控制台，面板覆盖整块下屏。"),
            InfoItem("左滑 / 右滑", "控制台左滑进入全部控制标签页，右滑进入通知中心。"),
            InfoItem("底部按住 0.38s", "呼出最近任务；底部 Dock 可打开最近应用或应用抽屉。"),
        )

        fun activeSegValue(id: Int, state: SystemState): Int = when (id) {
            ConsoleLayout.SEG_SCREEN_MODE -> state.screenMode
            ConsoleLayout.SEG_PERF -> state.perfMode
            ConsoleLayout.SEG_FAN -> state.fanMode
            ConsoleLayout.SEG_REFRESH -> if (state.refreshHz >= 90) 120 else 60
            ConsoleLayout.SEG_FOCUS -> state.focusLock
            ConsoleLayout.SEG_AUDIO -> state.audioRoute
            else -> 0
        }

        fun sliderValue(id: Int, state: SystemState): Int = when (id) {
            ConsoleLayout.SL_BRIGHT_DUAL -> state.brightness
            ConsoleLayout.SL_BRIGHT_UPPER -> state.brightnessUpper
            ConsoleLayout.SL_BRIGHT_LOWER -> state.brightnessLower
            ConsoleLayout.SL_VOL_MAIN, ConsoleLayout.SL_VOL_MEDIA -> state.volume
            ConsoleLayout.SL_VOL_LOWER -> state.volumeLower
            ConsoleLayout.SL_TEMP_UPPER -> state.tempUpper
            ConsoleLayout.SL_TEMP_LOWER -> state.tempLower
            ConsoleLayout.SL_SAT_UPPER -> state.satUpper
            ConsoleLayout.SL_SAT_LOWER -> state.satLower
            else -> 0
        }

        fun sliderText(id: Int, state: SystemState): String = when (id) {
            ConsoleLayout.SL_BRIGHT_DUAL -> state.brightnessText
            ConsoleLayout.SL_BRIGHT_UPPER -> state.brightnessUpperText
            ConsoleLayout.SL_BRIGHT_LOWER -> state.brightnessLowerText
            ConsoleLayout.SL_VOL_MAIN, ConsoleLayout.SL_VOL_MEDIA -> state.volumeText
            ConsoleLayout.SL_VOL_LOWER -> state.volumeLowerText
            ConsoleLayout.SL_TEMP_UPPER -> state.tempUpperText
            ConsoleLayout.SL_TEMP_LOWER -> state.tempLowerText
            ConsoleLayout.SL_SAT_UPPER -> state.satUpperText
            ConsoleLayout.SL_SAT_LOWER -> state.satLowerText
            else -> ""
        }
    }
}
