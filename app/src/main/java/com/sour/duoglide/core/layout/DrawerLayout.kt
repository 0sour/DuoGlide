package com.sour.duoglide.core.layout

/**
 * 应用抽屉布局（全屏面板，1280×960，Android 16 **Material 3 Expressive**）。
 *
 * 设计真源：`原型/性能检测台/previews/drawer-light.jpg` / `drawer-keyboard.jpg` /
 * `drawer-picker.jpg`。顶栏（渐变标 + 标题 + 总数胶囊 / 大圆角搜索胶囊 / M3 Connected 排序组 /
 * 主题圆钮 / ✕）+ 筛选胶囊行 + 6 列应用卡网格 + 流式内联搜索键盘 + 长按选屏弹层。
 *
 * 纯 Kotlin（无 android.graphics 依赖），文本宽度通过 [build] 注入的 `measure` 回调测量，
 * 因此可在 JVM 单测中直接验证几何。
 */
class DrawerLayout {

    class Key(val label: String, val code: Int, val rect: BRect)

    var w = 1280f; private set
    var h = 960f; private set

    // ---- 顶栏 ----
    /** 左上 48×48 圆角 16 渐变应用标（primary → heroBg2，白色 GRID 图标）。 */
    val logo = BRect()
    var titleBaseline = 0f; private set
    /** 标题右侧「N 个应用」总数胶囊（高 36，padding 0 14）。 */
    val totalPill = BRect()
    var totalBaseline = 0f; private set

    /** 大圆角搜索胶囊（高 56）。 */
    val searchBox = BRect()
    /** 搜索框内的清除圆钮（44×44）。 */
    val searchClear = BRect()
    /** M3 Connected 排序组外框。 */
    val sortContainer = BRect()
    /** 3 段排序按钮（最近 / 名称 / 屏幕），命中测试直接用它们。 */
    val sortRects = Array(3) { BRect() }
    /** 主题切换圆钮（52×52）。命中常量见 [HIT_MOON_BTN]。 */
    val moonBtn = BRect()
    val close = BRect()

    // ---- 筛选行 ----
    val chips = Array(3) { BRect() }
    /** 右侧「N / M 个应用」计数右边界与基线。 */
    var countRightX = 0f; private set
    var countBaseline = 0f; private set
    /** 「重置记忆」胶囊（高 48）。 */
    val resetBtn = BRect()
    /** 筛选行左侧提示（沿用旧字段名，供 Painter 绘制）。 */
    var hintX = 0f; private set
    var hintBaseline = 0f; private set

    // ---- 网格 ----
    val grid = BRect()
    val gridClip = BRect()
    var cols = 6; private set
    var cellW = 0f; private set
    var cellH = CELL_H; private set
    val cellGap = CELL_GAP
    var gridTop = 0f; private set
    var maxScroll = 0f; private set
    var rows = 1; private set

    /** 网格区底部（= gridClip.bottom，保留旧字段名）。 */
    var footerTop = 0f; private set

    // ---- 空态 ----
    val emptyIcon = BRect()
    var emptyTitleBaseline = 0f; private set
    var emptyDescBaseline = 0f; private set
    val emptyReset = BRect()

    // ---- 长按选屏弹层 ----
    val pickCard = BRect()
    val pickClose = BRect()
    val pickTop = BRect()
    val pickBottom = BRect()
    var pickIcon = BRect(); private set
    /** 标题「为 {应用名} 选择启动屏」基线。 */
    var pickTitleBaseline = 0f; private set
    /** 弹层说明文字基线。 */
    var pickDescBaseline = 0f; private set
    var pickCurrentBaseline = 0f; private set

    // ---- 流式内联搜索键盘 ----
    var keyboardVisible = false; private set
    val keyboardPanel = BRect()
    var keyboardHintBaseline = 0f; private set
    val keys = ArrayList<Key>(48)

    fun build(
        w: Float,
        h: Float,
        cols: Int,
        total: Int,
        topCount: Int,
        bottomCount: Int,
        resultCount: Int,
        filter: Int,
        sort: Int,
        showFilters: Boolean,
        showCount: Boolean,
        searchFocused: Boolean,
        query: String,
        measure: (String, Float, Int) -> Float,
    ) {
        this.w = w
        this.h = h
        this.cols = cols.coerceIn(4, 6)
        keyboardVisible = searchFocused
        keys.clear()

        // ==================== 顶栏（y = 18 .. 90） ====================
        val cy = PAD_TOP + TOPBAR_H / 2f            // 54
        titleBaseline = cy + 12f                    // 34 Display 800

        // 48×48 渐变标
        logo.set(PAD_L, cy - LOGO / 2f, PAD_L + LOGO, cy + LOGO / 2f)

        // 标题 + 总数胶囊
        val titleX = logo.right + 16f
        val titleW = measure("应用抽屉", 34f, FONT_DISPLAY)
        val totalLabel = "$total 个应用"
        val totalW = measure(totalLabel, 20f, FONT_SANS_BOLD) + 28f
        totalPill.set(titleX + titleW + 16f, cy - 18f, titleX + titleW + 16f + totalW, cy + 18f)
        totalBaseline = cy + 7f

        // 右侧三个圆钮：主题 / 关闭（各 52，间距 8）
        close.set(w - PAD_R - CLOSE_BTN, cy - CLOSE_BTN / 2f, w - PAD_R, cy + CLOSE_BTN / 2f)
        val moonL = close.left - 8f - MOON_BTN
        moonBtn.set(moonL, cy - MOON_BTN / 2f, moonL + MOON_BTN, cy + MOON_BTN / 2f)

        // 排序组：3 段 M3 Connected（最近 / 名称 / 屏幕），gap 4
        val sortLabels = arrayOf("最近", "名称", "屏幕")
        val sortW = FloatArray(3)
        var sortTotal = 0f
        for (i in 0 until 3) {
            sortW[i] = measure(sortLabels[i], 20f, FONT_SANS_BOLD) + 32f
            sortTotal += sortW[i] + if (i < 2) SEG_GAP else 0f
        }
        val sortRight = moonBtn.left - 12f
        val sortTop = cy - SORT_H / 2f
        sortContainer.set(sortRight - sortTotal, sortTop, sortRight, sortTop + SORT_H)
        var sx = sortContainer.left
        for (i in 0 until 3) {
            sortRects[i].set(sx, sortTop, sx + sortW[i], sortTop + SORT_H)
            sx += sortW[i] + SEG_GAP
        }

        // 搜索胶囊（高 56）：夹在总数胶囊与排序组之间
        val searchL = totalPill.right + 24f
        val searchR = sortContainer.left - 16f
        searchBox.set(searchL, cy - SEARCH_H / 2f, searchR.coerceAtLeast(searchL + 200f), cy + SEARCH_H / 2f)
        val clear = 44f
        searchClear.set(searchBox.right - 8f - clear, cy - clear / 2f, searchBox.right - 8f, cy + clear / 2f)

        // ==================== 筛选行（y = 106 .. 158） ====================
        val chipTop = PAD_TOP + TOPBAR_H + 16f
        val labels = arrayOf("全部", "上屏", "下屏")
        val counts = intArrayOf(total, topCount, bottomCount)
        var cx = PAD_L
        for (i in 0 until 3) {
            val countStr = counts[i].toString()
            // 左内边距 18 + 勾选位 18 + 间距 8 + 文案 + 间距 10 + 计数胶囊 + 右内边距 18
            val chipW = 18f + 18f + 8f + measure(labels[i], 20f, FONT_SANS_BOLD) + 10f +
                (measure(countStr, 20f, FONT_MONO_BOLD) + 16f) + 18f
            chips[i].set(cx, chipTop, cx + chipW, chipTop + CHIP_H)
            cx += chipW + CHIP_GAP
        }

        val resetW = 18f + 20f + 8f + measure("重置记忆", 20f, FONT_SANS_BOLD) + 18f
        val resetTop = chipTop + (CHIP_H - RESET_H) / 2f
        resetBtn.set(w - PAD_R - resetW, resetTop, w - PAD_R, resetTop + RESET_H)
        countRightX = resetBtn.left - 20f
        countBaseline = chipTop + CHIP_H / 2f + 7f
        hintX = chips[2].right + 22f
        hintBaseline = countBaseline

        // ==================== 6 列网格（约 y = 180 .. 932） ====================
        gridTop = chipTop + CHIP_H + 22f
        val gridL = PAD_L
        val gridR = w - PAD_R
        val gridBottom = h - PAD_BOTTOM
        grid.set(gridL, gridTop, gridR, gridBottom)
        gridClip.set(gridL - 4f, gridTop - 10f, gridR + 4f, gridBottom)
        footerTop = gridBottom

        if (searchFocused) {
            gridClip.bottom = minOf(gridClip.bottom, KB_TOP - 20f)
            buildKeyboard()
        }

        // 网格排布
        cellW = (gridR - gridL - cellGap * (this.cols - 1)) / this.cols
        rows = if (resultCount <= 0) 0 else (resultCount + this.cols - 1) / this.cols
        val contentH = if (rows == 0) 0f else rows * cellH + (rows - 1) * cellGap
        maxScroll = (gridTop + contentH - gridClip.bottom).coerceAtLeast(0f)

        // ==================== 空态（网格可见区内垂直居中） ====================
        val ex = w / 2f
        val blockH = 384f
        val ey = gridClip.top + ((gridClip.height() - blockH) / 2f).coerceAtLeast(6f)
        emptyIcon.set(ex - 56f, ey, ex + 56f, ey + 112f)
        emptyTitleBaseline = ey + 112f + 24f + 32f
        emptyDescBaseline = emptyTitleBaseline + 40f
        emptyReset.set(ex - 170f, emptyDescBaseline + 28f, ex + 170f, emptyDescBaseline + 28f + 64f)

        // ==================== 长按选屏弹层（700×344 居中） ====================
        val cw = PICK_W
        val ch = PICK_H
        val cl = (w - cw) / 2f
        val ct = (h - ch) / 2f
        pickCard.set(cl, ct, cl + cw, ct + ch)
        pickIcon.set(cl + 30f, ct + 30f, cl + 30f + 56f, ct + 30f + 56f)
        pickClose.set(cl + cw - 30f - 48f, ct + 34f, cl + cw - 30f, ct + 34f + 48f)
        pickTitleBaseline = ct + 68f
        pickDescBaseline = ct + 102f
        val optTop = ct + 128f
        val optW = (cw - 60f - 16f) / 2f
        pickTop.set(cl + 30f, optTop, cl + 30f + optW, optTop + PICK_OPT_H)
        pickBottom.set(cl + 30f + optW + 16f, optTop, cl + cw - 30f, optTop + PICK_OPT_H)
        pickCurrentBaseline = ct + 318f
    }

    private fun buildKeyboard() {
        keyboardPanel.set(PAD_L, KB_TOP, w - PAD_R, h - 20f)
        keyboardHintBaseline = KB_TOP + 44f
        val y0 = KB_TOP + 80f
        val rows = arrayOf("QWERTYUIOP", "ASDFGHJKL", "ZXCVBNM")
        for (r in rows.indices) {
            val row = rows[r]
            val rowW = row.length * KEY_W + (row.length - 1) * KEY_GAP
            var x = (w - rowW) / 2f
            val y = y0 + r * (KEY_H + KEY_GAP)
            for (ch in row) {
                keys.add(Key(ch.toString(), ch.code, BRect(x, y, x + KEY_W, y + KEY_H)))
                x += KEY_W + KEY_GAP
            }
        }
        // 底行：清空 / 空格 / 退格 / 完成
        val by = y0 + 3 * (KEY_H + KEY_GAP)
        val defs = arrayOf("清空" to 170f, "空格" to 390f, "退格" to 170f, "完成" to 200f)
        val codes = intArrayOf(CODE_CLEAR, CODE_SPACE, CODE_BACK, CODE_DONE)
        val total = defs.sumOf { it.second.toInt() } + KEY_GAP * 3
        var x = (w - total) / 2f
        for (i in defs.indices) {
            val kw = defs[i].second
            keys.add(Key(defs[i].first, codes[i], BRect(x, by, x + kw, by + KEY_H)))
            x += kw + KEY_GAP
        }
    }

    fun cellRect(index: Int, scrollY: Float, out: BRect) {
        val col = if (cols > 0) index % cols else 0
        val row = if (cols > 0) index / cols else 0
        val l = grid.left + col * (cellW + cellGap)
        val t = gridTop + row * (cellH + cellGap) - scrollY
        out.set(l, t, l + cellW, t + cellH)
    }

    /** 命中网格下标（-1 未命中）；[hitBadge] 区分「图标主体」与「屏幕记忆胶囊」。 */
    fun hitGrid(x: Float, y: Float, scrollY: Float, count: Int, tmp: BRect): Int {
        if (!gridClip.contains(x, y)) return -1
        for (i in 0 until count) {
            cellRect(i, scrollY, tmp)
            if (!tmp.contains(x, y)) continue
            val badgeBottom = tmp.bottom - BADGE_INSET
            val badgeTop = badgeBottom - BADGE_H
            hitBadge = y >= badgeTop - 2f && y <= badgeBottom + 2f &&
                x >= tmp.left + 10f && x <= tmp.right - 10f
            return i
        }
        return -1
    }

    var hitBadge = false
        private set

    /** 键盘命中：返回 Key，未命中 null。 */
    fun hitKey(x: Float, y: Float): Key? {
        if (!keyboardVisible) return null
        for (k in keys) if (k.rect.contains(x, y)) return k
        return null
    }

    companion object {
        const val PAD_L = 36f
        const val PAD_R = 36f
        const val PAD_TOP = 18f
        const val PAD_BOTTOM = 24f

        const val TOPBAR_H = 74f
        const val LOGO = 52f
        const val LOGO_R = 18f
        const val SEARCH_H = 60f
        const val SORT_H = 56f
        const val CLOSE_BTN = 58f
        const val MOON_BTN = 58f
        const val SEG_GAP = 4f
        const val CHIP_H = 56f
        const val CHIP_GAP = 10f
        const val RESET_H = 54f

        /** 应用网格单元（白卡，圆角 26）。 */
        const val CELL_H = 240f
        const val CELL_GAP = 16f
        /** 屏幕记忆胶囊高度（触控热区）。 */
        const val BADGE_H = 44f
        const val BADGE_INSET = 14f
        const val ICON_TILE = 76f

        /** 内联搜索键盘。 */
        const val KB_TOP = 580f
        const val KEY_W = 110f
        const val KEY_H = 56f
        const val KEY_GAP = 10f

        /** 长按选屏弹层。 */
        const val PICK_W = 700f
        const val PICK_H = 344f
        const val PICK_OPT_H = 156f

        const val FONT_SANS_BOLD = 1
        const val FONT_MONO_BOLD = 4
        /** 标题 / 弹层标题使用 Display 字族（800 字重）。 */
        const val FONT_DISPLAY = 5

        const val CODE_BACK = -1
        const val CODE_CLEAR = -2
        const val CODE_SPACE = -3
        const val CODE_DONE = -4

        // 抽屉按压类型
        const val PK_NONE = 0
        const val PK_APP = 1
        const val PK_BADGE = 2
        const val PK_SEARCH = 3
        const val PK_SEARCH_CLEAR = 4
        const val PK_SORT = 5
        const val PK_FILTER = 6
        const val PK_CLOSE = 7
        const val PK_RESET = 8
        const val PK_EMPTY_RESET = 9
        const val PK_KEY = 10
        const val PK_PICK_OPTION = 11
        const val PK_PICK_CLOSE = 12

        /**
         * 主题（月/日）圆钮命中 id，供 GestureController 在 [DrawerLayout.moonBtn] 上接线；
         * 值避开 PK_* 段（0..12），绘制层只负责画，[DrawerUiState.pressedKind] 可直接回传该值。
         */
        const val HIT_MOON_BTN = 14
    }
}
