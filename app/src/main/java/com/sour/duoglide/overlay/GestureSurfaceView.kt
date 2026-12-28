package com.sour.duoglide.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Path
import android.view.MotionEvent
import android.view.View
import com.sour.duoglide.core.anim.MotionMath
import com.sour.duoglide.core.layout.ControlPageLayout
import com.sour.duoglide.core.layout.DrawerLayout
import com.sour.duoglide.core.layout.NotifsLayout
import com.sour.duoglide.core.layout.PagerRules
import com.sour.duoglide.core.layout.PerfBenchLayout
import com.sour.duoglide.core.layout.SheetLayouts
import com.sour.duoglide.core.layout.TopbarLayout
import com.sour.duoglide.core.layout.UtilityLayout
import com.sour.duoglide.core.media.MediaStore
import com.sour.duoglide.core.perf.PerfSnapshot
import com.sour.duoglide.core.system.SystemState

/**
 * 手势窗口自绘视图（顶/底两个 overlay 窗口合一：触摸与绘制同一个 View）。
 *
 * - 顶视图：关闭时绘制顶部细胶囊手势条；激活时窗口扩为全屏，绘制 M3 Expressive 面板
 *   （公共顶栏 + 性能检测台 / 全部控制 / 通知中心 / 实用工具四页 + 7 大模态弹层），整页从顶部滑入。
 * - 底视图：底部手势条；上滑 / 按住充能后展示最近任务面板与应用抽屉（从底部滑入）。
 * - 唯一主题来源是共享的 [M3Theme]（6 套动态色板 × 日夜）：所有页面底色、手势条、充能条、
 *   Snackbar 一律取 `m3.tokens`，深色模式下绝不闪白。
 * - onDraw 零分配：Painter 全部在构造时创建，`M3Theme` 内部复用画笔与路径。
 */
class GestureSurfaceView(
    context: Context,
    private val density: Float,
    val isTop: Boolean,
) : View(context) {

    /** 设计坐标（1280×960）→ 设备 px 的比例；320dpi 时为 1。 */
    val u: Float = density / 2f

    /* ---------- 控制器写入的呈现值 ---------- */
    var topProgress: Float = 0f
    var bottomEnergy: Float = 0f
    var holdCharge: Float = 0f
    var holding: Boolean = false
    var recentsProgress: Float = 0f
    var recentsDragY: Float = 0f
    var drawerProgress: Float = 0f
    var drawerActive: Boolean = false
    var debugHotzones: Boolean = false

    var systemState: SystemState? = null
    var panelUi: PanelUiState? = null
    var mediaStore: MediaStore? = null
    var recentsUi: RecentsUiState? = null
    var drawerUi: DrawerUiState? = null

    /** 实时性能快照（`PerformanceMonitor` 回调写入；默认值用于首帧安全绘制）。 */
    var perfSnapshot: PerfSnapshot = PerfSnapshot()

    var touchHandler: ((MotionEvent) -> Boolean)? = null

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean = touchHandler?.invoke(event) ?: false

    /** 共享 M3 Expressive 绘制引擎：页面 Painter 与手势条共用同一份 tokens。 */
    val m3 = M3Theme()

    /* ---------- 顶视图 Painter（全部注入同一个 m3） ---------- */
    private val topbarPainter: TopbarPainter? = if (isTop) TopbarPainter(m3) else null
    private val perfPainter: PerfBenchPainter? = if (isTop) PerfBenchPainter(m3) else null
    private val controlPainter: ControlPagePainter? = if (isTop) ControlPagePainter(m3) else null
    private val notifsPainter: NotifsPainter? = if (isTop) NotifsPainter(m3) else null
    private val sheetsPainter: SheetsPainter? = if (isTop) SheetsPainter(m3) else null

    /** 实用工具页自持主题（构造时不接收 m3），因此通过 [syncTheme] 显式同步。 */
    private val utilityPainter: UtilityPainter? = if (isTop) UtilityPainter() else null

    /* ---------- 底视图 Painter ---------- */
    private val recentsPainter: RecentsPainter? = if (isTop) null else RecentsPainter()
    private val drawerPainter: DrawerPainter? = if (isTop) null else DrawerPainter()

    /* ---------- 顶面板展开时的动态圆角裁切（复用，onDraw 零分配） ---------- */
    private val panelClip = Path()
    private val panelClipRadii = FloatArray(8)

    init {
        setBackgroundColor(android.graphics.Color.TRANSPARENT)
        isClickable = false
        isFocusable = false
        m3.syncFromContext(context)
        utilityPainter?.syncTheme(m3.paletteId, m3.isDark)
        recentsPainter?.syncTheme(m3.paletteId, m3.isDark)
        drawerPainter?.syncTheme(m3.paletteId, m3.isDark)
    }

    fun designWidth(): Float = if (u > 0f) width / u else 0f
    fun designHeight(): Float = if (u > 0f) height / u else 0f

    /**
     * 与系统日夜模式 / 设置页色板变更同步。
     *
     * 共享构造的顶视图 Painter 直接读同一个 [m3]，无需额外同步；只有自持主题的
     * 实用工具 / 最近任务 / 应用抽屉 Painter 需要显式推送。
     *
     * @return 主题是否真的发生了变化（调用方据此决定是否刷新。
     */
    fun syncTheme(context: Context): Boolean {
        val changed = m3.syncFromContext(context)
        utilityPainter?.syncTheme(m3.paletteId, m3.isDark)
        recentsPainter?.syncTheme(m3.paletteId, m3.isDark)
        drawerPainter?.syncTheme(m3.paletteId, m3.isDark)
        if (changed) invalidate()
        return changed
    }

    /* ======================= 布局访问器（供 GestureController 命中测试） ======================= */

    fun topbarLayout(): TopbarLayout? {
        val tp = topbarPainter ?: return null
        val st = systemState ?: return null
        tp.ensure(designWidth(), st)
        return tp.layout
    }

    fun ensurePerfLayout(): PerfBenchLayout? {
        val p = perfPainter ?: return null
        p.ensureLayout(designWidth(), designHeight())
        return p.layout
    }

    fun ensureControlLayout(): ControlPageLayout? {
        val p = controlPainter ?: return null
        p.ensureLayout(designWidth(), designHeight())
        return p.layout
    }

    fun ensureNotifsLayout(ui: PanelUiState): NotifsLayout? {
        val p = notifsPainter ?: return null
        p.ensureLayout(designWidth(), designHeight(), ui)
        return p.layout
    }

    fun ensureUtilityLayout(tab: Int): UtilityLayout? {
        val p = utilityPainter ?: return null
        p.ensureLayout(designWidth(), designHeight(), tab)
        return p.layout
    }

    fun ensureSheetLayout(sheetType: Int, itemCount: Int): SheetLayouts? {
        val p = sheetsPainter ?: return null
        p.ensureLayout(sheetType, designWidth(), designHeight(), itemCount)
        return p.layout
    }

    fun ensureDrawerLayout(ui: DrawerUiState): DrawerLayout? {
        val p = drawerPainter ?: return null
        p.ensureLayout(designWidth(), designHeight(), ui)
        return p.layout
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
    }

    override fun onDraw(canvas: Canvas) {
        val w = designWidth()
        val h = designHeight()
        if (w <= 0f || h <= 0f) return
        canvas.save()
        canvas.scale(u, u)
        if (isTop) drawTop(canvas, w, h) else drawBottom(canvas, w, h)
        canvas.restore()
    }

    /* ======================= 顶视图 ======================= */

    private fun drawTop(c: Canvas, w: Float, h: Float) {
        val ui = panelUi
        val state = systemState
        if (topProgress <= 0.001f) {
            if (debugHotzones) drawDebugBand(c, w, 0f, STR_TOP_ZONE)
            drawHandle(c, w / 2f, if (h <= 60f) h / 2f else 24f)
            if (ui != null && ui.toastAlpha > 0.001f) drawToast(c, w, h, ui)
            return
        }
        val p = topProgress.coerceIn(0f, 1f)
        val ty = (p - 1f) * h
        c.save()
        if (p < 0.995f) {
            // 展开 / 收起过程：底部两角随进度轻微收圆，内容做 0.985 → 1 的极轻景深缩放。
            // 先在裁切区内铺一层 surface，缩放后四边也绝不透出下屏桌面。
            val radius = 36f * (1f - p)
            panelClipRadii[0] = 0f
            panelClipRadii[1] = 0f
            panelClipRadii[2] = 0f
            panelClipRadii[3] = 0f
            panelClipRadii[4] = radius
            panelClipRadii[5] = radius
            panelClipRadii[6] = radius
            panelClipRadii[7] = radius
            panelClip.reset()
            panelClip.addRoundRect(0f, ty, w, ty + h, panelClipRadii, Path.Direction.CW)
            c.clipPath(panelClip)
            m3.drawStageBackground(c, w, h)
            c.translate(0f, ty)
            val depth = 0.985f + 0.015f * p
            c.translate(w * 0.5f, h * 0.5f)
            c.scale(depth, depth)
            c.translate(-w * 0.5f, -h * 0.5f)
        } else {
            // 到位：不建 Path、不缩放、不建图层，直接一条矩形裁切后直画。
            c.clipRect(0f, ty.coerceAtLeast(0f), w, ty + h)
            c.translate(0f, ty)
        }
        if (ui != null && state != null) {
            drawPageWithTransition(c, w, h, ui, state)
            // 实用工具页拥有自己的完整顶栏（主题色 / 日夜 / 返回控制台），不再叠公共顶栏。
            if (ui.page != PagerRules.PAGE_UTILITY) {
                val tp = topbarPainter
                if (tp != null) {
                    tp.ensure(w, state)
                    tp.draw(c, ui, state, perfSnapshot)
                }
            }
            drawSheets(c, w, h, ui, state)
        }
        c.restore()
        if (ui != null && ui.toastAlpha > 0.001f) drawToast(c, w, h, ui)
    }

    /** 7 大模态弹层：底层面板与顶栏先画完，弹层最后覆盖（模态、绝不穿透）。 */
    private fun drawSheets(c: Canvas, w: Float, h: Float, ui: PanelUiState, state: SystemState) {
        val sp = sheetsPainter ?: return
        if (ui.activeSheet == SheetLayouts.SHEET_NONE || ui.sheetAnim <= 0.001f) return
        sp.ensureLayout(ui.activeSheet, w, h, sheetItemCount(ui, state))
        sp.draw(c, w, h, ui, state, perfSnapshot)
    }

    /** 弹层列表行数（只影响 MEM / WIFI / BT 的滚动上限）。 */
    private fun sheetItemCount(ui: PanelUiState, state: SystemState): Int = when (ui.activeSheet) {
        SheetLayouts.SHEET_MEM -> ui.memApps.size
        SheetLayouts.SHEET_WIFI -> state.wifiNetworks.size
        SheetLayouts.SHEET_BT -> state.btDevices.size
        else -> 0
    }

    private fun drawPageWithTransition(c: Canvas, w: Float, h: Float, ui: PanelUiState, state: SystemState) {
        if (ui.pageAnimating && ui.pageFrom != ui.page) {
            drawPageSharedAxisX(c, w, h, ui, state)
            return
        }
        val dragging = kotlin.math.abs(ui.pageDragPx) > 0.01f
        if (dragging) {
            c.save()
            c.translate(ui.pageDragPx, 0f)
            drawPage(c, w, h, ui, state, ui.page)
            c.restore()
        } else {
            drawPage(c, w, h, ui, state, ui.page)
        }
    }

    /**
     * M3 Shared Axis X 切页：干脆、轻盈、绝不叠影脏糊。
     *
     * - 先铺满 `tokens.surface`：两页都处于半透明窗口时也绝不透出下屏桌面（浅色不闪白）；
     * - 旧页：`1 → smoothstep(0, .45, p)` 淡出并沿 `-dir` 轻微让位，**过半（p > 45%）直接跳过**
     *   —— 省掉一次完整整页重绘；
     * - 新页：`smoothstep(.25, 1, p)` 淡入 + [MotionMath.sharedAxisOffset] 28px 柔和滑入；
     *   到 1 时退化为普通 `save/translate`（不再建 alpha 图层）。
     */
    private fun drawPageSharedAxisX(c: Canvas, w: Float, h: Float, ui: PanelUiState, state: SystemState) {
        val p = ui.pageAnim.coerceIn(0f, 1f)
        val dir = pageDirection(ui.pageFrom, ui.page).toInt()
        m3.drawStageBackground(c, w, h)

        // 旧页：仅在退场窗口内绘制
        val outA = 1f - MotionMath.smoothstep(0f, OUT_END, p)
        if (outA > 0.004f) {
            val a = (outA * 255f).toInt().coerceIn(0, 255)
            val save = if (a >= 255) c.save() else c.saveLayerAlpha(0f, 0f, w, h, a)
            c.translate(-dir * 24f * p, 0f)
            drawPage(c, w, h, ui, state, ui.pageFrom)
            c.restoreToCount(save)
        }

        // 新页：25% 之后淡入 + Shared Axis 位移
        val inA = MotionMath.smoothstep(0.25f, 1f, p)
        if (inA > 0.004f) {
            val off = MotionMath.sharedAxisOffset(p, MotionMath.SHARED_AXIS_DISTANCE, dir)
            val a = (inA * 255f).toInt().coerceIn(0, 255)
            val save = if (a >= 255) c.save() else c.saveLayerAlpha(0f, 0f, w, h, a)
            c.translate(off, 0f)
            drawPage(c, w, h, ui, state, ui.page)
            c.restoreToCount(save)
        }
    }

    /** 与顶栏顺序（0 性能 → 1 控制 → 2 通知 → 3 实用工具）一致：向右翻页返回 +1（新页从右滑入，旧页向左退场）。 */
    private fun pageDirection(from: Int, to: Int): Float = if (to >= from) 1f else -1f

    /**
     * 单页绘制：每个页面 Painter 自己铺满 `tokens.surface`，公共顶栏以透明叠加其上
     * （所以这里不需要任何底衬 —— 也就不会出现浅色闪白）。
     */
    private fun drawPage(c: Canvas, w: Float, h: Float, ui: PanelUiState, state: SystemState, page: Int) {
        when (page) {
            PagerRules.PAGE_CONTROL -> {
                val cp = controlPainter ?: return
                val ms = mediaStore ?: return
                cp.ensureLayout(w, h)
                cp.draw(c, w, h, ui, state, ms)
            }
            PagerRules.PAGE_NOTIFS -> {
                val np = notifsPainter ?: return
                np.ensureLayout(w, h, ui)
                np.syncSwitches(state.dndOn, state.muted)
                np.draw(c, w, h, ui)
            }
            PagerRules.PAGE_UTILITY -> {
                val up = utilityPainter ?: return
                // UtilityPainter 内部已自带 Shared Axis X 切页与背景铺底，此处不再叠第二层位移与 alpha 图层。
                up.ensureLayout(w, h, ui.utilTab)
                up.draw(c, w, h, ui, state)
            }
            else -> {
                val pp = perfPainter ?: return
                pp.ensureLayout(w, h)
                pp.draw(c, w, h, ui, state, perfSnapshot)
            }
        }
    }

    /* ======================= 底视图 ======================= */

    private fun drawBottom(c: Canvas, w: Float, h: Float) {
        val active = bottomEnergy > 0.001f || holdCharge > 0.001f || holding ||
            recentsProgress > 0.001f || drawerProgress > 0.001f || drawerActive
        if (debugHotzones) {
            if (active || h > 60f) drawDebugBand(c, w, h, STR_BOTTOM_ZONE) else drawDebugBand(c, w, 0f, STR_BOTTOM_ZONE)
        }
        if (!active) {
            drawHandle(c, w / 2f, if (h <= 60f) h / 2f else h - 24f)
            panelUi?.let { if (it.toastAlpha > 0.001f) drawToast(c, w, h, it) }
            return
        }

        if (recentsProgress > 0.001f || drawerActive) {
            drawRecents(c, w, h)
        } else {
            drawBottomPill(c, w, h)
        }
        panelUi?.let { if (it.toastAlpha > 0.001f) drawToast(c, w, h, it) }
    }

    /** 上滑 / 按住充能胶囊：M3 tonal 卡片 + 主色充能条（深色模式下不再是黑金）。 */
    private fun drawBottomPill(c: Canvas, w: Float, h: Float) {
        val tk = m3.tokens
        val pillW = 500f
        val pillH = 104f
        val px = (w - pillW) / 2f
        val py = h - 48f - 26f - pillH
        m3.drawTonalCard(
            c, px, py, px + pillW, py + pillH, 28f,
            if (holding) tk.surfaceContainerHigh else tk.surfaceContainer,
            tk.hairline, highlight = true, elevated = true,
        )
        // 左侧状态点：按住充能时为主色，静止时为 onSurfaceVariant
        val dot = if (holding || holdCharge > 0.001f) tk.primary else m3.withAlpha(tk.onSurfaceVariant, 170)
        m3.drawPill(c, px + 26f, py + 28f, px + 38f, py + 40f, dot)
        m3.drawText(
            c, if (holding) "按住充能 · 最近任务" else "上滑 · 最近任务",
            px + 50f, py + 45f, 26f, tk.onSurface, m3.tfSemiBold,
        )
        // 充能轨道 12px
        val trackL = px + 26f
        val trackT = py + 62f
        val trackW = pillW - 52f
        val trackH = 12f
        m3.drawPill(c, trackL, trackT, trackL + trackW, trackT + trackH, m3.withAlpha(tk.onSurface, 26))
        val ratio = (if (holding) holdCharge else bottomEnergy).coerceIn(0f, 1f)
        if (ratio > 0.001f) {
            m3.drawPill(
                c, trackL, trackT, trackL + trackW * ratio, trackT + trackH,
                tk.primary,
            )
        }
    }

    private fun drawRecents(c: Canvas, w: Float, h: Float) {
        val p = recentsProgress.coerceIn(0f, 1f)
        // 滑入过程中上层区域留一层 scrim，避免直接透出下屏桌面
        m3.drawRoundRectRadii(
            c, 0f, 0f, w, h, 0f, 0f, 0f, 0f,
            m3.withAlpha(m3.tokens.scrim, (p * 130f).toInt().coerceIn(0, 255)),
        )
        val rp = recentsPainter
        val rui = recentsUi
        if (rp != null && rui != null) {
            val ty = (1f - p) * h + recentsDragY
            c.save()
            c.clipRect(0f, ty, w, ty + h)
            c.translate(0f, ty)
            rp.draw(c, w, h, rui, p, recentsDragY)
            c.restore()
        }
        val dp = drawerProgress.coerceIn(0f, 1f)
        val dui = drawerUi
        if ((drawerActive || dp > 0.001f) && drawerPainter != null && dui != null) {
            val dy = (1f - dp) * h
            c.save()
            c.clipRect(0f, dy, w, dy + h)
            c.translate(0f, dy)
            drawerPainter.draw(c, w, h, dui, dp)
            c.restore()
        }
    }

    /* ======================= 通用绘制 ======================= */

    /**
     * 手势条：静止态是细药丸（`onSurface` 120 alpha + 细外描边），充能时变宽并转成主色。
     */
    private fun drawHandle(c: Canvas, cx: Float, cy: Float) {
        val tk = m3.tokens
        val charge = (if (isTop) 0f else holdCharge).coerceIn(0f, 1f)
        val hw = 112f + 240f * charge
        val hh = 10f + 4f * charge
        val l = cx - hw / 2f
        val t = cy - hh / 2f
        val fill = if (charge > 0.001f) {
            m3.lerpColor(m3.withAlpha(tk.onSurface, 120), tk.primary, charge)
        } else {
            m3.withAlpha(tk.onSurface, 120)
        }
        m3.drawPill(c, l, t, l + hw, t + hh, fill, m3.withAlpha(tk.onSurface, 80), 1.5f)
    }

    private fun drawDebugBand(c: Canvas, w: Float, top: Float, label: String) {
        val tk = m3.tokens
        m3.drawRoundRectRadii(c, 0f, top, w, top + 48f, 0f, 0f, 0f, 0f, m3.withAlpha(tk.primary, 60))
        m3.drawRoundRectRadii(c, 0f, top + 46f, w, top + 48f, 0f, 0f, 0f, 0f, m3.withAlpha(tk.primary, 150))
        m3.drawText(c, label, 20f, top + 31f, 20f, tk.onSurface, m3.tfMono)
    }

    /** M3 底部居中悬浮 Snackbar：高对比反色胶囊。 */
    private fun drawToast(c: Canvas, w: Float, h: Float, ui: PanelUiState) {
        val a = ui.toastAlpha.coerceIn(0f, 1f)
        if (a <= 0.001f || ui.toastText.isEmpty()) return
        val tk = m3.tokens
        val size = 25f
        val tw = m3.measureText(ui.toastText, size, m3.tfBold)
        val padL = 32f
        val padR = 32f
        val maxW = w - 120f
        val boxW = (tw + padL + padR).coerceAtMost(maxW)
        val boxH = 64f
        val x = (w - boxW) / 2f
        val y = h - 46f - boxH + 16f * (1f - a)
        val bg = m3.withAlpha(tk.onSurface, (a * 240f).toInt().coerceIn(0, 255))
        val fg = m3.withAlpha(tk.surface, (a * 255f).toInt().coerceIn(0, 255))
        m3.drawPill(c, x, y, x + boxW, y + boxH, bg)
        if (tw + padL + padR <= maxW) {
            m3.drawText(c, ui.toastText, x + padL, y + boxH / 2f + 9f, size, fg, m3.tfBold, alpha = a)
        } else {
            c.save()
            c.clipRect(x + padL, y, x + boxW - padR, y + boxH)
            m3.drawText(c, ui.toastText, x + padL, y + boxH / 2f + 9f, size, fg, m3.tfBold, alpha = a)
            c.restore()
        }
    }

    private companion object {
        const val STR_TOP_ZONE = "顶部热区 24dp"
        const val STR_BOTTOM_ZONE = "底部热区 24dp"

        /** 旧页退场窗口：前 45% 淡出完毕（其后跳过整页绘制）。 */
        const val OUT_END = 0.45f
    }
}
