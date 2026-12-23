package com.sour.duoglide.core.layout


/**
 * 通知列表页（页 2）布局度量（设计像素 1280×960，方向 B · 钛银仪表，顶栏 y 0..88 由公共顶栏负责）。
 * 头部：NOTIFICATION FEED / 通知中心 + 计数 + 全部清除；内容：卡片列表 / 空态 / 权限引导态。
 */
class NotifsLayout {

    var w = 1280f; private set
    var h = 960f; private set
    var mode = MODE_LIST; private set
    var count = 0; private set
    var countText = "0 条"; private set

    var bodyL = 26f; private set
    var bodyR = 1254f; private set
    var bodyTop = 191f; private set
    var bodyBottom = 940f; private set
    var maxScroll = 0f; private set

    val clearAll = BRect()
    val countChip = BRect()
    var titleX = 0f; private set
    var titleBaseline = 0f; private set
    var eyebrowBaseline = 0f; private set
    var dividerY = 0f; private set

    val cards = ArrayList<BRect>(16)

    /* 空态 / 权限引导态（居中） */
    val emptyIcon = BRect()
    var emptyTitleBaseline = 0f; private set
    var emptyPText = ""; private set
    var emptyPBaseline = 0f; private set
    val grant = BRect()
    val centerX: Float get() = (bodyL + bodyR) / 2f

    fun build(w: Float, h: Float, mode: Int, count: Int, countText: String, measure: (String, Float, Int) -> Float) {
        this.w = w
        this.h = h
        this.mode = mode
        this.count = count.coerceAtLeast(0)
        this.countText = countText
        bodyL = 26f
        bodyR = w - 26f
        bodyBottom = h - 20f

        val headTop = TopbarLayout.HEIGHT + 14f
        eyebrowBaseline = headTop + 14f
        titleX = bodyL
        titleBaseline = headTop + 60f
        dividerY = headTop + 78f
        bodyTop = dividerY + 14f

        val titleW = measure("通知中心", 46f, ConsoleLayout.FONT_SANS_BOLD)
        val chipW = measure(countText, 21f, ConsoleLayout.FONT_MONO_BOLD) + 28f
        val chipH = 42f
        val chipTop = titleBaseline - 42f
        countChip.set(titleX + titleW + 16f, chipTop, titleX + titleW + 16f + chipW, chipTop + chipH)

        val clearW = measure("全部清除", 24f, ConsoleLayout.FONT_SANS_BOLD) + 48f
        clearAll.set(bodyR - clearW, headTop + 4f, bodyR, headTop + 4f + 64f)

        cards.clear()
        if (mode == MODE_LIST) {
            val top = bodyTop
            for (i in 0 until this.count) {
                val t = top + i * (CARD_H + CARD_GAP)
                cards.add(BRect(bodyL, t, bodyR, t + CARD_H))
            }
            val contentBottom = if (this.count == 0) top else top + this.count * CARD_H + (this.count - 1) * CARD_GAP
            maxScroll = (contentBottom + 16f - bodyBottom).coerceAtLeast(0f)
        } else {
            maxScroll = 0f
            val bodyH = bodyBottom - bodyTop
            val cx = centerX
            val totalH = if (mode == MODE_PERMISSION) 376f else 300f
            var y = bodyTop + (bodyH - totalH) / 2f
            emptyIcon.set(cx - 68f, y, cx + 68f, y + 136f)
            y += 136f + 24f
            emptyTitleBaseline = y + 38f
            y += 48f + 14f
            emptyPBaseline = y + 25f
            emptyPText = if (mode == MODE_PERMISSION) "显示与清除通知需要通知使用权。数据只在本机处理，不联网、不上传。"
            else "清除通知或开启勿扰后，新消息会出现在这里。"
            if (mode == MODE_PERMISSION) {
                val bw = measure("授予权限", 26f, ConsoleLayout.FONT_SANS_BOLD) + 72f
                val by = emptyPBaseline + 38f
                grant.set(cx - bw / 2f, by, cx + bw / 2f, by + 72f)
            }
        }
    }

    fun hitHeader(x: Float, y: Float, hit: ConsoleLayout.Hit): Boolean {
        hit.clear()
        if (mode == MODE_LIST && count > 0 && clearAll.contains(x, y)) {
            hit.kind = HIT_CLEAR_ALL
            return true
        }
        return false
    }

    fun hitBody(x: Float, yContent: Float, hit: ConsoleLayout.Hit): Boolean {
        hit.clear()
        if (mode == MODE_PERMISSION) {
            if (grant.contains(x, yContent)) { hit.kind = HIT_GRANT; return true }
            return false
        }
        if (mode != MODE_LIST) return false
        for (i in cards.indices) {
            val r = cards[i]
            if (r.contains(x, yContent)) {
                // 关闭按钮 64×64：卡片右侧内边距 18
                val dl = r.right - 18f - 64f
                val dt = r.top + (r.height() - 64f) / 2f
                if (x >= dl && x <= dl + 64f && yContent >= dt && yContent <= dt + 64f) {
                    hit.kind = HIT_DISMISS; hit.index = i
                } else {
                    hit.kind = HIT_CARD; hit.index = i
                }
                return true
            }
        }
        return false
    }

    companion object {
        const val MODE_LIST = 0
        const val MODE_EMPTY = 1
        const val MODE_PERMISSION = 2

        const val CARD_H = 134f
        const val CARD_GAP = 12f

        const val HIT_BACK = 1
        const val HIT_CLEAR_ALL = 2
        const val HIT_CLOSE = 3
        const val HIT_CARD = 4
        const val HIT_DISMISS = 5
        const val HIT_GRANT = 6
    }
}
