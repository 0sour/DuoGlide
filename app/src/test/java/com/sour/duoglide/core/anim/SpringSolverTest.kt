package com.sour.duoglide.core.anim

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * 弹簧求解器单测：验证第 8.1 节三档预设的时长 / 过冲预算、
 * Android 16 M3 Expressive 三档新预设、惯性滚动器与运动数学工具，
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

    // ───────────────────────── Android 16 · M3 Expressive ─────────────────────────

    @Test
    fun expressiveSpatial_settlesInSpaceBudget_withSubtleOvershoot() {
        val open = run(SpringPreset.EXPRESSIVE_SPATIAL, 0f, 1f)
        assertTrue("SPATIAL settle ${open.settleMs}ms should be <= 280ms", open.settleMs <= 280)
        assertTrue("SPATIAL settle ${open.settleMs}ms should not be instant (>= 180ms)", open.settleMs >= 180)
        assertTrue(
            "SPATIAL overshoot ${open.overshoot} should be subtle but present: 0 < over < 4%",
            open.overshoot > 0f && open.overshoot < 0.04f,
        )
        assertTrue("SPATIAL must overshoot only slightly: ${open.maxValue}", open.maxValue <= 1.04f)

        // 收起方向同样在预算内，且不得越过起点 0
        val close = run(SpringPreset.EXPRESSIVE_SPATIAL, 1f, 0f)
        assertTrue("SPATIAL close settle ${close.settleMs}ms should be <= 280ms", close.settleMs <= 280)
        assertTrue("close should not cross 0: min=${close.minValue}", close.minValue >= -0.04f)
        assertTrue("close should not rise above 1: max=${close.maxValue}", close.maxValue <= 1.0001f)
    }

    @Test
    fun expressiveFast_settlesWithinMicroBudget() {
        val open = run(SpringPreset.EXPRESSIVE_FAST, 0f, 1f)
        assertTrue("EXPRESSIVE_FAST settle ${open.settleMs}ms should be <= 200ms", open.settleMs <= 200)
        assertTrue("EXPRESSIVE_FAST settle ${open.settleMs}ms should be >= 120ms", open.settleMs >= 120)
        assertTrue("EXPRESSIVE_FAST overshoot ${open.overshoot} should be <= 1%", open.overshoot <= 0.01f)

        val close = run(SpringPreset.EXPRESSIVE_FAST, 1f, 0f)
        assertTrue("EXPRESSIVE_FAST close settle ${close.settleMs}ms should be <= 200ms", close.settleMs <= 200)
        assertTrue("close should not cross 0: min=${close.minValue}", close.minValue >= -0.01f)
    }

    @Test
    fun expressiveEffects_isCriticallyDamped_strictlyMonotonic() {
        val open = run(SpringPreset.EXPRESSIVE_EFFECTS, 0f, 1f)
        assertEquals("EFFECTS must never overshoot", 0f, open.overshoot, 0f)
        assertTrue("EFFECTS must stay <= 1: ${open.maxValue}", open.maxValue <= 1.0001f)
        // 解析解 205ms；120Hz 离散 + 速度容差 0.1 的判定延迟多出一帧 → 实测 225ms。
        assertTrue(
            "EFFECTS settle ${open.settleMs}ms should be <= 230ms (220ms 目标 + 1 帧量化)",
            open.settleMs <= 230,
        )

        // 单调逼近：每一帧都只能更靠近 1，绝不回退
        val solver = SpringSolver(SpringPreset.EXPRESSIVE_EFFECTS.config)
        var x = 0f
        var v = 0f
        var prev = 0f
        var settled = false
        var frames = 0
        while (!settled && frames < 300) {
            val dt = if (frames == 0) 0.008f else 1f / 120f
            val st = solver.step(x, v, 1f, dt)
            assertTrue("EFFECTS must approach 1 monotonically: prev=$prev x=${st.value}", st.value >= prev - 1e-6f)
            assertTrue("EFFECTS must never exceed 1: ${st.value}", st.value <= 1f + 1e-6f)
            prev = st.value
            x = st.value
            v = st.velocity
            settled = st.settled
            frames++
        }
        assertTrue("EFFECTS must settle", settled)

        val close = run(SpringPreset.EXPRESSIVE_EFFECTS, 1f, 0f)
        assertTrue("EFFECTS close must not undershoot: min=${close.minValue}", close.minValue >= -0.0001f)
        assertTrue("EFFECTS close settle ${close.settleMs}ms should be <= 230ms", close.settleMs <= 230)
    }

    // ───────────────────────────── FlingScroller ─────────────────────────────

    @Test
    fun flingScroller_decaysAndStopsWithinOneSecond() {
        val fling = FlingScroller()
        fling.start(0f, 2400f, -100_000f, 100_000f)
        assertTrue("fling should start", fling.active)

        var ms = 0f
        var frames = 0
        var prev = fling.position
        while (fling.step(1f / 120f)) {
            assertTrue("position must advance monotonically: ${fling.position} < $prev", fling.position >= prev)
            assertTrue("velocity must decay: ${fling.velocity}", fling.velocity < 2400f)
            prev = fling.position
            ms += 1000f / 120f
            frames++
            assertTrue("must stop within 1.0s, still running at ${ms}ms", frames <= 120)
        }

        assertTrue("should have travelled: ${fling.position}", fling.position > 50f)
        assertTrue("stop time ${ms}ms should be >= 250ms (干脆但不满即停)", ms >= 250f)
        assertEquals("velocity must be zero after stop", 0f, fling.velocity, 0f)
        assertFalse("must be inactive after stop", fling.active)

        val resting = fling.position
        assertFalse("step after stop returns false", fling.step(1f / 120f))
        assertEquals("position must not move after stop", resting, fling.position, 0f)

        // 超高速甩动：受 1.0s 总时长护栏约束，绝不留长拖尾
        val wild = FlingScroller()
        wild.start(0f, 5000f, -100_000f, 100_000f)
        var wildFrames = 0
        while (wild.step(1f / 120f)) {
            wildFrames++
            assertTrue("a wild fling must also stop within 1.0s, running at frame $wildFrames", wildFrames <= 120)
        }
        assertFalse("wild fling must be inactive", wild.active)
        assertTrue("wild fling should travel far: ${wild.position}", wild.position > 500f)
    }

    @Test
    fun flingScroller_stopsImmediatelyAtBounds() {
        val up = FlingScroller()
        up.start(0f, 6000f, -400f, 120f)
        var guard = 0
        while (up.step(1f / 120f) && guard++ < 200) { /* 跑到停 */ }
        assertEquals("must clamp exactly at max", 120f, up.position, 0f)
        assertFalse("must stop on hitting the bound", up.active)
        assertEquals("velocity must be zero at the bound", 0f, up.velocity, 0f)

        val down = FlingScroller()
        down.start(0f, -6000f, -120f, 400f)
        guard = 0
        while (down.step(1f / 120f) && guard++ < 200) { /* 跑到停 */ }
        assertEquals("must clamp exactly at min", -120f, down.position, 0f)
        assertFalse("must stop on hitting the bound", down.active)
    }

    @Test
    fun flingScroller_ignoresLowVelocityAndEdgeOutwardPush() {
        val slow = FlingScroller()
        slow.start(10f, 60f, -1000f, 1000f)
        assertFalse("velocity < MIN_VELOCITY must not start", slow.active)
        assertEquals("velocity is zeroed", 0f, slow.velocity, 0f)
        assertEquals("position untouched", 10f, slow.position, 0f)
        assertFalse("inactive scroller never steps", slow.step(1f / 120f))
        assertEquals("position untouched", 10f, slow.position, 0f)

        // 已经贴边且继续向外推：不启动，避免原地抖动
        val edge = FlingScroller()
        edge.start(120f, 3000f, 0f, 120f)
        assertFalse("outward push at the edge must not start", edge.active)
        assertEquals(120f, edge.position, 0f)

        val stop = FlingScroller()
        stop.start(0f, -3000f, -1000f, 1000f)
        stop.step(1f / 120f)
        stop.stop()
        assertFalse("stop() must end the fling", stop.active)
        assertEquals(0f, stop.velocity, 0f)
    }

    // ────────────────────────────── MotionMath ──────────────────────────────

    @Test
    fun motionMath_interpolationAndEasing() {
        assertEquals(2.5f, MotionMath.lerp(0f, 10f, 0.25f), 1e-6f)
        assertEquals(-5f, MotionMath.lerp(0f, 10f, -0.5f), 1e-6f)
        assertEquals(10f, MotionMath.lerp(0f, 10f, 1f), 1e-6f)

        assertEquals(0f, MotionMath.clamp01(-3f), 1e-6f)
        assertEquals(1f, MotionMath.clamp01(3f), 1e-6f)
        assertEquals(0.42f, MotionMath.clamp01(0.42f), 1e-6f)

        assertEquals(0f, MotionMath.smoothstep(0f, 1f, -1f), 1e-6f)
        assertEquals(1f, MotionMath.smoothstep(0f, 1f, 2f), 1e-6f)
        assertEquals(0.5f, MotionMath.smoothstep(0f, 1f, 0.5f), 1e-6f)
        assertEquals(0.15625f, MotionMath.smoothstep(0f, 1f, 0.25f), 1e-6f)
        assertEquals("degenerate edges clamp hard", 1f, MotionMath.smoothstep(1f, 1f, 1f), 1e-6f)
        assertEquals("degenerate edges clamp hard", 0f, MotionMath.smoothstep(1f, 1f, 0.5f), 1e-6f)

        assertEquals(0f, MotionMath.cubicOut(0f), 1e-6f)
        assertEquals(1f, MotionMath.cubicOut(1f), 1e-6f)
        assertEquals(0.875f, MotionMath.cubicOut(0.5f), 1e-6f)
        assertEquals("cubicOut clamps below 0", 0f, MotionMath.cubicOut(-2f), 1e-6f)
        assertEquals("cubicOut clamps above 1", 1f, MotionMath.cubicOut(2f), 1e-6f)
        // 缓出：前半程必须已经走过一半以上
        assertTrue("cubicOut(0.3) should lead: ${MotionMath.cubicOut(0.3f)}", MotionMath.cubicOut(0.3f) > 0.6f)
    }

    @Test
    fun motionMath_pressScaleAndSharedAxis() {
        assertEquals(1f, MotionMath.pressScale(0f), 1e-6f)
        assertEquals(0.955f, MotionMath.pressScale(1f), 1e-6f)
        assertEquals("pressAnim is clamped to 1", 0.955f, MotionMath.pressScale(1.8f), 1e-6f)
        assertEquals("pressAnim is clamped to 0", 1f, MotionMath.pressScale(-1f), 1e-6f)
        assertEquals(0.9775f, MotionMath.pressScale(0.5f), 1e-6f)
        assertEquals(0.9f, MotionMath.pressScale(1f, minScale = 0.9f), 1e-6f)

        assertEquals(28f, MotionMath.sharedAxisOffset(0f, direction = 1), 1e-6f)
        assertEquals(0f, MotionMath.sharedAxisOffset(1f, direction = 1), 1e-6f)
        assertEquals(-28f, MotionMath.sharedAxisOffset(0f, direction = -1), 1e-6f)
        assertEquals(0f, MotionMath.sharedAxisOffset(1f, direction = -1), 1e-6f)
        assertEquals("(1 - cubicOut(0.5)) * 28", 3.5f, MotionMath.sharedAxisOffset(0.5f, direction = 1), 1e-6f)
        assertEquals(12f, MotionMath.sharedAxisOffset(0.5f, 96f, 1), 1e-6f)

        // 进度推进 → 偏移绝对值单调收敛到 0
        var last = Float.MAX_VALUE
        var p = 0f
        while (p <= 1f) {
            val off = abs(MotionMath.sharedAxisOffset(p, direction = 1))
            assertTrue("offset must shrink: p=$p off=$off last=$last", off <= last + 1e-6f)
            last = off
            p += 0.05f
        }
        assertTrue("offset keeps shrinking towards the tail: $last", last <= 0.01f)
        assertEquals("fully settled offset is zero", 0f, MotionMath.sharedAxisOffset(1f, direction = 1), 1e-6f)
    }
}
