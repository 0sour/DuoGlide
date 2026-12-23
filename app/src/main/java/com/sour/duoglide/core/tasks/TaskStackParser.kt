package com.sour.duoglide.core.tasks

/**
 * 解析 `am stack list` 输出（Android 16 / RP Duo 实测格式）：
 *
 * ```
 * RootTask id=1012 bounds=[0,0][1280,960] displayId=2 userId=0
 *  configuration={... winConfig={ ... mActivityType=standard ... } ...}
 *   taskId=1012: com.android.settings/com.android.settings.homepage.SettingsHomepageActivity bounds=[...] userId=0 visible=true topActivity=ComponentInfo{pkg/cls}
 * ```
 *
 * 规则（§5.2）：
 * - 只保留 `mActivityType=standard` 的 RootTask
 * - 排除桌面（com.android.launcher3）、SystemUI、android 本身与本应用
 * - 前台（visible=true）任务排在前，其余保持输出顺序（稳定排序）
 *
 * 纯 Kotlin，可 JVM 单测。
 */
object TaskStackParser {

    val DEFAULT_EXCLUDED = setOf(
        "com.android.launcher3",
        "com.android.systemui",
        "android",
        "com.sour.duoglide",
    )

    private val ROOT_RE = Regex("""RootTask id=(\d+).*?displayId=(\d+)""")
    private val TYPE_RE = Regex("""mActivityType=(\w+)""")
    private val TASK_RE = Regex("""^\s*taskId=(\d+):\s+(\S+).*?visible=(true|false)""")
    private val TOP_RE = Regex("""topActivity=ComponentInfo\{([^}]+)\}""")
    private val SAFE_PKG = Regex("""[A-Za-z0-9_]+(\.[A-Za-z0-9_]+)*""")
    private val SAFE_CLS = Regex("""[A-Za-z0-9_$]+(\.[A-Za-z0-9_$]+)*""")

    fun parse(output: String, excluded: Set<String> = DEFAULT_EXCLUDED): List<TaskInfo> {
        val result = ArrayList<TaskInfo>()
        var rootId = -1
        var displayId = -1
        var type: String? = null

        for (raw in output.lineSequence()) {
            val line = raw.trimEnd('\r')
            if (line.startsWith("RootTask id=")) {
                val m = ROOT_RE.find(line) ?: continue
                rootId = m.groupValues[1].toIntOrNull() ?: -1
                displayId = m.groupValues[2].toIntOrNull() ?: -1
                type = TYPE_RE.find(line)?.groupValues?.get(1)
                continue
            }
            if (type == null && !line.trimStart().startsWith("taskId=")) {
                type = TYPE_RE.find(line)?.groupValues?.get(1)
                continue
            }
            if (!line.trimStart().startsWith("taskId=")) continue
            if (rootId < 0) continue
            val tm = TASK_RE.find(line) ?: continue
            if (type != "standard") continue
            val taskId = tm.groupValues[1].toIntOrNull() ?: continue
            val visible = tm.groupValues[3] == "true"
            val comp = TOP_RE.find(line)?.groupValues?.get(1) ?: tm.groupValues[2]
            val parsed = parseComponent(comp) ?: continue
            val pkg = parsed.first
            if (pkg in excluded) continue
            if (result.any { it.rootId == rootId && it.taskId == taskId }) continue
            result.add(TaskInfo(rootId, taskId, displayId, pkg, parsed.second, visible))
        }
        // 稳定排序：前台任务在前
        return result.sortedWith(compareByDescending { it.visible })
    }

    /** 解析 `pkg/cls`（相对类名展开为完整类名），并校验字符集安全（用于后续 shell 命令）。 */
    fun parseComponent(component: String): Pair<String, String>? {
        val idx = component.indexOf('/')
        if (idx <= 0 || idx >= component.length - 1) return null
        val pkg = component.substring(0, idx).trim()
        var cls = component.substring(idx + 1).trim()
        if (cls.startsWith('.')) cls = pkg + cls
        if (!SAFE_PKG.matches(pkg)) return null
        if (!SAFE_CLS.matches(cls)) return null
        return pkg to cls
    }
}
