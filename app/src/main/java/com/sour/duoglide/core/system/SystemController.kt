package com.sour.duoglide.core.system

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import com.sour.duoglide.core.prefs.Prefs
import com.sour.duoglide.core.shell.Shell
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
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

    /** 由控制器在面板收起并隐藏手势把手后调用，避免截到控制栏自身。 */
    fun takeScreenshot(onDone: (() -> Unit)? = null) {
        val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val path = "/sdcard/Pictures/DuoGlide/duoglide_$ts.png"
        val cmd = "mkdir -p /sdcard/Pictures/DuoGlide; " +
            "screencap -p -d $sfDisplayId \"$path\" && " +
            "am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d \"file://$path\" >/dev/null 2>&1; " +
            "[ -f \"$path\" ] && echo DGSHOT_OK"
        Shell.exec(cmd) { r ->
            if (r.ok && r.out.contains("DGSHOT_OK")) {
                onToast("已截屏 · 保存到相册")
            } else {
                onToast("截屏失败")
            }
            onDone?.invoke()
        }
    }

    fun placeholder(name: String, milestone: String) {
        onToast("$name · $milestone 接入")
    }

    fun openSettings() {
        onOpenSettings()
    }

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

    /* ======================= 内部工具 ======================= */

    private fun intSetting(key: String, def: Int): Int =
        runCatching { Settings.Global.getInt(resolver, key, def) }.getOrDefault(def)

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
    }
}
