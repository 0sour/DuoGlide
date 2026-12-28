package com.sour.duoglide.core.anim

import android.content.Context
import android.provider.Settings
import android.view.Choreographer

/**
 * Choreographer 帧驱动的自研动画引擎。
 *
 * 约束（第 8.1 节）：
 * - 只有动画进行中才注册帧回调；静止后立即注销，**静止时零帧回调**。
 * - 支持打断：从当前呈现值 `value` 与当前速度 `velocity` 出发改目标（retarget），无跳变。
 * - 系统关闭动画（ANIMATOR_DURATION_SCALE == 0）时直接跳到终态。
 * - 稳定态零分配：`to()` 复用同一个 [Anim] 对象，`retarget()` 在预设不变时复用求解器。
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

    /**
     * 轻量帧循环接口（[FlingScroller] 等惯性 / 逐帧模拟用）。
     *
     * [onStep] 返回 `true` 继续下一帧，返回 `false` 立即结束并自动从引擎移除；
     * 全部 stepper 结束后与动画一样立刻注销 Choreographer 回调（静止零唤醒）。
     */
    fun interface Stepper {
        fun onStep(dtSeconds: Float): Boolean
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
    private val steppers = ArrayList<Stepper>(2)
    private var scheduled = false
    private var lastFrameNanos = 0L

    /** 系统是否允许动画（duration scale != 0）。由持有者随系统设置更新。 */
    var animationsEnabled: Boolean = true

    /** 累计调度过的帧数，仅用于性能验证与单测观察（静止时不应增长）。 */
    var frameCount: Long = 0L
        private set

    val hasActiveAnimations: Boolean get() = anims.isNotEmpty() || steppers.isNotEmpty()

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

    /**
     * 无缝驱动一个可空 [Anim] 槽位：存在则 [retarget]（继承速度，打断无跳变），
     * 否则新建。
     *
     * 稳定态 **零分配**：同一个槽位连点 100 次只会返回同一个 [Anim] 实例。
     * 若槽位已停在旧终态（`active == false`），先把呈现值重置为本次的 [from]，
     * 使终态 → 新起点之间也不会出现一帧闪跳。
     */
    fun to(
        current: Anim?,
        from: Float,
        target: Float,
        preset: SpringPreset,
        initialVelocity: Float = 0f,
        update: Update? = null,
        end: End? = null,
    ): Anim {
        if (current == null) {
            return animate(from, target, preset, initialVelocity, update, end)
        }
        if (!current.active) current.value = from
        retarget(
            current,
            target,
            preset,
            velocity = if (current.active) current.velocity else initialVelocity,
            update = update,
            end = end,
        )
        return current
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
        // 求解器本身无状态：预设不变时直接复用，避免每次打断都分配新对象。
        if (anim.preset !== preset) {
            anim.preset = preset
            anim.solver = SpringSolver(preset.config)
        }
        anim.velocity = velocity
        anim.update = update
        anim.end = end
        anim.lastNanos = 0L
        if (!animationsEnabled) {
            anim.value = target
            anim.velocity = 0f
            anim.active = false
            anims.remove(anim)
            unscheduleIfIdle()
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
        unscheduleIfIdle()
        anim.update?.onUpdate(target)
        anim.end?.onEnd(target)
    }

    fun cancel(anim: Anim) {
        anim.active = false
        anim.value = anim.target
        anim.velocity = 0f
        anims.remove(anim)
        unscheduleIfIdle()
    }

    /**
     * 取消全部动画与逐帧 stepper，并 **立即注销** 已注册的帧回调，
     * 保证静止瞬间不会再有一次多余的 Choreographer 唤醒。
     */
    fun cancelAll() {
        for (a in anims) {
            a.active = false
            a.velocity = 0f
        }
        anims.clear()
        steppers.clear()
        unschedule()
    }

    /** 注册一个逐帧 stepper（重复注册无副作用）。 */
    fun addStepper(stepper: Stepper) {
        if (!steppers.contains(stepper)) steppers.add(stepper)
        schedule()
    }

    /** 移除一个逐帧 stepper；没有剩余动画时立即注销帧回调。 */
    fun removeStepper(stepper: Stepper) {
        steppers.remove(stepper)
        unscheduleIfIdle()
    }

    /**
     * 读取系统「动画程序时长缩放」并同步 [animationsEnabled]。
     *
     * 关闭动画（scale == 0，Android 上常写作 0.0f）时，除了此后新建动画直接跳终态，
     * 还会把**正在跑的动画立刻收尾**到目标值并注销帧回调 —— 与系统「移除动画」语义一致。
     */
    fun syncSystemScale(context: Context) {
        val enabled = try {
            val scale = Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            )
            scale > 0.01f
        } catch (_: Throwable) {
            true
        }
        animationsEnabled = enabled
        if (!enabled) finishAll()
    }

    /** 把所有在跑的动画瞬间收尾到目标值（系统关闭动画时使用）。 */
    private fun finishAll() {
        // 从尾部弹出：即使回调里又新建了动画，循环也能收敛而不会越界。
        var guard = anims.size
        while (anims.isNotEmpty() && guard-- > 0) {
            val a = anims.removeAt(anims.size - 1)
            a.value = a.target
            a.velocity = 0f
            a.active = false
            a.update?.onUpdate(a.target)
            a.end?.onEnd(a.target)
        }
        steppers.clear()
        unschedule()
    }

    private fun schedule() {
        if (scheduled || !animationsEnabled) return
        if (anims.isEmpty() && steppers.isEmpty()) return
        scheduled = true
        choreographer.postFrameCallback(frameCallback)
    }

    /** 静止时立即注销帧回调：这是「静止零帧回调」的硬保证。 */
    private fun unschedule() {
        if (scheduled) {
            choreographer.removeFrameCallback(frameCallback)
            scheduled = false
        }
        lastFrameNanos = 0L
    }

    private fun unscheduleIfIdle() {
        if (anims.isEmpty() && steppers.isEmpty()) unschedule()
    }

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            scheduled = false
            frameCount++

            val stepperDt = if (lastFrameNanos == 0L) {
                FIRST_FRAME_DT
            } else {
                ((frameTimeNanos - lastFrameNanos) / 1_000_000_000f)
                    .coerceIn(0.001f, SpringSolver.MAX_FRAME)
            }
            lastFrameNanos = frameTimeNanos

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
                    // 回调里可能 cancelAll() / 重新 animate()：先做身份校验再移除，杜绝越界。
                    if (i < anims.size && anims[i] === a) {
                        anims.removeAt(i)
                    } else {
                        i++
                    }
                    a.end?.onEnd(a.value)
                } else {
                    i++
                }
            }

            var j = 0
            while (j < steppers.size) {
                val s = steppers[j]
                val keep = s.onStep(stepperDt)
                if (!keep && j < steppers.size && steppers[j] === s) {
                    steppers.removeAt(j)
                } else {
                    j++
                }
            }

            if (anims.isNotEmpty() || steppers.isNotEmpty()) {
                schedule()
            } else {
                // 静止：不留帧回调，也不留陈旧的时间戳（下次从 FIRST_FRAME_DT 起算）。
                lastFrameNanos = 0L
            }
        }
    }

    private companion object {
        const val FIRST_FRAME_DT = 0.008f
    }
}
