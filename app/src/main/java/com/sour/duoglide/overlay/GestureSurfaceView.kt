package com.sour.duoglide.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import com.sour.duoglide.core.layout.ConsoleLayout
import com.sour.duoglide.core.layout.DrawerLayout
import com.sour.duoglide.core.layout.NotifsLayout
import com.sour.duoglide.core.layout.PanelMetrics
import com.sour.duoglide.core.layout.RecordSheetLayout
import com.sour.duoglide.core.layout.UtilityLayout
import com.sour.duoglide.core.media.MediaStore
import com.sour.duoglide.core.system.SystemState

/**
 * 手势窗口自绘视图（顶/底两个 overlay 窗口合一：触摸与绘制同一个 View）。
 *
 * - isTop：关闭时绘制顶部手势条（48 设计像素高）；激活时窗口扩为全屏，绘制全屏控制台
 *   （公共顶栏 + 通知 / 控制台 / 全部控制三页，整页从顶部滑入）+ 录屏设置弹层。
 * - isBottom：底部手势条；上滑 / 按住充能后展示最近任务面板与应用抽屉（从底部滑入）。
 * - onDraw 零分配：仅在构造与布局变化时创建对象；静态画笔与图案由 [BTheme] 统一持有。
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

    var touchHandler: ((MotionEvent) -> Boolean)? = null

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean = touchHandler?.invoke(event) ?: false

    /** 顶视图专用：控制台布局与各页面 Painter。 */
    val panelLayout = PanelMetrics.Layout()
    private val topbarPainter: TopbarPainter? = if (isTop) TopbarPainter() else null
    private val panelPainter: ControlPanelPainter? = if (isTop) ControlPanelPainter() else null
    private val consolePainter: ConsolePainter? = if (isTop) ConsolePainter() else null
    private val notifsPainter: NotifsPainter? = if (isTop) NotifsPainter() else null
    private val recordPainter: RecordSheetPainter? = if (isTop) RecordSheetPainter() else null
    private val utilityPainter: UtilityPainter? = if (isTop) UtilityPainter() else null

    private val recentsPainter: RecentsPainter? = if (isTop) null else RecentsPainter()
    private val drawerPainter: DrawerPainter? = if (isTop) null else DrawerPainter()

    init {
        setBackgroundColor(android.graphics.Color.TRANSPARENT)
        isClickable = false
        isFocusable = false
    }

    fun designWidth(): Float = if (u > 0f) width / u else 0f
    fun designHeight(): Float = if (u > 0f) height / u else 0f

    fun layoutPanel() {
        panelLayout.layout(designWidth(), designHeight())
    }

    fun topbarLayout(): com.sour.duoglide.core.layout.TopbarLayout? {
        val tp = topbarPainter ?: return null
        val st = systemState ?: return null
        tp.ensure(designWidth(), st)
        return tp.layout
    }

    fun ensureConsoleLayout(tab: Int): ConsoleLayout? {
        val p = consolePainter ?: return null
        p.ensureLayout(designWidth(), designHeight(), tab)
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

    fun ensureRecordSheetLayout(): RecordSheetLayout? {
        val p = recordPainter ?: return null
        p.ensureLayout(designWidth(), designHeight())
        return p.layout
    }

    fun ensureDrawerLayout(ui: DrawerUiState): DrawerLayout? {
        val p = drawerPainter ?: return null
        p.ensureLayout(designWidth(), designHeight(), ui)
        return p.layout
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (isTop) layoutPanel()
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
        if (debugHotzones) drawDebugBand(c, w, 0f, STR_TOP_ZONE)
        val ui = panelUi
        val state = systemState
        if (topProgress <= 0.001f) {
            drawHandle(c, w / 2f, if (h <= 60f) h / 2f else 24f)
            return
        }
        val p = topProgress.coerceIn(0f, 1f)

        // 录屏设置弹层：模态覆盖（底层面板 + 顶栏仍绘制，被遮罩压暗）
        if (ui != null && state != null && ui.recordSheetOpen && p > 0.5f) {
            val ty = (p - 1f) * h
            c.save()
            c.clipRect(0f, ty.coerceAtLeast(0f), w, ty + h)
            c.translate(0f, ty)
            drawPageWithTransition(c, w, h, ui, state)
            val tp = topbarPainter
            if (tp != null) {
                tp.ensure(w, state)
                tp.draw(c, ui, state)
            }
            c.restore()
            val rp = recordPainter
            if (rp != null) {
                rp.ensureLayout(w, h)
                rp.draw(c, ui, state, w, h)
            }
            if (ui.toastAlpha > 0.001f) drawToast(c, w, h, ui)
            return
        }

        val ty = (p - 1f) * h
        c.save()
        c.clipRect(0f, ty.coerceAtLeast(0f), w, ty + h)
        c.translate(0f, ty)
        if (ui != null && state != null) {
            drawPageWithTransition(c, w, h, ui, state)
            val tp = topbarPainter
            if (tp != null) {
                tp.ensure(w, state)
                tp.draw(c, ui, state)
            }
        }
        c.restore()

        if (ui != null && ui.toastAlpha > 0.001f) drawToast(c, w, h, ui)
    }

    private fun drawPageWithTransition(c: Canvas, w: Float, h: Float, ui: PanelUiState, state: SystemState) {
        if (ui.pageAnimating && ui.pageFrom != ui.page) {
            drawPage(c, w, h, ui, state, ui.pageFrom)
            val a = (ui.pageAnim * 255f).toInt().coerceIn(0, 255)
            if (a > 0) {
                val save = c.saveLayerAlpha(0f, 0f, w, h, a)
                c.translate(32f * (1f - ui.pageAnim) * pageDirection(ui.pageFrom, ui.page), 0f)
                drawPage(c, w, h, ui, state, ui.page)
                c.restoreToCount(save)
            }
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

    private fun pageDirection(from: Int, to: Int): Float = when {
        from == 0 && to == 1 -> -1f
        from == 1 && to == 0 -> 1f
        from == 0 && to == 2 -> 1f
        from == 2 && to == 0 -> -1f
        from == 0 && to == 3 -> -1f
        from == 3 && to == 0 -> 1f
        from == 1 && to == 3 -> -1f
        from == 3 && to == 1 -> 1f
        from == 2 && to == 3 -> -1f
        from == 3 && to == 2 -> 1f
        else -> 1f
    }

    private fun drawPage(c: Canvas, w: Float, h: Float, ui: PanelUiState, state: SystemState, page: Int) {
        when (page) {
            1 -> {
                val cp = consolePainter ?: return
                if (ui.tabAnimating && ui.tabAnim < 1f) {
                    // 先不透明地绘制旧标签页，再淡入新标签页：
                    // 顶窗口为透明 overlay，若只画半透明新页会透出下屏桌面，切换时闪烁。
                    if (ui.tabFrom != ui.tab) {
                        cp.ensureLayout(w, h, ui.tabFrom)
                        cp.draw(c, ui, state)
                    } else {
                        BTheme.drawLightSurface(c, 0f, 0f, w, h)
                    }
                    val a = (ui.tabAnim * 255f).toInt().coerceIn(0, 255)
                    if (a > 0) {
                        cp.ensureLayout(w, h, ui.tab)
                        val save = c.saveLayerAlpha(0f, 0f, w, h, a)
                        c.translate(ui.tabDir * 30f * (1f - ui.tabAnim), 0f)
                        cp.draw(c, ui, state)
                        c.restoreToCount(save)
                    }
                } else {
                    cp.ensureLayout(w, h, ui.tab)
                    cp.draw(c, ui, state)
                }
            }
            2 -> {
                val np = notifsPainter ?: return
                np.ensureLayout(w, h, ui)
                np.draw(c, ui, state)
            }
            3 -> {
                val up = utilityPainter ?: return
                if (ui.utilTabAnimating && ui.utilTabAnim < 1f) {
                    // 与全部控制标签同样的不透明底图策略：先画旧标签页，再淡入新页
                    if (ui.utilTabFrom != ui.utilTab) {
                        up.ensureLayout(w, h, ui.utilTabFrom)
                        up.draw(c, ui)
                    } else {
                        BTheme.drawLightSurface(c, 0f, 0f, w, h)
                    }
                    val a = (ui.utilTabAnim * 255f).toInt().coerceIn(0, 255)
                    if (a > 0) {
                        up.ensureLayout(w, h, ui.utilTab)
                        val save = c.saveLayerAlpha(0f, 0f, w, h, a)
                        c.translate(ui.utilTabDir * 30f * (1f - ui.utilTabAnim), 0f)
                        up.draw(c, ui)
                        c.restoreToCount(save)
                    }
                } else {
                    up.ensureLayout(w, h, ui.utilTab)
                    up.draw(c, ui)
                }
            }
            else -> {
                val pp = panelPainter ?: return
                panelLayout.layout(w, h)
                pp.draw(c, panelLayout, ui, state, mediaStore)
            }
        }
    }

    /* ======================= 底视图 ======================= */

    private fun drawBottom(c: Canvas, w: Float, h: Float) {
        val active = bottomEnergy > 0.001f || holdCharge > 0.001f || holding ||
            recentsProgress > 0.001f || drawerProgress > 0.001f || drawerActive
        if (debugHotzones) {
            if (active || h > 60f) drawDebugBand(c, h, STR_BOTTOM_ZONE) else drawDebugBand(c, 0f, STR_BOTTOM_ZONE)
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

    private fun drawBottomPill(c: Canvas, w: Float, h: Float) {
        val pillW = 500f
        val pillH = 104f
        val px = (w - pillW) / 2f
        val py = h - 48f - 26f - pillH
        BTheme.drawDarkCard(c, px, py, px + pillW, py + pillH, 16f, glow = false)
        // 橙色 LED
        BTheme.fillRect(c, px + 26f, py + 28f, px + 34f, py + 36f, BTheme.ACCENT, 4f)
        BTheme.drawText(c, if (holding) "按住充能 · 最近任务" else "上滑 · 最近任务", px + 46f, py + 45f, 26f, BTheme.IVORY, BTheme.tfSansBold)

        val trackL = px + 26f
        val trackT = py + 60f
        val trackW = pillW - 128f
        val trackH = 12f
        BTheme.fillRect(c, trackL, trackT, trackL + trackW, trackT + trackH, 0xFF131311.toInt(), 4f, 0.9f)
        BTheme.strokeRect(c, trackL, trackT, trackL + trackW, trackT + trackH, 0xFF3A3933.toInt(), 4f, 1.5f)
        val ratio = (if (holding) 1f else bottomEnergy).coerceIn(0f, 1f)
        if (ratio > 0.001f) {
            BTheme.fillRect(c, trackL + 2f, trackT + 2f, trackL + 2f + (trackW - 4f) * ratio, trackT + trackH - 2f, BTheme.ACCENT, 3f)
        }
        // 充能环
        if (holding || holdCharge > 0.001f) {
            val rcx = px + pillW - 54f
            val rcy = py + pillH / 2f + 2f
            val rad = 22f
            BTheme.setStroke(0xFF5A5850.toInt(), 6f)
            c.drawCircle(rcx, rcy, rad, BTheme.stroke)
            // 弧形进度（分段近似，避免逐帧分配对象）
            val sweep = 360f * holdCharge.coerceIn(0f, 1f)
            val steps = (sweep / 8f).toInt()
            BTheme.setFill(BTheme.ACCENT)
            for (i in 0 until steps) {
                val ang = Math.toRadians((-90f + i * 8f + 4f).toDouble())
                val x = rcx + (rad * Math.cos(ang)).toFloat()
                val y = rcy + (rad * Math.sin(ang)).toFloat()
                c.drawCircle(x, y, 4.2f, BTheme.fill)
            }
        }
    }

    private fun drawRecents(c: Canvas, w: Float, h: Float) {
        val p = recentsProgress.coerceIn(0f, 1f)
        BTheme.fillRect(c, 0f, 0f, w, h, BTheme.INK, 0f, p * 0.45f)
        val rp = recentsPainter
        val rui = recentsUi
        if (rp != null && rui != null) {
            val ty = (1f - p) * h + recentsDragY
            c.save()
            c.clipRect(0f, ty, w, ty + h)
            c.translate(0f, ty)
            rp.draw(c, w, h, rui)
            c.restore()
        }
        val dp = drawerProgress.coerceIn(0f, 1f)
        val dui = drawerUi
        if ((drawerActive || dp > 0.001f) && drawerPainter != null && dui != null) {
            val dy = (1f - dp) * h
            c.save()
            c.clipRect(0f, dy, w, dy + h)
            c.translate(0f, dy)
            drawerPainter.draw(c, w, h, dui)
            c.restore()
        }
    }

    /* ======================= 通用绘制 ======================= */

    private fun drawHandle(c: Canvas, cx: Float, cy: Float) {
        val hw = 112f
        val hh = 10f
        val r = 5f
        val l = cx - hw / 2f
        val t = cy - hh / 2f
        BTheme.fillRect(c, l + 1f, t + 2f, l + hw + 1f, t + hh + 2f, BTheme.INK, r, 0.25f)
        BTheme.fillRect(c, l, t, l + hw, t + hh, 0xFFFCFBF8.toInt(), r, 0.94f)
        BTheme.strokeRect(c, l, t, l + hw, t + hh, BTheme.INK, r, 1.5f, 0.85f)
    }

    private fun drawDebugBand(c: Canvas, y: Float, label: String) {
        BTheme.fillRect(c, 0f, y, designWidth(), y + 48f, BTheme.ACCENT, 0f, 0.25f)
        BTheme.rule(c, 0f, designWidth(), y + 48f, BTheme.ACCENT, 2f)
        BTheme.drawText(c, label, 20f, y + 31f, 20f, BTheme.INK, BTheme.tfMonoBold)
    }

    private fun drawDebugBand(c: Canvas, w: Float, top: Float, label: String) {
        BTheme.fillRect(c, 0f, top, w, top + 48f, BTheme.ACCENT, 0f, 0.25f)
        BTheme.rule(c, 0f, w, top + 48f, BTheme.ACCENT, 2f)
        BTheme.drawText(c, label, 20f, top + 31f, 20f, BTheme.INK, BTheme.tfMonoBold)
    }

    private fun drawToast(c: Canvas, w: Float, h: Float, ui: PanelUiState) {
        val a = ui.toastAlpha.coerceIn(0f, 1f)
        if (a <= 0.001f || ui.toastText.isEmpty()) return
        val size = 25f
        val tw = BTheme.measure(ui.toastText, size, BTheme.tfSansBold)
        val padL = 30f
        val padR = 28f
        val maxW = 1120f
        val boxW = (tw + padL + padR).coerceAtMost(maxW)
        val boxH = 74f
        val x = (w - boxW) / 2f
        val y = h - 46f - boxH + 16f * (1f - a)
        BTheme.fillRect(c, x + 1f, y + 4f, x + boxW + 1f, y + boxH + 5f, BTheme.INK, 10f, 0.3f * a)
        BTheme.fillRect(c, x, y, x + boxW, y + boxH, 0xFF1F1F1B.toInt(), 10f, a)
        BTheme.strokeRect(c, x, y, x + boxW, y + boxH, 0xFF11110E.toInt(), 10f, 1.5f, a)
        // 左侧橙条
        BTheme.fillRect(c, x, y + 1f, x + 5f, y + boxH - 1f, BTheme.ACCENT, 2f, a)
        if (tw + padL + padR <= maxW) {
            BTheme.drawText(c, ui.toastText, (w - tw) / 2f, y + boxH / 2f + 9f, size, BTheme.IVORY, BTheme.tfSansBold, a = a)
        } else {
            c.save()
            c.clipRect(x + padL, y, x + boxW - padR, y + boxH)
            BTheme.drawText(c, ui.toastText, x + padL, y + boxH / 2f + 9f, size, BTheme.IVORY, BTheme.tfSansBold, a = a)
            c.restore()
        }
    }

    private companion object {
        const val STR_TOP_ZONE = "顶部热区 24dp"
        const val STR_BOTTOM_ZONE = "底部热区 24dp"
    }
}
