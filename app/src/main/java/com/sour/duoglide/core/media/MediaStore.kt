package com.sour.duoglide.core.media

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import com.sour.duoglide.service.DuoNotificationListener
import java.util.Locale

/**
 * 媒体控制器数据源（MediaSessionManager，依赖通知使用权）。
 *
 * - 仅面板打开期间注册会话监听与 1Hz 进度插值（面板关闭即注销，静止零回调/零轮询）
 * - 无会话 / 无权限时 [hasSession] = false，主页面隐藏媒体卡（原型对应无会话降级）
 * - 进度显示用本地时钟插值，不轮询系统
 */
class MediaStore(private val context: Context) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val sessionManager: MediaSessionManager? =
        context.getSystemService(MediaSessionManager::class.java)
    private val listenerComponent = ComponentName(context, DuoNotificationListener::class.java)
    private val titlePaint = TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 29f
        typeface = Typeface.create("serif", Typeface.BOLD)
    }
    private val artistPaint = TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 18f
        typeface = Typeface.create("monospace", Typeface.NORMAL)
    }

    /** 面板打开 / 媒体状态变化时回调（主线程）。 */
    var onChange: (() -> Unit)? = null

    var listening = false
        private set

    var hasSession = false
        private set
    var title = ""
        private set
    var artist = ""
        private set
    var timeText = ""
        private set
    var progress = 0f
        private set
    var playing = false
        private set
    var art: Bitmap? = null
        private set
    var tint = 0xFFFF8A5C.toInt()
        private set

    private var durationMs = 0L
    private var basePosMs = 0L
    private var baseTimeMs = 0L
    private var controller: MediaController? = null
    private var token: MediaSession.Token? = null
    private var lastRawArt: Bitmap? = null
    private var tickScheduled = false

    private val tick = object : Runnable {
        override fun run() {
            tickScheduled = false
            if (!listening || !hasSession || !playing) return
            updateDerived()
            onChange?.invoke()
            scheduleTick()
        }
    }

    private val sessionsListener =
        MediaSessionManager.OnActiveSessionsChangedListener { list ->
            mainHandler.post { if (listening) applySessions(list) }
        }

    private val callback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) {
            if (listening) updateFromController()
        }

        override fun onMetadataChanged(metadata: MediaMetadata?) {
            if (listening) updateFromController()
        }

        override fun onSessionDestroyed() {
            if (listening) refreshSessions()
        }
    }

    fun startListening() {
        if (listening) {
            refreshSessions()
            return
        }
        listening = true
        val sm = sessionManager
        if (sm == null) {
            hasSession = false
            onChange?.invoke()
            return
        }
        try {
            sm.addOnActiveSessionsChangedListener(sessionsListener, listenerComponent)
        } catch (_: Throwable) {
            // 未授予通知使用权（或系统拒绝）：按无会话处理
            listening = false
            hasSession = false
            onChange?.invoke()
            return
        }
        refreshSessions()
    }

    fun stopListening() {
        if (!listening && controller == null) return
        listening = false
        mainHandler.removeCallbacks(tick)
        tickScheduled = false
        mainHandler.removeCallbacksAndMessages(null)
        runCatching { sessionManager?.removeOnActiveSessionsChangedListener(sessionsListener) }
        releaseController()
        if (hasSession) {
            hasSession = false
        }
    }

    private fun releaseController() {
        controller?.let { c ->
            runCatching { c.unregisterCallback(callback) }
        }
        controller = null
        token = null
    }

    private fun refreshSessions() {
        if (!listening) return
        val sm = sessionManager ?: return
        val list = try {
            sm.getActiveSessions(listenerComponent)
        } catch (_: Throwable) {
            releaseController()
            clearSession()
            notifyChange()
            return
        }
        applySessions(list)
    }

    private fun applySessions(list: List<MediaController>?) {
        // 优先：正在播放的会话 → 有标题/歌手元数据的会话 → 第一个会话
        val preferred = list?.firstOrNull {
            it.playbackState?.state == PlaybackState.STATE_PLAYING
        } ?: list?.firstOrNull { hasMetadata(it) } ?: list?.firstOrNull()
        if (preferred == null) {
            releaseController()
            clearSession()
            notifyChange()
            return
        }
        if (preferred.sessionToken == token && controller != null) {
            updateFromController()
            return
        }
        releaseController()
        token = preferred.sessionToken
        controller = preferred
        runCatching { preferred.registerCallback(callback, mainHandler) }
        updateFromController()
    }

    private fun hasMetadata(c: MediaController): Boolean = try {
        val md = c.metadata
        val desc = md?.description
        val t = desc?.title?.toString()?.isNotBlank() == true ||
            md?.getString(MediaMetadata.METADATA_KEY_TITLE)?.isNotBlank() == true
        val a = desc?.subtitle?.toString()?.isNotBlank() == true ||
            md?.getString(MediaMetadata.METADATA_KEY_ARTIST)?.isNotBlank() == true
        t || a
    } catch (_: Throwable) {
        false
    }

    private fun clearSession() {
        hasSession = false
        title = ""
        artist = ""
        timeText = ""
        progress = 0f
        playing = false
        durationMs = 0L
        basePosMs = 0L
        art = null
        lastRawArt = null
    }

    private fun notifyChange() {
        val cb = onChange ?: return
        if (Looper.myLooper() == Looper.getMainLooper()) cb() else mainHandler.post { cb() }
    }

    private fun updateFromController() {
        if (!listening) return
        val c = controller ?: return
        val md = runCatching { c.metadata }.getOrNull()
        val desc = runCatching { md?.description }.getOrNull()
        var t = desc?.title?.toString()?.trim().orEmpty()
        if (t.isEmpty()) t = runCatching { md?.getString(MediaMetadata.METADATA_KEY_TITLE) }.getOrNull().orEmpty()
        var a = desc?.subtitle?.toString()?.trim().orEmpty()
        if (a.isEmpty()) a = runCatching { md?.getString(MediaMetadata.METADATA_KEY_ARTIST) }.getOrNull().orEmpty()
        if (a.isEmpty()) a = runCatching { md?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST) }.getOrNull().orEmpty()
        if (t.isEmpty() && a.isEmpty()) {
            // 会话存在但没有标题：按无会话隐藏，避免空白卡片
            releaseController()
            clearSession()
            notifyChange()
            return
        }
        hasSession = true
        val rawTitle = t.ifEmpty { a }
        title = ellipsize(rawTitle, titlePaint, 380f)
        artist = ellipsize(a, artistPaint, 230f)
        durationMs = runCatching { md?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L }.getOrDefault(0L)
            .coerceAtLeast(0L)
        val ps = runCatching { c.playbackState }.getOrNull()
        playing = ps?.state == PlaybackState.STATE_PLAYING
        basePosMs = (ps?.position ?: 0L).coerceAtLeast(0L)
        baseTimeMs = SystemClock.elapsedRealtime()

        val raw = runCatching { md?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) }.getOrNull()
            ?: runCatching { md?.getBitmap(MediaMetadata.METADATA_KEY_ART) }.getOrNull()
        if (raw == null) {
            art = null
            lastRawArt = null
        } else if (raw !== lastRawArt) {
            lastRawArt = raw
            art = runCatching { Bitmap.createScaledBitmap(raw, 144, 144, true) }.getOrNull()
        }
        tint = PALETTE[Math.floorMod((rawTitle + c.packageName).hashCode(), PALETTE.size)]
        updateDerived()
        scheduleTick()
        notifyChange()
    }

    private fun updateDerived() {
        val pos = if (playing) {
            basePosMs + (SystemClock.elapsedRealtime() - baseTimeMs).coerceAtLeast(0L)
        } else {
            basePosMs
        }
        val dur = durationMs
        val clamped = if (dur > 0) pos.coerceIn(0L, dur) else pos.coerceAtLeast(0L)
        progress = if (dur > 0) (clamped.toFloat() / dur).coerceIn(0f, 1f) else 0f
        timeText = "${fmt(clamped)} / ${fmt(dur)}"
    }

    private fun currentPosMs(): Long {
        val pos = if (playing) basePosMs + (SystemClock.elapsedRealtime() - baseTimeMs) else basePosMs
        return if (durationMs > 0) pos.coerceIn(0L, durationMs) else pos.coerceAtLeast(0L)
    }

    private fun scheduleTick() {
        mainHandler.removeCallbacks(tick)
        tickScheduled = false
        if (!listening || !hasSession || !playing) return
        tickScheduled = true
        mainHandler.postDelayed(tick, 1000L)
    }

    private fun ellipsize(s: String, p: TextPaint, maxWidth: Float): String {
        if (s.isEmpty()) return ""
        return if (p.measureText(s) <= maxWidth) s
        else TextUtils.ellipsize(s, p, maxWidth, TextUtils.TruncateAt.END).toString()
    }

    private fun fmt(ms: Long): String {
        val sec = (ms / 1000L).coerceAtLeast(0L)
        return String.format(Locale.US, "%d:%02d", sec / 60L, sec % 60L)
    }

    /* ======================= 控制 ======================= */

    fun togglePlay() {
        val c = controller ?: return
        if (!hasSession) return
        val pos = currentPosMs()
        basePosMs = pos
        baseTimeMs = SystemClock.elapsedRealtime()
        playing = !playing
        runCatching {
            if (playing) c.transportControls.play() else c.transportControls.pause()
        }
        updateDerived()
        scheduleTick()
        notifyChange()
    }

    fun skipPrevious() {
        val c = controller ?: return
        runCatching { c.transportControls.skipToPrevious() }
        basePosMs = 0L
        baseTimeMs = SystemClock.elapsedRealtime()
        updateDerived()
        notifyChange()
        mainHandler.postDelayed({ if (listening) updateFromController() }, 320L)
    }

    fun skipNext() {
        val c = controller ?: return
        runCatching { c.transportControls.skipToNext() }
        basePosMs = 0L
        baseTimeMs = SystemClock.elapsedRealtime()
        updateDerived()
        notifyChange()
        mainHandler.postDelayed({ if (listening) updateFromController() }, 320L)
    }

    fun seekToRatio(ratio: Float) {
        val c = controller ?: return
        if (!hasSession || durationMs <= 0L) return
        val r = ratio.coerceIn(0f, 1f)
        val pos = (r * durationMs).toLong()
        runCatching { c.transportControls.seekTo(pos) }
        basePosMs = pos
        baseTimeMs = SystemClock.elapsedRealtime()
        updateDerived()
        notifyChange()
    }

    fun release() {
        stopListening()
        art = null
        lastRawArt = null
    }

    private companion object {
        val PALETTE = intArrayOf(
            0xFFFF8A5C.toInt(), 0xFF5B8DEF.toInt(), 0xFF3CCB7F.toInt(), 0xFFF06AA8.toInt(),
            0xFFF2C94C.toInt(), 0xFF8C6BFF.toInt(), 0xFF5BB7D6.toInt(), 0xFF9AA3B2.toInt(),
        )
    }
}
