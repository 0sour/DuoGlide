package com.sour.duoglide.core.layout


/**
 * 录屏设置弹层布局（840px 居中，方向 B · 钛银仪表，对应 `B-Titanium.html` 的 `.sheet`）。
 * 坐标：设计像素，相对整屏（1280×960）；纯 Kotlin，文字宽度由 measure 注入。
 */
class RecordSheetLayout {

    var w = 1280f; private set
    var h = 960f; private set

    val sheet = ConsoleLayout.Rect()
    val close = ConsoleLayout.Rect()

    val targetButtons = ArrayList<ConsoleLayout.SegButton>(3)
    val fpsButtons = ArrayList<ConsoleLayout.SegButton>(2)

    val audioHit = ConsoleLayout.Rect()
    val audioSwitch = ConsoleLayout.Rect()
    val micHit = ConsoleLayout.Rect()
    val micSwitch = ConsoleLayout.Rect()

    val cancel = ConsoleLayout.Rect()
    val start = ConsoleLayout.Rect()

    var headerTitleBaseline = 0f; private set
    var headerDividerY = 0f; private set
    var rowsTop = 0f; private set
    var rowsL = 0f; private set
    var rowsR = 0f; private set

    fun build(w: Float, h: Float, measure: (String, Float, Int) -> Float) {
        this.w = w
        this.h = h
        val sw = 900f
        val sh = 676f
        val left = (w - sw) / 2f
        val top = (h - sh) / 2f
        sheet.set(left, top, left + sw, top + sh)

        val innerL = left + 36f
        val innerR = left + sw - 36f
        rowsL = innerL
        rowsR = innerR

        headerTitleBaseline = top + 26f + 36f
        headerDividerY = top + 26f + 50f + 14f
        close.set(innerR - 60f, top + 20f, innerR, top + 20f + 60f)

        rowsTop = headerDividerY + 8f
        val rowH = 114f
        val innerW = innerR - innerL

        buildSeg(targetButtons, innerL, innerR, rowsTop, rowH, arrayOf("双屏拼接", "上屏", "下屏"), intArrayOf(0, 1, 2), measure)
        buildSeg(fpsButtons, innerL, innerR, rowsTop + rowH, rowH, arrayOf("60 fps", "30 fps"), intArrayOf(60, 30), measure)

        val switchW = 112f
        val switchH = 58f
        val hitW = 146f
        val hitH = 92f
        val audioRowTop = rowsTop + rowH * 2f
        val acy = audioRowTop + rowH / 2f
        audioHit.set(innerR - hitW, acy - hitH / 2f, innerR, acy + hitH / 2f)
        audioSwitch.set(innerR - switchW - 14f, acy - switchH / 2f, innerR - 14f, acy + switchH / 2f)
        val micRowTop = rowsTop + rowH * 3f
        val mcy = micRowTop + rowH / 2f
        micHit.set(innerR - hitW, mcy - hitH / 2f, innerR, mcy + hitH / 2f)
        micSwitch.set(innerR - switchW - 14f, mcy - switchH / 2f, innerR - 14f, mcy + switchH / 2f)

        val footTop = rowsTop + rowH * 4f + 14f
        val btnW = (innerW - 12f) / 2f
        cancel.set(innerL, footTop, innerL + btnW, footTop + 72f)
        start.set(innerL + btnW + 12f, footTop, innerR, footTop + 72f)
    }

    private fun buildSeg(
        out: ArrayList<ConsoleLayout.SegButton>,
        innerL: Float,
        innerR: Float,
        rowTop: Float,
        rowH: Float,
        labels: Array<String>,
        values: IntArray,
        measure: (String, Float, Int) -> Float,
    ) {
        out.clear()
        val font = 24f
        val widths = FloatArray(labels.size)
        var total = 10f
        for (i in labels.indices) {
            widths[i] = measure(labels[i], font, ConsoleLayout.FONT_SANS_BOLD) + 48f
            total += widths[i] + if (i < labels.size - 1) 5f else 0f
        }
        val btnH = 66f
        val segH = btnH + 8f
        val by = rowTop + (rowH - segH) / 2f + 5f
        var x = innerR - total + 5f
        for (i in labels.indices) {
            val b = ConsoleLayout.SegButton(labels[i], values[i])
            b.rect.set(x, by, x + widths[i], by + btnH)
            out.add(b)
            x += widths[i] + 5f
        }
    }

    fun hit(x: Float, y: Float, hit: ConsoleLayout.Hit): Boolean {
        hit.clear()
        if (!sheet.contains(x, y)) {
            hit.kind = HIT_OUTSIDE
            return false
        }
        if (close.contains(x, y)) { hit.kind = HIT_CLOSE; return true }
        if (cancel.contains(x, y)) { hit.kind = HIT_CANCEL; return true }
        if (start.contains(x, y)) { hit.kind = HIT_START; return true }
        for (b in targetButtons) {
            if (b.rect.contains(x, y)) { hit.kind = HIT_TARGET; hit.value = b.value; return true }
        }
        for (b in fpsButtons) {
            if (b.rect.contains(x, y)) { hit.kind = HIT_FPS; hit.value = b.value; return true }
        }
        if (audioHit.contains(x, y)) { hit.kind = HIT_AUDIO; return true }
        if (micHit.contains(x, y)) { hit.kind = HIT_MIC; return true }
        hit.kind = HIT_INSIDE
        return false
    }

    companion object {
        const val HIT_OUTSIDE = 0
        const val HIT_INSIDE = 1
        const val HIT_CLOSE = 2
        const val HIT_CANCEL = 3
        const val HIT_START = 4
        const val HIT_TARGET = 5
        const val HIT_FPS = 6
        const val HIT_AUDIO = 7
        const val HIT_MIC = 8
    }
}
