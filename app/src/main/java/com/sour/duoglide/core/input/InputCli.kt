package com.sour.duoglide.core.input

import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.InputEvent
import android.view.KeyEvent
import android.view.MotionEvent
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.lang.reflect.Method
import java.util.zip.ZipFile

/**
 * 常驻 shell 侧输入桥（经 Shizuku `app_process` 启动，CLASSPATH 指向本应用 APK）。
 *
 * - 鼠标（M / C / S）：从 APK 中提取并启动 arm64 原生守护进程（/dev/uinput 创建标准外接
 *   鼠标设备，由系统光标映射器接管，指针、hover、左右键、滚轮都是原生的），指令经 stdin 转发。
 * - 键盘（K）：通过隐藏的 InputManager.injectInputEvent 注入 SOURCE_KEYBOARD KeyEvent 到上屏。
 * - 若原生帮助进程不可用，则退回到 InputManager 直接注入鼠标点击（无 hover 光标）。
 *
 * 指令（由 [InputBridge] 生成，只有数字/单字符，不拼用户文本）：
 * - `M <dx> <dy>`          相对移动上屏鼠标（浮点像素增量）
 * - `C <0|1>`              在当前指针处点击：0 左键 / 1 右键
 * - `S <dy>`               垂直滚动（浮点刻度，正负由上层「自然滚动」决定）
 * - `K <keyCode> <meta>`   按键（KeyEvent down/up，meta 为 META_* 位掩码）
 * - `Q`                    退出
 *
 * 参数：`<displayId> <width> <height> <apkPath> [debug 0|1]`
 */
object InputCli {

    private const val MODE_ASYNC = 0
    private const val HELPER_NAME = "duoglide_mouse_v1"
    private const val HELPER_ENTRY = "lib/arm64-v8a/libduoglide_mouse.so"

    @JvmStatic
    fun main(args: Array<String>) {
        val displayId = args.getOrNull(0)?.toIntOrNull() ?: 0
        val width = (args.getOrNull(1)?.toIntOrNull() ?: 1920).coerceAtLeast(200)
        val height = (args.getOrNull(2)?.toIntOrNull() ?: 1080).coerceAtLeast(200)
        val apkPath = args.getOrNull(3) ?: ""
        val debug = args.getOrNull(4) == "1"

        // InputManager.getInstance() 依赖 ActivityThread / Looper（与 `input` 命令一致）
        Looper.prepareMainLooper()
        runCatching {
            val at = Class.forName("android.app.ActivityThread")
            at.getMethod("systemMain").invoke(null)
        }

        val imClass = Class.forName("android.hardware.input.InputManager")
        val im = imClass.getMethod("getInstance").invoke(null)
        val inject: Method = imClass.getMethod("injectInputEvent", InputEvent::class.java, Int::class.javaPrimitiveType)
        val setDisplayId: Method = InputEvent::class.java.getMethod("setDisplayId", Int::class.javaPrimitiveType)
        val setSource: Method = InputEvent::class.java.getMethod("setSource", Int::class.javaPrimitiveType)

        fun injectEvent(ev: InputEvent, tag: String): Boolean {
            return try {
                val r = inject.invoke(im, ev, MODE_ASYNC)
                if (debug) println("$tag inject=$r")
                r == true
            } catch (t: Throwable) {
                if (debug) println("$tag inject-err=$t")
                false
            }
        }

        /* ---------- 原生外接鼠标守护进程 ---------- */

        val helperPath = if (apkPath.isNotEmpty()) extractHelper(apkPath, debug) else null
        val nativeProc: Process? = if (helperPath != null) {
            try {
                ProcessBuilder(helperPath).redirectErrorStream(true).start()
            } catch (t: Throwable) {
                if (debug) println("native-spawn-err=$t")
                null
            }
        } else null
        val mouseLock = Any()
        var mouseWriter: BufferedWriter? = nativeProc?.let {
            try {
                BufferedWriter(OutputStreamWriter(it.outputStream, Charsets.US_ASCII))
            } catch (_: Throwable) {
                null
            }
        }
        nativeProc?.let { p ->
            val t = Thread({
                try {
                    p.inputStream.use { input ->
                        val buf = ByteArray(256)
                        while (input.read(buf) >= 0) {
                            // 排空原生输出，避免阻塞
                        }
                    }
                } catch (_: Throwable) {
                }
            }, "duoglide-mouse-out")
            t.isDaemon = true
            t.start()
        }

        fun sendMouse(line: String): Boolean {
            synchronized(mouseLock) {
                val w = mouseWriter ?: return false
                return try {
                    w.write(line)
                    w.write("\n")
                    w.flush()
                    true
                } catch (_: Throwable) {
                    runCatching { w.close() }
                    mouseWriter = null
                    false
                }
            }
        }

        /* ---------- InputManager 直接注入（键盘 + 鼠标回退） ---------- */

        val pointerProps = arrayOf(MotionEvent.PointerProperties().apply {
            id = 0
            toolType = MotionEvent.TOOL_TYPE_UNKNOWN
        })
        val pointerCoords = arrayOf(MotionEvent.PointerCoords().apply {
            pressure = 1f
            size = 1f
        })

        fun fallbackMouseEvent(action: Int, x: Float, y: Float, buttonState: Int, downTime: Long, eventTime: Long): MotionEvent {
            pointerCoords[0].x = x
            pointerCoords[0].y = y
            val ev = MotionEvent.obtain(
                downTime, eventTime, action, 1, pointerProps, pointerCoords,
                0, buttonState, 1f, 1f, -1, 0,
                InputDevice.SOURCE_MOUSE, 0,
            )
            runCatching { setDisplayId.invoke(ev, displayId) }
            return ev
        }

        var cx = width * 0.5f
        var cy = height * 0.5f

        fun fallbackClick(button: Int) {
            val state = if (button == 1) MotionEvent.BUTTON_SECONDARY else MotionEvent.BUTTON_PRIMARY
            val t = SystemClock.uptimeMillis()
            val down = fallbackMouseEvent(MotionEvent.ACTION_DOWN, cx, cy, state, t, t)
            injectEvent(down, "down")
            down.recycle()
            val t2 = SystemClock.uptimeMillis()
            val up = fallbackMouseEvent(MotionEvent.ACTION_UP, cx, cy, 0, t, t2)
            injectEvent(up, "up")
            up.recycle()
        }

        fun key(code: Int, meta: Int) {
            val t = SystemClock.uptimeMillis()
            val down = KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0, meta)
            runCatching { setSource.invoke(down, InputDevice.SOURCE_KEYBOARD) }
            runCatching { setDisplayId.invoke(down, displayId) }
            injectEvent(down, "keydown $code")
            val t2 = SystemClock.uptimeMillis()
            val up = KeyEvent(t, t2, KeyEvent.ACTION_UP, code, 0, meta)
            runCatching { setSource.invoke(up, InputDevice.SOURCE_KEYBOARD) }
            runCatching { setDisplayId.invoke(up, displayId) }
            injectEvent(up, "keyup $code")
        }

        println("READY")
        System.out.flush()

        val reader = BufferedReader(InputStreamReader(System.`in`))
        while (true) {
            val line = reader.readLine() ?: break
            if (line.isEmpty()) continue
            try {
                when (line[0]) {
                    'Q' -> break
                    'M' -> {
                        val p = line.split(' ')
                        if (p.size >= 3) {
                            val dx = p[1].toFloatOrNull() ?: 0f
                            val dy = p[2].toFloatOrNull() ?: 0f
                            if (mouseWriter != null) {
                                sendMouse("M $dx $dy")
                            } else {
                                cx = (cx + dx).coerceIn(0f, width - 1f)
                                cy = (cy + dy).coerceIn(0f, height - 1f)
                            }
                        }
                    }
                    'C' -> {
                        val b = line.substring(1).trim().toIntOrNull() ?: 0
                        if (mouseWriter != null) {
                            sendMouse("C $b")
                        } else {
                            fallbackClick(b)
                        }
                    }
                    'S' -> {
                        val dy = line.substring(1).trim().toFloatOrNull() ?: 0f
                        if (mouseWriter != null) sendMouse("S $dy")
                    }
                    'K' -> {
                        val p = line.split(' ')
                        val code = p.getOrNull(1)?.toIntOrNull()
                        val meta = p.getOrNull(2)?.toIntOrNull() ?: 0
                        if (code != null) key(code, meta)
                    }
                }
            } catch (_: Throwable) {
                // 单条指令失败不影响常驻进程
            }
        }

        // 退出：通知原生进程销毁虚拟设备，等待其清理
        if (mouseWriter != null) {
            sendMouse("Q")
        }
        runCatching { mouseWriter?.close() }
        nativeProc?.let { p ->
            runCatching {
                if (!p.waitFor(600, java.util.concurrent.TimeUnit.MILLISECONDS)) p.destroy()
            }
        }
    }

    /** 从 APK 的 jniLibs 中提取原生鼠标守护进程到 /data/local/tmp 并赋予可执行权限。 */
    private fun extractHelper(apkPath: String, debug: Boolean): String? {
        val out = File("/data/local/tmp", HELPER_NAME)
        return try {
            ZipFile(apkPath).use { zip ->
                val entry = zip.getEntry(HELPER_ENTRY)
                if (entry == null) {
                    if (debug) println("helper-entry-missing")
                    return null
                }
                if (out.exists() && out.length() == entry.size && out.canExecute()) {
                    return out.absolutePath
                }
                val tmp = File("/data/local/tmp", ".$HELPER_NAME.tmp")
                zip.getInputStream(entry).use { input ->
                    tmp.outputStream().use { output -> input.copyTo(output) }
                }
                tmp.setReadable(true, false)
                tmp.setExecutable(true, false)
                if (out.exists()) out.delete()
                if (!tmp.renameTo(out)) {
                    if (debug) println("helper-rename-failed")
                    out.delete()
                    if (!tmp.renameTo(out)) return null
                }
                out.setReadable(true, false)
                out.setExecutable(true, false)
                out.absolutePath
            }
        } catch (t: Throwable) {
            if (debug) println("helper-extract-err=$t")
            null
        }
    }
}
