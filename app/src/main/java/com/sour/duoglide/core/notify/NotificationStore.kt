package com.sour.duoglide.core.notify

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.service.notification.StatusBarNotification
import com.sour.duoglide.core.shell.Shell
import com.sour.duoglide.service.DuoNotificationListener
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 通知数据仓库（NotificationListenerService 回调 + 内存快照）。
 *
 * - 只在本机内存保存通知的展示字段（不做持久化、不联网）
 * - 应用名 / 图标 / 色底按包名懒加载缓存，仅在通知列表打开时用于展示
 * - 所有系统回调都在主线程；Shell 授权回调也回到主线程
 */
object NotificationStore {

    const val PKG = "com.sour.duoglide"
    const val SERVICE_CLASS = "com.sour.duoglide.service.DuoNotificationListener"
    const val LISTENER_FLAT = "$PKG/$SERVICE_CLASS"

    class Entry(
        val key: String,
        val pkg: String,
        val title: String,
        val body: String,
        val postTime: Long,
        val timeText: String,
    )

    /** 通知列表中的一行（已解析应用名 / 图标 / 色底）。 */
    class NotifRow(
        val key: String,
        val pkg: String,
        val app: String,
        val title: String,
        val body: String,
        val time: String,
        val tint: Int,
        val icon: Bitmap?,
    )

    private class AppMeta(val label: String, val tint: Int, val icon: Bitmap?)

    private val mainHandler = Handler(Looper.getMainLooper())
    private val entries = ArrayList<Entry>()
    private val metaCache = HashMap<String, AppMeta>()
    private val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())

    @Volatile
    private var listener: DuoNotificationListener? = null

    @Volatile
    private var connected = false

    /** 列表 / 连接态变化回调（主线程，由控制器注册）。 */
    var onChange: (() -> Unit)? = null

    fun isGranted(context: Context): Boolean {
        if (connected) return true
        val enabled = runCatching {
            Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
        }.getOrNull() ?: return false
        val comp = ComponentName(PKG, SERVICE_CLASS)
        for (part in enabled.split(':')) {
            val p = part.trim()
            if (p == LISTENER_FLAT || p == comp.flattenToString() || p == "$PKG/.service.DuoNotificationListener") {
                return true
            }
        }
        return false
    }

    /** 经 Shizuku 授予通知使用权；失败时打开系统「通知使用权」设置页。 */
    fun requestGrant(context: Context, displayId: Int, onResult: (Boolean) -> Unit) {
        // 同一 shell 内回读设置，避免 cmd 写入与本地 Settings 读取的竞态
        Shell.exec("cmd notification allow_listener $LISTENER_FLAT; settings get secure enabled_notification_listeners") { r ->
            if (r.out.contains(LISTENER_FLAT) || isGranted(context)) {
                onResult(true)
            } else {
                mainHandler.postDelayed({
                    if (isGranted(context)) {
                        onResult(true)
                    } else {
                        Shell.exec("am start --display $displayId -a android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS") {
                            onResult(false)
                        }
                    }
                }, 350L)
            }
        }
    }

    fun onListenerConnected(service: DuoNotificationListener) {
        listener = service
        connected = true
        val active = runCatching { service.activeNotifications }.getOrNull()
        entries.clear()
        if (active != null) {
            for (sbn in active) addOrUpdate(sbn, notify = false)
        }
        sort()
        notifyChanged()
    }

    fun onListenerDisconnected(service: DuoNotificationListener) {
        if (listener === service) {
            listener = null
            connected = false
        }
    }

    fun onPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        addOrUpdate(sbn, notify = true)
    }

    fun onRemoved(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val key = sbn.key ?: return
        if (removeKey(key)) notifyChanged()
    }

    private fun addOrUpdate(sbn: StatusBarNotification, notify: Boolean) {
        val pkg = sbn.packageName ?: return
        if (pkg == PKG) return
        val n = sbn.notification ?: return
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val key = sbn.key ?: return
        val extras = n.extras
        var title = charSeq(extras?.getCharSequence(Notification.EXTRA_TITLE))
        if (title.isEmpty()) title = charSeq(n.tickerText)
        var body = charSeq(extras?.getCharSequence(Notification.EXTRA_BIG_TEXT))
        if (body.isEmpty()) body = charSeq(extras?.getCharSequence(Notification.EXTRA_TEXT))
        if (body.isEmpty()) body = charSeq(extras?.getCharSequence(Notification.EXTRA_SUMMARY_TEXT))
        if (title.isEmpty() && body.isEmpty()) return
        val postTime = if (sbn.postTime > 0) sbn.postTime else System.currentTimeMillis()
        val timeText = synchronized(timeFormat) { timeFormat.format(Date(postTime)) }
        val entry = Entry(key, pkg, sanitize(title), sanitize(body), postTime, timeText)
        entries.removeAll { it.key == key }
        entries.add(entry)
        sort()
        if (notify) notifyChanged()
    }

    private fun sanitize(s: String): String {
        val trimmed = s.trim().replace('\n', ' ').replace('\r', ' ')
        return if (trimmed.length > 300) trimmed.substring(0, 300) else trimmed
    }

    private fun charSeq(cs: CharSequence?): String = cs?.toString()?.trim().orEmpty()

    private fun sort() {
        entries.sortWith(compareByDescending { it.postTime })
    }

    private fun removeKey(key: String): Boolean {
        var removed = false
        val it = entries.iterator()
        while (it.hasNext()) {
            if (it.next().key == key) {
                it.remove()
                removed = true
            }
        }
        return removed
    }

    /** 清除单条（乐观移除 + 通知服务侧清除）。 */
    fun cancel(key: String): Boolean {
        val svc = listener
        val ok = if (svc != null) runCatching { svc.cancelNotification(key) }.isSuccess else false
        if (removeKey(key)) notifyChanged()
        return ok
    }

    /** 全部清除。 */
    fun cancelAll(): Boolean {
        val svc = listener
        val keys = entries.map { it.key }
        var ok = true
        if (svc != null) {
            for (k in keys) {
                runCatching { svc.cancelNotification(k) }.onFailure { ok = false }
            }
        }
        if (entries.isNotEmpty()) {
            entries.clear()
            notifyChanged()
        }
        return ok && svc != null
    }

    /** 打开通知页时构建展示行（主线程，允许分配）。 */
    fun buildRows(context: Context): ArrayList<NotifRow> {
        val result = ArrayList<NotifRow>(entries.size)
        val pm = context.packageManager
        for (e in entries) {
            var meta = metaCache[e.pkg]
            if (meta == null) {
                var label = e.pkg.substringAfterLast('.')
                var icon: Bitmap? = null
                val ai = runCatching { pm.getApplicationInfo(e.pkg, 0) }.getOrNull()
                if (ai != null) {
                    runCatching { pm.getApplicationLabel(ai).toString() }.getOrNull()?.let { label = it }
                    icon = runCatching {
                        val d = ai.loadIcon(pm)
                        val size = 72
                        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
                        val c = Canvas(bmp)
                        d.setBounds(0, 0, size, size)
                        d.draw(c)
                        bmp
                    }.getOrNull()
                }
                val tint = PALETTE[Math.floorMod(e.pkg.hashCode(), PALETTE.size)]
                meta = AppMeta(label, tint, icon)
                metaCache[e.pkg] = meta
            }
            result.add(NotifRow(e.key, e.pkg, meta.label, e.title, e.body, e.timeText, meta.tint, meta.icon))
        }
        return result
    }

    fun count(): Int = entries.size

    private fun notifyChanged() {
        val cb = onChange ?: return
        if (Looper.myLooper() == Looper.getMainLooper()) cb() else mainHandler.post { cb() }
    }

    private val PALETTE = intArrayOf(
        0xFF5B8DEF.toInt(), 0xFF3CCB7F.toInt(), 0xFFFF8A5C.toInt(), 0xFFF06AA8.toInt(),
        0xFF9AA3B2.toInt(), 0xFFF2C94C.toInt(), 0xFF8C6BFF.toInt(), 0xFF5BB7D6.toInt(),
    )
}
