package com.sour.duoglide.core.perf

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.os.Handler
import android.os.Looper
import com.sour.duoglide.core.shell.Shell
import com.sour.duoglide.core.tasks.TaskStackParser
import java.io.File
import java.util.concurrent.Executors

/**
 * 「内存详情与运行应用管理」弹层的后端。
 *
 * 数据源选择（docs/性能检测台-数据源.md §1 结论 6）：
 * - 进程内存用 `ps -A -o PID,RSS,NAME`（**~15 ms**），而不是 `dumpsys meminfo`（全机 ~610 ms，禁用）
 * - 前台归属用 `dumpsys window displays` 的每屏焦点窗口，`am stack list` 做兜底
 * - 无 Shizuku 时退化为 `ActivityManager.runningAppProcesses`
 *
 * 安全纪律：
 * - 包名一律过 [PerfParsers.isSafePackageName] 才允许拼进 shell 命令；
 * - 本应用与系统核心进程**永不参与清理**（[RunningAppMem.isSelfOrSystemCore] + [CORE_PACKAGES]）。
 *
 * 所有回调都在主线程。
 */
class ProcessManager(context: Context) {

    private val appContext: Context = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "duoglide-procs").apply { isDaemon = true }
    }

    /**
     * 读取运行中的用户应用进程（前台优先，后台按内存降序）。
     *
     * 过滤规则：有 LAUNCHER 入口的包，或非系统应用；系统底层守护进程（无桌面入口的 system 包）
     * 直接丢掉——它们既不该展示也不该被清理。
     */
    fun loadRunningApps(onResult: (List<RunningAppMem>) -> Unit) {
        executor.execute {
            val list = runCatching { collectRunningApps() }.getOrDefault(emptyList())
            mainHandler.post { onResult(list) }
        }
    }

    /**
     * 批量清理后台应用。
     *
     * 只会真正清理 [targets] 中**不在 [whitelist]、不是前台、不是本应用、不是系统核心**的包名；
     * 有 Shizuku 时用一条 shell 批量 `am force-stop`（避免 N 次进程创建）+ `am kill-all`，
     * 无 Shizuku 时降级 `ActivityManager.killBackgroundProcesses`。
     *
     * 清理数量是**实测**的（清理后再读一次 `ps`，统计确实消失的包），释放内存是 `MemAvailable`
     * 的前后差（系统缓存回收会有波动，故为近似值）。
     */
    fun cleanBackgroundApps(
        targets: List<String>,
        whitelist: Set<String>,
        onResult: (cleanedCount: Int, freedMb: Float) -> Unit,
    ) {
        executor.execute {
            val beforeKb = readAvailKb()
            val foreground = runCatching { readForegroundPackages().keys }
                .getOrDefault(emptySet<String>())
            val eligible = targets.distinct().filter { pkg ->
                PerfParsers.isSafePackageName(pkg) &&
                    pkg != OWN_PKG &&
                    pkg !in whitelist &&
                    pkg !in CORE_PACKAGES &&
                    !foreground.contains(pkg)
            }

            if (eligible.isEmpty()) {
                mainHandler.post { onResult(0, 0f) }
            } else {
                if (Shell.isAlive() && Shell.hasPermission()) {
                    // 单条 shell：N 次 force-stop 串联，只有一次进程创建
                    val cmd = buildString {
                        for (pkg in eligible) {
                            append("am force-stop ").append(pkg).append("; ")
                        }
                        append("am kill-all")
                    }
                    Shell.execBlocking(cmd)
                } else {
                    killWithoutShizuku(eligible)
                }

                val alive = runCatching {
                    readProcesses().mapTo(HashSet()) { it.name.substringBefore(':') }
                }.getOrDefault(HashSet<String>())
                val cleaned = eligible.count { !alive.contains(it) }
                val afterKb = readAvailKb()
                val freedMb = if (beforeKb > 0L && afterKb > beforeKb) (afterKb - beforeKb) / 1024f else 0f
                mainHandler.post { onResult(cleaned, freedMb) }
            }
        }
    }

    /** 释放后台线程（弹层销毁时可选调用）。 */
    fun release() {
        runCatching { executor.shutdown() }
    }

    /* ================================ 采集 ================================ */

    private class ProcAgg {
        var pid = 0
        var rssMb = 0f
    }

    private fun collectRunningApps(): List<RunningAppMem> {
        val foreground = readForegroundPackages()
        val processes = readProcesses()
        if (processes.isEmpty()) return emptyList()

        // 同包多进程（pkg:service）合并成一行，保留最小 pid 作为代表
        val agg = LinkedHashMap<String, ProcAgg>()
        for (p in processes) {
            val pkg = p.name.substringBefore(':')
            if (!PerfParsers.isSafePackageName(pkg)) continue
            val a = agg[pkg] ?: ProcAgg().also { agg[pkg] = it }
            if (a.pid == 0 || (p.pid in 1 until a.pid)) a.pid = p.pid
            a.rssMb += p.rssMb
        }

        val pm = appContext.packageManager
        val launchable = HashSet<String>()
        runCatching {
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            pm.queryIntentActivities(intent, 0).forEach { launchable.add(it.activityInfo.packageName) }
        }

        val out = ArrayList<RunningAppMem>(agg.size)
        for ((pkg, a) in agg) {
            val self = pkg == OWN_PKG
            var label = pkg.substringAfterLast('.')
            var system = false
            var persistent = false
            if (!self) {
                val ai = runCatching { pm.getApplicationInfo(pkg, 0) }.getOrNull() ?: continue
                label = runCatching { pm.getApplicationLabel(ai).toString() }.getOrDefault(label)
                system = (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                persistent = (ai.flags and ApplicationInfo.FLAG_PERSISTENT) != 0
                // 无桌面入口的系统包 = 底层守护进程：不展示、不清理
                if (system && !launchable.contains(pkg)) continue
            }
            val focusDisplay = foreground[pkg]
            val displayId = when {
                focusDisplay == null -> -1
                focusDisplay == 0 -> 0
                else -> 2 // 非默认屏一律归到「下屏」（DuoGlide 的下屏 = display 2）
            }
            out.add(
                RunningAppMem(
                    packageName = pkg,
                    label = if (self) "DuoGlide" else label,
                    pid = a.pid,
                    pssMb = a.rssMb,
                    isForeground = displayId >= 0,
                    displayId = displayId,
                    isSelfOrSystemCore = self || persistent || pkg in CORE_PACKAGES,
                )
            )
        }

        out.sortWith(
            compareByDescending<RunningAppMem> { it.isForeground }
                .thenBy { it.displayId }
                .thenByDescending { it.pssMb }
        )
        return out
    }

    /** 当前前台包名 → displayId（多屏各自取焦点窗口）。 */
    private fun readForegroundPackages(): Map<String, Int> {
        val map = HashMap<String, Int>()
        val window = Shell.execBlocking("dumpsys window displays")
        if (window.ok) {
            runCatching {
                PerfParsers.parseFocusedWindowByDisplay(window.out).forEach { (displayId, win) ->
                    val pkg = win.pkg
                    if (!pkg.isNullOrEmpty() && pkg != OWN_PKG) map[pkg] = displayId
                }
            }
        }
        if (map.isEmpty()) {
            // 兜底：最近任务列表里 visible=true 的任务（同为实机已验证的格式）
            val stacks = Shell.execBlocking("am stack list")
            if (stacks.ok) {
                runCatching {
                    TaskStackParser.parse(stacks.out)
                        .filter { it.visible }
                        .forEach { map.putIfAbsent(it.pkg, it.displayId) }
                }
            }
        }
        return map
    }

    private fun readProcesses(): List<PerfParsers.RawProcMem> {
        if (Shell.isAlive() && Shell.hasPermission()) {
            val r = Shell.execBlocking("ps -A -o PID,RSS,NAME")
            if (r.ok) {
                val parsed = PerfParsers.parsePsMemoryOutput(r.out)
                if (parsed.isNotEmpty()) return parsed
            }
        }
        return fallbackProcesses()
    }

    /** 无 Shizuku：`runningAppProcesses` + `getProcessMemoryInfo`（PSS kB），只覆盖自见进程。 */
    private fun fallbackProcesses(): List<PerfParsers.RawProcMem> {
        val am = appContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            ?: return emptyList()
        val out = ArrayList<PerfParsers.RawProcMem>()
        runCatching {
            @Suppress("DEPRECATION")
            val processes = am.runningAppProcesses ?: return@runCatching
            val pss = HashMap<Int, Long>()
            val pids = processes.map { it.pid }
            runCatching {
                // getProcessMemoryInfo 返回的 Debug.MemoryInfo[] 与入参 pids **按下标一一对应**，
                // MemoryInfo 本身不带 pid 字段（写 info.pid 编译不过），只能按索引回填。
                val infos = am.getProcessMemoryInfo(pids.toIntArray())
                for (i in pids.indices) {
                    val info = infos.getOrNull(i) ?: continue
                    pss[pids[i]] = info.totalPss.toLong()
                }
            }
            for (p in processes) {
                out.add(PerfParsers.RawProcMem(p.pid, p.processName, (pss[p.pid] ?: 0L) / 1024f))
            }
        }
        return out
    }

    private fun readAvailKb(): Long {
        val text = runCatching { File("/proc/meminfo").readText() }.getOrNull() ?: return 0L
        return PerfParsers.parseProcMeminfo(text)?.second ?: 0L
    }

    /**
     * 无 Shizuku 的降级路径：`killBackgroundProcesses` 需要 `KILL_BACKGROUND_PROCESSES` 权限
     * （普通权限，但本工程 manifest 未申请，调用会抛 SecurityException）。
     * 因此这里整体 runCatching 兜住，失败就等于「没清掉」——主回调会用 ps 实测结果报数，
     * 不会谎报清理成功。
     */
    @SuppressLint("MissingPermission")
    private fun killWithoutShizuku(packages: List<String>) {
        val am = appContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return
        for (pkg in packages) {
            runCatching { am.killBackgroundProcesses(pkg) }
        }
    }

    companion object {
        const val OWN_PKG = "com.sour.duoglide"

        /**
         * 系统核心进程：任何情况下都不参与清理（`am force-stop com.android.systemui` 会直接
         * 把界面搞黑，force-stop 掉输入法则无法再打字）。
         */
        val CORE_PACKAGES: Set<String> = setOf(
            "android",
            "com.android.systemui",
            "com.android.phone",
            "com.android.launcher3",
            "com.android.settings",
            "com.android.providers.settings",
            "com.android.bluetooth",
            "com.android.nfc",
            "com.android.inputmethod.latin",
            OWN_PKG,
        )

        /**
         * 一次性调用的便捷入口（用完即释放线程）。
         * 弹层里反复读取时，请自己持有 [ProcessManager] 实例复用，避免频繁创建线程。
         */
        fun loadRunningApps(context: Context, onResult: (List<RunningAppMem>) -> Unit) {
            val manager = ProcessManager(context)
            manager.loadRunningApps { list ->
                manager.release()
                onResult(list)
            }
        }

        fun cleanBackgroundApps(
            context: Context,
            targets: List<String>,
            whitelist: Set<String>,
            onResult: (cleanedCount: Int, freedMb: Float) -> Unit,
        ) {
            val manager = ProcessManager(context)
            manager.cleanBackgroundApps(targets, whitelist) { cleaned, freed ->
                manager.release()
                onResult(cleaned, freed)
            }
        }
    }
}
