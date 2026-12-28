package com.sour.duoglide.overlay

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import com.sour.duoglide.core.anim.MotionMath
import com.sour.duoglide.core.apps.AppEntry
import com.sour.duoglide.core.layout.BRect
import com.sour.duoglide.core.layout.DrawerLayout
import kotlin.math.abs

/**
 * 应用抽屉自绘（Android 16 Material 3 Expressive，1:1 对照
 * `原型/性能检测台/previews/drawer-light.jpg`、`drawer-keyboard.jpg`、`drawer-picker.jpg`）。
 *
 * 顶栏（渐变标 + 标题 + 总数胶囊 / 大圆角搜索胶囊 / M3 Connected 排序组 / 主题圆钮 / ✕）+
 * M3 Filter Chip 筛选行 + 6 列白色应用卡网格（76 图标 + 屏幕记忆胶囊）+
 * 流式内联搜索键盘 + 长按选屏弹层。
 *
 * ## 零分配
 * `ensureLayout` 用数值/引用比较代替字符串签名；`draw()` 内的计数、应用名、描述文字
 * 全部走缓存槽位，只有内容真正变化时才重建一次字符串；渐变 / Path / Paint 均为字段复用。
 *
 * ## 动效（全部由 [DrawerUiState] 的浮点字段驱动，静止时零帧开销）
 * 排序 / 筛选 / 键盘 / 选屏弹层的滑动与缩放入场全部走纯数学插值（[MotionMath]），
 * `draw()` 内没有新增任何对象，也没有引入任何动画对象或定时器：字段不动，画面就完全不动。
 */
class DrawerPainter {

    val layout = DrawerLayout()

    /** 与 [RecentsPainter] 共享的 M3 绘制引擎。 */
    val m3: M3Theme = overlayM3

    private val tmp = BRect()
    private val bmpDst = RectF()
    private val imgPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val logoPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val clipPath = Path()
    private var logoGrad: LinearGradient? = null

    private var fade = 1f

    // ---- 布局签名（零分配比较） ----
    private var primed = false
    private var sw = -1f
    private var sh = -1f
    private var sCols = -1
    private var sApps = -1
    private var sTop = -1
    private var sBot = -1
    private var sFiltered = -1
    private var sFilter = -1
    private var sSort = -1
    private var sShowFilters = false
    private var sShowCount = false
    private var sFocus = false
    private var sQuery = ""

    // ---- 字符串缓存 ----
    private var totalShown = -1
    private var totalLabel = "0 个应用"
    private var chipCountShown = IntArray(3) { -1 }
    private val chipCountText = arrayOf("0", "0", "0")
    private var queryIn: String? = null
    private var queryOut = ""
    private var emptyIn: String? = null
    private var emptyOut = ""
    private var pickIn: String? = null
    private var pickOut = ""
    private val nameSrc = arrayOfNulls<String>(256)
    private val nameDst = arrayOfNulls<String>(256)
    private val charSrc = arrayOfNulls<String>(256)
    private val charDst = arrayOfNulls<String>(256)

    /** 供 `GestureSurfaceView` 同步动态主题（6 套色板 × 日夜）时调用。 */
    fun syncTheme(paletteId: String, dark: Boolean) {
        m3.apply(paletteId, dark)
        logoGrad = null
    }

    // ==================================================================
    // 布局
    // ==================================================================

    fun ensureLayout(w: Float, h: Float, ui: DrawerUiState) {
        val dirty = !primed || w != sw || h != sh || ui.cols != sCols || ui.apps.size != sApps ||
            ui.topCount != sTop || ui.bottomCount != sBot || ui.filtered.size != sFiltered ||
            ui.filter != sFilter || ui.sort != sSort || ui.showFilters != sShowFilters ||
            ui.showCount != sShowCount || ui.searchFocused != sFocus || ui.query != sQuery
        if (!dirty) return
        primed = true
        sw = w; sh = h
        sCols = ui.cols; sApps = ui.apps.size; sTop = ui.topCount; sBot = ui.bottomCount
        sFiltered = ui.filtered.size; sFilter = ui.filter; sSort = ui.sort
        sShowFilters = ui.showFilters; sShowCount = ui.showCount; sFocus = ui.searchFocused
        sQuery = ui.query

        layout.build(
            w, h, ui.cols, ui.apps.size, ui.topCount, ui.bottomCount, ui.filtered.size,
            ui.filter, ui.sort, ui.showFilters, ui.showCount, ui.searchFocused, ui.query,
        ) { str, size, font ->
            when (font) {
                DrawerLayout.FONT_DISPLAY -> m3.measureText(str, size, m3.tfDisplay)
                DrawerLayout.FONT_SANS_BOLD -> m3.measureText(str, size, m3.tfBold)
                DrawerLayout.FONT_MONO_BOLD -> m3.measureText(str, size, m3.tfMono)
                else -> m3.measureText(str, size, m3.tfSemiBold)
            }
        }
        ui.maxScroll = layout.maxScroll
        if (ui.scrollY > ui.maxScroll) ui.scrollY = ui.maxScroll
    }

    // ==================================================================
    // 入口
    // ==================================================================

    fun draw(c: Canvas, w: Float, h: Float, ui: DrawerUiState, openProgress: Float = 1f) {
        fade = (0.6f + 0.4f * openProgress.coerceIn(0f, 1f)).coerceIn(0f, 1f)
        ensureLayout(w, h, ui)
        m3.drawStageBackground(c, w, h)
        drawHeader(c, ui)
        if (ui.showFilters) drawFilterRow(c, ui)
        drawGrid(c, ui)
        // 键盘：布局可见 或 收起动画仍在进行（kbAnim > 0）时都要继续画，否则最后一帧会「瞬移消失」。
        if (layout.keyboardVisible || ui.kbAnim > 0.005f) drawKeyboard(c, ui)
        // 弹层：打开 或 关闭动画尚未收尾（pickAnim > 0）时都要继续画，遮罩才能优雅淡出
        if (ui.pickerOpen || ui.pickAnim > 0.005f) drawPicker(c, ui)
    }

    // ==================================================================
    // 工具
    // ==================================================================

    private fun al(color: Int, k: Float): Int {
        if (k >= 0.999f) return color
        return m3.withAlpha(color, (m3.alphaOf(color) * k.coerceIn(0f, 1f)).toInt())
    }

    /**
     * 按压进度 `0..1`（0 未按 / 1 按到底）。
     *
     * 命中态优先；控制器尚未接线 [DrawerUiState.pressAnim]（始终为 0）时退化为 1，
     * 保证旧版「瞬按瞬回」的反馈不丢失。
     */
    private fun pressAmount(ui: DrawerUiState, pressed: Boolean): Float {
        if (!pressed) return 0f
        val p = ui.pressAnim.coerceIn(0f, 1f)
        return if (p > 0.005f) p else 1f
    }

    /**
     * 筛选选中权重 `0..1`（1 = 完全选中）。
     *
     * 位置直接取 [DrawerUiState.filterAnim]（由控制器按 FASTER 弹簧驱动）：这里**不做**
     * 「离目标太远就跳过去」之类的兜底 —— 那会在一次正常过渡的中段把权重推到 1 再跌回来，
     * 反而闪一下。控制器未接线时表现是「胶囊不动」，属可接受的降级，不会产生错帧。
     */
    private fun filterWeight(ui: DrawerUiState, i: Int): Float {
        val pos = ui.filterAnim.coerceIn(0f, 2f)
        return MotionMath.smoothstep(SELECT_SOFT_LO, 1f, (1f - abs(pos - i)).coerceIn(0f, 1f))
    }

    /** 键盘展开系数：`kbAnim` 优先，控制器未接线时按 [DrawerUiState.searchFocused] 兜底。 */
    private fun kbProgress(ui: DrawerUiState): Float {
        val v = ui.kbAnim.coerceIn(0f, 1f)
        return if (v > 0f) v else if (ui.searchFocused) 1f else 0f
    }

    /** 选屏弹层打开系数：`pickAnim` 优先，控制器未接线时按弹层是否打开兜底。 */
    private fun pickProgress(ui: DrawerUiState): Float {
        val v = ui.pickAnim.coerceIn(0f, 1f)
        return if (v > 0f) v else if (ui.pickerEntry != null) 1f else 0f
    }

    private fun totalText(n: Int): String {
        if (n != totalShown) {
            totalShown = n
            totalLabel = "$n 个应用"
        }
        return totalLabel
    }

    private fun chipCount(i: Int, n: Int): String {
        if (chipCountShown[i] != n) {
            chipCountShown[i] = n
            chipCountText[i] = n.toString()
        }
        return chipCountText[i]
    }

    private fun fitQuery(s: String, maxW: Float): String {
        if (queryIn === s) return queryOut
        queryIn = s
        queryOut = m3.ellipsize(s, maxW, 22f, m3.tfSemiBold)
        return queryOut
    }

    private fun fitName(index: Int, s: String, maxW: Float): String {
        val k = index and 255
        if (nameSrc[k] === s) return nameDst[k] ?: s
        val out = m3.ellipsize(s, maxW, 21f, m3.tfSemiBold)
        nameSrc[k] = s
        nameDst[k] = out
        return out
    }

    /** 无真实图标时的「主题色首字」缓存（每格只切一次子串）。 */
    private fun firstChar(index: Int, s: String): String {
        val k = index and 255
        if (charSrc[k] === s) return charDst[k] ?: ""
        val out = if (s.isEmpty()) "" else s.substring(0, 1)
        charSrc[k] = s
        charDst[k] = out
        return out
    }

    private fun fitPick(s: String, maxW: Float): String {
        if (pickIn === s) return pickOut
        pickIn = s
        pickOut = m3.ellipsize(s, maxW, 28f, m3.tfDisplay)
        return pickOut
    }

    // ==================================================================
    // 顶栏
    // ==================================================================

    private fun drawHeader(c: Canvas, ui: DrawerUiState) {
        val tk = m3.tokens
        val cy = DrawerLayout.PAD_TOP + DrawerLayout.TOPBAR_H / 2f

        // 48×48 渐变标
        val lg = layout.logo
        var g = logoGrad
        if (g == null) {
            g = LinearGradient(lg.left, lg.top, lg.right, lg.bottom, tk.primary, tk.heroBg2, Shader.TileMode.CLAMP)
            logoGrad = g
        }
        logoPaint.shader = g
        logoPaint.alpha = (255f * fade).toInt().coerceIn(0, 255)
        c.drawRoundRect(lg.left, lg.top, lg.right, lg.bottom, DrawerLayout.LOGO_R, DrawerLayout.LOGO_R, logoPaint)
        logoPaint.shader = null
        Icons.draw(c, Icons.GRID, lg.centerX(), lg.centerY(), 24f, al(WHITE, fade))

        // 标题 + 总数胶囊
        m3.drawText(
            c, "应用抽屉", lg.right + 16f, layout.titleBaseline, 34f,
            al(tk.onSurface, fade), m3.tfDisplay, weight = 800, letterSpacing = -0.025f,
        )
        val tp = layout.totalPill
        m3.drawPill(c, tp.left, tp.top, tp.right, tp.bottom, al(tk.secondaryContainer, fade))
        m3.drawText(
            c, totalText(ui.apps.size), tp.centerX(), layout.totalBaseline, 20f,
            al(tk.onSecondaryContainer, fade), m3.tfSemiBold, weight = 700, align = Paint.Align.CENTER,
        )

        drawSearch(c, ui, cy)
        drawSortGroup(c, ui)

        // 主题 / 关闭圆钮
        drawCircleBtn(
            c, layout.moonBtn, if (m3.isDark) Icons.SUN else Icons.MOON, 26f,
            pressAmount(ui, ui.pressedKind == DrawerLayout.HIT_MOON_BTN),
        )
        drawCircleBtn(c, layout.close, Icons.CLOSE, 26f, pressAmount(ui, ui.pressedKind == DrawerLayout.PK_CLOSE))
    }

    /**
     * M3 Connected 排序组（最近 | 名称 | 屏幕）。
     *
     * 未选中段是白色胶囊底，`primary` 实心全胶囊按 [DrawerUiState.sortAnim] 在 `sortRects[0..2]`
     * 之间平滑滑动（宽度同步插值，跨段时是一枚会呼吸的胶囊）；选中段底托淡出避免白边漏出。
     */
    private fun drawSortGroup(c: Canvas, ui: DrawerUiState) {
        val tk = m3.tokens
        val pressedSort = if (ui.pressedKind == DrawerLayout.PK_SORT) ui.pressedIndex else -1
        val s = ui.sortAnim.coerceIn(0f, 2f)

        // 1) 三段未选中底托（外端 28 / 相邻 12），选中段按接近度淡出避免白角漏出
        for (i in 0 until 3) {
            val r = layout.sortRects[i]
            val near = (1f - abs(s - i)).coerceIn(0f, 1f)
            val selBlend = MotionMath.smoothstep(0.55f, 0.98f, near)
            val bgAlpha = (1f - selBlend).coerceIn(0f, 1f)
            if (bgAlpha <= 0.01f) continue
            val sc = MotionMath.pressScale(pressAmount(ui, pressedSort == i), PRESS_SEG)
            val save = c.save()
            if (sc < 0.999f) c.scale(sc, sc, r.centerX(), r.centerY())
            val outerR = r.height() * 0.5f
            val innerR = 12f + (outerR - 12f) * selBlend
            m3.drawRoundRectRadii(
                c, r.left, r.top, r.right, r.bottom,
                if (i == 0) outerR else innerR,
                if (i == 2) outerR else innerR,
                if (i == 2) outerR else innerR,
                if (i == 0) outerR else innerR,
                al(tk.surfaceContainer, fade * bgAlpha), 0, 0f,
            )
            c.restoreToCount(save)
        }

        // 2) 滑动 primary 全胶囊（左右边按段宽插值，跨段时宽度连续变化）
        val i0 = s.toInt().coerceIn(0, 2)
        val i1 = (i0 + 1).coerceAtMost(2)
        val f = (s - i0).coerceIn(0f, 1f)
        val a = layout.sortRects[i0]
        val b = layout.sortRects[i1]
        val pl = MotionMath.lerp(a.left, b.left, f)
        val pr = MotionMath.lerp(a.right, b.right, f)
        if (pr - pl > 0.5f) {
            m3.drawPillShadow(c, pl, a.top, pr, a.bottom, (a.bottom - a.top) * 0.5f, al(tk.primary, fade))
            m3.drawPill(c, pl, a.top, pr, a.bottom, al(tk.primary, fade))
        }

        // 3) 文案（画在胶囊之上，按接近度平滑换色）
        for (i in 0 until 3) {
            val r = layout.sortRects[i]
            val near = (1f - abs(s - i)).coerceIn(0f, 1f)
            val w = MotionMath.smoothstep(SELECT_SOFT_LO, 1f, near)
            val fg = m3.lerpColor(tk.onSurfaceVariant, tk.onPrimary, w)
            m3.drawText(
                c, SORT_LABELS[i], r.centerX(), r.centerY() + 7.2f, 20f, al(fg, fade),
                if (w > 0.5f) m3.tfBold else m3.tfSemiBold, align = Paint.Align.CENTER,
            )
        }
    }

    private fun drawSearch(c: Canvas, ui: DrawerUiState, cy: Float) {
        val tk = m3.tokens
        val sb = layout.searchBox
        val focused = ui.searchFocused
        val sr = sb.height() * 0.5f
        // 白底胶囊常驻，聚焦时描边升到 primary 2px
        m3.drawRoundRectRadii(
            c, sb.left, sb.top, sb.right, sb.bottom, sr, sr, sr, sr,
            al(tk.surfaceContainerLowest, fade),
            al(if (focused) tk.primary else tk.hairline, fade),
            if (focused) 2f else 1.5f,
        )

        Icons.draw(c, Icons.SEARCH, sb.left + 28f, cy, 22f, al(tk.onSurfaceVariant, fade))

        val textX = sb.left + 50f
        val hasQuery = ui.query.isNotEmpty()
        val clearW = if (hasQuery) 52f else 0f
        val textW = sb.width() - 62f - clearW
        if (!hasQuery) {
            m3.drawText(c, "搜索名称 / 拼音首字母…", textX, cy + 7.6f, 22f, al(tk.onSurfaceVariant, fade * 0.86f), m3.tfMedium)
        } else {
            val shown = fitQuery(ui.query, textW)
            m3.drawText(c, shown, textX, cy + 7.6f, 22f, al(tk.onSurface, fade), m3.tfSemiBold)
            if (focused) {
                val endX = textX + m3.measureText(shown, 22f, m3.tfSemiBold) + 2f
                m3.drawRoundRectRadii(c, endX, cy - 15f, endX + 2.5f, cy + 15f, 1.25f, 1.25f, 1.25f, 1.25f, al(tk.primary, fade))
            }
        }

        if (hasQuery) {
            val cl = layout.searchClear
            val pressed = ui.pressedKind == DrawerLayout.PK_SEARCH_CLEAR
            m3.drawRoundRectRadii(
                c, cl.left, cl.top, cl.right, cl.bottom, 22f, 22f, 22f, 22f,
                al(if (pressed) tk.surfaceContainerHigh else tk.surfaceContainerLow, fade),
            )
            Icons.draw(c, Icons.CLOSE, cl.centerX(), cl.centerY(), 20f, al(tk.onSurfaceVariant, fade))
        } else {
            Icons.draw(c, Icons.KEYBOARD, sb.right - 30f, cy, 22f, al(if (focused) tk.primary else tk.onSurfaceVariant, fade * 0.9f))
        }
    }

    // ==================================================================
    // 筛选行
    // ==================================================================

    private fun drawFilterRow(c: Canvas, ui: DrawerUiState) {
        val tk = m3.tokens
        val labels = FILTER_LABELS
        for (i in 0 until 3) {
            val r = layout.chips[i]
            val pressed = ui.pressedKind == DrawerLayout.PK_FILTER && ui.pressedIndex == i
            // 选中过渡权重（0..1）：底色 / 文字 / 勾选 / 计数胶囊一起平滑过渡，绝不硬切
            val w = filterWeight(ui, i)
            val bg = m3.lerpColor(tk.surfaceContainerLow, tk.primaryContainer, w)
            val fg = m3.lerpColor(tk.onSurfaceVariant, tk.onPrimaryContainer, w)
            val sc = MotionMath.pressScale(pressAmount(ui, pressed), PRESS_CHIP)
            val save = c.save()
            if (sc < 0.999f) c.scale(sc, sc, r.centerX(), r.centerY())
            m3.drawRoundRectRadii(
                c, r.left, r.top, r.right, r.bottom, 26f, 26f, 26f, 26f,
                al(bg, fade), 0, 0f,
            )
            m3.drawText(c, labels[i], r.left + 22f, r.centerY() + 7f, 20f, al(fg, fade), m3.tfBold)

            val cs = chipCount(i, when (i) { 0 -> ui.apps.size; 1 -> ui.topCount; else -> ui.bottomCount })
            val cw = m3.measureText(cs, 20f, m3.tfMono) + 16f
            val cl = r.right - 18f - cw
            m3.drawPill(
                c, cl, r.centerY() - 14f, cl + cw, r.centerY() + 14f,
                al(m3.lerpColor(tk.surfaceContainerLowest, tk.primary, w), fade),
            )
            m3.drawText(
                c, cs, cl + cw / 2f, r.centerY() + 7f, 20f,
                al(m3.lerpColor(tk.onSurfaceVariant, tk.onPrimary, w), fade),
                m3.tfMono, align = Paint.Align.CENTER,
            )
            c.restoreToCount(save)
        }

        // 右侧：操作提示 + 结果计数 + 重置记忆
        val countW = if (ui.showCount && ui.countText.isNotEmpty()) {
            m3.measureText(ui.countText, 20f, m3.tfMedium)
        } else {
            0f
        }
        val hintRight = layout.countRightX - countW - 24f
        if (hintRight - layout.hintX > 260f) {
            m3.drawTextRight(
                c, "点角标切启动屏 · 长按选屏", hintRight, layout.hintBaseline, 20f,
                al(tk.onSurfaceVariant, fade * 0.9f), m3.tfMedium,
            )
        }
        if (countW > 0f) {
            m3.drawTextRight(
                c, ui.countText, layout.countRightX, layout.countBaseline, 20f,
                al(tk.onSurfaceVariant, fade), m3.tfMedium,
            )
        }
        val rr = layout.resetBtn
        val rp = ui.pressedKind == DrawerLayout.PK_RESET
        val rcy = rr.centerY()
        val rsc = MotionMath.pressScale(pressAmount(ui, rp), PRESS_CHIP)
        val rsave = c.save()
        if (rsc < 0.999f) c.scale(rsc, rsc, rr.centerX(), rcy)
        m3.drawRoundRectRadii(
            c, rr.left, rr.top, rr.right, rr.bottom, 24f, 24f, 24f, 24f,
            al(if (rp) tk.secondaryContainer else tk.surfaceContainerHigh, fade), al(tk.hairline, fade), 1f,
        )
        val rfg = if (rp) tk.onSecondaryContainer else tk.onSurface
        Icons.draw(c, Icons.REFRESH, rr.left + 18f + 10f, rcy, 20f, al(rfg, fade))
        m3.drawText(c, "重置记忆", rr.left + 46f, rcy + 7f, 20f, al(rfg, fade), m3.tfBold)
        c.restoreToCount(rsave)
    }

    // ==================================================================
    // 6 列应用卡网格
    // ==================================================================

    private fun drawGrid(c: Canvas, ui: DrawerUiState) {
        if (!ui.loaded) {
            val tk = m3.tokens
            m3.drawTextCenter(
                c, "正在读取应用…", layout.w / 2f, layout.gridClip.centerY(), 21f,
                al(tk.onSurfaceVariant, fade), m3.tfMedium,
            )
            return
        }
        val count = ui.filtered.size
        if (count == 0) {
            drawEmpty(c, ui)
            return
        }
        c.save()
        c.clipRect(layout.gridClip.left, layout.gridClip.top, layout.gridClip.right, layout.gridClip.bottom)
        for (i in 0 until count) {
            layout.cellRect(i, ui.scrollY, tmp)
            if (tmp.bottom < layout.gridClip.top - 8f || tmp.top > layout.gridClip.bottom + 8f) continue
            drawCell(c, ui.filtered[i], tmp, i, ui)
        }
        c.restore()
        drawScrollbar(c, ui)
    }

    private fun drawScrollbar(c: Canvas, ui: DrawerUiState) {
        if (layout.maxScroll <= 0.5f) return
        val tk = m3.tokens
        val h = layout.gridClip.height()
        val totalH = h + layout.maxScroll
        val thumbH = (h * h / totalH).coerceAtLeast(56f)
        val thumbY = layout.gridClip.top + (h - thumbH) * (ui.scrollY / layout.maxScroll).coerceIn(0f, 1f)
        m3.drawPill(c, layout.w - 14f, thumbY, layout.w - 8f, thumbY + thumbH, al(tk.outlineVariant, fade))
    }

    private fun drawCell(c: Canvas, e: AppEntry, cell: BRect, index: Int, ui: DrawerUiState) {
        val tk = m3.tokens
        val appPressed = ui.pressedKind == DrawerLayout.PK_APP && ui.pressedIndex == index
        val badgePressed = ui.pressedKind == DrawerLayout.PK_BADGE && ui.pressedIndex == index
        val pressed = appPressed || badgePressed

        // 白卡整体回弹（0.95）
        val sc = MotionMath.pressScale(pressAmount(ui, pressed), PRESS_CELL)
        val save = c.save()
        if (sc < 0.999f) c.scale(sc, sc, cell.centerX(), cell.centerY())

        m3.drawTonalCard(
            c, cell.left, cell.top, cell.right, cell.bottom, 26f,
            al(tk.surfaceContainerLowest, fade), al(tk.hairline, fade), highlight = true, elevated = true,
        )

        // 图标 76×76 圆角 22：真实图标铺满，缺图标时用主题色 + 首字
        val sz = DrawerLayout.ICON_TILE
        val il = cell.centerX() - sz / 2f
        val it = cell.top + 40f
        val icon = e.icon
        if (icon != null && !icon.isRecycled) {
            clipPath.reset()
            clipPath.addRoundRect(il, it, il + sz, it + sz, 22f, 22f, Path.Direction.CW)
            val isave = c.save()
            c.clipPath(clipPath)
            bmpDst.set(il, it, il + sz, it + sz)
            imgPaint.alpha = (255 * fade).toInt().coerceIn(0, 255)
            c.drawBitmap(icon, null, bmpDst, imgPaint)
            c.restoreToCount(isave)
        } else {
            m3.drawRoundRectRadii(
                c, il, it, il + sz, it + sz, 22f, 22f, 22f, 22f, al(e.tint, fade),
            )
            m3.drawTextCenter(
                c, firstChar(index, e.label), il + sz / 2f, it + sz / 2f + 11f, 30f,
                al(WHITE, fade), m3.tfBold,
            )
        }
        // 运行中标记：图标右下 14px primary 圆点带白边
        if (ui.runningPkgs.contains(e.pkg)) {
            val dcx = il + sz - 11f
            val dcy = it + sz - 11f
            m3.drawPill(c, dcx - 9f, dcy - 9f, dcx + 9f, dcy + 9f, al(tk.surfaceContainerLowest, fade))
            m3.drawPill(c, dcx - 7f, dcy - 7f, dcx + 7f, dcy + 7f, al(tk.primary, fade))
        }

        // 应用名（居中单行省略，21 SemiBold）
        if (ui.showNames) {
            val name = fitName(index, e.label, cell.width() - 24f)
            m3.drawTextCenter(
                c, name, cell.centerX(), cell.top + 150f, 21f,
                al(tk.onSurface, fade), m3.tfSemiBold,
            )
        }

        drawScreenBadge(c, e, cell, badgePressed)
        c.restoreToCount(save)
    }

    /** 屏幕记忆胶囊（高 40，点一次切换上/下屏）。 */
    private fun drawScreenBadge(c: Canvas, e: AppEntry, cell: BRect, pressed: Boolean) {
        val tk = m3.tokens
        val top = e.screen == 0
        val lower = e.screen == 1
        val bg = when {
            top -> tk.surfaceContainer
            lower -> tk.tertiaryContainer
            else -> tk.surfaceContainerHigh
        }
        val fg = when {
            top -> tk.onSurfaceVariant
            lower -> tk.onTertiaryContainer
            else -> tk.onSurfaceVariant
        }
        val icon = when {
            top -> Icons.SCREEN_UPPER
            lower -> Icons.SCREEN_LOWER
            else -> Icons.DUAL_SCREEN
        }
        val label = when {
            top -> "上屏"
            lower -> "下屏"
            else -> "未定"
        }
        val textW = m3.measureText(label, 20f, m3.tfBold)
        val bw = (16f + 18f + 7f + textW + 16f).coerceAtLeast(100f)
        val bl = cell.centerX() - bw / 2f
        val bBot = cell.bottom - DrawerLayout.BADGE_INSET
        val bTop = bBot - DrawerLayout.BADGE_H
        val dy = if (pressed) 1.5f else 0f
        m3.drawPill(c, bl, bTop + dy, bl + bw, bBot + dy, al(bg, fade))
        val bcy = (bTop + bBot) / 2f + dy
        Icons.draw(c, icon, bl + 16f + 9f, bcy, 18f, al(fg, fade))
        m3.drawText(c, label, bl + 16f + 18f + 7f, bcy + 7.1f, 20f, al(fg, fade), m3.tfBold)
    }

    private fun drawEmpty(c: Canvas, ui: DrawerUiState) {
        val tk = m3.tokens
        val cx = layout.w / 2f
        val ic = layout.emptyIcon
        val icy = ic.centerY()

        m3.drawTonalCard(
            c, ic.left, ic.top, ic.right, ic.bottom, 34f,
            al(tk.surfaceContainer, fade), al(tk.hairline, fade), highlight = true, elevated = true,
        )
        Icons.draw(c, Icons.SEARCH, cx, icy, 48f, al(tk.primary, fade))

        m3.drawTextCenter(c, "没有找到匹配的应用", cx, layout.emptyTitleBaseline, 32f, al(tk.onSurface, fade), m3.tfDisplay, weight = 800)
        m3.drawTextCenter(c, emptyDesc(ui), cx, layout.emptyDescBaseline, 20f, al(tk.onSurfaceVariant, fade), m3.tfMedium)

        val b = layout.emptyReset
        val pressed = ui.pressedKind == DrawerLayout.PK_EMPTY_RESET
        val sc = MotionMath.pressScale(pressAmount(ui, pressed), PRESS_LG)
        val save = c.save()
        if (sc < 0.999f) c.scale(sc, sc, b.centerX(), b.centerY())
        val bg = if (pressed) tk.primaryHover else tk.primary
        m3.drawPill(c, b.left, b.top, b.right, b.bottom, al(bg, fade))
        m3.drawTextCenter(c, "清除搜索与筛选", b.centerX(), b.centerY() + 7.8f, 22f, al(tk.onPrimary, fade), m3.tfBold)
        c.restoreToCount(save)
    }

    private fun emptyDesc(ui: DrawerUiState): String {
        val key = ui.query
        if (emptyIn === key) return emptyOut
        emptyIn = key
        emptyOut = if (key.isEmpty()) "当前筛选条件下没有应用，试试切换上屏 / 下屏。" else "没有匹配「$key」的应用，换个关键词或拼音首字母试试。"
        return emptyOut
    }

    // ==================================================================
    // 流式内联搜索键盘
    // ==================================================================

    private fun drawKeyboard(c: Canvas, ui: DrawerUiState) {
        val kAmt = kbProgress(ui)
        if (kAmt <= 0.005f) return
        val tk = m3.tokens
        val p = layout.keyboardPanel

        // 收起时（searchFocused 已为 false）布局里的键阵已被回收，此时让整块面板随进度同步淡出，
        // 避免「空键盘盘面滑下去」的突兀感；展开时键阵已在布局中，保持满不透明。
        val prevFade = fade
        if (!ui.searchFocused) fade = prevFade * MotionMath.smoothstep(0f, 1f, kAmt)

        // 底部滑入：整块面板从屏幕下方 24px 之外优雅推入（cubicOut，收尾极稳，不拖沓）
        val panelSave = c.save()
        val dy = (1f - MotionMath.cubicOut(kAmt)) * (layout.h - p.top + KB_OVERHANG)
        if (dy > 0.05f) c.translate(0f, dy)

        // surfaceContainerLow 圆角 34 面板（四周留 36 / 20 边距）
        m3.drawRoundRectRadii(
            c, p.left, p.top, p.right, p.bottom, 34f, 34f, 34f, 34f,
            al(tk.surfaceContainerLow, fade), al(tk.hairline, fade), 1f,
        )

        m3.drawText(
            c, "搜索 · 支持名称 / 拼音首字母（如 ys 原神、bl 哔哩）",
            p.left + 24f, layout.keyboardHintBaseline, 20f, al(tk.onSurfaceVariant, fade), m3.tfMedium,
        )
        m3.drawTextRight(
            c, "点空白处收起", p.right - 24f, layout.keyboardHintBaseline, 20f,
            al(tk.onSurfaceVariant, fade * 0.8f), m3.tfMedium,
        )

        for (k in layout.keys) {
            val r = k.rect
            val fn = k.code < 0
            val done = k.code == DrawerLayout.CODE_DONE
            val pressed = ui.pressedKey == k.code
            val cx = r.centerX()
            val cy = r.centerY()
            val sc = MotionMath.pressScale(pressAmount(ui, pressed), PRESS_KEY)
            val save = c.save()
            if (sc < 0.999f) c.scale(sc, sc, cx, cy)

            when {
                done -> {
                    m3.drawRoundRectRadii(
                        c, r.left, r.top, r.right, r.bottom, 16f, 16f, 16f, 16f,
                        al(if (pressed) tk.primaryHover else tk.primary, fade),
                    )
                    m3.drawTextCenter(c, "完成", cx, cy + 8f, 22f, al(tk.onPrimary, fade), m3.tfBold)
                }
                fn -> {
                    m3.drawRoundRectRadii(
                        c, r.left, r.top, r.right, r.bottom, 16f, 16f, 16f, 16f,
                        al(if (pressed) tk.primaryContainer else tk.secondaryContainer, fade),
                        al(tk.hairline, fade), 1f,
                    )
                    m3.drawTextCenter(c, k.label, cx, cy + 8f, 22f, al(tk.onSecondaryContainer, fade), m3.tfBold)
                }
                else -> {
                    m3.drawRoundRectRadii(
                        c, r.left, r.top, r.right, r.bottom, 16f, 16f, 16f, 16f,
                        al(if (pressed) tk.secondaryContainer else tk.surfaceContainerLowest, fade),
                        al(tk.hairline, fade), 1f,
                    )
                    m3.drawTextCenter(c, k.label, cx, cy + 10.5f, 30f, al(tk.onSurface, fade), m3.tfBold)
                }
            }
            c.restoreToCount(save)
        }
        c.restoreToCount(panelSave)
        fade = prevFade
    }

    // ==================================================================
    // 长按选屏弹层
    // ==================================================================

    private fun drawPicker(c: Canvas, ui: DrawerUiState) {
        val pa = pickProgress(ui)
        if (pa <= 0.004f) return

        // 遮罩随进度渐入；卡片围绕中心 0.94 → 1 缩放 + 20px 上浮，收尾（≥0.995）完全走直画快路径
        m3.drawSheetBackdrop(c, layout.w, layout.h, pa)

        val e = ui.pickerEntry ?: return
        val tk = m3.tokens
        val card = layout.pickCard

        // 内容整体比卡片晚一点到位：0.32 → 1 的柔和淡入（只影响文字/图标，卡片底色始终不透明）
        val prevFade = fade
        fade = prevFade * (PICK_CONTENT_FADE_LO + (1f - PICK_CONTENT_FADE_LO) * pa)
        if (pa >= 0.995f) {
            drawPickerCard(c, ui, e, tk, card)
        } else {
            val cx = card.centerX()
            val cy = card.centerY()
            val sc = PICK_SCALE_LO + (1f - PICK_SCALE_LO) * pa
            val save = c.save()
            c.translate(cx, cy + (1f - pa) * PICK_RISE)
            c.scale(sc, sc)
            c.translate(-cx, -cy)
            drawPickerCard(c, ui, e, tk, card)
            c.restoreToCount(save)
        }
        fade = prevFade
    }

    /** 弹层卡片本体（[drawPicker] 负责遮罩 / 缩放 / 淡入，本方法只管内容）。 */
    private fun drawPickerCard(
        c: Canvas,
        ui: DrawerUiState,
        e: AppEntry,
        tk: M3Tokens,
        card: BRect,
    ) {
        m3.drawSheetContainer(c, card.left, card.top, card.right, card.bottom, 38f)

        // 应用标 56×56 圆角 18
        val ic = layout.pickIcon
        clipPath.reset()
        clipPath.addRoundRect(ic.left, ic.top, ic.right, ic.bottom, 18f, 18f, Path.Direction.CW)
        val isave = c.save()
        c.clipPath(clipPath)
        val icon = e.icon
        if (icon != null && !icon.isRecycled) {
            bmpDst.set(ic.left, ic.top, ic.right, ic.bottom)
            imgPaint.alpha = (255 * fade).toInt().coerceIn(0, 255)
            c.drawBitmap(icon, null, bmpDst, imgPaint)
        } else {
            m3.drawRoundRectRadii(c, ic.left, ic.top, ic.right, ic.bottom, 18f, 18f, 18f, 18f, al(e.tint, fade))
            Icons.draw(c, Icons.GRID, ic.centerX(), ic.centerY(), 28f, al(WHITE, fade))
        }
        c.restoreToCount(isave)

        // 标题：为 {应用名} 选择启动屏（三段绘制，零字符串拼接）
        val fs = 28f
        val pre = "为 "
        val post = " 选择启动屏"
        val pw = m3.measureText(pre, fs, m3.tfDisplay)
        val sw2 = m3.measureText(post, fs, m3.tfDisplay)
        val titleX = ic.right + 16f
        val maxName = (card.right - 90f - titleX - pw - sw2).coerceAtLeast(60f)
        val name = fitPick(e.label, maxName)
        val nw = m3.measureText(name, fs, m3.tfDisplay)
        val tf = m3.tfDisplay
        m3.drawText(c, pre, titleX, layout.pickTitleBaseline, fs, al(tk.onSurface, fade), tf, weight = 800)
        m3.drawText(c, name, titleX + pw, layout.pickTitleBaseline, fs, al(tk.primary, fade), tf, weight = 800)
        m3.drawText(c, post, titleX + pw + nw, layout.pickTitleBaseline, fs, al(tk.onSurface, fade), tf, weight = 800)

        drawCircleBtn(c, layout.pickClose, Icons.CLOSE, 22f, pressAmount(ui, ui.pressedKind == DrawerLayout.PK_PICK_CLOSE))

        m3.drawText(
            c, "选定后立即生效，下次点击该应用图标将自动在所选屏幕打开。",
            card.left + 30f, layout.pickDescBaseline, 20f, al(tk.onSurfaceVariant, fade), m3.tfMedium,
        )

        drawPickOption(
            c, layout.pickTop, "在上屏打开", "1920 × 1080 · 游戏主屏", Icons.SCREEN_UPPER,
            e.screen == 0,
            pressAmount(ui, ui.pressedKind == DrawerLayout.PK_PICK_OPTION && ui.pressedIndex == 0),
        )
        drawPickOption(
            c, layout.pickBottom, "在下屏打开", "1280 × 960 · 控制副屏", Icons.SCREEN_LOWER,
            e.screen == 1,
            pressAmount(ui, ui.pressedKind == DrawerLayout.PK_PICK_OPTION && ui.pressedIndex == 1),
        )

        val cur = when (e.screen) {
            0 -> "当前记忆：上屏 · 点击卡片立即更换"
            1 -> "当前记忆：下屏 · 点击卡片立即更换"
            else -> "尚未记忆 · 点击卡片立即生效"
        }
        m3.drawTextCenter(c, cur, card.centerX(), layout.pickCurrentBaseline, 20f, al(tk.onSurfaceVariant, fade), m3.tfMedium)
    }

    private fun drawPickOption(
        c: Canvas, r: BRect, title: String, sub: String, icon: Int,
        selected: Boolean, pressAmt: Float,
    ) {
        val tk = m3.tokens
        val sc = MotionMath.pressScale(pressAmt, PRESS_OPT)
        val save = c.save()
        if (sc < 0.999f) c.scale(sc, sc, r.centerX(), r.centerY())

        val bg = if (selected) tk.primaryContainer else tk.surfaceContainerLowest
        m3.drawRoundRectRadii(
            c, r.left, r.top, r.right, r.bottom, 26f, 26f, 26f, 26f,
            al(bg, fade),
            if (selected) al(tk.primary, fade) else al(tk.hairline, fade),
            if (selected) 2f else 1f,
        )
        val fg = if (selected) tk.onPrimaryContainer else tk.onSurface
        val subFg = if (selected) tk.onPrimaryContainer else tk.onSurfaceVariant

        Icons.draw(c, icon, r.left + 38f, r.top + 40f, 36f, al(if (selected) tk.primary else tk.onSurfaceVariant, fade))
        m3.drawText(c, title, r.left + 20f, r.top + 100f, 24f, al(fg, fade), m3.tfBold)
        m3.drawText(c, sub, r.left + 20f, r.top + 132f, 20f, al(subFg, fade * 0.82f), m3.tfMedium)

        // 选择标记
        val ccx = r.right - 30f
        val ccy = r.top + 30f
        val rad = 16f
        if (selected) {
            m3.drawPill(c, ccx - rad, ccy - rad, ccx + rad, ccy + rad, al(tk.primary, fade))
            Icons.draw(c, Icons.CHECK, ccx, ccy, 20f, al(tk.onPrimary, fade))
        } else {
            m3.drawRoundRectRadii(
                c, ccx - rad, ccy - rad, ccx + rad, ccy + rad, rad, rad, rad, rad,
                0, al(tk.outlineVariant, fade), 2f,
            )
        }
        c.restoreToCount(save)
    }

    private fun drawCircleBtn(c: Canvas, rect: BRect, icon: Int, iconSize: Float, pressAmt: Float) {
        val tk = m3.tokens
        val cx = rect.centerX()
        val cy = rect.centerY()
        val rad = rect.width() / 2f
        val sc = MotionMath.pressScale(pressAmt, PRESS_CIRCLE)
        val save = c.save()
        if (sc < 0.999f) c.scale(sc, sc, cx, cy)
        val bg = if (pressAmt > 0.5f) tk.surfaceContainerHigh else tk.surfaceContainer
        m3.drawRoundRectRadii(
            c, cx - rad, cy - rad, cx + rad, cy + rad, rad, rad, rad, rad,
            al(bg, fade), al(tk.hairline, fade), 1f,
        )
        Icons.draw(c, icon, cx, cy, iconSize, al(tk.onSurfaceVariant, fade))
        c.restoreToCount(save)
    }

    private companion object {
        val SORT_LABELS = arrayOf("最近", "名称", "屏幕")
        val FILTER_LABELS = arrayOf("全部", "上屏", "下屏")
        const val WHITE = 0xFFFFFFFF.toInt()

        /* ---------- 动效常量（按压 / 弹层 / 键盘） ---------- */

        /** 按压回弹目标缩放（分段组 / 筛选胶囊 / 网格白卡 / 大按钮 / 圆钮 / 键帽 / 弹层选项卡）。 */
        const val PRESS_SEG = 0.94f
        const val PRESS_CHIP = 0.95f
        const val PRESS_CELL = 0.95f
        const val PRESS_LG = 0.96f
        const val PRESS_CIRCLE = 0.92f
        const val PRESS_KEY = 0.94f
        const val PRESS_OPT = 0.97f

        /** 选中权重平滑区间下端（越大越「脆」，避免半灰半白的中途色）。 */
        const val SELECT_SOFT_LO = 0.45f

        /** 键盘面板滑入时越过屏幕底边的余量（px），保证收起末帧完全不可见。 */
        const val KB_OVERHANG = 24f

        /** 选屏弹层：起始缩放 0.94 / 上浮 20px / 内容淡入下限 0.32。 */
        const val PICK_SCALE_LO = 0.94f
        const val PICK_RISE = 20f
        const val PICK_CONTENT_FADE_LO = 0.32f
    }
}
