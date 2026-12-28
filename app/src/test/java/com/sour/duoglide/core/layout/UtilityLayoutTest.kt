package com.sour.duoglide.core.layout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 实用工具页布局单测（1280×960，Material 3 Expressive）：
 * 页头 Connected 切换胶囊、触控板三块卡片、5 行 12 列软键盘几何与命中。
 */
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
            // 舞台 padding 32：内容区 32..1248
            assertEquals(UtilityLayout.PAD, lay.bodyL, 0.01f)
            assertEquals(32f, lay.bodyL, 0.01f)
            assertEquals(1280f - UtilityLayout.PAD, lay.bodyR, 0.01f)
            assertEquals(1248f, lay.bodyR, 0.01f)
            // 页内顶栏 y 18..92（TOPBAR_H = 74），主体从 110 起，底部留 24
            assertEquals(UtilityLayout.TOPBAR_TOP, lay.headTop, 0.01f)
            assertEquals(18f, lay.headTop, 0.01f)
            assertEquals(UtilityLayout.TOPBAR_H, lay.dividerY - lay.headTop, 0.01f)
            assertEquals(92f, lay.dividerY, 0.01f)
            assertEquals(UtilityLayout.BODY_TOP, lay.bodyTop, 0.01f)
            assertEquals(110f, lay.bodyTop, 0.01f)
            assertEquals(960f - UtilityLayout.STAGE_PAD_BOTTOM, lay.contentBottom, 0.01f)
            assertEquals(936f, lay.contentBottom, 0.01f)
            // 标题基线落在页内顶栏带内；副标题字段已被「目标：上屏」胶囊取代
            assertTrue("标题基线在顶栏带内", lay.titleBaseline > lay.headTop && lay.titleBaseline < lay.dividerY)
            assertEquals(0f, lay.subBaseline, 0.01f)

            // 中段 330×66 双段切换药丸：绝对居中、段高 54、段间距 5
            assertEquals(640f, lay.modeTabs.centerX(), 0.01f)
            assertEquals(UtilityLayout.MODE_W, lay.modeTabs.width(), 0.01f)
            assertEquals(330f, lay.modeTabs.width(), 0.01f)
            assertEquals(UtilityLayout.MODE_H, lay.modeTabs.height(), 0.01f)
            assertEquals(66f, lay.modeTabs.height(), 0.01f)
            for (i in 0..1) {
                val r = lay.tabs[i]
                assertEquals(UtilityLayout.TAB_H, r.height(), 0.01f)
                assertEquals(54f, r.height(), 0.01f)
                assertTrue("tab$i 在药丸内", r.top >= lay.modeTabs.top && r.bottom <= lay.modeTabs.bottom)
                assertTrue("tab$i 在药丸内", r.left >= lay.modeTabs.left && r.right <= lay.modeTabs.right)
                assertTrue("tab$i 在顶栏带内", r.top >= lay.headTop && r.bottom <= lay.dividerY)
                assertEquals(UtilityLayout.TAB_LABELS[i], if (i == 0) "触控板" else "软键盘")
                assertEquals(i, lay.hitTab(r.centerX(), r.centerY()))
            }
            // 两段等宽、同高、间距 5
            assertEquals(UtilityLayout.MODE_GAP, lay.tabs[1].left - lay.tabs[0].right, 0.01f)
            assertEquals(lay.tabs[0].width(), lay.tabs[1].width(), 0.01f)
            assertEquals(lay.tabs[0].top, lay.tabs[1].top, 0.01f)
            // 中段药丸夹在左侧标题栈与右侧按钮组之间
            assertTrue("切换药丸不压标题栈", lay.modeTabs.left > lay.targetPill.right)
            assertTrue("切换药丸不压右列按钮", lay.modeTabs.right < lay.themeBtn.left)

            // 左品牌标 32..80，右列「主题色 / 日夜 / 返回控制台」右对齐
            assertEquals(UtilityLayout.BRAND_SIZE, lay.brandMark.width(), 0.01f)
            assertEquals(lay.bodyL, lay.brandMark.left, 0.01f)
            assertEquals(lay.bodyL + UtilityLayout.BRAND_SIZE, lay.brandMark.right, 0.01f)
            assertTrue("品牌标在顶栏带内", lay.brandMark.top >= lay.headTop && lay.brandMark.bottom <= lay.dividerY)
            assertEquals(lay.bodyR, lay.backConsoleBtn.right, 0.01f)
            assertEquals(UtilityLayout.PILL_H, lay.backConsoleBtn.height(), 0.01f)
            assertEquals(UtilityLayout.PILL_H, lay.themeBtn.height(), 0.01f)
            assertEquals(UtilityLayout.MOON_SIZE, lay.moonBtn.width(), 0.01f)
            assertEquals(lay.backConsoleBtn.left - UtilityLayout.ACTION_GAP, lay.moonBtn.right, 0.01f)
            assertEquals(lay.moonBtn.left - UtilityLayout.ACTION_GAP, lay.themeBtn.right, 0.01f)
            assertEquals(UtilityLayout.HIT_MOON_BTN, lay.hitTop(lay.moonBtn.centerX(), lay.moonBtn.centerY()))
            assertEquals(UtilityLayout.HIT_THEME_BTN, lay.hitTop(lay.themeBtn.centerX(), lay.themeBtn.centerY()))
            assertEquals(UtilityLayout.HIT_BACK_CONSOLE, lay.hitTop(lay.backConsoleBtn.centerX(), lay.backConsoleBtn.centerY()))
            assertFalse(lay.hitTab(60f, 140f) >= 0)
        }
    }

    @Test
    fun padTab_geometryAndHitTesting() {
        val lay = build(0)
        assertTrue(lay.keys.isEmpty())

        // 左侧 796 宽主区（32..828）+ 内嵌光学触控区（54..806 × 184..862）
        assertEquals(lay.bodyL, lay.padCard.left, 0.01f)
        assertEquals(lay.bodyL + UtilityLayout.PAD_W, lay.padCard.right, 0.01f)
        assertEquals(828f, lay.padCard.right, 0.01f)
        assertEquals(lay.bodyTop, lay.padCard.top, 0.01f)
        assertEquals(110f, lay.padCard.top, 0.01f)
        assertEquals(lay.contentBottom, lay.padCard.bottom, 0.01f)
        assertEquals(936f, lay.padCard.bottom, 0.01f)
        assertEquals(lay.padCard.left + UtilityLayout.CARD_INNER_X, lay.padSurface.left, 0.01f)
        assertEquals(54f, lay.padSurface.left, 0.01f)
        assertEquals(lay.padCard.right - UtilityLayout.CARD_INNER_X, lay.padSurface.right, 0.01f)
        assertEquals(806f, lay.padSurface.right, 0.01f)
        assertEquals(
            lay.padCard.top + UtilityLayout.CARD_INNER_Y + UtilityLayout.PAD_HEAD_H + UtilityLayout.PAD_GAP,
            lay.padSurface.top,
            0.01f,
        )
        assertEquals(184f, lay.padSurface.top, 0.01f)
        assertEquals(862f, lay.padSurface.bottom, 0.01f)
        assertTrue(lay.padSurface.left > lay.padCard.left)
        assertTrue(lay.padSurface.right < lay.padCard.right)
        assertTrue(lay.padSurface.top > lay.padCard.top)
        assertTrue(lay.padSurface.bottom < lay.padCard.bottom)
        assertTrue(lay.padHeadBaseline in lay.padCard.top..lay.padSurface.top)
        assertTrue(lay.padFootBaseline in lay.padSurface.bottom..lay.padCard.bottom)

        // 右列三块卡片（848..1248）自上而下、互不重叠，且都收在内容边距内
        assertTrue(lay.padLeft.left > lay.padCard.right)
        assertEquals(lay.padCard.right + UtilityLayout.SIDE_GAP, lay.optionsCard.left, 0.01f)
        assertEquals(848f, lay.padLeft.left - UtilityLayout.SIDE_PAD_X, 0.01f)
        assertEquals(lay.bodyR - UtilityLayout.CARD_PAD, lay.padRight.right, 0.01f)
        assertEquals(lay.padLeft.top, lay.padRight.top, 0.01f)
        assertEquals(UtilityLayout.BTN_H, lay.padLeft.height(), 0.01f)
        // 左右键并排等宽
        assertEquals(lay.padLeft.width(), lay.padRight.width(), 0.01f)
        assertTrue(lay.padRight.left > lay.padLeft.right)
        assertTrue(lay.optionsCard.top > lay.padLeft.bottom)
        assertEquals(lay.bodyR, lay.optionsCard.right, 0.01f)
        // 第三块是「上屏快捷导航」卡（吃掉剩余高度至 936）
        assertTrue(lay.navCard.top > lay.optionsCard.bottom)
        assertEquals(lay.contentBottom, lay.navCard.bottom, 0.01f)
        assertEquals(lay.bodyR, lay.navCard.right, 0.01f)
        // 四宫格：左右并排、上下两行，互不重叠且都在卡内
        assertTrue(lay.upperHome.left > lay.upperBack.right)
        assertTrue(lay.upperRecents.top > lay.upperBack.bottom)
        assertTrue(lay.upperShot.left > lay.upperRecents.right)
        assertEquals(lay.upperBack.top, lay.upperHome.top, 0.01f)
        assertEquals(lay.upperRecents.bottom, lay.upperShot.bottom, 0.01f)
        assertTrue(lay.upperBack.top >= lay.navCard.top)
        assertTrue(lay.upperShot.bottom <= lay.navCard.bottom)
        // 旧「手势速查卡」已下线，保留零矩形
        assertEquals(0f, lay.gestureCard.width(), 0.01f)
        for (i in 0..3) assertEquals(0f, lay.gestureRows[i].width(), 0.01f)

        // 指针速度分段：3 段等高端点相接，且整组不出卡片
        val segTop = lay.speedButtons[0].rect.top
        for (i in 0..2) {
            val r = lay.speedButtons[i].rect
            assertEquals(UtilityLayout.SEG_H, r.height(), 0.01f)
            assertEquals(52f, r.height(), 0.01f)
            assertEquals(segTop, r.top, 0.01f)
            assertEquals(i, lay.speedButtons[i].value)
            assertTrue(r.left >= lay.optionsCard.left)
            assertTrue(r.right <= lay.optionsCard.right)
            assertTrue(r.top >= lay.optionsCard.top)
            assertTrue(r.bottom <= lay.optionsCard.bottom)
        }
        for (i in 1..2) assertEquals(lay.speedButtons[i - 1].rect.right, lay.speedButtons[i].rect.left, 0.01f)
        assertEquals(UtilityLayout.SEG_W, lay.speedButtons[2].rect.right - lay.speedButtons[0].rect.left, 0.01f)

        val hit = UtilityLayout.Hit()
        fun hitAt(r: BRect): Boolean = lay.hitPad(r.centerX(), r.centerY(), hit)
        assertTrue(hitAt(lay.padSurface))
        assertEquals(UtilityLayout.HIT_PAD_SURFACE, hit.kind)
        assertTrue(hitAt(lay.padLeft))
        assertEquals(UtilityLayout.HIT_PAD_LEFT, hit.kind)
        assertTrue(hitAt(lay.padRight))
        assertEquals(UtilityLayout.HIT_PAD_RIGHT, hit.kind)
        assertTrue(hitAt(lay.midBtn))
        assertEquals(UtilityLayout.HIT_MID_CLICK, hit.kind)
        assertTrue(hitAt(lay.centerBtn))
        assertEquals(UtilityLayout.HIT_CENTER_PTR, hit.kind)
        for (i in 0..2) {
            assertTrue(hitAt(lay.speedButtons[i].rect))
            assertEquals(UtilityLayout.HIT_PAD_SPEED, hit.kind)
            assertEquals(i, hit.value)
        }
        assertTrue(hitAt(lay.naturalRect))
        assertEquals(UtilityLayout.HIT_PAD_NATURAL, hit.kind)
        assertTrue(hitAt(lay.hapticRect))
        assertEquals(UtilityLayout.HIT_PAD_HAPTIC, hit.kind)
        assertTrue(hitAt(lay.upperBack))
        assertEquals(UtilityLayout.HIT_UPPER_BACK, hit.kind)
        assertTrue(hitAt(lay.upperHome))
        assertEquals(UtilityLayout.HIT_UPPER_HOME, hit.kind)
        assertTrue(hitAt(lay.upperRecents))
        assertEquals(UtilityLayout.HIT_UPPER_RECENTS, hit.kind)
        assertTrue(hitAt(lay.upperShot))
        assertEquals(UtilityLayout.HIT_UPPER_SHOT, hit.kind)
        assertTrue(lay.naturalRect.top > lay.speedButtons[0].rect.bottom)
        assertTrue(lay.hapticRect.top > lay.naturalRect.bottom)
        // 手势卡与页头都不参与触控板命中
        assertFalse(lay.hitPad(lay.gestureRows[1].centerX(), lay.gestureRows[1].centerY(), hit))
        assertFalse(lay.hitPad(1270f, 950f, hit))
        assertFalse(lay.hitPad(60f, 120f, hit))
    }

    @Test
    fun keyboardTab_allKeysInsideDeckAndHitTesting() {
        val lay = build(1)
        assertEquals(55, lay.keys.size)
        // 键盘页不应留下触控板卡片状态
        assertEquals(0f, lay.padCard.width(), 0.01f)
        assertEquals(0f, lay.gestureCard.width(), 0.01f)
        // 键盘底盘：主体宽 32..1248，y 240..936
        assertEquals(lay.bodyL, lay.kbDeck.left, 0.01f)
        assertEquals(lay.bodyR, lay.kbDeck.right, 0.01f)
        assertEquals(1248f, lay.kbDeck.right, 0.01f)
        assertEquals(240f, lay.kbDeck.top, 0.01f)
        assertEquals(lay.contentBottom, lay.kbDeck.bottom, 0.01f)
        assertEquals(936f, lay.kbDeck.bottom, 0.01f)

        // 顶部读数条 + 清空胶囊（独立于键盘底盘之上，互不重叠）
        assertEquals(UtilityLayout.READ_H, lay.kbReadout.height(), 0.01f)
        assertEquals(112f, lay.kbReadout.height(), 0.01f)
        assertEquals(lay.bodyTop, lay.kbReadout.top, 0.01f)
        assertEquals(110f, lay.kbReadout.top, 0.01f)
        assertEquals(lay.kbReadout.bottom + UtilityLayout.DECK_GAP, lay.kbDeck.top, 0.01f)
        assertEquals(lay.kbReadout.bottom, lay.kbClear.bottom, 0.01f)
        assertTrue(lay.kbClear.left > lay.kbReadout.right)
        assertEquals(lay.kbDeck.right, lay.kbClear.right, 0.01f)
        assertEquals(UtilityLayout.CLEAR_W, lay.kbClear.width(), 0.01f)
        assertEquals(UtilityLayout.SEND_W, lay.kbSend.width(), 0.01f)
        assertEquals(UtilityLayout.HIT_KB_SEND, lay.hitKbAction(lay.kbSend.centerX(), lay.kbSend.centerY()))
        assertEquals(UtilityLayout.HIT_KB_CLEAR, lay.hitKbAction(lay.kbClear.centerX(), lay.kbClear.centerY()))

        // 键阵：5 行 × 12 列网格（末行 7 键），行高 (660 − 4×12) / 5 = 122.4
        assertTrue(lay.kbRows.top > lay.kbReadout.bottom)
        assertTrue(lay.kbRows.bottom <= lay.kbDeck.bottom)
        val expectRowH = (lay.kbRows.height() - UtilityLayout.DECK_GAP_Y * 4f) / 5f
        assertEquals(122.4f, expectRowH, 0.01f)
        val rows = IntArray(5)
        for (k in lay.keys) {
            val r = k.rect
            val idx = ((r.centerY() - lay.kbRows.top) / (r.height() + UtilityLayout.KEY_GAP_Y)).toInt()
            if (idx in 0..4) rows[idx]++
        }
        assertEquals(listOf(12, 12, 12, 12, 7), rows.toList())

        val ids = lay.keys.map { it.id }.toSet()
        assertEquals(55, ids.size)
        for (need in listOf("ESC", "BACK", "TAB", "CAPS", "SHIFT", "ENTER", "CTRL", "ALT", "SPACE",
            "LEFT", "UP", "DOWN", "RIGHT", "\\", ";", ",", ".", "/", "Q", "M", "0")) {
            assertTrue("missing $need", need in ids)
        }
        // 55 键全尺寸键盘不再包含撇号键
        assertFalse("'" in ids)
        assertEquals(UtilityLayout.KEY_PRIMARY, lay.keys.first { it.id == "ENTER" }.style)
        assertEquals(UtilityLayout.KEY_DARK, lay.keys.first { it.id == "SHIFT" }.style)
        assertEquals(UtilityLayout.KEY_DARK, lay.keys.first { it.id == "BACK" }.style)
        assertEquals(UtilityLayout.KEY_LIGHT, lay.keys.first { it.id == "Q" }.style)
        // 修饰键可锁定
        for (m in listOf("SHIFT", "CAPS", "CTRL", "ALT")) assertTrue(UtilityLayout.isModifier(m))
        assertFalse(UtilityLayout.isModifier("A"))

        // 每个键在键阵内、互不重叠，且中心命中自己（五分行高 122.4）
        for (i in lay.keys.indices) {
            val k = lay.keys[i]
            val r = k.rect
            assertTrue(k.id + " w", r.width() > 20f)
            assertEquals(k.id + " h", expectRowH, r.height(), 0.01f)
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

    @Test
    fun switchingTab_clearsPreviousGeometry() {
        val lay = UtilityLayout()
        lay.build(1280f, 960f, 0, measure)
        assertTrue(lay.padCard.width() > 0f)
        lay.build(1280f, 960f, 1, measure)
        assertTrue(lay.padCard.width() == 0f)
        assertTrue(lay.keys.isNotEmpty())
        lay.build(1280f, 960f, 0, measure)
        assertTrue(lay.keys.isEmpty())
        assertTrue(lay.kbDeck.width() == 0f)
        assertTrue(lay.padCard.width() > 0f)
    }
}
