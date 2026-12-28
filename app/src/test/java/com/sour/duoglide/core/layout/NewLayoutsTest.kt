package com.sour.duoglide.core.layout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 公共顶栏与应用抽屉布局单测。 */
class NewLayoutsTest {

    private val measure: (String, Float, Int) -> Float = { s, size, _ -> s.length * size * 0.72f }

    @Test
    fun topbar_navChipsCloseInsideBounds() {
        val tb = TopbarLayout()
        tb.build(1280f, "96%", "18:41", "12月21日 周一", measure)
        assertEquals(TopbarLayout.CLOSE, tb.close.width(), 0.01f)
        assertEquals(1280f - TopbarLayout.PAD_R, tb.close.right, 0.01f)
        // 三个页导航按 性能 / 控制 / 通知 排列，互不重叠且不与品牌/时钟或右侧操作区重叠
        for (i in 0 until 3) {
            assertTrue(tb.nav[i].left >= tb.navContainer.left)
            assertTrue(tb.nav[i].right <= tb.navContainer.right)
            if (i > 0) assertTrue(tb.nav[i].left > tb.nav[i - 1].right)
            assertTrue(tb.nav[i].left > tb.clockX)
            assertTrue(tb.nav[i].right < tb.samplePill.left)
        }
        val hit = ConsoleLayout.Hit()
        assertEquals(PagerRules.PAGE_PERF, tb.hitNav(tb.nav[0].centerX(), tb.nav[0].centerY(), hit))
        assertEquals(TopbarLayout.HIT_NAV, hit.kind)
        assertEquals(PagerRules.PAGE_CONTROL, tb.hitNav(tb.nav[1].centerX(), tb.nav[1].centerY(), hit))
        assertEquals(PagerRules.PAGE_NOTIFS, tb.hitNav(tb.nav[2].centerX(), tb.nav[2].centerY(), hit))
        assertTrue(tb.hitClose(tb.close.centerX(), tb.close.centerY()))
        assertFalse(tb.hitClose(10f, 10f))
        // 右侧操作区：采样药丸 / 日夜主题按钮 / 关闭按钮 互不重叠
        assertTrue(tb.themeBtn.left > tb.samplePill.right)
        assertTrue(tb.close.left > tb.themeBtn.right)
    }

    @Test
    fun drawer_headerGridFooterAndHits() {
        val lay = DrawerLayout()
        lay.build(1280f, 960f, 6, 30, 16, 14, 30, 0, 0, true, true, false, "", measure)
        assertEquals(DrawerLayout.CLOSE_BTN, lay.close.width(), 0.01f)
        assertTrue(lay.searchBox.right < lay.sortContainer.left)
        assertTrue(lay.sortContainer.right < lay.close.left)
        // 头部：48 品牌标 / 52 月钮 / 52 关闭，筛选胶囊 52 高
        assertEquals(DrawerLayout.LOGO, lay.logo.width(), 0.01f)
        assertEquals(DrawerLayout.MOON_BTN, lay.moonBtn.width(), 0.01f)
        assertEquals(DrawerLayout.MOON_BTN, lay.moonBtn.height(), 0.01f)
        assertEquals(DrawerLayout.SORT_H, lay.sortContainer.height(), 0.01f)
        assertEquals(DrawerLayout.CHIP_H, lay.chips[0].height(), 0.01f)
        assertTrue("筛选胶囊不矮于 48 触控下限", lay.chips[0].height() >= 48f)
        assertTrue(lay.chips[1].left > lay.chips[0].right)
        assertTrue(lay.grid.top > lay.chips[0].bottom)
        assertTrue(lay.grid.top > lay.resetBtn.bottom)
        // 网格单元格 240 高 + 16 间距
        assertEquals(DrawerLayout.CELL_H, lay.cellH, 0.01f)
        assertEquals(240f, lay.cellH, 0.01f)
        // 6 列 30 应用 → 5 行，可滚动
        assertEquals(5, lay.rows)
        assertTrue(lay.maxScroll > 0f)
        // 单元格不重叠
        val a = BRect()
        val b = BRect()
        lay.cellRect(0, 0f, a)
        lay.cellRect(1, 0f, b)
        assertFalse(a.overlaps(b))
        assertTrue(b.left > a.right)
        lay.cellRect(6, 0f, b)
        assertTrue(b.top > a.bottom)
        assertEquals("行间距 16", 16f, b.top - a.bottom, 0.01f)
        // 命中：返回 1 主体 / 2 角标
        lay.cellRect(0, 0f, a)
        val idx = lay.hitGrid(a.centerX(), a.centerY(), 0f, 30, b)
        assertEquals(0, idx)
        assertFalse(lay.hitBadge)
        val idxBadge = lay.hitGrid(a.centerX(), a.bottom - 28f, 0f, 30, b)
        assertEquals(0, idxBadge)
        assertTrue(lay.hitBadge)
        // 底部按钮 / 关闭 / 搜索都落在合理位置
        assertTrue(lay.resetBtn.left > 900f && lay.resetBtn.right <= 1280f - 29f)
    }

    @Test
    fun drawer_keyboardAndPickerLayout() {
        val lay = DrawerLayout()
        lay.build(1280f, 960f, 6, 30, 16, 14, 30, 0, 0, true, true, true, "CA", measure)
        assertTrue(lay.keyboardVisible)
        assertEquals(30, lay.keys.size)
        // M3 键盘面板从 580 到底部，网格裁切到键盘上方
        assertEquals(DrawerLayout.KB_TOP, lay.keyboardPanel.top, 0.01f)
        assertEquals(580f, lay.keyboardPanel.top, 0.01f)
        assertTrue(lay.gridClip.bottom <= DrawerLayout.KB_TOP - 20f + 0.01f)
        assertTrue("键盘面板在网格下方", lay.keyboardPanel.top > lay.grid.top)
        assertTrue("键盘面板在画布内", lay.keyboardPanel.bottom <= 960f)
        val k0 = lay.keys[0]
        assertEquals("Q", k0.label)
        assertTrue(lay.hitKey(k0.rect.centerX(), k0.rect.centerY()) === k0)
        // 键之间不重叠
        for (i in 1 until lay.keys.size) {
            assertFalse(lay.keys[i].rect.overlaps(lay.keys[i - 1].rect))
        }
        // 弹层
        assertEquals(DrawerLayout.PICK_W, lay.pickCard.width(), 0.01f)
        assertEquals(700f, lay.pickCard.width(), 0.01f)
        assertEquals(1280f, lay.pickCard.centerX() * 2f, 1f)
        assertTrue(lay.pickTop.left < lay.pickBottom.left)
        assertTrue(lay.pickBottom.right < lay.pickCard.right)
        assertEquals(DrawerLayout.PICK_H, lay.pickCard.height(), 0.01f)
        assertEquals(344f, lay.pickCard.height(), 0.01f)
        assertTrue("弹层选项在卡内", lay.pickBottom.bottom < lay.pickCard.bottom)
    }
}
