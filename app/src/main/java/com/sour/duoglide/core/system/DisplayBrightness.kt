package com.sour.duoglide.core.system

import android.os.Parcel
import android.util.Log
import com.sour.duoglide.core.shell.Shell
import rikka.shizuku.ShizukuBinderWrapper
import rikka.shizuku.SystemServiceHelper
import java.util.concurrent.Executors

/**
 * 按显示设置亮度（DisplayManager.setBrightness 的 shell 身份调用）。
 *
 * 官方助手用系统权限调用 DisplayManager.setBrightness(displayId, 0..1)；
 * DuoGlide 作为普通应用通过 Shizuku 的 Binder 包装器以 shell 身份（拥有
 * CONTROL_DISPLAY_BRIGHTNESS）向 IDisplayManager 发送同一事务。
 *
 * - 单线程后台执行 + 最新值合并（滑杆拖动时只保留最新目标值）
 * - 事务码优先通过 SystemServiceHelper 反射获取；失败时回退为本机实测值 36（RP Duo Android 16）
 * - 仅在 Slider 拖动时调用，不常驻、不轮询
 */
object DisplayBrightness {

    private const val TAG = "DuoGlide"
    private const val IFACE = "android.hardware.display.IDisplayManager"
    private const val FALLBACK_TX_SET_BRIGHTNESS = 36

    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "duoglide-brightness").apply { isDaemon = true }
    }
    private val lock = Any()
    private val pending = HashMap<Int, Float>(4)
    private var scheduled = false

    @Volatile
    private var wrapper: ShizukuBinderWrapper? = null

    @Volatile
    private var txCode = 0

    /** 请求把 displayId 的亮度设为 0..1；快速连续调用会合并为最新值。 */
    fun set(displayId: Int, brightness: Float) {
        val v = brightness.coerceIn(0f, 1f)
        synchronized(lock) {
            pending[displayId] = v
            if (scheduled) return
            scheduled = true
        }
        executor.execute { loop() }
    }

    private fun loop() {
        while (true) {
            val displayId: Int
            val value: Float
            synchronized(lock) {
                if (pending.isEmpty()) {
                    scheduled = false
                    return
                }
                val it = pending.entries.iterator()
                val e = it.next()
                displayId = e.key
                value = e.value
                it.remove()
            }
            if (!apply(displayId, value)) {
                synchronized(lock) {
                    pending.clear()
                    scheduled = false
                }
                return
            }
        }
    }

    private fun apply(displayId: Int, value: Float): Boolean {
        if (!Shell.isAlive() || !Shell.hasPermission()) return false
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            val w = wrapper ?: createWrapper().also { wrapper = it }
            val code = txCode.let { if (it != 0) it else resolveTxCode().also { c -> txCode = c } }
            data.writeInterfaceToken(IFACE)
            data.writeInt(displayId)
            data.writeFloat(value)
            w.transact(code, data, reply, 0)
            reply.readException()
            return true
        } catch (t: Throwable) {
            Log.w(TAG, "setBrightness($displayId) failed: ${t.javaClass.simpleName}: ${t.message}")
            wrapper = null
            return false
        } finally {
            runCatching { reply.recycle() }
            runCatching { data.recycle() }
        }
    }

    private fun createWrapper(): ShizukuBinderWrapper {
        val binder = SystemServiceHelper.getSystemService("display")
            ?: throw IllegalStateException("display service unavailable")
        return ShizukuBinderWrapper(binder)
    }

    private fun resolveTxCode(): Int {
        val code = try {
            SystemServiceHelper.getTransactionCode("$IFACE\$Stub", "setBrightness")
        } catch (_: Throwable) {
            null
        }
        return code ?: FALLBACK_TX_SET_BRIGHTNESS
    }
}
