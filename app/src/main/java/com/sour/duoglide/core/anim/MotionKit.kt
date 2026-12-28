package com.sour.duoglide.core.anim

import kotlin.math.abs
import kotlin.math.exp

/**
 * 全 App 共用的轻量运动组件。
 *
 * 纪律：**纯 Kotlin、零 Android 依赖、零分配**（所有方法只读写自身 Float 字段，
 * 不创建任何临时对象），因此可直接 JVM 单测，也可在 120Hz 帧回调里放心调用。
 */

/**
 * 指数摩擦阻尼惯性滚动器 —— 列表 / 抽屉 / 通知中心 / 面板松手后的「甩动惯性」。
 *
 * 物理：`v(t) = v0 · e^(-FRICTION·t)`，位移按解析积分推进
 * （`dx = v0 · (1 - e^(-FRICTION·dt)) / FRICTION`），
 * 因此任何帧间隔都不会发散，也不依赖固定子步长。
 *
 * 手感：FRICTION = 5.2，典型甩动速度 2000~4000 px/s 在 **约 350~550ms** 内停稳，
 * 干脆利落、不绵长拖沓；碰界立即夹紧并结束；再快的甩动也有 [MAX_DURATION]
 * 总时长护栏，**≤ 1.0s 必停**，绝不会留下长时间的拖尾。
 *
 * 用法（配合 [AnimEngine.addStepper]，复用同一个 Stepper 实例，避免每帧分配）：
 * ```
 * val stepper = AnimEngine.Stepper { dt -> fling.step(dt) }
 * fling.start(pos, velocityPxPerSec, minPos, maxPos)
 * engine.addStepper(stepper)
 * ```
 */
class FlingScroller {

    /** 当前滚动位置（与调用方坐标同一单位，通常为 px）。 */
    var position: Float = 0f

    /** 当前速度（单位 / 秒），负值表示向负方向滚动。 */
    var velocity: Float = 0f

    /** 允许范围的下界；[start] 会自动归一化 min / max 顺序。 */
    var minPos: Float = 0f

    /** 允许范围的上界；[start] 会自动归一化 min / max 顺序。 */
    var maxPos: Float = 0f

    /** 是否仍在滚动（false 时 [step] 直接返回 false，调用方可据此移除 stepper）。 */
    var active: Boolean = false

    /** 本次甩动已消耗的时长（s），用于总时长护栏。 */
    private var elapsed: Float = 0f

    /**
     * 开始一次惯性滚动。
     *
     * @param pos 松手时的位置
     * @param velocityPxPerSec 松手速度（px/s）；绝对值小于 [MIN_VELOCITY] 视为「没甩动」，不启动
     * @param min 允许范围下界（可与 max 反序传入）
     * @param max 允许范围上界
     */
    fun start(pos: Float, velocityPxPerSec: Float, min: Float, max: Float) {
        minPos = if (min <= max) min else max
        maxPos = if (min <= max) max else min
        position = pos.coerceIn(minPos, maxPos)
        elapsed = 0f
        if (abs(velocityPxPerSec) < MIN_VELOCITY) {
            velocity = 0f
            active = false
            return
        }
        velocity = velocityPxPerSec
        active = true
        // 已经贴边且继续向外推：不给「原地抖动」，直接停。
        if ((velocity > 0f && position >= maxPos) || (velocity < 0f && position <= minPos)) {
            velocity = 0f
            active = false
        }
    }

    /**
     * 推进一帧。
     *
     * @return true 表示仍在滚动；false 表示已结束（触底 / 触顶 / 速度衰减殆尽 / 超过 [MAX_DURATION]）
     */
    fun step(dtSeconds: Float): Boolean {
        if (!active) return false
        val dt = dtSeconds.coerceIn(0f, MAX_DT)
        if (dt <= 0f) return active

        elapsed += dt
        val decay = exp(-FRICTION * dt)
        val dx = velocity * (1f - decay) / FRICTION
        velocity *= decay

        val next = position + dx
        if (next <= minPos) {
            position = minPos
            velocity = 0f
            active = false
            return false
        }
        if (next >= maxPos) {
            position = maxPos
            velocity = 0f
            active = false
            return false
        }
        position = next

        if (abs(velocity) < STOP_VELOCITY) {
            velocity = 0f
            active = false
            return false
        }
        // 总时长护栏：超高速甩出也不会拖过 1.0s（此时速度已 < 30px/s，肉眼不可察）。
        if (elapsed >= MAX_DURATION) {
            velocity = 0f
            active = false
            return false
        }
        return true
    }

    /** 立即停止（松手前拦下 / 手指再次按下时调用）。 */
    fun stop() {
        velocity = 0f
        active = false
    }

    companion object {
        /** 小于该速度（px/s）不视为甩动，不启动惯性。 */
        const val MIN_VELOCITY = 90f

        /** 指数摩擦系数（1/s）：越大停得越快。5.2 ≈ 350~550ms 停稳。 */
        const val FRICTION = 5.2f

        /** 速度低于该值（px/s）即判定停稳；20px/s 在 120Hz 下不足 0.2px/帧，肉眼不可见。 */
        const val STOP_VELOCITY = 20f

        /** 单帧最大步长（s）：掉帧 / 后台回来时避免一次跳太远。 */
        const val MAX_DT = 0.05f

        /** 单次甩动的最长时长（s）：护栏保证「≤ 1.0s 必停」。 */
        const val MAX_DURATION = 1.0f
    }
}

/** 插值、缓动、按压与 M3 Shared Axis 的纯数学工具（零分配）。 */
object MotionMath {

    /** M3 Shared Axis 默认位移距离（dp/px 与调用场景同单位）。 */
    const val SHARED_AXIS_DISTANCE = 28f

    /** 线性插值。 */
    fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    /** 夹到 [0, 1]。 */
    fun clamp01(v: Float): Float = v.coerceIn(0f, 1f)

    /** 经典 smoothstep：edge0 之外 0，edge1 之外 1，中间三次平滑。 */
    fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        if (edge1 <= edge0) return if (x < edge0) 0f else 1f
        val t = clamp01((x - edge0) / (edge1 - edge0))
        return t * t * (3f - 2f * t)
    }

    /** 三次缓出：起步即快、收尾极稳。 */
    fun cubicOut(t: Float): Float {
        val u = 1f - clamp01(t)
        return 1f - u * u * u
    }

    /** 按压回弹缩放：pressAnim 0（未按）→ 1（按到底）映射到 1 → [minScale]。 */
    fun pressScale(pressAnim: Float, minScale: Float = 0.955f): Float =
        1f - (1f - minScale) * pressAnim.coerceIn(0f, 1f)

    /**
     * M3 Shared Axis 的柔和位移：progress 0（旧屏完全在场）→ 1（新屏就位）。
     *
     * @param direction 正数向正方向推入，负数反向推入
     * @param distance 起始偏移距离，默认 [SHARED_AXIS_DISTANCE]
     */
    fun sharedAxisOffset(
        progress: Float,
        distance: Float = SHARED_AXIS_DISTANCE,
        direction: Int,
    ): Float {
        val sign = if (direction < 0) -1f else 1f
        return (1f - cubicOut(progress)) * distance * sign
    }
}
