package com.sour.duoglide.core.system

import android.app.ActivityManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.provider.Settings
import com.sour.duoglide.core.prefs.Prefs
import com.sour.duoglide.core.shell.Shell
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

/**
 * 控制栏状态读取与系统控制执行（主线程调用）。
 *
 * - 状态读取全部为本地 API / Settings / Prefs 读取（无 Shizuku、无轮询）
 * - 写入通过 Shizuku（Shell 单线程执行器），完成后回读真实状态；失败给出 toast
 * - 时钟仅在面板打开期间以一次性 postDelayed 对齐到下一分钟（面板关闭即取消，静止 0 唤醒）
 */
class SystemController(
    private val context: Context,
    private val displayId: Int,
    private val sfDisplayId: String,
    private val state: SystemState,
    private val onChanged: () -> Unit,
    private val onToast: (String) -> Unit,
    private val onOpenSettings: () -> Unit,
    private val onRefreshBgCount: () -> Unit = {},
) {
    private val handler = Handler(Looper.getMainLooper())
    private val resolver = context.contentResolver
    private val audioManager: AudioManager? = context.getSystemService(AudioManager::class.java)
    private val activityManager: ActivityManager? = context.getSystemService(ActivityManager::class.java)

    /** 双屏拼接专用单线程：Bitmap 解码 / 拼接 / 落盘，既不占主线程也不占 Shell 线程。 */
    private val shotExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "duoglide-shot").apply { isDaemon = true }
    }

    private var clockRunning = false

    /** 上次非零媒体音量 index（用于静音后恢复）。 */
    private var savedVolumeIndex = 0
    private val clockTick = object : Runnable {
        override fun run() {
            if (!clockRunning) return
            refreshClock()
            state.updateLabels()
            onChanged()
            handler.postDelayed(this, delayToNextMinute())
        }
    }

    /* ======================= 刷新 ======================= */

    fun refresh() {
        state.wifiOn = intSetting(VendorKeys.WIFI_ON, 0) != 0
        state.btOn = intSetting(VendorKeys.BLUETOOTH_ON, 0) != 0
        state.dndOn = intSetting(VendorKeys.ZEN_MODE, 0) != 0
        state.airplaneOn = intSetting(VendorKeys.AIRPLANE_MODE_ON, 0) != 0
        state.autoRotate = Settings.System.getInt(resolver, VendorKeys.ACCELEROMETER_ROTATION, 1) != 0
        // 开关关闭时清掉上一次的连接详情，避免磁贴副标题残留旧网络名 / 旧设备数
        if (!state.wifiOn) clearWifiDetails()
        if (!state.btOn) clearBluetoothDetails()

        audioManager?.let { am ->
            val idx = am.getStreamVolume(AudioManager.STREAM_MUSIC)
            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            state.volume = if (max > 0) (idx * 100f / max).roundToInt().coerceIn(0, 100) else 0
            state.muted = am.isStreamMute(AudioManager.STREAM_MUSIC) || idx == 0
        }

        state.brightness = Settings.System
            .getInt(resolver, VendorKeys.DUAL_SCREEN_BRIGHTNESS_LEVEL, state.brightness)
            .coerceIn(0, 100)
        state.brightnessUpper = Prefs.getInt(context, Prefs.KEY_BRIGHTNESS_UPPER, state.brightness).coerceIn(0, 100)
        state.brightnessLower = Prefs.getInt(context, Prefs.KEY_BRIGHTNESS_LOWER, state.brightness).coerceIn(0, 100)
        state.screenMode = Settings.System
            .getInt(resolver, VendorKeys.DUAL_SCREEN_DISPLAY_MODE, 0).coerceIn(0, 2)
        state.volumeLower = try {
            (Settings.System.getInt(resolver, "secondary_screen_volume_level", 7).coerceIn(0, 15) * 100f / 15f)
                .roundToInt().coerceIn(0, 100)
        } catch (_: Throwable) {
            0
        }

        state.tempUpper = Prefs.getInt(context, Prefs.KEY_TEMP_UPPER, 6500).coerceIn(5000, 7500)
        state.tempLower = Prefs.getInt(context, Prefs.KEY_TEMP_LOWER, 6900).coerceIn(5000, 7500)
        state.satUpper = Prefs.getInt(context, Prefs.KEY_SAT_UPPER, 100).coerceIn(0, 100)
        state.satLower = Prefs.getInt(context, Prefs.KEY_SAT_LOWER, 96).coerceIn(0, 100)
        state.audioRoute = Prefs.getInt(context, Prefs.KEY_AUDIO_ROUTE, 0).coerceIn(0, 2)
        state.recordTarget = Prefs.getInt(context, Prefs.KEY_RECORD_TARGET, 0).coerceIn(0, 2)
        state.recordFps = if (Prefs.getInt(context, Prefs.KEY_RECORD_FPS, 60) == 30) 30 else 60
        state.recordInternal = Prefs.getBool(context, Prefs.KEY_RECORD_INTERNAL, true)
        state.recordMic = Prefs.getBool(context, Prefs.KEY_RECORD_MIC, false)

        state.perfMode = VendorKeys.normalizePerf(
            Settings.System.getInt(resolver, VendorKeys.PERFORMANCE_MODE, 0)
        )
        state.fanMode = VendorKeys.normalizeFan(
            Settings.System.getInt(resolver, VendorKeys.FAN_MODE, VendorKeys.FAN_SMART)
        )
        val minRate = Settings.System.getString(resolver, VendorKeys.MIN_REFRESH_RATE)?.toFloatOrNull() ?: 120f
        state.refreshHz = VendorKeys.refreshHzFromRate(minRate)
        state.focusLock = VendorKeys.focusFromSettings(
            Settings.System.getInt(resolver, VendorKeys.SCREEN_FOCUS_LOCK, 0),
            Settings.System.getInt(resolver, VendorKeys.ENABLE_SYSTEM_KEY_FOCUS_LOCK, 0),
        )

        activityManager?.let { am ->
            val mi = ActivityManager.MemoryInfo()
            am.getMemoryInfo(mi)
            state.availMemMb = mi.availMem / (1024L * 1024L)
            state.totalMemMb = mi.totalMem / (1024L * 1024L)
        }

        runCatching {
            val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            if (battery != null) {
                val level = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = battery.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
                if (level >= 0 && scale > 0) state.batteryLevel = (level * 100 / scale).coerceIn(0, 100)
                val status = battery.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                state.batteryCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                    status == BatteryManager.BATTERY_STATUS_FULL
            }
        }

        refreshClock()
        state.updateLabels()
    }

    fun refreshClock() {
        val cal = Calendar.getInstance()
        val h = cal.get(Calendar.HOUR_OF_DAY)
        val m = cal.get(Calendar.MINUTE)
        state.timeText = buildString {
            if (h < 10) append('0')
            append(h)
            append(':')
            if (m < 10) append('0')
            append(m)
        }
        val dow = DOW[cal.get(Calendar.DAY_OF_WEEK) - 1]
        state.dateText = "${cal.get(Calendar.MONTH) + 1}月${cal.get(Calendar.DAY_OF_MONTH)}日 $dow"
    }

    private fun delayToNextMinute(): Long = 60_000L - (System.currentTimeMillis() % 60_000L) + 30L

    fun onPanelOpening() {
        refresh()
        startClock()
    }

    fun startClock() {
        if (clockRunning) return
        clockRunning = true
        handler.removeCallbacks(clockTick)
        handler.postDelayed(clockTick, delayToNextMinute())
    }

    fun stopClock() {
        clockRunning = false
        handler.removeCallbacks(clockTick)
    }

    fun release() {
        stopClock()
        handler.removeCallbacksAndMessages(null)
        shotExecutor.shutdown()
    }

    /* ======================= 快捷磁贴 ======================= */

    fun toggleWifi() {
        val cmd = if (state.wifiOn) "cmd wifi set-wifi-enabled disabled" else "cmd wifi set-wifi-enabled enabled"
        shellAction("Wi-Fi", cmd, readbackDelayMs = 800L) {
            "Wi-Fi · " + if (state.wifiOn) "已开启" else "已关闭"
        }
    }

    fun toggleBluetooth() {
        val cmd = if (state.btOn) "cmd bluetooth_manager disable" else "cmd bluetooth_manager enable"
        shellAction("蓝牙", cmd, readbackDelayMs = 900L) {
            "蓝牙 · " + if (state.btOn) "已开启" else "已关闭"
        }
    }

    fun toggleDnd() {
        val cmd = if (state.dndOn) "cmd notification set_dnd off" else "cmd notification set_dnd on"
        shellAction("勿扰", cmd, readbackDelayMs = 450L) {
            "勿扰 · " + if (state.dndOn) "已开启" else "已关闭"
        }
    }

    fun toggleAirplane() {
        val cmd = if (state.airplaneOn) {
            "cmd connectivity airplane-mode disable"
        } else {
            "cmd connectivity airplane-mode enable"
        }
        shellAction("飞行模式", cmd, readbackDelayMs = 900L) {
            "飞行模式 · " + if (state.airplaneOn) "已开启" else "已关闭"
        }
    }

    fun toggleRotate() {
        val target = if (state.autoRotate) 0 else 1
        shellAction("自动旋转", "settings put system ${VendorKeys.ACCELEROMETER_ROTATION} $target") {
            "自动旋转 · " + if (state.autoRotate) "已开启" else "已锁定"
        }
    }

    fun toggleMute() {
        val am = audioManager ?: return
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val idx = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        if (!state.muted && idx > 0) {
            savedVolumeIndex = idx
            runCatching { am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, 0) }
        } else {
            runCatching { am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0) }
            if (am.getStreamVolume(AudioManager.STREAM_MUSIC) == 0 && max > 0) {
                val restore = savedVolumeIndex.takeIf { it in 1..max } ?: (max / 2).coerceAtLeast(1)
                runCatching { am.setStreamVolume(AudioManager.STREAM_MUSIC, restore, 0) }
            }
        }
        refresh()
        onChanged()
        onToast("静音 · " + if (state.muted) "已静音" else "响铃")
    }

    /* ======================= 更多磁贴 ======================= */

    fun cyclePerformance() {
        val next = VendorKeys.nextPerf(state.perfMode)
        shellAction("性能模式", "settings put system ${VendorKeys.PERFORMANCE_MODE} $next") {
            "性能模式 · ${VendorKeys.perfLabel(state.perfMode)}"
        }
    }

    fun cycleFan() {
        val next = VendorKeys.nextFan(state.fanMode)
        shellAction("风扇", "settings put system ${VendorKeys.FAN_MODE} $next") {
            "风扇 · ${VendorKeys.fanLabel(state.fanMode)}"
        }
    }

    fun toggleRefresh() {
        val next = VendorKeys.nextRefresh(state.refreshHz)
        setRefreshHz(next)
    }

    fun cycleFocusLock() {
        val next = VendorKeys.nextFocus(state.focusLock)
        setFocusLock(next)
    }

    /** 全部控制 → 性能：直接选择具体档位。 */
    fun setPerformanceMode(mode: Int) {
        val v = VendorKeys.normalizePerf(mode)
        state.perfMode = v
        state.updateLabels()
        onChanged()
        shellAction("性能模式", "settings put system ${VendorKeys.PERFORMANCE_MODE} $v") {
            "性能模式 · ${VendorKeys.perfLabel(state.perfMode)}"
        }
    }

    fun setFanMode(mode: Int) {
        val v = VendorKeys.normalizeFan(mode)
        state.fanMode = v
        state.updateLabels()
        onChanged()
        shellAction("风扇", "settings put system ${VendorKeys.FAN_MODE} $v") {
            "风扇 · ${VendorKeys.fanLabel(state.fanMode)}"
        }
    }

    fun setRefreshHz(hz: Int) {
        val target = if (hz >= 90) 120 else 60
        state.refreshHz = target
        state.updateLabels()
        onChanged()
        shellAction(
            "刷新率",
            "settings put system ${VendorKeys.MIN_REFRESH_RATE} $target; " +
                "settings put system ${VendorKeys.PEAK_REFRESH_RATE} $target",
            readbackDelayMs = 150L,
        ) {
            "刷新率 · ${VendorKeys.refreshLabel(state.refreshHz)}"
        }
    }

    fun setFocusLock(mode: Int) {
        val modeN = VendorKeys.normalizeFocus(mode)
        state.focusLock = modeN
        state.updateLabels()
        onChanged()
        val (lock, enable) = VendorKeys.focusSettings(modeN)
        shellAction(
            "焦点锁",
            "settings put system ${VendorKeys.SCREEN_FOCUS_LOCK} $lock; " +
                "settings put system ${VendorKeys.ENABLE_SYSTEM_KEY_FOCUS_LOCK} $enable",
            readbackDelayMs = 120L,
        ) {
            "焦点锁 · ${VendorKeys.focusLabel(state.focusLock)}"
        }
    }

    fun cleanMemory() {
        val beforeKb = readAvailMemKb()
        Shell.exec("am kill-all; pm trim-caches 999999G") { r ->
            val afterKb = readAvailMemKb()
            refresh()
            onChanged()
            if (!r.ok) {
                onToast("清理内存失败")
            } else {
                val freed = (afterKb - beforeKb).coerceAtLeast(0L)
                onToast("${VendorKeys.formatFreedMemory(freed)} · ${VendorKeys.formatAvailMemory(state.availMemMb)}")
                onRefreshBgCount()
            }
        }
    }

    /** 全部控制 → 屏幕：双屏模式 0 同显 / 1 仅上屏 / 2 仅下屏。 */
    fun setScreenMode(mode: Int) {
        val v = mode.coerceIn(0, 2)
        state.screenMode = v
        state.updateLabels()
        onChanged()
        shellAction(
            "双屏模式",
            "settings put system ${VendorKeys.DUAL_SCREEN_DISPLAY_MODE} $v",
            readbackDelayMs = 250L,
        ) {
            "双屏模式 · ${SCREEN_MODE_LABELS[state.screenMode]}"
        }
    }

    /** 全部控制 → 显示：恢复默认（上屏 6500K / 下屏 6900K / 上屏饱和度 100% / 下屏饱和度 96%）。 */
    fun resetDisplayDefaults() {
        state.tempUpper = 6500
        state.tempLower = 6900
        state.satUpper = 100
        state.satLower = 96
        Prefs.setInt(context, Prefs.KEY_TEMP_UPPER, 6500)
        Prefs.setInt(context, Prefs.KEY_TEMP_LOWER, 6900)
        Prefs.setInt(context, Prefs.KEY_SAT_UPPER, 100)
        Prefs.setInt(context, Prefs.KEY_SAT_LOWER, 96)
        state.updateLabels()
        onChanged()
        // 系统仅开放全局饱和度：恢复默认时把全局饱和度还原为 100（停用近似）
        Shell.exec("cmd color_display set-saturation 100")
        onToast("显示设置已恢复默认")
    }

    fun setAudioRoute(route: Int) {
        val r = route.coerceIn(0, 2)
        state.audioRoute = r
        Prefs.setInt(context, Prefs.KEY_AUDIO_ROUTE, r)
        state.updateLabels()
        onChanged()
        val note = applyAudioRoute(r)
        onToast(note ?: "音频路由 · ${SystemState.audioRouteLabel(r)}")
    }

    /** 应用音频路由（尽力而为：AudioManager 通信设备）；返回需要提示的说明或 null。 */
    private fun applyAudioRoute(route: Int): String? {
        val am = audioManager ?: return null
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
        return runCatching {
            if (route == 0) {
                am.clearCommunicationDevice()
                null
            } else {
                val devices = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                val target = if (route == 1) {
                    devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                } else {
                    devices.firstOrNull {
                        it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
                    }
                }
                if (target != null) {
                    am.setCommunicationDevice(target)
                    null
                } else if (route == 2) {
                    "未连接蓝牙耳机 · 已保存蓝牙优先"
                } else {
                    null
                }
            }
        }.getOrNull()
    }

    /* ======================= 录屏设置（持久化，M6 接入实际录制） ======================= */

    fun setRecordTarget(target: Int) {
        state.recordTarget = target.coerceIn(0, 2)
        Prefs.setInt(context, Prefs.KEY_RECORD_TARGET, state.recordTarget)
        state.updateLabels()
        onChanged()
    }

    fun setRecordFps(fps: Int) {
        state.recordFps = if (fps == 30) 30 else 60
        Prefs.setInt(context, Prefs.KEY_RECORD_FPS, state.recordFps)
        state.updateLabels()
        onChanged()
    }

    fun setRecordInternal(on: Boolean) {
        state.recordInternal = on
        Prefs.setBool(context, Prefs.KEY_RECORD_INTERNAL, on)
        state.updateLabels()
        onChanged()
    }

    fun setRecordMic(on: Boolean) {
        state.recordMic = on
        Prefs.setBool(context, Prefs.KEY_RECORD_MIC, on)
        state.updateLabels()
        onChanged()
    }

    fun startRecordingPlaceholder() {
        onToast("录屏将在 M6 接入")
    }

    fun updateBgTaskCount(count: Int) {
        state.bgTaskCount = count.coerceAtLeast(0)
        state.updateLabels()
        onChanged()
    }

    /* ======================= 截屏（上屏 / 下屏 / 双屏拼接） ======================= */

    /**
     * 由控制器在面板收起并隐藏手势把手后调用，避免截到控制栏自身。
     * 默认截下屏并遵循 [SystemState.shotCopyClipboard]。
     */
    fun takeScreenshot(onDone: (() -> Unit)? = null) {
        takeScreenshot(SHOT_LOWER, state.shotCopyClipboard, onDone)
    }

    /**
     * 截屏：[target] 为 [SHOT_UPPER] / [SHOT_LOWER] / [SHOT_DUAL]。
     *
     * - 上屏：`screencap -p -d 0`（RP Duo 上屏 = display 0），失败回退默认屏；
     * - 下屏：依次尝试已知的下屏 display id（先沿用 [sfDisplayId]，再逻辑 display id，再 2），
     *   全部失败时回退默认屏并在提示里说明；
     * - 双屏：分别截临时 PNG → 后台线程 `BitmapFactory` 解码 → 居中 + 16px 黑色接缝垂直拼接 →
     *   经 MediaStore 落到 `/sdcard/Pictures/DuoGlide/`（应用无存储权限，只有 shell 能直接写该目录）。
     *
     * 落盘后经 [MediaScannerConnection] 刷新相册；[copyToClipboard] 为 true 时写入系统剪贴板
     * （Android 12+ 后台写剪贴板可能被系统静默拒绝，全部 runCatching 包裹，绝不因此崩溃）。
     */
    fun takeScreenshot(
        target: Int,
        copyToClipboard: Boolean = state.shotCopyClipboard,
        onDone: (() -> Unit)? = null,
    ) {
        if (!Shell.isAlive() || !Shell.hasPermission()) {
            onToast("需要 Shizuku 授权才能截屏")
            onDone?.invoke()
            return
        }
        val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        when (target) {
            SHOT_UPPER -> captureSingle(SHOT_UPPER, ts, copyToClipboard, onDone)
            SHOT_DUAL -> captureDual(ts, copyToClipboard, onDone)
            else -> captureSingle(SHOT_LOWER, ts, copyToClipboard, onDone)
        }
    }

    /** 截屏后是否写入系统剪贴板（内存态；下次截屏沿用）。 */
    fun setShotCopyClipboard(on: Boolean) {
        state.shotCopyClipboard = on
        state.updateLabels()
        onChanged()
    }

    private fun captureSingle(target: Int, ts: String, copy: Boolean, onDone: (() -> Unit)?) {
        if (target == SHOT_UPPER) {
            val path = "$SHOT_DIR/duoglide_upper_$ts.png"
            execScreencap(path, "0", SHOT_MARK_OK) { ok ->
                if (ok) {
                    finishSingleShot(path, copy, "已截屏 · 上屏", onDone)
                } else {
                    execScreencap(path, null, SHOT_MARK_OK) { fallbackOk ->
                        if (fallbackOk) finishSingleShot(path, copy, "已截屏 · 上屏", onDone) else failShot(onDone)
                    }
                }
            }
            return
        }
        val path = "$SHOT_DIR/duoglide_lower_$ts.png"
        captureLower(path) { result ->
            when (result) {
                ShotResult.OK -> finishSingleShot(path, copy, "已截屏 · 下屏", onDone)
                ShotResult.FALLBACK -> finishSingleShot(path, copy, "已截屏 · 下屏不可用，已存主屏", onDone)
                ShotResult.FAIL -> failShot(onDone)
            }
        }
    }

    /** 上屏 + 下屏各截一张临时 PNG；任一缺失时退化为单张，不缺时合成双屏长图。 */
    private fun captureDual(ts: String, copy: Boolean, onDone: (() -> Unit)?) {
        val upperTmp = "$SHOT_DIR/.dg_tmp_upper_$ts.png"
        val lowerTmp = "$SHOT_DIR/.dg_tmp_lower_$ts.png"
        execScreencap(upperTmp, "0", SHOT_MARK_OK) { upperOk ->
            captureLower(lowerTmp) { lower ->
                // 「下屏回退成默认屏」在双屏语义下就是重复画面，不能算成功
                val lowerOk = lower == ShotResult.OK
                when {
                    !upperOk && !lowerOk -> {
                        removeShots(upperTmp, lowerTmp)
                        failShot(onDone)
                    }
                    !lowerOk -> {
                        removeShots(lowerTmp)
                        val path = "$SHOT_DIR/duoglide_upper_$ts.png"
                        moveShot(upperTmp, path) { ok ->
                            if (ok) {
                                finishSingleShot(path, copy, "下屏不可用 · 已保存上屏", onDone)
                            } else {
                                failShot(onDone)
                            }
                        }
                    }
                    !upperOk -> {
                        removeShots(upperTmp)
                        val path = "$SHOT_DIR/duoglide_lower_$ts.png"
                        moveShot(lowerTmp, path) { ok ->
                            if (ok) {
                                finishSingleShot(path, copy, "上屏不可用 · 已保存下屏", onDone)
                            } else {
                                failShot(onDone)
                            }
                        }
                    }
                    else -> mergeDual(upperTmp, lowerTmp, ts, copy, onDone)
                }
            }
        }
    }

    /** 后台解码两张临时 PNG 并拼接，成功后经 MediaStore 落盘并清理临时文件。 */
    private fun mergeDual(upperTmp: String, lowerTmp: String, ts: String, copy: Boolean, onDone: (() -> Unit)?) {
        val name = "duoglide_dual_$ts.png"
        shotExecutor.execute {
            val merged = runCatching {
                val upperBytes = readShotBytes(upperTmp)
                val lowerBytes = readShotBytes(lowerTmp)
                val upper = upperBytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
                val lower = lowerBytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
                if (upper == null || lower == null) {
                    upper?.recycle()
                    lower?.recycle()
                    null
                } else {
                    val composed = composeDual(upper, lower)
                    upper.recycle()
                    lower.recycle()
                    composed
                }
            }.getOrNull()
            var uri: Uri? = null
            if (merged != null) {
                uri = saveComposite(merged, name)
                merged.recycle()
            }
            val savedUri = uri
            handler.post {
                removeShots(upperTmp, lowerTmp)
                if (savedUri == null) {
                    failShot(onDone)
                } else {
                    if (copy) copyShotToClipboard("$SHOT_DIR/$name", savedUri)
                    onToast("双屏长图 · 已保存到相册")
                    onDone?.invoke()
                }
            }
        }
    }

    /** 垂直拼接：宽度取两者较大值，各自水平居中，中间 16px 黑色接缝。 */
    private fun composeDual(upper: Bitmap, lower: Bitmap): Bitmap {
        val width = maxOf(upper.width, lower.width).coerceAtLeast(1)
        val height = (upper.height + SHOT_SEAM_PX + lower.height).coerceAtLeast(1)
        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.BLACK)
        canvas.drawBitmap(upper, (width - upper.width) / 2f, 0f, null)
        canvas.drawBitmap(lower, (width - lower.width) / 2f, (upper.height + SHOT_SEAM_PX).toFloat(), null)
        return out
    }

    /**
     * 单条 `screencap` 命令；[displayId] 为 null 时截默认屏。
     * 先删旧文件再判断 `[ -s ]`，避免旧图让「成功」判断失真。
     */
    private fun execScreencap(path: String, displayId: String?, mark: String, onResult: (Boolean) -> Unit) {
        val displayArg = if (displayId != null) "-d $displayId " else ""
        val cmd = "mkdir -p $SHOT_DIR; rm -f $path; " +
            "screencap -p $displayArg$path >/dev/null 2>&1; [ -s $path ] && echo $mark"
        Shell.exec(cmd) { r -> onResult(r.out.contains(mark)) }
    }

    /** 依次尝试下屏候选 display id，最后回退默认屏。 */
    private fun captureLower(path: String, onResult: (ShotResult) -> Unit) {
        val ids = lowerDisplayCandidates()
        fun tryAt(index: Int) {
            if (index < ids.size) {
                execScreencap(path, ids[index], SHOT_MARK_OK) { ok ->
                    if (ok) onResult(ShotResult.OK) else tryAt(index + 1)
                }
            } else {
                execScreencap(path, null, SHOT_MARK_FALLBACK) { ok ->
                    onResult(if (ok) ShotResult.FALLBACK else ShotResult.FAIL)
                }
            }
        }
        tryAt(0)
    }

    /** 下屏 screencap 候选：先沿用构造参数里的 [sfDisplayId]，再逻辑 display id，最后固定 2。 */
    private fun lowerDisplayCandidates(): List<String> =
        listOf(sfDisplayId, displayId.toString(), "2")
            .map { it.trim() }
            .filter { it.isNotEmpty() && it.all { c -> c.isDigit() } }
            .distinct()

    private fun moveShot(from: String, to: String, onResult: (Boolean) -> Unit) {
        Shell.exec("mkdir -p $SHOT_DIR; mv -f $from $to >/dev/null 2>&1; [ -s $to ] && echo $SHOT_MARK_OK") { r ->
            onResult(r.out.contains(SHOT_MARK_OK))
        }
    }

    private fun removeShots(vararg paths: String) {
        if (paths.isEmpty()) return
        Shell.exec("rm -f " + paths.joinToString(" "))
    }

    /** 相册入库 + 可选剪贴板 + 提示；扫描回调缺失时用超时兜底，保证 onDone 一定被调用。 */
    private fun finishSingleShot(path: String, copy: Boolean, toast: String, onDone: (() -> Unit)?) {
        val fired = AtomicBoolean(false)
        val finish: (Boolean, Uri?) -> Unit = { scanOk, uri ->
            if (fired.compareAndSet(false, true)) {
                if (scanOk && copy) copyShotToClipboard(path, uri)
                onToast(toast)
                onDone?.invoke()
            }
        }
        runCatching {
            MediaScannerConnection.scanFile(context, arrayOf(path), arrayOf("image/png")) { _, uri ->
                handler.post { finish(true, uri) }
            }
        }.onFailure { finish(false, null) }
        handler.postDelayed({ finish(false, null) }, SHOT_SCAN_TIMEOUT_MS)
    }

    private fun failShot(onDone: (() -> Unit)?) {
        onToast("截屏失败")
        onDone?.invoke()
    }

    /**
     * 剪贴板写入：优先放图片 Uri（相册条目），拿不到 Uri 时退化为文件路径文本。
     * Android 10+ 应用无焦点时系统可能静默拒绝，这里一律 runCatching，不影响已保存的截图。
     */
    private fun copyShotToClipboard(path: String, uri: Uri?) {
        runCatching {
            val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
            val clip = if (uri != null) {
                ClipData.newUri(resolver, "DuoGlide 截图", uri)
            } else {
                ClipData.newPlainText("DuoGlide 截图", path)
            }
            clipboard.setPrimaryClip(clip)
        }
    }

    /** 经 shell `cat` 读回临时 PNG（应用无存储权限读公共目录，但 shell 可以）。 */
    private fun readShotBytes(path: String): ByteArray? {
        val process = runCatching { Shell.openProcess("cat $path") }.getOrNull() ?: return null
        return try {
            val fd = process.inputStream ?: return null
            ParcelFileDescriptor.AutoCloseInputStream(fd).use { it.readBytes() }
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { process.destroy() }
        }
    }

    /** 把合成图写入相册（MediaStore 插入不需要存储权限；RELATIVE_PATH 即 Pictures/DuoGlide）。 */
    private fun saveComposite(bitmap: Bitmap, name: String): Uri? {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/DuoGlide")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = runCatching {
            resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        }.getOrNull() ?: return null
        val written = runCatching {
            val stream = resolver.openOutputStream(uri) ?: return@runCatching false
            stream.use { out ->
                val compressed = bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                out.flush()
                compressed
            }
        }.getOrDefault(false)
        if (!written) {
            runCatching { resolver.delete(uri, null, null) }
            return null
        }
        val publish = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
        runCatching { resolver.update(uri, publish, null, null) }
        return uri
    }

    fun placeholder(name: String, milestone: String) {
        onToast("$name · $milestone 接入")
    }

    fun openSettings() {
        onOpenSettings()
    }

    private enum class ShotResult { OK, FALLBACK, FAIL }

    /* ======================= 滑杆 ======================= */

    /** 主页面双屏亮度：拖动中实时生效。 */
    fun setBrightnessLive(percent: Int) = setBrightnessChannelLive(CHANNEL_DUAL, percent)

    fun commitBrightness(percent: Int) = commitBrightnessChannel(CHANNEL_DUAL, percent)

    /**
     * 亮度滑杆实时生效：channel 0 双屏 / 1 主屏 / 2 副屏。
     */
    fun setBrightnessChannelLive(channel: Int, percent: Int) {
        val v = percent.coerceIn(0, 100)
        val f = v / 100f
        when (channel) {
            CHANNEL_UPPER -> {
                state.brightnessUpper = v
                DisplayBrightness.set(0, f)
            }
            CHANNEL_LOWER -> {
                state.brightnessLower = v
                DisplayBrightness.set(2, f)
            }
            else -> {
                state.brightness = v
                state.brightnessUpper = v
                state.brightnessLower = v
                DisplayBrightness.set(0, f)
                DisplayBrightness.set(2, f)
            }
        }
        state.updateLabels()
    }

    /** 松手后持久化（同时回读校准）。 */
    fun commitBrightnessChannel(channel: Int, percent: Int) {
        val v = percent.coerceIn(0, 100)
        when (channel) {
            CHANNEL_UPPER -> {
                Prefs.setInt(context, Prefs.KEY_BRIGHTNESS_UPPER, v)
                val screenVal = VendorKeys.brightnessToScreenSetting(v)
                Shell.exec("settings put system ${VendorKeys.SCREEN_BRIGHTNESS} $screenVal") {
                    refresh()
                    onChanged()
                }
            }
            CHANNEL_LOWER -> {
                Prefs.setInt(context, Prefs.KEY_BRIGHTNESS_LOWER, v)
                refresh()
                onChanged()
            }
            else -> {
                Prefs.setInt(context, Prefs.KEY_BRIGHTNESS_UPPER, v)
                Prefs.setInt(context, Prefs.KEY_BRIGHTNESS_LOWER, v)
                val screenVal = VendorKeys.brightnessToScreenSetting(v)
                Shell.exec(
                    "settings put system ${VendorKeys.DUAL_SCREEN_BRIGHTNESS_LEVEL} $v; " +
                        "settings put system ${VendorKeys.SCREEN_BRIGHTNESS} $screenVal"
                ) {
                    refresh()
                    onChanged()
                }
            }
        }
    }

    fun setVolumeLive(percent: Int) = setVolumeChannelLive(VOL_MAIN, percent)

    /** 音量滑杆实时：channel 0 主屏音量 / 1 副屏音量 / 2 媒体音量（主屏与媒体共用 STREAM_MUSIC）。 */
    fun setVolumeChannelLive(channel: Int, percent: Int) {
        val v = percent.coerceIn(0, 100)
        if (channel == VOL_LOWER) {
            state.volumeLower = v
            state.updateLabels()
            return
        }
        val am = audioManager ?: return
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val target = (v * max / 100f).roundToInt().coerceIn(0, max)
        runCatching { am.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0) }
        state.volume = if (max > 0) (target * 100f / max).roundToInt().coerceIn(0, 100) else 0
        if (target > 0) savedVolumeIndex = target
        state.muted = runCatching { am.isStreamMute(AudioManager.STREAM_MUSIC) }.getOrDefault(false) || target == 0
        state.updateLabels()
    }

    /**
     * 副屏音量持久化：写 secondary_screen_volume_level（0..15）+ sys.audio.uids（下屏任务 UID 列表）
     * 后触发一次 setStreamVolume 让框架按 UID 重新应用缩放。
     */
    fun commitSecondaryVolume(percent: Int, uidsCsv: String) {
        val v = percent.coerceIn(0, 100)
        val level = (v * 15f / 100f).roundToInt().coerceIn(0, 15)
        Shell.exec(
            "settings put system secondary_screen_volume_level $level; " +
                "setprop sys.audio.uids \"$uidsCsv\""
        ) {
            audioManager?.let { am ->
                runCatching {
                    val idx = am.getStreamVolume(AudioManager.STREAM_MUSIC)
                    am.setStreamVolume(AudioManager.STREAM_MUSIC, idx, 0)
                }
            }
            refresh()
            onChanged()
        }
    }

    /** 色温 / 饱和度本地校准值（拖动中更新并持久化）。 */
    fun setCalibration(tempUpper: Int, tempLower: Int, satUpper: Int, satLower: Int) {
        state.tempUpper = tempUpper.coerceIn(5000, 7500)
        state.tempLower = tempLower.coerceIn(5000, 7500)
        state.satUpper = satUpper.coerceIn(0, 100)
        state.satLower = satLower.coerceIn(0, 100)
        Prefs.setInt(context, Prefs.KEY_TEMP_UPPER, state.tempUpper)
        Prefs.setInt(context, Prefs.KEY_TEMP_LOWER, state.tempLower)
        Prefs.setInt(context, Prefs.KEY_SAT_UPPER, state.satUpper)
        Prefs.setInt(context, Prefs.KEY_SAT_LOWER, state.satLower)
        state.updateLabels()
    }

    /**
     * 应用饱和度校准：系统仅提供全局饱和度（cmd color_display set-saturation 0..100），
     * 以「上屏 / 下屏饱和度平均值」作为近似值全局生效（色温写入需系统级支持，M7 再评估）。
     */
    fun applySaturationCalibration() {
        val avg = ((state.satUpper + state.satLower) / 2f).roundToInt().coerceIn(0, 100)
        Shell.exec("cmd color_display set-saturation $avg") { }
    }

    /* ======================= Wi-Fi 展开面板 ======================= */

    /** 开关 Wi-Fi（`cmd wifi set-wifi-enabled enabled|disabled`），开启后自动拉取连接详情。 */
    fun setWifiEnabled(enabled: Boolean, onDone: (() -> Unit)? = null) {
        val cmd = "cmd wifi set-wifi-enabled " + if (enabled) "enabled" else "disabled"
        Shell.exec(cmd) { r ->
            if (!r.ok) {
                refresh()
                onChanged()
                onToast("Wi-Fi · 操作失败")
                onDone?.invoke()
                return@exec
            }
            state.wifiOn = enabled
            state.updateLabels()
            onChanged()
            onToast("Wi-Fi · " + (if (enabled) "已开启" else "已关闭"))
            if (enabled) {
                // 网卡上电 + 自动选网需要时间，稍后再读，否则拿到的是半初始化状态
                handler.postDelayed({
                    refreshWifiDetails(triggerScan = false, onDone = onDone)
                }, WIFI_SETTLE_MS)
            } else {
                clearWifiDetails()
                onDone?.invoke()
            }
        }
    }

    /**
     * 读取 Wi-Fi 详情：单条 shell 命令里先 `cmd wifi status`，再（可选）`start-scan` +
     * `cmd wifi list-scan-results`，用固定标记切分两段输出后交给 [ConnectivityParsers]。
     *
     * 命令合并成一条是为了遵守「单次刷新 ≤ 2 条命令」预算；[triggerScan] 需要额外等 2s 让扫描出结果。
     * 无 Shizuku 时不发起任何命令，仅按 Settings 开关降级。
     */
    fun refreshWifiDetails(triggerScan: Boolean = false, onDone: (() -> Unit)? = null) {
        if (!Shell.isAlive() || !Shell.hasPermission()) {
            state.wifiOn = intSetting(VendorKeys.WIFI_ON, 0) != 0
            state.wifiScanning = false
            if (!state.wifiOn) clearWifiDetails()
            state.updateLabels()
            onChanged()
            onDone?.invoke()
            return
        }
        state.wifiScanning = true
        onChanged()
        val cmd = buildString {
            if (triggerScan) append("cmd wifi start-scan >/dev/null 2>&1; sleep 2; ")
            append("cmd wifi status 2>&1; echo $WIFI_SCAN_MARK; cmd wifi list-scan-results 2>&1")
        }
        Shell.exec(cmd) { r ->
            val out = r.out
            val markAt = out.indexOf(WIFI_SCAN_MARK)
            val statusOut = if (markAt >= 0) out.substring(0, markAt) else out
            val scanOut = if (markAt >= 0) out.substring(markAt + WIFI_SCAN_MARK.length) else ""
            val summary = ConnectivityParsers.parseWifiStatus(statusOut)
            state.wifiOn = summary.enabled
            state.wifiScanning = false
            if (summary.connected) {
                state.wifiSsid = summary.ssid
                state.wifiBandText = ConnectivityParsers.bandLabelOf(summary.freqMhz)
                state.wifiRssi = summary.rssi
                state.wifiLinkSpeedMbps = summary.linkSpeedMbps
            } else {
                state.wifiSsid = ""
                state.wifiBandText = ""
                state.wifiRssi = -100
                state.wifiLinkSpeedMbps = 0
            }
            state.wifiNetworks = if (summary.enabled) {
                ConnectivityParsers.parseWifiScanResults(scanOut, state.wifiSsid)
            } else {
                emptyList()
            }
            state.updateLabels()
            onChanged()
            onDone?.invoke()
        }
    }

    /**
     * 连接已保存 / 开放网络。
     *
     * shell 无法代填 Wi-Fi 密码（`cmd wifi connect-network` 的 passphrase 需要明文），因此：
     * 开放网络直接 `cmd wifi connect-network "<ssid>" open`；加密网络 / 命令失败 / 无 Shizuku
     * 一律给出提示并拉起系统 Wi-Fi 设置页，由系统面板输入密码。
     */
    fun connectSavedWifi(ssid: String, onDone: (() -> Unit)? = null) {
        val safe = ConnectivityParsers.sanitizeSsid(ssid)
        if (safe == null) {
            onToast("网络名不可用 · 请到系统设置连接")
            openSystemWifiSettings()
            onDone?.invoke()
            return
        }
        val known = state.wifiNetworks.firstOrNull { it.ssid.equals(safe, ignoreCase = true) }
        if (known != null && known.secured) {
            onToast("「$safe」需要密码 · 已打开系统 Wi-Fi")
            openSystemWifiSettings()
            onDone?.invoke()
            return
        }
        if (!Shell.isAlive() || !Shell.hasPermission()) {
            onToast("需要 Shizuku 授权 · 已打开系统 Wi-Fi")
            openSystemWifiSettings()
            onDone?.invoke()
            return
        }
        Shell.exec("cmd wifi connect-network \"$safe\" open 2>&1") { r ->
            val failed = !r.ok ||
                r.out.contains("Error", true) ||
                r.out.contains("Unknown command", true) ||
                r.out.contains("Usage", true)
            if (failed) {
                onToast("「$safe」连接失败 · 已打开系统 Wi-Fi")
                openSystemWifiSettings()
            } else {
                onToast("正在连接 · $safe")
            }
            handler.postDelayed({
                refreshWifiDetails(triggerScan = false, onDone = onDone)
            }, if (failed) 0L else WIFI_SETTLE_MS)
        }
    }

    /**
     * 断开当前 Wi-Fi。AOSP 没有稳定的 `cmd wifi disconnect` 子命令，
     * 因此先尝试执行，命令不存在或失败时提示并打开系统 Wi-Fi 设置页由用户断开。
     */
    fun disconnectWifi(onDone: (() -> Unit)? = null) {
        if (!Shell.isAlive() || !Shell.hasPermission()) {
            onToast("需要 Shizuku 授权 · 已打开系统 Wi-Fi")
            openSystemWifiSettings()
            onDone?.invoke()
            return
        }
        Shell.exec("cmd wifi disconnect 2>&1") { r ->
            val failed = !r.ok ||
                r.out.contains("Unknown command", true) ||
                r.out.contains("Usage", true) ||
                r.out.contains("Error", true)
            if (failed) {
                onToast("请在系统设置中断开当前 Wi-Fi")
                openSystemWifiSettings()
                refreshWifiDetails(triggerScan = false, onDone = onDone)
            } else {
                onToast("Wi-Fi 已断开")
                handler.postDelayed({
                    refreshWifiDetails(triggerScan = false, onDone = onDone)
                }, WIFI_SETTLE_MS)
            }
        }
    }

    /** 拉起系统 Wi-Fi 设置页（首次输入密码 / 断开网络）。 */
    fun openSystemWifiSettings() = openSystemSettings(Settings.ACTION_WIFI_SETTINGS, "Wi-Fi 设置")

    /** 拉起系统蓝牙设置页（配对新设备 / 改设备名）。 */
    fun openSystemBluetoothSettings() = openSystemSettings(Settings.ACTION_BLUETOOTH_SETTINGS, "蓝牙设置")

    /* ======================= 蓝牙展开面板 ======================= */

    /** 开关蓝牙（`cmd bluetooth_manager enable|disable`），开启后刷新设备列表。 */
    fun setBluetoothEnabled(enabled: Boolean, onDone: (() -> Unit)? = null) {
        val cmd = if (enabled) "cmd bluetooth_manager enable" else "cmd bluetooth_manager disable"
        Shell.exec(cmd) { r ->
            if (!r.ok) {
                refresh()
                onChanged()
                onToast("蓝牙 · 操作失败")
                onDone?.invoke()
                return@exec
            }
            state.btOn = enabled
            state.updateLabels()
            onChanged()
            onToast("蓝牙 · " + (if (enabled) "已开启" else "已关闭"))
            if (enabled) {
                handler.postDelayed({ refreshBluetoothDetails(onDone) }, BT_SETTLE_MS)
            } else {
                clearBluetoothDetails()
                onDone?.invoke()
            }
        }
    }

    /**
     * 读取蓝牙设备详情：`dumpsys bluetooth_manager` → [ConnectivityParsers.parseBluetoothDevices]。
     * 无 Shizuku 时只按 Settings 开关降级，不崩溃。
     */
    fun refreshBluetoothDetails(onDone: (() -> Unit)? = null) {
        if (!Shell.isAlive() || !Shell.hasPermission()) {
            state.btOn = intSetting(VendorKeys.BLUETOOTH_ON, 0) != 0
            state.btScanning = false
            state.btDevices = emptyList()
            state.btConnectedSummary = ConnectivityParsers.btConnectedSummary(emptyList(), state.btOn)
            state.updateLabels()
            onChanged()
            onDone?.invoke()
            return
        }
        state.btScanning = true
        onChanged()
        Shell.exec("dumpsys bluetooth_manager 2>&1") { r ->
            ConnectivityParsers.parseBluetoothEnabled(r.out)?.let { state.btOn = it }
            val devices = ConnectivityParsers.parseBluetoothDevices(r.out)
            state.btDevices = devices
            state.btConnectedSummary = ConnectivityParsers.btConnectedSummary(devices, state.btOn)
            state.btScanning = false
            state.updateLabels()
            onChanged()
            onDone?.invoke()
        }
    }

    /* ======================= 内部工具 ======================= */

    private fun intSetting(key: String, def: Int): Int =
        runCatching { Settings.Global.getInt(resolver, key, def) }.getOrDefault(def)

    /** 清空 Wi-Fi 连接详情（开关关闭 / 未连接时不显示残留网络名）。 */
    private fun clearWifiDetails() {
        state.wifiSsid = ""
        state.wifiBandText = ""
        state.wifiRssi = -100
        state.wifiLinkSpeedMbps = 0
        state.wifiNetworks = emptyList()
        state.wifiScanning = false
        state.updateLabels()
    }

    /** 清空蓝牙设备详情。 */
    private fun clearBluetoothDetails() {
        state.btDevices = emptyList()
        state.btConnectedSummary = ""
        state.btScanning = false
        state.updateLabels()
    }

    /**
     * 打开系统设置页：先走 Shizuku `am start`（可指定下屏 display，绕过后台启动 Activity 限制），
     * 失败再退回应用自身 startActivity，最后仅提示不崩溃。
     */
    private fun openSystemSettings(action: String, label: String) {
        if (Shell.isAlive() && Shell.hasPermission()) {
            Shell.exec("am start --display $displayId -a $action 2>&1") { r ->
                if (r.ok && !r.out.contains("Error", ignoreCase = true)) return@exec
                startSettingsActivity(action, label)
            }
            return
        }
        startSettingsActivity(action, label)
    }

    private fun startSettingsActivity(action: String, label: String) {
        val ok = runCatching {
            context.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.isSuccess
        if (!ok) onToast("无法打开$label")
    }

    private fun shellAction(
        name: String,
        cmd: String,
        readbackDelayMs: Long = 0L,
        toastAfter: (() -> String)? = null,
    ) {
        Shell.exec(cmd) { r ->
            if (!r.ok) {
                refresh()
                state.updateLabels()
                onChanged()
                onToast("$name · 操作失败")
                return@exec
            }
            val finish = Runnable {
                refresh()
                state.updateLabels()
                onChanged()
                toastAfter?.invoke()?.let(onToast)
            }
            if (readbackDelayMs > 0) handler.postDelayed(finish, readbackDelayMs) else finish.run()
        }
    }

    private fun readAvailMemKb(): Long = try {
        var result = 0L
        File("/proc/meminfo").forEachLine { line ->
            if (line.startsWith("MemAvailable:")) {
                result = line.substringAfter(':').trim().substringBefore(' ').toLongOrNull() ?: 0L
                return@forEachLine
            }
        }
        result
    } catch (_: Throwable) {
        0L
    }

    companion object {
        const val CHANNEL_DUAL = 0
        const val CHANNEL_UPPER = 1
        const val CHANNEL_LOWER = 2

        // 音量通道：0 主屏 / 1 副屏 / 2 媒体（主屏与媒体共用 STREAM_MUSIC）
        const val VOL_MAIN = 0
        const val VOL_LOWER = 1
        const val VOL_MEDIA = 2

        val SCREEN_MODE_LABELS = arrayOf("双屏同显", "仅上屏", "仅下屏")
        private val DOW = arrayOf("周日", "周一", "周二", "周三", "周四", "周五", "周六")

        /* ---------- 截屏 ---------- */
        /** 截屏目标：上屏（display 0）。 */
        const val SHOT_UPPER = 0

        /** 截屏目标：下屏（display 2 / DisplayWatcher 探测到的 display id）。 */
        const val SHOT_LOWER = 1

        /** 截屏目标：双屏垂直拼接长图。 */
        const val SHOT_DUAL = 2

        /** 截屏保存目录（shell 直接写该公共目录；合成图经 MediaStore 落到同一路径）。 */
        const val SHOT_DIR = "/sdcard/Pictures/DuoGlide"

        /** 双屏拼接的接缝高度（px，纯黑）。 */
        private const val SHOT_SEAM_PX = 16

        /** MediaScanner 回调超时兜底，保证调用方的 onDone 一定执行。 */
        private const val SHOT_SCAN_TIMEOUT_MS = 2000L

        private const val SHOT_MARK_OK = "DGSHOT_OK"
        private const val SHOT_MARK_FALLBACK = "DGSHOT_FALLBACK"

        /** `cmd wifi status` 与 `list-scan-results` 两段输出之间的分隔标记。 */
        private const val WIFI_SCAN_MARK = "DGWIFI_SCAN_MARK"

        /** 开关 Wi-Fi 后等待网卡上电 / 自动选网的时间。 */
        private const val WIFI_SETTLE_MS = 1200L

        /** 开关蓝牙后等待协议栈上电的时间。 */
        private const val BT_SETTLE_MS = 1500L
    }
}
