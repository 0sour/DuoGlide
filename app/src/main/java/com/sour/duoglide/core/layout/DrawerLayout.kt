package com.sour.duoglide.core.layout


/**
 * 应用抽屉（全屏面板，1280×960，方向 B · 钛银仪表）布局与命中测试。
 * 对应 `B-Titanium.html` 的 `.drawer-panel`、长按选屏弹层 `.pick-card` 与屏幕键盘。
 */
class DrawerLayout {

    class Key(val label: String, val code: Int, val rect: BRect)

    var w = 1280f; private set
    var h = 960f; private set

    var eyebrowBaseline = 0f; private set
    var titleBaseline = 0f; private set
    var subBaseline = 0f; private set
    var dividerY = 0f; private set

    val searchBox = BRect()
    val searchClear = BRect()
    val sortContainer = BRect()
    val sortRects = Array(3) { BRect() }
    val close = BRect()

    val chips = Array(3) { BRect() }
    var countRightX = 0f; private set
    var countBaseline = 0f; private set

    val grid = BRect()
    val gridClip = BRect()
    var cols = 6; private set
    var cellW = 0f; private set
    var cellH = 210f; private set
    val cellGap = 12f
    var gridTop = 0f; private set
    var maxScroll = 0f; private set
    var rows = 1; private set

    var footerTop = 0f; private set
    val resetBtn = BRect()
    var hintX = 0f; private set
    var hintBaseline = 0f; private set

    /* 空态 */
    val emptyIcon = BRect()
    var emptyTitleBaseline = 0f; private set
    var emptyDescBaseline = 0f; private set
    val emptyReset = BRect()

    /* 长按选屏弹层 */
    val pickCard = BRect()
    val pickClose = BRect()
    val pickTop = BRect()
    val pickBottom = BRect()
    var pickIcon = BRect(); private set
    var pickCurrentBaseline = 0f; private set

    /* 自定义搜索键盘 */
    var keyboardVisible = false; private set
    val keyboardPanel = BRect()
    val keys = ArrayList<Key>(40)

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

        // 头部
        eyebrowBaseline = 24f + 14f
        titleBaseline = 24f + 64f
        subBaseline = 24f + 100f
        dividerY = 142f

        // 右侧工具：搜索 300×64 / 排序 / 关闭 64
        val closeSize = 64f
        val closeTop = 48f
        close.set(w - 30f - closeSize, closeTop, w - 30f, closeTop + closeSize)

        val sortH = 64f
        val sortLabels = arrayOf("最近", "名称", "屏幕")
        val sortW = FloatArray(3)
        var sortTotal = 10f
        for (i in 0 until 3) {
            sortW[i] = measure(sortLabels[i], 20f, FONT_SANS_BOLD) + 36f
            sortTotal += sortW[i] + if (i < 2) 4f else 0f
        }
        val sortRight = close.left - 12f
        val sortTop = closeTop
        sortContainer.set(sortRight - sortTotal, sortTop, sortRight, sortTop + sortH)
        var sx = sortContainer.left + 5f
        for (i in 0 until 3) {
            sortRects[i].set(sx, sortTop + 5f, sx + sortW[i], sortTop + 59f)
            sx += sortW[i] + 4f
        }

        val searchW = 300f
        searchBox.set(sortContainer.left - 12f - searchW, closeTop, sortContainer.left - 12f, closeTop + 64f)
        searchClear.set(searchBox.right - 10f - 44f, searchBox.top + 10f, searchBox.right - 10f, searchBox.bottom - 10f)

        // 筛选 chips
        val labels = arrayOf("全部", "上屏", "下屏")
        val counts = intArrayOf(total, topCount, bottomCount)
        var cx = 30f
        val chipTop = dividerY + 12f
        for (i in 0 until 3) {
            val countStr = counts[i].toString()
            val chipW = 20f + measure(labels[i], 23f, FONT_SANS_BOLD) + 10f + measure(countStr, 16f, FONT_MONO_BOLD) + 16f + 20f
            chips[i].set(cx, chipTop, cx + chipW, chipTop + 60f)
            cx += chipW + 10f
        }
        countRightX = w - 30f
        countBaseline = chipTop + 37f

        // 网格
        val gridL = 30f
        val gridR = w - 30f
        gridTop = dividerY + 12f + if (showFilters) 60f + 12f else 0f
        val gridBottom = h - 16f - 64f - 10f - 8f
        footerTop = h - 16f - 64f - 10f
        val hintL = 30f
        hintX = hintL + 22f + 10f
        hintBaseline = h - 16f - 32f + 6f
        val resetW = 22f + 22f + 10f + measure("重置启动屏记忆", 22f, FONT_SANS_BOLD) + 22f
        resetBtn.set(w - 30f - resetW, h - 16f - 64f, w - 30f, h - 16f)
        grid.set(gridL, gridTop, gridR, gridBottom)
        gridClip.set(gridL, gridTop - 2f, gridR, gridBottom)
        if (searchFocused) {
            val kbTop = 556f
            gridClip.bottom = minOf(gridClip.bottom, kbTop - 8f)
            buildKeyboard(kbTop, measure)
        }

        cellW = (gridR - gridL - cellGap * (this.cols - 1)) / this.cols
        rows = if (resultCount <= 0) 0 else (resultCount + this.cols - 1) / this.cols
        val contentH = if (rows == 0) 0f else rows * cellH + (rows - 1) * cellGap
        maxScroll = (gridTop + contentH - gridClip.bottom).coerceAtLeast(0f)

        // 空态：整体在可见网格区域垂直居中（键盘弹出时自动上移）
        val ex = w / 2f
        val blockH = 344f
        val ey = gridClip.top + ((gridClip.height() - blockH) / 2f).coerceAtLeast(4f)
        emptyIcon.set(ex - 68f, ey, ex + 68f, ey + 136f)
        emptyTitleBaseline = ey + 136f + 24f + 38f
        emptyDescBaseline = emptyTitleBaseline + 44f
        emptyReset.set(ex - 160f, emptyDescBaseline + 28f, ex + 160f, emptyDescBaseline + 28f + 70f)

        // 长按选屏弹层（740×332 居中）
        val cw = 740f
        val ch = 332f
        val cl = (w - cw) / 2f
        val ct = (h - ch) / 2f
        pickCard.set(cl, ct, cl + cw, ct + ch)
        pickClose.set(cl + cw - 24f - 56f, ct + 20f, cl + cw - 24f, ct + 20f + 56f)
        pickIcon.set(cl + 28f, ct + 22f, cl + 28f + 76f, ct + 22f + 76f)
        val optTop = ct + 22f + 76f + 24f + 46f
        val optW = (cw - 56f - 14f) / 2f
        pickTop.set(cl + 28f, optTop, cl + 28f + optW, optTop + 96f)
        pickBottom.set(cl + 28f + optW + 14f, optTop, cl + cw - 28f, optTop + 96f)
        pickCurrentBaseline = optTop + 96f + 14f + 23f

        // 让编译器/调用方使用参数（filter/sort/showCount/query 由 Painter 直接读取 state）
        @Suppress("UNUSED_VARIABLE") val unused = filter + sort + (if (showCount) 1 else 0)
    }

    private fun buildKeyboard(kbTop: Float, measure: (String, Float, Int) -> Float) {
        keyboardPanel.set(0f, kbTop, w, h)
        val keyH = 66f
        val gap = 10f
        val keyW = 104f
        val rowW10 = 10 * keyW + 9 * gap
        val x0 = (w - rowW10) / 2f
        val y0 = kbTop + 44f
        val rows = arrayOf("QWERTYUIOP", "ASDFGHJKL", "ZXCVBNM")
        for (r in rows.indices) {
            val row = rows[r]
            val rowW = row.length * keyW + (row.length - 1) * gap
            var x = (w - rowW) / 2f
            val y = y0 + r * (keyH + gap)
            for (ch in row) {
                keys.add(Key(ch.toString(), ch.code, BRect(x, y, x + keyW, y + keyH)))
                x += keyW + gap
            }
        }
        // 底行：清空 / 空格 / 退格 / 完成
        val by = y0 + 3 * (keyH + gap)
        val defs = arrayOf("清空" to 190f, "空格" to 410f, "退格" to 190f, "完成" to 220f)
        val codes = intArrayOf(CODE_CLEAR, CODE_SPACE, CODE_BACK, CODE_DONE)
        val total = defs.sumOf { it.second.toInt() } + gap * 3
        var x = (w - total) / 2f
        for (i in defs.indices) {
            val kw = defs[i].second
            keys.add(Key(defs[i].first, codes[i], BRect(x, by, x + kw, by + keyH)))
            x += kw + gap
        }
    }

    fun cellRect(index: Int, scrollY: Float, out: BRect) {
        val col = if (cols > 0) index % cols else 0
        val row = if (cols > 0) index / cols else 0
        val l = grid.left + col * (cellW + cellGap)
        val t = gridTop + row * (cellH + cellGap) - scrollY
        out.set(l, t, l + cellW, t + cellH)
    }

    /** 命中网格下标（-1 未命中）；返回时通过 kindOut 区分 0 未命中 / 1 图标主体 / 2 角标。 */
    fun hitGrid(x: Float, y: Float, scrollY: Float, count: Int, tmp: BRect): Int {
        if (!gridClip.contains(x, y)) return -1
        for (i in 0 until count) {
            cellRect(i, scrollY, tmp)
            if (!tmp.contains(x, y)) continue
            // 角标区域：底部 50px 居中
            val badgeH = 50f
            val badgeBottom = tmp.bottom - 10f
            val badgeTop = badgeBottom - badgeH
            if (y >= badgeTop - 2f && y <= badgeBottom + 2f && x >= tmp.left + 20f && x <= tmp.right - 20f) {
                hitBadge = true
            } else {
                hitBadge = false
            }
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
        const val FONT_SANS_BOLD = 1
        const val FONT_MONO_BOLD = 4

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
    }
}
