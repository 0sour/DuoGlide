package com.sour.duoglide.core.layout

/**
 * 实用工具页（页 3）布局度量（设计像素 1280×960，Android 16 Material 3 Expressive）。
 *
 * 视觉真源：`原型/性能检测台/utility.html`（+ `tokens.css`），逐像素对齐：
 * - **页内顶栏** y 18..92（`.stage` padding 18 32 24 → 内容 y 18..936）：
 *   左 48 渐变标 + 「实用工具」34px Display + 「目标：上屏」胶囊；
 *   中 316×62 双段切换药丸（触控板 / 软键盘）；
 *   右「主题色」pill + 54 圆形日夜 + 「返回控制台」pill。
 * - **主体** y 110..936（高 826）：
 *   · Tab 0 触控板 —— 左 796 深色触控板卡（header 40 / surface 678 / foot 40）+ 右列 400 三张白卡
 *     （鼠标按键 / 手感调校 / 上屏快捷导航）
 *   · Tab 1 软键盘 —— 112 高读数行（892 深色读数面 + 164 回车 + 132 清空）+ 5 行 55 键键盘盘
 *
 * 公开契约（[com.sour.duoglide.gesture.GestureController] 依赖，勿改名）：
 * `HIT_PAD_*` / `tabs` / `padCard` / `padSurface` / `padLeft` / `padRight` / `optionsCard` /
 * `speedButtons` / `naturalRect` / `hapticRect` / `gestureCard` / `gestureRows` / `kbDeck` /
 * `kbReadout` / `kbClear` / `kbRows` / `keys` / `Key.id|label|style|rect` / `build` / `hitTab` /
 * `hitPad` / `hitKey`。
 *
 * 纯 Kotlin（不依赖 android.graphics），可在 JVM 单测中断言坐标与命中。
 */
class UtilityLayout {

    /** 指针速度分段按钮（`慢 / 标准 / 快`）。 */
    class SegButton(val label: String, val value: Int) {
        val rect = BRect()
    }

    /**
     * 键帽。[id] 为上屏按键码（`ENTER` / `SPACE` / `A` …），[style] 取 `KEY_*`；
     * [altLabel] 为小写形态（仅字母与 `label` 不同，布局期一次性生成，绘制期零分配）。
     */
    class Key(val id: String, val label: String, val style: Int) {
        val rect = BRect()
        val altLabel: String =
            if (id.length == 1 && id[0] in 'A'..'Z') id.lowercase() else label
    }

    class Hit {
        var kind = HIT_NONE
        var index = -1
        var value = 0
        fun clear() { kind = HIT_NONE; index = -1; value = 0 }
    }

    var w = 1280f; private set
    var h = 960f; private set
    var tab = 0; private set

    /* ---------- 舞台 / 页内顶栏 ---------- */

    var bodyL = PAD; private set
    var bodyR = 1280f - PAD; private set
    /** 主体区顶（= 顶栏底 92 + 舞台 gap 18）。 */
    var bodyTop = BODY_TOP; private set
    /** 主体区底（960 - 24）。 */
    var contentBottom = 936f; private set
    var hintTop = 936f; private set

    /** 兼容字段：页头 band 已由页内顶栏取代，保留读取。 */
    var headTop = TOPBAR_TOP; private set
    var dividerY = TOPBAR_TOP + TOPBAR_H; private set
    var eyebrowBaseline = TOPBAR_TOP + 10f; private set
    /** 「实用工具」34px Display 基线。 */
    var titleBaseline = 0f; private set
    /** 兼容字段：副标题已被「目标：上屏」胶囊取代。 */
    var subBaseline = 0f; private set

    /** 48×48 渐变标（`primary → heroBg2`，r16）。 */
    val brandMark = BRect()
    /** 「目标：上屏」胶囊（高 36）。 */
    val targetPill = BRect()
    /** 中段双段切换药丸外框（316×62）。 */
    val modeTabs = BRect()
    /** 两段切换按钮（各 150.5×50），命中契约。 */
    val tabs = Array(2) { BRect() }
    /** 右「主题色」pill（高 54）。 */
    val themeBtn = BRect()
    /** 右 54 圆形日夜切换。 */
    val moonBtn = BRect()
    /** 右「返回控制台」pill（高 54）。 */
    val backConsoleBtn = BRect()

    /* ---------- Tab 0 · 触控板 ---------- */

    /** 深色触控板卡（796 宽 × 826，圆角 40）。 */
    val padCard = BRect()
    /** 光学点阵触控区（圆角 28）。 */
    val padSurface = BRect()
    /** 触控板卡内页头（40 高）中心线的文本基线。 */
    var padHeadBaseline = 0f; private set
    var padHeadCenterY = 0f; private set
    /** 触控板卡页脚（40 高）中心线。 */
    var padFootBaseline = 0f; private set
    var padFootCenterY = 0f; private set

    /** 鼠标大按钮：左键（primary）。 */
    val padLeft = BRect()
    /** 鼠标大按钮：右键（secondaryContainer）。 */
    val padRight = BRect()
    /** 中键点击 mini 胶囊（高 50）。 */
    val midBtn = BRect()
    /** 指针居中 mini 胶囊（高 50）。 */
    val centerBtn = BRect()

    /** 「鼠标按键」白卡。 */
    val mouseCard = BRect()
    /** 手感调校卡（指针速度 / 自然滚动 / 点击触感）。 */
    val optionsCard = BRect()
    val speedButtons = Array(3) { SegButton(SEG_LABELS[it], it) }
    val naturalRect = BRect()
    val hapticRect = BRect()

    /** 「上屏快捷导航」白卡。 */
    val navCard = BRect()
    val upperBack = BRect()
    val upperHome = BRect()
    val upperRecents = BRect()
    val upperShot = BRect()

    /** 兼容字段：旧版「手势速查卡」已下线，保留空矩形供旧调用方读取。 */
    val gestureCard = BRect()
    val gestureRows = Array(4) { BRect() }

    /* ---------- Tab 1 · 软键盘 ---------- */

    /** 整块键盘底盘（surfaceContainerLowest，圆角 34）。 */
    val kbDeck = BRect()
    /** 实时输入读数面（深色渐变，圆角 28）。 */
    val kbReadout = BRect()
    /** 「发送回车」主色大按钮（164 宽）。 */
    val kbSend = BRect()
    /** 「清空」tonal 大按钮（132 宽）。 */
    val kbClear = BRect()
    /** 键阵外包框（5 行）。 */
    val kbRows = BRect()
    val keys = ArrayList<Key>(56)

    fun build(w: Float, h: Float, tab: Int, measure: (String, Float, Int) -> Float) {
        this.w = w
        this.h = h
        this.tab = if (tab == 1) 1 else 0
        bodyL = PAD
        bodyR = w - PAD
        bodyTop = BODY_TOP
        contentBottom = h - STAGE_PAD_BOTTOM
        hintTop = contentBottom
        headTop = TOPBAR_TOP
        dividerY = TOPBAR_TOP + TOPBAR_H
        eyebrowBaseline = TOPBAR_TOP + 10f

        // 切页不残留上一页几何
        brandMark.set(0f, 0f, 0f, 0f)
        targetPill.set(0f, 0f, 0f, 0f)
        modeTabs.set(0f, 0f, 0f, 0f)
        themeBtn.set(0f, 0f, 0f, 0f)
        moonBtn.set(0f, 0f, 0f, 0f)
        backConsoleBtn.set(0f, 0f, 0f, 0f)
        padCard.set(0f, 0f, 0f, 0f)
        padSurface.set(0f, 0f, 0f, 0f)
        padLeft.set(0f, 0f, 0f, 0f)
        padRight.set(0f, 0f, 0f, 0f)
        midBtn.set(0f, 0f, 0f, 0f)
        centerBtn.set(0f, 0f, 0f, 0f)
        mouseCard.set(0f, 0f, 0f, 0f)
        optionsCard.set(0f, 0f, 0f, 0f)
        naturalRect.set(0f, 0f, 0f, 0f)
        hapticRect.set(0f, 0f, 0f, 0f)
        navCard.set(0f, 0f, 0f, 0f)
        upperBack.set(0f, 0f, 0f, 0f)
        upperHome.set(0f, 0f, 0f, 0f)
        upperRecents.set(0f, 0f, 0f, 0f)
        upperShot.set(0f, 0f, 0f, 0f)
        gestureCard.set(0f, 0f, 0f, 0f)
        kbDeck.set(0f, 0f, 0f, 0f)
        kbReadout.set(0f, 0f, 0f, 0f)
        kbSend.set(0f, 0f, 0f, 0f)
        kbClear.set(0f, 0f, 0f, 0f)
        kbRows.set(0f, 0f, 0f, 0f)
        for (i in 0 until 4) gestureRows[i].set(0f, 0f, 0f, 0f)
        for (i in 0 until 3) speedButtons[i].rect.set(0f, 0f, 0f, 0f)
        padHeadBaseline = 0f
        padHeadCenterY = 0f
        padFootBaseline = 0f
        padFootCenterY = 0f
        titleBaseline = 0f
        subBaseline = 0f
        keys.clear()

        buildTopbar(measure)
        if (this.tab == 0) buildPad() else buildKeyboard()
    }

    /* ======================= 页内顶栏（y 18..92） ======================= */

    private fun buildTopbar(measure: (String, Float, Int) -> Float) {
        val top = TOPBAR_TOP
        val cy = top + TOPBAR_H * 0.5f
        val left = bodyL

        brandMark.set(left, cy - BRAND_SIZE * 0.5f, left + BRAND_SIZE, cy + BRAND_SIZE * 0.5f)

        // 标题 34px Display（line-height 1.1），基线对齐标题栈
        titleBaseline = cy + TITLE_SIZE * 0.36f
        val titleW = measure(STR_TITLE, TITLE_SIZE, FONT_SANS_BOLD)
        val pillL = left + BRAND_SIZE + TITLE_GAP + titleW + TITLE_GAP
        val pillW = PILL_PAD_X * 2f + TARGET_DOT + 7f + measure(STR_TARGET, 20f, FONT_SANS_BOLD)
        targetPill.set(pillL, cy - TARGET_PILL_H * 0.5f, pillL + pillW, cy + TARGET_PILL_H * 0.5f)

        // 中段 316×62 双段切换（居中），内边距 5 / 段间距 5 → 两段等分
        val tabsL = w * 0.5f - MODE_W * 0.5f
        modeTabs.set(tabsL, cy - MODE_H * 0.5f, tabsL + MODE_W, cy + MODE_H * 0.5f)
        val btnL = tabsL + MODE_PAD
        val btnW = (MODE_W - MODE_PAD * 2f - MODE_GAP) * 0.5f
        for (i in 0 until 2) {
            val l = btnL + i * (btnW + MODE_GAP)
            tabs[i].set(l, cy - MODE_BTN_H * 0.5f, l + btnW, cy + MODE_BTN_H * 0.5f)
        }

        // 右列：主题色 pill → 54 圆形 → 返回控制台 pill（右对齐，间距 10）
        val themeW = PILL_PAD_X * 2f + PILL_ICON + 8f + measure(STR_THEME, 20f, FONT_SANS_BOLD)
        val backW = PILL_PAD_X * 2f + PILL_ICON + 8f + measure(STR_BACK_CONSOLE, 20f, FONT_SANS_BOLD)
        val right = bodyR
        val backL = right - backW
        backConsoleBtn.set(backL, cy - PILL_H * 0.5f, right, cy + PILL_H * 0.5f)
        val moonL = backL - ACTION_GAP - MOON_SIZE
        moonBtn.set(moonL, cy - MOON_SIZE * 0.5f, moonL + MOON_SIZE, cy + MOON_SIZE * 0.5f)
        val themeR = moonL - ACTION_GAP
        themeBtn.set(themeR - themeW, cy - PILL_H * 0.5f, themeR, cy + PILL_H * 0.5f)
    }

    /* ======================= Tab 0 · 触控板 ======================= */

    private fun buildPad() {
        val top = bodyTop
        val bottom = contentBottom

        // 左深色触控板卡：padding 20 22，header 40 / gap 14 / surface / gap 14 / foot 40
        padCard.set(bodyL, top, bodyL + PAD_W, bottom)
        val innerL = padCard.left + CARD_INNER_X
        val innerR = padCard.right - CARD_INNER_X
        val innerTop = padCard.top + CARD_INNER_Y
        padHeadCenterY = innerTop + PAD_HEAD_H * 0.5f
        padHeadBaseline = padHeadCenterY + 7.2f
        padSurface.set(
            innerL,
            innerTop + PAD_HEAD_H + PAD_GAP,
            innerR,
            padCard.bottom - CARD_INNER_Y - PAD_FOOT_H - PAD_GAP,
        )
        padFootCenterY = padCard.bottom - CARD_INNER_Y - PAD_FOOT_H * 0.5f
        padFootBaseline = padFootCenterY + 7.2f

        // 右列 400 宽：鼠标按键 / 手感调校 / 上屏快捷导航
        val sideL = padCard.right + SIDE_GAP
        val sideR = bodyR
        val sl = sideL + SIDE_PAD_X
        val sr = sideR - SIDE_PAD_X
        val innerW = sr - sl
        val colW = (innerW - BTN_GAP) * 0.5f

        // 1 · 鼠标按键：head 30 + 12 + 118 + 12 + 50 + 18×2 = 258
        mouseCard.set(sideL, top, sideR, top + MOUSE_CARD_H)
        val btnTop = top + SIDE_PAD_Y + HEAD_H + BTN_GAP
        padLeft.set(sl, btnTop, sl + colW, btnTop + BTN_H)
        padRight.set(sl + colW + BTN_GAP, btnTop, sr, btnTop + BTN_H)
        val miniTop = btnTop + BTN_H + BTN_GAP
        val miniW = (innerW - MINI_GAP) * 0.5f
        midBtn.set(sl, miniTop, sl + miniW, miniTop + MINI_H)
        centerBtn.set(sr - miniW, miniTop, sr, miniTop + MINI_H)

        // 2 · 手感调校：18 + 3 × 66 + 18 = 234
        val optTop = mouseCard.bottom + CARD_GAP
        optionsCard.set(sideL, optTop, sideR, optTop + OPT_H)
        val rowsTop = optTop + SIDE_PAD_Y
        val r1 = rowsTop + OPT_ROW * 0.5f
        val r2 = rowsTop + OPT_ROW * 1.5f
        val r3 = rowsTop + OPT_ROW * 2.5f

        // 三段 Connected：整组 210 宽、高 48、右对齐、相邻贴合
        val segW = SEG_W / 3f
        val segL = sr - SEG_W
        for (i in 0 until 3) {
            speedButtons[i].rect.set(
                segL + i * segW, r1 - SEG_H * 0.5f,
                segL + (i + 1) * segW, r1 + SEG_H * 0.5f,
            )
        }
        naturalRect.set(sr - SWITCH_TOUCH_W, r2 - SWITCH_TOUCH_H * 0.5f, sr, r2 + SWITCH_TOUCH_H * 0.5f)
        hapticRect.set(sr - SWITCH_TOUCH_W, r3 - SWITCH_TOUCH_H * 0.5f, sr, r3 + SWITCH_TOUCH_H * 0.5f)

        // 3 · 上屏快捷导航（吃掉剩余高度）
        val navTop = optionsCard.bottom + CARD_GAP
        navCard.set(sideL, navTop, sideR, bottom)
        val gridTop = navTop + SIDE_PAD_Y + HEAD_H + BTN_GAP
        val gridBottom = bottom - SIDE_PAD_Y
        val cellW = (innerW - UPPER_GAP) * 0.5f
        val cellH = (gridBottom - gridTop - UPPER_GAP) * 0.5f
        upperBack.set(sl, gridTop, sl + cellW, gridTop + cellH)
        upperHome.set(sr - cellW, gridTop, sr, gridTop + cellH)
        upperRecents.set(sl, gridTop + cellH + UPPER_GAP, sl + cellW, gridBottom)
        upperShot.set(sr - cellW, gridTop + cellH + UPPER_GAP, sr, gridBottom)
    }

    /* ======================= Tab 1 · 软键盘 ======================= */

    private fun buildKeyboard() {
        val top = bodyTop
        val bottom = contentBottom

        // 读数行：1fr 164 132，gap 14
        val clearL = bodyR - CLEAR_W
        kbClear.set(clearL, top, bodyR, top + READ_H)
        val sendL = clearL - READ_GAP - SEND_W
        kbSend.set(sendL, top, clearL - READ_GAP, top + READ_H)
        kbReadout.set(bodyL, top, sendL - READ_GAP, top + READ_H)

        kbDeck.set(bodyL, top + READ_H + DECK_GAP, bodyR, bottom)
        kbRows.set(kbDeck.left + DECK_PAD, kbDeck.top + DECK_PAD, kbDeck.right - DECK_PAD, kbDeck.bottom - DECK_PAD)

        val innerW = kbRows.width()
        val rowH = (kbRows.height() - DECK_GAP_Y * 4f) / 5f
        for (r in 0 until 5) {
            val ids = ROW_IDS[r]
            val weights = ROW_WEIGHTS[r]
            var sum = 0f
            for (i in weights.indices) sum += weights[i]
            val unit = (innerW - KEY_GAP_X * (ids.size - 1)) / sum
            val y = kbRows.top + r * (rowH + DECK_GAP_Y)
            var x = kbRows.left
            for (c in ids.indices) {
                val id = ids[c]
                val kw = unit * weights[c]
                val k = Key(id, labelOf(id), styleOf(id))
                k.rect.set(x, y, x + kw, y + rowH)
                keys.add(k)
                x += kw + KEY_GAP_X
            }
        }
    }

    /* ======================= 命中 ======================= */

    /** 双段切换命中：0 触控板 / 1 软键盘，-1 未命中。 */
    fun hitTab(x: Float, y: Float): Int {
        for (i in 0 until 2) if (tabs[i].contains(x, y)) return i
        return -1
    }

    /** 顶栏右侧命中：`HIT_THEME_BTN` / `HIT_MOON_BTN` / `HIT_BACK_CONSOLE`，未命中返回 `HIT_NONE`。 */
    fun hitTop(x: Float, y: Float): Int {
        if (themeBtn.contains(x, y)) return HIT_THEME_BTN
        if (moonBtn.contains(x, y)) return HIT_MOON_BTN
        if (backConsoleBtn.contains(x, y)) return HIT_BACK_CONSOLE
        return HIT_NONE
    }

    /**
     * 触控板页命中：
     * `HIT_PAD_SURFACE` / `HIT_PAD_LEFT` / `HIT_PAD_RIGHT` / `HIT_PAD_SPEED` / `HIT_PAD_NATURAL` /
     * `HIT_PAD_HAPTIC` / `HIT_MID_CLICK` / `HIT_CENTER_PTR` / `HIT_UPPER_BACK` / `HIT_UPPER_HOME` /
     * `HIT_UPPER_RECENTS` / `HIT_UPPER_SHOT`。
     */
    fun hitPad(x: Float, y: Float, hit: Hit): Boolean {
        hit.clear()
        if (padSurface.contains(x, y)) { hit.kind = HIT_PAD_SURFACE; return true }
        if (padLeft.contains(x, y)) { hit.kind = HIT_PAD_LEFT; return true }
        if (padRight.contains(x, y)) { hit.kind = HIT_PAD_RIGHT; return true }
        if (midBtn.contains(x, y)) { hit.kind = HIT_MID_CLICK; return true }
        if (centerBtn.contains(x, y)) { hit.kind = HIT_CENTER_PTR; return true }
        for (i in speedButtons.indices) {
            if (speedButtons[i].rect.contains(x, y)) {
                hit.kind = HIT_PAD_SPEED
                hit.value = i
                return true
            }
        }
        if (naturalRect.contains(x, y)) { hit.kind = HIT_PAD_NATURAL; return true }
        if (hapticRect.contains(x, y)) { hit.kind = HIT_PAD_HAPTIC; return true }
        if (upperBack.contains(x, y)) { hit.kind = HIT_UPPER_BACK; return true }
        if (upperHome.contains(x, y)) { hit.kind = HIT_UPPER_HOME; return true }
        if (upperRecents.contains(x, y)) { hit.kind = HIT_UPPER_RECENTS; return true }
        if (upperShot.contains(x, y)) { hit.kind = HIT_UPPER_SHOT; return true }
        return false
    }

    /** 软键盘页命中：返回 `keys` 下标（-1 未命中）。 */
    fun hitKey(x: Float, y: Float): Int {
        for (i in keys.indices) if (keys[i].rect.contains(x, y)) return i
        return -1
    }

    /** 键盘右侧大按钮命中：`HIT_KB_SEND` / `HIT_KB_CLEAR` / `HIT_NONE`。 */
    fun hitKbAction(x: Float, y: Float): Int {
        if (kbSend.contains(x, y)) return HIT_KB_SEND
        if (kbClear.contains(x, y)) return HIT_KB_CLEAR
        return HIT_NONE
    }

    companion object {
        const val FONT_SANS_BOLD = 1

        /** 普通字符键（surfaceContainerLowest）。 */
        const val KEY_LIGHT = 0
        /** 修饰 / 功能键（secondaryContainer）。 */
        const val KEY_DARK = 1
        /** 主色发送键（primary 实心，回车）。 */
        const val KEY_PRIMARY = 2

        const val HIT_NONE = 0
        const val HIT_PAD_LEFT = 1
        const val HIT_PAD_RIGHT = 2
        const val HIT_PAD_SURFACE = 3
        const val HIT_PAD_SPEED = 4
        const val HIT_PAD_NATURAL = 5
        const val HIT_PAD_HAPTIC = 6

        /* ---- 本轮新增命中（回报主代理接线） ---- */
        const val HIT_MID_CLICK = 7
        const val HIT_CENTER_PTR = 8
        const val HIT_UPPER_BACK = 9
        const val HIT_UPPER_HOME = 10
        const val HIT_UPPER_RECENTS = 11
        const val HIT_UPPER_SHOT = 12
        const val HIT_THEME_BTN = 13
        const val HIT_MOON_BTN = 14
        const val HIT_BACK_CONSOLE = 15
        const val HIT_KB_SEND = 16
        const val HIT_KB_CLEAR = 17

        /** 页面左右页边距（`.stage` padding 左右 32）。 */
        const val PAD = 32f
        /** 舞台上下内边距。 */
        const val STAGE_PAD_TOP = 18f
        const val STAGE_PAD_BOTTOM = 24f

        /** 页内顶栏。 */
        const val TOPBAR_TOP = STAGE_PAD_TOP
        const val TOPBAR_H = 74f
        /** 主体区顶（18 + 74 + 18）。 */
        const val BODY_TOP = TOPBAR_TOP + TOPBAR_H + 18f

        /** 兼容别名（旧页头常量）。 */
        const val HEAD_TOP = TOPBAR_TOP
        const val TOPBAR_HEAD_H = TOPBAR_H
        const val BODY_GAP = 18f

        const val BRAND_SIZE = 52f
        const val TITLE_GAP = 14f
        const val TITLE_SIZE = 34f
        const val TARGET_PILL_H = 38f
        const val TARGET_DOT = 9f
        const val PILL_PAD_X = 20f
        const val PILL_ICON = 22f
        const val PILL_H = 58f
        const val MOON_SIZE = 58f
        const val ACTION_GAP = 10f

        /** 中段双段切换药丸（330×66，内边距 5 / 段间距 5 / 段高 54）。 */
        const val MODE_W = 330f
        const val MODE_H = 66f
        const val MODE_PAD = 5f
        const val MODE_GAP = 5f
        const val MODE_BTN_H = 54f

        /** 兼容别名（旧切换胶囊）。 */
        const val TAB_H = MODE_BTN_H
        const val TAB_PAD = 22f
        const val TAB_ICON = 22f
        const val TAB_ICON_GAP = 9f
        const val TAB_FONT = 22f

        /* ---------- Tab 0 ---------- */

        /** 左深色触控板卡宽（CSS 796px）。 */
        const val PAD_W = 796f
        /** 触控板卡内边距 20 22。 */
        const val CARD_INNER_X = 22f
        const val CARD_INNER_Y = 20f
        const val PAD_HEAD_H = 40f
        const val PAD_FOOT_H = 40f
        const val PAD_GAP = 14f
        /** 左卡与右列间距（`.pad-layout` gap 20）。 */
        const val SIDE_GAP = 20f

        /** 右列白卡内边距 18 20。 */
        const val SIDE_PAD_X = 20f
        const val SIDE_PAD_Y = 18f
        /** 兼容别名：右列卡片内边距与左卡—右列间距。 */
        const val CARD_PAD = SIDE_PAD_X
        const val COL_GAP = SIDE_GAP
        /** 卡内标题行高。 */
        const val HEAD_H = 30f
        /** 右列三卡的垂直间距（`.pad-side` gap 16）。 */
        const val CARD_GAP = 16f
        /** 卡内元素间距（`.side-card` gap 12）。 */
        const val BTN_GAP = 12f
        const val MINI_GAP = 10f
        const val UPPER_GAP = 12f

        const val BTN_H = 118f
        const val MINI_H = 50f
        /** 鼠标按键卡总高：18 + 30 + 12 + 118 + 12 + 50 + 18。 */
        const val MOUSE_CARD_H = SIDE_PAD_Y * 2f + HEAD_H + BTN_GAP + BTN_H + BTN_GAP + MINI_H

        /** 手感调校卡：18 + 3 × 66 + 18。 */
        const val OPT_ROW = 66f
        const val OPT_H = SIDE_PAD_Y * 2f + OPT_ROW * 3f
        /** 三段 Connected 整组宽 216 / 高 52。 */
        const val SEG_W = 216f
        const val SEG_H = 52f
        const val SEG_FONT = 20f
        /** 开关可触碰宽度（视觉 72 × 44）。 */
        const val SWITCH_TOUCH_W = 108f
        const val SWITCH_TOUCH_H = 64f

        /** 兼容别名（旧手感卡标题带）。 */
        const val OPT_HEAD = HEAD_H
        const val GESTURE_HEAD = HEAD_H
        /** 兼容别名（旧按钮卡标题带）。 */
        const val BTN_HEAD = HEAD_H

        /* ---------- Tab 1 ---------- */

        /** 读数行高（`.kb-readout-row` 112）。 */
        const val READ_H = 112f
        /** 发送回车 164 / 清空 132 / 间距 14。 */
        const val SEND_W = 164f
        const val CLEAR_W = 132f
        const val READ_GAP = 14f
        /** 读数行与键盘盘间距（`.kb-layout` gap 18）。 */
        const val DECK_GAP = 18f
        /** 键盘盘内边距。 */
        const val DECK_PAD = 18f
        const val KEY_GAP_X = 10f
        /** 键盘盘行间距（`.kb-deck` gap 12）。 */
        const val DECK_GAP_Y = 12f
        /** 兼容别名。 */
        const val KEY_GAP_Y = DECK_GAP_Y

        val TAB_LABELS = arrayOf("触控板", "软键盘")
        val SEG_LABELS = arrayOf("慢", "标准", "快")

        /** 页内顶栏文案（常量，绘制期零分配）。 */
        const val STR_TITLE = "实用工具"
        const val STR_TARGET = "目标：上屏"
        const val STR_THEME = "主题色"
        const val STR_BACK_CONSOLE = "返回控制台"

        /**
         * 5 行 55 键全尺寸键盘 —— 与原型 `utility.html` 的 `ROWS` 完全一致，
         * 并保留 `GestureController.handleUtilityKey` 依赖的全部按键码。
         */
        val ROW_IDS = arrayOf(
            arrayOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0", "-", "BACK"),
            arrayOf("TAB", "Q", "W", "E", "R", "T", "Y", "U", "I", "O", "P", "\\"),
            arrayOf("CAPS", "A", "S", "D", "F", "G", "H", "J", "K", "L", ";", "ENTER"),
            arrayOf("SHIFT", "Z", "X", "C", "V", "B", "N", "M", ",", ".", "/", "UP"),
            arrayOf("ESC", "CTRL", "ALT", "SPACE", "LEFT", "DOWN", "RIGHT"),
        )

        /** `kb-row-1..5` 的列权重。 */
        val ROW_WEIGHTS = arrayOf(
            floatArrayOf(1f, 1f, 1f, 1f, 1f, 1f, 1f, 1f, 1f, 1f, 1f, 1.55f),
            floatArrayOf(1.35f, 1f, 1f, 1f, 1f, 1f, 1f, 1f, 1f, 1f, 1f, 1.20f),
            floatArrayOf(1.55f, 1f, 1f, 1f, 1f, 1f, 1f, 1f, 1f, 1f, 1f, 1.85f),
            floatArrayOf(1.85f, 1f, 1f, 1f, 1f, 1f, 1f, 1f, 1f, 1f, 1f, 1.25f),
            floatArrayOf(1.25f, 1.25f, 1.25f, 5.40f, 1.20f, 1.20f, 1.20f),
        )

        private const val LBL_BACK = "\u232B"
        private const val LBL_ENTER = "回车"
        private const val LBL_SPACE = "空格"

        /** 键帽显示文案（图标键由绘制层覆盖）。 */
        fun labelOf(id: String): String = when (id) {
            "BACK" -> LBL_BACK
            "ENTER" -> LBL_ENTER
            "SPACE" -> LBL_SPACE
            "TAB" -> "Tab"
            "CAPS" -> "Caps"
            "SHIFT" -> "Shift"
            "ESC" -> "Esc"
            "CTRL" -> "Ctrl"
            "ALT" -> "Alt"
            "LEFT" -> "\u2190"
            "UP" -> "\u2191"
            "DOWN" -> "\u2193"
            "RIGHT" -> "\u2192"
            else -> id
        }

        /** 键帽视觉层级：主色发送键 / 修饰键 / 普通字符键。 */
        fun styleOf(id: String): Int = when (id) {
            "ENTER" -> KEY_PRIMARY
            "ESC", "BACK", "TAB", "CAPS", "SHIFT", "CTRL", "ALT",
            "LEFT", "UP", "DOWN", "RIGHT" -> KEY_DARK
            else -> KEY_LIGHT
        }

        /** 修饰键（可锁定）。 */
        fun isModifier(id: String): Boolean =
            id == "SHIFT" || id == "CAPS" || id == "CTRL" || id == "ALT"
    }
}
