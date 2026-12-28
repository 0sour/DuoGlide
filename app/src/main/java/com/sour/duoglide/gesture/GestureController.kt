package com.sour.duoglide.gesture

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.text.TextPaint
import android.text.TextUtils
import android.util.Log
import android.view.Choreographer
import android.view.Display
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import com.sour.duoglide.BuildConfig
import com.sour.duoglide.MainActivity
import com.sour.duoglide.core.DebugTrace
import com.sour.duoglide.core.anim.AnimEngine
import com.sour.duoglide.core.anim.FlingScroller
import com.sour.duoglide.core.anim.SpringPreset
import com.sour.duoglide.core.apps.AppEntry
import com.sour.duoglide.core.apps.AppRepository
import com.sour.duoglide.core.display.DisplayWatcher
import com.sour.duoglide.core.input.InputBridge
import com.sour.duoglide.core.layout.BRect
import com.sour.duoglide.core.layout.ControlPageLayout
import com.sour.duoglide.core.layout.DrawerLayout
import com.sour.duoglide.core.layout.Hit
import com.sour.duoglide.core.layout.NotifsLayout
import com.sour.duoglide.core.layout.PagerRules
import com.sour.duoglide.core.layout.PerfBenchLayout
import com.sour.duoglide.core.layout.RecentsMetrics
import com.sour.duoglide.core.layout.SheetLayouts
import com.sour.duoglide.core.layout.TopbarLayout
import com.sour.duoglide.core.layout.UtilityLayout
import com.sour.duoglide.core.media.MediaStore
import com.sour.duoglide.core.notify.NotificationStore
import com.sour.duoglide.core.perf.FpsSource
import com.sour.duoglide.core.perf.FpsStatus
import com.sour.duoglide.core.perf.PerfSnapshot
import com.sour.duoglide.core.perf.PerformanceMonitor
import com.sour.duoglide.core.perf.ProcessManager
import com.sour.duoglide.core.perf.RunningAppMem
import com.sour.duoglide.core.prefs.Prefs
import com.sour.duoglide.core.shell.Shell
import com.sour.duoglide.core.system.BtDeviceItem
import com.sour.duoglide.core.system.SystemController
import com.sour.duoglide.core.system.SystemState
import com.sour.duoglide.core.system.WifiNetworkItem
import com.sour.duoglide.core.tasks.TaskInfo
import com.sour.duoglide.core.tasks.TaskRepository
import com.sour.duoglide.core.tasks.TaskStackParser
import com.sour.duoglide.overlay.DrawerUiState
import com.sour.duoglide.overlay.GestureSurfaceView
import com.sour.duoglide.overlay.NotifsPainter
import com.sour.duoglide.overlay.PanelUiState
import com.sour.duoglide.overlay.RecentsCard
import com.sour.duoglide.overlay.RecentsUiState
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 手势与面板总控（方向 B · 钛银仪表）。
 *
 * 窗口模型（保持 2 个 overlay 窗口）：
 * - topView：顶部手势条（关闭）/ 全屏控制台（打开：公共顶栏 + 通知 / 控制台 / 全部控制 + 录屏弹层）
 * - bottomView：底部手势条 / 上滑能量胶囊 / 最近任务面板 / 应用抽屉
 *
 * 纪律：动画使用自研弹簧（AnimEngine）可打断、静止零帧回调；所有触摸在 [u] 设计坐标下命中；
 * 数据读取按需（仅在面板打开时监听媒体 / 时钟）；无后台轮询。
 */
class GestureController private constructor(
    private val service: AccessibilityService,
    private val displayId: Int,
    screenWidth: Int,
    screenHeight: Int,
    private val density: Float,
    private val context: Context,
    private val sfDisplayId: String,
) {

    companion object {
        private const val TAG = "DuoGlide"

        private const val TOP_IDLE = 0
        private const val TOP_DRAGGING = 1
        private const val TOP_SETTLING = 2
        private const val TOP_OPEN = 3

        private const val BOTTOM_IDLE = 0
        private const val BOTTOM_DRAGGING = 1
        private const val BOTTOM_HOLDING = 2
        private const val BOTTOM_REBOUND = 3
        private const val BOTTOM_RECENTS = 4
        private const val BOTTOM_RECENTS_CLOSING = 5

        private const val PT_NONE = 0
        private const val PT_PRESS = 3
        private const val PT_PANEL = 4
        private const val PT_SWIPE = 5
        private const val PT_SCROLL = 6
        private const val PT_SHEET_PRESS = 7
        private const val PT_MEDIA_PROGRESS = 8
        private const val PT_UTIL_PAD = 9
        private const val PT_SHEET_SCROLL = 10
        private const val PT_SHEET_SLIDER = 11
        private const val PT_BRI_SLIDER = 12
        private const val PT_VOL_SLIDER = 13

        private const val PK_NONE = 0
        private const val PK_TOPBAR = 1
        private const val PK_PAGE_HIT = 2
    private const val PK_UTIL_TAB = 3
    private const val PK_UTIL_ACTION = 4
    private const val PK_UTIL_KEY = 5
    private const val PK_UTIL_MISC = 6

        /** 仅 DEBUG：验收用命令广播（Release 包内该字符串不会出现在任何执行路径里）。 */
        private const val ACTION_DEBUG_CMD = "com.sour.duoglide.DEBUG_CMD"

        private const val STRIP_DP = 24f
        private const val PASSTHROUGH_SETTLE_MS = 80L
        private const val PASSTHROUGH_TIMEOUT_MS = 1500L
        private const val TOAST_VISIBLE_MS = 1900L
        private const val LONG_PRESS_MS = 480L

        /**
         * 连续量「已到位」阈值：差值不超过它就不再发起动画。
         *
         * 这是 **静止零帧开销** 的闸门：只要所有槽位都落在终值 ±0.004 内，
         * `AnimEngine` 的帧回调列表恒为空，Choreographer 一次都不会被唤醒。
         */
        private const val MOTION_EPS = 0.004f

        /** 解析显示并创建窗口上下文；失败返回 null（不崩溃，等待下次显示变化重试）。 */
        fun create(service: AccessibilityService, lower: DisplayWatcher.LowerDisplay): GestureController? {
            val display = service.getSystemService(DisplayManager::class.java)
                ?.getDisplay(lower.displayId) ?: return null
            val ctx = try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    service.createWindowContext(display, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, null)
                } else {
                    service.createDisplayContext(display)
                }
            } catch (_: Throwable) {
                try {
                    service.createDisplayContext(display)
                } catch (_: Throwable) {
                    null
                }
            } ?: return null
            val dm = ctx.resources.displayMetrics
            val density = if (lower.densityDpi > 0) lower.densityDpi / 160f else dm.density
            val w = if (lower.width > 0) lower.width else dm.widthPixels
            val h = if (lower.height > 0) lower.height else dm.heightPixels
            val sfId = runCatching {
                display.javaClass.getMethod("getUniqueId").invoke(display) as? String
            }.getOrNull()?.removePrefix("local:")?.takeIf { it.isNotEmpty() }
                ?: "4630946671160541331"
            val controller = GestureController(service, lower.displayId, w, h, density, ctx, sfId)
            return if (controller.attached) controller else {
                controller.destroy()
                null
            }
        }
    }

    private val wm: WindowManager = context.getSystemService(WindowManager::class.java)
    private val screenW = screenWidth
    private val screenH = screenHeight
    private val u = density / 2f
    private val designW = screenW / u
    private val designH = screenH / u
    private val topStripPx = STRIP_DP * density
    private val bottomStripPx = STRIP_DP * density
    private val slopPx = android.view.ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private val bottomThresholdPx = GestureMath.bottomThresholdPx(screenH.toFloat(), density)
    private val holdTolerancePx = GestureMath.HOLD_TOLERANCE_DP * density
    private val quickUpVelocityPx = GestureMath.QUICK_UP_VELOCITY_DP * density
    private var topDragStartProgress = 0f

    private val mainHandler = Handler(Looper.getMainLooper())
    private val choreographer: Choreographer = Choreographer.getInstance()

    private val vibrator: android.os.Vibrator? = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            service.getSystemService(android.os.VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            service.getSystemService(Context.VIBRATOR_SERVICE) as? android.os.Vibrator
        }
    } catch (_: Throwable) {
        null
    }

    private val animEngine = AnimEngine().apply {
        animationsEnabled = runCatching {
            Settings.Global.getFloat(service.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) != 0f
        }.getOrDefault(true)
    }

    private val state = SystemState()
    private val ui = PanelUiState()

    /** 真实性能采样（自研采样线程 + Shizuku shell）：快照直接写顶视图并刷新。 */
    private val perfMonitor = PerformanceMonitor(service) { snap ->
        topView.perfSnapshot = snap
        onPerfSnapshot(snap)
        if (topState != TOP_IDLE) topView.invalidate()
    }

    /** 进程 / 内存读取与一键清理（全部在 Shizuku shell 线程执行，不阻塞主线程）。 */
    private val processManager = ProcessManager(service)

    /** 用户手动暂停实时采样（仅性能台可见时有效；切页 / 收起面板后自动复位）。 */
    private var perfUserPaused = false
    private var debugDemoPerfActive = false

    /** 偏好存储（主题 / 采样 / 白名单 / 截屏），监听与反注册都走同一个实例。 */
    private val prefs: SharedPreferences = service.getSharedPreferences(Prefs.FILE, Context.MODE_PRIVATE)

    /** 设置项变更 → 主题 / 采样 / 白名单 / 截屏偏好即时同步。 */
    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        when (key) {
            Prefs.KEY_PALETTE_ID, Prefs.KEY_THEME_MODE -> {
                topView.syncTheme(service)
                bottomView.syncTheme(service)
                topView.invalidate()
                bottomView.invalidate()
            }
            Prefs.KEY_PERF_INTERVAL_MS -> {
                ui.perfIntervalMs = Prefs.perfIntervalMs(service)
                perfMonitor.updateConfig(ui.perfIntervalMs, ui.thermalWarnC)
                syncPerfMonitor()
            }
            Prefs.KEY_THERMAL_WARN_C -> {
                ui.thermalWarnC = Prefs.thermalWarnC(service)
                perfMonitor.updateConfig(ui.perfIntervalMs, ui.thermalWarnC)
                topView.invalidate()
            }
            Prefs.KEY_MEM_WHITELIST -> {
                ui.memWhitelistPkgs.clear()
                ui.memWhitelistPkgs.addAll(Prefs.memWhitelist(service))
                topView.invalidate()
            }
            Prefs.KEY_SHOT_COPY_CLIPBOARD -> {
                state.shotCopyClipboard = Prefs.shotCopyClipboard(service)
            }
        }
    }

    /** 仅 DEBUG：验收广播接收器（Release 为 null，永不注册）。 */
    private val debugReceiver: BroadcastReceiver? = if (BuildConfig.DEBUG) {
        object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                onDebugCommand(intent)
            }
        }
    } else {
        null
    }
    private var debugReceiverRegistered = false

    private val topView = GestureSurfaceView(context, density, isTop = true)
    private val bottomView = GestureSurfaceView(context, density, isTop = false)

    private lateinit var topLp: WindowManager.LayoutParams
    private lateinit var bottomLp: WindowManager.LayoutParams
    private lateinit var system: SystemController

    var attached: Boolean = false
        private set

    /* ---------- 顶部状态 ---------- */
    private var topState = TOP_IDLE
    private var topProgress = 0f
    private var topTargetOpen = false
    private var topDownX = 0f
    private var topDownY = 0f
    private var topDownTime = 0L
    private var topLastY = 0f
    private var topLastTime = 0L
    private var topVelocity = 0f // px/s，向下为正
    private var topThresholdTicked = false
    private var topAnim: AnimEngine.Anim? = null
    private var topPassthrough = false
    private var topPassthroughToken = 0
    private var passthroughSeq = 0

    /* ---------- 面板内交互 ---------- */
    private var panelTouch = PT_NONE
    private var panelDownX = 0f
    private var panelDownY = 0f
    private var panelDownTime = 0L
    private var panelAxis = 0
    private var pressKind = PK_NONE
    private var pressIndex = -1
    private var pressValue = 0
    private var scrollDownY = 0f
    private var scrollStart = 0f
    private var pageAnim: AnimEngine.Anim? = null
    private var utilTabAnim: AnimEngine.Anim? = null
    private var utilRippleAnim: AnimEngine.Anim? = null
    private var utilPadActive = false
    private var utilPadPointers = 0
    private var utilPadLastX = 0f
    private var utilPadLastY = 0f
    private var utilPadMoved = 0f
    private var utilPadDownTime = 0L
    private var utilTwoStart = 0L
    private var utilTwoMoved = 0f
    private var utilMoveAccX = 0f
    private var utilMoveAccY = 0f
    private val hit = Hit()
    private val utilHit = UtilityLayout.Hit()
    private val mediaStore = MediaStore(service)
    private val notifTitlePaint = TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 25f
        typeface = Typeface.create("sans-serif", Typeface.BOLD)
    }
    private val notifBodyPaint = TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 20f
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    }
    private val notifAppPaint = TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 17f
        typeface = Typeface.create("monospace", Typeface.BOLD)
    }
    private val quickTileAnims = arrayOfNulls<AnimEngine.Anim>(7)
    private var sheetAnimRef: AnimEngine.Anim? = null

    /* ---------- toast ---------- */
    private var toastHideRunnable: Runnable? = null

    /* ---------- 底部状态 ---------- */
    private var bottomState = BOTTOM_IDLE
    private var bottomEnergy = 0f
    private var bottomDownX = 0f
    private var bottomDownScreenY = 0f
    private var bottomDownTime = 0L
    private var bottomLastScreenY = 0f
    private var bottomLastTime = 0L
    private var bottomVelocity = 0f // px/s，向上为正
    private var bottomMoved = false
    private var bottomAnim: AnimEngine.Anim? = null
    private var bottomPassthrough = false
    private var bottomPassthroughToken = 0

    /* ---------- hold ---------- */
    private var holdAnchorScreenY = 0f
    private var holdStartMs = 0L
    private var holdMs = GestureMath.HOLD_DURATION_MS
    private var holdChargeNow = 0f
    private var holdFrameScheduled = false

    private val holdFrameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            holdFrameScheduled = false
            if (bottomState != BOTTOM_HOLDING) return
            val now = SystemClock.uptimeMillis()
            val elapsed = (now - holdStartMs).coerceAtLeast(0L)
            val p = GestureMath.holdProgress(elapsed, holdMs)
            holdChargeNow = p
            bottomView.holdCharge = p
            bottomView.invalidate()
            if (p >= 1f) firedRecents() else scheduleHoldFrame()
        }
    }

    /* ---------- 最近任务 / 应用抽屉 ---------- */
    private var recentsProgress = 0f
    private var recentsAnim: AnimEngine.Anim? = null
    private var recentsIgnoreUntilUp = false
    private var recentsOpenAt = 0L
    private val recentsUi = RecentsUiState()
    private val drawerUi = DrawerUiState()
    private var drawerProgress = 0f
    private var drawerAnim: AnimEngine.Anim? = null
    private val recentsPose = RecentsMetrics.CardPose()
    private lateinit var taskRepository: TaskRepository
    private val appRepository: AppRepository = AppRepository(service, displayId)
    private val snapshotDecoder = Executors.newSingleThreadExecutor { r ->
        Thread(r, "duoglide-snap-decode").apply { isDaemon = true }
    }
    private val appExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "duoglide-apps").apply { isDaemon = true }
    }
    private var appsLoading = false
    private val appLoadCallbacks = ArrayList<() -> Unit>(2)
    private val labelPaint = TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 30f
        typeface = Typeface.create("sans-serif", Typeface.BOLD)
    }
    private var recentsDownX = 0f
    private var recentsDownY = 0f
    private var recentsDownTime = 0L
    private var recentsAxis = 0
    private var recentsDownHit: RecentsMetrics.Hit? = null
    private var recentsSelAnim: AnimEngine.Anim? = null
    private var recentsDragAnim: AnimEngine.Anim? = null
    private var recentsDragYAnim: AnimEngine.Anim? = null

    /* 抽屉按压 / 长按 / 滚动 */
    private var drawerDownX = 0f
    private var drawerDownY = 0f
    private var drawerDownTime = 0L
    private var drawerDownIndex = -1
    private var drawerDownBadge = false
    private var drawerMoved = false
    private var drawerScrollMode = false
    private var drawerScrollStartY = 0f
    private var drawerScrollStart = 0f
    private var drawerLongFired = false
    private var drawerLongRunnable: Runnable? = null
    private var drawerPressedIndex = -1
    private var drawerPressedKind = 0
    private var drawerDownInGrid = false
    private val tmpRect = BRect()

    /* ---------- 窗口布局应用状态 ---------- */
    private var topExpandedApplied = false
    private var topTouchableApplied = true
    private var topVisibleApplied = true
    private var bottomExpandedApplied = false
    private var bottomTouchableApplied = true
    private var bottomVisibleApplied = true
    private var hideForScreenshot = false
    private var toastFullscreen = false

    /* ======================= Wave 3 · 全 UI 动效接线 ======================= */

    /*
     * 纪律（对齐动画宪章第 8.1 节）
     * ---------------------------------
     * 1. **槽位复用 / 稳定态零分配**：每个可动字段配一个固定 `Anim?` 槽位，统一走
     *    `animEngine.to(slot, …)`；内部 `retarget()` 复用同一个 `Anim` 实例，
     *    连点 100 次只分配 1 个 `Anim`（预设不变时连求解器都复用）。
     * 2. **更新回调构造期创建一次**：`AnimEngine.Update` 以字段形式常驻，
     *    交互路径不再新建 lambda，连「每帧一次的闭包」也不产生。
     * 3. **静止零帧**：只有差值 > [MOTION_EPS] 才发起动画；值到位时槽位保持
     *    `active == false`，`AnimEngine` 立即注销 Choreographer 回调。
     * 4. **可打断**：任何时候重新 `to()` 都从当前呈现值 + 当前速度改目标，无跳变。
     */

    /* ---------- 顶栏 / 通用按压 ---------- */
    private var navPosAnim: AnimEngine.Anim? = null
    private var pressPulseAnim: AnimEngine.Anim? = null

    /** 按压代次：松手动画的 `end` 回调用它校验，连续快速点击时旧回调不会清掉新按压。 */
    private var pressGen = 0

    /* ---------- 性能台 ---------- */
    private var perfMetricAnim: AnimEngine.Anim? = null
    private var perfModeAnim: AnimEngine.Anim? = null
    private var fanModeAnim: AnimEngine.Anim? = null
    private var refreshAnim: AnimEngine.Anim? = null
    private var ramBarAnim: AnimEngine.Anim? = null
    private val thermalBarAnims = arrayOfNulls<AnimEngine.Anim>(4)

    /* ---------- 全部控制 ---------- */
    private var briChannelAnim: AnimEngine.Anim? = null
    private var volChannelAnim: AnimEngine.Anim? = null
    private var audioRouteAnim: AnimEngine.Anim? = null
    private var mediaMorphAnim: AnimEngine.Anim? = null
    private var sliderThumbAnim: AnimEngine.Anim? = null

    /* ---------- 7 大弹层 ---------- */
    private var sheetWifiAnim: AnimEngine.Anim? = null
    private var sheetBtAnim: AnimEngine.Anim? = null
    private var sheetShotCopyAnim: AnimEngine.Anim? = null
    private var sheetRecInternalAnim: AnimEngine.Anim? = null
    private var sheetRecMicAnim: AnimEngine.Anim? = null
    private var sheetRecTargetAnim: AnimEngine.Anim? = null
    private var sheetRecFpsAnim: AnimEngine.Anim? = null

    /* ---------- 实用工具 ---------- */
    private var utilTabPosAnim: AnimEngine.Anim? = null
    private var utilSpeedAnim: AnimEngine.Anim? = null
    private var utilNaturalAnim: AnimEngine.Anim? = null
    private var utilHapticAnim: AnimEngine.Anim? = null
    private var utilKeyFadeAnim: AnimEngine.Anim? = null

    /* ---------- 应用抽屉 ---------- */
    private var drawerSortAnim: AnimEngine.Anim? = null
    private var drawerFilterAnim: AnimEngine.Anim? = null
    private var drawerKbAnim: AnimEngine.Anim? = null
    private var drawerPickAnim: AnimEngine.Anim? = null
    private var drawerPressAnim: AnimEngine.Anim? = null
    private var drawerPressGen = 0

    /* ------------------------- 更新回调（构造期各一次） ------------------------- */

    private val uNavPos = AnimEngine.Update { v -> ui.navIndicatorPos = v.coerceIn(0f, 2f); topView.invalidate() }
    private val uPress = AnimEngine.Update { v -> ui.pressAnim = v.coerceIn(0f, 1f); topView.invalidate() }
    private val uPerfMetric = AnimEngine.Update { v -> ui.perfMetricAnim = v.coerceIn(0f, 1f); topView.invalidate() }
    private val uPerfMode = AnimEngine.Update { v -> ui.perfModeAnim = v.coerceIn(0f, 2f); topView.invalidate() }
    private val uFanMode = AnimEngine.Update { v -> ui.fanModeAnim = v.coerceIn(0f, 3f); topView.invalidate() }
    private val uRefresh = AnimEngine.Update { v -> ui.refreshAnim = v.coerceIn(0f, 1f); topView.invalidate() }
    private val uRamBar = AnimEngine.Update { v -> ui.ramBarAnim = v.coerceIn(0f, 1f); topView.invalidate() }
    private val uThermal = Array(4) { i ->
        AnimEngine.Update { v -> ui.thermalBarAnim[i] = v.coerceIn(0f, 1f); topView.invalidate() }
    }
    private val uBriChannel = AnimEngine.Update { v -> ui.briChannelAnim = v.coerceIn(0f, 2f); topView.invalidate() }
    private val uVolChannel = AnimEngine.Update { v -> ui.volChannelAnim = v.coerceIn(0f, 1f); topView.invalidate() }
    private val uAudioRoute = AnimEngine.Update { v -> ui.audioRouteAnim = v.coerceIn(0f, 2f); topView.invalidate() }
    private val uMediaMorph = AnimEngine.Update { v -> ui.mediaPlayMorph = v.coerceIn(0f, 1f); topView.invalidate() }
    private val uSliderThumb = AnimEngine.Update { v -> ui.sliderThumbAnim = v.coerceIn(0f, 1f); topView.invalidate() }
    private val uSheetWifi = AnimEngine.Update { v -> ui.sheetWifiSwitchAnim = v.coerceIn(0f, 1f); topView.invalidate() }
    private val uSheetBt = AnimEngine.Update { v -> ui.sheetBtSwitchAnim = v.coerceIn(0f, 1f); topView.invalidate() }
    private val uSheetShotCopy = AnimEngine.Update { v -> ui.sheetShotCopyAnim = v.coerceIn(0f, 1f); topView.invalidate() }
    private val uSheetRecInternal = AnimEngine.Update { v -> ui.sheetRecInternalAnim = v.coerceIn(0f, 1f); topView.invalidate() }
    private val uSheetRecMic = AnimEngine.Update { v -> ui.sheetRecMicAnim = v.coerceIn(0f, 1f); topView.invalidate() }
    private val uSheetRecTarget = AnimEngine.Update { v -> ui.sheetRecTargetAnim = v.coerceIn(0f, 2f); topView.invalidate() }
    private val uSheetRecFps = AnimEngine.Update { v -> ui.sheetRecFpsAnim = v.coerceIn(0f, 1f); topView.invalidate() }
    private val uUtilTabPos = AnimEngine.Update { v -> ui.utilTabPos = v.coerceIn(0f, 1f); topView.invalidate() }
    private val uUtilSpeed = AnimEngine.Update { v -> ui.utilSpeedAnim = v.coerceIn(0f, 2f); topView.invalidate() }
    private val uUtilNatural = AnimEngine.Update { v -> ui.utilNaturalAnim = v.coerceIn(0f, 1f); topView.invalidate() }
    private val uUtilHaptic = AnimEngine.Update { v -> ui.utilHapticAnim = v.coerceIn(0f, 1f); topView.invalidate() }
    private val uUtilKeyFade = AnimEngine.Update { v -> ui.utilKeyFade = v.coerceIn(0f, 1f); topView.invalidate() }
    private val uDrawerSort = AnimEngine.Update { v -> drawerUi.sortAnim = v.coerceIn(0f, 2f); bottomView.invalidate() }
    private val uDrawerFilter = AnimEngine.Update { v -> drawerUi.filterAnim = v.coerceIn(0f, 2f); bottomView.invalidate() }
    private val uDrawerKb = AnimEngine.Update { v -> drawerUi.kbAnim = v.coerceIn(0f, 1f); bottomView.invalidate() }
    private val uDrawerPick = AnimEngine.Update { v -> drawerUi.pickAnim = v.coerceIn(0f, 1f); bottomView.invalidate() }
    private val uDrawerPress = AnimEngine.Update { v -> drawerUi.pressAnim = v.coerceIn(0f, 1f); bottomView.invalidate() }

    /* --------------------------- 惯性滚动（3 个列表） --------------------------- */

    /**
     * 惯性滚动槽位：位置 / EMA 速度 / 逐帧 stepper 三件套。
     *
     * 构造期一次性创建（含 stepper 与三个 lambda），滚动期 **零分配**：
     * - 手指按下立刻 [stop]，随时可打断；
     * - 松手 [release] 用指数摩擦（≈350~550ms 停稳，≤1s 强制停下）；
     * - 停稳那一帧 stepper 返回 `false`，`AnimEngine` 立即注销帧回调 → 静止零唤醒。
     */
    private inner class FlingSlot(
        private val minOf: () -> Float,
        private val maxOf: () -> Float,
        private val applyPos: (Float) -> Unit,
    ) {
        private val scroller = FlingScroller()
        private var lastY = 0f
        private var lastTime = 0L
        private var vel = 0f
        private val stepper = AnimEngine.Stepper { dt ->
            val alive = scroller.step(dt)
            applyPos(scroller.position)
            alive
        }

        /** 手指按下：立刻停住惯性并重置速度估算。 */
        fun stop() {
            scroller.stop()
            animEngine.removeStepper(stepper)
        }

        /** 开始一次纵向拖动的速度采样（同时确保上一次惯性已停）。 */
        fun begin(y: Float, time: Long) {
            stop()
            lastY = y
            lastTime = time
            vel = 0f
        }

        /** 拖动中：25% / 75% 指数平滑，去掉逐点抖动（零分配）。 */
        fun track(y: Float, time: Long) {
            val dt = time - lastTime
            if (dt > 0) {
                val inst = (lastY - y) / (dt / 1000f)
                vel = vel * 0.25f + inst * 0.75f
                lastY = y
                lastTime = time
            }
        }

        /** 松手：从当前位移与瞬时速度启动甩动（速度太小则不动，绝不抖一下）。 */
        fun release(pos: Float) {
            val lo = minOf()
            val hi = maxOf()
            if (hi - lo < 1f) {
                stop()
                return
            }
            scroller.start(pos, vel, lo, hi)
            if (scroller.active) animEngine.addStepper(stepper) else applyPos(scroller.position)
        }
    }

    private val notifsFling = FlingSlot(
        minOf = { 0f },
        maxOf = { topView.ensureNotifsLayout(ui)?.maxScroll ?: 0f },
        applyPos = { p -> ui.notifsScrollY = p; topView.invalidate() },
    )
    private val sheetFling = FlingSlot(
        minOf = { 0f },
        maxOf = { topView.ensureSheetLayout(ui.activeSheet, sheetItemCount())?.maxScroll ?: 0f },
        applyPos = { p -> ui.sheetScrollY = p; topView.invalidate() },
    )
    private val drawerFling = FlingSlot(
        minOf = { 0f },
        maxOf = { drawerUi.maxScroll },
        applyPos = { p -> drawerUi.scrollY = p; bottomView.invalidate() },
    )

    /* ------------------------------ 通用驱动工具 ------------------------------ */

    /** 差值是否还需要一次动画（≤ [MOTION_EPS] 视为已到位，不排帧）。 */
    private fun needsMotion(cur: Float, target: Float): Boolean = abs(cur - target) > MOTION_EPS

    /**
     * 复用槽位把 [cur] 平滑推向 [target]。
     *
     * 已经静止且到位 / 已在跑且已收在终值附近时 **原样返回、不注册帧回调**，
     * 保证「状态没变 → 一帧都不多画」。
     */
    private fun driveSlot(
        slot: AnimEngine.Anim?,
        cur: Float,
        target: Float,
        preset: SpringPreset,
        update: AnimEngine.Update,
    ): AnimEngine.Anim? {
        // 在跑就以呈现值为起点（继承速度）；静止就以状态字段为起点
        val from = if (slot != null && slot.isActive) slot.value else cur
        if (!needsMotion(from, target)) return slot
        return animEngine.to(slot, from, target, preset, update = update)
    }

    /** [driveSlot] 的 EXPRESSIVE_FAST 档快捷入口（开关 / 分段 / 按压 / 渠道胶囊）。 */
    private fun driveFast(
        slot: AnimEngine.Anim?,
        cur: Float,
        target: Float,
        update: AnimEngine.Update,
    ): AnimEngine.Anim? = driveSlot(slot, cur, target, SpringPreset.EXPRESSIVE_FAST, update)

    /** 风扇模式原始值 → 分段下标（0 关闭 / 1 安静 / 2 智能 / 3 强冷）。 */
    private fun fanModeToIndex(mode: Int): Int {
        val values = PerfBenchLayout.FAN_VALUES
        for (i in values.indices) if (values[i] == mode) return i
        return 2
    }

    /* --------------------------- 系统动画设置 / 静止纪律 --------------------------- */

    /** 面板展开 / 最近任务 / 抽屉打开前统一同步系统「动画程序时长缩放」。 */
    private fun syncMotionScale() {
        runCatching { animEngine.syncSystemScale(service) }
    }

    /**
     * 首次展开面板时把所有离散状态一次性同步到对应浮点位置（**不播入场动画**）。
     *
     * 这一步专治「打开瞬间指示器从旧位置滑一小段」的错帧：胶囊、分段、开关、
     * 进度条在首帧就落在真实状态上，之后只有用户操作或系统状态变化才动。
     */
    private fun seedPanelMotionState() {
        cancelMotionSlots()
        ui.pressAnim = 0f
        ui.sliderThumbAnim = 0f
        ui.navIndicatorPos = ui.page.coerceIn(PagerRules.PAGE_PERF, PagerRules.PAGE_NOTIFS).toFloat()
        ui.perfMetricAnim = ui.perfMetricTab.toFloat()
        ui.perfModeAnim = state.perfMode.coerceIn(0, 2).toFloat()
        ui.fanModeAnim = fanModeToIndex(state.fanMode).toFloat()
        ui.refreshAnim = if (state.refreshHz >= 90) 1f else 0f
        ui.briChannelAnim = ui.briChannel.toFloat()
        ui.volChannelAnim = ui.volChannel.toFloat()
        ui.audioRouteAnim = state.audioRoute.coerceIn(0, 2).toFloat()
        ui.mediaPlayMorph = if (mediaStore.playing) 1f else 0f
        ui.utilTabPos = ui.utilTab.toFloat()
        ui.utilSpeedAnim = ui.utilSpeed.coerceIn(0, 2).toFloat()
        ui.utilNaturalAnim = if (ui.utilNatural) 1f else 0f
        ui.utilHapticAnim = if (ui.utilHaptic) 1f else 0f
        seedSheetMotionState()
        // 遥测进度条复位成「未初始化哨兵」：下一个快照到达时直接取实时值，不从 0 爬升。
        ui.ramBarAnim = -1f
        for (i in 0..3) ui.thermalBarAnim[i] = -1f
    }

    /**
     * 弹层开关 / 分段直接对齐系统状态。
     *
     * 弹层画笔（SheetsPainter）对这些字段**没有布尔兜底**，位置到哪就画到哪，
     * 因此打开弹层前必须先落位，否则会出现「开关停在反面」的错帧。
     */
    private fun seedSheetMotionState() {
        sheetWifiAnim?.let { animEngine.cancel(it) }
        sheetBtAnim?.let { animEngine.cancel(it) }
        sheetShotCopyAnim?.let { animEngine.cancel(it) }
        sheetRecInternalAnim?.let { animEngine.cancel(it) }
        sheetRecMicAnim?.let { animEngine.cancel(it) }
        sheetRecTargetAnim?.let { animEngine.cancel(it) }
        sheetRecFpsAnim?.let { animEngine.cancel(it) }
        ui.sheetWifiSwitchAnim = if (state.wifiOn) 1f else 0f
        ui.sheetBtSwitchAnim = if (state.btOn) 1f else 0f
        ui.sheetShotCopyAnim = if (state.shotCopyClipboard) 1f else 0f
        ui.sheetRecInternalAnim = if (state.recordInternal) 1f else 0f
        ui.sheetRecMicAnim = if (state.recordMic) 1f else 0f
        ui.sheetRecTargetAnim = state.recordTarget.coerceIn(0, 2).toFloat()
        ui.sheetRecFpsAnim = if (state.recordFps >= 50) 1f else 0f
    }

    /** 收起 / 销毁：取消全部面板动效槽位（槽位保留复用，只取消飞行中的动画）。 */
    private fun cancelMotionSlots() {
        navPosAnim?.let { animEngine.cancel(it) }
        pressPulseAnim?.let { animEngine.cancel(it) }
        perfMetricAnim?.let { animEngine.cancel(it) }
        perfModeAnim?.let { animEngine.cancel(it) }
        fanModeAnim?.let { animEngine.cancel(it) }
        refreshAnim?.let { animEngine.cancel(it) }
        ramBarAnim?.let { animEngine.cancel(it) }
        for (i in 0..3) thermalBarAnims[i]?.let { animEngine.cancel(it) }
        briChannelAnim?.let { animEngine.cancel(it) }
        volChannelAnim?.let { animEngine.cancel(it) }
        audioRouteAnim?.let { animEngine.cancel(it) }
        mediaMorphAnim?.let { animEngine.cancel(it) }
        sliderThumbAnim?.let { animEngine.cancel(it) }
        utilTabPosAnim?.let { animEngine.cancel(it) }
        utilSpeedAnim?.let { animEngine.cancel(it) }
        utilNaturalAnim?.let { animEngine.cancel(it) }
        utilHapticAnim?.let { animEngine.cancel(it) }
        utilKeyFadeAnim?.let { animEngine.cancel(it) }
        sheetWifiAnim?.let { animEngine.cancel(it) }
        sheetBtAnim?.let { animEngine.cancel(it) }
        sheetShotCopyAnim?.let { animEngine.cancel(it) }
        sheetRecInternalAnim?.let { animEngine.cancel(it) }
        sheetRecMicAnim?.let { animEngine.cancel(it) }
        sheetRecTargetAnim?.let { animEngine.cancel(it) }
        sheetRecFpsAnim?.let { animEngine.cancel(it) }
    }

    /** 抽屉收起：取消抽屉动效槽位并停掉惯性。 */
    private fun cancelDrawerMotionSlots() {
        drawerSortAnim?.let { animEngine.cancel(it) }
        drawerFilterAnim?.let { animEngine.cancel(it) }
        drawerKbAnim?.let { animEngine.cancel(it) }
        drawerPickAnim?.let { animEngine.cancel(it) }
        drawerPressAnim?.let { animEngine.cancel(it) }
        drawerFling.stop()
    }

    /** 抽屉打开：排序 / 筛选 / 键盘 / 弹层 / 按压一并落位（同样不播入场乱动）。 */
    private fun seedDrawerMotionState() {
        cancelDrawerMotionSlots()
        drawerUi.sortAnim = drawerUi.sort.toFloat()
        drawerUi.filterAnim = drawerUi.filter.toFloat()
        drawerUi.kbAnim = 0f
        drawerUi.pickAnim = 0f
        drawerUi.pressAnim = 0f
    }

    /** 排序 / 筛选切换：分指示用 EXPRESSIVE_FAST 滑过去（列表同时回到顶部）。 */
    private fun driveDrawerSort(index: Int) {
        drawerSortAnim = driveFast(drawerSortAnim, drawerUi.sortAnim, index.toFloat(), uDrawerSort)
    }

    private fun driveDrawerFilter(index: Int) {
        drawerFilterAnim = driveFast(drawerFilterAnim, drawerUi.filterAnim, index.toFloat(), uDrawerFilter)
    }

    /** 搜索框聚焦 / 失焦：键盘升降用 EXPRESSIVE_SPATIAL。 */
    private fun setDrawerSearchFocus(focused: Boolean) {
        if (drawerUi.searchFocused == focused) return
        drawerUi.searchFocused = focused
        drawerKbAnim = driveSlot(
            drawerKbAnim, drawerUi.kbAnim, if (focused) 1f else 0f, SpringPreset.EXPRESSIVE_SPATIAL, uDrawerKb,
        )
    }

    /** 列表回到顶部（同时收住惯性，避免「刚归零又被甩走」）。 */
    private fun resetDrawerScroll() {
        drawerFling.stop()
        drawerUi.scrollY = 0f
    }

    /* ------------------------------ 按压脉冲 ------------------------------ */

    /** 命中瞬间：脉冲 0 → 1（EXPRESSIVE_FAST），给出干脆的压缩回弹起点。 */
    private fun beginPressPulse() {
        pressGen++
        // 已在峰位（连点 / 上一脉冲还没落完）：不重复排帧
        if (ui.pressAnim >= 0.999f) return
        pressPulseAnim = animEngine.to(
            pressPulseAnim, ui.pressAnim, 1f, SpringPreset.EXPRESSIVE_FAST, update = uPress,
        )
    }

    /**
     * 松手：业务动作已分发后让脉冲平滑弹回 0，**结束时**才清理 `pressed*`。
     *
     * [clearNow] = true 用于「拖动打断按压」：索引立刻清掉，脉冲无痕归零。
     * 结尾回调用 [pressGen] 代次校验 —— 连续快速点击时，上一个动画的 `end`
     * 绝不会把新按下的索引清掉。
     */
    private fun releasePressPulse(clearNow: Boolean = false) {
        if (clearNow) {
            // 拖动打断：索引立刻清掉，脉冲无痕归零，一帧都不多排
            clearPressState()
            ui.pressAnim = 0f
            pressPulseAnim?.takeIf { it.isActive }?.let { animEngine.cancel(it) }
            return
        }
        val gen = pressGen
        if (ui.pressAnim <= MOTION_EPS) {
            ui.pressAnim = 0f
            clearPressState()
            return
        }
        pressPulseAnim = animEngine.to(
            pressPulseAnim, ui.pressAnim, 0f, SpringPreset.EXPRESSIVE_FAST,
            update = uPress,
            end = {
                ui.pressAnim = 0f
                if (gen == pressGen) {
                    clearPressState()
                    topView.invalidate()
                }
            },
        )
    }

    /** 抽屉按压：按下 0 → 1。 */
    private fun beginDrawerPress() {
        drawerPressGen++
        if (drawerUi.pressAnim >= 0.999f) return
        drawerPressAnim = animEngine.to(
            drawerPressAnim, drawerUi.pressAnim, 1f, SpringPreset.EXPRESSIVE_FAST, update = uDrawerPress,
        )
    }

    /** 抽屉按压：松手弹回 0，结束时（代次校验）清理按压索引。 */
    private fun releaseDrawerPress(clearNow: Boolean = false) {
        if (clearNow) {
            clearDrawerPress()
            drawerUi.pressAnim = 0f
            drawerPressAnim?.takeIf { it.isActive }?.let { animEngine.cancel(it) }
            return
        }
        val gen = drawerPressGen
        if (drawerUi.pressAnim <= MOTION_EPS) {
            drawerUi.pressAnim = 0f
            clearDrawerPress()
            return
        }
        drawerPressAnim = animEngine.to(
            drawerPressAnim, drawerUi.pressAnim, 0f, SpringPreset.EXPRESSIVE_FAST,
            update = uDrawerPress,
            end = {
                drawerUi.pressAnim = 0f
                if (gen == drawerPressGen) clearDrawerPress()
            },
        )
    }

    /* --------------------------- 顶栏滑动胶囊 / 拖动跟手 --------------------------- */

    /** 切页：胶囊用 EXPRESSIVE_SPATIAL 滑到新页（与切页弹簧同一帧起跑）。 */
    private fun driveNavIndicator(page: Int) {
        val p = page.coerceIn(PagerRules.PAGE_PERF, PagerRules.PAGE_NOTIFS).toFloat()
        navPosAnim = driveSlot(navPosAnim, ui.navIndicatorPos, p, SpringPreset.EXPRESSIVE_SPATIAL, uNavPos)
    }

    /** 松手 / 取消：胶囊从跟手偏移无缝弹回当前页。 */
    private fun settleNavIndicator() = driveNavIndicator(ui.page)

    /**
     * 横向拖页跟手：胶囊实时轻微偏移 `page - dragPx / (w · 0.45)`。
     *
     * 只做位置跟随（不排帧），松手后由 [driveNavIndicator] 的弹簧接手，无跳变。
     */
    private fun onPageDrag(px: Float) {
        ui.pageDragPx = px
        val span = designW * 0.45f
        if (span > 0.001f) {
            val base = ui.page.coerceIn(PagerRules.PAGE_PERF, PagerRules.PAGE_NOTIFS)
            ui.navIndicatorPos = (base - px / span).coerceIn(0f, 2f)
        }
        topView.invalidate()
    }

    /* --------------------------- 性能台遥测平滑 --------------------------- */

    /**
     * 新快照到达：内存分段条与 4 条热区进度用 EXPRESSIVE_EFFECTS 温柔跟进（约 225ms 停稳）。
     *
     * 首帧（槽位值为 `-1f` 哨兵）直接落位，绝不出现「进度条从 0 爬升」的回归；
     * 差值 ≤ [MOTION_EPS] 时不排帧，遥测静止期零唤醒。
     */
    private fun onPerfSnapshot(snap: PerfSnapshot) {
        if (topState != TOP_OPEN || ui.page != PagerRules.PAGE_PERF) return
        val ramTarget = (snap.memPercent / 100f).coerceIn(0f, 1f)
        if (ui.ramBarAnim < 0f) {
            ui.ramBarAnim = ramTarget
        } else if (needsMotion(ui.ramBarAnim, ramTarget)) {
            ramBarAnim = animEngine.to(
                ramBarAnim, ui.ramBarAnim, ramTarget,
                SpringPreset.EXPRESSIVE_EFFECTS, update = uRamBar,
            )
        }
        driveThermal(0, snap.cpuTempC)
        driveThermal(1, snap.gpuTempC)
        driveThermal(2, snap.batteryTempC)
        driveThermal(3, snap.skinTempC)
    }

    /** 单条热区：有效温度 (t - 25) / 55 归一到 0.04..1；无温度立刻退回 `-1f` 兜底。 */
    private fun driveThermal(index: Int, tempC: Float?) {
        if (tempC == null) {
            thermalBarAnims[index]?.let { animEngine.cancel(it) }
            if (ui.thermalBarAnim[index] >= 0f) ui.thermalBarAnim[index] = -1f
            return
        }
        val target = ((tempC - 25f) / 55f).coerceIn(0.04f, 1f)
        if (ui.thermalBarAnim[index] < 0f) {
            ui.thermalBarAnim[index] = target
            return
        }
        if (!needsMotion(ui.thermalBarAnim[index], target)) return
        thermalBarAnims[index] = animEngine.to(
            thermalBarAnims[index], ui.thermalBarAnim[index], target,
            SpringPreset.EXPRESSIVE_EFFECTS, update = uThermal[index],
        )
    }

    /**
     * 系统状态变化 → 面板内所有离散指示器平滑跟随（不再瞬间跳变）。
     *
     * 全部走 [driveFast]（EXPRESSIVE_FAST，约 166ms 收尾、过冲 < 0.01%）：
     * 只有真的变了才排帧，静置期间一次 Choreographer 回调都不会发生。
     */
    private fun syncMotionFromState() {
        perfModeAnim = driveFast(perfModeAnim, ui.perfModeAnim, state.perfMode.coerceIn(0, 2).toFloat(), uPerfMode)
        fanModeAnim = driveFast(fanModeAnim, ui.fanModeAnim, fanModeToIndex(state.fanMode).toFloat(), uFanMode)
        refreshAnim = driveFast(refreshAnim, ui.refreshAnim, if (state.refreshHz >= 90) 1f else 0f, uRefresh)
        audioRouteAnim = driveFast(
            audioRouteAnim, ui.audioRouteAnim, state.audioRoute.coerceIn(0, 2).toFloat(), uAudioRoute,
        )
        sheetWifiAnim = driveFast(sheetWifiAnim, ui.sheetWifiSwitchAnim, if (state.wifiOn) 1f else 0f, uSheetWifi)
        sheetBtAnim = driveFast(sheetBtAnim, ui.sheetBtSwitchAnim, if (state.btOn) 1f else 0f, uSheetBt)
        sheetShotCopyAnim = driveFast(
            sheetShotCopyAnim, ui.sheetShotCopyAnim, if (state.shotCopyClipboard) 1f else 0f, uSheetShotCopy,
        )
        sheetRecInternalAnim = driveFast(
            sheetRecInternalAnim, ui.sheetRecInternalAnim, if (state.recordInternal) 1f else 0f, uSheetRecInternal,
        )
        sheetRecMicAnim = driveFast(
            sheetRecMicAnim, ui.sheetRecMicAnim, if (state.recordMic) 1f else 0f, uSheetRecMic,
        )
        sheetRecTargetAnim = driveFast(
            sheetRecTargetAnim, ui.sheetRecTargetAnim, state.recordTarget.coerceIn(0, 2).toFloat(), uSheetRecTarget,
        )
        sheetRecFpsAnim = driveFast(
            sheetRecFpsAnim, ui.sheetRecFpsAnim, if (state.recordFps >= 50) 1f else 0f, uSheetRecFps,
        )
        mediaMorphAnim = driveFast(
            mediaMorphAnim, ui.mediaPlayMorph, if (mediaStore.playing) 1f else 0f, uMediaMorph,
        )
    }

    init {
        topView.systemState = state
        topView.panelUi = ui
        bottomView.systemState = state
        bottomView.panelUi = ui
        bottomView.recentsUi = recentsUi
        bottomView.drawerUi = drawerUi
        taskRepository = TaskRepository(service, displayId)
        topView.debugHotzones = Prefs.debugHotzones(service)
        bottomView.debugHotzones = topView.debugHotzones
        topView.touchHandler = { event -> onTopTouch(event) }
        bottomView.touchHandler = { event -> onBottomTouch(event) }
        topView.mediaStore = mediaStore
        mediaStore.onChange = {
            if (topState == TOP_OPEN || topState == TOP_SETTLING) {
                // 播放键形态 0f（暂停·正圆）↔ 1f（播放中·胶囊）用 FAST 弹簧变形，不再硬切
                if (topState == TOP_OPEN) {
                    mediaMorphAnim = driveFast(
                        mediaMorphAnim, ui.mediaPlayMorph,
                        if (mediaStore.playing) 1f else 0f, uMediaMorph,
                    )
                }
                topView.invalidate()
            }
        }
        NotificationStore.onChange = { onNotificationsChanged() }

        // 主题（6 套色板 × 日夜）与采样 / 白名单 / 截屏偏好首帧同步
        topView.syncTheme(service)
        bottomView.syncTheme(service)
        ui.perfIntervalMs = Prefs.perfIntervalMs(service)
        ui.thermalWarnC = Prefs.thermalWarnC(service)
        ui.memWhitelistPkgs.clear()
        ui.memWhitelistPkgs.addAll(Prefs.memWhitelist(service))
        state.shotCopyClipboard = Prefs.shotCopyClipboard(service)
        runCatching { prefs.registerOnSharedPreferenceChangeListener(prefListener) }
        registerDebugReceiver()

        system = SystemController(
            context = service,
            displayId = displayId,
            sfDisplayId = sfDisplayId,
            state = state,
            onChanged = { onSystemStateChanged() },
            onToast = { showToast(it) },
            onOpenSettings = { openSettingsActivity() },
            onRefreshBgCount = { refreshBgTaskCount() },
        )
        InputBridge.configure(service, 0)
        InputBridge.onUnavailable = { showToast("需要 Shizuku 授权才能控制上屏") }
        loadUtilPrefs()

        topLp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            topStripPx.toInt(),
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            baseFlags(touchable = true),
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            title = "DuoGlide top strip"
        }
        bottomLp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            bottomStripPx.toInt(),
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            baseFlags(touchable = true),
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.START
            title = "DuoGlide bottom strip"
        }

        var ok = false
        try {
            wm.addView(topView, topLp)
            wm.addView(bottomView, bottomLp)
            ok = true
        } catch (t: Throwable) {
            Log.w(TAG, "attach overlay failed: ${t.javaClass.simpleName}: ${t.message}")
            runCatching { wm.removeViewImmediate(bottomView) }
            runCatching { wm.removeViewImmediate(topView) }
        }
        attached = ok
        if (ok) {
            Log.i(TAG, "gesture overlay attached: display=$displayId ${screenW}x${screenH} density=$density sf=$sfDisplayId")
        }
    }

    private fun baseFlags(touchable: Boolean): Int {
        var f = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        if (!touchable) f = f or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        return f
    }

    private fun refreshWindows() {
        if (!attached) return
        val topActive = topState != TOP_IDLE
        val bottomActive = bottomState != BOTTOM_IDLE || bottomView.drawerActive
        val topExpanded = topActive
        val bottomExpanded = bottomActive || toastFullscreen
        val topTouchable = !topPassthrough && !bottomActive && !hideForScreenshot
        val bottomTouchable = !bottomPassthrough && !topActive && !toastFullscreen && !hideForScreenshot
        val topVisible = !bottomActive && !hideForScreenshot
        val bottomVisible = !topActive && !hideForScreenshot

        if (topExpanded != topExpandedApplied || topTouchable != topTouchableApplied) {
            topExpandedApplied = topExpanded
            topTouchableApplied = topTouchable
            topLp.gravity = Gravity.TOP or Gravity.START
            topLp.x = 0
            topLp.y = 0
            topLp.height = if (topExpanded) WindowManager.LayoutParams.MATCH_PARENT else topStripPx.toInt()
            topLp.flags = baseFlags(topTouchable)
            runCatching { wm.updateViewLayout(topView, topLp) }
        }
        if (topVisible != topVisibleApplied) {
            topVisibleApplied = topVisible
            topView.visibility = if (topVisible) View.VISIBLE else View.INVISIBLE
            topView.invalidate()
        }
        if (bottomExpanded != bottomExpandedApplied || bottomTouchable != bottomTouchableApplied) {
            bottomExpandedApplied = bottomExpanded
            bottomTouchableApplied = bottomTouchable
            if (bottomExpanded) {
                bottomLp.gravity = Gravity.TOP or Gravity.START
                bottomLp.x = 0
                bottomLp.y = 0
                bottomLp.height = WindowManager.LayoutParams.MATCH_PARENT
            } else {
                bottomLp.gravity = Gravity.BOTTOM or Gravity.START
                bottomLp.x = 0
                bottomLp.y = 0
                bottomLp.height = bottomStripPx.toInt()
            }
            bottomLp.flags = baseFlags(bottomTouchable)
            runCatching { wm.updateViewLayout(bottomView, bottomLp) }
        }
        if (bottomVisible != bottomVisibleApplied) {
            bottomVisibleApplied = bottomVisible
            bottomView.visibility = if (bottomVisible) View.VISIBLE else View.INVISIBLE
            bottomView.invalidate()
        }
    }

    /* ======================= 快捷磁贴开关动画 ======================= */

    /** 7 张快捷磁贴的开关色过渡（`Spring.FAST` 平滑插值；`animate=false` 直接吸附）。 */
    private fun syncQuickTileAnimations(animate: Boolean) {
        for (i in 0 until 7) {
            val target = if (i <= 5) {
                if (state.quickOn(i)) 1f else 0f
            } else {
                if (state.screenMode == 0) 1f else 0f
            }
            if (!animate) {
                quickTileAnims[i]?.let { animEngine.cancel(it) }
                quickTileAnims[i] = null
                ui.quickTileAnim[i] = target
                continue
            }
            if (abs(ui.quickTileAnim[i] - target) <= 0.001f) continue
            quickTileAnims[i]?.let { animEngine.cancel(it) }
            val anim = animEngine.animate(
                start = ui.quickTileAnim[i],
                target = target,
                preset = SpringPreset.FAST,
                update = { v ->
                    ui.quickTileAnim[i] = v.coerceIn(0f, 1f)
                    topView.invalidate()
                },
                end = { quickTileAnims[i] = null },
            )
            quickTileAnims[i] = if (anim.isActive) anim else null
        }
    }

    private fun onSystemStateChanged() {
        if (topState == TOP_OPEN || topState == TOP_SETTLING) {
            syncQuickTileAnimations(animate = topState == TOP_OPEN)
            // 面板内的分段 / 开关 / 媒体形态全部平滑跟随（不再是布尔硬切）
            if (topState == TOP_OPEN) syncMotionFromState()
            topView.invalidate()
        }
    }

    private fun showToast(text: String) {
        ui.toastText = text
        toastHideRunnable?.let { mainHandler.removeCallbacks(it) }
        if (topState == TOP_IDLE && bottomState == BOTTOM_IDLE && !toastFullscreen) {
            toastFullscreen = true
            refreshWindows()
        }
        animEngine.animate(
            start = ui.toastAlpha,
            target = 1f,
            preset = SpringPreset.FAST,
            update = {
                ui.toastAlpha = it.coerceIn(0f, 1f)
                topView.invalidate()
                bottomView.invalidate()
            },
        )
        val hide = Runnable {
            animEngine.animate(
                start = ui.toastAlpha,
                target = 0f,
                preset = SpringPreset.FAST,
                update = {
                    ui.toastAlpha = it.coerceIn(0f, 1f)
                    topView.invalidate()
                    bottomView.invalidate()
                },
                end = {
                    ui.toastAlpha = 0f
                    if (toastFullscreen) {
                        toastFullscreen = false
                        refreshWindows()
                    }
                },
            )
        }
        toastHideRunnable = hide
        mainHandler.postDelayed(hide, TOAST_VISIBLE_MS)
    }

    private fun openSettingsActivity() {
        val comp = "${service.packageName}/.MainActivity"
        Shell.exec("am start --display $displayId -n $comp") { r ->
            if (!r.ok) {
                runCatching {
                    service.startActivity(
                        Intent(service, MainActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }.onFailure { showToast("无法打开设置") }
            }
        }
    }

    /* ======================= 顶部：下拉控制台 ======================= */

    private fun onTopTouch(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                topDownX = event.x
                topView.requestUnbufferedDispatch(event)
                topDownY = event.y
                topDownTime = event.eventTime
                topLastY = event.y
                topLastTime = event.eventTime
                topVelocity = 0f
                topThresholdTicked = false

                if (topState == TOP_OPEN) {
                    val dx = event.x / u
                    val dy = event.y / u
                    panelDownX = dx
                    panelDownY = dy
                    panelDownTime = event.eventTime
                    panelAxis = 0
                    pressKind = PK_NONE
                    pressIndex = -1
                    pressValue = 0
                    // 手指落下立刻接管：任何惯性滚动当场停住（随时可打断），按压态清干净
                    notifsFling.stop()
                    sheetFling.stop()
                    clearPressState()
                    settlePageAnimations()

                    // 0 · 模态弹层最优先：打开期间任何触摸都不穿透到底层页面
                    if (ui.activeSheet != SheetLayouts.SHEET_NONE) {
                        if (handleSheetDown(dx, dy)) return true
                        panelTouch = PT_PANEL
                        return true
                    }

                    // 1 · 公共顶栏：页导航 / 采样暂停 / 主题 / 关闭
                    val tb = topView.topbarLayout()
                    if (tb != null && tb.hitTest(dx, dy, hit)) {
                        panelTouch = PT_PRESS
                        pressKind = PK_TOPBAR
                        pressIndex = hit.kind
                        pressValue = hit.value
                        when (hit.kind) {
                            TopbarLayout.HIT_NAV -> ui.pressedNav = hit.value
                            TopbarLayout.HIT_SAMPLE -> ui.pressedSample = true
                            TopbarLayout.HIT_THEME -> ui.pressedTheme = true
                            TopbarLayout.HIT_CLOSE -> ui.pressedClose = true
                        }
                        beginPressPulse()
                        topView.invalidate()
                        return true
                    }

                    // 2 · 当前页交互
                    val handled = when (ui.page) {
                        PagerRules.PAGE_CONTROL -> handleControlDown(dx, dy)
                        PagerRules.PAGE_NOTIFS -> handleNotifsDown(dx, dy)
                        PagerRules.PAGE_UTILITY -> handleUtilityDown(dx, dy)
                        else -> handlePerfDown(dx, dy)
                    }
                    if (handled) return true
                    panelTouch = PT_PANEL
                    return true
                }

                if (topState == TOP_SETTLING) {
                    val anim = topAnim
                    val cur = (anim?.value ?: topProgress).coerceIn(0f, 1f)
                    val vel = anim?.velocity ?: 0f
                    if (anim != null) animEngine.cancel(anim)
                    topAnim = null
                    topProgress = cur
                    topView.topProgress = cur
                    topView.invalidate()
                    topVelocity = vel * screenH
                }
                topDragStartProgress = topProgress
                topState = TOP_DRAGGING
                refreshWindows()
                return true
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                if (topState == TOP_OPEN && panelTouch == PT_UTIL_PAD) {
                    onUtilPadPointerDown(event)
                    return true
                }
            }

            MotionEvent.ACTION_POINTER_UP -> {
                if (topState == TOP_OPEN && panelTouch == PT_UTIL_PAD) return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (topState == TOP_OPEN && panelTouch != PT_NONE) {
                    handlePanelTouchMove(event)
                    return true
                }
                if (topState != TOP_DRAGGING) return true
                val y = event.y
                val dtMs = event.eventTime - topLastTime
                if (dtMs > 0) {
                    val inst = (y - topLastY) / (dtMs / 1000f)
                    topVelocity = topVelocity * 0.25f + inst * 0.75f
                    topLastY = y
                    topLastTime = event.eventTime
                }
                val dy = y - topDownY
                val p = GestureMath.dragTop(topDragStartProgress, dy, slopPx, screenH.toFloat())
                val crossed = p >= GestureMath.TOP_OPEN_THRESHOLD
                if (crossed && !topThresholdTicked) {
                    tickHaptic()
                    topThresholdTicked = true
                } else if (!crossed) {
                    topThresholdTicked = false
                }
                topProgress = p
                topView.topProgress = p
                topView.invalidate()
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (topState == TOP_OPEN && panelTouch != PT_NONE) {
                    handlePanelTouchUp(event, event.actionMasked == MotionEvent.ACTION_CANCEL)
                    return true
                }
                if (topState != TOP_DRAGGING) return true
                val isCancel = event.actionMasked == MotionEvent.ACTION_CANCEL
                val durationMs = event.eventTime - topDownTime
                val moved = abs(event.x - topDownX) > slopPx || abs(event.y - topDownY) > slopPx
                if (!isCancel && !moved && topProgress <= 0.001f &&
                    GestureMath.isTap(topDownX, topDownY, event.x, event.y, durationMs, slopPx)
                ) {
                    topState = TOP_IDLE
                    topProgress = 0f
                    topView.topProgress = 0f
                    topView.invalidate()
                    refreshWindows()
                    passthroughTap(event.x, event.y, fromTop = true)
                    return true
                }
                if (!isCancel) {
                    val dtMs = event.eventTime - topLastTime
                    if (dtMs > 0) {
                        val inst = (event.y - topLastY) / (dtMs / 1000f)
                        topVelocity = topVelocity * 0.25f + inst * 0.75f
                    }
                }
                val v = if (isCancel) 0f else topVelocity
                val open = if (isCancel) topProgress >= 0.5f else GestureMath.shouldOpenTop(topProgress, v, density)
                settleTop(open, if (open) (v / screenH) else 0f)
                return true
            }
        }
        return true
    }

    /* ---------- 页 0 · 性能检测台 ---------- */

    private fun handlePerfDown(dx: Float, dy: Float): Boolean {
        val lay = topView.ensurePerfLayout() ?: return false
        if (!lay.hitTest(dx, dy, hit)) return false
        panelTouch = PT_PRESS
        pressKind = PK_PAGE_HIT
        pressIndex = hit.index
        pressValue = hit.value
        setPagePress(hit.kind, hit.index, hit.value)
        return true
    }

    /* ---------- 页 1 · 全部控制 ---------- */

    private fun handleControlDown(dx: Float, dy: Float): Boolean {
        val lay = topView.ensureControlLayout() ?: return false
        if (!lay.hitTest(dx, dy, hit)) return false
        when (hit.kind) {
            ControlPageLayout.HIT_BRI_SLIDER -> {
                panelTouch = PT_BRI_SLIDER
                val r = ControlPageLayout.sliderRatio(lay.briSlider, dx)
                ui.briDragRatio = r
                sliderThumbAnim = driveFast(sliderThumbAnim, ui.sliderThumbAnim, 1f, uSliderThumb)
                system.setBrightnessChannelLive(ui.briChannel, (r * 100f).toInt())
                topView.invalidate()
                return true
            }
            ControlPageLayout.HIT_VOL_SLIDER -> {
                panelTouch = PT_VOL_SLIDER
                val r = ControlPageLayout.sliderRatio(lay.volSlider, dx)
                ui.volDragRatio = r
                sliderThumbAnim = driveFast(sliderThumbAnim, ui.sliderThumbAnim, 1f, uSliderThumb)
                system.setVolumeChannelLive(ui.volChannel, (r * 100f).toInt())
                topView.invalidate()
                return true
            }
            ControlPageLayout.HIT_MEDIA_SEEK -> {
                panelTouch = PT_MEDIA_PROGRESS
                ui.mediaSeeking = true
                ui.mediaSeekRatio = ControlPageLayout.sliderRatio(lay.mediaSeekBar, dx)
                topView.invalidate()
                return true
            }
        }
        panelTouch = PT_PRESS
        pressKind = PK_PAGE_HIT
        pressIndex = hit.index
        pressValue = hit.value
        setPagePress(hit.kind, hit.index, hit.value)
        return true
    }

    /* ---------- 页 2 · 通知中心 ---------- */

    private fun handleNotifsDown(dx: Float, dy: Float): Boolean {
        val lay = topView.ensureNotifsLayout(ui) ?: return false
        if (!lay.hitTest(dx, dy, ui.notifsScrollY, hit)) return false
        panelTouch = PT_PRESS
        pressKind = PK_PAGE_HIT
        pressIndex = hit.index
        pressValue = hit.value
        // 释放路径按 ui.pressedHitKind/pressedHitIndex 复核命中，必须同步写入
        ui.pressedHitKind = hit.kind
        ui.pressedHitIndex = hit.index
        ui.pressedHitValue = hit.value
        when (hit.kind) {
            NotifsLayout.HIT_CLEAR_ALL -> {
                ui.pressedNotifKind = NotifsPainter.PKH_HEADER
                ui.pressedNotifIndex = 1
            }
            NotifsLayout.HIT_CARD -> {
                ui.pressedNotifKind = NotifsPainter.PKH_CARD
                ui.pressedNotifIndex = hit.index
            }
            NotifsLayout.HIT_DISMISS -> {
                ui.pressedNotifKind = NotifsPainter.PKH_DISMISS
                ui.pressedNotifIndex = hit.index
            }
            NotifsLayout.HIT_GRANT -> {
                ui.pressedNotifKind = NotifsPainter.PKH_GRANT
                ui.pressedNotifIndex = 0
            }
        }
        topView.invalidate()
        return true
    }

    /* ---------- 通用按压态 / 弹层命中 ---------- */

    /** 页内任意命中块 → 通用按压态（画笔据此缩放 / 高亮）。 */
    private fun setPagePress(kind: Int, index: Int, value: Int) {
        ui.pressedHitKind = kind
        ui.pressedHitIndex = index
        ui.pressedHitValue = value
        // 命中瞬间起跑按压脉冲：0 → 1（EXPRESSIVE_FAST）
        beginPressPulse()
        topView.invalidate()
    }

    /** 弹层列表行数（只影响 MEM / WIFI / BT 的滚动上限）。 */
    private fun sheetItemCount(): Int = when (ui.activeSheet) {
        SheetLayouts.SHEET_MEM -> ui.memApps.size
        SheetLayouts.SHEET_WIFI -> state.wifiNetworks.size
        SheetLayouts.SHEET_BT -> state.btDevices.size
        else -> 0
    }

    /** 7 大模态弹层的按压命中（列表行 / 开关 / 分段 / 校准滑块 / 关闭 / 背板）。 */
    private fun handleSheetDown(dx: Float, dy: Float): Boolean {
        val type = ui.activeSheet
        if (type == SheetLayouts.SHEET_NONE) return false
        val items = sheetItemCount()
        val lay = topView.ensureSheetLayout(type, items) ?: return false
        if (!lay.hitTest(type, dx, dy, ui.sheetScrollY, items, hit)) return false
        if (hit.kind == SheetLayouts.HIT_CAL_SLIDER) {
            panelTouch = PT_SHEET_SLIDER
            pressKind = PK_PAGE_HIT
            pressIndex = hit.index
            pressValue = hit.value
            setPagePress(SheetLayouts.HIT_CAL_SLIDER, hit.index, hit.value)
            applyCalibrationDrag(hit.index, dx, lay)
            return true
        }
        panelTouch = PT_SHEET_PRESS
        pressKind = PK_PAGE_HIT
        pressIndex = hit.index
        pressValue = hit.value
        setPagePress(hit.kind, hit.index, hit.value)
        return true
    }

    /** 显示校准 4 条滑块（0/1 色温 5000..8000 K，2/3 饱和度 70..130）。 */
    private fun applyCalibrationDrag(index: Int, dx: Float, lay: SheetLayouts) {
        if (index !in lay.calSliders.indices) return
        val r = SheetLayouts.sliderRatio(lay.calSliders[index], dx)
        when (index) {
            // 量程与 HTML 设计稿 / SystemState 一致：色温 5000..7500K、饱和度 0..100%
            0 -> state.tempUpper = (5000f + 2500f * r).roundToInt()
            1 -> state.tempLower = (5000f + 2500f * r).roundToInt()
            2 -> state.satUpper = (100f * r).roundToInt()
            else -> state.satLower = (100f * r).roundToInt()
        }
        state.updateLabels()
        topView.invalidate()
    }

    private fun handleUtilityDown(dx: Float, dy: Float): Boolean {
        val lay = topView.ensureUtilityLayout(ui.utilTab) ?: return false
        val utilTop = lay.hitTop(dx, dy)
        if (utilTop != UtilityLayout.HIT_NONE) {
            panelTouch = PT_PRESS
            pressKind = PK_UTIL_MISC
            pressIndex = utilTop
            ui.utilPressedKind = when (utilTop) {
                UtilityLayout.HIT_THEME_BTN -> 11
                UtilityLayout.HIT_MOON_BTN -> 12
                else -> 1
            }
            ui.utilPressedIndex = 0
            beginPressPulse()
            topView.invalidate()
            return true
        }
        val tab = lay.hitTab(dx, dy)
        if (tab >= 0) {
            panelTouch = PT_PRESS
            pressKind = PK_UTIL_TAB
            pressIndex = tab
            ui.utilPressedKind = 1
            ui.utilPressedIndex = tab
            beginPressPulse()
            topView.invalidate()
            return true
        }
        if (ui.utilTab == 0) {
            if (!lay.hitPad(dx, dy, utilHit)) return false
            when (utilHit.kind) {
                UtilityLayout.HIT_PAD_SURFACE -> {
                    panelTouch = PT_UTIL_PAD
                    utilPadActive = true
                    utilPadPointers = 1
                    ui.utilPadActive = true
                    utilPadLastX = dx
                    utilPadLastY = dy
                    utilPadMoved = 0f
                    utilPadDownTime = SystemClock.uptimeMillis()
                    utilTwoStart = 0L
                    utilTwoMoved = 0f
                    utilMoveAccX = 0f
                    utilMoveAccY = 0f
                    startUtilRipple(dx, dy)
                    tickHaptic()
                    topView.invalidate()
                    return true
                }
                UtilityLayout.HIT_PAD_LEFT -> {
                    panelTouch = PT_PRESS
                    pressKind = PK_UTIL_ACTION
                    pressIndex = 0
                    ui.utilPressedKind = 2
                    ui.utilPressedIndex = 0
                }
                UtilityLayout.HIT_PAD_RIGHT -> {
                    panelTouch = PT_PRESS
                    pressKind = PK_UTIL_ACTION
                    pressIndex = 1
                    ui.utilPressedKind = 2
                    ui.utilPressedIndex = 1
                }
                UtilityLayout.HIT_PAD_SPEED -> {
                    val v = utilHit.value.coerceIn(0, 2)
                    panelTouch = PT_PRESS
                    pressKind = PK_UTIL_ACTION
                    pressIndex = 2 + v
                    ui.utilPressedKind = 3
                    ui.utilPressedIndex = v
                }
                UtilityLayout.HIT_PAD_NATURAL -> {
                    panelTouch = PT_PRESS
                    pressKind = PK_UTIL_ACTION
                    pressIndex = 5
                    ui.utilPressedKind = 4
                    ui.utilPressedIndex = 0
                }
                UtilityLayout.HIT_PAD_HAPTIC -> {
                    panelTouch = PT_PRESS
                    pressKind = PK_UTIL_ACTION
                    pressIndex = 6
                    ui.utilPressedKind = 4
                    ui.utilPressedIndex = 0
                }
                UtilityLayout.HIT_MID_CLICK, UtilityLayout.HIT_CENTER_PTR -> {
                    val idx = if (utilHit.kind == UtilityLayout.HIT_MID_CLICK) 0 else 1
                    panelTouch = PT_PRESS
                    pressKind = PK_UTIL_MISC
                    pressIndex = utilHit.kind
                    ui.utilPressedKind = if (idx == 0) 7 else 8
                    ui.utilPressedIndex = idx
                }
                UtilityLayout.HIT_UPPER_BACK, UtilityLayout.HIT_UPPER_HOME,
                UtilityLayout.HIT_UPPER_RECENTS, UtilityLayout.HIT_UPPER_SHOT -> {
                    panelTouch = PT_PRESS
                    pressKind = PK_UTIL_MISC
                    pressIndex = utilHit.kind
                    ui.utilPressedKind = 9
                    ui.utilPressedIndex = when (utilHit.kind) {
                        UtilityLayout.HIT_UPPER_BACK -> 0
                        UtilityLayout.HIT_UPPER_HOME -> 1
                        UtilityLayout.HIT_UPPER_RECENTS -> 2
                        else -> 3
                    }
                }
                else -> return false
            }
            beginPressPulse()
            topView.invalidate()
            return true
        }
        val kbAct = lay.hitKbAction(dx, dy)
        if (kbAct != UtilityLayout.HIT_NONE) {
            panelTouch = PT_PRESS
            pressKind = PK_UTIL_MISC
            pressIndex = kbAct
            ui.utilPressedKind = if (kbAct == UtilityLayout.HIT_KB_CLEAR) 5 else 10
            ui.utilPressedIndex = 0
            beginPressPulse()
            topView.invalidate()
            return true
        }
        val ki = lay.hitKey(dx, dy)
        if (ki >= 0) {
            panelTouch = PT_PRESS
            pressKind = PK_UTIL_KEY
            pressIndex = ki
            ui.utilPressedKind = 6
            ui.utilPressedIndex = ki
            beginPressPulse()
            topView.invalidate()
            return true
        }
        return false
    }

    private fun handlePanelTouchMove(event: MotionEvent) {
        val dx = event.x / u
        val dy = event.y / u
        when (panelTouch) {
            PT_BRI_SLIDER -> {
                val lay = topView.ensureControlLayout() ?: return
                val r = ControlPageLayout.sliderRatio(lay.briSlider, dx)
                ui.briDragRatio = r
                system.setBrightnessChannelLive(ui.briChannel, (r * 100f).toInt().coerceIn(1, 100))
                topView.invalidate()
            }
            PT_VOL_SLIDER -> {
                val lay = topView.ensureControlLayout() ?: return
                val r = ControlPageLayout.sliderRatio(lay.volSlider, dx)
                ui.volDragRatio = r
                system.setVolumeChannelLive(ui.volChannel, (r * 100f).toInt().coerceIn(0, 100))
                topView.invalidate()
            }
            PT_SHEET_SLIDER -> {
                val lay = topView.ensureSheetLayout(ui.activeSheet, sheetItemCount()) ?: return
                applyCalibrationDrag(pressIndex, dx, lay)
            }
            PT_UTIL_PAD -> handleUtilPadMove(event)
            PT_MEDIA_PROGRESS -> {
                val lay = topView.ensureControlLayout() ?: return
                ui.mediaSeekRatio = ControlPageLayout.sliderRatio(lay.mediaSeekBar, dx)
                topView.invalidate()
            }
            PT_SHEET_SCROLL -> {
                val maxS = topView.ensureSheetLayout(ui.activeSheet, sheetItemCount())?.maxScroll ?: 0f
                sheetFling.track(dy, event.eventTime)
                ui.sheetScrollY = (scrollStart + (scrollDownY - dy)).coerceIn(0f, maxS)
                topView.invalidate()
            }
            PT_PANEL -> handlePanelBlankMove(dx, dy)
            PT_SWIPE -> onPageDrag((dx - panelDownX) * PagerRules.PAGE_DRAG_FACTOR)
            PT_SCROLL -> {
                notifsFling.track(dy, event.eventTime)
                applyScroll(dy)
            }
            PT_PRESS, PT_SHEET_PRESS -> {
                val slopDesign = slopPx / u
                val rawX = dx - panelDownX
                val rawY = dy - panelDownY
                if (abs(rawX) > slopDesign || abs(rawY) > slopDesign) {
                    if (ui.activeSheet != SheetLayouts.SHEET_NONE) {
                        // 弹层内：只允许列表纵向滚动，横向一律不穿透
                        val maxS = topView.ensureSheetLayout(ui.activeSheet, sheetItemCount())?.maxScroll ?: 0f
                        if (maxS > 0f && PagerRules.shouldStartVertical(rawX, rawY)) {
                            releasePressPulse(clearNow = true)
                            panelTouch = PT_SHEET_SCROLL
                            panelAxis = 2
                            scrollDownY = panelDownY
                            scrollStart = ui.sheetScrollY
                            sheetFling.begin(panelDownY, panelDownTime)
                        } else {
                            releasePressPulse(clearNow = true)
                            panelTouch = PT_NONE
                        }
                    } else if (ui.page != PagerRules.PAGE_UTILITY && PagerRules.shouldStartHorizontal(rawX, rawY)) {
                        releasePressPulse(clearNow = true)
                        panelTouch = PT_SWIPE
                        panelAxis = 1
                        onPageDrag(rawX * PagerRules.PAGE_DRAG_FACTOR)
                    } else if (ui.page == PagerRules.PAGE_NOTIFS && PagerRules.shouldStartVertical(rawX, rawY)) {
                        releasePressPulse(clearNow = true)
                        panelTouch = PT_SCROLL
                        panelAxis = 2
                        scrollDownY = panelDownY
                        scrollStart = ui.notifsScrollY
                        notifsFling.begin(panelDownY, panelDownTime)
                        applyScroll(dy)
                    } else {
                        releasePressPulse(clearNow = true)
                        panelTouch = PT_NONE
                    }
                    topView.invalidate()
                }
            }
        }
    }

    private fun handlePanelBlankMove(dx: Float, dy: Float) {
        if (ui.activeSheet != SheetLayouts.SHEET_NONE || ui.page == PagerRules.PAGE_UTILITY) return
        val rawX = dx - panelDownX
        val rawY = dy - panelDownY
        if (panelAxis != 0) return
        if (PagerRules.shouldStartHorizontal(rawX, rawY)) {
            panelAxis = 1
            panelTouch = PT_SWIPE
            onPageDrag(rawX * PagerRules.PAGE_DRAG_FACTOR)
            return
        }
        if (ui.page == PagerRules.PAGE_NOTIFS && PagerRules.shouldStartVertical(rawX, rawY)) {
            panelAxis = 2
            panelTouch = PT_SCROLL
            scrollDownY = panelDownY
            scrollStart = ui.notifsScrollY
            notifsFling.begin(panelDownY, panelDownTime)
            applyScroll(dy)
        }
    }

    private fun handlePanelTouchUp(event: MotionEvent, cancelled: Boolean) {
        val dx = event.x / u
        val dy = event.y / u
        when (panelTouch) {
            PT_BRI_SLIDER -> {
                panelTouch = PT_NONE
                val r = ui.briDragRatio
                ui.briDragRatio = -1f
                sliderThumbAnim = driveFast(sliderThumbAnim, ui.sliderThumbAnim, 0f, uSliderThumb)
                if (!cancelled && r >= 0f) {
                    system.commitBrightnessChannel(ui.briChannel, (r * 100f).roundToInt().coerceIn(1, 100))
                }
                topView.invalidate()
            }
            PT_VOL_SLIDER -> {
                panelTouch = PT_NONE
                val r = ui.volDragRatio
                ui.volDragRatio = -1f
                sliderThumbAnim = driveFast(sliderThumbAnim, ui.sliderThumbAnim, 0f, uSliderThumb)
                if (!cancelled && r >= 0f) {
                    val pct = (r * 100f).roundToInt().coerceIn(0, 100)
                    system.setVolumeChannelLive(ui.volChannel, pct)
                    if (ui.volChannel == SystemController.VOL_LOWER) commitLowerVolume()
                }
                topView.invalidate()
            }
            PT_SHEET_SLIDER -> {
                panelTouch = PT_NONE
                if (!cancelled) {
                    system.setCalibration(state.tempUpper, state.tempLower, state.satUpper, state.satLower)
                    system.applySaturationCalibration()
                    showToast("校准已应用")
                }
                releasePressPulse(clearNow = true)
                topView.invalidate()
            }
            PT_MEDIA_PROGRESS -> {
                panelTouch = PT_NONE
                val r = ui.mediaSeekRatio
                ui.mediaSeeking = false
                if (!cancelled) mediaStore.seekToRatio(r)
                topView.invalidate()
            }
            PT_UTIL_PAD -> {
                panelTouch = PT_NONE
                endUtilPadTouch(cancelled)
            }
            PT_SWIPE -> {
                panelTouch = PT_NONE
                panelAxis = 0
                val rawX = dx - panelDownX
                ui.pageDragPx = 0f
                // 胶囊从跟手偏移无缝弹回：先回当前页，切页成功再由 goPage 改目标（继承速度）
                settleNavIndicator()
                if (cancelled) {
                    topView.invalidate()
                    return
                }
                val target = PagerRules.resolveSwipePage(ui.page, rawX)
                if (target != ui.page && ui.activeSheet == SheetLayouts.SHEET_NONE) {
                    clickHaptic()
                    goPage(target)
                } else {
                    topView.invalidate()
                }
            }
            PT_SCROLL -> {
                panelTouch = PT_NONE
                panelAxis = 0
                // 松手：按 EMA 瞬时速度启动指数摩擦惯性（≤1s 必停，碰界即止）
                notifsFling.release(ui.notifsScrollY)
                topView.invalidate()
            }
            PT_SHEET_SCROLL -> {
                panelTouch = PT_NONE
                panelAxis = 0
                sheetFling.release(ui.sheetScrollY)
                topView.invalidate()
            }
            PT_PANEL -> {
                panelTouch = PT_NONE
                panelAxis = 0
                if (cancelled) {
                    topView.invalidate()
                    return
                }
                val slopDesign = slopPx / u
                val moved = abs(dx - panelDownX) > slopDesign || abs(dy - panelDownY) > slopDesign
                if (moved) {
                    topView.invalidate()
                    return
                }
                if (ui.activeSheet != SheetLayouts.SHEET_NONE) closeSheet()
            }
            PT_SHEET_PRESS -> {
                panelTouch = PT_NONE
                val pressedKind = ui.pressedHitKind
                val pressedIndex = ui.pressedHitIndex
                // 按压索引留到脉冲弹回结束后再清（视觉上「松手 → 弹起」不瞬灭）
                releasePressPulse()
                topView.invalidate()
                if (cancelled) return
                val slopDesign = slopPx / u
                if (abs(dx - panelDownX) > slopDesign || abs(dy - panelDownY) > slopDesign) return
                val type = ui.activeSheet
                if (type == SheetLayouts.SHEET_NONE) return
                val items = sheetItemCount()
                val lay = topView.ensureSheetLayout(type, items) ?: return
                if (!lay.hitTest(type, dx, dy, ui.sheetScrollY, items, hit)) return
                if (hit.kind != pressedKind || hit.index != pressedIndex) return
                clickHaptic()
                onSheetHit(hit.kind, hit.index, hit.value)
            }
            PT_PRESS -> {
                panelTouch = PT_NONE
                val pk = pressKind
                val pressedIndex = pressIndex
                val pressedValue = pressValue
                val pressedHitKind = ui.pressedHitKind
                val pressedHitIndex = ui.pressedHitIndex
                // 先分发业务动作，脉冲 1 → 0 的弹回交给弹簧，结束回调再按代次清理按压索引
                releasePressPulse()
                topView.invalidate()
                if (cancelled) return
                val slopDesign = slopPx / u
                val moved = abs(dx - panelDownX) > slopDesign || abs(dy - panelDownY) > slopDesign
                if (moved) return
                when (pk) {
                    PK_TOPBAR -> {
                        val tb = topView.topbarLayout() ?: return
                        if (!tb.hitTest(dx, dy, hit) || hit.kind != pressedIndex) return
                        clickHaptic()
                        onTopbarHit(hit.kind, if (hit.kind == TopbarLayout.HIT_NAV) hit.value else pressedValue)
                    }
                    PK_PAGE_HIT -> when (ui.page) {
                        PagerRules.PAGE_CONTROL -> {
                            val lay = topView.ensureControlLayout() ?: return
                            if (!lay.hitTest(dx, dy, hit)) return
                            if (hit.kind != pressedHitKind || hit.index != pressedHitIndex) return
                            clickHaptic()
                            onControlHit(hit.kind, hit.index, hit.value)
                        }
                        PagerRules.PAGE_NOTIFS -> {
                            val lay = topView.ensureNotifsLayout(ui) ?: return
                            if (!lay.hitTest(dx, dy, ui.notifsScrollY, hit)) return
                            if (hit.kind != pressedHitKind || hit.index != pressedHitIndex) return
                            clickHaptic()
                            onNotifHit(hit.kind, hit.index)
                        }
                        else -> {
                            val lay = topView.ensurePerfLayout() ?: return
                            if (!lay.hitTest(dx, dy, hit)) return
                            if (hit.kind != pressedHitKind || hit.index != pressedHitIndex) return
                            clickHaptic()
                            onPerfHit(hit.kind, hit.index, hit.value)
                        }
                    }
                    PK_UTIL_TAB -> {
                        val lay = topView.ensureUtilityLayout(ui.utilTab) ?: return
                        if (lay.hitTab(dx, dy) == pressedIndex) {
                            clickHaptic()
                            setUtilTab(pressedIndex, if (pressedIndex > ui.utilTab) 1 else -1)
                        }
                    }
                    PK_UTIL_ACTION -> onUtilAction(pressedIndex, dx, dy)
                    PK_UTIL_MISC -> onUtilMisc(pressedIndex, dx, dy)
                    PK_UTIL_KEY -> {
                        val lay = topView.ensureUtilityLayout(ui.utilTab) ?: return
                        if (ui.utilTab == 1 && pressedIndex in lay.keys.indices && lay.hitKey(dx, dy) == pressedIndex) {
                            if (ui.utilHaptic) clickHaptic()
                            // 键帽柔光：松手瞬间记下键位，光晕按 EXPRESSIVE_FAST 从 1 衰减到 0
                            ui.utilLastKeyIndex = pressedIndex
                            ui.utilKeyFade = 1f
                            utilKeyFadeAnim = animEngine.to(
                                utilKeyFadeAnim, 1f, 0f, SpringPreset.EXPRESSIVE_FAST,
                                update = uUtilKeyFade,
                                end = {
                                    ui.utilKeyFade = 0f
                                    ui.utilLastKeyIndex = -1
                                    topView.invalidate()
                                },
                            )
                            handleUtilityKey(lay.keys[pressedIndex].id)
                        }
                    }
                }
            }
        }
    }

    /* ======================= 交互动作分发 ======================= */

    /** 顶栏：页导航 / 采样暂停 / 主题切换 / 关闭。 */
    private fun onTopbarHit(kind: Int, value: Int) {
        when (kind) {
            TopbarLayout.HIT_NAV -> {
                if (ui.activeSheet != SheetLayouts.SHEET_NONE) closeSheet()
                goPage(value)
                syncPerfMonitor()
            }
            TopbarLayout.HIT_SAMPLE -> {
                if (ui.page == PagerRules.PAGE_PERF) {
                    perfUserPaused = !perfUserPaused
                    ui.samplePaused = perfUserPaused
                    syncPerfMonitor()
                    showToast(if (perfUserPaused) "已暂停采样" else "已恢复实时采样")
                } else {
                    perfUserPaused = false
                    ui.samplePaused = false
                    goPage(PagerRules.PAGE_PERF)
                    syncPerfMonitor()
                    showToast("已恢复实时采样")
                }
            }
            TopbarLayout.HIT_THEME -> {
                val nextMode = if (topView.m3.isDark) Prefs.THEME_MODE_LIGHT else Prefs.THEME_MODE_DARK
                Prefs.setThemeMode(service, nextMode)
                topView.syncTheme(service)
                bottomView.syncTheme(service)
                topView.invalidate()
                bottomView.invalidate()
                showToast(if (nextMode == Prefs.THEME_MODE_DARK) "已切到深色" else "已切到浅色")
            }
            TopbarLayout.HIT_CLOSE -> {
                if (ui.activeSheet != SheetLayouts.SHEET_NONE) closeSheet() else settleTop(open = false, initialProgressVelocity = 0f)
            }
        }
    }

    /* ---------- 页 0 · 性能检测台 ---------- */

    private fun onPerfHit(kind: Int, index: Int, value: Int) {
        when (kind) {
            PerfBenchLayout.HIT_METRIC_TAB -> {
                ui.perfMetricTab = value.coerceIn(0, 1)
                perfMetricAnim = driveFast(perfMetricAnim, ui.perfMetricAnim, ui.perfMetricTab.toFloat(), uPerfMetric)
                tickHaptic()
                topView.invalidate()
            }
            PerfBenchLayout.HIT_MEM_DETAIL -> openMemSheet()
            PerfBenchLayout.HIT_THERMAL_OPEN -> openSheet(SheetLayouts.SHEET_THERMAL)
            PerfBenchLayout.HIT_PERF_SEG -> {
                perfModeAnim = driveFast(perfModeAnim, ui.perfModeAnim, value.coerceIn(0, 2).toFloat(), uPerfMode)
                system.setPerformanceMode(value)
            }
            PerfBenchLayout.HIT_FAN_SEG -> {
                fanModeAnim = driveFast(fanModeAnim, ui.fanModeAnim, fanModeToIndex(value).toFloat(), uFanMode)
                system.setFanMode(value)
            }
            PerfBenchLayout.HIT_REFRESH_SEG -> {
                refreshAnim = driveFast(refreshAnim, ui.refreshAnim, if (value >= 90) 1f else 0f, uRefresh)
                system.setRefreshHz(value)
            }
        }
    }

    /* ---------- 页 1 · 全部控制 ---------- */

    private fun onControlHit(kind: Int, index: Int, value: Int) {
        when (kind) {
            ControlPageLayout.HIT_BRI_CHANNEL -> {
                ui.briChannel = value.coerceIn(0, 2)
                briChannelAnim = driveFast(briChannelAnim, ui.briChannelAnim, ui.briChannel.toFloat(), uBriChannel)
                tickHaptic()
                topView.invalidate()
            }
            ControlPageLayout.HIT_CAL_BTN -> openSheet(SheetLayouts.SHEET_CAL)
            ControlPageLayout.HIT_VOL_CHANNEL -> {
                ui.volChannel = value.coerceIn(0, 1)
                volChannelAnim = driveFast(volChannelAnim, ui.volChannelAnim, ui.volChannel.toFloat(), uVolChannel)
                tickHaptic()
                topView.invalidate()
            }
            ControlPageLayout.HIT_MUTE -> system.toggleMute()
            ControlPageLayout.HIT_AUDIO_ROUTE -> {
                audioRouteAnim = driveFast(
                    audioRouteAnim, ui.audioRouteAnim, value.coerceIn(0, 2).toFloat(), uAudioRoute,
                )
                system.setAudioRoute(value)
            }
            ControlPageLayout.HIT_MEDIA_PREV -> onMediaControl(0)
            ControlPageLayout.HIT_MEDIA_PLAY -> onMediaControl(1)
            ControlPageLayout.HIT_MEDIA_NEXT -> onMediaControl(2)
            ControlPageLayout.HIT_QUICK_TILE -> onQuickTile(index)
            ControlPageLayout.HIT_TOOL_TILE -> onToolTile(index)
        }
    }

    /** 7 张快捷磁贴（0 Wi-Fi / 1 蓝牙 / 2 勿扰 / 3 飞行 / 4 旋转 / 5 焦点 / 6 双屏）。 */
    private fun onQuickTile(index: Int) {
        when (index) {
            ControlPageLayout.QUICK_TILE_WIFI -> {
                openSheet(SheetLayouts.SHEET_WIFI)
                system.refreshWifiDetails(triggerScan = false)
            }
            ControlPageLayout.QUICK_TILE_BT -> {
                openSheet(SheetLayouts.SHEET_BT)
                system.refreshBluetoothDetails()
            }
            ControlPageLayout.QUICK_TILE_DND -> system.toggleDnd()
            ControlPageLayout.QUICK_TILE_AIRPLANE -> system.toggleAirplane()
            ControlPageLayout.QUICK_TILE_ROTATE -> system.toggleRotate()
            ControlPageLayout.QUICK_TILE_FOCUS -> system.cycleFocusLock()
            ControlPageLayout.QUICK_TILE_DUAL -> system.setScreenMode((state.screenMode + 1) % 3)
        }
        if (topState == TOP_OPEN) syncQuickTileAnimations(animate = true)
    }

    /** 8 个工具磁贴（0 截屏 / 1 录屏 / 2 校准 / 3 触控板 / 4 键盘 / 5 最近任务 / 6 抽屉 / 7 设置）。 */
    private fun onToolTile(index: Int) {
        when (index) {
            ControlPageLayout.TOOL_SHOT -> openSheet(SheetLayouts.SHEET_SHOT)
            ControlPageLayout.TOOL_RECORD -> openSheet(SheetLayouts.SHEET_RECORD)
            ControlPageLayout.TOOL_CAL -> openSheet(SheetLayouts.SHEET_CAL)
            ControlPageLayout.TOOL_TOUCHPAD -> {
                goPage(PagerRules.PAGE_UTILITY, utilTabOverride = 0)
            }
            ControlPageLayout.TOOL_KEYBOARD -> {
                goPage(PagerRules.PAGE_UTILITY, utilTabOverride = 1)
            }
            ControlPageLayout.TOOL_RECENTS -> {
                settleTop(open = false, initialProgressVelocity = 0f)
                mainHandler.postDelayed({ firedRecents() }, 240L)
            }
            ControlPageLayout.TOOL_DRAWER -> {
                settleTop(open = false, initialProgressVelocity = 0f)
                mainHandler.postDelayed({ openDrawer() }, 240L)
            }
            ControlPageLayout.TOOL_SETTINGS -> openSettingsActivity()
        }
    }

    /* ---------- 页 2 · 通知中心 ---------- */

    private fun onNotifHit(kind: Int, index: Int) {
        when (kind) {
            NotifsLayout.HIT_SETTINGS -> {
                settleTop(open = false, initialProgressVelocity = 0f)
                mainHandler.postDelayed({ openSettingsSection(6) }, 260L)
            }
            NotifsLayout.HIT_CLEAR_ALL -> clearAllNotifs()
            NotifsLayout.HIT_CARD -> onNotifCard(index)
            NotifsLayout.HIT_DISMISS -> onNotifDismiss(index)
            NotifsLayout.HIT_GRANT -> onNotifGrant()
            NotifsLayout.HIT_DND_SWITCH -> system.toggleDnd()
            NotifsLayout.HIT_MUTE_SWITCH -> system.toggleMute()
            NotifsLayout.HIT_RETURN_PERF -> goPage(PagerRules.PAGE_PERF)
        }
    }

    /** 打开设置页；DEBUG 下直达指定分区（Release 无该 extra，落到默认分区）。 */
    private fun openSettingsSection(section: Int) {
        val comp = "${service.packageName}/.MainActivity"
        // MainActivity 的 extra 常量是私有的（DEBUG 深链协议），此处按字符串直传
        val extra = if (BuildConfig.DEBUG) " --ei debug_section $section" else ""
        Shell.exec("am start --display $displayId -n $comp$extra") { r ->
            if (!r.ok) {
                runCatching {
                    service.startActivity(
                        Intent(service, MainActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            .apply { if (BuildConfig.DEBUG) putExtra("debug_section", section) }
                    )
                }.onFailure { showToast("无法打开设置") }
            }
        }
    }

    /* ======================= 7 大模态弹层 ======================= */

    /** 打开模态弹层：弹簧把 [PanelUiState.sheetAnim] 0 → 1。 */
    private fun openSheet(type: Int) {
        if (type == SheetLayouts.SHEET_NONE) return
        ui.activeSheet = type
        ui.sheetScrollY = 0f
        ui.sheetAnim = 0f
        panelTouch = PT_NONE
        sheetFling.stop()
        releasePressPulse(clearNow = true)
        topView.ensureSheetLayout(type, sheetItemCount())
        sheetAnimRef?.let { animEngine.cancel(it) }
        // 弹层内所有开关/分段先静默 seed 到当前状态，再让卡片有弹性地升起
        seedSheetMotionState()
        val anim = animEngine.animate(
            start = 0f,
            target = 1f,
            preset = SpringPreset.EXPRESSIVE_SPATIAL,
            update = { v ->
                ui.sheetAnim = v.coerceIn(0f, 1f)
                topView.invalidate()
            },
            end = {
                sheetAnimRef = null
                ui.sheetAnim = 1f
                topView.invalidate()
            },
        )
        sheetAnimRef = if (anim.isActive) anim else null
        topView.invalidate()
    }

    /** 关闭弹层：弹簧回 0 后才清空 `activeSheet`（避免卡片闪没）。 */
    private fun closeSheet() {
        if (ui.activeSheet == SheetLayouts.SHEET_NONE) return
        panelTouch = PT_NONE
        sheetFling.stop()
        releasePressPulse(clearNow = true)
        sheetAnimRef?.let { animEngine.cancel(it) }
        val anim = animEngine.animate(
            start = ui.sheetAnim,
            target = 0f,
            preset = SpringPreset.CRITICAL,
            update = { v ->
                ui.sheetAnim = v.coerceIn(0f, 1f)
                topView.invalidate()
            },
            end = {
                sheetAnimRef = null
                ui.sheetAnim = 0f
                ui.activeSheet = SheetLayouts.SHEET_NONE
                ui.sheetScrollY = 0f
                topView.invalidate()
            },
        )
        sheetAnimRef = if (anim.isActive) anim else null
    }

    /** 内存弹层：先开面板，再异步读取运行应用（加载完成自动勾选可清理项）。 */
    private fun openMemSheet() {
        ui.memWhitelistPkgs.clear()
        ui.memWhitelistPkgs.addAll(Prefs.memWhitelist(service))
        ui.memSelectedPkgs.clear()
        ui.memApps = emptyList()
        ui.memLoading = true
        openSheet(SheetLayouts.SHEET_MEM)
        processManager.loadRunningApps { list ->
            mainHandler.post {
                ui.memApps = list
                ui.memLoading = false
                ui.memSelectedPkgs.clear()
                for (app in list) {
                    if (app.cleanable && app.packageName !in ui.memWhitelistPkgs) {
                        ui.memSelectedPkgs.add(app.packageName)
                    }
                }
                if (ui.activeSheet == SheetLayouts.SHEET_MEM) {
                    topView.ensureSheetLayout(SheetLayouts.SHEET_MEM, list.size)
                }
                topView.invalidate()
            }
        }
    }

    /** 弹层点击动作分发。 */
    private fun onSheetHit(kind: Int, index: Int, value: Int) {
        val type = ui.activeSheet
        if (type == SheetLayouts.SHEET_NONE) return
        when (kind) {
            SheetLayouts.HIT_BACKDROP, SheetLayouts.HIT_CLOSE -> closeSheet()
            SheetLayouts.HIT_ROW -> onSheetRow(type, index)
            SheetLayouts.HIT_LOCK -> toggleMemLock(index)
            SheetLayouts.HIT_SELECT_ALL -> toggleMemSelectAll()
            SheetLayouts.HIT_SELECT_NONE -> {
                ui.memSelectedPkgs.clear()
                tickHaptic()
                topView.invalidate()
            }
            SheetLayouts.HIT_CLEAN_NOW -> cleanSelectedApps()
            SheetLayouts.HIT_MASTER_SWITCH -> when (type) {
                SheetLayouts.SHEET_WIFI -> {
                    val next = !state.wifiOn
                    sheetWifiAnim = driveFast(sheetWifiAnim, ui.sheetWifiSwitchAnim, if (next) 1f else 0f, uSheetWifi)
                    system.setWifiEnabled(next)
                }
                SheetLayouts.SHEET_BT -> {
                    val next = !state.btOn
                    sheetBtAnim = driveFast(sheetBtAnim, ui.sheetBtSwitchAnim, if (next) 1f else 0f, uSheetBt)
                    system.setBluetoothEnabled(next)
                }
            }
            SheetLayouts.HIT_REFRESH -> when (type) {
                SheetLayouts.SHEET_WIFI -> system.refreshWifiDetails(triggerScan = true)
                SheetLayouts.SHEET_BT -> system.refreshBluetoothDetails()
            }
            SheetLayouts.HIT_SYS_SETTINGS -> when (type) {
                SheetLayouts.SHEET_WIFI -> system.openSystemWifiSettings()
                else -> system.openSystemBluetoothSettings()
            }
            SheetLayouts.HIT_PAIR -> system.openSystemBluetoothSettings()
            SheetLayouts.HIT_DISCONNECT -> system.disconnectWifi()
            SheetLayouts.HIT_ZONE_CARD -> tickHaptic()
            SheetLayouts.HIT_FAN_SEG -> {
                fanModeAnim = driveFast(fanModeAnim, ui.fanModeAnim, fanModeToIndex(value).toFloat(), uFanMode)
                system.setFanMode(value)
            }
            SheetLayouts.HIT_SHOT_TARGET -> takeScreenshotTarget(index)
            SheetLayouts.HIT_COPY_SWITCH -> {
                val next = !state.shotCopyClipboard
                state.shotCopyClipboard = next
                Prefs.setBool(service, Prefs.KEY_SHOT_COPY_CLIPBOARD, next)
                sheetShotCopyAnim = driveFast(
                    sheetShotCopyAnim, ui.sheetShotCopyAnim, if (next) 1f else 0f, uSheetShotCopy,
                )
                system.setShotCopyClipboard(next)
                showToast(if (next) "截屏后复制到剪贴板" else "截屏不复制")
            }
            SheetLayouts.HIT_REC_TARGET -> {
                sheetRecTargetAnim = driveFast(
                    sheetRecTargetAnim, ui.sheetRecTargetAnim, index.coerceIn(0, 2).toFloat(), uSheetRecTarget,
                )
                system.setRecordTarget(index)
            }
            SheetLayouts.HIT_REC_FPS -> {
                sheetRecFpsAnim = driveFast(sheetRecFpsAnim, ui.sheetRecFpsAnim, if (value >= 50) 1f else 0f, uSheetRecFps)
                system.setRecordFps(value)
            }
            SheetLayouts.HIT_REC_INTERNAL -> {
                val next = !state.recordInternal
                sheetRecInternalAnim = driveFast(
                    sheetRecInternalAnim, ui.sheetRecInternalAnim, if (next) 1f else 0f, uSheetRecInternal,
                )
                system.setRecordInternal(next)
            }
            SheetLayouts.HIT_REC_MIC -> {
                val next = !state.recordMic
                sheetRecMicAnim = driveFast(sheetRecMicAnim, ui.sheetRecMicAnim, if (next) 1f else 0f, uSheetRecMic)
                system.setRecordMic(next)
            }
            SheetLayouts.HIT_REC_START -> {
                closeSheet()
                settleTop(open = false, initialProgressVelocity = 0f)
                mainHandler.postDelayed({ system.startRecordingPlaceholder() }, 320L)
            }
            SheetLayouts.HIT_REC_DONE -> closeSheet()
            SheetLayouts.HIT_CAL_RESET -> {
                system.resetDisplayDefaults()
                showToast("已恢复显示默认值")
            }
            SheetLayouts.HIT_CAL_DONE -> closeSheet()
        }
    }

    /** MEM / WIFI / BT 的列表行点击。 */
    private fun onSheetRow(type: Int, index: Int) {
        when (type) {
            SheetLayouts.SHEET_MEM -> {
                val app = ui.memApps.getOrNull(index) ?: return
                if (!app.cleanable) {
                    showToast("${app.label} · 前台或系统核心，已跳过")
                    return
                }
                if (ui.memSelectedPkgs.contains(app.packageName)) {
                    ui.memSelectedPkgs.remove(app.packageName)
                } else {
                    ui.memSelectedPkgs.add(app.packageName)
                }
                topView.invalidate()
            }
            SheetLayouts.SHEET_WIFI -> {
                val net = state.wifiNetworks.getOrNull(index) ?: return
                if (net.connected) {
                    showToast("已连接 ${net.ssid}")
                } else if (net.secured && net.bssid.isNotEmpty()) {
                    showToast("需要密码 · 已打开系统 Wi-Fi 设置")
                    system.connectSavedWifi(net.ssid)
                } else {
                    system.connectSavedWifi(net.ssid)
                }
            }
            SheetLayouts.SHEET_BT -> {
                val dev = state.btDevices.getOrNull(index) ?: return
                showToast(if (dev.connected) "${dev.name} 已连接" else "已打开系统蓝牙设置配对 ${dev.name}")
                if (!dev.connected) system.openSystemBluetoothSettings()
            }
        }
    }

    /** 白名单（锁定）开关：写入 Prefs 并从待清理集合移除。 */
    private fun toggleMemLock(index: Int) {
        val app = ui.memApps.getOrNull(index) ?: return
        val locked = ui.memWhitelistPkgs.contains(app.packageName)
        if (locked) {
            ui.memWhitelistPkgs.remove(app.packageName)
            Prefs.removeMemWhitelist(service, app.packageName)
        } else {
            ui.memWhitelistPkgs.add(app.packageName)
            Prefs.addMemWhitelist(service, app.packageName)
            ui.memSelectedPkgs.remove(app.packageName)
        }
        tickHaptic()
        topView.invalidate()
    }

    /** 全选 / 取消全选（只针对未锁定的可清理后台）。 */
    private fun toggleMemSelectAll() {
        val candidates = ui.memApps.filter { it.cleanable && it.packageName !in ui.memWhitelistPkgs }
        if (candidates.isEmpty()) {
            showToast("没有可清理的后台应用")
            return
        }
        val allSelected = candidates.all { ui.memSelectedPkgs.contains(it.packageName) }
        if (allSelected) {
            for (app in candidates) ui.memSelectedPkgs.remove(app.packageName)
        } else {
            for (app in candidates) ui.memSelectedPkgs.add(app.packageName)
        }
        tickHaptic()
        topView.invalidate()
    }

    /** 一键清理选中的后台应用（真实 `am kill`），完成后 toast 并刷新列表。 */
    private fun cleanSelectedApps() {
        val targets = ui.memApps
            .filter { ui.memSelectedPkgs.contains(it.packageName) && it.packageName !in ui.memWhitelistPkgs }
            .map { it.packageName }
        if (targets.isEmpty()) {
            showToast("请先勾选要清理的应用")
            return
        }
        ui.memLoading = true
        topView.invalidate()
        processManager.cleanBackgroundApps(targets, ui.memWhitelistPkgs) { cleaned, freedMb ->
            mainHandler.post {
                ui.memSelectedPkgs.clear()
                showToast(
                    if (cleaned > 0) "已清理 $cleaned 个应用 · 释放 ${freedMb.roundToInt()}MB"
                    else "没有可清理的应用"
                )
                processManager.loadRunningApps { list ->
                    mainHandler.post {
                        ui.memApps = list
                        ui.memLoading = false
                        if (ui.activeSheet == SheetLayouts.SHEET_MEM) {
                            topView.ensureSheetLayout(SheetLayouts.SHEET_MEM, list.size)
                        }
                        topView.invalidate()
                    }
                }
            }
        }
    }

    /** 截屏目标（0 上屏 / 1 下屏 / 2 双屏拼接）：先收面板再延时截取，避开覆盖层本身。 */
    private fun takeScreenshotTarget(index: Int) {
        closeSheet()
        settleTop(open = false, initialProgressVelocity = 0f)
        mainHandler.postDelayed({
            hideForScreenshot = true
            refreshWindows()
            mainHandler.postDelayed({
                system.takeScreenshot(index, state.shotCopyClipboard) {
                    hideForScreenshot = false
                    refreshWindows()
                }
            }, 70L)
        }, 220L)
    }

    /* ======================= 性能采样生命周期 ======================= */

    /**
     * 采样闸门：只有「面板展开 + 停在性能台 + 用户没手动暂停」才实时采样。
     *
     * 其余情况停止（用户手动暂停时转为 `pause()`，保留曲线与暂停态）。
     */
    private fun syncPerfMonitor() {
        if (BuildConfig.DEBUG && debugDemoPerfActive) {
            perfMonitor.stop()
            return
        }
        val onPerf = topState == TOP_OPEN && ui.page == PagerRules.PAGE_PERF
        if (onPerf && !perfUserPaused) {
            perfMonitor.start(ui.perfIntervalMs, ui.thermalWarnC)
        } else if (perfUserPaused && onPerf) {
            perfMonitor.pause()
        } else {
            perfMonitor.stop()
        }
    }

    private fun settleTop(open: Boolean, initialProgressVelocity: Float) {
        if (!open) resetControlView()
        topTargetOpen = open
        topAnim?.let { animEngine.cancel(it) }
        val start = topProgress
        val target = if (open) 1f else 0f
        if (open) {
            topState = TOP_OPEN
            // 面板打开前同步一次主题与偏好：系统日夜模式 / 设置页色板变更立刻生效
            topView.syncTheme(service)
            bottomView.syncTheme(service)
            ui.thermalWarnC = Prefs.thermalWarnC(service)
            ui.perfIntervalMs = Prefs.perfIntervalMs(service)
            ui.memWhitelistPkgs.clear()
            ui.memWhitelistPkgs.addAll(Prefs.memWhitelist(service))
            state.shotCopyClipboard = Prefs.shotCopyClipboard(service)
            syncQuickTileAnimations(animate = false)
            // 尊重系统「移除动画」：先同步 scale，再按当前状态静默 seed 一次，首帧指示器不错位
            syncMotionScale()
            system.onPanelOpening()
            syncQuickTileAnimations(animate = true)
            seedPanelMotionState()
            topView.invalidate()
            mediaStore.startListening()
            syncPerfMonitor()
        } else {
            topState = TOP_SETTLING
            perfMonitor.stop()
        }
        val anim = animEngine.animate(
            start = start,
            target = target,
            preset = if (open) SpringPreset.STANDARD else SpringPreset.CRITICAL,
            initialVelocity = initialProgressVelocity,
            update = { value ->
                val c = value.coerceIn(0f, 1f)
                topProgress = c
                topView.topProgress = c
                topView.invalidate()
            },
            end = {
                topAnim = null
                topProgress = target
                topView.topProgress = target
                topView.invalidate()
                if (open) {
                    topState = TOP_OPEN
                } else {
                    topState = TOP_IDLE
                    system.stopClock()
                    mediaStore.stopListening()
                    perfMonitor.stop()
                }
                refreshWindows()
            },
        )
        topAnim = if (anim.isActive) anim else null
        refreshWindows()
        topView.invalidate()
    }

    private fun resetControlView() {
        pageAnim?.let { animEngine.cancel(it) }
        pageAnim = null
        utilTabAnim?.let { animEngine.cancel(it) }
        utilTabAnim = null
        utilRippleAnim?.let { animEngine.cancel(it) }
        utilRippleAnim = null
        sheetAnimRef?.let { animEngine.cancel(it) }
        sheetAnimRef = null
        ui.page = 0
        ui.pageFrom = 0
        ui.pageDragPx = 0f
        ui.pageAnim = 1f
        ui.pageAnimating = false
        ui.utilTab = 0
        ui.utilTabFrom = 0
        ui.utilTabDir = 1
        ui.utilTabAnim = 1f
        ui.utilTabAnimating = false
        ui.utilText = ""
        ui.utilShift = false
        ui.utilCaps = false
        ui.utilCtrl = false
        ui.utilAlt = false
        ui.utilPadActive = false
        ui.utilPadRippleAnim = 1f
        ui.utilPressedKind = 0
        ui.utilPressedIndex = -1
        utilPadActive = false
        utilPadPointers = 0
        InputBridge.stop()
        ui.activeSheet = SheetLayouts.SHEET_NONE
        ui.sheetAnim = 0f
        ui.sheetScrollY = 0f
        ui.memApps = emptyList()
        ui.memLoading = false
        ui.memSelectedPkgs.clear()
        ui.notifsScrollY = 0f
        ui.mediaSeeking = false
        ui.mediaSeekRatio = 0f
        ui.briDragRatio = -1f
        ui.volDragRatio = -1f
        ui.pressedNotifKind = 0
        ui.pressedNotifIndex = -1
        ui.pressedMedia = -1
        ui.pressedNav = -1
        ui.pressedSample = false
        ui.pressedTheme = false
        ui.pressedClose = false
        ui.pressedHitKind = 0
        ui.pressedHitIndex = -1
        ui.pressedHitValue = 0
        panelAxis = 0
        pressKind = PK_NONE
        pressIndex = -1
        pressValue = 0
        // 收起完成：停掉全部惯性滚动与弹簧，回到严格静止（零帧开销）
        notifsFling.stop()
        sheetFling.stop()
        cancelMotionSlots()
        ui.pressPulse = 0f
        ui.pressAnim = 0f
        ui.sliderThumbAnim = 0f
    }

    private fun settlePageAnimations() {
        if (ui.pageAnimating) {
            pageAnim?.let { animEngine.cancel(it) }
            pageAnim = null
            ui.pageAnim = 1f
            ui.pageAnimating = false
        }
        if (ui.sheetAnim < 0.999f && ui.activeSheet != SheetLayouts.SHEET_NONE) {
            ui.sheetAnim = 1f
        }
        if (ui.utilTabAnimating) {
            utilTabAnim?.let { animEngine.cancel(it) }
            utilTabAnim = null
            ui.utilTabFrom = ui.utilTab
            ui.utilTabAnim = 1f
            ui.utilTabAnimating = false
        }
        ui.pageDragPx = 0f
        settleNavIndicator()
    }

    private fun clearPressState() {
        pressKind = PK_NONE
        pressIndex = -1
        pressValue = 0
        ui.pressedMedia = -1
        ui.pressedNotifKind = 0
        ui.pressedNotifIndex = -1
        ui.utilPressedKind = 0
        ui.utilPressedIndex = -1
        ui.pressedHitKind = 0
        ui.pressedHitIndex = -1
        ui.pressedHitValue = 0
        ui.pressPulse = 0f
        ui.pressedNav = -1
        ui.pressedSample = false
        ui.pressedTheme = false
        ui.pressedClose = false
    }

    /**
     * 切到指定页（0 性能台 / 1 全部控制 / 2 通知 / 3 实用工具）。
     * [utilTabOverride] ≥ 0 时直接落到该实用工具分页（0 触控板 / 1 软键盘）。
     */
    private fun goPage(n: Int, utilTabOverride: Int = -1) {
        val target = PagerRules.clampPage(n)
        if (target == ui.page && utilTabOverride < 0) {
            syncPerfMonitor()
            return
        }
        if (ui.page == PagerRules.PAGE_UTILITY && target != PagerRules.PAGE_UTILITY) InputBridge.stop()
        if (ui.activeSheet != SheetLayouts.SHEET_NONE) closeSheet()
        val old = ui.page
        pageAnim?.let { animEngine.cancel(it) }
        pageAnim = null
        ui.pageFrom = old
        ui.page = target
        ui.pageDragPx = 0f
        ui.pageAnim = 0f
        ui.pageAnimating = true
        driveNavIndicator(target)
        clearPressState()
        when (target) {
            PagerRules.PAGE_PERF -> {
                topView.ensurePerfLayout()
                refreshBgTaskCount()
            }
            PagerRules.PAGE_CONTROL -> {
                topView.ensureControlLayout()
                syncQuickTileAnimations(animate = false)
            }
            PagerRules.PAGE_NOTIFS -> {
                ui.notifsScrollY = 0f
                topView.ensureNotifsLayout(ui)
                refreshNotifsPage()
            }
            PagerRules.PAGE_UTILITY -> {
                loadUtilPrefs()
                val tab = if (utilTabOverride >= 0) utilTabOverride.coerceIn(0, 1) else 0
                ui.utilTab = tab
                ui.utilTabFrom = tab
                ui.utilTabPos = tab.toFloat()
                ui.utilTabDir = 1
                ui.utilTabAnim = 1f
                ui.utilTabAnimating = false
                ui.utilText = ""
                ui.utilShift = false
                ui.utilCaps = false
                ui.utilCtrl = false
                ui.utilAlt = false
                ui.utilPadActive = false
                ui.utilPadRippleAnim = 1f
                utilPadActive = false
                utilPadPointers = 0
                topView.ensureUtilityLayout(ui.utilTab)
                InputBridge.prewarm()
            }
        }
        val anim = animEngine.animate(
            start = 0f,
            target = 1f,
            preset = SpringPreset.CRITICAL,
            update = { v ->
                ui.pageAnim = v.coerceIn(0f, 1f)
                topView.invalidate()
            },
            end = {
                pageAnim = null
                ui.pageAnim = 1f
                ui.pageAnimating = false
                topView.invalidate()
                syncPerfMonitor()
            },
        )
        pageAnim = if (anim.isActive) anim else null
        topView.invalidate()
        syncPerfMonitor()
    }

    /* ======================= 实用工具（触控板 / 键盘） ======================= */

    private fun loadUtilPrefs() {
        ui.utilSpeed = Prefs.getInt(service, Prefs.KEY_UTIL_SPEED, 1).coerceIn(0, 2)
        ui.utilNatural = Prefs.getBool(service, Prefs.KEY_UTIL_NATURAL, true)
        ui.utilHaptic = Prefs.getBool(service, Prefs.KEY_UTIL_HAPTIC, true)
    }

    private fun utilSpeedFactor(): Float = when (ui.utilSpeed) {
        0 -> 0.65f
        2 -> 1.5f
        else -> 1f
    }

    private fun startUtilRipple(x: Float, y: Float) {
        ui.utilPadRippleX = x
        ui.utilPadRippleY = y
        ui.utilPadRippleAnim = 0f
        utilRippleAnim?.let { animEngine.cancel(it) }
        val anim = animEngine.animate(
            start = 0f,
            target = 1f,
            preset = SpringPreset.CRITICAL,
            update = { v ->
                ui.utilPadRippleAnim = v.coerceIn(0f, 1f)
                topView.invalidate()
            },
            end = {
                utilRippleAnim = null
                ui.utilPadRippleAnim = 1f
                topView.invalidate()
            },
        )
        utilRippleAnim = if (anim.isActive) anim else null
        topView.invalidate()
    }

    private fun onUtilPadPointerDown(event: MotionEvent) {
        if (utilPadPointers < 2) {
            utilPadPointers = 2
            utilTwoStart = SystemClock.uptimeMillis()
            utilTwoMoved = 0f
            val n = minOf(event.pointerCount, 2)
            var sum = 0f
            for (i in 0 until n) sum += event.getY(i) / u
            utilPadLastY = sum / n.coerceAtLeast(1)
        }
    }

    private fun handleUtilPadMove(event: MotionEvent) {
        val pc = event.pointerCount
        if (pc >= 2) {
            val n = minOf(pc, 2)
            if (utilPadPointers < 2) {
                utilPadPointers = 2
                utilTwoStart = SystemClock.uptimeMillis()
                utilTwoMoved = 0f
                var initSum = 0f
                for (i in 0 until n) initSum += event.getY(i) / u
                utilPadLastY = initSum / n
                return
            }
            var sum = 0f
            for (i in 0 until n) sum += event.getY(i) / u
            val avg = sum / n
            val d = avg - utilPadLastY
            utilPadLastY = avg
            if (abs(d) > 0.01f) {
                utilTwoMoved += abs(d)
                val v = d * 0.09f * (if (ui.utilNatural) 1f else -1f)
                InputBridge.scroll(v)
            }
            return
        }
        if (utilPadPointers >= 2) return
        val px = event.getX(0) / u
        val py = event.getY(0) / u
        val rdx = px - utilPadLastX
        val rdy = py - utilPadLastY
        utilPadLastX = px
        utilPadLastY = py
        utilPadMoved += abs(rdx) + abs(rdy)
        val k = 1.9f * utilSpeedFactor()
        utilMoveAccX += rdx * k
        utilMoveAccY += rdy * k
        val ix = utilMoveAccX.toInt()
        val iy = utilMoveAccY.toInt()
        if (ix != 0 || iy != 0) {
            utilMoveAccX -= ix
            utilMoveAccY -= iy
            InputBridge.moveBy(ix.toFloat(), iy.toFloat())
        }
    }

    private fun endUtilPadTouch(cancelled: Boolean) {
        val wasTwo = utilPadPointers >= 2
        val now = SystemClock.uptimeMillis()
        val dur = now - utilPadDownTime
        val twoDur = if (utilTwoStart > 0L) now - utilTwoStart else Long.MAX_VALUE
        val moved = utilPadMoved
        val twoMoved = utilTwoMoved
        utilPadActive = false
        utilPadPointers = 0
        ui.utilPadActive = false
        topView.invalidate()
        if (cancelled) return
        if (wasTwo) {
            if (twoMoved < 18f && twoDur < 380L) {
                if (ui.utilHaptic) confirmHaptic()
                InputBridge.click(1)
            }
        } else {
            if (moved < 12f && dur < 320L) {
                if (ui.utilHaptic) clickHaptic()
                InputBridge.click(0)
            }
        }
    }

    private fun onUtilAction(action: Int, dx: Float, dy: Float) {
        val lay = topView.ensureUtilityLayout(ui.utilTab) ?: return
        when (action) {
            0, 1 -> {
                if (ui.utilTab != 0) return
                if (!lay.hitPad(dx, dy, utilHit)) return
                val want = if (action == 0) UtilityLayout.HIT_PAD_LEFT else UtilityLayout.HIT_PAD_RIGHT
                if (utilHit.kind != want) return
                if (ui.utilHaptic) clickHaptic()
                InputBridge.click(action)
            }
            2, 3, 4 -> {
                val v = action - 2
                if (ui.utilTab != 0) return
                if (!lay.hitPad(dx, dy, utilHit)) return
                if (utilHit.kind != UtilityLayout.HIT_PAD_SPEED || utilHit.value != v) return
                if (ui.utilHaptic) clickHaptic()
                ui.utilSpeed = v
                utilSpeedAnim = driveFast(utilSpeedAnim, ui.utilSpeedAnim, v.toFloat(), uUtilSpeed)
                Prefs.setInt(service, Prefs.KEY_UTIL_SPEED, v)
                showToast("指针速度 · " + when (v) { 0 -> "慢"; 2 -> "快"; else -> "标准" })
                topView.invalidate()
            }
            5 -> {
                if (ui.utilTab != 0) return
                if (!lay.hitPad(dx, dy, utilHit) || utilHit.kind != UtilityLayout.HIT_PAD_NATURAL) return
                if (ui.utilHaptic) clickHaptic()
                ui.utilNatural = !ui.utilNatural
                utilNaturalAnim = driveFast(
                    utilNaturalAnim, ui.utilNaturalAnim, if (ui.utilNatural) 1f else 0f, uUtilNatural,
                )
                Prefs.setBool(service, Prefs.KEY_UTIL_NATURAL, ui.utilNatural)
                showToast("自然滚动 · " + if (ui.utilNatural) "开启" else "关闭")
                topView.invalidate()
            }
            6 -> {
                if (ui.utilTab != 0) return
                if (!lay.hitPad(dx, dy, utilHit) || utilHit.kind != UtilityLayout.HIT_PAD_HAPTIC) return
                ui.utilHaptic = !ui.utilHaptic
                utilHapticAnim = driveFast(
                    utilHapticAnim, ui.utilHapticAnim, if (ui.utilHaptic) 1f else 0f, uUtilHaptic,
                )
                Prefs.setBool(service, Prefs.KEY_UTIL_HAPTIC, ui.utilHaptic)
                if (ui.utilHaptic) clickHaptic()
                showToast("点击反馈 · " + if (ui.utilHaptic) "开启" else "关闭")
                topView.invalidate()
            }
            7 -> {
                if (ui.utilTab != 1 || !lay.kbClear.contains(dx, dy)) return
                if (ui.utilHaptic) clickHaptic()
                clearUtilityInput()
                showToast("输入已清空")
                topView.invalidate()
            }
        }
    }

    /** 实用工具页新增按钮：顶栏主题/主题色/返回、中键、指针居中、上屏快捷导航、键盘发送/清空。 */
    private fun onUtilMisc(kind: Int, dx: Float, dy: Float) {
        val lay = topView.ensureUtilityLayout(ui.utilTab) ?: return
        when (kind) {
            UtilityLayout.HIT_THEME_BTN, UtilityLayout.HIT_MOON_BTN -> {
                val nextMode = if (topView.m3.isDark) Prefs.THEME_MODE_LIGHT else Prefs.THEME_MODE_DARK
                if (kind == UtilityLayout.HIT_THEME_BTN) {
                    val cur = topView.m3.paletteId
                    val list = com.sour.duoglide.overlay.M3Palettes.ALL
                    val next = list[(list.indexOfFirst { it.id == cur } + 1) % list.size]
                    Prefs.setPaletteId(service, next.id)
                    topView.syncTheme(service)
                    bottomView.syncTheme(service)
                    topView.invalidate()
                    bottomView.invalidate()
                    showToast("已切换主题色：" + next.name)
                } else {
                    Prefs.setThemeMode(service, nextMode)
                    topView.syncTheme(service)
                    bottomView.syncTheme(service)
                    topView.invalidate()
                    bottomView.invalidate()
                    showToast(if (nextMode == Prefs.THEME_MODE_DARK) "已切换到深色" else "已切换到浅色")
                }
            }
            UtilityLayout.HIT_BACK_CONSOLE -> goPage(PagerRules.PAGE_CONTROL)
            UtilityLayout.HIT_MID_CLICK -> {
                if (!lay.midBtn.contains(dx, dy)) return
                if (ui.utilHaptic) clickHaptic()
                InputBridge.click(2)
                showToast("已发送中键点击")
            }
            UtilityLayout.HIT_CENTER_PTR -> {
                if (!lay.centerBtn.contains(dx, dy)) return
                if (ui.utilHaptic) clickHaptic()
                InputBridge.moveBy(-4000f, -4000f)
                InputBridge.moveBy(960f, 540f)
                showToast("指针已居中")
            }
            UtilityLayout.HIT_UPPER_BACK -> {
                if (!lay.upperBack.contains(dx, dy)) return
                if (ui.utilHaptic) clickHaptic()
                InputBridge.key(KeyEvent.KEYCODE_BACK)
                showToast("已发送上屏返回")
            }
            UtilityLayout.HIT_UPPER_HOME -> {
                if (!lay.upperHome.contains(dx, dy)) return
                if (ui.utilHaptic) clickHaptic()
                InputBridge.key(KeyEvent.KEYCODE_HOME)
                showToast("已发送上屏主页")
            }
            UtilityLayout.HIT_UPPER_RECENTS -> {
                if (!lay.upperRecents.contains(dx, dy)) return
                if (ui.utilHaptic) clickHaptic()
                InputBridge.key(KeyEvent.KEYCODE_APP_SWITCH)
                showToast("已打开上屏多任务")
            }
            UtilityLayout.HIT_UPPER_SHOT -> {
                if (!lay.upperShot.contains(dx, dy)) return
                if (ui.utilHaptic) clickHaptic()
                settleTop(open = false, initialProgressVelocity = 0f)
                mainHandler.postDelayed({ system.takeScreenshot(0, state.shotCopyClipboard) }, 260L)
            }
            UtilityLayout.HIT_KB_SEND -> {
                if (ui.utilTab != 1 || !lay.kbSend.contains(dx, dy)) return
                if (ui.utilHaptic) clickHaptic()
                handleUtilityKey("ENTER")
            }
            UtilityLayout.HIT_KB_CLEAR -> {
                if (ui.utilTab != 1 || !lay.kbClear.contains(dx, dy)) return
                if (ui.utilHaptic) clickHaptic()
                clearUtilityInput()
                showToast("输入已清空")
                topView.invalidate()
            }
        }
    }

    private fun clearUtilityInput() {
        ui.utilText = ""
        ui.utilShift = false
        ui.utilCaps = false
        ui.utilCtrl = false
        ui.utilAlt = false
    }

    private fun handleUtilityKey(id: String) {
        when (id) {
            "SHIFT" -> { ui.utilShift = !ui.utilShift; topView.invalidate(); return }
            "CAPS" -> { ui.utilCaps = !ui.utilCaps; topView.invalidate(); return }
            "CTRL" -> { ui.utilCtrl = !ui.utilCtrl; topView.invalidate(); return }
            "ALT" -> { ui.utilAlt = !ui.utilAlt; topView.invalidate(); return }
        }
        var code = 0
        var meta = (if (ui.utilCtrl) KeyEvent.META_CTRL_ON else 0) or
            (if (ui.utilAlt) KeyEvent.META_ALT_ON else 0)
        var append: String? = null
        var letterWithShift = false
        when (id) {
            "BACK" -> {
                code = KeyEvent.KEYCODE_DEL
                if (ui.utilText.isNotEmpty()) ui.utilText = ui.utilText.dropLast(1)
            }
            "SPACE" -> { code = KeyEvent.KEYCODE_SPACE; append = " " }
            "ENTER" -> code = KeyEvent.KEYCODE_ENTER
            "ESC" -> code = KeyEvent.KEYCODE_ESCAPE
            "TAB" -> { code = KeyEvent.KEYCODE_TAB; append = "  " }
            "LEFT" -> code = KeyEvent.KEYCODE_DPAD_LEFT
            "UP" -> code = KeyEvent.KEYCODE_DPAD_UP
            "DOWN" -> code = KeyEvent.KEYCODE_DPAD_DOWN
            "RIGHT" -> code = KeyEvent.KEYCODE_DPAD_RIGHT
            ";" -> { code = KeyEvent.KEYCODE_SEMICOLON; append = ";" }
            "'" -> { code = KeyEvent.KEYCODE_APOSTROPHE; append = "'" }
            "\\" -> { code = KeyEvent.KEYCODE_BACKSLASH; append = "\\" }
            "," -> { code = KeyEvent.KEYCODE_COMMA; append = "," }
            "." -> { code = KeyEvent.KEYCODE_PERIOD; append = "." }
            "/" -> { code = KeyEvent.KEYCODE_SLASH; append = "/" }
            else -> {
                if (id.length == 1) {
                    val ch = id[0]
                    if (ch in 'A'..'Z') {
                        val upper = ui.utilShift != ui.utilCaps
                        code = KeyEvent.KEYCODE_A + (ch - 'A')
                        if (upper) {
                            meta = meta or KeyEvent.META_SHIFT_ON
                            append = ch.uppercaseChar().toString()
                        } else {
                            append = ch.lowercaseChar().toString()
                        }
                        letterWithShift = ui.utilShift && !ui.utilCaps
                    } else if (ch in '0'..'9') {
                        code = KeyEvent.KEYCODE_0 + (ch - '0')
                        append = ch.toString()
                    }
                }
            }
        }
        if (code != 0) InputBridge.key(code, meta)
        if (append != null) {
            ui.utilText = (ui.utilText + append).takeLast(80)
        }
        ui.utilCtrl = false
        ui.utilAlt = false
        if (letterWithShift) ui.utilShift = false
        topView.invalidate()
    }

    private fun setUtilTab(index: Int, dir: Int) {
        val t = index.coerceIn(0, 1)
        if (t == ui.utilTab) return
        utilTabAnim?.let { animEngine.cancel(it) }
        utilTabAnim = null
        ui.utilTabFrom = ui.utilTab
        ui.utilTabDir = dir
        ui.utilTab = t
        ui.utilPadActive = false
        utilPadActive = false
        utilPadPointers = 0
        panelTouch = PT_NONE
        clearUtilityInput()
        releasePressPulse(clearNow = true)
        utilTabPosAnim = driveSlot(
            utilTabPosAnim, ui.utilTabPos, t.toFloat(), SpringPreset.EXPRESSIVE_SPATIAL, uUtilTabPos,
        )
        topView.ensureUtilityLayout(t)
        ui.utilTabAnim = 0f
        ui.utilTabAnimating = true
        val anim = animEngine.animate(
            start = 0f,
            target = 1f,
            preset = SpringPreset.CRITICAL,
            update = { v ->
                ui.utilTabAnim = v.coerceIn(0f, 1f)
                topView.invalidate()
            },
            end = {
                utilTabAnim = null
                ui.utilTabFrom = ui.utilTab
                ui.utilTabAnim = 1f
                ui.utilTabAnimating = false
                topView.invalidate()
            },
        )
        utilTabAnim = if (anim.isActive) anim else null
        topView.invalidate()
    }

    private fun commitLowerVolume() {
        val vol = state.volumeLower
        taskRepository.fetch { tasks ->
            val pkgs = tasks.filter { it.displayId == displayId }.map { it.pkg }.distinct()
            if (pkgs.isEmpty()) {
                system.commitSecondaryVolume(vol, "")
                return@fetch
            }
            Shell.exec("cmd package list packages -U") { r ->
                val map = parsePackageUids(r.out)
                val uids = pkgs.mapNotNull { map[it] }.distinct()
                system.commitSecondaryVolume(vol, uids.joinToString(","))
            }
        }
    }

    private fun parsePackageUids(out: String): HashMap<String, Int> {
        val map = HashMap<String, Int>()
        for (raw in out.lineSequence()) {
            val line = raw.trim()
            if (!line.startsWith("package:")) continue
            val pkg = line.substringAfter("package:").substringBefore(' ').trim()
            val uid = line.substringAfter("uid:", "").trim().toIntOrNull() ?: continue
            if (pkg.isNotEmpty()) map[pkg] = uid
        }
        return map
    }

    private fun refreshBgTaskCount() {
        taskRepository.fetch { list ->
            system.updateBgTaskCount(list.count { !it.visible })
        }
    }

    /** 通知列表纵向滚动（只有通知中心页可滚动；弹层滚动走 `ui.sheetScrollY`）。 */
    private fun applyScroll(yDesign: Float) {
        val maxS = topView.ensureNotifsLayout(ui)?.maxScroll ?: 0f
        ui.notifsScrollY = (scrollStart + (scrollDownY - yDesign)).coerceIn(0f, maxS)
        topView.invalidate()
    }

    private fun onMediaControl(idx: Int) {
        when (idx) {
            0 -> {
                mediaStore.skipPrevious()
                showToast("上一首")
            }
            1 -> {
                mediaStore.togglePlay()
                showToast((if (mediaStore.playing) "播放 · " else "已暂停 · ") + mediaStore.title)
            }
            else -> {
                mediaStore.skipNext()
                showToast("下一首")
            }
        }
        topView.invalidate()
    }

    /* ======================= 通知 ======================= */

    private fun onNotificationsChanged() {
        if (topState == TOP_OPEN && ui.page == PagerRules.PAGE_NOTIFS) {
            refreshNotifsPage()
            topView.invalidate()
        }
    }

    private fun refreshNotifsPage() {
        val granted = NotificationStore.isGranted(service)
        ui.notifsGranted = granted
        ui.notifsRows.clear()
        if (granted) {
            val maxRows = Prefs.getInt(service, Prefs.KEY_NOTIF_MAX, 50).coerceIn(5, 100)
            val raw = NotificationStore.buildRows(service)
            for (r in raw) {
                if (ui.notifsRows.size >= maxRows) break
                ui.notifsRows.add(
                    NotificationStore.NotifRow(
                        r.key, r.pkg,
                        ellipsizeTo(r.app, notifAppPaint, 300f),
                        ellipsizeTo(r.title, notifTitlePaint, 1020f),
                        ellipsizeTo(r.body, notifBodyPaint, 1020f),
                        r.time, r.tint, r.icon,
                    )
                )
            }
        }
        val lay = topView.ensureNotifsLayout(ui)
        val maxS = lay?.maxScroll ?: 0f
        if (ui.notifsScrollY > maxS) ui.notifsScrollY = maxS
    }

    private fun ellipsizeTo(s: String, p: TextPaint, maxWidth: Float): String {
        if (s.isEmpty()) return s
        return if (p.measureText(s) <= maxWidth) s
        else TextUtils.ellipsize(s, p, maxWidth, TextUtils.TruncateAt.END).toString()
    }

    private fun clearAllNotifs() {
        if (ui.notifsRows.isEmpty()) return
        NotificationStore.cancelAll()
        refreshNotifsPage()
        topView.invalidate()
        showToast("已清除全部通知")
    }

    private fun onNotifDismiss(idx: Int) {
        val row = ui.notifsRows.getOrNull(idx) ?: return
        NotificationStore.cancel(row.key)
        refreshNotifsPage()
        topView.invalidate()
        showToast("已清除通知")
    }

    private fun onNotifCard(idx: Int) {
        val row = ui.notifsRows.getOrNull(idx) ?: return
        NotificationStore.cancel(row.key)
        settleTop(open = false, initialProgressVelocity = 0f)
        mainHandler.postDelayed({ openNotifApp(row.pkg, row.app) }, 300L)
    }

    private fun openNotifApp(pkg: String, label: String) {
        val launch = runCatching { service.packageManager.getLaunchIntentForPackage(pkg) }.getOrNull()
        val comp = launch?.component
        val parsed = if (comp != null) TaskStackParser.parseComponent(comp.flattenToString()) else null
        if (parsed == null) {
            showToast("无法打开 $label")
            return
        }
        Shell.exec("am start --display $displayId --activity-reorder-to-front -n ${parsed.first}/${parsed.second}") { r ->
            if (r.ok) {
                showToast("已打开 $label · 通知已清除")
            } else {
                val ok = launch != null && runCatching {
                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    service.startActivity(launch)
                }.isSuccess
                showToast(if (ok) "已打开 $label" else "无法打开 $label")
            }
        }
    }

    private fun onNotifGrant() {
        NotificationStore.requestGrant(service, displayId) { granted ->
            if (granted) {
                showToast("已授予通知使用权")
                mediaStore.stopListening()
                mediaStore.startListening()
                refreshNotifsPage()
                topView.invalidate()
                mainHandler.postDelayed({
                    if (topState == TOP_OPEN && ui.page == 2) {
                        refreshNotifsPage()
                        topView.invalidate()
                    }
                }, 450L)
            } else {
                showToast("请在系统设置中开启通知使用权")
            }
        }
    }

    /* ======================= 底部：上滑 / 按住 ======================= */

    private fun bottomScreenY(event: MotionEvent): Float =
        if (bottomExpandedApplied) event.y else event.y + (screenH - bottomStripPx)

    private fun onBottomTouch(event: MotionEvent): Boolean {
        val screenY = bottomScreenY(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (bottomState == BOTTOM_REBOUND) {
                    bottomAnim?.let { animEngine.cancel(it) }
                    bottomAnim = null
                    bottomEnergy = 0f
                    bottomView.bottomEnergy = 0f
                    bottomView.invalidate()
                    bottomState = BOTTOM_IDLE
                }
                when (bottomState) {
                    BOTTOM_IDLE -> {
                        bottomDownX = event.x
                        bottomDownScreenY = screenY
                        bottomDownTime = event.eventTime
                        bottomLastScreenY = screenY
                        bottomLastTime = event.eventTime
                        bottomVelocity = 0f
                        bottomMoved = false
                        bottomState = BOTTOM_DRAGGING
                        refreshWindows()
                    }
                    BOTTOM_RECENTS -> {
                        if (!recentsIgnoreUntilUp) {
                            if (drawerUi.active) onDrawerDown(event, screenY) else onRecentsDown(event, screenY)
                        }
                    }
                    else -> Unit
                }
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                when (bottomState) {
                    BOTTOM_DRAGGING -> {
                        val dtMs = event.eventTime - bottomLastTime
                        if (dtMs > 0) {
                            val instUp = (bottomLastScreenY - screenY) / (dtMs / 1000f)
                            bottomVelocity = bottomVelocity * 0.25f + instUp * 0.75f
                            bottomLastScreenY = screenY
                            bottomLastTime = event.eventTime
                        }
                        val dyUp = bottomDownScreenY - screenY
                        if (dyUp > slopPx) bottomMoved = true
                        val p = GestureMath.bottomDragProgress(dyUp, slopPx, bottomThresholdPx)
                        bottomEnergy = p
                        bottomView.bottomEnergy = p
                        bottomView.invalidate()
                        if (p >= 1f) enterHold(screenY)
                    }
                    BOTTOM_HOLDING -> {
                        updateBottomVelocity(screenY, event.eventTime)
                        val dyUp = bottomDownScreenY - screenY
                        if (dyUp < bottomThresholdPx - slopPx) {
                            cancelHold()
                        } else if (abs(screenY - holdAnchorScreenY) > holdTolerancePx) {
                            // 持续上滑时移动计时起点，容差内的抖动不影响停留。
                            holdAnchorScreenY = screenY
                            holdStartMs = event.eventTime
                            holdChargeNow = 0f
                            bottomView.holdCharge = 0f
                            bottomView.invalidate()
                        }
                    }
                    BOTTOM_RECENTS -> {
                        if (!recentsIgnoreUntilUp) {
                            if (drawerUi.active) onDrawerMove(event, screenY) else onRecentsMove(event, screenY)
                        }
                    }
                    else -> Unit
                }
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val isCancel = event.actionMasked == MotionEvent.ACTION_CANCEL
                when (bottomState) {
                    BOTTOM_DRAGGING -> {
                        val dtMs = event.eventTime - bottomDownTime
                        if (!isCancel && !bottomMoved &&
                            GestureMath.isTap(bottomDownX, bottomDownScreenY, event.x, screenY, dtMs, slopPx)
                        ) {
                            bottomState = BOTTOM_IDLE
                            bottomEnergy = 0f
                            bottomView.bottomEnergy = 0f
                            bottomView.invalidate()
                            refreshWindows()
                            passthroughTap(event.x, screenY, fromTop = false)
                            return true
                        }
                        if (!isCancel) updateBottomVelocity(screenY, event.eventTime)
                        val quick = !isCancel && GestureMath.isQuickSwipeUp(bottomEnergy >= 1f, bottomVelocity, density)
                        if (quick) {
                            bottomState = BOTTOM_IDLE
                            bottomEnergy = 0f
                            bottomView.bottomEnergy = 0f
                            bottomView.invalidate()
                            refreshWindows()
                            fireQuickHome()
                        } else {
                            reboundBottomEnergy()
                        }
                    }
                    BOTTOM_HOLDING -> {
                        if (!isCancel) updateBottomVelocity(screenY, event.eventTime)
                        stopHoldLoop()
                        bottomView.holding = false
                        bottomView.holdCharge = 0f
                        holdChargeNow = 0f
                        val quick = !isCancel && bottomVelocity >= quickUpVelocityPx
                        if (quick) {
                            bottomState = BOTTOM_IDLE
                            bottomEnergy = 0f
                            bottomView.bottomEnergy = 0f
                            bottomView.invalidate()
                            refreshWindows()
                            fireQuickHome()
                        } else {
                            reboundBottomEnergy()
                        }
                    }
                    BOTTOM_RECENTS -> {
                        if (recentsIgnoreUntilUp) {
                            recentsIgnoreUntilUp = false
                            return true
                        }
                        if (drawerUi.active) onDrawerUp(event, screenY, isCancel) else onRecentsUp(event, screenY, isCancel)
                    }
                    else -> Unit
                }
                return true
            }
        }
        return true
    }

    private fun updateBottomVelocity(screenY: Float, eventTime: Long) {
        val dtMs = eventTime - bottomLastTime
        if (dtMs > 0) {
            val instUp = (bottomLastScreenY - screenY) / (dtMs / 1000f)
            bottomVelocity = bottomVelocity * 0.25f + instUp * 0.75f
            bottomLastScreenY = screenY
            bottomLastTime = eventTime
        }
    }

    private fun enterHold(screenY: Float) {
        bottomState = BOTTOM_HOLDING
        holdAnchorScreenY = screenY
        holdStartMs = SystemClock.uptimeMillis()
        holdMs = Prefs.getInt(service, Prefs.KEY_HOLD_MS, GestureMath.HOLD_DURATION_MS.toInt()).coerceIn(180, 800).toLong()
        holdChargeNow = 0f
        bottomView.holding = true
        bottomView.holdCharge = 0f
        bottomView.bottomEnergy = 1f
        bottomView.invalidate()
        tickHaptic()
        scheduleHoldFrame()
    }

    private fun scheduleHoldFrame() {
        if (holdFrameScheduled) return
        holdFrameScheduled = true
        choreographer.postFrameCallback(holdFrameCallback)
    }

    private fun stopHoldLoop() {
        if (holdFrameScheduled) {
            choreographer.removeFrameCallback(holdFrameCallback)
            holdFrameScheduled = false
        }
    }

    private fun cancelHold() {
        stopHoldLoop()
        bottomView.holding = false
        bottomView.holdCharge = 0f
        holdChargeNow = 0f
        bottomView.invalidate()
        reboundBottomEnergy()
    }

    private fun reboundBottomEnergy() {
        bottomState = BOTTOM_REBOUND
        refreshWindows()
        val start = bottomEnergy
        if (start <= 0.001f) {
            bottomEnergy = 0f
            bottomView.bottomEnergy = 0f
            bottomView.invalidate()
            bottomState = BOTTOM_IDLE
            refreshWindows()
            return
        }
        val anim = animEngine.animate(
            start = start,
            target = 0f,
            preset = SpringPreset.CRITICAL,
            update = { value ->
                val c = value.coerceIn(0f, 1f)
                bottomEnergy = c
                bottomView.bottomEnergy = c
                bottomView.invalidate()
            },
            end = {
                bottomAnim = null
                bottomEnergy = 0f
                bottomView.bottomEnergy = 0f
                bottomView.invalidate()
                bottomState = BOTTOM_IDLE
                refreshWindows()
            },
        )
        bottomAnim = if (anim.isActive) anim else null
    }

    private fun firedRecents() {
        val fromGesture = bottomState == BOTTOM_HOLDING || bottomState == BOTTOM_DRAGGING
        stopHoldLoop()
        holdChargeNow = 0f
        bottomView.holding = false
        bottomView.holdCharge = 0f
        bottomEnergy = 0f
        bottomView.bottomEnergy = 0f
        bottomState = BOTTOM_RECENTS
        recentsIgnoreUntilUp = fromGesture
        recentsOpenAt = SystemClock.uptimeMillis()
        recentsUi.resetForOpen()
        // 尊重系统「移除动画」：最近任务升起沿用同一 scale 纪律
        syncMotionScale()
        drawerUi.active = false
        drawerProgress = 0f
        bottomView.drawerActive = false
        bottomView.drawerProgress = 0f
        bottomView.recentsDragY = 0f
        bottomView.invalidate()
        refreshWindows()
        confirmHaptic()
        loadRecentsPrefs()
        loadTasks(preferTaskId = -1, fallbackIndex = 0, initial = true)
        ensureAppsLoaded {
            updateRecentsDock()
            bottomView.invalidate()
        }

        val anim = animEngine.animate(
            start = 0f,
            target = 1f,
            preset = SpringPreset.STANDARD,
            update = { value ->
                val c = value.coerceIn(0f, 1f)
                recentsProgress = c
                bottomView.recentsProgress = c
                bottomView.invalidate()
            },
            end = {
                recentsAnim = null
                recentsProgress = 1f
                bottomView.recentsProgress = 1f
                bottomView.invalidate()
            },
        )
        recentsAnim = if (anim.isActive) anim else null
    }

    private fun closeRecents() {
        if (bottomState != BOTTOM_RECENTS) return
        bottomState = BOTTOM_RECENTS_CLOSING
        recentsIgnoreUntilUp = false
        recentsDownHit = null
        recentsUi.clearPressed()
        cancelRecentsAnims()
        cancelDrawerLongPress()
        taskRepository.cancelSnapshots()
        recentsUi.dragPx = 0f
        recentsUi.selPos = recentsUi.sel.toFloat()
        if (drawerUi.active || drawerProgress > 0f) {
            drawerAnim?.let { animEngine.cancel(it) }
            drawerAnim = null
            drawerUi.active = false
            drawerProgress = 0f
            bottomView.drawerActive = false
            bottomView.drawerProgress = 0f
            drawerUi.resetTransient()
        }
        val anim = animEngine.animate(
            start = recentsProgress,
            target = 0f,
            preset = SpringPreset.CRITICAL,
            update = { value ->
                val c = value.coerceIn(0f, 1f)
                recentsProgress = c
                bottomView.recentsProgress = c
                bottomView.invalidate()
            },
            end = {
                recentsAnim = null
                recentsProgress = 0f
                bottomView.recentsProgress = 0f
                bottomView.recentsDragY = 0f
                bottomView.invalidate()
                bottomState = BOTTOM_IDLE
                recentsUi.releaseBitmaps()
                if (ui.toastAlpha > 0.001f && topState == TOP_IDLE) toastFullscreen = true
                refreshWindows()
            },
        )
        recentsAnim = if (anim.isActive) anim else null
    }

    /* ======================= 最近任务：数据与交互 ======================= */

    private fun loadRecentsPrefs() {
        recentsUi.dockShow = Prefs.getBool(service, Prefs.KEY_DOCK_SHOW, true)
        recentsUi.dockDrawerEntry = Prefs.getBool(service, Prefs.KEY_DOCK_DRAWER_ENTRY, true)
        recentsUi.dockRunning = Prefs.getBool(service, Prefs.KEY_DOCK_RUNNING, true)
        recentsUi.dockSize = 72
    }

    private fun recentsDockCount(): Int = Prefs.getInt(service, Prefs.KEY_DOCK_COUNT, 7).coerceIn(5, 9)

    private fun updateRecentsDock() {
        val max = recentsDockCount()
        val apps = if (drawerUi.loaded) drawerUi.apps else emptyList()
        recentsUi.dockApps.clear()
        if (apps.isNotEmpty()) recentsUi.dockApps.addAll(appRepository.dockApps(apps, max))
    }

    private fun cancelRecentsAnims() {
        recentsSelAnim?.let { animEngine.cancel(it) }
        recentsSelAnim = null
        recentsDragAnim?.let { animEngine.cancel(it) }
        recentsDragAnim = null
        recentsDragYAnim?.let { animEngine.cancel(it) }
        recentsDragYAnim = null
    }

    private fun setRecentsPressed(hit: RecentsMetrics.Hit) {
        when (hit.kind) {
            RecentsMetrics.HIT_HEADER_CLOSE -> recentsUi.pressedHeader = 0
            RecentsMetrics.HIT_CLOSE_ALL -> recentsUi.pressedHeader = 1
            RecentsMetrics.HIT_OPEN_DRAWER -> {
                if (hit.index == 0) recentsUi.pressedHeader = 2 else recentsUi.pressedDockDrawer = true
            }
            RecentsMetrics.HIT_THEME -> recentsUi.pressedHeader = 3
            RecentsMetrics.HIT_PREV -> recentsUi.pressedPrev = true
            RecentsMetrics.HIT_NEXT -> recentsUi.pressedNext = true
            RecentsMetrics.HIT_DOT -> recentsUi.pressedDot = hit.index
            RecentsMetrics.HIT_ACTION_OPEN -> recentsUi.pressedAction = 0
            RecentsMetrics.HIT_ACTION_MOVE -> recentsUi.pressedAction = 1
            RecentsMetrics.HIT_ACTION_CLOSE -> recentsUi.pressedAction = 2
            RecentsMetrics.HIT_EMPTY_HOME -> recentsUi.pressedHome = true
            RecentsMetrics.HIT_DOCK_APP -> recentsUi.pressedDock = hit.index
            else -> Unit
        }
    }

    private fun onRecentsDown(event: MotionEvent, screenY: Float) {
        cancelRecentsAnims()
        if (recentsUi.selPos != recentsUi.sel.toFloat() || recentsUi.dragPx != 0f) {
            recentsUi.selPos = recentsUi.sel.toFloat()
            recentsUi.dragPx = 0f
        }
        if (bottomView.recentsDragY != 0f) bottomView.recentsDragY = 0f
        val dx = event.x / u
        val dy = screenY / u
        recentsDownX = dx
        recentsDownY = dy
        recentsDownTime = event.eventTime
        recentsAxis = 0
        val dockCount = if (recentsUi.dockShow) recentsUi.dockApps.size.coerceAtMost(9) else 0
        val hit = RecentsMetrics.hitTest(
            dx, dy, designW, designH,
            recentsUi.cards.size, recentsUi.sel, recentsUi.selPos, recentsUi.dragPx,
            recentsUi.loaded, recentsPose, dockCount,
        )
        recentsDownHit = hit
        setRecentsPressed(hit)
        bottomView.invalidate()
    }

    private fun onRecentsMove(event: MotionEvent, screenY: Float) {
        val dx = event.x / u
        val dy = screenY / u
        val rawX = dx - recentsDownX
        val rawY = dy - recentsDownY
        if (recentsAxis == 0) {
            if (RecentsMetrics.isHorizontalDrag(rawX, rawY)) {
                recentsAxis = 1
                recentsUi.clearPressed()
            } else if (RecentsMetrics.isVerticalDrag(rawX, rawY)) {
                recentsAxis = 2
                recentsUi.clearPressed()
            }
        }
        when (recentsAxis) {
            1 -> {
                recentsUi.dragPx = rawX * RecentsMetrics.DRAG_FACTOR
                bottomView.invalidate()
            }
            2 -> {
                bottomView.recentsDragY = rawY.coerceAtLeast(0f) * 0.55f
                bottomView.invalidate()
            }
        }
    }

    private fun onRecentsUp(event: MotionEvent, screenY: Float, cancelled: Boolean) {
        val dx = event.x / u
        val dy = screenY / u
        val rawX = dx - recentsDownX
        val rawY = dy - recentsDownY
        val axis = recentsAxis
        val downHit = recentsDownHit
        recentsDownHit = null
        recentsAxis = 0

        if (axis == 1) {
            recentsUi.clearPressed()
            val target = RecentsMetrics.targetAfterSwipe(recentsUi.sel, recentsUi.cards.size, rawX)
            if (target != recentsUi.sel) animateSelection(target) else animateDragBack()
            return
        }
        if (axis == 2) {
            recentsUi.clearPressed()
            if (!cancelled && rawY >= RecentsMetrics.DISMISS_SWIPE_PX) closeRecents() else animateDragYBack()
            return
        }
        recentsUi.clearPressed()
        if (cancelled || downHit == null || !recentsUi.loaded) {
            bottomView.invalidate()
            return
        }
        val dockCount = if (recentsUi.dockShow) recentsUi.dockApps.size.coerceAtMost(9) else 0
        val upHit = RecentsMetrics.hitTest(
            dx, dy, designW, designH,
            recentsUi.cards.size, recentsUi.sel, recentsUi.selPos, recentsUi.dragPx,
            recentsUi.loaded, recentsPose, dockCount,
        )
        if (upHit.kind != downHit.kind || upHit.index != downHit.index || upHit.taskIndex != downHit.taskIndex) return
        when (upHit.kind) {
            RecentsMetrics.HIT_HEADER_CLOSE -> {
                clickHaptic()
                closeRecents()
            }
            RecentsMetrics.HIT_CLOSE_ALL -> activateCloseAll()
            RecentsMetrics.HIT_OPEN_DRAWER -> {
                clickHaptic()
                openDrawer()
            }
            RecentsMetrics.HIT_THEME -> {
                clickHaptic()
                val nextMode = if (topView.m3.isDark) Prefs.THEME_MODE_LIGHT else Prefs.THEME_MODE_DARK
                Prefs.setThemeMode(service, nextMode)
                topView.syncTheme(service)
                bottomView.syncTheme(service)
                topView.invalidate()
                bottomView.invalidate()
            }
            RecentsMetrics.HIT_DOCK_APP -> launchDockApp(upHit.index)
            RecentsMetrics.HIT_PREV -> {
                clickHaptic()
                animateSelection(recentsUi.sel - 1)
            }
            RecentsMetrics.HIT_NEXT -> {
                clickHaptic()
                animateSelection(recentsUi.sel + 1)
            }
            RecentsMetrics.HIT_DOT -> {
                clickHaptic()
                animateSelection(upHit.index)
            }
            RecentsMetrics.HIT_ACTION_OPEN -> openSelected()
            RecentsMetrics.HIT_ACTION_MOVE -> moveSelected()
            RecentsMetrics.HIT_ACTION_CLOSE -> closeSelected()
            RecentsMetrics.HIT_EMPTY_HOME -> activateBackHome()
            RecentsMetrics.HIT_ACTIVE_CARD -> openSelected()
            RecentsMetrics.HIT_SIDE_CARD -> {
                clickHaptic()
                animateSelection(upHit.taskIndex)
            }
            RecentsMetrics.HIT_BLANK -> closeRecents()
        }
    }

    private fun animateSelection(target: Int) {
        val count = recentsUi.cards.size
        if (count == 0) return
        val t = target.coerceIn(0, count - 1)
        if (t == recentsUi.sel) {
            animateDragBack()
            return
        }
        recentsUi.sel = t
        recentsSelAnim?.let { animEngine.cancel(it) }
        recentsDragAnim?.let { animEngine.cancel(it) }
        recentsSelAnim = null
        recentsDragAnim = null
        val startPos = recentsUi.selPos
        val startDrag = recentsUi.dragPx
        val selAnim = animEngine.animate(
            start = startPos,
            target = t.toFloat(),
            preset = SpringPreset.CRITICAL,
            update = { v ->
                recentsUi.selPos = v
                bottomView.invalidate()
            },
            end = {
                recentsUi.selPos = t.toFloat()
                recentsSelAnim = null
                bottomView.invalidate()
            },
        )
        recentsSelAnim = if (selAnim.isActive) selAnim else null
        if (abs(startDrag) > 0.01f) {
            val dragAnim = animEngine.animate(
                start = startDrag,
                target = 0f,
                preset = SpringPreset.CRITICAL,
                update = { v ->
                    recentsUi.dragPx = v
                    bottomView.invalidate()
                },
                end = {
                    recentsUi.dragPx = 0f
                    recentsDragAnim = null
                    bottomView.invalidate()
                },
            )
            recentsDragAnim = if (dragAnim.isActive) dragAnim else null
        }
    }

    private fun animateDragBack() {
        val start = recentsUi.dragPx
        if (abs(start) <= 0.01f) {
            recentsUi.dragPx = 0f
            bottomView.invalidate()
            return
        }
        recentsDragAnim?.let { animEngine.cancel(it) }
        val a = animEngine.animate(
            start = start,
            target = 0f,
            preset = SpringPreset.CRITICAL,
            update = { v ->
                recentsUi.dragPx = v
                bottomView.invalidate()
            },
            end = {
                recentsUi.dragPx = 0f
                recentsDragAnim = null
                bottomView.invalidate()
            },
        )
        recentsDragAnim = if (a.isActive) a else null
    }

    private fun animateDragYBack() {
        val start = bottomView.recentsDragY
        if (start <= 0.01f) {
            bottomView.recentsDragY = 0f
            bottomView.invalidate()
            return
        }
        recentsDragYAnim?.let { animEngine.cancel(it) }
        val a = animEngine.animate(
            start = start,
            target = 0f,
            preset = SpringPreset.CRITICAL,
            update = { v ->
                bottomView.recentsDragY = v.coerceAtLeast(0f)
                bottomView.invalidate()
            },
            end = {
                bottomView.recentsDragY = 0f
                recentsDragYAnim = null
                bottomView.invalidate()
            },
        )
        recentsDragYAnim = if (a.isActive) a else null
    }

    private fun loadTasks(preferTaskId: Int, fallbackIndex: Int, initial: Boolean = false) {
        taskRepository.fetch { list ->
            if (bottomState != BOTTOM_RECENTS) return@fetch
            if (list.isEmpty() && com.sour.duoglide.BuildConfig.DEBUG &&
                Prefs.getBool(service, "debug_sample_recents", false)
            ) {
                ensureAppsLoaded {
                    if (bottomState != BOTTOM_RECENTS) return@ensureAppsLoaded
                    val sample = drawerUi.apps.take(5).mapIndexed { i, e ->
                        TaskInfo(
                            rootId = 9000 + i, taskId = 9000 + i,
                            displayId = if (i % 2 == 0) 0 else displayId,
                            pkg = e.pkg, cls = e.cls, visible = i == 0,
                        )
                    }
                    buildCards(sample, preferTaskId, fallbackIndex, initial, skipSnapshots = true)
                }
                return@fetch
            }
            buildCards(list, preferTaskId, fallbackIndex, initial)
        }
    }

    private fun buildCards(list: List<TaskInfo>, preferTaskId: Int, fallbackIndex: Int, initial: Boolean, skipSnapshots: Boolean = false) {
        val old = HashMap<Int, RecentsCard>(recentsUi.cards.size)
        for (c in recentsUi.cards) old[c.info.taskId] = c
        recentsUi.cards.clear()
        for (t in list) {
            val prev = old.remove(t.taskId)
            val screenLabel = screenLabel(t.displayId)
            val otherDisplay = if (t.displayId == 0) displayId else 0
            val metaText = "$screenLabel · ${if (t.visible) "前台任务" else "后台任务"}"
            if (prev != null) {
                recentsUi.cards.add(
                    RecentsCard(
                        info = t, label = prev.label, displayName = prev.displayName, meta = metaText,
                        screenLabel = screenLabel, moveLabel = "移到${screenLabel(otherDisplay)}",
                        tint = prev.tint, icon = prev.icon, shot = prev.shot,
                    )
                )
            } else {
                val meta = taskRepository.loadMeta(t)
                recentsUi.cards.add(
                    RecentsCard(
                        info = t, label = meta.label, displayName = ellipsizeName(meta.label), meta = metaText,
                        screenLabel = screenLabel, moveLabel = "移到${screenLabel(otherDisplay)}",
                        tint = meta.tint, icon = meta.icon,
                    )
                )
            }
        }
        for (c in old.values) {
            c.icon?.recycle()
            c.shot?.recycle()
        }
        recentsUi.runningPkgs.clear()
        for (t in list) recentsUi.runningPkgs.add(t.pkg)
        recentsUi.loaded = true
        val maxIndex = (recentsUi.cards.size - 1).coerceAtLeast(0)
        recentsUi.sel = when {
            preferTaskId >= 0 -> recentsUi.cards.indexOfFirst { it.info.taskId == preferTaskId }
                .takeIf { it >= 0 } ?: fallbackIndex.coerceIn(0, maxIndex)
            else -> fallbackIndex.coerceIn(0, maxIndex)
        }
        recentsUi.selPos = recentsUi.sel.toFloat()
        recentsUi.dragPx = 0f
        updateRecentsSubText()
        updateRecentsDock()
        bottomView.invalidate()
        if (initial) DebugTrace.write(service, "m3_recents_fetch.txt", "${SystemClock.uptimeMillis() - recentsOpenAt}")
        if (!skipSnapshots) {
            val missing = recentsUi.cards.filter { it.shot == null }.map { it.info }
            if (missing.isNotEmpty()) {
                taskRepository.requestSnapshots(missing) { map -> onSnapshotFiles(map) }
            }
        }
    }

    private fun onSnapshotFiles(map: Map<Int, File>) {
        if (map.isEmpty() || bottomState != BOTTOM_RECENTS) return
        snapshotDecoder.execute {
            val decoded = HashMap<Int, Bitmap>(map.size)
            for ((id, file) in map) {
                val bmp = runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
                if (bmp != null) decoded[id] = bmp
            }
            mainHandler.post {
                if (bottomState != BOTTOM_RECENTS) {
                    decoded.values.forEach { it.recycle() }
                    return@post
                }
                var applied = 0
                for (card in recentsUi.cards) {
                    val bmp = decoded.remove(card.info.taskId)
                    if (bmp != null) {
                        card.shot?.recycle()
                        card.shot = bmp
                        applied++
                    }
                }
                decoded.values.forEach { it.recycle() }
                if (applied > 0) bottomView.invalidate()
            }
        }
    }

    private fun updateRecentsSubText() {
        recentsUi.subText = when {
            !recentsUi.loaded -> "正在读取任务…"
            recentsUi.cards.isEmpty() -> "0 个任务"
            else -> "${recentsUi.cards.size} 个任务 · 左右滑动选择，中间放大"
        }
    }

    private fun ellipsizeName(label: String, maxWidth: Float = 250f): String {
        return if (labelPaint.measureText(label) <= maxWidth) label
        else TextUtils.ellipsize(label, labelPaint, maxWidth, TextUtils.TruncateAt.END).toString()
    }

    private fun screenLabel(d: Int): String = when (d) {
        0 -> "上屏"
        displayId -> "下屏"
        else -> "屏$d"
    }

    private fun activateCloseAll() {
        if (recentsUi.cards.isEmpty()) {
            showToast("没有可关闭的任务")
            return
        }
        clickHaptic()
        val tasks = recentsUi.cards.map { it.info }
        taskRepository.closeAll(tasks) { ok ->
            if (bottomState != BOTTOM_RECENTS) return@closeAll
            if (ok) {
                taskRepository.cancelSnapshots()
                recentsUi.releaseBitmaps()
                recentsUi.loaded = true
                updateRecentsSubText()
                ensureAppsLoaded {
                    updateRecentsDock()
                    bottomView.invalidate()
                }
                bottomView.invalidate()
                showToast("已关闭全部任务")
            } else {
                showToast("关闭失败")
                mainHandler.postDelayed({ loadTasks(preferTaskId = -1, fallbackIndex = 0) }, 220L)
            }
        }
    }

    private fun activateBackHome() {
        clickHaptic()
        taskRepository.goHome {
            closeRecents()
            mainHandler.postDelayed({ showToast("已回到桌面") }, 240L)
        }
    }

    private fun openSelected() {
        if (recentsUi.sel !in recentsUi.cards.indices) return
        val card = recentsUi.cards[recentsUi.sel]
        clickHaptic()
        taskRepository.openTask(card.info) { ok ->
            if (bottomState != BOTTOM_RECENTS) return@openTask
            if (ok) {
                appRepository.recordLaunch(card.info.pkg)
                closeRecents()
                showToast("已切换到 ${card.label}（${card.screenLabel}）")
            } else {
                showToast("切换失败")
                loadTasks(preferTaskId = card.info.taskId, fallbackIndex = recentsUi.sel)
            }
        }
    }

    private fun moveSelected() {
        if (recentsUi.sel !in recentsUi.cards.indices) return
        val card = recentsUi.cards[recentsUi.sel]
        val idx = recentsUi.sel
        val target = if (card.info.displayId == 0) displayId else 0
        clickHaptic()
        taskRepository.moveTask(card.info, target) { ok ->
            if (bottomState != BOTTOM_RECENTS) return@moveTask
            if (ok) {
                showToast("已将 ${card.label} ${card.moveLabel}")
                mainHandler.postDelayed({ loadTasks(preferTaskId = card.info.taskId, fallbackIndex = idx) }, 160L)
            } else {
                showToast("移屏失败")
                loadTasks(preferTaskId = card.info.taskId, fallbackIndex = idx)
            }
        }
    }

    private fun closeSelected() {
        if (recentsUi.sel !in recentsUi.cards.indices) return
        val card = recentsUi.cards[recentsUi.sel]
        val idx = recentsUi.sel
        clickHaptic()
        taskRepository.closeTask(card.info) { ok ->
            if (bottomState != BOTTOM_RECENTS) return@closeTask
            if (ok) {
                val list = recentsUi.cards
                val pkg = card.info.pkg
                if (idx in list.indices) {
                    val removed = list.removeAt(idx)
                    removed.icon?.recycle()
                    removed.shot?.recycle()
                }
                if (list.none { it.info.pkg == pkg }) recentsUi.runningPkgs.remove(pkg)
                val maxIdx = (list.size - 1).coerceAtLeast(0)
                recentsUi.sel = if (list.isEmpty()) 0 else recentsUi.sel.coerceIn(0, maxIdx)
                recentsUi.selPos = recentsUi.sel.toFloat()
                recentsUi.dragPx = 0f
                updateRecentsSubText()
                bottomView.invalidate()
                showToast("已关闭 ${card.label}")
            } else {
                showToast("关闭失败")
            }
        }
    }

    private fun fireQuickHome() {
        clickHaptic()
        Shell.exec("input -d $displayId keyevent KEYCODE_HOME") { r ->
            if (!r.ok) Log.w(TAG, "quick home failed: code=${r.code} ${r.err}")
        }
    }

    /* ======================= 应用数据加载 ======================= */

    private fun ensureAppsLoaded(callback: () -> Unit) {
        if (drawerUi.loaded) {
            callback()
            return
        }
        appLoadCallbacks.add(callback)
        if (appsLoading) return
        appsLoading = true
        appExecutor.execute {
            val apps = runCatching { appRepository.loadApps() }.getOrDefault(emptyList())
            mainHandler.post {
                appsLoading = false
                drawerUi.apps.clear()
                drawerUi.apps.addAll(apps)
                drawerUi.loaded = true
                updateDrawerCounts()
                if (drawerUi.active) updateDrawerList()
                val cbs = ArrayList(appLoadCallbacks)
                appLoadCallbacks.clear()
                for (cb in cbs) cb()
                bottomView.invalidate()
            }
        }
    }

    private fun updateDrawerCounts() {
        var top = 0
        var bottom = 0
        for (e in drawerUi.apps) {
            if (e.screen == 0) top++ else bottom++
        }
        drawerUi.topCount = top
        drawerUi.bottomCount = bottom
        drawerUi.subText = "共 ${drawerUi.apps.size} 个应用 · 点击打开 · 点角标或长按选择屏幕"
    }

    private fun updateDrawerList() {
        appRepository.refreshScreensFromPrefs()
        updateDrawerCounts()
        val list = appRepository.filter(drawerUi.apps, drawerUi.query, drawerUi.filter, drawerUi.sort)
        drawerUi.filtered.clear()
        drawerUi.filtered.addAll(list)
        drawerUi.countText = "${list.size} / ${drawerUi.apps.size} 个应用"
        val view = bottomView.ensureDrawerLayout(drawerUi)
        drawerUi.maxScroll = view?.maxScroll ?: 0f
        if (drawerUi.scrollY > drawerUi.maxScroll) drawerUi.scrollY = drawerUi.maxScroll
    }

    /* ======================= 应用抽屉：交互 ======================= */

    private fun loadDrawerPrefs() {
        drawerUi.cols = Prefs.getInt(service, Prefs.KEY_DRAWER_COLS, 6).coerceIn(4, 6)
        drawerUi.showNames = Prefs.getBool(service, Prefs.KEY_DRAWER_SHOW_NAMES, true)
        drawerUi.showFilters = Prefs.getBool(service, Prefs.KEY_DRAWER_SHOW_FILTERS, true)
        drawerUi.showCount = Prefs.getBool(service, Prefs.KEY_DRAWER_SHOW_COUNT, true)
        drawerUi.sort = Prefs.getInt(service, Prefs.KEY_DRAWER_SORT_DEFAULT, 0).coerceIn(0, 2)
        drawerUi.rememberEnabled = Prefs.getBool(service, Prefs.KEY_REMEMBER_SCREEN, true)
        drawerUi.longPressEnabled = Prefs.getBool(service, Prefs.KEY_DRAWER_LONG_PRESS, true)
    }

    private fun openDrawer() {
        if (drawerUi.active) return
        syncMotionScale()
        drawerUi.active = true
        drawerUi.resetTransient()
        drawerFling.stop()
        loadDrawerPrefs()
        drawerUi.filter = 0
        drawerUi.query = ""
        // 偏好读完再 seed：排序 / 筛选指示器首帧就落在真实选项上（不滑一小段）
        seedDrawerMotionState()
        bottomView.drawerActive = true
        refreshWindows()
        if (drawerUi.loaded) {
            updateDrawerList()
        } else {
            bottomView.invalidate()
            ensureAppsLoaded {
                if (drawerUi.active) {
                    updateDrawerList()
                    bottomView.invalidate()
                }
            }
        }
        drawerAnim?.let { animEngine.cancel(it) }
        val anim = animEngine.animate(
            start = drawerProgress,
            target = 1f,
            preset = SpringPreset.STANDARD,
            update = { v ->
                drawerProgress = v.coerceIn(0f, 1f)
                bottomView.drawerProgress = drawerProgress
                bottomView.invalidate()
            },
            end = {
                drawerAnim = null
                drawerProgress = 1f
                bottomView.drawerProgress = 1f
                bottomView.invalidate()
            },
        )
        drawerAnim = if (anim.isActive) anim else null
        bottomView.invalidate()
    }

    private fun closeDrawer() {
        if (!drawerUi.active) return
        cancelDrawerLongPress()
        releaseDrawerPress(clearNow = true)
        drawerFling.stop()
        drawerUi.pickerOpen = false
        drawerUi.pickerEntry = null
        drawerUi.searchFocused = false
        drawerAnim?.let { animEngine.cancel(it) }
        val anim = animEngine.animate(
            start = drawerProgress,
            target = 0f,
            preset = SpringPreset.CRITICAL,
            update = { v ->
                drawerProgress = v.coerceIn(0f, 1f)
                bottomView.drawerProgress = drawerProgress
                bottomView.invalidate()
            },
            end = {
                drawerAnim = null
                drawerProgress = 0f
                bottomView.drawerProgress = 0f
                drawerUi.active = false
                bottomView.drawerActive = false
                cancelDrawerMotionSlots()
                drawerUi.resetTransient()
                bottomView.invalidate()
                refreshWindows()
            },
        )
        drawerAnim = if (anim.isActive) anim else null
        bottomView.invalidate()
    }

    private fun closeDrawerAndRecents() {
        cancelDrawerLongPress()
        releaseDrawerPress(clearNow = true)
        drawerFling.stop()
        cancelDrawerMotionSlots()
        drawerUi.resetTransient()
        drawerAnim?.let { animEngine.cancel(it) }
        drawerAnim = null
        drawerUi.active = false
        drawerProgress = 0f
        bottomView.drawerActive = false
        bottomView.drawerProgress = 0f
        closeRecents()
    }

    private fun clearDrawerPress() {
        drawerUi.clearPressed()
        drawerPressedIndex = -1
        drawerPressedKind = 0
        bottomView.invalidate()
    }

    private fun cancelDrawerLongPress() {
        drawerLongRunnable?.let { mainHandler.removeCallbacks(it) }
        drawerLongRunnable = null
    }

    private fun onDrawerDown(event: MotionEvent, screenY: Float) {
        if (drawerProgress < 0.999f) {
            drawerAnim?.let { animEngine.cancel(it) }
            drawerAnim = null
            drawerProgress = 1f
            bottomView.drawerProgress = 1f
        }
        // 手指落下立刻收住惯性：随时可打断
        drawerFling.stop()
        val dx = event.x / u
        val dy = screenY / u
        drawerDownX = dx
        drawerDownY = dy
        drawerDownTime = event.eventTime
        drawerDownIndex = -1
        drawerDownBadge = false
        drawerDownInGrid = false
        drawerMoved = false
        drawerScrollMode = false
        drawerLongFired = false
        // 预置速度采样起点：一旦判定为纵向拖动，EMA 速度立刻有依据
        drawerFling.begin(dy, event.eventTime)
        // 命中前先收一层按压脉冲（新按下重新起跑），避免上一次的弹回清掉本次索引
        releaseDrawerPress(clearNow = true)
        val lay = bottomView.ensureDrawerLayout(drawerUi) ?: return
        beginDrawerPress()

        // 长按选屏弹层优先
        if (drawerUi.pickerOpen) {
            if (lay.pickTop.contains(dx, dy)) {
                drawerPressedKind = DrawerLayout.PK_PICK_OPTION; drawerPressedIndex = 0
            } else if (lay.pickBottom.contains(dx, dy)) {
                drawerPressedKind = DrawerLayout.PK_PICK_OPTION; drawerPressedIndex = 1
            } else if (lay.pickClose.contains(dx, dy)) {
                drawerPressedKind = DrawerLayout.PK_PICK_CLOSE; drawerPressedIndex = -1
            } else {
                drawerPressedKind = -1; drawerPressedIndex = -2
            }
            drawerUi.pressedKind = drawerPressedKind
            drawerUi.pressedIndex = drawerPressedIndex
            bottomView.invalidate()
            return
        }

        // 自定义键盘优先
        if (drawerUi.searchFocused) {
            val key = lay.hitKey(dx, dy)
            if (key != null) {
                drawerPressedKind = DrawerLayout.PK_KEY
                drawerPressedIndex = -1
                drawerUi.pressedKey = key.code
                bottomView.invalidate()
            } else if (dy >= lay.keyboardPanel.top) {
                drawerPressedKind = -1
                drawerPressedIndex = -2
            } else {
                setDrawerSearchFocus(false)
                drawerPressedKind = -1
                drawerPressedIndex = -2
                bottomView.invalidate()
            }
            return
        }

        if (lay.moonBtn.contains(dx, dy)) {
            drawerPressedKind = DrawerLayout.HIT_MOON_BTN
            drawerUi.pressedKind = drawerPressedKind
            bottomView.invalidate()
            return
        }
        if (lay.close.contains(dx, dy)) {
            drawerPressedKind = DrawerLayout.PK_CLOSE
            drawerUi.pressedKind = drawerPressedKind
            bottomView.invalidate()
            return
        }
        if (lay.searchBox.contains(dx, dy)) {
            drawerPressedKind = if (drawerUi.query.isNotEmpty() && lay.searchClear.contains(dx, dy)) {
                DrawerLayout.PK_SEARCH_CLEAR
            } else {
                DrawerLayout.PK_SEARCH
            }
            drawerUi.pressedKind = drawerPressedKind
            bottomView.invalidate()
            return
        }
        for (i in 0 until 3) {
            if (lay.sortRects[i].contains(dx, dy)) {
                drawerPressedKind = DrawerLayout.PK_SORT
                drawerPressedIndex = i
                drawerUi.pressedKind = drawerPressedKind
                drawerUi.pressedIndex = i
                bottomView.invalidate()
                return
            }
        }
        if (drawerUi.showFilters) {
            for (i in 0 until 3) {
                if (lay.chips[i].contains(dx, dy)) {
                    drawerPressedKind = DrawerLayout.PK_FILTER
                    drawerPressedIndex = i
                    drawerUi.pressedKind = drawerPressedKind
                    drawerUi.pressedIndex = i
                    bottomView.invalidate()
                    return
                }
            }
        }
        if (lay.resetBtn.contains(dx, dy)) {
            drawerPressedKind = DrawerLayout.PK_RESET
            drawerUi.pressedKind = drawerPressedKind
            bottomView.invalidate()
            return
        }
        if (drawerUi.filtered.isEmpty() && lay.gridClip.contains(dx, dy) && lay.emptyReset.contains(dx, dy)) {
            drawerPressedKind = DrawerLayout.PK_EMPTY_RESET
            drawerUi.pressedKind = drawerPressedKind
            bottomView.invalidate()
            return
        }
        if (lay.gridClip.contains(dx, dy)) {
            drawerDownInGrid = true
            val idx = lay.hitGrid(dx, dy, drawerUi.scrollY, drawerUi.filtered.size, tmpRect)
            if (idx >= 0) {
                drawerDownIndex = idx
                drawerDownBadge = lay.hitBadge
                drawerPressedKind = if (drawerDownBadge) DrawerLayout.PK_BADGE else DrawerLayout.PK_APP
                drawerPressedIndex = idx
                drawerUi.pressedKind = drawerPressedKind
                drawerUi.pressedIndex = idx
                drawerScrollStartY = dy
                drawerScrollStart = drawerUi.scrollY
                if (!drawerDownBadge && drawerUi.longPressEnabled) {
                    val entry = drawerUi.filtered[idx]
                    val runnable = Runnable {
                        drawerLongRunnable = null
                        if (drawerUi.active && !drawerMoved && drawerDownIndex == idx && drawerPressedKind == DrawerLayout.PK_APP) {
                            clearDrawerPress()
                            drawerLongFired = true
                            openPicker(entry)
                            confirmHaptic()
                        }
                    }
                    drawerLongRunnable = runnable
                    mainHandler.postDelayed(runnable, LONG_PRESS_MS)
                }
                bottomView.invalidate()
                return
            }
            drawerScrollStartY = dy
            drawerScrollStart = drawerUi.scrollY
            drawerPressedKind = -1
            drawerPressedIndex = -2
        } else {
            drawerPressedKind = -1
            drawerPressedIndex = -2
        }
    }

    private fun onDrawerMove(event: MotionEvent, screenY: Float) {
        val dx = event.x / u
        val dy = screenY / u
        val rawX = dx - drawerDownX
        val rawY = dy - drawerDownY
        val slopDesign = slopPx / u
        if (!drawerMoved && (abs(rawX) > slopDesign || abs(rawY) > slopDesign)) {
            drawerMoved = true
            cancelDrawerLongPress()
            if (drawerDownInGrid && !drawerScrollMode && abs(rawY) > abs(rawX)) {
                drawerScrollMode = true
            }
            if (drawerPressedKind == DrawerLayout.PK_APP || drawerPressedKind == DrawerLayout.PK_BADGE) {
                clearDrawerPress()
            }
        }
        if (drawerScrollMode && !drawerUi.pickerOpen && !drawerUi.searchFocused) {
            val v = (drawerScrollStart + (drawerScrollStartY - dy)).coerceIn(0f, drawerUi.maxScroll)
            drawerUi.scrollY = v
            drawerFling.track(v, event.eventTime)
            bottomView.invalidate()
        }
    }

    private fun onDrawerUp(event: MotionEvent, screenY: Float, cancelled: Boolean) {
        cancelDrawerLongPress()
        val dx = event.x / u
        val dy = screenY / u
        val kind = drawerPressedKind
        val idx = drawerPressedIndex
        drawerPressedKind = -1
        drawerPressedIndex = -1
        drawerUi.pressedKey = -1
        if (drawerLongFired) {
            drawerLongFired = false
            drawerMoved = false
            drawerScrollMode = false
            releaseDrawerPress(clearNow = true)
            return
        }
        val wasMoved = drawerMoved || drawerScrollMode
        val wasScroll = drawerScrollMode
        drawerMoved = false
        drawerScrollMode = false
        if (cancelled) {
            drawerFling.stop()
            releaseDrawerPress(clearNow = true)
            return
        }
        if (wasScroll) drawerFling.release(drawerUi.scrollY)
        val lay = bottomView.ensureDrawerLayout(drawerUi)

        if (drawerUi.pickerOpen) {
            val entry = drawerUi.pickerEntry
            drawerUi.pressedKind = 0; drawerUi.pressedIndex = -1
            bottomView.invalidate()
            if (kind == DrawerLayout.PK_PICK_OPTION && lay != null && entry != null) {
                if (wasMoved) return
                launchFromDrawer(entry, if (idx == 0) 0 else 1)
            } else if (kind == DrawerLayout.PK_PICK_CLOSE || (kind == -1 && idx == -2)) {
                closePicker()
            }
            return
        }

        if (drawerUi.searchFocused) {
            if (kind == DrawerLayout.PK_KEY && lay != null) {
                val key = lay.hitKey(dx, dy)
                if (key != null) handleKeyboardKey(key.code)
            }
            return
        }

        releaseDrawerPress()
        bottomView.invalidate()
        if (wasMoved) return
        when (kind) {
            DrawerLayout.HIT_MOON_BTN -> {
                clickHaptic()
                val nextMode = if (topView.m3.isDark) Prefs.THEME_MODE_LIGHT else Prefs.THEME_MODE_DARK
                Prefs.setThemeMode(service, nextMode)
                topView.syncTheme(service)
                bottomView.syncTheme(service)
                topView.invalidate()
                bottomView.invalidate()
            }
            DrawerLayout.PK_CLOSE -> {
                clickHaptic()
                closeDrawer()
            }
            DrawerLayout.PK_SEARCH -> {
                clickHaptic()
                setDrawerSearchFocus(true)
                bottomView.ensureDrawerLayout(drawerUi)
                bottomView.invalidate()
            }
            DrawerLayout.PK_SEARCH_CLEAR -> {
                clickHaptic()
                drawerUi.query = ""
                resetDrawerScroll()
                updateDrawerList()
                bottomView.invalidate()
            }
            DrawerLayout.PK_SORT -> {
                if (idx in 0..2 && lay != null && lay.sortRects[idx].contains(dx, dy)) {
                    clickHaptic()
                    drawerUi.sort = idx
                    driveDrawerSort(idx)
                    resetDrawerScroll()
                    updateDrawerList()
                    bottomView.invalidate()
                }
            }
            DrawerLayout.PK_FILTER -> {
                if (idx in 0..2 && lay != null && lay.chips[idx].contains(dx, dy)) {
                    clickHaptic()
                    drawerUi.filter = idx
                    driveDrawerFilter(idx)
                    resetDrawerScroll()
                    updateDrawerList()
                    bottomView.invalidate()
                }
            }
            DrawerLayout.PK_RESET -> {
                if (lay != null && lay.resetBtn.contains(dx, dy)) {
                    clickHaptic()
                    appRepository.resetRemembered()
                    updateDrawerList()
                    bottomView.invalidate()
                    showToast("已重置全部启动屏记忆")
                }
            }
            DrawerLayout.PK_EMPTY_RESET -> {
                if (lay != null && lay.emptyReset.contains(dx, dy)) {
                    clickHaptic()
                    drawerUi.query = ""
                    drawerUi.filter = 0
                    driveDrawerFilter(0)
                    resetDrawerScroll()
                    updateDrawerList()
                    bottomView.invalidate()
                }
            }
            DrawerLayout.PK_BADGE -> {
                if (lay != null && drawerDownIndex >= 0 && drawerDownIndex < drawerUi.filtered.size &&
                    lay.gridClip.contains(dx, dy) && !wasMoved
                ) {
                    val e = drawerUi.filtered[drawerDownIndex]
                    if (Prefs.getBool(service, Prefs.KEY_DRAWER_BADGE_TOGGLE, true)) {
                        clickHaptic()
                        val newScreen = if (e.screen == 0) 1 else 0
                        appRepository.saveScreen(e, newScreen)
                        updateDrawerList()
                        bottomView.invalidate()
                        showToast("${e.label}：已记住打开到${if (newScreen == 0) "上屏" else "下屏"}")
                    }
                }
            }
            DrawerLayout.PK_APP -> {
                if (lay != null && drawerDownIndex >= 0 && drawerDownIndex < drawerUi.filtered.size && lay.gridClip.contains(dx, dy)) {
                    val e = drawerUi.filtered[drawerDownIndex]
                    clickHaptic()
                    onDrawerAppClick(e)
                }
            }
        }
    }

    private fun onDrawerAppClick(e: AppEntry) {
        val remember = Prefs.getBool(service, Prefs.KEY_REMEMBER_SCREEN, true)
        val stored = Prefs.rememberedScreen(service, e.pkg)
        if (remember && stored < 0 && Prefs.getInt(service, Prefs.KEY_DEFAULT_SCREEN, 0) == 2) {
            openPicker(e)
            return
        }
        val screen = appRepository.effectiveScreen(e)
        launchFromDrawer(e, screen)
    }

    private fun openPicker(e: AppEntry) {
        if (drawerUi.pickerOpen) return
        drawerUi.pickerOpen = true
        drawerUi.pickerEntry = e
        releaseDrawerPress(clearNow = true)
        // 选屏弹层：有弹性地升起（SPATIAL）
        drawerPickAnim = animEngine.to(
            drawerPickAnim, drawerUi.pickAnim, 1f, SpringPreset.EXPRESSIVE_SPATIAL, update = uDrawerPick,
        )
        bottomView.ensureDrawerLayout(drawerUi)
        bottomView.invalidate()
    }

    private fun closePicker() {
        if (!drawerUi.pickerOpen) return
        releaseDrawerPress(clearNow = true)
        // 收起保持 CRITICAL 干脆不弹；结束回调里再清 pickerOpen / pickerEntry，避免弹层闪没
        drawerPickAnim = animEngine.to(
            drawerPickAnim, drawerUi.pickAnim, 0f, SpringPreset.CRITICAL,
            update = uDrawerPick,
            end = {
                drawerUi.pickAnim = 0f
                drawerUi.pickerOpen = false
                drawerUi.pickerEntry = null
                bottomView.invalidate()
            },
        )
        bottomView.invalidate()
    }

    private fun launchFromDrawer(e: AppEntry, screen: Int) {
        val label = e.label
        appRepository.launch(e, screen) { ok, fallback ->
            if (!ok) {
                showToast("无法打开 $label")
                return@launch
            }
            val remember = Prefs.getBool(service, Prefs.KEY_REMEMBER_SCREEN, true)
            if (remember || fallback) appRepository.saveScreen(e, screen)
            val where = if (screen == 0) "上屏" else "下屏"
            showToast("已在${where}打开 $label" + if (remember) " · 已记住此屏幕" else "")
            updateDrawerList()
            updateRecentsDock()
            bottomView.invalidate()
            val closeOnLaunch = Prefs.getBool(service, Prefs.KEY_DRAWER_CLOSE_ON_LAUNCH, true)
            if (drawerUi.active) {
                // 选屏弹层直接消失（应用已切到前台），不让动画回调再画一帧
                if (drawerUi.pickerOpen) {
                    drawerPickAnim?.let { animEngine.cancel(it) }
                    drawerPickAnim = null
                }
                drawerUi.pickAnim = 0f
                drawerUi.pickerOpen = false
                drawerUi.pickerEntry = null
                if (closeOnLaunch) closeDrawerAndRecents()
            }
        }
    }

    private fun launchDockApp(index: Int) {
        val e = recentsUi.dockApps.getOrNull(index) ?: return
        clickHaptic()
        val screen = appRepository.effectiveScreen(e)
        val label = e.label
        appRepository.launch(e, screen) { ok, fallback ->
            if (!ok) {
                showToast("无法打开 $label")
                return@launch
            }
            val remember = Prefs.getBool(service, Prefs.KEY_REMEMBER_SCREEN, true)
            if (remember || fallback) appRepository.saveScreen(e, screen)
            showToast("已在${if (screen == 0) "上屏" else "下屏"}打开 $label")
            closeRecents()
        }
    }

    private fun handleKeyboardKey(code: Int) {
        when (code) {
            DrawerLayout.CODE_DONE -> setDrawerSearchFocus(false)
            DrawerLayout.CODE_CLEAR -> drawerUi.query = ""
            DrawerLayout.CODE_BACK -> if (drawerUi.query.isNotEmpty()) drawerUi.query = drawerUi.query.dropLast(1)
            DrawerLayout.CODE_SPACE -> drawerUi.query += " "
            else -> if (code > 0) drawerUi.query += code.toChar()
        }
        resetDrawerScroll()
        updateDrawerList()
        bottomView.invalidate()
    }

    /* ======================= 轻点补发 / 触感 ======================= */

    private fun passthroughTap(x: Float, screenYValue: Float, fromTop: Boolean) {
        val sx = x.roundToInt().coerceIn(0, screenW - 1)
        val sy = screenYValue.roundToInt().coerceIn(0, screenH - 1)
        val token = ++passthroughSeq
        if (fromTop) {
            topPassthrough = true
            topPassthroughToken = token
        } else {
            bottomPassthrough = true
            bottomPassthroughToken = token
        }
        refreshWindows()
        val restore = Runnable {
            if (fromTop) {
                if (topPassthroughToken != token) return@Runnable
                topPassthrough = false
            } else {
                if (bottomPassthroughToken != token) return@Runnable
                bottomPassthrough = false
            }
            refreshWindows()
        }
        Shell.exec("input -d $displayId tap $sx $sy") { r ->
            if (!r.ok) Log.w(TAG, "passthrough tap failed ($sx,$sy): code=${r.code} ${r.err}")
            mainHandler.postDelayed(restore, PASSTHROUGH_SETTLE_MS)
        }
        mainHandler.postDelayed(restore, PASSTHROUGH_TIMEOUT_MS)
    }

    private fun vibrate(durationMs: Long, amplitude: Int) {
        val v = vibrator ?: return
        if (!v.hasVibrator()) return
        val effect = if (v.hasAmplitudeControl()) {
            android.os.VibrationEffect.createOneShot(durationMs, amplitude.coerceIn(1, 255))
        } else {
            android.os.VibrationEffect.createOneShot(durationMs, android.os.VibrationEffect.DEFAULT_AMPLITUDE)
        }
        runCatching { v.vibrate(effect) }
    }

    private fun tickHaptic() = vibrate(8L, 90)
    private fun confirmHaptic() = vibrate(18L, 160)
    private fun clickHaptic() = vibrate(10L, 110)

    /* ======================= DEBUG 验收广播（Release 零残留） ======================= */

    /** 仅 DEBUG：注册验收命令广播（Phase 5 在 FocusTest 模拟器里自动切页 / 截屏）。 */
    private fun registerDebugReceiver() {
        if (!BuildConfig.DEBUG) return
        val r = debugReceiver ?: return
        val filter = IntentFilter(ACTION_DEBUG_CMD)
        val ok = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                service.registerReceiver(r, filter, Context.RECEIVER_EXPORTED)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                service.registerReceiver(r, filter)
            }
        }.isSuccess
        debugReceiverRegistered = ok
        if (!ok) Log.w(TAG, "debug receiver register failed")
    }

    /**
     * 仅 DEBUG：验收命令分发。
     *
     * cmd 取值：open_perf / open_control / open_notifs / open_utility_pad / open_utility_kb /
     * open_sheet(+type 1..7) / open_recents / open_drawer / set_palette(+palette) /
     * set_theme(+mode 0..2) / inject_demo_perf / close。
     * Release 包里 [debugReceiver] 恒为 null，该方法不会被任何路径调用。
     */
    private fun onDebugCommand(intent: Intent?) {
        if (!BuildConfig.DEBUG || intent == null) return
        val cmd = intent.getStringExtra("cmd") ?: return
        when (cmd) {
            "open_perf" -> debugOpenPage(PagerRules.PAGE_PERF)
            "open_control" -> debugOpenPage(PagerRules.PAGE_CONTROL)
            "open_notifs" -> debugOpenPage(PagerRules.PAGE_NOTIFS)
            "open_utility_pad" -> debugOpenPage(PagerRules.PAGE_UTILITY, 0)
            "open_utility_kb" -> debugOpenPage(PagerRules.PAGE_UTILITY, 1)
            "open_sheet" -> {
                val type = intent.getIntExtra("type", SheetLayouts.SHEET_MEM)
                    .coerceIn(SheetLayouts.SHEET_MEM, SheetLayouts.SHEET_CAL)
                val page = when (type) {
                    SheetLayouts.SHEET_MEM, SheetLayouts.SHEET_THERMAL -> PagerRules.PAGE_PERF
                    SheetLayouts.SHEET_SHOT, SheetLayouts.SHEET_RECORD, SheetLayouts.SHEET_CAL -> PagerRules.PAGE_CONTROL
                    else -> PagerRules.PAGE_CONTROL
                }
                debugOpenPage(page)
                mainHandler.postDelayed({
                    if (type == SheetLayouts.SHEET_MEM) openMemSheet() else openSheet(type)
                }, 340L)
            }
            "open_recents" -> {
                settleTop(open = false, initialProgressVelocity = 0f)
                mainHandler.postDelayed({ firedRecents() }, 260L)
            }
            "open_drawer" -> {
                settleTop(open = false, initialProgressVelocity = 0f)
                mainHandler.postDelayed({ openDrawer() }, 260L)
            }
            "set_palette" -> {
                val palette = intent.getStringExtra("palette") ?: return
                Prefs.setPaletteId(service, palette)
                topView.syncTheme(service)
                bottomView.syncTheme(service)
                topView.invalidate()
                bottomView.invalidate()
            }
            "set_theme" -> {
                val mode = intent.getIntExtra("mode", Prefs.THEME_MODE_SYSTEM)
                    .coerceIn(Prefs.THEME_MODE_SYSTEM, Prefs.THEME_MODE_DARK)
                Prefs.setThemeMode(service, mode)
                topView.syncTheme(service)
                bottomView.syncTheme(service)
                topView.invalidate()
                bottomView.invalidate()
            }
            "inject_demo_perf" -> injectDemoPerf()
            "close" -> {
                closeSheet()
                settleTop(open = false, initialProgressVelocity = 0f)
                mainHandler.postDelayed({
                    if (bottomState == BOTTOM_RECENTS || bottomState == BOTTOM_RECENTS_CLOSING) closeRecents()
                    if (drawerProgress > 0f) closeDrawer()
                }, 200L)
            }
        }
    }

    /** 仅 DEBUG：直接打开顶面板并落到指定页（[utilTab] 仅实用工具页有效）。 */
    private fun debugOpenPage(page: Int, utilTab: Int = 0) {
        if (!BuildConfig.DEBUG) return
        settleTop(open = true, initialProgressVelocity = 0f)
        goPage(page, utilTabOverride = if (page == PagerRules.PAGE_UTILITY) utilTab else -1)
        if (page == PagerRules.PAGE_PERF) topView.ensurePerfLayout()
    }

    /**
     * 仅 DEBUG：注入一份逼真的演示数据（60 点实时曲线 + 4 热区温度 + 模拟进程 / Wi-Fi / 蓝牙）。
     * 只在收到 `inject_demo_perf` 广播时执行——任何正式采样路径都绝不写入假数据。
     */
    private fun injectDemoPerf() {
        if (!BuildConfig.DEBUG) return
        debugDemoPerfActive = true
        perfMonitor.stop()
        val n = 60
        fun series(base: Float, amp: Float, ripple: Float, phase: Float): FloatArray =
            FloatArray(n) { i ->
                val t = i / (n - 1f)
                val v = base + sin(phase + t * 6.2831855f * 2.1f) * amp +
                    sin(phase * 2.3f + t * 6.2831855f * 7.7f) * ripple
                if (v < 0f) 0f else v
            }

        val fpsCurve = series(116f, 5f, 2.4f, 0.4f)
        val cpuCurve = series(42f, 13f, 5f, 1.7f)
        val gpuCurve = series(31f, 10f, 4f, 2.9f)
        val pwrCurve = series(6.3f, 1.1f, 0.35f, 0.9f)
        val cpuTempCurve = series(53f, 3.5f, 0.7f, 1.1f)
        val gpuTempCurve = series(48f, 3f, 0.6f, 2.4f)
        val batTempCurve = series(34f, 1.1f, 0.2f, 0.2f)
        val skinTempCurve = series(38f, 1.4f, 0.25f, 3.1f)
        val frameCurve = FloatArray(n) { 1000f / fpsCurve[it].coerceAtLeast(1f) }

        topView.perfSnapshot = PerfSnapshot(
            fps = fpsCurve[n - 1],
            frameTimeMs = frameCurve[n - 1],
            avgFps = 114f,
            low1Fps = 98f,
            jitterMs = 0.7f,
            refreshHz = 120,
            fpsStatus = FpsStatus.ACTIVE,
            fpsSource = FpsSource.SURFACE_FLINGER,
            targetLayerLabel = "上屏 · 演示",
            stallCount = 0,
            cpuPercent = cpuCurve[n - 1].roundToInt(),
            cpuFreqGhz = 2.4f,
            cpuTempC = cpuTempCurve[n - 1],
            gpuPercent = gpuCurve[n - 1].roundToInt(),
            gpuFreqMhz = 680,
            gpuTempC = gpuTempCurve[n - 1],
            gpuModel = "Adreno 730",
            memUsedGb = 8.3f,
            memTotalGb = 12f,
            memAvailGb = 3.7f,
            memPercent = 69,
            memUsedMb = 8499L,
            memTotalMb = 12288L,
            memAvailMb = 3789L,
            powerWatts = pwrCurve[n - 1],
            isCharging = false,
            batteryPercent = 78,
            batteryTempC = batTempCurve[n - 1],
            skinTempC = skinTempCurve[n - 1],
            peakCpuC = 58f,
            peakGpuC = 54f,
            peakBatC = 36f,
            peakSkinC = 41f,
            fpsHistory = fpsCurve,
            fpsHistoryCount = n,
            frameTimeHistory = frameCurve,
            frameTimeHistoryCount = n,
            cpuHistory = cpuCurve,
            cpuHistoryCount = n,
            gpuHistory = gpuCurve,
            gpuHistoryCount = n,
            pwrHistory = pwrCurve,
            pwrHistoryCount = n,
            cpuTempHistory = cpuTempCurve,
            gpuTempHistory = gpuTempCurve,
            batTempHistory = batTempCurve,
            skinTempHistory = skinTempCurve,
            tempHistoryCount = n,
            paused = false,
            sampleIntervalMs = ui.perfIntervalMs,
            timestampMs = System.currentTimeMillis(),
            thermalWarnC = ui.thermalWarnC,
        )

        // 模拟 Wi-Fi / 蓝牙 / 后台进程（仅弹层验收用）
        state.wifiOn = true
        state.wifiSsid = "DuoGlide-Demo"
        state.wifiBandText = "5 GHz"
        state.wifiRssi = -48
        state.wifiLinkSpeedMbps = 1200
        state.wifiNetworks = listOf(
            WifiNetworkItem("DuoGlide-Demo", "02:00:00:00:00:01", -48, 5180, true, true),
            WifiNetworkItem("Studio-5G", "02:00:00:00:00:02", -61, 5745, true, false),
            WifiNetworkItem("Guest", "02:00:00:00:00:03", -72, 2437, false, false),
        )
        state.btOn = true
        state.btConnectedSummary = "演示手柄"
        state.btDevices = listOf(
            BtDeviceItem("演示手柄", "AC:12:00:00:00:01", true, 82, "手柄"),
            BtDeviceItem("演示耳机", "AC:12:00:00:00:02", false, -1, "音频"),
        )
        ui.memApps = listOf(
            RunningAppMem("com.miHoYo.Yuanshen", "原神", 8210, 1284f, false, -1, false),
            RunningAppMem("com.tencent.mm", "微信", 9321, 642f, false, -1, false),
            RunningAppMem("com.android.settings", "设置", 4102, 128f, true, 0, false),
            RunningAppMem(service.packageName, "DuoGlide", 3021, 96f, true, displayId, true),
            RunningAppMem("com.android.systemui", "系统界面", 1044, 210f, true, 0, true),
        )
        ui.memSelectedPkgs.clear()
        for (app in ui.memApps) if (app.cleanable && app.packageName !in ui.memWhitelistPkgs) {
            ui.memSelectedPkgs.add(app.packageName)
        }
        ui.memLoading = false
        state.updateLabels()
        topView.invalidate()
    }

    /* ======================= 生命周期 ======================= */

    fun setDebugHotzones(enabled: Boolean) {
        if (topView.debugHotzones == enabled) return
        topView.debugHotzones = enabled
        bottomView.debugHotzones = enabled
        topView.invalidate()
        bottomView.invalidate()
    }

    fun destroy() {
        stopHoldLoop()
        cancelDrawerLongPress()
        // 反注册偏好监听与 DEBUG 广播，释放采样线程与进程管理器，杜绝僵尸采样
        runCatching { prefs.unregisterOnSharedPreferenceChangeListener(prefListener) }
        if (debugReceiverRegistered) {
            runCatching { service.unregisterReceiver(debugReceiver) }
            debugReceiverRegistered = false
        }
        runCatching { perfMonitor.release() }
        runCatching { processManager.release() }
        // 先把所有惯性滚动停净并摘掉 stepper，再 cancelAll 收掉弹簧（不留任何帧回调）
        notifsFling.stop()
        sheetFling.stop()
        drawerFling.stop()
        cancelMotionSlots()
        cancelDrawerMotionSlots()
        animEngine.cancelAll()
        topAnim = null
        bottomAnim = null
        recentsAnim = null
        drawerAnim = null
        sheetAnimRef = null
        toastHideRunnable?.let { mainHandler.removeCallbacks(it) }
        mainHandler.removeCallbacksAndMessages(null)
        if (::system.isInitialized) system.release()
        mediaStore.release()
        NotificationStore.onChange = null
        InputBridge.onUnavailable = null
        InputBridge.stop()
        cancelRecentsAnims()
        if (::taskRepository.isInitialized) taskRepository.cancelSnapshots()
        snapshotDecoder.shutdownNow()
        appExecutor.shutdownNow()
        recentsUi.releaseBitmaps()
        appRepository.releaseIcons()
        runCatching { wm.removeViewImmediate(topView) }
        runCatching { wm.removeViewImmediate(bottomView) }
        attached = false
    }
}
