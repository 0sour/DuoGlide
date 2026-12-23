package com.sour.duoglide.core.tasks

import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.hardware.HardwareBuffer
import android.os.IBinder
import java.io.File
import java.io.FileOutputStream

/**
 * TaskSnapshot 导出器（Spike 已验证的 M3 主截图来源）：
 * 由 Shizuku（shell 身份）通过 `app_process` 启动本类 main：
 *
 * `CLASSPATH=<base.apk> app_process /system/bin com.sour.duoglide.core.tasks.SnapshotCli <outDir> <taskId>...`
 *
 * 流程（每个 taskId）：
 * 1. `IActivityTaskManager.getTaskSnapshot(taskId, false)`（后台任务命中缓存）
 * 2. 空则 `takeTaskSnapshot(taskId, false)`（前台任务现场抓取）
 * 3. 空则 `getTaskSnapshot(taskId, true)`（低分辨率缓存）
 * 4. `TaskSnapshot.getHardwareBuffer()` → `Bitmap.wrapHardwareBuffer` → 拷贝为软件位图 → 缩放到 480px 宽 → JPEG(82) 写入 `<outDir>/snap_<taskId>.jpg`
 *
 * 输出行：`SNAP_OK <id> <bytes> <ms>` / `SNAP_MISS <id>` / `SNAP_DONE <totalMs>`。
 * 依赖隐藏 API：以 shell 的 app_process 运行时执行（非 app 进程），不受隐藏 API 限制。
 */
object SnapshotCli {

    private const val TARGET_WIDTH = 480
    private const val JPEG_QUALITY = 82

    @JvmStatic
    fun main(args: Array<String>) {
        val t0 = System.currentTimeMillis()
        if (args.size < 2) {
            println("ERR usage: outDir taskId...")
            return
        }
        val outDir = File(args[0])
        try {
            outDir.mkdirs()
            val serviceManager = Class.forName("android.os.ServiceManager")
            val binder = serviceManager.getMethod("getService", String::class.java)
                .invoke(null, "activity_task") as? IBinder
            if (binder == null) {
                println("ERR no activity_task service")
                return
            }
            val stub = Class.forName("android.app.IActivityTaskManager\$Stub")
            val atm = stub.getMethod("asInterface", IBinder::class.java).invoke(null, binder)
            val iface = Class.forName("android.app.IActivityTaskManager")
            val get = iface.methods.firstOrNull { it.name == "getTaskSnapshot" && it.parameterCount == 2 }
            val take = iface.methods.firstOrNull { it.name == "takeTaskSnapshot" && it.parameterCount == 2 }

            for (arg in args.drop(1)) {
                val id = arg.toIntOrNull() ?: continue
                val ts = System.currentTimeMillis()
                var snapshot: Any? = null
                try {
                    if (get != null) snapshot = get.invoke(atm, id, false)
                } catch (_: Throwable) {
                }
                if (snapshot == null && take != null) {
                    try {
                        snapshot = take.invoke(atm, id, false)
                    } catch (_: Throwable) {
                    }
                }
                if (snapshot == null && get != null) {
                    try {
                        snapshot = get.invoke(atm, id, true)
                    } catch (_: Throwable) {
                    }
                }
                if (snapshot == null) {
                    println("SNAP_MISS $id")
                    continue
                }
                if (!export(snapshot, id, outDir)) {
                    println("SNAP_MISS $id")
                } else {
                    val f = File(outDir, "snap_$id.jpg")
                    println("SNAP_OK $id ${f.length()} ${System.currentTimeMillis() - ts}")
                }
            }
        } catch (t: Throwable) {
            println("ERR ${t.javaClass.simpleName}: ${t.message}")
        }
        println("SNAP_DONE ${System.currentTimeMillis() - t0}")
    }

    private fun export(snapshot: Any, taskId: Int, outDir: File): Boolean {
        val hwBitmap: Bitmap
        val soft: Bitmap
        try {
            val hb = snapshot.javaClass.getMethod("getHardwareBuffer").invoke(snapshot) as? HardwareBuffer
                ?: return false
            hwBitmap = Bitmap.wrapHardwareBuffer(hb, ColorSpace.get(ColorSpace.Named.SRGB)) ?: return false
            soft = hwBitmap.copy(Bitmap.Config.ARGB_8888, false) ?: run {
                hwBitmap.recycle()
                return false
            }
            hwBitmap.recycle()
        } catch (_: Throwable) {
            return false
        }
        var small: Bitmap? = null
        return try {
            small = if (soft.width > TARGET_WIDTH) {
                val th = (soft.height * (TARGET_WIDTH / soft.width.toFloat())).toInt().coerceAtLeast(1)
                Bitmap.createScaledBitmap(soft, TARGET_WIDTH, th, true)
            } else {
                soft
            }
            val out = File(outDir, "snap_$taskId.jpg")
            val tmp = File(outDir, "snap_$taskId.tmp")
            val ok = FileOutputStream(tmp).use { small.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it) }
            if (ok && tmp.renameTo(out)) {
                true
            } else {
                tmp.delete()
                false
            }
        } catch (_: Throwable) {
            false
        } finally {
            if (small != null && small !== soft) small.recycle()
            soft.recycle()
        }
    }
}
