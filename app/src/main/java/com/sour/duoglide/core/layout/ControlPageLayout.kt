package com.sour.duoglide.core.layout

/**
 * 页 2 · 全部控制布局（1280×960 设计坐标，内容区 x 36..1244 / y 106..932，**一屏不滚动**）。
 *
 * 视觉真源：`原型/性能检测台/index.html` 的 `#view-control`（`.control-layout` 两列网格 +
 * `.ctrl-left` 三卡 + `.ctrl-right` 快捷开关 / 工具网格），全部数值由 CSS 直接换算而来：
 *
 * ```
 * ┌──────────────────────┬──────────────────────────────────────────────┐
 * │ 亮度  106..360 (254)  │ 快捷开关 106..500（394 = 32 头 + 12 + 164     │
 * │ 音量  376..688 (312)  │                   + 14 + 172）               │
 * │ 媒体  704..932 (228)  ├──────────────────────────────────────────────┤
 * │                      │ 实用工具 520..932（412 = 32 头 + 12 + 2×177） │
 * └──────────────────────┴──────────────────────────────────────────────┘
 * ```
 *
 * 左列 456 / 间距 20 / 右列 732；左列卡间距 16（254+16+312+16+228 = 826）。
 *
 * ### 快捷磁贴的 index 契约（必须与 GestureController.onQuickTile 一致）
 * `quickTiles[i]` 的**下标即功能**：0 Wi-Fi / 1 蓝牙 / 2 勿扰 / 3 飞行 / 4 自动旋转 /
 * 5 焦点锁定 / 6 双屏模式。CSS 里第二行的**视觉顺序**是 双屏 → 焦点 → 旋转，
 * 因此矩形按下标回填：`[6]` 给最左格、`[5]` 中间、`[4]` 最右，绘制顺序自然正确，
 * 而 `HIT_QUICK_TILE index` 语义完全不变。
 *
 * ### 工具磁贴契约
 * `toolTiles[i]`：0 截屏 / 1 录屏设置 / 2 显示校准 / 3 触控板 / 4 软键盘 / 5 最近任务 /
 * 6 应用抽屉 / 7 设置（与 `GestureController.onToolTile` 一致）。
 *
 * 所有触控热区 ≥ 44px：滑杆 54、频道切换 44、静音 46、路由 46、媒体键 48×44 / 58、
 * 磁贴 164 / 172 / 177。
 */
class ControlPageLayout {

    var w = 1280f
        private set
    var h = 960f
        private set

    /* ============================== 左栏 · 亮度卡 ============================== */

    val briCard = BRect()
    val briIcon = BRect()
    var briTitleX = 0f
        private set
    var briTitleBaseline = 0f
        private set

    /** 双屏 / 上屏 / 下屏三颗胶囊按钮（高 44）。 */
    val briChannels = Array(3) { BRect() }

    /** `.chan-group` 药丸容器（surfaceContainer 底 + padding 3 + gap 3）。 */
    val briChanGroup = BRect()

    var briValueX = 0f
        private set
    var briValueBaseline = 0f
        private set

    /** 兼容字段：描述文本的左起点（现按 [briDescRight] 右对齐绘制）。 */
    var briDescX = 0f
        private set

    /** `.slider-desc` 的右边界（右对齐）。 */
    var briDescRight = 0f
        private set
    var briDescBaseline = 0f
        private set

    /** 粗胶囊滑杆：54 高交互区，内部 46 高轨道（上下各让 4px 给 52 高手柄）。 */
    val briSlider = BRect()

    /**
     * 兼容字段（零尺寸）：设计稿亮度卡**没有**「屏幕校准」按钮，校准入口已并入右栏
     * 工具卡「显示校准」（[TOOL_CAL]）。`HIT_CAL_BTN` 常量与 GestureController 分支保留。
     */
    val calBtn = BRect()

    /* ============================== 左栏 · 音量卡 ============================== */

    val volCard = BRect()
    val volIcon = BRect()
    var volTitleX = 0f
        private set
    var volTitleBaseline = 0f
        private set

    /** 主屏 / 下屏（高 44）。 */
    val volChannels = Array(2) { BRect() }

    /** `.chan-group` 药丸容器（紧贴静音键左侧，间距 6）。 */
    val volChanGroup = BRect()

    /** 静音圆钮 46×46（`.mute-circle`）。 */
    val muteBtn = BRect()

    var volValueX = 0f
        private set
    var volValueBaseline = 0f
        private set
    var volDescX = 0f
        private set
    var volDescRight = 0f
        private set
    var volDescBaseline = 0f
        private set

    /** 粗胶囊滑杆：54 高交互区（46 高轨道居中）。 */
    val volSlider = BRect()

    var routeLabelX = 0f
        private set
    var routeLabelBaseline = 0f
        private set

    /** `.route-row` 顶部 1px 分隔线的 y（`border-top`）。 */
    var routeDividerY = 0f
        private set

    /** 自动 / 扬声器 / 蓝牙（高 46，三等分，gap 4）。 */
    val audioRoutes = Array(3) { BRect() }

    /* ============================== 左栏 · 媒体卡 ============================== */

    val mediaCard = BRect()

    /** 62×62 圆角 18 封面块（`.media-art`）。 */
    val mediaArt = BRect()

    var mediaTextX = 0f
        private set

    /** 标题 / 艺术家可用右边界（播放键左侧 − 14）。 */
    var mediaTextRight = 0f
        private set
    var mediaTitleBaseline = 0f
        private set
    var mediaArtistBaseline = 0f
        private set

    /** 右上角播放 / 暂停键 58×58（`.media-play`，暂停时形变为正圆）。 */
    val mediaPlay = BRect()

    var mediaTimeBaseline = 0f
        private set
    var mediaPosX = 0f
        private set
    var mediaDurRight = 0f
        private set

    /** 8 高进度轨道（`.media-track`）。 */
    val mediaTrack = BRect()

    /** 44 高拖动热区（垂直覆盖轨道，供 GestureController 换算比例）。 */
    val mediaSeekBar = BRect()

    /** 底部左侧 `上一首` / `下一首`，48×44，间距 8。 */
    val mediaPrev = BRect()
    val mediaNext = BRect()

    var mediaSrcRight = 0f
        private set
    var mediaSrcBaseline = 0f
        private set

    /* ============================== 右栏 · 快捷开关 ============================== */

    var quickTitleX = 0f
        private set
    var quickTitleBaseline = 0f
        private set

    /** 兼容字段：hint 的左起点（现按 [quickHintRight] 右对齐绘制）。 */
    var quickHintX = 0f
        private set
    var quickHintRight = 0f
        private set

    /** 7 张快捷磁贴：0..3 第一行（4 等分），4..6 第二行（3 等分，视觉序 6/5/4）。 */
    val quickTiles = Array(7) { BRect() }

    var toolsTitleX = 0f
        private set
    var toolsTitleBaseline = 0f
        private set
    var toolsHintX = 0f
        private set
    var toolsHintRight = 0f
        private set

    /** 8 张工具磁贴（2 行 × 4 列）。 */
    val toolTiles = Array(8) { BRect() }

    /* ================================ 构建 ================================ */

    fun build(w: Float = 1280f, h: Float = 960f) {
        this.w = w
        this.h = h
        val leftL = PAD
        val leftR = leftL + LEFT_W
        val rightL = leftR + COL_GAP
        val rightR = w - PAD
        val inL = leftL + CARD_PAD
        val inR = leftR - CARD_PAD

        /* ------------------------------ 亮度卡 ------------------------------ */
        briCard.set(leftL, TOP, leftR, TOP + BRI_H)
        val briHeadCy = briCard.top + CARD_PAD_Y + HEAD_H * 0.5f
        briIcon.set(inL, briHeadCy - ICON * 0.5f, inL + ICON, briHeadCy + ICON * 0.5f)
        briTitleX = inL + ICON + HEAD_GAP
        briTitleBaseline = briHeadCy + BASE_22

        // 右上角 `.chan-group`：3 × 68 + 2 × 3 间距 + 3 × 2 内边距 = 216
        val briGroupW = 3f * CHAN_BTN_W + 2f * CHAN_GAP + 2f * CHAN_PAD
        briChanGroup.set(
            inR - briGroupW, briHeadCy - CHAN_GROUP_H * 0.5f,
            inR, briHeadCy + CHAN_GROUP_H * 0.5f,
        )
        for (i in 0 until 3) {
            val l = briChanGroup.left + CHAN_PAD + i * (CHAN_BTN_W + CHAN_GAP)
            briChannels[i].set(
                l, briChanGroup.top + CHAN_PAD,
                l + CHAN_BTN_W, briChanGroup.top + CHAN_PAD + CHAN_BTN_H,
            )
        }

        // 数值行：margin-top 12，高 68，基线对齐
        val briRowTop = briCard.top + CARD_PAD_Y + HEAD_H + VAL_GAP
        briValueX = inL
        briValueBaseline = briRowTop + VAL_BASELINE
        briDescX = inL + 88f
        briDescRight = inR
        briDescBaseline = briValueBaseline

        // 滑杆 margin-top:auto → 贴卡内底边
        briSlider.set(inL, briCard.bottom - CARD_PAD_Y - SLIDER_H, inR, briCard.bottom - CARD_PAD_Y)
        calBtn.set(0f, 0f, 0f, 0f)

        /* ------------------------------ 音量卡 ------------------------------ */
        volCard.set(leftL, VOL_TOP, leftR, VOL_TOP + VOL_H)
        val volHeadCy = volCard.top + CARD_PAD_Y + HEAD_H * 0.5f
        volIcon.set(inL, volHeadCy - ICON * 0.5f, inL + ICON, volHeadCy + ICON * 0.5f)
        volTitleX = inL + ICON + HEAD_GAP
        volTitleBaseline = volHeadCy + BASE_22

        // 静音圆钮贴右，频道组在其左 6px（`.mute-circle { margin-left: 6px }`）
        muteBtn.set(inR - MUTE, volHeadCy - MUTE * 0.5f, inR, volHeadCy + MUTE * 0.5f)
        val volGroupW = 2f * CHAN_BTN_W + CHAN_GAP + 2f * CHAN_PAD
        val volGroupR = muteBtn.left - 6f
        volChanGroup.set(
            volGroupR - volGroupW, volHeadCy - CHAN_GROUP_H * 0.5f,
            volGroupR, volHeadCy + CHAN_GROUP_H * 0.5f,
        )
        for (i in 0 until 2) {
            val l = volChanGroup.left + CHAN_PAD + i * (CHAN_BTN_W + CHAN_GAP)
            volChannels[i].set(
                l, volChanGroup.top + CHAN_PAD,
                l + CHAN_BTN_W, volChanGroup.top + CHAN_PAD + CHAN_BTN_H,
            )
        }

        val volRowTop = volCard.top + CARD_PAD_Y + HEAD_H + VAL_GAP
        volValueX = inL
        volValueBaseline = volRowTop + VAL_BASELINE
        volDescX = inL + 88f
        volDescRight = inR
        volDescBaseline = volValueBaseline

        // 滑杆同样 margin-top:auto，但下方还有 16 间距 + 14 内边距 + 46 按钮的路由行
        // 路由行 border-box 顶 = 卡内底 − 60；分隔线就画在这条顶边上
        val routeDivider = volCard.bottom - CARD_PAD_Y - ROUTE_BLOCK_H
        routeDividerY = routeDivider
        volSlider.set(
            inL, routeDivider - ROUTE_MARGIN - SLIDER_H,
            inR, routeDivider - ROUTE_MARGIN,
        )

        val routeTop = routeDivider + ROUTE_PAD
        routeLabelX = inL
        routeLabelBaseline = (routeTop + routeTop + ROUTE_BTN_H) * 0.5f + 7f
        val segL = inL + ROUTE_LABEL_W + ROUTE_LABEL_GAP
        val routeW = (inR - segL - 2f * ROUTE_GAP) / 3f
        for (i in 0 until 3) {
            val l = segL + i * (routeW + ROUTE_GAP)
            audioRoutes[i].set(l, routeTop, l + routeW, routeTop + ROUTE_BTN_H)
        }

        /* ------------------------------ 媒体卡 ------------------------------ */
        mediaCard.set(leftL, MEDIA_TOP, leftR, MEDIA_TOP + MEDIA_H)
        val meInL = leftL + MEDIA_PAD_X
        val meInR = leftR - MEDIA_PAD_X
        mediaArt.set(meInL, mediaCard.top + MEDIA_PAD_Y, meInL + ART, mediaCard.top + MEDIA_PAD_Y + ART)
        mediaTextX = meInL + ART + ART_GAP
        mediaPlay.set(meInR - PLAY, mediaCard.top + MEDIA_PAD_Y + (ART - PLAY) * 0.5f, meInR, mediaCard.top + MEDIA_PAD_Y + (ART - PLAY) * 0.5f + PLAY)
        mediaTextRight = mediaPlay.left - ART_GAP

        // 三段 space-between：62 + 28 + 44 = 134，余 54 均分给两条 27 的间隙
        val meInnerH = MEDIA_H - 2f * MEDIA_PAD_Y
        val meFree = meInnerH - (ART + TIME_LINE + SKIP_H)
        val meGap = if (meFree > 0f) meFree * 0.5f else 0f
        val meTopRowTop = mediaCard.top + MEDIA_PAD_Y
        val titleTop = meTopRowTop + (ART - (TITLE_LINE + SUB_LINE)) * 0.5f
        mediaTitleBaseline = titleTop + BASE_22_IN_LINE
        mediaArtistBaseline = titleTop + TITLE_LINE + BASE_20_IN_LINE

        val progTop = meTopRowTop + ART + meGap
        mediaTimeBaseline = progTop + (TIME_LINE - TEXT_20_H) * 0.5f + ASCENT_20
        mediaPosX = meInL
        mediaDurRight = meInR
        val trackCy = progTop + TIME_LINE * 0.5f
        val trackL = meInL + TIME_W + TIME_GAP
        val trackR = meInR - TIME_W - TIME_GAP
        mediaTrack.set(trackL, trackCy - TRACK_H * 0.5f, trackR, trackCy + TRACK_H * 0.5f)
        mediaSeekBar.set(trackL, trackCy - SEEK_H * 0.5f, trackR, trackCy + SEEK_H * 0.5f)

        val ctrlTop = progTop + TIME_LINE + meGap
        mediaPrev.set(meInL, ctrlTop, meInL + SKIP_W, ctrlTop + SKIP_H)
        mediaNext.set(meInL + SKIP_W + SKIP_GAP, ctrlTop, meInL + 2f * SKIP_W + SKIP_GAP, ctrlTop + SKIP_H)
        mediaSrcRight = meInR
        mediaSrcBaseline = ctrlTop + SKIP_H * 0.5f + 7f

        /* ----------------------------- 快捷开关区 ----------------------------- */
        quickTitleX = rightL
        quickTitleBaseline = QUICK_TOP + BLOCK_HEAD_BASE
        quickHintX = rightL
        quickHintRight = rightR

        val rightW = rightR - rightL
        val tileW4 = (rightW - 3f * TILE_GAP) / 4f
        for (i in 0 until 4) {
            val l = rightL + i * (tileW4 + TILE_GAP)
            quickTiles[i].set(l, QUICK_ROW1_TOP, l + tileW4, QUICK_ROW1_TOP + QUICK_ROW1_H)
        }
        // 第二行视觉顺序：双屏(6) → 焦点(5) → 自动旋转(4)，矩形按下标回填
        val tileW3 = (rightW - 2f * TILE_GAP) / 3f
        for (k in 0 until 3) {
            val idx = QUICK_ROW2_ORDER[k]
            val l = rightL + k * (tileW3 + TILE_GAP)
            quickTiles[idx].set(l, QUICK_ROW2_TOP, l + tileW3, QUICK_ROW2_TOP + QUICK_ROW2_H)
        }

        /* ----------------------------- 实用工具区 ----------------------------- */
        toolsTitleX = rightL
        toolsTitleBaseline = TOOLS_TOP + BLOCK_HEAD_BASE
        toolsHintX = rightL
        toolsHintRight = rightR
        for (row in 0 until 2) {
            val t = TOOLS_GRID_TOP + row * (TOOL_ROW_H + TILE_GAP)
            for (col in 0 until 4) {
                val l = rightL + col * (tileW4 + TILE_GAP)
                toolTiles[row * 4 + col].set(l, t, l + tileW4, t + TOOL_ROW_H)
            }
        }
    }

    /* ================================ 命中 ================================ */

    /**
     * 统一命中。滑杆返回的 `value` 是按当前触点换算出的百分比（0..100），
     * 具体比例请用 [sliderRatio] 计算，避免二次取整误差。
     */
    fun hitTest(x: Float, y: Float, out: Hit): Boolean {
        out.clear()
        for (i in 0 until 3) {
            if (briChannels[i].contains(x, y)) {
                out.set(HIT_BRI_CHANNEL, i, i)
                return true
            }
        }
        if (briSlider.contains(x, y)) {
            out.set(HIT_BRI_SLIDER, 0, (sliderRatio(briSlider, x) * 100f).toInt())
            return true
        }
        for (i in 0 until 2) {
            if (volChannels[i].contains(x, y)) {
                out.set(HIT_VOL_CHANNEL, i, i)
                return true
            }
        }
        if (muteBtn.contains(x, y)) {
            out.set(HIT_MUTE, 0, 0)
            return true
        }
        if (volSlider.contains(x, y)) {
            out.set(HIT_VOL_SLIDER, 0, (sliderRatio(volSlider, x) * 100f).toInt())
            return true
        }
        for (i in 0 until 3) {
            if (audioRoutes[i].contains(x, y)) {
                out.set(HIT_AUDIO_ROUTE, i, i)
                return true
            }
        }
        // 播放键在媒体卡右上，先于其它媒体块判定
        if (mediaPlay.contains(x, y)) {
            out.set(HIT_MEDIA_PLAY, 1, 1)
            return true
        }
        if (mediaPrev.contains(x, y)) {
            out.set(HIT_MEDIA_PREV, 0, 0)
            return true
        }
        if (mediaNext.contains(x, y)) {
            out.set(HIT_MEDIA_NEXT, 2, 2)
            return true
        }
        if (mediaSeekBar.contains(x, y)) {
            out.set(HIT_MEDIA_SEEK, 0, (sliderRatio(mediaSeekBar, x) * 100f).toInt())
            return true
        }
        for (i in 0 until 7) {
            if (quickTiles[i].contains(x, y)) {
                out.set(HIT_QUICK_TILE, i, i)
                return true
            }
        }
        for (i in 0 until 8) {
            if (toolTiles[i].contains(x, y)) {
                out.set(HIT_TOOL_TILE, i, i)
                return true
            }
        }
        return false
    }

    companion object {
        /* -------------------------------- 网格 -------------------------------- */
        const val PAD = 36f
        /** 内容区顶：设计稿 18(舞台 padding) + 72(顶栏) + 16(间距) = 106。 */
        const val TOP = 106f
        const val LEFT_W = 456f
        const val COL_GAP = 20f
        const val CARD_PAD = 24f
        const val CARD_PAD_Y = 20f
        const val HEAD_H = 50f
        const val HEAD_GAP = 12f
        const val ICON = 48f

        /* ------------------------------ 频道切换 ------------------------------ */
        const val CHAN_BTN_H = 48f
        /** 两颗汉字 @20px = 40 + 左右 padding 28。 */
        const val CHAN_BTN_W = 70f
        const val CHAN_GAP = 3f
        const val CHAN_PAD = 3f
        const val CHAN_GROUP_H = CHAN_BTN_H + 2f * CHAN_PAD
        const val MUTE = 50f
        const val VAL_GAP = 12f
        const val VAL_BASELINE = 55f

        /* -------------------------------- 滑杆 -------------------------------- */
        /** `.m3-slider` 高 54（含 52 高手柄），内部轨道 46。 */
        const val SLIDER_H = 54f
        const val SLIDER_TRACK_H = 46f

        /* ------------------------------ 音频路由 ------------------------------ */
        const val ROUTE_MARGIN = 16f
        const val ROUTE_PAD = 14f
        const val ROUTE_BTN_H = 50f
        const val ROUTE_BLOCK_H = ROUTE_PAD + ROUTE_BTN_H
        const val ROUTE_GAP = 4f
        /** 「音频输出」4 颗汉字 @20px。 */
        const val ROUTE_LABEL_W = 80f
        const val ROUTE_LABEL_GAP = 12f

        /* -------------------------------- 卡片 -------------------------------- */
        const val BRI_H = 254f
        const val VOL_TOP = 376f
        const val VOL_H = 312f
        const val MEDIA_TOP = 704f
        const val MEDIA_H = 228f

        /* -------------------------------- 媒体 -------------------------------- */
        const val MEDIA_PAD_X = 22f
        const val MEDIA_PAD_Y = 20f
        const val ART = 62f
        const val ART_GAP = 14f
        const val PLAY = 62f
        const val SKIP_W = 52f
        const val SKIP_H = 48f
        const val SKIP_GAP = 8f
        /** mono 20px 4 字符（`1:42`）≈ 48，两侧各留 12 间距给时间文本。 */
        const val TIME_W = 48f
        const val TIME_GAP = 12f
        const val TRACK_H = 8f
        const val SEEK_H = 44f

        /* ------------------------------ 右栏区块 ------------------------------ */
        const val QUICK_TOP = 106f
        const val BLOCK_HEAD_H = 32f
        /** 32 高 block-head 内 26px/1.2 文本的基线。 */
        const val BLOCK_HEAD_BASE = 25f
        const val QUICK_ROW1_TOP = 150f
        const val QUICK_ROW1_H = 164f
        const val QUICK_ROW2_TOP = 328f
        const val QUICK_ROW2_H = 172f
        const val TILE_GAP = 14f
        const val TOOLS_TOP = 520f
        const val TOOLS_GRID_TOP = 564f
        const val TOOL_ROW_H = 177f

        /* ------------------------------ 字号换算 ------------------------------ */
        const val BASE_22 = 8f          // 22px 大写居中偏移
        const val TITLE_LINE = 27.5f    // 22 × 1.25
        const val SUB_LINE = 25f        // 20 × 1.25
        const val TIME_LINE = 28f       // 20 × 1.4
        const val TEXT_20_H = 23.4f     // 20 × (0.927 + 0.244)
        const val ASCENT_20 = 18.5f
        const val BASE_22_IN_LINE = 21.7f
        const val BASE_20_IN_LINE = 19.7f

        /* ------------------------------- 命中种类 ------------------------------- */
        const val HIT_NONE = 0
        const val HIT_BRI_CHANNEL = 1
        const val HIT_BRI_SLIDER = 2

        /** 保留：校准入口现由 [TOOL_CAL] 承担，本页不再产生该命中。 */
        const val HIT_CAL_BTN = 3
        const val HIT_VOL_CHANNEL = 4
        const val HIT_VOL_SLIDER = 5
        const val HIT_MUTE = 6
        const val HIT_AUDIO_ROUTE = 7
        const val HIT_MEDIA_PREV = 8
        const val HIT_MEDIA_PLAY = 9
        const val HIT_MEDIA_NEXT = 10
        const val HIT_MEDIA_SEEK = 11
        const val HIT_QUICK_TILE = 12
        const val HIT_TOOL_TILE = 13

        /** 滑杆触点比例 0..1（矩形零宽时返回 0，不产生 NaN）。 */
        fun sliderRatio(rect: BRect, x: Float): Float {
            val wd = rect.width()
            if (wd <= 0f) return 0f
            return ((x - rect.left) / wd).coerceIn(0f, 1f)
        }

        val BRI_CHANNEL_LABELS = arrayOf("双屏", "上屏", "下屏")
        val VOL_CHANNEL_LABELS = arrayOf("主屏", "下屏")
        val AUDIO_ROUTE_LABELS = arrayOf("自动", "扬声器", "蓝牙")

        /** 下标 = 功能下标；第二行**视觉**顺序见 [QUICK_ROW2_ORDER]。 */
        val QUICK_TILE_TITLES = arrayOf("Wi-Fi", "蓝牙", "勿扰", "飞行模式", "自动旋转", "焦点锁定", "双屏模式")

        /** 第二行从左到右的功能下标：双屏 → 焦点 → 自动旋转。 */
        val QUICK_ROW2_ORDER = intArrayOf(6, 5, 4)

        val TOOL_TILE_TITLES = arrayOf(
            "截屏", "录屏设置", "显示校准", "触控板", "软键盘", "最近任务", "应用抽屉", "设置",
        )

        /** Wi-Fi / 蓝牙磁贴点击后打开弹层，其余为开关。 */
        const val QUICK_TILE_WIFI = 0
        const val QUICK_TILE_BT = 1
        const val QUICK_TILE_DND = 2
        const val QUICK_TILE_AIRPLANE = 3
        const val QUICK_TILE_ROTATE = 4
        const val QUICK_TILE_FOCUS = 5
        const val QUICK_TILE_DUAL = 6

        const val TOOL_SHOT = 0
        const val TOOL_RECORD = 1
        const val TOOL_CAL = 2
        const val TOOL_TOUCHPAD = 3
        const val TOOL_KEYBOARD = 4
        const val TOOL_RECENTS = 5
        const val TOOL_DRAWER = 6
        const val TOOL_SETTINGS = 7
    }
}
