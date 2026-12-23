package com.sour.duoglide.core.layout

import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 控制台主页面布局度量（设计像素 1280×960，方向 B · 钛银仪表）。
 * 坐标：整屏坐标（顶栏 y 0..88，主区域 y 104..942）。
 *
 * 结构对应 `原型/新方向候选/B-Titanium.html`：
 * - 顶栏 88（由 TopbarLayout 负责命中）
 * - 左栏 420：HUD 系统监测卡 + 亮度/音量滑杆卡
 * - 右栏：快捷控制 8 磁贴（2×4）+ 性能与系统 8 磁贴（2×4）+ 常显媒体卡
 * - 页脚 3 按钮：全部控制（主）/ 设置 / 收起
 *
 * 纯 Kotlin，可 JVM 单测坐标与命中。
 */
object PanelMetrics {

    const val TOPBAR_H = 100f
    const val PAD_L = 26f
    const val PAD_R = 26f
    const val PAD_TOP = 14f
    const val PAD_BOTTOM = 16f
    const val LEFT_W = 420f
    const val COL_GAP = 16f

    const val FOOTER_H = 70f
    const val FOOTER_GAP = 12f

    const val HUD_GAP = 12f
    const val FADER_H = 174f
    const val MEDIA_H = 132f
    const val MEDIA_GAP = 12f
    const val TILE_COLS = 4
    const val TILE_GAP_X = 12f
    const val TILE_GAP_Y = 10f
    const val QUICK_COUNT = 8
    const val SYSTEM_COUNT = 8
    const val TILE_COUNT = 16

    const val SLIDER_BRIGHTNESS = 0
    const val SLIDER_VOLUME = 1

    const val BUTTON_CONSOLE = 0
    const val BUTTON_SETTINGS = 1
    const val BUTTON_CLOSE = 2

    class Layout {
        var w = 1280f
        var h = 960f

        val hud = BRect()
        val fader = BRect()
        val mediaCard = BRect()
        val mediaArt = BRect()
        val mediaProgress = BRect()
        val mediaPrev = BRect()
        val mediaPlay = BRect()
        val mediaNext = BRect()

        /** 16 个磁贴：0..7 快捷控制，8..15 性能与系统（15 = 全部控制跳转）。 */
        val tiles = Array(TILE_COUNT) { BRect() }

        /** 两行滑杆：row 命中区 / 轨道左右端 / 轨道中心 y / 标签基线。 */
        val sliderRow = Array(2) { BRect() }
        val sliderTrackL = FloatArray(2)
        val sliderTrackR = FloatArray(2)
        val sliderCy = FloatArray(2)
        val sliderLabelBaseline = FloatArray(2)
        val sliderTrackTop = FloatArray(2)
        val sliderTrackBottom = FloatArray(2)

        /** 页脚 3 个按钮。 */
        val buttons = Array(3) { BRect() }

        var footerTop = 0f
        var dashTop = 0f
        var dashBottom = 0f
        var leftColumnL = 0f
        var leftColumnR = 0f
        var rightColumnL = 0f
        var rightColumnR = 0f
        var section1Top = 0f
        var section1GridTop = 0f
        var section2Top = 0f
        var section2GridTop = 0f
        var mediaMainL = 0f
        var mediaMainR = 0f
        var mediaTitleBaseline = 0f

        fun layout(w: Float, h: Float) {
            this.w = w
            this.h = h
            val contentL = PAD_L
            val contentR = w - PAD_R
            val contentTop = TOPBAR_H + PAD_TOP
            val contentBottom = h - PAD_BOTTOM

            footerTop = contentBottom - FOOTER_H
            dashTop = contentTop
            dashBottom = footerTop - FOOTER_GAP

            leftColumnL = contentL
            leftColumnR = contentL + LEFT_W
            rightColumnL = leftColumnR + COL_GAP
            rightColumnR = contentR

            // 左栏：HUD flex 1 + 间隙 12 + 滑杆卡 162
            fader.set(leftColumnL, dashBottom - FADER_H, leftColumnR, dashBottom)
            hud.set(leftColumnL, dashTop, leftColumnR, fader.top - HUD_GAP)

            // 滑杆卡：两行（每行 74，内边距 10 / 14，行距 2）
            val faderInnerL = fader.left + 20f
            val faderInnerR = fader.right - 20f
            for (k in 0 until 2) {
                val rowTop = fader.top + 10f + k * 76f
                sliderRow[k].set(faderInnerL, rowTop, faderInnerR, rowTop + 74f)
                sliderLabelBaseline[k] = rowTop + 22f
                sliderCy[k] = rowTop + 52f
                sliderTrackL[k] = faderInnerL
                sliderTrackR[k] = faderInnerR
                sliderTrackTop[k] = sliderCy[k] - 7f
                sliderTrackBottom[k] = sliderCy[k] + 7f
            }

            // 右栏：两个磁贴区 flex 1 + 媒体卡 124，间隔 12
            mediaCard.set(rightColumnL, dashBottom - MEDIA_H, rightColumnR, dashBottom)
            val sectionsH = (dashBottom - MEDIA_H - MEDIA_GAP - dashTop - 12f) / 2f
            section1Top = dashTop
            section1GridTop = section1Top + 32f
            section2Top = section1Top + sectionsH + 12f
            section2GridTop = section2Top + 32f

            val tileW = (rightColumnR - rightColumnL - TILE_GAP_X * (TILE_COLS - 1)) / TILE_COLS
            val rowH = ((sectionsH - 32f - TILE_GAP_Y) / 2f).coerceAtLeast(60f)
            for (i in 0 until QUICK_COUNT) {
                val col = i % TILE_COLS
                val row = i / TILE_COLS
                val l = rightColumnL + col * (tileW + TILE_GAP_X)
                val t = section1GridTop + row * (rowH + TILE_GAP_Y)
                tiles[i].set(l, t, l + tileW, t + rowH)
            }
            for (j in 0 until SYSTEM_COUNT) {
                val i = QUICK_COUNT + j
                val col = j % TILE_COLS
                val row = j / TILE_COLS
                val l = rightColumnL + col * (tileW + TILE_GAP_X)
                val t = section2GridTop + row * (rowH + TILE_GAP_Y)
                tiles[i].set(l, t, l + tileW, t + rowH)
            }

            // 媒体卡内部
            val m = mediaCard
            val cy = (m.top + m.bottom) / 2f
            mediaArt.set(m.left + 18f, cy - 44f, m.left + 18f + 88f, cy + 44f)
            mediaNext.set(m.right - 18f - 60f, cy - 30f, m.right - 18f, cy + 30f)
            mediaPlay.set(mediaNext.left - 10f - 76f, cy - 38f, mediaNext.left - 10f, cy + 38f)
            mediaPrev.set(mediaPlay.left - 10f - 60f, cy - 30f, mediaPlay.left - 10f, cy + 30f)
            mediaMainL = mediaArt.right + 16f
            mediaMainR = mediaPrev.left - 14f
            mediaTitleBaseline = m.top + 44f
            mediaProgress.set(mediaMainL, m.top + 70f, mediaMainR, m.top + 85f)

            // 页脚 3 按钮：primary 1.5 / ghost 1 / ghost 1
            val totalW = contentR - contentL - FOOTER_GAP * 2
            val unit = totalW / 3.5f
            val primaryW = unit * 1.5f
            val ghostW = unit
            buttons[BUTTON_CONSOLE].set(contentL, footerTop, contentL + primaryW, footerTop + FOOTER_H)
            buttons[BUTTON_SETTINGS].set(contentL + primaryW + FOOTER_GAP, footerTop, contentL + primaryW + FOOTER_GAP + ghostW, footerTop + FOOTER_H)
            buttons[BUTTON_CLOSE].set(contentL + primaryW + FOOTER_GAP + ghostW + FOOTER_GAP, footerTop, contentR, footerTop + FOOTER_H)
        }

        /** 命中磁贴 0..15，未命中 -1。 */
        fun hitTile(x: Float, y: Float): Int {
            for (i in 0 until TILE_COUNT) {
                if (tiles[i].contains(x, y)) return i
            }
            return -1
        }

        /** 命中滑杆行 0 亮度 / 1 音量。 */
        fun hitSlider(x: Float, y: Float): Int {
            for (k in 0 until 2) {
                if (sliderRow[k].contains(x, y)) return k
            }
            return -1
        }

        /** 命中页脚按钮 0..2。 */
        fun hitButton(x: Float, y: Float): Int {
            for (b in 0 until 3) {
                if (buttons[b].contains(x, y)) return b
            }
            return -1
        }

        /** 媒体卡命中：0 无 / 1 上一首 / 2 播放暂停 / 3 下一首 / 4 进度条。 */
        fun hitMedia(x: Float, y: Float): Int {
            if (!mediaCard.contains(x, y)) return 0
            if (mediaProgress.contains(x, y)) return 4
            if (mediaPlay.contains(x, y)) return 2
            if (mediaPrev.contains(x, y)) return 1
            if (mediaNext.contains(x, y)) return 3
            return 0
        }

        fun mediaRatioAt(x: Float): Float =
            ((x - mediaProgress.left) / max(1f, mediaProgress.width())).coerceIn(0f, 1f)

        fun sliderValueAt(k: Int, x: Float): Int {
            val l = sliderTrackL[k]
            val r = sliderTrackR[k]
            return (((x - l) / max(1f, r - l)).coerceIn(0f, 1f) * 100f).roundToInt()
        }

        fun sliderThumbX(k: Int, value: Int): Float {
            val l = sliderTrackL[k]
            val r = sliderTrackR[k]
            return l + (r - l) * (value.coerceIn(0, 100) / 100f)
        }
    }
}
