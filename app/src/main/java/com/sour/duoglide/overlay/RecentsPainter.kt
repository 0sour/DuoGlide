package com.sour.duoglide.overlay

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import com.sour.duoglide.core.anim.MotionMath
import com.sour.duoglide.core.apps.AppEntry
import com.sour.duoglide.core.layout.RecentsMetrics
import kotlin.math.abs

/**
 * 最近任务 / 应用抽屉共用的 M3 绘制引擎。
 *
 * 两个面板共享同一个 [M3Theme] 实例：任何一处调用 `syncTheme(paletteId, dark)` 后，
 * 最近任务与应用抽屉同时切到新配色 —— 不会出现「一半翡翠一半钴蓝」的割裂，
 * 也避免了两套渐变 Shader 重复重建。
 */
internal val overlayM3 = M3Theme()

/**
 * 最近任务中心自绘（Android 16 Material 3 Expressive，1:1 对照 `原型/性能检测台/recents.html`）。
 *
 * 结构：顶栏（48 品牌标 + 32px 标题 + 20px 计数副标题 / 应用抽屉 · 全部关闭 · 主题 · ✕）
 * → 居中放大轮播（**500×548** · 圆角 34 · 2.5px 主色描边的选中卡）→ 页脚翻页按钮 +
 * 变长胶囊指示点 → 最近应用 Dock（**96** 高 · 圆角 34）。
 *
 * ## 零分配
 * `draw()` 内不创建 Paint / RectF / Path / 渐变 / 数组，也不做 `String.format` 或逐帧拼接；
 * 所有会截断的字符串（应用名、元信息、FPS 胶囊、首字图标、计数副标题）都按卡片下标缓存，
 * 只有内容真正变化时才重建一次。
 *
 * ## 动效
 * 指示胶囊宽度 / 颜色、主卡操作条透明度、卡片舞台视差缩放三者全部由连续状态
 * （`selPos` / `pose.d` / `openProgress`）直接算出 —— 纯数学插值，零额外动画对象。
 */
class RecentsPainter {

    /** 与 [DrawerPainter] 共享的 M3 绘制引擎。 */
    val m3: M3Theme = overlayM3

    private val pose = RecentsMetrics.CardPose()
    private val order = IntArray(96)
    private val dist = FloatArray(96)
    private val bmpSrc = Rect()
    private val bmpDst = RectF()
    private val imgPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val clipPath = Path()

    /** 整屏内容透明度（来自 openProgress，最小 0.6 以免滑入首帧完全不可见）。 */
    private var fade = 1f

    // ---- 字符串缓存（内容变化时才重建，稳态零分配） ----
    private val statsSb = StringBuilder(48)
    private var statsCount = -1
    private var statsTop = -1
    private var statsBot = -1
    private var statsLabel = ""

    private val nameKey = arrayOfNulls<String>(CACHE_N)
    private val nameVal = arrayOfNulls<String>(CACHE_N)
    private val nameMax = FloatArray(CACHE_N) { -1f }
    private val metaKey = arrayOfNulls<String>(CACHE_N)
    private val metaVal = arrayOfNulls<String>(CACHE_N)
    private val metaMax = FloatArray(CACHE_N) { -1f }
    private val initialKey = arrayOfNulls<String>(CACHE_N)
    private val initialVal = arrayOfNulls<String>(CACHE_N)
    private val fpsKey = arrayOfNulls<String>(CACHE_N)
    private val fpsVal = arrayOfNulls<String>(CACHE_N)

    /** 供 `GestureSurfaceView` 同步动态主题（6 套色板 × 日夜）时调用。 */
    fun syncTheme(paletteId: String, dark: Boolean) {
        m3.apply(paletteId, dark)
    }

    // ==================================================================
    // 入口
    // ==================================================================

    fun draw(
        c: Canvas,
        w: Float,
        h: Float,
        ui: RecentsUiState,
        openProgress: Float = 1f,
        dragY: Float = 0f,
    ) {
        // 滑入首帧不会全黑（0.6 起步）；下拉关闭时随 dragY 轻微淡出，强化「正在离开」的手感
        val p = openProgress.coerceIn(0f, 1f)
        val leaving = 1f - (dragY * 0.00042f).coerceIn(0f, 0.30f)
        fade = ((0.6f + 0.4f * p) * leaving).coerceIn(0f, 1f)
        m3.drawStageBackground(c, w, h)
        drawHeader(c, w, ui)
        if (!ui.loaded) {
            drawLoading(c, w, h)
        } else if (ui.cards.isEmpty()) {
            drawEmpty(c, w, h, ui)
        } else {
            drawStage(c, w, h, ui, p)
            drawFooter(c, w, h, ui)
        }
        drawDock(c, w, h, ui)
    }

    // ==================================================================
    // 工具
    // ==================================================================

    /** 按 [k] 比例衰减颜色 alpha（不分配）。 */
    private fun al(color: Int, k: Float): Int {
        if (k >= 0.999f) return color
        return m3.withAlpha(color, (m3.alphaOf(color) * k.coerceIn(0f, 1f)).toInt())
    }

    /** 顶栏副标题：`N 个运行中 · 上屏 A / 下屏 B`（按内容变化缓存）。 */
    private fun statsLabel(ui: RecentsUiState): String {
        val n = ui.cards.size
        var top = 0
        for (i in 0 until n) {
            val s = ui.cards[i].screenLabel
            if (s.isNotEmpty() && s[0] == '上') top++
        }
        val bot = n - top
        if (n != statsCount || top != statsTop || bot != statsBot) {
            statsCount = n
            statsTop = top
            statsBot = bot
            statsSb.setLength(0)
            statsSb.append(n).append(" 个运行中 · 上屏 ").append(top).append(" / 下屏 ").append(bot)
            statsLabel = statsSb.toString()
        }
        return statsLabel
    }

    private fun fitName(idx: Int, s: String, maxW: Float): String {
        if (idx < 0 || idx >= CACHE_N) return m3.ellipsize(s, maxW, 26f, m3.tfBold)
        if (nameKey[idx] === s && nameMax[idx] == maxW) return nameVal[idx] ?: s
        nameKey[idx] = s
        nameMax[idx] = maxW
        val v = m3.ellipsize(s, maxW, 26f, m3.tfBold)
        nameVal[idx] = v
        return v
    }

    private fun fitMeta(idx: Int, s: String, maxW: Float): String {
        if (idx < 0 || idx >= CACHE_N) return m3.ellipsize(s, maxW, 20f, m3.tfMedium)
        if (metaKey[idx] === s && metaMax[idx] == maxW) return metaVal[idx] ?: s
        metaKey[idx] = s
        metaMax[idx] = maxW
        val v = m3.ellipsize(s, maxW, 20f, m3.tfMedium)
        metaVal[idx] = v
        return v
    }

    /** 无图标时的首字（按卡片缓存，避免逐帧 substring）。 */
    private fun initialOf(idx: Int, s: String): String {
        if (idx < 0 || idx >= CACHE_N) return if (s.isEmpty()) "?" else s.substring(0, 1)
        if (initialKey[idx] === s) return initialVal[idx] ?: ""
        initialKey[idx] = s
        val v = if (s.isEmpty()) "?" else s.substring(0, 1)
        initialVal[idx] = v
        return v
    }

    /** 预览区右下角 FPS 胶囊文案（从 `meta` 尾部取 `60 FPS`，取不到则回退）。 */
    private fun fpsOf(idx: Int, meta: String): String {
        if (idx < 0 || idx >= CACHE_N) return "60 FPS"
        if (fpsKey[idx] === meta) return fpsVal[idx] ?: "60 FPS"
        var out = "60 FPS"
        val cut = meta.lastIndexOf('·')
        if (cut >= 0) {
            val tail = meta.substring(cut + 1).trim()
            if (tail.endsWith("FPS", ignoreCase = true)) out = tail
        }
        fpsKey[idx] = meta
        fpsVal[idx] = out
        return out
    }

    /** 圆角裁剪后按 cover 绘制位图（复用 bmpSrc / bmpDst / clipPath，零分配）。 */
    private fun drawBitmapClipped(
        c: Canvas,
        bmp: Bitmap,
        l: Float, t: Float, r: Float, b: Float,
        radius: Float,
        a: Float,
    ) {
        val bw = bmp.width
        val bh = bmp.height
        if (bw <= 0 || bh <= 0) return
        clipPath.reset()
        clipPath.addRoundRect(l, t, r, b, radius, radius, Path.Direction.CW)
        val save = c.save()
        c.clipPath(clipPath)
        val dw = r - l
        val dh = b - t
        val targetAspect = dw / dh
        val srcAspect = bw.toFloat() / bh
        if (srcAspect > targetAspect) {
            val sw = (bh * targetAspect).toInt().coerceAtLeast(1)
            val sx = (bw - sw) / 2
            bmpSrc.set(sx, 0, sx + sw, bh)
        } else {
            val sh = (bw / targetAspect).toInt().coerceAtLeast(1)
            val sy = (bh - sh) / 2
            bmpSrc.set(0, sy, bw, sy + sh)
        }
        bmpDst.set(l, t, r, b)
        imgPaint.alpha = (255 * a).toInt().coerceIn(0, 255)
        c.drawBitmap(bmp, bmpSrc, bmpDst, imgPaint)
        c.restoreToCount(save)
    }

    // ==================================================================
    // 顶栏（72 高：品牌标 48 + 32 标题 + 20 副标题 / 四颗右侧控件）
    // ==================================================================

    private fun drawHeader(c: Canvas, w: Float, ui: RecentsUiState) {
        val tk = m3.tokens

        drawBrandMark(c, RecentsMetrics.brandRect())

        // 标题（34px Display 800 · 字距 -0.025em）
        m3.drawText(
            c, TITLE, RecentsMetrics.TITLE_X, RecentsMetrics.TITLE_BASELINE, 34f,
            al(tk.onSurface, fade), m3.tfDisplay, letterSpacing = -0.025f,
        )
        // 副标题与标题同一基线（22px SemiBold · tabular）
        val subX = RecentsMetrics.TITLE_X +
            m3.measureText(TITLE, 34f, m3.tfDisplay, -0.025f) + RecentsMetrics.TITLE_SUB_GAP
        m3.drawText(
            c, statsLabel(ui), subX, RecentsMetrics.SUB_BASELINE, 22f,
            al(tk.onSurfaceVariant, fade), m3.tfSemiBold, tabular = true,
        )

        // 右侧：应用抽屉 / 全部关闭 / 主题 / 关闭
        drawPillBtn(
            c, RecentsMetrics.headerDrawerRect(w), "应用抽屉", Icons.GRID,
            tk.surfaceContainerHigh, tk.onSurface, ui.pressedHeader == 2,
        )
        drawPillBtn(
            c, RecentsMetrics.closeAllRect(w), "全部关闭", Icons.TRASH,
            tk.surfaceContainer, tk.onSurface, ui.pressedHeader == 1,
        )
        drawCircleBtn(
            c, RecentsMetrics.headerMoonRect(w),
            if (m3.isDark) Icons.SUN else Icons.MOON, 26f, ui.pressedHeader == 3,
        )
        drawCircleBtn(c, RecentsMetrics.headerCloseRect(w), Icons.CLOSE, 26f, ui.pressedHeader == 0)
    }

    /** 48×48 圆角 16 品牌标：primary → heroBg2 渐变 + 柔和主色阴影 + 顶部 1px 白 24% 高光。 */
    private fun drawBrandMark(c: Canvas, r: RecentsMetrics.RRect) {
        val tk = m3.tokens
        val radius = RecentsMetrics.BRAND_RADIUS

        // 柔和主色阴影（3 层，越远越淡）
        var i = 3
        while (i >= 1) {
            val e = i * 3.0f
            m3.drawRoundRectRadii(
                c,
                r.l - e * 0.25f, r.t + 2f + e * 0.35f,
                r.r + e * 0.25f, r.b + 3f + e * 0.55f,
                radius + e * 0.5f, radius + e * 0.5f, radius + e * 0.5f, radius + e * 0.5f,
                al(tk.primary, fade * (0.12f / i)),
            )
            i--
        }

        // 145° 渐变（48px 尺度下用 8 条竖向色带逼近，零 Shader 分配）
        clipPath.reset()
        clipPath.addRoundRect(r.l, r.t, r.r, r.b, radius, radius, Path.Direction.CW)
        val save = c.save()
        c.clipPath(clipPath)
        val hgt = r.b - r.t
        val band = hgt / 8f
        var k = 0
        while (k < 8) {
            val f = k / 7f
            val color = m3.lerpColor(tk.primary, tk.heroBg2, 0.12f + 0.88f * f)
            val y0 = r.t + k * band
            m3.drawRoundRectRadii(c, r.l, y0, r.r, y0 + band + 0.6f, 0f, 0f, 0f, 0f, al(color, fade))
            k++
        }
        c.restoreToCount(save)

        // 顶部 1px 白 24% 内高光
        m3.drawRoundRectRadii(
            c, r.l + 9f, r.t + 1f, r.r - 9f, r.t + 2f, 1f, 1f, 1f, 1f,
            al(WHITE, fade * 0.24f),
        )
        Icons.draw(c, Icons.LAYERS, r.centerX, r.centerY, 25f, al(tk.onPrimary, fade))
    }

    /** 高 52 全胶囊按钮：22 图标 + 20px Bold 文案，按压 0.95 并加深底色。 */
    private fun drawPillBtn(
        c: Canvas,
        rect: RecentsMetrics.RRect,
        label: String,
        icon: Int,
        bg: Int,
        fg: Int,
        pressed: Boolean,
    ) {
        val cx = rect.centerX
        val cy = rect.centerY
        val sc = if (pressed) 0.95f else 1f
        val save = c.save()
        if (sc < 0.999f) c.scale(sc, sc, cx, cy)
        val fill = if (pressed) m3.lerpColor(bg, fg, 0.10f) else bg
        m3.drawPill(c, rect.l, rect.t, rect.r, rect.b, al(fill, fade), al(m3.tokens.hairline, fade), 1f)

        val tw = m3.measureText(label, 22f, m3.tfBold)
        val total = 24f + 9f + tw
        val sx = cx - total / 2f
        Icons.draw(c, icon, sx + 12f, cy, 24f, al(fg, fade))
        m3.drawText(c, label, sx + 33f, cy + 7.6f, 22f, al(fg, fade), m3.tfBold)
        c.restoreToCount(save)
    }

    /** 52×52 圆形按钮（surfaceContainerHigh + hairline / onSurfaceVariant 图标）。 */
    private fun drawCircleBtn(c: Canvas, rect: RecentsMetrics.RRect, icon: Int, iconSize: Float, pressed: Boolean) {
        val tk = m3.tokens
        val cx = rect.centerX
        val cy = rect.centerY
        val rad = rect.width / 2f
        val sc = if (pressed) 0.92f else 1f
        val save = c.save()
        if (sc < 0.999f) c.scale(sc, sc, cx, cy)
        val bg = if (pressed) m3.lerpColor(tk.surfaceContainerHigh, tk.onSurfaceVariant, 0.10f) else tk.surfaceContainerHigh
        m3.drawRoundRectRadii(
            c, cx - rad, cy - rad, cx + rad, cy + rad, rad, rad, rad, rad,
            al(bg, fade), al(tk.hairline, fade), 1f,
        )
        Icons.draw(c, icon, cx, cy, iconSize, al(tk.onSurfaceVariant, fade))
        c.restoreToCount(save)
    }

    // ==================================================================
    // 加载 / 空态
    // ==================================================================

    private fun drawLoading(c: Canvas, w: Float, h: Float) {
        val tk = m3.tokens
        m3.drawTextCenter(
            c, "正在读取最近任务…", w / 2f, RecentsMetrics.emptyStageCy(h) + 7.5f, 22f,
            al(tk.onSurfaceVariant, fade), m3.tfMedium,
        )
    }

    private fun drawEmpty(c: Canvas, w: Float, h: Float, ui: RecentsUiState) {
        val tk = m3.tokens
        val cy = RecentsMetrics.emptyStageCy(h)
        val icx = w / 2f
        val icy = cy - 104f

        // 柔光底托 → 112×112 圆角 34 的柔和底座 → 主色 layers 图标
        m3.drawPill(c, icx - 84f, icy - 84f, icx + 84f, icy + 84f, al(tk.primaryContainer, fade * 0.16f))
        m3.drawTonalCard(
            c, icx - 56f, icy - 56f, icx + 56f, icy + 56f, 34f,
            al(tk.surfaceContainerLowest, fade), al(tk.hairline, fade), highlight = true, elevated = true,
        )
        Icons.draw(c, Icons.LAYERS, icx, icy, 52f, al(tk.primary, fade))

        m3.drawTextCenter(c, "当前没有后台任务", icx, cy - 6f, 36f, al(tk.onSurface, fade), m3.tfDisplay)
        m3.drawTextCenter(
            c, "打开应用后会显示在这里，可切换、关闭或移到另一块屏", icx, cy + 34f, 20f,
            al(tk.onSurfaceVariant, fade), m3.tfMedium,
        )

        drawPrimaryPill(c, RecentsMetrics.emptyHomeRect(w, h), "回到桌面", Icons.HOME, ui.pressedHome)
    }

    /** 主色全胶囊按钮（primary / onPrimary）。 */
    private fun drawPrimaryPill(c: Canvas, rect: RecentsMetrics.RRect, label: String, icon: Int, pressed: Boolean) {
        val tk = m3.tokens
        val cx = rect.centerX
        val cy = rect.centerY
        val sc = if (pressed) 0.95f else 1f
        val save = c.save()
        if (sc < 0.999f) c.scale(sc, sc, cx, cy)
        val bg = if (pressed) tk.primaryHover else tk.primary
        m3.drawPill(c, rect.l, rect.t, rect.r, rect.b, al(bg, fade))

        val tw = m3.measureText(label, 22f, m3.tfBold)
        val total = 24f + 10f + tw
        val sx = cx - total / 2f
        Icons.draw(c, icon, sx + 12f, cy, 24f, al(tk.onPrimary, fade))
        m3.drawText(c, label, sx + 34f, cy + 7.6f, 22f, al(tk.onPrimary, fade), m3.tfBold)
        c.restoreToCount(save)
    }

    // ==================================================================
    // 轮播舞台
    // ==================================================================

    private fun drawStage(c: Canvas, w: Float, h: Float, ui: RecentsUiState, openProgress: Float) {
        val stage = RecentsMetrics.stageRect(w, h)
        val stageCy = RecentsMetrics.emptyStageCy(h)
        val op = openProgress.coerceIn(0f, 1f)
        c.save()
        // 入场视差：面板从底部滑入时卡片舞台极轻微收缩（0.96 → 1）
        if (op < 0.995f) {
            val cx = w * 0.5f
            val sc = STAGE_SCALE_LO + (1f - STAGE_SCALE_LO) * op
            c.translate(cx, stageCy)
            c.scale(sc, sc)
            c.translate(-cx, -stageCy)
        }
        c.clipRect(stage.l, stage.t, stage.r, stage.b)

        val count = ui.cards.size
        val limit = minOf(count, order.size)
        var n = 0
        for (i in 0 until limit) {
            RecentsMetrics.poseFor(i, ui.selPos, ui.dragPx, pose)
            if (pose.visible) {
                order[n] = i
                dist[n] = abs(pose.d)
                n++
            }
        }
        // 由远及近绘制（插入排序，容量极小且无分配）
        for (a in 1 until n) {
            val v = order[a]
            val dv = dist[a]
            var b = a - 1
            while (b >= 0 && dist[b] < dv) {
                order[b + 1] = order[b]
                dist[b + 1] = dist[b]
                b--
            }
            order[b + 1] = v
            dist[b + 1] = dv
        }
        for (k in 0 until n) {
            val i = order[k]
            RecentsMetrics.poseFor(i, ui.selPos, ui.dragPx, pose)
            val cx = w / 2f + pose.cx
            val cy = stageCy + pose.cy
            drawCard(c, ui.cards[i], pose, i, ui.sel == i, cx, cy, ui)
        }
        c.restore()
    }

    private fun drawCard(
        c: Canvas,
        card: RecentsCard,
        p: RecentsMetrics.CardPose,
        index: Int,
        active: Boolean,
        cx: Float,
        cy: Float,
        ui: RecentsUiState,
    ) {
        val a = p.alpha.coerceIn(0f, 1f) * fade
        if (a <= 0.01f) return
        val tk = m3.tokens
        val hw = RecentsMetrics.CARD_HALF_W
        val hh = RecentsMetrics.CARD_HALF_H
        val r = RecentsMetrics.CARD_RADIUS

        c.save()
        c.translate(cx, cy)
        c.scale(p.scale, p.scale)

        if (active) {
            // 主卡：0 24 56 rgba(0,107,80,.18) 柔和主色阴影 + surfaceContainerLowest + 2.5px primary
            cardShadow(c, hw, hh, r, al(tk.primary, a * 0.18f))
            m3.drawTonalCard(
                c, -hw, -hh, hw, hh, r,
                al(tk.surfaceContainerLowest, a), al(tk.hairline, a), highlight = true, elevated = false,
            )
            m3.drawRoundRectRadii(
                c, -hw, -hh, hw, hh, r, r, r, r,
                0, al(tk.primary, a), 2.5f,
            )
        } else {
            // 两侧退后卡：surfaceContainerLow + 1.5px outlineVariant + 柔和阴影
            cardShadow(c, hw, hh, r, al(tk.shadowCard, a))
            m3.drawTonalCard(
                c, -hw, -hh, hw, hh, r,
                al(tk.surfaceContainerLow, a), 0, highlight = true, elevated = false,
            )
            m3.drawRoundRectRadii(
                c, -hw, -hh, hw, hh, r, r, r, r,
                0, al(tk.outlineVariant, a), 1.5f,
            )
        }

        drawInfo(c, card, index, a)
        drawShot(c, card, index, active, a)
        if (active) {
            // 操作条随卡片离开中心而平滑淡出，划走时不突兀
            val barFade = (1f - abs(p.d) / ACTION_FADE_SPAN).coerceIn(0f, 1f)
            if (barFade > 0.01f) drawActions(c, card, ui, a * barFade)
        }
        c.restore()
    }

    /** 硬件加速原生高斯投影，逼近 CSS `0 24px 56px rgba(0,107,80,.18)` 的柔光。 */
    private fun cardShadow(c: Canvas, hw: Float, hh: Float, radius: Float, color: Int) {
        m3.drawDropShadow(
            c, -hw, -hh, hw, hh, radius,
            blurRadius = 32f, dy = 16f,
            shadowColor = color, fillColor = m3.tokens.surfaceContainerLowest,
        )
    }

    // ==================================================================
    // 卡头（62 图标 + 名称 / 元信息 + 屏幕徽标）
    // ==================================================================

    private fun drawInfo(c: Canvas, card: RecentsCard, index: Int, a: Float) {
        val tk = m3.tokens
        val size = RecentsMetrics.HEAD_ICON
        val ix = RecentsMetrics.HEAD_ICON_L
        val iy = RecentsMetrics.HEAD_TOP

        // 应用图标：62×62 圆角 20，真实图标 cover 绘制（圆角裁剪）
        m3.drawRoundRectRadii(
            c, ix, iy, ix + size, iy + size,
            RecentsMetrics.HEAD_ICON_RADIUS, RecentsMetrics.HEAD_ICON_RADIUS,
            RecentsMetrics.HEAD_ICON_RADIUS, RecentsMetrics.HEAD_ICON_RADIUS,
            al(tk.surfaceContainerHigh, a),
        )
        val icon = card.icon
        if (icon != null && !icon.isRecycled) {
            drawBitmapClipped(c, icon, ix, iy, ix + size, iy + size, RecentsMetrics.HEAD_ICON_RADIUS, a)
        } else {
            m3.drawRoundRectRadii(
                c, ix, iy, ix + size, iy + size,
                RecentsMetrics.HEAD_ICON_RADIUS, RecentsMetrics.HEAD_ICON_RADIUS,
                RecentsMetrics.HEAD_ICON_RADIUS, RecentsMetrics.HEAD_ICON_RADIUS,
                al(card.tint, a),
            )
            m3.drawTextCenter(
                c, initialOf(index, card.label), ix + size / 2f, iy + size / 2f + 9.5f, 26f,
                al(WHITE, a * 0.94f), m3.tfBold,
            )
        }
        m3.drawRoundRectRadii(
            c, ix, iy, ix + size, iy + size,
            RecentsMetrics.HEAD_ICON_RADIUS, RecentsMetrics.HEAD_ICON_RADIUS,
            RecentsMetrics.HEAD_ICON_RADIUS, RecentsMetrics.HEAD_ICON_RADIUS,
            0, al(tk.hairline, a), 1f,
        )

        val pillW = drawScreenPill(c, card, a)
        val textRight = RecentsMetrics.SHOT_R - pillW - 12f
        val textW = textRight - RecentsMetrics.HEAD_TEXT_X
        m3.drawText(
            c, fitName(index, card.label, textW),
            RecentsMetrics.HEAD_TEXT_X, RecentsMetrics.HEAD_NAME_BASELINE, 26f,
            al(tk.onSurface, a), m3.tfBold,
        )
        m3.drawText(
            c, fitMeta(index, card.meta, textW),
            RecentsMetrics.HEAD_TEXT_X, RecentsMetrics.HEAD_META_BASELINE, 20f,
            al(tk.onSurfaceVariant, a), m3.tfMedium, tabular = true,
        )
    }

    /** 屏幕归属徽标（高 38 · padding 0 14 · 18 图标 + 20 Bold），返回其宽度。 */
    private fun drawScreenPill(c: Canvas, card: RecentsCard, a: Float): Float {
        val tk = m3.tokens
        val top = card.screenLabel.isNotEmpty() && card.screenLabel[0] == '上'
        val bg = if (top) tk.primaryContainer else tk.tertiaryContainer
        val fg = if (top) tk.onPrimaryContainer else tk.onTertiaryContainer
        val icon = if (top) Icons.SCREEN_UPPER else Icons.SCREEN_LOWER
        val label = if (top) "上屏" else "下屏"

        val tw = m3.measureText(label, 20f, m3.tfBold)
        val pw = 14f + 18f + 6f + tw + 14f
        val ph = RecentsMetrics.SCREEN_PILL_H
        val pr = RecentsMetrics.SHOT_R
        val pl = pr - pw
        val pcy = (RecentsMetrics.HEAD_TOP + RecentsMetrics.HEAD_BOTTOM) / 2f

        m3.drawPill(c, pl, pcy - ph / 2f, pr, pcy + ph / 2f, al(bg, a))
        Icons.draw(c, icon, pl + 14f + 9f, pcy, 18f, al(fg, a))
        m3.drawText(c, label, pl + 14f + 18f + 6f, pcy + 7.1f, 20f, al(fg, a), m3.tfBold)
        return pw
    }

    // ==================================================================
    // 预览截图区（圆角 24 · cover 真实截图 / M3 占位 · 选中卡玻璃胶囊）
    // ==================================================================

    private fun drawShot(c: Canvas, card: RecentsCard, index: Int, active: Boolean, a: Float) {
        val tk = m3.tokens
        val l = RecentsMetrics.SHOT_L
        val t = RecentsMetrics.SHOT_TOP
        val r = RecentsMetrics.SHOT_R
        val b = RecentsMetrics.SHOT_BOTTOM
        val rad = RecentsMetrics.SHOT_RADIUS

        m3.drawRoundRectRadii(c, l, t, r, b, rad, rad, rad, rad, al(tk.surfaceContainer, a))

        val shot = card.shot
        if (shot != null && !shot.isRecycled) {
            drawBitmapClipped(c, shot, l, t, r, b, rad, a)
        } else {
            val ccx = (l + r) / 2f
            val ccy = (t + b) / 2f
            clipPath.reset()
            clipPath.addRoundRect(l, t, r, b, rad, rad, Path.Direction.CW)
            val save = c.save()
            c.clipPath(clipPath)
            // 柔光 + 居中 72px 图标托（无网格线）
            m3.drawPill(c, ccx - 148f, ccy - 148f, ccx + 148f, ccy + 148f, al(tk.primaryContainer, a * 0.14f))
            m3.drawPill(c, ccx - 76f, ccy - 76f, ccx + 76f, ccy + 76f, al(tk.surfaceContainerLowest, a * 0.64f))
            val icon = card.icon
            if (icon != null && !icon.isRecycled) {
                bmpDst.set(ccx - 36f, ccy - 36f, ccx + 36f, ccy + 36f)
                imgPaint.alpha = (255 * a).toInt().coerceIn(0, 255)
                c.drawBitmap(icon, null, bmpDst, imgPaint)
            } else {
                Icons.draw(c, Icons.GRID, ccx, ccy, 72f, al(tk.onSurfaceVariant, a))
            }
            c.restoreToCount(save)
        }

        // 内嵌细描边（在裁剪之外绘制，保证四角完整）
        m3.drawRoundRectRadii(c, l, t, r, b, rad, rad, rad, rad, 0, al(tk.hairline, a), 1f)

        if (active) drawShotTags(c, card, index, a)
    }

    /** 选中主卡预览区上的两枚小玻璃胶囊（左「当前选中」/ 右「60 FPS」）。 */
    private fun drawShotTags(c: Canvas, card: RecentsCard, index: Int, a: Float) {
        val glass = al(GLASS_BG, a)
        val border = al(WHITE, a * 0.18f)
        val fg = al(GLASS_FG, a)
        val bottom = RecentsMetrics.SHOT_TAG_BOTTOM

        // 左下：● 当前选中（高 34）
        val label = "当前选中"
        val tw = m3.measureText(label, 20f, m3.tfBold)
        val h1 = 34f
        val w1 = 12f + 8f + 8f + tw + 12f
        val l1 = RecentsMetrics.SHOT_TAG_L
        m3.drawPill(c, l1, bottom - h1, l1 + w1, bottom, glass, border, 1f)
        m3.drawPill(c, l1 + 12f, bottom - h1 / 2f - 4f, l1 + 20f, bottom - h1 / 2f + 4f, fg)
        m3.drawText(c, label, l1 + 28f, bottom - h1 / 2f + 7.1f, 20f, fg, m3.tfBold)

        // 右下：60 FPS（高 32）
        val fps = fpsOf(index, card.meta)
        val fw = m3.measureText(fps, 20f, m3.tfBold, tabular = true)
        val h2 = 32f
        val w2 = 12f + fw + 12f
        val r2 = RecentsMetrics.SHOT_TAG_R
        m3.drawPill(c, r2 - w2, bottom - h2, r2, bottom, glass, border, 1f)
        m3.drawText(c, fps, r2 - 12f - fw, bottom - h2 / 2f + 7.1f, 20f, fg, m3.tfBold, tabular = true)
    }

    // ==================================================================
    // 三段连通操作条（高 64 · 外端全圆 · 内端 14）
    // ==================================================================

    private fun drawActions(c: Canvas, card: RecentsCard, ui: RecentsUiState, a: Float) {
        val tk = m3.tokens
        val cap = RecentsMetrics.ACTION_CAP
        val inner = RecentsMetrics.ACTION_INNER

        val open = RecentsMetrics.ACTION_OPEN
        drawAction(
            c, open[0], open[1], open[2], open[3],
            "打开", -1, 0f, tk.primary, tk.onPrimary, ui.pressedAction == 0, a, 22f,
            cap, inner, inner, cap,
        )

        val top = card.screenLabel.isNotEmpty() && card.screenLabel[0] == '上'
        val move = RecentsMetrics.ACTION_MOVE
        drawAction(
            c, move[0], move[1], move[2], move[3],
            card.moveLabel, if (top) Icons.SCREEN_LOWER else Icons.SCREEN_UPPER, 20f,
            tk.secondaryContainer, tk.onSecondaryContainer, ui.pressedAction == 1, a, 21f,
            inner, inner, inner, inner,
        )

        val close = RecentsMetrics.ACTION_CLOSE
        drawAction(
            c, close[0], close[1], close[2], close[3],
            null, Icons.CLOSE, 20f, tk.surfaceContainerHigh, tk.onSurfaceVariant, ui.pressedAction == 2, a, 20f,
            inner, cap, cap, inner,
        )
    }

    private fun drawAction(
        c: Canvas,
        l: Float, t: Float, r: Float, b: Float,
        label: String?,
        icon: Int, iconSize: Float,
        bg: Int, fg: Int,
        pressed: Boolean, a: Float, textSize: Float,
        tl: Float, tr: Float, br: Float, bl: Float,
    ) {
        if (r <= l || b <= t) return
        val cx = (l + r) / 2f
        val cy = (t + b) / 2f
        val sc = if (pressed) 0.95f else 1f
        val save = c.save()
        if (sc < 0.999f) c.scale(sc, sc, cx, cy)
        val fill = al(if (pressed) m3.lerpColor(bg, fg, 0.08f) else bg, a)
        m3.drawRoundRectRadii(c, l, t, r, b, tl, tr, br, bl, fill)

        if (label == null) {
            Icons.draw(c, icon, cx, cy, iconSize, al(fg, a))
        } else if (icon < 0) {
            m3.drawText(c, label, cx, cy + textSize * 0.35f, textSize, al(fg, a), m3.tfBold, align = Paint.Align.CENTER)
        } else {
            val tw = m3.measureText(label, textSize, m3.tfBold)
            val total = iconSize + 8f + tw
            val sx = cx - total / 2f
            Icons.draw(c, icon, sx + iconSize / 2f, cy, iconSize, al(fg, a))
            m3.drawText(c, label, sx + iconSize + 8f, cy + textSize * 0.35f, textSize, al(fg, a), m3.tfBold)
        }
        c.restoreToCount(save)
    }

    // ==================================================================
    // 页脚（翻页按钮 + 变长胶囊指示点 + 提示）
    // ==================================================================

    private fun drawFooter(c: Canvas, w: Float, h: Float, ui: RecentsUiState) {
        val tk = m3.tokens
        val count = ui.cards.size
        val rowCy = RecentsMetrics.footerTop(h) + RecentsMetrics.FOOTER_ROW_H / 2f

        drawNav(c, RecentsMetrics.footerPrevRect(h), false, ui.sel > 0, ui.pressedPrev)
        drawNav(c, RecentsMetrics.footerNextRect(w, h), true, ui.sel < count - 1, ui.pressedNext)

        // M3 Expressive 变长胶囊指示点：宽 10 ↔ 28 与 outlineVariant → primary 全部由连续 `selPos` 驱动
        val dots = minOf(count, 64)
        val selPos = ui.selPos.coerceIn(0f, (dots - 1).coerceAtLeast(0).toFloat())
        val hh = RecentsMetrics.DOT_ACTIVE_H / 2f
        for (i in 0 until dots) {
            val cx = RecentsMetrics.dotRect(i, h).centerX
            val wgt = (1f - abs(i - selPos)).coerceIn(0f, 1f)
            val hw = MotionMath.lerp(RecentsMetrics.DOT_IDLE_D, RecentsMetrics.DOT_ACTIVE_W, wgt) / 2f
            m3.drawPill(
                c, cx - hw, rowCy - hh, cx + hw, rowCy + hh,
                al(m3.lerpColor(tk.outlineVariant, tk.primary, wgt), fade),
            )
        }

        // 提示文字（右对齐到「下一张」按钮左侧；文案与原型一致，不依赖控制器拼接）
        val next = RecentsMetrics.footerNextRect(w, h)
        m3.drawTextRight(
            c, HINT, next.l - RecentsMetrics.HINT_RIGHT_MARGIN, rowCy + 7f, 20f,
            al(tk.onSurfaceVariant, fade * 0.92f), m3.tfMedium,
        )
    }

    private fun drawNav(c: Canvas, rect: RecentsMetrics.RRect, flipped: Boolean, enabled: Boolean, pressed: Boolean) {
        val tk = m3.tokens
        val cx = rect.centerX
        val cy = rect.centerY
        val rad = rect.width / 2f
        val sc = if (!enabled) 1f else if (pressed) 0.92f else 1f
        val save = c.save()
        if (sc < 0.999f) c.scale(sc, sc, cx, cy)
        m3.drawRoundRectRadii(
            c, cx - rad, cy - rad, cx + rad, cy + rad, rad, rad, rad, rad,
            al(tk.surfaceContainerHigh, fade), al(tk.hairline, fade), 1f,
        )
        val fg = if (enabled) al(tk.onSurfaceVariant, fade) else al(tk.onSurfaceVariant, fade * 0.32f)
        if (flipped) {
            c.save()
            c.rotate(180f, cx, cy)
            Icons.draw(c, Icons.BACK, cx, cy, 24f, fg)
            c.restore()
        } else {
            Icons.draw(c, Icons.BACK, cx, cy, 24f, fg)
        }
        c.restoreToCount(save)
    }

    // ==================================================================
    // 最近应用 Dock（96 高 · 圆角 34 · surfaceContainerLowest + hairline + elevated）
    // ==================================================================

    private fun drawDock(c: Canvas, w: Float, h: Float, ui: RecentsUiState) {
        if (!ui.dockShow) return
        val tk = m3.tokens
        val dock = RecentsMetrics.dockRect(w, h)
        val cy = RecentsMetrics.dockCy(h)

        m3.drawTonalCard(
            c, dock.l, dock.t, dock.r, dock.b, RecentsMetrics.DOCK_RADIUS,
            al(tk.surfaceContainerLow, fade), al(tk.hairline, fade), highlight = true, elevated = true,
        )

        m3.drawText(c, "最近应用", dock.l + RecentsMetrics.DOCK_PAD_L, cy + 8f, 22f, al(tk.onSurfaceVariant, fade), m3.tfBold)

        // 1px hairline 竖分隔（高 40）
        val sepX = RecentsMetrics.dockSepX()
        val halfSep = RecentsMetrics.DOCK_SEP_H / 2f
        m3.drawRoundRectRadii(
            c, sepX, cy - halfSep, sepX + 1f, cy + halfSep, 0.5f, 0.5f, 0.5f, 0.5f,
            al(tk.outlineVariant, fade),
        )

        val count = minOf(ui.dockApps.size, 9)
        for (i in 0 until count) {
            val r = RecentsMetrics.dockAppRect(i, h)
            val e: AppEntry = ui.dockApps[i]
            drawDockApp(c, r, e, ui.dockRunning && ui.runningPkgs.contains(e.pkg), ui.pressedDock == i)
        }

        if (ui.dockDrawerEntry) {
            drawDockDrawer(c, RecentsMetrics.dockDrawerRect(w, h), ui.pressedDockDrawer)
        }
    }

    private fun drawDockApp(c: Canvas, r: RecentsMetrics.RRect, e: AppEntry, running: Boolean, pressed: Boolean) {
        val tk = m3.tokens
        // 按压：轻微放大 1.06 并上浮 4px，配一圈柔和光晕底托
        val dy = if (pressed) DOCK_PRESS_RISE else 0f
        val l = r.l
        val t = r.t + dy
        val rr = r.r
        val b = r.b + dy
        val rad = RecentsMetrics.DOCK_APP_RADIUS

        val save = c.save()
        if (pressed) {
            c.scale(DOCK_PRESS_SCALE, DOCK_PRESS_SCALE, r.centerX, r.centerY + dy)
            m3.drawPill(c, l - 7f, t - 7f, rr + 7f, b + 7f, al(tk.primaryContainer, fade * 0.44f))
        }
        m3.drawRoundRectRadii(
            c, l, t, rr, b, rad, rad, rad, rad,
            al(tk.surfaceContainerHigh, fade), al(tk.hairline, fade), 1f,
        )
        val icon = e.icon
        if (icon != null && !icon.isRecycled) {
            drawBitmapClipped(c, icon, l, t, rr, b, rad, fade)
        } else {
            m3.drawRoundRectRadii(c, l, t, rr, b, rad, rad, rad, rad, al(e.tint, fade))
            Icons.draw(c, Icons.GRID, (l + rr) / 2f, (t + b) / 2f, 32f, al(tk.onSurface, fade))
        }
        if (running) {
            // 右下 14px 运行点（primaryContainer + 2px 卡片底描边）
            val cx = rr - 15f
            val by = b - 15f
            val half = RecentsMetrics.DOCK_RUN_W / 2f
            m3.drawPill(c, cx - half - 2f, by - half - 2f, cx + half + 2f, by + half + 2f, al(tk.surfaceContainerLowest, fade))
            m3.drawPill(c, cx - half, by - half, cx + half, by + half, al(tk.primaryContainer, fade))
        }
        c.restoreToCount(save)
    }

    private fun drawDockDrawer(c: Canvas, rect: RecentsMetrics.RRect, pressed: Boolean) {
        val tk = m3.tokens
        val cx = rect.centerX
        val cy = rect.centerY
        val sc = if (pressed) PRESS_BTN else 1f
        val save = c.save()
        if (sc < 0.999f) c.scale(sc, sc, cx, cy)

        val bg = if (pressed) tk.primary else tk.primaryContainer
        val fg = if (pressed) tk.onPrimary else tk.onPrimaryContainer
        m3.drawRoundRectRadii(c, rect.l, rect.t, rect.r, rect.b, 22f, 22f, 22f, 22f, al(bg, fade))

        val label = "全部应用"
        val tw = m3.measureText(label, 24f, m3.tfBold)
        val total = 26f + 10f + tw
        val sx = cx - total / 2f
        Icons.draw(c, Icons.GRID, sx + 13f, cy, 26f, al(fg, fade))
        m3.drawText(c, label, sx + 36f, cy + 8.4f, 24f, al(fg, fade), m3.tfBold)
        c.restoreToCount(save)
    }

    private companion object {
        /** 顶栏标题常量（避免任何逐帧字符串拼接）。 */
        const val TITLE = "最近任务"

        /** 页脚提示文案（与 `recents.html` 的 `.pager-hint` 完全一致）。 */
        const val HINT = "左右滑动或点击两侧卡片切换 · 点中央卡片打开"

        /** 每张卡片的字符串缓存容量（超过则退化为不缓存，绝不多分配数组）。 */
        const val CACHE_N = 24

        const val WHITE: Int = -0x1

        /** 预览区玻璃胶囊：深色 55% 底 + 近白文字。 */
        val GLASS_BG: Int = 0x8C0C1812.toInt()
        val GLASS_FG: Int = 0xFFE8FDF4.toInt()

        /** 卡片划走时操作条的淡出跨度（`abs(offset)` 达到该值即完全隐去）。 */
        const val ACTION_FADE_SPAN = 0.3f

        /** 面板入场时卡片舞台的起始缩放（0.96 → 1 的轻微视差）。 */
        const val STAGE_SCALE_LO = 0.96f

        /** Dock 应用按压：放大到 1.06 并上浮 4px。 */
        const val DOCK_PRESS_SCALE = 1.06f
        const val DOCK_PRESS_RISE = -4f

        /** 通用按钮按压缩放目标。 */
        const val PRESS_BTN = 0.95f
    }
}
