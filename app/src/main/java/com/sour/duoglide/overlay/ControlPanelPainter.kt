package com.sour.duoglide.overlay

import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import com.sour.duoglide.core.layout.BRect
import com.sour.duoglide.core.layout.PanelMetrics
import com.sour.duoglide.core.media.MediaStore
import com.sour.duoglide.core.system.SystemState

/**
 * 控制台主页面自绘（方向 B · 钛银仪表，1:1 对照 `B-Titanium.html` 主页面）。
 *
 * - 左栏：HUD 系统监测（炭黑 OLED 面板）+ 双屏亮度 / 媒体音量滑杆卡
 * - 右栏：快捷控制 8 磁贴 + 性能与系统 8 磁贴 + 常显媒体控制器
 * - 页脚：实用工具（主按钮）/ 设置 / 收起
 */
class ControlPanelPainter {

    private val dashPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
        pathEffect = DashPathEffect(floatArrayOf(7f, 5f), 0f)
    }
    private val bmpSrc = Rect()
    private val bmpDst = RectF()
    private val imgPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val clipPath = android.graphics.Path()
    private val metricValues = arrayOf("", "", "", "", "", "")

    fun draw(c: Canvas, layout: PanelMetrics.Layout, ui: PanelUiState, state: SystemState, media: MediaStore?) {
        BTheme.drawLightSurface(c, 0f, 0f, layout.w, layout.h)
        drawHud(c, layout, state)
        drawFader(c, layout, ui, state)
        drawSectionHead(c, layout.rightColumnL, layout.section1Top, layout.rightColumnR, "01", "快捷控制", "QUICK CONTROL")
        drawSectionHead(c, layout.rightColumnL, layout.section2Top, layout.rightColumnR, "02", "性能与系统", "SYSTEM / PERF")
        drawTiles(c, layout, ui, state)
        drawMedia(c, layout, ui, media)
        drawFooter(c, layout, ui)
    }

    /* ======================= HUD ======================= */

    private fun drawHud(c: Canvas, layout: PanelMetrics.Layout, state: SystemState) {
        val h = layout.hud
        BTheme.drawDarkCard(c, h.left, h.top, h.right, h.bottom, 14f, glow = true)
        BTheme.drawCornerScrews(c, h.left, h.top, h.right, h.bottom, 15f, dark = true, size = 16f)

        val innerL = h.left + 24f
        val innerR = h.right - 24f
        val top = h.top + 20f

        // 顶部读数行
        BTheme.drawText(c, "SYSTEM MONITOR", innerL, top + 12f, 12.5f, 0xFF938F83.toInt(), BTheme.tfMonoBold, letterSpacing = 0.15f)
        val liveText = "LIVE"
        val liveW = BTheme.measure(liveText, 14f, BTheme.tfMono, 0.12f)
        BTheme.drawText(c, liveText, innerR, top + 12f, 14f, 0xFFFF8E69.toInt(), BTheme.tfMono, Paint.Align.RIGHT, 0.12f)
        val dotX = innerR - liveW - 11f
        BTheme.fillRect(c, dotX - 6f, top + 5f - 6f, dotX + 6f, top + 5f + 6f, 0x40FF4B1F, 6f)
        BTheme.fillRect(c, dotX - 3f, top + 5f - 3f, dotX + 3f, top + 5f + 3f, BTheme.ACCENT, 3f)

        // 指标网格与内存读数几何
        val metricsH = 3 * 78f + 2 * 8f
        val memH = 82f
        val metricsTop = h.bottom - 20f - memH - 12f - metricsH
        val modeTop = top + 22f
        val modeBottom = metricsTop - 12f
        val modeCy = (modeTop + modeBottom) / 2f

        // 性能模式块
        Icons.draw(c, Icons.BOLT, innerL + 10f, modeCy - 40f, 22f, BTheme.ACCENT)
        BTheme.drawText(c, "性能模式", innerL + 28f, modeCy - 33f, 21f, 0xFFA6A194.toInt(), BTheme.tfSansBold)
        val modeText = state.moreSubs[0]
        BTheme.drawText(c, modeText, innerL - 2f, modeCy + 30f, 64f, 0xFFF6F2E8.toInt(), BTheme.tfSansBold)
        // 模式能量条：3 段，每段 8 格
        val barsY = modeCy + 46f
        val segW = 52f
        val segGap = 7f
        for (seg in 0 until 3) {
            val sx = innerL + seg * (segW + segGap)
            val lit = seg <= state.perfMode
            for (k in 0 until 8) {
                val bx = sx + k * 6.5f
                BTheme.fillRect(c, bx, barsY, bx + 4.6f, barsY + 9f, if (lit) BTheme.ACCENT_2 else 0xFF2A2923.toInt(), 1f)
            }
        }

        // 六项指标
        val mw = (innerR - innerL - 9f) / 2f
        val labels = METRIC_LABELS
        val icons = METRIC_ICONS
        val values = metricValues
        values[0] = state.moreSubs[1]; values[1] = state.moreSubs[2]; values[2] = state.moreSubs[3]
        values[3] = state.moreSubs[6]; values[4] = state.brightnessText; values[5] = state.volumeText
        for (i in 0 until 6) {
            val col = i % 2
            val row = i / 2
            val l = innerL + col * (mw + 9f)
            val t = metricsTop + row * 86f
            val r = l + mw
            val b = t + 78f
            BTheme.fillRect(c, l, t, r, b, 0xFF171714.toInt(), 7f)
            BTheme.strokeRect(c, l, t, r, b, 0xFF35342D.toInt(), 7f, 1.5f)
            BTheme.fillRect(c, l + 6f, t + 1.5f, r - 6f, t + 3.5f, 0xFF0E0E0C.toInt(), 1f, 0.7f)
            Icons.draw(c, icons[i], l + 20f, t + 25f, 19f, 0xFF949084.toInt())
            BTheme.drawText(c, labels[i], l + 34f, t + 31f, 17.5f, 0xFF949084.toInt(), BTheme.tfMono)
            BTheme.drawText(c, values[i], l + 12f, t + 64f, 27f, 0xFFF2EFE5.toInt(), BTheme.tfMonoBold)
        }

        // 可用内存
        val memTop = h.bottom - 20f - memH
        BTheme.fillRect(c, innerL, memTop, innerR, memTop + memH, 0xFF171714.toInt(), 7f)
        BTheme.strokeRect(c, innerL, memTop, innerR, memTop + memH, 0xFF35342D.toInt(), 7f, 1.5f)
        Icons.draw(c, Icons.CHIP, innerL + 20f, memTop + 28f, 19f, 0xFF949084.toInt())
        BTheme.drawText(c, "可用内存", innerL + 34f, memTop + 34f, 17.5f, 0xFF949084.toInt(), BTheme.tfMono)
        BTheme.drawText(c, state.availMemText, innerR - 12f, memTop + 37f, 31f, 0xFFF6F2E8.toInt(), BTheme.tfMonoBold, Paint.Align.RIGHT)
        val segGapM = 4f
        val totalW = innerR - innerL - 24f
        val segWm = (totalW - segGapM * 7) / 8f
        val litCount = (state.memRatio * 8f + 0.5f).toInt().coerceIn(1, 8)
        for (k in 0 until 8) {
            val sx = innerL + 12f + k * (segWm + segGapM)
            if (k < litCount) {
                BTheme.fillRect(c, sx, memTop + 52f, sx + segWm, memTop + 66f, BTheme.ACCENT, 1.5f)
                BTheme.fillRect(c, sx, memTop + 52f, sx + segWm, memTop + 55f, 0x40FF9C7D, 1.2f)
            } else {
                BTheme.fillRect(c, sx, memTop + 52f, sx + segWm, memTop + 66f, 0xFF26251F.toInt(), 1.5f)
            }
        }
    }

    /* ======================= 滑杆卡 ======================= */

    private fun drawFader(c: Canvas, layout: PanelMetrics.Layout, ui: PanelUiState, state: SystemState) {
        val f = layout.fader
        BTheme.drawLightCard(c, f.left, f.top, f.right, f.bottom, 13f, border = BTheme.LINE_STRONG, bottomShadow = 3f)
        val labels = arrayOf("双屏亮度", "媒体音量")
        val values = intArrayOf(state.brightness, state.volume)
        val texts = arrayOf(state.brightnessText, state.volumeText)
        for (k in 0 until 2) {
            BTheme.drawText(c, labels[k], layout.sliderRow[k].left, layout.sliderLabelBaseline[k], 22f, BTheme.INK_2, BTheme.tfSansBold)
            BTheme.drawText(c, texts[k], layout.sliderRow[k].right, layout.sliderLabelBaseline[k], 26f, BTheme.INK, BTheme.tfMonoBold, Paint.Align.RIGHT)
            val dragging = ui.draggingSlider == k
            val scale = 1f + 0.15f * (if (dragging) ui.sliderPressAnim else 0f).coerceIn(0f, 1f)
            BTheme.drawSlider(c, layout.sliderTrackL[k], layout.sliderTrackR[k], layout.sliderCy[k], values[k] / 100f, scale, trackH = 14f)
        }
    }

    /* ======================= 磁贴 ======================= */

    private fun drawSectionHead(c: Canvas, l: Float, sectionTop: Float, r: Float, idx: String, title: String, mini: String) {
        val base = sectionTop + 27f
        BTheme.drawText(c, idx, l, base - 1f, 17f, BTheme.ACCENT, BTheme.tfMonoBold, letterSpacing = 0.04f)
        BTheme.drawText(c, title, l + 30f, base, 28f, BTheme.INK, BTheme.tfSansBold)
        BTheme.drawText(c, mini, r, base - 2f, 12f, BTheme.INK_3, BTheme.tfMono, Paint.Align.RIGHT, 0.18f)
    }

    private fun drawTiles(c: Canvas, layout: PanelMetrics.Layout, ui: PanelUiState, state: SystemState) {
        for (i in 0 until PanelMetrics.TILE_COUNT) {
            val r = layout.tiles[i]
            val onT = if (i < 6) ui.tileOnAnim[i].coerceIn(0f, 1f) else 0f
            val sub = when {
                i < 8 -> state.quickSubs[i]
                i == 8 -> state.moreSubs[0]
                i == 9 -> state.moreSubs[1]
                i == 10 -> state.moreSubs[2]
                i == 11 -> state.moreSubs[3]
                i == 12 -> state.moreSubs[4]
                i == 13 -> "上 / 下屏独立"
                i == 14 -> state.moreSubs[6]
                else -> "完整控制面板"
            }
            drawTile(
                c, r, TILE_NAMES[i], TILE_ICONS[i], sub, onT,
                pressed = ui.pressedTile == i,
                pulseScale = if (ui.pulseTile == i) ui.pulseScale else 1f,
                jump = i == 15,
            )
        }
    }

    private fun drawTile(c: Canvas, r: BRect, name: String, icon: Int, sub: String, onT: Float, pressed: Boolean, pulseScale: Float, jump: Boolean) {
        val cx = r.centerX()
        val cy = r.centerY()
        if (pulseScale != 1f) {
            c.save()
            c.scale(pulseScale, pulseScale, cx, cy)
        }
        val dy = if (pressed) 2f else 0f
        val l = r.left
        val t = r.top + dy
        val rr = r.right
        val b = r.bottom + dy

        if (jump) {
            // 跳转磁贴：虚线边框 + 透明底
            BTheme.fillRect(c, l, t, rr, b, 0x99FFFFFF.toInt(), 12f, 0.45f)
            dashPaint.color = BTheme.alpha(BTheme.INK_2, 0.55f)
            c.drawRoundRect(l + 1f, t + 1f, rr - 1f, b - 1f, 12f, 12f, dashPaint)
            val ix = l + 11f
            val iy = cy - 26f + dy
            BTheme.strokeRect(c, ix, iy, ix + 52f, iy + 52f, BTheme.LINE_STRONG, 10f, 1.5f)
            Icons.draw(c, icon, ix + 26f, iy + 26f, 27f, BTheme.INK_2)
            val tx = ix + 52f + 10f
            val maxW = (rr - 10f - tx).coerceAtLeast(40f)
            BTheme.drawText(c, BTheme.ellipsize(name, maxW, 25f, BTheme.tfSansBold), tx, cy - 3f + dy, 25f, BTheme.INK_2, BTheme.tfSansBold)
            BTheme.drawText(c, BTheme.ellipsize(sub, maxW, 17.5f, BTheme.tfSans), tx, cy + 23f + dy, 17.5f, BTheme.INK_3, BTheme.tfSans)
            if (pulseScale != 1f) c.restore()
            return
        }

        // 底部硬边与柔和投影
        if (!pressed) {
            BTheme.fillRect(c, l + 1f, t + 6f, rr + 1f, b + 9f, BTheme.INK, 15f, 0.06f + 0.04f * onT)
        }
        val edgeColor = BTheme.lerp(0x291C1C1A, 0xFF0D0D0B.toInt(), onT)
        BTheme.fillRect(c, l, t + (if (pressed) 1f else 3f), rr, b + (if (pressed) 1f else 3f), edgeColor, 12f, if (pressed) 0.55f else 0.9f)

        // 卡面
        val bgTop = BTheme.lerp(0xFFFCFBF8.toInt(), 0xFF2F2F29.toInt(), onT)
        val bgBottom = BTheme.lerp(0xFFEFECE5.toInt(), 0xFF1E1E1A.toInt(), onT)
        BTheme.fillRect(c, l, t, rr, b, bgTop, 12f)
        val splitY = t + (b - t) * 0.48f
        BTheme.fillRect(c, l + 1f, splitY, rr - 1f, b - 1f, bgBottom, 11f, 0.85f)
        if (onT > 0.01f) {
            BTheme.fillRect(c, l + 8f, b - 4f, rr - 8f, b - 2f, BTheme.alpha(BTheme.ACCENT, 0.28f * onT), 1f)
        }
        BTheme.strokeRect(c, l, t, rr, b, BTheme.lerp(BTheme.LINE_STRONG, 0xFF11110E.toInt(), onT), 12f, 1.5f)
        BTheme.fillRect(c, l + 12f, t + 1.6f, rr - 12f, t + 3f, BTheme.alpha(0xFFFFFFFF.toInt(), 0.85f * (1f - onT) + 0.12f * onT), 1f)

        // 螺钉
        val sx = rr - 11f - 9f
        val sy = t + 10f
        BTheme.fillRect(c, sx, sy, sx + 9f, sy + 9f, BTheme.lerp(0xFFD9D3C5.toInt(), 0xFF34342D.toInt(), onT), 2f)
        BTheme.strokeRect(c, sx, sy, sx + 9f, sy + 9f, BTheme.lerp(0x471C1C1A, 0xFF55534A.toInt(), onT), 2f, 1f)

        // 图标盒 52×52
        val ix = l + 11f
        val iy = cy - 26f + dy
        BTheme.fillRect(c, ix, iy, ix + 52f, iy + 52f, BTheme.lerp(0xFFE2DED4.toInt(), 0xFFEB4418.toInt(), onT), 11f)
        if (onT > 0.01f) {
            BTheme.fillRect(c, ix + 1f, iy + 1f, ix + 51f, iy + 21f, BTheme.alpha(0xFFFF8B63.toInt(), 0.45f * onT), 10f)
            BTheme.fillRect(c, ix, iy + 49f, ix + 52f, iy + 52f, BTheme.alpha(0xFFB8320C.toInt(), 0.8f * onT), 2f)
        }
        BTheme.strokeRect(c, ix, iy, ix + 52f, iy + 52f, BTheme.lerp(BTheme.LINE_STRONG, 0xFFA92D09.toInt(), onT), 11f, 1.5f)
        Icons.draw(c, icon, ix + 26f, iy + 26f, 27f, BTheme.lerp(BTheme.INK, BTheme.ACCENT_INK, onT))

        // 名称 / 副标题（超宽省略，避免动态副标题溢出卡片）
        val tx = ix + 52f + 10f
        val maxW = (rr - 10f - tx).coerceAtLeast(40f)
        BTheme.drawText(c, BTheme.ellipsize(name, maxW, 25f, BTheme.tfSansBold), tx, cy - 3f + dy, 25f, BTheme.lerp(BTheme.INK, BTheme.IVORY, onT), BTheme.tfSansBold)
        BTheme.drawText(c, BTheme.ellipsize(sub, maxW, 17.5f, BTheme.tfSans), tx, cy + 23f + dy, 17.5f, BTheme.lerp(BTheme.INK_2, 0xFFD8CEBB.toInt(), onT), BTheme.tfSans)
        if (pulseScale != 1f) c.restore()
    }

    /* ======================= 媒体控制器 ======================= */

    private fun drawMedia(c: Canvas, layout: PanelMetrics.Layout, ui: PanelUiState, media: MediaStore?) {
        val m = layout.mediaCard
        BTheme.drawLightCard(c, m.left, m.top, m.right, m.bottom, 14f, border = BTheme.LINE_STRONG, bottomShadow = 3f)
        val hasSession = media?.hasSession == true

        // 封面 84×84
        val a = layout.mediaArt
        val art = if (hasSession) media?.art else null
        if (hasSession && art != null && !art.isRecycled) {
            BTheme.fillRect(c, a.left, a.top, a.right, a.bottom, media!!.tint, 12f)
            clipPath.reset()
            clipPath.addRoundRect(a.left + 2f, a.top + 2f, a.right - 2f, a.bottom - 2f, 10f, 10f, android.graphics.Path.Direction.CW)
            c.save()
            c.clipPath(clipPath)
            bmpSrc.set(0, 0, art.width, art.height)
            bmpDst.set(a.left + 2f, a.top + 2f, a.right - 2f, a.bottom - 2f)
            imgPaint.alpha = 255
            c.drawBitmap(art, bmpSrc, bmpDst, imgPaint)
            c.restore()
            BTheme.strokeRect(c, a.left, a.top, a.right, a.bottom, BTheme.LINE_STRONG, 12f, 1.5f)
        } else {
            BTheme.fillRect(c, a.left, a.top, a.right, a.bottom, if (hasSession) media!!.tint else BTheme.SURFACE_3, 12f)
            BTheme.fillRect(c, a.left + 2f, a.top + 2f, a.right - 2f, a.top + 26f, 0x33FFFFFF, 10f)
            BTheme.strokeRect(c, a.left, a.top, a.right, a.bottom, BTheme.LINE_STRONG, 12f, 1.5f)
            Icons.draw(c, Icons.MUSIC, a.centerX(), a.centerY(), 34f, if (hasSession) BTheme.INK else BTheme.INK_2)
        }

        // 主信息
        val mainL = layout.mediaMainL
        val mainR = layout.mediaMainR
        val base = layout.mediaTitleBaseline
        val timeText = if (hasSession) media!!.timeText else STR_NO_MEDIA_TIME
        val timeW = BTheme.measure(timeText, 17f, BTheme.tfMono)
        BTheme.drawText(c, timeText, mainR, base, 17f, BTheme.INK_2, BTheme.tfMono, Paint.Align.RIGHT)
        val title = if (hasSession) media!!.title else STR_NO_MEDIA_TITLE
        val artist = if (hasSession) media!!.artist else STR_NO_MEDIA_ARTIST
        val avail = (mainR - timeW - 14f - mainL).coerceAtLeast(60f)
        val titleMax = if (artist.isNotEmpty()) avail * 0.58f else avail
        val titleText = BTheme.ellipsize(title, titleMax, 28f, BTheme.tfSansBold)
        BTheme.drawText(c, titleText, mainL, base, 28f, if (hasSession) BTheme.INK else BTheme.INK_2, BTheme.tfSansBold)
        val titleW = BTheme.measure(titleText, 28f, BTheme.tfSansBold)
        if (artist.isNotEmpty()) {
            val artistText = BTheme.ellipsize(artist, (avail - titleW - 10f).coerceAtLeast(20f), 18f, BTheme.tfMono)
            BTheme.drawText(c, artistText, mainL + titleW + 10f, base, 18f, BTheme.INK_2, BTheme.tfMono)
        }

        // 进度条
        val p = layout.mediaProgress
        val ratio = if (hasSession) {
            (if (ui.mediaSeeking) ui.mediaSeekRatio else media!!.progress).coerceIn(0f, 1f)
        } else 0f
        val alpha = if (hasSession) 1f else 0.36f
        BTheme.fillRect(c, p.left, p.top, p.right, p.bottom, 0xFFDBD7CC.toInt(), 4f, alpha)
        if (hasSession && ratio > 0.002f) {
            BTheme.fillRect(c, p.left + 1.5f, p.top + 1.5f, p.left + 1.5f + (p.width() - 3f) * ratio, p.bottom - 1.5f, BTheme.ACCENT, 3f)
            BTheme.fillRect(c, p.left + 2f, p.top + 2f, p.left + 2f + (p.width() - 4f) * ratio, p.top + 5f, 0x33FFFFFF, 2f)
        }
        // 刻度
        var tx = p.left + 22f
        while (tx < p.right - 2f) {
            BTheme.fillRect(c, tx, p.top + 1f, tx + 1f, p.bottom - 1f, 0x331C1C1A, 0f, alpha)
            tx += 22f
        }
        BTheme.strokeRect(c, p.left, p.top, p.right, p.bottom, BTheme.LINE_STRONG, 4f, 1.5f, alpha)

        // 控制按钮
        drawMediaBtn(c, layout.mediaPrev, ui.pressedMedia == 0, Icons.BACK, false, false, hasSession)
        drawMediaBtn(c, layout.mediaPlay, ui.pressedMedia == 1, if (hasSession && media!!.playing) Icons.PAUSE else Icons.PLAY, false, true, hasSession)
        drawMediaBtn(c, layout.mediaNext, ui.pressedMedia == 2, Icons.BACK, true, false, hasSession)
    }

    private fun drawMediaBtn(c: Canvas, r: BRect, pressed: Boolean, icon: Int, rotate180: Boolean, primary: Boolean, enabled: Boolean) {
        val cx = r.centerX()
        val cy = r.centerY() + (if (pressed) 2f else 0f)
        val radius = r.width() / 2f
        val alpha = if (enabled) 1f else 0.36f
        BTheme.fillRect(c, cx - radius + 1f, r.top + (if (pressed) 2f else 3f) + 1f, cx + radius + 1f, r.bottom + (if (pressed) 2f else 3f) + 1f, BTheme.INK, radius, 0.22f * alpha)
        if (primary) {
            BTheme.fillRect(c, cx - radius - 2f, cy - radius, cx + radius + 2f, cy + radius + 6f, BTheme.alpha(BTheme.ACCENT, 0.2f * alpha), radius + 2f)
            BTheme.fillRect(c, cx - radius, cy - radius, cx + radius, cy + radius, 0xFFEB4418.toInt(), radius, alpha)
            BTheme.fillRect(c, cx - radius + 3f, cy - radius + 2f, cx + radius - 3f, cy - 2f, 0x40FF8B63, radius - 3f, alpha)
            BTheme.fillRect(c, cx - radius, cy - radius, cx + radius, cy + radius, 0xFFA92D09.toInt(), radius, alpha)
            // 重新填充内圈保留边缘
            BTheme.fillRect(c, cx - radius + 2.5f, cy - radius + 2.5f, cx + radius - 2.5f, cy + radius - 2.5f, 0xFFEB4418.toInt(), radius - 2.5f, alpha)
            BTheme.fillRect(c, cx - radius + 4f, cy - radius + 3.5f, cx + radius - 4f, cy - 3f, 0x38FF9B77, radius - 4f, alpha)
        } else {
            BTheme.fillRect(c, cx - radius, cy - radius, cx + radius, cy + radius, 0xFFECEAE3.toInt(), radius, alpha)
            BTheme.fillRect(c, cx - radius + 2f, cy - radius + 2f, cx + radius - 2f, cy - 3f, 0xCCFFFFFF.toInt(), radius - 2f, 0.7f * alpha)
            BTheme.strokeRect(c, cx - radius, cy - radius, cx + radius, cy + radius, BTheme.LINE_STRONG, radius, 1.5f, alpha)
        }
        val fg = BTheme.alpha(if (primary) BTheme.ACCENT_INK else BTheme.INK, alpha)
        if (rotate180) {
            c.save()
            c.rotate(180f, cx, cy)
            Icons.draw(c, icon, cx, cy, if (primary) 30f else 24f, fg)
            c.restore()
        } else {
            Icons.draw(c, icon, cx, cy, if (primary) 30f else 24f, fg)
        }
    }

    /* ======================= 页脚 ======================= */

    private fun drawFooter(c: Canvas, layout: PanelMetrics.Layout, ui: PanelUiState) {
        BTheme.drawButton(c, layout.buttons[0].left, layout.buttons[0].top, layout.buttons[0].right, layout.buttons[0].bottom, "实用工具", icon = Icons.KEYBOARD, iconSize = 27f, fontSize = 26f, primary = true, pressed = ui.pressedButton == PanelMetrics.BUTTON_CONSOLE, radius = 12f)
        BTheme.drawButton(c, layout.buttons[1].left, layout.buttons[1].top, layout.buttons[1].right, layout.buttons[1].bottom, "设置", icon = Icons.GEAR, iconSize = 27f, fontSize = 26f, pressed = ui.pressedButton == PanelMetrics.BUTTON_SETTINGS, radius = 12f)
        BTheme.drawButton(c, layout.buttons[2].left, layout.buttons[2].top, layout.buttons[2].right, layout.buttons[2].bottom, "收起", icon = Icons.CLOSE, iconSize = 27f, fontSize = 26f, pressed = ui.pressedButton == PanelMetrics.BUTTON_CLOSE, radius = 12f)
    }

    private companion object {
        const val STR_NO_MEDIA_TITLE = "暂无播放"
        const val STR_NO_MEDIA_ARTIST = "未检测到媒体会话"
        const val STR_NO_MEDIA_TIME = "--:-- / --:--"

        val METRIC_LABELS = arrayOf("风扇", "刷新率", "焦点锁", "音频路由", "双屏亮度", "媒体音量")
        val METRIC_ICONS = intArrayOf(Icons.FAN, Icons.REFRESH, Icons.FOCUS, Icons.AUDIO, Icons.SUN, Icons.AUDIO)

        val TILE_NAMES = arrayOf(
            "Wi‑Fi", "蓝牙", "勿扰", "飞行模式", "自动旋转", "静音", "截屏", "录屏",
            "性能模式", "风扇", "刷新率", "焦点锁", "清理内存", "色温校准", "音频路由", "全部控制",
        )
        val TILE_ICONS = intArrayOf(
            Icons.WIFI, Icons.BT, Icons.MOON, Icons.PLANE, Icons.ROTATE, Icons.SILENT, Icons.SHOT, Icons.REC,
            Icons.BOLT, Icons.FAN, Icons.REFRESH, Icons.FOCUS, Icons.CHIP, Icons.DROP, Icons.AUDIO, Icons.SLIDERS,
        )
    }
}
