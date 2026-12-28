package com.sour.duoglide.core.perf

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * 性能数据的**纯解析层**：不发命令、不碰 Android Framework、不做 IO。
 *
 * 这样做的原因（docs/性能检测台-数据源.md §7）：所有 dumpsys / /proc / sysfs 文本
 * 的解析规则都是最容易随版本变化的部分，必须能在 JVM 单测里逐条守住；采样器
 * [PerformanceMonitor] 只负责「取文本 → 调这里 → 发快照」。
 *
 * 全部函数都是**纯函数**、总函数（输入畸形返回 null / 空数组，不抛异常）。
 * 唯一带状态的是「增量合并」，也通过显式参数传入历史值，不藏可变字段。
 */
object PerfParsers {

    /** 单个帧间隔超过这个值视为「应用切走 / 熄屏 / 静止」，不是掉帧。 */
    const val MAX_STALL_NS = 250_000_000L

    /** FPS 计算窗口：2 s 滚动（120 Hz 下 ≈ 240 帧，1% low 才有统计意义）。 */
    const val DEFAULT_WINDOW_NS = 2_000_000_000L

    /** 最近这么久内少于 2 帧 = 静止态。 */
    const val STATIC_IDLE_NS = 1_500_000_000L

    /** SurfaceFlinger 帧历史环容量上限（本机 128 条，留余量）。 */
    const val MAX_TIMESTAMPS = 512

    private const val INVALID_TS = Long.MAX_VALUE

    /* ====================================================================== */
    /*                          层名安全校验（防注入）                          */
    /* ====================================================================== */

    /*
     * 白名单：只放行真实层名里可能出现的字符。
     * SurfaceFlinger 层名实测形态：
     *   com.android.launcher3/com.android.launcher3.uioverrides.QuickstepLauncher#95
     *   SurfaceView[com.x/com.x.Act](BLAST)#112
     * 因此必须允许 `[ ] ( ) : / # @ . _ -` 与空格；`$` 一律拒绝（shell 变量展开），
     * 单引号 / 分号 / 反引号 / 竖线 / & / 换行同样拒绝。
     * 命令一律用 `sh` 单引号包裹，白名单是第二道闸。
     */
    private val LAYER_ALLOWED = BooleanArray(128).also { a ->
        for (c in 'a'..'z') a[c.code] = true
        for (c in 'A'..'Z') a[c.code] = true
        for (c in '0'..'9') a[c.code] = true
        for (c in "._/#@:()[]-+,= ") a[c.code] = true
    }

    /**
     * 校验层名是否可以安全拼进 `dumpsys SurfaceFlinger --latency '<name>'`。
     * 非法返回 null（调用方应跳过该层，绝不做转义重试）。
     */
    fun sanitizeLayerName(name: String): String? {
        if (name.isEmpty() || name.length > 256) return null
        for (c in name) {
            if (c.code >= 128 || !LAYER_ALLOWED[c.code]) return null
        }
        val t = name.trim()
        return t.ifEmpty { null }
    }

    private val SAFE_PKG = Regex("""^[a-zA-Z0-9._]+$""")

    /** 包名白名单（`am force-stop` / `am start` 拼接前必过）。 */
    fun isSafePackageName(name: String): Boolean =
        name.isNotEmpty() && name.length <= 200 && SAFE_PKG.matches(name)

    /* ====================================================================== */
    /*                    (a) 每屏焦点窗口：dumpsys window displays            */
    /* ====================================================================== */

    /**
     * 一屏的焦点窗口。
     *
     * @param hash       `Window{<hash> …}` / `ActivityRecord{<hash> …}` 里的十六进制 token，
     *                   也是 `SurfaceFlinger --list` 中容器层的前缀（§2.3 实测成立）
     * @param component  原始 `pkg/cls`
     */
    data class FocusedWin(
        val hash: String?,
        val pkg: String?,
        val component: String?,
    ) {
        val valid: Boolean get() = hash != null || pkg != null
    }

    private val DISPLAY_LINE = Regex("""Display:\s*mDisplayId=(\d+)""")

    /** 段内优先级：mCurrentFocus > mFocusedWindow > mTopFullscreenOpaqueWindowState > mFocusedApp。 */
    private val FOCUS_FIELDS = arrayOf(
        "mCurrentFocus",
        "mFocusedWindow",
        "mTopFullscreenOpaqueWindowState",
        "mFocusedApp",
    )

    private val WINDOW_BRACE = Regex("""(?:Window|ActivityRecord)\{\s*([0-9a-fA-F]+)\s+u\d+\s+([^\s}]+)""")

    /**
     * 解析 `dumpsys window displays`，按 `Display: mDisplayId=<N>` 分段，每段取一个焦点窗口。
     * 任何屏缺失时 map 里就没有该 key（不要补假值）。
     */
    fun parseFocusedWindowByDisplay(dumpsysWindowDisplays: String): Map<Int, FocusedWin> {
        val out = LinkedHashMap<Int, FocusedWin>()
        if (dumpsysWindowDisplays.isEmpty()) return out

        var displayId = -1
        var segment = StringBuilder()

        fun flush() {
            if (displayId < 0) return
            out[displayId] = pickFocus(segment.toString())
        }

        for (raw in dumpsysWindowDisplays.lineSequence()) {
            val line = raw.trimEnd('\r')
            val m = DISPLAY_LINE.find(line)
            if (m != null) {
                flush()
                displayId = m.groupValues[1].toIntOrNull() ?: -1
                segment = StringBuilder()
                continue
            }
            if (displayId >= 0) segment.append(line).append('\n')
        }
        flush()
        return out
    }

    private fun pickFocus(segment: String): FocusedWin {
        for (field in FOCUS_FIELDS) {
            val raw = fieldValue(segment, field) ?: continue
            val g = WINDOW_BRACE.find(raw) ?: continue
            val comp = g.groupValues[2]
            val pkg = comp.substringBefore('/').takeIf { it.isNotEmpty() }
            return FocusedWin(g.groupValues[1], pkg, comp)
        }
        return FocusedWin(null, null, null)
    }

    /** 取 `field=` 之后到行尾的内容；`mCurrentFocus=null` 会原样返回 "null"（不含花括号 → 被上层跳过）。 */
    private fun fieldValue(segment: String, field: String): String? {
        val key = "$field="
        val idx = segment.indexOf(key)
        if (idx < 0) return null
        val start = idx + key.length
        var end = segment.indexOf('\n', start)
        if (end < 0) end = segment.length
        return segment.substring(start, end).trim()
    }

    /* ====================================================================== */
    /*              (b) 层清单：dumpsys SurfaceFlinger --list（按屏分组）        */
    /* ====================================================================== */

    private val DISPLAY_ROOT = Regex("""^Display\s+(\d+)\s+name=""")
    private val LEADING_INDEX = Regex("""^\d+\s+""")
    private val HEX_PREFIX = Regex("""^[0-9a-fA-F]{5,9}(\s|$)""")

    /** 去掉 `--list` 每行前的序号列（`17  pkg/comp#95` → `pkg/comp#95`）。 */
    private fun stripIndex(line: String): String =
        if (LEADING_INDEX.containsMatchIn(line)) line.replaceFirst(LEADING_INDEX, "") else line

    /** 带十六进制前缀 = 窗口容器层（无 buffer，`--latency` 喂它会永远 0 帧）。 */
    fun hasHexPrefix(name: String): Boolean = HEX_PREFIX.containsMatchIn(name)

    /** 容器层判定（§2.8 伪代码 3b 的跳过表）。 */
    fun isContainerLayer(name: String): Boolean {
        if (name.startsWith("ActivityRecordInputSink")) return true
        if (name.startsWith("ActivityRecord{")) return true
        if (name.startsWith("Task=")) return true
        if (name.startsWith("Leaf:")) return true
        if (name.startsWith("Dim layer")) return true
        if (name.contains("ImeContainer")) return true
        if (name.startsWith("Accessibility Overlays")) return true
        if (name.startsWith("Display Overlays")) return true
        if (name.startsWith("Bounds for")) return true
        if (name.startsWith("Background for")) return true
        if (name.startsWith("Display ")) return true
        return false
    }

    private const val OWN_PKG = "com.sour.duoglide"
    private const val SYSTEMUI_PKG = "com.android.systemui"

    /**
     * 解析 `--list` 为 `displayId → 层名（Z 序由底到顶）`。
     * 显示根层 `Display <id> name="…"#<layerId>` 只用来切段，本身不进结果。
     */
    fun parseLayerList(sfList: String): Map<Int, List<String>> {
        val out = LinkedHashMap<Int, MutableList<String>>()
        var current: MutableList<String>? = null
        for (raw in sfList.lineSequence()) {
            val line = raw.trimEnd('\r').trim()
            if (line.isEmpty()) continue
            val name = stripIndex(line)
            val root = DISPLAY_ROOT.find(name)
            if (root != null) {
                val id = root.groupValues[1].toIntOrNull()
                if (id == null) {
                    current = null
                } else {
                    val list = ArrayList<String>()
                    out[id] = list
                    current = list
                }
                continue
            }
            current?.add(name)
        }
        return out
    }

    /**
     * 选出 `--latency` 应当喂的那条**缓冲层**（§2.8）。
     *
     * 1. 有 [focusHash] 时先找它的容器层，再取紧随其后、**不带十六进制前缀**、同包名的层；
     * 2. 否则在该屏 Z 序自顶向下扫，跳过容器 / 自身 overlay / SystemUI，优先 `SurfaceView[`；
     * 3. 都没有 → null（调用方标 UNAVAILABLE，绝不喂错层）。
     */
    fun resolveBufferLayer(
        sfList: String,
        displayId: Int,
        focusHash: String?,
        pkg: String?,
    ): String? = resolveBufferLayerCandidates(sfList, displayId, focusHash, pkg, null).firstOrNull()

    /* ---------- 层行解析：Android 16 `RequestedLayerState{…}` 扁平树 ---------- */

    /**
     * `--list` 的一行解析成「层名 + layerId + parentId」。
     *
     * 真机实测（Retroid Pocket Duo / Android 16 / SDK 36）：Android 16 把 `--list` 换成了
     * **扁平树**，不再按 `Display N` 分段，每行被 `RequestedLayerState{…}` 包起来：
     * ```
     * RequestedLayerState{a310e0f rip.moth.cocoonshell/…MainActivity#33648 parentId=33643}
     * RequestedLayerState{c65c7ed SurfaceView[…](BLAST)#33828 parentId=33827}
     * RequestedLayerState{Bounds for - rip.moth.cocoonshell/…#33826 parentId=33817}
     * ```
     *
     * 层名自身可以带空格（`Bounds for - …`）与 `[ ] ( )`，所以 layerId 取**最后一个**
     * `#<数字>`：它前面是纯层名，后面才是属性（`parentId=` / `relativeParentId=` /
     * `layerStack=` / `z=` / `!handle`）。Android 14 的裸层名同样适用，只是没有
     * `parentId=`，此时 [ParsedLayer.parentId] = -1。
     */
    data class ParsedLayer(
        val name: String,
        val id: Int,
        val parentId: Int = -1,
    ) {
        val hasParent: Boolean get() = parentId >= 0
    }

    private const val RLS_PREFIX = "RequestedLayerState{"
    private val LAST_LAYER_ID = Regex("""#(\d+)""")
    private val PARENT_ID_ATTR = Regex("""parentId=(-?\d+)""")
    private val LAYER_STACK_ATTR = Regex("""layerStack=(-?\d+)""")

    /** 单行解析；没有 `#<id>` 的噪声行返回 null（绝不猜 id）。 */
    fun parseRequestedLayerLine(line: String): ParsedLayer? {
        val trimmed = stripIndex(line.trimEnd('\r').trim()).trim()
        if (trimmed.isEmpty()) return null
        val body = (
            if (trimmed.startsWith(RLS_PREFIX)) {
                trimmed.substring(RLS_PREFIX.length).trimEnd('}')
            } else {
                trimmed
            }
            ).trim()
        if (body.isEmpty()) return null
        val hash = LAST_LAYER_ID.findAll(body).lastOrNull() ?: return null
        val id = hash.groupValues[1].toIntOrNull() ?: return null
        val name = body.substring(0, hash.range.last + 1).trim()
        if (name.isEmpty()) return null
        val attrs = body.substring(hash.range.last + 1)
        val parent = PARENT_ID_ATTR.find(attrs)?.groupValues?.get(1)?.toIntOrNull() ?: -1
        return ParsedLayer(name, id, parent)
    }

    private fun isFlatLayerList(sfList: String): Boolean = sfList.contains(RLS_PREFIX)

    /**
     * 扁平树 → 当前 [displayId] 上的层（跳过 `Display N name="…"` 屏根层）。
     *
     * 扁平树没有分段，只能靠 `layerStack=` 区分：上屏（display 0）的层通常**不带**
     * `layerStack`（= 0），下屏带 `layerStack=2`。全都不匹配时退化为整棵树
     * （宁可多给候选，也不要因为猜错分段而空手）。
     */
    private fun flatLayers(sfList: String, displayId: Int): List<ParsedLayer> {
        val all = ArrayList<ParsedLayer>(64)
        val onDisplay = ArrayList<ParsedLayer>(64)
        for (raw in sfList.lineSequence()) {
            val line = raw.trimEnd('\r').trim()
            if (line.isEmpty() || !line.contains(RLS_PREFIX)) continue
            val parsed = parseRequestedLayerLine(line) ?: continue
            if (parsed.name.startsWith("Display ")) continue
            all.add(parsed)
            val stack = LAYER_STACK_ATTR.find(line)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            if (stack == displayId) onDisplay.add(parsed)
        }
        return if (onDisplay.isNotEmpty()) onDisplay else all
    }

    /** 候选上限：够覆盖「BLAST 主层 + 窗口子缓冲 + 兜底」，又不会每次 tick 多跑 shell。 */
    const val MAX_LAYER_CANDIDATES = 3

    /** 能喂 `--latency` 的层：非容器、非 Background/Bounds/InputSink、非本应用 overlay。 */
    private fun acceptableBufferLayer(name: String): Boolean {
        if (name.isEmpty()) return false
        if (name.contains(OWN_PKG)) return false
        if (name.startsWith(SYSTEMUI_PKG)) return false
        if (name.contains("InputSink")) return false
        if (isContainerLayer(name)) return false
        return true
    }

    /** 层名是否属于当前前台 pkg / component（`pkg/cls` 全名与短类名都认）。 */
    private fun matchesTargetLayer(name: String, pkg: String?, component: String?): Boolean {
        if (pkg != null && name.contains(pkg)) return true
        if (component != null) {
            val compPkg = component.substringBefore('/')
            if (compPkg.isNotEmpty() && name.contains(compPkg)) return true
            val cls = component.substringAfter('/', "").substringAfterLast('.')
            if (cls.length >= 4 && name.contains(cls)) return true
        }
        return pkg == null && component == null
    }

    /** 扁平树里 `parentId` 指向 [rootId] 的整棵子树（BFS，深度与节点数都封顶）。 */
    private fun descendantsOf(layers: List<ParsedLayer>, rootId: Int): Set<Int> {
        val byParent = HashMap<Int, MutableList<ParsedLayer>>(16)
        for (l in layers) {
            if (!l.hasParent) continue
            byParent.getOrPut(l.parentId) { ArrayList(4) }.add(l)
        }
        val out = HashSet<Int>(8)
        var frontier = listOf(rootId)
        var depth = 0
        while (frontier.isNotEmpty() && depth < 8) {
            val next = ArrayList<Int>(8)
            for (id in frontier) {
                val kids = byParent[id] ?: continue
                for (k in kids) if (out.add(k.id)) next.add(k.id)
            }
            frontier = next
            depth++
        }
        return out
    }

    /**
     * 选出 `--latency` 可能要喂的**最多 3 条**缓冲层候选（按优先级，均已过
     * [sanitizeLayerName]）。调用方逐个探活：谁先吐出 ≥2 个非零时间戳就用谁。
     *
     * Android 16 扁平树的优先级（真机实测：窗口容器层喂进去永远是 `0 0 0`）：
     * 1. 匹配 pkg/component 且带 `(BLAST)` 的 `SurfaceView[…]`（游戏/视频主渲染层，
     *    真机实测 → 真实 30 FPS）；焦点窗口的**后代**排在同级前面；
     * 2. 焦点窗口容器层（`a310e0f pkg/cls#33648`）的**直接子层**
     *    （`parentId == 33648`，真机实测 → 真实 20 FPS）；
     * 3. 无 hex 前缀且匹配 pkg/component 的普通缓冲层；
     * 4. 兜底：自顶向下的第一条可用非容器层。
     *
     * 旧版（Android 14 分组）保持原有选层顺序作为**第一候选**，只额外补上 BLAST /
     * 同包缓冲层做备选，老单测因此逐条不变。
     *
     * @param focusHash `dumpsys window displays` 里 `Window{<hash> …}` 的前缀
     * @param component 原始 `pkg/cls`（可为 null，只用 pkg 也能匹配）
     */
    fun resolveBufferLayerCandidates(
        sfList: String,
        displayId: Int,
        focusHash: String?,
        pkg: String?,
        component: String? = null,
    ): List<String> {
        if (sfList.isEmpty()) return emptyList()
        val safePkg = pkg?.takeIf { it.length in 3..200 && isSafePackageName(it) }
        val out = ArrayList<String>(MAX_LAYER_CANDIDATES)

        fun add(name: String?) {
            if (name == null || out.size >= MAX_LAYER_CANDIDATES) return
            val safe = sanitizeLayerName(name) ?: return
            if (!out.contains(safe)) out.add(safe)
        }

        if (!isFlatLayerList(sfList)) {
            // ---------- Android 14：按 Display 分段的老路 ----------
            add(legacyResolveBufferLayer(sfList, displayId, focusHash, safePkg))
            val inDisplay = parseLayerList(sfList)[displayId] ?: emptyList()
            for (n in inDisplay.asReversed()) {
                if (!n.contains("SurfaceView") || !n.contains("(BLAST)")) continue
                if (!acceptableBufferLayer(n)) continue
                if (!matchesTargetLayer(n, safePkg, component)) continue
                add(n)
            }
            for (n in inDisplay.asReversed()) {
                if (hasHexPrefix(n) || !acceptableBufferLayer(n)) continue
                if (n.startsWith(SYSTEMUI_PKG)) continue
                if (!matchesTargetLayer(n, safePkg, component)) continue
                add(n)
            }
            return out
        }

        // ---------- Android 16：扁平树 ----------
        val layers = flatLayers(sfList, displayId)
        var container: ParsedLayer? = null
        if (focusHash != null && focusHash.length >= 4) {
            val hits = layers.filter { it.name.contains(focusHash, ignoreCase = true) }
            container = hits.firstOrNull { hasHexPrefix(it.name) && (safePkg == null || it.name.contains(safePkg)) }
                ?: hits.firstOrNull { safePkg != null && it.name.contains(safePkg) }
                ?: hits.firstOrNull { hasHexPrefix(it.name) }
                ?: hits.firstOrNull()
        }
        val containerId = container?.id ?: -1
        val descendants = if (containerId >= 0) descendantsOf(layers, containerId) else emptySet()

        // 1. (BLAST) SurfaceView 渲染层：焦点窗口的后代优先
        val blast = layers.filter {
            it.name.contains("SurfaceView") &&
                it.name.contains("(BLAST)") &&
                acceptableBufferLayer(it.name) &&
                matchesTargetLayer(it.name, safePkg, component)
        }
        for (l in blast) if (descendants.contains(l.id)) add(l.name)
        for (l in blast) if (!descendants.contains(l.id)) add(l.name)

        // 2. 焦点窗口容器层的直接子缓冲层
        if (containerId >= 0) {
            for (l in layers) {
                if (l.parentId != containerId) continue
                if (!acceptableBufferLayer(l.name)) continue
                if (!matchesTargetLayer(l.name, safePkg, component)) continue
                add(l.name)
            }
        }

        // 3. 无 hex 前缀且匹配 pkg/component 的普通缓冲层
        for (l in layers) {
            if (hasHexPrefix(l.name) || !acceptableBufferLayer(l.name)) continue
            if (l.name.startsWith(SYSTEMUI_PKG)) continue
            if (!matchesTargetLayer(l.name, safePkg, component)) continue
            add(l.name)
        }

        // 4. 兜底：自顶向下第一条可用层
        for (l in layers.asReversed()) {
            if (hasHexPrefix(l.name) || !acceptableBufferLayer(l.name)) continue
            add(l.name)
        }
        return out
    }

    /**
     * 旧版单条选层（Android 14 分组 `--list`）。
     *
     * 保留原样是为了让 [resolveBufferLayer] 的第一候选与历史行为**完全一致**
     * （老单测逐条守住）。
     */
    private fun legacyResolveBufferLayer(
        sfList: String,
        displayId: Int,
        focusHash: String?,
        safePkg: String?,
    ): String? {
        val inDisplay = parseLayerList(sfList)[displayId] ?: return null
        if (inDisplay.isEmpty()) return null

        if (focusHash != null && focusHash.length >= 4) {
            val idx = inDisplay.indexOfFirst { it.contains(focusHash) }
            if (idx >= 0) {
                // 容器层之后最多看 4 条：BLAST 下缓冲层紧邻容器层
                val limit = minOf(inDisplay.size, idx + 5)
                for (j in idx until limit) {
                    val n = inDisplay[j]
                    if (hasHexPrefix(n) || isContainerLayer(n)) continue
                    if (n.startsWith(OWN_PKG)) continue
                    if (safePkg != null && !n.contains(safePkg)) continue
                    sanitizeLayerName(n)?.let { return it }
                }
            }
        }

        for (i in inDisplay.indices.reversed()) {
            val n = inDisplay[i]
            if (isContainerLayer(n)) continue
            if (n.startsWith(OWN_PKG)) continue
            if (n.startsWith(SYSTEMUI_PKG)) continue
            if (n.startsWith("SurfaceView[")) sanitizeLayerName(n)?.let { return it }
            if (n.contains('/')) sanitizeLayerName(n)?.let { return it }
        }
        return null
    }

    /* ====================================================================== */
    /*                        (c) present 时间：--latency                      */
    /* ====================================================================== */

    /**
     * `--latency` 的解析结果。
     *
     * @param vsyncPeriodNs 第 1 行的 vsync 周期（ns），0 = 没读到
     * @param presentTimesNs 第 2 列的 actualPresentTime（过滤哨兵后，升序去重）
     */
    data class LatencySample(
        val vsyncPeriodNs: Long,
        val presentTimesNs: LongArray,
    ) {
        val hasFrames: Boolean get() = presentTimesNs.isNotEmpty()

        /** 面板刷新率（由 vsync 周期反推），0 = 未知。 */
        val refreshHz: Int
            get() = if (vsyncPeriodNs > 0L) (1e9 / vsyncPeriodNs).roundToInt() else 0
    }

    private fun isUsableTimestamp(t: Long): Boolean = t > 0L && t != INVALID_TS

    /**
     * 解析 `dumpsys SurfaceFlinger --latency '<layer>'`：
     *
     * ```
     * 8333333                                        <- vsync period
     * <desiredPresentTime> <actualPresentTime> <frameReadyTime>  × ≤128
     * ```
     *
     * 取第 2 列 actualPresentTime；`0` 与 `9223372036854775807` 是「无该时间戳」的哨兵，必须丢。
     *
     * 注意：命令对**不存在的层名**同样返回 1 行 + exit 0（§2.4 实测陷阱），所以这里
     * 只负责「有没有帧」，层是否用对由调用方用「连续 3 次空数据」自检。
     *
     * @param previous 上次的合并结果；非空时与本次做去重增量合并（SF 环每 tick 会重复吐出旧帧）
     */
    fun parseSurfaceFlingerLatency(
        output: String,
        previous: LongArray? = null,
        maxPoints: Int = MAX_TIMESTAMPS,
    ): LatencySample {
        var vsync = 0L
        var first = true
        val fresh = ArrayList<Long>(128)

        for (raw in output.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            val tokens = splitTokens(line)
            if (first) {
                first = false
                if (tokens.size == 1) {
                    vsync = tokens[0].toLongOrNull() ?: 0L
                    continue
                }
                // 没有 vsync 头（个别机型直接给数据行）时照样解析这一行
            }
            if (tokens.size < 2) continue
            val present = tokens[1].toLongOrNull() ?: continue
            if (!isUsableTimestamp(present)) continue
            fresh.add(present)
        }

        var times = fresh.toLongArray()
        if (previous != null && previous.isNotEmpty()) {
            times = mergeTimestamps(previous, times, maxPoints)
        } else {
            times = dedupeSorted(times, maxPoints)
        }
        return LatencySample(vsync, times)
    }

    /** 单调去重合并（保留最新 [maxPoints] 点），供「同一层每 500 ms 重复吐环」用。 */
    fun mergeTimestamps(previous: LongArray, fresh: LongArray, maxPoints: Int = MAX_TIMESTAMPS): LongArray {
        if (fresh.isEmpty()) return previous
        if (previous.isEmpty()) return dedupeSorted(fresh, maxPoints)
        val all = LongArray(previous.size + fresh.size)
        previous.copyInto(all, 0)
        fresh.copyInto(all, previous.size)
        return dedupeSorted(all, maxPoints)
    }

    private fun dedupeSorted(src: LongArray, maxPoints: Int): LongArray {
        val kept = src.filter { isUsableTimestamp(it) }.sorted()
        if (kept.isEmpty()) return EMPTY_LONGS
        val size = kept.size
        val out = ArrayList<Long>(size)
        var last = Long.MIN_VALUE
        for (v in kept) {
            if (v != last) {
                out.add(v)
                last = v
            }
        }
        val cap = if (maxPoints > 0) maxPoints else MAX_TIMESTAMPS
        val from = if (out.size > cap) out.size - cap else 0
        val res = LongArray(out.size - from)
        for (i in from until out.size) res[i - from] = out[i]
        return res
    }

    /* ====================================================================== */
    /*        (c2) 高通 DRM 内核帧率：/sys/class/drm/card0-sde-crtc-N/measured_fps */
    /* ====================================================================== */

    /**
     * 解析高通 `sde-crtc-*` 节点的 `measured_fps`。真机实测原始输出：
     * ```
     * fps: 48.0 duration:1000000 frame_count:49
     * ```
     *
     * 该节点读一次 < 0.2 ms，是 `--latency` 空数据 / 层名无解时的**硬件兜底**。
     * 内核每次只给一个瞬时均值，没有帧时间戳，所以调用方只能用滚动序列近似
     * 1% low / jitter（见 [computeRateMetrics]）。
     *
     * @return `0f` = 内核确实在报告静止（调用方据此标 STATIC，绝不当成「无数据」）；
     *         `null` = 读不到 / 非法 / 越界（`< 0` 或 `> 240`），调用方不得填 0
     */
    fun parseDrmMeasuredFps(text: String?): Float? {
        if (text.isNullOrBlank()) return null
        val t = text.trim()
        val raw = DRM_FPS.find(t)?.groupValues?.get(1) ?: NUMBER.find(t)?.value ?: return null
        val v = raw.toFloatOrNull() ?: return null
        if (!v.isFinite()) return null
        if (v < 0f || v > DRM_MAX_FPS) return null
        return v
    }

    private const val DRM_MAX_FPS = 240f
    private val DRM_FPS = Regex("""fps\s*[:=]\s*(-?\d+(?:\.\d+)?)""", RegexOption.IGNORE_CASE)

    /* ====================================================================== */
    /*                                  FPS 指标                                */
    /* ====================================================================== */

    /**
     * FPS 指标。
     *
     * @param fps       有效帧间隔的平均速率（已剔除 stall）
     * @param avgFps    窗口跨度速率（含 stall），通常 ≤ [fps]
     * @param low1Fps   1000 / P99(帧间隔 ms)
     * @param isStatic  静止态：最近 1.5 s 内有效帧 < 2，此时其余字段均为 null
     */
    data class FpsMetrics(
        val fps: Float?,
        val frameTimeMs: Float?,
        val avgFps: Float?,
        val low1Fps: Float?,
        val jitterMs: Float?,
        val stallCount: Int,
        val isStatic: Boolean,
    )

    private val STATIC_METRICS = FpsMetrics(null, null, null, null, null, 0, true)

    /**
     * 由 present 时间戳序列算 FPS（§2.6 公式）。
     *
     * 必须过滤：
     * - 窗口外（`nowNs - windowNs` 之外）；
     * - `Δt <= 0`（同一帧重复 / 时钟抖动）；
     * - `Δt > 250 ms`：计入 [FpsMetrics.stallCount]，**不进**均值（否则 60 fps 会被拉成 12 fps）。
     *
     * 空输入视为静止（窗口内 0 帧），由调用方另行判断「从没测到过 → UNAVAILABLE」。
     */
    fun computeFpsMetrics(
        presentTimestampsNs: LongArray,
        nowNs: Long,
        windowNs: Long = DEFAULT_WINDOW_NS,
    ): FpsMetrics {
        if (presentTimestampsNs.size < 2) return STATIC_METRICS

        val windowStart = nowNs - windowNs
        val inWindow = ArrayList<Long>(presentTimestampsNs.size)
        for (t in presentTimestampsNs) {
            if (t in windowStart..nowNs) inWindow.add(t)
        }
        if (inWindow.size < 2) return STATIC_METRICS

        val idleStart = nowNs - STATIC_IDLE_NS
        var recent = 0
        for (t in inWindow) if (t >= idleStart) recent++
        if (recent < 2) return STATIC_METRICS

        var stall = 0
        var sumMs = 0f
        val valid = ArrayList<Float>(inWindow.size - 1)
        for (i in 1 until inWindow.size) {
            val dtNs = inWindow[i] - inWindow[i - 1]
            if (dtNs <= 0L) continue
            if (dtNs > MAX_STALL_NS) {
                stall++
                continue
            }
            val dtMs = dtNs / 1_000_000f
            valid.add(dtMs)
            sumMs += dtMs
        }
        if (valid.isEmpty()) return STATIC_METRICS

        val n = valid.size
        val meanMs = sumMs / n
        val fps = if (meanMs > 0f) 1000f / meanMs else null

        val spanMs = (inWindow[inWindow.size - 1] - inWindow[0]) / 1_000_000f
        val avgFps = if (spanMs > 0f) (inWindow.size - 1) * 1000f / spanMs else null

        valid.sort()
        val p99 = valid[percentileIndex(n, 0.99f)]
        val low1 = if (p99 > 0f) 1000f / p99 else null

        var varSum = 0f
        for (d in valid) {
            val diff = d - meanMs
            varSum += diff * diff
        }
        val jitter = sqrt(varSum / n)

        return FpsMetrics(fps, meanMs, avgFps, low1, jitter, stall, false)
    }

    /** 最近秩百分位（nearest-rank），返回 0-based 下标。 */
    private fun percentileIndex(n: Int, p: Float): Int {
        val idx = ceil(n * p).toInt() - 1
        return idx.coerceIn(0, n - 1)
    }

    /**
     * 「已经是帧率」的滚动指标（高通 DRM `measured_fps` 用）。
     *
     * 内核节点只给瞬时均值、没有逐帧时间戳，所以这里用**最近 N 次读数**做滚动统计：
     * - [fps] 取最近一次读数（当前真实呈现率，最贴近眼睛看到的）
     * - [avgFps] 取窗口均值；[frameTimeMs] 由 [fps] 反推
     * - [low1Fps] / [jitterMs] 由窗口内帧间隔（1000 / fps）的 P99 与标准差近似
     *
     * 全部样本 ≤ 0.1 fps 视为无效（静止态不该走这条路，由调用方标 STATIC）。
     */
    data class RateMetrics(
        val fps: Float,
        val frameTimeMs: Float,
        val avgFps: Float,
        val low1Fps: Float,
        val jitterMs: Float,
    )

    /**
     * @param samples 采样线程的环形序列（时间升序），只取最后 [window] 个
     */
    fun computeRateMetrics(samples: FloatArray, window: Int = 8): RateMetrics? {
        if (samples.isEmpty()) return null
        val n = minOf(samples.size, if (window > 0) window else samples.size)
        val vals = ArrayList<Float>(n)
        for (i in samples.size - n until samples.size) {
            val v = samples[i]
            if (v.isFinite() && v > 0.1f) vals.add(v)
        }
        if (vals.isEmpty()) return null
        var sum = 0f
        for (v in vals) sum += v
        val mean = sum / vals.size
        if (mean <= 0f) return null
        val last = vals[vals.size - 1]
        val meanMs = 1000f / mean
        val intervals = ArrayList<Float>(vals.size)
        for (v in vals) intervals.add(1000f / v)
        intervals.sort()
        val p99 = intervals[percentileIndex(intervals.size, 0.99f)]
        var varSum = 0f
        for (d in intervals) {
            val diff = d - meanMs
            varSum += diff * diff
        }
        return RateMetrics(
            fps = last,
            frameTimeMs = 1000f / last,
            avgFps = mean,
            low1Fps = if (p99 > 0f) 1000f / p99 else last,
            jitterMs = sqrt(varSum / intervals.size),
        )
    }

    /* ====================================================================== */
    /*                       (d) 降级路径：gfxinfo framestats                   */
    /* ====================================================================== */

    /**
     * gfxinfo 时间戳结果。
     *
     * @param fromPresentTime true = 用的是 `DisplayPresentTime`（真实上屏）
     *                        false = 回退到 `FrameCompleted`（绘帧率，UI 必须标注「绘制」）
     */
    data class GfxFrameTimes(
        val timesNs: LongArray,
        val fromPresentTime: Boolean,
    ) {
        val hasFrames: Boolean get() = timesNs.isNotEmpty()
    }

    /**
     * 解析 `dumpsys gfxinfo <pkg> framestats` 的 PROFILEDATA 段（§2.5）。
     *
     * 按**表头列名**建索引，不硬编码下标（版本变化时只会退化成「该指标为 null」，不会崩）。
     * `DisplayPresentTime` 全 0 → 回退 `FrameCompleted`；两者都没有 → 空数组。
     */
    fun parseGfxinfoFramestatsEx(output: String): GfxFrameTimes {
        if (output.isEmpty()) return GfxFrameTimes(EMPTY_LONGS, false)
        val lines = output.lines()
        val headerIdx = lines.indexOfFirst { it.trimStart().startsWith("Flags,") }
        if (headerIdx < 0) return GfxFrameTimes(EMPTY_LONGS, false)

        val header = lines[headerIdx].trim()
        val cols = header.split(',')
        var pIdx = -1
        var cIdx = -1
        for (i in cols.indices) {
            when (cols[i].trim()) {
                "DisplayPresentTime" -> pIdx = i
                "FrameCompleted" -> cIdx = i
            }
        }
        if (pIdx < 0 && cIdx < 0) return GfxFrameTimes(EMPTY_LONGS, false)

        val present = ArrayList<Long>(32)
        val completed = ArrayList<Long>(32)
        for (i in headerIdx + 1 until lines.size) {
            val line = lines[i].trim()
            if (line.isEmpty()) continue
            if (line.startsWith("---")) break
            val c0 = line[0]
            if (!c0.isDigit() && c0 != '-') continue
            val f = line.split(',')
            if (pIdx in f.indices) {
                val v = f[pIdx].trim().toLongOrNull()
                if (v != null && isUsableTimestamp(v)) present.add(v)
            }
            if (cIdx in f.indices) {
                val v = f[cIdx].trim().toLongOrNull()
                if (v != null && isUsableTimestamp(v)) completed.add(v)
            }
        }

        return if (present.isNotEmpty()) {
            GfxFrameTimes(present.toLongArray(), true)
        } else if (completed.isNotEmpty()) {
            GfxFrameTimes(completed.toLongArray(), false)
        } else {
            GfxFrameTimes(EMPTY_LONGS, false)
        }
    }

    /** 只要时间戳的简版（[GfxFrameTimes.timesNs]）。 */
    fun parseGfxinfoFramestats(output: String): LongArray = parseGfxinfoFramestatsEx(output).timesNs

    /* ====================================================================== */
    /*                                   CPU                                   */
    /* ====================================================================== */

    /** `/proc/stat` 累计节拍：`idle = idle + iowait`。 */
    data class CpuTimes(val idleTicks: Long, val totalTicks: Long)

    /**
     * 解析 `/proc/stat` 的**整机** `cpu` 行：
     * `cpu user nice system idle iowait irq softirq steal guest guest_nice`
     *
     * guest / guest_nice 已包含在 user / nice 里，重复相加会放大分母，故只取前 8 个字段。
     */
    fun parseProcStat(line: String): CpuTimes? {
        val t = splitTokens(line.trim())
        if (t.size < 5 || t[0] != "cpu") return null
        val n = minOf(t.size - 1, 8)
        var total = 0L
        var idle = 0L
        for (i in 1..n) {
            val v = t[i].toLongOrNull() ?: return null
            total += v
            if (i == 4 || i == 5) idle += v // idle, iowait
        }
        if (total <= 0L) return null
        return CpuTimes(idle, total)
    }

    /** `1 - Δidle / Δtotal`，取整 0..100；Δtotal ≤ 0 或差分异常返回 null。 */
    fun computeCpuPercent(prev: CpuTimes, curr: CpuTimes): Int? {
        val dTotal = curr.totalTicks - prev.totalTicks
        val dIdle = curr.idleTicks - prev.idleTicks
        if (dTotal <= 0L || dIdle < 0L) return null
        val usage = 1.0 - dIdle.toDouble() / dTotal.toDouble()
        return (usage * 100.0).roundToInt().coerceIn(0, 100)
    }

    /* ====================================================================== */
    /*                                  内存                                    */
    /* ====================================================================== */

    /** 解析 `/proc/meminfo` → `MemTotal kB to MemAvailable kB`；任一缺失返回 null。 */
    fun parseProcMeminfo(text: String): Pair<Long, Long>? {
        if (text.isEmpty()) return null
        var total = -1L
        var avail = -1L
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            when {
                line.startsWith("MemTotal:") -> total = firstLongAfterColon(line)
                line.startsWith("MemAvailable:") -> avail = firstLongAfterColon(line)
            }
            if (total > 0 && avail >= 0) break
        }
        return if (total > 0 && avail >= 0) total to avail else null
    }

    private fun firstLongAfterColon(line: String): Long =
        line.substringAfter(':').trim().substringBefore(' ').toLongOrNull() ?: -1L

    /* ====================================================================== */
    /*                                   GPU                                    */
    /* ====================================================================== */

    /** KGSL `gpubusy` 的累计计数对（`busy total`，单位 ns）。 */
    data class KgslBusyPair(val busy: Long, val total: Long)

    fun parseKgslBusyPair(raw: String?): KgslBusyPair? {
        val t = splitTokens(raw?.trim() ?: return null)
        if (t.size < 2) return null
        val busy = t[0].toLongOrNull() ?: return null
        val total = t[1].toLongOrNull() ?: return null
        if (total <= 0L || busy < 0L) return null
        return KgslBusyPair(busy, total)
    }

    /**
     * GPU 占用 %（§4.2）：
     * 1. `gpu_busy_percentage` 直接给百分比（`42` / `42%` / `42 %`）；
     * 2. `gpubusy` 是累计计数，需要两次采样差分（传 [prev]）；
     * 3. 少数驱动把 `gpubusy` 写成 `busy total` 的百分比形态（total == 100）。
     *
     * 都不成立 → null（UI 显示 `—`，绝不用「频率/最高频」冒充占用率）。
     */
    fun parseKgslBusy(
        busyPercentText: String?,
        gpubusyPairText: String?,
        prev: KgslBusyPair? = null,
    ): Int? {
        percentOf(busyPercentText)?.let { return it }

        val pair = parseKgslBusyPair(gpubusyPairText) ?: return null
        if (prev != null) {
            val dBusy = pair.busy - prev.busy
            val dTotal = pair.total - prev.total
            if (dTotal <= 0L || dBusy < 0L) return null
            return ((dBusy.toDouble() / dTotal.toDouble()) * 100.0).roundToInt().coerceIn(0, 100)
        }
        if (pair.total == 100L && pair.busy in 0..100L) return pair.busy.toInt()
        // 只有一次累计计数、又没有历史值 → 无法算差分，诚实返回 null
        return null
    }

    /** 从任意文本里取第一个 0..100 的整数（`"42 %"` → 42）。 */
    private fun percentOf(raw: String?): Int? {
        if (raw.isNullOrBlank()) return null
        val m = NUMBER.find(raw) ?: return null
        val v = m.value.toIntOrNull() ?: return null
        return if (v in 0..100) v else null
    }

    private val NUMBER = Regex("""[-+]?\d+(\.\d+)?""")

    /* ====================================================================== */
    /*                                  温度                                    */
    /* ====================================================================== */

    /**
     * 温度文本 → °C。
     *
     * 各驱动单位不统一：`46200`（millidegree）/ `462`（deci-degree，部分电池驱动）/
     * `46`（degree）。按量级判定后过滤 `< 0` 与 `> 130` 的离谱值（返回 null）。
     */
    fun parseThermalTempC(raw: String?): Float? {
        if (raw.isNullOrBlank()) return null
        val m = NUMBER.find(raw) ?: return null
        val v = m.value.toDoubleOrNull() ?: return null
        if (!v.isFinite()) return null
        val c = when {
            abs(v) > 1000.0 -> v / 1000.0   // millidegree
            abs(v) > 130.0 -> v / 10.0      // 0.1 °C
            else -> v                       // °C
        }
        if (c < 0.0 || c > 130.0) return null
        return c.toFloat()
    }

    /* ====================================================================== */
    /*                                  功率                                    */
    /* ====================================================================== */

    /**
     * 电池侧整机功率（§6.3）：`P(W) = V × I`。
     *
     * 单位自动归一（µV/mV/V、µA/mA/A 按量级判定，`Long.MIN_VALUE` 等「不支持」哨兵直接拒）。
     * 符号按 [isCharging] 归一：**正值 = 放电，负值 = 充电**（很多 Qualcomm 内核放电报正数，
     * 不能信电流符号）。电流为 0 / 电压不可用 → null（绝不显示假功率）。
     */
    fun calibratePowerWatts(voltageUv: Long, currentUa: Long, isCharging: Boolean): Float? {
        if (currentUa == 0L || currentUa == Long.MIN_VALUE) return null
        if (voltageUv <= 0L || voltageUv == Long.MIN_VALUE) return null
        val volts = normalizeVolts(voltageUv) ?: return null
        val amps = normalizeAmps(currentUa) ?: return null
        val mag = abs(volts * amps)
        if (mag <= 0.01f || mag > 200f) return null
        return if (isCharging) -mag else mag
    }

    private fun normalizeVolts(raw: Long): Float? {
        val v = abs(raw).toDouble()
        return when {
            v >= 100_000.0 -> (v / 1e6).toFloat()   // µV（5000000 → 5.0 V）
            v >= 100.0 -> (v / 1000.0).toFloat()    // mV（5000 → 5.0 V）
            v > 0.0 -> v.toFloat()                  // V
            else -> null
        }
    }

    private fun normalizeAmps(raw: Long): Float? {
        val a = abs(raw).toDouble()
        return when {
            a >= 10_000.0 -> (a / 1e6).toFloat()    // µA（900000 → 0.9 A）
            a >= 1.0 -> (a / 1000.0).toFloat()      // mA（900 → 0.9 A）
            else -> null
        }
    }

    /* ====================================================================== */
    /*                           进程内存：ps 输出                              */
    /* ====================================================================== */

    /**
     * `ps -A -o PID,RSS,NAME` 的一行。
     *
     * 用 ps 而不是 `dumpsys meminfo`：后者全机实测 ~610 ms，ps 仅 ~15 ms（§1 结论 6）。
     *
     * @param rssMb RSS（kB）/ 1024 —— RSS 是物理驻留页，作为「占了多少内存」的可比量级足够，
     *              不要当成 PSS 展示精度
     */
    data class RawProcMem(val pid: Int, val name: String, val rssMb: Float)

    fun parsePsMemoryOutput(psOut: String): List<RawProcMem> {
        if (psOut.isEmpty()) return emptyList()
        val out = ArrayList<RawProcMem>(64)
        for (raw in psOut.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            val t = splitTokens(line)
            if (t.size < 3) continue
            val pid = t[0].toIntOrNull() ?: continue // 表头 "PID RSS NAME" 在这里被跳过
            val rss = t[1].toLongOrNull() ?: continue
            if (pid <= 0 || rss < 0L) continue
            out.add(RawProcMem(pid, t[2], rss / 1024f))
        }
        return out
    }

    /* ====================================================================== */
    /*                                 工具                                    */
    /* ====================================================================== */

    private val EMPTY_LONGS = LongArray(0)

    /** 按空白切分且丢弃空串（`split` 会保留连续分隔符产生的空元素）。 */
    private fun splitTokens(s: String): List<String> {
        if (s.isEmpty()) return emptyList()
        val out = ArrayList<String>(8)
        var start = -1
        var i = 0
        val n = s.length
        while (i < n) {
            val c = s[i]
            val ws = c == ' ' || c == '\t' || c == '\n' || c == '\r'
            if (ws) {
                if (start >= 0) {
                    out.add(s.substring(start, i))
                    start = -1
                }
            } else if (start < 0) {
                start = i
            }
            i++
        }
        if (start >= 0) out.add(s.substring(start, n))
        return out
    }
}
