package com.sour.duoglide.core.layout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 主页面 B 布局单测：左栏 HUD+滑杆、右栏 16 磁贴+媒体卡、页脚 3 按钮、命中与滑杆映射。 */
class PanelMetricsTest {

    private val w = 1280f
    private val h = 960f
    private val layout = PanelMetrics.Layout()

    init {
        layout.layout(w, h)
    }

    @Test
    fun geometry_leftColumnAndFooter() {
        // 顶栏 100 + padding 14 → 内容起点 114；底部 944
        assertEquals(114f, layout.dashTop, 0.01f)
        assertEquals(874f, layout.footerTop, 0.01f)
        assertEquals(944f, layout.footerTop + PanelMetrics.FOOTER_H, 0.01f)
        assertEquals(862f, layout.dashBottom, 0.01f)

        assertEquals(26f, layout.leftColumnL, 0.01f)
        assertEquals(446f, layout.leftColumnR, 0.01f)
        assertEquals(462f, layout.rightColumnL, 0.01f)
        assertEquals(1254f, layout.rightColumnR, 0.01f)

        assertEquals(114f, layout.hud.top, 0.01f)
        assertEquals(688f, layout.fader.top, 0.01f)
        assertEquals(12f, layout.fader.top - layout.hud.bottom, 0.01f)
        assertEquals(862f, layout.fader.bottom, 0.01f)

        // 媒体卡在右栏底部
        assertEquals(132f, layout.mediaCard.height(), 0.01f)
        assertEquals(862f, layout.mediaCard.bottom, 0.01f)
        assertEquals(462f, layout.mediaCard.left, 0.01f)
        assertEquals(1254f, layout.mediaCard.right, 0.01f)
    }

    @Test
    fun tiles_sixteenInTwoSections_noOverlap() {
        assertEquals(16, layout.tiles.size)
        // 每个磁贴均在右栏范围内、互不重叠
        for (i in 0 until 16) {
            val r = layout.tiles[i]
            assertTrue(r.left >= layout.rightColumnL - 0.01f)
            assertTrue(r.right <= layout.rightColumnR + 0.01f)
            assertTrue(r.height() >= 100f)
            for (j in i + 1 until 16) {
                assertFalse(r.overlaps(layout.tiles[j]))
            }
        }
        // 媒体卡不压磁贴
        for (i in 0 until 16) assertTrue(layout.tiles[i].bottom <= layout.mediaCard.top - 12f + 0.01f)
        // 命中测试
        assertEquals(0, layout.hitTile(layout.tiles[0].centerX(), layout.tiles[0].centerY()))
        assertEquals(7, layout.hitTile(layout.tiles[7].centerX(), layout.tiles[7].centerY()))
        assertEquals(15, layout.hitTile(layout.tiles[15].centerX(), layout.tiles[15].centerY()))
        assertEquals(-1, layout.hitTile(300f, 300f)) // 左栏 HUD
    }

    @Test
    fun footerButtons_threeAndHit() {
        var prev = PanelMetrics.PAD_L - 1f
        for (b in 0 until 3) {
            val r = layout.buttons[b]
            assertTrue(r.left > prev)
            assertTrue(r.right <= w - PanelMetrics.PAD_R + 0.01f)
            assertEquals(layout.footerTop, r.top, 0.01f)
            assertEquals(layout.footerTop + PanelMetrics.FOOTER_H, r.bottom, 0.01f)
            prev = r.right
            assertEquals(b, layout.hitButton(r.centerX(), r.centerY()))
        }
        // 主按钮更宽（1.5 : 1 : 1）
        assertTrue(layout.buttons[0].width() > layout.buttons[1].width() + 50f)
        val gapX = (layout.buttons[0].right + layout.buttons[1].left) / 2f
        assertEquals(-1, layout.hitButton(gapX, layout.footerTop + 10f))
    }

    @Test
    fun sliders_mappingAndHit() {
        val f = layout.sliderRow[0]
        assertEquals(0, layout.hitSlider(f.left + 10f, f.centerY()))
        val f2 = layout.sliderRow[1]
        assertEquals(1, layout.hitSlider(f2.left + 10f, f2.centerY()))
        assertEquals(-1, layout.hitSlider(layout.hud.centerX(), layout.hud.centerY()))

        val tl = layout.sliderTrackL[0]
        val tr = layout.sliderTrackR[0]
        assertEquals(0, layout.sliderValueAt(0, tl - 50f))
        assertEquals(0, layout.sliderValueAt(0, tl))
        assertEquals(50, layout.sliderValueAt(0, (tl + tr) / 2f))
        assertEquals(100, layout.sliderValueAt(0, tr))
        assertEquals(100, layout.sliderValueAt(0, tr + 80f))
        assertEquals(tl, layout.sliderThumbX(0, 0), 0.01f)
        assertEquals(tr, layout.sliderThumbX(0, 100), 0.01f)
    }

    @Test
    fun mediaHitControlsAndProgress() {
        val m = layout.mediaCard
        assertEquals(1, layout.hitMedia(layout.mediaPrev.centerX(), layout.mediaPrev.centerY()))
        assertEquals(2, layout.hitMedia(layout.mediaPlay.centerX(), layout.mediaPlay.centerY()))
        assertEquals(3, layout.hitMedia(layout.mediaNext.centerX(), layout.mediaNext.centerY()))
        assertEquals(4, layout.hitMedia(layout.mediaProgress.centerX(), layout.mediaProgress.centerY()))
        assertEquals(0, layout.hitMedia(300f, 300f))
        assertEquals(0f, layout.mediaRatioAt(layout.mediaProgress.left - 20f), 0.001f)
        assertEquals(0.5f, layout.mediaRatioAt(layout.mediaProgress.centerX()), 0.01f)
        assertEquals(1f, layout.mediaRatioAt(layout.mediaProgress.right + 20f), 0.001f)
        assertTrue(layout.mediaPrev.right <= layout.mediaPlay.left)
        assertTrue(layout.mediaPlay.right <= layout.mediaNext.left)
        assertTrue(m.contains(layout.mediaProgress.centerX(), layout.mediaProgress.centerY()))
    }
}
