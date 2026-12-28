package com.sour.duoglide.gesture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 手势纯数学单测：覆盖 5.1 / 5.2 的阈值、容差与吸附判定。 */
class GestureMathTest {

    private val slop = 16f
    private val panel = 739f
    private val settle = panel + slop

    @Test
    fun topProgress_isDeadZoneThenOneToOne() {
        assertEquals(0f, GestureMath.topProgress(0f, slop, settle), 0f)
        assertEquals(0f, GestureMath.topProgress(slop, slop, settle), 0f)
        assertEquals(0f, GestureMath.topProgress(-50f, slop, settle), 0f)
        // 1:1 跟手：越过 slop 后每 1px 位移 = 1/panel 进度
        assertEquals(100f / panel, GestureMath.topProgress(slop + 100f, slop, settle), 1e-5f)
        assertEquals(1f, GestureMath.topProgress(slop + panel, slop, settle), 0f)
        assertEquals(1f, GestureMath.topProgress(5000f, slop, settle), 0f)
    }

    @Test
    fun panelTranslateY_mapsZeroToHiddenOneToVisible() {
        assertEquals(-panel, GestureMath.panelTranslateY(0f, panel), 0f)
        assertEquals(0f, GestureMath.panelTranslateY(1f, panel), 0f)
        assertEquals(-panel / 2f, GestureMath.panelTranslateY(0.5f, panel), 0f)
        assertEquals(-panel, GestureMath.panelTranslateY(-3f, panel), 0f)
        assertEquals(0f, GestureMath.panelTranslateY(9f, panel), 0f)
    }

    @Test
    fun bottomThreshold_isLargerOf48dpAnd15Percent() {
        // 1280×960 @ density 2：max(96, 144) = 144px
        assertEquals(144f, GestureMath.bottomThresholdPx(960f, 2f), 0f)
        // 小屏（400px 高，density 2）：max(96, 60) = 96px
        assertEquals(96f, GestureMath.bottomThresholdPx(400f, 2f), 0f)
    }

    @Test
    fun bottomDragProgress_reachesOneAtThreshold() {
        val threshold = 144f
        assertEquals(0f, GestureMath.bottomDragProgress(0f, slop, threshold), 0f)
        assertEquals(0f, GestureMath.bottomDragProgress(slop, slop, threshold), 0f)
        assertEquals(0.5f, GestureMath.bottomDragProgress(slop + (threshold - slop) / 2f, slop, threshold), 1e-5f)
        assertEquals(1f, GestureMath.bottomDragProgress(threshold, slop, threshold), 0f)
        assertEquals(1f, GestureMath.bottomDragProgress(threshold + 200f, slop, threshold), 0f)
    }

    @Test
    fun holdProgress_fillsIn180ms() {
        assertEquals(0f, GestureMath.holdProgress(0L), 0f)
        assertEquals(0.5f, GestureMath.holdProgress(90L), 1e-4f)
        assertEquals(1f, GestureMath.holdProgress(180L), 0f)
        assertEquals(1f, GestureMath.holdProgress(999L), 0f)
        assertEquals(180L, GestureMath.HOLD_DURATION_MS)
    }

    @Test
    fun isTap_requiresShortDurationAndSmallMovement() {
        assertTrue(GestureMath.isTap(100f, 100f, 103f, 98f, 120L, slop))
        assertTrue(GestureMath.isTap(100f, 100f, 100f + slop, 100f, GestureMath.TAP_TIMEOUT_MS, slop))
        assertFalse(GestureMath.isTap(100f, 100f, 100f + slop + 1f, 100f, 100L, slop))
        assertFalse(GestureMath.isTap(100f, 100f, 100f, 100f, GestureMath.TAP_TIMEOUT_MS + 1L, slop))
    }

    @Test
    fun dragTop_tracksFingerAndResumesFromAnimation() {
        assertEquals(0.1f, GestureMath.dragTop(0f, 108f, 8f, 1000f), 1e-5f)
        assertEquals(0.5f, GestureMath.dragTop(0.5f, 4f, 8f, 1000f), 1e-5f)
        assertEquals(0.4f, GestureMath.dragTop(0.5f, -108f, 8f, 1000f), 1e-5f)
    }

    @Test
    fun shouldOpenTop_thresholdOrDownFling() {
        assertFalse(GestureMath.shouldOpenTop(0.6f, -2000f, 2f))
        assertFalse(GestureMath.shouldOpenTop(0.185f, 0f, 2f))
        assertTrue(GestureMath.shouldOpenTop(0.186f, 0f, 2f))
        // 900dp/s × density 2 = 1800px/s
        assertTrue(GestureMath.shouldOpenTop(0.05f, 1800f, 2f))
        assertFalse(GestureMath.shouldOpenTop(0.05f, 1799f, 2f))
        assertFalse(GestureMath.shouldOpenTop(0.05f, -5000f, 2f))
    }

    @Test
    fun isQuickSwipeUp_crossedOrFastFlick() {
        assertTrue(GestureMath.isQuickSwipeUp(true, 0f, 2f))
        // 500dp/s × density 2 = 1000px/s
        assertTrue(GestureMath.isQuickSwipeUp(false, 1000f, 2f))
        assertFalse(GestureMath.isQuickSwipeUp(false, 999f, 2f))
        assertFalse(GestureMath.isQuickSwipeUp(false, 0f, 2f))
    }

    @Test
    fun holdTolerance_allowsSmallJitterOnly() {
        val anchor = 500f
        val tol = 8f * 2f // 8dp @ density 2 = 16px
        val dyUp = 220f
        val threshold = 144f
        assertTrue(GestureMath.isWithinHoldTolerance(508f, anchor, tol, dyUp, threshold))
        assertTrue(GestureMath.isWithinHoldTolerance(484f, anchor, tol, dyUp, threshold))
        assertFalse(GestureMath.isWithinHoldTolerance(517f, anchor, tol, dyUp, threshold))
        assertFalse(GestureMath.isWithinHoldTolerance(483f, anchor, tol, dyUp, threshold))
        // 滑回阈值以下（dyUp < threshold）→ 打断
        assertFalse(GestureMath.isWithinHoldTolerance(500f, anchor, tol, threshold - 1f, threshold))
    }
}
