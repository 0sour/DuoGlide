package com.sour.duoglide.core.layout

import kotlin.math.roundToInt

/**
 * 全部控制页（页 1）布局度量（设计像素 1280×960，方向 B · 钛银仪表，顶栏 y 0..88 由公共顶栏负责）。
 * 页面结构：console-head（CONTROL DECK / 全部控制 + 4 标签）→ 分组内容（不滚动时铺满 body）。
 *
 * 纯 Kotlin，文字宽度由外部注入 measure，可 JVM 单测坐标与命中。
 */
class ConsoleLayout {

    class Rect {
        var l = 0f; var t = 0f; var r = 0f; var b = 0f
        val left: Float get() = l
        val top: Float get() = t
        val right: Float get() = r
        val bottom: Float get() = b
        val w: Float get() = r - l
        val h: Float get() = b - t
        fun centerX(): Float = (l + r) / 2f
        fun centerY(): Float = (t + b) / 2f
        fun set(l: Float, t: Float, r: Float, b: Float) { this.l = l; this.t = t; this.r = r; this.b = b }
        fun contains(x: Float, y: Float): Boolean = x >= l && x <= r && y >= t && y <= b
    }

    class SegButton(val label: String, val value: Int) {
        val rect = Rect()
    }

    class SegGroup(val row: Rect, val label: String, val id: Int) {
        val buttons = ArrayList<SegButton>(4)
    }

    class SliderRow(
        val row: Rect,
        val id: Int,
        val label: String,
        val minV: Int,
        val maxV: Int,
        val step: Int,
    ) {
        var trackL = 0f
        var trackR = 0f
        var cy = 0f

        fun valueAt(x: Float): Int {
            val ratio = ((x - trackL) / (trackR - trackL).coerceAtLeast(1f)).coerceIn(0f, 1f)
            val raw = minV + ratio * (maxV - minV)
            return quantize(raw)
        }

        fun quantize(raw: Float): Int {
            val steps = ((raw - minV) / step).roundToInt()
            return (minV + steps * step).coerceIn(minV, maxV)
        }

        fun ratioOf(value: Int): Float =
            ((value - minV).toFloat() / (maxV - minV).coerceAtLeast(1)).coerceIn(0f, 1f)

        fun thumbX(value: Int): Float = trackL + (trackR - trackL) * ratioOf(value)
    }

    class ActionRow(
        val row: Rect,
        val id: Int,
        val label: String,
        val note: String,
        val noteKind: Int,
        val buttonLabel: String,
        val icon: Int,
    ) {
        val button = Rect()
    }

    class RowItem(val kind: Int, val index: Int, val divider: Boolean)

    class Group(val number: Int, val title: String, val kind: Int) {
        val rect = Rect()
        val items = ArrayList<RowItem>(5)
        var titleBaseline = 0f
        var contentTop = 0f
        var headAction = -1
    }

    class Hit {
        var kind = HIT_NONE
        var index = 0
        var value = 0
        fun clear() { kind = HIT_NONE; index = 0; value = 0 }
    }

    var w = 1280f; private set
    var h = 960f; private set
    var tab = 0; private set

    var bodyL = 26f; private set
    var bodyR = 1254f; private set
    var headTop = 104f; private set
    var headDividerY = 176f; private set
    var bodyTop = 191f; private set
    var bodyBottom = 940f; private set
    var contentBottom = 0f; private set
    var maxScroll = 0f; private set

    val tabs = Array(PagerRules.TAB_COUNT) { BRect() }
    val groups = ArrayList<Group>(4)
    val segs = ArrayList<SegGroup>(6)
    val sliders = ArrayList<SliderRow>(10)
    val actions = ArrayList<ActionRow>(5)

    /** 性能页内存读数面板与进度条。 */
    val memReadout = BRect()
    val memBar = BRect()
    /** 右栏信息列表（校准说明 / 手势提示）内容区域。 */
    val infoContent = BRect()

    fun build(w: Float, h: Float, tab: Int, measure: (String, Float, Int) -> Float) {
        this.w = w
        this.h = h
        this.tab = tab.coerceIn(0, PagerRules.TAB_COUNT - 1)
        bodyL = PAD_L
        bodyR = w - PAD_R
        headTop = TOPBAR_H + 14f
        headDividerY = headTop + 76f
        bodyTop = headDividerY + 14f
        bodyBottom = h - 20f

        groups.clear(); segs.clear(); sliders.clear(); actions.clear()

        // 头部 4 标签（图标 24 + 间距 9 + 文本 24 bold + 左右 22；高 64，间距 8，右对齐）
        val labels = PagerRules.TAB_LABELS
        val widths = FloatArray(PagerRules.TAB_COUNT)
        var total = 0f
        for (i in 0 until PagerRules.TAB_COUNT) {
            widths[i] = 24f + 9f + measure(labels[i], 24f, FONT_SANS_BOLD) + 44f
            total += widths[i] + if (i < PagerRules.TAB_COUNT - 1) 8f else 0f
        }
        var tx = bodyR - total
        val tabTop = headTop + 2f
        for (i in 0 until PagerRules.TAB_COUNT) {
            tabs[i].set(tx, tabTop, tx + widths[i], tabTop + 64f)
            tx += widths[i] + 8f
        }

        val innerL = bodyL + 24f
        val innerR = bodyR - 24f
        when (this.tab) {
            PagerRules.TAB_SCREEN -> buildScreen(innerL, innerR, measure)
            PagerRules.TAB_PERF -> buildPerf(innerL, innerR, measure)
            PagerRules.TAB_DISPLAY -> buildDisplay(innerL, innerR, measure)
            else -> buildTools(innerL, innerR, measure)
        }
        contentBottom = bodyBottom
        maxScroll = (contentBottom - bodyBottom).coerceAtLeast(0f)
    }

    private fun newGroup(number: Int, title: String, kind: Int, l: Float, t: Float, r: Float, b: Float, titleBaseline: Float, contentTop: Float): Group {
        val g = Group(number, title, kind)
        g.rect.set(l, t, r, b)
        g.titleBaseline = titleBaseline
        g.contentTop = contentTop
        groups.add(g)
        return g
    }

    private fun buildScreen(innerL: Float, innerR: Float, measure: (String, Float, Int) -> Float) {
        val top = bodyTop
        val g1 = newGroup(1, "双屏模式", GK_STD, bodyL, top, bodyR, top + 178f, top + 45f, top + 62f)
        addSegRow(g1, SEG_SCREEN_MODE, "显示方式", arrayOf("双屏同显", "仅上屏", "仅下屏"), intArrayOf(0, 1, 2), innerL, innerR, g1.contentTop, 104f, measure)
        val colsTop = g1.rect.b + 14f
        val colGap = 20f
        val colW = (bodyR - bodyL - colGap) / 2f
        val colsBottom = bodyBottom - 0f
        val innerTop = colsTop + 62f
        val innerBottom = colsBottom - 12f
        val rowH = (innerBottom - innerTop) / 3f

        val left = newGroup(2, "亮度", GK_STD, bodyL, colsTop, bodyL + colW, colsBottom, colsTop + 45f, innerTop)
        var y = innerTop
        for (id in intArrayOf(SL_BRIGHT_DUAL, SL_BRIGHT_UPPER, SL_BRIGHT_LOWER)) {
            addSliderRow(left, id, SLIDER_LABELS[id], 0, 100, 1, bodyL + 24f, bodyL + colW - 24f, y, rowH)
            y += rowH
        }

        val rx = bodyL + colW + colGap
        val right = newGroup(3, "音量", GK_STD, rx, colsTop, rx + colW, colsBottom, colsTop + 45f, innerTop)
        y = innerTop
        for (id in intArrayOf(SL_VOL_MAIN, SL_VOL_LOWER, SL_VOL_MEDIA)) {
            addSliderRow(right, id, SLIDER_LABELS[id], 0, 100, 1, rx + 24f, rx + colW - 24f, y, rowH)
            y += rowH
        }
    }

    private fun buildPerf(innerL: Float, innerR: Float, measure: (String, Float, Int) -> Float) {
        val top = bodyTop
        val bottom = bodyBottom
        val gap = 16f
        val leftW = (bodyR - bodyL - gap) * 1.3f / 2.3f
        val lx2 = bodyL + leftW
        val left = newGroup(4, "性能与散热", GK_STD, bodyL, top, lx2, bottom, top + 45f, top + 62f)
        val rowH = (bottom - 12f - left.contentTop) / 4f
        var y = left.contentTop
        addSegRow(left, SEG_PERF, "性能模式", arrayOf("标准", "性能", "高性能"), intArrayOf(0, 1, 2), bodyL + 24f, lx2 - 24f, y, rowH, measure); y += rowH
        addSegRow(left, SEG_FAN, "风扇", arrayOf("智能", "安静", "强冷", "关闭"), intArrayOf(4, 1, 5, 0), bodyL + 24f, lx2 - 24f, y, rowH, measure); y += rowH
        addSegRow(left, SEG_REFRESH, "刷新率", arrayOf("120 Hz", "60 Hz"), intArrayOf(120, 60), bodyL + 24f, lx2 - 24f, y, rowH, measure); y += rowH
        addSegRow(left, SEG_FOCUS, "焦点锁", arrayOf("自动", "锁上屏", "锁下屏"), intArrayOf(0, 1, 2), bodyL + 24f, lx2 - 24f, y, rowH, measure)

        val rx = lx2 + gap
        val right = newGroup(5, "内存管理", GK_MEMORY, rx, top, bodyR, bottom, top + 45f, top + 62f)
        val rInL = rx + 24f
        val rInR = bodyR - 24f
        val rowTop = bottom - 12f - 112f
        val readoutBottom = rowTop - 12f
        memReadout.set(rInL, right.contentTop, rInR, readoutBottom)
        val memCy = (right.contentTop + readoutBottom) / 2f
        memBar.set(rInL + 22f, memCy + 38f, rInR - 22f, memCy + 54f)
        val cleanRow = Rect().also { it.set(rInL, rowTop, rInR, rowTop + 112f) }
        val bw = 20f + 20f + 8f + measure("立即清理", 23f, FONT_SANS_BOLD) + 22f * 2f
        val a = ActionRow(cleanRow, ACT_CLEAN, "释放后台与缓存", "", NOTE_CLEAN, "立即清理", ICON_CHIP)
        val bh = 64f
        val bt = rowTop + (112f - bh) / 2f
        a.button.set(rInR - bw, bt, rInR, bt + bh)
        val idx = actions.size
        actions.add(a)
        right.items.add(RowItem(ROW_ACTION, idx, true))
    }

    private fun buildDisplay(innerL: Float, innerR: Float, measure: (String, Float, Int) -> Float) {
        val top = bodyTop
        val bottom = bodyBottom
        val gap = 16f
        val leftW = (bodyR - bodyL - gap) * 1.3f / 2.3f
        val lx2 = bodyL + leftW
        val left = newGroup(6, "色温与显示", GK_STD, bodyL, top, lx2, bottom, top + 45f, top + 80f)
        // 恢复默认按钮（组头右侧）
        val btnW = 22f + measure("恢复默认", 22f, FONT_SANS_BOLD) + 22f
        val reset = ActionRow(Rect().also { it.set(lx2 - 24f - btnW, top + 16f, lx2 - 24f, top + 16f + 64f) }, ACT_RESET_DISPLAY, "", "", NOTE_NONE, "恢复默认", 0)
        reset.button.set(reset.row.l, reset.row.t, reset.row.r, reset.row.b)
        val resetIdx = actions.size
        actions.add(reset)
        left.headAction = resetIdx
        left.contentTop = top + 16f + 64f + 8f
        val rowH = (bottom - 12f - left.contentTop) / 4f
        var y = left.contentTop
        addSliderRow(left, SL_TEMP_UPPER, "上屏色温", 5000, 7500, 50, lx2 * 0 + bodyL + 24f, lx2 - 24f, y, rowH); y += rowH
        addSliderRow(left, SL_TEMP_LOWER, "下屏色温", 5000, 7500, 50, bodyL + 24f, lx2 - 24f, y, rowH); y += rowH
        addSliderRow(left, SL_SAT_UPPER, "上屏饱和度", 0, 100, 1, bodyL + 24f, lx2 - 24f, y, rowH); y += rowH
        addSliderRow(left, SL_SAT_LOWER, "下屏饱和度", 0, 100, 1, bodyL + 24f, lx2 - 24f, y, rowH)

        val rx = lx2 + gap
        val right = newGroup(7, "校准说明", GK_INFO, rx, top, bodyR, bottom, top + 45f, top + 62f)
        infoContent.set(rx + 24f, right.contentTop, bodyR - 24f, bottom - 12f)
    }

    private fun buildTools(innerL: Float, innerR: Float, measure: (String, Float, Int) -> Float) {
        val top = bodyTop
        val bottom = bodyBottom
        val gap = 16f
        val leftW = (bodyR - bodyL - gap) * 1.3f / 2.3f
        val lx2 = bodyL + leftW
        val left = newGroup(8, "声音与工具", GK_STD, bodyL, top, lx2, bottom, top + 45f, top + 62f)
        val rowH = (bottom - 12f - left.contentTop) / 3f
        var y = left.contentTop
        addSegRow(left, SEG_AUDIO, "音频路由", arrayOf("自动", "扬声器", "蓝牙耳机"), intArrayOf(0, 1, 2), bodyL + 24f, lx2 - 24f, y, rowH, measure); y += rowH
        addActionRow(left, ACT_RECORD, "录屏设置", "双屏拼接 · 内录", NOTE_RECORD, "录屏", ICON_REC, bodyL + 24f, lx2 - 24f, y, rowH, measure); y += rowH
        addActionRow(left, ACT_DRAWER, "应用抽屉", "已移至最近任务底部 Dock", NOTE_STATIC, "打开最近任务", ICON_GRID, bodyL + 24f, lx2 - 24f, y, rowH, measure)

        val rx = lx2 + gap
        val right = newGroup(9, "手势提示", GK_INFO, rx, top, bodyR, bottom, top + 45f, top + 62f)
        infoContent.set(rx + 24f, right.contentTop, bodyR - 24f, bottom - 12f)
    }

    private fun addSegRow(
        g: Group,
        id: Int,
        label: String,
        labels: Array<String>,
        values: IntArray,
        innerL: Float,
        innerR: Float,
        top: Float,
        rowH: Float,
        measure: (String, Float, Int) -> Float,
    ) {
        val divider = g.items.isNotEmpty()
        val row = Rect().also { it.set(innerL, top, innerR, top + rowH) }
        val seg = SegGroup(row, label, id)
        val widths = FloatArray(labels.size)
        var total = 10f
        for (i in labels.indices) {
            widths[i] = measure(labels[i], 23f, FONT_SANS_BOLD) + 46f
            total += widths[i] + if (i < labels.size - 1) 5f else 0f
        }
        val btnH = 64f
        val by = top + (rowH - (btnH + 8f)) / 2f + 4f
        var x = innerR - total + 5f
        for (i in labels.indices) {
            val b = SegButton(labels[i], values[i])
            b.rect.set(x, by, x + widths[i], by + btnH)
            seg.buttons.add(b)
            x += widths[i] + 5f
        }
        val idx = segs.size
        segs.add(seg)
        g.items.add(RowItem(ROW_SEG, idx, divider))
    }

    private fun addSliderRow(
        g: Group,
        id: Int,
        label: String,
        minV: Int,
        maxV: Int,
        step: Int,
        innerL: Float,
        innerR: Float,
        top: Float,
        rowH: Float,
    ) {
        val divider = g.items.isNotEmpty()
        val row = Rect().also { it.set(innerL, top, innerR, top + rowH) }
        val s = SliderRow(row, id, label, minV, maxV, step)
        s.trackL = innerL + 200f
        s.trackR = innerR - 116f
        s.cy = top + rowH / 2f
        val idx = sliders.size
        sliders.add(s)
        g.items.add(RowItem(ROW_SLIDER, idx, divider))
    }

    private fun addActionRow(
        g: Group,
        id: Int,
        label: String,
        note: String,
        noteKind: Int,
        buttonLabel: String,
        icon: Int,
        innerL: Float,
        innerR: Float,
        top: Float,
        rowH: Float,
        measure: (String, Float, Int) -> Float,
    ) {
        val divider = g.items.isNotEmpty()
        val row = Rect().also { it.set(innerL, top, innerR, top + rowH) }
        val a = ActionRow(row, id, label, note, noteKind, buttonLabel, icon)
        val labelW = measure(buttonLabel, 23f, FONT_SANS_BOLD)
        val btnW = 22f + (if (icon != 0) 22f + 8f else 0f) + labelW + 22f
        val btnH = 64f
        val bt = top + (rowH - btnH) / 2f
        a.button.set(innerR - btnW, bt, innerR, bt + btnH)
        val idx = actions.size
        actions.add(a)
        g.items.add(RowItem(ROW_ACTION, idx, divider))
    }

    /* ======================= 命中测试 ======================= */

    fun hitHeader(x: Float, y: Float, hit: Hit): Boolean {
        hit.clear()
        for (i in 0 until PagerRules.TAB_COUNT) {
            if (tabs[i].contains(x, y)) { hit.kind = HIT_TAB; hit.index = i; return true }
        }
        return false
    }

    fun hitBody(x: Float, yContent: Float, hit: Hit): Boolean {
        hit.clear()
        for (a in actions) {
            if (a.button.contains(x, yContent)) { hit.kind = HIT_ACTION; hit.index = a.id; return true }
        }
        for (s in segs) {
            for (b in s.buttons) {
                if (b.rect.contains(x, yContent)) { hit.kind = HIT_SEG; hit.index = s.id; hit.value = b.value; return true }
            }
        }
        for (i in sliders.indices) {
            val s = sliders[i]
            if (s.row.contains(x, yContent)) { hit.kind = HIT_SLIDER; hit.index = i; return true }
        }
        return false
    }

    companion object {
        const val TOPBAR_H = 100f
        const val PAD_L = 26f
        const val PAD_R = 26f

        const val ROW_SEG = 0
        const val ROW_ACTION = 1
        const val ROW_SLIDER = 2

        const val GK_STD = 0
        const val GK_MEMORY = 1
        const val GK_INFO = 2

        const val FONT_SANS = 0
        const val FONT_SANS_BOLD = 1
        const val FONT_SERIF_BOLD = 2
        const val FONT_MONO = 3
        const val FONT_MONO_BOLD = 4

        const val HIT_NONE = 0
        const val HIT_BACK = 1
        const val HIT_TAB = 2
        const val HIT_CLOSE = 3
        const val HIT_SEG = 4
        const val HIT_ACTION = 5
        const val HIT_SLIDER = 6

        const val SEG_SCREEN_MODE = 0
        const val SEG_PERF = 1
        const val SEG_FAN = 2
        const val SEG_REFRESH = 3
        const val SEG_FOCUS = 4
        const val SEG_AUDIO = 5

        const val SL_BRIGHT_DUAL = 0
        const val SL_BRIGHT_UPPER = 1
        const val SL_BRIGHT_LOWER = 2
        const val SL_VOL_MAIN = 3
        const val SL_VOL_LOWER = 4
        const val SL_VOL_MEDIA = 5
        const val SL_TEMP_UPPER = 6
        const val SL_TEMP_LOWER = 7
        const val SL_SAT_UPPER = 8
        const val SL_SAT_LOWER = 9

        const val ACT_CLEAN = 0
        const val ACT_RESET_DISPLAY = 1
        const val ACT_RECORD = 2
        const val ACT_DRAWER = 3

        const val NOTE_NONE = 0
        const val NOTE_CLEAN = 1
        const val NOTE_RECORD = 2
        const val NOTE_STATIC = 3

        const val ICON_CHIP = 12
        const val ICON_REC = 7
        const val ICON_GRID = 16

        val SLIDER_LABELS = arrayOf(
            "双屏亮度", "主屏亮度", "副屏亮度", "主屏音量", "副屏音量", "媒体音量",
            "上屏色温", "下屏色温", "上屏饱和度", "下屏饱和度",
        )
    }
}
