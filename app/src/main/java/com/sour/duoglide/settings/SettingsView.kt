package com.sour.duoglide.settings

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.MotionEvent
import android.view.View
import com.sour.duoglide.core.apps.AppEntry
import com.sour.duoglide.core.apps.AppRepository
import com.sour.duoglide.core.display.DisplayWatcher
import com.sour.duoglide.core.notify.NotificationStore
import com.sour.duoglide.core.prefs.Prefs
import com.sour.duoglide.core.shell.Shell
import com.sour.duoglide.overlay.BTheme
import com.sour.duoglide.overlay.Icons
import com.sour.duoglide.service.GestureAccessibilityService
import rikka.shizuku.Shizuku

/**
 * 方向 B · 设置与引导（1280×960 设计画布自绘，1:1 对照 `DuoGlide-设置与引导.html` 宽松版）。
 * 9 个分区 + 大号子标签；真实读取权限状态与 Prefs；引导弹层 / 确认弹层 / 自绘屏幕键盘同款质感。
 */
class SettingsView(context: Context) : View(context) {

    private val handler = Handler(Looper.getMainLooper())
    private val activity: Activity? = context as? Activity
    private var ui = 1f
    private var offX = 0f
    private var offY = 0f

    /* 页面状态 */
    private var page = 0
    private val sub = intArrayOf(0, 0, 0, 0, 0, 0, 0, 0, 0)
    private var scrollY = 0f
    private var maxScroll = 0f
    private val TOPBAR_H = 90f
    private val SIDEBAR_W = 344f
    private val CONTENT_L = 376f
    private var contentEnd = 0f

    private var toastText = ""
    private var toastUntil = 0L

    /* 触摸 */
    private var downX = 0f
    private var downY = 0f
    private var downScrollY = 0f
    private var moved = false
    private var draggingScroll = false
    private var activeSlider: SliderSpec? = null

    private class Hit(val l: Float, val t: Float, val r: Float, val b: Float, val action: () -> Unit) {
        fun contains(x: Float, y: Float) = x >= l && x <= r && y >= t && y <= b
    }

    private class SliderSpec(
        val key: String, val min: Int, val max: Int, val step: Int,
        val trackL: Float, val trackR: Float, val cy: Float,
        val onRelease: ((Int) -> Unit)?,
    ) {
        fun valueAt(x: Float): Int {
            val ratio = ((x - trackL) / (trackR - trackL).coerceAtLeast(1f)).coerceIn(0f, 1f)
            val steps = ((min + ratio * (max - min) - min) / step).toInt()
            return (min + steps * step).coerceIn(min, max)
        }
        fun ratioOf(v: Int) = ((v - min).toFloat() / (max - min).coerceAtLeast(1)).coerceIn(0f, 1f)
        fun thumbX(v: Int) = trackL + (trackR - trackL) * ratioOf(v)
    }

    private val screenHits = ArrayList<Hit>(24)
    private val contentHits = ArrayList<Hit>(48)
    private val sliders = ArrayList<SliderSpec>(8)

    /* 引导 / 确认弹层 */
    private var guideOpen = false
    private var guideStep = 0
    private var confirmOpen = false
    private var confirmTitle = ""
    private var confirmDesc = ""
    private var confirmOkText = "确认"
    private var confirmOnOk: (() -> Unit)? = null

    /* 权限状态 */
    private val permGranted = BooleanArray(4)
    private var readyCount = 3

    /* 应用抽屉：启动屏记忆列表 */
    private val appRepo = AppRepository(context.applicationContext, displayId())
    private var memApps: List<AppEntry> = emptyList()
    private var memLoading = true

    /* 磁贴显隐状态（16 项） */
    private val tileVisible = BooleanArray(16) { true }
    private var tilesLoaded = false

    init {
        setLayerType(LAYER_TYPE_HARDWARE, null)
        loadTiles()
        loadMemoryAppsAsync()
        refreshPermissions()
    }

    private fun displayId(): Int {
        val lower = runCatching { DisplayWatcher(context.applicationContext).current() }.getOrNull()
        return lower?.displayId ?: 2
    }

    private val shizukuListener = Shizuku.OnRequestPermissionResultListener { _, _ ->
        post { refreshPermissions(); invalidate() }
    }

    fun onResume() {
        runCatching { Shizuku.addRequestPermissionResultListener(shizukuListener) }
        refreshPermissions()
        loadTiles()
        invalidate()
    }

    fun onPause() {
        runCatching { Shizuku.removeRequestPermissionResultListener(shizukuListener) }
    }

    fun destroy() {
        handler.removeCallbacksAndMessages(null)
        appRepo.releaseIcons()
    }

    /* ======================= 尺寸与坐标 ======================= */

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        ui = minOf(w / 1280f, h / 960f)
        offX = (w - 1280f * ui) / 2f
        offY = (h - 960f * ui) / 2f
    }

    private fun toDesignX(x: Float) = (x - offX) / ui
    private fun toDesignY(y: Float) = (y - offY) / ui

    /* ======================= 数据小工具 ======================= */

    private fun prefBool(key: String, def: Boolean) = Prefs.getBool(context, key, def)
    private fun prefInt(key: String, def: Int) = Prefs.getInt(context, key, def)
    private fun setBool(key: String, v: Boolean) = Prefs.setBool(context, key, v)
    private fun setInt(key: String, v: Int) = Prefs.setInt(context, key, v)

    /** 录屏音频来源由「系统内录 / 麦克风」两个开关派生：0 内录 / 1 麦克风 / 2 内录+麦克风 / 3 静音。 */
    private fun recordAudioSource(): Int {
        val internal = prefBool(Prefs.KEY_RECORD_INTERNAL, true)
        val mic = prefBool(Prefs.KEY_RECORD_MIC, false)
        return when {
            internal && mic -> 2
            internal -> 0
            mic -> 1
            else -> 3
        }
    }

    private fun toast(text: String) {
        toastText = text
        toastUntil = System.currentTimeMillis() + 1900
        invalidate()
        handler.removeCallbacks(toastHide)
        handler.postDelayed(toastHide, 1950)
    }

    private val toastHide = Runnable { invalidate() }

    private fun loadTiles() {
        for (i in 0 until 16) tileVisible[i] = prefBool("tile_visible_$i", true)
        tilesLoaded = true
    }

    private fun loadMemoryAppsAsync() {
        memLoading = true
        Thread {
            // 设置页 Dock 预览最多 9 个、启动屏记忆列表只展示前 6 个：只解码前 9 个图标，避免 50 个全尺寸图标临时占用
            val list = runCatching { appRepo.loadApps(iconLimit = 9) }.getOrDefault(emptyList())
            handler.post {
                memApps = list
                memLoading = false
                invalidate()
            }
        }.apply { isDaemon = true }.start()
    }

    fun refreshPermissions() {
        val enabled = runCatching {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: ""
        }.getOrDefault("")
        val a11y = enabled.split(':').any {
            it.equals("${context.packageName}/${GestureAccessibilityService::class.java.name}", ignoreCase = true)
        }
        val overlay = runCatching { Settings.canDrawOverlays(context) }.getOrDefault(false) || a11y
        val shizuku = runCatching {
            Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        val notif = runCatching { NotificationStore.isGranted(context) }.getOrDefault(false)
        permGranted[0] = overlay
        permGranted[1] = a11y
        permGranted[2] = shizuku
        permGranted[3] = notif
        readyCount = permGranted.count { it }
    }

    /* ======================= 触摸 ======================= */

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val x = toDesignX(event.x)
        val y = toDesignY(event.y)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = x; downY = y; moved = false; draggingScroll = false
                activeSlider = null
                // 弹层优先
                if (confirmOpen) return true
                if (guideOpen) return true
                // 顶栏 / 侧栏
                for (i in screenHits.indices.reversed()) {
                    if (screenHits[i].contains(x, y)) return true
                }
                // 主内容（滚动坐标）
                val cy = y + scrollY
                for (s in sliders) {
                    if (x >= s.trackL - 16f && x <= s.trackR + 16f && cy >= s.cy - 32f && cy <= s.cy + 32f) {
                        activeSlider = s
                        downScrollY = scrollY
                        applySlider(s, x)
                        return true
                    }
                }
                downScrollY = scrollY
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (guideOpen || confirmOpen) return true
                val s = activeSlider
                if (s != null) {
                    applySlider(s, x)
                    return true
                }
                if (!moved && (kotlin.math.abs(x - downX) > 10f || kotlin.math.abs(y - downY) > 10f)) {
                    moved = true
                    draggingScroll = kotlin.math.abs(y - downY) > kotlin.math.abs(x - downX) * 1.1f
                }
                if (draggingScroll) {
                    val dy = y - downY
                    val ns = (downScrollY - dy).coerceIn(0f, maxScroll)
                    if (ns != scrollY) {
                        scrollY = ns
                        invalidate()
                    }
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val s = activeSlider
                if (s != null) {
                    activeSlider = null
                    s.onRelease?.invoke(prefInt(s.key, s.min))
                    invalidate()
                    return true
                }
                if (event.actionMasked == MotionEvent.ACTION_CANCEL) return true
                if (moved) return true
                // 弹层点击
                if (confirmOpen) { handleConfirmTap(x, y); return true }
                if (guideOpen) { handleGuideTap(x, y); return true }
                for (i in screenHits.indices.reversed()) {
                    val h = screenHits[i]
                    if (h.contains(x, y)) { h.action(); return true }
                }
                val cy = y + scrollY
                for (i in contentHits.indices.reversed()) {
                    val h = contentHits[i]
                    if (h.contains(x, cy)) { h.action(); return true }
                }
                return true
            }
        }
        return true
    }

    private fun applySlider(s: SliderSpec, x: Float) {
        val v = s.valueAt(x)
        setInt(s.key, v)
        invalidate()
    }

    /* ======================= 绘制入口 ======================= */

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        canvas.drawColor(0xFFDFDCD3.toInt())
        if (w <= 0f || h <= 0f) return
        canvas.save()
        canvas.translate(offX, offY)
        canvas.scale(ui, ui)
        // 背景
        BTheme.drawLightSurface(canvas, 0f, 0f, 1280f, 960f)
        screenHits.clear(); contentHits.clear(); sliders.clear()
        drawContent(canvas)
        drawSidebar(canvas)
        drawTopbar(canvas)
        if (toastText.isNotEmpty() && System.currentTimeMillis() < toastUntil) drawToast(canvas, toastText)
        if (guideOpen) drawGuide(canvas)
        if (confirmOpen) drawConfirm(canvas)
        canvas.restore()
    }

    /* ======================= 顶栏 ======================= */

    private fun drawTopbar(c: Canvas) {
        BTheme.drawDarkSurface(c, 0f, 0f, 1280f, TOPBAR_H, gradient = false)
        BTheme.fillRect(c, 0f, TOPBAR_H - 1.5f, 1280f, TOPBAR_H, 0xFF0C0C0A.toInt())
        BTheme.fillRect(c, 0f, 0f, 1280f, 1.5f, 0x26FFFFFF)
        // 返回
        BTheme.drawIconBtn(c, 20f, 15f, 60f, Icons.BACK, 28f, dark = true)
        screenHits.add(Hit(16f, 10f, 84f, 80f) { activity?.finish() })
        // 品牌
        BTheme.drawDarkKey(c, 98f, 19f, 150f, 71f, 12f, primary = true)
        Icons.draw(c, Icons.BOLT, 124f, 45f, 28f, BTheme.ACCENT_INK)
        BTheme.drawText(c, "DUOGLIDE", 164f, 45f, 24f, 0xFFF5F2E9.toInt(), BTheme.tfSansBold, letterSpacing = 0.1f)
        BTheme.drawText(c, "SETTINGS & ONBOARDING", 164f, 66f, 11.5f, 0xFF9C978B.toInt(), BTheme.tfMono, letterSpacing = 0.14f)
        // 面包屑
        val p = PAGES[page]
        val crumb = "${p.idx} · ${p.label}"
        val crumbW = 380f
        val cl = 450f
        BTheme.fillRect(c, cl, 15f, cl + crumbW, 75f, 0xFF131311.toInt(), 12f)
        BTheme.strokeRect(c, cl, 15f, cl + crumbW, 75f, 0xFF34332D.toInt(), 12f, 1.5f)
        BTheme.drawText(c, "SETTINGS", cl + 20f, 52f, 12.5f, 0xFF7F7B70.toInt(), BTheme.tfMono, letterSpacing = 0.16f)
        BTheme.drawText(c, "/", cl + 118f, 52f, 16f, 0xFF4D4C44.toInt(), BTheme.tfMono)
        BTheme.drawText(c, crumb, cl + 142f, 53f, 25f, 0xFFF2EFE6.toInt(), BTheme.tfSansBold)
        // 完成
        val btn = RectF(1122f, 12f, 1256f, 78f)
        BTheme.drawButton(c, btn.left, btn.top, btn.right, btn.bottom, "完成", icon = Icons.CHECK, iconSize = 26f, fontSize = 25f, primary = true, radius = 12f)
        screenHits.add(Hit(btn.left, btn.top, btn.right, btn.bottom) { activity?.finish() })
    }

    /* ======================= 侧栏 ======================= */

    private class PageDef(val key: String, val idx: String, val label: String, val icon: Int)
    private val PAGES = arrayOf(
        PageDef("overview", "01", "概览与引导", Icons.HOME),
        PageDef("gestures", "02", "手势与触发", Icons.HAND),
        PageDef("console", "03", "控制台与磁贴", Icons.SLIDERS),
        PageDef("recents", "04", "最近任务", Icons.LAYERS),
        PageDef("drawer", "05", "应用抽屉", Icons.GRID),
        PageDef("notifs", "06", "通知与媒体", Icons.AUDIO),
        PageDef("record", "07", "录屏", Icons.REC),
        PageDef("display", "08", "色温校准", Icons.DROP),
        PageDef("about", "09", "关于与调试", Icons.SHIELD),
    )

    private fun drawSidebar(c: Canvas) {
        BTheme.drawDarkSurface(c, 0f, TOPBAR_H, SIDEBAR_W, 960f, gradient = false)
        BTheme.fillRect(c, SIDEBAR_W - 1f, TOPBAR_H, SIDEBAR_W, 960f, 0xFF0C0C0A.toInt())
        // 顶/底螺钉
        BTheme.drawCornerScrews(c, 0f, TOPBAR_H, SIDEBAR_W, 960f, 16f, dark = true, size = 16f)
        BTheme.drawText(c, "CONFIGURATION", 24f, TOPBAR_H + 34f, 14f, 0xFF8D897D.toInt(), BTheme.tfMonoBold, letterSpacing = 0.14f)
        BTheme.drawText(c, "9 SECTIONS", SIDEBAR_W - 22f, TOPBAR_H + 34f, 12f, 0xFF6E6B62.toInt(), BTheme.tfMono, Paint.Align.RIGHT)
        BTheme.rule(c, 22f, SIDEBAR_W - 22f, TOPBAR_H + 46f, 0xFF34332D.toInt(), 1f)

        var y = TOPBAR_H + 46f
        for (i in PAGES.indices) {
            val p = PAGES[i]
            val active = i == page
            val r = RectF(12f, y + 2f, SIDEBAR_W - 12f, y + 83f)
            if (active) {
                BTheme.fillRect(c, r.left, r.top + 1.5f, r.right, r.bottom + 1.5f, 0xFF11110E.toInt(), 13f, 0.9f)
                BTheme.fillRect(c, r.left, r.top, r.right, r.bottom, 0xFF2E2E28.toInt(), 13f)
                BTheme.fillRect(c, r.left + 2f, r.top + 2f, r.right - 2f, r.top + (r.bottom - r.top) * 0.5f, 0x1AFFFFFF, 11f)
                BTheme.strokeRect(c, r.left, r.top, r.right, r.bottom, 0xFF47463E.toInt(), 13f, 1.5f)
                BTheme.fillRect(c, r.left, r.top + 16f, r.left + 4f, r.bottom - 16f, BTheme.ACCENT, 2f)
            }
            BTheme.drawText(c, p.idx, r.left + 14f, r.centerY() + 5f, 14f, if (active) 0xFFFF9B7C.toInt() else BTheme.alpha(0xFFA6A194.toInt(), 0.55f), BTheme.tfMonoBold)
            val ic = RectF(r.left + 44f, r.centerY() - 24f, r.left + 92f, r.centerY() + 24f)
            if (active) {
                BTheme.drawDarkKey(c, ic.left, ic.top, ic.right, ic.bottom, 11f, primary = true)
            } else {
                BTheme.fillRect(c, ic.left, ic.top + 1.5f, ic.right, ic.bottom + 1.5f, 0xFF11110E.toInt(), 11f, 0.8f)
                BTheme.fillRect(c, ic.left, ic.top, ic.right, ic.bottom, 0xFF2A2A25.toInt(), 11f)
                BTheme.strokeRect(c, ic.left, ic.top, ic.right, ic.bottom, 0xFF3A3933.toInt(), 11f, 1.5f)
            }
            Icons.draw(c, p.icon, ic.centerX(), ic.centerY(), 26f, if (active) BTheme.ACCENT_INK else 0xFFC9C5B9.toInt())
            BTheme.drawText(c, p.label, r.left + 106f, r.centerY() + 9f, 26f, if (active) 0xFFFCF9F0.toInt() else 0xFFD7D3C7.toInt(), BTheme.tfSansBold)
            if (i == 0) {
                val pending = 4 - readyCount
                val badge = if (pending == 0) "OK" else pending.toString()
                val bw = 38f
                BTheme.fillRect(c, r.right - 12f - bw, r.centerY() - 15f, r.right - 12f, r.centerY() + 15f, if (pending == 0) 0x224FD08A else 0x26FF4B1F, 7f)
                BTheme.strokeRect(c, r.right - 12f - bw, r.centerY() - 15f, r.right - 12f, r.centerY() + 15f, if (pending == 0) 0x664FD08A else 0x66FF4B1F, 7f, 1.3f)
                BTheme.drawText(c, badge, r.right - 12f - bw / 2f, r.centerY() + 5.5f, 15f, if (pending == 0) 0xFF7BDDA6.toInt() else 0xFFFF9475.toInt(), BTheme.tfMonoBold, Paint.Align.CENTER)
            }
            val idx = i
            screenHits.add(Hit(8f, y, SIDEBAR_W - 8f, y + 86f) {
                if (page != idx) { page = idx; scrollY = 0f; sub[idx] = 0; invalidate() }
            })
            y += 86f
        }

        // 底部本地徽标（单行）
        BTheme.rule(c, 22f, SIDEBAR_W - 22f, 928f, 0xFF34332D.toInt(), 1f)
        BTheme.fillRect(c, 24f, 941f, 32f, 947f, BTheme.GREEN_2, 3f)
        BTheme.drawText(c, "LOCAL ONLY · 无网络权限 · 仅本机", 40f, 950f, 15f, 0xFFA39E91.toInt(), BTheme.tfMono)
    }

    /* ======================= 内容页 ======================= */

    private fun drawContent(c: Canvas) {
        c.save()
        c.clipRect(SIDEBAR_W, TOPBAR_H, 1280f, 960f)
        c.translate(0f, -scrollY)
        contentEnd = 104f
        when (page) {
            0 -> drawOverview(c)
            1 -> drawGestures(c)
            2 -> drawConsole(c)
            3 -> drawRecents(c)
            4 -> drawDrawerPage(c)
            5 -> drawNotifs(c)
            6 -> drawRecord(c)
            7 -> drawDisplay(c)
            else -> drawAbout(c)
        }
        c.restore()
        maxScroll = (contentEnd + 26f - 960f).coerceAtLeast(0f)
        if (scrollY > maxScroll) scrollY = maxScroll
        // 内容超出时显示细滚动条
        if (maxScroll > 0.5f) {
            val bodyH = 960f - TOPBAR_H
            val contentH = bodyH + maxScroll
            val thumbH = maxOf(64f, bodyH * bodyH / contentH)
            val thumbY = TOPBAR_H + (bodyH - thumbH) * (scrollY / maxScroll).coerceIn(0f, 1f)
            BTheme.fillRect(c, 1270f, thumbY, 1278f, thumbY + thumbH, BTheme.INK_3, 4f, 0.7f)
        }
    }

    private fun drawPageHeader(c: Canvas, eyebrow: String, title: String, subText: String, tabs: Array<String>?): Float {
        val l = CONTENT_L
        BTheme.drawText(c, eyebrow, l, 126f, 15f, BTheme.INK_2, BTheme.tfMono, letterSpacing = 0.18f)
        BTheme.drawText(c, title, l, 176f, 46f, BTheme.INK, BTheme.tfSansBold)
        BTheme.drawText(c, subText, l, 208f, 23f, BTheme.INK_2, BTheme.tfSans)
        if (tabs != null) {
            val widths = FloatArray(tabs.size)
            var total = 10f
            for (i in tabs.indices) {
                widths[i] = BTheme.measure(tabs[i], 23f, BTheme.tfSansBold) + 44f
                total += widths[i] + if (i < tabs.size - 1) 5f else 0f
            }
            val contLeft = 1248f - total
            val cont = RectF(contLeft, 116f, 1248f, 186f)
            val pairs = ArrayList<Pair<String, Int>>(tabs.size)
            val rects = ArrayList<RectF>(tabs.size)
            var x = contLeft + 5f
            for (i in tabs.indices) {
                pairs.add(tabs[i] to i)
                rects.add(RectF(x, 121f, x + widths[i], 181f))
                val idx = i
                contentHits.add(Hit(x, 116f, x + widths[i], 186f) {
                    if (sub[page] != idx) { sub[page] = idx; scrollY = 0f; invalidate() }
                })
                x += widths[i] + 5f
            }
            BTheme.drawSegmented(c, pairs, rects, cont, sub[page], -1, fontSize = 23f)
        }
        BTheme.rule(c, l, 1248f, 226f, BTheme.LINE_STRONG, 1.5f)
        return 244f
    }

    /* ======================= 通用分组与行 ======================= */

    private sealed class Ctl {
        class Toggle(val key: String, val def: Boolean, val label: String) : Ctl()
        class Seg(val key: String, val def: Int, val labels: Array<String>, val values: IntArray, val label: String) : Ctl()
        class Slider(
            val key: String, val def: Int, val min: Int, val max: Int, val step: Int, val unit: String, val label: String,
            val onRelease: ((Int) -> Unit)? = null,
        ) : Ctl()
        class Pill(val text: String) : Ctl()
    }

    private class RowSpec(val title: String, val desc: String, val ctl: Ctl)
    private class GroupSpec(val title: String, val note: String, val rows: List<RowSpec>)

    private fun drawGroups(c: Canvas, startY: Float, groups: List<GroupSpec>, startCounter: Int = 0): Float {
        var y = startY
        var counter = startCounter
        for (g in groups) {
            counter++
            val gl = CONTENT_L
            val gr = 1248f
            val rowH = 128f
            val titleH = 48f
            val gh = 16f + titleH + g.rows.size * rowH + 10f
            BTheme.drawLightCard(c, gl, y, gr, y + gh, 16f, border = BTheme.LINE_STRONG, bottomShadow = 2f, softShadow = true)
            val innerL = gl + 24f
            val innerR = gr - 24f
            val titleBase = y + 16f + 29f
            val num = String.format("%02d /", counter)
            BTheme.drawText(c, num, innerL, titleBase, 16f, BTheme.ACCENT, BTheme.tfMonoBold)
            val numW = BTheme.measure(num, 16f, BTheme.tfMonoBold)
            BTheme.drawText(c, g.title, innerL + numW + 12f, titleBase, 30f, BTheme.INK, BTheme.tfSansBold)
            if (g.note.isNotEmpty()) BTheme.drawText(c, g.note, innerR, titleBase - 2f, 16f, BTheme.INK_3, BTheme.tfMono, Paint.Align.RIGHT)

            var ry = y + 16f + titleH
            for (ri in g.rows.indices) {
                val row = g.rows[ri]
                if (ri > 0) BTheme.rule(c, innerL, innerR, ry, BTheme.LINE_SOFT, 1f)
                drawRow(c, row, innerL, innerR, ry, rowH)
                ry += rowH
            }
            y += gh + 16f
        }
        return y
    }

    private fun drawRow(c: Canvas, row: RowSpec, innerL: Float, innerR: Float, top: Float, rowH: Float) {
        val ctl = row.ctl
        // 控件宽
        val ctlW = when (ctl) {
            is Ctl.Toggle -> 152f
            is Ctl.Seg -> {
                var total = 10f
                for (i in ctl.labels.indices) total += BTheme.measure(ctl.labels[i], 24f, BTheme.tfSansBold) + 48f + if (i < ctl.labels.size - 1) 5f else 0f
                total
            }
            is Ctl.Slider -> 420f
            is Ctl.Pill -> 176f
        }
        val labelW = (innerR - innerL - ctlW - 22f).coerceAtLeast(100f)
        // 标签与描述（自动换行）
        val descLines = wrap(row.desc, labelW, 20f, BTheme.tfSans)
        val blockH = 34f + 4f + descLines.size * 28f
        var by = top + (rowH - blockH) / 2f
        BTheme.drawText(c, row.title, innerL, by + 26f, 28f, BTheme.INK, BTheme.tfSansBold)
        by += 34f + 4f
        for (line in descLines) {
            BTheme.drawText(c, line, innerL, by + 21f, 20f, BTheme.INK_2, BTheme.tfSans)
            by += 28f
        }
        val cy = top + rowH / 2f
        when (ctl) {
            is Ctl.Toggle -> {
                val on = prefBool(ctl.key, ctl.def)
                val swL = innerR - 130f
                val swT = cy - 30f
                BTheme.drawSwitch(c, swL, swT, on, 116f, 60f)
                val hx = innerR - 152f
                contentHits.add(Hit(hx, cy - 46f, hx + 152f, cy + 46f) {
                    val nv = !prefBool(ctl.key, ctl.def)
                    setBool(ctl.key, nv)
                    toast(ctl.label + " · 已" + (if (nv) "开启" else "关闭"))
                    invalidate()
                })
            }
            is Ctl.Seg -> {
                val widths = FloatArray(ctl.labels.size)
                var total = 10f
                for (i in ctl.labels.indices) {
                    widths[i] = BTheme.measure(ctl.labels[i], 24f, BTheme.tfSansBold) + 48f
                    total += widths[i] + if (i < ctl.labels.size - 1) 5f else 0f
                }
                val segL = innerR - total
                val cont = RectF(segL, cy - 36f, innerR, cy + 36f)
                val cur = if (ctl.key == "record_audio") recordAudioSource() else prefInt(ctl.key, ctl.def)
                val pairs = ArrayList<Pair<String, Int>>(ctl.labels.size)
                val rects = ArrayList<RectF>(ctl.labels.size)
                var x = segL + 5f
                for (i in ctl.labels.indices) {
                    pairs.add(ctl.labels[i] to ctl.values[i])
                    val r = RectF(x, cy - 31f, x + widths[i], cy + 31f)
                    rects.add(r)
                    val v = ctl.values[i]
                    val label = ctl.labels[i]
                    contentHits.add(Hit(r.left, r.top, r.right, r.bottom) {
                        if (ctl.key == "record_audio") {
                            setBool(Prefs.KEY_RECORD_INTERNAL, v == 0 || v == 2)
                            setBool(Prefs.KEY_RECORD_MIC, v == 1 || v == 2)
                        } else {
                            setInt(ctl.key, v)
                        }
                        toast(ctl.label + " · " + label)
                        invalidate()
                    })
                    x += widths[i] + 5f
                }
                BTheme.drawSegmented(c, pairs, rects, cont, cur, -1, fontSize = 24f)
            }
            is Ctl.Slider -> {
                val trackL = innerR - 420f
                val trackR = innerR - 104f
                val value = prefInt(ctl.key, ctl.def).coerceIn(ctl.min, ctl.max)
                BTheme.drawSlider(c, trackL, trackR, cy, ((value - ctl.min).toFloat() / (ctl.max - ctl.min).coerceAtLeast(1)).coerceIn(0f, 1f), trackH = 14f)
                BTheme.drawText(c, "$value${ctl.unit}", innerR, cy + 9f, 27f, BTheme.INK, BTheme.tfMonoBold, Paint.Align.RIGHT)
                sliders.add(SliderSpec(ctl.key, ctl.min, ctl.max, ctl.step, trackL, trackR, cy, ctl.onRelease))
            }
            is Ctl.Pill -> {
                val text = ctl.text
                val tw = BTheme.measure(text, 19f, BTheme.tfSansBold) + 44f
                val r = RectF(innerR - tw, cy - 25f, innerR, cy + 25f)
                BTheme.fillRect(c, r.left, r.top, r.right, r.bottom, 0x1A2F9A64, 9f)
                BTheme.strokeRect(c, r.left, r.top, r.right, r.bottom, 0x662F9A64, 9f, 1.5f)
                BTheme.fillRect(c, r.left + 16f, cy - 5f, r.left + 26f, cy + 5f, BTheme.GREEN, 5f)
                BTheme.drawText(c, text, r.left + 34f, cy + 6.5f, 19f, 0xFF1F6B45.toInt(), BTheme.tfSansBold)
            }
        }
    }

    private fun wrap(text: String, maxWidth: Float, size: Float, tf: Typeface): List<String> {
        if (text.isEmpty()) return emptyList()
        val out = ArrayList<String>(2)
        var rest = text
        while (rest.isNotEmpty()) {
            var n = rest.length
            while (n > 1 && BTheme.measure(rest.substring(0, n), size, tf) > maxWidth) n--
            val next = rest.getOrNull(n)
            if (next != null && n > 1 && next in "。，、；：！？）》」』”’") n++
            out.add(rest.substring(0, n))
            rest = rest.substring(n)
        }
        return out
    }

    /* ======================= 页 0 概览与引导 ======================= */

    private fun drawOverview(c: Canvas) {
        var y = drawPageHeader(c, "OVERVIEW & SETUP", "概览与引导", "三步完成授权，全部能力只在本机运行。", null)
        // 系统就绪度
        BTheme.drawLightCard(c, 376f, y, 1248f, y + 260f, 16f, border = BTheme.LINE_STRONG, bottomShadow = 2f, softShadow = true)
        BTheme.drawText(c, "01 /", 400f, y + 42f, 16f, BTheme.ACCENT, BTheme.tfMonoBold)
        BTheme.drawText(c, "系统就绪度", 456f, y + 42f, 30f, BTheme.INK, BTheme.tfSansBold)
        BTheme.drawText(c, "4 项权限", 1224f, y + 40f, 16f, BTheme.INK_3, BTheme.tfMono, Paint.Align.RIGHT)
        val bx = 400f; val by = y + 64f; val bw = 824f; val bh = 180f
        BTheme.drawDarkCard(c, bx, by, bx + bw, by + bh, 15f, glow = true)
        BTheme.drawCornerScrews(c, bx, by, bx + bw, by + bh, 15f, dark = true, size = 16f)
        BTheme.drawText(c, "DUOGLIDE READY", bx + 26f, by + 30f, 14f, 0xFF969184.toInt(), BTheme.tfMono, letterSpacing = 0.14f)
        BTheme.drawText(c, readyCount.toString(), bx + 24f, by + 118f, 82f, 0xFFF6F2E8.toInt(), BTheme.tfMonoBold)
        BTheme.drawText(c, "/ 4", bx + 24f + BTheme.measure(readyCount.toString(), 82f, BTheme.tfMonoBold) + 10f, by + 118f, 32f, 0xFF969184.toInt(), BTheme.tfMonoBold)
        val barL = bx + 26f; val barR = bx + 276f; val barY = by + 144f
        BTheme.fillRect(c, barL, barY, barR, barY + 12f, 0xFF161613.toInt(), 4f)
        BTheme.strokeRect(c, barL, barY, barR, barY + 12f, 0xFF3A3933.toInt(), 4f, 1.5f)
        BTheme.fillRect(c, barL + 2f, barY + 2f, barL + 2f + (barR - barL - 4f) * (readyCount / 4f), barY + 10f, BTheme.ACCENT, 2f)
        val missing = (0 until 4).filter { !permGranted[it] }
        val cap = if (missing.isEmpty()) "系统权限已全部就绪 · 可随时呼出控制台" else "系统权限已就绪 · ${PERM_NAMES[missing[0]]}待开启"
        BTheme.drawText(c, cap, bx + 320f, by + 52f, 24f, 0xFFF2EEE2.toInt(), BTheme.tfSansBold)
        BTheme.drawText(c, "所有设置自动保存在本机，不联网、不上传。", bx + 320f, by + 84f, 20f, 0xFF9C978B.toInt(), BTheme.tfSans)
        val b1 = RectF(bx + 320f, by + 104f, bx + 536f, by + 172f)
        val b2 = RectF(bx + 548f, by + 104f, bx + 724f, by + 172f)
        BTheme.drawButton(c, b1.left, b1.top, b1.right, b1.bottom, "开始引导", fontSize = 25f, primary = true, radius = 12f)
        BTheme.drawButton(c, b2.left, b2.top, b2.right, b2.bottom, "手势说明", fontSize = 25f, dark = true, radius = 12f)
        contentHits.add(Hit(b1.left, b1.top, b1.right, b1.bottom) { openGuide(0) })
        contentHits.add(Hit(b2.left, b2.top, b2.right, b2.bottom) { openGuide(4) })
        y += 260f + 16f

        // 权限状态 2×2
        val cardW = (824f - 14f) / 2f
        val cardH = 164f
        BTheme.drawLightCard(c, 376f, y, 1248f, y + 52f + cardH * 2 + 14f + 26f, 16f, border = BTheme.LINE_STRONG, bottomShadow = 2f, softShadow = true)
        BTheme.drawText(c, "02 /", 400f, y + 42f, 16f, BTheme.ACCENT, BTheme.tfMonoBold)
        BTheme.drawText(c, "权限状态", 456f, y + 42f, 30f, BTheme.INK, BTheme.tfSansBold)
        BTheme.drawText(c, "查看或开启权限", 1224f, y + 40f, 16f, BTheme.INK_3, BTheme.tfMono, Paint.Align.RIGHT)
        for (i in 0 until 4) {
            val col = i % 2
            val row = i / 2
            val cl = 400f + col * (cardW + 14f)
            val ct = y + 64f + row * (cardH + 14f)
            val granted = permGranted[i]
            BTheme.drawLightCard(c, cl, ct, cl + cardW, ct + cardH, 14f, border = BTheme.LINE_STRONG, bottomShadow = 2f, softShadow = false)
            val ic = RectF(cl + 16f, ct + 16f, cl + 76f, ct + 76f)
            if (granted) BTheme.drawDarkKey(c, ic.left, ic.top, ic.right, ic.bottom, 13f, primary = false) else {
                BTheme.fillRect(c, ic.left, ic.top, ic.right, ic.bottom, 0xFFEDEAE3.toInt(), 13f)
                BTheme.strokeRect(c, ic.left, ic.top, ic.right, ic.bottom, BTheme.LINE_STRONG, 13f, 1.5f)
            }
            Icons.draw(c, PERM_ICONS[i], ic.centerX(), ic.centerY(), 30f, if (granted) BTheme.ACCENT_2 else BTheme.INK_2)
            BTheme.drawText(c, PERM_NAMES[i], cl + 88f, ct + 43f, 27f, BTheme.INK, BTheme.tfSansBold)
            BTheme.drawText(c, BTheme.ellipsize(PERM_DESCS[i], cardW - 114f, 18f, BTheme.tfSans), cl + 88f, ct + 72f, 18f, BTheme.INK_2, BTheme.tfSans)
            BTheme.rule(c, cl + 16f, cl + cardW - 16f, ct + 94f, BTheme.LINE_SOFT, 1f)
            val pillText = if (granted) "已授权" else "未授权"
            val pill = RectF(cl + 16f, ct + 108f, cl + 16f + 100f, ct + 144f)
            BTheme.fillRect(c, pill.left, pill.top, pill.right, pill.bottom, if (granted) 0x1A2F9A64 else 0x14FF4B1F, 8f)
            BTheme.strokeRect(c, pill.left, pill.top, pill.right, pill.bottom, if (granted) 0x662F9A64 else 0x66FF4B1F, 8f, 1.5f)
            BTheme.fillRect(c, pill.left + 12f, pill.centerY() - 4f, pill.left + 20f, pill.centerY() + 4f, if (granted) BTheme.GREEN else BTheme.ACCENT, 4f)
            BTheme.drawText(c, pillText, pill.left + 28f, pill.centerY() + 6.5f, 18f, if (granted) 0xFF1F6B45.toInt() else BTheme.ACCENT_DEEP, BTheme.tfSansBold)
            val btn = RectF(cl + cardW - 16f - 128f, ct + 102f, cl + cardW - 16f, ct + 150f)
            BTheme.drawButton(c, btn.left, btn.top, btn.right, btn.bottom, if (granted) "查看" else "去开启", fontSize = 23f, ghost = false, radius = 11f)
            val idx = i
            contentHits.add(Hit(btn.left, btn.top, btn.right, btn.bottom) { openGuide(PERM_STEPS[idx]) })
        }
        contentEnd = y + 52f + cardH * 2 + 14f + 12f
    }

    /* ======================= 页 1 手势与触发 ======================= */

    private fun drawGestures(c: Canvas) {
        val tabs = arrayOf("呼出与收起", "页面翻页")
        var y = drawPageHeader(c, "GESTURES", "手势与触发", "控制呼出、收起与翻页。", tabs)
        val groups = when (sub[1]) {
            1 -> listOf(
                GroupSpec("页面翻页", "3 PAGES", listOf(
                    RowSpec("左右滑动切换页面", "左滑进入全部控制，右滑进入通知中心", Ctl.Toggle(Prefs.KEY_PAGER_SWIPE, true, "左右滑动切换页面")),
                    RowSpec("首尾循环翻页", "通知中心继续右滑回到全部控制", Ctl.Toggle("pager_loop", false, "首尾循环翻页")),
                    RowSpec("滑动灵敏度", "触发翻页所需的横向滑动距离", Ctl.Seg("pager_sens", 1, arrayOf("低", "标准", "灵敏"), intArrayOf(0, 1, 2), "滑动灵敏度")),
                    RowSpec("顶部页码导航", "在顶栏显示 通知 / 控制台 / 全部控制", Ctl.Toggle("top_page_nav", true, "顶部页码导航")),
                ))
            )
            else -> listOf(
                GroupSpec("呼出与收起", "PULL-DOWN", listOf(
                    RowSpec("顶部下拉呼出", "从下屏顶部边缘向下拖动，呼出性能控制台", Ctl.Toggle(Prefs.KEY_TOP_PULL, true, "顶部下拉呼出")),
                    RowSpec("轻点顶部手势条", "点击顶部手势条同样呼出控制台", Ctl.Toggle("gesture_tap_bar", true, "轻点顶部手势条")),
                    RowSpec("点击遮罩收起", "点击面板外暗色遮罩，快速收起当前面板", Ctl.Toggle("gesture_scrim_close", true, "点击遮罩收起")),
                    RowSpec("顶部触发区高度", "手势条可感应的上下范围，过大容易误触", Ctl.Slider("gesture_top_height", 42, 28, 64, 2, " px", "顶部触发区高度")),
                ))
            )
        }
        contentEnd = drawGroups(c, y, groups)
    }

    /* ======================= 页 2 控制台与磁贴 ======================= */

    private fun drawConsole(c: Canvas) {
        val tabs = arrayOf("界面与监测", "滑块", "磁贴")
        val y0 = drawPageHeader(c, "CONSOLE", "控制台与磁贴", "监测面板、滑块与快捷磁贴。", tabs)
        when (sub[2]) {
            1 -> contentEnd = drawGroups(c, y0, listOf(
                GroupSpec("滑块行为", "FADERS", listOf(
                    RowSpec("双屏亮度联动", "主页面亮度滑块同时调整上屏与下屏亮度", Ctl.Toggle("brightness_linked", true, "双屏亮度联动")),
                    RowSpec("音量调节步进", "硬件音量键与滑块每次调整的幅度", Ctl.Seg("volume_step", 5, arrayOf("1%", "5%", "10%"), intArrayOf(1, 5, 10), "音量调节步进")),
                    RowSpec("亮度下限保护", "避免把屏幕调到完全不可见，最低保留 5%", Ctl.Toggle("brightness_floor", true, "亮度下限保护")),
                ))
            ))
            2 -> contentEnd = drawTileToggles(c, y0)
            else -> contentEnd = drawGroups(c, y0, listOf(
                GroupSpec("界面与监测", "HUD · MEDIA", listOf(
                    RowSpec("恢复上次停留页面", "再次呼出控制台时，回到上次查看的页面与标签", Ctl.Toggle("restore_last_page", true, "恢复上次停留页面")),
                    RowSpec("系统监测面板", "在主页面左侧显示性能模式、风扇、刷新率与内存读数", Ctl.Toggle("hud_panel", true, "系统监测面板")),
                    RowSpec("仅在展开时刷新数据", "面板收起后停止一切刷新与轮询，保持零后台占用", Ctl.Toggle("refresh_on_open", true, "仅在展开时刷新数据")),
                    RowSpec("媒体控制器", "常显媒体卡；没有媒体会话时显示占位，不留空白", Ctl.Pill("始终显示")),
                    RowSpec("清理内存前确认", "点击「立即清理」前弹出二次确认", Ctl.Toggle("clean_confirm", false, "清理内存前确认")),
                ))
            ))
        }
    }

    private val TILE_NAMES = arrayOf(
        "Wi‑Fi", "蓝牙", "勿扰", "飞行模式", "自动旋转", "静音", "截屏", "录屏",
        "性能模式", "风扇", "刷新率", "焦点锁", "清理内存", "色温校准", "音频路由", "全部控制",
    )
    private val TILE_ICONS = intArrayOf(
        Icons.WIFI, Icons.BT, Icons.MOON, Icons.PLANE, Icons.ROTATE, Icons.SILENT, Icons.SHOT, Icons.REC,
        Icons.BOLT, Icons.FAN, Icons.REFRESH, Icons.FOCUS, Icons.CHIP, Icons.DROP, Icons.AUDIO, Icons.SLIDERS,
    )

    private fun drawTileToggles(c: Canvas, y: Float): Float {
        var shown = 0
        for (i in 0 until 16) if (tileVisible[i]) shown++
        val gl = 376f; val gr = 1248f
        val cols = 2
        val gapX = 14f
        val cellW = (gr - gl - 48f - gapX) / cols
        val cellH = 76f
        val gapY = 8f
        val rowsN = 8
        val gh = 16f + 48f + 10f + rowsN * cellH + (rowsN - 1) * gapY + 10f
        BTheme.drawLightCard(c, gl, y, gr, y + gh, 16f, border = BTheme.LINE_STRONG, bottomShadow = 2f, softShadow = true)
        val innerL = gl + 24f
        BTheme.drawText(c, "01 /", innerL, y + 43f, 16f, BTheme.ACCENT, BTheme.tfMonoBold)
        BTheme.drawText(c, "快捷磁贴", innerL + 62f, y + 43f, 30f, BTheme.INK, BTheme.tfSansBold)
        // 全部显示按钮
        val btn = RectF(gr - 24f - 156f, y + 16f, gr - 24f, y + 72f)
        BTheme.drawButton(c, btn.left, btn.top, btn.right, btn.bottom, "全部显示", fontSize = 22f, ghost = true, radius = 11f)
        contentHits.add(Hit(btn.left, btn.top, btn.right, btn.bottom) {
            for (i in 0 until 16) { tileVisible[i] = true; setBool("tile_visible_$i", true) }
            toast("已恢复显示全部 16 个磁贴")
            invalidate()
        })
        BTheme.drawText(c, "已显示 $shown / 16", btn.left - 12f, y + 48f, 17f, BTheme.INK_3, BTheme.tfMono, Paint.Align.RIGHT)
        for (i in 0 until 16) {
            val col = i % cols
            val row = i / cols
            val l = innerL + col * (cellW + gapX)
            val t = y + 16f + 48f + 10f + row * (cellH + gapY)
            val on = tileVisible[i]
            BTheme.drawLightCard(c, l, t, l + cellW, t + cellH, 12f, border = BTheme.LINE_STRONG, bottomShadow = 2f, softShadow = false)
            val ic = RectF(l + 14f, t + 15f, l + 60f, t + 61f)
            if (on) BTheme.drawDarkKey(c, ic.left, ic.top, ic.right, ic.bottom, 11f, primary = false) else {
                BTheme.fillRect(c, ic.left, ic.top, ic.right, ic.bottom, 0xFFE2DED4.toInt(), 11f)
                BTheme.strokeRect(c, ic.left, ic.top, ic.right, ic.bottom, BTheme.LINE_STRONG, 11f, 1.5f)
            }
            Icons.draw(c, TILE_ICONS[i], ic.centerX(), ic.centerY(), 25f, if (on) BTheme.ACCENT_2 else BTheme.INK_2)
            BTheme.drawText(c, TILE_NAMES[i], l + 74f, t + 46f, 24f, if (on) BTheme.INK else BTheme.alpha(BTheme.INK, 0.55f), BTheme.tfSansBold)
            BTheme.drawSwitch(c, l + cellW - 88f, t + 18f, on, 72f, 40f)
            val idx = i
            contentHits.add(Hit(l, t, l + cellW, t + cellH) {
                val nv = !tileVisible[idx]
                tileVisible[idx] = nv
                setBool("tile_visible_$idx", nv)
                toast(TILE_NAMES[idx] + " 磁贴 · 已" + (if (nv) "显示" else "隐藏"))
                invalidate()
            })
        }
        return y + gh + 16f
    }

    /* ======================= 页 3 最近任务与 Dock ======================= */

    private fun drawRecents(c: Canvas) {
        val tabs = arrayOf("最近任务", "最近应用 Dock")
        val y0 = drawPageHeader(c, "RECENTS & DOCK", "最近任务与 Dock", "截图轮播与最近应用 Dock。", tabs)
        if (sub[3] == 0) {
            contentEnd = drawGroups(c, y0, listOf(
                GroupSpec("最近任务", "CAROUSEL", listOf(
                    RowSpec("最大保留任务数", "超出数量时自动移除最早的卡片", Ctl.Seg("recents_max", 5, arrayOf("5 个", "8 个", "12 个"), intArrayOf(5, 8, 12), "最大保留任务数")),
                    RowSpec("截图清晰度", "中：半分辨率；低：仅显示应用图标", Ctl.Seg("recents_quality", 0, arrayOf("高", "中", "低"), intArrayOf(0, 1, 2), "截图清晰度")),
                    RowSpec("中间卡片放大", "选中卡片居中放大，两侧卡片缩小并降低透明度", Ctl.Toggle("recents_focus_scale", true, "中间卡片放大")),
                    RowSpec("底部按住呼出", "按住下屏底部手势条充能，打开最近任务", Ctl.Toggle("hold_enabled", true, "底部按住呼出")),
                    RowSpec("长按触发时长", "建议 0.30–0.45 秒，过短容易误触", Ctl.Slider(Prefs.KEY_HOLD_MS, 380, 200, 800, 20, " ms", "长按触发时长")),
                ))
            ))
            return
        }
        // Dock 页：预览 + 通用行
        val gl = 376f; val gr = 1248f
        // 预览组
        val gh = 68f + 150f + 14f
        BTheme.drawLightCard(c, gl, y0, gr, y0 + gh, 16f, border = BTheme.LINE_STRONG, bottomShadow = 2f, softShadow = true)
        BTheme.drawText(c, "01 /", gl + 24f, y0 + 43f, 16f, BTheme.ACCENT, BTheme.tfMonoBold)
        BTheme.drawText(c, "最近应用 Dock", gl + 86f, y0 + 43f, 30f, BTheme.INK, BTheme.tfSansBold)
        BTheme.drawText(c, "实时预览", gr - 24f, y0 + 41f, 16f, BTheme.INK_3, BTheme.tfMono, Paint.Align.RIGHT)
        val pv = RectF(gl + 24f, y0 + 62f, gr - 24f, y0 + 62f + 136f)
        BTheme.drawLightCard(c, pv.left, pv.top, pv.right, pv.bottom, 13f, border = BTheme.LINE_STRONG, bottomShadow = 2f, softShadow = false)
        BTheme.fillRect(c, pv.left + 14f, pv.top - 1f, pv.left + 52f, pv.top + 2f, BTheme.ACCENT, 1.5f)
        val dockCount = prefInt(Prefs.KEY_DOCK_COUNT, 7).coerceIn(5, 9)
        BTheme.drawText(c, "RECENT APPS · $dockCount 个 · 92 px", pv.left + 18f, pv.top + 27f, 15f, BTheme.INK_3, BTheme.tfMonoBold, letterSpacing = 0.06f)
        val showDock = prefBool(Prefs.KEY_DOCK_SHOW, true)
        val showDrawer = prefBool(Prefs.KEY_DOCK_DRAWER_ENTRY, true)
        val apps = if (memApps.isNotEmpty()) memApps else emptyList()
        val cy = pv.centerY() + 14f
        for (i in 0 until minOf(dockCount, 7)) {
            val e = apps.getOrNull(i)
            val size = 64f
            val l = pv.left + 20f + i * (size + 8f)
            val t = cy - size / 2f
            val a = if (showDock) 1f else 0.22f
            BTheme.fillRect(c, l, t, l + size, t + size, e?.tint ?: AppRepository.TINTS[i % AppRepository.TINTS.size], 15f, a)
            BTheme.fillRect(c, l + 2f, t + 2f, l + size - 2f, t + 24f, 0x40FFFFFF, 13f, a)
            BTheme.strokeRect(c, l, t, l + size, t + size, BTheme.LINE_STRONG, 15f, 1.5f, a)
            val icon = e?.icon
            if (icon != null && !icon.isRecycled) {
                val dst = RectF(l + 13f, t + 13f, l + size - 13f, t + size - 13f)
                val p = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
                p.alpha = (255 * a).toInt()
                c.drawBitmap(icon, null, dst, p)
            } else {
                Icons.draw(c, Icons.GRID, l + size / 2f, t + size / 2f, 30f, BTheme.alpha(BTheme.INK, a))
            }
        }
        if (showDrawer) {
            val db = RectF(pv.right - 18f - 196f, cy - 38f, pv.right - 18f, cy + 38f)
            BTheme.drawButton(c, db.left, db.top, db.right, db.bottom, "应用抽屉", icon = Icons.GRID, iconSize = 27f, fontSize = 24f, dark = true, radius = 15f)
        }
        BTheme.drawText(c, if (showDock) "实际 Dock 92 px · 预览按比例缩小" else "Dock 已隐藏", pv.right - 18f, pv.top + 27f, 15f, BTheme.INK_3, BTheme.tfMono, Paint.Align.RIGHT)
        contentEnd = drawGroups(c, y0 + gh + 16f, listOf(
            GroupSpec("Dock 选项", "DOCK", listOf(
                RowSpec("显示最近应用 Dock", "在最近任务底部显示最近使用的应用快捷栏", Ctl.Toggle(Prefs.KEY_DOCK_SHOW, true, "显示最近应用 Dock")),
                RowSpec("Dock 图标尺寸", "默认 92 px，越大越容易点按", Ctl.Slider("dock_size_ui", 92, 72, 96, 2, " px", "Dock 图标尺寸")),
                RowSpec("Dock 显示数量", "最多显示的最近使用应用个数", Ctl.Seg(Prefs.KEY_DOCK_COUNT, 7, arrayOf("5 个", "7 个", "9 个"), intArrayOf(5, 7, 9), "Dock 显示数量")),
                RowSpec("正在运行指示点", "Dock 图标右下角显示绿色运行指示点", Ctl.Toggle(Prefs.KEY_DOCK_RUNNING, true, "正在运行指示点")),
                RowSpec("显示应用抽屉入口", "在 Dock 右端显示深色「应用抽屉」按键", Ctl.Toggle(Prefs.KEY_DOCK_DRAWER_ENTRY, true, "显示应用抽屉入口")),
            ))
        ))
    }

    /* ======================= 页 4 应用抽屉 ======================= */

    private fun drawDrawerPage(c: Canvas) {
        val tabs = arrayOf("启动行为", "布局与排序", "启动屏记忆")
        val y0 = drawPageHeader(c, "APP DRAWER", "应用抽屉", "启动方式、布局与启动屏记忆。", tabs)
        when (sub[4]) {
            1 -> contentEnd = drawGroups(c, y0, listOf(
                GroupSpec("布局与排序", "GRID · SORT", listOf(
                    RowSpec("每行图标数", "建议 6 列，每屏可见 3 行并支持滚动", Ctl.Seg(Prefs.KEY_DRAWER_COLS, 6, arrayOf("4 列", "5 列", "6 列"), intArrayOf(4, 5, 6), "每行图标数")),
                    RowSpec("默认排序", "可在抽屉顶栏即时切换", Ctl.Seg(Prefs.KEY_DRAWER_SORT_DEFAULT, 0, arrayOf("最近", "名称", "屏幕"), intArrayOf(0, 1, 2), "默认排序")),
                    RowSpec("显示应用名称", "在图标下方显示应用标签", Ctl.Toggle(Prefs.KEY_DRAWER_SHOW_NAMES, true, "显示应用名称")),
                    RowSpec("显示屏幕筛选标签", "在顶部显示 全部 / 上屏 / 下屏 筛选", Ctl.Toggle(Prefs.KEY_DRAWER_SHOW_FILTERS, true, "显示屏幕筛选标签")),
                    RowSpec("显示应用计数", "显示当前筛选结果数量", Ctl.Toggle(Prefs.KEY_DRAWER_SHOW_COUNT, true, "显示应用计数")),
                ))
            ))
            2 -> contentEnd = drawDrawerMemory(c, y0)
            else -> contentEnd = drawGroups(c, y0, listOf(
                GroupSpec("启动行为", "LAUNCH TARGET", listOf(
                    RowSpec("按应用记住启动屏", "点击图标时按上次记住的屏幕打开", Ctl.Toggle(Prefs.KEY_REMEMBER_SCREEN, true, "按应用记住启动屏")),
                    RowSpec("默认启动屏", "未记住屏幕的应用第一次打开时使用", Ctl.Seg(Prefs.KEY_DEFAULT_SCREEN, 0, arrayOf("上屏", "下屏", "每次询问"), intArrayOf(0, 1, 2), "默认启动屏")),
                    RowSpec("点击角标切换启动屏", "点击图标下方的上屏 / 下屏角标直接切换", Ctl.Toggle(Prefs.KEY_DRAWER_BADGE_TOGGLE, true, "点击角标切换启动屏")),
                    RowSpec("长按选择打开屏幕", "长按图标 0.48 秒弹出上屏 / 下屏选择卡片", Ctl.Toggle(Prefs.KEY_DRAWER_LONG_PRESS, true, "长按选择打开屏幕")),
                    RowSpec("启动后收起抽屉", "打开应用后自动关闭应用抽屉并回到原应用", Ctl.Toggle(Prefs.KEY_DRAWER_CLOSE_ON_LAUNCH, true, "启动后收起抽屉")),
                ))
            ))
        }
    }

    private fun drawDrawerMemory(c: Canvas, y: Float): Float {
        val gl = 376f; val gr = 1248f
        val rows = if (memLoading) 1 else maxOf(1, minOf(6, memApps.size))
        val rowH = 78f
        val gh = 16f + 48f + 124f + 14f + rows * rowH + (rows - 1) * 8f + 16f + 10f
        BTheme.drawLightCard(c, gl, y, gr, y + gh, 16f, border = BTheme.LINE_STRONG, bottomShadow = 2f, softShadow = true)
        BTheme.drawText(c, "01 /", gl + 24f, y + 43f, 16f, BTheme.ACCENT, BTheme.tfMonoBold)
        BTheme.drawText(c, "启动屏记忆", gl + 86f, y + 43f, 30f, BTheme.INK, BTheme.tfSansBold)
        BTheme.drawText(c, "${memApps.size} 个应用", gr - 24f, y + 41f, 16f, BTheme.INK_3, BTheme.tfMono, Paint.Align.RIGHT)
        val rd = RectF(gl + 24f, y + 62f, gr - 24f, y + 62f + 114f)
        BTheme.drawDarkCard(c, rd.left, rd.top, rd.right, rd.bottom, 14f, glow = true)
        var topN = 0
        for (e in memApps) if (e.screen == 0) topN++
        val botN = memApps.size - topN
        BTheme.drawText(c, "REMEMBERED", rd.left + 22f, rd.top + 27f, 12.5f, 0xFF969184.toInt(), BTheme.tfMonoBold, letterSpacing = 0.12f)
        BTheme.drawText(c, memApps.size.toString(), rd.left + 20f, rd.top + 90f, 56f, 0xFFF6F2E8.toInt(), BTheme.tfMonoBold)
        BTheme.drawText(c, "个应用", rd.left + 22f + BTheme.measure(memApps.size.toString(), 56f, BTheme.tfMonoBold) + 8f, rd.top + 88f, 17f, 0xFF969184.toInt(), BTheme.tfSans)
        BTheme.drawText(c, "上屏 $topN · 下屏 $botN", rd.left + 236f, rd.top + 48f, 24f, 0xFFEDE9DE.toInt(), BTheme.tfSansBold)
        val barL = rd.left + 236f; val barR = rd.right - 204f
        BTheme.fillRect(c, barL, rd.top + 66f, barR, rd.top + 78f, 0xFF161613.toInt(), 4f)
        BTheme.strokeRect(c, barL, rd.top + 66f, barR, rd.top + 78f, 0xFF3A3933.toInt(), 4f, 1.5f)
        val frac = if (memApps.isEmpty()) 0.5f else topN.toFloat() / memApps.size
        BTheme.fillRect(c, barL + 2f, rd.top + 68f, barL + 2f + (barR - barL - 4f) * frac, rd.top + 76f, BTheme.ACCENT, 2f)
        val rb = RectF(rd.right - 24f - 164f, rd.top + 32f, rd.right - 24f, rd.top + 90f)
        BTheme.drawButton(c, rb.left, rb.top, rb.right, rb.bottom, "重置记忆", icon = Icons.REFRESH, iconSize = 21f, fontSize = 21f, ghost = false, radius = 11f)
        contentHits.add(Hit(rb.left, rb.top, rb.right, rb.bottom) { openConfirm("重置启动屏记忆？", "将清除全部应用的启动屏记忆，恢复默认：所有应用默认在上屏打开。", "确认重置") {
            appRepo.resetRemembered()
            toast("已重置全部启动屏记忆")
            invalidate()
        } })

        if (memLoading) {
            BTheme.drawText(c, "正在读取应用…", gl + 30f, rd.bottom + 48f, 18f, BTheme.INK_3, BTheme.tfMono)
            return y + gh + 16f
        }
        var ry = rd.bottom + 16f
        val list = memApps.take(6)
        for (i in list.indices) {
            val e = list[i]
            val l = gl + 24f
            val r = gr - 24f
            BTheme.drawLightCard(c, l, ry, r, ry + rowH - 8f, 12f, border = BTheme.LINE_STRONG, bottomShadow = 2f, softShadow = false)
            val ic = RectF(l + 14f, ry + 8f, l + 64f, ry + 58f)
            BTheme.fillRect(c, ic.left, ic.top, ic.right, ic.bottom, e.tint, 12f)
            BTheme.strokeRect(c, ic.left, ic.top, ic.right, ic.bottom, BTheme.LINE_STRONG, 12f, 1.5f)
            val icon = e.icon
            if (icon != null && !icon.isRecycled) {
                val dst = RectF(ic.left + 11f, ic.top + 11f, ic.right - 11f, ic.bottom - 11f)
                c.drawBitmap(icon, null, dst, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
            } else {
                Icons.draw(c, Icons.GRID, ic.centerX(), ic.centerY(), 24f, BTheme.INK)
            }
            BTheme.drawText(c, BTheme.ellipsize(e.label, 440f, 25f, BTheme.tfSansBold), l + 78f, ry + 42f, 25f, BTheme.INK, BTheme.tfSansBold)
            val cur = Prefs.rememberedScreen(context, e.pkg).let { if (it < 0) e.screen else it }
            val segW = 224f
            val segR = r - 14f
            val segL = segR - segW
            val cont = RectF(segL, ry + 8f, segR, ry + 62f)
            val pairs = listOf("上屏" to 0, "下屏" to 1)
            val rects = listOf(RectF(segL + 4f, ry + 12f, segL + 4f + 106f, ry + 58f), RectF(segL + 114f, ry + 12f, segR - 4f, ry + 58f))
            BTheme.drawSegmented(c, pairs, rects, cont, cur, -1, fontSize = 21f, small = true)
            contentHits.add(Hit(rects[0].left, rects[0].top, rects[0].right, rects[0].bottom) {
                appRepo.saveScreen(e, 0); toast("${e.label} · 已记住在${"上屏"}打开"); invalidate()
            })
            contentHits.add(Hit(rects[1].left, rects[1].top, rects[1].right, rects[1].bottom) {
                appRepo.saveScreen(e, 1); toast("${e.label} · 已记住在${"下屏"}打开"); invalidate()
            })
            ry += rowH
        }
        return y + gh + 16f
    }

    /* ======================= 页 5 通知与媒体 ======================= */

    private fun drawNotifs(c: Canvas) {
        val tabs = arrayOf("通知中心", "媒体控制")
        val y0 = drawPageHeader(c, "NOTIFICATIONS & MEDIA", "通知与媒体", "通知中心与常显媒体控制器。", tabs)
        if (sub[5] == 1) {
            contentEnd = drawGroups(c, y0, listOf(
                GroupSpec("媒体控制器", "MEDIA SESSION", listOf(
                    RowSpec("常显媒体卡", "无会话时显示「暂无播放」占位，不留空白", Ctl.Toggle(Prefs.KEY_MEDIA_ALWAYS, true, "常显媒体卡")),
                    RowSpec("进度条可拖动", "在进度条上点按或拖动跳转播放进度", Ctl.Toggle(Prefs.KEY_MEDIA_SEEK, true, "进度条可拖动")),
                    RowSpec("会话选择策略", "自动跳过无元数据的空会话，优先显示正在播放的媒体", Ctl.Seg("media_strategy", 0, arrayOf("优先播放中", "最近活跃"), intArrayOf(0, 1), "会话选择策略")),
                    RowSpec("媒体控制触感反馈", "播放、暂停与切歌时震动 10 ms", Ctl.Toggle("media_haptic", true, "媒体控制触感反馈")),
                ))
            ))
            return
        }
        // 通知页：权限卡片 + 行
        var y = y0
        // 权限卡片
        val granted = permGranted[3]
        BTheme.drawLightCard(c, 376f, y, 1248f, y + 56f, 16f, border = BTheme.LINE_STRONG, bottomShadow = 2f, softShadow = true)
        BTheme.drawText(c, "01 /", 400f, y + 38f, 16f, BTheme.ACCENT, BTheme.tfMonoBold)
        BTheme.drawText(c, "通知中心", 456f, y + 38f, 30f, BTheme.INK, BTheme.tfSansBold)
        BTheme.drawText(c, "通知使用权", 1224f, y + 36f, 16f, BTheme.INK_3, BTheme.tfMono, Paint.Align.RIGHT)
        y += 56f + 14f
        // 权限单卡
        val card = RectF(376f, y, 1248f, y + 112f)
        BTheme.drawLightCard(c, card.left, card.top, card.right, card.bottom, 14f, border = BTheme.LINE_STRONG, bottomShadow = 2f, softShadow = true)
        val ic = RectF(card.left + 18f, card.top + 22f, card.left + 86f, card.top + 90f)
        if (granted) BTheme.drawDarkKey(c, ic.left, ic.top, ic.right, ic.bottom, 14f, primary = false) else {
            BTheme.fillRect(c, ic.left, ic.top, ic.right, ic.bottom, 0xFFEDEAE3.toInt(), 14f); BTheme.strokeRect(c, ic.left, ic.top, ic.right, ic.bottom, BTheme.LINE_STRONG, 14f, 1.5f)
        }
        Icons.draw(c, Icons.AUDIO, ic.centerX(), ic.centerY(), 33f, if (granted) BTheme.ACCENT_2 else BTheme.INK_2)
        BTheme.drawText(c, "通知使用权", ic.right + 16f, card.top + 48f, 27f, BTheme.INK, BTheme.tfSansBold)
        BTheme.drawText(c, "同步通知中心与媒体会话", ic.right + 16f, card.top + 78f, 19f, BTheme.INK_2, BTheme.tfSans)
        val pill = RectF(card.right - 18f - 132f - 14f - 100f, card.centerY() - 19f, card.right - 18f - 132f - 14f, card.centerY() + 19f)
        BTheme.fillRect(c, pill.left, pill.top, pill.right, pill.bottom, if (granted) 0x1A2F9A64 else 0x14FF4B1F, 8f)
        BTheme.strokeRect(c, pill.left, pill.top, pill.right, pill.bottom, if (granted) 0x662F9A64 else 0x66FF4B1F, 8f, 1.5f)
        BTheme.drawText(c, if (granted) "已授权" else "未授权", pill.centerX(), pill.centerY() + 6.5f, 18f, if (granted) 0xFF1F6B45.toInt() else BTheme.ACCENT_DEEP, BTheme.tfSansBold, Paint.Align.CENTER)
        val btn = RectF(card.right - 18f - 132f, card.centerY() - 31f, card.right - 18f, card.centerY() + 31f)
        BTheme.drawButton(c, btn.left, btn.top, btn.right, btn.bottom, if (granted) "查看" else "去开启", fontSize = 23f, radius = 11f)
        contentHits.add(Hit(btn.left, btn.top, btn.right, btn.bottom) { openGuide(3) })
        y += 112f + 16f
        contentEnd = drawGroups(c, y, listOf(
            GroupSpec("通知选项", "NOTIFICATION ACCESS", listOf(
                RowSpec("显示通知内容", "关闭后仅显示应用名称，不显示标题与正文", Ctl.Toggle(Prefs.KEY_NOTIF_SHOW_CONTENT, true, "显示通知内容")),
                RowSpec("最多保留通知", "超出数量时自动移除最早的通知", Ctl.Seg(Prefs.KEY_NOTIF_MAX, 50, arrayOf("20 条", "50 条", "100 条"), intArrayOf(20, 50, 100), "最多保留通知")),
                RowSpec("全部清除前确认", "点击「全部清除」时二次确认，避免误清", Ctl.Toggle(Prefs.KEY_NOTIF_CLEAR_CONFIRM, true, "全部清除前确认")),
                RowSpec("更新数量角标", "通知到达或清除时实时更新「N 条」角标", Ctl.Toggle("notif_badge", true, "更新数量角标")),
            ))), startCounter = 1
        )
    }

    /* ======================= 页 6 录屏 ======================= */

    private fun drawRecord(c: Canvas) {
        val tabs = arrayOf("录制参数", "保存与选项", "参数预览")
        val y0 = drawPageHeader(c, "SCREEN RECORDING", "录屏", "双屏拼接、帧率与音频来源。", tabs)
        when (sub[6]) {
            1 -> contentEnd = drawGroups(c, y0, listOf(
                GroupSpec("保存与选项", "SAVE · OVERLAY", listOf(
                    RowSpec("保存位置", "系统相册与文件管理器可见", Ctl.Pill("Movies/DuoGlide")),
                    RowSpec("麦克风降噪", "抑制风扇与按键噪声（音频含麦克风时生效）", Ctl.Toggle(Prefs.KEY_RECORD_NOISE, true, "麦克风降噪")),
                    RowSpec("悬浮录制胶囊", "录制中显示计时与停止按键，并隐藏手势条", Ctl.Toggle(Prefs.KEY_RECORD_PILL, true, "悬浮录制胶囊")),
                    RowSpec("结束提示音", "开始与停止录制时播放短促提示音", Ctl.Toggle(Prefs.KEY_RECORD_BEEP, true, "结束提示音")),
                ))
            ))
            2 -> contentEnd = drawRecordPreview(c, y0)
            else -> contentEnd = drawGroups(c, y0, listOf(
                GroupSpec("录制参数", "TARGET · FPS · AUDIO", listOf(
                    RowSpec("目标屏幕", "双屏拼接：上屏与下屏合成 2560×960 画布", Ctl.Seg(Prefs.KEY_RECORD_TARGET, 0, arrayOf("双屏拼接", "上屏", "下屏"), intArrayOf(0, 1, 2), "目标屏幕")),
                    RowSpec("帧率", "60 fps 更顺滑；30 fps 文件更小", Ctl.Seg(Prefs.KEY_RECORD_FPS, 60, arrayOf("60 fps", "30 fps"), intArrayOf(60, 30), "帧率")),
                    RowSpec("音频来源", "系统内录捕获游戏声音；麦克风用于解说", Ctl.Seg("record_audio", 0, arrayOf("内录", "麦克风", "内录+麦克风", "静音"), intArrayOf(0, 1, 2, 3), "音频来源")),
                    RowSpec("开始前倒计时", "给双手留出回到游戏的时间", Ctl.Seg(Prefs.KEY_RECORD_COUNTDOWN, 3, arrayOf("关闭", "3 秒", "5 秒"), intArrayOf(0, 3, 5), "开始前倒计时")),
                ))
            ))
        }
    }

    private fun drawRecordPreview(c: Canvas, y: Float): Float {
        val target = prefInt(Prefs.KEY_RECORD_TARGET, 0)
        val fps = prefInt(Prefs.KEY_RECORD_FPS, 60)
        val audio = recordAudioSource()
        val cd = prefInt(Prefs.KEY_RECORD_COUNTDOWN, 3)
        val tName = arrayOf("双屏拼接", "仅上屏", "仅下屏")[target.coerceIn(0, 2)]
        val res = arrayOf("2560 × 960", "1920 × 1080", "1280 × 960")[target.coerceIn(0, 2)]
        val canvasDesc = arrayOf("2560 × 960 拼接画布", "1920 × 1080 主屏画布", "1280 × 960 副屏画布")[target.coerceIn(0, 2)]
        val audioName = arrayOf("内录 48 kHz", "麦克风 48 kHz", "内录 + 麦克风", "静音")[audio.coerceIn(0, 3)]
        val cdName = when (cd) { 0 -> "无倒计时"; 5 -> "5 秒倒计时"; else -> "3 秒倒计时" }

        // 预览卡
        val gl = 376f; val gr = 1248f
        BTheme.drawLightCard(c, gl, y, gr, y + 268f, 16f, border = BTheme.LINE_STRONG, bottomShadow = 2f, softShadow = true)
        BTheme.drawText(c, "01 /", gl + 24f, y + 43f, 16f, BTheme.ACCENT, BTheme.tfMonoBold)
        BTheme.drawText(c, "参数预览", gl + 86f, y + 43f, 30f, BTheme.INK, BTheme.tfSansBold)
        BTheme.drawText(c, "LIVE SUMMARY", gr - 24f, y + 41f, 16f, BTheme.INK_3, BTheme.tfMono, Paint.Align.RIGHT)
        val rr = RectF(gl + 24f, y + 64f, gr - 24f, y + 154f)
        BTheme.drawDarkCard(c, rr.left, rr.top, rr.right, rr.bottom, 14f, glow = true)
        BTheme.drawDarkKey(c, rr.left + 22f, rr.centerY() - 36f, rr.left + 94f, rr.centerY() + 36f, 15f, primary = true)
        Icons.draw(c, Icons.REC, rr.left + 58f, rr.centerY(), 38f, BTheme.ACCENT_INK)
        BTheme.drawText(c, tName, rr.left + 116f, rr.top + 50f, 36f, 0xFFF6F2E8.toInt(), BTheme.tfSansBold)
        BTheme.drawText(c, res, rr.left + 116f + BTheme.measure(tName, 36f, BTheme.tfSansBold) + 14f, rr.top + 48f, 19f, 0xFFFF9B7C.toInt(), BTheme.tfMono)
        BTheme.drawText(c, "$canvasDesc · $fps fps · H.264 · $audioName", rr.left + 116f, rr.top + 80f, 19f, 0xFFA19C8F.toInt(), BTheme.tfMono)
        val b1 = RectF(gl + 24f, y + 172f, gl + 24f + 262f, y + 244f)
        val b2 = RectF(b1.right + 12f, y + 172f, b1.right + 12f + 204f, y + 244f)
        BTheme.drawButton(c, b1.left, b1.top, b1.right, b1.bottom, "预览录屏弹层", icon = Icons.REC, iconSize = 26f, fontSize = 25f, primary = true, radius = 12f)
        BTheme.drawButton(c, b2.left, b2.top, b2.right, b2.bottom, "恢复默认", icon = Icons.REFRESH, iconSize = 24f, fontSize = 25f, ghost = true, radius = 12f)
        contentHits.add(Hit(b1.left, b1.top, b1.right, b1.bottom) { toast("请在控制台主页面点击「录屏」打开弹层") })
        contentHits.add(Hit(b2.left, b2.top, b2.right, b2.bottom) {
            setInt(Prefs.KEY_RECORD_TARGET, 0); setInt(Prefs.KEY_RECORD_FPS, 60); setInt(Prefs.KEY_RECORD_COUNTDOWN, 3)
            setBool(Prefs.KEY_RECORD_INTERNAL, true); setBool(Prefs.KEY_RECORD_MIC, false)
            toast("录屏参数已恢复默认 · 双屏拼接 / 60 fps / 内录 / 3 秒")
            invalidate()
        })
        // 说明
        val gy = y + 268f + 16f
        BTheme.drawLightCard(c, gl, gy, gr, gy + 286f, 16f, border = BTheme.LINE_STRONG, bottomShadow = 2f, softShadow = true)
        BTheme.drawText(c, "02 /", gl + 24f, gy + 43f, 16f, BTheme.ACCENT, BTheme.tfMonoBold)
        BTheme.drawText(c, "说明", gl + 86f, gy + 43f, 30f, BTheme.INK, BTheme.tfSansBold)
        val notes = arrayOf(
            "双屏拼接画布|上屏 1920×1080 与下屏 1280×960 并排合成 2560×960。",
            "音频来源|内录捕获游戏与媒体声音，麦克风用于解说，可同时混入。",
            "保存位置|录像保存在 Movies/DuoGlide，系统相册可见。",
        )
        var ny = gy + 72f
        for (n in notes) {
            val parts = n.split("|")
            BTheme.drawText(c, parts[0], gl + 24f, ny + 25f, 23f, BTheme.INK, BTheme.tfSansBold)
            BTheme.drawText(c, parts[1], gl + 24f, ny + 57f, 20f, BTheme.INK_2, BTheme.tfSans)
            ny += 68f
        }
        return gy + 286f + 16f
    }

    /* ======================= 页 7 色温校准 ======================= */

    private fun drawDisplay(c: Canvas) {
        val y = drawPageHeader(c, "COLOR CALIBRATION", "色温校准", "上屏与下屏分别保存色温、饱和度。", null)
        val colW = (872f - 16f) / 2f
        val cardH = 358f
        // 上屏 / 下屏两列
        for (s in 0 until 2) {
            val l = 376f + s * (colW + 16f)
            BTheme.drawLightCard(c, l, y, l + colW, y + cardH, 16f, border = BTheme.LINE_STRONG, bottomShadow = 2f, softShadow = true)
            BTheme.drawText(c, String.format("%02d /", s + 1), l + 22f, y + 43f, 16f, BTheme.ACCENT, BTheme.tfMonoBold)
            BTheme.drawText(c, if (s == 0) "上屏 · 主屏" else "下屏 · 副屏", l + 82f, y + 43f, 28f, BTheme.INK, BTheme.tfSansBold)
            BTheme.drawText(c, if (s == 0) "1920 × 1080 · 120 Hz" else "1280 × 960", l + colW - 22f, y + 41f, 15f, BTheme.INK_3, BTheme.tfMono, Paint.Align.RIGHT)
            val keyK = if (s == 0) Prefs.KEY_TEMP_UPPER else Prefs.KEY_TEMP_LOWER
            val keyS = if (s == 0) Prefs.KEY_SAT_UPPER else Prefs.KEY_SAT_LOWER
            val defK = if (s == 0) 6500 else 6900
            val defS = if (s == 0) 100 else 96
            val rows = listOf(
                Triple("色温", if (s == 0) "5000K 偏暖 / 6500K 标准 / 7500K 偏冷" else "上下屏面板特性不同，建议分别校准", RectF(l + 22f, y + 68f, l + colW - 22f, y + 212f)),
                Triple("饱和度", if (s == 0) "0% 黑白 / 100% 原始色彩" else "默认 96%，略低于上屏以减少偏色", RectF(l + 22f, y + 212f, l + colW - 22f, y + 346f)),
            )
            for (ri in rows.indices) {
                val rr = rows[ri].third
                if (ri > 0) BTheme.rule(c, rr.left, rr.right, rr.top, BTheme.LINE_SOFT, 1f)
                BTheme.drawText(c, rows[ri].first, rr.left, rr.top + 42f, 27f, BTheme.INK, BTheme.tfSansBold)
                BTheme.drawText(c, BTheme.ellipsize(rows[ri].second, colW - 44f, 19f, BTheme.tfSans), rr.left, rr.top + 71f, 19f, BTheme.INK_2, BTheme.tfSans)
                val key = if (ri == 0) keyK else keyS
                val min = if (ri == 0) 5000 else 0
                val max = if (ri == 0) 7500 else 100
                val step = if (ri == 0) 50 else 1
                val unit = if (ri == 0) "K" else "%"
                val def = if (ri == 0) defK else defS
                val val0 = prefInt(key, def).coerceIn(min, max)
                val cy = rr.top + 118f
                val tl = rr.left; val tr = rr.right - 104f
                BTheme.drawSlider(c, tl, tr, cy, ((val0 - min).toFloat() / (max - min)), trackH = 14f)
                BTheme.drawText(c, "$val0$unit", rr.right, cy + 9f, 27f, BTheme.INK, BTheme.tfMonoBold, Paint.Align.RIGHT)
                sliders.add(SliderSpec(key, min, max, step, tl, tr, cy, { v ->
                    if (key == keyS) applyGlobalSaturation() else toast("色温校准 · 已保存（系统暂仅开放全局饱和度）")
                }))
            }
        }
        val by = y + cardH + 16f
        // 校准说明 + 读数
        val noteW = 540f
        val readL = 376f + noteW + 16f
        val bottomH = 330f
        BTheme.drawLightCard(c, 376f, by, 376f + noteW, by + bottomH, 16f, border = BTheme.LINE_STRONG, bottomShadow = 2f, softShadow = true)
        BTheme.drawText(c, "03 /", 400f, by + 43f, 16f, BTheme.ACCENT, BTheme.tfMonoBold)
        BTheme.drawText(c, "校准说明", 456f, by + 43f, 30f, BTheme.INK, BTheme.tfSansBold)
        val notes = arrayOf(
            "全局饱和度近似|系统仅开放全局饱和度，写入值为上下屏饱和度的平均值。",
            "单屏色温|系统未开放单屏色温写入，数值保存在本机设置，重开后保持。",
            "恢复默认|上屏 6500K · 下屏 6900K · 上屏 100% · 下屏 96%。",
        )
        var ny = by + 72f
        for (i in notes.indices) {
            val parts = notes[i].split("|")
            if (i > 0) BTheme.rule(c, 400f, 376f + noteW - 24f, ny, BTheme.LINE_SOFT, 1f)
            BTheme.drawText(c, parts[0], 400f, ny + 28f, 23f, BTheme.INK, BTheme.tfSansBold)
            val lines = wrap(parts[1], noteW - 48f, 19f, BTheme.tfSans)
            for (li in lines.indices) BTheme.drawText(c, lines[li], 400f, ny + 58f + li * 25f, 19f, BTheme.INK_2, BTheme.tfSans)
            ny += 68f + (lines.size - 1) * 25f
        }
        // 右侧读数
        val rd = RectF(readL, by, 1248f, by + bottomH)
        BTheme.drawDarkCard(c, rd.left, rd.top, rd.right, rd.bottom, 15f, glow = true)
        BTheme.drawCornerScrews(c, rd.left, rd.top, rd.right, rd.bottom, 15f, dark = true, size = 16f)
        val su = prefInt(Prefs.KEY_SAT_UPPER, 100); val sl = prefInt(Prefs.KEY_SAT_LOWER, 96)
        val avg = (su + sl + 1) / 2
        BTheme.drawText(c, "GLOBAL SATURATION · APPROX", rd.left + 22f, rd.top + 30f, 12.5f, 0xFF969184.toInt(), BTheme.tfMonoBold, letterSpacing = 0.06f)
        BTheme.drawText(c, avg.toString(), rd.left + 20f, rd.top + 100f, 62f, 0xFFF6F2E8.toInt(), BTheme.tfMonoBold)
        BTheme.drawText(c, "%", rd.left + 24f + BTheme.measure(avg.toString(), 62f, BTheme.tfMonoBold), rd.top + 98f, 24f, 0xFF969184.toInt(), BTheme.tfMonoBold)
        val capLines = wrap("系统仅支持全局饱和度，写入值为上下屏饱和度平均值。", rd.width() - 44f, 16f, BTheme.tfSans)
        for (i in capLines.indices) BTheme.drawText(c, capLines[i], rd.left + 22f, rd.top + 130f + i * 22f, 16f, 0xFFA19C8F.toInt(), BTheme.tfSans)
        val barL = rd.left + 22f; val barR = rd.right - 22f
        val barY = rd.top + 172f
        BTheme.fillRect(c, barL, barY, barR, barY + 10f, 0xFF161613.toInt(), 4f)
        BTheme.strokeRect(c, barL, barY, barR, barY + 10f, 0xFF3A3933.toInt(), 4f, 1.5f)
        BTheme.fillRect(c, barL + 2f, barY + 2f, barL + 2f + (barR - barL - 4f) * (avg / 100f), barY + 8f, BTheme.ACCENT, 2f)
        BTheme.drawText(c, "上屏 · 主屏", rd.left + 22f, rd.top + 208f, 16f, 0xFF969184.toInt(), BTheme.tfMono)
        BTheme.drawText(c, "${prefInt(Prefs.KEY_TEMP_UPPER, 6500)}K · $su%", rd.right - 22f, rd.top + 208f, 16f, 0xFFEDE9DE.toInt(), BTheme.tfMonoBold, Paint.Align.RIGHT)
        BTheme.drawText(c, "下屏 · 副屏", rd.left + 22f, rd.top + 234f, 16f, 0xFF969184.toInt(), BTheme.tfMono)
        BTheme.drawText(c, "${prefInt(Prefs.KEY_TEMP_LOWER, 6900)}K · $sl%", rd.right - 22f, rd.top + 234f, 16f, 0xFFEDE9DE.toInt(), BTheme.tfMonoBold, Paint.Align.RIGHT)
        val b1 = RectF(rd.left + 22f, rd.bottom - 66f, rd.left + 22f + 150f, rd.bottom - 14f)
        val b2 = RectF(b1.right + 10f, rd.bottom - 66f, rd.right - 22f, rd.bottom - 14f)
        BTheme.drawButton(c, b1.left, b1.top, b1.right, b1.bottom, "恢复默认", fontSize = 20f, ghost = true, radius = 11f)
        BTheme.drawButton(c, b2.left, b2.top, b2.right, b2.bottom, "保存", icon = Icons.CHECK, iconSize = 20f, fontSize = 20f, primary = true, radius = 11f)
        contentHits.add(Hit(b1.left, b1.top, b1.right, b1.bottom) {
            setInt(Prefs.KEY_TEMP_UPPER, 6500); setInt(Prefs.KEY_TEMP_LOWER, 6900); setInt(Prefs.KEY_SAT_UPPER, 100); setInt(Prefs.KEY_SAT_LOWER, 96)
            Shell.exec("cmd color_display set-saturation 100") { }
            toast("色温校准已恢复默认（演示）")
            invalidate()
        })
        contentHits.add(Hit(b2.left, b2.top, b2.right, b2.bottom) {
            applyGlobalSaturation()
            toast("显示校准已保存到本机（演示）")
        })
        contentEnd = by + bottomH
    }

    private fun applyGlobalSaturation() {
        val avg = (prefInt(Prefs.KEY_SAT_UPPER, 100) + prefInt(Prefs.KEY_SAT_LOWER, 96) + 1) / 2
        Shell.exec("cmd color_display set-saturation ${avg.coerceIn(0, 100)}") { }
    }

    /* ======================= 页 8 关于与调试 ======================= */

    private fun drawAbout(c: Canvas) {
        val tabs = arrayOf("关于本机", "权限与数据", "重置")
        val y0 = drawPageHeader(c, "ABOUT & DIAGNOSTICS", "关于与调试", "版本、权限、数据与重置。", tabs)
        when (sub[8]) {
            1 -> {
                var y = y0
                // 权限 2x2
                val cardW = (824f - 14f) / 2f
                val cardH = 152f
                BTheme.drawLightCard(c, 376f, y, 1248f, y + 52f + cardH * 2 + 14f + 24f, 16f, border = BTheme.LINE_STRONG, bottomShadow = 2f, softShadow = true)
                BTheme.drawText(c, "01 /", 400f, y + 42f, 16f, BTheme.ACCENT, BTheme.tfMonoBold)
                BTheme.drawText(c, "权限与运行状态", 456f, y + 42f, 30f, BTheme.INK, BTheme.tfSansBold)
                for (i in 0 until 4) {
                    val col = i % 2; val row = i / 2
                    val cl = 400f + col * (cardW + 14f); val ct = y + 64f + row * (cardH + 14f)
                    val granted = permGranted[i]
                    BTheme.drawLightCard(c, cl, ct, cl + cardW, ct + cardH, 14f, border = BTheme.LINE_STRONG, bottomShadow = 2f, softShadow = false)
                    val ic = RectF(cl + 16f, ct + 16f, cl + 72f, ct + 72f)
                    if (granted) BTheme.drawDarkKey(c, ic.left, ic.top, ic.right, ic.bottom, 13f, primary = false) else {
                        BTheme.fillRect(c, ic.left, ic.top, ic.right, ic.bottom, 0xFFEDEAE3.toInt(), 13f); BTheme.strokeRect(c, ic.left, ic.top, ic.right, ic.bottom, BTheme.LINE_STRONG, 13f, 1.5f)
                    }
                    Icons.draw(c, PERM_ICONS[i], ic.centerX(), ic.centerY(), 28f, if (granted) BTheme.ACCENT_2 else BTheme.INK_2)
                    BTheme.drawText(c, PERM_NAMES[i], cl + 84f, ct + 42f, 26f, BTheme.INK, BTheme.tfSansBold)
                    BTheme.drawText(c, BTheme.ellipsize(PERM_DESCS[i], cardW - 108f, 18f, BTheme.tfSans), cl + 84f, ct + 70f, 18f, BTheme.INK_2, BTheme.tfSans)
                    BTheme.rule(c, cl + 16f, cl + cardW - 16f, ct + 90f, BTheme.LINE_SOFT, 1f)
                    val pill = RectF(cl + 16f, ct + 102f, cl + 112f, ct + 138f)
                    BTheme.fillRect(c, pill.left, pill.top, pill.right, pill.bottom, if (granted) 0x1A2F9A64 else 0x14FF4B1F, 8f)
                    BTheme.strokeRect(c, pill.left, pill.top, pill.right, pill.bottom, if (granted) 0x662F9A64 else 0x66FF4B1F, 8f, 1.5f)
                    BTheme.drawText(c, if (granted) "已授权" else "未授权", pill.centerX(), pill.centerY() + 6.5f, 18f, if (granted) 0xFF1F6B45.toInt() else BTheme.ACCENT_DEEP, BTheme.tfSansBold, Paint.Align.CENTER)
                    val btn = RectF(cl + cardW - 16f - 124f, ct + 96f, cl + cardW - 16f, ct + 144f)
                    BTheme.drawButton(c, btn.left, btn.top, btn.right, btn.bottom, if (granted) "查看" else "去开启", fontSize = 22f, radius = 11f)
                    val idx = i
                    contentHits.add(Hit(btn.left, btn.top, btn.right, btn.bottom) { openGuide(PERM_STEPS[idx]) })
                }
                y += 52f + cardH * 2 + 14f + 40f
                val endY = drawGroups(c, y, listOf(
                    GroupSpec("数据与隐私", "LOCAL-FIRST", listOf(
                        RowSpec("全部数据保存在本机", "设置保存在 SharedPreferences；通知与媒体信息仅在内存中读取，不落盘、不上传。", Ctl.Pill("本地存储")),
                        RowSpec("无网络权限", "APK 不声明 INTERNET 权限，不含统计、广告或远程配置。", Ctl.Pill("无 INTERNET")),
                    ))
                ), startCounter = 1)
                // 三个操作按钮（对应 HTML「重新运行引导 / 导出诊断信息 / 系统设置」）
                val labels = arrayOf("重新运行引导", "导出诊断信息", "系统设置")
                val icons = intArrayOf(Icons.HAND, Icons.MARK, Icons.GEAR)
                var bx = 376f
                for (i in 0 until 3) {
                    val bw = maxOf(195f, BTheme.measure(labels[i], 23f, BTheme.tfSansBold) + 28f + 24f + 9f + 44f)
                    val r = RectF(bx, endY, bx + bw, endY + 68f)
                    BTheme.drawButton(c, r.left, r.top, r.right, r.bottom, labels[i], icon = icons[i], iconSize = 25f, fontSize = 23f, ghost = true, radius = 12f)
                    when (i) {
                        0 -> contentHits.add(Hit(r.left, r.top, r.right, r.bottom) { openGuide(0) })
                        1 -> contentHits.add(Hit(r.left, r.top, r.right, r.bottom) { toast("诊断信息已复制到剪贴板（演示）· 版本 / 权限 / 设置摘要") })
                        else -> contentHits.add(Hit(r.left, r.top, r.right, r.bottom) {
                            runCatching { activity?.startActivity(Intent(Settings.ACTION_SETTINGS)) }.onFailure { toast("无法打开系统设置") }
                        })
                    }
                    bx += bw + 12f
                }
                contentEnd = endY + 68f
            }
            2 -> {
                val l = 376f; val r = 1248f
                BTheme.drawLightCard(c, l, y0, r, y0 + 330f, 16f, border = BTheme.LINE_STRONG, bottomShadow = 2f, softShadow = true)
                BTheme.drawText(c, "01 /", l + 24f, y0 + 43f, 16f, BTheme.ACCENT, BTheme.tfMonoBold)
                BTheme.drawText(c, "重置全部设置", l + 86f, y0 + 43f, 30f, BTheme.INK, BTheme.tfSansBold)
                BTheme.drawText(c, "DANGER ZONE", r - 24f, y0 + 41f, 16f, BTheme.INK_3, BTheme.tfMono, Paint.Align.RIGHT)
                BTheme.drawText(c, "恢复初始状态", l + 24f, y0 + 112f, 28f, BTheme.INK, BTheme.tfSansBold)
                val descLines = wrap("所有开关、滑块、磁贴、启动屏记忆、色温校准与模拟权限都会恢复到初始值，此操作不可撤销。", 790f, 20f, BTheme.tfSans)
                for (li in descLines.indices) BTheme.drawText(c, descLines[li], l + 24f, y0 + 150f + li * 28f, 20f, BTheme.INK_2, BTheme.tfSans)
                val b = RectF(l + 24f, y0 + 218f, l + 24f + 300f, y0 + 292f)
                BTheme.drawDarkKey(c, b.left, b.top, b.right, b.bottom, 12f, primary = true)
                BTheme.fillRect(c, b.left, b.top + 2f, b.right, b.bottom, 0xFFC93024.toInt(), 12f)
                BTheme.fillRect(c, b.left + 2f, b.top + 4f, b.right - 2f, b.top + 30f, 0x33FFFFFF, 10f)
                BTheme.fillRect(c, b.left, b.bottom - 30f, b.right, b.bottom, 0xFFB3271C.toInt(), 10f)
                BTheme.fillRect(c, b.left + 2f, b.top + 2f, b.right - 2f, b.top + 6f, 0x40FFFFFF, 3f)
                BTheme.iconLabel(c, Icons.REFRESH, "重置全部设置", b.left + 34f, b.centerY() + 9f, 26f, 25f, BTheme.ACCENT_INK)
                contentHits.add(Hit(b.left, b.top, b.right, b.bottom) {
                    openConfirm("重置全部设置？", "所有开关、滑块、磁贴显示、启动屏记忆、色温校准与模拟权限都会恢复到初始状态，此操作不可撤销。", "重置全部设置") {
                        Prefs.clearAll(context)
                        loadTiles(); refreshPermissions()
                        toast("已重置全部设置 · 恢复初始状态（演示）")
                        invalidate()
                    }
                })
                contentEnd = y0 + 330f
            }
            else -> {
                val l = 376f; val r = 1248f
                val rows = listOf(
                    "应用名称" to "DuoGlide · com.sour.duoglide",
                    "当前版本" to "v0.6.0 · 方向 B 钛银仪表",
                    "构建日期" to "2026-12-22 · debug",
                    "安装包体积" to "≈ 680 KB（上限 2 MB）",
                    "运行内存 PSS" to "≈ 42 MB 冷启 / ≈ 68 MB 面板展开",
                    "目标设备" to "Retroid Pocket Duo · 1280×960 @120Hz",
                    "网络权限" to "无 INTERNET 权限 · 完全本地",
                )
                val gh = 16f + 48f + rows.size * 72f + 8f
                BTheme.drawLightCard(c, l, y0, r, y0 + gh, 16f, border = BTheme.LINE_STRONG, bottomShadow = 2f, softShadow = true)
                BTheme.drawText(c, "01 /", l + 24f, y0 + 43f, 16f, BTheme.ACCENT, BTheme.tfMonoBold)
                BTheme.drawText(c, "版本与构建", l + 86f, y0 + 43f, 30f, BTheme.INK, BTheme.tfSansBold)
                BTheme.drawText(c, "ABOUT DUOGLIDE", r - 24f, y0 + 41f, 16f, BTheme.INK_3, BTheme.tfMono, Paint.Align.RIGHT)
                var ry = y0 + 64f
                for (i in rows.indices) {
                    if (i > 0) BTheme.rule(c, l + 24f, r - 24f, ry, BTheme.LINE_SOFT, 1f)
                    BTheme.drawText(c, rows[i].first, l + 24f, ry + 45f, 24f, BTheme.INK_2, BTheme.tfSans)
                    BTheme.drawText(c, rows[i].second, r - 24f, ry + 45f, 21f, BTheme.INK, BTheme.tfMonoBold, Paint.Align.RIGHT)
                    ry += 72f
                }
                contentEnd = y0 + gh
            }
        }
    }

    /* ======================= 提示 / 确认 / 引导 ======================= */

    private fun drawToast(c: Canvas, text: String) {
        val size = 25f
        val tw = BTheme.measure(text, size, BTheme.tfSansBold)
        val boxW = (tw + 60f).coerceAtMost(1040f)
        val x = (1280f - boxW) / 2f
        val y = 960f - 40f - 74f
        BTheme.fillRect(c, x + 1f, y + 4f, x + boxW + 1f, y + 79f, BTheme.INK, 12f, 0.3f)
        BTheme.fillRect(c, x, y, x + boxW, y + 74f, 0xFF1F1F1B.toInt(), 12f)
        BTheme.strokeRect(c, x, y, x + boxW, y + 74f, 0xFF11110E.toInt(), 12f, 1.5f)
        BTheme.fillRect(c, x, y + 1f, x + 6f, y + 73f, BTheme.ACCENT, 3f)
        BTheme.drawText(c, BTheme.ellipsize(text, boxW - 60f, size, BTheme.tfSansBold), x + 30f, y + 46f, size, BTheme.IVORY, BTheme.tfSansBold)
    }

    private fun openConfirm(title: String, desc: String, okText: String, onOk: () -> Unit) {
        confirmTitle = title; confirmDesc = desc; confirmOkText = okText; confirmOnOk = onOk
        confirmOpen = true
        invalidate()
    }

    private fun handleConfirmTap(x: Float, y: Float) {
        val card = RectF(300f, 310f, 980f, 650f)
        val ok = RectF(card.right - 30f - 190f, card.bottom - 26f - 70f, card.right - 30f, card.bottom - 26f)
        val cancel = RectF(ok.left - 12f - 136f, ok.top, ok.left - 12f, ok.bottom)
        if (ok.contains(x, y)) {
            val fn = confirmOnOk
            confirmOpen = false; confirmOnOk = null; invalidate()
            fn?.invoke()
        } else if (cancel.contains(x, y) || !card.contains(x, y)) {
            confirmOpen = false; confirmOnOk = null; invalidate()
        }
    }

    private fun drawConfirm(c: Canvas) {
        BTheme.fillRect(c, 0f, 0f, 1280f, 960f, BTheme.INK, 0f, 0.58f)
        val card = RectF(300f, 310f, 980f, 650f)
        BTheme.drawLightCard(c, card.left, card.top, card.right, card.bottom, 20f, border = BTheme.LINE_STRONG, bottomShadow = 4f, softShadow = true)
        BTheme.drawCornerScrews(c, card.left, card.top, card.right, card.bottom, 15f, dark = false, size = 16f)
        val ic = RectF(card.left + 32f, card.top + 28f, card.left + 96f, card.top + 92f)
        BTheme.fillRect(c, ic.left, ic.top, ic.right, ic.bottom, 0x1AE23A2E, 15f)
        BTheme.strokeRect(c, ic.left, ic.top, ic.right, ic.bottom, 0x59E23A2E, 15f, 1.5f)
        Icons.draw(c, Icons.REFRESH, ic.centerX(), ic.centerY(), 33f, BTheme.RED)
        BTheme.drawText(c, confirmTitle, card.left + 32f, card.top + 142f, 38f, BTheme.INK, BTheme.tfSansBold)
        val lines = wrap(confirmDesc, card.width() - 64f, 22f, BTheme.tfSans)
        for (i in lines.indices) BTheme.drawText(c, lines[i], card.left + 32f, card.top + 184f + i * 32f, 22f, BTheme.INK_2, BTheme.tfSans)
        val ok = RectF(card.right - 30f - 190f, card.bottom - 26f - 70f, card.right - 30f, card.bottom - 26f)
        val cancel = RectF(ok.left - 12f - 136f, ok.top, ok.left - 12f, ok.bottom)
        BTheme.drawButton(c, cancel.left, cancel.top, cancel.right, cancel.bottom, "取消", fontSize = 24f, ghost = false, radius = 12f)
        // 危险按钮（红）
        BTheme.drawDarkKey(c, ok.left, ok.top, ok.right, ok.bottom, 12f, primary = true)
        BTheme.fillRect(c, ok.left, ok.top, ok.right, ok.bottom, 0xFFC93024.toInt(), 12f)
        BTheme.fillRect(c, ok.left + 2f, ok.top + 2f, ok.right - 2f, ok.top + 30f, 0x33FFFFFF, 10f)
        BTheme.drawText(c, confirmOkText, ok.centerX(), ok.centerY() + 8.5f, 24f, BTheme.ACCENT_INK, BTheme.tfSansBold, Paint.Align.CENTER)
    }

    /* 引导弹层（5 步） */
    private class GuideStep(
        val kind: Int, // 0 perm / 1 gestures
        val perm: Int,
        val eyebrow: String,
        val sideCap: String,
        val title: String,
        val desc: String,
        val list: Array<String>,
        val icon: Int,
    )

    private val GUIDE = arrayOf(
        GuideStep(0, 0, "STEP 01 / 05 · OVERLAY", "SYSTEM OVERLAY · 悬浮层", "允许显示在其他应用上层",
            "DuoGlide 以悬浮层形式绘制性能控制台、最近任务和应用抽屉；没有此权限无法在游戏上方显示。",
            arrayOf(
                "设置 → 应用 → DuoGlide → 显示在其他应用上层",
                "开启开关后返回本引导，授权状态会自动更新",
                "权限仅用于本应用在下屏绘制的悬浮控制面板",
            ), Icons.LAYERS),
        GuideStep(0, 1, "STEP 02 / 05 · ACCESSIBILITY", "GESTURE ENGINE · 手势识别", "开启无障碍服务",
            "用于识别手势区域、最近任务与前台应用；不读取键盘输入内容，也不收集任何文本。",
            arrayOf(
                "打开系统设置 → 无障碍 → 已下载的服务",
                "找到「DuoGlide 下屏手势」并开启服务",
                "保持服务常驻，控制台才能随时从顶部呼出",
            ), Icons.FOCUS),
        GuideStep(0, 2, "STEP 03 / 05 · SHIZUKU", "SYSTEM BRIDGE · 免 Root", "授予 Shizuku 权限",
            "Shizuku 让 DuoGlide 无需 Root 调用系统级接口：性能模式、风扇、刷新率、亮度与音量。",
            arrayOf(
                "启动 Shizuku 应用并完成无线调试配对",
                "回到 DuoGlide 本页，点击下方「去授权」",
                "授权仅通过本机 Binder 通信，不联网、不上传",
            ), Icons.BOLT),
        GuideStep(0, 3, "STEP 04 / 05 · NOTIFICATIONS", "NOTIFICATION · 通知", "开启通知使用权",
            "同步通知中心与媒体会话；所有通知只在内存中处理，不写入存储、不上传云端。",
            arrayOf(
                "设置 → 通知 → 设备与应用程序通知 → DuoGlide",
                "开启「允许访问通知」",
                "返回控制台右滑进入通知中心，即可查看与清除通知",
            ), Icons.AUDIO),
        GuideStep(1, -1, "STEP 05 / 05 · GESTURES", "GESTURE MAP · 四步上手", "四步上手控制台",
            "所有页面都围绕下屏手势展开；顶部页码导航也可以直接点选页面。",
            arrayOf(), Icons.HAND),
    )

    private fun openGuide(index: Int) {
        guideStep = index.coerceIn(0, GUIDE.size - 1)
        guideOpen = true
        invalidate()
    }

    private fun guideCard() = RectF(200f, 166f, 1080f, 776f)
    private fun guideNextLabel(): String = if (guideStep == GUIDE.size - 1) "完成并进入控制台" else "下一步"
    private fun guideNextRect(): RectF {
        val w = maxOf(170f, BTheme.measure(guideNextLabel(), 23f, BTheme.tfSansBold) + 54f)
        return RectF(1080f - 30f - w, 776f - 22f - 68f, 1080f - 30f, 776f - 22f)
    }
    private fun guideGrantRect(): RectF {
        val n = guideNextRect()
        val w = maxOf(170f, BTheme.measure("去授权", 23f, BTheme.tfSansBold) + 54f)
        return RectF(n.left - 12f - w, n.top, n.left - 12f, n.bottom)
    }
    private fun guidePrevRect() = RectF(200f + 250f + 30f, 776f - 22f - 68f, 200f + 250f + 30f + 146f, 776f - 22f)

    private fun handleGuideTap(x: Float, y: Float) {
        val card = guideCard()
        if (!card.contains(x, y)) { guideOpen = false; invalidate(); return }
        if (x < 446f) {
            // 左侧进度点
            val dotsStart = 224f
            val dotsY = 738f
            if (y in 700f..770f) {
                for (i in GUIDE.indices) {
                    val dx = dotsStart + i * 30f
                    if (x in dx..dx + 26f) { guideStep = i; invalidate(); return }
                }
            }
            return
        }
        if (guideNextRect().contains(x, y)) {
            if (guideStep < GUIDE.size - 1) { guideStep++; invalidate() }
            else { guideOpen = false; invalidate(); toast("引导完成 · 所有页面已就绪，返回控制台开始使用（演示）") }
        } else if (guidePrevRect().contains(x, y)) {
            if (guideStep > 0) { guideStep--; invalidate() }
        } else if (GUIDE[guideStep].kind == 0 && guideGrantRect().contains(x, y)) {
            performPermissionAction(guideStep)
        } else if (x >= card.right - 30f - 56f && x <= card.right - 30f && y >= card.top + 24f && y <= card.top + 24f + 56f) {
            guideOpen = false; invalidate()
        }
    }

    private fun performPermissionAction(step: Int) {
        val act = activity
        when (step) {
            0 -> {
                runCatching {
                    act?.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")))
                }.onFailure { toast("无法打开悬浮窗设置") }
            }
            1 -> runCatching { act?.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }.onFailure { toast("无法打开无障碍设置") }
            2 -> {
                val alive = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
                if (!alive) {
                    val launch = context.packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
                    if (launch != null) runCatching { context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure { toast("未安装 Shizuku") }
                    else toast("未安装 Shizuku")
                } else {
                    val granted = runCatching { Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED }.getOrDefault(false)
                    if (!granted) runCatching { Shizuku.requestPermission(1002) }.onFailure { toast("申请 Shizuku 权限失败") }
                    else toast("Shizuku · 已授权")
                }
            }
            else -> {
                NotificationStore.requestGrant(context, displayId()) { granted ->
                    handler.post {
                        refreshPermissions()
                        toast(if (granted) "已授予通知使用权" else "请在系统设置中开启通知使用权")
                        invalidate()
                    }
                }
            }
        }
    }

    private fun drawGuide(c: Canvas) {
        BTheme.fillRect(c, 0f, 0f, 1280f, 960f, BTheme.INK, 0f, 0.58f)
        val card = guideCard()
        BTheme.drawLightCard(c, card.left, card.top, card.right, card.bottom, 18f, border = BTheme.LINE_STRONG, bottomShadow = 4f, softShadow = true)
        val step = GUIDE[guideStep]
        // 左侧深色面板
        val sl = RectF(card.left, card.top, card.left + 246f, card.bottom)
        c.save()
        val clip = android.graphics.Path()
        clip.addRoundRect(card.left, card.top, card.left + 246f + 18f, card.bottom, 18f, 18f, android.graphics.Path.Direction.CW)
        // 只保留左侧圆角：用矩形裁切近似
        clip.reset()
        clip.addRoundRect(sl.left, sl.top, sl.right + 18f, sl.bottom, 18f, 18f, android.graphics.Path.Direction.CW)
        c.clipPath(clip)
        BTheme.drawDarkSurface(c, sl.left, sl.top, sl.right, sl.bottom, gradient = true)
        c.restore()
        BTheme.fillRect(c, sl.right, sl.top, sl.right + 1.5f, sl.bottom, BTheme.LINE_STRONG)
        BTheme.drawText(c, "SETUP GUIDE", sl.left + 22f, sl.top + 30f, 14f, 0xFF938F83.toInt(), BTheme.tfMonoBold, letterSpacing = 0.12f)
        BTheme.drawText(c, String.format("%02d", guideStep + 1), sl.left + 20f, sl.top + 136f, 88f, 0xFFF6F2E8.toInt(), BTheme.tfMonoBold)
        BTheme.drawDarkKey(c, sl.left + 22f, sl.top + 172f, sl.left + 106f, sl.top + 256f, 18f, primary = false)
        Icons.draw(c, step.icon, sl.left + 64f, sl.top + 214f, 44f, BTheme.ACCENT_2)
        BTheme.drawText(c, BTheme.ellipsize(step.sideCap, sl.width() - 40f, 14.5f, BTheme.tfMono), sl.left + 22f, sl.top + 290f, 14.5f, 0xFF969184.toInt(), BTheme.tfMono)
        BTheme.drawText(c, "步骤 ${guideStep + 1} / ${GUIDE.size}", sl.left + 22f, sl.bottom - 48f, 16f, 0xFF9C978B.toInt(), BTheme.tfMono, letterSpacing = 0.06f)
        for (i in GUIDE.indices) {
            val dx = sl.left + 22f + i * 30f
            val dy = sl.bottom - 34f
            val on = i == guideStep
            val done = i < guideStep
            BTheme.fillRect(c, dx, dy, dx + (if (on) 38f else 26f), dy + 8f, if (on) BTheme.ACCENT else if (done) 0xFF7A5A4B.toInt() else 0xFF34332D.toInt(), 3f)
        }

        // 右侧主区
        val ml = sl.right + 30f
        val mr = card.right - 30f
        BTheme.drawText(c, step.eyebrow, ml, card.top + 36f, 15f, BTheme.INK_2, BTheme.tfMono, letterSpacing = 0.12f)
        BTheme.drawText(c, step.title, ml, card.top + 88f, 40f, BTheme.INK, BTheme.tfSansBold)
        BTheme.drawIconBtn(c, card.right - 30f - 56f, card.top + 24f, 56f, Icons.CLOSE, 25f, dark = true)
        val descLines = wrap(step.desc, mr - ml, 22f, BTheme.tfSans)
        for (i in descLines.indices) BTheme.drawText(c, descLines[i], ml, card.top + 136f + i * 33f, 22f, BTheme.INK_2, BTheme.tfSans)
        var y = card.top + 136f + descLines.size * 33f + 14f
        if (step.kind == 0) {
            for (i in step.list.indices) {
                val r = RectF(ml, y, mr, y + 64f)
                BTheme.drawLightCard(c, r.left, r.top, r.right, r.bottom, 12f, border = BTheme.LINE_STRONG, bottomShadow = 2f, softShadow = false)
                val num = String.format("%02d", i + 1)
                BTheme.fillRect(c, r.left + 14f, r.top + 15f, r.left + 46f, r.top + 47f, 0x1AFF4B1F, 7f)
                BTheme.strokeRect(c, r.left + 14f, r.top + 15f, r.left + 46f, r.top + 47f, 0x59FF4B1F, 7f, 1.2f)
                BTheme.drawText(c, num, r.left + 30f, r.top + 38f, 15f, BTheme.ACCENT_DEEP, BTheme.tfMonoBold, Paint.Align.CENTER)
                BTheme.drawText(c, BTheme.ellipsize(step.list[i], r.width() - 74f, 20f, BTheme.tfSansBold), r.left + 60f, r.top + 40f, 20f, BTheme.INK, BTheme.tfSansBold)
                y += 74f
            }
            // 权限状态条
            val granted = permGranted[step.perm]
            val pr = RectF(ml, y + 4f, mr, y + 74f)
            BTheme.drawLightCard(c, pr.left, pr.top, pr.right, pr.bottom, 12f, border = BTheme.LINE_STRONG, bottomShadow = 2f, softShadow = false)
            val pill = RectF(pr.left + 16f, pr.centerY() - 19f, pr.left + 110f, pr.centerY() + 19f)
            BTheme.fillRect(c, pill.left, pill.top, pill.right, pill.bottom, if (granted) 0x1A2F9A64 else 0x14FF4B1F, 8f)
            BTheme.strokeRect(c, pill.left, pill.top, pill.right, pill.bottom, if (granted) 0x662F9A64 else 0x66FF4B1F, 8f, 1.5f)
            BTheme.drawText(c, if (granted) "已授权" else "未授权", pill.centerX(), pill.centerY() + 6.5f, 18f, if (granted) 0xFF1F6B45.toInt() else BTheme.ACCENT_DEEP, BTheme.tfSansBold, Paint.Align.CENTER)
            BTheme.drawText(c, BTheme.ellipsize(if (granted) "「${PERM_NAMES[step.perm]}」已开启，可以继续下一步。" else "请按上方步骤开启，或点击右侧按钮授权。", mr - pill.right - 28f, 19f, BTheme.tfSans), pill.right + 14f, pr.centerY() + 7f, 19f, BTheme.INK_2, BTheme.tfSans)
        } else {
            val gestures = arrayOf(
                Triple("顶部下拉", "呼出性能控制台", Icons.DOWNLOAD),
                Triple("左滑", "进入全部控制标签页", Icons.BACK),
                Triple("右滑", "进入通知中心", Icons.BACK),
                Triple("底部按住 0.38s", "最近任务 + Dock", Icons.HAND),
            )
            val gw = (mr - ml - 12f) / 2f
            for (i in gestures.indices) {
                val g = gestures[i]
                val col = i % 2; val row = i / 2
                val r = RectF(ml + col * (gw + 12f), y + row * 100f, ml + col * (gw + 12f) + gw, y + row * 100f + 88f)
                BTheme.drawLightCard(c, r.left, r.top, r.right, r.bottom, 12f, border = BTheme.LINE_STRONG, bottomShadow = 2f, softShadow = false)
                BTheme.drawDarkKey(c, r.left + 14f, r.centerY() - 26f, r.left + 66f, r.centerY() + 26f, 12f, primary = false)
                Icons.draw(c, g.third, r.left + 40f, r.centerY(), 27f, BTheme.ACCENT_2)
                BTheme.drawText(c, g.first, r.left + 80f, r.centerY() - 2f, 23f, BTheme.INK, BTheme.tfSansBold)
                BTheme.drawText(c, g.second, r.left + 80f, r.centerY() + 25f, 18f, BTheme.INK_2, BTheme.tfSans)
            }
            val tip = RectF(ml, y + 2 * 100f + 12f, mr, y + 2 * 100f + 12f + 60f)
            BTheme.drawDarkCard(c, tip.left, tip.top, tip.right, tip.bottom, 11f, glow = false)
            val tag = RectF(tip.left + 14f, tip.centerY() - 13f, tip.left + 74f, tip.centerY() + 13f)
            BTheme.fillRect(c, tag.left, tag.top, tag.right, tag.bottom, 0x24FF4B1F, 5f)
            BTheme.strokeRect(c, tag.left, tag.top, tag.right, tag.bottom, 0x66FF4B1F, 5f, 1.2f)
            BTheme.drawText(c, "LOCAL", tag.centerX(), tag.centerY() + 5f, 13.5f, 0xFFFF9B7C.toInt(), BTheme.tfMonoBold, Paint.Align.CENTER)
            BTheme.drawText(c, "无 INTERNET 权限 · 设置仅存本机 · 收起后零后台轮询", tag.right + 12f, tip.centerY() + 7f, 18f, 0xFFD6D2C7.toInt(), BTheme.tfSans)
        }

        // 底部按钮
        val prev = guidePrevRect()
        val next = guideNextRect()
        val grant = guideGrantRect()
        BTheme.drawButton(c, prev.left, prev.top, prev.right, prev.bottom, "上一步", icon = Icons.BACK, iconSize = 23f, fontSize = 23f, ghost = false, enabled = guideStep > 0, radius = 12f)
        if (step.kind == 0) {
            val granted = permGranted[step.perm]
            if (granted) {
                BTheme.drawButton(c, grant.left, grant.top, grant.right, grant.bottom, "已授权", icon = Icons.CHECK, iconSize = 23f, fontSize = 23f, enabled = false, radius = 12f)
            } else {
                BTheme.drawButton(c, grant.left, grant.top, grant.right, grant.bottom, "去授权", fontSize = 23f, primary = true, radius = 12f)
            }
        }
        BTheme.drawButton(c, next.left, next.top, next.right, next.bottom, guideNextLabel(), fontSize = 23f, primary = true, radius = 12f)
        BTheme.rule(c, ml, mr, next.top - 16f, BTheme.LINE_SOFT, 1f)
    }

    private companion object {
        val PERM_NAMES = arrayOf("悬浮窗权限", "无障碍服务", "Shizuku 授权", "通知使用权")
        val PERM_DESCS = arrayOf("显示控制台、最近任务与应用抽屉", "手势区域识别与前台窗口判断", "性能、风扇、刷新率与亮度音量", "同步通知中心与媒体会话")
        val PERM_ICONS = intArrayOf(Icons.LAYERS, Icons.FOCUS, Icons.BOLT, Icons.AUDIO)
        val PERM_STEPS = intArrayOf(0, 1, 2, 3)
    }
}
