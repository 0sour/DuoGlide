package com.sour.duoglide.core.layout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 实用工具页布局单测（1280×960）：触控板 / 键盘几何与命中。 */
class UtilityLayoutTest {

    private val measure: (String, Float, Int) -> Float = { s, size, _ -> s.length * size * 0.72f }

    private fun build(tab: Int): UtilityLayout {
        val lay = UtilityLayout()
        lay.build(1280f, 960f, tab, measure)
        return lay
    }

    @Test
    fun headerTabs_hitAndBounds() {
        for (tab in 0..1) {
            val lay = build(tab)
            assertEquals(tab, lay.tab)
            assertEquals(26f, lay.bodyL, 0.01f)
            assertEquals(1254f, lay.bodyR, 0.01f)
            for (i in 0..1) {
                val r = lay.tabs[i]
                assertEquals(r.centerX(), lay.tabs[i].centerX(), 0.01f)
                assertTrue(r.top >= lay.headTop)
                assertTrue(r.right <= lay.bodyR)
                assertTrue(r.left > 400f)
                assertEquals(i, lay.hitTab(r.centerX(), r.centerY()))
                assertFalse(lay.hitTab(60f, 150f) >= 0)
            }
            assertTrue(lay.tabs[1].left > lay.tabs[0].right)
        }
    }

    @Test
    fun padTab_geometryAndHitTesting() {
        val lay = build(0)
        assertTrue(lay.keys.isEmpty())
        // 左侧大触控板 840 宽
        assertEquals(26f, lay.padCard.left, 0.01f)
        assertEquals(866f, lay.padCard.right, 0.01f)
        assertEquals(230f, lay.padCard.top, 0.01f)
        assertEquals(896f, lay.padCard.bottom, 0.01f)
        assertTrue(lay.padSurface.left > lay.padCard.left)
        assertTrue(lay.padSurface.right < lay.padCard.right)
        assertTrue(lay.padSurface.top > lay.padCard.top)
        assertTrue(lay.padSurface.bottom < lay.padCard.bottom)
        assertTrue(lay.padHeadBaseline in lay.padCard.top..lay.padSurface.top)
        assertTrue(lay.padFootBaseline in lay.padSurface.bottom..lay.padCard.bottom)

        // 右侧面板与左触控板不重叠且都在内容区内
        assertTrue(lay.padLeft.left > lay.padCard.right)
        assertEquals(lay.bodyR, lay.padRight.right, 0.01f)
        assertTrue(lay.optionsCard.top > lay.padLeft.bottom)
        assertTrue(lay.gestureCard.top > lay.optionsCard.bottom)
        assertEquals(896f, lay.gestureCard.bottom, 0.01f)
        assertTrue(lay.gestureCard.right <= lay.bodyR)
        for (i in 1..3) assertTrue(lay.gestureRows[i].top >= lay.gestureRows[i - 1].bottom - 0.01f)

        val hit = UtilityLayout.Hit()
        fun hitAt(r: BRect): Boolean = lay.hitPad(r.centerX(), r.centerY(), hit)
        assertTrue(hitAt(lay.padSurface))
        assertEquals(UtilityLayout.HIT_PAD_SURFACE, hit.kind)
        assertTrue(hitAt(lay.padLeft))
        assertEquals(UtilityLayout.HIT_PAD_LEFT, hit.kind)
        assertTrue(hitAt(lay.padRight))
        assertEquals(UtilityLayout.HIT_PAD_RIGHT, hit.kind)
        for (i in 0..2) {
            assertTrue(hitAt(lay.speedButtons[i].rect))
            assertEquals(UtilityLayout.HIT_PAD_SPEED, hit.kind)
            assertEquals(i, hit.value)
            assertTrue(lay.speedButtons[i].rect.left >= lay.optionsCard.left)
            assertTrue(lay.speedButtons[i].rect.right <= lay.optionsCard.right)
        }
        assertTrue(hitAt(lay.naturalRect))
        assertEquals(UtilityLayout.HIT_PAD_NATURAL, hit.kind)
        assertTrue(hitAt(lay.hapticRect))
        assertEquals(UtilityLayout.HIT_PAD_HAPTIC, hit.kind)
        assertFalse(lay.hitPad(1270f, 950f, hit))
    }

    @Test
    fun keyboardTab_allKeysInsideDeckAndHitTesting() {
        val lay = build(1)
        assertEquals(55, lay.keys.size)
        // 键盘页不应留下触控板卡片状态
        assertEquals(0f, lay.padCard.width(), 0.01f)
        assertEquals(26f, lay.kbDeck.left, 0.01f)
        assertEquals(1254f, lay.kbDeck.right, 0.01f)
        assertTrue(lay.kbReadout.top >= lay.kbDeck.top)
        assertTrue(lay.kbReadout.bottom <= lay.kbRows.top)
        assertTrue(lay.kbClear.left > lay.kbReadout.right)
        assertEquals(lay.kbDeck.right - 18f, lay.kbClear.right, 0.01f)
        assertTrue(lay.kbRows.top > lay.kbReadout.bottom)
        assertTrue(lay.kbRows.bottom <= lay.kbDeck.bottom)

        val ids = lay.keys.map { it.id }.toSet()
        assertEquals(55, ids.size)
        for (need in listOf("ESC", "BACK", "TAB", "CAPS", "SHIFT", "ENTER", "CTRL", "ALT", "SPACE",
            "LEFT", "UP", "DOWN", "RIGHT", "\\", ";", "'", ",", ".", "/", "Q", "M", "0")) {
            assertTrue("missing $need", need in ids)
        }
        val enter = lay.keys.first { it.id == "ENTER" }
        assertEquals(UtilityLayout.KEY_PRIMARY, enter.style)
        assertEquals(UtilityLayout.KEY_DARK, lay.keys.first { it.id == "SHIFT" }.style)
        assertEquals(UtilityLayout.KEY_LIGHT, lay.keys.first { it.id == "Q" }.style)

        // 每个键在键盘区域内、互不重叠，且中心命中自己
        for (i in lay.keys.indices) {
            val k = lay.keys[i]
            val r = k.rect
            assertTrue(k.id + " w", r.width() > 20f)
            assertTrue(k.id + " h", r.height() > 40f)
            assertTrue(k.id + " bounds", r.left >= lay.kbRows.left - 0.01f && r.right <= lay.kbRows.right + 0.01f)
            assertTrue(k.id + " bounds", r.top >= lay.kbRows.top - 0.01f && r.bottom <= lay.kbRows.bottom + 0.01f)
            assertEquals(k.id, i, lay.hitKey(r.centerX(), r.centerY()))
            for (j in i + 1 until lay.keys.size) {
                val o = lay.keys[j].rect
                val overlap = r.left < o.right - 0.01f && r.right > o.left + 0.01f &&
                    r.top < o.bottom - 0.01f && r.bottom > o.top + 0.01f
                assertFalse(k.id + " overlaps " + lay.keys[j].id, overlap)
            }
        }
        // 底行按权重分配，空格明显最宽
        val space = lay.keys.first { it.id == "SPACE" }
        assertTrue(space.rect.width() > lay.keys.first { it.id == "LEFT" }.rect.width() * 4f)
        assertEquals(-1, lay.hitKey(10f, 500f))
        // 键盘页没有触控板命中
        val hit = UtilityLayout.Hit()
        assertFalse(lay.hitPad(lay.kbReadout.centerX(), lay.kbReadout.centerY(), hit))
    }
}
