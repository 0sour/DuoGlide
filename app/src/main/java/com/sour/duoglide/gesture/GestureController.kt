package com.sour.duoglide.gesture

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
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
import com.sour.duoglide.MainActivity
import com.sour.duoglide.core.DebugTrace
import com.sour.duoglide.core.anim.AnimEngine
import com.sour.duoglide.core.anim.SpringPreset
import com.sour.duoglide.core.apps.AppEntry
import com.sour.duoglide.core.apps.AppRepository
import com.sour.duoglide.core.display.DisplayWatcher
import com.sour.duoglide.core.input.InputBridge
import com.sour.duoglide.core.layout.BRect
import com.sour.duoglide.core.layout.ConsoleLayout
import com.sour.duoglide.core.layout.DrawerLayout
import com.sour.duoglide.core.layout.NotifsLayout
import com.sour.duoglide.core.layout.PagerRules
import com.sour.duoglide.core.layout.RecentsMetrics
import com.sour.duoglide.core.layout.RecordSheetLayout
import com.sour.duoglide.core.layout.UtilityLayout
import com.sour.duoglide.core.media.MediaStore
import com.sour.duoglide.core.notify.NotificationStore
import com.sour.duoglide.core.prefs.Prefs
import com.sour.duoglide.core.shell.Shell
import com.sour.duoglide.core.system.SystemController
import com.sour.duoglide.core.system.SystemState
import com.sour.duoglide.core.tasks.TaskInfo
import com.sour.duoglide.core.tasks.TaskRepository
import com.sour.duoglide.core.tasks.TaskStackParser
import com.sour.duoglide.overlay.ConsolePainter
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
        private const val PT_SLIDER = 2
        private const val PT_PRESS = 3
        private const val PT_PANEL = 4
        private const val PT_SWIPE = 5
        private const val PT_SCROLL = 6
        private const val PT_CONSOLE_SLIDER = 7
        private const val PT_MEDIA_PROGRESS = 8
        private const val PT_UTIL_PAD = 9

        private const val PK_NONE = 0
        private const val PK_NAV = 1
        private const val PK_CLOSE = 2
        private const val PK_TILE = 3
        private const val PK_MAIN_BTN = 4
        private const val PK_MEDIA = 5
        private const val PK_CONSOLE_TAB = 6
        private const val PK_CONSOLE_SEG = 7
        private const val PK_CONSOLE_ACTION = 8
        private const val PK_NOTIF_HEADER = 9
        private const val PK_NOTIF_CARD = 10
        private const val PK_NOTIF_DISMISS = 11
        private const val PK_NOTIF_GRANT = 12
        private const val PK_SHEET = 13
        private const val PK_UTIL_TAB = 14
        private const val PK_UTIL_ACTION = 15
        private const val PK_UTIL_KEY = 16

        private const val STRIP_DP = 24f
        private const val HOLD_STILL_DELAY_MS = 48L
        private const val PASSTHROUGH_SETTLE_MS = 80L
        private const val PASSTHROUGH_TIMEOUT_MS = 1500L
        private const val TOAST_VISIBLE_MS = 1900L
        private const val LONG_PRESS_MS = 480L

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
    /** 顶部下拉达到 100% 进度所需的拖拽距离：0.62 屏高，让整屏控制台更容易跟手拉出。 */
    private val topDragSpanPx = screenH * 0.62f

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
    private var activeSlider = -1
    private var panelDownX = 0f
    private var panelDownY = 0f
    private var panelDownTime = 0L
    private var panelAxis = 0
    private var pressKind = PK_NONE
    private var pressIndex = -1
    private var pressValue = 0
    private var scrollDownY = 0f
    private var scrollStart = 0f
    private var activeConsoleSlider = -1
    private var pageAnim: AnimEngine.Anim? = null
    private var tabAnim: AnimEngine.Anim? = null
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
    private val hit = ConsoleLayout.Hit()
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
    private var sliderAnim: AnimEngine.Anim? = null
    private val tileAnims = arrayOfNulls<AnimEngine.Anim>(8)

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
    private var holdLastMoveMs = 0L
    private var holdChargeNow = 0f
    private var holdFrameScheduled = false

    private val holdFrameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            holdFrameScheduled = false
            if (bottomState != BOTTOM_HOLDING) return
            val now = SystemClock.uptimeMillis()
            if (holdStartMs == 0L) {
                if (now - holdLastMoveMs >= HOLD_STILL_DELAY_MS) {
                    holdStartMs = now
                    holdAnchorScreenY = bottomLastScreenY
                }
                scheduleHoldFrame()
                return
            }
            val elapsed = (now - holdStartMs).coerceAtLeast(0L)
            val holdMs = (Prefs.getInt(service, Prefs.KEY_HOLD_MS, 380).coerceIn(200, 800)).toLong()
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
        mediaStore.onChange = { if (topState == TOP_OPEN || topState == TOP_SETTLING) topView.invalidate() }
        NotificationStore.onChange = { onNotificationsChanged() }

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
            topView.layoutPanel()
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
        val bottomActive = bottomState != BOTTOM_IDLE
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

    /* ======================= 滑块按压 / 磁贴动画 ======================= */

    private fun animateSliderPress(down: Boolean) {
        sliderAnim?.let { animEngine.cancel(it) }
        val target = if (down) 1f else 0f
        val anim = animEngine.animate(
            start = ui.sliderPressAnim,
            target = target,
            preset = SpringPreset.FAST,
            update = {
                ui.sliderPressAnim = it.coerceIn(0f, 1f)
                topView.invalidate()
            },
            end = { sliderAnim = null },
        )
        sliderAnim = if (anim.isActive) anim else null
    }

    private fun syncTileAnimations(animate: Boolean) {
        for (i in 0 until 6) {
            val target = if (state.quickOn(i)) 1f else 0f
            if (!animate) {
                tileAnims[i]?.let { animEngine.cancel(it) }
                tileAnims[i] = null
                ui.tileOnAnim[i] = target
                continue
            }
            if (abs(ui.tileOnAnim[i] - target) <= 0.001f) continue
            tileAnims[i]?.let { animEngine.cancel(it) }
            val anim = animEngine.animate(
                start = ui.tileOnAnim[i],
                target = target,
                preset = SpringPreset.FAST,
                update = { v ->
                    ui.tileOnAnim[i] = v.coerceIn(0f, 1f)
                    topView.invalidate()
                },
                end = { tileAnims[i] = null },
            )
            tileAnims[i] = if (anim.isActive) anim else null
        }
    }

    private fun pulseTile(index: Int) {
        ui.pulseTile = index
        ui.pulseScale = 0.955f
        animEngine.animate(
            start = 0.955f,
            target = 1f,
            preset = SpringPreset.FAST,
            update = {
                ui.pulseScale = it
                topView.invalidate()
            },
            end = {
                ui.pulseTile = -1
                ui.pulseScale = 1f
                topView.invalidate()
            },
        )
    }

    private fun onSystemStateChanged() {
        if (topState == TOP_OPEN || topState == TOP_SETTLING) {
            syncTileAnimations(animate = topState == TOP_OPEN)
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
                    settlePageAnimations()

                    // 录屏设置弹层（模态）
                    if (ui.recordSheetOpen) {
                        val lay = topView.ensureRecordSheetLayout()
                        if (lay != null && lay.hit(dx, dy, hit)) {
                            if (hit.kind != RecordSheetLayout.HIT_INSIDE && hit.kind != RecordSheetLayout.HIT_OUTSIDE) {
                                panelTouch = PT_PRESS
                                pressKind = PK_SHEET
                                pressIndex = hit.kind
                                pressValue = hit.value
                                ui.sheetPressed = hit.kind
                                ui.sheetPressedValue = hit.value
                                topView.invalidate()
                                return true
                            }
                        }
                        panelTouch = PT_PANEL
                        return true
                    }

                    // 顶栏（页导航 / 关闭）
                    val tb = topView.topbarLayout()
                    if (tb != null) {
                        val navTarget = tb.hitNav(dx, dy, hit)
                        if (navTarget >= 0) {
                            panelTouch = PT_PRESS
                            pressKind = PK_NAV
                            pressIndex = hit.index
                            pressValue = navTarget
                            ui.pressedNav = navTarget
                            topView.invalidate()
                            return true
                        }
                        if (tb.hitClose(dx, dy)) {
                            panelTouch = PT_PRESS
                            pressKind = PK_CLOSE
                            ui.pressedClose = true
                            topView.invalidate()
                            return true
                        }
                    }

                    val handled = when (ui.page) {
                        1 -> handleConsoleDown(dx, dy)
                        2 -> handleNotifsDown(dx, dy)
                        3 -> handleUtilityDown(dx, dy)
                        else -> handleMainDown(dx, dy)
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
                val p = GestureMath.topProgress(dy, slopPx, topDragSpanPx + slopPx)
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

    private fun handleMainDown(dx: Float, dy: Float): Boolean {
        val lay = topView.panelLayout
        val hitTile = lay.hitTile(dx, dy)
        if (hitTile >= 0) {
            panelTouch = PT_PRESS
            pressKind = PK_TILE
            pressIndex = hitTile
            ui.pressedTile = hitTile
            topView.invalidate()
            return true
        }
        val hitBtn = lay.hitButton(dx, dy)
        if (hitBtn >= 0) {
            panelTouch = PT_PRESS
            pressKind = PK_MAIN_BTN
            pressIndex = hitBtn
            ui.pressedButton = hitBtn
            topView.invalidate()
            return true
        }
        val hitSlider = lay.hitSlider(dx, dy)
        if (hitSlider >= 0) {
            panelTouch = PT_SLIDER
            activeSlider = hitSlider
            ui.draggingSlider = hitSlider
            animateSliderPress(true)
            applySliderFromTouch(hitSlider, dx)
            topView.invalidate()
            return true
        }
        val m = lay.hitMedia(dx, dy)
        if (m == 4 && mediaStore.hasSession) {
            panelTouch = PT_MEDIA_PROGRESS
            ui.mediaSeeking = true
            ui.mediaSeekRatio = lay.mediaRatioAt(dx)
            topView.invalidate()
            return true
        } else if ((m == 1 || m == 2 || m == 3) && mediaStore.hasSession) {
            val idx = when (m) { 1 -> 0; 2 -> 1; else -> 2 }
            panelTouch = PT_PRESS
            pressKind = PK_MEDIA
            pressIndex = idx
            ui.pressedMedia = idx
            topView.invalidate()
            return true
        }
        return false
    }

    private fun handleConsoleDown(dx: Float, dy: Float): Boolean {
        val lay = topView.ensureConsoleLayout(ui.tab) ?: return false
        if (lay.hitHeader(dx, dy, hit)) {
            panelTouch = PT_PRESS
            pressKind = PK_CONSOLE_TAB
            pressIndex = hit.index
            ui.pressedConsoleKind = ConsolePainter.PK_HEADER
            ui.pressedConsoleIndex = 1 + hit.index
            topView.invalidate()
            return true
        }
        if (dy >= lay.bodyTop && dy <= lay.bodyBottom && dx >= lay.bodyL && dx <= lay.bodyR) {
            if (lay.hitBody(dx, dy + ui.consoleScrollY, hit)) {
                when (hit.kind) {
                    ConsoleLayout.HIT_SEG -> {
                        panelTouch = PT_PRESS
                        pressKind = PK_CONSOLE_SEG
                        pressIndex = hit.index
                        pressValue = hit.value
                        ui.pressedConsoleKind = ConsolePainter.PK_SEG
                        ui.pressedConsoleIndex = hit.index
                        ui.pressedConsoleValue = hit.value
                        topView.invalidate()
                        return true
                    }
                    ConsoleLayout.HIT_ACTION -> {
                        panelTouch = PT_PRESS
                        pressKind = PK_CONSOLE_ACTION
                        pressIndex = hit.index
                        ui.pressedConsoleKind = ConsolePainter.PK_ACTION
                        ui.pressedConsoleIndex = hit.index
                        topView.invalidate()
                        return true
                    }
                    ConsoleLayout.HIT_SLIDER -> {
                        panelTouch = PT_CONSOLE_SLIDER
                        activeConsoleSlider = hit.index
                        ui.draggingConsoleSlider = hit.index
                        animateSliderPress(true)
                        applyConsoleSlider(hit.index, dx)
                        topView.invalidate()
                        return true
                    }
                }
            }
        }
        return false
    }

    private fun handleNotifsDown(dx: Float, dy: Float): Boolean {
        val lay = topView.ensureNotifsLayout(ui) ?: return false
        if (lay.hitHeader(dx, dy, hit)) {
            panelTouch = PT_PRESS
            pressKind = PK_NOTIF_HEADER
            pressIndex = 1
            ui.pressedNotifKind = NotifsPainter.PKH_HEADER
            ui.pressedNotifIndex = 1
            topView.invalidate()
            return true
        }
        if (dy >= lay.bodyTop && dy <= lay.bodyBottom && dx >= lay.bodyL && dx <= lay.bodyR) {
            val yc = dy + ui.notifsScrollY
            if (lay.hitBody(dx, yc, hit)) {
                when (hit.kind) {
                    NotifsLayout.HIT_GRANT -> {
                        panelTouch = PT_PRESS
                        pressKind = PK_NOTIF_GRANT
                        ui.pressedNotifKind = NotifsPainter.PKH_GRANT
                        topView.invalidate()
                        return true
                    }
                    NotifsLayout.HIT_CARD -> {
                        panelTouch = PT_PRESS
                        pressKind = PK_NOTIF_CARD
                        pressIndex = hit.index
                        ui.pressedNotifKind = NotifsPainter.PKH_CARD
                        ui.pressedNotifIndex = hit.index
                        topView.invalidate()
                        return true
                    }
                    NotifsLayout.HIT_DISMISS -> {
                        panelTouch = PT_PRESS
                        pressKind = PK_NOTIF_DISMISS
                        pressIndex = hit.index
                        ui.pressedNotifKind = NotifsPainter.PKH_DISMISS
                        ui.pressedNotifIndex = hit.index
                        topView.invalidate()
                        return true
                    }
                }
            }
        }
        return false
    }

    private fun handleUtilityDown(dx: Float, dy: Float): Boolean {
        val lay = topView.ensureUtilityLayout(ui.utilTab) ?: return false
        val tab = lay.hitTab(dx, dy)
        if (tab >= 0) {
            panelTouch = PT_PRESS
            pressKind = PK_UTIL_TAB
            pressIndex = tab
            ui.utilPressedKind = 1
            ui.utilPressedIndex = tab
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
                else -> return false
            }
            topView.invalidate()
            return true
        }
        if (lay.kbClear.contains(dx, dy)) {
            panelTouch = PT_PRESS
            pressKind = PK_UTIL_ACTION
            pressIndex = 7
            ui.utilPressedKind = 5
            ui.utilPressedIndex = 0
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
            topView.invalidate()
            return true
        }
        return false
    }

    private fun handlePanelTouchMove(event: MotionEvent) {
        val dx = event.x / u
        val dy = event.y / u
        when (panelTouch) {
            PT_SLIDER -> applySliderFromTouch(activeSlider, dx)
            PT_CONSOLE_SLIDER -> applyConsoleSlider(activeConsoleSlider, dx)
            PT_UTIL_PAD -> handleUtilPadMove(event)
            PT_MEDIA_PROGRESS -> {
                ui.mediaSeekRatio = topView.panelLayout.mediaRatioAt(dx)
                topView.invalidate()
            }
            PT_PANEL -> handlePanelBlankMove(dx, dy)
            PT_SWIPE -> {
                ui.pageDragPx = (dx - panelDownX) * PagerRules.PAGE_DRAG_FACTOR
                topView.invalidate()
            }
            PT_SCROLL -> applyScroll(dy)
            PT_PRESS -> {
                val slopDesign = slopPx / u
                val rawX = dx - panelDownX
                val rawY = dy - panelDownY
                if (abs(rawX) > slopDesign || abs(rawY) > slopDesign) {
                    if (!ui.recordSheetOpen && ui.page != 3 && PagerRules.shouldStartHorizontal(rawX, rawY)) {
                        clearPressState()
                        panelTouch = PT_SWIPE
                        panelAxis = 1
                        ui.pageDragPx = rawX * PagerRules.PAGE_DRAG_FACTOR
                    } else if (!ui.recordSheetOpen && (ui.page == 1 || ui.page == 2) && PagerRules.shouldStartVertical(rawX, rawY)) {
                        clearPressState()
                        panelTouch = PT_SCROLL
                        panelAxis = 2
                        scrollDownY = panelDownY
                        scrollStart = if (ui.page == 1) ui.consoleScrollY else ui.notifsScrollY
                        applyScroll(dy)
                    } else {
                        clearPressState()
                        panelTouch = PT_NONE
                    }
                    topView.invalidate()
                }
            }
        }
    }

    private fun handlePanelBlankMove(dx: Float, dy: Float) {
        if (ui.recordSheetOpen || ui.page == 3) return
        val rawX = dx - panelDownX
        val rawY = dy - panelDownY
        if (panelAxis != 0) return
        if (PagerRules.shouldStartHorizontal(rawX, rawY)) {
            panelAxis = 1
            panelTouch = PT_SWIPE
            ui.pageDragPx = rawX * PagerRules.PAGE_DRAG_FACTOR
            topView.invalidate()
            return
        }
        if (PagerRules.shouldStartVertical(rawX, rawY) && (ui.page == 1 || ui.page == 2)) {
            panelAxis = 2
            panelTouch = PT_SCROLL
            scrollDownY = panelDownY
            scrollStart = if (ui.page == 1) ui.consoleScrollY else ui.notifsScrollY
            applyScroll(dy)
        }
    }

    private fun handlePanelTouchUp(event: MotionEvent, cancelled: Boolean) {
        val dx = event.x / u
        val dy = event.y / u
        when (panelTouch) {
            PT_SLIDER -> {
                val k = activeSlider
                activeSlider = -1
                ui.draggingSlider = -1
                panelTouch = PT_NONE
                animateSliderPress(false)
                if (!cancelled && k == 0) system.commitBrightness(state.brightness)
                topView.invalidate()
            }
            PT_CONSOLE_SLIDER -> {
                val idx = activeConsoleSlider
                activeConsoleSlider = -1
                ui.draggingConsoleSlider = -1
                panelTouch = PT_NONE
                animateSliderPress(false)
                if (!cancelled) commitConsoleSlider(idx)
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
                if (cancelled) {
                    topView.invalidate()
                    return
                }
                val nav = PagerRules.resolveSwipe(ui.page, ui.tab, rawX)
                when {
                    nav.page != ui.page -> {
                        clickHaptic()
                        goPage(nav.page)
                    }
                    nav.tab != ui.tab -> {
                        clickHaptic()
                        setTab(nav.tab, PagerRules.tabDirection(ui.tab, nav.tab))
                    }
                    else -> topView.invalidate()
                }
            }
            PT_SCROLL -> {
                panelTouch = PT_NONE
                panelAxis = 0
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
                if (ui.recordSheetOpen) {
                    val lay = topView.ensureRecordSheetLayout()
                    if (lay != null && !lay.sheet.contains(dx, dy)) closeRecordSheet()
                }
            }
            PT_PRESS -> {
                panelTouch = PT_NONE
                val k = pressKind
                val idx = pressIndex
                val val0 = pressValue
                clearPressState()
                topView.invalidate()
                if (cancelled) return
                val slopDesign = slopPx / u
                val moved = abs(dx - panelDownX) > slopDesign || abs(dy - panelDownY) > slopDesign
                if (moved) return
                when (k) {
                    PK_NAV -> {
                        val tb = topView.topbarLayout() ?: return
                        val t = tb.hitNav(dx, dy, hit)
                        if (t == val0) {
                            clickHaptic()
                            goPage(t)
                        }
                    }
                    PK_CLOSE -> {
                        val tb = topView.topbarLayout() ?: return
                        if (tb.hitClose(dx, dy)) {
                            clickHaptic()
                            settleTop(open = false, initialProgressVelocity = 0f)
                        }
                    }
                    PK_TILE -> if (idx >= 0 && topView.panelLayout.hitTile(dx, dy) == idx) {
                        clickHaptic()
                        activateTile(idx)
                        pulseTile(idx)
                    }
                    PK_MAIN_BTN -> if (idx >= 0 && topView.panelLayout.hitButton(dx, dy) == idx) {
                        clickHaptic()
                        activateButton(idx)
                    }
                    PK_MEDIA -> {
                        val m = topView.panelLayout.hitMedia(dx, dy)
                        val expect = when (idx) { 0 -> 1; 1 -> 2; else -> 3 }
                        if (m == expect) {
                            clickHaptic()
                            onMediaControl(idx)
                        }
                    }
                    PK_CONSOLE_TAB -> {
                        val lay = topView.ensureConsoleLayout(ui.tab)
                        if (lay != null && lay.hitHeader(dx, dy, hit) && hit.kind == ConsoleLayout.HIT_TAB && hit.index == idx) {
                            clickHaptic()
                            setTab(idx, PagerRules.tabDirection(ui.tab, idx))
                        }
                    }
                    PK_CONSOLE_SEG -> {
                        val lay = topView.ensureConsoleLayout(ui.tab)
                        if (lay != null && dy >= lay.bodyTop && dy <= lay.bodyBottom) {
                            if (lay.hitBody(dx, dy + ui.consoleScrollY, hit) &&
                                hit.kind == ConsoleLayout.HIT_SEG && hit.index == idx && hit.value == val0
                            ) {
                                clickHaptic()
                                onConsoleSeg(idx, val0)
                            }
                        }
                    }
                    PK_CONSOLE_ACTION -> {
                        val lay = topView.ensureConsoleLayout(ui.tab)
                        if (lay != null && dy >= lay.bodyTop && dy <= lay.bodyBottom) {
                            if (lay.hitBody(dx, dy + ui.consoleScrollY, hit) &&
                                hit.kind == ConsoleLayout.HIT_ACTION && hit.index == idx
                            ) {
                                clickHaptic()
                                onConsoleAction(idx)
                            }
                        }
                    }
                    PK_NOTIF_HEADER -> {
                        val lay = topView.ensureNotifsLayout(ui)
                        if (lay != null && lay.hitHeader(dx, dy, hit) && hit.kind == NotifsLayout.HIT_CLEAR_ALL) {
                            clickHaptic()
                            clearAllNotifs()
                        }
                    }
                    PK_NOTIF_CARD, PK_NOTIF_DISMISS -> {
                        val lay = topView.ensureNotifsLayout(ui)
                        if (lay != null && dy >= lay.bodyTop && dy <= lay.bodyBottom) {
                            if (lay.hitBody(dx, dy + ui.notifsScrollY, hit)) {
                                if (k == PK_NOTIF_CARD && hit.kind == NotifsLayout.HIT_CARD && hit.index == idx) {
                                    clickHaptic()
                                    onNotifCard(idx)
                                } else if (k == PK_NOTIF_DISMISS && hit.kind == NotifsLayout.HIT_DISMISS && hit.index == idx) {
                                    clickHaptic()
                                    onNotifDismiss(idx)
                                }
                            }
                        }
                    }
                    PK_NOTIF_GRANT -> {
                        val lay = topView.ensureNotifsLayout(ui)
                        if (lay != null && lay.hitBody(dx, dy, hit) && hit.kind == NotifsLayout.HIT_GRANT) {
                            clickHaptic()
                            onNotifGrant()
                        }
                    }
                    PK_SHEET -> {
                        val lay = topView.ensureRecordSheetLayout() ?: return
                        val hitOk = lay.hit(dx, dy, hit)
                        if (!hitOk) return
                        if (hit.kind == idx &&
                            ((idx != RecordSheetLayout.HIT_TARGET && idx != RecordSheetLayout.HIT_FPS) || hit.value == val0)
                        ) {
                            clickHaptic()
                            onSheetAction(idx, val0)
                        }
                    }
                    PK_UTIL_TAB -> {
                        val lay = topView.ensureUtilityLayout(ui.utilTab)
                        if (lay != null && lay.hitTab(dx, dy) == idx) {
                            clickHaptic()
                            setUtilTab(idx, if (idx > ui.utilTab) 1 else -1)
                        }
                    }
                    PK_UTIL_ACTION -> onUtilAction(idx, dx, dy)
                    PK_UTIL_KEY -> {
                        val lay = topView.ensureUtilityLayout(ui.utilTab)
                        if (lay != null && ui.utilTab == 1 && idx in lay.keys.indices && lay.hitKey(dx, dy) == idx) {
                            if (ui.utilHaptic) clickHaptic()
                            handleUtilityKey(lay.keys[idx].id)
                        }
                    }
                }
            }
        }
    }

    private fun applySliderFromTouch(k: Int, dx: Float) {
        val value = topView.panelLayout.sliderValueAt(k, dx)
        if (k == 0) system.setBrightnessLive(value) else system.setVolumeLive(value)
        // 实时拖动会改变静音态（音量归零 / 离开静音），同步磁贴高亮动画
        if (topState == TOP_OPEN) syncTileAnimations(animate = true)
        topView.invalidate()
    }

    private fun activateTile(i: Int) {
        when (i) {
            0 -> system.toggleWifi()
            1 -> system.toggleBluetooth()
            2 -> system.toggleDnd()
            3 -> system.toggleAirplane()
            4 -> system.toggleRotate()
            5 -> system.toggleMute()
            6 -> screenshotFlow()
            7 -> openRecordSheet()
            8 -> system.cyclePerformance()
            9 -> system.cycleFan()
            10 -> system.toggleRefresh()
            11 -> system.cycleFocusLock()
            12 -> system.cleanMemory()
            13 -> {
                goPage(PagerRules.PAGE_CONSOLE)
                setTab(PagerRules.TAB_DISPLAY, 1)
            }
            14 -> {
                goPage(PagerRules.PAGE_CONSOLE)
                setTab(PagerRules.TAB_TOOLS, 1)
            }
            15 -> goPage(PagerRules.PAGE_CONSOLE)
        }
    }

    private fun activateButton(b: Int) {
        when (b) {
            0 -> goPage(3)
            1 -> {
                settleTop(open = false, initialProgressVelocity = 0f)
                mainHandler.postDelayed({ system.openSettings() }, 280L)
            }
            2 -> settleTop(open = false, initialProgressVelocity = 0f)
        }
    }

    private fun screenshotFlow() {
        settleTop(open = false, initialProgressVelocity = 0f)
        mainHandler.postDelayed({
            hideForScreenshot = true
            refreshWindows()
            mainHandler.postDelayed({
                system.takeScreenshot {
                    hideForScreenshot = false
                    refreshWindows()
                }
            }, 70L)
        }, 300L)
    }

    private fun settleTop(open: Boolean, initialProgressVelocity: Float) {
        if (!open) resetControlView()
        topTargetOpen = open
        topAnim?.let { animEngine.cancel(it) }
        val start = topProgress
        val target = if (open) 1f else 0f
        if (open) {
            topState = TOP_OPEN
            syncTileAnimations(animate = false)
            topView.layoutPanel()
            system.onPanelOpening()
            syncTileAnimations(animate = true)
            topView.invalidate()
            mediaStore.startListening()
        } else {
            topState = TOP_SETTLING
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
        tabAnim?.let { animEngine.cancel(it) }
        tabAnim = null
        utilTabAnim?.let { animEngine.cancel(it) }
        utilTabAnim = null
        utilRippleAnim?.let { animEngine.cancel(it) }
        utilRippleAnim = null
        ui.page = 0
        ui.pageFrom = 0
        ui.pageDragPx = 0f
        ui.pageAnim = 1f
        ui.pageAnimating = false
        ui.tab = 0
        ui.tabFrom = 0
        ui.tabDir = 1
        ui.tabAnim = 1f
        ui.tabAnimating = false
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
        ui.consoleScrollY = 0f
        ui.notifsScrollY = 0f
        ui.draggingConsoleSlider = -1
        ui.mediaSeeking = false
        ui.mediaSeekRatio = 0f
        ui.recordSheetOpen = false
        ui.sheetPressed = 0
        ui.sheetPressedValue = 0
        ui.pressedConsoleKind = 0
        ui.pressedConsoleIndex = -1
        ui.pressedConsoleValue = 0
        ui.pressedNotifKind = 0
        ui.pressedNotifIndex = -1
        ui.pressedMedia = -1
        ui.pressedTile = -1
        ui.pressedButton = -1
        ui.pressedNav = -1
        ui.pressedClose = false
        activeConsoleSlider = -1
        activeSlider = -1
        panelAxis = 0
        pressKind = PK_NONE
        pressIndex = -1
        pressValue = 0
    }

    private fun settlePageAnimations() {
        if (ui.pageAnimating) {
            pageAnim?.let { animEngine.cancel(it) }
            pageAnim = null
            ui.pageAnim = 1f
            ui.pageAnimating = false
        }
        if (ui.tabAnimating) {
            tabAnim?.let { animEngine.cancel(it) }
            tabAnim = null
            ui.tabFrom = ui.tab
            ui.tabAnim = 1f
            ui.tabAnimating = false
        }
        if (ui.utilTabAnimating) {
            utilTabAnim?.let { animEngine.cancel(it) }
            utilTabAnim = null
            ui.utilTabFrom = ui.utilTab
            ui.utilTabAnim = 1f
            ui.utilTabAnimating = false
        }
        ui.pageDragPx = 0f
    }

    private fun clearPressState() {
        pressKind = PK_NONE
        pressIndex = -1
        pressValue = 0
        ui.pressedTile = -1
        ui.pressedButton = -1
        ui.pressedMedia = -1
        ui.pressedConsoleKind = 0
        ui.pressedConsoleIndex = -1
        ui.pressedConsoleValue = 0
        ui.pressedNotifKind = 0
        ui.pressedNotifIndex = -1
        ui.sheetPressed = 0
        ui.utilPressedKind = 0
        ui.utilPressedIndex = -1
        ui.sheetPressedValue = 0
        ui.pressedNav = -1
        ui.pressedClose = false
    }

    private fun goPage(n: Int) {
        val target = if (n in 0..3) n else 0
        if (target == ui.page) return
        if (ui.page == 3 && target != 3) InputBridge.stop()
        val old = ui.page
        pageAnim?.let { animEngine.cancel(it) }
        pageAnim = null
        ui.pageFrom = old
        ui.page = target
        ui.pageDragPx = 0f
        ui.pageAnim = 0f
        ui.pageAnimating = true
        clearPressState()
        when (target) {
            1 -> {
                ui.consoleScrollY = 0f
                topView.ensureConsoleLayout(ui.tab)
                if (ui.tab == PagerRules.TAB_PERF) refreshBgTaskCount()
            }
            2 -> {
                ui.notifsScrollY = 0f
                refreshNotifsPage()
            }
            3 -> {
                loadUtilPrefs()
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
                utilPadActive = false
                utilPadPointers = 0
                topView.ensureUtilityLayout(0)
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
            },
        )
        pageAnim = if (anim.isActive) anim else null
        topView.invalidate()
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
                Prefs.setInt(service, Prefs.KEY_UTIL_SPEED, v)
                showToast("指针速度 · " + when (v) { 0 -> "慢"; 2 -> "快"; else -> "标准" })
                topView.invalidate()
            }
            5 -> {
                if (ui.utilTab != 0) return
                if (!lay.hitPad(dx, dy, utilHit) || utilHit.kind != UtilityLayout.HIT_PAD_NATURAL) return
                if (ui.utilHaptic) clickHaptic()
                ui.utilNatural = !ui.utilNatural
                Prefs.setBool(service, Prefs.KEY_UTIL_NATURAL, ui.utilNatural)
                showToast("自然滚动 · " + if (ui.utilNatural) "开启" else "关闭")
                topView.invalidate()
            }
            6 -> {
                if (ui.utilTab != 0) return
                if (!lay.hitPad(dx, dy, utilHit) || utilHit.kind != UtilityLayout.HIT_PAD_HAPTIC) return
                ui.utilHaptic = !ui.utilHaptic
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
        clearPressState()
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

    private fun setTab(index: Int, dir: Int) {
        val t = index.coerceIn(0, PagerRules.TAB_COUNT - 1)
        if (t == ui.tab) return
        tabAnim?.let { animEngine.cancel(it) }
        tabAnim = null
        ui.tabFrom = ui.tab
        ui.tabDir = dir
        ui.tab = t
        ui.consoleScrollY = 0f
        topView.ensureConsoleLayout(t)
        if (t == PagerRules.TAB_PERF) refreshBgTaskCount()
        clearPressState()
        ui.tabAnim = 0f
        ui.tabAnimating = true
        val anim = animEngine.animate(
            start = 0f,
            target = 1f,
            preset = SpringPreset.CRITICAL,
            update = { v ->
                ui.tabAnim = v.coerceIn(0f, 1f)
                topView.invalidate()
            },
            end = {
                tabAnim = null
                ui.tabAnim = 1f
                ui.tabAnimating = false
                topView.invalidate()
            },
        )
        tabAnim = if (anim.isActive) anim else null
        topView.invalidate()
    }

    private fun onConsoleSeg(id: Int, value: Int) {
        when (id) {
            ConsoleLayout.SEG_SCREEN_MODE -> system.setScreenMode(value)
            ConsoleLayout.SEG_PERF -> system.setPerformanceMode(value)
            ConsoleLayout.SEG_FAN -> system.setFanMode(value)
            ConsoleLayout.SEG_REFRESH -> system.setRefreshHz(value)
            ConsoleLayout.SEG_FOCUS -> system.setFocusLock(value)
            ConsoleLayout.SEG_AUDIO -> system.setAudioRoute(value)
        }
    }

    private fun onConsoleAction(id: Int) {
        when (id) {
            ConsoleLayout.ACT_CLEAN -> system.cleanMemory()
            ConsoleLayout.ACT_RESET_DISPLAY -> system.resetDisplayDefaults()
            ConsoleLayout.ACT_RECORD -> openRecordSheet()
            ConsoleLayout.ACT_DRAWER -> {
                settleTop(open = false, initialProgressVelocity = 0f)
                mainHandler.postDelayed({ firedRecents() }, 300L)
            }
        }
    }

    private fun applyConsoleSlider(sliderIndex: Int, dxDesign: Float) {
        val lay = topView.ensureConsoleLayout(ui.tab) ?: return
        if (sliderIndex !in lay.sliders.indices) return
        val s = lay.sliders[sliderIndex]
        val v = s.valueAt(dxDesign)
        when (s.id) {
            ConsoleLayout.SL_BRIGHT_DUAL -> system.setBrightnessChannelLive(SystemController.CHANNEL_DUAL, v)
            ConsoleLayout.SL_BRIGHT_UPPER -> system.setBrightnessChannelLive(SystemController.CHANNEL_UPPER, v)
            ConsoleLayout.SL_BRIGHT_LOWER -> system.setBrightnessChannelLive(SystemController.CHANNEL_LOWER, v)
            ConsoleLayout.SL_VOL_MAIN -> system.setVolumeChannelLive(SystemController.VOL_MAIN, v)
            ConsoleLayout.SL_VOL_LOWER -> system.setVolumeChannelLive(SystemController.VOL_LOWER, v)
            ConsoleLayout.SL_VOL_MEDIA -> system.setVolumeChannelLive(SystemController.VOL_MEDIA, v)
            ConsoleLayout.SL_TEMP_UPPER -> system.setCalibration(v, state.tempLower, state.satUpper, state.satLower)
            ConsoleLayout.SL_TEMP_LOWER -> system.setCalibration(state.tempUpper, v, state.satUpper, state.satLower)
            ConsoleLayout.SL_SAT_UPPER -> system.setCalibration(state.tempUpper, state.tempLower, v, state.satLower)
            ConsoleLayout.SL_SAT_LOWER -> system.setCalibration(state.tempUpper, state.tempLower, state.satUpper, v)
        }
        topView.invalidate()
    }

    private fun commitConsoleSlider(sliderIndex: Int) {
        val lay = topView.ensureConsoleLayout(ui.tab) ?: return
        if (sliderIndex !in lay.sliders.indices) return
        val s = lay.sliders[sliderIndex]
        when (s.id) {
            ConsoleLayout.SL_BRIGHT_DUAL -> system.commitBrightnessChannel(SystemController.CHANNEL_DUAL, state.brightness)
            ConsoleLayout.SL_BRIGHT_UPPER -> system.commitBrightnessChannel(SystemController.CHANNEL_UPPER, state.brightnessUpper)
            ConsoleLayout.SL_BRIGHT_LOWER -> system.commitBrightnessChannel(SystemController.CHANNEL_LOWER, state.brightnessLower)
            ConsoleLayout.SL_VOL_LOWER -> commitLowerVolume()
            ConsoleLayout.SL_TEMP_UPPER, ConsoleLayout.SL_TEMP_LOWER -> {
                showToast("色温校准 · 已保存（系统暂仅开放全局饱和度）")
            }
            ConsoleLayout.SL_SAT_UPPER, ConsoleLayout.SL_SAT_LOWER -> {
                system.applySaturationCalibration()
                val avg = ((state.satUpper + state.satLower) / 2f).roundToInt().coerceIn(0, 100)
                showToast("饱和度 · 已应用（全局近似 $avg%）")
            }
            else -> Unit
        }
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

    private fun currentMaxScroll(): Float = when (ui.page) {
        1 -> topView.ensureConsoleLayout(ui.tab)?.maxScroll ?: 0f
        2 -> topView.ensureNotifsLayout(ui)?.maxScroll ?: 0f
        else -> 0f
    }

    private fun applyScroll(yDesign: Float) {
        val maxS = currentMaxScroll()
        val v = (scrollStart + (scrollDownY - yDesign)).coerceIn(0f, maxS)
        if (ui.page == 1) ui.consoleScrollY = v else ui.notifsScrollY = v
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
        if (topState == TOP_OPEN && ui.page == 2 && !ui.recordSheetOpen) {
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

    /* ======================= 录屏设置弹层 ======================= */

    private fun openRecordSheet() {
        ui.recordSheetOpen = true
        ui.sheetPressed = 0
        ui.sheetPressedValue = 0
        panelTouch = PT_NONE
        clearPressState()
        topView.ensureRecordSheetLayout()
        topView.invalidate()
    }

    private fun closeRecordSheet() {
        ui.recordSheetOpen = false
        ui.sheetPressed = 0
        ui.sheetPressedValue = 0
        topView.invalidate()
    }

    private fun onSheetAction(kind: Int, value: Int) {
        when (kind) {
            RecordSheetLayout.HIT_CLOSE, RecordSheetLayout.HIT_CANCEL -> closeRecordSheet()
            RecordSheetLayout.HIT_START -> {
                closeRecordSheet()
                settleTop(open = false, initialProgressVelocity = 0f)
                mainHandler.postDelayed({ system.startRecordingPlaceholder() }, 320L)
            }
            RecordSheetLayout.HIT_TARGET -> system.setRecordTarget(value)
            RecordSheetLayout.HIT_FPS -> system.setRecordFps(value)
            RecordSheetLayout.HIT_AUDIO -> system.setRecordInternal(!state.recordInternal)
            RecordSheetLayout.HIT_MIC -> system.setRecordMic(!state.recordMic)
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
                        holdLastMoveMs = SystemClock.uptimeMillis()
                        if (holdStartMs != 0L) {
                            val dyUp = bottomDownScreenY - screenY
                            if (!GestureMath.isWithinHoldTolerance(screenY, holdAnchorScreenY, holdTolerancePx, dyUp, bottomThresholdPx)) {
                                cancelHold()
                            }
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
        holdStartMs = 0L
        holdLastMoveMs = SystemClock.uptimeMillis()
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
        drawerUi.active = true
        drawerUi.resetTransient()
        loadDrawerPrefs()
        drawerUi.filter = 0
        drawerUi.query = ""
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
        clearDrawerPress()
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
        clearDrawerPress()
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
        val lay = bottomView.ensureDrawerLayout(drawerUi) ?: return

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
                drawerUi.searchFocused = false
                drawerPressedKind = -1
                drawerPressedIndex = -2
                bottomView.invalidate()
            }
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
            clearDrawerPress()
            return
        }
        val wasMoved = drawerMoved || drawerScrollMode
        drawerMoved = false
        drawerScrollMode = false
        if (cancelled) {
            clearDrawerPress()
            return
        }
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

        clearDrawerPress()
        bottomView.invalidate()
        if (wasMoved) return
        when (kind) {
            DrawerLayout.PK_CLOSE -> {
                clickHaptic()
                closeDrawer()
            }
            DrawerLayout.PK_SEARCH -> {
                clickHaptic()
                drawerUi.searchFocused = true
                bottomView.ensureDrawerLayout(drawerUi)
                bottomView.invalidate()
            }
            DrawerLayout.PK_SEARCH_CLEAR -> {
                clickHaptic()
                drawerUi.query = ""
                drawerUi.scrollY = 0f
                updateDrawerList()
                bottomView.invalidate()
            }
            DrawerLayout.PK_SORT -> {
                if (idx in 0..2 && lay != null && lay.sortRects[idx].contains(dx, dy)) {
                    clickHaptic()
                    drawerUi.sort = idx
                    drawerUi.scrollY = 0f
                    updateDrawerList()
                    bottomView.invalidate()
                }
            }
            DrawerLayout.PK_FILTER -> {
                if (idx in 0..2 && lay != null && lay.chips[idx].contains(dx, dy)) {
                    clickHaptic()
                    drawerUi.filter = idx
                    drawerUi.scrollY = 0f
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
                    drawerUi.scrollY = 0f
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
        drawerUi.pickerOpen = true
        drawerUi.pickerEntry = e
        clearDrawerPress()
        bottomView.ensureDrawerLayout(drawerUi)
        bottomView.invalidate()
    }

    private fun closePicker() {
        drawerUi.pickerOpen = false
        drawerUi.pickerEntry = null
        clearDrawerPress()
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
            DrawerLayout.CODE_DONE -> drawerUi.searchFocused = false
            DrawerLayout.CODE_CLEAR -> drawerUi.query = ""
            DrawerLayout.CODE_BACK -> if (drawerUi.query.isNotEmpty()) drawerUi.query = drawerUi.query.dropLast(1)
            DrawerLayout.CODE_SPACE -> drawerUi.query += " "
            else -> if (code > 0) drawerUi.query += code.toChar()
        }
        drawerUi.scrollY = 0f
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
        animEngine.cancelAll()
        topAnim = null
        bottomAnim = null
        recentsAnim = null
        drawerAnim = null
        sliderAnim = null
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
