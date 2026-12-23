package com.sour.duoglide.core.tasks

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Handler
import android.os.Looper
import com.sour.duoglide.core.shell.Shell
import java.io.File

/**
 * 最近任务数据仓库：Shizuku 执行 `am stack list` 解析、任务操作命令、TaskSnapshot 导出。
 * 所有回调都在主线程。
 */
class TaskRepository(context: Context, private val lowerDisplayId: Int) {

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private var snapshotGeneration = 0

    /** 截图缓存目录：外置 cache（shell 身份的 SnapshotCli 可写，应用自身可读）。 */
    private val snapshotDir: File
        get() = File(appContext.externalCacheDir ?: appContext.cacheDir, "recents_snap")

    fun fetch(onResult: (List<TaskInfo>) -> Unit) {
        Shell.exec("am stack list") { r ->
            val list = if (r.ok) TaskStackParser.parse(r.out) else emptyList()
            onResult(list)
        }
    }

    /* ======================= 任务操作 ======================= */

    fun openTask(task: TaskInfo, onResult: (Boolean) -> Unit) {
        // 使用解析时已校验的 pkg / cls（仅安全字符）
        Shell.exec("am start --display ${task.displayId} --activity-reorder-to-front -n ${task.pkg}/${task.cls}") { r ->
            onResult(r.ok)
        }
    }

    fun closeTask(task: TaskInfo, onResult: (Boolean) -> Unit) {
        Shell.exec("am stack remove ${task.rootId}") { r -> onResult(r.ok) }
    }

    fun closeAll(tasks: List<TaskInfo>, onResult: (Boolean) -> Unit) {
        if (tasks.isEmpty()) {
            onResult(true)
            return
        }
        val cmd = tasks.joinToString("; ") { "am stack remove ${it.rootId}" }
        Shell.exec(cmd) { r -> onResult(r.ok) }
    }

    fun moveTask(task: TaskInfo, targetDisplayId: Int, onResult: (Boolean) -> Unit) {
        Shell.exec("am display move-stack ${task.rootId} $targetDisplayId") { r -> onResult(r.ok) }
    }

    fun goHome(onResult: (Boolean) -> Unit) {
        Shell.exec("input -d $lowerDisplayId keyevent KEYCODE_HOME") { r -> onResult(r.ok) }
    }

    /* ======================= TaskSnapshot 导出 ======================= */

    /**
     * 启动 shell 侧 SnapshotCli 批量导出任务截图到缓存目录；完成后在主线程回调可用文件列表。
     * 再次调用 / [cancelSnapshots] 会使旧批次结果被忽略。
     */
    fun requestSnapshots(tasks: List<TaskInfo>, onDone: (Map<Int, File>) -> Unit) {
        val gen = ++snapshotGeneration
        val dir = snapshotDir
        dir.mkdirs()
        // 清理上一轮缓存文件，避免把过期截图当成本轮结果
        runCatching {
            dir.listFiles()?.forEach { f ->
                if (f.name.startsWith("snap_")) f.delete()
            }
        }
        val ids = tasks.map { it.taskId }.distinct()
        if (ids.isEmpty()) {
            onDone(emptyMap())
            return
        }
        val codePath = appContext.packageCodePath
        val idArgs = ids.joinToString(" ") { it.toString() }
        val cmd = "CLASSPATH=\"$codePath\" app_process /system/bin com.sour.duoglide.core.tasks.SnapshotCli \"${dir.absolutePath}\" $idArgs"
        Shell.exec(cmd) {
            if (gen != snapshotGeneration) return@exec
            val map = HashMap<Int, File>()
            runCatching {
                dir.listFiles()?.forEach { f ->
                    val name = f.name
                    if (name.startsWith("snap_") && name.endsWith(".jpg")) {
                        val id = name.removePrefix("snap_").removeSuffix(".jpg").toIntOrNull()
                        if (id != null && f.length() > 0) map[id] = f
                    }
                }
            }
            onDone(map)
        }
    }

    fun cancelSnapshots() {
        snapshotGeneration++
    }

    /* ======================= 应用元数据 ======================= */

    class Meta(val label: String, val icon: Bitmap?, val tint: Int)

    /** 读取应用名 / 图标（64px）/ 色底（按包名散列到纸感色板）。 */
    fun loadMeta(task: TaskInfo): Meta {
        val pm = appContext.packageManager
        var label = task.pkg.substringAfterLast('.')
        var icon: Bitmap? = null
        val ai = try {
            pm.getApplicationInfo(task.pkg, 0)
        } catch (_: Throwable) {
            null
        }
        if (ai != null) {
            runCatching { pm.getApplicationLabel(ai).toString() }.getOrNull()?.let { label = it }
            icon = runCatching {
                val d = ai.loadIcon(pm)
                val size = 64
                val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
                val c = Canvas(bmp)
                d.setBounds(0, 0, size, size)
                d.draw(c)
                bmp
            }.getOrNull()
        }
        val tint = PALETTE[Math.floorMod(task.pkg.hashCode(), PALETTE.size)]
        return Meta(label, icon, tint)
    }

    @Suppress("unused")
    fun postToMain(block: () -> Unit) = mainHandler.post(block)

    private companion object {
        val PALETTE = intArrayOf(
            0xFF5B8DEF.toInt(), 0xFF3CCB7F.toInt(), 0xFFFF8A5C.toInt(), 0xFFF06AA8.toInt(),
            0xFF9AA3B2.toInt(), 0xFFF2C94C.toInt(), 0xFF8C6BFF.toInt(), 0xFF5BB7D6.toInt(),
        )
    }
}
