package com.sour.duoglide.core.shell

import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import moe.shizuku.server.IRemoteProcess
import moe.shizuku.server.IShizukuService
import rikka.shizuku.Shizuku
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors

/**
 * Shizuku（shell 身份）命令执行封装。
 *
 * 纪律（第 5.5 节）：命令只由代码构造，参数来自已校验的 pkg / component / 数字，
 * 不拼接用户输入；全部在单线程 Executor 上执行，主线程只读结果。
 */
object Shell {

    data class Result(val code: Int, val out: String, val err: String) {
        val ok: Boolean get() = code == 0
    }

    const val ERR_NOT_ALIVE = -3
    const val ERR_NO_PERMISSION = -2
    const val ERR_EXCEPTION = -1

    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "duoglide-shell").apply { isDaemon = true }
    }
    private val mainHandler = Handler(Looper.getMainLooper())

    fun isAlive(): Boolean = try {
        Shizuku.pingBinder()
    } catch (_: Throwable) {
        false
    }

    fun hasPermission(): Boolean {
        if (!isAlive()) return false
        return try {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        } catch (_: Throwable) {
            false
        }
    }

    private fun service(): IShizukuService {
        val m = Shizuku::class.java.getDeclaredMethod("requireService")
        m.isAccessible = true
        return m.invoke(null) as IShizukuService
    }

    /** 阻塞执行（只能在后台线程调用）。 */
    fun execBlocking(command: String): Result {
        if (!isAlive()) return Result(ERR_NOT_ALIVE, "", "Shizuku 服务未运行")
        if (!hasPermission()) return Result(ERR_NO_PERMISSION, "", "Shizuku 未授权")
        return try {
            val p: IRemoteProcess = service().newProcess(arrayOf("sh", "-c", command), null, null)
            val out = readAll(p.inputStream)
            val err = readAll(p.errorStream)
            val code = p.waitFor()
            Result(code, out, err)
        } catch (t: Throwable) {
            Result(ERR_EXCEPTION, "", t.javaClass.simpleName + ": " + t.message)
        }
    }

    /**
     * 启动常驻 shell 子进程（如 InputCli 交互式输入桥），调用方负责读写流并关闭；
     * Shizuku 未运行 / 未授权 / 启动失败返回 null。
     */
    fun openProcess(command: String): IRemoteProcess? {
        if (!isAlive() || !hasPermission()) return null
        return try {
            service().newProcess(arrayOf("sh", "-c", command), null, null)
        } catch (_: Throwable) {
            null
        }
    }

    /** 异步执行，可在主线程调用；[onResult] 回到主线程。 */
    fun exec(command: String, onResult: ((Result) -> Unit)? = null) {
        executor.execute {
            val r = execBlocking(command)
            if (onResult != null) mainHandler.post { onResult(r) }
        }
    }

    private fun readAll(pfd: ParcelFileDescriptor?): String {
        if (pfd == null) return ""
        try {
            ParcelFileDescriptor.AutoCloseInputStream(pfd).use { input ->
                val bos = ByteArrayOutputStream()
                val buf = ByteArray(4096)
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    bos.write(buf, 0, n)
                }
                return bos.toString("UTF-8")
            }
        } catch (_: Throwable) {
            return ""
        }
    }
}
