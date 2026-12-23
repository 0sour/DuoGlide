package com.sour.duoglide.core.anim

import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sqrt

/** 弹簧物理参数（质量 = 1）。 */
data class SpringConfig(
    val stiffness: Float,
    val dampingRatio: Float,
)

/**
 * 动画宪章第 8.1 节的三档统一物理参数。
 *
 * 120Hz 步进实测（位置容差 0.003、速度容差 0.1，见 SpringSolver）：
 * - STANDARD 350 / 0.85 → 0→1 约 300ms，过冲约 0.16%
 * - FAST    1800 / 0.9  → 约 175ms，无过冲
 * - CRITICAL 2000 / 1.0 → 约 208ms，无过冲（临界阻尼）
 */
enum class SpringPreset(val config: SpringConfig) {
    /** 面板吸附展开 */
    STANDARD(SpringConfig(350f, 0.85f)),

    /** 磁贴 / 按钮 / 卡片状态、进度条回弹 */
    FAST(SpringConfig(1800f, 0.9f)),

    /** 回弹、取消、收起（临界阻尼，不弹） */
    CRITICAL(SpringConfig(2000f, 1.0f)),
}

/**
 * 质量 = 1 的阻尼弹簧求解器，纯 Kotlin（不依赖 Android），可 JVM 单测。
 *
 * 加速度 a = -stiffness * (x - target) - 2 * ζ * sqrt(stiffness) * v
 * 使用固定子步长（1/240s）半隐式欧拉积分，避免高刚度在大帧间隔下发散。
 */
class SpringSolver(config: SpringConfig) {

    private val stiffness: Float = config.stiffness
    private val damping: Float = 2f * config.dampingRatio * sqrt(config.stiffness)

    data class State(val value: Float, val velocity: Float, val settled: Boolean)

    fun step(value: Float, velocity: Float, target: Float, dtSeconds: Float): State {
        var x = value
        var v = velocity
        var remaining = dtSeconds.coerceIn(0f, MAX_FRAME)
        while (remaining > 0f) {
            val h = min(SUB_STEP, remaining)
            val a = -stiffness * (x - target) - damping * v
            v += a * h
            x += v * h
            remaining -= h
        }
        if (abs(x - target) <= POSITION_EPS && abs(v) <= VELOCITY_EPS) {
            return State(target, 0f, true)
        }
        return State(x, v, false)
    }

    companion object {
        const val SUB_STEP = 1f / 240f
        const val MAX_FRAME = 0.05f

        /** 归一化进度下的位置容差：0.003 × 739px ≈ 2.2px，吸附终态时肉眼不可察。 */
        const val POSITION_EPS = 0.003f

        /** 归一化进度下的速度容差（/s）。 */
        const val VELOCITY_EPS = 0.1f
    }
}
