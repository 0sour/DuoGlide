package com.sour.duoglide.overlay

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import com.sour.duoglide.core.layout.RecentsMetrics
import kotlin.math.abs

/**
 * 最近任务中心自绘（方向 B · 钛银仪表，1:1 对照 `B-Titanium.html` 的 `.recents-*`）。
 * 头部（TASK SWITCHER / 最近任务 / 应用抽屉 / 全部关闭 / ✕）+ 居中放大轮播 + 页脚 + 最近应用 Dock。
 */
class RecentsPainter {

    private val pose = RecentsMetrics.CardPose()
    private val order = IntArray(128)
    private val dist = FloatArray(128)
    private val bmpSrc = Rect()
    private val bmpDst = RectF()
    private val imgPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val clipPath = Path()

    fun draw(c: Canvas, w: Float, h: Float, ui: RecentsUiState) {
        BTheme.drawLightSurface(c, 0f, 0f, w, h)
        drawHeader(c, w, ui)

        if (!ui.loaded) {
            drawLoading(c, w, h)
        } else if (ui.cards.isEmpty()) {
            drawEmpty(c, w, h, ui)
        } else {
            drawStage(c, w, h, ui)
            drawFooter(c, w, h, ui)
        }
        drawDock(c, w, h, ui)
    }

    /* ======================= 头部 ======================= */

    private fun drawHeader(c: Canvas, w: Float, ui: RecentsUiState) {
        BTheme.drawText(c, "TASK SWITCHER", RecentsMetrics.PAD_L, RecentsMetrics.PAD_TOP + 14f, 14f, BTheme.INK_2, BTheme.tfMono, letterSpacing = 0.18f)
        BTheme.drawText(c, "最近任务", RecentsMetrics.PAD_L, RecentsMetrics.PAD_TOP + 62f, 46f, BTheme.INK, BTheme.tfSansBold)
        BTheme.drawText(c, ui.subText, RecentsMetrics.PAD_L, RecentsMetrics.PAD_TOP + 98f, 23f, BTheme.INK_2, BTheme.tfSans)

        val drawer = RecentsMetrics.headerDrawerRect(w)
        BTheme.drawButton(
            c, drawer.l, drawer.t, drawer.r, drawer.b, "应用抽屉",
            icon = Icons.GRID, iconSize = 25f, fontSize = 24f, ghost = false,
            pressed = ui.pressedHeader == 2, radius = 11f,
        )
        val ca = RecentsMetrics.closeAllRect(w)
        BTheme.drawButton(
            c, ca.l, ca.t, ca.r, ca.b, "全部关闭",
            fontSize = 24f, ghost = false, pressed = ui.pressedHeader == 1, radius = 12f,
        )
        val cb = RecentsMetrics.headerCloseRect(w)
        BTheme.drawIconBtn(c, cb.l, cb.t, cb.r - cb.l, Icons.CLOSE, 29f, pressed = ui.pressedHeader == 0, dark = true)
        BTheme.rule(c, RecentsMetrics.PAD_L, w - RecentsMetrics.PAD_R, RecentsMetrics.HEADER_DIVIDER_Y, BTheme.LINE_STRONG, 1.5f)
    }

    private fun drawLoading(c: Canvas, w: Float, h: Float) {
        BTheme.drawText(c, "正在读取最近任务…", w / 2f, RecentsMetrics.emptyStageCy(h), 23f, BTheme.INK_3, BTheme.tfMono, Paint.Align.CENTER, 0.04f)
    }

    /* ======================= 空态 ======================= */

    private fun drawEmpty(c: Canvas, w: Float, h: Float, ui: RecentsUiState) {
        val (icx, icy) = RecentsMetrics.emptyIconCenter(w, h)
        BTheme.fillRect(c, icx - 63f + 1f, icy - 63f + 5f, icx + 63f + 1f, icy + 63f + 5f, BTheme.INK, 63f, 0.16f)
        BTheme.fillRect(c, icx - 63f, icy - 63f, icx + 63f, icy + 63f, 0xFFFCFBF8.toInt(), 63f)
        BTheme.fillRect(c, icx - 61f, icy + 23f, icx + 61f, icy + 61f, 0xFFECE9E1.toInt(), 60f, 0.7f)
        BTheme.strokeRect(c, icx - 63f, icy - 63f, icx + 63f, icy + 63f, BTheme.LINE_STRONG, 63f, 1.5f)
        Icons.draw(c, Icons.LAYERS, icx, icy, 54f, BTheme.INK)

        val cy = RecentsMetrics.emptyStageCy(h)
        BTheme.drawText(c, "没有最近任务", w / 2f, cy + 28f, 44f, BTheme.INK, BTheme.tfSansBold, Paint.Align.CENTER)
        BTheme.drawText(c, "打开应用后会出现在这里，可切换、关闭或移到另一块屏。", w / 2f, cy + 68f, 24f, BTheme.INK_2, BTheme.tfSans, Paint.Align.CENTER)

        val br = RecentsMetrics.emptyHomeRect(w, h)
        BTheme.drawButton(
            c, br.l, br.t, br.r, br.b, "回到桌面",
            icon = Icons.HOME, iconSize = 26f, fontSize = 25f, primary = true,
            pressed = ui.pressedHome, radius = 11f,
        )
    }

    /* ======================= 舞台 ======================= */

    private fun drawStage(c: Canvas, w: Float, h: Float, ui: RecentsUiState) {
        val stage = RecentsMetrics.stageRect(w, h)
        val stageCy = RecentsMetrics.emptyStageCy(h)
        c.save()
        c.clipRect(stage.l, stage.t, stage.r, stage.b)

        val count = ui.cards.size
        val limit = minOf(count, order.size)
        var n = 0
        for (i in 0 until limit) {
            RecentsMetrics.poseFor(i, ui.selPos, ui.dragPx, pose)
            if (pose.visible) {
                order[n] = i
                dist[n] = abs(pose.d)
                n++
            }
        }
        for (a in 1 until n) {
            val v = order[a]
            val dv = dist[a]
            var b = a - 1
            while (b >= 0 && dist[b] < dv) {
                order[b + 1] = order[b]
                dist[b + 1] = dist[b]
                b--
            }
            order[b + 1] = v
            dist[b + 1] = dv
        }
        for (k in 0 until n) {
            val i = order[k]
            RecentsMetrics.poseFor(i, ui.selPos, ui.dragPx, pose)
            val cx = w / 2f + pose.cx
            val cy = stageCy + pose.cy
            drawCard(c, ui.cards[i], pose, ui.sel == i, cx, cy, ui)
        }
        c.restore()
    }

    private fun drawCard(c: Canvas, card: RecentsCard, pose: RecentsMetrics.CardPose, active: Boolean, cx: Float, cy: Float, ui: RecentsUiState) {
        val a = pose.alpha.coerceIn(0f, 1f)
        if (a <= 0.005f) return
        val hw = RecentsMetrics.CARD_HALF_W
        val hh = RecentsMetrics.CARD_HALF_H
        c.save()
        c.translate(cx, cy)
        c.scale(pose.scale, pose.scale)

        // 硬边偏移阴影 8,8 + 柔和投影
        BTheme.fillRect(c, -hw + 8f, -hh + 8f, hw + 8f, hh + 8f, BTheme.INK, 14f, 0.18f * a)
        if (active) {
            BTheme.fillRect(c, -hw - 6f, -hh + 16f, hw + 6f, hh + 20f, BTheme.INK, 20f, 0.08f * a)
        }
        // 卡面
        BTheme.fillRect(c, -hw, -hh, hw, hh, BTheme.alpha(0xFFFCFBF8.toInt(), a), 14f)
        BTheme.fillRect(c, -hw + 1.5f, -hh + hh * 0.42f, hw - 1.5f, hh - 1.5f, BTheme.alpha(0xFFF0EDE6.toInt(), a), 13f, 0.75f)
        BTheme.fillRect(c, -hw + 14f, -hh + 1.8f, hw - 14f, -hh + 3.4f, BTheme.alpha(0xE6FFFFFF.toInt(), a), 1f)
        if (active) {
            BTheme.strokeRect(c, -hw, -hh, hw, hh, BTheme.alpha(BTheme.ACCENT, a), 14f, 2.4f)
            BTheme.strokeRect(c, -hw, -hh, hw, hh, BTheme.alpha(BTheme.ACCENT, a), 14f, 2.4f)
        } else {
            BTheme.strokeRect(c, -hw, -hh, hw, hh, BTheme.alpha(BTheme.LINE_STRONG, a), 14f, 1.5f)
        }

        // 截图 440×342
        drawShot(c, card, -220f, -259f, 220f, 83f, a)
        // 应用信息
        drawInfo(c, card, a)
        if (active) {
            drawActions(c, card, ui)
            drawPickFlag(c)
        }
        c.restore()
    }

    private fun drawShot(c: Canvas, card: RecentsCard, l: Float, t: Float, r: Float, b: Float, a: Float) {
        BTheme.fillRect(c, l, t, r, b, BTheme.lerp(card.tint, 0xFFFCFBF8.toInt(), 0.62f), 6f, a)
        val shot = card.shot
        if (shot != null && !shot.isRecycled) {
            clipPath.reset()
            clipPath.addRoundRect(l + 1.5f, t + 1.5f, r - 1.5f, b - 1.5f, 5f, 5f, Path.Direction.CW)
            c.save()
            c.clipPath(clipPath)
            val dw = (r - 3f) - (l + 3f)
            val dh = (b - 3f) - (t + 3f)
            val targetAspect = dw / dh
            val bw = shot.width
            val bh = shot.height
            if (bw > 0 && bh > 0) {
                val srcAspect = bw.toFloat() / bh
                if (srcAspect > targetAspect) {
                    val sw = (bh * targetAspect).toInt().coerceAtLeast(1)
                    val sx = (bw - sw) / 2
                    bmpSrc.set(sx, 0, sx + sw, bh)
                } else {
                    val sh = (bw / targetAspect).toInt().coerceAtLeast(1)
                    val sy = (bh - sh) / 2
                    bmpSrc.set(0, sy, bw, sy + sh)
                }
                bmpDst.set(l + 3f, t + 3f, r - 3f, b - 3f)
                imgPaint.alpha = (255 * a).toInt().coerceIn(0, 255)
                c.drawBitmap(shot, bmpSrc, bmpDst, imgPaint)
            }
            c.restore()
        } else {
            val cx = (l + r) / 2f
            val cy = (t + b) / 2f
            val icon = card.icon
            if (icon != null && !icon.isRecycled) {
                BTheme.fillRect(c, cx - 52f + 4f, cy - 52f + 4f, cx + 52f + 4f, cy + 52f + 4f, BTheme.INK, 14f, 0.16f * a)
                BTheme.fillRect(c, cx - 52f, cy - 52f, cx + 52f, cy + 52f, BTheme.alpha(0xFFFCFBF8.toInt(), a), 14f)
                bmpDst.set(cx - 36f, cy - 36f, cx + 36f, cy + 36f)
                imgPaint.alpha = (255 * a).toInt().coerceIn(0, 255)
                c.drawBitmap(icon, null, bmpDst, imgPaint)
            } else {
                BTheme.fillRect(c, cx - 52f, cy - 52f, cx + 52f, cy + 52f, BTheme.alpha(0xFFFCFBF8.toInt(), a), 14f, 0.9f)
                BTheme.strokeRect(c, cx - 52f, cy - 52f, cx + 52f, cy + 52f, BTheme.alpha(BTheme.LINE_STRONG, a), 14f, 1.5f)
                Icons.draw(c, Icons.GRID, cx, cy, 54f, BTheme.alpha(BTheme.INK, a))
            }
        }
        BTheme.strokeRect(c, l, t, r, b, BTheme.alpha(0xFF0A0E13.toInt(), a), 6f, 1.5f)
    }

    private fun drawInfo(c: Canvas, card: RecentsCard, a: Float) {
        // 应用图标 64
        val ix = -216f
        val iy = 90f
        BTheme.fillRect(c, ix, iy, ix + 64f, iy + 64f, BTheme.alpha(card.tint, a), 14f)
        BTheme.fillRect(c, ix + 2f, iy + 2f, ix + 62f, iy + 22f, 0x33FFFFFF, 12f, a)
        BTheme.strokeRect(c, ix, iy, ix + 64f, iy + 64f, BTheme.alpha(BTheme.LINE_STRONG, a), 14f, 1.5f)
        val icon = card.icon
        if (icon != null && !icon.isRecycled) {
            bmpDst.set(ix + 12f, iy + 12f, ix + 52f, iy + 52f)
            imgPaint.alpha = (255 * a).toInt().coerceIn(0, 255)
            c.drawBitmap(icon, null, bmpDst, imgPaint)
        } else {
            Icons.draw(c, Icons.GRID, ix + 32f, iy + 32f, 30f, BTheme.alpha(BTheme.INK, a))
        }

        // 名称 / 元信息
        BTheme.drawText(c, BTheme.ellipsize(card.displayName, 240f, 33f, BTheme.tfSansBold), -140f, 124f, 33f, BTheme.alpha(BTheme.INK, a), BTheme.tfSansBold)
        BTheme.drawText(c, card.meta, -140f, 153f, 19f, BTheme.alpha(BTheme.INK_2, a), BTheme.tfMono)

        // 屏幕徽标（右侧）
        val tw = BTheme.measure(card.screenLabel, 19f, BTheme.tfMonoBold)
        val bw = tw + 28f
        val bh = 40f
        val rcx = 220f - bw / 2f
        val rcy = 124f
        BTheme.fillRect(c, rcx - bw / 2f, rcy - bh / 2f, rcx + bw / 2f, rcy + bh / 2f, BTheme.alpha(0xFFFCFBF8.toInt(), a), 8f)
        BTheme.strokeRect(c, rcx - bw / 2f, rcy - bh / 2f, rcx + bw / 2f, rcy + bh / 2f, BTheme.alpha(BTheme.ACCENT, a), 8f, 1.5f)
        BTheme.drawText(c, card.screenLabel, rcx, rcy + 7.5f, 19f, BTheme.alpha(BTheme.ACCENT_DEEP, a), BTheme.tfMonoBold, Paint.Align.CENTER)
    }

    private fun drawActions(c: Canvas, card: RecentsCard, ui: RecentsUiState) {
        val open = RecentsMetrics.ACTION_OPEN
        BTheme.drawButton(c, open[0], open[1], open[2], open[3], "打开", fontSize = 25f, primary = true, pressed = ui.pressedAction == 0, radius = 11f)
        val move = RecentsMetrics.ACTION_MOVE
        BTheme.drawButton(c, move[0], move[1], move[2], move[3], card.moveLabel, icon = Icons.MOVE, iconSize = 21f, fontSize = 20f, pressed = ui.pressedAction == 1, radius = 11f)
        val close = RecentsMetrics.ACTION_CLOSE
        BTheme.drawButton(c, close[0], close[1], close[2], close[3], null, icon = Icons.CLOSE, iconSize = 23f, pressed = ui.pressedAction == 2, radius = 11f)
    }

    private fun drawPickFlag(c: Canvas) {
        val label = "当前选中"
        val tw = BTheme.measure(label, 14f, BTheme.tfMonoBold, 0.08f)
        val pw = tw + 16f + 7f + 8f + 16f
        val top = -RecentsMetrics.CARD_HALF_H
        val left = -pw / 2f
        // 下半圆角标签
        BTheme.fillRect(c, left, top, left + pw, top + 38f, BTheme.ACCENT, 6f)
        BTheme.fillRect(c, left, top, left + pw, top + 8f, BTheme.ACCENT, 0f)
        BTheme.fillRect(c, left + 16f, top + 15.5f, left + 23f, top + 22.5f, BTheme.ACCENT_INK, 3.5f)
        BTheme.drawText(c, label, left + 16f + 7f + 8f, top + 25f, 14f, BTheme.ACCENT_INK, BTheme.tfMonoBold, letterSpacing = 0.08f)
    }

    /* ======================= 页脚 ======================= */

    private fun drawFooter(c: Canvas, w: Float, h: Float, ui: RecentsUiState) {
        val rowTop = RecentsMetrics.footerTop(h)
        val rowCy = rowTop + RecentsMetrics.FOOTER_ROW_H / 2f
        val count = ui.cards.size

        drawNav(c, RecentsMetrics.footerPrevRect(h), flipped = false, enabled = ui.sel > 0, pressed = ui.pressedPrev)
        drawNav(c, RecentsMetrics.footerNextRect(w, h), flipped = true, enabled = ui.sel < count - 1, pressed = ui.pressedNext)

        val dots = minOf(count, 128)
        for (i in 0 until dots) {
            val dr = RecentsMetrics.dotRect(i, h)
            val cx = dr.centerX
            if (i == ui.sel) {
                BTheme.fillRect(c, cx - 14f, rowCy - 5f, cx + 14f, rowCy + 5f, BTheme.ACCENT, 3f)
            } else {
                BTheme.fillRect(c, cx - 4.5f, rowCy - 4.5f, cx + 4.5f, rowCy + 4.5f, BTheme.INK, 3f, 0.22f)
            }
        }
        BTheme.drawText(c, "左右滑动 / ← → 切换选中 · 点中间卡片打开", w - RecentsMetrics.PAD_R - RecentsMetrics.NAV_BTN - RecentsMetrics.HINT_RIGHT_MARGIN, rowCy + 7f, 19f, BTheme.INK_2, BTheme.tfMono, Paint.Align.RIGHT, 0.03f)
    }

    private fun drawNav(c: Canvas, r: RecentsMetrics.RRect, flipped: Boolean, enabled: Boolean, pressed: Boolean) {
        val size = r.r - r.l
        if (enabled) {
            BTheme.drawLightKey(c, r.l, r.t, r.r, r.b, 12f, pressed = pressed)
        } else {
            BTheme.drawLightKey(c, r.l, r.t, r.r, r.b, 12f, pressed = false, disabled = true)
        }
        val cx = r.centerX + (if (pressed) 0f else 0f)
        val cy = r.centerY + (if (pressed && enabled) 2f else 0f)
        val fg = if (enabled) BTheme.INK else BTheme.alpha(BTheme.INK, 0.28f)
        if (flipped) {
            c.save()
            c.rotate(180f, cx, cy)
            Icons.draw(c, Icons.BACK, cx, cy, 27f, fg)
            c.restore()
        } else {
            Icons.draw(c, Icons.BACK, cx, cy, 27f, fg)
        }
    }

    /* ======================= 最近应用 Dock ======================= */

    private fun drawDock(c: Canvas, w: Float, h: Float, ui: RecentsUiState) {
        if (!ui.dockShow) return
        val dock = RecentsMetrics.dockRect(w, h)
        BTheme.drawLightCard(c, dock.l, dock.t, dock.r, dock.b, 18f, border = BTheme.LINE_STRONG, bottomShadow = 3f, softShadow = true)
        // 左上橙色标线
        BTheme.fillRect(c, dock.l + 20f, dock.t - 1f, dock.l + 66f, dock.t + 2f, BTheme.ACCENT, 1.5f)

        val cy = RecentsMetrics.dockCy(h)
        BTheme.drawText(c, "RECENT APPS", dock.l + 22f, cy + 6f, 16f, BTheme.INK_2, BTheme.tfMonoBold, letterSpacing = 0.1f)

        val count = minOf(ui.dockApps.size, 9)
        for (i in 0 until count) {
            val r = RecentsMetrics.dockAppRect(i, h)
            val e = ui.dockApps[i]
            val pressed = ui.pressedDock == i
            drawDockApp(c, r, e.tint, e.icon, ui.dockRunning && ui.runningPkgs.contains(e.pkg), pressed)
        }

        if (ui.dockDrawerEntry) {
            val dr = RecentsMetrics.dockDrawerRect(w, h)
            BTheme.drawButton(
                c, dr.l, dr.t, dr.r, dr.b, "应用抽屉",
                icon = Icons.GRID, iconSize = 29f, fontSize = 26f, dark = true,
                pressed = ui.pressedDockDrawer, radius = 17f,
            )
        }
    }

    private fun drawDockApp(c: Canvas, r: RecentsMetrics.RRect, tint: Int, icon: Bitmap?, running: Boolean, pressed: Boolean) {
        val dy = if (pressed) 2f else 0f
        val l = r.l
        val t = r.t + dy
        val rr = r.r
        val b = r.b + dy
        // 底边硬阴影
        BTheme.fillRect(c, l, b, rr, b + (if (pressed) 1f else 5f), BTheme.INK, 22f, if (pressed) 0.22f else 0.24f)
        BTheme.fillRect(c, l, t, rr, b, tint, 22f)
        BTheme.fillRect(c, l + 2f, t + 2f, rr - 2f, t + 34f, 0x40FFFFFF, 19f)
        BTheme.strokeRect(c, l, t, rr, b, BTheme.LINE_STRONG, 22f, 1.5f)
        // 内嵌亮边
        BTheme.strokeRect(c, l + 4f, t + 4f, rr - 4f, b - 4f, 0x33FFFFFF, 19f, 1.5f)
        val iconInset = (r.r - r.l) * 0.21f
        if (icon != null && !icon.isRecycled) {
            bmpDst.set(l + iconInset, t + iconInset, rr - iconInset, b - iconInset)
            imgPaint.alpha = 255
            c.drawBitmap(icon, null, bmpDst, imgPaint)
        } else {
            val sz = (r.r - r.l)
            Icons.draw(c, Icons.GRID, l + sz / 2f, t + sz / 2f, sz * 0.42f, BTheme.INK)
        }
        if (running) {
            val dx = rr - 5f
            val dyy = b - 5f
            BTheme.fillRect(c, dx - 10f, dyy - 10f, dx + 10f, dyy + 10f, 0xFFF2EFE8.toInt(), 10f)
            BTheme.fillRect(c, dx - 8f, dyy - 8f, dx + 8f, dyy + 8f, BTheme.GREEN, 8f)
        }
    }
}
