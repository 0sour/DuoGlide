package com.sour.duoglide.settings

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.MotionEvent
import android.view.View
import com.sour.duoglide.BuildConfig
import com.sour.duoglide.core.anim.AnimEngine
import com.sour.duoglide.core.anim.FlingScroller
import com.sour.duoglide.core.anim.MotionMath
import com.sour.duoglide.core.anim.SpringPreset
import com.sour.duoglide.core.apps.AppEntry
import com.sour.duoglide.core.apps.AppRepository
import com.sour.duoglide.core.display.DisplayWatcher
import com.sour.duoglide.core.notify.NotificationStore
import com.sour.duoglide.core.prefs.Prefs
import com.sour.duoglide.core.shell.Shell
import com.sour.duoglide.overlay.Icons
import com.sour.duoglide.overlay.M3PaletteSpec
import com.sour.duoglide.overlay.M3Palettes
import com.sour.duoglide.overlay.M3Theme
import com.sour.duoglide.overlay.M3Tokens
import com.sour.duoglide.service.GestureAccessibilityService
import rikka.shizuku.Shizuku
import kotlin.math.abs

/**
 * 设置与主题（Android 16 · Material 3 Expressive，1280×960 自绘画布）。
 *
 * 布局 1:1 对照 `原型/性能检测台/settings.html`：
 * - 左侧栏 `.sidebar`：`x = 20..324`、`y = 20..940`、圆角 34 —— 品牌块 → 7 个 68 高导航胶囊 →
 *   底部「无网络权限 · 仅本机」+ 58 高「进入性能检测台」主按钮；
 * - 右侧内容栏 `.content-col`：`x = 348..1252`（宽 904）—— 68 高 `content-head`（38 号大标题 +
 *   20 号副标题 + 实用工具药丸 / 日夜圆钮 / 完成圆钮），其下 `y = 104..940` 为滚动视口；
 * - 分区 0 为 `.ready-hero`（232 高）+ `.perm-grid` 2×2 权限卡；分区 1 为色彩模式 / 6 套色板 /
 *   实时联动预览三张白卡；分区 2..6 沿用原有分组卡片内容与逻辑。
 *
 * 字号纪律：掌机小屏下所有文字一律 ≥ 20f（正文 20f / 标题 22f Bold / 分区主标题 34f / Hero 56f）。
 *
 * 功能全部为真实系统能力：
 * - 无障碍 / Shizuku / 通知使用权 / 悬浮窗的真实状态检查与跳转（[refreshPermissions] / [performPerm]）；
 * - 应用启动屏记忆（AppRepository + Prefs，真实读写）；
 * - 双屏色温饱和度校准（Shizuku `cmd color_display` 写入全局饱和度）；
 * - 6 套成套动态主题色 + 日夜模式实时切换（M3Theme + M3Palettes，切换后整块画布即时换色）。
 *
 * 绘制纪律：onDraw 零分配 —— Hit / SliderZone 用定长对象池，RectF / Path / Paint / 换行结果全部在
 * 构造期创建并复用，逐帧只写字段，不在 onDraw 内 new 任何绘制对象。
 */
class SettingsView(context: Context) : View(context) {

    /* ==================================================================
     * 0 · 主题与基础设施
     * ================================================================== */

    private val m3 = M3Theme()
    private val t: M3Tokens get() = m3.tokens

    private val handler = Handler(Looper.getMainLooper())
    private val activity: Activity? = context as? Activity

    /** 当前成套主题色规格（随切换更新，避免逐帧查表）。 */
    private var curSpec: M3PaletteSpec = M3Palettes.byId(Prefs.DEFAULT_PALETTE)

    /** 设计坐标 → 设备像素的缩放与居中偏移。 */
    private var ui = 1f
    private var offX = 0f
    private var offY = 0f

    /** 密度补偿（320dpi 设备为 1）：只用于极细描边的锐度微调。 */
    private var u = 1f

    /* 绘制对象：构造期一次性创建，onDraw 内绝不 new */
    private val auxFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val auxStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val iconPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val wheelPath = Path()
    private val panelPath = Path()
    private val iconDst = RectF()

    /** 引导弹层左侧面板的圆角（只保留左侧两个大圆角）。 */
    private val panelRadii = floatArrayOf(38f, 38f, 0f, 0f, 0f, 0f, 38f, 38f)

    /* 弹层按钮（预分配，避免逐帧创建矩形） */
    private val rcPrev = RectF(552f, 736f, 692f, 792f)
    private val rcGrant = RectF(704f, 736f, 894f, 792f)
    private val rcNext = RectF(906f, 736f, 1122f, 792f)
    private val rcClose = RectF(1066f, 172f, 1122f, 228f)

    /** 文本换行缓存（只用于少数静态长文案；设置行走 Row 自身的缓存）。 */
    private val wrapCache = HashMap<String, Array<String>>(48)
    private val noLines = arrayOf<String>()

    /* ==================================================================
     * 1 · 页面状态
     * ================================================================== */

    private var section = 0
    private var scrollY = 0f
    private var maxScroll = 0f
    private var contentBottom = 0f

    /** 分区 2..4 的顶部子分段选中位（settings.html `.subtabs`），按分区各存一份。 */
    private val subTabSel = IntArray(7)

    /* ==================================================================
     * 1.1 · 动效基础设施（Android 16 · M3 Expressive）
     *
     * 铁律：
     * - 只有弹簧在跑时才存在 Choreographer 帧回调，稳态 **零帧回调、零分配**；
     * - 所有槽位复用 `AnimEngine.to(...)` 的 retarget 语义，打断无跳变；
     * - onPause / destroy 一律 `fling.stop()` + `anim.cancelAll()`，离页 0 残留回调。
     * ================================================================== */

    private val anim = AnimEngine()
    private val fling = FlingScroller()

    /** 惯性滚动逐帧步进：复用同一个 Stepper 实例，每帧不分配任何对象。 */
    private val flingStepper = AnimEngine.Stepper { dt ->
        val live = fling.step(dt)
        scrollY = fling.position.coerceIn(0f, maxScroll)
        invalidate()
        live
    }

    /* 分区切换：导航轨滑动胶囊 + 内容区 Shared Axis Y */
    private var railIndicatorPos = 0f
    private var railAnim: AnimEngine.Anim? = null
    private var sectionFade = 1f
    private var sectionDir = 1
    private var sectionFadeAnim: AnimEngine.Anim? = null

    /* 惯性滚动速度估算（轻量 EMA，零 VelocityTracker 分配） */
    private var lastTouchY = 0f
    private var lastTouchTime = 0L
    private var scrollVelocity = 0f

    /* M3 开关：定长零分配动画池（按偏好 key 复用槽位） */
    private val swKeys = arrayOfNulls<String>(SW_CAPACITY)
    private val swValues = FloatArray(SW_CAPACITY)
    private val swTargets = FloatArray(SW_CAPACITY)
    private val swDefs = BooleanArray(SW_CAPACITY)
    private val swAnims = arrayOfNulls<AnimEngine.Anim>(SW_CAPACITY)
    private var swCount = 0

    /* 联动分段胶囊：滑动选择位的定长池 */
    private val segKeys = arrayOfNulls<String>(SEG_CAPACITY)
    private val segValues = FloatArray(SEG_CAPACITY)
    private val segAnims = arrayOfNulls<AnimEngine.Anim>(SEG_CAPACITY)
    private var segCount = 0
    private val segX = FloatArray(8)
    private val segW = FloatArray(8)

    /* 色板弹性环 */
    private var palettePop = 1f
    private var palettePopAnim: AnimEngine.Anim? = null

    private var toastText = ""
    private var toastAlpha = 0f
    private var toastAnim: AnimEngine.Anim? = null
    private val toastHide = Runnable { fadeToastOut() }

    /* 触摸 */
    private var downX = 0f
    private var downY = 0f
    private var downScroll = 0f
    private var moved = false
    private var dragging = false
    private var activeZone: SliderZone? = null
    private var pressCode = 0
    private var pressArg = 0

    /* 弹层 */
    private var guideOpen = false
    private var guideClosing = false
    private var guideStep = 0
    private var guideAnim = 0f
    private var guideAnimRef: AnimEngine.Anim? = null
    private var guideStepFade = 1f
    private var guideStepDir = 1
    private var guideStepFadeAnim: AnimEngine.Anim? = null
    private var confirmOpen = false
    private var confirmClosing = false
    private var resetAnim = 0f
    private var resetAnimRef: AnimEngine.Anim? = null
    private var confirmTitle = ""
    private var confirmDesc = ""
    private var confirmOkText = "确认"
    private var confirmAction = 0

    /* 真实系统权限：0 无障碍 / 1 Shizuku / 2 通知使用权 / 3 悬浮窗 */
    private val permOk = BooleanArray(4)
    private var readyCount = 0

    /* 应用启动屏记忆 */
    private val appRepo = AppRepository(context.applicationContext, displayId())
    private var memApps: List<AppEntry> = emptyList()
    private var memLoading = true

    private val shizukuListener = Shizuku.OnRequestPermissionResultListener { _, _ ->
        post { refreshPermissions(); invalidate() }
    }

    init {
        setLayerType(LAYER_TYPE_HARDWARE, null)
        isClickable = true
        m3.syncFromContext(context)
        curSpec = M3Palettes.byId(m3.paletteId)
        refreshPermissions()
        loadMemoryApps()
    }

    /* ---------------- 生命周期（由 MainActivity 转发） ---------------- */

    fun onResume() {
        // 尊重系统「移除动画」：关闭后所有弹簧直接跳终态，不再申请帧回调。
        anim.syncSystemScale(context)
        settleVisualState()
        runCatching { Shizuku.addRequestPermissionResultListener(shizukuListener) }
        m3.syncFromContext(context)
        curSpec = M3Palettes.byId(m3.paletteId)
        refreshPermissions()
        memApps.forEach { e -> Prefs.rememberedScreen(context, e.pkg).let { if (it >= 0) e.screen = it } }
        invalidate()
    }

    fun onPause() {
        runCatching { Shizuku.removeRequestPermissionResultListener(shizukuListener) }
        // 离页即清零：不留惯性、不留帧回调、不留半程动画的中间态。
        handler.removeCallbacks(toastHide)
        fling.stop()
        anim.removeStepper(flingStepper)
        anim.cancelAll()
    }

    fun destroy() {
        handler.removeCallbacksAndMessages(null)
        fling.stop()
        anim.removeStepper(flingStepper)
        anim.cancelAll()
        appRepo.releaseIcons()
    }

    /**
     * 把全部动画值对齐到「真实状态」：回到本页时绝不把半程动画定格成视觉 bug。
     *
     * 直接丢弃槽位引用而不是 `anim.snap()` —— snap 会触发 end 回调（例如把引导弹层关掉），
     * 这不是恢复现场想要的结果。
     */
    private fun settleVisualState() {
        railAnim = null
        railIndicatorPos = section.toFloat()
        sectionFadeAnim = null
        sectionFade = 1f
        palettePopAnim = null
        palettePop = 1f

        guideAnimRef = null
        guideClosing = false
        guideAnim = if (guideOpen) 1f else 0f
        guideStepFadeAnim = null
        guideStepFade = 1f
        guideStepDir = 1

        resetAnimRef = null
        confirmClosing = false
        resetAnim = if (confirmOpen) 1f else 0f

        toastAnim = null
        toastAlpha = 0f

        for (i in 0 until swCount) {
            swAnims[i] = null
            val key = swKeys[i] ?: continue
            val v = if (prefBool(key, swDefs[i])) 1f else 0f
            swValues[i] = v
            swTargets[i] = v
        }
        val mode = Prefs.themeMode(context).coerceIn(0, 2).toFloat()
        for (i in 0 until segCount) {
            segAnims[i] = null
            if (segKeys[i] == KEY_THEME_SEG) segValues[i] = THEME_MODE_VALUES.indexOf(mode.toInt()).coerceAtLeast(0).toFloat()
        }
    }

    /* ---------------- 调试入口（MainActivity · DEBUG） ---------------- */

    /** 直接跳到某个分区（0..6）。 */
    fun debugSection(index: Int) {
        // 调试直跳：snap 到位，不播放入场位移（避免冷启动第一帧闪一下）。
        applySection(index.coerceIn(0, 6), animate = false)
    }

    /** 直接应用某套主题色（emerald / cobalt / terracotta / iris / rose / graphite）。 */
    fun debugPalette(id: String?) {
        val pid = id?.trim().orEmpty()
        if (pid.isEmpty()) return
        applyPalette(M3Palettes.byId(pid).id, silent = true, animate = false)
    }

    /** 直接切换主题模式（0 跟随系统 / 1 浅色 / 2 深色），不弹提示。 */
    fun debugThemeMode(mode: Int) {
        Prefs.setThemeMode(context, mode)
        m3.syncFromContext(context)
        curSpec = M3Palettes.byId(m3.paletteId)
        palettePop = 1f
        snapSeg(KEY_THEME_SEG, THEME_MODE_VALUES.indexOf(mode.coerceIn(0, 2)).coerceAtLeast(0))
        invalidate()
    }

    /** 打开 5 步引导弹层。 */
    fun debugOpenGuide() {
        openGuide(0)
    }

    /* ==================================================================
     * 2 · 坐标与尺寸
     * ================================================================== */

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        ui = minOf(w / W, h / H)
        offX = (w - W * ui) * 0.5f
        offY = (h - H * ui) * 0.5f
        u = (resources.displayMetrics.density / 2f).coerceIn(0.5f, 6f)
    }

    private fun toDesignX(x: Float) = (x - offX) / ui
    private fun toDesignY(y: Float) = (y - offY) / ui

    private fun displayId(): Int {
        val lower = runCatching { DisplayWatcher(context.applicationContext).current() }.getOrNull()
        return lower?.displayId ?: 2
    }

    /* ==================================================================
     * 3 · 数据访问
     * ================================================================== */

    private fun prefInt(key: String, def: Int) = Prefs.getInt(context, key, def)
    private fun prefBool(key: String, def: Boolean) = Prefs.getBool(context, key, def)

    /** 悬浮 Snackbar：弹簧淡入 → 1.8 s 后弹簧淡出，全程零硬跳。 */
    private fun toast(text: String) {
        toastText = text
        handler.removeCallbacks(toastHide)
        handler.postDelayed(toastHide, TOAST_HOLD_MS)
        toastAnim = anim.to(
            toastAnim, toastAlpha, 1f, SpringPreset.EXPRESSIVE_EFFECTS,
            update = { toastAlpha = it; invalidate() },
        )
    }

    private fun fadeToastOut() {
        toastAnim = anim.to(
            toastAnim, toastAlpha, 0f, SpringPreset.EXPRESSIVE_EFFECTS,
            update = { toastAlpha = it; invalidate() },
        )
    }

    /** 真实读取 4 项系统权限；徽标只统计前 3 项（无障碍 / Shizuku / 通知使用权）。 */
    fun refreshPermissions() {
        val enabled = runCatching {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: ""
        }.getOrDefault("")
        val a11y = enabled.split(':').any {
            it.equals("${context.packageName}/${GestureAccessibilityService::class.java.name}", ignoreCase = true)
        }
        val shizuku = runCatching {
            Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        val notif = runCatching { NotificationStore.isGranted(context) }.getOrDefault(false)
        val overlay = runCatching { Settings.canDrawOverlays(context) }.getOrDefault(false) || a11y
        permOk[0] = a11y
        permOk[1] = shizuku
        permOk[2] = notif
        permOk[3] = overlay
        readyCount = (if (a11y) 1 else 0) + (if (shizuku) 1 else 0) + (if (notif) 1 else 0)
    }

    /** 异步加载应用列表（只解码前 9 个图标，避免一次性吃满内存）。 */
    private fun loadMemoryApps() {
        memLoading = true
        Thread {
            val list = runCatching { appRepo.loadApps(iconLimit = 9) }.getOrDefault(emptyList())
            handler.post {
                memApps = list
                memLoading = false
                invalidate()
            }
        }.apply { isDaemon = true }.start()
    }

    /* ==================================================================
     * 4 · 对象池（零分配命中区 / 滑块区）
     * ================================================================== */

    private class Hit {
        var l = 0f
        var top = 0f
        var r = 0f
        var b = 0f
        var code = 0
        var ctl: Any? = null
        var arg = 0
        fun has(x: Float, y: Float) = x >= l && x <= r && y >= top && y <= b
    }

    private class SliderZone {
        var key = ""
        var min = 0
        var max = 100
        var step = 1
        var l = 0f
        var r = 0f
        var cy = 0f
        var action = 0
        var value = 0
    }

    private val screenHits = Array(48) { Hit() }
    private var screenHitCount = 0
    private val contentHits = Array(360) { Hit() }
    private var contentHitCount = 0
    private val zones = Array(20) { SliderZone() }
    private var zoneCount = 0

    private fun pushScreenHit(l: Float, top: Float, r: Float, b: Float, code: Int, ctl: Any? = null, arg: Int = 0) {
        if (screenHitCount >= screenHits.size) return
        val h = screenHits[screenHitCount++]
        h.l = l; h.top = top; h.r = r; h.b = b; h.code = code; h.ctl = ctl; h.arg = arg
    }

    private fun pushContentHit(l: Float, top: Float, r: Float, b: Float, code: Int, ctl: Any? = null, arg: Int = 0) {
        if (contentHitCount >= contentHits.size) return
        val h = contentHits[contentHitCount++]
        h.l = l; h.top = top; h.r = r; h.b = b; h.code = code; h.ctl = ctl; h.arg = arg
    }

    private fun pushZone(key: String, min: Int, max: Int, step: Int, l: Float, r: Float, cy: Float, action: Int, def: Int) {
        if (zoneCount >= zones.size) return
        val z = zones[zoneCount++]
        z.key = key; z.min = min; z.max = max; z.step = step
        z.l = l; z.r = r; z.cy = cy; z.action = action
        z.value = prefInt(key, def).coerceIn(min, max)
    }

    /* ==================================================================
     * 5 · 绘制入口
     * ================================================================== */

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        m3.syncFromContext(context)

        // 画布外的信箱留边：取当前主题深一档的表面色，避免启动黑边穿帮
        canvas.drawColor(m3.lerpColor(t.surface, t.onSurface, 0.10f))

        canvas.save()
        canvas.translate(offX, offY)
        canvas.scale(ui, ui)

        screenHitCount = 0
        contentHitCount = 0
        zoneCount = 0

        m3.drawStageBackground(canvas, W, H)
        drawSidebar(canvas)
        drawContentLayer(canvas)

        if (toastText.isNotEmpty() && toastAlpha > 0.004f) drawSnackbar(canvas, toastText)
        if (guideOpen) drawGuide(canvas)
        if (confirmOpen) drawConfirm(canvas)

        canvas.restore()
    }

    /**
     * 右侧内容区入口：切页时套一层 Shared Axis Y（微位移 + 淡入）。
     *
     * 弹簧到位（>= 0.995）直接直画 —— 稳态零 saveLayer、零图层合成开销。
     */
    private fun drawContentLayer(c: Canvas) {
        val a = sectionFade.coerceIn(0f, 1f)
        if (a >= 0.995f) {
            drawContentArea(c)
            return
        }
        val dy = MotionMath.sharedAxisOffset(a, SHARED_AXIS_DISTANCE, sectionDir)
        val save = c.saveLayerAlpha(
            CONTENT_L - 14f, HEAD_T + dy, CONTENT_R + 14f, CONTENT_B + dy,
            (a * 255f).toInt().coerceIn(0, 255),
        )
        c.translate(0f, dy)
        drawContentArea(c)
        c.restoreToCount(save)
    }

    /* ==================================================================
     * 6 · 左侧栏（x = 20..324，y = 20..940，圆角 34）
     *
     * 自上而下：品牌块 → 7 个 68 高的导航胶囊 → 底部本地状态 + 进入控制台主按钮。
     * ================================================================== */

    private fun drawSidebar(c: Canvas) {
        m3.drawTonalCard(c, RAIL_L, RAIL_T, RAIL_R, RAIL_B, 34f, t.surfaceContainerLow, highlight = true)

        drawSideBrand(c)

        // 唯一一颗滑动胶囊：按 railIndicatorPos 落在相邻两项之间（文字/图标随后叠加）
        val capTop = navTopOf(railIndicatorPos)
        m3.drawPill(c, RAIL_IN_L, capTop, RAIL_IN_R, capTop + NAV_H, t.secondaryContainer)

        for (i in 0 until 7) drawNavPill(c, i, NAV_TOP + i * (NAV_H + NAV_GAP))

        drawSideFoot(c)
    }

    /** 品牌块：50×50 渐变标 + 两行品牌名，底部 1px hairline。 */
    private fun drawSideBrand(c: Canvas) {
        val markT = RAIL_T + 24f
        m3.drawHeroSurface(c, RAIL_IN_L, markT, RAIL_IN_L + 50f, markT + 50f, 16f)
        Icons.draw(c, Icons.LAYERS, RAIL_IN_L + 25f, markT + 25f, 26f, 0xFFFFFFFF.toInt())

        val tx = RAIL_IN_L + 64f
        m3.drawText(c, "DuoGlide", tx, markT + 20f, 26f, t.onSurface, m3.tfDisplay, letterSpacing = -0.02f)
        m3.drawText(c, "主程序 · M3E", tx, markT + 46f, 20f, t.onSurfaceVariant, m3.tfSemiBold)

        m3.drawPill(c, RAIL_IN_L, 104f, RAIL_IN_R, 105f, t.hairline)
    }

    /** 底部固定区：本地状态行 + 「进入性能检测台」主按钮（58 高，等同一颗完成钮）。 */
    private fun drawSideFoot(c: Canvas) {
        m3.drawPill(c, RAIL_IN_L, FOOT_LINE_Y, RAIL_IN_R, FOOT_LINE_Y + 1f, t.hairline)
        drawDot(c, RAIL_IN_L + 15f, FOOT_NOTE_CY, 5f, t.primary)
        m3.drawText(
            c, "无网络权限 · 仅本机", RAIL_IN_L + 30f, FOOT_NOTE_CY + 7f,
            20f, t.onSurfaceVariant, m3.tfSemiBold,
        )

        m3.drawPillShadow(c, RAIL_IN_L, FOOT_BTN_T, RAIL_IN_R, FOOT_BTN_B, (FOOT_BTN_B - FOOT_BTN_T) * 0.5f, t.primary)
        m3.drawTonalCard(
            c, RAIL_IN_L, FOOT_BTN_T, RAIL_IN_R, FOOT_BTN_B, 29f,
            t.primary, borderColor = 0, highlight = false, elevated = false,
        )
        val cy = (FOOT_BTN_T + FOOT_BTN_B) * 0.5f
        val label = "进入性能检测台"
        val textW = m3.measureText(label, 22f, m3.tfBold)
        val iconS = 22f
        val x0 = (RAIL_IN_L + RAIL_IN_R) * 0.5f - (iconS + 10f + textW) * 0.5f
        Icons.draw(c, Icons.ACTIVITY, x0 + iconS * 0.5f, cy, iconS, t.onPrimary)
        m3.drawText(c, label, x0 + iconS + 10f, cy + 8f, 22f, t.onPrimary, m3.tfBold)
        pushScreenHit(RAIL_IN_L, FOOT_BTN_T - 4f, RAIL_IN_R, FOOT_BTN_B + 4f, C_FINISH)
    }

    /** 第 pos 项（可带小数）的导航胶囊顶边 —— 相邻两项之间线性插值，纯算术零分配。 */
    private fun navTopOf(pos: Float): Float =
        NAV_TOP + pos.coerceIn(0f, 6f) * (NAV_H + NAV_GAP)

    private fun drawNavPill(c: Canvas, i: Int, top: Float) {
        val l = RAIL_IN_L
        val r = RAIL_IN_R
        // 胶囊权重：滑块停在哪一项，哪一项就是「选中」，中途两项都有柔和过渡。
        val wt = (1f - abs(i - railIndicatorPos)).coerceIn(0f, 1f)
        val pressed = pressCode == C_NAV && pressArg == i && wt < 0.5f
        val cy = top + NAV_H * 0.5f
        if (pressed) {
            m3.drawPill(c, l, top, r, top + NAV_H, m3.withAlpha(t.onSurface, 0.07f))
        }

        // settings.html `.nav-pill`：padding 0 18，icon 24 + gap 14 + 文字 22
        Icons.draw(c, NAV_ICONS[i], l + 30f, cy, 24f, m3.lerpColor(t.onSurfaceVariant, t.onSecondaryContainer, wt))
        m3.drawText(
            c, NAV_LABELS[i], l + 56f, cy + 8f, 22f,
            m3.lerpColor(t.onSurfaceVariant, t.onSecondaryContainer, wt),
            if (wt > 0.5f) m3.tfDisplay else m3.tfBold,
        )

        when (i) {
            0 -> {
                // 就绪徽标 n/4：全就绪主色，否则第三色容器
                val n = readyTotal()
                val ok = n >= 4
                val w = m3.measureText("$n/4", 20f, m3.tfDisplay, tabular = true).coerceAtLeast(24f) + 20f
                m3.drawPill(c, r - 18f - w, cy - 15f, r - 18f, cy + 15f, if (ok) t.primaryContainer else t.tertiaryContainer)
                m3.drawTextCenter(
                    c, "$n/4", r - 18f - w * 0.5f, cy + 7f, 20f,
                    if (ok) t.onPrimaryContainer else t.onTertiaryContainer, m3.tfDisplay, tabular = true,
                )
            }
            1 -> drawSwatchWheel(c, r - 30f, cy, 12f, curSpec, false)
        }

        pushScreenHit(l, top, r, top + NAV_H, C_NAV, null, i)
    }

    /** 4 项权限里已授权的数量（含悬浮窗），用于侧栏 `n/4` 徽标。 */
    private fun readyTotal(): Int {
        var n = 0
        for (i in 0 until 4) if (permOk[i]) n++
        return n
    }

    /* ==================================================================
     * 7 · 右侧内容区（content-head 68 高 + 滚动视口 y = 104..940）
     * ================================================================== */

    private fun drawContentArea(c: Canvas) {
        val page = PAGES[section]
        drawContentHead(c, page)

        c.save()
        c.clipRect(CONTENT_L - 10f, VIEW_T, CONTENT_R + 10f, CONTENT_B)
        c.translate(0f, -scrollY)

        val startY = VIEW_T
        contentBottom = when (section) {
            0 -> drawOverview(c, startY)
            1 -> drawAppearance(c, startY)
            2 -> drawControls(c, startY)
            3 -> drawTasks(c, startY)
            4 -> drawDisplay(c, startY)
            5 -> drawNotifMedia(c, startY)
            else -> drawAboutReset(c, startY)
        }
        c.restore()

        maxScroll = (contentBottom - CONTENT_B + 16f).coerceAtLeast(0f)
        if (scrollY > maxScroll) scrollY = maxScroll

        if (maxScroll > 1f) {
            val viewH = CONTENT_B - VIEW_T
            val total = viewH + maxScroll
            val thumbH = (viewH * viewH / total).coerceAtLeast(84f)
            val thumbY = VIEW_T + (viewH - thumbH) * (scrollY / maxScroll).coerceIn(0f, 1f)
            m3.drawPill(c, CONTENT_R - 6f, thumbY, CONTENT_R, thumbY + thumbH, m3.withAlpha(t.onSurface, 0.20f))
        }
    }

    /**
     * 分区标题栏：38 号大标题 + 20 号副标题，右端「实用工具」药丸 + 日夜圆钮 + 完成圆钮。
     *
     * 副标题按剩余宽度省略，绝不压到右侧按钮上。
     */
    private fun drawContentHead(c: Canvas, page: PageMeta) {
        val cy = HEAD_T + HEAD_H * 0.5f
        val btnT = cy - 29f
        val btnB = cy + 29f

        // 右端三件套：完成 / 日夜 / 实用工具（统一 58 高，自右向左排布）
        val checkR = CONTENT_R
        val checkL = checkR - 58f
        m3.drawPill(c, checkL, btnT, checkR, btnB, t.surfaceContainerHigh, t.hairline, 1f)
        Icons.draw(c, Icons.CHECK, (checkL + checkR) * 0.5f, cy, 24f, t.onSurface)
        pushScreenHit(checkL, btnT - 4f, checkR, btnB + 4f, C_FINISH)

        val moonR = checkL - 10f
        val moonL = moonR - 58f
        m3.drawPill(c, moonL, btnT, moonR, btnB, t.surfaceContainerHigh, t.hairline, 1f)
        Icons.draw(c, if (m3.isDark) Icons.SUN else Icons.MOON, (moonL + moonR) * 0.5f, cy, 24f, t.onSurface)
        pushScreenHit(moonL, btnT - 4f, moonR, btnB + 4f, C_THEME_TOGGLE)

        val utilText = "实用工具"
        val utilW = m3.measureText(utilText, 20f, m3.tfBold) + 72f
        val utilR = moonL - 10f
        val utilL = utilR - utilW
        m3.drawPill(c, utilL, btnT, utilR, btnB, t.surfaceContainerHigh, t.hairline, 1f)
        Icons.draw(c, Icons.MOUSE, utilL + 30f, cy, 22f, t.onSurface)
        m3.drawText(c, utilText, utilL + 50f, cy + 7f, 20f, t.onSurface, m3.tfBold)
        pushScreenHit(utilL, btnT - 4f, utilR, btnB + 4f, C_UTIL_BTN)

        // 左端：38 号大标题 + 20 号副标题（同一基线）
        m3.drawText(c, page.title, CONTENT_L, cy + 13f, 38f, t.onSurface, m3.tfDisplay, letterSpacing = -0.025f)
        val titleW = m3.measureText(page.title, 38f, m3.tfDisplay, letterSpacing = -0.025f)
        val subL = CONTENT_L + titleW + 16f
        val subR = utilL - 16f
        if (subR > subL) {
            val subLines = wrapLines(page.sub, subR - subL, 20f, m3.tfSemiBold, 1)
            if (subLines.isNotEmpty()) {
                m3.drawText(c, subLines[0], subL, cy + 11f, 20f, t.onSurfaceVariant, m3.tfSemiBold)
            }
        }
    }

    /* ==================================================================
     * 9 · 通用卡片 / 行 / 控件
     * ================================================================== */

    /** 单行的实际高度：说明占两行时加高到 [ROW_H_2]，绝不与下一行挤压。 */
    private fun rowHeight(row: Row): Float {
        val textW = (CONTENT_R - 24f) - controlWidth(row.ctl) - 22f - (CONTENT_L + 24f)
        if (row.heightW == textW) return row.height
        val h = if (rowLines(row, textW, 20f, m3.tfRegular, 2).size >= 2) ROW_H_2 else ROW_H
        row.heightW = textW
        row.height = h
        return h
    }

    /** 依次绘制若干分组卡片，返回下一张卡片可用的 y（已含间距）。 */
    private fun drawGroupCards(c: Canvas, startY: Float, groups: Array<Group>): Float {
        var y = startY
        for (g in groups) y = drawCardRows(c, y, g.title, g.note, g.rows)
        return y
    }

    /**
     * 单张卡片：22 号分组标题 + 右侧 mono 注记 + hairline + [from]..[to] 行。
     *
     * 与 [drawGroupCards] 同一套几何（圆角 28、内边距 24、行高 [rowHeight]），
     * 只是允许只取一段行 —— 分区 2..4 的子分段据此把同一份数据拆到不同标签页。
     */
    private fun drawCardRows(
        c: Canvas,
        startY: Float,
        title: String,
        note: String,
        rows: Array<Row>,
        from: Int = 0,
        to: Int = rows.size - 1,
    ): Float {
        if (rows.isEmpty() || to < from) return startY
        var inner = 0f
        for (i in from..to) inner += rowHeight(rows[i])
        val h = CARD_HEAD + inner + CARD_PAD_B
        m3.drawTonalCard(c, CONTENT_L, startY, CONTENT_R, startY + h, 28f, t.surfaceContainerLowest, elevated = true)
        drawCardHead(c, startY, title, note)
        var ry = startY + CARD_HEAD
        for (i in from..to) {
            val rh = rowHeight(rows[i])
            if (i > from) m3.drawPill(c, CONTENT_L + 24f, ry, CONTENT_R - 24f, ry + 1f, t.hairline)
            drawRow(c, rows[i], ry + rh * 0.5f)
            ry += rh
        }
        return startY + h + CARD_GAP
    }

    private fun drawCardHead(c: Canvas, y: Float, title: String, note: String) {
        m3.drawText(c, title, CONTENT_L + 24f, y + 40f, 22f, t.onSurface, m3.tfBold)
        if (note.isNotEmpty()) {
            m3.drawTextRight(c, note, CONTENT_R - 24f, y + 39f, 20f, t.onSurfaceVariant, m3.tfMono, letterSpacing = 0.06f)
        }
        m3.drawPill(c, CONTENT_L + 24f, y + 54f, CONTENT_R - 24f, y + 55f, t.hairline)
    }

    /**
     * 顶部子分段（settings.html `.subtabs`）：一条 56 高的 surfaceContainer 胶囊底轨，
     * 内含 48 高的标签，选中项为 primary 实心胶囊 + onPrimary 文字。
     *
     * 返回标签下方 18 的下一张卡片顶边。
     */
    private fun drawSubTabs(c: Canvas, startY: Float, labels: Array<String>, sel: Int): Float {
        val pad = 4f
        val itemH = 52f
        val h = itemH + pad * 2f
        val top = startY
        val bottom = top + h
        // 底轨宽度 = 内边距 + 各标签文字宽 + 4 的间隙（settings.html 的 inline-flex 自适应宽）
        var total = pad * 2f
        for (i in labels.indices) {
            total += m3.measureText(labels[i], 20f, m3.tfBold) + 48f
            if (i < labels.size - 1) total += 4f
        }
        m3.drawTonalCard(c, CONTENT_L, top, CONTENT_L + total, bottom, h * 0.5f, t.surfaceContainer, elevated = false)
        var x = CONTENT_L + pad
        for (i in labels.indices) {
            val w = m3.measureText(labels[i], 20f, m3.tfBold) + 48f
            val cy = (top + bottom) * 0.5f
            val active = i == sel
            if (active) m3.drawPill(c, x, top + pad, x + w, bottom - pad, t.primary)
            m3.drawTextCenter(
                c, labels[i], x + w * 0.5f, cy + 7f, 20f,
                if (active) t.onPrimary else t.onSurfaceVariant, m3.tfBold,
            )
            pushContentHit(x, top + pad - 2f, x + w, bottom - pad + 2f, C_SUBTAB, null, i)
            x += w + 4f
        }
        return bottom + 18f
    }

    /** 单行：标题 + 说明 + 右端控件。 */
    private fun drawRow(c: Canvas, row: Row, cy: Float) {
        val l = CONTENT_L + 24f
        val r = CONTENT_R - 24f
        val ctl = row.ctl
        val ctlW = controlWidth(ctl)
        val textR = r - ctlW - 22f

        val lines = rowLines(row, textR - l, 20f, m3.tfRegular, 2)
        val titleY = cy - if (lines.size >= 2) 20f else 12f
        m3.drawText(c, row.title, l, titleY, 22f, t.onSurface, m3.tfBold)
        var by = titleY + 26f
        for (i in lines.indices) {
            m3.drawText(c, lines[i], l, by, 20f, t.onSurfaceVariant, m3.tfRegular)
            by += 24f
        }

        when (ctl) {
            is Toggle -> {
                val sw = 68f
                val sh = 42f
                // 视觉进度来自弹簧池：首次读取直接对齐真实布尔态，点击才拨动。
                m3.drawM3Switch(c, r - sw, cy - sh * 0.5f, r, cy + sh * 0.5f, switchProgress(ctl))
                pushContentHit(r - sw - 14f, cy - 34f, r, cy + 34f, C_TOGGLE, ctl)
            }
            is SegCtl -> {
                val sel = ctl.values.indexOf(prefInt(ctl.key, ctl.def))
                drawSeg(c, r, cy, ctl.labels, segPosition(ctl.key, sel), C_SEG, ctl, 22f)
            }
            is Slider -> {
                val v = prefInt(ctl.key, ctl.def).coerceIn(ctl.min, ctl.max)
                val trackR = r - 100f
                val trackL = trackR - 252f
                val p = (v - ctl.min).toFloat() / (ctl.max - ctl.min).coerceAtLeast(1)
                m3.drawThickSlider(c, trackL, cy - 28f, trackR, cy + 28f, p, ctl.icon)
                m3.drawTextRight(c, "$v${ctl.unit}", r, cy + 8f, 22f, t.onSurface, m3.tfDisplay, tabular = true)
                pushZone(ctl.key, ctl.min, ctl.max, ctl.step, trackL, trackR, cy, ctl.action, ctl.def)
            }
            is Info -> {
                val text = ctl.value()
                val w = m3.measureText(text, 20f, m3.tfBold) + 40f
                m3.drawPill(c, r - w, cy - 20f, r, cy + 20f, t.surfaceContainerHigh)
                m3.drawTextCenter(c, text, r - w * 0.5f, cy + 7f, 20f, t.onSurface, m3.tfBold, tabular = true)
            }
            is Btn -> {
                val w = m3.measureText(ctl.label, 22f, m3.tfBold) + 48f
                drawButton(c, r - w, cy - 24f, r, cy + 24f, ctl.label, BTN_TONAL, -1, 22f)
                pushContentHit(r - w, cy - 28f, r, cy + 28f, C_ACTION, null, ctl.action)
            }
            else -> Unit
        }
    }

    private fun controlWidth(ctl: Ctl): Float = when (ctl) {
        is Toggle -> 68f
        is SegCtl -> segTotal(ctl.labels, 22f)
        is Slider -> 352f
        is Info -> m3.measureText(ctl.value(), 20f, m3.tfBold) + 40f
        is Btn -> m3.measureText(ctl.label, 22f, m3.tfBold) + 48f
        else -> 0f
    }

    /* ---------------- M3 联动按钮组 ---------------- */

    private fun segItemW(label: String, size: Float) = m3.measureText(label, size, m3.tfSemiBold) + 34f

    private fun segTotal(labels: Array<String>, size: Float): Float {
        var w = 0f
        for (i in labels.indices) {
            w += segItemW(labels[i], size)
            if (i < labels.size - 1) w += SEG_GAP
        }
        return w
    }

    /**
     * 联动分段按钮：底轨全部未选中态 + 唯一一颗**滑动胶囊**（[pos] 为可带小数的选择位）。
     *
     * 胶囊在相邻两项之间插值其左右边界，文字颜色按 `1f - abs(i - pos)` 过渡；
     * 位置数组复用成员 FloatArray，逐帧零分配。
     */
    private fun drawSeg(
        c: Canvas,
        right: Float,
        cy: Float,
        labels: Array<String>,
        pos: Float,
        code: Int,
        ctl: Any?,
        size: Float,
    ) {
        val h = SEG_H
        val n = labels.size
        if (n == 0) return
        var x = right - segTotal(labels, size)
        for (i in 0 until n) {
            val w = segItemW(labels[i], size)
            segX[i] = x
            segW[i] = w
            x += w + SEG_GAP
        }

        val top = cy - h * 0.5f
        val bottom = cy + h * 0.5f
        val p = pos.coerceIn(0f, (n - 1).toFloat())
        for (i in 0 until n) {
            val blend = (1f - abs(i - p)).coerceIn(0f, 1f)
            m3.drawConnectedSegment(
                c, segX[i], top, segX[i] + segW[i], bottom,
                i == 0, i == n - 1, false, 1f, blend,
                unselectedBg = if (m3.isDark) t.surfaceContainerHigh else t.surfaceContainerLow,
                unselectedBorder = false,
            )
        }

        val i0 = p.toInt()
        val i1 = (i0 + 1).coerceAtMost(n - 1)
        val f = p - i0
        val capL = MotionMath.lerp(segX[i0], segX[i1], f)
        val capR = MotionMath.lerp(segX[i0] + segW[i0], segX[i1] + segW[i1], f)
        m3.drawPillShadow(c, capL, top, capR, bottom, (bottom - top) * 0.5f, t.primary)
        m3.drawPill(c, capL, top, capR, bottom, t.primary)

        for (i in 0 until n) {
            val wgt = (1f - abs(i - p)).coerceIn(0f, 1f)
            m3.drawTextCenter(
                c, labels[i], segX[i] + segW[i] * 0.5f, cy + size * 0.36f, size,
                m3.lerpColor(t.onSurfaceVariant, t.onPrimary, wgt), m3.tfBold,
            )
            pushContentHit(segX[i], top - 5f, segX[i] + segW[i], bottom + 5f, code, ctl, i)
        }
    }

    /* ==================================================================
     * 10 · 分区 0 · 概览与权限
     * ================================================================== */

    private fun drawOverview(c: Canvas, startY: Float): Float {
        var y = startY
        val heroH = 232f
        val heroB = y + heroH

        // settings.html `.ready-hero`：左 230px 就绪度 / 右 1fr 结论与动作
        m3.drawHeroSurface(c, CONTENT_L, y, CONTENT_R, heroB, 36f)

        val n = readyTotal()
        val lx = CONTENT_L + 30f
        m3.drawText(c, "系统就绪度", lx, y + 64f, 20f, t.heroMeta, m3.tfSemiBold)
        val numStr = n.toString()
        m3.drawText(c, numStr, lx, y + 142f, 72f, t.heroOn, m3.tfDisplay, tabular = true)
        val numW = m3.measureText(numStr, 72f, m3.tfDisplay, tabular = true)
        m3.drawText(c, "/ 4", lx + numW + 12f, y + 142f, 30f, t.heroDim, m3.tfBold, tabular = true)
        val barL = lx
        val barR = lx + 230f
        m3.drawPill(c, barL, y + 169f, barR, y + 180f, m3.withAlpha(0xFFFFFFFF.toInt(), 0.18f))
        val frac = n / 4f
        if (frac > 0.01f) m3.drawPill(c, barL, y + 169f, barL + (barR - barL) * frac, y + 180f, 0xFFFFFFFF.toInt())

        val rx = lx + 230f + 28f
        val rw = CONTENT_R - 30f - rx
        val headline =
            if (n >= 4) "全部能力已就绪" else "核心能力已就绪 · ${PERM_NAMES[firstMissingPermAll()]}待开启"
        val hlLines = wrapLines(headline, rw, 26f, m3.tfDisplay, 1)
        if (hlLines.isNotEmpty()) m3.drawText(c, hlLines[0], rx, y + 50f, 26f, t.heroOn, m3.tfDisplay)
        val descLines = wrapLines(
            "所有设置均保存在本机 SharedPreferences，不联网、不上传；开启全部 4 项权限即可体验完整双屏控制。",
            rw, 20f, m3.tfMedium, 2,
        )
        for (i in descLines.indices) {
            m3.drawText(c, descLines[i], rx, y + 86f + i * 26f, 20f, m3.withAlpha(t.heroOn, 0.84f), m3.tfMedium)
        }

        val bT = y + 144f
        val bB = bT + 52f
        val w1 = m3.measureText("开始 5 步引导", 22f, m3.tfBold) + 82f
        drawButton(c, rx, bT, rx + w1, bB, "开始 5 步引导", BTN_HERO_WHITE, Icons.SHIELD, 22f)
        pushContentHit(rx, bT - 4f, rx + w1, bB + 4f, C_GUIDE_OPEN, null, 0)
        val gx = rx + w1 + 12f
        val w2 = m3.measureText("手势图鉴", 22f, m3.tfBold) + 82f
        drawButton(c, gx, bT, gx + w2, bB, "手势图鉴", BTN_HERO_GLASS, Icons.HAND, 22f)
        pushContentHit(gx, bT - 4f, gx + w2, bB + 4f, C_GUIDE_OPEN, null, 4)

        y = heroB + 18f

        // settings.html `.perm-grid`：2×2，gap 18，卡高 200
        val gap = 18f
        val cardW = (CONTENT_W - gap) * 0.5f
        val cardH = 180f
        for (k in 0 until 4) drawPermCard(c, CONTENT_L + (k % 2) * (cardW + gap), y + (k / 2) * (cardH + gap), cardW, cardH, k)
        return y + cardH * 2f + gap
    }

    /** 单张权限卡：48 图标托 + 名称 / 描述 / 状态胶囊 + 右侧动作按钮。 */
    private fun drawPermCard(c: Canvas, l: Float, top: Float, w: Float, h: Float, card: Int) {
        val perm = PERM_CARD_ORDER[card]
        val ok = permOk[perm]
        val r = l + w
        m3.drawTonalCard(c, l, top, r, top + h, 28f, t.surfaceContainerLowest, elevated = true)

        // 顶行：48×48 圆角 14 图标托 + 右侧 meta 列（名称 + 描述）
        m3.drawTonalCard(
            c, l + 22f, top + 22f, l + 70f, top + 70f, 14f,
            if (ok) t.primaryContainer else t.surfaceContainer, borderColor = 0, highlight = false,
        )
        Icons.draw(
            c, PERM_CARD_ICONS[card], l + 46f, top + 46f, 26f,
            if (ok) t.onPrimaryContainer else t.onSurfaceVariant,
        )
        m3.drawText(c, PERM_CARD_NAMES[card], l + 84f, top + 47f, 22f, t.onSurface, m3.tfBold)
        val dLines = wrapLines(PERM_CARD_DESCS[card], w - 84f - 22f, 20f, m3.tfMedium, 1)
        if (dLines.isNotEmpty()) m3.drawText(c, dLines[0], l + 84f, top + 77f, 20f, t.onSurfaceVariant, m3.tfMedium)

        // 底行：hairline 分隔 + 状态胶囊（36 高）+ 动作按钮（52 高）
        m3.drawPill(c, l + 22f, top + 94f, r - 22f, top + 95f, t.hairline)
        val cy = top + h - 22f - 26f
        val status = if (ok) "已授权" else "待开启"
        val chipW = m3.measureText(status, 20f, m3.tfBold) + 44f
        val chipBg = if (ok) t.primaryContainer else t.tertiaryContainer
        val chipFg = if (ok) t.onPrimaryContainer else t.onTertiaryContainer
        m3.drawPill(c, l + 22f, cy - 18f, l + 22f + chipW, cy + 18f, chipBg)
        drawDot(c, l + 22f + 18f, cy, 4f, chipFg)
        m3.drawText(c, status, l + 22f + 30f, cy + 7f, 20f, chipFg, m3.tfBold)

        val btnLabel = if (ok) "查看" else "去开启"
        val btnW = m3.measureText(btnLabel, 22f, m3.tfBold) + 44f
        val btnL = r - 22f - btnW
        drawButton(c, btnL, cy - 26f, r - 22f, cy + 26f, btnLabel, if (ok) BTN_TONAL else BTN_PRIMARY, -1, 22f)
        pushContentHit(btnL, cy - 30f, r - 22f, cy + 30f, C_PERM, null, perm)
    }

    /** 第一项未授权的权限索引（0 无障碍 / 1 Shizuku / 2 通知 / 3 悬浮窗）。 */
    private fun firstMissingPermAll(): Int {
        for (i in 0 until 4) if (!permOk[i]) return i
        return 3
    }

    /* ==================================================================
     * 11 · 分区 1 · 外观与主题色（6 套成套色板）
     * ================================================================== */

    private fun drawAppearance(c: Canvas, startY: Float): Float {
        var y = startY

        // ---- 卡片 1 · 成套动态主题色（3 列 × 2 行） ----
        val palH = 67f + 2f * PAL_H + PAL_GAP + 22f
        m3.drawTonalCard(c, CONTENT_L, y, CONTENT_R, y + palH, 28f, t.surfaceContainerLowest, elevated = true)
        m3.drawText(c, "成套动态主题色", CONTENT_L + 24f, y + 45f, 24f, t.onSurface, m3.tfDisplay, letterSpacing = -0.015f)
        m3.drawTextRight(
            c, "当前：${curSpec.name} · 自动同步全套界面", CONTENT_R - 24f, y + 45f,
            20f, t.onSurfaceVariant, m3.tfSemiBold,
        )
        for (i in 0 until 6) {
            val col = i % 3
            val rowIdx = i / 3
            drawPaletteCard(
                c, i,
                CONTENT_L + 24f + col * (PAL_W + PAL_GAP),
                y + 67f + rowIdx * (PAL_H + PAL_GAP),
            )
        }
        y += palH + 18f

        // ---- 卡片 2 · 明暗外观模式（3 段联动，选中项主色胶囊） ----
        val modeH = 132f
        m3.drawTonalCard(c, CONTENT_L, y, CONTENT_R, y + modeH, 28f, t.surfaceContainerLowest, elevated = true)
        m3.drawText(c, "明暗外观模式", CONTENT_L + 24f, y + 47f, 22f, t.onSurface, m3.tfBold)
        val segW = segTotal(THEME_MODE_LABELS, 20f) + 20f
        val modeLines = wrapLines(
            "夜间深色模式专为 OLED 掌机暗光游玩调校，每套主题色均有独立日夜色板",
            CONTENT_R - 24f - segW - (CONTENT_L + 24f), 20f, m3.tfMedium, 2,
        )
        for (i in modeLines.indices) {
            m3.drawText(c, modeLines[i], CONTENT_L + 24f, y + 76f + i * 25f, 20f, t.onSurfaceVariant, m3.tfMedium)
        }
        val mode = Prefs.themeMode(context).coerceIn(0, 2)
        val modeSel = THEME_MODE_VALUES.indexOf(mode).coerceAtLeast(0)
        drawSeg(
            c, CONTENT_R - 24f, y + 66f, THEME_MODE_LABELS,
            segPosition(KEY_THEME_SEG, modeSel), C_THEME_MODE, null, 20f,
        )
        y += modeH + 18f

        // ---- 卡片 3 · 实时联动预览 ----
        val prevH = 67f + 120f + 22f
        m3.drawTonalCard(c, CONTENT_L, y, CONTENT_R, y + prevH, 28f, t.surfaceContainerLowest, elevated = true)
        m3.drawText(c, "实时联动预览", CONTENT_L + 24f, y + 45f, 24f, t.onSurface, m3.tfDisplay, letterSpacing = -0.015f)
        m3.drawTextRight(
            c, "切换上方主题色将同步更新控制台、最近任务、应用抽屉与实用工具",
            CONTENT_R - 24f, y + 45f, 20f, t.onSurfaceVariant, m3.tfSemiBold,
        )
        drawMiniPreview(c, y + 67f)
        y += prevH
        return y
    }

    /** 3×2 色板卡片（276 × 98，圆角 26）：64 三色圆饼色轮 + 中文名 + 气质描述。 */
    private fun drawPaletteCard(c: Canvas, index: Int, l: Float, cardTop: Float) {
        val spec = M3Palettes.ALL[index]
        val selected = spec.id == curSpec.id
        val pop = if (selected) palettePop.coerceIn(0f, 1f) else 1f
        val r = l + PAL_W
        val b = cardTop + PAL_H
        // 选中底色随弹性环一起「柔和浮出」：0 → 0.55 主色容器混合
        val bg = if (selected) {
            m3.lerpColor(t.surfaceContainerLow, t.primaryContainer, 0.55f * pop)
        } else {
            t.surfaceContainerLow
        }
        m3.drawTonalCard(c, l, cardTop, r, b, 26f, bg, borderColor = 0, highlight = false)

        if (selected) {
            // 干脆的微弹：描边 + 色轮对勾围绕卡片中心 0.95 → 1.0
            val s = PALETTE_POP_MIN + (1f - PALETTE_POP_MIN) * pop
            val save = c.save()
            c.scale(s, s, l + PAL_W * 0.5f, cardTop + PAL_H * 0.5f)
            strokeRR(c, l + 0.6f, cardTop + 0.6f, r - 0.6f, b - 0.6f, 26f, t.primary, 2.5f)
            drawSwatchWheel(c, l + 50f, cardTop + PAL_H * 0.5f, 32f, spec, true)
            c.restoreToCount(save)
        } else {
            strokeRR(c, l + 0.6f, cardTop + 0.6f, r - 0.6f, b - 0.6f, 26f, t.hairline, 1f)
            drawSwatchWheel(c, l + 50f, cardTop + PAL_H * 0.5f, 32f, spec, false)
        }

        m3.drawText(c, spec.name, l + 98f, cardTop + 49f, 23f, t.onSurface, m3.tfBold)
        m3.drawText(
            c, m3.ellipsize(spec.desc, PAL_W - 116f, 20f, m3.tfRegular), l + 98f, cardTop + 78f,
            20f, t.onSurfaceVariant, m3.tfRegular,
        )
        pushContentHit(l, cardTop, r, b, C_PALETTE, null, index)
    }

    /** 迷你实时预览：Hero 渐变 + 药丸 Chip + 亮度条 + 主色入口。 */
    private fun drawMiniPreview(c: Canvas, y: Float) {
        val l = CONTENT_L + 24f
        val r = CONTENT_R - 24f
        val h = 120f
        // settings.html `.live-preview-strip`：210px | 1fr | 164px，gap 14
        m3.drawHeroSurface(c, l, y, l + 210f, y + h, 22f)
        m3.drawText(c, "上屏前台帧率", l + 20f, y + 38f, 20f, t.heroMeta, m3.tfMedium)
        m3.drawText(c, "120", l + 18f, y + 104f, 46f, t.heroOn, m3.tfDisplay, tabular = true)
        m3.drawText(c, "FPS", l + 24f + m3.measureText("120", 46f, m3.tfDisplay), y + 104f, 22f, t.heroDim, m3.tfBold)

        val wgL = l + 224f
        val wgR = r - 178f
        m3.drawTonalCard(c, wgL, y, wgR, y + h, 22f, t.surfaceContainerLow, borderColor = 0, highlight = false)
        val chipCy = y + 36f
        var cx = drawChip(c, wgL + 18f, chipCy, "Wi-Fi 已连", true)
        cx = drawChip(c, cx + 10f, chipCy, "性能模式", true)
        drawChip(c, cx + 10f, chipCy, "120 Hz", false)

        m3.drawText(c, "亮度", wgL + 18f, y + 95f, 20f, t.onSurfaceVariant, m3.tfBold)
        val trL = wgL + 74f
        val trR = wgR - 78f
        m3.drawPill(c, trL, y + 79f, trR, y + 97f, t.surfaceContainerHigh)
        m3.drawPill(c, trL, y + 79f, trL + (trR - trL) * 0.68f, y + 97f, t.primary)
        m3.drawTextRight(c, "68%", wgR - 18f, y + 96f, 22f, t.onSurface, m3.tfDisplay, tabular = true)

        val goL = r - 164f
        m3.drawTonalCard(c, goL, y, r, y + h, 22f, t.primaryContainer, borderColor = 0, highlight = false)
        Icons.draw(c, Icons.CHEVRON_RIGHT, (goL + r) * 0.5f, y + 46f, 28f, t.onPrimaryContainer)
        m3.drawTextCenter(c, "前往控制台", (goL + r) * 0.5f, y + 90f, 20f, t.onPrimaryContainer, m3.tfBold)
        pushContentHit(goL, y, r, y + h, C_FINISH)
    }

    private fun drawChip(c: Canvas, x: Float, cy: Float, text: String, on: Boolean): Float {
        val w = m3.measureText(text, 20f, m3.tfBold) + 34f
        if (on) {
            m3.drawPill(c, x, cy - 20f, x + w, cy + 20f, t.secondaryContainer)
            m3.drawTextCenter(c, text, x + w * 0.5f, cy + 7f, 20f, t.onSecondaryContainer, m3.tfBold)
        } else {
            m3.drawPill(c, x, cy - 20f, x + w, cy + 20f, t.surfaceContainerLowest, t.hairline, 1f)
            m3.drawTextCenter(c, text, x + w * 0.5f, cy + 7f, 20f, t.onSurfaceVariant, m3.tfBold)
        }
        return x + w
    }

    /* ==================================================================
     * 12 · 分区 2 / 3 · 性能检测台 / 手势与控制台
     * ================================================================== */

    /** 分区 2 · 手势与控制台：边缘手势在前，性能采样与白名单在后（内容原样保留）。 */
    private fun drawControls(c: Canvas, startY: Float): Float {
        val sel = subTabSel[2].coerceIn(0, 2)
        var y = drawSubTabs(c, startY, CTRL_TABS, sel)
        y = when (sel) {
            0 -> drawCardRows(
                c, y, GESTURE_GROUPS[0].title, GESTURE_GROUPS[0].note, GESTURE_GROUPS[0].rows,
            )
            1 -> drawGroupCards(c, y, PERF_GROUPS)
            else -> drawCardRows(
                c, y, GESTURE_GROUPS[1].title, GESTURE_GROUPS[1].note, GESTURE_GROUPS[1].rows,
            )
        }
        return y - CARD_GAP
    }

    /* ==================================================================
     * 13 · 分区 4 · 任务与抽屉（含真实启动屏记忆管理）
     * ================================================================== */

    private fun drawTasks(c: Canvas, startY: Float): Float {
        val sel = subTabSel[3].coerceIn(0, 2)
        val drawer = TASK_GROUPS[1]
        var y = drawSubTabs(c, startY, TASK_TABS, sel)
        y = when (sel) {
            0 -> drawCardRows(c, y, "最近任务与 Dock", "RECENTS · DOCK", drawer.rows, 2, 3)
            1 -> drawCardRows(c, y, "应用抽屉", "APP DRAWER", drawer.rows, 0, 1)
            else -> {
                y = drawCardRows(c, y, TASK_GROUPS[0].title, TASK_GROUPS[0].note, TASK_GROUPS[0].rows)
                drawMemoryCard(c, y)
            }
        }
        return y
    }

    private fun drawMemoryCard(c: Canvas, startY: Float): Float {
        val rows = if (memLoading) 1 else minOf(6, memApps.size).coerceAtLeast(1)
        val h = 150f + rows * MEM_ROW_H + 8f
        m3.drawTonalCard(c, CONTENT_L, startY, CONTENT_R, startY + h, 28f, t.surfaceContainerLowest, elevated = true)
        m3.drawText(c, "启动屏记忆管理", CONTENT_L + 24f, startY + 40f, 22f, t.onSurface, m3.tfBold)
        m3.drawTextRight(
            c, if (memLoading) "读取中…" else "${memApps.size} 个应用",
            CONTENT_R - 24f - 184f, startY + 39f, 20f, t.onSurfaceVariant, m3.tfMono, letterSpacing = 0.06f,
        )
        drawButton(c, CONTENT_R - 24f - 168f, startY + 13f, CONTENT_R - 24f, startY + 69f, "重置记忆", BTN_TONAL, Icons.REFRESH, 22f)
        pushContentHit(CONTENT_R - 24f - 168f, startY + 13f, CONTENT_R - 24f, startY + 69f, C_ACTION, null, A_MEM_RESET)
        m3.drawPill(c, CONTENT_L + 24f, startY + 78f, CONTENT_R - 24f, startY + 79f, t.hairline)

        // 概览条
        var topN = 0
        for (e in memApps) if (e.screen == 0) topN++
        val botN = memApps.size - topN
        val barL = CONTENT_L + 180f
        val barR = CONTENT_R - 200f
        m3.drawPill(c, CONTENT_L + 24f, startY + 90f, CONTENT_R - 24f, startY + 142f, t.surfaceContainerLow)
        m3.drawText(c, "已记住", CONTENT_L + 42f, startY + 124f, 20f, t.onSurfaceVariant, m3.tfBold)
        m3.drawText(c, "${memApps.size}", CONTENT_L + 108f, startY + 126f, 22f, t.onSurface, m3.tfDisplay, tabular = true)
        m3.drawPill(c, barL, startY + 108f, barR, startY + 120f, t.surfaceContainerHighest)
        val frac = if (memApps.isEmpty()) 0f else topN.toFloat() / memApps.size
        if (frac > 0.01f) m3.drawPill(c, barL, startY + 108f, barL + (barR - barL) * frac, startY + 120f, t.primary)
        m3.drawTextRight(c, "上屏 $topN · 下屏 $botN", CONTENT_R - 42f, startY + 124f, 20f, t.onSurfaceVariant, m3.tfMono, tabular = true)

        var ry = startY + 150f
        if (memLoading) {
            m3.drawText(c, "正在读取已安装应用…", CONTENT_L + 30f, ry + 30f, 20f, t.onSurfaceVariant, m3.tfMono)
        } else {
            val list = memApps.take(6)
            for (i in list.indices) {
                val e = list[i]
                val l = CONTENT_L + 24f
                val r = CONTENT_R - 24f
                m3.drawTonalCard(c, l, ry, r, ry + MEM_ROW_H - 8f, 20f, t.surfaceContainerLow, borderColor = 0, highlight = false)
                drawAppIcon(c, e, l + 14f, ry + 15f, 46f)
                m3.drawText(c, m3.ellipsize(e.label, 470f, 20f, m3.tfBold), l + 74f, ry + 36f, 20f, t.onSurface, m3.tfBold)
                m3.drawText(
                    c, if (e.screen == 0) "记住在上屏打开" else "记住在下屏打开",
                    l + 74f, ry + 62f, 20f, t.onSurfaceVariant, m3.tfRegular,
                )
                val segR = r - 14f
                var x = segR - segTotal(MEM_SEG_LABELS, 22f)
                for (o in MEM_SEG_LABELS.indices) {
                    val w = segItemW(MEM_SEG_LABELS[o], 22f)
                    val sel = e.screen == o
                    m3.drawConnectedSegment(c, x, ry + 12f, x + w, ry + 12f + SEG_H, o == 0, o == MEM_SEG_LABELS.size - 1, sel, 1f)
                    m3.drawTextCenter(c, MEM_SEG_LABELS[o], x + w * 0.5f, ry + 12f + SEG_H * 0.5f + 7f, 22f, if (sel) t.onPrimary else t.onSurfaceVariant, m3.tfBold)
                    pushContentHit(x, ry + 6f, x + w, ry + 6f + SEG_H + 8f, C_APP_SCREEN, e, o)
                    x += w + SEG_GAP
                }
                ry += MEM_ROW_H
            }
        }
        return startY + h
    }

    private fun drawAppIcon(c: Canvas, e: AppEntry, l: Float, top: Float, size: Float) {
        m3.drawTonalCard(c, l, top, l + size, top + size, 14f, e.tint, borderColor = 0, highlight = false)
        val bmp: Bitmap? = e.icon
        if (bmp != null && !bmp.isRecycled) {
            iconDst.set(l + 9f, top + 9f, l + size - 9f, top + size - 9f)
            c.drawBitmap(bmp, null, iconDst, iconPaint)
        } else {
            Icons.draw(c, Icons.GRID, l + size * 0.5f, top + size * 0.5f, 22f, 0xFFFFFFFF.toInt())
        }
    }

    /* ==================================================================
     * 14 · 分区 5 · 显示与录屏
     * ================================================================== */

    private fun drawDisplay(c: Canvas, startY: Float): Float {
        val sel = subTabSel[4].coerceIn(0, 2)
        var y = drawSubTabs(c, startY, DISPLAY_TABS, sel)
        y = when (sel) {
            0 -> drawGroupCards(c, y, DISPLAY_GROUPS)
            1 -> drawCalibrationCard(c, y)
            else -> drawGroupCards(c, y, RECORD_GROUPS)
        }
        return y - CARD_GAP
    }

    private fun drawCalibrationCard(c: Canvas, startY: Float): Float {
        val n = CAL_ROWS.size
        var inner = 0f
        for (i in 0 until n) inner += rowHeight(CAL_ROWS[i])
        val h = CARD_HEAD + inner + 92f
        m3.drawTonalCard(c, CONTENT_L, startY, CONTENT_R, startY + h, 28f, t.surfaceContainerLowest, elevated = true)
        m3.drawText(c, "色温与饱和度校准", CONTENT_L + 24f, startY + 40f, 22f, t.onSurface, m3.tfBold)
        m3.drawTextRight(c, "DISPLAY CALIBRATION", CONTENT_R - 24f, startY + 39f, 20f, t.onSurfaceVariant, m3.tfMono, letterSpacing = 0.06f)
        m3.drawPill(c, CONTENT_L + 24f, startY + 54f, CONTENT_R - 24f, startY + 55f, t.hairline)

        var ry = startY + CARD_HEAD
        for (i in 0 until n) {
            val rh = rowHeight(CAL_ROWS[i])
            if (i > 0) m3.drawPill(c, CONTENT_L + 24f, ry, CONTENT_R - 24f, ry + 1f, t.hairline)
            drawRow(c, CAL_ROWS[i], ry + rh * 0.5f)
            ry += rh
        }

        // 底部：全局饱和度读数 + 恢复默认 / 保存
        val footTop = ry + 4f
        val su = prefInt(Prefs.KEY_SAT_UPPER, 100)
        val sl = prefInt(Prefs.KEY_SAT_LOWER, 96)
        val avg = (su + sl + 1) / 2
        m3.drawText(c, "全局饱和度近似", CONTENT_L + 24f, footTop + 34f, 20f, t.onSurfaceVariant, m3.tfBold)
        m3.drawText(
            c, "$avg%", CONTENT_L + 24f + m3.measureText("全局饱和度近似", 20f, m3.tfBold) + 14f,
            footTop + 36f, 22f, t.primary, m3.tfDisplay, tabular = true,
        )
        m3.drawText(
            c, "系统仅开放全局饱和度写入，取上下屏平均值。",
            CONTENT_L + 24f, footTop + 64f, 20f, m3.withAlpha(t.onSurfaceVariant, 0.9f), m3.tfRegular,
        )
        drawButton(c, CONTENT_R - 24f - 348f, footTop + 16f, CONTENT_R - 24f - 180f, footTop + 72f, "恢复默认", BTN_TONAL, Icons.REFRESH, 22f)
        pushContentHit(CONTENT_R - 24f - 348f, footTop + 16f, CONTENT_R - 24f - 180f, footTop + 72f, C_ACTION, null, A_CAL_RESET)
        drawButton(c, CONTENT_R - 24f - 168f, footTop + 16f, CONTENT_R - 24f, footTop + 72f, "保存校准", BTN_PRIMARY, Icons.CHECK, 22f)
        pushContentHit(CONTENT_R - 24f - 168f, footTop + 16f, CONTENT_R - 24f, footTop + 72f, C_ACTION, null, A_CAL_SAVE)

        return startY + h + CARD_GAP
    }

    /* ==================================================================
     * 15 · 分区 6 · 通知与关于
     * ================================================================== */

    /** 分区 5 · 通知与媒体（通知隐私 / 留存上限 / 常显媒体控制器）。 */
    private fun drawNotifMedia(c: Canvas, startY: Float): Float =
        drawGroupCards(c, startY, NOTIF_GROUPS) - CARD_GAP

    /** 分区 6 · 关于与重置：品牌卡 → 权限与授权 → 版本与设备 → 维护与重置 → 版权小字。 */
    private fun drawAboutReset(c: Canvas, startY: Float): Float {
        var y = drawAboutHero(c, startY) + CARD_GAP
        y = drawPermListCard(c, y)
        y = drawAboutCard(c, y)
        y = drawMaintCard(c, y)
        return drawCopyright(c, y)
    }

    /** 品牌卡：48 标 + 26 品牌名 + 20 版本行 + 右端许可胶囊 + 20 描述行。 */
    private fun drawAboutHero(c: Canvas, startY: Float): Float {
        val h = 176f
        m3.drawTonalCard(c, CONTENT_L, startY, CONTENT_R, startY + h, 28f, t.surfaceContainerLowest, elevated = true)

        m3.drawTonalCard(
            c, CONTENT_L + 24f, startY + 30f, CONTENT_L + 76f, startY + 82f, 16f,
            t.primaryContainer, borderColor = 0, highlight = false,
        )
        Icons.draw(c, Icons.LAYERS, CONTENT_L + 50f, startY + 56f, 26f, t.onPrimaryContainer)

        m3.drawText(
            c, "DuoGlide", CONTENT_L + 92f, startY + 60f, 26f,
            t.onSurface, m3.tfDisplay, letterSpacing = -0.02f,
        )
        m3.drawText(
            c, "v${BuildConfig.VERSION_NAME} · Android 16 Material 3 Expressive",
            CONTENT_L + 92f, startY + 88f, 20f, t.onSurfaceVariant, m3.tfSemiBold,
        )

        val lic = "MIT Open Source"
        val licW = m3.measureText(lic, 20f, m3.tfBold) + 44f
        val licR = CONTENT_R - 24f
        m3.drawPill(c, licR - licW, startY + 30f, licR, startY + 70f, t.secondaryContainer)
        m3.drawTextCenter(c, lic, licR - licW * 0.5f, startY + 57f, 20f, t.onSecondaryContainer, m3.tfBold)

        m3.drawPill(c, CONTENT_L + 24f, startY + 106f, CONTENT_R - 24f, startY + 107f, t.hairline)
        val desc = "全部界面由 Canvas 自绘；设置只写入本机 SharedPreferences，不联网、不上传。"
        m3.drawText(
            c, m3.ellipsize(desc, CONTENT_W - 48f, 20f, m3.tfRegular),
            CONTENT_L + 24f, startY + 142f, 20f, t.onSurfaceVariant, m3.tfRegular,
        )
        return startY + h
    }

    /** 权限与授权：4 行（44 图标托 + 22/20 文案）+ 右端「去开启 / 已开启」胶囊。 */
    private fun drawPermListCard(c: Canvas, startY: Float): Float {
        val rowH = 92f
        val h = CARD_HEAD + rowH * 4f + CARD_PAD_B
        m3.drawTonalCard(c, CONTENT_L, startY, CONTENT_R, startY + h, 28f, t.surfaceContainerLowest, elevated = true)
        drawCardHead(c, startY, "权限与授权", "PERMISSIONS ${readyTotal()}/4")

        val textL = CONTENT_L + 92f
        val descW = CONTENT_R - 24f - 196f - textL
        var ry = startY + CARD_HEAD
        for (k in 0 until 4) {
            val perm = PERM_CARD_ORDER[k]
            val ok = permOk[perm]
            if (k > 0) m3.drawPill(c, CONTENT_L + 24f, ry, CONTENT_R - 24f, ry + 1f, t.hairline)
            val cy = ry + rowH * 0.5f
            m3.drawTonalCard(
                c, CONTENT_L + 24f, cy - 22f, CONTENT_L + 68f, cy + 22f, 14f,
                if (ok) t.primaryContainer else t.surfaceContainerHigh,
                borderColor = 0, highlight = false,
            )
            Icons.draw(
                c, PERM_CARD_ICONS[k], CONTENT_L + 46f, cy, 22f,
                if (ok) t.onPrimaryContainer else t.onSurfaceVariant,
            )
            m3.drawText(c, PERM_CARD_NAMES[k], textL, cy + 1f, 22f, t.onSurface, m3.tfBold)
            m3.drawText(
                c, m3.ellipsize(PERM_CARD_DESCS[k], descW, 20f, m3.tfRegular),
                textL, cy + 29f, 20f, t.onSurfaceVariant, m3.tfRegular,
            )

            val label = if (ok) "已开启" else "去开启"
            val bw = m3.measureText(label, 20f, m3.tfBold) + 48f
            val br = CONTENT_R - 24f
            m3.drawPill(c, br - bw, cy - 24f, br, cy + 24f, if (ok) t.secondaryContainer else t.primary)
            m3.drawTextCenter(
                c, label, br - bw * 0.5f, cy + 7f, 20f,
                if (ok) t.onSecondaryContainer else t.onPrimary, m3.tfBold,
            )
            pushContentHit(br - bw, cy - 28f, br, cy + 28f, C_PERM, null, perm)
            ry += rowH
        }
        return startY + h + CARD_GAP
    }

    /** 版本与设备：22/22 信息行 + 底部零联网说明条。 */
    private fun drawAboutCard(c: Canvas, startY: Float): Float {
        val rowH = 64f
        val rows = ABOUT_KEYS.size
        val h = CARD_HEAD + rows * rowH + 12f + 76f + CARD_PAD_B
        m3.drawTonalCard(c, CONTENT_L, startY, CONTENT_R, startY + h, 28f, t.surfaceContainerLowest, elevated = true)
        drawCardHead(c, startY, "版本与设备", "ABOUT")

        var ry = startY + CARD_HEAD
        for (i in 0 until rows) {
            if (i > 0) m3.drawPill(c, CONTENT_L + 24f, ry, CONTENT_R - 24f, ry + 1f, t.hairline)
            val cy = ry + rowH * 0.5f
            m3.drawText(c, ABOUT_KEYS[i], CONTENT_L + 24f, cy + 7f, 22f, t.onSurfaceVariant, m3.tfSemiBold)
            m3.drawTextRight(c, ABOUT_VALUES[i], CONTENT_R - 24f, cy + 7f, 22f, t.onSurface, m3.tfDisplay)
            ry += rowH
        }

        val noteTop = ry + 8f
        m3.drawTonalCard(
            c, CONTENT_L + 24f, noteTop, CONTENT_R - 24f, noteTop + 68f, 20f,
            t.secondaryContainer, borderColor = 0, highlight = false,
        )
        m3.drawText(c, "零联网 · 零遥测 · 零第三方 SDK", CONTENT_L + 44f, noteTop + 32f, 20f, t.onSecondaryContainer, m3.tfBold)
        m3.drawText(
            c, "APK 不声明 INTERNET 权限，全部设置只写入本机 SharedPreferences。",
            CONTENT_L + 44f, noteTop + 58f, 20f, m3.withAlpha(t.onSecondaryContainer, 0.86f), m3.tfRegular,
        )
        return startY + h + CARD_GAP
    }

    /** 维护与重置：左 2 颗 tonal、右 1 颗 danger，下方 20 号危险说明。 */
    private fun drawMaintCard(c: Canvas, startY: Float): Float {
        val h = 214f
        m3.drawTonalCard(c, CONTENT_L, startY, CONTENT_R, startY + h, 28f, t.surfaceContainerLowest, elevated = true)
        drawCardHead(c, startY, "维护与重置", "LOCAL ONLY")

        val btnT = startY + 80f
        val btnB = btnT + 52f
        var x = CONTENT_L + 24f
        val w1 = m3.measureText("重新运行引导", 20f, m3.tfBold) + 76f
        drawButton(c, x, btnT, x + w1, btnB, "重新运行引导", BTN_TONAL, Icons.SHIELD, 20f)
        pushContentHit(x, btnT - 4f, x + w1, btnB + 4f, C_GUIDE_OPEN, null, 0)
        x += w1 + 12f
        val w2 = m3.measureText("复制诊断摘要", 20f, m3.tfBold) + 76f
        drawButton(c, x, btnT, x + w2, btnB, "复制诊断摘要", BTN_TONAL, Icons.INFO, 20f)
        pushContentHit(x, btnT - 4f, x + w2, btnB + 4f, C_ACTION, null, A_DIAG)

        val w3 = m3.measureText("重置全部设置", 20f, m3.tfBold) + 76f
        val btnR = CONTENT_R - 24f
        drawButton(c, btnR - w3, btnT, btnR, btnB, "重置全部设置", BTN_ERROR, Icons.REFRESH, 20f)
        pushContentHit(btnR - w3, btnT - 4f, btnR, btnB + 4f, C_ACTION, null, A_RESET_ALL)

        m3.drawPill(c, CONTENT_L + 24f, btnB + 26f, CONTENT_R - 24f, btnB + 27f, t.hairline)
        val note = "重置会恢复全部开关、滑块、启动屏记忆、色温校准与主题色到出厂默认值，此操作不可撤销。"
        m3.drawText(
            c, m3.ellipsize(note, CONTENT_W - 48f, 20f, m3.tfRegular),
            CONTENT_L + 24f, btnB + 60f, 20f, t.onSurfaceVariant, m3.tfRegular,
        )
        return startY + h + CARD_GAP
    }

    /** 底部版权与本地化说明（两行 20 号小字）。 */
    private fun drawCopyright(c: Canvas, startY: Float): Float {
        val cx = (CONTENT_L + CONTENT_R) * 0.5f
        m3.drawTextCenter(
            c, "DuoGlide · 本地优先 · 自绘 Canvas · MIT Open Source",
            cx, startY + 28f, 20f, t.onSurfaceVariant, m3.tfSemiBold,
        )
        m3.drawTextCenter(
            c, "© 2026 DuoGlide · 全部设置仅保存在本机，不联网、不上传",
            cx, startY + 58f, 20f, m3.withAlpha(t.onSurfaceVariant, 0.8f), m3.tfRegular,
        )
        return startY + 80f
    }

    /* ==================================================================
     * 16 · 通用绘制小件
     * ================================================================== */

    private fun drawButton(c: Canvas, l: Float, top: Float, r: Float, b: Float, label: String, style: Int, icon: Int, size: Float) {
        val bg = when (style) {
            BTN_PRIMARY -> t.primary
            BTN_TONAL -> t.secondaryContainer
            BTN_TEXT -> 0
            BTN_ERROR -> t.error
            BTN_HERO_WHITE -> 0xFFFFFFFF.toInt()
            else -> t.heroGlass
        }
        val fg = when (style) {
            BTN_PRIMARY -> t.onPrimary
            BTN_TONAL -> t.onSecondaryContainer
            BTN_TEXT -> t.primary
            BTN_ERROR -> 0xFFFFFFFF.toInt()
            BTN_HERO_WHITE -> t.heroBg2
            else -> 0xFFFFFFFF.toInt()
        }
        if (bg != 0) {
            if (style == BTN_HERO_GLASS) m3.drawPill(c, l, top, r, b, bg, t.heroGlassBorder, 1f)
            else if (style == BTN_HERO_WHITE) {
                // 白底按钮需要胶囊阴影：复用卡片投影，再补圆角胶囊本体
                m3.drawTonalCard(
                    c, l, top, r, b, (b - top) * 0.5f, bg,
                    borderColor = 0, highlight = false, elevated = true,
                )
            }
            else m3.drawPill(c, l, top, r, b, bg)
        }
        val cy = (top + b) * 0.5f
        val iconSize = size * 1.15f
        val iconW = if (icon >= 0) iconSize + 8f else 0f
        val textW = m3.measureText(label, size, m3.tfBold)
        val x0 = (l + r) * 0.5f - (textW + iconW) * 0.5f
        if (icon >= 0) Icons.draw(c, icon, x0 + iconSize * 0.5f, cy, iconSize, fg)
        m3.drawText(c, label, x0 + iconW, cy + size * 0.36f, size, fg, m3.tfBold)
    }

    private fun strokeRR(c: Canvas, l: Float, top: Float, r: Float, b: Float, radius: Float, color: Int, width: Float) {
        if (color == 0 || width <= 0f) return
        auxStroke.color = color
        auxStroke.strokeWidth = width
        val ir = (radius - width * 0.5f).coerceAtLeast(0f)
        c.drawRoundRect(l, top, r, b, ir, ir, auxStroke)
    }

    private fun drawDot(c: Canvas, cx: Float, cy: Float, radius: Float, color: Int) {
        auxFill.color = color
        c.drawCircle(cx, cy, radius, auxFill)
    }

    /** Android 16 经典三色圆饼色轮（上半主色 / 左下辅色 / 右下第三色）。 */
    private fun drawSwatchWheel(c: Canvas, cx: Float, cy: Float, radius: Float, spec: M3PaletteSpec, check: Boolean) {
        wheelPath.reset()
        wheelPath.addCircle(cx, cy, radius, Path.Direction.CW)
        val save = c.save()
        c.clipPath(wheelPath)
        auxFill.color = spec.swatchPrimary
        c.drawRect(cx - radius, cy - radius, cx + radius, cy, auxFill)
        auxFill.color = spec.swatchSecondary
        c.drawRect(cx - radius, cy, cx, cy + radius, auxFill)
        auxFill.color = spec.swatchTertiary
        c.drawRect(cx, cy, cx + radius, cy + radius, auxFill)
        c.restoreToCount(save)

        auxStroke.color = t.surfaceContainerLowest
        auxStroke.strokeWidth = 2f * u.coerceAtMost(2f)
        c.drawCircle(cx, cy, radius - 1f, auxStroke)

        if (check) {
            drawDot(c, cx, cy, radius * 0.62f, 0x59000000)
            Icons.draw(c, Icons.CHECK, cx, cy, radius * 0.9f, 0xFFFFFFFF.toInt())
        }
    }

    /* ==================================================================
     * 17 · 提示条 / 5 步引导弹层 / 重置确认弹层
     * ================================================================== */

    private fun drawSnackbar(c: Canvas, text: String) {
        val a = toastAlpha.coerceIn(0f, 1f)
        if (a <= 0.004f) return
        val size = 22f
        val w = m3.measureText(text, size, m3.tfBold) + 68f
        val l = (W - w) * 0.5f
        // 淡入时同时上浮 12px：纯整数/浮点运算，不用 saveLayer（稳态零图层）
        val top = H - 40f - 60f + (1f - a) * 12f
        m3.drawPill(c, l, top, l + w, top + 60f, m3.withAlpha(t.onSurface, a))
        m3.drawText(
            c, m3.ellipsize(text, w - 68f, size, m3.tfBold), l + 34f, top + 39f, size,
            m3.withAlpha(t.surface, a), m3.tfBold,
        )
    }

    private fun openGuide(step: Int) {
        val from = if (guideOpen) guideAnim else 0f
        guideStep = step.coerceIn(0, GUIDE.size - 1)
        guideOpen = true
        guideClosing = false
        guideStepFade = 1f
        guideStepDir = 1
        guideAnim = from
        guideAnimRef = anim.to(
            guideAnimRef, from, 1f, SpringPreset.EXPRESSIVE_SPATIAL,
            update = { guideAnim = it; invalidate() },
        )
        invalidate()
    }

    /** 收起引导：CRITICAL 临界阻尼收回，归零后才落标志位并注销帧回调。 */
    private fun closeGuide() {
        if (!guideOpen || guideClosing) return
        guideClosing = true
        guideAnimRef = anim.to(
            guideAnimRef, guideAnim, 0f, SpringPreset.CRITICAL,
            update = { guideAnim = it; invalidate() },
            end = {
                guideClosing = false
                guideOpen = false
                guideAnim = 0f
                invalidate()
            },
        )
    }

    /** 弹层内左右切步骤：淡入 + ±18px 微水平位移（EXPRESSIVE_EFFECTS）。 */
    private fun goGuideStep(next: Int) {
        val n = next.coerceIn(0, GUIDE.size - 1)
        if (n == guideStep) return
        guideStepDir = if (n > guideStep) 1 else -1
        guideStep = n
        guideStepFade = 0f
        guideStepFadeAnim = anim.to(
            guideStepFadeAnim, 0f, 1f, SpringPreset.EXPRESSIVE_EFFECTS,
            update = { guideStepFade = it; invalidate() },
        )
        invalidate()
    }

    private fun drawGuide(c: Canvas) {
        val a = guideAnim.coerceIn(0f, 1f)
        if (a <= 0.002f) return
        m3.drawSheetBackdrop(c, W, H, a)

        // 卡片围绕自身中心 0.945 → 1.0 缩放 + 上浮 20px；到位即 1:1，无图层残留
        val s = SHEET_POP_MIN + (1f - SHEET_POP_MIN) * a
        val save = c.save()
        c.translate(0f, (1f - a) * 20f)
        c.scale(s, s, (GUIDE_L + GUIDE_R) * 0.5f, (GUIDE_T + GUIDE_B) * 0.5f)
        drawGuideCard(c)
        c.restoreToCount(save)
    }

    private fun drawGuideCard(c: Canvas) {
        val l = GUIDE_L
        val r = GUIDE_R
        val top = GUIDE_T
        val b = GUIDE_B
        m3.drawSheetContainer(c, l, top, r, b, 40f)

        val step = GUIDE[guideStep]
        val panelR = 430f

        // 左侧光学面板（只保留左侧大圆角）
        panelPath.reset()
        panelPath.addRoundRect(l, top, panelR, b, panelRadii, Path.Direction.CW)
        val save = c.save()
        c.clipPath(panelPath)
        m3.drawHeroSurface(c, l, top, panelR, b, 0f)
        c.restoreToCount(save)
        m3.drawPill(c, panelR - 1f, top, panelR, b, t.hairline)

        m3.drawText(c, "SETUP GUIDE", l + 30f, top + 46f, 20f, t.heroMeta, m3.tfMono, letterSpacing = 0.12f)
        m3.drawText(c, String.format("%02d", guideStep + 1), l + 28f, top + 152f, 64f, t.heroOn, m3.tfDisplay, tabular = true)
        m3.drawTonalCard(c, l + 30f, top + 180f, l + 130f, top + 280f, 26f, t.heroGlass, borderColor = t.heroGlassBorder, highlight = false)
        Icons.draw(c, step.icon, l + 80f, top + 230f, 44f, t.heroOn)
        val tagLines = wrapLines(step.tag, panelR - l - 60f, 20f, m3.tfBold, 2)
        for (i in tagLines.indices) m3.drawText(c, tagLines[i], l + 30f, top + 330f + i * 26f, 20f, t.heroMeta, m3.tfBold)
        m3.drawText(c, "步骤 ${guideStep + 1} / ${GUIDE.size}", l + 30f, b - 56f, 20f, t.heroMeta, m3.tfMono)
        for (i in GUIDE.indices) {
            val dx = l + 30f + i * 34f
            val dy = b - 38f
            val on = i == guideStep
            val done = i < guideStep
            val dw = if (on) 40f else 16f
            m3.drawPill(
                c, dx, dy, dx + dw, dy + 10f,
                when {
                    on -> 0xFFFFFFFF.toInt()
                    done -> m3.withAlpha(0xFFFFFFFF.toInt(), 0.62f)
                    else -> m3.withAlpha(0xFFFFFFFF.toInt(), 0.26f)
                },
            )
            pushScreenHit(dx, dy - 12f, dx + dw + 8f, dy + 22f, C_GUIDE_DOT, null, i)
        }

        // 右上关闭钮：弹层固定件，不随步骤切换位移
        m3.drawTonalCard(c, rcClose.left, rcClose.top, rcClose.right, rcClose.bottom, 28f, t.surfaceContainerHigh, borderColor = 0, highlight = false)
        Icons.draw(c, Icons.CLOSE, rcClose.centerX(), rcClose.centerY(), 26f, t.onSurfaceVariant)
        pushScreenHit(rcClose.left, rcClose.top, rcClose.right, rcClose.bottom, C_GUIDE_CLOSE)

        // 右侧主体：步骤切换时淡入 + 微水平位移（到位即直画，零图层）
        val ml = 464f
        val mr = r - 28f
        val sf = guideStepFade.coerceIn(0f, 1f)
        val slide = MotionMath.sharedAxisOffset(sf, 18f, guideStepDir)
        val bodySave = if (sf >= 0.995f) {
            c.save()
        } else {
            c.saveLayerAlpha(
                ml - 24f + slide, top + 16f, mr + 24f + slide, GUIDE_BODY_B,
                (sf * 255f).toInt().coerceIn(0, 255),
            )
        }
        c.translate(slide, 0f)

        m3.drawText(c, step.eyebrow, ml, top + 48f, 20f, t.primary, m3.tfBold, letterSpacing = 0.12f)
        m3.drawText(c, step.title, ml, top + 100f, 30f, t.onSurface, m3.tfDisplay)

        val descLines = wrapLines(step.desc, mr - ml, 20f, m3.tfRegular, 3)
        for (i in descLines.indices) m3.drawText(c, descLines[i], ml, top + 146f + i * 28f, 20f, t.onSurfaceVariant, m3.tfRegular)
        var y = top + 146f + descLines.size * 28f + 14f

        if (step.perm >= 0) {
            for (i in step.steps.indices) {
                m3.drawTonalCard(c, ml, y, mr, y + 62f, 20f, t.surfaceContainerLow, borderColor = 0, highlight = false)
                m3.drawPill(c, ml + 16f, y + 15f, ml + 48f, y + 47f, t.primaryContainer)
                m3.drawTextCenter(c, "${i + 1}", ml + 32f, y + 40f, 20f, t.onPrimaryContainer, m3.tfBold)
                m3.drawText(c, step.steps[i], ml + 62f, y + 40f, 20f, t.onSurface, m3.tfMedium)
                y += 62f + 10f
            }
            val ok = permOk[step.perm]
            val chipTop = y + 6f
            m3.drawTonalCard(
                c, ml, chipTop, mr, chipTop + 52f, 18f,
                if (ok) t.secondaryContainer else t.tertiaryContainer, borderColor = 0, highlight = false,
            )
            drawDot(c, ml + 26f, chipTop + 26f, 5f, if (ok) t.onSecondaryContainer else t.onTertiaryContainer)
            m3.drawText(
                c,
                if (ok) "${PERM_NAMES[step.perm]} 已授权" else "${PERM_NAMES[step.perm]} 待开启 · 也可以到系统设置里手动开启",
                ml + 42f, chipTop + 33f, 20f,
                if (ok) t.onSecondaryContainer else t.onTertiaryContainer, m3.tfBold,
            )
        } else {
            val gw = (mr - ml - 14f) * 0.5f
            for (i in GESTURE_MAP.indices) {
                val gl = ml + (i % 2) * (gw + 14f)
                val gt = y + (i / 2) * 110f
                m3.drawTonalCard(c, gl, gt, gl + gw, gt + 96f, 20f, t.surfaceContainerLow, borderColor = 0, highlight = false)
                Icons.draw(c, GESTURE_MAP[i].icon, gl + 32f, gt + 48f, 28f, t.primary)
                m3.drawText(c, GESTURE_MAP[i].name, gl + 62f, gt + 44f, 22f, t.onSurface, m3.tfBold)
                m3.drawText(c, GESTURE_MAP[i].desc, gl + 62f, gt + 74f, 20f, t.onSurfaceVariant, m3.tfRegular)
            }
        }
        c.restoreToCount(bodySave)

        // 底部按钮
        m3.drawPill(c, ml, 708f, mr, 709f, t.hairline)
        drawButton(c, rcPrev.left, rcPrev.top, rcPrev.right, rcPrev.bottom, "上一步", BTN_TONAL, Icons.BACK, 22f)
        pushScreenHit(rcPrev.left, rcPrev.top, rcPrev.right, rcPrev.bottom, C_GUIDE_PREV)
        if (step.perm >= 0) {
            val ok = permOk[step.perm]
            drawButton(
                c, rcGrant.left, rcGrant.top, rcGrant.right, rcGrant.bottom,
                if (ok) "已授权" else "去开启", if (ok) BTN_TONAL else BTN_PRIMARY, if (ok) Icons.CHECK else -1, 22f,
            )
            pushScreenHit(rcGrant.left, rcGrant.top, rcGrant.right, rcGrant.bottom, C_GUIDE_GRANT)
        }
        val last = guideStep == GUIDE.size - 1
        drawButton(
            c, rcNext.left, rcNext.top, rcNext.right, rcNext.bottom,
            if (last) "完成引导" else "下一步", BTN_PRIMARY, Icons.CHEVRON_RIGHT, 22f,
        )
        pushScreenHit(rcNext.left, rcNext.top, rcNext.right, rcNext.bottom, C_GUIDE_NEXT)
    }

    private fun drawConfirm(c: Canvas) {
        val a = resetAnim.coerceIn(0f, 1f)
        if (a <= 0.002f) return
        m3.drawSheetBackdrop(c, W, H, a)
        val l = 300f
        val r = 980f
        val top = 300f
        val b = 660f
        val s = SHEET_POP_MIN + (1f - SHEET_POP_MIN) * a
        val save = c.save()
        c.translate(0f, (1f - a) * 20f)
        c.scale(s, s, (l + r) * 0.5f, (top + b) * 0.5f)
        m3.drawSheetContainer(c, l, top, r, b, 38f)

        m3.drawTonalCard(c, l + 32f, top + 28f, l + 92f, top + 88f, 20f, t.errorContainer, borderColor = 0, highlight = false)
        Icons.draw(c, Icons.REFRESH, l + 62f, top + 58f, 30f, t.onErrorContainer)
        m3.drawText(c, confirmTitle, l + 32f, top + 144f, 30f, t.onSurface, m3.tfDisplay)
        val lines = wrapLines(confirmDesc, r - l - 64f, 20f, m3.tfRegular, 3)
        for (i in lines.indices) m3.drawText(c, lines[i], l + 32f, top + 186f + i * 28f, 20f, t.onSurfaceVariant, m3.tfRegular)

        val okR = r - 32f
        val okL = okR - 200f
        val btnTop = b - 32f - 56f
        drawButton(c, okL, btnTop, okR, btnTop + 56f, confirmOkText, BTN_ERROR, -1, 22f)
        pushScreenHit(okL, btnTop, okR, btnTop + 56f, C_CONFIRM_OK)
        val cancelR = okL - 12f
        val cancelL = cancelR - 156f
        drawButton(c, cancelL, btnTop, cancelR, btnTop + 56f, "取消", BTN_TONAL, -1, 22f)
        pushScreenHit(cancelL, btnTop, cancelR, btnTop + 56f, C_CONFIRM_CANCEL)
        c.restoreToCount(save)
    }

    /* ==================================================================
     * 18 · 触摸
     * ================================================================== */

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val x = toDesignX(event.x)
        val y = toDesignY(event.y)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // 一碰即停：随时可打断上一段惯性（零残留帧回调）
                fling.stop()
                anim.removeStepper(flingStepper)
                lastTouchY = y
                lastTouchTime = event.eventTime
                scrollVelocity = 0f
                downX = x
                downY = y
                moved = false
                dragging = false
                activeZone = null
                pressCode = 0
                if (guideOpen || confirmOpen) return true
                downScroll = scrollY

                // 滚动视区内的粗胶囊滑块优先接管
                if (y >= VIEW_T && y <= CONTENT_B && x >= CONTENT_L && x <= CONTENT_R) {
                    val cy = y + scrollY
                    for (i in 0 until zoneCount) {
                        val z = zones[i]
                        if (cy >= z.cy - 28f && cy <= z.cy + 28f && x >= z.l - 14f && x <= z.r + 14f) {
                            activeZone = z
                            applyZone(z, x)
                            return true
                        }
                    }
                }

                // 导航按压反馈
                for (i in 0 until screenHitCount) {
                    val h = screenHits[i]
                    if (h.code == C_NAV && h.has(x, y)) {
                        pressCode = C_NAV
                        pressArg = h.arg
                        break
                    }
                }
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (guideOpen || confirmOpen) return true
                val z = activeZone
                if (z != null) {
                    applyZone(z, x)
                    return true
                }
                if (!moved && (kotlin.math.abs(x - downX) > 9f || kotlin.math.abs(y - downY) > 9f)) {
                    moved = true
                    dragging = kotlin.math.abs(y - downY) > kotlin.math.abs(x - downX) * 1.1f
                }
                if (dragging) {
                    // 轻量 EMA 速度估算（px/s，向上为正）：零 VelocityTracker 分配
                    val dt = (event.eventTime - lastTouchTime) / 1000f
                    if (dt > 1e-4f) {
                        scrollVelocity = 0.65f * scrollVelocity + 0.35f * (-(y - lastTouchY) / dt)
                    }
                    val ns = (downScroll - (y - downY)).coerceIn(0f, maxScroll)
                    if (ns != scrollY) {
                        scrollY = ns
                        invalidate()
                    }
                }
                lastTouchY = y
                lastTouchTime = event.eventTime
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val z = activeZone
                if (z != null) {
                    activeZone = null
                    onZoneRelease(z.action)
                    invalidate()
                    return true
                }
                val cancelled = event.actionMasked == MotionEvent.ACTION_CANCEL
                // 松手惯性：只有真的垂直拖动过才接手；被取消 / 触界 / 速度不足都自动不启动
                if (!cancelled && dragging && maxScroll > 0f) {
                    fling.start(scrollY, scrollVelocity, 0f, maxScroll)
                    if (fling.active) anim.addStepper(flingStepper)
                }
                scrollVelocity = 0f
                if (cancelled || moved || dragging) {
                    pressCode = 0
                    invalidate()
                    return true
                }
                pressCode = 0

                if (confirmOpen) {
                    if (!dispatchInSheet(x, y, C_CONFIRM_OK, C_CONFIRM_CANCEL)) {
                        closeConfirm(execute = false)
                    }
                    return true
                }
                if (guideOpen) {
                    if (!dispatchInSheet(x, y, C_GUIDE_CLOSE, C_GUIDE_PREV, C_GUIDE_GRANT, C_GUIDE_NEXT, C_GUIDE_DOT)) {
                        if (x < GUIDE_L || x > GUIDE_R || y < GUIDE_T || y > GUIDE_B) {
                            closeGuide()
                        }
                    }
                    return true
                }

                for (i in screenHitCount - 1 downTo 0) {
                    val h = screenHits[i]
                    if (h.has(x, y)) {
                        dispatch(h)
                        return true
                    }
                }
                if (y >= VIEW_T && y <= CONTENT_B && x >= CONTENT_L && x <= CONTENT_R) {
                    val cy = y + scrollY
                    for (i in contentHitCount - 1 downTo 0) {
                        val h = contentHits[i]
                        if (h.has(x, cy)) {
                            dispatch(h)
                            return true
                        }
                    }
                }
                return true
            }
        }
        return true
    }

    /** 弹层内的点击：命中指定命中码时派发并返回 true。 */
    private fun dispatchInSheet(x: Float, y: Float, vararg codes: Int): Boolean {
        for (i in screenHitCount - 1 downTo 0) {
            val h = screenHits[i]
            if (!h.has(x, y)) continue
            for (c in codes) {
                if (h.code == c) {
                    dispatch(h)
                    return true
                }
            }
        }
        return false
    }

    private fun applyZone(z: SliderZone, x: Float) {
        val ratio = ((x - z.l) / (z.r - z.l).coerceAtLeast(1f)).coerceIn(0f, 1f)
        val raw = z.min + ratio * (z.max - z.min)
        val steps = ((raw - z.min) / z.step).toInt()
        val v = (z.min + steps * z.step).coerceIn(z.min, z.max)
        if (v != z.value) {
            z.value = v
            Prefs.setInt(context, z.key, v)
            invalidate()
        }
    }

    private fun onZoneRelease(action: Int) {
        when (action) {
            1 -> toast("色温已保存在本机 · 系统未开放单屏色温写入")
            2 -> {
                applyGlobalSaturation()
                toast("已应用全局饱和度 · 上下屏平均值")
            }
        }
    }

    private fun applyGlobalSaturation() {
        val avg = (prefInt(Prefs.KEY_SAT_UPPER, 100) + prefInt(Prefs.KEY_SAT_LOWER, 96) + 1) / 2
        Shell.exec("cmd color_display set-saturation ${avg.coerceIn(0, 100)}") { }
    }

    /* ==================================================================
     * 19 · 交互派发
     * ================================================================== */

    private fun dispatch(h: Hit) {
        when (h.code) {
            C_NAV -> selectSection(h.arg)
            C_FINISH -> activity?.finish()
            C_THEME_TOGGLE -> setThemeMode(if (m3.isDark) Prefs.THEME_MODE_LIGHT else Prefs.THEME_MODE_DARK)
            C_GUIDE_OPEN -> openGuide(h.arg)
            C_GUIDE_CLOSE -> closeGuide()
            C_GUIDE_PREV -> goGuideStep(guideStep - 1)
            C_GUIDE_NEXT -> {
                if (guideStep < GUIDE.size - 1) {
                    goGuideStep(guideStep + 1)
                } else {
                    closeGuide()
                    toast("引导完成 · 全部能力已就绪")
                }
            }
            C_GUIDE_GRANT -> performPerm(GUIDE[guideStep].perm)
            C_GUIDE_DOT -> goGuideStep(h.arg)
            C_CONFIRM_OK -> closeConfirm(execute = true)
            C_CONFIRM_CANCEL -> closeConfirm(execute = false)
            C_THEME_MODE -> setThemeMode(THEME_MODE_VALUES[h.arg.coerceIn(0, 2)])
            C_PALETTE -> applyPalette(M3Palettes.ALL[h.arg].id, silent = false)
            C_PERM -> performPerm(h.arg)
            C_TOGGLE -> (h.ctl as? Toggle)?.let { ctl ->
                val on = !prefBool(ctl.key, ctl.def)
                Prefs.setBool(context, ctl.key, on)
                animateSwitch(ctl, on)
                toast("${ctl.name} · 已" + if (on) "开启" else "关闭")
                invalidate()
            }
            C_SEG -> (h.ctl as? SegCtl)?.let { ctl ->
                Prefs.setInt(context, ctl.key, ctl.values[h.arg])
                animateSeg(ctl.key, h.arg)
                toast("${ctl.name} · ${ctl.labels[h.arg]}")
                invalidate()
            }
            C_APP_SCREEN -> (h.ctl as? AppEntry)?.let { e ->
                appRepo.saveScreen(e, h.arg)
                toast("${e.label} · 已记住在" + (if (h.arg == 0) "上屏" else "下屏") + "打开")
                invalidate()
            }
            C_ACTION -> runAction(h.arg)
            C_UTIL_BTN -> toast("请从控制台打开实用工具")
            C_SUBTAB -> {
                subTabSel[section] = h.arg.coerceIn(0, 2)
                scrollY = 0f
                invalidate()
            }
        }
    }

    private fun selectSection(index: Int) {
        val next = index.coerceIn(0, 6)
        if (next == section) return
        applySection(next, animate = true)
    }

    /**
     * 切分区的统一入口。
     *
     * - [animate] = true：导航胶囊用 EXPRESSIVE_SPATIAL 滑动到目标项，内容区用
     *   EXPRESSIVE_EFFECTS 从 0 → 1 推进 Shared Axis Y；
     * - [animate] = false：调试 intent 直跳，全部 snap 到位（首帧不闪）。
     */
    private fun applySection(next: Int, animate: Boolean) {
        sectionDir = if (next >= section) 1 else -1
        section = next
        scrollY = 0f
        maxScroll = 0f
        fling.stop()
        anim.removeStepper(flingStepper)

        if (!animate) {
            railAnim = null
            railIndicatorPos = next.toFloat()
            sectionFadeAnim = null
            sectionFade = 1f
            invalidate()
            return
        }

        sectionFade = 0f
        sectionFadeAnim = anim.to(
            sectionFadeAnim, 0f, 1f, SpringPreset.EXPRESSIVE_EFFECTS,
            update = { sectionFade = it; invalidate() },
        )
        railAnim = anim.to(
            railAnim, railIndicatorPos, next.toFloat(), SpringPreset.EXPRESSIVE_SPATIAL,
            update = { railIndicatorPos = it; invalidate() },
        )
        invalidate()
    }

    private fun setThemeMode(mode: Int) {
        Prefs.setThemeMode(context, mode)
        m3.syncFromContext(context)
        curSpec = M3Palettes.byId(m3.paletteId)
        // 色板弹环 + 3 段色彩模式胶囊丝滑滑动
        popPalette()
        animateSeg(KEY_THEME_SEG, THEME_MODE_VALUES.indexOf(mode.coerceIn(0, 2)).coerceAtLeast(0))
        invalidate()
        toast(
            when (mode) {
                Prefs.THEME_MODE_LIGHT -> "已切换至日间浅色"
                Prefs.THEME_MODE_DARK -> "已切换至夜间深色"
                else -> "已跟随系统外观"
            },
        )
    }

    private fun applyPalette(id: String, silent: Boolean, animate: Boolean = true) {
        Prefs.setPaletteId(context, id)
        m3.apply(id, m3.isDark)
        curSpec = M3Palettes.byId(m3.paletteId)
        if (animate) {
            popPalette()
        } else {
            palettePopAnim = null
            palettePop = 1f
        }
        invalidate()
        if (!silent) toast("已切换主题色：${curSpec.name}")
    }

    /* ---------------- 1.2 · 动画槽位池（全部零分配复用） ---------------- */

    /** 选中色板的弹性环：0 → 1，让描边与对勾从 0.95 微弹到 1.0。 */
    private fun popPalette() {
        palettePop = 0f
        palettePopAnim = anim.to(
            palettePopAnim, 0f, 1f, SpringPreset.EXPRESSIVE_FAST,
            update = { palettePop = it; invalidate() },
        )
    }

    /**
     * 读取某个开关的视觉进度（0..1）。
     *
     * 首次出现直接初始化为真实布尔态 —— 列表首次绘制不会做无意义的入场乱动；
     * 槽位复用，稳定态零分配。
     */
    private fun switchProgress(ctl: Toggle): Float {
        val key = ctl.key
        for (i in 0 until swCount) if (swKeys[i] == key) return swValues[i]
        if (swCount >= swKeys.size) return if (prefBool(key, ctl.def)) 1f else 0f
        val slot = swCount++
        swKeys[slot] = key
        swDefs[slot] = ctl.def
        val v = if (prefBool(key, ctl.def)) 1f else 0f
        swValues[slot] = v
        swTargets[slot] = v
        return v
    }

    /** 点击某开关：EXPRESSIVE_FAST 弹到另一端（166ms 收尾，过冲 < 0.01%）。 */
    private fun animateSwitch(ctl: Toggle, on: Boolean) {
        var slot = -1
        for (i in 0 until swCount) if (swKeys[i] == ctl.key) { slot = i; break }
        if (slot < 0) {
            if (swCount >= swKeys.size) return
            slot = swCount++
            swKeys[slot] = ctl.key
            swDefs[slot] = ctl.def
            swValues[slot] = if (on) 0f else 1f
        }
        swTargets[slot] = if (on) 1f else 0f
        val idx = slot
        swAnims[idx] = anim.to(
            swAnims[idx], swValues[idx], swTargets[idx], SpringPreset.EXPRESSIVE_FAST,
            update = { swValues[idx] = it; invalidate() },
        )
    }

    /** 读取某个分段控件当前的胶囊位置；首次出现直接对齐真实选中项。 */
    private fun segPosition(key: String, sel: Int): Float {
        for (i in 0 until segCount) if (segKeys[i] == key) return segValues[i]
        val start = if (sel < 0) 0f else sel.toFloat()
        if (segCount >= segKeys.size) return start
        val slot = segCount++
        segKeys[slot] = key
        segValues[slot] = start
        return start
    }

    /** 分段选择位滑动（导航轨同款空间弹簧语言）。 */
    private fun animateSeg(key: String, target: Int) {
        var slot = -1
        for (i in 0 until segCount) if (segKeys[i] == key) { slot = i; break }
        if (slot < 0) {
            if (segCount >= segKeys.size) return
            slot = segCount++
            segKeys[slot] = key
            segValues[slot] = target.toFloat()
        }
        val idx = slot
        segAnims[idx] = anim.to(
            segAnims[idx], segValues[idx], target.toFloat(), SpringPreset.EXPRESSIVE_SPATIAL,
            update = { segValues[idx] = it; invalidate() },
        )
    }

    /** 调试直跳：分段选择位一次到位。 */
    private fun snapSeg(key: String, target: Int) {
        for (i in 0 until segCount) {
            if (segKeys[i] == key) {
                segAnims[i] = null
                segValues[i] = target.toFloat()
                return
            }
        }
        if (segCount < segKeys.size) {
            segKeys[segCount] = key
            segValues[segCount] = target.toFloat()
            segCount++
        }
    }

    private fun runAction(action: Int) {
        when (action) {
            A_MEM_RESET -> {
                appRepo.resetRemembered()
                loadMemoryApps()
                toast("已重置全部启动屏记忆")
            }
            A_WL_CLEAR -> {
                Prefs.setMemWhitelist(context, emptySet())
                toast("内存白名单已清空")
                invalidate()
            }
            A_CAL_RESET -> {
                Prefs.setInt(context, Prefs.KEY_TEMP_UPPER, 6500)
                Prefs.setInt(context, Prefs.KEY_TEMP_LOWER, 6900)
                Prefs.setInt(context, Prefs.KEY_SAT_UPPER, 100)
                Prefs.setInt(context, Prefs.KEY_SAT_LOWER, 96)
                Shell.exec("cmd color_display set-saturation 100") { }
                toast("色温与饱和度已恢复默认")
                invalidate()
            }
            A_CAL_SAVE -> {
                applyGlobalSaturation()
                toast("显示校准已保存到本机")
            }
            A_RESET_ALL -> openConfirm(
                "恢复全部默认设置？",
                "主题色与全部开关、滑块、启动屏记忆、显示校准都会恢复到初始状态，此操作不可撤销。",
                "确认重置",
                A_RESET_ALL_CONFIRMED,
            )
            A_RESET_ALL_CONFIRMED -> {
                Prefs.clearAll(context)
                appRepo.resetRemembered()
                Shell.exec("cmd color_display set-saturation 100") { }
                m3.syncFromContext(context)
                settleVisualState()
                popPalette()
                toast("已恢复全部默认设置")
                invalidate()
            }
            A_DIAG -> copyDiagnostics()
        }
    }

    private fun openConfirm(title: String, desc: String, okText: String, action: Int) {
        confirmTitle = title
        confirmDesc = desc
        confirmOkText = okText
        confirmAction = action
        val from = if (confirmOpen) resetAnim else 0f
        confirmOpen = true
        confirmClosing = false
        resetAnim = from
        resetAnimRef = anim.to(
            resetAnimRef, from, 1f, SpringPreset.EXPRESSIVE_SPATIAL,
            update = { resetAnim = it; invalidate() },
        )
        invalidate()
    }

    /**
     * 收起确认弹层：CRITICAL 收回，归零后落标志位；[execute] 为真时再执行确认动作。
     *
     * `confirmClosing` 是重入闸：连点不会让 end 回调触发两次动作。
     */
    private fun closeConfirm(execute: Boolean) {
        if (!confirmOpen || confirmClosing) return
        confirmClosing = true
        val action = if (execute) confirmAction else 0
        resetAnimRef = anim.to(
            resetAnimRef, resetAnim, 0f, SpringPreset.CRITICAL,
            update = { resetAnim = it; invalidate() },
            end = {
                confirmClosing = false
                confirmOpen = false
                resetAnim = 0f
                invalidate()
                if (action != 0) runAction(action)
            },
        )
    }

    private fun copyDiagnostics() {
        val text = buildString {
            append("DuoGlide v").append(BuildConfig.VERSION_NAME)
            append(if (BuildConfig.DEBUG) " · debug" else " · release").append('\n')
            append("无障碍服务：").append(if (permOk[0]) "已授权" else "未授权").append('\n')
            append("Shizuku：").append(if (permOk[1]) "已授权" else "未授权").append('\n')
            append("通知使用权：").append(if (permOk[2]) "已授权" else "未授权").append('\n')
            append("悬浮窗：").append(if (permOk[3]) "已授权" else "未授权").append('\n')
            append("主题色：").append(curSpec.name).append(" · ").append(if (m3.isDark) "深色" else "浅色").append('\n')
            append("网络权限：无 INTERNET · 数据仅保存在本机")
        }
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        runCatching { cm?.setPrimaryClip(ClipData.newPlainText("DuoGlide 诊断摘要", text)) }
        toast("诊断摘要已复制到剪贴板")
    }

    /** 真实跳转 / 请求系统权限。 */
    private fun performPerm(which: Int) {
        val act = activity
        when (which) {
            0 -> runCatching {
                act?.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }.onFailure { toast("无法打开无障碍设置") }
            1 -> {
                val alive = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
                if (!alive) {
                    val launch = context.packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
                    if (launch != null) {
                        runCatching { context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                            .onFailure { toast("无法启动 Shizuku") }
                    } else {
                        toast("未安装 Shizuku · 请先安装并激活")
                    }
                } else {
                    val granted = runCatching {
                        Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
                    }.getOrDefault(false)
                    if (granted) {
                        toast("Shizuku · 已授权")
                    } else {
                        runCatching { Shizuku.requestPermission(REQ_SHIZUKU) }
                            .onFailure { toast("申请 Shizuku 权限失败") }
                    }
                }
            }
            2 -> NotificationStore.requestGrant(context, displayId()) { granted ->
                handler.post {
                    refreshPermissions()
                    invalidate()
                    toast(if (granted) "已授予通知使用权" else "请在系统设置中开启通知使用权")
                }
            }
            else -> runCatching {
                act?.startActivity(
                    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")),
                )
            }.onFailure { toast("无法打开悬浮窗设置") }
        }
    }

    /* ==================================================================
     * 20 · 文本换行（行级缓存，零分配）
     * ================================================================== */

    /** 设置行说明文字：按 Row 自身缓存，宽度不变时不再测量。 */
    private fun rowLines(row: Row, maxWidth: Float, size: Float, tf: Typeface, maxLines: Int): Array<String> {
        val cached = row.lines
        if (cached != null && row.linesW == maxWidth && row.linesMax == maxLines) return cached
        val arr = computeLines(row.desc, maxWidth, size, tf, maxLines)
        row.lines = arr
        row.linesW = maxWidth
        row.linesMax = maxLines
        return arr
    }

    /** 静态长文案：按「文本|宽度|字号|行数」缓存。 */
    private fun wrapLines(text: String, maxWidth: Float, size: Float, tf: Typeface, maxLines: Int): Array<String> {
        if (text.isEmpty() || maxWidth <= 8f) return noLines
        val key = text + "|" + maxWidth.toInt() + "|" + size.toInt() + "|" + maxLines
        val cached = wrapCache[key]
        if (cached != null) return cached
        val arr = computeLines(text, maxWidth, size, tf, maxLines)
        if (wrapCache.size > 96) wrapCache.clear()
        wrapCache[key] = arr
        return arr
    }

    private fun computeLines(text: String, maxWidth: Float, size: Float, tf: Typeface, maxLines: Int): Array<String> {
        val out = ArrayList<String>(3)
        var rest = text
        while (rest.isNotEmpty() && out.size < maxLines) {
            var n = rest.length
            while (n > 1 && m3.measureText(rest.substring(0, n), size, tf) > maxWidth) n--
            if (out.size == maxLines - 1 && n < rest.length) {
                var cut = n
                while (cut > 2 && m3.measureText(rest.substring(0, cut) + "…", size, tf) > maxWidth) cut--
                out.add(rest.substring(0, cut) + "…")
                rest = ""
            } else {
                // 避免把中文标点甩到行首
                val next = rest.getOrNull(n)
                if (next != null && n > 1 && next in "。，、；：！？）》」』”’") n++
                out.add(rest.substring(0, n))
                rest = rest.substring(n)
            }
        }
        return out.toTypedArray()
    }

    /* ==================================================================
     * 21 · 数据模型
     * ================================================================== */

    private abstract class Ctl {
        open val key: String = ""
    }

    private class Toggle(override val key: String, val def: Boolean, val name: String) : Ctl()

    private class SegCtl(
        override val key: String,
        val def: Int,
        val labels: Array<String>,
        val values: IntArray,
        val name: String,
    ) : Ctl()

    private class Slider(
        override val key: String,
        val def: Int,
        val min: Int,
        val max: Int,
        val step: Int,
        val unit: String,
        val name: String,
        val icon: Int,
        val action: Int,
    ) : Ctl()

    private class Info(val value: () -> String) : Ctl()

    private class Btn(val label: String, val action: Int) : Ctl()

    private class Row(val title: String, val desc: String, val ctl: Ctl) {
        var lines: Array<String>? = null
        var linesW = -1f
        var linesMax = -1
        var height = -1f
        var heightW = -1f
    }

    private class Group(val title: String, val note: String, val rows: Array<Row>)

    private class PageMeta(val eyebrow: String, val title: String, val sub: String)

    private class GuidePage(
        val perm: Int,
        val eyebrow: String,
        val tag: String,
        val title: String,
        val desc: String,
        val steps: Array<String>,
        val icon: Int,
    )

    private class GestureRow(val name: String, val desc: String, val icon: Int)

    /* ==================================================================
     * 22 · 静态数据
     * ================================================================== */

    private val PAGES = arrayOf(
        PageMeta("OVERVIEW & PERMISSIONS", "概览与权限", "三步完成授权，全部能力只在本机运行"),
        PageMeta("APPEARANCE & PALETTES", "外观与主题色", "6 套成套动态色板，日夜模式全界面同步"),
        PageMeta("GESTURES & CONTROLS", "手势与控制台", "边缘呼出范围、性能采样频率与控制页磁贴"),
        PageMeta("TASKS & APP DRAWER", "任务与抽屉", "最近任务轮播、Dock 快捷栏与应用启动屏记忆"),
        PageMeta("DISPLAY & RECORDING", "显示与录屏", "双屏独立色温饱和度校准与拼接录屏参数"),
        PageMeta("NOTIFICATIONS & MEDIA", "通知与媒体", "通知隐私显示、留存上限与常显媒体控制器"),
        PageMeta("ABOUT & FACTORY RESET", "关于与重置", "本地隐私说明、诊断摘要与出厂重置"),
    )

    /** 分区 2..4 顶部子分段文案（下标即 C_SUBTAB 的 arg）。 */
    private val CTRL_TABS = arrayOf("手势触发", "控制台与采样", "触控与反馈")
    private val TASK_TABS = arrayOf("最近任务与 Dock", "应用抽屉", "启动屏记忆")
    private val DISPLAY_TABS = arrayOf("双屏显示", "色温与饱和度", "录屏参数")

    private val PERF_GROUPS = arrayOf(
        Group(
            "采样与告警", "PERF SAMPLING", arrayOf(
                Row(
                    "采样频率", "500 ms 更跟手，1000 ms 更省电；采样越密越耗电",
                    SegCtl(Prefs.KEY_PERF_INTERVAL_MS, 500, arrayOf("500 ms", "1000 ms"), intArrayOf(500, 1000), "采样频率"),
                ),
                Row(
                    "高温告警阈值", "芯片温度超过阈值时，检测台顶部显示红色告警",
                    SegCtl(Prefs.KEY_THERMAL_WARN_C, 60, arrayOf("55 °C", "60 °C", "65 °C"), intArrayOf(55, 60, 65), "高温告警阈值"),
                ),
                Row("仅在展开时刷新", "面板收起后停止采样与轮询，保持零后台占用", Toggle(Prefs.KEY_REFRESH_ON_OPEN, true, "仅在展开时刷新")),
            ),
        ),
        Group(
            "内存白名单", "MEMORY WHITELIST", arrayOf(
                Row("白名单应用", "白名单内的应用在「清理内存」时会被跳过，不会被结束", Info { "${Prefs.memWhitelist(context).size} 个" }),
                Row("清空白名单", "移除全部白名单条目，之后清理不再跳过任何应用", Btn("清空", A_WL_CLEAR)),
            ),
        ),
    )

    private val GESTURE_GROUPS = arrayOf(
        Group(
            "手势触发", "GESTURE TRIGGERS", arrayOf(
                Row("顶部下拉呼出", "从下屏顶部边缘向下拖动，呼出性能检测台", Toggle(Prefs.KEY_TOP_PULL, true, "顶部下拉呼出")),
                Row(
                    "底栏按住触发时长", "从底部上滑后停住，默认 180 毫秒打开最近任务",
                    SegCtl(Prefs.KEY_HOLD_MS, 180, arrayOf("180", "260", "320", "400 ms"), intArrayOf(180, 260, 320, 400), "底栏按住触发时长"),
                ),
                Row("横向滑动切页", "在通知中心与全部控制之间左右滑动切换", Toggle(Prefs.KEY_PAGER_SWIPE, true, "横向滑动切页")),
                Row("调试热区边框", "在屏幕边缘绘制手势触发区描边，便于排查误触", Toggle(Prefs.KEY_DEBUG_HOTZONES, false, "调试热区边框")),
            ),
        ),
        Group(
            "触控板与反馈", "TRACKPAD", arrayOf(
                Row("指针速度", "虚拟触控板指针的移动速度倍率", SegCtl(Prefs.KEY_UTIL_SPEED, 1, arrayOf("慢", "标准", "快"), intArrayOf(0, 1, 2), "指针速度")),
                Row("自然滚动", "双指滚动方向跟随手指移动，与传统滚轮相反", Toggle(Prefs.KEY_UTIL_NATURAL, false, "自然滚动")),
                Row("触控反馈", "点击触控板与按键时震动 10 ms，模拟实体按键", Toggle(Prefs.KEY_UTIL_HAPTIC, true, "触控反馈")),
            ),
        ),
    )

    private val TASK_GROUPS = arrayOf(
        Group(
            "启动屏记忆", "LAUNCH TARGET", arrayOf(
                Row("按应用记住启动屏", "打开应用时优先使用上次记住的屏幕", Toggle(Prefs.KEY_REMEMBER_SCREEN, true, "按应用记住启动屏")),
                Row(
                    "默认启动屏", "未记住屏幕的应用第一次打开时使用",
                    SegCtl(Prefs.KEY_DEFAULT_SCREEN, 0, arrayOf("上屏", "下屏", "每次询问"), intArrayOf(0, 1, 2), "默认启动屏"),
                ),
            ),
        ),
        Group(
            "抽屉布局与 Dock", "DRAWER · DOCK", arrayOf(
                Row(
                    "抽屉列数", "每行图标数，6 列时每屏可见 3 行并支持滚动",
                    SegCtl(Prefs.KEY_DRAWER_COLS, 6, arrayOf("4 列", "5 列", "6 列"), intArrayOf(4, 5, 6), "抽屉列数"),
                ),
                Row(
                    "默认排序", "可在抽屉顶栏即时切换",
                    SegCtl(Prefs.KEY_DRAWER_SORT_DEFAULT, 0, arrayOf("最近", "名称", "屏幕"), intArrayOf(0, 1, 2), "默认排序"),
                ),
                Row("显示最近应用 Dock", "在最近任务底部显示最近使用的应用快捷栏", Toggle(Prefs.KEY_DOCK_SHOW, true, "显示最近应用 Dock")),
                Row(
                    "Dock 显示数量", "最多显示的最近使用应用个数",
                    SegCtl(Prefs.KEY_DOCK_COUNT, 7, arrayOf("5 个", "7 个", "9 个"), intArrayOf(5, 7, 9), "Dock 显示数量"),
                ),
            ),
        ),
    )

    private val DISPLAY_GROUPS = arrayOf(
        Group(
            "双屏显示", "DUAL SCREEN", arrayOf(
                Row("双屏亮度联动", "调节下屏亮度时同步调整上屏，保持双屏一致", Toggle(Prefs.KEY_BRIGHTNESS_LINKED, true, "双屏亮度联动")),
                Row("截屏后同步剪贴板", "截屏完成后自动把图片写入系统剪贴板", Toggle(Prefs.KEY_SHOT_COPY_CLIPBOARD, true, "截屏后同步剪贴板")),
            ),
        ),
    )

    private val CAL_ROWS = arrayOf(
        Row("上屏色温", "5000K 偏暖 · 6500K 标准 · 7500K 偏冷", Slider(Prefs.KEY_TEMP_UPPER, 6500, 5000, 7500, 50, "K", "上屏色温", Icons.THERMO, 1)),
        Row("上屏饱和度", "0% 黑白 · 100% 原始色彩", Slider(Prefs.KEY_SAT_UPPER, 100, 0, 100, 1, "%", "上屏饱和度", Icons.DROP, 2)),
        Row("下屏色温", "下屏面板特性不同，建议单独校准", Slider(Prefs.KEY_TEMP_LOWER, 6900, 5000, 7500, 50, "K", "下屏色温", Icons.THERMO, 1)),
        Row("下屏饱和度", "默认 96%，略低于上屏以减少偏色", Slider(Prefs.KEY_SAT_LOWER, 96, 0, 100, 1, "%", "下屏饱和度", Icons.DROP, 2)),
    )

    private val RECORD_GROUPS = arrayOf(
        Group(
            "录屏", "SCREEN RECORDING", arrayOf(
                Row(
                    "默认画面", "双屏拼接：上屏与下屏合成 2560 × 960 画布",
                    SegCtl(Prefs.KEY_RECORD_TARGET, 0, arrayOf("双屏拼接", "上屏", "下屏"), intArrayOf(0, 1, 2), "默认画面"),
                ),
                Row("默认帧率", "60 fps 更顺滑；30 fps 文件更小", SegCtl(Prefs.KEY_RECORD_FPS, 60, arrayOf("60 fps", "30 fps"), intArrayOf(60, 30), "默认帧率")),
                Row("系统内录音频", "捕获游戏与媒体声音（需要系统支持内录）", Toggle(Prefs.KEY_RECORD_INTERNAL, true, "系统内录音频")),
                Row("麦克风", "用于解说；与内录可以同时开启", Toggle(Prefs.KEY_RECORD_MIC, false, "麦克风")),
            ),
        ),
    )

    private val NOTIF_GROUPS = arrayOf(
        Group(
            "通知中心", "NOTIFICATIONS", arrayOf(
                Row("显示通知正文", "关闭后仅显示应用名称与图标，不显示标题正文", Toggle(Prefs.KEY_NOTIF_SHOW_CONTENT, true, "显示通知正文")),
                Row("清除前二次确认", "点击「全部清除」时先弹出确认，避免误清", Toggle(Prefs.KEY_NOTIF_CLEAR_CONFIRM, true, "清除前二次确认")),
                Row(
                    "最大保留条数", "超出数量时自动移除最早的通知",
                    SegCtl(Prefs.KEY_NOTIF_MAX, 50, arrayOf("20 条", "50 条", "100 条"), intArrayOf(20, 50, 100), "最大保留条数"),
                ),
            ),
        ),
        Group(
            "常显媒体卡", "MEDIA SESSION", arrayOf(
                Row("常驻媒体卡", "无媒体会话时显示「暂无播放」占位，不留空白", Toggle(Prefs.KEY_MEDIA_ALWAYS, true, "常驻媒体卡")),
                Row("进度条可拖动", "在进度条上点按或拖动跳转播放进度", Toggle(Prefs.KEY_MEDIA_SEEK, true, "进度条可拖动")),
            ),
        ),
    )

    private val GUIDE = arrayOf(
        GuidePage(
            0, "STEP 01 · ACCESSIBILITY", "手势识别引擎 · 无障碍",
            "开启无障碍服务",
            "用于识别下屏边缘手势与前台应用；不读取键盘输入内容，也不收集任何屏幕文本。",
            arrayOf(
                "打开系统设置 → 无障碍 → 已下载的服务",
                "找到「DuoGlide 下屏手势」并开启服务",
                "保持服务常驻，控制台才能随时从顶部呼出",
            ),
            Icons.HAND,
        ),
        GuidePage(
            1, "STEP 02 · SHIZUKU", "系统桥接 · 免 Root",
            "授予 Shizuku 权限",
            "Shizuku 让 DuoGlide 无需 Root 就能调用系统级接口：性能模式、风扇、刷新率、亮度与音量。",
            arrayOf(
                "启动 Shizuku 应用并完成无线调试配对",
                "回到本页点击「去开启」，在弹窗中选择始终允许",
                "授权仅通过本机 Binder 通信，不联网、不上传",
            ),
            Icons.BOLT,
        ),
        GuidePage(
            2, "STEP 03 · NOTIFICATIONS", "通知与媒体",
            "开启通知使用权",
            "同步通知中心与媒体播放会话；通知只在内存中处理，不写盘、不上传。",
            arrayOf(
                "打开系统设置 → 通知 → 设备与应用程序通知",
                "找到 DuoGlide 并允许访问通知",
                "返回控制台右滑进入通知中心即可查看与清除",
            ),
            Icons.BELL,
        ),
        GuidePage(
            3, "STEP 04 · OVERLAY", "悬浮层 · 覆盖在游戏上方",
            "允许显示在其他应用上层",
            "DuoGlide 以悬浮层形式在下屏绘制性能检测台、最近任务与应用抽屉，没有此权限无法覆盖在游戏上方。",
            arrayOf(
                "打开系统设置 → 应用 → DuoGlide",
                "进入「显示在其他应用上层」并开启",
                "返回本页后状态会自动更新为已授权",
            ),
            Icons.LAYERS,
        ),
        GuidePage(
            -1, "STEP 05 · GESTURE MAP", "四步上手图鉴",
            "四步掌握双屏手势",
            "全部高频操作都围绕下屏边缘设计，配合顶栏药丸与页码导航可以一步直达。",
            arrayOf(),
            Icons.HAND,
        ),
    )

    private val GESTURE_MAP = arrayOf(
        GestureRow("顶部下拉", "呼出性能检测台", Icons.DOWNLOAD),
        GestureRow("左滑", "进入全部控制标签页", Icons.BACK),
        GestureRow("右滑", "进入通知中心", Icons.BACK),
        GestureRow("底部按住", "最近任务 + Dock", Icons.HAND),
    )

    private val MEM_SEG_LABELS = arrayOf("上屏", "下屏")

    private val ABOUT_KEYS = arrayOf("当前版本", "构建类型", "目标设备", "网络权限", "数据存储")
    private val ABOUT_VALUES = arrayOf(
        "v${BuildConfig.VERSION_NAME}",
        if (BuildConfig.DEBUG) "debug · 自绘 Canvas" else "release · 自绘 Canvas",
        "Retroid Pocket Duo · 1280×960",
        "无 INTERNET 权限",
        "本机 SharedPreferences",
    )

    /* ==================================================================
     * 23 · 常量
     * ================================================================== */

    private companion object {
        const val W = 1280f
        const val H = 960f

        /* 左侧栏（settings.html `.sidebar`：padding 20 / 14 / 16，圆角 34） */
        const val RAIL_L = 20f
        const val RAIL_R = 324f
        const val RAIL_T = 20f
        const val RAIL_B = 940f

        /** 侧栏左右内边距：导航项与底部区块的对齐基准。 */
        const val RAIL_PAD = 14f
        const val RAIL_IN_L = RAIL_L + RAIL_PAD
        const val RAIL_IN_R = RAIL_R - RAIL_PAD

        /** 导航列表首项顶边：侧栏内边距 20 + 品牌块 64 + 列 gap 14。 */
        const val NAV_TOP = 118f

        /** 侧栏底部：1px hairline / 本地状态行 / 进入控制台主按钮。 */
        const val FOOT_LINE_Y = 820f
        const val FOOT_NOTE_CY = 843f
        const val FOOT_BTN_T = 862f
        const val FOOT_BTN_B = 924f

        /* 右侧内容栏（settings.html `.content-col`） */
        const val CONTENT_L = 348f
        const val CONTENT_R = 1252f
        const val CONTENT_B = 940f
        const val CONTENT_W = CONTENT_R - CONTENT_L

        /** content-head 高度 68（y 20..88），滚动视口从 y = 104 起。 */
        const val HEAD_T = 20f
        const val HEAD_H = 68f
        const val VIEW_T = 104f

        const val NAV_H = 68f
        const val NAV_GAP = 6f

        const val CARD_HEAD = 60f
        const val CARD_PAD_B = 18f
        const val CARD_GAP = 16f
        const val ROW_H = 96f

        /** 说明文案占两行时的设置行高（正文 20f，行距 24）。 */
        const val ROW_H_2 = 112f
        const val SEG_GAP = 4f

        /** Connected 分段按钮高度。 */
        const val SEG_H = 56f

        /** 色板网格：内容宽 904 - 两侧 24，3 列 gap 14 恰好铺满。 */
        const val PAL_W = 276f
        const val PAL_H = 110f
        const val PAL_GAP = 12f

        const val MEM_ROW_H = 84f
        const val REQ_SHIZUKU = 1002

        /* 动效（Android 16 · M3 Expressive） */
        const val SW_CAPACITY = 16
        const val SEG_CAPACITY = 12

        /** 3 段色彩模式胶囊在分段池里的固定 key（不是偏好键）。 */
        const val KEY_THEME_SEG = "__theme_mode"

        /** 弹层入场起始缩放（0.945 → 1.0）。 */
        const val SHEET_POP_MIN = 0.945f

        /** 色板选中弹性环起始缩放（0.95 → 1.0）。 */
        const val PALETTE_POP_MIN = 0.95f

        /** 切页 Shared Axis Y 的微位移距离。 */
        const val SHARED_AXIS_DISTANCE = 22f

        /** Snackbar 停留时长（ms）。 */
        const val TOAST_HOLD_MS = 1800L

        /* 5 步引导弹层几何（1020 × 680，居中） */
        const val GUIDE_L = 130f
        const val GUIDE_R = 1150f
        const val GUIDE_T = 140f
        const val GUIDE_B = 820f

        /** 引导右侧主体（步骤淡入图层）的下边界。 */
        const val GUIDE_BODY_B = 700f

        /** 日夜分段按钮的显示顺序（settings.html：浅色日间 / 夜间深色 / 跟随系统）。 */
        val THEME_MODE_LABELS = arrayOf("浅色日间", "夜间深色", "跟随系统")

        /** 分段序号 → Prefs 主题模式（0 跟随系统 / 1 浅色 / 2 深色）。 */
        val THEME_MODE_VALUES = intArrayOf(1, 2, 0)

        /* 命中码 */
        const val C_FINISH = 1
        const val C_NAV = 2
        const val C_THEME_TOGGLE = 3
        const val C_THEME_MODE = 4
        const val C_PALETTE = 5
        const val C_GUIDE_OPEN = 6
        const val C_GUIDE_CLOSE = 7
        const val C_GUIDE_PREV = 8
        const val C_GUIDE_NEXT = 9
        const val C_GUIDE_GRANT = 10
        const val C_GUIDE_DOT = 11
        const val C_CONFIRM_OK = 12
        const val C_CONFIRM_CANCEL = 13
        const val C_PERM = 14
        const val C_TOGGLE = 15
        const val C_SEG = 16
        const val C_APP_SCREEN = 17
        const val C_ACTION = 18
        const val C_UTIL_BTN = 19

        /** 分区 2..4 顶部子分段标签（手势 / 抽屉 / 显示）。 */
        const val C_SUBTAB = 20

        /* 动作码 */
        const val A_MEM_RESET = 1
        const val A_WL_CLEAR = 2
        const val A_CAL_RESET = 3
        const val A_CAL_SAVE = 4
        const val A_RESET_ALL = 5
        const val A_RESET_ALL_CONFIRMED = 7
        const val A_DIAG = 6

        /* 按钮样式 */
        const val BTN_PRIMARY = 0
        const val BTN_TONAL = 1
        const val BTN_TEXT = 2
        const val BTN_ERROR = 3
        const val BTN_HERO_WHITE = 4
        const val BTN_HERO_GLASS = 5

        val NAV_ICONS = intArrayOf(
            Icons.SHIELD, Icons.PALETTE, Icons.SLIDERS, Icons.GRID, Icons.SUN, Icons.BELL, Icons.INFO,
        )
        val NAV_LABELS = arrayOf(
            "概览与权限", "外观与主题色", "手势与控制台", "任务与抽屉", "显示与录屏", "通知与媒体", "关于与重置",
        )

        /**
         * 概览分区 2×2 权限卡的展示顺序（对应 permOk 索引）：
         * 悬浮窗(3) / 无障碍(0) / Shizuku(1) / 通知使用权(2)。
         */
        val PERM_CARD_ORDER = intArrayOf(3, 0, 1, 2)
        val PERM_CARD_NAMES = arrayOf("悬浮窗权限", "无障碍服务", "Shizuku 授权", "通知使用权")
        val PERM_CARD_DESCS = arrayOf(
            "在游戏上方绘制下屏控制台与抽屉",
            "识别顶部下拉与底部按住双屏手势",
            "免 Root 调节性能模式、风扇与真实 FPS",
            "同步控制台通知中心与媒体播放会话",
        )
        val PERM_CARD_ICONS = intArrayOf(Icons.LAYERS, Icons.FOCUS, Icons.BOLT, Icons.BELL)

        /** 0 无障碍 / 1 Shizuku / 2 通知使用权 / 3 悬浮窗 */
        val PERM_NAMES = arrayOf("无障碍服务", "Shizuku 授权", "通知使用权", "悬浮窗权限")
        val PERM_DESCS = arrayOf(
            "识别下屏边缘手势与前台应用",
            "免 Root 调节性能、风扇与真实 FPS",
            "同步通知中心与媒体播放会话",
            "把控制台覆盖在游戏上方",
        )
        val PERM_ICONS = intArrayOf(Icons.HAND, Icons.BOLT, Icons.BELL, Icons.LAYERS)
    }
}
