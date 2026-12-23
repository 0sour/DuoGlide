package com.sour.duoglide.service

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.sour.duoglide.core.notify.NotificationStore

/**
 * 通知使用权服务：把系统通知转发到 [NotificationStore]（可选权限，不授权时通知页显示引导态）。
 * 与无障碍服务同进程运行；不持久化、不联网。
 */
class DuoNotificationListener : NotificationListenerService() {

    override fun onListenerConnected() {
        super.onListenerConnected()
        NotificationStore.onListenerConnected(this)
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        NotificationStore.onListenerDisconnected(this)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        super.onNotificationPosted(sbn)
        NotificationStore.onPosted(sbn)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        super.onNotificationRemoved(sbn)
        NotificationStore.onRemoved(sbn)
    }

    override fun onDestroy() {
        NotificationStore.onListenerDisconnected(this)
        super.onDestroy()
    }
}
