package com.sour.duoglide.core.anim

import android.view.Choreographer

/**
 * Choreographer 帧驱动的自研动画引擎。
 *
 * 约束（第 8.1 节）：
 * - 只有动画进行中才注册帧回调；静止后立即注销，**静止时零帧回调**。
 * - 支持打断：从当前呈现值 `value` 与当前速度 `velocity` 出发改目标（retarget），无跳变。
 * - 系统关闭动画（ANIMATOR_DURATION_SCALE == 0）时直接跳到终态。
 *
 * 仅主线程调用。
 */
class AnimEngine {

    fun interface Update {
        fun onUpdate(value: Float)
    }

    fun interface End {
        fun onEnd(value: Float)
    }

    class Anim internal constructor(
        start: Float,
        target: Float,
        preset: SpringPreset,
        initialVelocity: Float,
        update: Update?,
        end: End?,
    ) {
        var value: Float = start
            internal set
        var velocity: Float = initialVelocity
            internal set
        internal var target: Float = target
        internal var preset: SpringPreset = preset
        internal var solver: SpringSolver = SpringSolver(preset.config)
        internal var update: Update? = update
        internal var end: End? = end
        internal var lastNanos: Long = 0L
        internal var active: Boolean = true

        val isActive: Boolean get() = active
    }

    private val choreographer: Choreographer = Choreographer.getInstance()
    private val anims = ArrayList<Anim>(4)
    private var scheduled = false

    /** 系统是否允许动画（duration scale != 0）。由持有者随系统设置更新。 */
    var animationsEnabled: Boolean = true

    /** 累计调度过的帧数，仅用于性能验证与单测观察（静止时不应增长）。 */
    var frameCount: Long = 0L
        private set

    val hasActiveAnimations: Boolean get() = anims.isNotEmpty()

    fun animate(
        start: Float,
        target: Float,
        preset: SpringPreset,
        initialVelocity: Float = 0f,
        update: Update? = null,
        end: End? = null,
    ): Anim {
        val anim = Anim(start, target, preset, initialVelocity, update, end)
        if (!animationsEnabled) {
            anim.value = target
            anim.velocity = 0f
            anim.active = false
            update?.onUpdate(target)
            end?.onEnd(target)
            return anim
        }
        anims.add(anim)
        schedule()
        return anim
    }

    /** 从当前呈现值与当前速度改目标（可打断、无跳变）。 */
    fun retarget(
        anim: Anim,
        target: Float,
        preset: SpringPreset = anim.preset,
        velocity: Float = anim.velocity,
        update: Update? = anim.update,
        end: End? = anim.end,
    ) {
        anim.target = target
        anim.preset = preset
        anim.solver = SpringSolver(preset.config)
        anim.velocity = velocity
        anim.update = update
        anim.end = end
        anim.lastNanos = 0L
        if (!animationsEnabled) {
            anim.value = target
            anim.velocity = 0f
            anim.active = false
            anims.remove(anim)
            update?.onUpdate(target)
            end?.onEnd(target)
            return
        }
        if (!anim.active) {
            anim.active = true
            anims.add(anim)
        }
        schedule()
    }

    /** 直接跳到终态（无动画）。 */
    fun snap(anim: Anim, target: Float) {
        anim.value = target
        anim.velocity = 0f
        anim.target = target
        anim.active = false
        anims.remove(anim)
        anim.update?.onUpdate(target)
        anim.end?.onEnd(target)
    }

    fun cancel(anim: Anim) {
        anim.active = false
        anim.value = anim.target
        anim.velocity = 0f
        anims.remove(anim)
    }

    fun cancelAll() {
        for (a in anims) {
            a.active = false
            a.velocity = 0f
        }
        anims.clear()
    }

    private fun schedule() {
        if (scheduled || anims.isEmpty() || !animationsEnabled) return
        scheduled = true
        choreographer.postFrameCallback(frameCallback)
    }

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            scheduled = false
            frameCount++
            var i = 0
            while (i < anims.size) {
                val a = anims[i]
                if (!a.active) {
                    anims.removeAt(i)
                    continue
                }
                val dt = if (a.lastNanos == 0L) {
                    FIRST_FRAME_DT
                } else {
                    ((frameTimeNanos - a.lastNanos) / 1_000_000_000f).coerceIn(0.001f, SpringSolver.MAX_FRAME)
                }
                a.lastNanos = frameTimeNanos
                val st = a.solver.step(a.value, a.velocity, a.target, dt)
                a.value = st.value
                a.velocity = st.velocity
                a.update?.onUpdate(st.value)
                if (st.settled) {
                    a.active = false
                    anims.removeAt(i)
                    a.end?.onEnd(a.value)
                } else {
                    i++
                }
            }
            if (anims.isNotEmpty()) schedule()
        }
    }

    private companion object {
        const val FIRST_FRAME_DT = 0.008f
    }
}
