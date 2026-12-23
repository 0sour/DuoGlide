package com.sour.duoglide.core.anim

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * 弹簧求解器单测：验证第 8.1 节三档预设的时长 / 过冲预算，
 * 以及速度继承、打断连续性与大帧间隔稳定性。
 */
class SpringSolverTest {

    private data class Run(
        val settleMs: Int,
        val overshoot: Float,
        val minValue: Float,
        val maxValue: Float,
    )

    /** 以 120Hz 帧步进模拟 AnimEngine（首帧 8ms，之后 1/120s）直到 settled。 */
    private fun run(
        preset: SpringPreset,
        start: Float,
        target: Float,
        initialVelocity: Float = 0f,
        maxFrames: Int = 600,
    ): Run {
        val solver = SpringSolver(preset.config)
        var x = start
        var v = initialVelocity
        var tMs = 0f
        var overshoot = 0f
        var minV = start
        var maxV = start
        val span = target - start
        for (f in 0 until maxFrames) {
            val dt = if (f == 0) 0.008f else 1f / 120f
            tMs += dt * 1000f
            val st = solver.step(x, v, target, dt)
            x = st.value
            v = st.velocity
            minV = minOf(minV, x)
            maxV = maxOf(maxV, x)
            if (span != 0f) {
                val over = (x - target) / span
                if (over > overshoot) overshoot = over
            }
            if (st.settled) {
                assertEquals(target, x, 0f)
                assertEquals(0f, v, 0f)
                return Run(tMs.toInt(), overshoot, minV, maxV)
            }
        }
        throw AssertionError("${preset.name} did not settle within $maxFrames frames (x=$x v=$v)")
    }

    @Test
    fun standard_settlesWithinOpenBudget_withSlightBounce() {
        val r = run(SpringPreset.STANDARD, 0f, 1f)
        assertTrue("STANDARD settle ${r.settleMs}ms should be 240..360ms", r.settleMs in 240..360)
        assertTrue("STANDARD overshoot ${r.overshoot} should be <= 6%", r.overshoot <= 0.06f)
        assertTrue("STANDARD should have a slight visible bounce", r.overshoot > 0.0005f)
    }

    @Test
    fun fast_settlesWithinMicroBudget() {
        val r = run(SpringPreset.FAST, 0f, 1f)
        assertTrue("FAST settle ${r.settleMs}ms should be 100..240ms", r.settleMs in 100..240)
        assertTrue("FAST overshoot ${r.overshoot} should be <= 2%", r.overshoot <= 0.02f)
    }

    @Test
    fun critical_settlesWithinCloseBudget_withoutOvershoot() {
        val r = run(SpringPreset.CRITICAL, 0f, 1f)
        assertTrue("CRITICAL settle ${r.settleMs}ms should be 150..260ms", r.settleMs in 150..260)
        assertTrue("CRITICAL should not overshoot: ${r.overshoot}", r.overshoot <= 0.0001f)
    }

    @Test
    fun critical_closeFromOpen_withoutOvershoot() {
        val r = run(SpringPreset.CRITICAL, 1f, 0f)
        assertTrue("close settle ${r.settleMs}ms should be <= 240ms", r.settleMs <= 240)
        // 收回过程不能反向越过 0
        assertTrue("close should not go below 0: min=${r.minValue}", r.minValue >= -0.0001f)
        assertTrue("close should not rise above 1: max=${r.maxValue}", r.maxValue <= 1.0001f)
    }

    @Test
    fun initialVelocity_isInherited() {
        val rest = run(SpringPreset.STANDARD, 0.4f, 1f)
        val flung = run(SpringPreset.STANDARD, 0.4f, 1f, initialVelocity = 4f)
        assertTrue("flung should settle faster: ${flung.settleMs} vs ${rest.settleMs}", flung.settleMs < rest.settleMs)

        // 第一步必须朝初速度方向继续运动（不是归零重来）
        val solver = SpringSolver(SpringPreset.STANDARD.config)
        val first = solver.step(0.4f, 4f, 1f, 0.008f)
        assertTrue("first step should move forward: ${first.value}", first.value > 0.4f)
    }

    @Test
    fun interrupt_retargetKeepsContinuity() {
        val solverStandard = SpringSolver(SpringPreset.STANDARD.config)
        var x = 0f
        var v = 0f
        repeat(12) { // 约 100ms
            val st = solverStandard.step(x, v, 1f, 1f / 120f)
            x = st.value
            v = st.velocity
        }
        assertTrue("mid-flight value: $x", x > 0.1f && x < 0.95f)

        // 打断并改目标 0：第一帧不能跳到 0 / 不能跳变
        val solverClose = SpringSolver(SpringPreset.CRITICAL.config)
        val st = solverClose.step(x, v, 0f, 0.008f)
        assertTrue("no jump on retarget: ${st.value}", abs(st.value - x) < 0.05f)
        assertEquals(x, st.value, 0.05f)

        // 继续模拟应收敛到 0
        var cx = st.value
        var cv = st.velocity
        var settled = st.settled
        var frames = 0
        while (!settled && frames < 300) {
            val s = solverClose.step(cx, cv, 0f, 1f / 120f)
            cx = s.value
            cv = s.velocity
            settled = s.settled
            frames++
        }
        assertTrue("retargeted close should settle", settled)
        assertEquals(0f, cx, 0f)
    }

    @Test
    fun largeFrameGap_isClampedAndStable() {
        val solver = SpringSolver(SpringPreset.FAST.config)
        val a = solver.step(0f, 0f, 1f, 0.05f)
        val b = SpringSolver(SpringPreset.FAST.config).step(0f, 0f, 1f, 5f) // 超过 MAX_FRAME → 按 0.05s 处理
        assertEquals(a.value, b.value, 1e-6f)
        assertTrue(a.value.isFinite())
        assertTrue("stiff spring with max frame stays bounded: ${a.value}", a.value in 0f..1.5f)
    }
}
