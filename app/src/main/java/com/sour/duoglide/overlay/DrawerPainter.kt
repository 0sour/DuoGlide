package com.sour.duoglide.overlay

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import com.sour.duoglide.core.apps.AppEntry
import com.sour.duoglide.core.layout.BRect
import com.sour.duoglide.core.layout.DrawerLayout

/**
 * 应用抽屉自绘（全屏，方向 B · 钛银仪表，对应 `B-Titanium.html` 的 `.drawer-panel`）。
 * 包含：搜索 / 排序 / 屏幕筛选、6 列应用网格、空态、底部提示与重置、屏幕键盘、长按选屏弹层。
 */
class DrawerPainter {

    val layout = DrawerLayout()
    private var sig = ""
    private val tmp = BRect()
    private val pairs = ArrayList<Pair<String, Int>>(3)
    private val rects = ArrayList<RectF>(3)
    private val segPool = Array(3) { RectF() }
    private val container = RectF()
    private val bmpDst = RectF()
    private val imgPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

    fun ensureLayout(w: Float, h: Float, ui: DrawerUiState) {
        val s = "${w}|${h}|${ui.cols}|${ui.apps.size}|${ui.topCount}|${ui.bottomCount}|${ui.filtered.size}|${ui.filter}|${ui.sort}|${ui.showFilters}|${ui.showCount}|${ui.searchFocused}|${ui.query}"
        if (s == sig) return
        sig = s
        layout.build(
            w, h, ui.cols, ui.apps.size, ui.topCount, ui.bottomCount, ui.filtered.size,
            ui.filter, ui.sort, ui.showFilters, ui.showCount, ui.searchFocused, ui.query,
        ) { str, size, font ->
            when (font) {
                DrawerLayout.FONT_SANS_BOLD -> BTheme.measure(str, size, BTheme.tfSansBold)
                DrawerLayout.FONT_MONO_BOLD -> BTheme.measure(str, size, BTheme.tfMonoBold)
                else -> BTheme.measure(str, size, BTheme.tfSans)
            }
        }
        ui.maxScroll = layout.maxScroll
        if (ui.scrollY > ui.maxScroll) ui.scrollY = ui.maxScroll
    }

    fun draw(c: Canvas, w: Float, h: Float, ui: DrawerUiState) {
        ensureLayout(w, h, ui)
        BTheme.drawLightSurface(c, 0f, 0f, w, h)
        drawHeader(c, ui)
        drawFilters(c, ui)
        drawGrid(c, ui)
        drawFooter(c, ui)
        if (layout.keyboardVisible) drawKeyboard(c, ui)
        if (ui.pickerOpen) drawPicker(c, ui)
    }

    private fun drawHeader(c: Canvas, ui: DrawerUiState) {
        val l = 30f
        BTheme.drawText(c, "APP LIBRARY", l, layout.eyebrowBaseline, 15f, BTheme.INK_2, BTheme.tfMono, letterSpacing = 0.18f)
        BTheme.drawText(c, "应用抽屉", l, layout.titleBaseline, 46f, BTheme.INK, BTheme.tfSansBold)
        BTheme.drawText(c, ui.subText, l, layout.subBaseline, 22f, BTheme.INK_2, BTheme.tfSans)

        // 搜索框
        val sb = layout.searchBox
        BTheme.fillRect(c, sb.left, sb.top, sb.right, sb.bottom, 0xFFF1EFE8.toInt(), 12f)
        BTheme.fillRect(c, sb.left + 1.5f, sb.top + 1.5f, sb.right - 1.5f, sb.bottom - 1.5f, 0xFFF6F4EE.toInt(), 11f)
        BTheme.strokeRect(c, sb.left, sb.top, sb.right, sb.bottom, if (ui.searchFocused) BTheme.ACCENT else BTheme.LINE_STRONG, 12f, 1.5f)
        Icons.draw(c, Icons.SEARCH, sb.left + 28f, sb.centerY(), 24f, BTheme.INK_2)
        val textX = sb.left + 48f
        if (ui.query.isEmpty()) {
            BTheme.drawText(c, "搜索应用…", textX, sb.centerY() + 8.5f, 24f, BTheme.INK_3, BTheme.tfSans)
        } else {
            val shown = BTheme.ellipsize(ui.query, sb.width() - 112f, 24f, BTheme.tfSansBold)
            BTheme.drawText(c, shown, textX, sb.centerY() + 8.5f, 24f, BTheme.INK, BTheme.tfSansBold)
            if (ui.searchFocused) {
                val endX = textX + BTheme.measure(shown, 24f, BTheme.tfSansBold) + 2f
                BTheme.fillRect(c, endX, sb.top + 16f, endX + 2f, sb.bottom - 16f, BTheme.ACCENT, 1f)
            }
        }
        if (ui.query.isNotEmpty()) {
            val cl = layout.searchClear
            if (ui.pressedKind == DrawerLayout.PK_SEARCH_CLEAR) {
                BTheme.fillRect(c, cl.left, cl.top + 1f, cl.right, cl.bottom + 1f, BTheme.LINE_STRONG, 9f)
            }
            Icons.draw(c, Icons.CLOSE, cl.centerX(), cl.centerY(), 18f, BTheme.INK_2)
        }

        // 排序（最近/名称/屏幕）
        pairs.clear(); rects.clear()
        val sortLabels = arrayOf("最近", "名称", "屏幕")
        for (i in 0 until 3) {
            pairs.add(sortLabels[i] to i)
            val pr = segPool[i]
            pr.set(layout.sortRects[i].left, layout.sortRects[i].top, layout.sortRects[i].right, layout.sortRects[i].bottom)
            rects.add(pr)
        }
        container.set(layout.sortContainer.left, layout.sortContainer.top, layout.sortContainer.right, layout.sortContainer.bottom)
        var pressedSort = -1
        if (ui.pressedKind == DrawerLayout.PK_SORT) pressedSort = ui.pressedIndex
        BTheme.drawSegmented(c, pairs, rects, container, ui.sort, pressedSort, fontSize = 20f, small = true)

        // 关闭
        val close = layout.close
        BTheme.drawIconBtn(c, close.left, close.top, close.width(), Icons.CLOSE, 28f, pressed = ui.pressedKind == DrawerLayout.PK_CLOSE, dark = true)
        BTheme.rule(c, l, layout.w - 30f, layout.dividerY, BTheme.LINE_STRONG, 1.5f)
    }

    private fun drawFilters(c: Canvas, ui: DrawerUiState) {
        if (ui.showFilters) {
            val labels = arrayOf("全部", "上屏", "下屏")
            val counts = intArrayOf(ui.apps.size, ui.topCount, ui.bottomCount)
            for (i in 0 until 3) {
                val r = layout.chips[i]
                val active = ui.filter == i
                val pressed = ui.pressedKind == DrawerLayout.PK_FILTER && ui.pressedIndex == i
                val dy = if (pressed) 2f else 0f
                if (active) {
                    BTheme.drawDarkKey(c, r.left, r.top, r.right, r.bottom, 10f, primary = false, pressed = pressed)
                } else {
                    BTheme.drawLightKey(c, r.left, r.top, r.right, r.bottom, 10f, pressed = pressed, strong = true)
                }
                BTheme.drawText(c, labels[i], r.left + 20f, r.centerY() + 8.5f + dy, 23f, if (active) BTheme.IVORY else BTheme.INK_2, BTheme.tfSansBold)
                val lw = BTheme.measure(labels[i], 23f, BTheme.tfSansBold)
                val countStr = counts[i].toString()
                val emW = BTheme.measure(countStr, 16f, BTheme.tfMonoBold) + 16f
                val ex = r.left + 20f + lw + 10f
                BTheme.fillRect(c, ex, r.centerY() - 14f + dy, ex + emW, r.centerY() + 14f + dy, if (active) 0x1FFFFFFF else BTheme.SLOT, 6f)
                BTheme.drawText(c, countStr, ex + emW / 2f, r.centerY() + 6f + dy, 16f, if (active) BTheme.ACCENT_2 else BTheme.INK_2, BTheme.tfMonoBold, Paint.Align.CENTER)
            }
        }
        if (ui.showCount) {
            BTheme.drawText(c, ui.countText, layout.countRightX, layout.countBaseline, 18f, BTheme.INK_2, BTheme.tfMono, Paint.Align.RIGHT, 0.03f)
        }
    }

    private fun drawGrid(c: Canvas, ui: DrawerUiState) {
        if (!ui.loaded) {
            val cy = layout.gridClip.centerY()
            BTheme.drawText(c, "正在读取应用…", layout.w / 2f, cy, 23f, BTheme.INK_3, BTheme.tfMono, Paint.Align.CENTER, 0.04f)
            return
        }
        val count = ui.filtered.size
        if (count == 0) {
            drawEmpty(c, ui)
            return
        }
        c.save()
        c.clipRect(layout.gridClip.left - 4f, layout.gridClip.top, layout.gridClip.right + 4f, layout.gridClip.bottom)
        for (i in 0 until count) {
            layout.cellRect(i, ui.scrollY, tmp)
            if (tmp.bottom < layout.gridClip.top - 10f || tmp.top > layout.gridClip.bottom + 10f) continue
            drawCell(c, ui.filtered[i], tmp, i, ui)
        }
        c.restore()
        // 滚动条
        if (layout.maxScroll > 0.5f) {
            val h = layout.gridClip.height()
            val totalH = h + layout.maxScroll
            val thumbH = (h * h / totalH).coerceAtLeast(48f)
            val thumbY = layout.gridClip.top + (h - thumbH) * (ui.scrollY / layout.maxScroll).coerceIn(0f, 1f)
            BTheme.fillRect(c, layout.w - 16f, thumbY, layout.w - 9f, thumbY + thumbH, BTheme.INK_3, 3.5f, 0.65f)
        }
    }

    private fun drawCell(c: Canvas, e: AppEntry, cell: BRect, index: Int, ui: DrawerUiState) {
        val appPressed = ui.pressedKind == DrawerLayout.PK_APP && ui.pressedIndex == index
        val badgePressed = ui.pressedKind == DrawerLayout.PK_BADGE && ui.pressedIndex == index
        BTheme.drawLightCard(c, cell.left, cell.top, cell.right, cell.bottom, 14f, border = BTheme.LINE_STRONG, bottomShadow = 2f, softShadow = true, pressed = appPressed)
        val ox = if (appPressed) 2f else 0f
        val oy = if (appPressed) 2f else 0f

        // 图标砖 96×96
        val size = 96f
        val il = cell.centerX() - size / 2f + ox
        val it = cell.top + 8f + oy
        BTheme.fillRect(c, il, it + 3f, il + size, it + size + 3f, BTheme.INK, 19f, 0.18f)
        BTheme.fillRect(c, il, it, il + size, it + size, e.tint, 19f)
        BTheme.fillRect(c, il + 2f, it + 2f, il + size - 2f, it + 38f, 0x40FFFFFF, 17f)
        BTheme.strokeRect(c, il, it, il + size, it + size, BTheme.LINE_STRONG, 19f, 1.5f)
        BTheme.strokeRect(c, il + 4f, it + 4f, il + size - 4f, it + size - 4f, 0x38FFFFFF, 16f, 1.5f)
        if (appPressed) {
            BTheme.fillRect(c, il + 1f, it + 1f, il + size - 1f, it + size - 1f, BTheme.INK, 18f, 0.12f)
        }
        val icon: Bitmap? = e.icon
        if (icon != null && !icon.isRecycled) {
            bmpDst.set(il + 17f, it + 17f, il + size - 17f, it + size - 17f)
            imgPaint.alpha = 255
            c.drawBitmap(icon, null, bmpDst, imgPaint)
        } else {
            Icons.draw(c, Icons.GRID, il + size / 2f, it + size / 2f, 46f, BTheme.INK)
        }

        // 应用名称
        val nameBase = cell.top + 8f + size + 8f + 26f + oy
        if (ui.showNames) {
            val name = BTheme.ellipsize(e.label, cell.width() - 16f, 26f, BTheme.tfSansBold)
            BTheme.drawText(c, name, cell.centerX() + ox, nameBase, 26f, BTheme.INK, BTheme.tfSansBold, Paint.Align.CENTER)
        }

        // 启动屏角标 50px
        val bottom = 50f
        val bw = maxOf(72f, BTheme.measure(if (e.screen == 0) "上屏" else "下屏", 18f, BTheme.tfMonoBold) + 38f)
        val bl = cell.centerX() - bw / 2f + ox
        val bTop = cell.bottom - 10f - bottom + oy
        val bBot = bTop + bottom
        val bdy = if (badgePressed) 1.5f else 0f
        if (e.screen == 1) {
            BTheme.fillRect(c, bl, bBot + 1.5f, bl + bw, bBot + 3.5f, 0xFFA92D09.toInt(), 9f, 0.9f)
            BTheme.fillRect(c, bl, bTop + bdy, bl + bw, bBot + bdy, 0xFFEB4418.toInt(), 9f)
            BTheme.fillRect(c, bl + 2f, bTop + 2f + bdy, bl + bw - 2f, bTop + 20f + bdy, 0x45FF8B63, 8f)
            BTheme.strokeRect(c, bl, bTop + bdy, bl + bw, bBot + bdy, 0xFFC9380F.toInt(), 9f, 1.5f)
            BTheme.drawText(c, "下屏", cell.centerX() + ox, (bTop + bBot) / 2f + 6.5f + bdy, 18f, BTheme.ACCENT_INK, BTheme.tfMonoBold, Paint.Align.CENTER)
        } else {
            BTheme.fillRect(c, bl, bTop + bdy, bl + bw, bBot + bdy, 0xFFFCFBF8.toInt(), 9f)
            BTheme.fillRect(c, bl + 2f, bTop + 2f + bdy, bl + bw - 2f, bTop + 20f + bdy, 0xCCFFFFFF.toInt(), 8f, 0.8f)
            BTheme.strokeRect(c, bl, bTop + bdy, bl + bw, bBot + bdy, BTheme.LINE_STRONG, 9f, 1.5f)
            BTheme.drawText(c, "上屏", cell.centerX() + ox, (bTop + bBot) / 2f + 6.5f + bdy, 18f, BTheme.INK_2, BTheme.tfMonoBold, Paint.Align.CENTER)
        }
    }

    private fun drawEmpty(c: Canvas, ui: DrawerUiState) {
        val clip = layout.gridClip
        val cx = layout.w / 2f
        val cy = clip.centerY() - 68f
        BTheme.fillRect(c, cx - 68f + 1f, cy - 68f + 5f, cx + 68f + 1f, cy + 68f + 5f, BTheme.INK, 68f, 0.16f)
        BTheme.fillRect(c, cx - 68f, cy - 68f, cx + 68f, cy + 68f, 0xFFFCFBF8.toInt(), 68f)
        BTheme.fillRect(c, cx - 66f, cy + 25f, cx + 66f, cy + 66f, 0xFFECE9E1.toInt(), 64f, 0.7f)
        BTheme.strokeRect(c, cx - 68f, cy - 68f, cx + 68f, cy + 68f, BTheme.LINE_STRONG, 68f, 1.5f)
        Icons.draw(c, Icons.GRID, cx, cy, 58f, BTheme.INK)
        BTheme.drawText(c, "没有找到应用", cx, layout.emptyTitleBaseline, 42f, BTheme.INK, BTheme.tfSansBold, Paint.Align.CENTER)
        val desc = if (ui.query.isNotEmpty()) "没有匹配「${ui.query}」的应用，换个关键词试试。" else "当前筛选条件下没有应用。"
        BTheme.drawText(c, BTheme.ellipsize(desc, 880f, 23f, BTheme.tfSans), cx, layout.emptyDescBaseline, 23f, BTheme.INK_2, BTheme.tfSans, Paint.Align.CENTER)
        val b = layout.emptyReset
        BTheme.drawButton(c, b.left, b.top, b.right, b.bottom, "清除搜索与筛选", fontSize = 25f, primary = true, pressed = ui.pressedKind == DrawerLayout.PK_EMPTY_RESET, radius = 12f)
    }

    private fun drawFooter(c: Canvas, ui: DrawerUiState) {
        BTheme.rule(c, 30f, layout.w - 30f, layout.footerTop - 10f, BTheme.LINE_SOFT, 1f)
        Icons.draw(c, Icons.FOCUS, 41f, layout.hintBaseline - 6f, 21f, BTheme.ACCENT_DEEP)
        BTheme.drawText(c, "点击图标：按记忆屏幕打开 · 点击角标：切换记忆屏幕 · 长按选择屏幕", layout.hintX, layout.hintBaseline, 18f, BTheme.INK_2, BTheme.tfMono, letterSpacing = 0.01f)
        val r = layout.resetBtn
        BTheme.drawButton(c, r.left, r.top, r.right, r.bottom, "重置启动屏记忆", icon = Icons.REFRESH, iconSize = 22f, fontSize = 22f, ghost = true, pressed = ui.pressedKind == DrawerLayout.PK_RESET, radius = 11f)
    }

    private fun drawKeyboard(c: Canvas, ui: DrawerUiState) {
        val p = layout.keyboardPanel
        // 键盘面板：深色顶条 + 浅钛银键面
        BTheme.fillRect(c, p.left, p.top, p.right, p.bottom, 0xFF20201C.toInt(), 0f, 0.25f)
        BTheme.fillRect(c, p.left, p.top + 3f, p.right, p.bottom, 0xFFF0EEE8.toInt(), 0f)
        BTheme.fillRect(c, p.left, p.top + 3f, p.right, p.bottom, 0x0AFFFFFF, 0f, 0.5f)
        BTheme.rule(c, 0f, layout.w, p.top, BTheme.LINE_STRONG, 2f)
        BTheme.fillRect(c, 0f, p.top + 2f, layout.w, p.top + 3f, 0xCCFFFFFF.toInt(), 0f)
        BTheme.drawText(c, "搜索 · 支持名称 / 拼音首字母 / 包名", 30f, p.top + 28f, 17f, BTheme.INK_2, BTheme.tfMono)
        BTheme.drawText(c, "点击键盘外区域关闭", layout.w - 30f, p.top + 28f, 17f, BTheme.INK_3, BTheme.tfMono, Paint.Align.RIGHT)
        for (k in layout.keys) {
            val r = k.rect
            val special = k.code < 0
            val pressed = ui.pressedKey == k.code
            val primary = k.code == DrawerLayout.CODE_DONE
            if (primary) {
                BTheme.drawButton(c, r.left, r.top, r.right, r.bottom, k.label, fontSize = 24f, primary = true, pressed = pressed, radius = 12f)
            } else if (special) {
                BTheme.drawButton(c, r.left, r.top, r.right, r.bottom, k.label, fontSize = 23f, dark = true, pressed = pressed, radius = 12f)
            } else {
                BTheme.drawLightKey(c, r.left, r.top, r.right, r.bottom, 11f, pressed = pressed, strong = true)
                BTheme.drawText(c, k.label, r.centerX(), r.centerY() + 9f + (if (pressed) 2f else 0f), 26f, BTheme.INK, BTheme.tfSansBold, Paint.Align.CENTER)
            }
        }
    }

    private fun drawPicker(c: Canvas, ui: DrawerUiState) {
        val e = ui.pickerEntry ?: return
        BTheme.fillRect(c, 0f, 0f, layout.w, layout.h, BTheme.INK, 0f, 0.58f)
        val card = layout.pickCard
        BTheme.drawLightCard(c, card.left, card.top, card.right, card.bottom, 18f, border = BTheme.LINE_STRONG, bottomShadow = 4f, softShadow = true)
        BTheme.drawCornerScrews(c, card.left, card.top, card.right, card.bottom, 15f, dark = false, size = 16f)

        // 应用图标 76
        val ic = layout.pickIcon
        BTheme.fillRect(c, ic.left, ic.top, ic.right, ic.bottom, e.tint, 16f)
        BTheme.fillRect(c, ic.left + 2f, ic.top + 2f, ic.right - 2f, ic.top + 30f, 0x40FFFFFF, 13f)
        BTheme.strokeRect(c, ic.left, ic.top, ic.right, ic.bottom, BTheme.LINE_STRONG, 16f, 1.5f)
        val icon = e.icon
        if (icon != null && !icon.isRecycled) {
            bmpDst.set(ic.left + 14f, ic.top + 14f, ic.right - 14f, ic.bottom - 14f)
            imgPaint.alpha = 255
            c.drawBitmap(icon, null, bmpDst, imgPaint)
        } else {
            Icons.draw(c, Icons.GRID, ic.centerX(), ic.centerY(), 38f, BTheme.INK)
        }
        BTheme.drawText(c, "OPEN ON SCREEN", ic.right + 16f, ic.top + 20f, 13f, BTheme.INK_2, BTheme.tfMono, letterSpacing = 0.16f)
        BTheme.drawText(c, BTheme.ellipsize(e.label, 430f, 34f, BTheme.tfSansBold), ic.right + 16f, ic.top + 58f, 34f, BTheme.INK, BTheme.tfSansBold)
        BTheme.drawIconBtn(c, layout.pickClose.left, layout.pickClose.top, 56f, Icons.CLOSE, 26f, pressed = ui.pressedKind == DrawerLayout.PK_PICK_CLOSE, dark = true)
        BTheme.drawText(c, "选择打开屏幕并记住，下次点击应用图标将默认在这块屏幕打开。", card.left + 28f, card.top + 22f + 76f + 24f + 20f, 21f, BTheme.INK_2, BTheme.tfSans)

        drawPickOption(c, layout.pickTop, "上屏", "主屏 · 1920×1080", e.screen == 0, pressed = ui.pressedKind == DrawerLayout.PK_PICK_OPTION && ui.pressedIndex == 0)
        drawPickOption(c, layout.pickBottom, "下屏", "副屏 · 1280×960", e.screen == 1, pressed = ui.pressedKind == DrawerLayout.PK_PICK_OPTION && ui.pressedIndex == 1)
        BTheme.drawText(c, "当前记忆：${if (e.screen == 0) "上屏" else "下屏"}", card.centerX(), layout.pickCurrentBaseline, 19f, BTheme.INK_2, BTheme.tfMono, Paint.Align.CENTER)
    }

    private fun drawPickOption(c: Canvas, r: BRect, title: String, sub: String, selected: Boolean, pressed: Boolean) {
        val dy = if (pressed) 1f else 0f
        if (selected) {
            BTheme.fillRect(c, r.left, r.top + 3f, r.right, r.bottom + 3f, 0xFFC9380F.toInt(), 13f, 0.85f)
            BTheme.fillRect(c, r.left, r.top, r.right, r.bottom, 0xFFFFF4EC.toInt(), 13f)
            BTheme.strokeRect(c, r.left, r.top, r.right, r.bottom, BTheme.ACCENT, 13f, 2f)
        } else {
            BTheme.drawLightKey(c, r.left, r.top, r.right, r.bottom, 13f, pressed = pressed, strong = true)
        }
        val ix = r.left + 16f
        val iy = r.centerY() - 28f + dy
        BTheme.drawDarkKey(c, ix, iy, ix + 56f, iy + 56f, 12f, primary = false)
        Icons.draw(c, Icons.LAYERS, ix + 28f, iy + 28f, 29f, BTheme.ACCENT_2)
        BTheme.drawText(c, title, ix + 56f + 14f, r.centerY() - 3f + dy, 28f, BTheme.INK, BTheme.tfSansBold)
        BTheme.drawText(c, sub, ix + 56f + 14f, r.centerY() + 24f + dy, 17f, BTheme.INK_2, BTheme.tfMono)
        if (selected) {
            val cx = r.right - 18f - 18f
            val cy = r.centerY() + dy
            BTheme.fillRect(c, cx - 18f, cy - 18f, cx + 18f, cy + 18f, BTheme.ACCENT, 18f)
            Icons.draw(c, Icons.CHECK, cx, cy, 20f, BTheme.ACCENT_INK)
        }
    }
}
