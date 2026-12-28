package com.sour.duoglide.core.layout

import kotlin.math.max
import kotlin.math.min

/**
 * 通知卡正文的文本量测来源。
 *
 * 布局层只关心「第 i 条通知的正文」用于折行与卡高计算，不依赖通知数据模型
 * （`core.layout` 保持对 `core.notify` 的零依赖，单测可在纯 JVM 下运行）。
 */
interface NotifTextSource {
    fun size(): Int
    fun desc(index: Int): String
}

/**
 * 页 3 · 通知中心布局（1280×960 设计坐标，内容区 x 36..1244 / y 106..932）。
 *
 * 严格对齐 `原型/性能检测台/index.html` 的 `.notifs-layout`（第 1827–2043 行）与
 * `#view-notifs`（第 3237–3291 行）：
 *
 * ## 两列骨架（grid-template-columns: 1fr 376px; gap 20px）
 * - 左列 `.notifs-left`：x 36..848（宽 812）
 * - 右列 `.notifs-right`：x 868..1244（宽 376）
 *
 * ## 左列
 * - `.notifs-head` 高 52（y 106..158）：标题 26f `tfDisplay` 800 + gap 12 的 20f hint；
 *   右侧 `clear-btn` 高 48 / padding 0 20 / 全胶囊（`layout.clearAll`）。
 * - `.notif-list` 从 y 174 起（margin-top 16）到 932：卡片 gap 16、圆角 28、
 *   padding 22/24，卡高由正文折行数决定（1 行 = 131）。
 * - `.notif-empty` 圆角 32 撑满列表区，居中图标托 72 / 标题 26 / 说明 20；
 *   未授权态另加 56 高主色胶囊 `grant`。
 *
 * ## 右列（两张 `.side-card`，gap 16）
 * - 上卡：`通知使用权` + `grant-pill`（36 高）→ 说明（20f，逐字折行缓存）→
 *   `管理通知权限与过滤`（44 高，`sideGrantBtn`）→ 分隔后 `勿扰模式` / `媒体静音`
 *   两行，右端 64×44 的 M3 switch 触控区（`dndSwitch` / `muteSwitch`）。
 * - 下卡：`零后台采样` + `已静默` 胶囊 → 说明（20f / 1.6）→ 底部 56 高
 *   `返回性能检测台` 主色胶囊（`returnPerfBtn`）。
 *
 * ## 折行缓存
 * [build] 阶段用 [measure] 把右列两段说明与每张卡的正文预折成行数组
 * （[sideHintLines] / [side2HintLines] / [cardLines]），`onDraw` 只遍历，零分配。
 */
class NotifsLayout {

    var w = 1280f
        private set
    var h = 960f
        private set
    var mode = MODE_LIST
        private set
    var count = 0
        private set

    /** 头行 hint 文案（`N 条未读通知` / `暂无未读通知`）。 */
    var countText = TXT_NO_UNREAD
        private set

    /* ============================ 两列骨架 ============================ */

    var leftL = PAD
        private set
    var leftR = 848f
        private set
    var rightL = 868f
        private set
    var rightR = 1244f
        private set

    /** 左列列表裁切区（`.notif-list` 视口）= (36, 174)..(848, 932)。 */
    val listClip = BRect()

    /* ============================ 左列头行 ============================ */

    var titleX = PAD
        private set
    var titleBaseline = 0f
        private set
    val clearAll = BRect()

    /** 旧字段（数量胶囊）：新设计头行无胶囊，恒为零矩形。 */
    val countChip = BRect()

    /** 旧字段：头行底（新设计无分隔线）。 */
    var dividerY = 0f
        private set

    /** 旧字段：hint 基线（与标题同基线，`.options-title-row` 为 baseline 对齐）。 */
    var eyebrowBaseline = 0f
        private set

    /* ==================== 旧字段（画笔契约 / 滚动上限） ==================== */

    var bodyL = PAD
        private set
    var bodyR = 1244f
        private set
    var bodyTop = LIST_TOP
        private set
    var bodyBottom = BOTTOM
        private set
    var maxScroll = 0f
        private set

    val cards = ArrayList<BRect>(16)

    /** 每张卡的正文折行（与 [cards] 同索引；`draw` 直接遍历，零分配）。 */
    val cardLines = ArrayList<ArrayList<String>>(16)

    /** 兼容别名：新设计中与 [sideGrantBtn] 同矩形（`管理通知权限与过滤`）。 */
    val settingsBtn = BRect()

    /* ======================== 空态 / 未授权态 ======================== */

    val emptyRect = BRect()
    val emptyIcon = BRect()
    var emptyTitleBaseline = 0f
        private set
    var emptyPText = ""
        private set
    var emptyPBaseline = 0f
        private set
    val grant = BRect()

    /* ============================== 右列 ============================== */

    val sideCardTop = BRect()
    val sideCardBottom = BRect()
    var sideTitleBaseline = 0f
        private set
    val grantPill = BRect()

    /** 上卡说明首行盒顶（后续行 +[SIDE_HINT_LH]）。 */
    var sideHintTop = 0f
        private set
    val sideHintLines = ArrayList<String>(4)

    /** `管理通知权限与过滤` 胶囊（高 44）。 */
    val sideGrantBtn = BRect()

    /** 勿扰行盒顶（含 1px 分隔线）。 */
    var dndRowTop = 0f
        private set
    var dndTitleBaseline = 0f
        private set
    val dndSwitch = BRect()

    var muteTitleBaseline = 0f
        private set
    val muteSwitch = BRect()

    var side2TitleBaseline = 0f
        private set
    val metricPill = BRect()

    /** 下卡说明首行盒顶（后续行 +[SIDE2_HINT_LH]）。 */
    var side2HintTop = 0f
        private set
    val side2HintLines = ArrayList<String>(6)

    val returnPerfBtn = BRect()

    val centerX: Float get() = (leftL + leftR) * 0.5f

    /** 复用探针，供 `hitHeader` / `hitBody` 兼容入口零分配转发。 */
    private val probe = Hit()
    private val tmp = BRect()

    /* ================================ 构建 ================================ */

    /**
     * 依授权态 / 条数 / 尺寸重排。
     *
     * @param text 通知正文来源（为空时按单行卡处理，兼容旧调用与单测）
     */
    fun build(
        w: Float,
        h: Float,
        mode: Int,
        count: Int,
        countText: String,
        measure: (String, Float, Int) -> Float,
        text: NotifTextSource? = null,
    ) {
        this.w = w
        this.h = h
        this.mode = mode
        this.count = count.coerceAtLeast(0)
        this.countText = countText

        bodyL = PAD
        bodyR = w - PAD
        rightR = bodyR
        rightL = bodyR - RIGHT_W
        leftL = PAD
        leftR = rightL - COL_GAP
        bodyTop = LIST_TOP
        bodyBottom = BOTTOM
        listClip.set(leftL, LIST_TOP, leftR, BOTTOM)

        /* ------------------------------- 头行 ------------------------------- */
        titleX = leftL
        titleBaseline = HEAD_TOP + HEAD_H * 0.5f + TITLE_SIZE * BASELINE
        eyebrowBaseline = titleBaseline
        dividerY = HEAD_BOTTOM

        val clearW = CLEAR_PAD * 2f + CLEAR_ICON + CLEAR_ICON_GAP +
            measure(TXT_CLEAR, 20f, ConsoleLayout.FONT_SANS_BOLD)
        val clearTop = HEAD_TOP + (HEAD_H - CLEAR_H) * 0.5f
        clearAll.set(leftR - clearW, clearTop, leftR, clearTop + CLEAR_H)
        countChip.set(0f, 0f, 0f, 0f)

        buildCards(measure, text)
        buildEmpty(measure)
        buildSide(measure)
    }

    /* ------------------------------- 卡片列表 ------------------------------- */

    private fun buildCards(measure: (String, Float, Int) -> Float, text: NotifTextSource?) {
        cards.clear()
        cardLines.clear()
        if (mode != MODE_LIST || this.count == 0) {
            maxScroll = 0f
            return
        }
        // 正文可用宽度 = 卡宽 − 左右 padding − 图标 − 两处 18 gap − 关闭键
        val textW = (leftR - leftL) - CARD_PAD_H * 2f - CARD_ICON - CARD_ICON_GAP * 2f - DISMISS
        var y = LIST_TOP
        for (i in 0 until this.count) {
            val lines = ArrayList<String>(2)
            wrapInto(
                if (text != null && i < text.size()) text.desc(i) else "",
                textW, DESC_SIZE, ConsoleLayout.FONT_SANS, measure, lines, MAX_DESC_LINES,
            )
            if (lines.isEmpty()) lines.add("")
            val hgt = CARD_PAD_V * 2f + META_H + TITLE_GAP + CARD_TITLE_H + TITLE_GAP +
                lines.size * DESC_LH
            cards.add(BRect(leftL, y, leftR, y + hgt))
            cardLines.add(lines)
            y += hgt + CARD_GAP
        }
        val contentBottom = y - CARD_GAP
        maxScroll = (contentBottom + LIST_TAIL - BOTTOM).coerceAtLeast(0f)
    }

    /* ------------------------------- 空态 ------------------------------- */

    private fun buildEmpty(measure: (String, Float, Int) -> Float) {
        emptyRect.set(leftL, LIST_TOP, leftR, BOTTOM)
        val cx = centerX
        val permission = mode == MODE_PERMISSION
        val stackH = EMPTY_ICON + EMPTY_GAP + EMPTY_TITLE_H + EMPTY_GAP + EMPTY_DESC_H
        val totalH = stackH + if (permission) EMPTY_GAP + GRANT_H else 0f
        var y = LIST_TOP + (emptyRect.height() - totalH) * 0.5f

        emptyIcon.set(cx - EMPTY_ICON * 0.5f, y, cx + EMPTY_ICON * 0.5f, y + EMPTY_ICON)
        y += EMPTY_ICON + EMPTY_GAP
        emptyTitleBaseline = y + EMPTY_TITLE_H * 0.5f + EMPTY_TITLE_SIZE * BASELINE
        y += EMPTY_TITLE_H + EMPTY_GAP
        emptyPBaseline = y + EMPTY_DESC_H * 0.5f + DESC_SIZE * BASELINE
        y += EMPTY_DESC_H
        emptyPText = if (permission) TXT_PERMISSION_SUB else TXT_EMPTY_SUB

        if (permission) {
            val gw = measure(TXT_GRANT, GRANT_TEXT_SIZE, ConsoleLayout.FONT_SANS_BOLD) + GRANT_PAD * 2f
            val gy = y + EMPTY_GAP
            grant.set(cx - gw * 0.5f, gy, cx + gw * 0.5f, gy + GRANT_H)
        } else {
            grant.set(0f, 0f, 0f, 0f)
        }
    }

    /* ------------------------------- 右列 ------------------------------- */

    private fun buildSide(measure: (String, Float, Int) -> Float) {
        val l = rightL + SIDE_PAD
        val r = rightR - SIDE_PAD
        val textW = r - l

        /* ---------- 上卡 ---------- */
        var y = TOP + SIDE_PAD
        sideTitleBaseline = y + SIDE_ROW_H * 0.5f + TITLE_SIZE * BASELINE

        // grant-pill：宽度取「已授权 / 未授权」两种状态的较大值，避免授权切换时抖动
        val pillW = GRANT_PILL_PAD * 2f + max(
            measure(TXT_GRANTED, PILL_TEXT_SIZE, ConsoleLayout.FONT_SANS_BOLD),
            measure(TXT_NOT_GRANTED, PILL_TEXT_SIZE, ConsoleLayout.FONT_SANS_BOLD),
        )
        val pillTop = y + (SIDE_ROW_H - GRANT_PILL_H) * 0.5f
        grantPill.set(r - pillW, pillTop, r, pillTop + GRANT_PILL_H)
        y += SIDE_ROW_H + SIDE_GAP

        sideHintTop = y
        wrapInto(TXT_SIDE_HINT, textW, DESC_SIZE, ConsoleLayout.FONT_SANS, measure, sideHintLines, MAX_SIDE_HINT_LINES)
        y += sideHintLines.size * SIDE_HINT_LH + SIDE_GAP

        // 次级按钮：左对齐胶囊（高 44）
        val actW = SIDE_ACTION_PAD * 2f + measure(TXT_SIDE_ACTION, 20f, ConsoleLayout.FONT_SANS_BOLD) +
            ACTION_ICON_GAP + ACTION_ICON
        sideGrantBtn.set(l, y, l + actW, y + SIDE_ACTION_H)
        settingsBtn.set(sideGrantBtn)
        y += SIDE_ACTION_H + SIDE_GAP

        // 勿扰行：border-top 1px + padding-top 14
        dndRowTop = y
        dndTitleBaseline = y + 1f + DIVIDER_PAD + SIDE_ROW_H * 0.5f + CTRL_TITLE_SIZE * BASELINE
        val dndTop = y + 1f + DIVIDER_PAD + (SIDE_ROW_H - SWITCH_TOUCH_H) * 0.5f
        dndSwitch.set(r - SWITCH_TOUCH_W, dndTop, r, dndTop + SWITCH_TOUCH_H)
        y += 1f + DIVIDER_PAD + SIDE_ROW_H + SIDE_GAP

        // 媒体静音行
        muteTitleBaseline = y + SIDE_ROW_H * 0.5f + CTRL_TITLE_SIZE * BASELINE
        val muteTop = y + (SIDE_ROW_H - SWITCH_TOUCH_H) * 0.5f
        muteSwitch.set(r - SWITCH_TOUCH_W, muteTop, r, muteTop + SWITCH_TOUCH_H)
        y += SIDE_ROW_H

        // 上卡高由内容决定；夹紧保证下卡至少留出 MIN_LOWER_H
        val upperBottom = TOP + min(y + SIDE_PAD - TOP, BOTTOM - SIDE_GAP - MIN_LOWER_H - TOP)
        sideCardTop.set(rightL, TOP, rightR, upperBottom)

        /* ---------- 下卡（撑到 932） ---------- */
        val lowerTop = upperBottom + SIDE_GAP
        sideCardBottom.set(rightL, lowerTop, rightR, BOTTOM)

        var y2 = lowerTop + SIDE_PAD
        side2TitleBaseline = y2 + SIDE_ROW_H * 0.5f + TITLE_SIZE * BASELINE
        val metricW = METRIC_PILL_PAD * 2f + measure(TXT_SILENT, PILL_TEXT_SIZE, ConsoleLayout.FONT_SANS_BOLD)
        val metricTop = y2 + (SIDE_ROW_H - METRIC_PILL_H) * 0.5f
        metricPill.set(r - metricW, metricTop, r, metricTop + METRIC_PILL_H)

        y2 += SIDE_ROW_H + BLOCK_GAP
        side2HintTop = y2
        wrapInto(TXT_SIDE2_HINT, textW, DESC_SIZE, ConsoleLayout.FONT_SANS, measure, side2HintLines, MAX_SIDE2_HINT_LINES)

        val ctaBottom = BOTTOM - SIDE_PAD
        returnPerfBtn.set(l, ctaBottom - CTA_H, r, ctaBottom)
    }

    /* ================================ 命中 ================================ */

    /** 某张卡片的圆形关闭键（48×48，右上内缩 24 / 下移 22）。 */
    fun dismissRect(index: Int, out: BRect): Boolean {
        if (index < 0 || index >= cards.size) {
            out.set(0f, 0f, 0f, 0f)
            return false
        }
        val r = cards[index]
        out.set(r.right - CARD_PAD_H - DISMISS, r.top + CARD_PAD_V, r.right - CARD_PAD_H, r.top + CARD_PAD_V + DISMISS)
        return true
    }

    /**
     * 统一命中（[y] 为屏幕坐标；列表内容坐标 = y + scrollY）。
     *
     * 右列（x ≥ [rightL]）先于左列判定：侧栏卡片不随列表滚动，
     * 依次为「管理通知权限」/ 勿扰开关 / 静音开关 / 返回性能检测台。
     */
    fun hitTest(x: Float, y: Float, scrollY: Float, out: Hit): Boolean {
        out.clear()

        if (x >= rightL && x <= rightR) {
            if (y >= TOP && y <= BOTTOM) {
                if (settingsBtn.width() > 0f && settingsBtn.contains(x, y)) {
                    out.set(HIT_SETTINGS, 0, 0)
                    return true
                }
                if (dndSwitch.width() > 0f && dndSwitch.contains(x, y)) {
                    out.set(HIT_DND_SWITCH, 0, 0)
                    return true
                }
                if (muteSwitch.width() > 0f && muteSwitch.contains(x, y)) {
                    out.set(HIT_MUTE_SWITCH, 0, 0)
                    return true
                }
                if (returnPerfBtn.width() > 0f && returnPerfBtn.contains(x, y)) {
                    out.set(HIT_RETURN_PERF, 0, 0)
                    return true
                }
            }
            return false
        }

        if (y < listClip.top) {
            if (mode != MODE_LIST) return false
            if (count > 0 && clearAll.contains(x, y)) {
                out.set(HIT_CLEAR_ALL, 0, 0)
                return true
            }
            return false
        }
        if (mode == MODE_PERMISSION) {
            if (grant.contains(x, y)) {
                out.set(HIT_GRANT, 0, 0)
                return true
            }
            return false
        }
        if (mode != MODE_LIST) return false
        if (!listClip.contains(x, y)) return false
        return hitContent(x, y + scrollY, out)
    }

    fun hitTest(x: Float, y: Float, out: Hit): Boolean = hitTest(x, y, 0f, out)

    /** 兼容入口 1：头部命中（只有「全部清除」）。 */
    fun hitHeader(x: Float, y: Float, hit: ConsoleLayout.Hit): Boolean {
        hit.clear()
        if (!hitTest(x, y, 0f, probe)) return false
        if (probe.kind != HIT_CLEAR_ALL) return false
        hit.kind = probe.kind
        hit.index = probe.index
        hit.value = probe.value
        return true
    }

    /** 兼容入口 2：内容命中，[yContent] 为已加过滚动偏移的内容坐标。 */
    fun hitBody(x: Float, yContent: Float, hit: ConsoleLayout.Hit): Boolean {
        hit.clear()
        if (mode == MODE_PERMISSION) {
            if (!grant.contains(x, yContent)) return false
            hit.kind = HIT_GRANT
            return true
        }
        if (mode != MODE_LIST) return false
        if (!hitContent(x, yContent, probe)) return false
        hit.kind = probe.kind
        hit.index = probe.index
        hit.value = probe.value
        return true
    }

    /** 内容坐标命中：卡片主体 / 右上关闭键。 */
    private fun hitContent(x: Float, yContent: Float, out: Hit): Boolean {
        if (x < leftL || x > leftR) return false
        for (i in cards.indices) {
            val r = cards[i]
            if (!r.contains(x, yContent)) continue
            if (dismissRect(i, tmp) && tmp.contains(x, yContent)) {
                out.set(HIT_DISMISS, i, i)
            } else {
                out.set(HIT_CARD, i, i)
            }
            return true
        }
        return false
    }

    /* ================================ 工具 ================================ */

    /**
     * 贪心折行（只在 [build] 里调用，`onDraw` 不再量测）。
     *
     * 末行整段保留（画笔用 `clipRect` 截断），因此行数上限能保证卡高稳定。
     */
    private fun wrapInto(
        src: String,
        maxW: Float,
        size: Float,
        font: Int,
        measure: (String, Float, Int) -> Float,
        out: ArrayList<String>,
        maxLines: Int,
    ) {
        out.clear()
        if (src.isEmpty()) {
            out.add("")
            return
        }
        if (maxW <= 0f) {
            out.add(src)
            return
        }
        val n = src.length
        var start = 0
        while (start < n && out.size < maxLines) {
            if (out.size == maxLines - 1 || measure(src.substring(start), size, font) <= maxW) {
                out.add(src.substring(start))
                return
            }
            var lo = 1
            var hi = n - start
            while (lo < hi) {
                val mid = (lo + hi + 1) / 2
                if (measure(src.substring(start, start + mid), size, font) <= maxW) lo = mid else hi = mid - 1
            }
            val cut = if (lo < 2) 2 else lo
            out.add(src.substring(start, start + cut))
            start += cut
        }
    }

    companion object {
        const val MODE_LIST = 0
        const val MODE_EMPTY = 1
        const val MODE_PERMISSION = 2

        /* ------------------------------ 骨架 ------------------------------ */
        const val PAD = 36f
        const val TOP = 106f
        const val BOTTOM = 932f

        /** 右列宽（`.notifs-layout` 的 `376px`）。 */
        const val RIGHT_W = 376f
        const val COL_GAP = 20f

        /* ------------------------------ 头行 ------------------------------ */
        const val HEAD_TOP = TOP
        const val HEAD_H = 56f
        const val HEAD_BOTTOM = HEAD_TOP + HEAD_H
        const val TITLE_SIZE = 26f
        const val CLEAR_H = 54f
        const val CLEAR_PAD = 22f
        const val CLEAR_ICON = 20f
        const val CLEAR_ICON_GAP = 8f

        /** 列表起点（header 底 + margin-top 16）。 */
        const val LIST_TOP = HEAD_BOTTOM + 16f

        /* ------------------------------ 卡片 ------------------------------ */
        /** 基线系数：`center + size · 0.35`，与全局其余画笔一致。 */
        const val BASELINE = 0.35f

        const val CARD_RADIUS = 28f
        const val CARD_PAD_V = 22f
        const val CARD_PAD_H = 24f
        const val CARD_GAP = 16f
        const val CARD_ICON = 52f
        const val CARD_ICON_RADIUS = 18f
        const val CARD_ICON_GAP = 18f
        const val META_H = 24f
        const val TITLE_GAP = 4f
        const val CARD_TITLE_H = 26f
        const val CARD_TITLE_SIZE = 22f
        const val DESC_SIZE = 20f
        const val DESC_LH = 29f
        const val DISMISS = 52f
        const val MAX_DESC_LINES = 3

        /** 单行正文的卡高（= `.notif-card` 在 1280 宽下的自然高度）。 */
        const val CARD_H = CARD_PAD_V * 2f + META_H + TITLE_GAP + CARD_TITLE_H + TITLE_GAP + DESC_LH

        /** 卡内文本左边距（24 padding + 52 图标 + 18 gap）。 */
        const val CARD_TEXT_L = CARD_PAD_H + CARD_ICON + CARD_ICON_GAP

        /** 卡内文本右边界内缩（24 padding + 48 关闭键 + 18 gap）。 */
        const val CARD_TEXT_R = CARD_PAD_H + DISMISS + CARD_ICON_GAP

        /** 卡内基线（相对卡顶）。 */
        const val CARD_META_BASE = CARD_PAD_V + META_H * 0.5f + 20f * BASELINE
        const val CARD_TITLE_BASE = CARD_PAD_V + META_H + TITLE_GAP + CARD_TITLE_H * 0.5f + CARD_TITLE_SIZE * BASELINE
        const val CARD_DESC_BASE = CARD_PAD_V + META_H + TITLE_GAP + CARD_TITLE_H + TITLE_GAP + DESC_LH * 0.5f + DESC_SIZE * BASELINE

        /** 列表末尾留白（与旧实现的 maxScroll 余量一致）。 */
        const val LIST_TAIL = 16f

        /* ------------------------------ 空态 ------------------------------ */
        const val EMPTY_RADIUS = 32f
        const val EMPTY_ICON = 72f
        const val EMPTY_ICON_RADIUS = 24f
        const val EMPTY_GAP = 14f
        const val EMPTY_TITLE_SIZE = 26f
        const val EMPTY_TITLE_H = 31.2f
        const val EMPTY_DESC_H = 29f
        const val GRANT_H = 56f
        const val GRANT_PAD = 24f
        const val GRANT_TEXT_SIZE = 22f

        /* ------------------------------ 右列 ------------------------------ */
        const val SIDE_PAD = 24f
        const val SIDE_RADIUS = 30f
        const val SIDE_GAP = 16f
        const val SIDE_ROW_H = 48f
        const val GRANT_PILL_H = 36f
        const val GRANT_PILL_PAD = 14f
        const val PILL_TEXT_SIZE = 20f
        const val SIDE_HINT_LH = 30f
        const val SIDE2_HINT_LH = 32f
        const val MAX_SIDE_HINT_LINES = 4
        const val MAX_SIDE2_HINT_LINES = 6
        const val SIDE_ACTION_H = 50f
        const val SIDE_ACTION_PAD = 18f
        const val ACTION_ICON = 20f
        const val ACTION_ICON_GAP = 6f
        const val DIVIDER_PAD = 14f
        const val CTRL_TITLE_SIZE = 22f
        const val SWITCH_TOUCH_W = 68f
        const val SWITCH_TOUCH_H = 48f
        const val SWITCH_TRACK_W = 62f
        const val SWITCH_TRACK_H = 38f
        const val METRIC_PILL_H = 34f
        const val METRIC_PILL_PAD = 12f
        const val BLOCK_GAP = 12f
        const val CTA_H = 58f

        /** 下卡最小高度（防止上卡内容过长时把下卡压没）。 */
        const val MIN_LOWER_H = 200f

        /* ------------------------------- 命中种类 ------------------------------- */
        const val HIT_NONE = 0

        /** 旧手势层的「返回」语义（M3 三页导航下由顶栏关闭键取代）。 */
        const val HIT_BACK = 1
        const val HIT_CLEAR_ALL = 2

        /** 旧手势层的「关闭」语义。 */
        const val HIT_CLOSE = 3
        const val HIT_CARD = 4
        const val HIT_DISMISS = 5
        const val HIT_GRANT = 6

        /** 打开设置页第 6 分区（通知权限与过滤）。 */
        const val HIT_SETTINGS = 7

        /** 右列「管理通知权限与过滤」：与 [HIT_SETTINGS] 同值复用同一设置入口。 */
        const val HIT_SIDE_GRANT_ACTION = HIT_SETTINGS
        const val HIT_DND_SWITCH = 8
        const val HIT_MUTE_SWITCH = 9
        const val HIT_RETURN_PERF = 10

        /* ------------------------------- 文案 ------------------------------- */
        const val TXT_TITLE = "通知中心"
        const val TXT_CLEAR = "全部清除"
        const val TXT_NO_UNREAD = "暂无未读通知"
        const val TXT_GRANT_TITLE = "通知使用权"
        const val TXT_GRANTED = "已授权"
        const val TXT_NOT_GRANTED = "未授权"
        const val TXT_SIDE_HINT = "来自系统 NotificationListenerService，仅在面板开启时渲染，不落盘、不联网。"
        const val TXT_SIDE_ACTION = "管理通知权限与过滤"
        const val TXT_DND = "勿扰模式"
        const val TXT_MUTE = "媒体静音"
        const val TXT_SAMPLING = "零后台采样"
        const val TXT_SILENT = "已静默"
        const val TXT_SIDE2_HINT =
            "浏览通知期间，上屏帧率与硬件传感器采样已自动停止；切回「性能」立即恢复实时刷新，保持掌机低功耗与低内存占用。"
        const val TXT_RETURN_PERF = "返回性能检测台"
        const val TXT_EMPTY_TITLE = "全部通知已清空"
        const val TXT_EMPTY_SUB = "新通知将在面板展开时实时呈现"
        const val TXT_PERMISSION_TITLE = "需要通知使用权"
        const val TXT_PERMISSION_SUB = "显示与清除通知需要通知使用权，数据只在本机处理"
        const val TXT_GRANT = "授予通知使用权"
    }
}
