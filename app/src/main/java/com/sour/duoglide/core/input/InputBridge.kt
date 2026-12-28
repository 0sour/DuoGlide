package com.sour.duoglide.core.input

import android.content.Context
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.view.Display
import com.sour.duoglide.core.shell.Shell
import moe.shizuku.server.IRemoteProcess
import java.io.OutputStream
import java.util.Locale
import java.util.concurrent.LinkedBlockingQueue

/**
 * 上屏输入桥：通过 Shizuku 启动常驻 shell 侧 [InputCli] 进程，向 displayId=0（上屏）注入
 * 鼠标移动 / 左右键点击 / 滚动与外接键盘按键。
 *
 * - 指令只由代码构造（浮点数 / 整数键码），不拼接用户输入
 * - 主线程只入队，专用写线程写 stdin；stdout/stderr 由守护线程排空
 * - 进程退出或写入失败时下次自动重启；Shizuku 不可用时回调 [onUnavailable]
 */
object InputBridge {

    private val lock = Any()
    private val queue = LinkedBlockingQueue<String>(160)
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile private var command: String? = null
    @Volatile private var process: IRemoteProcess? = null
    @Volatile private var writer: OutputStream? = null
    private var starter: Thread? = null
    private var writerThread: Thread? = null
    private var lastUnavailableAt = 0L

    var onUnavailable: (() -> Unit)? = null

    /** 由 GestureController 初始化时调用：绑定应用 APK 路径与上屏逻辑尺寸。 */
    fun configure(context: Context, displayId: Int) {
        val app = context.applicationContext
        val codePath = app.packageCodePath
        var w = 1920
        var h = 1080
        runCatching {
            val dm = app.getSystemService(DisplayManager::class.java)
            val d = dm?.getDisplay(Display.DEFAULT_DISPLAY)
            if (d != null) {
                val p = Point()
                @Suppress("DEPRECATION")
                d.getRealSize(p)
                if (p.x > 0 && p.y > 0) {
                    w = maxOf(p.x, p.y)
                    h = minOf(p.x, p.y)
                }
            }
        }
        command = "CLASSPATH=\"$codePath\" app_process /system/bin com.sour.duoglide.core.input.InputCli $displayId $w $h \"$codePath\""
    }

    /** 进入实用工具页时预热常驻进程。 */
    fun prewarm() { ensureAsync() }

    fun moveBy(dx: Float, dy: Float) {
        if (dx == 0f && dy == 0f) return
        ensureAsync()
        enqueue(String.format(Locale.US, "M %.2f %.2f", dx, dy), droppable = true)
    }

    fun click(button: Int) {
        ensureAsync()
        val code = when (button) {
            1 -> 1
            2 -> 2
            else -> 0
        }
        enqueue("C $code", droppable = false)
    }

    fun scroll(dy: Float) {
        if (dy == 0f) return
        ensureAsync()
        enqueue(String.format(Locale.US, "S %.3f", dy), droppable = false)
    }

    fun key(keyCode: Int, metaState: Int = 0) {
        ensureAsync()
        enqueue("K $keyCode $metaState", droppable = false)
    }

    fun stop() {
        synchronized(lock) {
            process = null
            runCatching { writer?.close() }
            writer = null
            starter = null
            writerThread = null
            queue.clear()
        }
        // 关闭 stdin 后 InputCli 读取到 EOF 会通知原生鼠标退出并销毁虚拟设备
    }

    private fun enqueue(line: String, droppable: Boolean) {
        if (droppable) {
            if (queue.size > 48) queue.poll()
            queue.offer(line)
        } else {
            while (!queue.offer(line)) queue.poll()
        }
    }

    private fun notifyUnavailable() {
        val now = android.os.SystemClock.uptimeMillis()
        if (now - lastUnavailableAt < 2200L) return
        lastUnavailableAt = now
        mainHandler.post { onUnavailable?.invoke() }
    }

    private fun ensureAsync() {
        if (process != null) return
        val cmd = command ?: return
        synchronized(lock) {
            if (process != null || starter != null) return
            val t = Thread({ startProcess(cmd) }, "duoglide-input-start")
            t.isDaemon = true
            starter = t
            t.start()
        }
    }

    private fun startProcess(cmd: String) {
        val p = Shell.openProcess(cmd)
        if (p == null) {
            synchronized(lock) { starter = null }
            notifyUnavailable()
            return
        }
        val out: OutputStream? = try {
            ParcelFileDescriptor.AutoCloseOutputStream(p.outputStream)
        } catch (_: Throwable) {
            null
        }
        if (out == null) {
            synchronized(lock) { starter = null }
            notifyUnavailable()
            return
        }
        synchronized(lock) {
            process = p
            writer = out
            starter = null
            val wt = Thread({ writeLoop(out) }, "duoglide-input-write")
            wt.isDaemon = true
            writerThread = wt
            wt.start()
        }
        drainAsync("duoglide-input-out", p.inputStream)
        drainAsync("duoglide-input-err", p.errorStream)
    }

    private fun writeLoop(out: OutputStream) {
        try {
            while (true) {
                val line = queue.take()
                out.write((line + "\n").toByteArray(Charsets.UTF_8))
                out.flush()
            }
        } catch (_: Throwable) {
            // 进程退出 / 流关闭：清理状态，下次交互自动重启
            synchronized(lock) {
                if (writer === out) {
                    process = null
                    writer = null
                    writerThread = null
                    runCatching { out.close() }
                }
            }
        }
    }

    private fun drainAsync(name: String, pfd: ParcelFileDescriptor?) {
        if (pfd == null) return
        val t = Thread({
            try {
                ParcelFileDescriptor.AutoCloseInputStream(pfd).use { input ->
                    val buf = ByteArray(512)
                    while (input.read(buf) >= 0) {
                        // 仅排空 stdout / stderr，避免子进程管道阻塞
                    }
                }
            } catch (_: Throwable) {
            }
        }, name)
        t.isDaemon = true
        t.start()
    }
}
