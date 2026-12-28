package com.sour.duoglide.overlay

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import com.sour.duoglide.core.anim.MotionMath
import com.sour.duoglide.core.layout.BRect
import com.sour.duoglide.core.layout.ControlPageLayout
import com.sour.duoglide.core.media.MediaStore
import com.sour.duoglide.core.system.SystemState
import com.sour.duoglide.core.system.VendorKeys
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max

/**
 * 页 2 · 全部控制（内容区 x 36..1244 / y 106..932，一屏不滚动）。
 *
 * 视觉真源：`原型/性能检测台/index.html` 的 `#view-control` 与 `.control-layout` 系列 CSS
 * （`.ctrl-card` / `.chan-group` / `.m3-slider` / `.route-row` / `.media-*` / `.qs-*` / `.tools-*`），
 * 坐标与圆角、字号、内边距全部按 CSS 1:1 落位（详见 [ControlPageLayout] 的构建注释）。
 *
 * ```
 * ┌──────────────────────┬──────────────────────────────────────────────┐
 * │ 亮度  106..360        │ 快捷开关 106..500（4 等分 + 3 等分两行）       │
 * │ 音量  376..688        ├──────────────────────────────────────────────┤
 * │ 媒体  704..932        │ 实用工具 520..932（4×2 = 8 项）                │
 * └──────────────────────┴──────────────────────────────────────────────┘
 * ```
 *
 * ## 关键细节（对齐 HTML，而不是「近似」）
 * - **粗胶囊断隙滑块**：轨道 46 高、手柄 6×52；激活段左端 23 圆角 / 右端 10 圆角，
 *   底轨左端 10 / 右端 23，右端内侧 14px 处一颗 6px 主色小圆点（45%）；`--val ≥ 94`
 *   即「顶满」——激活段铺满整条轨道、四角收成胶囊、右底轨隐藏、手柄内收到 `右-16`
 *   并变半透明白：100% 顶满修复在这里继续有效。
 * - **频道胶囊**（双屏/上屏/下屏、主屏/下屏）：`.chan-group` 是 `surfaceContainer` 药丸，
 *   选中项是一颗 `primary` 全胶囊，按 [PanelUiState.briChannelAnim] / `volChannelAnim` 滑动。
 * - **音频路由**：`surfaceContainerLow` 底托（外角 22 / 内角 10），选中项
 *   `secondaryContainer` 全胶囊，随 [PanelUiState.audioRouteAnim] 滑行。
 * - **媒体卡**：[M3Theme.drawMediaSurface] 深翠光学面 + 62px 渐变封面 + 右上 58px 播放键
 *   （播放中圆角 18、暂停形变为正圆，[PanelUiState.mediaPlayMorph] 连续插值）+ 8px 轨道
 *   （末端 5×20 白色竖条）+ 底部左侧上一首/下一首 + 右侧 `MediaSession · 音乐`。
 * - **快捷磁贴**：开 = `primaryContainer` + 圆角 26→34 + 图标托盘变 `primary` 圆底；
 *   Wi-Fi / 蓝牙右上 30 圆展开箭头，勿扰 / 飞行 / 旋转右上 24 圆形勾选框，
 *   双屏 / 焦点右上三段 7px 模式点。
 *
 * ## 零分配
 * `draw()` 内不创建 `Paint / RectF / Path / Shader`，不做字符串拼接：
 * 百分比取自 [NUMBERS] 表，媒体时间拆分、录屏 / 色温副文案都带变更检测缓存，
 * 省略号结果走 [fitText] 的身份缓存。
 */
class ControlPagePainter(val m3: M3Theme = M3Theme()) {

    val layout = ControlPageLayout()

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    private var builtW = -1f
    private var builtH = -1f

    /** 媒体封面渐变（构建期 / 换主题时重建，`draw` 内只取用）。 */
    private var artShader: LinearGradient? = null

    fun syncTheme(paletteId: String, dark: Boolean) {
        m3.apply(paletteId, dark)
        artShader = null
    }

    fun ensureLayout(w: Float, h: Float) {
        if (w == builtW && h == builtH) return
        builtW = w
        builtH = h
        layout.build(w, h)
        artShader = null
    }

    fun draw(c: Canvas, w: Float, h: Float, ui: PanelUiState, state: SystemState, media: MediaStore) {
        ensureLayout(w, h)
        m3.drawStageBackground(c, w, h)
        drawBrightness(c, ui, state)
        drawVolume(c, ui, state)
        drawMedia(c, ui, media)
        drawQuickSection(c, ui, state)
        drawToolsSection(c, ui, state)
    }

    /* ==================================================================
     * 亮度卡
     * ================================================================== */

    private fun drawBrightness(c: Canvas, ui: PanelUiState, state: SystemState) {
        val tk = m3.tokens
        val card = layout.briCard
        m3.drawTonalCard(
            c, card.left, card.top, card.right, card.bottom,
            CARD_RADIUS, tk.surfaceContainerLowest, tk.hairline,
            highlight = true, elevated = true,
        )

        // 图标托盘：`.ctrl-ico.bri` = tone-pwr（暖琥珀）
        val ir = layout.briIcon
        m3.drawRoundRectRadii(c, ir.left, ir.top, ir.right, ir.bottom, 14f, 14f, 14f, 14f, tk.tertiaryContainer)
        Icons.draw(c, Icons.SUN, ir.centerX(), ir.centerY(), 22f, tk.onTertiaryContainer)
        m3.drawText(
            c, S_BRIGHTNESS, layout.briTitleX, layout.briTitleBaseline,
            22f, tk.onSurface, m3.tfBold,
        )

        drawChannelGroup(
            c, ui, layout.briChanGroup, layout.briChannels,
            ControlPageLayout.BRI_CHANNEL_LABELS, ControlPageLayout.HIT_BRI_CHANNEL,
            channelPos(ui.briChannelAnim, ui.briChannel, 2),
        )

        val dragging = ui.briDragRatio >= 0f
        val raw = when (ui.briChannel) {
            1 -> state.brightnessUpper
            2 -> state.brightnessLower
            else -> state.brightness
        }
        val value = if (dragging) {
            (ui.briDragRatio * 100f + 0.5f).toInt()
        } else {
            raw
        }.coerceIn(0, 100)
        val ratio = if (dragging) ui.briDragRatio.coerceIn(0f, 1f) else value / 100f
        drawBigValue(c, NUMBERS[value], layout.briValueX, layout.briValueBaseline)
        val numW = m3.measureText(NUMBERS[value], VALUE_SIZE, m3.tfDisplay, VALUE_TRACK, true)
        val pctW = m3.measureText(S_PCT, PCT_SIZE, m3.tfBold)
        drawDescRight(
            c, BRI_DESCS[ui.briChannel.coerceIn(0, 2)],
            layout.briDescRight, layout.briDescBaseline,
            layout.briValueX + numW + PCT_GAP + pctW + DESC_GAP,
        )

        drawM3Slider(
            c, layout.briSlider, ratio, Icons.SUN, tk.primary, muted = false,
            hover = if (ui.briDragRatio >= 0f || ui.draggingSlider == 0) ui.sliderThumbAnim else 0f,
        )
    }

    /* ==================================================================
     * 音量卡
     * ================================================================== */

    private fun drawVolume(c: Canvas, ui: PanelUiState, state: SystemState) {
        val tk = m3.tokens
        val card = layout.volCard
        m3.drawTonalCard(
            c, card.left, card.top, card.right, card.bottom,
            CARD_RADIUS, tk.surfaceContainerLowest, tk.hairline,
            highlight = true, elevated = true,
        )

        // 图标托盘：`.ctrl-ico.vol` = tone-cpu
        val ir = layout.volIcon
        m3.drawRoundRectRadii(c, ir.left, ir.top, ir.right, ir.bottom, 14f, 14f, 14f, 14f, tk.primaryContainer)
        Icons.draw(c, Icons.AUDIO, ir.centerX(), ir.centerY(), 22f, tk.onPrimaryContainer)
        m3.drawText(
            c, S_VOLUME, layout.volTitleX, layout.volTitleBaseline,
            22f, tk.onSurface, m3.tfBold,
        )

        drawChannelGroup(
            c, ui, layout.volChanGroup, layout.volChannels,
            ControlPageLayout.VOL_CHANNEL_LABELS, ControlPageLayout.HIT_VOL_CHANNEL,
            channelPos(ui.volChannelAnim, ui.volChannel, 1),
        )

        // 静音圆钮（46，`.mute-circle`）
        val mute = layout.muteBtn
        val mutePressed = ui.pressedHitKind == ControlPageLayout.HIT_MUTE
        val muteScale = MotionMath.pressScale(
            if (mutePressed) ui.pressAnim.coerceIn(0f, 1f) else 0f, PRESS_CIRCLE,
        )
        val muteSave = c.save()
        if (muteScale < 0.999f) c.scale(muteScale, muteScale, mute.centerX(), mute.centerY())
        m3.drawPill(
            c, mute.left, mute.top, mute.right, mute.bottom,
            if (state.muted) tk.errorContainer else tk.surfaceContainer,
        )
        Icons.draw(
            c, if (state.muted) Icons.SILENT else Icons.AUDIO,
            mute.centerX(), mute.centerY(), 22f,
            if (state.muted) tk.onErrorContainer else tk.onSurfaceVariant,
        )
        c.restoreToCount(muteSave)

        val dragging = ui.volDragRatio >= 0f
        val raw = if (ui.volChannel == 1) state.volumeLower else state.volume
        val value = if (dragging) {
            (ui.volDragRatio * 100f + 0.5f).toInt()
        } else {
            raw
        }.coerceIn(0, 100)
        val ratio = if (dragging) ui.volDragRatio.coerceIn(0f, 1f) else value / 100f
        drawBigValue(c, NUMBERS[value], layout.volValueX, layout.volValueBaseline)
        val numW = m3.measureText(NUMBERS[value], VALUE_SIZE, m3.tfDisplay, VALUE_TRACK, true)
        val pctW = m3.measureText(S_PCT, PCT_SIZE, m3.tfBold)
        drawDescRight(
            c, if (state.muted) S_MUTED else VOL_DESCS[ui.volChannel.coerceIn(0, 1)],
            layout.volDescRight, layout.volDescBaseline,
            layout.volValueX + numW + PCT_GAP + pctW + DESC_GAP,
        )

        drawM3Slider(
            c, layout.volSlider, ratio,
            if (state.muted) Icons.SILENT else Icons.AUDIO,
            if (state.muted) tk.outline else tk.primary,
            muted = state.muted,
            hover = if (ui.volDragRatio >= 0f || ui.draggingSlider == 1) ui.sliderThumbAnim else 0f,
        )

        /* ---------------- 音频输出路由行 ---------------- */
        // 分隔线：`.route-row` 的 1px border-top
        fillPaint.shader = null
        fillPaint.color = tk.hairline
        fillPaint.alpha = m3.alphaOf(tk.hairline)
        c.drawRect(card.left + CARD_PAD, layout.routeDividerY, card.right - CARD_PAD, layout.routeDividerY + 1f, fillPaint)

        m3.drawText(
            c, S_AUDIO_ROUTE, layout.routeLabelX, layout.routeLabelBaseline,
            20f, tk.onSurfaceVariant, m3.tfSemiBold,
        )
        drawRouteRow(
            c, ui, layout.audioRoutes,
            channelPos(ui.audioRouteAnim, state.audioRoute, 2),
        )
    }

    /* ==================================================================
     * 媒体卡（MediaSession）
     * ================================================================== */

    private fun drawMedia(c: Canvas, ui: PanelUiState, media: MediaStore) {
        val tk = m3.tokens
        val card = layout.mediaCard
        m3.drawMediaSurface(c, card.left, card.top, card.right, card.bottom, CARD_RADIUS)

        /* ---------- media-top：封面 / 标题 / 艺术家 / 播放键 ---------- */
        val art = layout.mediaArt
        fillPaint.shader = mediaArtShader()
        fillPaint.alpha = 255
        c.drawRoundRect(art.left, art.top, art.right, art.bottom, 18f, 18f, fillPaint)
        fillPaint.shader = null
        // 1px 白 20% 描边
        m3.drawRoundRectRadii(
            c, art.left, art.top, art.right, art.bottom, 18f, 18f, 18f, 18f,
            TRANSPARENT, ART_BORDER, 1f,
        )
        Icons.draw(c, Icons.MUSIC, art.centerX(), art.centerY(), 28f, tk.heroOn)

        val titleMax = layout.mediaTextRight - layout.mediaTextX
        drawTextFit(
            c, if (media.hasSession && media.title.isNotEmpty()) media.title else S_NO_MEDIA,
            layout.mediaTextX, layout.mediaTitleBaseline, 22f, tk.mediaOn, m3.tfBold, titleMax,
        )
        val sub = when {
            !media.hasSession -> S_NO_MEDIA_SUB
            media.artist.isNotEmpty() -> media.artist
            else -> S_NO_MEDIA_SUB
        }
        drawTextFit(
            c, sub, layout.mediaTextX, layout.mediaArtistBaseline,
            20f, tk.mediaSub, m3.tfMedium, titleMax,
        )

        drawMediaPlay(
            c, layout.mediaPlay, media.playing,
            ui.pressedMedia == 1, ui.pressAnim, ui.mediaPlayMorph,
        )

        /* ---------- media-prog-wrap：时间 + 8px 轨道 ---------- */
        splitMediaTime(media)
        m3.drawText(
            c, posText, layout.mediaPosX, layout.mediaTimeBaseline,
            20f, tk.mediaSub, m3.tfMono, tabular = true,
        )
        m3.drawTextRight(
            c, durText, layout.mediaDurRight, layout.mediaTimeBaseline,
            20f, tk.mediaSub, m3.tfMono, tabular = true,
        )

        val track = layout.mediaTrack
        m3.drawPill(c, track.left, track.top, track.right, track.bottom, TRACK_WHITE)
        val ratio = (if (ui.mediaSeeking) ui.mediaSeekRatio else media.progress).coerceIn(0f, 1f)
        val fillR = track.left + track.width() * ratio
        if (media.hasSession && fillR - track.left > TRACK_MIN_FILL) {
            m3.drawPill(c, track.left, track.top, fillR, track.bottom, tk.primaryContainer)
            // 末端 5×20 白色竖条手柄（CSS：`.media-fill::after` right -4 / top -6）
            val hx = fillR + 1.5f
            val cy = track.centerY()
            m3.drawRoundRectRadii(
                c, hx - 2.5f, cy - 10f, hx + 2.5f, cy + 10f,
                2.5f, 2.5f, 2.5f, 2.5f, 0xFFFFFFFF.toInt(),
            )
        } else if (media.hasSession) {
            m3.drawPill(c, track.left, track.top, max(fillR, track.left + 2f), track.bottom, tk.primaryContainer)
        }

        /* ---------- media-controls：上一首 / 下一首 + 来源 ---------- */
        drawMediaSkip(c, layout.mediaPrev, Icons.PREV, ui.pressedMedia == 0, ui.pressAnim)
        drawMediaSkip(c, layout.mediaNext, Icons.NEXT, ui.pressedMedia == 2, ui.pressAnim)
        drawTextRightFit(
            c, S_MEDIA_SRC, layout.mediaSrcRight, layout.mediaSrcBaseline,
            20f, tk.mediaSub, m3.tfMedium,
            layout.mediaSrcRight - layout.mediaNext.right - 12f,
        )
    }

    private fun drawMediaSkip(c: Canvas, r: BRect, icon: Int, pressed: Boolean, pressAnim: Float) {
        val scale = MotionMath.pressScale(if (pressed) pressAnim.coerceIn(0f, 1f) else 0f, PRESS_CIRCLE)
        val save = c.save()
        if (scale < 0.999f) c.scale(scale, scale, r.centerX(), r.centerY())
        m3.drawRoundRectRadii(c, r.left, r.top, r.right, r.bottom, 14f, 14f, 14f, 14f, GLASS_WHITE)
        Icons.draw(c, icon, r.centerX(), r.centerY(), 24f, 0xFFFFFFFF.toInt())
        c.restoreToCount(save)
    }

    /**
     * 播放中 = 圆角方形（18），暂停 = 正圆：Android 16 的形态记忆点。
     * 圆角按 [PanelUiState.mediaPlayMorph] 连续插值（`0f` 正圆 ↔ `1f` 圆角方胶囊）。
     */
    private fun drawMediaPlay(
        c: Canvas, r: BRect, playing: Boolean, pressed: Boolean,
        pressAnim: Float, morph: Float,
    ) {
        val tk = m3.tokens
        val scale = MotionMath.pressScale(if (pressed) pressAnim.coerceIn(0f, 1f) else 0f, PRESS_CIRCLE)
        val save = c.save()
        if (scale < 0.999f) c.scale(scale, scale, r.centerX(), r.centerY())
        val radius = MotionMath.lerp(r.height() * 0.5f, PLAY_RADIUS, morph.coerceIn(0f, 1f))
        m3.drawRoundRectRadii(c, r.left, r.top, r.right, r.bottom, radius, radius, radius, radius, tk.primaryContainer)
        Icons.draw(
            c, if (playing) Icons.PAUSE else Icons.PLAY,
            r.centerX(), r.centerY(), 26f, tk.onPrimaryContainer,
        )
        c.restoreToCount(save)
    }

    /* ==================================================================
     * 快捷开关（4 + 3 两张行）
     * ================================================================== */

    private fun drawQuickSection(c: Canvas, ui: PanelUiState, state: SystemState) {
        val tk = m3.tokens
        m3.drawText(
            c, S_QUICK, layout.quickTitleX, layout.quickTitleBaseline,
            26f, tk.onSurface, m3.tfDisplay, letterSpacing = HEAD_TRACK,
        )
        val titleW = m3.measureText(S_QUICK, 26f, m3.tfDisplay, HEAD_TRACK)
        drawTextRightFit(
            c, S_QUICK_HINT, layout.quickHintRight, layout.quickTitleBaseline,
            20f, tk.onSurfaceVariant, m3.tfMedium,
            layout.quickHintRight - layout.quickTitleX - titleW - HEAD_HINT_GAP,
        )

        for (i in 0 until 7) drawQuickTile(c, ui, state, i)
    }

    private fun drawQuickTile(c: Canvas, ui: PanelUiState, state: SystemState, i: Int) {
        val tk = m3.tokens
        val r = layout.quickTiles[i]
        val anim = ui.quickTileAnim[i].coerceIn(0f, 1f)
        val pressed = ui.pressedHitKind == ControlPageLayout.HIT_QUICK_TILE && ui.pressedHitIndex == i
        val scale = MotionMath.pressScale(if (pressed) ui.pressAnim.coerceIn(0f, 1f) else 0f, PRESS_TILE)
        val save = c.save()
        if (scale < 0.999f) c.scale(scale, scale, r.centerX(), r.centerY())

        // 开：primaryContainer + 圆角 26→34；关：surfaceContainerLowest + hairline
        m3.drawTonalCard(
            c, r.left, r.top, r.right, r.bottom,
            QUICK_RADIUS + QUICK_RADIUS_ON * anim,
            m3.lerpColor(tk.surfaceContainerLowest, tk.primaryContainer, anim),
            m3.lerpColor(tk.hairline, m3.withAlpha(tk.primaryContainer, 0), anim),
            highlight = true, elevated = true,
        )

        // 图标托盘 44：开 = primary 圆底 22 圆角，关 = surfaceContainer 14 圆角
        val trayL = r.left + TILE_PAD
        val trayT = r.top + TILE_PAD
        val trayR = 14f + 8f * anim
        m3.drawRoundRectRadii(
            c, trayL, trayT, trayL + ICON_TRAY, trayT + ICON_TRAY,
            trayR, trayR, trayR, trayR,
            m3.lerpColor(tk.surfaceContainer, tk.primary, anim),
        )
        Icons.draw(
            c, QUICK_ICONS[i], trayL + ICON_TRAY * 0.5f, trayT + ICON_TRAY * 0.5f, 22f,
            m3.lerpColor(tk.onSurfaceVariant, tk.onPrimary, anim),
        )

        // 右上角装饰：展开箭头 / 圆形勾选框 / 三段模式点
        val adornCy = trayT + ICON_TRAY * 0.5f
        when (i) {
            ControlPageLayout.QUICK_TILE_WIFI, ControlPageLayout.QUICK_TILE_BT ->
                drawExpandBadge(c, r.right - TILE_PAD, adornCy, anim)
            ControlPageLayout.QUICK_TILE_DND,
            ControlPageLayout.QUICK_TILE_AIRPLANE,
            ControlPageLayout.QUICK_TILE_ROTATE ->
                drawCheckRing(c, r.right - TILE_PAD, adornCy, tileOn(state, i))
            ControlPageLayout.QUICK_TILE_FOCUS ->
                drawModeDots(c, r.right - TILE_PAD, adornCy, state.focusLock, anim)
            else ->
                drawModeDots(c, r.right - TILE_PAD, adornCy, state.screenMode, anim)
        }

        val textSave = c.save()
        c.clipRect(r.left + TILE_PAD, r.top + 66f, r.right - TILE_PAD, r.bottom - 8f)
        m3.drawText(
            c, ControlPageLayout.QUICK_TILE_TITLES[i], r.left + TILE_PAD, r.bottom - TITLE_OFF,
            22f, m3.lerpColor(tk.onSurface, tk.onPrimaryContainer, anim), m3.tfBold,
        )
        drawTextFit(
            c, quickSub(state, i), r.left + TILE_PAD, r.bottom - SUB_OFF,
            20f, m3.lerpColor(tk.onSurfaceVariant, m3.withAlpha(tk.onPrimaryContainer, 0.82f), anim),
            m3.tfMedium, r.width() - 2f * TILE_PAD,
        )
        c.restoreToCount(textSave)
        c.restoreToCount(save)
    }

    /** Wi-Fi / 蓝牙：右上 30 圆展开箭头（开 = primary 14% 底）。 */
    private fun drawExpandBadge(c: Canvas, rightEdge: Float, cy: Float, anim: Float) {
        val tk = m3.tokens
        val l = rightEdge - EXPAND
        m3.drawPill(
            c, l, cy - EXPAND * 0.5f, rightEdge, cy + EXPAND * 0.5f,
            m3.lerpColor(tk.surfaceContainer, m3.withAlpha(tk.primary, 0.14f), anim),
        )
        Icons.draw(
            c, Icons.CHEVRON_RIGHT, l + EXPAND * 0.5f, cy, 17f,
            m3.lerpColor(tk.onSurfaceVariant, tk.onPrimaryContainer, anim),
        )
    }

    /** 勿扰 / 飞行 / 旋转：右上 24 圆形勾选框（关 = 2px outline 45%，开 = primary + 白勾）。 */
    private fun drawCheckRing(c: Canvas, rightEdge: Float, cy: Float, on: Boolean) {
        val tk = m3.tokens
        val cx = rightEdge - CHECK * 0.5f
        if (on) {
            m3.drawPill(c, cx - CHECK * 0.5f, cy - CHECK * 0.5f, cx + CHECK * 0.5f, cy + CHECK * 0.5f, tk.primary)
            Icons.draw(c, Icons.CHECK, cx, cy, 14f, tk.onPrimary)
        } else {
            m3.drawPill(
                c, cx - CHECK * 0.5f, cy - CHECK * 0.5f, cx + CHECK * 0.5f, cy + CHECK * 0.5f,
                TRANSPARENT, m3.withAlpha(tk.outline, 0.45f), 2f,
            )
        }
    }

    /** 双屏 / 焦点：右上 3 颗 7px 模式点（当前档 95%，其余 25%）。 */
    private fun drawModeDots(c: Canvas, rightEdge: Float, cy: Float, index: Int, anim: Float) {
        val tk = m3.tokens
        val total = 3f * DOT + 2f * DOT_GAP
        val color = m3.lerpColor(tk.onSurfaceVariant, tk.onPrimaryContainer, anim)
        var x = rightEdge - total + DOT * 0.5f
        val lit = index.coerceIn(0, 2)
        for (k in 0 until 3) {
            val on = k == lit
            fillPaint.shader = null
            fillPaint.color = color
            fillPaint.alpha = if (on) 242 else 64
            c.drawCircle(x, cy, DOT * 0.5f * (if (on) 1.15f else 1f), fillPaint)
            x += DOT + DOT_GAP
        }
    }

    /* ==================================================================
     * 实用工具与系统（4×2 = 8 项）
     * ================================================================== */

    private fun drawToolsSection(c: Canvas, ui: PanelUiState, state: SystemState) {
        val tk = m3.tokens
        m3.drawText(
            c, S_TOOLS, layout.toolsTitleX, layout.toolsTitleBaseline,
            26f, tk.onSurface, m3.tfDisplay, letterSpacing = HEAD_TRACK,
        )
        val titleW = m3.measureText(S_TOOLS, 26f, m3.tfDisplay, HEAD_TRACK)
        drawTextRightFit(
            c, S_TOOLS_HINT, layout.toolsHintRight, layout.toolsTitleBaseline,
            20f, tk.onSurfaceVariant, m3.tfMedium,
            layout.toolsHintRight - layout.toolsTitleX - titleW - HEAD_HINT_GAP,
        )

        for (i in 0 until 8) {
            val r = layout.toolTiles[i]
            val pressed = ui.pressedHitKind == ControlPageLayout.HIT_TOOL_TILE && ui.pressedHitIndex == i
            val scale = MotionMath.pressScale(if (pressed) ui.pressAnim.coerceIn(0f, 1f) else 0f, PRESS_TILE)
            val save = c.save()
            if (scale < 0.999f) c.scale(scale, scale, r.centerX(), r.centerY())

            m3.drawTonalCard(
                c, r.left, r.top, r.right, r.bottom, TOOL_RADIUS,
                tk.surfaceContainerLowest, tk.hairline, highlight = true, elevated = true,
            )

            // 图标托盘 44 / 圆角 14：录屏 = 暖色，校准 = 冷色，系统类 = 中性
            val trayL = r.left + TOOL_PAD
            val trayT = r.top + TILE_PAD
            val trayBg = when (i) {
                ControlPageLayout.TOOL_RECORD -> tk.tertiaryContainer
                ControlPageLayout.TOOL_CAL -> tk.secondaryContainer
                ControlPageLayout.TOOL_RECENTS,
                ControlPageLayout.TOOL_DRAWER,
                ControlPageLayout.TOOL_SETTINGS -> tk.surfaceContainer
                else -> tk.secondaryContainer
            }
            val trayFg = when (i) {
                ControlPageLayout.TOOL_RECORD -> tk.onTertiaryContainer
                ControlPageLayout.TOOL_CAL -> tk.onSecondaryContainer
                ControlPageLayout.TOOL_RECENTS,
                ControlPageLayout.TOOL_DRAWER,
                ControlPageLayout.TOOL_SETTINGS -> tk.onSurfaceVariant
                else -> tk.onSecondaryContainer
            }
            m3.drawRoundRectRadii(
                c, trayL, trayT, trayL + ICON_TRAY, trayT + ICON_TRAY,
                14f, 14f, 14f, 14f, trayBg,
            )
            Icons.draw(c, TOOL_ICONS[i], trayL + ICON_TRAY * 0.5f, trayT + ICON_TRAY * 0.5f, 22f, trayFg)

            // 展开能力：录屏 / 校准 / 触控板 / 软键盘 右上 28 圆箭头
            if (TOOL_HAS_ARROW[i]) {
                val al = r.right - TOOL_PAD - ARROW
                val at = trayT + (ICON_TRAY - ARROW) * 0.5f
                m3.drawPill(c, al, at, al + ARROW, at + ARROW, tk.surfaceContainerLow)
                Icons.draw(
                    c, Icons.CHEVRON_RIGHT, al + ARROW * 0.5f, at + ARROW * 0.5f, 17f,
                    tk.onSurfaceVariant,
                )
            }

            drawTextFit(
                c, ControlPageLayout.TOOL_TILE_TITLES[i], trayL, r.bottom - TOOL_TITLE_OFF,
                22f, tk.onSurface, m3.tfBold, r.width() - 2f * TOOL_PAD,
            )
            drawTextFit(
                c, toolSub(state, i), trayL, r.bottom - TOOL_SUB_OFF,
                20f, tk.onSurfaceVariant, m3.tfMedium, r.width() - 2f * TOOL_PAD,
            )
            c.restoreToCount(save)
        }
    }

    /* ================================ 通用 ================================ */

    /** 62px Display 大数字 + 24px `%`（`.slider-big` + `span.pct`）。 */
    private fun drawBigValue(c: Canvas, num: String, x: Float, baseline: Float) {
        val tk = m3.tokens
        m3.drawText(
            c, num, x, baseline, VALUE_SIZE, tk.onSurface, m3.tfDisplay,
            letterSpacing = VALUE_TRACK, tabular = true,
        )
        val numW = m3.measureText(num, VALUE_SIZE, m3.tfDisplay, VALUE_TRACK, true)
        m3.drawText(c, S_PCT, x + numW + PCT_GAP, baseline, PCT_SIZE, tk.onSurfaceVariant, m3.tfBold)
    }

    /** `.slider-desc`：20px Medium 右对齐，放不下就省略，绝不越过数值块。 */
    private fun drawDescRight(c: Canvas, s: String, xRight: Float, base: Float, roomLeft: Float) {
        val tk = m3.tokens
        drawTextRightFit(c, s, xRight, base, 20f, tk.onSurfaceVariant, m3.tfMedium, xRight - roomLeft)
    }

    /**
     * 连续位置解析：`anim >= 0f` 用平滑位置，`< 0f`（未初始化哨兵）退回离散下标。零分配。
     */
    private fun channelPos(anim: Float, index: Int, last: Int): Float =
        if (anim >= 0f) anim.coerceIn(0f, last.toFloat()) else index.coerceIn(0, last).toFloat()

    /**
     * `.chan-group` 频道胶囊：`surfaceContainer` 药丸容器 + 一颗随 [position] 滑行的
     * `primary` 全胶囊（在相邻两格之间插值，跨过 3px 缝），文字按接近度平滑换色。
     */
    private fun drawChannelGroup(
        c: Canvas,
        ui: PanelUiState,
        group: BRect,
        rects: Array<BRect>,
        labels: Array<String>,
        hitKind: Int,
        position: Float,
    ) {
        val tk = m3.tokens
        m3.drawPill(c, group.left, group.top, group.right, group.bottom, tk.surfaceContainer)

        val last = rects.size - 1
        val pos = position.coerceIn(0f, last.toFloat())
        val idx0 = floor(pos).toInt().coerceIn(0, last)
        val idx1 = (idx0 + 1).coerceIn(0, last)
        val frac = (pos - idx0).coerceIn(0f, 1f)
        val ra = rects[idx0]
        val rb = rects[idx1]
        val pressedIdx = if (ui.pressedHitKind == hitKind) ui.pressedHitIndex else -1
        val press = if (pressedIdx == idx0 || pressedIdx == idx1) ui.pressAnim.coerceIn(0f, 1f) else 0f
        val scale = MotionMath.pressScale(press, PRESS_SEG)
        val pl = MotionMath.lerp(ra.left, rb.left, frac)
        val pt = MotionMath.lerp(ra.top, rb.top, frac)
        val pr = MotionMath.lerp(ra.right, rb.right, frac)
        val pb = MotionMath.lerp(ra.bottom, rb.bottom, frac)
        val save = c.save()
        if (scale < 0.999f) c.scale(scale, scale, (pl + pr) * 0.5f, (pt + pb) * 0.5f)
        m3.drawPill(c, pl, pt, pr, pb, tk.primary)
        c.restoreToCount(save)

        drawSegmentLabels(c, ui, rects, labels, hitKind, pos, tk.onSurfaceVariant, tk.onPrimary)
    }

    /**
     * `.route-row` 三段路由：`surfaceContainerLow` 底托（外角 22 / 内角 10），
     * 选中项 `secondaryContainer` 全胶囊，随 [position] 滑行。
     */
    private fun drawRouteRow(
        c: Canvas,
        ui: PanelUiState,
        rects: Array<BRect>,
        position: Float,
    ) {
        val tk = m3.tokens
        val last = rects.size - 1
        val pos = position.coerceIn(0f, last.toFloat())

        for (i in rects.indices) {
            val r = rects[i]
            val blend = (1f - abs(i - pos)).coerceIn(0f, 1f)
            if (blend >= 0.98f) continue
            val cap = r.height() * 0.5f
            val baseTl = if (i == 0) 22f else 10f
            val baseTr = if (i == last) 22f else 10f
            val baseBr = if (i == last) 22f else 10f
            val baseBl = if (i == 0) 22f else 10f
            val vis = 1f - blend
            m3.drawRoundRectRadii(
                c, r.left, r.top, r.right, r.bottom,
                baseTl + (cap - baseTl) * blend,
                baseTr + (cap - baseTr) * blend,
                baseBr + (cap - baseBr) * blend,
                baseBl + (cap - baseBl) * blend,
                if (vis < 0.999f) m3.withAlpha(tk.surfaceContainerLow, vis) else tk.surfaceContainerLow,
            )
        }

        val idx0 = floor(pos).toInt().coerceIn(0, last)
        val idx1 = (idx0 + 1).coerceIn(0, last)
        val frac = (pos - idx0).coerceIn(0f, 1f)
        val ra = rects[idx0]
        val rb = rects[idx1]
        val pl = MotionMath.lerp(ra.left, rb.left, frac)
        val pt = MotionMath.lerp(ra.top, rb.top, frac)
        val pr = MotionMath.lerp(ra.right, rb.right, frac)
        val pb = MotionMath.lerp(ra.bottom, rb.bottom, frac)
        m3.drawPill(c, pl, pt, pr, pb, tk.secondaryContainer)

        drawSegmentLabels(
            c, ui, rects, ControlPageLayout.AUDIO_ROUTE_LABELS,
            ControlPageLayout.HIT_AUDIO_ROUTE, pos,
            tk.onSurfaceVariant, tk.onSecondaryContainer,
        )
    }

    /** 分段按钮文字：按 1−|i−pos| 的接近度在「未选中色 → 选中色」之间平滑过渡。 */
    private fun drawSegmentLabels(
        c: Canvas,
        ui: PanelUiState,
        rects: Array<BRect>,
        labels: Array<String>,
        hitKind: Int,
        pos: Float,
        idleColor: Int,
        onColor: Int,
    ) {
        for (i in rects.indices) {
            val r = rects[i]
            val wgt = (1f - abs(i - pos)).coerceIn(0f, 1f)
            val pressI = if (ui.pressedHitKind == hitKind && ui.pressedHitIndex == i) {
                ui.pressAnim.coerceIn(0f, 1f)
            } else {
                0f
            }
            val ts = MotionMath.pressScale(pressI, PRESS_SEG)
            val sv = c.save()
            if (ts < 0.999f) c.scale(ts, ts, r.centerX(), r.centerY())
            m3.drawTextCenter(
                c, labels[i], r.centerX(), r.centerY() + 7f, 20f,
                m3.lerpColor(idleColor, onColor, wgt),
                if (wgt >= 0.6f) m3.tfBold else m3.tfSemiBold,
            )
            c.restoreToCount(sv)
        }
    }

    /**
     * Android 16 Material 3 Expressive 粗胶囊断隙滑块（按 HTML `.m3-slider` 1:1 自绘）。
     *
     * [box] 是 54 高的交互矩形，内部轨道高 [TRACK_H]（46）居中：
     *
     * ```
     * 常规：[激活 56..][6px 缝][6×52 手柄][6px 缝][底轨 …… ● 6px 点]
     * 顶满：激活铺满整条轨道（四角胶囊），底轨隐藏，手柄内收到 右-16 变半透明白
     * ```
     *
     * `--val ≥ 94` 即顶满（与原型 JS 的 `M3_FULL_AT = 94` 一致），因此 100% 时
     * 填充严丝合缝顶满轨道，左右对称，不留灰色空尾。
     */
    private fun drawM3Slider(
        c: Canvas,
        box: BRect,
        progress: Float,
        iconId: Int,
        accentColor: Int,
        muted: Boolean,
        hover: Float,
    ) {
        val tk = m3.tokens
        val p = progress.coerceIn(0f, 1f)
        val full = p * 100f >= FULL_AT
        val l = box.left
        val r = box.right
        val top = box.top + (box.height() - TRACK_H) * 0.5f
        val bottom = top + TRACK_H
        val cy = (top + bottom) * 0.5f
        val cap = TRACK_H * 0.5f
        val width = r - l

        // CSS：--slider-fill-end = max(56px, 3px + val × (100% − 16px) / 100)（是**宽度**，非坐标）
        val fillW = max(ICON_BUBBLE, 3f + p * (width - THUMB_SPAN)).coerceAtMost(width)
        val activeRight = if (full) r else l + fillW
        val handleCx = if (full) r - FULL_HANDLE_INSET else activeRight + THUMB_HALF_SPAN

        // 1 · 右底轨（顶满时隐藏）
        if (!full) {
            m3.drawRoundRectRadii(
                c, activeRight + THUMB_SPAN, top, r, bottom,
                10f, cap, cap, 10f, tk.surfaceContainerHigh,
            )
            // 右端内侧 14px 的 6px 主色小圆点（45%）
            fillPaint.shader = null
            fillPaint.color = tk.primary
            fillPaint.alpha = 115
            c.drawCircle(r - DOT_INSET, cy, DOT_R, fillPaint)
        }

        // 2 · 激活段
        if (full) {
            m3.drawPill(c, l, top, r, bottom, accentColor)
        } else {
            m3.drawRoundRectRadii(c, l, top, activeRight, bottom, cap, 10f, 10f, cap, accentColor)
        }

        // 3 · 左侧图标（坐在 56px 圆泡中心，CSS padding-left 15 + 20px 图标）
        if (iconId >= 0) {
            Icons.draw(c, iconId, l + ICON_PAD + 10f, cy, 20f, tk.onPrimary)
        }

        // 4 · 竖条手柄：6 × 52，拖动 / 悬停时宽 ×1.35、高 ×1.04
        val t = hover.coerceIn(0f, 1f)
        val hw = THUMB_W * (1f + 0.35f * t) * 0.5f
        val hh = THUMB_H * (1f + 0.04f * t) * 0.5f
        val handleColor = when {
            muted -> tk.outline
            full -> FULL_HANDLE
            else -> accentColor
        }
        m3.drawRoundRectRadii(
            c, handleCx - hw, cy - hh, handleCx + hw, cy + hh,
            hw, hw, hw, hw, handleColor,
        )
    }

    /**
     * 单行省略绘制：只有真的放不下才走 [fitText]（带身份缓存，避免每帧重复截断）。
     */
    private fun drawTextFit(
        c: Canvas, s: String, x: Float, base: Float, size: Float, color: Int,
        tf: Typeface, maxW: Float,
    ) {
        if (s.isEmpty() || maxW <= 0f) return
        val str = fitText(s, size, tf, maxW)
        m3.drawText(c, str, x, base, size, color, tf)
    }

    /** 右对齐版本（block-head 的 hint / 媒体来源文案）。 */
    private fun drawTextRightFit(
        c: Canvas, s: String, xRight: Float, base: Float, size: Float, color: Int,
        tf: Typeface, maxW: Float,
    ) {
        if (s.isEmpty() || maxW <= 0f) return
        val str = fitText(s, size, tf, maxW)
        m3.drawTextRight(c, str, xRight, base, size, color, tf)
    }

    /**
     * 放得下就原样返回，放不下才截断，并把结果按「源串身份 + 可用宽」缓存 16 条 ——
     * 超宽文案（如 `卡片轮播 · Dock`）在稳定帧里不会再产生子串。
     */
    private fun fitText(s: String, size: Float, tf: Typeface, maxW: Float): String {
        if (m3.measureText(s, size, tf) <= maxW) return s
        for (k in 0 until FIT_SLOTS) {
            if (fitSrc[k] === s && fitMax[k] == maxW) return fitOut[k] ?: s
        }
        val out = m3.ellipsize(s, maxW, size, tf)
        fitSrc[fitAt] = s
        fitOut[fitAt] = out
        fitMax[fitAt] = maxW
        fitAt = (fitAt + 1) % FIT_SLOTS
        return out
    }

    /** 媒体封面渐变（构建期 / 换主题后首次绘制时创建一次，之后零分配）。 */
    private fun mediaArtShader(): LinearGradient {
        val cached = artShader
        if (cached != null) return cached
        val r = layout.mediaArt
        val s = LinearGradient(
            r.left, r.top, r.right, r.bottom,
            m3.tokens.heroBg1, m3.tokens.heroBg2, Shader.TileMode.CLAMP,
        )
        artShader = s
        return s
    }

    /** `MediaStore.timeText` 形如 `1:42 / 3:18`：只在内容变化时拆分一次。 */
    private fun splitMediaTime(media: MediaStore) {
        val t = media.timeText
        if (t == timeSource) return
        timeSource = t
        val k = t.indexOf(TIME_SEP)
        if (k <= 0) {
            posText = S_TIME_EMPTY
            durText = S_TIME_EMPTY
        } else {
            posText = t.substring(0, k)
            durText = t.substring(k + TIME_SEP.length)
        }
    }

    private fun tileOn(state: SystemState, i: Int): Boolean = when (i) {
        ControlPageLayout.QUICK_TILE_WIFI -> state.wifiOn
        ControlPageLayout.QUICK_TILE_BT -> state.btOn
        ControlPageLayout.QUICK_TILE_DND -> state.dndOn
        ControlPageLayout.QUICK_TILE_AIRPLANE -> state.airplaneOn
        ControlPageLayout.QUICK_TILE_ROTATE -> state.autoRotate
        ControlPageLayout.QUICK_TILE_FOCUS -> state.focusLock != 0
        else -> state.screenMode == 0
    }

    private fun quickSub(state: SystemState, i: Int): String = when (i) {
        ControlPageLayout.QUICK_TILE_WIFI -> when {
            state.wifiOn && state.wifiSsid.isNotEmpty() -> state.wifiSsid
            state.wifiOn -> S_ON
            else -> S_OFF
        }
        // 只有真的连上了设备才显示设备摘要，否则一律「已开启」——不再是「已连接 已开启」
        ControlPageLayout.QUICK_TILE_BT -> when {
            state.btOn && state.btDevices.isNotEmpty() && state.btConnectedSummary.isNotEmpty() ->
                state.btConnectedSummary
            state.btOn -> S_ON
            else -> S_OFF
        }
        ControlPageLayout.QUICK_TILE_DND -> if (state.dndOn) S_ON else S_OFF
        ControlPageLayout.QUICK_TILE_AIRPLANE -> if (state.airplaneOn) S_ON else S_OFF
        ControlPageLayout.QUICK_TILE_ROTATE -> if (state.autoRotate) S_AUTO_ROTATE else S_ROTATE_LOCKED
        ControlPageLayout.QUICK_TILE_FOCUS ->
            if (state.focusLock == 0) S_FOCUS_AUTO else VendorKeys.focusLabel(state.focusLock)
        else -> DUAL_LABELS[if (state.screenMode in 0..2) state.screenMode else 0]
    }

    private fun toolSub(state: SystemState, i: Int): String = when (i) {
        ControlPageLayout.TOOL_RECORD -> recordSub(state)
        ControlPageLayout.TOOL_CAL -> calSub(state)
        else -> TOOL_SUBS[i]
    }

    /** `双屏 · 60fps`：仅在录制目标 / 帧率变化时重建。 */
    private fun recordSub(state: SystemState): String {
        val key = state.recordTarget * 1000 + state.recordFps
        if (key != recordKey) {
            recordKey = key
            recordText = REC_TARGETS[state.recordTarget.coerceIn(0, 2)] + " · " + state.recordFps + "fps"
        }
        return recordText
    }

    /** `6500K / 6900K`：仅在两侧色温文本变化时重建。 */
    private fun calSub(state: SystemState): String {
        if (state.tempUpperText != calUpper || state.tempLowerText != calLower) {
            calUpper = state.tempUpperText
            calLower = state.tempLowerText
            calText = calUpper + " / " + calLower
        }
        return calText
    }

    /* ---------------------------- 变更检测缓存 ---------------------------- */

    private var timeSource: String = ""
    private var posText: String = S_TIME_EMPTY
    private var durText: String = S_TIME_EMPTY

    private var recordKey: Int = Int.MIN_VALUE
    private var recordText: String = "双屏 · 60fps"

    private var calUpper: String = ""
    private var calLower: String = ""
    private var calText: String = "6500K / 6900K"

    private val fitSrc = arrayOfNulls<String>(FIT_SLOTS)
    private val fitOut = arrayOfNulls<String>(FIT_SLOTS)
    private val fitMax = FloatArray(FIT_SLOTS)
    private var fitAt = 0

    private companion object {
        /* ------------------------------ 视觉常量 ------------------------------ */
        const val CARD_RADIUS = 30f
        const val QUICK_RADIUS = 26f
        const val QUICK_RADIUS_ON = 8f
        const val TOOL_RADIUS = 26f

        /** 媒体播放键「播放中」形态的圆角（暂停时为正圆，半径取高的一半）。 */
        const val PLAY_RADIUS = 18f

        /** 磁贴内边距：`.qs-tile` 18px，`.tool-card` 横向 16px。 */
        const val TILE_PAD = 18f
        const val TOOL_PAD = 16f
        const val ICON_TRAY = 44f

        /** 标题 / 副文案基线：距卡片底 = 下内边距 + 行框 + 下行 */
        const val TITLE_OFF = 48f
        const val SUB_OFF = 21f
        const val TOOL_TITLE_OFF = 50f
        const val TOOL_SUB_OFF = 23f

        const val EXPAND = 30f
        const val CHECK = 24f
        const val ARROW = 28f
        const val DOT = 7f
        const val DOT_GAP = 5f

        /** `.slider-big` 62px / `span.pct` 24px。 */
        const val VALUE_SIZE = 62f
        const val VALUE_TRACK = -0.04f
        const val PCT_SIZE = 24f
        const val PCT_GAP = 3f
        const val DESC_GAP = 12f

        const val HEAD_TRACK = -0.02f
        const val HEAD_HINT_GAP = 16f

        /* ------------------------------- 滑杆细节 ------------------------------- */
        const val TRACK_H = 46f
        const val THUMB_W = 6f
        const val THUMB_H = 52f
        const val THUMB_SPAN = 16f
        const val THUMB_HALF_SPAN = 8f
        const val ICON_BUBBLE = 56f
        const val ICON_PAD = 15f
        const val DOT_INSET = 17f
        const val DOT_R = 3f
        /** 原型 JS：`M3_FULL_AT = 94` —— ≥94% 即顶满。 */
        const val FULL_AT = 94f
        const val FULL_HANDLE_INSET = 16f
        const val FULL_HANDLE = 0xD9FFFFFF.toInt()

        /* ------------------------------- 媒体卡 ------------------------------- */
        const val TRACK_WHITE = 0x29FFFFFF
        const val GLASS_WHITE = 0x1AFFFFFF
        const val ART_BORDER = 0x33FFFFFF
        const val TRANSPARENT = 0x00000000
        const val TRACK_MIN_FILL = 4f
        const val TIME_SEP = " / "

        /* ------------------------------- 按压缩放 ------------------------------- */
        const val PRESS_TILE = 0.955f
        const val PRESS_SEG = 0.95f
        const val PRESS_CIRCLE = 0.92f

        /* -------------------------------- 文案 -------------------------------- */
        const val CARD_PAD = 24f

        const val S_BRIGHTNESS = "亮度"
        const val S_VOLUME = "音量"
        const val S_PCT = "%"
        const val S_MUTED = "已静音"
        const val S_AUDIO_ROUTE = "音频输出"
        const val S_NO_MEDIA = "暂无播放媒体"
        const val S_NO_MEDIA_SUB = "MediaSession · 未连接"
        const val S_MEDIA_SRC = "MediaSession · 音乐"
        const val S_TIME_EMPTY = "--:--"

        const val S_QUICK = "快捷开关"
        const val S_QUICK_HINT = "Wi-Fi / 蓝牙点击展开列表 · 双屏与焦点三态循环"
        const val S_TOOLS = "实用工具与系统"
        const val S_TOOLS_HINT = "录屏与校准支持展开 · 触控板 / 软键盘 / 设置已升级独立页"

        const val S_ON = "已开启"
        const val S_OFF = "已关闭"
        const val S_AUTO_ROTATE = "自动旋转"
        const val S_ROTATE_LOCKED = "已锁定 · 横屏"
        const val S_FOCUS_AUTO = "自动分配"

        val BRI_DESCS = arrayOf("双屏联动背光", "上屏独立背光", "下屏独立背光")
        val VOL_DESCS = arrayOf("主屏媒体音量", "下屏音量")
        val DUAL_LABELS = arrayOf("双屏同显", "仅上屏", "仅下屏")
        val REC_TARGETS = arrayOf("双屏", "上屏", "下屏")

        /** 0..100 的整数文案表（`draw` 内直查，零分配）。 */
        val NUMBERS = Array(101) { it.toString() }

        /** 下标即功能下标（0 Wi-Fi / 1 蓝牙 / 2 勿扰 / 3 飞行 / 4 旋转 / 5 焦点 / 6 双屏）。 */
        val QUICK_ICONS = intArrayOf(
            Icons.WIFI, Icons.BT, Icons.MOON, Icons.PLANE,
            Icons.ROTATE, Icons.FOCUS, Icons.DUAL_SCREEN,
        )

        val TOOL_ICONS = intArrayOf(
            Icons.SHOT, Icons.REC, Icons.PALETTE, Icons.MOUSE,
            Icons.KEYBOARD, Icons.LAYERS, Icons.GRID, Icons.GEAR,
        )

        /** 与 `ControlPageLayout.TOOL_TILE_TITLES` 一一对应的短副标签。 */
        val TOOL_SUBS = arrayOf(
            "保存至相册", "双屏 · 60fps", "6500K / 6900K", "上屏虚拟鼠标",
            "向主屏输入", "卡片轮播 · Dock", "全部应用", "权限与偏好",
        )

        /** 右上 28px 圆形展开箭头：录屏 / 校准 / 触控板 / 软键盘。 */
        val TOOL_HAS_ARROW = booleanArrayOf(
            false, true, true, true, true, false, false, false,
        )

        const val FIT_SLOTS = 16
    }
}
