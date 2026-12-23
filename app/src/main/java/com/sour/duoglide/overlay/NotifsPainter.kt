package com.sour.duoglide.overlay

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import com.sour.duoglide.core.layout.BRect
import com.sour.duoglide.core.layout.ConsoleLayout
import com.sour.duoglide.core.layout.NotifsLayout
import com.sour.duoglide.core.notify.NotificationStore
import kotlin.math.max

/**
 * 通知列表页（页 2）自绘（方向 B · 钛银仪表，对应 `.cp-notifs`）。
 * 头部：NOTIFICATION FEED / 通知中心 + 计数 + 全部清除；列表卡片 / 空态 / 权限引导态。
 */
class NotifsPainter {

    val layout = NotifsLayout()
    private var builtW = -1f
    private var builtH = -1f
    private var builtMode = -1
    private var builtCount = -1
    private var builtGranted = false

    private val bmpSrc = Rect()
    private val bmpDst = RectF()
    private val imgPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

    fun ensureLayout(w: Float, h: Float, ui: PanelUiState) {
        val granted = ui.notifsGranted
        val count = if (granted) ui.notifsRows.size else 0
        val mode = when {
            !granted -> NotifsLayout.MODE_PERMISSION
            count == 0 -> NotifsLayout.MODE_EMPTY
            else -> NotifsLayout.MODE_LIST
        }
        if (w == builtW && h == builtH && mode == builtMode && count == builtCount && granted == builtGranted) return
        builtW = w
        builtH = h
        builtMode = mode
        builtCount = count
        builtGranted = granted
        val countText = if (!granted) "未授权" else "$count 条"
        layout.build(w, h, mode, count, countText) { s, size, font -> measure(s, size, font) }
    }

    private fun measure(s: String, size: Float, font: Int): Float = when (font) {
        ConsoleLayout.FONT_SANS_BOLD -> BTheme.measure(s, size, BTheme.tfSansBold)
        ConsoleLayout.FONT_MONO_BOLD -> BTheme.measure(s, size, BTheme.tfMonoBold)
        else -> BTheme.measure(s, size, BTheme.tfMono)
    }

    fun draw(c: Canvas, ui: PanelUiState, state: Any?) {
        BTheme.drawLightSurface(c, 0f, 0f, layout.w, layout.h)
        drawHeader(c, ui)
        drawBody(c, ui)
    }

    private fun drawHeader(c: Canvas, ui: PanelUiState) {
        val l = layout.bodyL
        BTheme.drawText(c, "NOTIFICATION FEED", l, layout.eyebrowBaseline, 15f, BTheme.INK_2, BTheme.tfMono, letterSpacing = 0.18f)
        BTheme.drawText(c, "通知中心", layout.titleX, layout.titleBaseline, 46f, BTheme.INK, BTheme.tfSansBold)
        // 计数胶囊
        val chip = layout.countChip
        val granted = layout.mode != NotifsLayout.MODE_PERMISSION
        BTheme.fillRect(c, chip.left, chip.top, chip.right, chip.bottom, BTheme.alpha(if (granted) BTheme.ACCENT else BTheme.ACCENT, 0.08f), 8f)
        BTheme.strokeRect(c, chip.left, chip.top, chip.right, chip.bottom, BTheme.alpha(BTheme.ACCENT, 0.45f), 8f, 1.5f)
        BTheme.drawText(c, layout.countText, chip.centerX(), chip.centerY() + 7.5f, 21f, BTheme.ACCENT_DEEP, BTheme.tfMonoBold, Paint.Align.CENTER)

        val clearEnabled = layout.mode == NotifsLayout.MODE_LIST && layout.count > 0
        val cl = layout.clearAll
        BTheme.drawButton(
            c, cl.left, cl.top, cl.right, cl.bottom, "全部清除",
            fontSize = 24f, ghost = true, pressed = ui.pressedNotifKind == PKH_HEADER && ui.pressedNotifIndex == 1,
            enabled = clearEnabled, radius = 11f,
        )
        BTheme.rule(c, l, layout.bodyR, layout.dividerY, BTheme.LINE_STRONG, 1.5f)
    }

    private fun drawBody(c: Canvas, ui: PanelUiState) {
        c.save()
        c.clipRect(layout.bodyL, layout.bodyTop, layout.bodyR, layout.bodyBottom)
        when (layout.mode) {
            NotifsLayout.MODE_LIST -> {
                c.translate(0f, -ui.notifsScrollY)
                for (i in layout.cards.indices) {
                    if (i >= ui.notifsRows.size) break
                    drawNotifCard(c, ui, i, layout.cards[i], ui.notifsRows[i])
                }
            }
            NotifsLayout.MODE_EMPTY -> drawEmpty(c, ui, permission = false)
            NotifsLayout.MODE_PERMISSION -> drawEmpty(c, ui, permission = true)
        }
        c.restore()

        val maxScroll = layout.maxScroll
        if (maxScroll > 0.5f) {
            val bodyH = layout.bodyBottom - layout.bodyTop
            val contentH = bodyH + maxScroll
            val thumbH = max(44f, bodyH * bodyH / contentH)
            val thumbY = layout.bodyTop + (bodyH - thumbH) * (ui.notifsScrollY / maxScroll).coerceIn(0f, 1f)
            BTheme.fillRect(c, layout.bodyR - 8f, thumbY, layout.bodyR, thumbY + thumbH, BTheme.INK_3, 4f, 0.7f)
        }
    }

    private fun drawNotifCard(c: Canvas, ui: PanelUiState, index: Int, r: BRect, n: NotificationStore.NotifRow) {
        val cardPressed = ui.pressedNotifKind == PKH_CARD && ui.pressedNotifIndex == index
        val dismissPressed = ui.pressedNotifKind == PKH_DISMISS && ui.pressedNotifIndex == index
        BTheme.drawLightCard(c, r.left, r.top, r.right, r.bottom, 12f, border = BTheme.LINE_STRONG, bottomShadow = 2f, pressed = cardPressed)
        val ox = if (cardPressed) 2f else 0f
        val oy = if (cardPressed) 2f else 0f

        // 应用图标 68×68
        val il = r.left + 20f + ox
        val it = r.top + (r.height() - 68f) / 2f + oy
        BTheme.fillRect(c, il, it, il + 68f, it + 68f, n.tint, 14f)
        BTheme.fillRect(c, il + 2f, it + 2f, il + 66f, it + 22f, 0x33FFFFFF, 12f)
        BTheme.strokeRect(c, il, it, il + 68f, it + 68f, BTheme.LINE_STRONG, 14f, 1.5f)
        val icon: Bitmap? = n.icon
        if (icon != null && !icon.isRecycled) {
            bmpSrc.set(0, 0, icon.width, icon.height)
            val cx = il + 34f
            val cy = it + 34f
            bmpDst.set(cx - 22f, cy - 22f, cx + 22f, cy + 22f)
            imgPaint.alpha = 255
            c.drawBitmap(icon, bmpSrc, bmpDst, imgPaint)
        } else {
            val initial = if (n.app.isNotEmpty()) n.app.substring(0, 1) else "?"
            BTheme.drawText(c, initial, il + 34f, it + 45f, 30f, BTheme.INK, BTheme.tfSansBold, Paint.Align.CENTER)
        }

        val mainL = r.left + 106f + ox
        val mainBase = r.top + 17f + oy
        BTheme.drawText(c, n.app, mainL, mainBase + 25f, 20f, BTheme.INK_2, BTheme.tfMonoBold, letterSpacing = 0.02f)
        val appW = BTheme.measure(n.app, 20f, BTheme.tfMonoBold, 0.02f)
        BTheme.drawText(c, n.time, mainL + appW + 14f, mainBase + 25f, 18f, BTheme.INK_3, BTheme.tfMono)
        BTheme.drawText(c, BTheme.ellipsize(n.title, r.right - 110f - mainL, 28f, BTheme.tfSansBold), mainL, mainBase + 62f, 28f, BTheme.INK, BTheme.tfSansBold)
        BTheme.drawText(c, BTheme.ellipsize(n.body, r.right - 110f - mainL, 22f, BTheme.tfSans), mainL, mainBase + 97f, 22f, BTheme.INK_2, BTheme.tfSans)

        // 关闭 64×64
        val ds = r.right - 18f - 64f + ox
        val dt = r.top + (r.height() - 64f) / 2f + oy
        if (dismissPressed) {
            BTheme.drawLightKey(c, ds, dt, ds + 64f, dt + 64f, 12f, pressed = true)
        } else {
            BTheme.drawLightKey(c, ds, dt, ds + 64f, dt + 64f, 12f)
        }
        Icons.draw(c, Icons.CLOSE, ds + 32f, dt + 32f + (if (dismissPressed) 2f else 0f), 24f, BTheme.INK)
    }

    private fun drawEmpty(c: Canvas, ui: PanelUiState, permission: Boolean) {
        val e = layout.emptyIcon
        // 圆形浅色图标座
        BTheme.fillRect(c, e.left + 1f, e.top + 5f, e.right + 1f, e.bottom + 5f, BTheme.INK, 63f, 0.16f)
        BTheme.fillRect(c, e.left, e.top, e.right, e.bottom, 0xFFFCFBF8.toInt(), 63f)
        BTheme.fillRect(c, e.left + 2f, e.bottom - 40f, e.right - 2f, e.bottom - 2f, 0xFFECE9E1.toInt(), 60f, 0.7f)
        BTheme.strokeRect(c, e.left, e.top, e.right, e.bottom, BTheme.LINE_STRONG, 63f, 1.5f)
        Icons.draw(c, if (permission) Icons.AUDIO else Icons.MOON, e.centerX(), e.centerY(), 58f, BTheme.INK)

        val cx = layout.centerX
        BTheme.drawText(c, if (permission) "开启通知使用权" else "没有新通知", cx, layout.emptyTitleBaseline, 42f, BTheme.INK, BTheme.tfSansBold, Paint.Align.CENTER)
        // 说明文字（自动换行，居中）
        val lines = wrapCentered(layout.emptyPText, 760f, 23f, BTheme.tfSans)
        for (i in lines.indices) {
            BTheme.drawText(c, lines[i], cx, layout.emptyPBaseline + i * 35f, 23f, BTheme.INK_2, BTheme.tfSans, Paint.Align.CENTER)
        }
        if (permission) {
            val g = layout.grant
            BTheme.drawButton(
                c, g.left, g.top, g.right, g.bottom, "授予权限",
                fontSize = 26f, primary = true,
                pressed = ui.pressedNotifKind == PKH_GRANT, radius = 12f,
            )
        }
    }

    private fun wrapCentered(text: String, maxWidth: Float, size: Float, tf: android.graphics.Typeface): List<String> {
        if (text.isEmpty()) return emptyList()
        val out = ArrayList<String>(2)
        var rest = text
        while (rest.isNotEmpty()) {
            var n = rest.length
            while (n > 1 && BTheme.measure(rest.substring(0, n), size, tf) > maxWidth) n--
            out.add(rest.substring(0, n))
            rest = rest.substring(n)
        }
        return out
    }

    companion object {
        const val PKH_HEADER = 3
        const val PKH_CARD = 1
        const val PKH_DISMISS = 2
        const val PKH_GRANT = 6
    }
}
