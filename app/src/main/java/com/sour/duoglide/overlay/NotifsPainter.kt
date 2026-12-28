package com.sour.duoglide.overlay

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import com.sour.duoglide.core.layout.BRect
import com.sour.duoglide.core.layout.ConsoleLayout
import com.sour.duoglide.core.layout.NotifTextSource
import com.sour.duoglide.core.layout.NotifsLayout
import com.sour.duoglide.core.notify.NotificationStore

/**
 * 页 3 · 通知中心（Android 16 M3 Expressive 版，1:1 对齐原型 `#view-notifs`）。
 *
 * 视觉真源：`原型/性能检测台/index.html` 第 1827–2043 行 CSS + 第 3237–3291 行 DOM：
 *
 * - **两列**：左列 `.notifs-left`（812 宽）/ 右列 `.notifs-right`（376 宽）/ gap 20。
 * - **左列头行**（高 52）：「通知中心」26f Display 800 + 20f hint（`N 条未读通知`）+
 *   右侧 `全部清除`（高 48、padding 0 20、`surfaceContainerHigh`、18f 清理图标）。
 * - **列表**：`layout.listClip` 裁切、`ui.notifsScrollY` 滚动；卡片圆角 28、
 *   `surfaceContainerLowest` + `hairline` + elevated、左 52 圆角应用图标、
 *   meta（应用名 700 + `·` + 时间）、22f 粗标题、20f 正文（折行由布局缓存）、
 *   右端 48 圆形关闭键。
 * - **空态 / 未授权态**：`.notif-empty` 圆角 32 撑满列表区，居中 72 圆托 + 26 标题 + 20 说明，
 *   未授权另给 56 高主色「授予通知使用权」。
 * - **右列上卡**：`通知使用权` + `grant-pill`、折行说明、`管理通知权限与过滤` 44 高胶囊、
 *   分隔后的 `勿扰模式` / `媒体静音` 两行 + 64×44 触控区的 M3 switch。
 * - **右列下卡**：`零后台采样` + `已静默` 胶囊、折行说明、底部 56 高主色
 *   `返回性能检测台` 胶囊（`flex:1` 撑到 932，`space-between` 布局）。
 *
 * ## 零分配
 * `draw()` 内不 new 任何 Paint / Rect / RectF / Path、不拼字符串：
 * 折行结果在 [ensureLayout] 阶段由 `NotifsLayout.build` 预先算好并缓存；
 * 首字兜底文案按通知 key 缓存在 [initials]；标题 / 正文用 `clipRect` 截断。
 */
class NotifsPainter(val m3: M3Theme = M3Theme()) {

    val layout = NotifsLayout()

    /**
     * 右列两个 M3 开关的显示态。
     *
     * 主线程写入（控制器每帧从 `SystemState.dndOn` / `SystemState.muted` 同步），
     * 画笔只读；`PanelUiState` 未新增字段，避免影响其他画笔与手势层。
     */
    var dndOn = false
    var muted = false

    /** 一次性同步两个开关（控制器调用，避免两次 setter 触发两次 invalidate 之外的语义分叉）。 */
    fun syncSwitches(dnd: Boolean, muteOn: Boolean) {
        dndOn = dnd
        muted = muteOn
    }

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val imgPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val bmpSrc = Rect()
    private val bmpDst = RectF()
    private val dismissTmp = BRect()

    /** 应用名首字兜底缓存（key → 首字），只在出现新通知时写入。 */
    private val initials = HashMap<String, String>(16)

    /** 当前的 [PanelUiState.notifsRows]，供布局折行取正文（每帧指向同一列表，不复制）。 */
    private var rowsRef: List<NotificationStore.NotifRow>? = null

    private val textSource = object : NotifTextSource {
        override fun size(): Int = rowsRef?.size ?: 0

        override fun desc(index: Int): String {
            val rows = rowsRef
            return if (rows != null && index >= 0 && index < rows.size) rows[index].body else ""
        }
    }

    private var builtW = -1f
    private var builtH = -1f
    private var builtMode = -1
    private var builtCount = -1
    private var builtGranted = false
    private var builtSig = 0

    private var countKey = -1
    private var countTextCache = "0 条未读通知"

    private val measureFn: (String, Float, Int) -> Float = { s, size, font -> measure(s, size, font) }

    fun syncTheme(paletteId: String, dark: Boolean) {
        m3.apply(paletteId, dark)
    }

    /** 依授权态 / 条数 / 正文内容重排（同状态直接返回，可每帧调用）。 */
    fun ensureLayout(w: Float, h: Float, ui: PanelUiState) {
        val granted = ui.notifsGranted
        val rows = ui.notifsRows
        rowsRef = rows
        val count = if (granted) rows.size else 0
        val mode = when {
            !granted -> NotifsLayout.MODE_PERMISSION
            count == 0 -> NotifsLayout.MODE_EMPTY
            else -> NotifsLayout.MODE_LIST
        }
        // 正文签名：条数不变但某条文案变化（刷新 / 更新通知）时也要重新折行。
        var sig = 1
        var i = 0
        while (i < count) {
            val row = rows[i]
            sig = sig * 31 + row.key.hashCode()
            sig = sig * 31 + row.title.length
            sig = sig * 31 + row.body.length
            i++
        }
        if (w == builtW && h == builtH && mode == builtMode && count == builtCount &&
            granted == builtGranted && sig == builtSig
        ) return
        builtW = w
        builtH = h
        builtMode = mode
        builtCount = count
        builtGranted = granted
        builtSig = sig
        layout.build(w, h, mode, count, countLabel(count), measureFn, textSource)
    }

    /** `NotifsLayout` 的字体枚举 → M3 字重。 */
    private fun measure(s: String, size: Float, font: Int): Float = when (font) {
        ConsoleLayout.FONT_MONO_BOLD -> m3.measureText(s, size, m3.tfMono, 0f, true)
        ConsoleLayout.FONT_MONO -> m3.measureText(s, size, m3.tfMono, 0f, true)
        ConsoleLayout.FONT_SERIF_BOLD -> m3.measureText(s, size, m3.tfDisplay, -0.02f)
        ConsoleLayout.FONT_SANS_BOLD -> m3.measureText(s, size, m3.tfBold)
        else -> m3.measureText(s, size, m3.tfMedium)
    }

    /**
     * 新签名（页级入口）。
     *
     * @param w/h 设计坐标宽高（内部保证与 [layout] 同步）
     */
    fun draw(c: Canvas, w: Float, h: Float, ui: PanelUiState) {
        ensureLayout(w, h, ui)
        m3.drawStageBackground(c, w, h)
        drawHeader(c, ui)
        drawLeft(c, ui)
        drawRight(c, ui)
    }

    /** 兼容 Phase 2A 的旧入口（`GestureSurfaceView` 当前仍以 `draw(c, ui, state)` 调用）。 */
    @Suppress("UNUSED_PARAMETER")
    fun draw(c: Canvas, ui: PanelUiState, state: Any?) {
        draw(c, layout.w, layout.h, ui)
    }

    /* ================================ 左列头行 ================================ */

    private fun drawHeader(c: Canvas, ui: PanelUiState) {
        val tk = m3.tokens
        m3.drawText(
            c, NotifsLayout.TXT_TITLE, layout.titleX, layout.titleBaseline,
            26f, tk.onSurface, m3.tfDisplay, letterSpacing = -0.02f,
        )
        val titleW = m3.measureText(NotifsLayout.TXT_TITLE, 26f, m3.tfDisplay, -0.02f)
        m3.drawText(
            c, layout.countText, layout.titleX + titleW + 12f, layout.titleBaseline,
            20f, tk.onSurfaceVariant, m3.tfMedium,
        )

        val enabled = layout.mode == NotifsLayout.MODE_LIST && layout.count > 0
        drawIconPill(
            c, layout.clearAll, NotifsLayout.TXT_CLEAR, Icons.SWEEP,
            if (enabled) tk.surfaceContainerHigh else m3.withAlpha(tk.surfaceContainerHigh, 150),
            if (enabled) tk.onSurface else m3.withAlpha(tk.onSurfaceVariant, 120),
            enabled && ui.pressedNotifKind == PKH_HEADER,
        )
    }

    /** 胶囊按钮：图标 + 文本整体居中（`clear-btn` / `.side-row` 的次级按钮同构）。 */
    private fun drawIconPill(
        c: Canvas,
        r: BRect,
        label: String,
        icon: Int,
        bg: Int,
        fg: Int,
        pressed: Boolean,
    ) {
        if (r.width() <= 0f) return
        val textW = m3.measureText(label, 20f, m3.tfBold)
        val total = CLEAR_ICON + CLEAR_ICON_GAP + textW
        val save = c.save()
        if (pressed) c.scale(0.95f, 0.95f, r.centerX(), r.centerY())
        m3.drawPill(c, r.left, r.top, r.right, r.bottom, bg)
        val cy = r.centerY()
        var x = r.centerX() - total * 0.5f
        Icons.draw(c, icon, x + CLEAR_ICON * 0.5f, cy, CLEAR_ICON, fg)
        x += CLEAR_ICON + CLEAR_ICON_GAP
        m3.drawText(c, label, x, cy + 20f * BASELINE, 20f, fg, m3.tfBold)
        c.restoreToCount(save)
    }

    /* ================================ 左列主体 ================================ */

    private fun drawLeft(c: Canvas, ui: PanelUiState) {
        if (layout.mode != NotifsLayout.MODE_LIST) {
            drawPlaceholder(c, ui, layout.mode == NotifsLayout.MODE_PERMISSION)
            return
        }
        val clip = layout.listClip
        val rows = ui.notifsRows
        val visibleTop = clip.top + ui.notifsScrollY
        val visibleBottom = clip.bottom + ui.notifsScrollY
        val save = c.save()
        c.clipRect(clip.left, clip.top, clip.right, clip.bottom)
        c.translate(0f, -ui.notifsScrollY)
        for (i in layout.cards.indices) {
            if (i >= rows.size) break
            val r = layout.cards[i]
            if (r.bottom < visibleTop) continue
            if (r.top > visibleBottom) break
            drawCard(c, ui, i, r, rows[i])
        }
        c.restoreToCount(save)
    }

    private fun drawCard(c: Canvas, ui: PanelUiState, index: Int, r: BRect, row: NotificationStore.NotifRow) {
        val tk = m3.tokens
        val cardPressed = ui.pressedNotifKind == PKH_CARD && ui.pressedNotifIndex == index
        val dismissPressed = ui.pressedNotifKind == PKH_DISMISS && ui.pressedNotifIndex == index

        m3.drawTonalCard(
            c, r.left, r.top, r.right, r.bottom,
            NotifsLayout.CARD_RADIUS,
            if (cardPressed) tk.surfaceContainerLow else tk.surfaceContainerLowest,
            tk.hairline, highlight = true, elevated = true,
        )

        /* -------- 应用图标 52×52（圆角 18）：真图标优先，否则首字色块 -------- */
        val iconL = r.left + NotifsLayout.CARD_PAD_H
        val iconT = r.top + NotifsLayout.CARD_PAD_V
        val iconR = iconL + NotifsLayout.CARD_ICON
        val iconB = iconT + NotifsLayout.CARD_ICON
        m3.drawRoundRectRadii(
            c, iconL, iconT, iconR, iconB,
            NotifsLayout.CARD_ICON_RADIUS, NotifsLayout.CARD_ICON_RADIUS,
            NotifsLayout.CARD_ICON_RADIUS, NotifsLayout.CARD_ICON_RADIUS,
            row.tint,
        )
        val bmp = row.icon
        if (bmp != null && !bmp.isRecycled) {
            bmpSrc.set(0, 0, bmp.width, bmp.height)
            bmpDst.set(iconL + 13f, iconT + 13f, iconR - 13f, iconB - 13f)
            imgPaint.alpha = 255
            c.drawBitmap(bmp, bmpSrc, bmpDst, imgPaint)
        } else {
            m3.drawTextCenter(
                c, initialOf(row), (iconL + iconR) * 0.5f, (iconT + iconB) * 0.5f + 26f * BASELINE,
                26f, inkOn(row.tint), m3.tfBold,
            )
        }

        /* ---------------------------- 文本块 ---------------------------- */
        val textX = r.left + NotifsLayout.CARD_TEXT_L
        val textR = r.right - NotifsLayout.CARD_TEXT_R
        val save = c.save()
        c.clipRect(textX, r.top + 4f, textR, r.bottom - 4f)

        val metaBase = r.top + NotifsLayout.CARD_META_BASE
        m3.drawText(c, row.app, textX, metaBase, 20f, tk.onSurface, m3.tfBold)
        // `.notif-meta { gap: 10px }`：应用名 · 时间
        var x = textX + m3.measureText(row.app, 20f, m3.tfBold) + META_GAP
        m3.drawText(c, S_DOT, x, metaBase, 20f, tk.onSurfaceVariant, m3.tfMedium)
        x += m3.measureText(S_DOT, 20f, m3.tfMedium) + META_GAP
        m3.drawText(c, row.time, x, metaBase, 20f, tk.onSurfaceVariant, m3.tfMedium, tabular = true)

        m3.drawText(c, row.title, textX, r.top + NotifsLayout.CARD_TITLE_BASE, 22f, tk.onSurface, m3.tfBold)

        val lines = if (index < layout.cardLines.size) layout.cardLines[index] else null
        if (lines != null) {
            var i = 0
            while (i < lines.size) {
                m3.drawText(
                    c, lines[i], textX,
                    r.top + NotifsLayout.CARD_DESC_BASE + i * NotifsLayout.DESC_LH,
                    20f, tk.onSurfaceVariant, m3.tfMedium,
                )
                i++
            }
        }
        c.restoreToCount(save)

        /* ---------------------------- 关闭键 ---------------------------- */
        if (layout.dismissRect(index, dismissTmp)) {
            m3.drawPill(
                c, dismissTmp.left, dismissTmp.top, dismissTmp.right, dismissTmp.bottom,
                if (dismissPressed) tk.surfaceContainerHigh else tk.surfaceContainerLow,
            )
            Icons.draw(c, Icons.CLOSE, dismissTmp.centerX(), dismissTmp.centerY(), 20f, tk.onSurfaceVariant)
        }
    }

    /** 未授权 / 空态：`.notif-empty`（圆角 32 撑满列表区，内容居中）。 */
    private fun drawPlaceholder(c: Canvas, ui: PanelUiState, permission: Boolean) {
        val tk = m3.tokens
        val rect = layout.emptyRect
        if (rect.width() <= 0f) return

        m3.drawRoundRectRadii(
            c, rect.left + 1f, rect.top + 1f, rect.right - 1f, rect.bottom - 1f,
            NotifsLayout.EMPTY_RADIUS, NotifsLayout.EMPTY_RADIUS,
            NotifsLayout.EMPTY_RADIUS, NotifsLayout.EMPTY_RADIUS,
            tk.surfaceContainer, m3.withAlpha(tk.outlineVariant, 200), 1f,
        )

        val tray = layout.emptyIcon
        m3.drawRoundRectRadii(
            c, tray.left, tray.top, tray.right, tray.bottom,
            NotifsLayout.EMPTY_ICON_RADIUS, NotifsLayout.EMPTY_ICON_RADIUS,
            NotifsLayout.EMPTY_ICON_RADIUS, NotifsLayout.EMPTY_ICON_RADIUS,
            tk.surfaceContainerLowest,
        )
        Icons.draw(
            c, if (permission) Icons.SHIELD else Icons.BELL,
            tray.centerX(), tray.centerY(), 34f,
            tk.primary,
        )

        m3.drawTextCenter(
            c,
            if (permission) NotifsLayout.TXT_PERMISSION_TITLE else NotifsLayout.TXT_EMPTY_TITLE,
            layout.centerX, layout.emptyTitleBaseline,
            26f, tk.onSurface, m3.tfDisplay, letterSpacing = -0.02f,
        )
        m3.drawTextCenter(
            c, layout.emptyPText, layout.centerX, layout.emptyPBaseline,
            20f, tk.onSurfaceVariant, m3.tfMedium,
        )

        val grant = layout.grant
        if (permission && grant.width() > 0f) {
            val save = c.save()
            if (ui.pressedNotifKind == PKH_GRANT) c.scale(0.96f, 0.96f, grant.centerX(), grant.centerY())
            m3.drawPill(c, grant.left, grant.top + 3f, grant.right, grant.bottom + 5f, m3.withAlpha(tk.primary, 44))
            m3.drawPill(c, grant.left, grant.top, grant.right, grant.bottom, tk.primary)
            m3.drawTextCenter(
                c, NotifsLayout.TXT_GRANT, grant.centerX(),
                grant.centerY() + NotifsLayout.GRANT_TEXT_SIZE * BASELINE,
                NotifsLayout.GRANT_TEXT_SIZE, tk.onPrimary, m3.tfBold,
            )
            c.restoreToCount(save)
        }
    }

    /* ================================ 右列 ================================ */

    private fun drawRight(c: Canvas, ui: PanelUiState) {
        val tk = m3.tokens
        val granted = layout.mode != NotifsLayout.MODE_PERMISSION

        /* ------------------------------ 上卡 ------------------------------ */
        val upper = layout.sideCardTop
        if (upper.width() > 0f) {
            m3.drawTonalCard(
                c, upper.left, upper.top, upper.right, upper.bottom,
                NotifsLayout.SIDE_RADIUS, tk.surfaceContainerLowest, tk.hairline,
                highlight = true, elevated = true,
            )
            val l = upper.left + NotifsLayout.SIDE_PAD

            m3.drawText(
                c, NotifsLayout.TXT_GRANT_TITLE, l, layout.sideTitleBaseline,
                26f, tk.onSurface, m3.tfDisplay, letterSpacing = -0.02f,
            )

            val pill = layout.grantPill
            if (pill.width() > 0f) {
                m3.drawPill(
                    c, pill.left, pill.top, pill.right, pill.bottom,
                    if (granted) tk.primaryContainer else tk.tertiaryContainer,
                )
                m3.drawTextCenter(
                    c,
                    if (granted) NotifsLayout.TXT_GRANTED else NotifsLayout.TXT_NOT_GRANTED,
                    pill.centerX(), pill.centerY() + NotifsLayout.PILL_TEXT_SIZE * BASELINE,
                    NotifsLayout.PILL_TEXT_SIZE,
                    if (granted) tk.onPrimaryContainer else tk.onTertiaryContainer,
                    m3.tfBold,
                )
            }

            // 折行说明（宽 328，行距 1.5）
            val hintLines = layout.sideHintLines
            var i = 0
            while (i < hintLines.size) {
                m3.drawText(
                    c, hintLines[i], l,
                    layout.sideHintTop + i * NotifsLayout.SIDE_HINT_LH +
                        NotifsLayout.SIDE_HINT_LH * 0.5f + 20f * BASELINE,
                    20f, tk.onSurfaceVariant, m3.tfMedium,
                )
                i++
            }

            drawSideAction(c, ui)
            drawSwitchRows(c, ui)
        }

        /* ------------------------------ 下卡 ------------------------------ */
        val lower = layout.sideCardBottom
        if (lower.width() > 0f) {
            m3.drawTonalCard(
                c, lower.left, lower.top, lower.right, lower.bottom,
                NotifsLayout.SIDE_RADIUS, tk.surfaceContainerLowest, tk.hairline,
                highlight = true, elevated = true,
            )
            val l = lower.left + NotifsLayout.SIDE_PAD

            m3.drawText(
                c, NotifsLayout.TXT_SAMPLING, l, layout.side2TitleBaseline,
                26f, tk.onSurface, m3.tfDisplay, letterSpacing = -0.02f,
            )

            val metric = layout.metricPill
            if (metric.width() > 0f) {
                m3.drawPill(c, metric.left, metric.top, metric.right, metric.bottom, tk.tertiaryContainer)
                m3.drawTextCenter(
                    c, NotifsLayout.TXT_SILENT, metric.centerX(),
                    metric.centerY() + NotifsLayout.PILL_TEXT_SIZE * BASELINE,
                    NotifsLayout.PILL_TEXT_SIZE, tk.onTertiaryContainer, m3.tfBold,
                )
            }

            val hintLines = layout.side2HintLines
            var i = 0
            while (i < hintLines.size) {
                m3.drawText(
                    c, hintLines[i], l,
                    layout.side2HintTop + i * NotifsLayout.SIDE2_HINT_LH +
                        NotifsLayout.SIDE2_HINT_LH * 0.5f + 20f * BASELINE,
                    20f, tk.onSurfaceVariant, m3.tfMedium,
                )
                i++
            }

            drawReturnCta(c, ui)
        }
    }

    /** 上卡「管理通知权限与过滤」：高 44、左对齐、`surfaceContainerHigh` + chevron。 */
    private fun drawSideAction(c: Canvas, ui: PanelUiState) {
        val tk = m3.tokens
        val r = layout.sideGrantBtn
        if (r.width() <= 0f) return
        val save = c.save()
        if (ui.pressedHitKind == NotifsLayout.HIT_SIDE_GRANT_ACTION) {
            c.scale(0.96f, 0.96f, r.centerX(), r.centerY())
        }
        m3.drawPill(c, r.left, r.top, r.right, r.bottom, tk.surfaceContainerHigh)
        m3.drawText(
            c, NotifsLayout.TXT_SIDE_ACTION, r.left + NotifsLayout.SIDE_ACTION_PAD,
            r.centerY() + 20f * BASELINE, 20f, tk.onSurface, m3.tfBold,
        )
        Icons.draw(
            c, Icons.CHEVRON_RIGHT,
            r.right - NotifsLayout.SIDE_ACTION_PAD - NotifsLayout.ACTION_ICON * 0.5f,
            r.centerY(), NotifsLayout.ACTION_ICON, tk.onSurfaceVariant,
        )
        c.restoreToCount(save)
    }

    /** 分隔线 + `勿扰模式` / `媒体静音` 两行，右端 M3 switch。 */
    private fun drawSwitchRows(c: Canvas, ui: PanelUiState) {
        val tk = m3.tokens
        val l = layout.sideCardTop.left + NotifsLayout.SIDE_PAD
        val r = layout.sideCardTop.right - NotifsLayout.SIDE_PAD
        val dividerY = layout.dndRowTop

        fillPaint.shader = null
        fillPaint.color = tk.hairline
        fillPaint.alpha = m3.alphaOf(tk.hairline)
        c.drawRect(l, dividerY, r, dividerY + 1f, fillPaint)

        m3.drawText(
            c, NotifsLayout.TXT_DND, l, layout.dndTitleBaseline,
            NotifsLayout.CTRL_TITLE_SIZE, tk.onSurface, m3.tfBold,
        )
        drawM3Switch(c, layout.dndSwitch, dndOn, ui.pressedHitKind == NotifsLayout.HIT_DND_SWITCH)

        m3.drawText(
            c, NotifsLayout.TXT_MUTE, l, layout.muteTitleBaseline,
            NotifsLayout.CTRL_TITLE_SIZE, tk.onSurface, m3.tfBold,
        )
        drawM3Switch(c, layout.muteSwitch, muted, ui.pressedHitKind == NotifsLayout.HIT_MUTE_SWITCH)
    }

    /**
     * M3 Expressive 开关（`.m3-switch`）：64×44 触控区 / 60×34 轨道。
     *
     * 关：`surfaceContainerHigh` 轨道 + 2px `outline` 边、18 thumb；
     * 开：`primary` 轨道（无边）、24 thumb 右移 24。
     */
    private fun drawM3Switch(c: Canvas, touch: BRect, on: Boolean, pressed: Boolean) {
        if (touch.width() <= 0f) return
        val tk = m3.tokens
        val save = c.save()
        val cy = touch.centerY()
        if (pressed) c.scale(0.94f, 0.94f, touch.centerX(), cy)

        val trackW = NotifsLayout.SWITCH_TRACK_W
        val trackH = NotifsLayout.SWITCH_TRACK_H
        val tl = touch.centerX() - trackW * 0.5f
        val tt = cy - trackH * 0.5f
        val tr = tl + trackW
        val tb = tt + trackH

        if (on) {
            m3.drawPill(c, tl, tt, tr, tb, tk.primary)
            m3.drawPill(c, tl + 29f, cy - 12f, tl + 53f, cy + 12f, tk.onPrimary)
        } else {
            m3.drawPill(c, tl, tt, tr, tb, tk.surfaceContainerHigh, tk.outline, 2f)
            m3.drawPill(c, tl + 7f, cy - 9f, tl + 25f, cy + 9f, tk.outline)
        }
        c.restoreToCount(save)
    }

    /** 下卡底部 `.tonal-cta`：56 高主色胶囊 + activity 图标 + 胶囊阴影。 */
    private fun drawReturnCta(c: Canvas, ui: PanelUiState) {
        val tk = m3.tokens
        val r = layout.returnPerfBtn
        if (r.width() <= 0f) return
        val save = c.save()
        if (ui.pressedHitKind == NotifsLayout.HIT_RETURN_PERF) {
            c.scale(0.96f, 0.96f, r.centerX(), r.centerY())
        }
        m3.drawPill(c, r.left, r.top + 4f, r.right, r.bottom + 6f, m3.withAlpha(tk.primary, 40))
        m3.drawPill(c, r.left, r.top, r.right, r.bottom, tk.primary)

        val textW = m3.measureText(NotifsLayout.TXT_RETURN_PERF, 22f, m3.tfBold)
        val total = CTA_ICON + CTA_ICON_GAP + textW
        var x = r.centerX() - total * 0.5f
        val cy = r.centerY()
        Icons.draw(c, Icons.ACTIVITY, x + CTA_ICON * 0.5f, cy, CTA_ICON, tk.onPrimary)
        x += CTA_ICON + CTA_ICON_GAP
        m3.drawText(c, NotifsLayout.TXT_RETURN_PERF, x, cy + 22f * BASELINE, 22f, tk.onPrimary, m3.tfBold)
        c.restoreToCount(save)
    }

    /* ================================ 工具 ================================ */

    /** 首字兜底：按通知 key 缓存，稳态零分配。 */
    private fun initialOf(row: NotificationStore.NotifRow): String {
        val cached = initials[row.key]
        if (cached != null) return cached
        val v = if (row.app.isNotEmpty()) row.app.substring(0, 1) else "?"
        if (initials.size > INITIAL_CACHE_MAX) initials.clear()
        initials[row.key] = v
        return v
    }

    /** 色块底色 → 高对比前景（亮底深墨 / 暗底白字），纯整数运算。 */
    private fun inkOn(color: Int): Int {
        val lum = (((color shr 16) and 0xFF) * 299 + ((color shr 8) and 0xFF) * 587 + (color and 0xFF) * 114) / 1000
        return if (lum > 150) 0xFF14201A.toInt() else 0xFFFFFFFF.toInt()
    }

    /** 头行 hint：`N 条未读通知` / `暂无未读通知`（N 变化时复用缓存字符串）。 */
    private fun countLabel(n: Int): String {
        if (n <= 0) return NotifsLayout.TXT_NO_UNREAD
        if (n == countKey) return countTextCache
        countKey = n
        countTextCache = n.toString() + " 条未读通知"
        return countTextCache
    }

    /**
     * 通知页按下态种类（`GestureController` 直接引用这组常量，务必保持数值不变）。
     */
    companion object {
        const val PKH_HEADER = 3
        const val PKH_CARD = 1
        const val PKH_DISMISS = 2
        const val PKH_GRANT = 6

        private const val INITIAL_CACHE_MAX = 64

        /** 基线系数（与 `NotifsLayout.BASELINE` 一致）。 */
        private const val BASELINE = NotifsLayout.BASELINE
        private const val CLEAR_ICON = NotifsLayout.CLEAR_ICON
        private const val CLEAR_ICON_GAP = NotifsLayout.CLEAR_ICON_GAP
        private const val CTA_ICON = 22f
        private const val CTA_ICON_GAP = 10f
        private const val META_GAP = 10f

        private const val S_DOT = "·"
    }
}
