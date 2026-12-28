package com.sour.duoglide.core.perf

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.display.DisplayManager
import android.os.BatteryManager
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.view.Display
import com.sour.duoglide.core.shell.Shell
import java.io.File
import kotlin.math.roundToInt

/**
 * 真实硬件性能采样引擎（docs/性能检测台-数据源.md §7）。
 *
 * ## 生命周期铁律
 * 采样只在「性能页可见且未暂停」时存在：
 * - [start]：进入性能页且非暂停
 * - [pause] / [resume]：暂停时**彻底移除** Handler 回调，冻结最后一份快照并置 `paused = true`
 * - [stop]：面板收起 / 切离性能页，所有 postDelayed 取消，后台 **0% CPU**；不清空环形缓冲，
 *   下次打开从上次的曲线平滑续接
 * - [release]：服务销毁时 `quitSafely()`
 *
 * ## 线程与开销
 * 独立的 `HandlerThread("duoglide-perf")` + `postDelayed` 自调度（项目零协程依赖）。
 * 串行执行：一个 tick 跑完才排下一次，不会叠加。所有对外回调经 `mainHandler` 回主线程。
 *
 * 采样节奏（与文档 §7.3 一致）：
 * | 项 | 周期 | 来源 |
 * |---|---|---|
 * | FPS（`--latency`） | 500/1000 ms（可配） | Shizuku shell |
 * | 层定位（window displays + SF --list，合并成 1 次 shell） | 2 s | Shizuku shell |
 * | CPU / 内存 / 电池 | 1 s | 应用内文件 + API（**不走 shell**） |
 * | GPU / 频率 / 温度 | 2 s | 应用内 sysfs，失败且有 Shizuku 时合并成 1 次 shell |
 *
 * 诚实降级：任何指标读不到就是 `null`（UI 显示 `—`），**永远不填 0、不估算**。
 */
class PerformanceMonitor(
    context: Context,
    private val onSnapshot: (PerfSnapshot) -> Unit,
) {

    private val appContext: Context = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val thread: HandlerThread = HandlerThread("duoglide-perf").apply { start() }
    private val handler = Handler(thread.looper)

    /**
     * 最近一次发布的不可变快照；主线程 `onDraw` 只读这个字段（零锁、零分配）。
     */
    @Volatile
    var snapshot: PerfSnapshot = PerfSnapshot()
        private set

    @Volatile
    private var running = false

    @Volatile
    private var paused = false

    @Volatile
    private var intervalMs = DEFAULT_INTERVAL_MS

    @Volatile
    private var thermalWarnC = DEFAULT_THERMAL_WARN_C

    /* ======================= 以下字段仅采样线程访问 ======================= */

    private var cpuPrev: PerfParsers.CpuTimes? = null
    private var gpuBusyPrev: PerfParsers.KgslBusyPair? = null

    private var mode = FpsMode.SF
    private var presentNs = LongArray(0)
    private var gfxNs = LongArray(0)
    private var sfEmpty = 0
    private var gfxEmpty = 0
    private var layer: String? = null
    /** 本次选层得到的候选缓冲层（最多 3 条，按优先级；逐个探活）。 */
    private var layerCandidates: List<String> = emptyList()
    private var layerPkg: String? = null
    private var layerLabel = ""
    private var lastResolveMs = 0L
    private var panelHzFromSf = 0
    private var auxShellFails = 0
    private var auxShellSkipUntil = 0L

    private var peakCpuC: Float? = null
    private var peakGpuC: Float? = null
    private var peakBatC: Float? = null
    private var peakSkinC: Float? = null

    /* =========================== 60 点环形缓冲 =========================== */

    private val fpsRing = FloatRing(HISTORY_POINTS)
    private val frameRing = FloatRing(HISTORY_POINTS)
    private val cpuRing = FloatRing(HISTORY_POINTS)
    private val gpuRing = FloatRing(HISTORY_POINTS)
    private val pwrRing = FloatRing(HISTORY_POINTS)
    private val cpuTempRing = FloatRing(HISTORY_POINTS)
    private val gpuTempRing = FloatRing(HISTORY_POINTS)
    private val batTempRing = FloatRing(HISTORY_POINTS)
    private val skinTempRing = FloatRing(HISTORY_POINTS)
    /** DRM 硬件帧率序列（`measured_fps` 每次一个瞬时均值），用于滚动 avg / 1% low / jitter。 */
    private val drmRing = FloatRing(HISTORY_POINTS)

    /* ================================ 调度 ================================ */

    private val fpsTick = object : Runnable {
        override fun run() {
            if (!running || paused) return
            runCatching { sampleFps() }
            if (running && !paused) handler.postDelayed(this, intervalMs.toLong())
        }
    }

    private val sysTick = object : Runnable {
        override fun run() {
            if (!running || paused) return
            runCatching { sampleSystem() }
            if (running && !paused) handler.postDelayed(this, SYS_INTERVAL_MS)
        }
    }

    private val auxTick = object : Runnable {
        override fun run() {
            if (!running || paused) return
            runCatching { sampleAux() }
            if (running && !paused) handler.postDelayed(this, AUX_INTERVAL_MS)
        }
    }

    /* ============================== 公开 API ============================== */

    /**
     * 开始采样。仅在性能页可见且未暂停时调用；重复调用等价于应用新配置。
     *
     * @param intervalMs   FPS 采样周期（夹到 300..2000 ms）
     * @param thermalWarnC 温度告警阈值 °C
     */
    fun start(intervalMs: Int = DEFAULT_INTERVAL_MS, thermalWarnC: Int = DEFAULT_THERMAL_WARN_C) {
        val interval = clampInterval(intervalMs)
        this.intervalMs = interval
        this.thermalWarnC = thermalWarnC
        val firstStart = !running
        running = true
        paused = false
        handler.post {
            if (firstStart) {
                // 新会话：峰值与降级计数重置；环形缓冲保留（曲线续接）
                peakCpuC = null
                peakGpuC = null
                peakBatC = null
                peakSkinC = null
                sfEmpty = 0
                gfxEmpty = 0
                cpuPrev = null
                gpuBusyPrev = null
                auxShellFails = 0
                auxShellSkipUntil = 0L
            }
            scheduleAll()
        }
    }

    /** 暂停：移除所有回调，冻结快照并通知 UI（`paused = true`）。 */
    fun pause() {
        if (!running || paused) return
        paused = true
        handler.post {
            handler.removeCallbacksAndMessages(null)
            val s = snapshot.copy(
                paused = true,
                sampleIntervalMs = intervalMs,
                thermalWarnC = thermalWarnC,
                timestampMs = System.currentTimeMillis(),
            )
            commit(s)
        }
    }

    /** 恢复：重新排上三段采样（不清空缓冲）。 */
    fun resume() {
        if (!running || !paused) return
        paused = false
        handler.post {
            val s = snapshot.copy(
                paused = false,
                sampleIntervalMs = intervalMs,
                thermalWarnC = thermalWarnC,
            )
            commit(s)
            scheduleAll()
        }
    }

    /**
     * 彻底停止：面板收起 / 切离性能页 / overlay 拆除时调用。
     * 取消全部 postDelayed，后台零占用；缓冲保留以便下次续接。
     */
    fun stop() {
        if (!running) return
        running = false
        paused = false
        handler.post { handler.removeCallbacksAndMessages(null) }
    }

    /** 设置变更（采样间隔、温度阈值）实时生效，无需重启采样。 */
    fun updateConfig(intervalMs: Int, thermalWarnC: Int) {
        this.intervalMs = clampInterval(intervalMs)
        this.thermalWarnC = thermalWarnC
        handler.post {
            commit(
                snapshot.copy(
                    sampleIntervalMs = this.intervalMs,
                    thermalWarnC = this.thermalWarnC,
                )
            )
            if (running && !paused) scheduleAll()
        }
    }

    /** 服务销毁时调用。 */
    fun release() {
        running = false
        paused = false
        handler.removeCallbacksAndMessages(null)
        runCatching { thread.quitSafely() }
    }

    /* ============================== 调度实现 ============================== */

    private fun scheduleAll() {
        handler.removeCallbacksAndMessages(null)
        if (!running || paused) return
        handler.post(fpsTick)
        handler.post(sysTick)
        handler.post(auxTick)
    }

    private fun commit(s: PerfSnapshot) {
        snapshot = s
        mainHandler.post { onSnapshot(s) }
    }

    /* ============================ FPS：三段式选层 ============================ */

    private fun sampleFps() {
        val nowMs = SystemClock.elapsedRealtime()
        if (!Shell.isAlive() || !Shell.hasPermission()) {
            // 不报错、不刷日志：UI 用 NO_SHIZUKU 显示「需要 Shizuku」
            layer = null
            layerCandidates = emptyList()
            mode = FpsMode.SF
            sfEmpty = 0
            gfxEmpty = 0
            // 仍然给一次**应用内直读** DRM 节点的机会：读得到就照实报硬件帧率，不让卡片空着
            val direct = readDrmMeasuredFps(allowShell = false)
            if (direct != null && direct > DRM_ACTIVE_MIN_FPS) {
                drmRing.push(direct)
                publishDrmFps()
            } else {
                publishFps(FpsStatus.NO_SHIZUKU, FpsSource.NONE, null)
            }
            return
        }

        if (nowMs - lastResolveMs >= RESOLVE_INTERVAL_MS) resolveLayer(nowMs)

        var status = FpsStatus.UNAVAILABLE
        var source = FpsSource.NONE
        var metrics: PerfParsers.FpsMetrics? = null
        // --latency 拿到过环、但最近 1.5 s 没有新帧：交给 DRM 复核，复核不到才承认静止
        var latencyStatic = false

        if (mode == FpsMode.SF) {
            val nowNs = SystemClock.elapsedRealtimeNanos()
            var lockedLayer: String? = null
            var lockedFrames: LongArray = EMPTY_TIMESTAMPS

            // 逐条探活候选层：真机实测容器层 / 写错的层名一律 `0 0 0`，必须立刻换下一条
            for (candidate in candidateLayers()) {
                val safe = PerfParsers.sanitizeLayerName(candidate) ?: continue
                val res = Shell.execBlocking("dumpsys SurfaceFlinger --latency '$safe'")
                if (!res.ok && res.out.isEmpty()) continue
                val fresh = PerfParsers.parseSurfaceFlingerLatency(res.out)
                if (fresh.vsyncPeriodNs > 0L) panelHzFromSf = fresh.refreshHz
                // ≥2 个非零真实时间戳才算拿到帧（解析层已滤掉 0 与哨兵）
                if (fresh.presentTimesNs.size < 2) continue
                lockedLayer = safe
                lockedFrames = if (safe == layer) {
                    PerfParsers.mergeTimestamps(presentNs, fresh.presentTimesNs)
                } else {
                    fresh.presentTimesNs
                }
                break
            }

            if (lockedLayer != null) {
                layer = lockedLayer
                presentNs = lockedFrames
                sfEmpty = 0
                val m = PerfParsers.computeFpsMetrics(presentNs, nowNs)
                if (m.isStatic) {
                    latencyStatic = true
                } else {
                    metrics = m
                    source = FpsSource.SURFACE_FLINGER
                    status = FpsStatus.ACTIVE
                }
            }
        }

        /*
         * 第二引擎：高通 DRM 内核帧率（读一次 < 0.2 ms）。
         * `--latency` 全 0 / 层名无解 / 面板刚静止时，这里必须给出真实数字，
         * 保证任何游戏、桌面、模拟器在上屏 0.5 s 内都有 FPS。
         */
        if (status != FpsStatus.ACTIVE) {
            val drm = readDrmMeasuredFps(allowShell = true)
            if (drm != null) {
                drmRing.push(drm)
                if (drm > DRM_ACTIVE_MIN_FPS) {
                    val rm = PerfParsers.computeRateMetrics(drmRing.snapshot(), DRM_WINDOW_SAMPLES)
                    if (rm != null) {
                        metrics = PerfParsers.FpsMetrics(
                            fps = rm.fps,
                            frameTimeMs = rm.frameTimeMs,
                            avgFps = rm.avgFps,
                            low1Fps = rm.low1Fps,
                            jitterMs = rm.jitterMs,
                            stallCount = 0,
                            isStatic = false,
                        )
                        source = FpsSource.DRM_HARDWARE
                        status = FpsStatus.ACTIVE
                        sfEmpty = 0
                    }
                } else if (!latencyStatic) {
                    // 内核确实报 0：诚实标「静止」，绝不拿 0 冒充数字
                    status = FpsStatus.STATIC
                    source = FpsSource.DRM_HARDWARE
                }
            }
            if (status == FpsStatus.UNAVAILABLE && latencyStatic) {
                status = FpsStatus.STATIC
                source = FpsSource.SURFACE_FLINGER
            }
        }

        // 第三兜底：gfxinfo framestats（只有前两条都彻底没数据时才吃这次 ~200 ms 的 dumpsys）
        if (status == FpsStatus.UNAVAILABLE) {
            if (mode == FpsMode.GFXINFO) {
                val pkg = layerPkg
                if (pkg != null && PerfParsers.isSafePackageName(pkg)) {
                    val nowNs = SystemClock.elapsedRealtimeNanos()
                    val res = Shell.execBlocking("dumpsys gfxinfo $pkg framestats")
                    val ex = PerfParsers.parseGfxinfoFramestatsEx(res.out)
                    if (ex.hasFrames) {
                        gfxNs = ex.timesNs
                        gfxEmpty = 0
                        val gfxSource =
                            if (ex.fromPresentTime) FpsSource.GFXINFO_PRESENT else FpsSource.GFXINFO_DRAW
                        val m = PerfParsers.computeFpsMetrics(gfxNs, nowNs)
                        source = gfxSource
                        if (m.isStatic) {
                            status = FpsStatus.STATIC
                        } else {
                            metrics = m
                            status = FpsStatus.ACTIVE
                        }
                    } else {
                        gfxEmpty++
                        if (gfxEmpty >= EMPTY_STREAK_TO_DEGRADE) {
                            // 降级也拿不到数据：回到主路径并重新选层
                            mode = FpsMode.SF
                            sfEmpty = 0
                            gfxNs = EMPTY_TIMESTAMPS
                            layer = null
                            layerCandidates = emptyList()
                        }
                    }
                }
            } else {
                sfEmpty++
                if (sfEmpty >= EMPTY_STREAK_TO_DEGRADE) {
                    mode = FpsMode.GFXINFO
                    gfxEmpty = 0
                }
            }
        }

        publishFps(status, source, metrics)
    }

    /** 本次 tick 要探活的层：优先用新解析出的候选表，没有再退回已锁定的单层。 */
    private fun candidateLayers(): List<String> {
        val c = layerCandidates
        if (c.isNotEmpty()) return c
        val single = layer ?: return emptyList()
        return listOf(single)
    }

    /**
     * 上屏 DRM 内核帧率（`fps: 48.0 duration:1000000 frame_count:49`）。
     *
     * 先应用内直读（部分机型 app 可读，< 0.2 ms）；被 SELinux 拒（EACCES）时才走
     * **一条**轻 shell 读（`read` 内建，零 fork），且按 crtc 索引区分屏。
     * 读不到返回 null —— 不猜、不估算、不填 0。
     */
    private fun readDrmMeasuredFps(allowShell: Boolean): Float? {
        for (node in DRM_UPPER_NODES) {
            val text = readFileOrNull(node) ?: continue
            PerfParsers.parseDrmMeasuredFps(text)?.let { return it }
        }
        if (!allowShell || !Shell.isAlive() || !Shell.hasPermission()) return null
        val r = Shell.execBlocking(DRM_PROBE)
        if (r.out.isEmpty()) return null
        var fallback: Float? = null
        for (line in r.out.lineSequence()) {
            if (line.length < 4 || line[0] != 'D' || line[2] != '|') continue
            val index = line.substring(1, 2)
            val v = PerfParsers.parseDrmMeasuredFps(line.substring(3)) ?: continue
            if (index == UPPER_CRTC_INDEX) return v
            if (fallback == null) fallback = v
        }
        return fallback
    }

    /** DRM 兜底发布：fps / frameTime / avg / 1% low / jitter 全按硬件读数序列算，历史环照常写入。 */
    private fun publishDrmFps() {
        val rm = PerfParsers.computeRateMetrics(drmRing.snapshot(), DRM_WINDOW_SAMPLES)
        val metrics = if (rm == null) {
            null
        } else {
            PerfParsers.FpsMetrics(
                fps = rm.fps,
                frameTimeMs = rm.frameTimeMs,
                avgFps = rm.avgFps,
                low1Fps = rm.low1Fps,
                jitterMs = rm.jitterMs,
                stallCount = 0,
                isStatic = false,
            )
        }
        publishFps(
            if (metrics == null) FpsStatus.STATIC else FpsStatus.ACTIVE,
            FpsSource.DRM_HARDWARE,
            metrics,
        )
    }

    private fun publishFps(
        status: FpsStatus,
        source: FpsSource,
        metrics: PerfParsers.FpsMetrics?,
    ) {
        val active = status == FpsStatus.ACTIVE
        if (active) {
            metrics?.fps?.let { fpsRing.push(it) }
            metrics?.frameTimeMs?.let { frameRing.push(it) }
        }
        commit(
            snapshot.copy(
                fps = if (active) metrics?.fps else null,
                frameTimeMs = if (active) metrics?.frameTimeMs else null,
                avgFps = if (active) metrics?.avgFps else null,
                low1Fps = if (active) metrics?.low1Fps else null,
                jitterMs = if (active) metrics?.jitterMs else null,
                stallCount = metrics?.stallCount ?: 0,
                fpsStatus = status,
                fpsSource = source,
                targetLayerLabel = layerLabel,
                refreshHz = refreshHz(),
                fpsHistory = fpsRing.snapshot(),
                fpsHistoryCount = fpsRing.size,
                frameTimeHistory = frameRing.snapshot(),
                frameTimeHistoryCount = frameRing.size,
                paused = false,
                sampleIntervalMs = intervalMs,
                thermalWarnC = thermalWarnC,
                timestampMs = System.currentTimeMillis(),
            )
        )
    }

    /**
     * 层定位：把 `dumpsys window displays` 与 `dumpsys SurfaceFlinger --list` 合成**一次** shell
     * 调用（省一次进程创建，§2.9）。用 `@@L` 分段标记，不依赖行号。
     */
    private fun resolveLayer(nowMs: Long) {
        lastResolveMs = nowMs
        val r = Shell.execBlocking("dumpsys window displays; echo $LIST_MARK; dumpsys SurfaceFlinger --list")
        if (r.out.isEmpty()) return
        val idx = r.out.indexOf(LIST_MARK)
        val winOut = if (idx >= 0) r.out.substring(0, idx) else r.out
        val listOut = if (idx >= 0) r.out.substring(idx + LIST_MARK.length) else ""

        val focus = PerfParsers.parseFocusedWindowByDisplay(winOut)[UPPER_DISPLAY_ID]
        val focusHash = focus?.hash
        val focusPkg = focus?.pkg?.takeIf { it != OWN_PKG }
        // Android 16 扁平树：一次给出最多 3 条候选（BLAST 主层 → 窗口子缓冲层 → 兜底）
        val candidates = PerfParsers.resolveBufferLayerCandidates(
            sfList = listOut,
            displayId = UPPER_DISPLAY_ID,
            focusHash = focusHash,
            pkg = focusPkg,
            component = focus?.component,
        )
        layerCandidates = candidates
        val resolved = candidates.firstOrNull()

        if (resolved != null) {
            if (resolved != layer) {
                // 目标层变了：旧时间戳属于另一条 surface，必须清掉（否则会算进已消失的帧）
                presentNs = EMPTY_TIMESTAMPS
                sfEmpty = 0
                mode = FpsMode.SF
            }
            layer = resolved
        } else {
            layer = null
        }

        val newPkg = focusPkg ?: pkgFromLayerName(candidates.firstOrNull())
        if (newPkg != layerPkg) {
            layerPkg = newPkg
            layerLabel = labelFor(newPkg)
        }
    }

    private fun pkgFromLayerName(name: String?): String? {
        if (name.isNullOrEmpty()) return null
        var s = name
        val bracket = s.indexOf('[')
        if (bracket >= 0) s = s.substring(bracket + 1)
        val slash = s.indexOf('/')
        if (slash <= 0) return null
        val p = s.substring(0, slash)
        return if (PerfParsers.isSafePackageName(p)) p else null
    }

    private fun labelFor(pkg: String?): String {
        if (pkg.isNullOrEmpty()) return "上屏 · 未知"
        val name = runCatching {
            val pm = appContext.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
        }.getOrNull() ?: pkg.substringAfterLast('.')
        return "上屏 · $name"
    }

    private fun refreshHz(): Int {
        if (panelHzFromSf > 0) return panelHzFromSf
        return runCatching {
            val dm = appContext.getSystemService(DisplayManager::class.java)
            dm?.getDisplay(Display.DEFAULT_DISPLAY)?.mode?.refreshRate?.roundToInt() ?: 0
        }.getOrDefault(0)
    }

    /* ====================== CPU / 内存 / 电池（应用内，1 s） ====================== */

    private fun sampleSystem() {
        val cpu = readCpuPercent()
        val mem = readMemory()
        val bat = readBattery()
        val watts = readPowerWatts(bat.charging, bat.voltageUv)
        val batTempC = bat.tempC

        if (cpu != null) cpuRing.push(cpu.toFloat())
        if (watts != null) pwrRing.push(watts)
        if (batTempC != null) {
            peakBatC = maxTemp(peakBatC, batTempC)
            batTempRing.push(batTempC)
        }

        val usedMb = (mem.totalMb - mem.availMb).coerceAtLeast(0L)
        val totalGb = mem.totalMb / 1024f
        val usedGb = usedMb / 1024f
        val availGb = mem.availMb / 1024f
        val memPct = if (totalGb > 0f) ((usedGb / totalGb) * 100f).roundToInt().coerceIn(0, 100) else 0

        commit(
            snapshot.copy(
                cpuPercent = cpu,
                memUsedGb = usedGb,
                memTotalGb = totalGb,
                memAvailGb = availGb,
                memPercent = memPct,
                memUsedMb = usedMb,
                memTotalMb = mem.totalMb,
                memAvailMb = mem.availMb,
                powerWatts = watts,
                isCharging = bat.charging,
                batteryPercent = bat.percent,
                batteryTempC = batTempC ?: snapshot.batteryTempC,
                peakBatC = peakBatC,
                cpuHistory = cpuRing.snapshot(),
                cpuHistoryCount = cpuRing.size,
                pwrHistory = pwrRing.snapshot(),
                pwrHistoryCount = pwrRing.size,
                paused = false,
                sampleIntervalMs = intervalMs,
                thermalWarnC = thermalWarnC,
                timestampMs = System.currentTimeMillis(),
            )
        )
    }

    /** 整机 CPU：`/proc/stat` 差分（应用内直接读，无需 shell）。 */
    private fun readCpuPercent(): Int? {
        val text = runCatching { File("/proc/stat").readText() }.getOrNull() ?: return null
        val cur = PerfParsers.parseProcStat(text.substringBefore('\n')) ?: return null
        val prev = cpuPrev
        cpuPrev = cur
        return if (prev == null) null else PerfParsers.computeCpuPercent(prev, cur)
    }

    private class MemRead(val totalMb: Long, val availMb: Long)

    /** `ActivityManager.MemoryInfo`（首选）→ `/proc/meminfo`（兜底）；都拿不到返回 0。 */
    private fun readMemory(): MemRead {
        runCatching {
            val am = appContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            if (am != null) {
                val mi = ActivityManager.MemoryInfo()
                am.getMemoryInfo(mi)
                if (mi.totalMem > 0L) return MemRead(mi.totalMem / MB, mi.availMem / MB)
            }
        }
        val text = runCatching { File("/proc/meminfo").readText() }.getOrNull()
        val pair = if (text == null) null else PerfParsers.parseProcMeminfo(text)
        return if (pair != null) MemRead(pair.first / 1024L, pair.second / 1024L) else MemRead(0L, 0L)
    }

    private class BatteryRead(
        val percent: Int,
        val charging: Boolean,
        val tempC: Float?,
        val voltageUv: Long?,
    )

    /** 电量 / 充电态 / 电池温度 / 电压：免费广播，无需权限。 */
    private fun readBattery(): BatteryRead = runCatching {
        val i = appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            ?: return@runCatching BatteryRead(0, false, null, null)
        val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        val pct = if (level >= 0 && scale > 0) (level * 100 / scale).coerceIn(0, 100) else 0
        val status = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        val raw = i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
        val temp = if (raw != Int.MIN_VALUE && raw > -1000) raw / 10f else null
        // 电压只能从这里或 sysfs 拿：BatteryManager 没有 VOLTAGE_NOW 这个 property 常量
        // （只有 CURRENT_NOW / CAPACITY / CHARGE_COUNTER …）。EXTRA_VOLTAGE 单位 mV，转 µV。
        val mv = i.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1)
        val uv = if (mv in 1..20_000) mv * 1000L else null
        BatteryRead(pct, charging, temp, uv)
    }.getOrDefault(BatteryRead(0, false, null, null))

    /**
     * 电池侧整机功率（W）。
     *
     * - 电流：`getLongProperty(CURRENT_NOW)`；不支持的机型返回 `Long.MIN_VALUE`，
     *   由 [PerfParsers.calibratePowerWatts] 统一拒掉 → null（不显示假功率）。
     * - 电压：`EXTRA_VOLTAGE`（mV→µV）优先；广播没给（部分机型恒为 0）时回退
     *   `/sys/class/power_supply/{battery,bms}/voltage_now`（µV）。两处都拿不到 → 功率缺失。
     */
    private fun readPowerWatts(charging: Boolean, voltageUv: Long?): Float? = runCatching {
        val bm = appContext.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
            ?: return@runCatching null
        val voltsUv = voltageUv ?: readSysfsVoltageUv() ?: return@runCatching null
        PerfParsers.calibratePowerWatts(
            voltsUv,
            bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW),
            charging,
        )
    }.getOrNull()

    /** 电压兜底（µV）。应用侧常被 SELinux 拒 → 直接 null，不重试。 */
    private fun readSysfsVoltageUv(): Long? {
        for (node in VOLTAGE_NODES) {
            val text = runCatching { File(node).readText() }.getOrNull() ?: continue
            val v = text.trim().toLongOrNull() ?: continue
            if (v in 1_000_000L..20_000_000L) return v
        }
        return null
    }

    /* ==================== GPU / 频率 / 温度（应用内优先，2 s） ==================== */

    private fun sampleAux() {
        val now = SystemClock.elapsedRealtime()
        val direct = readAuxDirect()

        var readings = direct
        val needShell = direct.cpuTempC == null || direct.gpuTempC == null || direct.cpuFreqGhz == null
        if (needShell && now >= auxShellSkipUntil && Shell.isAlive() && Shell.hasPermission()) {
            val sh = readAuxShell()
            readings = mergeAux(direct, sh)
            if (sh.cpuTempC == null && sh.gpuTempC == null && sh.gpuBusyRaw == null) {
                // 连续读不到 -> 30 s 内不再重试，避免失败风暴（文档 §11）
                auxShellFails++
                if (auxShellFails >= 3) {
                    auxShellFails = 0
                    auxShellSkipUntil = now + AUX_RETRY_BACKOFF_MS
                }
            } else {
                auxShellFails = 0
            }
        }

        val gpuPct = PerfParsers.parseKgslBusy(readings.gpuBusyRaw, readings.gpuBusyPairRaw, gpuBusyPrev)
        PerfParsers.parseKgslBusyPair(readings.gpuBusyPairRaw)?.let { gpuBusyPrev = it }

        val cpuTemp = readings.cpuTempC
        val gpuTemp = readings.gpuTempC
        val batTemp = readings.batTempC
        val skinTemp = readings.skinTempC

        if (cpuTemp != null) peakCpuC = maxTemp(peakCpuC, cpuTemp)
        if (gpuTemp != null) peakGpuC = maxTemp(peakGpuC, gpuTemp)
        if (batTemp != null) peakBatC = maxTemp(peakBatC, batTemp)
        if (skinTemp != null) peakSkinC = maxTemp(peakSkinC, skinTemp)

        // 四个温度序列必须等长：缺失点填 NaN，绘图时跳过
        cpuTempRing.push(cpuTemp ?: Float.NaN)
        gpuTempRing.push(gpuTemp ?: Float.NaN)
        batTempRing.push(batTemp ?: Float.NaN)
        skinTempRing.push(skinTemp ?: Float.NaN)
        if (gpuPct != null) gpuRing.push(gpuPct.toFloat())

        commit(
            snapshot.copy(
                cpuFreqGhz = readings.cpuFreqGhz,
                cpuTempC = cpuTemp,
                gpuPercent = gpuPct,
                gpuFreqMhz = readings.gpuMhz,
                gpuTempC = gpuTemp,
                gpuModel = readings.gpuModel,
                batteryTempC = batTemp ?: snapshot.batteryTempC,
                skinTempC = skinTemp,
                peakCpuC = peakCpuC,
                peakGpuC = peakGpuC,
                peakBatC = peakBatC,
                peakSkinC = peakSkinC,
                gpuHistory = gpuRing.snapshot(),
                gpuHistoryCount = gpuRing.size,
                cpuTempHistory = cpuTempRing.snapshot(),
                gpuTempHistory = gpuTempRing.snapshot(),
                batTempHistory = batTempRing.snapshot(),
                skinTempHistory = skinTempRing.snapshot(),
                tempHistoryCount = cpuTempRing.size,
                paused = false,
                sampleIntervalMs = intervalMs,
                thermalWarnC = thermalWarnC,
                timestampMs = System.currentTimeMillis(),
            )
        )
    }

    /** 应用内直接读 sysfs（< 1 ms）；多半对 app 是 EACCES，读不到就留 null。 */
    private fun readAuxDirect(): AuxReadings {
        val aux = AuxReadings()

        runCatching {
            val base = File("/sys/devices/system/cpu/cpufreq")
            val dirs = base.listFiles() ?: return@runCatching
            var maxKhz = 0L
            for (d in dirs) {
                if (!d.name.startsWith("policy")) continue
                val v = runCatching { File(d, "scaling_cur_freq").readText().trim().toLongOrNull() }
                    .getOrNull() ?: continue
                if (v > maxKhz) maxKhz = v
            }
            if (maxKhz > 0L) aux.cpuFreqGhz = maxKhz / 1_000_000f
        }

        aux.gpuBusyRaw = readFileOrNull("/sys/class/kgsl/kgsl-3d0/gpu_busy_percentage")
        aux.gpuBusyPairRaw = readFileOrNull("/sys/class/kgsl/kgsl-3d0/gpubusy")
        val clk = readFileOrNull("/sys/class/kgsl/kgsl-3d0/gpuclk")
            ?: readFileOrNull("/sys/class/kgsl/kgsl-3d0/devfreq/cur_freq")
        if (clk != null) clk.trim().toLongOrNull()?.let { if (it > 0L) aux.gpuMhz = hzToMhz(it) }
        aux.gpuTempC = PerfParsers.parseThermalTempC(readFileOrNull("/sys/class/kgsl/kgsl-3d0/gpu_temp"))
        if (aux.gpuTempC == null) {
            // 真机实测：Retroid Pocket Duo（Adreno 722）只有 `temp`（47300 = 47.3 °C）
            aux.gpuTempC = PerfParsers.parseThermalTempC(readFileOrNull("/sys/class/kgsl/kgsl-3d0/temp"))
        }
        aux.gpuModel = readFileOrNull("/sys/class/kgsl/kgsl-3d0/gpu_model") ?: ""

        runCatching {
            val zones = File("/sys/class/thermal").listFiles() ?: return@runCatching
            zones.take(MAX_THERMAL_ZONES).forEach { z ->
                if (!z.name.startsWith("thermal_zone")) return@forEach
                val type = runCatching { File(z, "type").readText().trim() }.getOrNull()
                if (type.isNullOrEmpty()) return@forEach
                val temp = PerfParsers.parseThermalTempC(
                    runCatching { File(z, "temp").readText() }.getOrNull()
                ) ?: return@forEach
                aux.addThermal(type, temp)
            }
        }
        aux.finishThermal()
        return aux
    }

    /**
     * 一次 shell 拿全 CPU 频率 + GPU + 热区温度。
     *
     * 全部用 shell 内建 `read` 重定向读文件：**不 fork**（`cat` × 50 个热区会比省下的解析更贵）。
     */
    private fun readAuxShell(): AuxReadings {
        val aux = AuxReadings()
        val r = Shell.execBlocking(AUX_PROBE)
        if (r.out.isEmpty()) return aux
        var maxKhz = 0L
        for (line in r.out.lineSequence()) {
            if (line.length < 3 || line[1] != '|') continue
            val rest = line.substring(2)
            when (line[0]) {
                'F' -> {
                    val v = rest.substringAfter('|').trim().toLongOrNull()
                    if (v != null && v > maxKhz) maxKhz = v
                }
                'B' -> aux.gpuBusyRaw = rest
                'U' -> aux.gpuBusyPairRaw = rest
                'K' -> rest.trim().toLongOrNull()?.let { if (it > 0L) aux.gpuMhz = hzToMhz(it) }
                'J' -> aux.gpuTempC = PerfParsers.parseThermalTempC(rest)
                'M' -> aux.gpuModel = rest.trim()
                'T' -> {
                    val type = rest.substringBefore('|').trim()
                    val temp = PerfParsers.parseThermalTempC(rest.substringAfter('|', ""))
                    if (type.isNotEmpty() && temp != null) aux.addThermal(type, temp)
                }
            }
        }
        if (maxKhz > 0L) aux.cpuFreqGhz = maxKhz / 1_000_000f
        aux.finishThermal()
        return aux
    }

    private fun mergeAux(direct: AuxReadings, shell: AuxReadings): AuxReadings {
        val out = AuxReadings()
        out.cpuFreqGhz = direct.cpuFreqGhz ?: shell.cpuFreqGhz
        out.cpuTempC = direct.cpuTempC ?: shell.cpuTempC
        out.gpuMhz = direct.gpuMhz ?: shell.gpuMhz
        out.gpuTempC = direct.gpuTempC ?: shell.gpuTempC
        out.gpuModel = if (direct.gpuModel.isNotEmpty()) direct.gpuModel else shell.gpuModel
        out.batTempC = direct.batTempC ?: shell.batTempC
        out.skinTempC = direct.skinTempC ?: shell.skinTempC
        out.gpuBusyRaw = direct.gpuBusyRaw ?: shell.gpuBusyRaw
        out.gpuBusyPairRaw = direct.gpuBusyPairRaw ?: shell.gpuBusyPairRaw
        return out
    }

    private fun readFileOrNull(path: String): String? =
        runCatching { File(path).readText().trim() }.getOrNull()?.takeIf { it.isNotEmpty() }

    private fun hzToMhz(v: Long): Int = if (v > 10_000_000L) (v / 1_000_000L).toInt() else v.toInt()

    private fun maxTemp(old: Float?, v: Float): Float = if (old == null || v > old) v else old

    /* ============================== 内部工具 ============================== */

    private enum class FpsMode { SF, GFXINFO }

    /**
     * 一次 2 s 采样拿到的原始读数（单位已在解析时归一）。
     */
    private class AuxReadings {
        var cpuFreqGhz: Float? = null
        var cpuTempC: Float? = null
        var gpuMhz: Int? = null
        var gpuTempC: Float? = null
        var gpuModel: String = ""
        var batTempC: Float? = null
        var skinTempC: Float? = null
        private var otherTempC: Float? = null
        var gpuBusyRaw: String? = null
        var gpuBusyPairRaw: String? = null

        /** 机身热区候选（`sys-therm-*` / `skin-therm` / `xo-therm` …）：取中位数，抗单点异常。 */
        private val skinCandidates = ArrayList<Float>(10)

        /**
         * 按 thermal_zone 的 `type` 关键字归类：
         * - CPU / GPU / 电池同类**取最大值**（同簇多点取最热，符合「这颗核多热」的语义）；
         * - 机身（`sys-therm-*` 等）**先收集再取中位数**：真机 58 个热区里有
         *   `thermal_zone48: sys-therm-6 = 82938`（82.9 °C）这种明显异常点，
         *   取 max 会被单点污染，取中位数才是真实机身温度。
         */
        fun addThermal(type: String, tempC: Float) {
            val t = type.lowercase()
            when {
                t.contains("gpu") || t.contains("gpuss") || t.contains("kgsl") ->
                    gpuTempC = maxOld(gpuTempC, tempC)
                t.contains("batt") || t.contains("bms") ->
                    batTempC = maxOld(batTempC, tempC)
                t.contains("cpu") || t.contains("cpuss") || t.contains("soc") ||
                    t.contains("cluster") || t.contains("kryo") || t.contains("big") ||
                    t.contains("little") || t.contains("silver") || t.contains("gold") ->
                    cpuTempC = maxOld(cpuTempC, tempC)
                t.contains("sys-therm") || t.contains("skin") || t.contains("xo-therm") ||
                    t.contains("quiet") || t.contains("shell") || t.contains("back") ||
                    t.contains("case") ->
                    if (tempC.isFinite() && tempC >= SKIN_MIN_C && tempC <= SKIN_MAX_C) {
                        skinCandidates.add(tempC)
                    }
                else -> otherTempC = maxOld(otherTempC, tempC)
            }
        }

        /** 机身温度取候选**中位数**；一个都没有时才用最热的其它热区做代理。 */
        fun finishThermal() {
            if (skinCandidates.isNotEmpty()) skinTempC = medianOf(skinCandidates)
            if (skinTempC == null) skinTempC = otherTempC ?: batTempC ?: cpuTempC
        }

        private fun medianOf(values: List<Float>): Float {
            val sorted = values.sorted()
            val n = sorted.size
            return if (n % 2 == 1) sorted[n / 2] else (sorted[n / 2 - 1] + sorted[n / 2]) / 2f
        }

        private fun maxOld(old: Float?, v: Float): Float = if (old == null || v > old) v else old

        private companion object {
            /** 机身温度合理区间：低于 15 °C（未校准/占位）或高于 75 °C（异常点）都剔除。 */
            const val SKIN_MIN_C = 15f
            const val SKIN_MAX_C = 75f
        }
    }

    private companion object {
        const val DEFAULT_INTERVAL_MS = 500
        const val DEFAULT_THERMAL_WARN_C = 70
        const val SYS_INTERVAL_MS = 1000L
        const val AUX_INTERVAL_MS = 2000L
        const val RESOLVE_INTERVAL_MS = 2000L
        const val EMPTY_STREAK_TO_DEGRADE = 3
        const val AUX_RETRY_BACKOFF_MS = 30_000L
        const val HISTORY_POINTS = 60
        /** 真机实测 58 个热区（thermal_zone0..57），按 80 留余量。 */
        const val MAX_THERMAL_ZONES = 80
        const val MB = 1024L * 1024L
        /** DRM 硬件帧率的滚动窗口（采样点）：8 × 0.5 s ≈ 4 s，够算 1% low 又跟得上变化。 */
        const val DRM_WINDOW_SAMPLES = 8
        /** 低于这个值就按「内核报静止」处理（节点本身分辨率 0.1 fps）。 */
        const val DRM_ACTIVE_MIN_FPS = 0.5f
        /** 上屏（display 0）对应的 sde-crtc 索引（真机实测：card0-sde-crtc-0）。 */
        const val UPPER_CRTC_INDEX = "0"

        /** 电压兜底节点（µV）；顺序即优先级。 */
        val VOLTAGE_NODES = arrayOf(
            "/sys/class/power_supply/battery/voltage_now",
            "/sys/class/power_supply/bms/voltage_now",
        )

        /**
         * 上屏 DRM 硬件帧率节点（应用内直读；EACCES 时才走 [DRM_PROBE]）。
         *
         * 真机实测只读 display 0 的 crtc，避免把下屏数字当成上屏。`measured_fps` 读一次
         * < 0.2 ms，是最便宜也最硬的 FPS 来源。
         */
        val DRM_UPPER_NODES = arrayOf(
            "/sys/class/drm/card0-sde-crtc-0/measured_fps",
        )

        /** 空时间戳占位（避免每 tick 新建 LongArray）。 */
        val EMPTY_TIMESTAMPS = LongArray(0)

        /** 上屏（Retroid Pocket Duo 的主屏 = display 0）。 */
        const val UPPER_DISPLAY_ID = 0
        const val OWN_PKG = "com.sour.duoglide"

        /** `--list` 分段标记（不会出现在 dumpsys 正常输出里）。 */
        const val LIST_MARK = "@@duoglide-layers"

        /**
         * 组合探针：CPU 簇频率 + KGSL + 热区，一条 `sh -c` 内完成，全用内建 `read`，零 fork。
         * 输出协议（`|` 分隔，Kotlin 侧按首字符分派）：
         * `F|policy路径|kHz` `B|busy%` `U|busy total` `K|gpuclk` `J|gpu_temp` `M|model` `T|type|temp`
         */
        val AUX_PROBE: String = """
            for p in /sys/devices/system/cpu/cpufreq/policy*; do v=; { read -r v < ${'$'}p/scaling_cur_freq; } 2>/dev/null; if [ -n "${'$'}v" ]; then echo "F|${'$'}p|${'$'}v"; fi; done
            b=; { IFS= read -r b < /sys/class/kgsl/kgsl-3d0/gpu_busy_percentage; } 2>/dev/null; if [ -n "${'$'}b" ]; then echo "B|${'$'}b"; fi
            u=; { read -r u < /sys/class/kgsl/kgsl-3d0/gpubusy; } 2>/dev/null; if [ -n "${'$'}u" ]; then echo "U|${'$'}u"; fi
            k=; { read -r k < /sys/class/kgsl/kgsl-3d0/gpuclk; } 2>/dev/null; if [ -z "${'$'}k" ]; then { read -r k < /sys/class/kgsl/kgsl-3d0/devfreq/cur_freq; } 2>/dev/null; fi; if [ -n "${'$'}k" ]; then echo "K|${'$'}k"; fi
            j=; { read -r j < /sys/class/kgsl/kgsl-3d0/gpu_temp; } 2>/dev/null; if [ -z "${'$'}j" ]; then { read -r j < /sys/class/kgsl/kgsl-3d0/temp; } 2>/dev/null; fi; if [ -n "${'$'}j" ]; then echo "J|${'$'}j"; fi
            m=; { IFS= read -r m < /sys/class/kgsl/kgsl-3d0/gpu_model; } 2>/dev/null; if [ -n "${'$'}m" ]; then echo "M|${'$'}m"; fi
            for z in /sys/class/thermal/thermal_zone*; do t=; v=; { IFS= read -r t < "${'$'}z/type"; } 2>/dev/null; { read -r v < "${'$'}z/temp"; } 2>/dev/null; if [ -n "${'$'}t" ] && [ -n "${'$'}v" ]; then echo "T|${'$'}t|${'$'}v"; fi; done
        """.trimIndent()

        /**
         * DRM 帧率探针：一条 `sh` 内读完所有 crtc 节点，`read` 内建、零 fork（< 5 ms）。
         * 输出协议：`D<crtc索引>|<原始内容>`，Kotlin 侧优先取索引 0（上屏）。
         */
        val DRM_PROBE: String = """
            for i in 0 1 2 3; do f=/sys/class/drm/card0-sde-crtc-${'$'}i/measured_fps; v=; { IFS= read -r v < "${'$'}f"; } 2>/dev/null; if [ -n "${'$'}v" ]; then echo "D${'$'}i|${'$'}v"; fi; done
        """.trimIndent()

        fun clampInterval(ms: Int): Int = ms.coerceIn(300, 2000)
    }
}

/**
 * 定长环形缓冲：只在采样线程写，`snapshot()` 输出**按时间升序、长度 = size** 的拷贝
 * （UI 直接按下标画，不用懂环的 head）。
 */
private class FloatRing(private val cap: Int) {

    private val buf = FloatArray(cap)
    private var head = 0

    var size = 0
        private set

    fun push(v: Float) {
        buf[head] = v
        head = (head + 1) % cap
        if (size < cap) size++
    }

    fun snapshot(): FloatArray {
        if (size == 0) return EMPTY
        val out = FloatArray(size)
        for (i in 0 until size) {
            var idx = head - size + i
            if (idx < 0) idx += cap
            out[i] = buf[idx]
        }
        return out
    }

    private companion object {
        val EMPTY = FloatArray(0)
    }
}
