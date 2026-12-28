package com.sour.duoglide.gesture

import kotlin.math.abs
import kotlin.math.max

/**
 * 手势相关的纯数学（可 JVM 单测），与 Android View 无关。
 * 位移单位为 px（设备像素），速度单位为 px/s 或 dp/s（方法名注明）。
 */
object GestureMath {

    /** 顶部下拉：松手时进度达到该值即吸附展开。 */
    const val TOP_OPEN_THRESHOLD = 0.186f

    /** 顶部下拉：向下速度超过该阈值（dp/s）即吸附展开。 */
    const val TOP_FLING_VELOCITY_DP = 900f

    /** 底部上滑：越过阈值后，位移容差（dp，相对于越过阈值时的位置）。 */
    const val HOLD_TOLERANCE_DP = 8f

    /** 底部上滑并按住：hold 判定时长。 */
    const val HOLD_DURATION_MS = 180L

    /** 底部快速上滑（不按住）：向上速度超过该阈值（dp/s）视为快速上滑。 */
    const val QUICK_UP_VELOCITY_DP = 500f

    /** 轻点判定的最长按下时长（ms）。 */
    const val TAP_TIMEOUT_MS = 260L

    /**
     * 顶部下拉进度：`clamp((dy - slop) / (settleHeight - slop), 0, 1)`。
     * @param dyPx 手指相对按下点的向下位移（px）
     */
    fun topProgress(dyPx: Float, slopPx: Float, settleHeightPx: Float): Float {
        val denom = max(1f, settleHeightPx - slopPx)
        return ((dyPx - slopPx) / denom).coerceIn(0f, 1f)
    }

    /** 动画途中重新按下时从当前位置继续，拖动距离与面板位移一致。 */
    fun dragTop(start: Float, dy: Float, slop: Float, height: Float): Float {
        val delta = topProgress(abs(dy), slop, height + slop)
        return (start + if (dy < 0f) -delta else delta).coerceIn(0f, 1f)
    }

    /** 面板位移：progress 0 → -panelHeight（完全隐藏），1 → 0（完全展开）。 */
    fun panelTranslateY(progress: Float, panelHeightPx: Float): Float =
        (progress.coerceIn(0f, 1f) - 1f) * panelHeightPx

    /**
     * 底部上滑阈值：默认 48dp 或 15% 屏高，取较大值。
     */
    fun bottomThresholdPx(screenHeightPx: Float, density: Float): Float =
        max(48f * density, screenHeightPx * 0.15f)

    /** 底部上滑阶段进度（0..1，到达 1 即越过阈值进入 hold）。 */
    fun bottomDragProgress(dyUpPx: Float, slopPx: Float, thresholdPx: Float): Float {
        val denom = max(1f, thresholdPx - slopPx)
        return ((dyUpPx - slopPx) / denom).coerceIn(0f, 1f)
    }

    /** hold 充能进度（0..1）。 */
    fun holdProgress(elapsedMs: Long, holdMs: Long = HOLD_DURATION_MS): Float =
        (elapsedMs.toFloat() / holdMs.coerceAtLeast(1L)).coerceIn(0f, 1f)

    /** 轻点判定：时长不超过 [TAP_TIMEOUT_MS] 且位移不超过 touch slop。 */
    fun isTap(
        downX: Float,
        downY: Float,
        upX: Float,
        upY: Float,
        durationMs: Long,
        slopPx: Float,
    ): Boolean =
        durationMs <= TAP_TIMEOUT_MS &&
            abs(upX - downX) <= slopPx &&
            abs(upY - downY) <= slopPx

    /** 顶部下拉松手后是否应吸附展开。 */
    fun shouldOpenTop(progress: Float, downVelocityPxPerSec: Float, density: Float): Boolean =
        downVelocityPxPerSec > -TOP_FLING_VELOCITY_DP * density && (progress >= TOP_OPEN_THRESHOLD || downVelocityPxPerSec >= TOP_FLING_VELOCITY_DP * density)

    /** 底部拖拽阶段松手时是否应执行「快速上滑」动作。 */
    fun isQuickSwipeUp(
        crossedThreshold: Boolean,
        upVelocityPxPerSec: Float,
        density: Float,
    ): Boolean = crossedThreshold || upVelocityPxPerSec >= QUICK_UP_VELOCITY_DP * density

    /** 底部 hold 阶段：当前手指位置是否仍可接受（未超出容差且未滑回阈值以下）。 */
    fun isWithinHoldTolerance(
        currentY: Float,
        anchorY: Float,
        tolerancePx: Float,
        dyUpPx: Float,
        thresholdPx: Float,
    ): Boolean = abs(currentY - anchorY) <= tolerancePx && dyUpPx >= thresholdPx
}
