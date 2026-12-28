package com.sour.duoglide.core.perf

import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * 性能快照的三态 FPS 语义（docs/性能检测台-数据源.md §2.7）。
 *
 * 「静止」与「不可用」必须分开：[STATIC] 表示层定位成功但窗口内没有新帧提交
 * （桌面静止时实测只有 ~12 fps，直接显示会误导成掉帧）；[UNAVAILABLE] 表示
 * 根本测不到（无 present fence / 层名无解）。两者都绝不显示 0。
 */
enum class FpsStatus {
    /** 有更新：窗口内新增帧 ≥ 2 且平均间隔 ≤ 250 ms，可以给真实呈现率。 */
    ACTIVE,

    /** 静止：窗口内 0 帧或所有间隔 > 250 ms，UI 显示「静止」。 */
    STATIC,

    /** Shizuku 未运行 / 未授权：UI 显示「需要 Shizuku」。 */
    NO_SHIZUKU,

    /** 层无法定位 / 设备无 present fence / 连续无数据：UI 显示「—」。 */
    UNAVAILABLE,
}

/** FPS 数据来源，UI 必须把来源标出来（数字含义不同）。 */
enum class FpsSource {
    /** `dumpsys SurfaceFlinger --latency` 的 actualPresentTime = 真实呈现率。 */
    SURFACE_FLINGER,

    /** `dumpsys gfxinfo <pkg> framestats` 的 DisplayPresentTime = 真实上屏时间。 */
    GFXINFO_PRESENT,

    /** `dumpsys gfxinfo <pkg> framestats` 的 FrameCompleted = 绘帧率（不是呈现率！）。 */
    GFXINFO_DRAW,

    /**
     * 高通内核 DRM 节点 `…/card0-sde-crtc-0/measured_fps` = 真机硬件呈现率。
     *
     * 真机实测（Retroid Pocket Duo / Adreno 722）：`fps: 48.0 duration:1000000 frame_count:49`。
     * 它是 `--latency` 拿不到真实时间戳（层名无解 / 面板静止）时的**硬件兜底**，
     * UI 用 [PerfSnapshot.fpsNoteText] 的「DRM 硬件帧率」标注，不冒充 SurfaceFlinger 精确值。
     */
    DRM_HARDWARE,

    /** 无来源。 */
    NONE,
}

/**
 * 运行应用内存项（供「内存详情与运行应用管理」弹层使用）。
 *
 * @param displayId 0 = 上屏前台 / 2 = 下屏前台 / -1 = 后台
 * @param isSelfOrSystemCore 本应用或系统核心进程，清理时必须排除（防止自杀）
 */
data class RunningAppMem(
    val packageName: String,
    val label: String,
    val pid: Int,
    val pssMb: Float,
    val isForeground: Boolean,
    val displayId: Int,
    val isSelfOrSystemCore: Boolean,
) {
    /** 该进程能否被「清理后台」选中。 */
    val cleanable: Boolean get() = !isForeground && !isSelfOrSystemCore
}

private val EMPTY_FLOATS = FloatArray(0)

/**
 * 一帧采样结果的**不可变**快照。
 *
 * 设计约束（docs/性能检测台-数据源.md §7.2）：
 * - 采样线程 new 一个完整对象，通过 `@Volatile` 发布；主线程 `onDraw` 只读，跨线程零共享可变状态。
 * - 所有派生文案（`fpsText` / `cpuText` / `memUsedText` …）在**构造时**就生成好，
 *   `onDraw` 直接读字段，不做 `String.format` / 不做字符串拼接，避免每帧分配。
 * - 空值语义严格：读不到就是 `null`（文案 `—`），**永远不把 null 渲染成 0**。
 * - 历史序列是**定长拷贝**（长度 = `xxxHistoryCount`，上限 60），图表直接按下标画。
 *
 * `FloatArray` 参与 `data class` 时 equals/hashCode 按引用比较，这里只需要 copy 的便利性，
 * 故显式 suppress。
 */
@Suppress("ArrayInDataClass")
data class PerfSnapshot(
    /* ============================ FPS（上屏焦点窗口） ============================ */
    /** 呈现率；null = 静止或不可用（配合 [fpsStatus] 判断文案）。 */
    val fps: Float? = null,
    /** 平均帧间隔 ms（已剔除 > 250 ms 的 stall）。 */
    val frameTimeMs: Float? = null,
    /** 窗口跨度平均帧率（含 stall，故通常 ≤ [fps]）。 */
    val avgFps: Float? = null,
    /** 1% low = 1000 / P99(帧间隔 ms)。 */
    val low1Fps: Float? = null,
    /** 帧间隔标准差 ms。 */
    val jitterMs: Float? = null,
    /** 面板刷新率（120 / 60）；0 = 未获取。 */
    val refreshHz: Int = 0,
    val fpsStatus: FpsStatus = FpsStatus.UNAVAILABLE,
    val fpsSource: FpsSource = FpsSource.NONE,
    /** 目标层标签，如「上屏 · 原神」「上屏 · launcher3」。 */
    val targetLayerLabel: String = "",
    /** 窗口内 > 250 ms 的长间隔次数（比 P99 更有解释力）。 */
    val stallCount: Int = 0,

    /* ================================= CPU ================================= */
    /** 整机 CPU 占用 %（含本应用，这是真实负载，不扣除）。 */
    val cpuPercent: Int? = null,
    /** 主大核当前频率 GHz。 */
    val cpuFreqGhz: Float? = null,
    val cpuTempC: Float? = null,

    /* ================================= GPU ================================= */
    val gpuPercent: Int? = null,
    val gpuFreqMhz: Int? = null,
    val gpuTempC: Float? = null,
    /** GPU 型号（如 Adreno722v2）；空串 = 未获取。 */
    val gpuModel: String = "",

    /* ================================= 内存 ================================= */
    val memUsedGb: Float = 0f,
    val memTotalGb: Float = 0f,
    val memAvailGb: Float = 0f,
    val memPercent: Int = 0,
    val memUsedMb: Long = 0L,
    val memTotalMb: Long = 0L,
    val memAvailMb: Long = 0L,

    /* ============================== 功率 / 电池 ============================== */
    /** 电池侧整机功率 W：**正值 = 放电，负值 = 充电**（见 [pwrSubText]）；null = 不可用。 */
    val powerWatts: Float? = null,
    val isCharging: Boolean = false,
    val batteryPercent: Int = 0,
    val batteryTempC: Float? = null,
    /** 机身/外壳温度（无 skin 热区时取最热非 SoC 热区做代理）。 */
    val skinTempC: Float? = null,

    /* ================================ 峰值温度 ================================ */
    val peakCpuC: Float? = null,
    val peakGpuC: Float? = null,
    val peakBatC: Float? = null,
    val peakSkinC: Float? = null,

    /* ============================ 历史序列（≤ 60 点） ============================ */
    val fpsHistory: FloatArray = EMPTY_FLOATS,
    val fpsHistoryCount: Int = 0,
    val frameTimeHistory: FloatArray = EMPTY_FLOATS,
    val frameTimeHistoryCount: Int = 0,
    val cpuHistory: FloatArray = EMPTY_FLOATS,
    val cpuHistoryCount: Int = 0,
    val gpuHistory: FloatArray = EMPTY_FLOATS,
    val gpuHistoryCount: Int = 0,
    val pwrHistory: FloatArray = EMPTY_FLOATS,
    val pwrHistoryCount: Int = 0,
    /** 温度四联：缺失点为 `Float.NaN`，绘图时跳过。 */
    val cpuTempHistory: FloatArray = EMPTY_FLOATS,
    val gpuTempHistory: FloatArray = EMPTY_FLOATS,
    val batTempHistory: FloatArray = EMPTY_FLOATS,
    val skinTempHistory: FloatArray = EMPTY_FLOATS,
    val tempHistoryCount: Int = 0,

    /* ============================== 状态与来源 ============================== */
    /** 暂停中：快照已冻结，UI 应显示「已暂停」而不是过期数字的「实时」感。 */
    val paused: Boolean = false,
    val sampleIntervalMs: Int = 1000,
    /** 采样完成时的墙钟毫秒。 */
    val timestampMs: Long = 0L,
    /** 温度告警阈值 °C（用户设置），用于 [thermalStateLabel]。 */
    val thermalWarnC: Int = 70,
) {

    /* ====================== 预格式化文案（构造时生成，onDraw 零分配） ====================== */

    /** `"120"` / `"静止"` / `"—"`。 */
    val fpsText: String = when {
        fpsStatus == FpsStatus.STATIC -> "静止"
        fpsStatus == FpsStatus.ACTIVE && fps != null -> fmtInt(fps)
        else -> "—"
    }

    /** `"8.3"` / `"—"`。 */
    val frameTimeText: String = if (fpsStatus == FpsStatus.ACTIVE) fmtDec(frameTimeMs, 1) else "—"
    val avgFpsText: String = if (fpsStatus == FpsStatus.ACTIVE) fmtInt(avgFps) else "—"
    val low1Text: String = if (fpsStatus == FpsStatus.ACTIVE) fmtInt(low1Fps) else "—"
    val jitterText: String = if (fpsStatus == FpsStatus.ACTIVE) fmtDec(jitterMs, 1) else "—"

    /** `"42%"` / `"—"`。 */
    val cpuText: String = fmtPct(cpuPercent)
    /** `"2.4 GHz"` / `"—"`。 */
    val cpuSubText: String = if (cpuFreqGhz == null) "—" else fixed(cpuFreqGhz, 1) + " GHz"

    val gpuText: String = fmtPct(gpuPercent)
    val gpuSubText: String = if (gpuFreqMhz == null) "—" else "$gpuFreqMhz MHz"

    /** `"3.4"` / `"—"`（单位由 UI 排版决定，这里只给数字，方便左右对齐）。 */
    val memUsedText: String = fmtGb(memUsedGb)
    val memTotalText: String = fmtGb(memTotalGb)
    val memAvailText: String = fmtGb(memAvailGb)
    val memPercentText: String = if (memTotalGb <= 0f) "—" else "$memPercent%"

    /** `"≈6.4 W"` / `"—"`（恒为正数幅度，方向看 [pwrSubText]）。 */
    val pwrText: String = if (powerWatts == null) "—" else "≈" + fixed(abs(powerWatts), 1) + " W"
    /** `"放电"` / `"充电"` / `"—"`。 */
    val pwrSubText: String = when {
        powerWatts == null -> "—"
        isCharging -> "充电"
        else -> "放电"
    }

    /** `"46.2°"` / `"—"`。 */
    val cpuTempText: String = fmtTemp(cpuTempC)
    val gpuTempText: String = fmtTemp(gpuTempC)
    val batTempText: String = fmtTemp(batteryTempC)
    val skinTempText: String = fmtTemp(skinTempC)

    /** `"温凉"` / `"适中"` / `"偏热"` / `"高热"` / `"未获取"`。 */
    val thermalStateLabel: String = thermalLabel(thermalWarnC, cpuTempC, gpuTempC, batteryTempC, skinTempC)

    /** 是否处于「有更新」态（UI 可据此高亮）。 */
    val fpsActive: Boolean get() = fpsStatus == FpsStatus.ACTIVE && fps != null

    /**
     * FPS 卡片的角注：`"DRM 硬件帧率 · 500 ms"` / `"呈现 · 2.0 s"` / `"静止 · 120 Hz"` /
     * `"需要 Shizuku"`。
     */
    val fpsNoteText: String = when {
        fpsStatus == FpsStatus.ACTIVE && fpsSource == FpsSource.DRM_HARDWARE ->
            "DRM 硬件帧率 · $sampleIntervalMs ms"
        fpsStatus == FpsStatus.ACTIVE ->
            if (fpsSource == FpsSource.GFXINFO_DRAW) "绘制 · 2.0 s" else "呈现 · 2.0 s"
        fpsStatus == FpsStatus.STATIC -> if (refreshHz > 0) "静止 · $refreshHz Hz" else "静止"
        fpsStatus == FpsStatus.NO_SHIZUKU -> "需要 Shizuku"
        else -> "—"
    }
}

/* ============================ 零依赖数字格式化 ============================ */

/*
 * 不用 String.format：它按默认 Locale 输出（阿拉伯语等区域会把数字换成别的字形），
 * 而且开销比手写高一个量级。这里手工按 10 的幂取整，结果与 Locale 无关。
 */

private val POW10 = intArrayOf(1, 10, 100, 1000, 10000)

/** 定点格式化，四舍五入，无千分位；`fixed(8.34f, 1) == "8.3"`。 */
private fun fixed(v: Float, decimals: Int): String {
    val p = POW10[decimals.coerceIn(0, 4)]
    val neg = v < 0f
    val scaled = (abs(v) * p).roundToLong()
    val sb = StringBuilder(10)
    if (neg && scaled != 0L) sb.append('-')
    sb.append(scaled / p)
    if (decimals > 0) {
        sb.append('.')
        val fp = scaled % p
        var d = p / 10
        while (d > 0) {
            sb.append(((fp / d) % 10).toInt())
            d /= 10
        }
    }
    return sb.toString()
}

private fun fmtDec(v: Float?, decimals: Int): String =
    if (v == null || v.isNaN() || v.isInfinite()) "—" else fixed(v, decimals)

private fun fmtInt(v: Float?): String =
    if (v == null || v.isNaN() || v.isInfinite()) "—" else v.roundToLong().toString()

private fun fmtPct(v: Int?): String = if (v == null) "—" else "$v%"

private fun fmtTemp(v: Float?): String = if (v == null || v.isNaN()) "—" else fixed(v, 1) + "°"

private fun fmtGb(v: Float, decimals: Int = 1): String =
    if (v <= 0f || v.isNaN()) "—" else fixed(v, decimals) + " GB"

/**
 * 温度分档（阈值来自用户设置，默认 70 °C）：
 * `< warn-15` 温凉 / `< warn-5` 适中 / `< warn` 偏热 / `>= warn` 高热。全部缺失 → 未获取。
 */
private fun thermalLabel(warnC: Int, a: Float?, b: Float?, c: Float?, d: Float?): String {
    var m = Float.NaN
    if (a != null) m = a
    if (b != null && (m.isNaN() || b > m)) m = b
    if (c != null && (m.isNaN() || c > m)) m = c
    if (d != null && (m.isNaN() || d > m)) m = d
    if (m.isNaN()) return "未获取"
    val w = if (warnC > 0) warnC else 70
    return when {
        m < w - 15 -> "温凉"
        m < w - 5 -> "适中"
        m < w -> "偏热"
        else -> "高热"
    }
}
