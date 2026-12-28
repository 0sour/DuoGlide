package com.sour.duoglide.core.layout

/**
 * 7 个模态弹层的统一布局与命中测试（1280×960 设计坐标）。
 *
 * 每个弹层只描述「容器 + 子控件矩形 + 命中语义」，绘制交给 [com.sour.duoglide.overlay.SheetsPainter]：
 *
 * | 常量 | 尺寸 | 说明 |
 * |------|------|------|
 * | [SHEET_MEM] | 1040×744 | 摘要卡（三段比例条）+ 前台卡片网格 + 可滚动后台网格（勾选/白名单）+ 底栏 |
 * | [SHEET_THERMAL] | 880×670 | 趋势图卡 + 2×2 热区卡 + 底栏（联动风扇 4 段 + 完成） |
 * | [SHEET_WIFI] | 840×700 | 总开关胶囊 + 当前连接大卡 + 可用网络分组列表 + 底栏三键 |
 * | [SHEET_BT] | 840×700 | 总开关胶囊 + 已连接设备卡 + 附近设备分组列表 + 底栏三键 |
 * | [SHEET_SHOT] | 880×482 | `shot-grid` 3 张横向 `shot-opt`（261×226）+ 剪贴板开关行 + 关闭 |
 * | [SHEET_RECORD] | 880×648 | 4 张 `sheet-row`（各 100 高）+ 取消/开始底栏 |
 * | [SHEET_CAL] | 880×514 | `cal-grid` 2×2 校准卡（各 398×141 + 46 高 `.m3-slider`）+ 恢复默认/完成 |
 *
 * ## 统一顶栏（7 个弹层共用）
 * 左 `48×48` 圆角 16 图标托盘 → 主标题（`25f` Display，基线 [headerTitleBaseline]）→
 * 正下方副标题（`16f` Medium，基线 [headerSubBaseline]）；右侧 `52×52` 圆形关闭键。
 * 第一块内容一律从 [contentTop] 起笔，副标题与内容之间严格留 ≥ 24px 净空，
 * 从结构上根除「副标题飘到右上角 / 与下方标签叠字」的两类实机 bug。
 *
 * 弹层全部居中；卡外点击返回 [HIT_BACKDROP]（关闭弹层）。可见开关轨道 64×40，
 * 但命中用 80×48 的 `*Touch` 矩形，满足 ≥ 44px 触控要求。
 */
class SheetLayouts {

    var w = 1280f
        private set
    var h = 960f
        private set
    var type = SHEET_NONE
        private set
    var itemCount = 0
        private set

    /** 列表可滚动余量（MEM / WIFI / BT），已含 8px 呼吸位。 */
    var maxScroll = 0f
        private set

    /* ------------------------------ 公共 ------------------------------ */

    val card = BRect()
    val closeBtn = BRect()

    /** 顶栏左侧 48×48 图标托盘。 */
    val headerIcon = BRect()

    /** 主标题基线（= 各弹层自己的 `*TitleBaseline`，保留旧字段以兼容调用方）。 */
    var headerTitleBaseline = 0f
        private set

    /** 副标题基线（永远在标题正下方，不再右上对齐）。 */
    var headerSubBaseline = 0f
        private set

    /** 第一块内容的顶边（= 副标题基线 + 28，保证 ≥ 24px 净空）。 */
    var contentTop = 0f
        private set

    /** 列表可视裁切区（MEM / WIFI / BT）。 */
    val listClip = BRect()

    /* ------------------------------ MEM ------------------------------ */

    /** 摘要卡（`surfaceContainerLowest` 圆角 22 + hairline：左用量 / 右图例 / 底部分段条）。 */
    val memSummary = BRect()

    /** 14px 高全圆角三段比例条（前台 primary / 后台 #D98218 / 系统 outline 55%）。 */
    val memSegBar = BRect()

    var memTitleBaseline = 0f
        private set

    /** 「前台运行中」头行基线（22 Display 800 + `N 个` 胶囊 + 右侧说明）。 */
    var memFgHeadBaseline = 0f
        private set

    /** 「后台应用」头行基线（标题 / 计数胶囊 / 全选未锁 / 取消全选）。 */
    var memBgHeadBaseline = 0f
        private set

    /** 前台 2 列网格顶边（每卡 70 高，列间距 12）。 */
    var memFgGridTop = 0f
        private set

    /** 前台网格已占行数（1 行 = 2 张卡；3 个以上受保护应用时抬到 2 行）。 */
    var memFgRows = 1
        private set

    /** 前台受保护卡片数（由画笔每帧同步）。 */
    var memFgCount = 0
        private set

    /** 后台应用数（由画笔每帧同步：决定后台网格行数、滚动上限与行命中）。 */
    var memBgCount = 0
        private set

    /** 「全选未锁」mini 胶囊（44 高，在「后台应用」头行右侧）。 */
    val memSelectAll = BRect()

    /** 「取消全选」mini 胶囊（44 高）→ [HIT_SELECT_NONE]。 */
    val memSelectNone = BRect()

    /** 底栏「关闭」胶囊（52 高）→ [HIT_CLOSE]。 */
    val memCloseBtn = BRect()

    /** 底栏「一键清理后台」主胶囊（52 高）→ [HIT_CLEAN_NOW]。 */
    val memCleanNow = BRect()

    /* ---------------------------- THERMAL ---------------------------- */

    var thermalTitleBaseline = 0f
        private set
    val chartRect = BRect()
    val zoneCards = Array(4) { BRect() }
    val zoneTitleBaselines = FloatArray(4)
    /** 热区卡上排右侧的等宽采集源基线（20f mono）。 */
    val zoneSrcBaselines = FloatArray(4)
    /** 热区卡下排左侧 36 号大字温度基线。 */
    val zoneValBaselines = FloatArray(4)
    /** 热区卡下排右侧 meta（`峰值 48°C · 降频 75°C`）基线。 */
    val zoneMetaBaselines = FloatArray(4)
    val fanSegs = Array(4) { BRect() }

    /** 底栏「完成」主胶囊（52 高，右对齐）→ [HIT_CLOSE]。 */
    val thermalDoneBtn = BRect()

    /** 「联动风扇」小标题基线（与风扇分段垂直居中）。 */
    var fanLabelBaseline = 0f
        private set

    /* --------------------------- WIFI / BT --------------------------- */

    var connTitleBaseline = 0f
        private set

    /** 总开关胶囊壳（`surfaceContainerLow` 圆角，内含「已开启」文案 + M3 Switch）。 */
    val masterWrap = BRect()

    /** 可见轨道 64×40。 */
    val masterSwitch = BRect()
    val masterSwitchTouch = BRect()
    val refreshBtn = BRect()
    val sysSettingsBtn = BRect()
    val pairBtn = BRect()
    val connectedCard = BRect()
    val disconnectBtn = BRect()

    /** 底栏「完成」主胶囊（52 高，右对齐）→ [HIT_CLOSE]（Wi-Fi / 蓝牙共用）。 */
    val connDoneBtn = BRect()

    /** 「当前连接」小节标签基线（22f Bold，紧贴已连接大卡上沿）。 */
    var connCurLabelBaseline = 0f
        private set

    /** 「可用网络 / 附近设备」小节标签基线（右侧带「附近 N 个」计数）。 */
    var connListLabelBaseline = 0f
        private set

    /* ------------------------------ SHOT ------------------------------ */

    var shotTitleBaseline = 0f
        private set
    var shotHintBaseline = 0f
        private set

    /** `shot-grid` 3 张横向并列的 `shot-opt`（各 261×226）。 */
    val shotTargets = Array(3) { BRect() }

    /** 卡内 22f 粗体标题 / 20f 说明的基线（居中排版）。 */
    val shotTargetBaselines = FloatArray(3)
    val shotTargetSubBaselines = FloatArray(3)

    /** 双屏示意「上屏」胶囊（108×48，卡内居中）与「下屏」胶囊（88×40）。 */
    val shotScrUpper = Array(3) { BRect() }
    val shotScrLower = Array(3) { BRect() }

    /**
     * 截屏目标卡当前高亮项（0 上屏 / 1 下屏 / 2 双屏拼接）。
     *
     * 点击时由 [hitShot] 记录；`GestureController` 收到 [HIT_SHOT_TARGET] 后立即截屏并收起弹层，
     * 因此没有额外的持久化目标字段，画笔直接读这里。**重开弹层不清零**（保留上次目标的高亮），
     * 未点击过时默认 0 = 上屏，与设计稿首张 `.shot-opt.is-primary` 一致。
     */
    var shotSelIndex = 0
        private set

    /** 底部「截屏后自动复制到剪贴板」`sheet-row`（白底 hairline，94 高）。 */
    val shotClipCard = BRect()
    val copySwitch = BRect()
    val copySwitchTouch = BRect()
    var copyLabelBaseline = 0f
        private set

    /* ----------------------------- RECORD ----------------------------- */

    var recTitleBaseline = 0f
        private set
    val recRowLabelX: Float get() = card.left + PAD_CAL_ROWS
    val recRowLabelBaselines = FloatArray(4)

    /** 4 张 `sheet-row` 卡片行（录制画面 / 帧率 / 内录 / 麦克风）。 */
    val recRows = Array(4) { BRect() }

    /** 两张纯白分组卡：「录制画面 + 视频帧率」/「内录 + 麦克风」。 */
    val recGroupCards = Array(2) { BRect() }

    /** 两张分组卡之间的 1px hairline 分隔基线（第一张卡底部内侧）。 */
    val recGroupDividers = FloatArray(2)

    /** 底部录制摘要卡（`surfaceContainerLow`）。 */
    val recSummaryCard = BRect()
    val recTargetSegs = Array(3) { BRect() }
    val recFpsSegs = Array(2) { BRect() }
    val recInternalSwitch = BRect()
    val recInternalSwitchTouch = BRect()
    val recMicSwitch = BRect()
    val recMicSwitchTouch = BRect()
    val recStartBtn = BRect()
    val recDoneBtn = BRect()

    /* ------------------------------- CAL ------------------------------ */

    var calTitleBaseline = 0f
        private set

    /** `cal-grid` 2×2 的 4 张校准卡（0/1 色温，2/3 饱和度；各 398×141）。 */
    val calCards = Array(4) { BRect() }

    /** 4 条 `.m3-slider` 轨道矩形（46 高：命中与 `sliderRatio` 共用同一矩形）。 */
    val calSliders = Array(4) { BRect() }

    /** `.cal-head` 行基线（左 22f 标签与右 26f 数值 baseline 对齐）。 */
    val calLabelBaselines = FloatArray(4)
    var calNoteBaseline = 0f
        private set
    val calResetBtn = BRect()
    val calDoneBtn = BRect()

    private val tmp = BRect()

    /** 后台行序号 → `ui.memApps` 下标（画笔每帧回填，命中时不分配）。 */
    private val memBgAppMap = IntArray(MEM_BG_MAP)

    /* ================================ 构建 ================================ */

    fun build(w: Float, h: Float, type: Int, itemCount: Int = 0) {
        this.w = w
        this.h = h
        this.type = type
        this.itemCount = itemCount.coerceAtLeast(0)
        zeroAll()
        if (type == SHEET_NONE) return

        val cw = cardWidth(type)
        val ch = cardHeight(type)
        card.set((w - cw) / 2f, (h - ch) / 2f, (w + cw) / 2f, (h + ch) / 2f)

        /* ---------------- 统一顶栏（7 个弹层完全一致） ---------------- */
        val pad = padOf(type)
        val hl = card.left + pad
        headerIcon.set(hl, card.top + HEAD_TOP, hl + HEAD_ICON, card.top + HEAD_TOP + HEAD_ICON)
        closeBtn.set(card.right - pad - CLOSE, card.top + HEAD_TOP, card.right - pad, card.top + HEAD_TOP + CLOSE)
        headerTitleBaseline = card.top + HEAD_TITLE_BL
        headerSubBaseline = card.top + HEAD_SUB_BL
        contentTop = card.top + CONTENT_TOP
        memTitleBaseline = headerTitleBaseline
        thermalTitleBaseline = headerTitleBaseline
        connTitleBaseline = headerTitleBaseline
        shotTitleBaseline = headerTitleBaseline
        recTitleBaseline = headerTitleBaseline
        calTitleBaseline = headerTitleBaseline

        when (type) {
            SHEET_MEM -> buildMem()
            SHEET_THERMAL -> buildThermal()
            SHEET_WIFI -> buildWifi()
            SHEET_BT -> buildBt()
            SHEET_SHOT -> buildShot()
            SHEET_RECORD -> buildRecord()
            SHEET_CAL -> buildCal()
        }

        /*
         * 滚动上限 = 内容高 − 裁切高：滚到底时最后一行底边正好贴住裁切区底边（不越界、不留悬空）。
         * MEM 是 2 列网格 + 前台卡片分节，上限由 [layoutMemSections] / [syncMemRows] 独占维护。
         */
        if (type != SHEET_MEM) {
            val rh = rowHeight()
            maxScroll = if (rh > 0f && listClip.height() > 0f) {
                (this.itemCount * rh - listClip.height()).coerceAtLeast(0f)
            } else {
                0f
            }
        }
    }

    private fun zeroAll() {
        memTitleBaseline = 0f
        thermalTitleBaseline = 0f
        connTitleBaseline = 0f
        shotTitleBaseline = 0f
        shotHintBaseline = 0f
        copyLabelBaseline = 0f
        recTitleBaseline = 0f
        calTitleBaseline = 0f
        headerTitleBaseline = 0f
        headerSubBaseline = 0f
        contentTop = 0f
        fanLabelBaseline = 0f
        calNoteBaseline = 0f
        card.set(0f, 0f, 0f, 0f)
        closeBtn.set(0f, 0f, 0f, 0f)
        headerIcon.set(0f, 0f, 0f, 0f)
        listClip.set(0f, 0f, 0f, 0f)
        memSummary.set(0f, 0f, 0f, 0f)
        memSegBar.set(0f, 0f, 0f, 0f)
        memSelectAll.set(0f, 0f, 0f, 0f)
        memSelectNone.set(0f, 0f, 0f, 0f)
        memCloseBtn.set(0f, 0f, 0f, 0f)
        memCleanNow.set(0f, 0f, 0f, 0f)
        memFgHeadBaseline = 0f
        memBgHeadBaseline = 0f
        memFgGridTop = 0f
        memFgRows = 1
        memFgCount = 0
        memBgCount = 0
        chartRect.set(0f, 0f, 0f, 0f)
        for (i in 0 until 4) {
            zoneCards[i].set(0f, 0f, 0f, 0f)
            fanSegs[i].set(0f, 0f, 0f, 0f)
            zoneTitleBaselines[i] = 0f
            zoneSrcBaselines[i] = 0f
            zoneValBaselines[i] = 0f
            zoneMetaBaselines[i] = 0f
        }
        thermalDoneBtn.set(0f, 0f, 0f, 0f)
        masterWrap.set(0f, 0f, 0f, 0f)
        masterSwitch.set(0f, 0f, 0f, 0f)
        masterSwitchTouch.set(0f, 0f, 0f, 0f)
        refreshBtn.set(0f, 0f, 0f, 0f)
        sysSettingsBtn.set(0f, 0f, 0f, 0f)
        pairBtn.set(0f, 0f, 0f, 0f)
        connectedCard.set(0f, 0f, 0f, 0f)
        disconnectBtn.set(0f, 0f, 0f, 0f)
        connDoneBtn.set(0f, 0f, 0f, 0f)
        connCurLabelBaseline = 0f
        connListLabelBaseline = 0f
        for (i in 0 until 3) {
            shotTargets[i].set(0f, 0f, 0f, 0f)
            shotScrUpper[i].set(0f, 0f, 0f, 0f)
            shotScrLower[i].set(0f, 0f, 0f, 0f)
            shotTargetBaselines[i] = 0f
            shotTargetSubBaselines[i] = 0f
            recTargetSegs[i].set(0f, 0f, 0f, 0f)
        }
        shotClipCard.set(0f, 0f, 0f, 0f)
        copySwitch.set(0f, 0f, 0f, 0f)
        copySwitchTouch.set(0f, 0f, 0f, 0f)
        for (i in 0 until 4) {
            recRows[i].set(0f, 0f, 0f, 0f)
            calCards[i].set(0f, 0f, 0f, 0f)
        }
        for (i in 0 until 2) {
            recGroupCards[i].set(0f, 0f, 0f, 0f)
            recGroupDividers[i] = 0f
            recFpsSegs[i].set(0f, 0f, 0f, 0f)
        }
        recSummaryCard.set(0f, 0f, 0f, 0f)
        recInternalSwitch.set(0f, 0f, 0f, 0f)
        recInternalSwitchTouch.set(0f, 0f, 0f, 0f)
        recMicSwitch.set(0f, 0f, 0f, 0f)
        recMicSwitchTouch.set(0f, 0f, 0f, 0f)
        recStartBtn.set(0f, 0f, 0f, 0f)
        recDoneBtn.set(0f, 0f, 0f, 0f)
        for (i in 0 until 4) {
            calSliders[i].set(0f, 0f, 0f, 0f)
            calLabelBaselines[i] = 0f
            recRowLabelBaselines[i] = 0f
        }
        calResetBtn.set(0f, 0f, 0f, 0f)
        calDoneBtn.set(0f, 0f, 0f, 0f)
    }

    /* ------------------------------ MEM 1040×744 ------------------------------ */

    /**
     * 内存弹层 = 顶栏（48 托盘 / 26 标题 / 20 副标题 / 52 关闭）+ 摘要卡 + 前台卡片网格 +
     * 后台应用网格（可滚动）+ 固定底栏。全部尺寸按设计稿 1280×960 标定。
     */
    private fun buildMem() {
        val l = card.left + MEM_PAD_X
        // MEM 专属顶栏：48 圆角 16 托盘 / 26 Display 标题 / 20 副标题 / 52 圆形关闭
        headerIcon.set(l, card.top + MEM_PAD_Y, l + MEM_ICON, card.top + MEM_PAD_Y + MEM_ICON)
        closeBtn.set(
            card.right - MEM_PAD_X - MEM_CLOSE, card.top + MEM_PAD_Y + 2f,
            card.right - MEM_PAD_X, card.top + MEM_PAD_Y + 2f + MEM_CLOSE,
        )
        headerTitleBaseline = card.top + MEM_TITLE_BL
        headerSubBaseline = card.top + MEM_SUB_BL
        contentTop = card.top + MEM_SUM_TOP
        memTitleBaseline = headerTitleBaseline
        memFgRows = 1
        layoutMemSections()
    }

    /**
     * MEM 分节几何（幂等）：摘要卡 → 前台头行 → 前台网格（[memFgRows] 行）→ 后台头行 →
     * 后台滚动区 → 底栏按钮，并同步 [maxScroll]。
     */
    private fun layoutMemSections() {
        if (card.width() <= 0f) return
        val l = card.left + MEM_PAD_X
        val r = card.right - MEM_PAD_X

        memSummary.set(l, card.top + MEM_SUM_TOP, r, card.top + MEM_SUM_TOP + MEM_SUM_H)
        val barL = memSummary.left + MEM_SUM_PAD_X
        val barR = memSummary.right - MEM_SUM_PAD_X
        memSegBar.set(barL, memSummary.top + MEM_SEG_TOP, barR, memSummary.top + MEM_SEG_TOP + MEM_SEG_H)

        memFgGridTop = card.top + MEM_FG_GRID_TOP
        memFgHeadBaseline = memFgGridTop - MEM_FG_HEAD_GAP + MEM_FG_HEAD_BL

        val fgRows = memFgRows.coerceIn(1, MEM_FG_MAX_ROWS)
        val fgH = fgRows * MEM_FG_H + (fgRows - 1) * MEM_GRID_GAP
        val bgHeadTop = memFgGridTop + fgH + MEM_SECTION_GAP
        memBgHeadBaseline = bgHeadTop + MEM_BG_HEAD_BL

        memSelectAll.set(r - 2f * MEM_MINI_W - MEM_MINI_GAP, bgHeadTop, r - MEM_MINI_W - MEM_MINI_GAP, bgHeadTop + MEM_MINI_H)
        memSelectNone.set(r - MEM_MINI_W, bgHeadTop, r, bgHeadTop + MEM_MINI_H)

        listClip.set(l, bgHeadTop + MEM_MINI_H + MEM_LIST_GAP, r, card.bottom - MEM_FOOT_RESERVE)

        val footTop = card.bottom - MEM_PAD_Y - MEM_FOOT_H
        memCleanNow.set(r - MEM_CLEAN_W, footTop, r, footTop + MEM_FOOT_H)
        memCloseBtn.set(memCleanNow.left - MEM_FOOT_GAP - MEM_CLOSE_W, footTop, memCleanNow.left - MEM_FOOT_GAP, footTop + MEM_FOOT_H)

        maxScroll = memScrollMax()
    }

    /**
     * 由画笔每帧同步前台卡片数 / 后台应用数：决定前台网格行数（3 个以上抬到 2 行）、
     * 后台滚动区高度与 [maxScroll]。数值未变时不重排（零成本）。
     */
    fun syncMemRows(fgCount: Int, bgCount: Int) {
        if (type != SHEET_MEM || card.width() <= 0f) return
        memFgCount = fgCount.coerceAtLeast(0)
        applyMemFgRows((memFgCount + 1) / 2)
        val bc = bgCount.coerceAtLeast(0)
        if (bc != memBgCount) {
            memBgCount = bc
            maxScroll = memScrollMax()
        }
    }

    /** 前台网格行数（1..[MEM_FG_MAX_ROWS]）；变化时重排并刷新滚动上限。 */
    fun applyMemFgRows(rows: Int) {
        if (type != SHEET_MEM || card.width() <= 0f) return
        val next = rows.coerceIn(1, MEM_FG_MAX_ROWS)
        if (next == memFgRows) return
        memFgRows = next
        layoutMemSections()
    }

    /** 后台网格行数（每行 2 张卡）：优先用画笔同步的后台数，未同步时按总量估算。 */
    fun memBgRows(): Int {
        val n = if (memBgCount > 0) memBgCount else itemCount
        return (n + 1) / 2
    }

    /** 后台第 [ordinal] 行（0 起，每行 2 张卡）对应的 `ui.memApps` 下标（画笔每帧回填）。 */
    fun memBgAppIndex(ordinal: Int): Int =
        if (ordinal in 0 until memBgCount) memBgAppMap[ordinal] else ordinal

    /** 画笔每帧回填「后台行序号 → `ui.memApps` 下标」（零分配）。 */
    fun setMemBgIndex(ordinal: Int, appIndex: Int) {
        if (ordinal >= 0 && ordinal < MEM_BG_MAP) memBgAppMap[ordinal] = appIndex
    }

    private fun memScrollMax(): Float {
        val rows = memBgRows()
        if (rows <= 0 || listClip.height() <= 0f) return 0f
        val contentH = rows * MEM_BG_H + (rows - 1) * MEM_BG_GAP
        return (contentH - listClip.height()).coerceAtLeast(0f)
    }

    /* ---------------------------- THERMAL 880×670 ---------------------------- */

    /**
     * 温度检测与热区趋势（HTML `#thermalSheet` 1:1）：880 宽 / `padding 28 34 30` / `gap 18`，
     * 顶栏 58 + 图卡 224 + 2×2 热区卡（104 高，gap 12）+ 底栏 56 = 670 高。
     */
    private fun buildThermal() {
        val l = card.left + THERMAL_PAD
        val r = card.right - THERMAL_PAD

        // 顶栏：48 托盘（tone-pwr 琥珀）/ 26 标题 / 20 副标题 / 52 圆形关闭，58 高
        headerIcon.set(l, card.top + 33f, l + 48f, card.top + 81f)
        closeBtn.set(r - 52f, card.top + 31f, r, card.top + 83f)
        headerTitleBaseline = card.top + 50f
        headerSubBaseline = card.top + 80f
        thermalTitleBaseline = headerTitleBaseline

        // 图卡：padding 16 20 + 图例行 24 + 间隙 12 + 绘图区 156 = 224
        chartRect.set(
            l,
            card.top + 28f + THERMAL_HEAD_H + THERMAL_BLOCK_GAP,
            r,
            card.top + 28f + THERMAL_HEAD_H + THERMAL_BLOCK_GAP + THERMAL_CHART_H,
        )
        contentTop = chartRect.top

        val colW = (r - l - ZONE_COL_GAP) * 0.5f
        val gridTop = chartRect.bottom + THERMAL_BLOCK_GAP
        for (row in 0 until 2) {
            val t = gridTop + row * (ZONE_H + ZONE_ROW_GAP)
            for (col in 0 until 2) {
                val idx = row * 2 + col
                val x = l + col * (colW + ZONE_COL_GAP)
                zoneCards[idx].set(x, t, x + colW, t + ZONE_H)
                // padding 15 18：上排基线 +36（22f 名称 / 20f 采集源），下排大字 +80、meta +79
                zoneTitleBaselines[idx] = t + 36f
                zoneSrcBaselines[idx] = t + 35f
                zoneValBaselines[idx] = t + 80f
                zoneMetaBaselines[idx] = t + 79f
            }
        }

        // 底栏：左 FAN 图标 + 「联动风扇」+ 390 宽 4 段（50 高），右「完成」56 高 tonal 胶囊
        val footTop = zoneCards[3].bottom + THERMAL_BLOCK_GAP
        thermalDoneBtn.set(r - THERMAL_DONE_W, footTop, r, footTop + THERMAL_DONE_H)
        fanLabelBaseline = footTop + THERMAL_FOOT_H * 0.5f + 7f

        val segL = l + THERMAL_FAN_LABEL_W
        val segT = footTop + (THERMAL_FOOT_H - THERMAL_SEG_H) * 0.5f
        val segW = (THERMAL_SEG_W - 3f * SEG_GAP) / 4f
        for (i in 0 until 4) {
            val x = segL + i * (segW + SEG_GAP)
            fanSegs[i].set(x, segT, x + segW, segT + THERMAL_SEG_H)
        }
    }

    /* ----------------------------- WIFI 840×700 ----------------------------- */

    /**
     * Wi-Fi：顶栏（48 托盘 / 26 标题 / 20 副标题 / 52 总开关胶囊 / 52 关闭）+
     * 「当前连接」大卡（92 高）+「可用网络」分组列表（72 高行，可滚动）+ 底栏三键。
     */
    private fun buildWifi() {
        val l = card.left + PAD_WIDE
        val r = card.right - PAD_WIDE

        // 顶栏：54 圆角 18 托盘 / 28 标题 / 21 副标题 / 58 圆形关闭
        headerIcon.set(l, card.top + 22f, l + 54f, card.top + 76f)
        closeBtn.set(card.right - PAD_WIDE - 58f, card.top + 20f, card.right - PAD_WIDE, card.top + 78f)
        headerTitleBaseline = card.top + 46f
        headerSubBaseline = card.top + 74f
        connTitleBaseline = headerTitleBaseline
        contentTop = card.top + CONTENT_TOP

        // 顶栏右侧：58 高全胶囊总开关壳（「已开启」+ 60×36 M3 Switch），紧邻圆形关闭键
        val wrapR = closeBtn.left - 14f
        masterWrap.set(wrapR - CONN_WRAP_W, card.top + 20f, wrapR, card.top + 78f)
        val swT = masterWrap.centerY() - CONN_SWITCH_H * 0.5f
        masterSwitch.set(masterWrap.right - 12f - CONN_SWITCH_W, swT, masterWrap.right - 12f, swT + CONN_SWITCH_H)
        masterSwitchTouch.set(
            masterSwitch.left - 12f, masterSwitch.top - 12f,
            masterSwitch.right + 12f, masterSwitch.bottom + 12f,
        )

        connCurLabelBaseline = card.top + 126f
        connectedCard.set(l, card.top + 140f, r, card.top + 232f)
        val dbH = 46f
        val dbT = connectedCard.centerY() - dbH * 0.5f
        disconnectBtn.set(connectedCard.right - 16f - CONN_DB_W, dbT, connectedCard.right - 16f, dbT + dbH)

        connListLabelBaseline = card.top + 266f
        listClip.set(l, card.top + 280f, r, card.bottom - 92f)

        val footTop = card.bottom - 24f - CONN_FOOT_H
        connDoneBtn.set(r - CONN_DONE_W, footTop, r, footTop + CONN_FOOT_H)
        sysSettingsBtn.set(connDoneBtn.left - 10f - CONN_SET_W, footTop, connDoneBtn.left - 10f, footTop + CONN_FOOT_H)
        refreshBtn.set(l, footTop, l + CONN_SCAN_W, footTop + CONN_FOOT_H)
    }

    /* ------------------------------ BT 840×700 ------------------------------ */

    /** 蓝牙：与 Wi-Fi 同骨架；底栏左键为「配对新设备」，无「断开」按钮。 */
    private fun buildBt() {
        val l = card.left + PAD_WIDE
        val r = card.right - PAD_WIDE

        headerIcon.set(l, card.top + 22f, l + 54f, card.top + 76f)
        closeBtn.set(card.right - PAD_WIDE - 58f, card.top + 20f, card.right - PAD_WIDE, card.top + 78f)
        headerTitleBaseline = card.top + 46f
        headerSubBaseline = card.top + 74f
        connTitleBaseline = headerTitleBaseline
        contentTop = card.top + CONTENT_TOP

        val wrapR = closeBtn.left - 14f
        masterWrap.set(wrapR - CONN_WRAP_W, card.top + 20f, wrapR, card.top + 78f)
        val swT = masterWrap.centerY() - CONN_SWITCH_H * 0.5f
        masterSwitch.set(masterWrap.right - 12f - CONN_SWITCH_W, swT, masterWrap.right - 12f, swT + CONN_SWITCH_H)
        masterSwitchTouch.set(
            masterSwitch.left - 12f, masterSwitch.top - 12f,
            masterSwitch.right + 12f, masterSwitch.bottom + 12f,
        )

        connCurLabelBaseline = card.top + 126f
        connectedCard.set(l, card.top + 140f, r, card.top + 232f)
        connListLabelBaseline = card.top + 266f
        listClip.set(l, card.top + 280f, r, card.bottom - 92f)

        val footTop = card.bottom - 24f - CONN_FOOT_H
        connDoneBtn.set(r - CONN_DONE_W, footTop, r, footTop + CONN_FOOT_H)
        sysSettingsBtn.set(connDoneBtn.left - 10f - CONN_SET_W, footTop, connDoneBtn.left - 10f, footTop + CONN_FOOT_H)
        pairBtn.set(l, footTop, l + CONN_SCAN_W, footTop + CONN_FOOT_H)
    }

    /* ----------------------------- SHOT 880×482 ----------------------------- */

    /**
     * 双屏截屏（设计稿 `#shotSheet`）：顶栏（48 托盘 / 26 标题 / 20 副标题 / 52 关闭）
     * + `shot-grid` 3 张**横向并列**的 `shot-opt`（各 261×226：内边距 20/18、双屏示意 112×96、
     * 22f 粗体标题、20f 说明，全部居中）+ 底部 `.sheet-row` 剪贴板开关行（94 高）。
     *
     * 卡片左边距取 CSS `.sheet` 的 34px 内边距（与预览图 `previews/shot-sheet.jpg` 的 x=234 一致）。
     */
    private fun buildShot() {
        val l = card.left + PAD_NARROW
        val r = card.right - PAD_NARROW

        headerIcon.set(l, card.top + 24f, l + 48f, card.top + 72f)
        closeBtn.set(r - 52f, card.top + 26f, r, card.top + 78f)
        headerTitleBaseline = card.top + 46f
        headerSubBaseline = card.top + 72f
        shotTitleBaseline = headerTitleBaseline
        shotHintBaseline = 0f
        contentTop = card.top + SHOT_GRID_TOP
        if (shotSelIndex !in 0..2) shotSelIndex = 0

        val top = card.top + SHOT_GRID_TOP
        val colW = (r - l - 2f * SHOT_OPT_GAP) / 3f
        var i = 0
        while (i < 3) {
            val x = l + i * (colW + SHOT_OPT_GAP)
            val cx = x + colW * 0.5f
            shotTargets[i].set(x, top, x + colW, top + SHOT_OPT_H)
            shotTargetBaselines[i] = top + SHOT_TITLE_BL
            shotTargetSubBaselines[i] = top + SHOT_SUB_BL
            // 双屏示意：上屏 108×48 居中，下屏 88×40 居中，间隙 8（整体 112×96）
            val devTop = top + SHOT_OPT_PAD
            shotScrUpper[i].set(
                cx - SHOT_SCR_UP_W * 0.5f, devTop, cx + SHOT_SCR_UP_W * 0.5f, devTop + SHOT_SCR_UP_H,
            )
            val loTop = devTop + SHOT_SCR_UP_H + SHOT_SCR_GAP
            shotScrLower[i].set(
                cx - SHOT_SCR_LO_W * 0.5f, loTop, cx + SHOT_SCR_LO_W * 0.5f, loTop + SHOT_SCR_LO_H,
            )
            i++
        }

        // 剪贴板开关行（`.sheet-row`：白底 hairline、22 标题 + 20 副标题 + 右侧 64×40 M3 Switch）
        val clipTop = card.top + SHOT_CLIP_TOP
        shotClipCard.set(l, clipTop, r, clipTop + SHOT_CLIP_H)
        val swT = shotClipCard.centerY() - SWITCH_H * 0.5f
        copySwitch.set(r - 22f - SWITCH_W, swT, r - 22f, swT + SWITCH_H)
        expandSwitch(copySwitch, copySwitchTouch)
        copyLabelBaseline = clipTop + SHOT_CLIP_TITLE_BL
    }

    /* ---------------------------- RECORD 880×648 ---------------------------- */

    /**
     * 录屏设置：顶栏只有 26 标题 + 20 副标题 + 52 圆形关闭（设计稿 `sheet-head` 无图标托盘），
     * 下面 4 张 `sheet-row`（各 100 高：22 标题 / 20 副标题 + 右侧 430 三段 / 300 两段 / 开关），
     * 底栏「取消」tonal + 「保存并开始录屏」primary。
     */
    private fun buildRecord() {
        val l = card.left + PAD_WIDE
        val r = card.right - PAD_WIDE

        headerIcon.set(0f, 0f, 0f, 0f)
        closeBtn.set(r - 52f, card.top + 26f, r, card.top + 78f)
        headerTitleBaseline = card.top + 46f
        headerSubBaseline = card.top + 74f
        recTitleBaseline = headerTitleBaseline
        contentTop = card.top + REC_ROW_TOP

        val innerR = r - 20f
        val targetL = innerR - BATCH_SEGS_W
        val targetW = (BATCH_SEGS_W - 2f * SEG_GAP) / 3f
        val fpsL = innerR - FPS_SEGS_W
        val fpsW = (FPS_SEGS_W - SEG_GAP) / 2f

        var i = 0
        while (i < 4) {
            val top = card.top + REC_ROW_TOP + i * (REC_ROW_H + REC_ROW_GAP)
            recRows[i].set(l, top, r, top + REC_ROW_H)
            recRowLabelBaselines[i] = top + 42f
            i++
        }

        val segTop = recRows[0].top + (REC_ROW_H - REC_CTL_H) * 0.5f
        i = 0
        while (i < 3) {
            val x = targetL + i * (targetW + SEG_GAP)
            recTargetSegs[i].set(x, segTop, x + targetW, segTop + REC_CTL_H)
            i++
        }
        val fpsTop = recRows[1].top + (REC_ROW_H - REC_CTL_H) * 0.5f
        i = 0
        while (i < 2) {
            val x = fpsL + i * (fpsW + SEG_GAP)
            recFpsSegs[i].set(x, fpsTop, x + fpsW, fpsTop + REC_CTL_H)
            i++
        }

        val swT1 = recRows[2].centerY() - SWITCH_H * 0.5f
        recInternalSwitch.set(innerR - SWITCH_W, swT1, innerR, swT1 + SWITCH_H)
        expandSwitch(recInternalSwitch, recInternalSwitchTouch)
        val swT2 = recRows[3].centerY() - SWITCH_H * 0.5f
        recMicSwitch.set(innerR - SWITCH_W, swT2, innerR, swT2 + SWITCH_H)
        expandSwitch(recMicSwitch, recMicSwitchTouch)

        // 底栏：取消（tonal，128 宽）+ 保存并开始录屏（primary，248 宽），右对齐、gap 12
        val footTop = card.top + REC_FOOT_TOP
        recStartBtn.set(r - REC_START_W, footTop, r, footTop + REC_FOOT_H)
        recDoneBtn.set(recStartBtn.left - 12f - REC_DONE_W, footTop, recStartBtn.left - 12f, footTop + REC_FOOT_H)
    }

    /* ------------------------------ CAL 880×514 ------------------------------ */

    /**
     * 双屏显示校准（设计稿 `#calSheet`）：顶栏（48 托盘 / 26 标题 / 20 副标题 /「恢复默认」48 胶囊 /
     * 52 关闭）+ `cal-grid` 2×2（`.cal-card` 各 398×141：内边距 20/22、`.cal-head` 22 标签 + 26 数值、
     * 12 间隙 + 54 高的 `.m3-slider`，**没有刻度行**）+ `sheet-actions`（左提示 + 「完成」56 primary 胶囊）。
     *
     * 索引语义（与 `GestureController.applyCalibrationDrag` 严格一致）：
     * 0 = 上屏色温 / 1 = 下屏色温 / 2 = 上屏饱和度 / 3 = 下屏饱和度。
     */
    private fun buildCal() {
        val l = card.left + PAD_NARROW
        val r = card.right - PAD_NARROW

        headerIcon.set(l, card.top + 24f, l + 48f, card.top + 72f)
        closeBtn.set(r - 52f, card.top + 26f, r, card.top + 78f)
        headerTitleBaseline = card.top + 46f
        headerSubBaseline = card.top + 72f
        calTitleBaseline = headerTitleBaseline
        calResetBtn.set(closeBtn.left - 12f - CAL_RESET_W, card.top + 20f, closeBtn.left - 12f, card.top + 74f)
        contentTop = card.top + CAL_GRID_TOP

        val colW = (r - l - CAL_GRID_GAP) * 0.5f
        var i = 0
        while (i < 4) {
            val col = i % 2
            val row = i / 2
            val x = l + col * (colW + CAL_GRID_GAP)
            val top = card.top + CAL_GRID_TOP + row * (CAL_CARD_H + CAL_GRID_GAP)
            calCards[i].set(x, top, x + colW, top + CAL_CARD_H)
            calLabelBaselines[i] = top + CAL_HEAD_BL
            // 轨道矩形 = 命中矩形（sliderRatio 与指针位置共用，左右各留 .cal-card 的 22 内边距）
            calSliders[i].set(
                x + CAL_CARD_PAD_X, top + CAL_TRACK_TOP,
                x + colW - CAL_CARD_PAD_X, top + CAL_TRACK_TOP + CAL_TRACK_H,
            )
            i++
        }
        calNoteBaseline = card.top + CAL_FOOT_TOP + 34f
        calDoneBtn.set(r - CAL_DONE_W, card.top + CAL_FOOT_TOP, r, card.top + CAL_FOOT_TOP + CAL_FOOT_H)
    }

    private fun expandSwitch(src: BRect, out: BRect) {
        out.set(src.left - SWITCH_TOUCH_PAD_X, src.top - SWITCH_TOUCH_PAD_Y, src.right + SWITCH_TOUCH_PAD_X, src.bottom + SWITCH_TOUCH_PAD_Y)
    }

    /* ============================ 列表行几何 ============================ */

    /** 当前弹层的列表行高（非列表弹层返回 0）。 */
    fun rowHeight(): Float = when (type) {
        // MEM 是 2 列网格：行距 = 卡片高 + 网格间距
        SHEET_MEM -> MEM_BG_H + MEM_BG_GAP
        SHEET_WIFI -> WIFI_ROW_H
        SHEET_BT -> BT_ROW_H
        else -> 0f
    }

    /** 第 [index] 行矩形（内容坐标已按 [scrollY] 上移）；越界返回 false。 */
    fun rowRect(index: Int, scrollY: Float, out: BRect): Boolean {
        val rh = rowHeight()
        if (rh <= 0f || index < 0 || listClip.height() <= 0f) {
            out.set(0f, 0f, 0f, 0f)
            return false
        }
        val top = listClip.top + index * rh - scrollY
        out.set(listClip.left, top, listClip.right, top + rh)
        return true
    }

    /** 前台第 [ordinal] 张卡片（2 列网格，1 行 2 张；越界返回 false）。 */
    fun memFgCard(ordinal: Int, out: BRect): Boolean {
        if (type != SHEET_MEM || ordinal < 0 || ordinal >= memFgRows * 2) {
            out.set(0f, 0f, 0f, 0f)
            return false
        }
        val l = card.left + MEM_PAD_X
        val r = card.right - MEM_PAD_X
        val colW = (r - l - MEM_GRID_GAP) * 0.5f
        if (colW <= 0f) {
            out.set(0f, 0f, 0f, 0f)
            return false
        }
        val col = ordinal % 2
        val row = ordinal / 2
        val x = l + col * (colW + MEM_GRID_GAP)
        val y = memFgGridTop + row * (MEM_FG_H + MEM_GRID_GAP)
        out.set(x, y, x + colW, y + MEM_FG_H)
        return true
    }

    /**
     * 后台第 [ordinal] 张卡片（2 列网格，已按 [scrollY] 上移；行距 = [MEM_BG_H] + [MEM_BG_GAP]）。
     * 只返回卡片矩形本身，因此 12px 行间隙天然不响应点击。
     */
    fun memBgCard(ordinal: Int, scrollY: Float, out: BRect): Boolean {
        if (type != SHEET_MEM || ordinal < 0 || listClip.height() <= 0f) {
            out.set(0f, 0f, 0f, 0f)
            return false
        }
        val colW = (listClip.width() - MEM_GRID_GAP) * 0.5f
        if (colW <= 0f) {
            out.set(0f, 0f, 0f, 0f)
            return false
        }
        val col = ordinal % 2
        val row = ordinal / 2
        val x = listClip.left + col * (colW + MEM_GRID_GAP)
        val y = listClip.top + row * (MEM_BG_H + MEM_BG_GAP) - scrollY
        out.set(x, y, x + colW, y + MEM_BG_H)
        return true
    }

    /** 后台卡片左侧 28×28 勾选框（白名单锁定时为次要容器锁标）。 */
    fun memCheckRect(ordinal: Int, scrollY: Float, out: BRect): Boolean {
        if (!memBgCard(ordinal, scrollY, tmp)) {
            out.set(0f, 0f, 0f, 0f)
            return false
        }
        val cy = tmp.centerY()
        out.set(tmp.left + MEM_CHECK_L, cy - 14f, tmp.left + MEM_CHECK_L + 28f, cy + 14f)
        return true
    }

    /** 后台卡片最右 46×46 圆形锁按钮。 */
    fun memLockRect(ordinal: Int, scrollY: Float, out: BRect): Boolean {
        if (!memBgCard(ordinal, scrollY, tmp)) {
            out.set(0f, 0f, 0f, 0f)
            return false
        }
        val cy = tmp.centerY()
        val right = tmp.right - MEM_LOCK_R
        out.set(right - MEM_LOCK_W, cy - MEM_LOCK_H * 0.5f, right, cy + MEM_LOCK_H * 0.5f)
        return true
    }

    /* ================================ 命中 ================================ */

    /**
     * 统一命中。`scrollY` 只对 MEM / WIFI / BT 列表生效；卡外任意点返回 [HIT_BACKDROP]。
     *
     * 调用约定：先 `build(w, h, type, itemCount)`，再以同一个 [type] 调用本方法。
     */
    fun hitTest(type: Int, x: Float, y: Float, scrollY: Float, itemCount: Int, out: Hit): Boolean {
        out.clear()
        if (type == SHEET_NONE || type != this.type) return false
        if (!card.contains(x, y)) {
            out.set(HIT_BACKDROP, 0, 0)
            return true
        }
        if (closeBtn.contains(x, y)) {
            out.set(HIT_CLOSE, 0, 0)
            return true
        }
        return when (type) {
            SHEET_MEM -> hitMem(x, y, scrollY, itemCount, out)
            SHEET_THERMAL -> hitThermal(x, y, out)
            SHEET_WIFI -> hitWifi(x, y, scrollY, itemCount, out)
            SHEET_BT -> hitBt(x, y, scrollY, itemCount, out)
            SHEET_SHOT -> hitShot(x, y, out)
            SHEET_RECORD -> hitRecord(x, y, out)
            SHEET_CAL -> hitCal(x, y, out)
            else -> false
        }
    }

    private fun hitMem(x: Float, y: Float, scrollY: Float, itemCount: Int, out: Hit): Boolean {
        if (memSelectAll.contains(x, y)) {
            out.set(HIT_SELECT_ALL, 0, 0)
            return true
        }
        if (memSelectNone.contains(x, y)) {
            out.set(HIT_SELECT_NONE, 0, 0)
            return true
        }
        if (memCleanNow.contains(x, y)) {
            out.set(HIT_CLEAN_NOW, 0, 0)
            return true
        }
        if (memCloseBtn.contains(x, y)) {
            out.set(HIT_CLOSE, 0, 0)
            return true
        }
        val ordinal = memBgOrdinalAt(x, y, scrollY)
        if (ordinal < 0) return false
        // 勾选框与锁按钮互不重叠；其余整卡区域沿用 HIT_ROW（下标 = ui.memApps 下标）
        val appIndex = memBgAppIndex(ordinal)
        if (memLockRect(ordinal, scrollY, tmp) && tmp.contains(x, y)) {
            out.set(HIT_LOCK, appIndex, appIndex)
        } else {
            out.set(HIT_ROW, appIndex, appIndex)
        }
        return true
    }

    /** 后台网格命中：返回卡片序号（每行 2 张），-1 表示点在间隙 / 裁切区外。 */
    private fun memBgOrdinalAt(x: Float, y: Float, scrollY: Float): Int {
        if (!listClip.contains(x, y)) return -1
        val colW = (listClip.width() - MEM_GRID_GAP) * 0.5f
        if (colW <= 0f) return -1
        val col = if (x < listClip.left + colW) 0 else 1
        if (col == 1 && x < listClip.left + colW + MEM_GRID_GAP) return -1
        val top = y + scrollY - listClip.top
        val pitch = MEM_BG_H + MEM_BG_GAP
        val row = (top / pitch).toInt()
        if (row < 0) return -1
        if (top - row * pitch > MEM_BG_H) return -1
        val ordinal = row * 2 + col
        if (ordinal >= memBgRows() * 2) return -1
        return ordinal
    }

    private fun hitWifi(x: Float, y: Float, scrollY: Float, itemCount: Int, out: Hit): Boolean {
        if (masterSwitchTouch.contains(x, y)) {
            out.set(HIT_MASTER_SWITCH, 0, 0)
            return true
        }
        if (connDoneBtn.contains(x, y)) {
            out.set(HIT_CLOSE, 0, 0)
            return true
        }
        if (refreshBtn.contains(x, y)) {
            out.set(HIT_REFRESH, 0, 0)
            return true
        }
        if (sysSettingsBtn.contains(x, y)) {
            out.set(HIT_SYS_SETTINGS, 0, 0)
            return true
        }
        if (disconnectBtn.contains(x, y)) {
            out.set(HIT_DISCONNECT, 0, 0)
            return true
        }
        return hitPlainRow(x, y, scrollY, itemCount, out)
    }

    private fun hitBt(x: Float, y: Float, scrollY: Float, itemCount: Int, out: Hit): Boolean {
        if (masterSwitchTouch.contains(x, y)) {
            out.set(HIT_MASTER_SWITCH, 0, 0)
            return true
        }
        if (connDoneBtn.contains(x, y)) {
            out.set(HIT_CLOSE, 0, 0)
            return true
        }
        if (sysSettingsBtn.contains(x, y)) {
            out.set(HIT_SYS_SETTINGS, 0, 0)
            return true
        }
        if (pairBtn.contains(x, y)) {
            out.set(HIT_PAIR, 0, 0)
            return true
        }
        return hitPlainRow(x, y, scrollY, itemCount, out)
    }

    private fun hitThermal(x: Float, y: Float, out: Hit): Boolean {
        if (thermalDoneBtn.contains(x, y)) {
            out.set(HIT_CLOSE, 0, 0)
            return true
        }
        for (i in 0 until 4) {
            if (zoneCards[i].contains(x, y)) {
                out.set(HIT_ZONE_CARD, i, i)
                return true
            }
        }
        for (i in 0 until 4) {
            if (fanSegs[i].contains(x, y)) {
                out.set(HIT_FAN_SEG, i, FAN_VALUES[i])
                return true
            }
        }
        return false
    }

    private fun hitShot(x: Float, y: Float, out: Hit): Boolean {
        for (i in 0 until 3) {
            if (shotTargets[i].contains(x, y)) {
                shotSelIndex = i
                out.set(HIT_SHOT_TARGET, i, i)
                return true
            }
        }
        if (copySwitchTouch.contains(x, y)) {
            out.set(HIT_COPY_SWITCH, 0, 0)
            return true
        }
        return false
    }

    private fun hitRecord(x: Float, y: Float, out: Hit): Boolean {
        for (i in 0 until 3) {
            if (recTargetSegs[i].contains(x, y)) {
                out.set(HIT_REC_TARGET, i, i)
                return true
            }
        }
        for (i in 0 until 2) {
            if (recFpsSegs[i].contains(x, y)) {
                out.set(HIT_REC_FPS, i, REC_FPS_VALUES[i])
                return true
            }
        }
        if (recInternalSwitchTouch.contains(x, y)) {
            out.set(HIT_REC_INTERNAL, 0, 0)
            return true
        }
        if (recMicSwitchTouch.contains(x, y)) {
            out.set(HIT_REC_MIC, 0, 0)
            return true
        }
        if (recStartBtn.contains(x, y)) {
            out.set(HIT_REC_START, 0, 0)
            return true
        }
        if (recDoneBtn.contains(x, y)) {
            out.set(HIT_REC_DONE, 0, 0)
            return true
        }
        return false
    }

    private fun hitCal(x: Float, y: Float, out: Hit): Boolean {
        for (i in 0 until 4) {
            if (calSliders[i].contains(x, y)) {
                out.set(HIT_CAL_SLIDER, i, (sliderRatio(calSliders[i], x) * 100f).toInt())
                return true
            }
        }
        if (calResetBtn.contains(x, y)) {
            out.set(HIT_CAL_RESET, 0, 0)
            return true
        }
        if (calDoneBtn.contains(x, y)) {
            out.set(HIT_CAL_DONE, 0, 0)
            return true
        }
        return false
    }

    /** 列表行下标：内容坐标 = y + scrollY，按行高取整；-1 表示未命中行。 */
    private fun rowIndexAt(x: Float, y: Float, scrollY: Float, itemCount: Int): Int {
        val rh = rowHeight()
        if (rh <= 0f || !listClip.contains(x, y)) return -1
        val idx = ((y + scrollY - listClip.top) / rh).toInt()
        if (idx < 0 || idx >= itemCount) return -1
        return idx
    }

    /** WIFI / BT 的普通行命中。 */
    private fun hitPlainRow(x: Float, y: Float, scrollY: Float, itemCount: Int, out: Hit): Boolean {
        val idx = rowIndexAt(x, y, scrollY, itemCount)
        if (idx < 0) return false
        out.set(HIT_ROW, idx, idx)
        return true
    }

    companion object {
        const val SHEET_NONE = 0
        const val SHEET_MEM = 1
        const val SHEET_THERMAL = 2
        const val SHEET_WIFI = 3
        const val SHEET_BT = 4
        const val SHEET_SHOT = 5
        const val SHEET_RECORD = 6
        const val SHEET_CAL = 7

        /** 圆形关闭键直径（视觉基准，触控即本体；统一 58 与全局顶栏对齐）。 */
        const val CLOSE = 58f

        /* --------------------------- 统一顶栏几何 --------------------------- */
        const val HEAD_TOP = 18f
        const val HEAD_ICON = 54f
        const val HEAD_TITLE_BL = 48f
        const val HEAD_SUB_BL = 78f
        /** 第一块内容顶边：副标题基线 + 28（净空 ≥ 24px）。 */
        const val CONTENT_TOP = 106f
        /** 副标题与内容之间的最小净空（测试与绘制共用）。 */
        const val HEAD_SUB_MIN_GAP = 24f

        /* ------------------------------ 内容边距 ------------------------------ */
        /** MEM / THERMAL / CAL 的内容边距。 */
        const val PAD_WIDE = 28f
        /** WIFI / BT / SHOT / RECORD 的内容边距。 */
        const val PAD_NARROW = 34f
        /** 行内标签相对卡片左边的缩进（RECORD 行标签 / 分组卡内文字）。 */
        const val PAD_CAL_ROWS = 40f

        const val SWITCH_W = 64f
        const val SWITCH_H = 40f
        const val SWITCH_TOUCH_PAD_X = 8f
        const val SWITCH_TOUCH_PAD_Y = 4f

        /** 总开关胶囊壳宽度（「已开启」文案 + 64 开关 + 内边距）。 */
        const val MASTER_WRAP_W = 168f

        const val SEG_GAP = 4f

        /* ---------------------- THERMAL 880×670（HTML #thermalSheet） ---------------------- */
        /** 温度弹层卡片宽（设计稿 880，居中：x 200..1080）。 */
        const val THERMAL_W = 880f
        /** 卡片高：28 + 顶栏 58 + 18 + 图卡 224 + 18 + (104×2+12) + 18 + 底栏 56 + 30 = 670。 */
        const val THERMAL_H = 670f
        /** `.sheet { padding: 28px 34px 30px }` → 左右内边距 34。 */
        const val THERMAL_PAD = 34f
        /** 顶栏高（26 标题 + 2 + 20 副标题）。 */
        const val THERMAL_HEAD_H = 58f
        /** 趋势图卡高（`padding 16 20` + 图例行 24 + 间隙 12 + 绘图区 156）。 */
        const val THERMAL_CHART_H = 224f
        /** `.thermal-sheet-card { gap: 18px }`：图卡 / 热区网格 / 底栏之间的块间距。 */
        const val THERMAL_BLOCK_GAP = 18f
        /** 热区卡高（`padding 15 18`：名称行 26 + 8 + 36 号大字 39）。 */
        const val ZONE_H = 104f
        const val ZONE_ROW_GAP = 12f
        const val ZONE_COL_GAP = 12f
        /** 底栏高 56 与「完成」56 高 tonal 胶囊宽。 */
        const val THERMAL_FOOT_H = 56f
        const val THERMAL_DONE_W = 92f
        const val THERMAL_DONE_H = 56f
        /** 「联动风扇」标签（图标 18 + 4 字 20f）占位宽。 */
        const val THERMAL_FAN_LABEL_W = 124f
        /** `.th-fan-left .m3-btn-group { width: 410px }` 与 `.m3-seg { height: 56px }`。 */
        const val THERMAL_SEG_W = 410f
        const val THERMAL_SEG_H = 56f

        /* ----------------------- WIFI / BT 840×700（设计稿） ----------------------- */
        /** 连接弹层卡片宽（设计稿 840，居中：x 220..1060）。 */
        const val CONN_W = 840f
        const val CONN_H = 700f
        /** 顶部总开关胶囊壳：58 高全胶囊（「已开启」+ 60×36 M3 Switch）。 */
        const val CONN_WRAP_W = 184f
        const val CONN_SWITCH_W = 60f
        const val CONN_SWITCH_H = 36f
        /** 底栏三键：扫描 / 配对新设备 184、系统设置 166、完成 118，高 56。 */
        const val CONN_FOOT_H = 56f
        const val CONN_SCAN_W = 184f
        const val CONN_SET_W = 166f
        const val CONN_DONE_W = 118f
        /** 「当前连接」大卡右侧纯白「断开」胶囊（46 高）。 */
        const val CONN_DB_W = 108f

        const val SHOT_GAP = 16f
        const val FPS_SEGS_W = 300f
        const val BATCH_SEGS_W = 430f

        /*
         * ---- SHOT 880×482 ----
         * 设计稿 `.shot-sheet { width: 880 }` + `padding: 28px 34px 30px` + `gap: 20`：
         * 28 + 顶栏 62 + 20 + 226 + 20 + 94 + 30 = 480 ≈ 482。
         */
        const val SHOT_W = 880f
        const val SHOT_H = 482f
        /** `shot-grid` 顶边（相对卡片顶）。 */
        const val SHOT_GRID_TOP = 110f
        /** 单张 `shot-opt` 高与横向 gap（`.shot-grid { gap: 14px }`）。 */
        const val SHOT_OPT_H = 226f
        const val SHOT_OPT_GAP = 14f
        /** 卡内边距（`.shot-opt { padding: 20px 18px }`）。 */
        const val SHOT_OPT_PAD = 20f
        /** 双屏示意：上屏 108×48 / 下屏 88×40 / 间隙 8（`.shot-scr` 系列）。 */
        const val SHOT_SCR_UP_W = 108f
        const val SHOT_SCR_UP_H = 48f
        const val SHOT_SCR_LO_W = 88f
        const val SHOT_SCR_LO_H = 40f
        const val SHOT_SCR_GAP = 8f
        /** 22f 标题 / 20f 说明的基线（相对卡顶：20 + 96 + 14 后按字号取基线）。 */
        const val SHOT_TITLE_BL = 154f
        const val SHOT_SUB_BL = 194f
        /** 底部 `.sheet-row` 剪贴板行（94 高）与其双行文案基线。 */
        const val SHOT_CLIP_TOP = 356f
        const val SHOT_CLIP_H = 94f
        const val SHOT_CLIP_TITLE_BL = 42f
        const val SHOT_CLIP_SUB_BL = 30f

        /** 旧纵向排版常量：保留别名以免外部引用失效，实际排布见 [SHOT_GRID_TOP] / [SHOT_OPT_H]。 */
        const val SHOT_ROW_TOP = SHOT_GRID_TOP
        const val SHOT_ROW_H = SHOT_OPT_H
        const val SHOT_ROW_GAP = SHOT_OPT_GAP

        /* ---- RECORD 880×648：4 张 sheet-row（100 高 / gap 12）+ 56 高底栏 ---- */
        const val REC_W = 880f
        const val REC_H = 648f
        const val REC_ROW_TOP = 106f
        const val REC_ROW_H = 100f
        const val REC_ROW_GAP = 12f
        const val REC_CTL_H = 60f
        const val REC_FOOT_TOP = 566f
        const val REC_FOOT_H = 58f
        const val REC_START_W = 248f
        const val REC_DONE_W = 128f

        /*
         * ---- CAL 880×514 ----
         * `.sheet`（880 宽、28/34/30 内边距、gap 20）+ `.cal-grid`（2 列 gap 16）+
         * `.cal-card`（padding 20 22、gap 12、`.m3-slider` 54 高）+ `.sheet-actions`（56 高）。
         */
        const val CAL_W = 880f
        const val CAL_H = 514f
        const val CAL_GRID_TOP = 106f
        /** `.cal-card` 高 = 20 + 35 + 12 + 54 + 20。 */
        const val CAL_CARD_H = 141f
        const val CAL_GRID_GAP = 16f
        /** `.cal-card { padding: 0 22px }` 的水平内边距。 */
        const val CAL_CARD_PAD_X = 22f
        /** `.cal-head` 行基线（相对卡顶）。 */
        const val CAL_HEAD_BL = 47f
        /** `.m3-slider-visual` 顶边（相对卡顶）= 20 + 35 + 12 + (54−46)/2。 */
        const val CAL_TRACK_TOP = 71f
        const val CAL_TRACK_H = 46f
        const val CAL_RESET_W = 136f
        const val CAL_DONE_W = 120f
        const val CAL_FOOT_TOP = 428f
        const val CAL_FOOT_H = 58f
        /* ------------------------------ MEM 布局（1280×960 设计稿标定） ------------------------------ */
        /** 内存弹层卡片宽（设计稿 1040，居中）。 */
        const val MEM_W = 1040f
        /** 卡片高：24 边距 + 顶栏 54 + 摘要 92 + 前台 1 行 70 + 后台 3 行 258 + 底栏 96 ≈ 744（与预览图 1:1）。 */
        const val MEM_H = 744f
        /** 卡片内边距（CSS `padding: 24px 28px`）。 */
        const val MEM_PAD_X = 28f
        const val MEM_PAD_Y = 24f
        /** 顶栏：54 圆角 18 托盘 / 26 Display 标题 / 20 副标题 / 58 圆形关闭。 */
        const val MEM_ICON = 54f
        const val MEM_CLOSE = 58f
        const val MEM_TITLE_BL = 46f
        const val MEM_SUB_BL = 72f

        /** 摘要卡：`surfaceContainerLowest` 圆角 22，14/18 内边距，92 高。 */
        const val MEM_SUM_TOP = 94f
        const val MEM_SUM_H = 92f
        const val MEM_SUM_PAD_X = 18f
        /** 摘要首行基线（相对卡片顶）。 */
        const val MEM_SUM_BL = 42f
        /** 14px 分段条相对摘要卡顶的偏移。 */
        const val MEM_SEG_TOP = 64f
        const val MEM_SEG_H = 14f

        /** 前台网格：顶边 244，卡片 70 高，最多 2 行。 */
        const val MEM_FG_GRID_TOP = 244f
        const val MEM_FG_H = 70f
        const val MEM_FG_MAX_ROWS = 2
        /** 前台头行：34 高 + 10 间距 = 44；基线在头行顶下 25。 */
        const val MEM_FG_HEAD_GAP = 44f
        const val MEM_FG_HEAD_BL = 25f

        /** 分区头行（后台）：44 高，基线在头行顶下 29。 */
        const val MEM_BG_HEAD_BL = 29f
        /** 后台网格：78 高卡片 + 12 间距（2 列）。 */
        const val MEM_BG_H = 78f
        const val MEM_BG_GAP = 12f
        /** 通用 2 列网格间距（前台 / 后台一致）。 */
        const val MEM_GRID_GAP = 12f
        /** 分区之间的 14 间距。 */
        const val MEM_SECTION_GAP = 14f
        /** 头行与列表之间的 10 间距。 */
        const val MEM_LIST_GAP = 10f
        /** 头行 mini 胶囊：48 高 / 124 宽 / 8 间距（全选未锁、取消全选）。 */
        const val MEM_MINI_H = 48f
        const val MEM_MINI_W = 124f
        const val MEM_MINI_GAP = 8f

        /** 后台卡片内几何：勾选框左边距 14，锁按钮右缩进 10。 */
        const val MEM_CHECK_L = 14f
        const val MEM_LOCK_R = 10f
        const val MEM_LOCK_W = 50f
        const val MEM_LOCK_H = 50f

        /** 底栏：56 高按钮、24 下边距、14 分隔间距 → 列表底部预留 104。 */
        const val MEM_FOOT_H = 56f
        const val MEM_FOOT_RESERVE = 104f
        const val MEM_CLOSE_W = 100f
        const val MEM_CLEAN_W = 280f
        const val MEM_FOOT_GAP = 10f

        /** 后台行 → `ui.memApps` 下标映射容量（一次性分配，零 onDraw 分配）。 */
        const val MEM_BG_MAP = 512

        /** 后台单行卡高（保留旧名，别名到 [MEM_BG_H]）。 */
        const val MEM_ROW_H = MEM_BG_H
        /** Wi-Fi / 蓝牙列表行高（设计稿 72，行间 1px outlineVariant 分隔）。 */
        const val WIFI_ROW_H = 72f
        const val BT_ROW_H = 72f

        /* ------------------------------- 命中种类 ------------------------------- */
        const val HIT_NONE = 0
        const val HIT_BACKDROP = 1
        const val HIT_CLOSE = 2
        const val HIT_ROW = 3
        const val HIT_LOCK = 4
        const val HIT_SELECT_ALL = 5
        const val HIT_CLEAN_NOW = 6
        const val HIT_MASTER_SWITCH = 7
        const val HIT_REFRESH = 8
        const val HIT_SYS_SETTINGS = 9
        const val HIT_PAIR = 10
        const val HIT_DISCONNECT = 11
        const val HIT_ZONE_CARD = 12
        const val HIT_FAN_SEG = 13
        const val HIT_SHOT_TARGET = 14
        const val HIT_COPY_SWITCH = 15
        const val HIT_REC_TARGET = 16
        const val HIT_REC_FPS = 17
        const val HIT_REC_INTERNAL = 18
        const val HIT_REC_MIC = 19
        const val HIT_REC_START = 20
        const val HIT_REC_DONE = 21
        const val HIT_CAL_SLIDER = 22
        const val HIT_CAL_RESET = 23
        const val HIT_CAL_DONE = 24
        /** 「取消全选」→ 清空本次清理勾选（与 [HIT_SELECT_ALL] 区分）。 */
        const val HIT_SELECT_NONE = 25

        val FAN_VALUES = intArrayOf(0, 1, 4, 5)
        val REC_FPS_VALUES = intArrayOf(60, 30)

        private fun padOf(type: Int): Float = when (type) {
            SHEET_SHOT, SHEET_RECORD -> PAD_NARROW
            else -> PAD_WIDE
        }

        private fun cardWidth(type: Int): Float = when (type) {
            SHEET_MEM -> MEM_W
            SHEET_THERMAL -> THERMAL_W
            SHEET_WIFI, SHEET_BT -> CONN_W
            SHEET_SHOT -> SHOT_W
            SHEET_RECORD -> REC_W
            SHEET_CAL -> CAL_W
            else -> 0f
        }

        private fun cardHeight(type: Int): Float = when (type) {
            SHEET_MEM -> MEM_H
            SHEET_THERMAL -> THERMAL_H
            SHEET_WIFI, SHEET_BT -> CONN_H
            SHEET_SHOT -> SHOT_H
            SHEET_RECORD -> REC_H
            SHEET_CAL -> CAL_H
            else -> 0f
        }

        /** 滑杆触点比例 0..1（矩形零宽时返回 0，不产生 NaN）。 */
        fun sliderRatio(rect: BRect, x: Float): Float {
            val wd = rect.width()
            if (wd <= 0f) return 0f
            return ((x - rect.left) / wd).coerceIn(0f, 1f)
        }

        fun titleOf(type: Int): String = when (type) {
            SHEET_MEM -> "内存与运行中应用"
            SHEET_THERMAL -> "温度与散热"
            SHEET_WIFI -> "Wi-Fi"
            SHEET_BT -> "蓝牙"
            SHEET_SHOT -> "双屏截屏"
            SHEET_RECORD -> "录屏设置"
            SHEET_CAL -> "双屏显示校准"
            else -> ""
        }

        /**
         * 固定副标题（Wi-Fi / 蓝牙的副标题是动态状态，由画笔按 [com.sour.duoglide.core.system.SystemState] 拼装）。
         */
        fun subtitleOf(type: Int): String = when (type) {
            SHEET_MEM -> "点卡片选择本次清理 · 点锁图标设为免清理白名单"
            SHEET_THERMAL -> "实时读取热区，联动风扇档位"
            SHEET_SHOT -> "通过 Shizuku screencap 抓取并保存至 Pictures/DuoGlide"
            SHEET_RECORD -> "录制参数仅保存于本机"
            SHEET_CAL -> "独立调节双屏色温与全局饱和度"
            else -> ""
        }

        val SHOT_TARGET_LABELS = arrayOf("仅上屏", "仅下屏", "双屏拼接")
        /** 与 [com.sour.duoglide.core.system.SystemState.recordTarget] 同序（0 拼接 / 1 上屏 / 2 下屏）。 */
        val REC_TARGET_LABELS = arrayOf("双屏拼接", "仅上屏", "仅下屏")
        val REC_FPS_LABELS = arrayOf("60 fps", "30 fps")
    /** 四张热区卡：CPU 核心 / GPU 图形核心 / 电池电芯 / 机身握持面（顺序即数据顺序）。 */
    val ZONE_LABELS = arrayOf("CPU 核心", "GPU 图形核心", "电池电芯", "机身握持面")
    /** 风扇档位文案（索引语义与 [FAN_VALUES] 一一对应：0 关闭 / 1 安静 / 4 智能 / 5 强冷）。 */
    val FAN_LABELS = arrayOf("关闭", "安静", "智能", "强冷")
        /** 滑块文案：索引语义与绘制 / 手势层完全一致（0/1 色温，2/3 饱和度）。 */
        val CAL_LABELS = arrayOf("上屏色温", "下屏色温", "上屏饱和度", "下屏饱和度")
        val CAL_GROUP_LABELS = arrayOf("上屏显示", "下屏显示")
        val REC_GROUP_LABELS = arrayOf("画面与帧率", "声音")
    }
}
