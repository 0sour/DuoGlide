package com.sour.duoglide.overlay

import android.graphics.Canvas
import android.graphics.Paint
import com.sour.duoglide.core.anim.MotionMath
import com.sour.duoglide.core.layout.BRect
import com.sour.duoglide.core.layout.SheetLayouts
import com.sour.duoglide.core.perf.PerfSnapshot
import com.sour.duoglide.core.perf.RunningAppMem
import com.sour.duoglide.core.system.BtDeviceItem
import com.sour.duoglide.core.system.ConnectivityParsers
import com.sour.duoglide.core.system.SystemState
import com.sour.duoglide.core.system.WifiNetworkItem
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToLong

/**
 * DuoGlide · 7 个模态展开弹层的统一 Material 3 Expressive 画笔。
 *
 * 布局真源是 [SheetLayouts]（只描述矩形与命中语义），本文件只负责「把矩形画成 M3 表面」：
 * 遮罩 → 容器 → 顶栏 → 各弹层主体 → 底部操作栏。主题色全部走 [M3Theme] 的 6 套动态色板，
 * 明暗由 `m3.apply` 决定，本文件不出现任何硬编码颜色。
 *
 * ## 双层陶瓷层次（对齐原型 `.sheet { background: var(--surface) }`）
 * - 弹层容器 = `surface`（[M3Theme.drawSheetContainer]）；
 * - 所有内容卡（摘要 / 列表行 / 分组卡 / 目标卡 / 趋势卡 / 热区卡）= `surfaceContainerLowest`；
 * - 更柔和的次级容器（页脚摘要、开关壳、图标底盘）= `surfaceContainerLow`。
 * 因此白卡、未选中按钮与列表项都能在弹窗底上立体浮出，不再「白糊白」。
 *
 * ## 实机可读性硬标（1280×960 @ Retroid Pocket Duo）
 * **本文件任何字号都 ≥ 20f**：弹窗主标题 28f / 副标题 20f / 区块标题与应用名 22f /
 * 温度大值 38f / 内存数字 26f / 按钮 21–22f。长文本一律经过 [textFit] 单行省略，
 * 绝不越过右侧按钮或被裁切成半个字。
 *
 * ## 零分配约定（onDraw 严格 0 对象）
 * - 所有 `Paint` / [BRect] / `FloatArray` / `StringBuilder` 都是字段，类初始化时创建一次。
 * - 数字文案（`"已用 5.8 GB / 12.0 GB"`、`"清理 4 项 · 约 1.2 GB"`、`"峰值 48°"` 等）**不拼字符串**：
 *   写入复用的 [StringBuilder]，再用 `Canvas.drawText(CharSequence, start, end, …)` 直接落笔。
 * - 列表只用**下标循环**（`list[i]`），不用 `for (e in list)` / `map` / `filter`。
 * - 入场动画在 `anim >= 0.995` 时**不调用 saveLayer**，直接直画（稳态零图层）。
 *
 * ## 入场 / 退场
 * `ui.sheetAnim`（0..1）：遮罩透明度、卡片 `0.945 → 1.0` 缩放、`22px` 垂直上浮、整体 alpha
 * 共用同一条曲线。退场按同曲线反向播放（`anim` 趋 0 时整体淡出并回落）。
 *
 * ## 连续动效（Wave 2A）
 * 开关与分段全部消费 [PanelUiState] 的连续浮点：5 颗 M3 Switch 直接吃 `sheetWifiSwitchAnim`
 * / `sheetBtSwitchAnim` / `sheetShotCopyAnim` / `sheetRecInternalAnim` / `sheetRecMicAnim`，
 * 风扇 4 段与录屏「画面 / 帧率」段吃 `fanModeAnim` / `sheetRecTargetAnim` / `sheetRecFpsAnim`，
 * 各画一颗在相邻格之间滑行的 `primary` 全胶囊。
 *
 * ## 用法
 * ```
 * private val sheets = SheetsPainter(m3)          // 与舞台共用同一个 M3Theme 实例
 * sheets.syncTheme(paletteId, dark)               // 主题变化时
 * sheets.ensureLayout(ui.activeSheet, w, h, n)    // 命中前
 * sheets.draw(c, w, h, ui, state, perf)           // 最后一层
 * ```
 * 单线程使用（主线程 onDraw），不是线程安全的。
 */
class SheetsPainter(val m3: M3Theme = M3Theme()) {

    /** 7 个弹层的布局与命中矩形（与手势层共用同一套几何）。 */
    val layout = SheetLayouts()

    // ==================================================================
    // 布局缓存与主题令牌
    // ==================================================================

    private var builtW = -1f
    private var builtH = -1f
    private var builtType = SheetLayouts.SHEET_NONE
    private var builtItems = -1

    /** 每次读 [M3Theme.tokens] 都是同一个不可变实例，不分配。 */
    private val tk: M3Tokens get() = m3.tokens

    // ==================================================================
    // 复用画笔（一次性创建）
    // ==================================================================

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    /** 画文字用的画笔（字号 / 字重 / 对齐 / 等宽数字逐次设置）。 */
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    /** 只用来量宽度，避免污染 [tp] 的绘制状态。 */
    private val mp = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    // ==================================================================
    // 复用几何与非分配文案缓冲
    // ==================================================================

    private val geo = BRect()
    private val aux = BRect()

    /** 主文案缓冲（摘要行 / 状态行 / 分区标题）。 */
    private val sb = StringBuilder(96)

    /** 次要文案缓冲（右侧数值、胶囊文字）。 */
    private val sb2 = StringBuilder(64)

    /** 三级缓冲（会先测量、再决定是否缩短的长文案）。 */
    private val sb3 = StringBuilder(64)

    /** 温度曲线 NaN 补偿缓冲（历史序列上限 60 点，留余量）。 */
    private val series = FloatArray(96)

    /** 4 个热区的数值 / 峰值 / 是否有值 / 线条色（每帧刷新，零分配）。 */
    private val zoneTemp = FloatArray(4)
    private val zonePeak = FloatArray(4)
    private val zoneHasTemp = BooleanArray(4)
    private val zoneHasPeak = BooleanArray(4)
    private val zoneColor = IntArray(4)

    /** 当前按压态快照（行按压需要 kind + index 两个字段，避免逐行重复读 ui）。 */
    private var pressKind = 0
    private var pressIndex = -1

    // ==================================================================
    // 公开 API
    // ==================================================================

    /** 切换 6 套动态主题色 × 日夜深浅（只在真正变化时重建渐变）。 */
    fun syncTheme(paletteId: String, dark: Boolean) {
        m3.apply(paletteId, dark)
    }

    /**
     * 按需重建弹层布局（`type + 尺寸 + 列表行数` 任一变化才重算，避免每帧 build）。
     *
     * `itemCount` 只影响 MEM / WIFI / BT 的滚动上限，其余弹层传 0 即可。
     */
    fun ensureLayout(sheetType: Int, w: Float, h: Float, itemCount: Int) {
        val n = itemCount.coerceAtLeast(0)
        if (sheetType == builtType && w == builtW && h == builtH && n == builtItems) return
        builtType = sheetType
        builtW = w
        builtH = h
        builtItems = n
        layout.build(w, h, sheetType, n)
    }

    /**
     * 绘制当前打开的弹层（遮罩 + 卡片 + 内容），必须在面板其它图层之后调用。
     *
     * @param w/h   整屏设计坐标（1280×960 基准）
     * @param ui    交互态（`activeSheet` / `sheetAnim` / `sheetScrollY` / 多选与加载态 / 按压态）
     * @param state 系统数据态（Wi-Fi / 蓝牙 / 录屏 / 校准 / 风扇）
     * @param perf  性能快照（内存、温度、历史曲线）
     */
    fun draw(
        c: Canvas,
        w: Float,
        h: Float,
        ui: PanelUiState,
        state: SystemState,
        perf: PerfSnapshot,
    ) {
        val type = ui.activeSheet
        if (type == SheetLayouts.SHEET_NONE) return
        val anim = ui.sheetAnim
        if (anim <= 0.004f) return

        ensureLayout(type, w, h, itemCountOf(type, ui, state))
        pressKind = ui.pressedHitKind
        pressIndex = ui.pressedHitIndex

        // 1 · 遮罩（scrim 随 anim 渐入）
        m3.drawSheetBackdrop(c, w, h, anim)

        // 2 · 容器：围绕卡片中心缩放 + 垂直上浮；anim 到 1 时直接直画（零图层开销）
        val card = layout.card
        val cx = card.centerX()
        val cy = card.centerY()
        // 入场：干脆利落的 0.945 → 1 缩放 + 22px 上浮（不飘、不拖尾）。
        val scale = 0.945f + 0.055f * anim
        val dy = (1f - anim) * 22f

        val save: Int
        if (anim >= 0.995f) {
            save = c.save()
        } else {
            val pad = 130f
            val alpha = (anim * 255f).toInt().coerceIn(0, 255)
            // 5 参重载（无 saveFlags）在新版 API 中未标记 deprecated，是唯一零警告的图层入口。
            save = c.saveLayerAlpha(
                card.left - pad, card.top - pad + dy,
                card.right + pad, card.bottom + pad,
                alpha,
            )
        }
        c.translate(cx, cy + dy)
        c.scale(scale, scale)
        c.translate(-cx, -cy)

        m3.drawSheetContainer(c, card.left, card.top, card.right, card.bottom, SHEET_RADIUS)

        when (type) {
            SheetLayouts.SHEET_MEM -> drawMem(c, ui, perf)
            SheetLayouts.SHEET_THERMAL -> drawThermal(c, ui, state, perf)
            SheetLayouts.SHEET_WIFI -> drawWifi(c, ui, state)
            SheetLayouts.SHEET_BT -> drawBt(c, ui, state)
            SheetLayouts.SHEET_SHOT -> drawShot(c, ui, state)
            SheetLayouts.SHEET_RECORD -> drawRecord(c, ui, state)
            SheetLayouts.SHEET_CAL -> drawCal(c, ui, state)
        }

        c.restoreToCount(save)
    }

    private fun itemCountOf(type: Int, ui: PanelUiState, state: SystemState): Int = when (type) {
        SheetLayouts.SHEET_MEM -> ui.memApps.size
        SheetLayouts.SHEET_WIFI -> state.wifiNetworks.size
        SheetLayouts.SHEET_BT -> state.btDevices.size
        else -> 0
    }

    // ==================================================================
    // 基础绘制原语（全部零分配）
    // ==================================================================

    private fun tfOf(weight: Int) = when {
        weight >= 800 -> m3.tfDisplay
        weight >= 700 -> m3.tfBold
        weight >= 600 -> m3.tfSemiBold
        weight >= 500 -> m3.tfMedium
        else -> m3.tfRegular
    }

    private fun style(size: Float, color: Int, weight: Int, tabular: Boolean, align: Paint.Align) {
        tp.textSize = size
        tp.typeface = tfOf(weight)
        tp.textAlign = align
        tp.letterSpacing = 0f
        tp.fontFeatureSettings = if (tabular) TABULAR else null
        tp.color = color
        tp.alpha = m3.alphaOf(color)
    }

    private fun rrect(c: Canvas, l: Float, y0: Float, r: Float, y1: Float, rad: Float, color: Int) {
        if (r <= l || y1 <= y0) return
        fill.shader = null
        fill.color = color
        fill.alpha = m3.alphaOf(color)
        c.drawRoundRect(l, y0, r, y1, rad, rad, fill)
    }

    private fun rrectStroke(
        c: Canvas, l: Float, y0: Float, r: Float, y1: Float, rad: Float, color: Int, width: Float,
    ) {
        if (r <= l || y1 <= y0) return
        stroke.shader = null
        stroke.color = color
        stroke.alpha = m3.alphaOf(color)
        stroke.strokeWidth = width
        val i = width * 0.5f
        c.drawRoundRect(l + i, y0 + i, r - i, y1 - i, rad, rad, stroke)
    }

    private fun pill(c: Canvas, l: Float, y0: Float, r: Float, y1: Float, bg: Int) {
        rrect(c, l, y0, r, y1, (y1 - y0) * 0.5f, bg)
    }

    private fun text(
        c: Canvas, s: String, x: Float, base: Float, size: Float, color: Int,
        weight: Int, tabular: Boolean = false,
    ) {
        if (s.isEmpty()) return
        style(size, color, weight, tabular, Paint.Align.LEFT)
        c.drawText(s, x, base, tp)
    }

    private fun textRight(
        c: Canvas, s: String, xRight: Float, base: Float, size: Float, color: Int,
        weight: Int, tabular: Boolean = false,
    ) {
        if (s.isEmpty()) return
        style(size, color, weight, tabular, Paint.Align.RIGHT)
        c.drawText(s, xRight, base, tp)
    }

    private fun textCenter(
        c: Canvas, s: String, cx: Float, base: Float, size: Float, color: Int,
        weight: Int, tabular: Boolean = false,
    ) {
        if (s.isEmpty()) return
        style(size, color, weight, tabular, Paint.Align.CENTER)
        c.drawText(s, cx, base, tp)
    }

    /** 左对齐文本段，返回下一个绘制起点（同一基线上的多字号混排）。 */
    private fun textRun(
        c: Canvas, s: String, x: Float, base: Float, size: Float, color: Int,
        weight: Int, tabular: Boolean = false,
    ): Float {
        if (s.isEmpty()) return x
        style(size, color, weight, tabular, Paint.Align.LEFT)
        c.drawText(s, x, base, tp)
        return x + tp.measureText(s)
    }

    /**
     * 左对齐 + 单行省略：只有真的放不下才走 [M3Theme.ellipsize]（因此稳态零分配），
     * 保证 22f 的应用名 / SSID / 设备名永远不越过右侧按钮。
     */
    private fun textFit(
        c: Canvas, s: String, x: Float, base: Float, size: Float, color: Int,
        weight: Int, maxW: Float,
    ) {
        if (s.isEmpty() || maxW <= 0f) return
        val str = if (w(s, size, weight) <= maxW) s else m3.ellipsize(s, maxW, size, tfOf(weight))
        text(c, str, x, base, size, color, weight)
    }

    private fun runSb(
        c: Canvas, s: StringBuilder, x: Float, base: Float, size: Float, color: Int,
        weight: Int, tabular: Boolean = false,
    ): Float {
        if (s.isEmpty()) return x
        style(size, color, weight, tabular, Paint.Align.LEFT)
        c.drawText(s, 0, s.length, x, base, tp)
        return x + tp.measureText(s, 0, s.length)
    }

    private fun sbRight(
        c: Canvas, s: StringBuilder, xRight: Float, base: Float, size: Float, color: Int,
        weight: Int, tabular: Boolean = false,
    ) {
        if (s.isEmpty()) return
        style(size, color, weight, tabular, Paint.Align.RIGHT)
        c.drawText(s, 0, s.length, xRight, base, tp)
    }

    private fun sbCenter(
        c: Canvas, s: StringBuilder, cx: Float, base: Float, size: Float, color: Int,
        weight: Int, tabular: Boolean = false,
    ) {
        if (s.isEmpty()) return
        style(size, color, weight, tabular, Paint.Align.CENTER)
        c.drawText(s, 0, s.length, cx, base, tp)
    }

    /** 应用首字图标：直接画 CharSequence 的第 1 个码元，不产生子串。 */
    private fun firstChar(c: Canvas, s: String, cx: Float, base: Float, size: Float, color: Int) {
        if (s.isEmpty()) return
        style(size, color, 800, false, Paint.Align.CENTER)
        c.drawText(s, 0, 1, cx, base, tp)
    }

    /** 等宽右对齐小字（HTML `font-mono` 语义：采集源 / 阈值刻度）。 */
    private fun textMonoRight(c: Canvas, s: String, xRight: Float, base: Float, size: Float, color: Int) {
        if (s.isEmpty()) return
        style(size, color, 600, true, Paint.Align.RIGHT)
        tp.typeface = m3.tfMono
        c.drawText(s, xRight, base, tp)
    }

    /** 同上，文字来自复用缓冲（阈值 `60°` 这类每帧变化的刻度）。 */
    private fun sbMonoRight(c: Canvas, s: StringBuilder, xRight: Float, base: Float, size: Float, color: Int) {
        if (s.isEmpty()) return
        style(size, color, 600, true, Paint.Align.RIGHT)
        tp.typeface = m3.tfMono
        c.drawText(s, 0, s.length, xRight, base, tp)
    }

    /** 温控托盘底色（HTML `--tone-pwr-bg`：浅色 #FFE3BD / 深色琥珀 16%）。 */
    private fun thermalToneBg(): Int =
        if (m3.isDark) m3.withAlpha(0xFFFFB960.toInt(), 0x29) else 0xFFFFE3BD.toInt()

    /** 温控托盘图标色（HTML `--tone-pwr-fg`：浅色 #965900 / 深色 #FFC374）。 */
    private fun thermalToneFg(): Int =
        if (m3.isDark) 0xFFFFC374.toInt() else 0xFF965900.toInt()

    private fun w(s: String, size: Float, weight: Int, tabular: Boolean = false): Float {
        mp.textSize = size
        mp.typeface = tfOf(weight)
        mp.fontFeatureSettings = if (tabular) TABULAR else null
        return mp.measureText(s)
    }

    private fun wSb(s: StringBuilder, size: Float, weight: Int, tabular: Boolean = false): Float {
        mp.textSize = size
        mp.typeface = tfOf(weight)
        mp.fontFeatureSettings = if (tabular) TABULAR else null
        return mp.measureText(s, 0, s.length)
    }

    /** 定点数字写入（规则与 [PerfSnapshot] 的格式化一致，但不产生 String）。 */
    private fun sbNum(s: StringBuilder, v: Float, decimals: Int) {
        if (v.isNaN() || v.isInfinite()) {
            s.append('—')
            return
        }
        val p = POW10[decimals.coerceIn(0, 4)]
        val scaled = (abs(v) * p).roundToLong()
        if (v < 0f && scaled != 0L) s.append('-')
        s.append(scaled / p)
        if (decimals > 0) {
            s.append('.')
            val fp = scaled % p
            var d = p / 10
            while (d > 0) {
                s.append(((fp / d) % 10).toInt())
                d /= 10
            }
        }
    }

    // ==================================================================
    // 通用顶栏 / 按钮 / 胶囊
    // ==================================================================

    /**
     * 统一顶栏（7 个弹层完全一致）：`52×52` 圆角 16 图标托盘 + `28f` Display 主标题 +
     * 正下方 `20f` 副标题；副标题严格在标题下方，并由 [SheetLayouts.CONTENT_TOP] 保证
     * 与第一块内容 ≥ 24px 净空 —— 从结构上根除「副标题飘到右上角 / 与内容叠字」。
     *
     * @param tertiary 托盘改用 `tertiaryContainer`（内存 / 校准这类工具型弹层）
     * @param titleSize 主标题字号（MEM 设计稿为 26f，其余弹层保持 28f）
     * @param iconSize 托盘图标尺寸（MEM 设计稿为 24f）
     */
    private fun drawHeader(
        c: Canvas, icon: Int, title: String, subtitle: String,
        tertiary: Boolean = false, titleSize: Float = 28f, iconSize: Float = 26f,
    ) {
        val tray = layout.headerIcon
        rrect(
            c, tray.left, tray.top, tray.right, tray.bottom, 16f,
            if (tertiary) tk.tertiaryContainer else tk.primaryContainer,
        )
        Icons.draw(
            c, icon, tray.centerX(), tray.centerY(), iconSize,
            if (tertiary) tk.onTertiaryContainer else tk.onPrimaryContainer,
        )
        val tx = tray.right + 16f
        val maxRight = layout.closeBtn.left - 18f
        textFit(c, title, tx, layout.headerTitleBaseline, titleSize, tk.onSurface, 800, maxRight - tx)
        textFit(c, subtitle, tx, layout.headerSubBaseline, 20f, tk.onSurfaceVariant, 500, maxRight - tx)
    }

    private fun drawClose(c: Canvas, ui: PanelUiState) {
        val b = layout.closeBtn
        if (b.width() <= 0f) return
        val k = pressK(ui, SheetLayouts.HIT_CLOSE)
        val cx = b.centerX()
        val cy = b.centerY()
        fill.shader = null
        fill.color = tk.surfaceContainer
        fill.alpha = m3.alphaOf(tk.surfaceContainer)
        c.drawCircle(cx, cy, b.width() * 0.5f * k, fill)
        stroke.shader = null
        stroke.color = tk.hairline
        stroke.alpha = m3.alphaOf(tk.hairline)
        stroke.strokeWidth = 1f
        c.drawCircle(cx, cy, b.width() * 0.5f * k - 0.6f, stroke)
        Icons.draw(c, Icons.CLOSE, cx, cy, 24f * k, tk.onSurfaceVariant)
    }

    /**
     * 同 [drawHeader]，但副标题来自复用缓冲（Wi-Fi / 蓝牙的动态状态行），逐帧零分配。
     * 副标题按可用宽度硬裁切，永不压到右上角的总开关胶囊。
     */
    private fun drawHeaderSb(
        c: Canvas, icon: Int, title: String, subtitle: StringBuilder,
        tertiary: Boolean = false, titleSize: Float = 28f, iconSize: Float = 26f,
    ) {
        val tray = layout.headerIcon
        rrect(
            c, tray.left, tray.top, tray.right, tray.bottom, 16f,
            if (tertiary) tk.tertiaryContainer else tk.primaryContainer,
        )
        Icons.draw(
            c, icon, tray.centerX(), tray.centerY(), iconSize,
            if (tertiary) tk.onTertiaryContainer else tk.onPrimaryContainer,
        )
        val tx = tray.right + 16f
        val maxRight = layout.masterWrap.left - 18f
        textFit(c, title, tx, layout.headerTitleBaseline, titleSize, tk.onSurface, 800, maxRight - tx)
        val sv = c.save()
        c.clipRect(tx, layout.headerSubBaseline - 24f, maxRight, layout.headerSubBaseline + 10f)
        runSb(c, subtitle, tx, layout.headerSubBaseline, 21f, tk.onSurfaceVariant, 500)
        c.restoreToCount(sv)
    }

    private fun pressK(ui: PanelUiState, kind: Int, index: Int = -1): Float {
        if (ui.pressedHitKind != kind) return 1f
        if (index >= 0 && ui.pressedHitIndex != index) return 1f
        return 0.955f
    }

    /** 胶囊操作按钮（文字版）：可选前置图标 + 居中文字，按压时围绕中心收缩。 */
    private fun pillButton(
        c: Canvas, b: BRect, bg: Int, fg: Int, label: String, size: Float, weight: Int,
        icon: Int = -1, iconSize: Float = 20f, press: Float = 1f,
    ) {
        if (b.width() <= 0f || b.height() <= 0f) return
        val save = c.save()
        if (press < 0.999f) c.scale(press, press, b.centerX(), b.centerY())
        pill(c, b.left, b.top, b.right, b.bottom, bg)
        val cy = b.centerY()
        val base = cy + size * 0.36f
        if (icon < 0) {
            textCenter(c, label, b.centerX(), base, size, fg, weight)
        } else {
            val tw = w(label, size, weight)
            val gw = iconSize + 8f + tw
            val x0 = b.centerX() - gw * 0.5f
            Icons.draw(c, icon, x0 + iconSize * 0.5f, cy, iconSize, fg)
            text(c, label, x0 + iconSize + 8f, base, size, fg, weight)
        }
        c.restoreToCount(save)
    }

    /** 同上，文字来自复用缓冲（带动态计数的长按钮）。 */
    private fun pillButtonSb(
        c: Canvas, b: BRect, bg: Int, fg: Int, label: StringBuilder, size: Float, weight: Int,
        icon: Int = -1, iconSize: Float = 20f, press: Float = 1f,
    ) {
        if (b.width() <= 0f || b.height() <= 0f) return
        val save = c.save()
        if (press < 0.999f) c.scale(press, press, b.centerX(), b.centerY())
        pill(c, b.left, b.top, b.right, b.bottom, bg)
        val cy = b.centerY()
        val base = cy + size * 0.36f
        if (icon < 0) {
            sbCenter(c, label, b.centerX(), base, size, fg, weight)
        } else {
            val tw = wSb(label, size, weight)
            val gw = iconSize + 8f + tw
            val x0 = b.centerX() - gw * 0.5f
            Icons.draw(c, icon, x0 + iconSize * 0.5f, cy, iconSize, fg)
            runSb(c, label, x0 + iconSize + 8f, base, size, fg, weight)
        }
        c.restoreToCount(save)
    }

    /** 左起放置一枚文字胶囊，返回胶囊宽度。 */
    private fun pillAt(
        c: Canvas, x: Float, cy: Float, label: String, size: Float, bg: Int, fg: Int,
        padH: Float = 12f, h: Float = 32f,
    ): Float {
        val wd = w(label, size, 700) + padH * 2f
        pill(c, x, cy - h * 0.5f, x + wd, cy + h * 0.5f, bg)
        textCenter(c, label, x + wd * 0.5f, cy + size * 0.36f, size, fg, 700)
        return wd
    }

    private fun pillAtSb(
        c: Canvas, x: Float, cy: Float, label: StringBuilder, size: Float, bg: Int, fg: Int,
        padH: Float = 12f, h: Float = 32f,
    ): Float {
        val wd = wSb(label, size, 700) + padH * 2f
        pill(c, x, cy - h * 0.5f, x + wd, cy + h * 0.5f, bg)
        sbCenter(c, label, x + wd * 0.5f, cy + size * 0.36f, size, fg, 700)
        return wd
    }

    /** 右起放置一枚文字胶囊，返回胶囊左边界。 */
    private fun pillRight(
        c: Canvas, xRight: Float, cy: Float, label: String, size: Float, bg: Int, fg: Int,
        padH: Float = 12f, h: Float = 32f,
    ): Float {
        val wd = w(label, size, 700) + padH * 2f
        pill(c, xRight - wd, cy - h * 0.5f, xRight, cy + h * 0.5f, bg)
        textCenter(c, label, xRight - wd * 0.5f, cy + size * 0.36f, size, fg, 700)
        return xRight - wd
    }

    private fun pillRightSb(
        c: Canvas, xRight: Float, cy: Float, label: StringBuilder, size: Float, bg: Int, fg: Int,
        padH: Float = 12f, h: Float = 32f,
    ): Float {
        val wd = wSb(label, size, 700) + padH * 2f
        pill(c, xRight - wd, cy - h * 0.5f, xRight, cy + h * 0.5f, bg)
        sbCenter(c, label, xRight - wd * 0.5f, cy + size * 0.36f, size, fg, 700)
        return xRight - wd
    }

    /** 列表空态 / 加载态提示（居中于给定裁切区）。 */
    private fun hintCenter(c: Canvas, clip: BRect, s: String) {
        textCenter(c, s, clip.centerX(), clip.centerY() + 7f, 20f, tk.onSurfaceVariant, 500)
    }

    /** 居中空态卡片（开关关闭 / 无数据）。 */
    private fun emptyCard(c: Canvas, y0: Float, y1: Float, title: String, hint: String) {
        val l = layout.listClip.left
        val r = layout.listClip.right
        m3.drawTonalCard(c, l, y0, r, y1, 26f, cardBg(), tk.hairline)
        val cy = (y0 + y1) * 0.5f
        textCenter(c, title, (l + r) * 0.5f, cy - 2f, 24f, tk.onSurface, 700)
        textCenter(c, hint, (l + r) * 0.5f, cy + 30f, 20f, tk.onSurfaceVariant, 500)
    }

    /** 弹窗底（`surface`）之上的卡片底色：始终取最亮一级 `surfaceContainerLowest`。 */
    private fun cardBg(): Int = tk.surfaceContainerLowest

    /** 更柔和的次级容器（页脚摘要 / 开关壳 / 图标底盘）。 */
    private fun softBg(): Int = tk.surfaceContainerLow

    /** 行按压态：命中行 kind 且下标一致。 */
    private fun rowPressed(idx: Int): Boolean =
        pressKind == SheetLayouts.HIT_ROW && pressIndex == idx

    /**
     * 连续位置解析：`anim >= 0f` 用平滑位置；`< 0f`（未初始化哨兵）退回离散值下标。
     */
    private fun segPos(anim: Float, values: IntArray, value: Int): Float {
        val last = values.size - 1
        if (anim >= 0f) return anim.coerceIn(0f, last.toFloat())
        for (i in values.indices) if (values[i] == value) return i.toFloat()
        return 0f
    }

    /**
     * 弹层内分段按钮（Connected Button Group）的**滑动指示器**：底托逐格铺好，再按 [position]
     * 在相邻两格之间插值出一颗 `primary` 全胶囊，文字按接近度平滑换色。
     *
     * @param fullPill true 时底托是 4 颗独立圆角全胶囊（风扇 / 帧率这类并列药丸），
     *                 false 时是「外圆内方」的联动按钮组
     */
    private fun drawSegSlider(
        c: Canvas,
        ui: PanelUiState,
        rects: Array<BRect>,
        labels: Array<String>,
        hitKind: Int,
        position: Float,
        size: Float,
        offColor: Int,
        fullPill: Boolean = false,
    ) {
        val last = rects.size - 1
        if (last < 0) return
        val pos = position.coerceIn(0f, last.toFloat())

        // 1 · 未选中底托
        var i = 0
        while (i <= last) {
            val b = rects[i]
            val blend = (1f - abs(i - pos)).coerceIn(0f, 1f)
            if (fullPill) {
                if (blend < 0.98f) {
                    pill(c, b.left, b.top, b.right, b.bottom, cardBg())
                    rrectStroke(c, b.left, b.top, b.right, b.bottom, b.height() * 0.5f, tk.hairline, 1f)
                }
            } else {
                m3.drawConnectedSegment(c, b.left, b.top, b.right, b.bottom, i == 0, i == last, false, 1f, blend)
            }
            i++
        }

        // 2 · 滑动的 primary 全胶囊
        val i0 = floor(pos).toInt().coerceIn(0, last)
        val i1 = (i0 + 1).coerceIn(0, last)
        val frac = (pos - i0).coerceIn(0f, 1f)
        val a = rects[i0]
        val b = rects[i1]
        val pl = MotionMath.lerp(a.left, b.left, frac)
        val pt = MotionMath.lerp(a.top, b.top, frac)
        val pr = MotionMath.lerp(a.right, b.right, frac)
        val pb = MotionMath.lerp(a.bottom, b.bottom, frac)
        val pressedIdx = if (ui.pressedHitKind == hitKind) ui.pressedHitIndex else -1
        val press = if (pressedIdx == i0 || pressedIdx == i1) ui.pressAnim.coerceIn(0f, 1f) else 0f
        val pillScale = MotionMath.pressScale(press, 0.95f)
        val ps = c.save()
        if (pillScale < 0.999f) c.scale(pillScale, pillScale, (pl + pr) * 0.5f, (pt + pb) * 0.5f)
        m3.drawPill(c, pl, pt, pr, pb, tk.primary)
        c.restoreToCount(ps)

        // 3 · 文字：接近度平滑换色 + 轻按压
        i = 0
        while (i <= last) {
            val r = rects[i]
            val wFade = (1f - abs(i - pos)).coerceIn(0f, 1f)
            val itemPress = if (ui.pressedHitKind == hitKind && ui.pressedHitIndex == i) {
                ui.pressAnim.coerceIn(0f, 1f)
            } else {
                0f
            }
            val ts = MotionMath.pressScale(itemPress, 0.95f)
            val sv = c.save()
            if (ts < 0.999f) c.scale(ts, ts, r.centerX(), r.centerY())
            textCenter(
                c, labels[i], r.centerX(), r.centerY() + 7.2f, size,
                m3.lerpColor(offColor, tk.onPrimary, wFade), 700,
            )
            c.restoreToCount(sv)
            i++
        }
    }

    // ==================================================================
    // 1 · 内存与运行中应用（1040×744）
    // ==================================================================

    private fun drawMem(c: Canvas, ui: PanelUiState, perf: PerfSnapshot) {
        drawHeader(
            c, Icons.RAM, "内存与运行中应用",
            "点卡片选择本次清理 · 点锁图标设为免清理白名单",
            tertiary = false, titleSize = 26f, iconSize = 24f,
        )
        drawClose(c, ui)

        val apps = ui.memApps
        val n = apps.size
        var fgCount = 0
        var bgCount = 0
        var lockCount = 0
        var selCount = 0
        var selMb = 0f
        var fgMb = 0f
        var bgMb = 0f
        var i = 0
        while (i < n) {
            val a = apps[i]
            val wl = ui.memWhitelistPkgs.contains(a.packageName)
            if (wl) lockCount++
            if (a.isForeground || a.isSelfOrSystemCore) {
                fgCount++
                fgMb += a.pssMb
            } else {
                bgCount++
                bgMb += a.pssMb
                if (!wl && ui.memSelectedPkgs.contains(a.packageName)) {
                    selCount++
                    selMb += a.pssMb
                }
            }
            i++
        }
        // 前台卡片行数 / 后台行数 → 列表裁切区与滚动上限（绘制前同步，命中复用同一几何）
        layout.syncMemRows(fgCount, bgCount)

        val l = layout.memSummary.left
        val r = layout.memSummary.right
        val hasMem = perf.memTotalGb > 0f
        // 系统占用由「已用 − 前台 − 后台」反推；读不到总量时整组图例显示「—」
        val sysMb = if (hasMem) (perf.memUsedGb * 1024f - fgMb - bgMb).coerceAtLeast(0f) else 0f

        drawMemSummary(c, perf, fgMb, bgMb, sysMb, hasMem)

        /* ---------------- 前台运行中（受保护卡片，不参与清理） ---------------- */
        val fgBase = layout.memFgHeadBaseline
        text(c, "前台运行中", l, fgBase, 22f, tk.onSurface, 800)
        sb.setLength(0)
        sb.append(fgCount).append(" 个")
        pillAtSb(
            c, l + w("前台运行中", 22f, 800) + 10f, fgBase - 8f, sb, 20f,
            tk.secondaryContainer, tk.onSecondaryContainer, padH = 11f, h = 30f,
        )
        textRight(c, "双屏活跃窗口 · 自动保护不参与清理", r, fgBase, 20f, tk.onSurfaceVariant, 500)

        var fo = 0
        i = 0
        while (i < n) {
            val a = apps[i]
            if (a.isForeground || a.isSelfOrSystemCore) {
                if (layout.memFgCard(fo, aux)) drawMemFgCard(c, a, fo, aux)
                fo++
            }
            i++
        }

        /* ---------------- 后台应用（2 列网格，可滚动） ---------------- */
        val bgBase = layout.memBgHeadBaseline
        text(c, "后台应用", l, bgBase, 22f, tk.onSurface, 800)
        sb.setLength(0)
        sb.append(bgCount).append(" 个")
        pillAtSb(
            c, l + w("后台应用", 22f, 800) + 10f, bgBase - 8f, sb, 20f,
            tk.surfaceContainerHigh, tk.onSurfaceVariant, padH = 11f, h = 30f,
        )
        pillButton(
            c, layout.memSelectAll, tk.surfaceContainerHigh, tk.onSurface,
            "全选未锁", 20f, 700, press = pressK(ui, SheetLayouts.HIT_SELECT_ALL),
        )
        pillButton(
            c, layout.memSelectNone, tk.surfaceContainerHigh, tk.onSurface,
            "取消全选", 20f, 700, press = pressK(ui, SheetLayouts.HIT_SELECT_NONE),
        )

        val clip = layout.listClip
        val save = c.save()
        c.clipRect(clip.left, clip.top, clip.right, clip.bottom)
        if (n == 0) {
            hintCenter(c, clip, if (ui.memLoading) "正在扫描运行中的应用..." else "当前没有可展示的用户应用进程")
        } else if (bgCount == 0) {
            emptyCard(c, clip.top, clip.top + 132f, "所有可清理后台已释放", "当前仅保留前台应用与受保护进程")
        } else {
            var bo = 0
            i = 0
            while (i < n) {
                val a = apps[i]
                if (!a.isForeground && !a.isSelfOrSystemCore) {
                    // 行 → ui.memApps 下标映射（离屏行也要回填，命中才不会错位）
                    layout.setMemBgIndex(bo, i)
                    if (layout.memBgCard(bo, ui.sheetScrollY, geo) &&
                        geo.bottom >= clip.top && geo.top <= clip.bottom
                    ) {
                        drawMemRow(c, ui, a, i, bo, geo, ui.sheetScrollY)
                    }
                    bo++
                }
                i++
            }
        }
        c.restoreToCount(save)

        drawMemFooter(c, ui, selCount, selMb, lockCount)
    }

    /**
     * 摘要卡：左「已用 5.8 GB / 12 GB · 可用 6.2 GB」+ 右三色图例 + 14px 高分段比例条。
     * 三组用量按 `ui.memApps` 分组求和（前台 / 后台），系统 = 已用 − 前台 − 后台。
     */
    private fun drawMemSummary(
        c: Canvas, perf: PerfSnapshot,
        fgMb: Float, bgMb: Float, sysMb: Float, hasMem: Boolean,
    ) {
        val sm = layout.memSummary
        m3.drawTonalCard(c, sm.left, sm.top, sm.right, sm.bottom, 22f, cardBg(), tk.hairline)

        val base = sm.top + SheetLayouts.MEM_SUM_BL
        var x = sm.left + SheetLayouts.MEM_SUM_PAD_X
        x = textRun(c, "已用", x, base, 20f, tk.onSurfaceVariant, 600) + 10f
        sb.setLength(0)
        sb.append(perf.memUsedText)
        x = runSb(c, sb, x, base, 26f, tk.onSurface, 800, tabular = true) + 10f
        x = textRun(c, "/ ", x, base, 20f, tk.onSurfaceVariant, 600)
        x = textRun(c, perf.memTotalText, x, base, 20f, tk.onSurfaceVariant, 600)
        x = textRun(c, " · 可用 ", x, base, 20f, tk.onSurfaceVariant, 600)
        textRun(c, perf.memAvailText, x, base, 20f, tk.onSurface, 700, tabular = true)

        // 图例右对齐逐项向左铺：● 前台 2.36 GB   ● 后台 2.28 GB   ● 系统 1.16 GB
        var rx = sm.right - SheetLayouts.MEM_SUM_PAD_X
        var g = 2
        while (g >= 0) {
            sb3.setLength(0)
            if (hasMem) {
                memGb(sb3, when (g) {
                    0 -> fgMb / 1024f
                    1 -> bgMb / 1024f
                    else -> sysMb / 1024f
                })
            } else {
                sb3.append('—')
            }
            val vw = wSb(sb3, 20f, 700, true)
            sbRight(c, sb3, rx, base, 20f, tk.onSurface, 700, tabular = true)
            var lx = rx - vw - 6f
            val lw = w(MEM_LEGEND[g], 20f, 600)
            textRight(c, MEM_LEGEND[g], lx, base, 20f, tk.onSurfaceVariant, 600)
            lx -= lw + 7f
            val dot = memLegendColor(g)
            fill.shader = null
            fill.color = dot
            fill.alpha = m3.alphaOf(dot)
            c.drawCircle(lx - 5f, base - 6f, 5f, fill)
            rx = lx - 10f - MEM_LEGEND_GAP
            g--
        }

        drawMemSegBar(c, fgMb, bgMb, sysMb, perf.memTotalGb * 1024f, hasMem)
    }

    /** 14px 全圆角三段比例条：前台 primary / 后台 #D98218 / 系统 outline 55%，段间 4px。 */
    private fun drawMemSegBar(
        c: Canvas, fgMb: Float, bgMb: Float, sysMb: Float, totalMb: Float, hasMem: Boolean,
    ) {
        val bar = layout.memSegBar
        pill(c, bar.left, bar.top, bar.right, bar.bottom, tk.surfaceContainerLow)
        if (!hasMem) return
        val used = fgMb + bgMb + sysMb
        val total = maxOf(totalMb, used)
        if (total <= 0f) return
        val usable = bar.width() - 8f
        if (usable <= 0f) return
        var x = bar.left
        var g = 0
        while (g < 3) {
            val v = when (g) {
                0 -> fgMb
                1 -> bgMb
                else -> sysMb
            }
            val sw = usable * (v / total)
            if (sw >= 2f) {
                rrect(
                    c, x, bar.top, x + sw, bar.bottom, 6f,
                    when (g) {
                        0 -> tk.primary
                        1 -> MEM_BG_ORANGE
                        else -> m3.withAlpha(tk.outline, 0x8C)
                    },
                )
            }
            x += sw + 4f
            g++
        }
    }

    /** 前台运行卡片：40 图标 + 应用名 / 活跃运行中 · 免清理 + MB 数字 + 屏幕胶囊（70 高）。 */
    private fun drawMemFgCard(c: Canvas, app: RunningAppMem, ordinal: Int, b: BRect) {
        m3.drawTonalCard(c, b.left, b.top, b.right, b.bottom, 22f, softBg(), tk.outlineVariant)
        val cy = b.centerY()
        val tileL = b.left + 14f
        rrect(c, tileL, cy - 20f, tileL + 40f, cy + 20f, 14f, memTileBg(ordinal))
        firstChar(c, app.label, tileL + 20f, cy + 8f, 22f, memTileFg(ordinal))

        val systemResident = app.isSelfOrSystemCore && !app.isForeground
        val tag = when {
            systemResident -> "系统常驻"
            app.displayId == 0 -> "上屏前台"
            else -> "下屏前台"
        }
        val tagW = w(tag, 20f, 700) + 22f
        val tagR = b.right - 14f
        val tagL = tagR - tagW
        pill(
            c, tagL, cy - 15f, tagR, cy + 15f,
            when {
                systemResident -> tk.secondaryContainer
                app.displayId == 0 -> tk.primaryContainer
                else -> tk.tertiaryContainer
            },
        )
        textCenter(
            c, tag, (tagL + tagR) * 0.5f, cy + 7f, 20f,
            when {
                systemResident -> tk.onSecondaryContainer
                app.displayId == 0 -> tk.onPrimaryContainer
                else -> tk.onTertiaryContainer
            },
            700,
        )

        sb2.setLength(0)
        memMb(sb2, app.pssMb)
        val memW = wSb(sb2, 24f, 800, true)
        sbRight(c, sb2, tagL - 12f, cy + 9f, 24f, tk.onSurface, 800, tabular = true)

        val tx = tileL + 40f + 12f
        val maxW = (tagL - 12f - memW - 12f - tx).coerceAtLeast(0f)
        val sv = c.save()
        c.clipRect(tx, b.top + 4f, tx + maxW, b.bottom - 4f)
        textFit(c, app.label, tx, b.top + 31f, 22f, tk.onSurface, 700, maxW)
        textFit(c, "活跃运行中 · 免清理", tx, b.top + 56f, 20f, tk.onSurfaceVariant, 500, maxW)
        c.restoreToCount(sv)
    }

    /**
     * 后台应用卡片：28 勾选框 + 44 图标 + 应用名 / 包名 + MB 数字 + 46 圆形锁钮（78 高）。
     * 白名单行退到 `surfaceContainerLow` 并把勾选框换成锁标；选中行叠 1.5px primary 边。
     */
    private fun drawMemRow(
        c: Canvas, ui: PanelUiState, app: RunningAppMem, appIndex: Int, ordinal: Int,
        b: BRect, scrollY: Float,
    ) {
        val whitelisted = ui.memWhitelistPkgs.contains(app.packageName)
        val checked = !whitelisted && ui.memSelectedPkgs.contains(app.packageName)
        m3.drawTonalCard(
            c, b.left, b.top, b.right, b.bottom, 22f,
            if (whitelisted) softBg() else cardBg(),
            if (whitelisted) tk.outlineVariant else tk.hairline,
        )
        if (checked) rrectStroke(c, b.left, b.top, b.right, b.bottom, 22f, tk.primary, 1.5f)
        if (pressKind == SheetLayouts.HIT_ROW && pressIndex == appIndex) {
            rrect(c, b.left, b.top, b.right, b.bottom, 22f, m3.withAlpha(tk.primary, 0x16))
        }

        val cy = b.centerY()
        layout.memCheckRect(ordinal, scrollY, aux)
        drawMemCheck(c, aux, whitelisted, checked)

        val tileL = b.left + 53f
        rrect(c, tileL, cy - 22f, tileL + 44f, cy + 22f, 14f, memTileBg(ordinal))
        firstChar(c, app.label, tileL + 22f, cy + 8f, 22f, memTileFg(ordinal))

        layout.memLockRect(ordinal, scrollY, aux)
        val lockL = aux.left
        drawLockBtn(c, aux, whitelisted, pressKind == SheetLayouts.HIT_LOCK && pressIndex == appIndex)

        sb2.setLength(0)
        memMb(sb2, app.pssMb)
        val memW = wSb(sb2, 22f, 800, true)
        sbRight(c, sb2, lockL - 8f, cy + 8f, 22f, tk.onSurface, 800, tabular = true)

        val tx = tileL + 44f + 11f
        val maxW = (lockL - 8f - memW - 10f - tx).coerceAtLeast(0f)
        val sv = c.save()
        c.clipRect(tx, b.top + 4f, tx + maxW, b.bottom - 4f)
        textFit(c, app.label, tx, cy - 5f, 22f, tk.onSurface, 700, maxW)
        if (whitelisted) {
            textFit(c, "已锁 · 一键清理跳过", tx, cy + 20f, 20f, tk.primary, 600, maxW)
        } else {
            textFit(c, app.packageName, tx, cy + 20f, 20f, tk.onSurfaceVariant, 500, maxW)
        }
        c.restoreToCount(sv)
    }

    /** 底栏：已选 / 预计释放 + 免清理胶囊 + 关闭 + 一键清理后台（52 高，0 选中时禁用）。 */
    private fun drawMemFooter(c: Canvas, ui: PanelUiState, selCount: Int, selMb: Float, lockCount: Int) {
        val l = layout.memSummary.left
        val clean = layout.memCleanNow
        val cy = clean.centerY()
        val base = cy + 8f

        // 顶部分隔线（列表与底栏之间）
        stroke.shader = null
        stroke.color = tk.hairline
        stroke.alpha = m3.alphaOf(tk.hairline)
        stroke.strokeWidth = 1f
        c.drawLine(l, clean.top - 14f, layout.memSummary.right, clean.top - 14f, stroke)

        var x = l
        sb.setLength(0)
        sb.append("已选 ").append(selCount).append(" 项 · 预计释放")
        x = runSb(c, sb, x, base, 20f, tk.onSurfaceVariant, 600) + 10f
        sb2.setLength(0)
        memGb(sb2, selMb / 1024f)
        x = runSb(c, sb2, x, base, 26f, tk.primary, 800, tabular = true) + 12f

        if (lockCount > 0) {
            sb3.setLength(0)
            sb3.append(lockCount).append(" 项免清理")
            val pw = 14f + 18f + 5f + wSb(sb3, 20f, 700) + 14f
            pill(c, x, cy - 18f, x + pw, cy + 18f, tk.surfaceContainerHigh)
            Icons.draw(c, Icons.LOCK, x + 14f + 9f, cy, 18f, tk.onSurfaceVariant)
            runSb(c, sb3, x + 14f + 18f + 5f, base, 20f, tk.onSurfaceVariant, 700)
        }

        pillButton(
            c, layout.memCloseBtn, tk.surfaceContainerHigh, tk.onSurface,
            "关闭", 22f, 700, press = pressK(ui, SheetLayouts.HIT_CLOSE),
        )

        val enabled = selCount > 0
        sb3.setLength(0)
        sb3.append("一键清理后台（").append(selCount).append("）")
        if (wSb(sb3, 22f, 700) > clean.width() - 64f) {
            sb3.setLength(0)
            sb3.append("一键清理后台")
        }
        pillButtonSb(
            c, clean,
            if (enabled) tk.primary else tk.surfaceContainerHigh,
            if (enabled) tk.onPrimary else tk.onSurfaceVariant,
            sb3, 22f, 700, Icons.SWEEP, 20f,
            press = pressK(ui, SheetLayouts.HIT_CLEAN_NOW),
        )
    }

    /** 勾选框：选中 = primary + 勾；白名单 = secondaryContainer + 锁标（禁用态）；未选 = 2px outline。 */
    private fun drawMemCheck(c: Canvas, b: BRect, locked: Boolean, checked: Boolean) {
        if (b.width() <= 0f) return
        when {
            locked -> {
                rrect(c, b.left, b.top, b.right, b.bottom, 9f, tk.secondaryContainer)
                Icons.draw(c, Icons.LOCK, b.centerX(), b.centerY(), 16f, tk.onSecondaryContainer)
            }
            checked -> {
                rrect(c, b.left, b.top, b.right, b.bottom, 9f, tk.primary)
                Icons.draw(c, Icons.CHECK, b.centerX(), b.centerY(), 18f, tk.onPrimary)
            }
            else -> rrectStroke(c, b.left, b.top, b.right, b.bottom, 9f, tk.outline, 2f)
        }
    }

    /** 46 圆形锁钮：未锁 = 浅底 + outlineVariant 细边 + 开锁；已锁 = tertiaryContainer + 实心锁。 */
    private fun drawLockBtn(c: Canvas, b: BRect, locked: Boolean, pressed: Boolean) {
        if (b.width() <= 0f) return
        val save = c.save()
        if (pressed) c.scale(0.92f, 0.92f, b.centerX(), b.centerY())
        val rad = b.height() * 0.5f
        if (locked) {
            rrect(c, b.left, b.top, b.right, b.bottom, rad, tk.tertiaryContainer)
            Icons.draw(c, Icons.LOCK, b.centerX(), b.centerY(), 18f, tk.onTertiaryContainer)
        } else {
            rrect(c, b.left, b.top, b.right, b.bottom, rad, tk.surfaceContainer)
            rrectStroke(c, b.left, b.top, b.right, b.bottom, rad, tk.outlineVariant, 1f)
            Icons.draw(c, Icons.UNLOCK, b.centerX(), b.centerY(), 18f, tk.onSurfaceVariant)
        }
        c.restoreToCount(save)
    }

    /** `"2.36 GB"`（图例 / 预计释放）；非法值写 `"—"`。 */
    private fun memGb(out: StringBuilder, gb: Float) {
        if (gb.isNaN() || gb < 0f) {
            out.append('—')
            return
        }
        sbNum(out, gb, 2)
        out.append(" GB")
    }

    /** `"640 MB"` / `"2.18 GB"`（进程卡数字）；非法值写 `"—"`。 */
    private fun memMb(out: StringBuilder, mb: Float) {
        if (mb.isNaN() || mb < 0f) {
            out.append('—')
            return
        }
        if (mb >= 1024f) {
            sbNum(out, mb / 1024f, 2)
            out.append(" GB")
        } else {
            sbNum(out, mb, 0)
            out.append(" MB")
        }
    }

    private fun memLegendColor(i: Int): Int = when (i) {
        0 -> tk.primary
        1 -> MEM_BG_ORANGE
        else -> m3.withAlpha(tk.outline, 0x8C)
    }

    private fun memTileBg(i: Int): Int = when (i % 3) {
        0 -> tk.primaryContainer
        1 -> tk.secondaryContainer
        else -> tk.tertiaryContainer
    }

    private fun memTileFg(i: Int): Int = when (i % 3) {
        0 -> tk.onPrimaryContainer
        1 -> tk.onSecondaryContainer
        else -> tk.onTertiaryContainer
    }

    // ==================================================================
    // 2 · 温度与散热（880×670）
    // ==================================================================

    private fun drawThermal(c: Canvas, ui: PanelUiState, state: SystemState, perf: PerfSnapshot) {
        // 顶栏：tone-pwr 琥珀托盘（浅色 #FFE3BD/#965900，深色琥珀 16%/#FFC374）+ 26 标题 + 20 副标题 + 52 关闭
        val tray = layout.headerIcon
        rrect(c, tray.left, tray.top, tray.right, tray.bottom, 16f, thermalToneBg())
        Icons.draw(c, Icons.THERMO, tray.centerX(), tray.centerY(), 24f, thermalToneFg())
        val htx = tray.right + 16f
        val hMax = layout.closeBtn.left - 18f - htx
        textFit(c, "温度检测与热区趋势", htx, layout.headerTitleBaseline, 26f, tk.onSurface, 800, hMax)
        textFit(
            c, "多热区实时曲线 · 受限传感器自动显示 —",
            htx, layout.headerSubBaseline, 20f, tk.onSurfaceVariant, 500, hMax,
        )
        drawClose(c, ui)

        zoneTemp[0] = perf.cpuTempC ?: Float.NaN
        zoneTemp[1] = perf.gpuTempC ?: Float.NaN
        zoneTemp[2] = perf.batteryTempC ?: Float.NaN
        zoneTemp[3] = perf.skinTempC ?: Float.NaN
        zonePeak[0] = perf.peakCpuC ?: Float.NaN
        zonePeak[1] = perf.peakGpuC ?: Float.NaN
        zonePeak[2] = perf.peakBatC ?: Float.NaN
        zonePeak[3] = perf.peakSkinC ?: Float.NaN
        var zi = 0
        while (zi < 4) {
            zoneHasTemp[zi] = !zoneTemp[zi].isNaN()
            zoneHasPeak[zi] = !zonePeak[zi].isNaN()
            zi++
        }
        // 曲线 / 图例色（HTML）：CPU primary、GPU #E07A28、电池 #4678C2、机身 #0D8A91
        zoneColor[0] = tk.primary
        zoneColor[1] = TEMP_GPU
        zoneColor[2] = TEMP_BAT
        zoneColor[3] = TEMP_SKIN

        /* ---------------- 趋势图卡（`.th-chart-card`：r24 / surfaceContainerLowest / 绘图区无底色） ---------------- */
        val ch = layout.chartRect
        m3.drawTonalCard(c, ch.left, ch.top, ch.right, ch.bottom, 24f, cardBg(), tk.hairline)

        val rowBase = ch.top + 36f
        text(c, "最近 30 秒温度曲线（°C）", ch.left + 20f, rowBase, 20f, tk.onSurface, 700)

        // 右图例：● GPU 49°C  ● CPU 46°C  ● 机身 35°C  ● 电池 32°C（项距 16、点与字 7、值与字 5）
        var legendW = 0f
        var i = 0
        while (i < 4) {
            legendW += LEG_DOT + LEG_DOT_GAP + w(THERMAL_LEG_LABELS[i], 20f, 600)
            legendW += LEG_VALUE_GAP + w(LEG_VALUE_SAMPLE, 20f, 600, true)
            if (i < 3) legendW += THERMAL_LEG_GAP
            i++
        }
        var lx = ch.right - 20f - legendW
        val labelEdge = ch.left + 20f + w("最近 30 秒温度曲线（°C）", 20f, 700) + 12f
        if (lx < labelEdge) lx = labelEdge
        i = 0
        while (i < 4) {
            val z = THERMAL_LEG_ORDER[i]
            val cc = zoneColor[z]
            fill.shader = null
            fill.color = cc
            fill.alpha = m3.alphaOf(cc)
            c.drawCircle(lx + LEG_DOT * 0.5f, rowBase - 7f, LEG_DOT * 0.5f, fill)
            lx += LEG_DOT + LEG_DOT_GAP
            lx = textRun(c, THERMAL_LEG_LABELS[i], lx, rowBase, 20f, tk.onSurface, 600)
            lx += LEG_VALUE_GAP
            sb.setLength(0)
            if (zoneHasTemp[z]) {
                sbNum(sb, zoneTemp[z], 0)
                sb.append("°C")
            } else {
                sb.append('—')
            }
            lx = runSb(c, sb, lx, rowBase, 20f, tk.onSurface, 600, tabular = true)
            if (i < 3) lx += THERMAL_LEG_GAP
            i++
        }

        // 绘图区：`viewBox 740×156` + 上下 12 内边距 + 右侧 54 留给刻度小字
        val px0 = ch.left + 20f
        val px1 = ch.right - 20f - CHART_AXIS_W
        val py0 = ch.top + 52f + CHART_PAD_Y
        val py1 = py0 + CHART_PLOT_H
        val span = TEMP_MAX - TEMP_MIN

        // 三条虚线阈值：60°（红 36%）/ 45° / 30°，标签在绘图区右侧
        var g = 0
        while (g < 3) {
            val v = THRESHOLD_LEVELS[g]
            val gy = (py1 - (v - TEMP_MIN) / span * (py1 - py0)).coerceIn(py0, py1)
            val hot = g == 0
            val col = if (hot) m3.withAlpha(TH_RED, 0x5C) else m3.withAlpha(tk.outlineVariant, 0xC0)
            stroke.shader = null
            stroke.color = col
            stroke.alpha = m3.alphaOf(col)
            stroke.strokeWidth = 1.2f
            var dx = px0
            while (dx < px1) {
                c.drawLine(dx, gy, (dx + 6.5f).coerceAtMost(px1), gy, stroke)
                dx += 14f
            }
            sb.setLength(0)
            sb.append(v.toInt()).append('°')
            sbMonoRight(c, sb, ch.right - 20f, gy + 7f, 20f, if (hot) TH_RED else tk.onSurfaceVariant)
            g++
        }

        // 4 条折线（绘制序：电池 → 机身 → CPU → GPU；CPU/GPU 3.4 宽，其余 2.8）
        var drawn = drawSeries(c, perf.batTempHistory, perf.tempHistoryCount, px0, py0, px1, py1, zoneColor[2], 2.8f)
        drawn += drawSeries(c, perf.skinTempHistory, perf.tempHistoryCount, px0, py0, px1, py1, zoneColor[3], 2.8f)
        drawn += drawSeries(c, perf.cpuTempHistory, perf.tempHistoryCount, px0, py0, px1, py1, zoneColor[0], 3.4f)
        drawn += drawSeries(c, perf.gpuTempHistory, perf.tempHistoryCount, px0, py0, px1, py1, zoneColor[1], 3.4f)
        if (drawn == 0) {
            textCenter(
                c, "受限传感器 · 等待温度响应",
                (px0 + px1) * 0.5f, (py0 + py1) * 0.5f + 7f, 20f, tk.onSurfaceVariant, 500,
            )
        }

        /* ---------------- 2×2 热区卡 ---------------- */
        zi = 0
        while (zi < 4) {
            drawZoneCard(c, ui, zi)
            zi++
        }

        /* ---------------- 底栏 `.th-fan-foot`：FAN 18 + 联动风扇 20 + 390 宽 4 段，右「完成」tonal 56 ---------------- */
        val fanY = layout.fanSegs[0].centerY()
        val fanX = layout.chartRect.left
        Icons.draw(c, Icons.FAN, fanX + 9f, fanY, 18f, tk.onSurfaceVariant)
        text(c, "联动风扇", fanX + 25f, fanY + 7f, 20f, tk.onSurfaceVariant, 600)
        drawSegSlider(
            c, ui, layout.fanSegs, SheetLayouts.FAN_LABELS, SheetLayouts.HIT_FAN_SEG,
            segPos(ui.fanModeAnim, SheetLayouts.FAN_VALUES, state.fanMode), 20f, tk.onSurfaceVariant,
            fullPill = false,
        )
        pillButton(
            c, layout.thermalDoneBtn, tk.primary, tk.onPrimary, "完成", 22f, 700,
            press = pressK(ui, SheetLayouts.HIT_CLOSE),
        )
    }

    private fun drawSeries(
        c: Canvas, src: FloatArray, count: Int,
        l: Float, y0: Float, r: Float, y1: Float, color: Int, width: Float,
    ): Int {
        val n = packSeries(src, count)
        if (n < 2) return 0
        m3.drawSmoothSparkline(
            c, l, y0, r, y1, series, n, TEMP_MIN, TEMP_MAX, color,
            0, 0, strokeWidth = width, drawEndDot = false,
        )
        return 1
    }

    /** 把带 NaN 间断的温度序列压成连续缓冲（间隙沿用上一个有效值），返回有效点数。 */
    private fun packSeries(src: FloatArray, count: Int): Int {
        val n = minOf(count, src.size)
        var last = Float.NaN
        var out = 0
        var i = 0
        while (i < n && out < series.size) {
            val v = src[i]
            if (!v.isNaN()) last = v
            if (!last.isNaN()) {
                series[out] = last
                out++
            }
            i++
        }
        return out
    }

    /**
     * 单张热区卡（`.th-zone-card`：104 高 / r22 / surfaceContainerLowest + hairline / padding 15 18）：
     * 上排 左 22 Bold 名称 + 右 20 等宽采集源；下排 左 36 Display 大字温度（无图标）+ 右 20 `峰值 … · 阈值`。
     */
    private fun drawZoneCard(c: Canvas, ui: PanelUiState, i: Int) {
        val b = layout.zoneCards[i]
        if (b.width() <= 0f) return
        m3.drawTonalCard(c, b.left, b.top, b.right, b.bottom, 22f, cardBg(), tk.hairline)
        if (pressKind == SheetLayouts.HIT_ZONE_CARD && pressIndex == i) {
            rrect(c, b.left, b.top, b.right, b.bottom, 22f, m3.withAlpha(tk.primary, 0x12))
        }

        // 上排：左名称 22 Bold，右采集源 20 等宽
        text(c, SheetLayouts.ZONE_LABELS[i], b.left + 18f, layout.zoneTitleBaselines[i], 22f, tk.onSurface, 700)
        textMonoRight(
            c, ZONE_SOURCES[i], b.right - 18f, layout.zoneSrcBaselines[i],
            20f, tk.onSurfaceVariant,
        )

        // 下排：左 36 号大字温度（HTML `.th-zc-val` 恒 onSurface）
        sb.setLength(0)
        if (zoneHasTemp[i]) {
            sbNum(sb, zoneTemp[i], 0)
            sb.append("°C")
        } else {
            sb.append('—')
        }
        runSb(c, sb, b.left + 18f, layout.zoneValBaselines[i], 36f, tk.onSurface, 800, tabular = true)

        // 右下：`峰值 48°C · 降频 75°C`（阈值文案随卡固定）
        sb2.setLength(0)
        sb2.append("峰值 ")
        if (zoneHasPeak[i]) {
            sbNum(sb2, zonePeak[i], 0)
            sb2.append("°C")
        } else {
            sb2.append('—')
        }
        sb2.append(ZONE_META_TAILS[i])
        sbRight(c, sb2, b.right - 18f, layout.zoneMetaBaselines[i], 20f, tk.onSurfaceVariant, 500, tabular = true)
    }

    // ==================================================================
    // 3 · Wi-Fi 网络面板（840×700）
    // ==================================================================

    private fun drawWifi(c: Canvas, ui: PanelUiState, state: SystemState) {
        sb.setLength(0)
        if (!state.wifiOn) {
            sb.append("已关闭 · 打开开关以扫描附近网络")
        } else if (state.wifiSsid.isEmpty()) {
            sb.append("已开启 · 未连接任何网络")
        } else {
            sb.append("已连接 ").append(state.wifiSsid)
            if (state.wifiBandText.isNotEmpty()) sb.append(" · ").append(state.wifiBandText)
        }
        drawHeaderSb(c, Icons.WIFI, "Wi-Fi", sb, titleSize = 28f, iconSize = 28f)
        drawClose(c, ui)
        drawMasterWrap(c, layout.masterWrap, state.wifiOn, ui.sheetWifiSwitchAnim)

        if (!state.wifiOn) {
            connEmpty(c, "请开启 Wi-Fi", "打开上方开关以扫描并连接附近网络")
            drawConnFooter(c, ui, wifi = true, scanning = false)
            return
        }

        /* ---------------- 当前连接 ---------------- */
        text(c, "当前连接", layout.listClip.left + 2f, layout.connCurLabelBaseline, 22f, tk.onSurface, 700)
        drawWifiConnected(c, ui, state)

        /* ---------------- 可用网络 ---------------- */
        text(c, "可用网络", layout.listClip.left + 2f, layout.connListLabelBaseline, 22f, tk.onSurface, 700)
        sb2.setLength(0)
        if (state.wifiScanning) {
            sb2.append("扫描中…")
        } else {
            sb2.append("附近 ").append(state.wifiNetworks.size).append(" 个")
        }
        sbRight(
            c, sb2, layout.listClip.right - 2f, layout.connListLabelBaseline, 20f,
            tk.onSurfaceVariant, 500, tabular = true,
        )

        val clip = layout.listClip
        val n = state.wifiNetworks.size
        val save = c.save()
        c.clipRect(clip.left, clip.top, clip.right, clip.bottom)
        if (n == 0) {
            emptyCard(
                c, clip.top, clip.bottom,
                if (state.wifiScanning) "正在扫描附近网络" else "附近没有可用网络",
                if (state.wifiScanning) "请稍候，正在读取扫描结果" else "点下方「扫描网络」重新搜索",
            )
        } else {
            drawConnGroup(c, ui, n, SheetLayouts.WIFI_ROW_H)
            var idx = 0
            while (idx < n) {
                if (layout.rowRect(idx, ui.sheetScrollY, geo) &&
                    geo.bottom > clip.top && geo.top < clip.bottom
                ) {
                    drawWifiRow(c, state.wifiNetworks[idx], idx, geo.top, idx == n - 1)
                }
                idx++
            }
        }
        c.restoreToCount(save)

        drawConnFooter(c, ui, wifi = true, scanning = state.wifiScanning)
    }

    /**
     * 总开关胶囊壳（52 高全胶囊 / `surfaceContainerLow` + hairline）：
     * 左「已开启 / 已关闭」20f 文案、右 52×32 M3 Switch，紧邻圆形关闭键。
     */
    private fun drawMasterWrap(c: Canvas, wrap: BRect, on: Boolean, anim: Float) {
        if (wrap.width() <= 0f) return
        pill(c, wrap.left, wrap.top, wrap.right, wrap.bottom, softBg())
        rrectStroke(c, wrap.left, wrap.top, wrap.right, wrap.bottom, wrap.height() * 0.5f, tk.hairline, 1f)
        text(c, if (on) "已开启" else "已关闭", wrap.left + 20f, wrap.centerY() + 8f, 22f, tk.onSurface, 700)
        val sw = layout.masterSwitch
        m3.drawM3Switch(c, sw.left, sw.top, sw.right, sw.bottom, anim)
    }

    /** 「当前连接」大卡（Wi-Fi）：primaryContainer r24 + 56 托盘 + SSID 24 + 速率 + 白色「断开」。 */
    private fun drawWifiConnected(c: Canvas, ui: PanelUiState, state: SystemState) {
        val cc = layout.connectedCard
        if (cc.width() <= 0f) return
        val connected = state.wifiSsid.isNotEmpty()
        if (!connected) {
            m3.drawTonalCard(c, cc.left, cc.top, cc.right, cc.bottom, 24f, softBg(), tk.hairline)
            rrect(c, cc.left + 18f, cc.centerY() - 28f, cc.left + 74f, cc.centerY() + 28f, 18f, cardBg())
            Icons.draw(c, Icons.WIFI, cc.left + 46f, cc.centerY(), 26f, tk.onSurfaceVariant)
            text(c, "未连接", cc.left + 88f, cc.top + 42f, 24f, tk.onSurface, 700)
            text(c, "从下方列表选择要加入的 Wi-Fi", cc.left + 88f, cc.top + 70f, 20f, tk.onSurfaceVariant, 500)
            return
        }

        rrect(c, cc.left, cc.top, cc.right, cc.bottom, 24f, tk.primaryContainer)
        val cy = cc.centerY()
        rrect(c, cc.left + 18f, cy - 28f, cc.left + 74f, cy + 28f, 18f, tk.primary)
        Icons.draw(c, Icons.WIFI, cc.left + 46f, cy, 28f, tk.onPrimary)

        val tx = cc.left + 88f
        val rightEdge = layout.disconnectBtn.left - 20f
        val nameW = w(state.wifiSsid, 24f, 700)
        val sv = c.save()
        c.clipRect(tx, cc.top, rightEdge, cc.bottom)
        if (tx + nameW <= rightEdge - 8f) {
            text(c, state.wifiSsid, tx, cc.top + 40f, 24f, tk.onPrimaryContainer, 700)
            sb2.setLength(0)
            if (state.wifiBandText.isNotEmpty()) sb2.append(state.wifiBandText) else sb2.append("已保存")
            pillAtSb(
                c, tx + nameW + 10f, cc.top + 32f, sb2, 20f,
                cardBg(), tk.onPrimaryContainer, padH = 10f, h = 28f,
            )
        } else {
            textFit(c, state.wifiSsid, tx, cc.top + 40f, 24f, tk.onPrimaryContainer, 700, rightEdge - tx)
        }
        sb2.setLength(0)
        sb2.append("已连接")
        if (state.wifiBandText.isNotEmpty()) sb2.append(" · ").append(state.wifiBandText)
        runSb(c, sb2, tx, cc.top + 68f, 20f, m3.withAlpha(tk.onPrimaryContainer, 0xC4), 500)
        c.restoreToCount(sv)

        if (state.wifiLinkSpeedMbps > 0) {
            sb2.setLength(0)
            sb2.append(state.wifiLinkSpeedMbps).append(" Mbps")
            sbRight(
                c, sb2, rightEdge, cc.top + 68f, 20f,
                m3.withAlpha(tk.onPrimaryContainer, 0xC4), 600, tabular = true,
            )
        }

        pillButton(
            c, layout.disconnectBtn, cardBg(), tk.primary, "断开", 20f, 700,
            press = pressK(ui, SheetLayouts.HIT_DISCONNECT),
        )
    }

    /** 列表分组底板（`surfaceContainerLowest` r24 + hairline，随 [PanelUiState.sheetScrollY] 上移）。 */
    private fun drawConnGroup(c: Canvas, ui: PanelUiState, n: Int, rowH: Float) {
        val clip = layout.listClip
        val top = clip.top - ui.sheetScrollY
        val bottom = top + n * rowH
        rrect(c, clip.left, top, clip.right, bottom, 24f, cardBg())
        rrectStroke(c, clip.left, top, clip.right, bottom, 24f, tk.hairline, 1f)
    }

    /** 行底 1px 分隔线（outlineVariant，左右缩进 18）。 */
    private fun drawRowSeparator(c: Canvas, y: Float, last: Boolean) {
        if (last) return
        stroke.shader = null
        stroke.color = tk.outlineVariant
        stroke.alpha = m3.alphaOf(tk.outlineVariant)
        stroke.strokeWidth = 1f
        c.drawLine(
            layout.listClip.left + 18f, y - 0.5f,
            layout.listClip.right - 18f, y - 0.5f, stroke,
        )
    }

    /** 行尾操作胶囊：未连接「连接」（primaryContainer），已连接「已连接」灰底带勾。 */
    private fun drawConnRowAction(c: Canvas, right: Float, cy: Float, connected: Boolean) {
        if (!connected) {
            pillRight(
                c, right, cy, "连接", 20f,
                tk.primaryContainer, tk.onPrimaryContainer, padH = 18f, h = 44f,
            )
            return
        }
        val fg = tk.onSurfaceVariant
        val tw = w("已连接", 20f, 700)
        val wd = 18f + 18f + 6f + tw
        val x0 = right - wd
        pill(c, x0, cy - 22f, right, cy + 22f, m3.withAlpha(tk.outline, 0x1A))
        Icons.draw(c, Icons.CHECK, x0 + 27f, cy, 18f, fg)
        text(c, "已连接", x0 + 42f, cy + 7f, 20f, fg, 700)
    }

    /** Wi-Fi 可用网络单行（72 高：46 托盘 + SSID 22 + 频段小胶囊 + 副行 20 + 右侧「连接」）。 */
    private fun drawWifiRow(c: Canvas, item: WifiNetworkItem, idx: Int, top: Float, last: Boolean) {
        val l = layout.listClip.left
        val r = layout.listClip.right
        val h = SheetLayouts.WIFI_ROW_H
        val cy = top + h * 0.5f
        if (rowPressed(idx)) rrect(c, l, top, r, top + h, 0f, m3.withAlpha(tk.primary, 0x12))
        drawRowSeparator(c, top + h, last)

        rrect(
            c, l + 18f, cy - 23f, l + 64f, cy + 23f, 14f,
            if (item.connected) m3.withAlpha(tk.primary, 0x1F) else softBg(),
        )
        Icons.draw(
            c, Icons.WIFI, l + 41f, cy, 22f,
            if (item.connected) tk.primary else tk.onSurfaceVariant,
        )

        val tx = l + 78f
        val textRight = r - 18f - 92f - 14f
        val sv = c.save()
        c.clipRect(tx, top, textRight, top + h)
        val nameW = w(item.ssid, 22f, 700)
        if (tx + nameW <= textRight - 8f) {
            text(
                c, item.ssid, tx, top + 30f, 22f,
                if (item.connected) tk.primary else tk.onSurface, 700,
            )
            if (item.bandLabel.isNotEmpty()) {
                pillAt(
                    c, tx + nameW + 8f, top + 24f, item.bandLabel, 20f,
                    m3.withAlpha(tk.secondary, 0x1F), tk.onSecondaryContainer, padH = 10f, h = 28f,
                )
            }
        } else {
            textFit(
                c, item.ssid, tx, top + 30f, 22f,
                if (item.connected) tk.primary else tk.onSurface, 700, textRight - tx,
            )
        }
        sb.setLength(0)
        when {
            item.connected -> sb.append("已连接 · 上次连接")
            item.secured -> sb.append("加密 · 需要密码")
            else -> sb.append("开放网络 · 无需密码")
        }
        runSb(c, sb, tx, top + 56f, 20f, tk.onSurfaceVariant, 500)
        c.restoreToCount(sv)

        drawConnRowAction(c, r - 18f, cy, item.connected)
    }

    // ==================================================================
    // 4 · 蓝牙设备面板（840×700）
    // ==================================================================

    private fun drawBt(c: Canvas, ui: PanelUiState, state: SystemState) {
        var connectedCount = 0
        var first: BtDeviceItem? = null
        var i = 0
        while (i < state.btDevices.size) {
            val d = state.btDevices[i]
            if (d.connected) {
                connectedCount++
                if (first == null) first = d
            }
            i++
        }

        sb.setLength(0)
        if (!state.btOn) {
            sb.append("已关闭 · 打开开关以发现附近设备")
        } else if (connectedCount > 0) {
            sb.append("已连接 ").append(connectedCount).append(" 台设备 · 附近可配对设备")
        } else {
            sb.append("已开启 · 可配对新设备")
        }
        drawHeaderSb(c, Icons.BT, "蓝牙", sb, titleSize = 28f, iconSize = 28f)
        drawClose(c, ui)
        drawMasterWrap(c, layout.masterWrap, state.btOn, ui.sheetBtSwitchAnim)

        if (!state.btOn) {
            connEmpty(c, "请开启蓝牙", "打开上方开关以发现并连接附近设备")
            drawConnFooter(c, ui, wifi = false, scanning = false)
            return
        }

        /* ---------------- 当前连接 ---------------- */
        text(c, "当前连接", layout.listClip.left + 2f, layout.connCurLabelBaseline, 22f, tk.onSurface, 700)
        drawBtConnected(c, first, connectedCount)

        /* ---------------- 附近设备 ---------------- */
        text(c, "附近设备", layout.listClip.left + 2f, layout.connListLabelBaseline, 22f, tk.onSurface, 700)
        sb2.setLength(0)
        if (state.btScanning) {
            sb2.append("扫描中…")
        } else {
            sb2.append("附近 ").append(state.btDevices.size).append(" 个")
        }
        sbRight(
            c, sb2, layout.listClip.right - 2f, layout.connListLabelBaseline, 20f,
            tk.onSurfaceVariant, 500, tabular = true,
        )

        val clip = layout.listClip
        val n = state.btDevices.size
        val save = c.save()
        c.clipRect(clip.left, clip.top, clip.right, clip.bottom)
        if (n == 0) {
            emptyCard(
                c, clip.top, clip.bottom,
                if (state.btScanning) "正在扫描附近设备" else "附近没有可配对设备",
                if (state.btScanning) "请稍候，正在读取配对列表" else "点下方「配对新设备」开始配对",
            )
        } else {
            drawConnGroup(c, ui, n, SheetLayouts.BT_ROW_H)
            var idx = 0
            while (idx < n) {
                if (layout.rowRect(idx, ui.sheetScrollY, geo) &&
                    geo.bottom > clip.top && geo.top < clip.bottom
                ) {
                    drawBtRow(c, state.btDevices[idx], idx, geo.top, idx == n - 1)
                }
                idx++
            }
        }
        c.restoreToCount(save)

        drawConnFooter(c, ui, wifi = false, scanning = state.btScanning)
    }

    /** 「当前连接」大卡（蓝牙）：primaryContainer r24 + 56 托盘 + 设备名 24 + 类型胶囊 + 已连接。 */
    private fun drawBtConnected(c: Canvas, d: BtDeviceItem?, count: Int) {
        val cc = layout.connectedCard
        if (cc.width() <= 0f) return
        if (d == null) {
            m3.drawTonalCard(c, cc.left, cc.top, cc.right, cc.bottom, 24f, softBg(), tk.hairline)
            rrect(c, cc.left + 18f, cc.centerY() - 28f, cc.left + 74f, cc.centerY() + 28f, 18f, cardBg())
            Icons.draw(c, Icons.BT, cc.left + 46f, cc.centerY(), 26f, tk.onSurfaceVariant)
            text(c, "未连接设备", cc.left + 88f, cc.top + 42f, 24f, tk.onSurface, 700)
            text(c, "从下方列表配对新设备", cc.left + 88f, cc.top + 70f, 20f, tk.onSurfaceVariant, 500)
            return
        }

        rrect(c, cc.left, cc.top, cc.right, cc.bottom, 24f, tk.primaryContainer)
        val cy = cc.centerY()
        rrect(c, cc.left + 18f, cy - 28f, cc.left + 74f, cy + 28f, 18f, tk.primary)
        Icons.draw(c, btIcon(d.typeLabel), cc.left + 46f, cy, 28f, tk.onPrimary)

        val tx = cc.left + 88f
        val rightEdge = cc.right - 18f
        val labelW = w("已连接", 20f, 700)
        val textRight = rightEdge - labelW - 26f
        val nameW = w(d.name, 24f, 700)
        val sv = c.save()
        c.clipRect(tx, cc.top, textRight, cc.bottom)
        if (tx + nameW <= textRight - 8f) {
            text(c, d.name, tx, cc.top + 40f, 24f, tk.onPrimaryContainer, 700)
            if (d.typeLabel.isNotEmpty()) {
                pillAt(
                    c, tx + nameW + 10f, cc.top + 32f, d.typeLabel, 20f,
                    cardBg(), tk.onPrimaryContainer, padH = 10f, h = 28f,
                )
            }
        } else {
            textFit(c, d.name, tx, cc.top + 40f, 24f, tk.onPrimaryContainer, 700, textRight - tx)
        }
        sb2.setLength(0)
        if (count > 1) sb2.append("已连接 ").append(count).append(" 台设备") else sb2.append("已连接")
        if (d.batteryPercent >= 0) sb2.append(" · 电量 ").append(d.batteryPercent).append('%')
        runSb(c, sb2, tx, cc.top + 68f, 20f, m3.withAlpha(tk.onPrimaryContainer, 0xC4), 500, tabular = true)
        c.restoreToCount(sv)

        val fg = m3.withAlpha(tk.onPrimaryContainer, 0xD0)
        Icons.draw(c, Icons.CHECK, rightEdge - labelW - 16f, cc.top + 61f, 16f, fg)
        textRight(c, "已连接", rightEdge, cc.top + 68f, 20f, fg, 700)
    }

    /** 蓝牙设备单行（72 高：46 托盘 + 名称 22 + 类型小胶囊 + 副行 20 + 右侧「连接 / 已连接」）。 */
    private fun drawBtRow(c: Canvas, d: BtDeviceItem, idx: Int, top: Float, last: Boolean) {
        val l = layout.listClip.left
        val r = layout.listClip.right
        val h = SheetLayouts.BT_ROW_H
        val cy = top + h * 0.5f
        if (rowPressed(idx)) rrect(c, l, top, r, top + h, 0f, m3.withAlpha(tk.primary, 0x12))
        drawRowSeparator(c, top + h, last)

        rrect(
            c, l + 18f, cy - 23f, l + 64f, cy + 23f, 14f,
            if (d.connected) m3.withAlpha(tk.primary, 0x1F) else softBg(),
        )
        Icons.draw(
            c, btIcon(d.typeLabel), l + 41f, cy, 22f,
            if (d.connected) tk.primary else tk.onSurfaceVariant,
        )

        val tx = l + 78f
        val textRight = r - 18f - 92f - 14f
        val sv = c.save()
        c.clipRect(tx, top, textRight, top + h)
        val nameW = w(d.name, 22f, 700)
        if (tx + nameW <= textRight - 8f) {
            text(c, d.name, tx, top + 30f, 22f, tk.onSurface, 700)
            if (d.typeLabel.isNotEmpty()) {
                pillAt(
                    c, tx + nameW + 8f, top + 24f, d.typeLabel, 20f,
                    m3.withAlpha(tk.secondary, 0x1F), tk.onSecondaryContainer, padH = 10f, h = 28f,
                )
            }
        } else {
            textFit(c, d.name, tx, top + 30f, 22f, tk.onSurface, 700, textRight - tx)
        }
        sb.setLength(0)
        if (d.connected) sb.append("已连接") else sb.append("已配对")
        if (d.batteryPercent >= 0) sb.append(" · 电量 ").append(d.batteryPercent).append('%') else sb.append(" · 上次连接")
        runSb(c, sb, tx, top + 56f, 20f, tk.onSurfaceVariant, 500, tabular = true)
        c.restoreToCount(sv)

        drawConnRowAction(c, r - 18f, cy, d.connected)
    }

    /**
     * 连接弹层空态卡（关闭 / 未授权 / 无网络）：从「当前连接」大卡顶边一直铺到列表底边，
     * 居中 24f 标题 + 20f 说明。
     */
    private fun connEmpty(c: Canvas, title: String, hint: String) {
        val clip = layout.listClip
        val y0 = layout.connectedCard.top
        val y1 = clip.bottom
        m3.drawTonalCard(c, clip.left, y0, clip.right, y1, 26f, cardBg(), tk.hairline)
        val cy = (y0 + y1) * 0.5f
        textCenter(c, title, clip.centerX(), cy - 2f, 24f, tk.onSurface, 700)
        textCenter(c, hint, clip.centerX(), cy + 30f, 20f, tk.onSurfaceVariant, 500)
    }

    /**
     * 连接弹层底栏：左「扫描网络 / 配对新设备」（tonal 52），右「系统设置 / 蓝牙设置」（tonal 52）
     * +「完成」（primary 52 → HIT_CLOSE）。
     */
    private fun drawConnFooter(c: Canvas, ui: PanelUiState, wifi: Boolean, scanning: Boolean) {
        pillButton(
            c, if (wifi) layout.refreshBtn else layout.pairBtn,
            tk.secondaryContainer, tk.onSecondaryContainer,
            when {
                !wifi -> "配对新设备"
                scanning -> "扫描中…"
                else -> "扫描网络"
            },
            20f, 700,
            if (wifi) Icons.REFRESH else Icons.BT, 20f,
            pressK(ui, if (wifi) SheetLayouts.HIT_REFRESH else SheetLayouts.HIT_PAIR),
        )
        pillButton(
            c, layout.sysSettingsBtn, softBg(), tk.onSurface,
            if (wifi) "系统设置" else "蓝牙设置", 20f, 700, Icons.GEAR, 20f,
            pressK(ui, SheetLayouts.HIT_SYS_SETTINGS),
        )
        pillButton(
            c, layout.connDoneBtn, tk.primary, tk.onPrimary, "完成", 20f, 700,
            press = pressK(ui, SheetLayouts.HIT_CLOSE),
        )
    }

    private fun btIcon(typeLabel: String): Int = when (typeLabel) {
        ConnectivityParsers.TYPE_GAMEPAD -> Icons.HAND
        ConnectivityParsers.TYPE_AUDIO -> Icons.HEADPHONES
        ConnectivityParsers.TYPE_KEYBOARD -> Icons.KEYBOARD
        else -> Icons.BT
    }

    // ==================================================================
    // 5 · 双屏截屏（880×482）
    // ==================================================================

    /**
     * `shot-grid` 3 张横向 `shot-opt`（每张 261×226）：卡内全部居中 —— 112×96 双屏示意
     * （上屏 108×48 / 下屏 88×40）+ 22f 粗体标题 + 20f 说明。
     *
     * 选中态严格按设计稿 `.shot-opt.is-primary`：`primaryContainer` 底 + 2px `primary` 边，
     * 标题转 `onPrimaryContainer`、说明同色 85%；未选中为 `surfaceContainerLow` 底 + hairline 边。
     * 高亮项来自 [SheetLayouts.shotSelIndex]（[SheetLayouts.HIT_SHOT_TARGET] 点击时写入）。
     */
    private fun drawShot(c: Canvas, ui: PanelUiState, state: SystemState) {
        drawHeader(
            c, Icons.SHOT, "双屏截屏",
            "通过 Shizuku screencap 抓取并保存至 Pictures/DuoGlide",
            titleSize = 26f, iconSize = 24f,
        )
        drawClose(c, ui)

        val sel = layout.shotSelIndex
        val subC = tk.onSurfaceVariant
        val subSelC = m3.withAlpha(tk.onPrimaryContainer, 0xD9)
        var i = 0
        while (i < 3) {
            val b = layout.shotTargets[i]
            val on = i == sel
            val press = pressK(ui, SheetLayouts.HIT_SHOT_TARGET, i)
            val sv = c.save()
            if (press < 0.999f) c.scale(press, press, b.centerX(), b.centerY())
            m3.drawTonalCard(
                c, b.left, b.top, b.right, b.bottom, 26f,
                if (on) tk.primaryContainer else tk.surfaceContainerLow,
                if (on) tk.primary else tk.hairline,
                highlight = !on, elevated = false,
            )
            if (on) rrectStroke(c, b.left, b.top, b.right, b.bottom, 26f, tk.primary, 2f)

            // 双屏示意：0 上屏 / 1 下屏 / 2 双屏（亮屏侧 primary 底 + onPrimary 文字，`is-lit`）
            drawShotScr(c, layout.shotScrUpper[i], "上屏", lit = i != 1)
            drawShotScr(c, layout.shotScrLower[i], "下屏", lit = i != 0)

            val cx = b.centerX()
            textCenter(
                c, SHOT_TITLES[i], cx, layout.shotTargetBaselines[i], 22f,
                if (on) tk.onPrimaryContainer else tk.onSurface, 800,
            )
            textCenter(
                c, SHOT_SUBS[i], cx, layout.shotTargetSubBaselines[i], 20f,
                if (on) subSelC else subC, 600,
            )
            c.restoreToCount(sv)
            i++
        }

        /* ---------------- `.sheet-row`：截屏后自动复制到剪贴板（双行文案 + 64×40 开关） ---------------- */
        val cc = layout.shotClipCard
        m3.drawTonalCard(c, cc.left, cc.top, cc.right, cc.bottom, 24f, cardBg(), tk.hairline)
        val tx = cc.left + 22f
        val maxW = layout.copySwitch.left - 16f - tx
        val base = layout.copyLabelBaseline
        textFit(c, "截屏后自动复制到剪贴板", tx, base, 22f, tk.onSurface, 700, maxW)
        textFit(
            c, "方便立即粘贴分享，同时保留本地 PNG 文件",
            tx, base + SheetLayouts.SHOT_CLIP_SUB_BL, 20f, tk.onSurfaceVariant, 500, maxW,
        )
        val sw = layout.copySwitch
        m3.drawM3Switch(c, sw.left, sw.top, sw.right, sw.bottom, ui.sheetShotCopyAnim)
    }

    /**
     * 双屏示意胶囊（`.shot-scr`）：亮屏侧 `primary` 底 + `onPrimary` 20f 文字；
     * 暗屏侧 `surfaceContainerLowest` 底 + 2px `outline` 边 + `onSurfaceVariant` 文字。
     */
    private fun drawShotScr(c: Canvas, b: BRect, label: String, lit: Boolean) {
        if (b.width() <= 0f || b.height() <= 0f) return
        if (lit) {
            rrect(c, b.left, b.top, b.right, b.bottom, 10f, tk.primary)
        } else {
            rrect(c, b.left, b.top, b.right, b.bottom, 10f, cardBg())
            rrectStroke(c, b.left, b.top, b.right, b.bottom, 10f, tk.outline, 2f)
        }
        textCenter(
            c, label, b.centerX(), b.centerY() + 7f, 20f,
            if (lit) tk.onPrimary else tk.onSurfaceVariant, 800,
        )
    }

    // ==================================================================
    // 6 · 录屏设置（880×648）
    // ==================================================================

    /**
     * 4 张 `sheet-row`（22 标题 / 20 副标题 + 右侧控件）：430 宽三段（双屏拼接 / 仅上屏 / 仅下屏）、
     * 300 宽两段（60 / 30 fps）、64×40 M3 Switch ×2；底栏为「取消」tonal + 「保存并开始录屏」primary。
     */
    private fun drawRecord(c: Canvas, ui: PanelUiState, state: SystemState) {
        // 设计稿 `sheet-head` 无图标托盘：标题与副标题直接左对齐内容边距
        val l = layout.recRows[0].left
        text(c, "录屏设置", l, layout.headerTitleBaseline, 26f, tk.onSurface, 800)
        text(c, "录制参数仅保存于本机", l, layout.headerSubBaseline, 20f, tk.onSurfaceVariant, 500)
        drawClose(c, ui)

        var i = 0
        while (i < 4) {
            val row = layout.recRows[i]
            m3.drawTonalCard(c, row.left, row.top, row.right, row.bottom, 26f, cardBg(), tk.hairline)
            val base = layout.recRowLabelBaselines[i]
            text(c, REC_ROW_LABELS[i], row.left + 22f, base, 22f, tk.onSurface, 700)
            text(c, REC_ROW_SUBS[i], row.left + 22f, base + 28f, 20f, tk.onSurfaceVariant, 500)
            i++
        }

        drawSegSlider(
            c, ui, layout.recTargetSegs, REC_TARGET_TEXT, SheetLayouts.HIT_REC_TARGET,
            ui.sheetRecTargetAnim.coerceIn(0f, 2f), 20f, tk.onSurfaceVariant, fullPill = false,
        )

        // 分段顺序是「60 fps → 30 fps」，而 sheetRecFpsAnim 的语义是 0=30 / 1=60，
        // 因此用 1f - anim 换算成格位，滑动方向与用户心智一致。
        val fpsPos = if (ui.sheetRecFpsAnim >= 0f) {
            1f - ui.sheetRecFpsAnim.coerceIn(0f, 1f)
        } else {
            if (state.recordFps == 60) 0f else 1f
        }
        drawSegSlider(
            c, ui, layout.recFpsSegs, SheetLayouts.REC_FPS_LABELS, SheetLayouts.HIT_REC_FPS,
            fpsPos, 20f, tk.onSurfaceVariant, fullPill = false,
        )

        val isw = layout.recInternalSwitch
        m3.drawM3Switch(c, isw.left, isw.top, isw.right, isw.bottom, ui.sheetRecInternalAnim)
        val msw = layout.recMicSwitch
        m3.drawM3Switch(c, msw.left, msw.top, msw.right, msw.bottom, ui.sheetRecMicAnim)

        pillButton(
            c, layout.recDoneBtn, tk.secondaryContainer, tk.onSecondaryContainer,
            "取消", 20f, 700, press = pressK(ui, SheetLayouts.HIT_REC_DONE),
        )
        pillButton(
            c, layout.recStartBtn, tk.primary, tk.onPrimary,
            "保存并开始录屏", 20f, 700, press = pressK(ui, SheetLayouts.HIT_REC_START),
        )
    }

    // ==================================================================
    // 7 · 双屏显示校准（880×514）
    // ==================================================================

    /**
     * `cal-grid` 2×2：每张 `.cal-card` 只有 `.cal-head`（左 22f 标签 + 右 26f `primary` 等宽数值，
     * baseline 对齐）+ `.m3-slider`（[drawCalSlider]）。**没有刻度行**（设计稿无 `.cal-*tick`）。
     * 底栏为 `sheet-actions` 的左提示 + 「完成」primary 胶囊。
     */
    private fun drawCal(c: Canvas, ui: PanelUiState, state: SystemState) {
        drawHeader(
            c, Icons.SLIDERS, "双屏显示校准", "独立调节双屏色温与全局饱和度",
            titleSize = 26f, iconSize = 24f,
        )
        drawClose(c, ui)
        pillButton(
            c, layout.calResetBtn, tk.secondaryContainer, tk.onSecondaryContainer,
            "恢复默认", 20f, 700, press = pressK(ui, SheetLayouts.HIT_CAL_RESET),
        )

        var i = 0
        while (i < 4) {
            val card = layout.calCards[i]
            m3.drawTonalCard(c, card.left, card.top, card.right, card.bottom, 26f, cardBg(), tk.hairline)
            val base = layout.calLabelBaselines[i]
            text(c, SheetLayouts.CAL_LABELS[i], card.left + SheetLayouts.CAL_CARD_PAD_X, base, 22f, tk.onSurface, 700)
            val value = when (i) {
                0 -> state.tempUpperText
                1 -> state.tempLowerText
                2 -> state.satUpperText
                else -> state.satLowerText
            }
            textRight(
                c, value, card.right - SheetLayouts.CAL_CARD_PAD_X, base, 26f, tk.primary, 800, tabular = true,
            )
            drawCalSlider(c, layout.calSliders[i], calRatio(state, i))
            i++
        }

        text(
            c, "色温配置本地保存；饱和度经系统色彩通道生效",
            layout.calCards[0].left + SheetLayouts.CAL_CARD_PAD_X,
            layout.calNoteBaseline, 20f, tk.onSurfaceVariant, 500,
        )
        pillButton(
            c, layout.calDoneBtn, tk.primary, tk.onPrimary,
            "完成", 20f, 700, press = pressK(ui, SheetLayouts.HIT_CAL_DONE),
        )
    }

    /**
     * 设计稿 `.m3-slider` 的视觉（三段）：
     * `primary` 激活段（左端 23 全圆角、右端 10）→ 5px 断隙 → `6×52` 竖条手柄（超出轨道上下各 3）→
     * `surfaceContainerHigh` 余量段（左 10 / 右 23，右端内 14px 一枚 `primary` 45% 圆点）。
     *
     * 满格（`ratio ≥ 0.94`）走 `.m3-slider.is-full`：激活段顶满整条成对称胶囊、手柄内收至右端 16px
     * 并转半透明白、余量段隐藏。handle 位置严格跟 [calRatio] 走，命中/量程语义不变。
     */
    private fun drawCalSlider(c: Canvas, t: BRect, ratio: Float) {
        if (t.width() <= 0f || t.height() <= 0f) return
        val l = t.left
        val rt = t.right
        val top = t.top
        val bot = t.bottom
        val cap = (bot - top) * 0.5f
        val span = rt - l
        val p = ratio.coerceIn(0f, 1f)
        val full = p >= 0.94f
        val thumbW = 6f
        val thumbSpan = 16f          // 6 手柄 + 左右各 5 断隙
        val gap = 5f
        // 激活段右缘：无图标版把 --slider-icon-min 收到 24（左端圆头不塌陷）
        val fillEnd = (l + 3f + p * (span - thumbSpan)).coerceIn(l + 24f, rt - thumbSpan)

        if (!full) {
            // 余量段 + 右端 14px 内的小圆点
            val inL = fillEnd + thumbSpan
            m3.drawRoundRectRadii(c, inL, top, rt, bot, 10f, cap, cap, 10f, tk.surfaceContainerHigh)
            fill.shader = null
            fill.color = tk.primary
            fill.alpha = (m3.alphaOf(tk.primary) * 0.45f).toInt().coerceIn(1, 255)
            c.drawCircle(rt - 17f, top + cap, 3f, fill)
        }

        // 激活段（满格时左右对称全胶囊）
        m3.drawRoundRectRadii(
            c, l, top, if (full) rt else fillEnd, bot,
            cap, if (full) cap else 10f, if (full) cap else 10f, cap,
            tk.primary,
        )

        // 竖条手柄（6×52，满格内收 + 半透明白）
        val hcx = if (full) rt - 16f else fillEnd + gap + thumbW * 0.5f
        val hh = cap + 3f
        val hc = if (full) m3.withAlpha(0xFFFFFFFF.toInt(), 0.85f) else tk.primary
        rrect(
            c, hcx - thumbW * 0.5f, top + cap - hh,
            hcx + thumbW * 0.5f, top + cap + hh, thumbW * 0.5f, hc,
        )
    }

    /** 校准滑杆 0..1 位置（0/1 色温 5000..8000 K，2/3 饱和度 70..130 —— 与手势层同量程）。 */
    private fun calRatio(state: SystemState, i: Int): Float = when (i) {
        0 -> (state.tempUpper - TEMP_K_MIN) / TEMP_K_SPAN.toFloat()
        1 -> (state.tempLower - TEMP_K_MIN) / TEMP_K_SPAN.toFloat()
        2 -> (state.satUpper - SAT_MIN) / SAT_SPAN.toFloat()
        else -> (state.satLower - SAT_MIN) / SAT_SPAN.toFloat()
    }.coerceIn(0f, 1f)

    private companion object {
        const val SHEET_RADIUS = 38f

        /** 温度曲线纵轴范围（HTML `renderThermalChart`：minT 20 / maxT 75）。 */
        const val TEMP_MIN = 20f
        const val TEMP_MAX = 75f

        /** 三条虚线阈值：60°（红 36%）/ 45° / 30°。 */
        val THRESHOLD_LEVELS = floatArrayOf(60f, 45f, 30f)
        val TH_RED = 0xFFD93829.toInt()

        /** 曲线 / 图例固定色（HTML）：GPU #E07A28、机身 #0D8A91、电池 #4678C2；CPU 用 primary。 */
        val TEMP_GPU = 0xFFE07A28.toInt()
        val TEMP_SKIN = 0xFF0D8A91.toInt()
        val TEMP_BAT = 0xFF4678C2.toInt()

        /** 图例行：圆点 11、点与文字 7、值与文字 5、项与项 16。 */
        const val LEG_DOT = 11f
        const val LEG_DOT_GAP = 7f
        const val LEG_VALUE_GAP = 5f
        const val THERMAL_LEG_GAP = 16f
        /** 图例数值占位宽（`88°C` 的等宽宽度，用于右对齐总宽估算，避免逐项测量抖动）。 */
        const val LEG_VALUE_SAMPLE = "88°C"

        /** 绘图区：`viewBox 740×156`，上下各 12 内边距（可绘 132），右侧 54 给刻度小字。 */
        const val CHART_PLOT_H = 132f
        const val CHART_PAD_Y = 12f
        const val CHART_AXIS_W = 54f

        /** 校准滑杆量程（色温 K / 饱和度 %）。 */
        const val TEMP_K_MIN = 5000
        const val TEMP_K_SPAN = 2500
        const val SAT_MIN = 0
        const val SAT_SPAN = 100

        const val TABULAR = "tnum"

        val POW10 = intArrayOf(1, 10, 100, 1000, 10000)

        /**
         * 温度图例（HTML `.th-legend` 顺序：GPU / CPU / 机身 / 电池）。
         * [THERMAL_LEG_ORDER] 把图例项映射到热区索引：0 CPU · 1 GPU · 2 电池 · 3 机身。
         */
        val THERMAL_LEG_LABELS = arrayOf("GPU ", "CPU ", "机身 ", "电池 ")
        val THERMAL_LEG_ORDER = intArrayOf(1, 0, 3, 2)

        /** 内存摘要图例：前台 / 后台 / 系统（与 [drawMemSegBar] 同序）。 */
        val MEM_LEGEND = arrayOf("前台", "后台", "系统")

        /** 图例项之间的 16px 间距。 */
        const val MEM_LEGEND_GAP = 16f

        /** 后台占用色（设计稿固定 `#D98218`，不随 6 套色板变化）。 */
        val MEM_BG_ORANGE = 0xFFD98218.toInt()

        /** 四张热区卡的采集源（与 [SheetLayouts.ZONE_LABELS] 同序，HTML `.th-zc-src`）。 */
        val ZONE_SOURCES = arrayOf(
            "thermal_zone · cpu",
            "kgsl-3d0/temp",
            "BatteryManager",
            "skin-therm",
        )

        /** 四张热区卡 meta 的固定阈值尾巴（HTML：CPU 降频 75 / GPU 降频 78 / 电池 预警 45 / 机身 舒适 42）。 */
        val ZONE_META_TAILS = arrayOf(
            " · 降频 75°C",
            " · 降频 78°C",
            " · 预警 45°C",
            " · 舒适 42°C",
        )

        /** 截屏目标卡标题 / 副标题（与 [SheetLayouts.SHOT_TARGET_LABELS] 同序：0 上屏 / 1 下屏 / 2 拼接）。 */
        val SHOT_TITLES = arrayOf("截取上屏", "截取下屏", "双屏拼接")
        val SHOT_SUBS = arrayOf(
            "1920 × 1080 · 游戏主屏",
            "1280 × 960 · 副屏画面",
            "上下屏同框保存",
        )

        /** 与 [SystemState.recordTarget] 的数值顺序一致（0 拼接 / 1 上屏 / 2 下屏）。 */
        val REC_TARGET_TEXT = arrayOf("双屏拼接", "仅上屏", "仅下屏")

        val REC_ROW_LABELS = arrayOf("录制画面", "视频帧率", "录制系统内录音频", "同时录制麦克风")
        val REC_ROW_SUBS = arrayOf("选择采集区域", "高帧率占用略高", "采集游戏与应用声音", "解说或语音混音")
    }
}
