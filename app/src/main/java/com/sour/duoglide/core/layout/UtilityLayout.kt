package com.sour.duoglide.core.layout

/**
 * 实用工具页（页 3）布局度量（设计像素 1280×960，方向 B · 钛银仪表）。
 * 对应 `原型/新方向候选/DuoGlide-实用工具.html`：
 * - 公共顶栏 y 0..100 由 TopbarLayout 负责
 * - 页面头部：UTILITY DECK / 实用工具 + 触控板 / 键盘 大标签
 * - 触控板：左侧 840px 大触控板 + 右侧 左键/右键、指针速度/自然滚动/点击反馈、手势映射
 * - 键盘：顶部 OLED 输入读数 + 清空、5 行 12 列 QWERTY 键帽、方向键与空格
 * 纯 Kotlin，可 JVM 单测坐标与命中。
 */
class UtilityLayout {

    class SegButton(val label: String, val value: Int) {
        val rect = BRect()
    }

    class Key(val id: String, val label: String, val style: Int) {
        val rect = BRect()
    }

    class Hit {
        var kind = HIT_NONE
        var index = -1
        var value = 0
        fun clear() { kind = HIT_NONE; index = -1; value = 0 }
    }

    var w = 1280f; private set
    var h = 960f; private set
    var tab = 0; private set

    var bodyL = 26f; private set
    var bodyR = 1254f; private set
    var headTop = 114f; private set
    var dividerY = 216f; private set
    var bodyTop = 230f; private set
    var hintTop = 900f; private set
    var contentBottom = 896f; private set

    var eyebrowBaseline = 128f; private set
    var titleBaseline = 174f; private set
    var subBaseline = 204f; private set

    val tabs = Array(2) { BRect() }

    /* ---------- 触控板 ---------- */
    val padCard = BRect()
    val padSurface = BRect()
    var padHeadBaseline = 0f; private set
    var padFootBaseline = 0f; private set
    val padLeft = BRect()
    val padRight = BRect()
    val optionsCard = BRect()
    val speedButtons = Array(3) { SegButton("", 0) }
    val naturalRect = BRect()
    val hapticRect = BRect()
    val gestureCard = BRect()
    val gestureRows = Array(4) { BRect() }

    /* ---------- 键盘 ---------- */
    val kbDeck = BRect()
    val kbReadout = BRect()
    val kbClear = BRect()
    val kbRows = BRect()
    val keys = ArrayList<Key>(56)

    fun build(w: Float, h: Float, tab: Int, measure: (String, Float, Int) -> Float) {
        this.w = w
        this.h = h
        this.tab = if (tab == 1) 1 else 0
        bodyL = 26f
        bodyR = w - 26f
        headTop = 114f
        eyebrowBaseline = headTop + 14f
        titleBaseline = headTop + 60f
        subBaseline = headTop + 90f
        dividerY = headTop + 102f
        bodyTop = dividerY + 14f
        hintTop = h - 60f
        contentBottom = hintTop - 4f

        // 标签按钮：右侧对齐，高 64
        val tabH = 64f
        val tabTop = headTop + 28f
        val labels = arrayOf("触控板", "键盘")
        val widths = FloatArray(2)
        var total = 0f
        for (i in 0 until 2) {
            widths[i] = 24f + 10f + measure(labels[i], 24f, FONT_SANS_BOLD) + 48f
            total += widths[i] + if (i == 0) 8f else 0f
        }
        var tx = bodyR - total
        for (i in 0 until 2) {
            tabs[i].set(tx, tabTop, tx + widths[i], tabTop + tabH)
            tx += widths[i] + 8f
        }

        padCard.set(0f, 0f, 0f, 0f)
        kbDeck.set(0f, 0f, 0f, 0f)
        keys.clear()
        if (this.tab == 0) buildPad(measure) else buildKeyboard(measure)
    }

    private fun buildPad(measure: (String, Float, Int) -> Float) {
        val top = bodyTop
        val bottom = contentBottom
        val sideGap = 14f
        val sideL = bodyL + 840f + sideGap
        val sideR = bodyR
        padCard.set(bodyL, top, bodyL + 840f, bottom)
        padHeadBaseline = top + 32f
        padSurface.set(padCard.left + 20f, top + 48f, padCard.right - 20f, bottom - 66f)
        padFootBaseline = bottom - 24f

        // 右侧：左键 / 右键
        val clickTop = top
        val clickH = 94f
        val clickGap = 12f
        val clickW = sideR - sideL - clickGap
        val unit = clickW / 2.15f
        padLeft.set(sideL, clickTop, sideL + unit * 1.15f, clickTop + clickH)
        padRight.set(padLeft.right + clickGap, clickTop, sideR, clickTop + clickH)

        // 选项卡
        val optTop = clickTop + clickH + 12f
        val optH = 246f
        optionsCard.set(sideL, optTop, sideR, optTop + optH)
        val innerL = sideL + 16f
        val innerR = sideR - 16f
        val segW = FloatArray(3)
        val segLabels = arrayOf("慢", "标准", "快")
        var segTotal = 10f
        for (i in 0 until 3) {
            segW[i] = measure(segLabels[i], 21f, FONT_SANS_BOLD) + 32f
            segTotal += segW[i] + if (i < 2) 5f else 0f
        }
        val row1Cy = optTop + 44f
        val row2Cy = optTop + 124f
        val row3Cy = optTop + 204f
        var sx = innerR - segTotal + 5f
        for (i in 0 until 3) {
            val b = speedButtons[i]
            b.rect.set(sx, row1Cy - 27f, sx + segW[i], row1Cy + 27f)
            sx += segW[i] + 5f
        }
        naturalRect.set(innerR - 132f, row2Cy - 44f, innerR, row2Cy + 44f)
        hapticRect.set(innerR - 132f, row3Cy - 44f, innerR, row3Cy + 44f)

        // 手势映射卡
        val gTop = optTop + optH + 12f
        gestureCard.set(sideL, gTop, sideR, bottom)
        val gH = bottom - gTop
        val listTop = gTop + 48f
        val rowH = (bottom - 8f - listTop) / 4f
        for (i in 0 until 4) {
            gestureRows[i].set(sideL + 16f, listTop + i * rowH, sideR - 16f, listTop + (i + 1) * rowH)
        }
    }

    private fun buildKeyboard(measure: (String, Float, Int) -> Float) {
        val top = bodyTop
        val bottom = contentBottom
        kbDeck.set(bodyL, top, bodyR, bottom)
        val padL = 18f
        val padT = 16f
        val innerL = bodyL + padL
        val innerR = bodyR - padL
        val topH = 88f
        val clearW = 118f
        kbClear.set(innerR - clearW, top + padT, innerR, top + padT + topH)
        kbReadout.set(innerL, top + padT, kbClear.left - 12f, top + padT + topH)

        val rowsTop = top + padT + topH + 14f
        val rowsBottom = bottom - padT
        kbRows.set(innerL, rowsTop, innerR, rowsBottom)
        val gap = 8f
        val rowH = (rowsBottom - rowsTop - gap * 4f) / 5f
        val innerW = innerR - innerL
        val keyW = (innerW - gap * 11f) / 12f

        // 行定义（与原型 / HTML 一致）
        val row1 = arrayOf("ESC" to "Esc", "1" to "1", "2" to "2", "3" to "3", "4" to "4", "5" to "5",
            "6" to "6", "7" to "7", "8" to "8", "9" to "9", "0" to "0", "BACK" to "⌫")
        val row2 = arrayOf("TAB" to "Tab", "Q" to "Q", "W" to "W", "E" to "E", "R" to "R", "T" to "T",
            "Y" to "Y", "U" to "U", "I" to "I", "O" to "O", "P" to "P", "\\" to "\\")
        val row3 = arrayOf("CAPS" to "Caps", "A" to "A", "S" to "S", "D" to "D", "F" to "F", "G" to "G",
            "H" to "H", "J" to "J", "K" to "K", "L" to "L", ";" to ";", "'" to "'")
        val row4 = arrayOf("SHIFT" to "Shift", "Z" to "Z", "X" to "X", "C" to "C", "V" to "V", "B" to "B",
            "N" to "N", "M" to "M", "," to ",", "." to ".", "/" to "/", "ENTER" to "回车")
        val rows = arrayOf(row1, row2, row3, row4)
        for (r in rows.indices) {
            val y = rowsTop + r * (rowH + gap)
            for (c in rows[r].indices) {
                val (id, label) = rows[r][c]
                val style = when (id) {
                    "ENTER" -> KEY_PRIMARY
                    "ESC", "BACK", "TAB", "CAPS", "SHIFT" -> KEY_DARK
                    else -> KEY_LIGHT
                }
                val k = Key(id, label, style)
                k.rect.set(innerL + c * (keyW + gap), y, innerL + c * (keyW + gap) + keyW, y + rowH)
                keys.add(k)
            }
        }
        // 底行：Ctrl / Alt / 空格 / ← ↑ ↓ →
        val y = rowsTop + 4 * (rowH + gap)
        val weights = floatArrayOf(1.28f, 1.28f, 5.04f, 1f, 1f, 1f, 1f)
        val ids = arrayOf("CTRL" to "Ctrl", "ALT" to "Alt", "SPACE" to "空格",
            "LEFT" to "←", "UP" to "↑", "DOWN" to "↓", "RIGHT" to "→")
        val unit = (innerW - gap * (weights.size - 1)) / 11.6f
        var x = innerL
        for (i in weights.indices) {
            val wKey = weights[i] * unit
            val (id, label) = ids[i]
            val style = if (id == "SPACE") KEY_LIGHT else KEY_DARK
            val k = Key(id, label, style)
            k.rect.set(x, y, x + wKey, y + rowH)
            keys.add(k)
            x += wKey + gap
        }
    }

    fun hitTab(x: Float, y: Float): Int {
        for (i in 0 until 2) if (tabs[i].contains(x, y)) return i
        return -1
    }

    /** 触控板页命中：HIT_PAD_LEFT/RIGHT/SURFACE/SPEED/NATURAL/HAPTIC。 */
    fun hitPad(x: Float, y: Float, hit: Hit): Boolean {
        hit.clear()
        if (padLeft.contains(x, y)) { hit.kind = HIT_PAD_LEFT; return true }
        if (padRight.contains(x, y)) { hit.kind = HIT_PAD_RIGHT; return true }
        if (padSurface.contains(x, y)) { hit.kind = HIT_PAD_SURFACE; return true }
        for (i in speedButtons.indices) {
            if (speedButtons[i].rect.contains(x, y)) {
                hit.kind = HIT_PAD_SPEED
                hit.value = i
                return true
            }
        }
        if (naturalRect.contains(x, y)) { hit.kind = HIT_PAD_NATURAL; return true }
        if (hapticRect.contains(x, y)) { hit.kind = HIT_PAD_HAPTIC; return true }
        return false
    }

    /** 键盘页命中：返回 key 下标（-1 无）。 */
    fun hitKey(x: Float, y: Float): Int {
        for (i in keys.indices) if (keys[i].rect.contains(x, y)) return i
        return -1
    }

    companion object {
        const val FONT_SANS_BOLD = 1

        const val KEY_LIGHT = 0
        const val KEY_DARK = 1
        const val KEY_PRIMARY = 2

        const val HIT_NONE = 0
        const val HIT_PAD_LEFT = 1
        const val HIT_PAD_RIGHT = 2
        const val HIT_PAD_SURFACE = 3
        const val HIT_PAD_SPEED = 4
        const val HIT_PAD_NATURAL = 5
        const val HIT_PAD_HAPTIC = 6
    }
}
