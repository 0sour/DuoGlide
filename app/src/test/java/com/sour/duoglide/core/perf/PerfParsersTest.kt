package com.sour.duoglide.core.perf

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `PerfParsers` 全量单测（纯 JVM，无 Android 依赖）。
 *
 * fixture 全部取自 docs/性能检测台-数据源.md §10 的实机/AVD 实测输出格式：
 * `dumpsys window displays`、`SurfaceFlinger --list`、`--latency`、`gfxinfo framestats`、
 * `/proc/stat`、`/proc/meminfo`、KGSL sysfs、`ps -A -o PID,RSS,NAME`。
 */
class PerfParsersTest {

    /* ============================ fixture ============================ */

    /** 双屏焦点窗口（§2.3 实测片段：display 0 的 mCurrentFocus=null）。 */
    private val windowDisplays = """
        Display: mDisplayId=0 (organized)
          mDisplayId=0
          mCurrentFocus=null
          mFocusedApp=ActivityRecord{21812c3 u0 com.android.launcher3/.uioverrides.QuickstepLauncher t50}
            mTopFullscreenOpaqueWindowState=Window{dfa47a8 u0 com.android.launcher3/com.android.launcher3.uioverrides.QuickstepLauncher}
        Display: mDisplayId=2 (organized)
          mDisplayId=2
          mCurrentFocus=Window{c2f6a6a u0 com.android.launcher3/com.android.launcher3.secondarydisplay.SecondaryDisplayLauncher}
          mFocusedWindow=Window{c2f6a6a u0 com.android.launcher3/com.android.launcher3.secondarydisplay.SecondaryDisplayLauncher}
    """.trimIndent()

    /** `SurfaceFlinger --list`（按 display 分组，容器层 + 紧随其后的缓冲层）。 */
    private val sfList = """
        Display 0 name="Built-in Screen"#3
        0  SurfaceView[com.android.launcher3/com.android.launcher3.uioverrides.QuickstepLauncher](BLAST)#96
        14  d11570e ActivityRecordInputSink com.android.launcher3/com.android.launcher3.uioverrides.QuickstepLauncher#99
        15  ActivityRecord{21812c3 u0 com.android.launcher3/com.android.launcher3.uioverrides.QuickstepLauncher#92
        16  dfa47a8 com.android.launcher3/com.android.launcher3.uioverrides.QuickstepLauncher#94
        17  com.android.launcher3/com.android.launcher3.uioverrides.QuickstepLauncher#95
        70  Accessibility Overlays#45
        71  Display Overlays#44
        77  Display 2 name="Emulator 2D Display"#104
        87  Task=52#127
        89  c2f6a6a com.android.launcher3/com.android.launcher3.secondarydisplay.SecondaryDisplayLauncher#139
        90  com.android.launcher3/com.android.launcher3.secondarydisplay.SecondaryDisplayLauncher#140
        114  Accessibility Overlays#125
        115  Display Overlays#124
    """.trimIndent()

    /** §2.5 实测结构：23 列，表头按列名索引。 */
    private val gfxFramestatsPresent = """
        ** Graphics info for pid 1025 [com.android.launcher3] **
        ---PROFILEDATA---
        Flags,FrameTimelineVsyncId,FrameCompleted,DisplayPresentTime,CommandSubmissionCompleted,
        1,3044,25792992200,25793000100,25793000200,
        1,3045,25793000000,25793008400,25793008500,
        ---PROFILEDATA---
    """.trimIndent()

    /** 无 present fence 时 DisplayPresentTime 全 0 → 必须回退 FrameCompleted。 */
    private val gfxFramestatsZeroPresent = """
        ** Graphics info for pid 1025 [com.android.launcher3] **
        ---PROFILEDATA---
        Flags,FrameTimelineVsyncId,FrameCompleted,DisplayPresentTime,CommandSubmissionCompleted,
        1,3044,25792992200,0,25793000200,
        1,3045,25793000000,0,25793008500,
        ---PROFILEDATA---
    """.trimIndent()

    private fun frames(count: Int, stepNs: Long, startNs: Long): LongArray =
        LongArray(count) { startNs + it * stepNs }

    /**
     * **真机实测**（Retroid Pocket Duo / Android 16 / SDK 36，CQ7790S + Adreno 722）的
     * `dumpsys SurfaceFlinger --list` 片段：扁平树 + `RequestedLayerState{}`，不再按
     * `Display N` 分段。焦点窗口是 `a310e0f rip.moth.cocoonshell/…MainActivity`。
     */
    private val sfListAndroid16 = """
        RequestedLayerState{Display 0 name="内置屏幕"#47}
        RequestedLayerState{Display 2 name="内置屏幕#2"#59 layerStack=2}
        RequestedLayerState{ActivityRecord{227642051 u0 rip.moth.cocoonshell/.MainActivity#33643 parentId=33642}
        RequestedLayerState{a310e0f rip.moth.cocoonshell/rip.moth.cocoonshell.MainActivity#33648 parentId=33643}
        RequestedLayerState{rip.moth.cocoonshell/rip.moth.cocoonshell.MainActivity#33817 parentId=33648}
        RequestedLayerState{c65c7ed SurfaceView[rip.moth.cocoonshell/rip.moth.cocoonshell.MainActivity](BLAST)#33828 parentId=33827}
        RequestedLayerState{Bounds for - rip.moth.cocoonshell/rip.moth.cocoonshell.MainActivity#33826 parentId=33817}
        RequestedLayerState{c65c7ed SurfaceView[rip.moth.cocoonshell/rip.moth.cocoonshell.MainActivity]#33827 parentId=33826 relativeParentId=33817 z=-2}
        RequestedLayerState{Background for c65c7ed SurfaceView[rip.moth.cocoonshell/rip.moth.cocoonshell.MainActivity]#33829 parentId=33827 relativeParentId=33817 z=-2147483648}
        RequestedLayerState{bc406cc rip.moth.cocoonshell/rip.moth.cocoonshell.ExternalDisplayActivity#33650 parentId=33645}
        RequestedLayerState{rip.moth.cocoonshell/rip.moth.cocoonshell.ExternalDisplayActivity#33821 parentId=33650}
    """.trimIndent()

    /** 真机上屏焦点窗口：`mCurrentFocus=Window{a310e0f u0 rip.moth.cocoonshell/…MainActivity}`。 */
    private val windowDisplaysAndroid16 = """
        Display: mDisplayId=0 (organized)
          mCurrentFocus=Window{a310e0f u0 rip.moth.cocoonshell/rip.moth.cocoonshell.MainActivity}
    """.trimIndent()

    /** 真机 BLAST 渲染层（`--latency` 喂它才有真实时间戳）。 */
    private val blastLayer =
        "c65c7ed SurfaceView[rip.moth.cocoonshell/rip.moth.cocoonshell.MainActivity](BLAST)#33828"

    /** 真机窗口直接子缓冲层（`parentId=33648` 就是容器层的 layerId）。 */
    private val windowBufferLayer = "rip.moth.cocoonshell/rip.moth.cocoonshell.MainActivity#33817"

    /**
     * `--latency` 的**真实形态**：首行 vsync 周期，之后每行
     * `desiredPresentTime actualPresentTime frameReadyTime`。
     *
     * @param fps 目标帧率（30 → 33.33 ms/帧；20 → 50 ms/帧）
     * @param count 帧数
     * @param lastNs 最后一帧的 actualPresentTime（用来对齐「现在」）
     */
    private fun latencyFixture(fps: Int, count: Int, lastNs: Long): Pair<String, LongArray> {
        val stepNs = 1_000_000_000L / fps
        val firstNs = lastNs - (count - 1) * stepNs
        val stamps = LongArray(count) { firstNs + it * stepNs }
        val sb = StringBuilder(4096)
        sb.append("8333333\n")
        for (p in stamps) {
            sb.append(p - 5_000_000L).append(' ').append(p).append(' ').append(p + 2_000_000L)
                .append('\n')
        }
        return sb.toString() to stamps
    }

    /* ===================== (a) window displays 解析 ===================== */

    @Test
    fun parsesFocusedWindowForBothDisplays() {
        val map = PerfParsers.parseFocusedWindowByDisplay(windowDisplays)
        assertEquals(setOf(0, 2), map.keys)

        // display 0：mCurrentFocus=null → 退到 mTopFullscreenOpaqueWindowState
        val upper = map.getValue(0)
        assertEquals("dfa47a8", upper.hash)
        assertEquals("com.android.launcher3", upper.pkg)
        assertEquals(
            "com.android.launcher3/com.android.launcher3.uioverrides.QuickstepLauncher",
            upper.component,
        )

        // display 2：mCurrentFocus 优先
        val lower = map.getValue(2)
        assertEquals("c2f6a6a", lower.hash)
        assertEquals("com.android.launcher3", lower.pkg)
        assertTrue(lower.component!!.endsWith("SecondaryDisplayLauncher"))
    }

    @Test
    fun fallsBackToFocusedAppWhenNoWindowState() {
        val text = """
            Display: mDisplayId=2 (organized)
              mCurrentFocus=null
              mFocusedApp=ActivityRecord{abc1234 u0 com.game.one/.MainActivity t7}
        """.trimIndent()
        val win = PerfParsers.parseFocusedWindowByDisplay(text).getValue(2)
        assertEquals("abc1234", win.hash)
        assertEquals("com.game.one", win.pkg)
    }

    @Test
    fun emptyWindowDisplaysYieldsEmptyMap() {
        assertTrue(PerfParsers.parseFocusedWindowByDisplay("").isEmpty())
        assertTrue(PerfParsers.parseFocusedWindowByDisplay("no displays here").isEmpty())
    }

    /* ================== 层清单 + 选层（容器/缓冲层） ================== */

    @Test
    fun parsesLayerListGroupedByDisplay() {
        val layers = PerfParsers.parseLayerList(sfList)
        assertEquals(setOf(0, 2), layers.keys)
        assertEquals(7, layers.getValue(0).size)
        assertEquals(5, layers.getValue(2).size)
        assertEquals("display root 之后的层不带序号列", "com.android.launcher3/com.android.launcher3.uioverrides.QuickstepLauncher#95", layers.getValue(0)[4])
    }

    @Test
    fun picksBufferLayerRightAfterFocusContainer() {
        val upper = PerfParsers.resolveBufferLayer(sfList, 0, "dfa47a8", "com.android.launcher3")
        assertEquals(
            "com.android.launcher3/com.android.launcher3.uioverrides.QuickstepLauncher#95",
            upper,
        )
        val lower = PerfParsers.resolveBufferLayer(sfList, 2, "c2f6a6a", "com.android.launcher3")
        assertEquals(
            "com.android.launcher3/com.android.launcher3.secondarydisplay.SecondaryDisplayLauncher#140",
            lower,
        )
    }

    @Test
    fun skipsActivityRecordContainerWhenHashIsActivityToken() {
        // 21812c3 是 ActivityRecord 的 token（不是窗口 hash）：命中容器层后必须跳过它继续找缓冲层
        val layer = PerfParsers.resolveBufferLayer(sfList, 0, "21812c3", "com.android.launcher3")
        assertEquals(
            "com.android.launcher3/com.android.launcher3.uioverrides.QuickstepLauncher#95",
            layer,
        )
    }

    @Test
    fun fallsBackToTopMostBufferLayerWithoutFocusHash() {
        val layer = PerfParsers.resolveBufferLayer(sfList, 0, null, null)
        assertEquals(
            "com.android.launcher3/com.android.launcher3.uioverrides.QuickstepLauncher#95",
            layer,
        )
    }

    @Test
    fun fallbackSkipsOwnOverlayAndContainers() {
        val withOwnOverlay = sfList.replace(
            "70  Accessibility Overlays#45",
            "70  Accessibility Overlays#45\n72  com.sour.duoglide/com.sour.duoglide.overlay.PerfWindow#200",
        )
        val layer = PerfParsers.resolveBufferLayer(withOwnOverlay, 0, null, null)
        assertEquals(
            "com.android.launcher3/com.android.launcher3.uioverrides.QuickstepLauncher#95",
            layer,
        )
        // 容器层判定本身
        assertTrue(PerfParsers.isContainerLayer("ActivityRecordInputSink com.x/.A#1"))
        assertTrue(PerfParsers.isContainerLayer("Task=52#127"))
        assertTrue(PerfParsers.isContainerLayer("Accessibility Overlays#45"))
        assertTrue(PerfParsers.isContainerLayer("Display Overlays#44"))
        assertFalse(PerfParsers.isContainerLayer("com.x/com.x.Act#95"))
    }

    @Test
    fun resolveBufferLayerReturnsNullForUnknownDisplay() {
        assertNull(PerfParsers.resolveBufferLayer(sfList, 9, "dfa47a8", "com.android.launcher3"))
    }

    /* ==================== 层名白名单（防 shell 注入） ==================== */

    @Test
    fun sanitizeLayerNameAcceptsRealLayerNames() {
        assertEquals(
            "com.android.launcher3/com.android.launcher3.uioverrides.QuickstepLauncher#95",
            PerfParsers.sanitizeLayerName(
                "com.android.launcher3/com.android.launcher3.uioverrides.QuickstepLauncher#95"
            ),
        )
        assertEquals(
            "SurfaceView[com.game.one/com.game.one.Act](BLAST)#112",
            PerfParsers.sanitizeLayerName("SurfaceView[com.game.one/com.game.one.Act](BLAST)#112"),
        )
        assertEquals("Display 0 name=x#3", PerfParsers.sanitizeLayerName("  Display 0 name=x#3  "))
    }

    @Test
    fun sanitizeLayerNameRejectsInjectionCharacters() {
        assertNull(PerfParsers.sanitizeLayerName("com.x/.A#95; reboot"))
        assertNull(PerfParsers.sanitizeLayerName("com.x/.A#95' || '1"))
        assertNull(PerfParsers.sanitizeLayerName("com.x/.A\$(id)#95"))
        assertNull(PerfParsers.sanitizeLayerName("com.x/.A#95\nrm -rf /"))
        assertNull(PerfParsers.sanitizeLayerName("com.x/.A#95|cat /etc/passwd"))
        assertNull(PerfParsers.sanitizeLayerName("com.x/.A#95`id`"))
        assertNull(PerfParsers.sanitizeLayerName("com.x/.A#95&&reboot"))
        assertNull(PerfParsers.sanitizeLayerName(""))
        assertNull(PerfParsers.sanitizeLayerName("   "))
    }

    @Test
    fun safePackageNameRejectsShellMetacharacters() {
        assertTrue(PerfParsers.isSafePackageName("com.sour.duoglide"))
        assertTrue(PerfParsers.isSafePackageName("rip.moth.cocoonshell"))
        assertFalse(PerfParsers.isSafePackageName("com.x;reboot"))
        assertFalse(PerfParsers.isSafePackageName("com.x/.A"))
        assertFalse(PerfParsers.isSafePackageName(""))
        assertFalse(PerfParsers.isSafePackageName("com.x y"))
    }

    /* ====================== --latency 解析 ====================== */

    @Test
    fun parsesVsyncPeriodAndDropsSentinelTimestamps() {
        val out = """
            8333333
            100000000 0 0
            100008333 100008333 100050000
            100016666 9223372036854775807 100060000
            100025000 100025000 100090000
        """.trimIndent()
        val sample = PerfParsers.parseSurfaceFlingerLatency(out)
        assertEquals(8333333L, sample.vsyncPeriodNs)
        assertEquals(120, sample.refreshHz)
        assertArrayEquals(longArrayOf(100008333L, 100025000L), sample.presentTimesNs)
        assertTrue(sample.hasFrames)
    }

    @Test
    fun oneLineOutputHasNoFramesButKeepsVsync() {
        // §2.4 实测陷阱：层名写错也返回 1 行 + exit 0
        val sample = PerfParsers.parseSurfaceFlingerLatency("16666666\n")
        assertEquals(16666666L, sample.vsyncPeriodNs)
        assertEquals(60, sample.refreshHz)
        assertFalse(sample.hasFrames)
        assertEquals(0, sample.presentTimesNs.size)
    }

    @Test
    fun mergesLatencyWithPreviousDeduplicating() {
        val first = PerfParsers.parseSurfaceFlingerLatency("16666666\n10 1000 0\n11 2000 0\n")
        assertArrayEquals(longArrayOf(1000L, 2000L), first.presentTimesNs)

        val second = PerfParsers.parseSurfaceFlingerLatency(
            "16666666\n11 2000 0\n12 3000 0\n",
            first.presentTimesNs,
        )
        assertArrayEquals(longArrayOf(1000L, 2000L, 3000L), second.presentTimesNs)
    }

    /* ====================== FPS 指标计算 ====================== */

    @Test
    fun computesMetricsAt120Hz() {
        val t0 = 1_000_000_000L
        val step = 8_333_333L
        val ts = frames(120, step, t0)
        val now = t0 + 119 * step + 100_000_000L
        val m = PerfParsers.computeFpsMetrics(ts, now)

        assertFalse(m.isStatic)
        assertEquals(120f, m.fps!!, 0.2f)
        assertEquals(8.333f, m.frameTimeMs!!, 0.01f)
        assertEquals(120f, m.avgFps!!, 0.2f)
        assertEquals(120f, m.low1Fps!!, 0.2f)
        assertTrue(m.jitterMs!! < 0.01f)
        assertEquals(0, m.stallCount)
    }

    @Test
    fun computesMetricsAt60Hz() {
        val t0 = 1_000_000_000L
        val step = 16_666_666L
        val ts = frames(60, step, t0)
        val now = t0 + 59 * step + 100_000_000L
        val m = PerfParsers.computeFpsMetrics(ts, now)

        assertFalse(m.isStatic)
        assertEquals(60f, m.fps!!, 0.2f)
        assertEquals(16.666f, m.frameTimeMs!!, 0.02f)
        assertEquals(60f, m.low1Fps!!, 0.2f)
    }

    @Test
    fun staticWhenNoRecentFrames() {
        // 3 帧都在 1.5 s 之前：不能报「0 fps」，必须报静止
        val t0 = 1_000_000_000L
        val ts = frames(3, 8_333_333L, t0)
        val m = PerfParsers.computeFpsMetrics(ts, t0 + 1_800_000_000L)

        assertTrue(m.isStatic)
        assertNull(m.fps)
        assertNull(m.frameTimeMs)
        assertNull(m.low1Fps)
    }

    @Test
    fun emptyOrSingleFrameIsStaticNotZero() {
        val empty = PerfParsers.computeFpsMetrics(LongArray(0), 5_000_000_000L)
        assertTrue(empty.isStatic)
        assertNull(empty.fps)

        val single = PerfParsers.computeFpsMetrics(longArrayOf(1_000_000_000L), 1_100_000_000L)
        assertTrue(single.isStatic)
        assertNull(single.fps)
    }

    @Test
    fun stallsOver250msAreCountedButDoNotPolluteFps() {
        val t0 = 1_000_000_000L
        val step = 8_333_333L
        val first = frames(40, step, t0)
        val secondStart = t0 + 39 * step + 400_000_000L
        val second = frames(40, step, secondStart)
        val ts = LongArray(first.size + second.size).also {
            first.copyInto(it, 0)
            second.copyInto(it, first.size)
        }
        val now = second[second.size - 1] + 100_000_000L
        val m = PerfParsers.computeFpsMetrics(ts, now)

        assertEquals(1, m.stallCount)
        // 400 ms 的长间隔被剔除，帧率仍是 120（文档 §2.6 的核心取舍）
        assertEquals(120f, m.fps!!, 0.3f)
        // 但窗口跨度速率会被长间隔拉低
        assertTrue("avgFps=${m.avgFps}", m.avgFps!! < 80f)
    }

    @Test
    fun dropsNonPositiveDeltas() {
        val t0 = 2_000_000_000L
        val ts = longArrayOf(t0, t0, t0 + 8_000_000L, t0 + 8_000_000L, t0 + 16_000_000L)
        val m = PerfParsers.computeFpsMetrics(ts, t0 + 116_000_000L)
        assertFalse(m.isStatic)
        assertEquals(125f, m.fps!!, 0.5f) // 16 ms / 2 个有效间隔
    }

    /* ================== gfxinfo framestats（降级路径） ================== */

    @Test
    fun gfxinfoPrefersDisplayPresentTime() {
        val ex = PerfParsers.parseGfxinfoFramestatsEx(gfxFramestatsPresent)
        assertTrue(ex.fromPresentTime)
        assertArrayEquals(longArrayOf(25793000100L, 25793008400L), ex.timesNs)
    }

    @Test
    fun gfxinfoFallsBackToFrameCompletedWhenPresentTimeIsZero() {
        val ex = PerfParsers.parseGfxinfoFramestatsEx(gfxFramestatsZeroPresent)
        assertFalse(ex.fromPresentTime)
        assertArrayEquals(longArrayOf(25792992200L, 25793000000L), ex.timesNs)
        assertArrayEquals(
            longArrayOf(25792992200L, 25793000000L),
            PerfParsers.parseGfxinfoFramestats(gfxFramestatsZeroPresent),
        )
    }

    @Test
    fun gfxinfoWithoutProcessYieldsEmpty() {
        assertTrue(PerfParsers.parseGfxinfoFramestats("No process found for: com.gone.app").isEmpty())
        assertTrue(PerfParsers.parseGfxinfoFramestatsEx("").timesNs.isEmpty())
    }

    /* ============================ CPU ============================ */

    @Test
    fun parsesProcStatAndComputesCpuPercent() {
        val prev = PerfParsers.parseProcStat("cpu  624 111 4546 45937 277 2 91 0 0 0")!!
        assertEquals(46214L, prev.idleTicks) // idle + iowait
        assertEquals(51588L, prev.totalTicks) // 前 8 个字段（guest 不重复计）

        val curr = PerfParsers.parseProcStat("cpu  724 111 4546 46237 277 2 91 0 0 0")!!
        assertEquals(25, PerfParsers.computeCpuPercent(prev, curr))
    }

    @Test
    fun procStatRejectsPerCoreAndGarbage() {
        assertNull(PerfParsers.parseProcStat("cpu0 167 22 1222 11445 63 2 28 0 0 0"))
        assertNull(PerfParsers.parseProcStat("intr 12345 0 0"))
        assertNull(PerfParsers.parseProcStat(""))
    }

    @Test
    fun cpuPercentNullOnZeroOrRegressingDelta() {
        val a = PerfParsers.CpuTimes(idleTicks = 100L, totalTicks = 400L)
        assertNull(PerfParsers.computeCpuPercent(a, a))
        assertNull(PerfParsers.computeCpuPercent(a, PerfParsers.CpuTimes(90L, 300L)))
        assertEquals(100, PerfParsers.computeCpuPercent(a, PerfParsers.CpuTimes(100L, 800L)))
    }

    /* ============================ 内存 ============================ */

    @Test
    fun parsesProcMeminfo() {
        val text = """
            MemTotal:        7921564 kB
            MemFree:          123456 kB
            MemAvailable:    4210564 kB
            Buffers:           45678 kB
        """.trimIndent()
        val pair = PerfParsers.parseProcMeminfo(text)!!
        assertEquals(7921564L, pair.first)
        assertEquals(4210564L, pair.second)
    }

    @Test
    fun procMeminfoMissingFieldReturnsNull() {
        assertNull(PerfParsers.parseProcMeminfo("MemTotal: 1000 kB\n"))
        assertNull(PerfParsers.parseProcMeminfo(""))
    }

    /* ============================ GPU ============================ */

    @Test
    fun parsesGpuBusyPercentage() {
        assertEquals(42, PerfParsers.parseKgslBusy("42", null))
        assertEquals(42, PerfParsers.parseKgslBusy("42 %", null))
        assertEquals(7, PerfParsers.parseKgslBusy("gpu_busy_percentage: 7", null))
        assertNull(PerfParsers.parseKgslBusy("999", null))
        assertNull(PerfParsers.parseKgslBusy(null, null))
    }

    @Test
    fun parsesGpuBusyPairFormAndDelta() {
        // 百分比形态：total == 100
        assertEquals(42, PerfParsers.parseKgslBusy(null, "42 100"))
        // 累计计数形态：必须两次采样差分
        assertNull(PerfParsers.parseKgslBusy(null, "1000 5000"))
        val prev = PerfParsers.KgslBusyPair(busy = 500L, total = 4000L)
        assertEquals(50, PerfParsers.parseKgslBusy(null, "1000 5000", prev))

        assertNull(PerfParsers.parseKgslBusyPair("0 0"))
        assertNull(PerfParsers.parseKgslBusyPair("1000"))
        assertNull(PerfParsers.parseKgslBusyPair("x y"))
    }

    /* ============================ 温度 ============================ */

    @Test
    fun parsesThermalTempUnits() {
        assertEquals(46.2f, PerfParsers.parseThermalTempC("46200")!!, 0.01f) // millidegree
        assertEquals(46.0f, PerfParsers.parseThermalTempC("46")!!, 0.01f) // degree
        assertEquals(46.2f, PerfParsers.parseThermalTempC("462")!!, 0.01f) // 0.1 °C
        assertEquals(25.0f, PerfParsers.parseThermalTempC("25000\n")!!, 0.01f)
    }

    @Test
    fun thermalTempRejectsOutOfRangeAndDenied() {
        assertNull(PerfParsers.parseThermalTempC("200000")) // 200 °C
        assertNull(PerfParsers.parseThermalTempC("-500")) // 越负
        assertNull(PerfParsers.parseThermalTempC("Permission denied"))
        assertNull(PerfParsers.parseThermalTempC(""))
        assertNull(PerfParsers.parseThermalTempC(null))
    }

    /* ============================ 功率 ============================ */

    @Test
    fun calibratesPowerSignsAndUnits() {
        // µV × µA = 5.0 V × 0.9 A = 4.5 W，放电为正
        assertEquals(4.5f, PerfParsers.calibratePowerWatts(5_000_000L, 900_000L, false)!!, 0.01f)
        // 充电为负
        assertEquals(-4.5f, PerfParsers.calibratePowerWatts(5_000_000L, 900_000L, true)!!, 0.01f)
        // 电流符号不可信：取绝对值，方向由 isCharging 决定
        assertEquals(4.5f, PerfParsers.calibratePowerWatts(5_000_000L, -900_000L, false)!!, 0.01f)
        // mV / mA 量级同样归一
        assertEquals(4.5f, PerfParsers.calibratePowerWatts(5_000L, 900L, false)!!, 0.01f)
        // 4.4 V × 2.0 A
        assertEquals(8.8f, PerfParsers.calibratePowerWatts(4_400_000L, 2_000_000L, false)!!, 0.01f)
    }

    @Test
    fun powerReturnsNullWhenUnavailable() {
        assertNull(PerfParsers.calibratePowerWatts(5_000_000L, 0L, false))
        assertNull(PerfParsers.calibratePowerWatts(0L, 900_000L, false))
        assertNull(PerfParsers.calibratePowerWatts(Long.MIN_VALUE, 900_000L, false))
        assertNull(PerfParsers.calibratePowerWatts(5_000_000L, Long.MIN_VALUE, false))
    }

    /* ============================ ps 解析 ============================ */

    @Test
    fun parsesPsMemoryOutput() {
        val out = """
              PID   RSS NAME
             1234 45678 com.foo.bar
             2345 102400 com.baz.qux:remote
             0    0     [kworker/0:0]
        """.trimIndent()
        val list = PerfParsers.parsePsMemoryOutput(out)
        assertEquals(2, list.size)
        assertEquals(1234, list[0].pid)
        assertEquals("com.foo.bar", list[0].name)
        assertEquals(44.6f, list[0].rssMb, 0.05f)
        assertEquals("com.baz.qux:remote", list[1].name)
        assertEquals(100f, list[1].rssMb, 0.05f)
    }

    @Test
    fun psParseHandlesEmptyAndGarbage() {
        assertTrue(PerfParsers.parsePsMemoryOutput("").isEmpty())
        assertTrue(PerfParsers.parsePsMemoryOutput("total 0").isEmpty())
        assertTrue(PerfParsers.parsePsMemoryOutput("ps: unknown option").isEmpty())
    }

    /* ============================ 工具 ============================ */

    @Test
    fun hasHexPrefixDistinguishesContainerFromBuffer() {
        assertTrue(PerfParsers.hasHexPrefix("dfa47a8 com.android.launcher3/com.android.launcher3.uioverrides.QuickstepLauncher#94"))
        assertTrue(PerfParsers.hasHexPrefix("c2f6a6a com.android.launcher3/com.android.launcher3.secondarydisplay.SecondaryDisplayLauncher#139"))
        assertFalse(PerfParsers.hasHexPrefix("com.android.launcher3/com.android.launcher3.uioverrides.QuickstepLauncher#95"))
        assertFalse(PerfParsers.hasHexPrefix("SurfaceView[com.game.one/com.game.one.Act](BLAST)#112"))
    }

    /* ================================================================== */
    /*   Android 16 扁平树 `RequestedLayerState{…}`（真机实测，SDK 36）    */
    /* ================================================================== */

    @Test
    fun parsesAndroid16RequestedLayerStateLines() {
        val container = PerfParsers.parseRequestedLayerLine(
            "RequestedLayerState{a310e0f rip.moth.cocoonshell/rip.moth.cocoonshell.MainActivity#33648 parentId=33643}"
        )!!
        assertEquals("a310e0f rip.moth.cocoonshell/rip.moth.cocoonshell.MainActivity#33648", container.name)
        assertEquals(33648, container.id)
        assertEquals(33643, container.parentId)
        assertTrue(container.hasParent)

        // 层名里有 `[ ] ( )` 与空格，且 id 必须取最后一个 `#<数字>`
        val blast = PerfParsers.parseRequestedLayerLine(
            "RequestedLayerState{c65c7ed SurfaceView[rip.moth.cocoonshell/rip.moth.cocoonshell.MainActivity](BLAST)#33828 parentId=33827}"
        )!!
        assertEquals(blastLayer, blast.name)
        assertEquals(33828, blast.id)
        assertEquals(33827, blast.parentId)

        // 名字带空格 + 连字符：`Bounds for - …`
        val bounds = PerfParsers.parseRequestedLayerLine(
            "RequestedLayerState{Bounds for - rip.moth.cocoonshell/rip.moth.cocoonshell.MainActivity#33826 parentId=33817}"
        )!!
        assertEquals("Bounds for - rip.moth.cocoonshell/rip.moth.cocoonshell.MainActivity#33826", bounds.name)
        assertEquals(33826, bounds.id)
        assertEquals(33817, bounds.parentId)

        // 显示根层的名字里还嵌了一个 `#2`：仍必须取最后的 `#59`
        val displayRoot = PerfParsers.parseRequestedLayerLine(
            "RequestedLayerState{Display 2 name=\"内置屏幕#2\"#59 layerStack=2}"
        )!!
        assertEquals(59, displayRoot.id)
        assertFalse(displayRoot.hasParent)

        // Android 14 裸层名（无 RequestedLayerState、无 parentId）继续兼容
        val legacy = PerfParsers.parseRequestedLayerLine(
            "17  com.android.launcher3/com.android.launcher3.uioverrides.QuickstepLauncher#95"
        )!!
        assertEquals("com.android.launcher3/com.android.launcher3.uioverrides.QuickstepLauncher#95", legacy.name)
        assertEquals(95, legacy.id)
        assertFalse(legacy.hasParent)

        // 没有 `#<id>` 的噪声行 → null（绝不猜层名）
        assertNull(PerfParsers.parseRequestedLayerLine(""))
        assertNull(PerfParsers.parseRequestedLayerLine("RequestedLayerState{}"))
    }

    @Test
    fun resolvesAndroid16CandidatesBlastFirstThenWindowChild() {
        val focus = PerfParsers.parseFocusedWindowByDisplay(windowDisplaysAndroid16).getValue(0)
        assertEquals("a310e0f", focus.hash)
        assertEquals("rip.moth.cocoonshell", focus.pkg)

        val candidates = PerfParsers.resolveBufferLayerCandidates(
            sfList = sfListAndroid16,
            displayId = 0,
            focusHash = focus.hash,
            pkg = focus.pkg,
            component = focus.component,
        )
        // 1. 游戏/SurfaceView 渲染层（真机实测 → 30 FPS）
        assertEquals(blastLayer, candidates[0])
        // 2. 焦点容器层 #33648 的直接子层（真机实测 → 20 FPS）
        assertEquals(windowBufferLayer, candidates[1])
        // 候选封顶 3 条，且全部通过白名单
        assertTrue("candidates=$candidates", candidates.size in 2..PerfParsers.MAX_LAYER_CANDIDATES)
        for (c in candidates) assertEquals(c, PerfParsers.sanitizeLayerName(c))
        // 容器层 / Bounds / Background 永远不能当候选（喂进去只有 0 0 0）
        assertFalse(candidates.any { it.contains("#33648") })
        assertFalse(candidates.any { it.startsWith("Bounds for") })
        assertFalse(candidates.any { it.startsWith("Background for") })

        // 旧入口 resolveBufferLayer 同样返回 BLAST 主层
        assertEquals(
            blastLayer,
            PerfParsers.resolveBufferLayer(sfListAndroid16, 0, focus.hash, focus.pkg),
        )
    }

    @Test
    fun android16CandidatesSkipOwnOverlayAndSystemUi() {
        val withNoise = sfListAndroid16 +
            "\nRequestedLayerState{com.sour.duoglide/com.sour.duoglide.overlay.PerfWindow#40000 parentId=33648}" +
            "\nRequestedLayerState{com.android.systemui/com.android.systemui.keyguard.KeyguardView#40001 parentId=33648}"
        val candidates = PerfParsers.resolveBufferLayerCandidates(
            sfList = withNoise,
            displayId = 0,
            focusHash = "a310e0f",
            pkg = "rip.moth.cocoonshell",
            component = "rip.moth.cocoonshell/rip.moth.cocoonshell.MainActivity",
        )
        assertEquals(blastLayer, candidates[0])
        assertFalse(candidates.any { it.contains("com.sour.duoglide") })
        assertFalse(candidates.any { it.contains("com.android.systemui") })
    }

    /* ============== 层名白名单：真机 BLAST 层名必须放行 ============== */

    @Test
    fun sanitizeLayerNameAcceptsRealBlastSurfaceViewAndRejectsInjection() {
        // 真机原样层名：`c65c7ed SurfaceView[rip.moth.cocoonshell/…](BLAST)#33828`
        assertEquals(blastLayer, PerfParsers.sanitizeLayerName(blastLayer))
        assertEquals(windowBufferLayer, PerfParsers.sanitizeLayerName(windowBufferLayer))
        assertEquals(
            "Bounds for - rip.moth.cocoonshell/rip.moth.cocoonshell.MainActivity#33826",
            PerfParsers.sanitizeLayerName("Bounds for - rip.moth.cocoonshell/rip.moth.cocoonshell.MainActivity#33826"),
        )

        // 同一位置上塞注入字符必须被拒
        assertNull(PerfParsers.sanitizeLayerName("$blastLayer; reboot"))
        assertNull(PerfParsers.sanitizeLayerName("$blastLayer' || '1"))
        assertNull(PerfParsers.sanitizeLayerName("c65c7ed SurfaceView[pkg/cls](BLAST)#33828\$(id)"))
        assertNull(PerfParsers.sanitizeLayerName("$blastLayer`id`"))
        assertNull(PerfParsers.sanitizeLayerName("$blastLayer|cat /etc/passwd"))
        assertNull(PerfParsers.sanitizeLayerName("$blastLayer&&reboot"))
        assertNull(PerfParsers.sanitizeLayerName("$blastLayer\nrm -rf /"))
    }

    /* ============== 真机 --latency：30 FPS / 20 FPS / 全 0 ============== */

    @Test
    fun parsesRealDeviceLatencyAt30Fps() {
        val now = 50_000_000_000L
        val (text, stamps) = latencyFixture(fps = 30, count = 40, lastNs = now - 1_000_000L)
        val sample = PerfParsers.parseSurfaceFlingerLatency(text)

        assertEquals(8333333L, sample.vsyncPeriodNs)
        assertEquals(120, sample.refreshHz) // 上屏 120 Hz 面板
        assertEquals(40, sample.presentTimesNs.size)
        assertArrayEquals(stamps, sample.presentTimesNs)

        val m = PerfParsers.computeFpsMetrics(sample.presentTimesNs, now)
        assertFalse(m.isStatic)
        assertEquals(30f, m.fps!!, 0.2f)
        assertEquals(33.3f, m.frameTimeMs!!, 0.2f)
        assertEquals(30f, m.low1Fps!!, 0.2f)
    }

    @Test
    fun parsesRealDeviceLatencyAt20Fps() {
        val now = 50_000_000_000L
        val (text, stamps) = latencyFixture(fps = 20, count = 30, lastNs = now - 1_000_000L)
        val sample = PerfParsers.parseSurfaceFlingerLatency(text)

        assertEquals(30, sample.presentTimesNs.size)
        assertArrayEquals(stamps, sample.presentTimesNs)

        val m = PerfParsers.computeFpsMetrics(sample.presentTimesNs, now)
        assertFalse(m.isStatic)
        assertEquals(20f, m.fps!!, 0.2f)
        assertEquals(50f, m.frameTimeMs!!, 0.3f)
    }

    @Test
    fun containerLayerAllZeroLatencyYieldsNoFrames() {
        // 真机实测：容器层 `a310e0f …#33648` 与写错的层名一律返回全 0
        val sb = StringBuilder("8333333\n")
        repeat(128) { sb.append("0 0 0\n") }
        val sample = PerfParsers.parseSurfaceFlingerLatency(sb.toString())
        assertEquals(8333333L, sample.vsyncPeriodNs)
        assertFalse(sample.hasFrames)
        assertEquals(0, sample.presentTimesNs.size)

        // 只有 1 行（层名写错）同样没有帧
        assertFalse(PerfParsers.parseSurfaceFlingerLatency("8333333\n").hasFrames)
    }

    /* ============ 高通 DRM 硬件帧率节点（真机实测原始输出） ============ */

    @Test
    fun parsesDrmMeasuredFpsRealDeviceOutput() {
        // 上屏：fps: 48.0 duration:1000000 frame_count:49
        assertEquals(
            48.0f,
            PerfParsers.parseDrmMeasuredFps("fps: 48.0 duration:1000000 frame_count:49")!!,
            0.01f,
        )
        // 下屏：48.8
        assertEquals(
            48.8f,
            PerfParsers.parseDrmMeasuredFps("fps: 48.8 duration:1000000 frame_count:49\n")!!,
            0.01f,
        )
        // 内核真的报 0 → 返回 0f（由调用方标 STATIC，不是「无数据」）
        assertEquals(
            0f,
            PerfParsers.parseDrmMeasuredFps("fps: 0.0 duration:1000000 frame_count:49")!!,
            0.001f,
        )
        // 兼容无 `fps:` 前缀 / `fps=` 写法
        assertEquals(59.9f, PerfParsers.parseDrmMeasuredFps("59.9")!!, 0.01f)
        assertEquals(120f, PerfParsers.parseDrmMeasuredFps("fps=120")!!, 0.01f)
    }

    @Test
    fun drmMeasuredFpsRejectsGarbageAndOutOfRange() {
        assertNull(PerfParsers.parseDrmMeasuredFps(null))
        assertNull(PerfParsers.parseDrmMeasuredFps(""))
        assertNull(PerfParsers.parseDrmMeasuredFps("Permission denied"))
        assertNull(PerfParsers.parseDrmMeasuredFps("No such file or directory"))
        assertNull(PerfParsers.parseDrmMeasuredFps("fps: -1.0 duration:1000000 frame_count:0"))
        assertNull(PerfParsers.parseDrmMeasuredFps("fps: 300.5 duration:1000000 frame_count:300"))
    }

    @Test
    fun computesRollingMetricsFromDrmSamples() {
        val rm = PerfParsers.computeRateMetrics(floatArrayOf(48.0f, 48.8f, 47.0f), 8)!!
        assertEquals(47.0f, rm.fps, 0.01f) // 最近一次读数
        assertEquals((48.0f + 48.8f + 47.0f) / 3f, rm.avgFps, 0.01f)
        assertEquals(1000f / 47f, rm.frameTimeMs, 0.01f)
        assertTrue("low1=${rm.low1Fps} avg=${rm.avgFps}", rm.low1Fps < rm.avgFps)
        assertTrue(rm.jitterMs >= 0f)

        assertNull(PerfParsers.computeRateMetrics(FloatArray(0)))
        assertNull(PerfParsers.computeRateMetrics(floatArrayOf(0f, 0f)))
    }

    /* ================== KGSL：真机 `0 %` 必须解析成 0 ================== */

    @Test
    fun parsesKgslBusyWithTrailingSpacePercent() {
        // 真机实测：/sys/class/kgsl/kgsl-3d0/gpu_busy_percentage → "0 %"
        assertEquals(0, PerfParsers.parseKgslBusy("0 %", null))
        assertEquals(0, PerfParsers.parseKgslBusy("0%", null))
        assertEquals(0, PerfParsers.parseKgslBusy("0", null))
        assertEquals(42, PerfParsers.parseKgslBusy("42 %", null))
        assertEquals(63, PerfParsers.parseKgslBusy("63%", null))
        assertNull(PerfParsers.parseKgslBusy("", null))
    }
}
