package com.sour.duoglide.overlay

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import com.sour.duoglide.core.layout.UtilityLayout

/**
 * 实用工具页自绘（方向 B · 钛银仪表，对应 `DuoGlide-实用工具.html`）：
 * - 触控板：炭黑大触控板 + 左键/右键 + 指针速度/自然滚动/点击反馈 + 手势映射
 * - 键盘：OLED 输入读数 + 5 行 12 列 QWERTY 键盘 + 方向键/空格/回车
 */
class UtilityPainter {

    val layout = UtilityLayout()
    private var builtW = -1f
    private var builtH = -1f
    private var builtTab = -1

    private val clipPath = Path()
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pairs = ArrayList<Pair<String, Int>>(3)
    private val rects = ArrayList<RectF>(3)
    private val segPool = Array(3) { RectF() }
    private val container = RectF()
    private val tmpRect = RectF()

    init {
        val bmp = Bitmap.createBitmap(26, 26, Bitmap.Config.ARGB_8888)
        val bc = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = 0x14FFFFFF
        bc.drawCircle(13f, 13f, 1.1f, p)
        dotPaint.shader = BitmapShader(bmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
    }

    fun ensureLayout(w: Float, h: Float, tab: Int) {
        if (w == builtW && h == builtH && tab == builtTab) return
        builtW = w
        builtH = h
        builtTab = tab
        layout.build(w, h, tab) { s, size, font ->
            if (font == UtilityLayout.FONT_SANS_BOLD) BTheme.measure(s, size, BTheme.tfSansBold) else BTheme.measure(s, size, BTheme.tfSans)
        }
    }

    fun draw(c: Canvas, ui: PanelUiState) {
        val w = layout.w
        val h = layout.h
        BTheme.drawLightSurface(c, 0f, 0f, w, h)
        drawHeader(c, ui)
        if (layout.tab == 0) drawPad(c, ui) else drawKeyboard(c, ui)
        drawHint(c, layout.tab)
    }

    /* ======================= 页头 ======================= */

    private fun drawHeader(c: Canvas, ui: PanelUiState) {
        val l = layout.bodyL
        BTheme.drawText(c, "UTILITY DECK", l, layout.eyebrowBaseline, 15f, BTheme.INK_2, BTheme.tfMono, letterSpacing = 0.18f)
        BTheme.drawText(c, "实用工具", l, layout.titleBaseline, 46f, BTheme.INK, BTheme.tfSansBold)
        BTheme.drawText(c, "触控板控制上屏鼠标 · 自制键盘直输上屏", l, layout.subBaseline, 23f, BTheme.INK_2, BTheme.tfSans)

        val icons = intArrayOf(Icons.MOUSE, Icons.KEYBOARD)
        val labels = arrayOf("触控板", "键盘")
        for (i in 0 until 2) {
            val r = layout.tabs[i]
            val active = i == ui.utilTab
            val pressed = ui.utilPressedKind == 1 && ui.utilPressedIndex == i
            if (active) {
                BTheme.drawDarkKey(c, r.left, r.top, r.right, r.bottom, 11f, primary = false, pressed = pressed)
            } else {
                BTheme.drawLightKey(c, r.left, r.top, r.right, r.bottom, 11f, pressed = pressed, strong = true)
            }
            val labelW = BTheme.measure(labels[i], 24f, BTheme.tfSansBold)
            val contentW = 24f + 10f + labelW
            val x = r.centerX() - contentW / 2f
            val cy = r.centerY() + (if (pressed) 2f else 0f)
            val fg = if (active) 0xFFF6F2E8.toInt() else BTheme.INK_2
            Icons.draw(c, icons[i], x + 12f, cy, 24f, if (active) BTheme.ACCENT_2 else BTheme.INK_2)
            BTheme.drawText(c, labels[i], x + 24f + 10f, cy + 8.5f, 24f, fg, BTheme.tfSansBold)
            if (active) {
                val ulL = (r.left + r.right) / 2f - labelW * 0.24f
                val ulR = (r.left + r.right) / 2f + labelW * 0.24f
                BTheme.fillRect(c, ulL, r.bottom - (if (pressed) 6f else 8f), ulR, r.bottom - (if (pressed) 3f else 5f), BTheme.ACCENT, 2f, 0.9f)
            }
        }
        BTheme.rule(c, layout.bodyL, layout.bodyR, layout.dividerY, BTheme.LINE_STRONG, 1.5f)
    }

    /* ======================= 触控板页 ======================= */

    private fun drawPad(c: Canvas, ui: PanelUiState) {
        val card = layout.padCard
        BTheme.drawDarkCard(c, card.left, card.top, card.right, card.bottom, 16f, glow = true)
        BTheme.drawCornerScrews(c, card.left, card.top, card.right, card.bottom, 15f, dark = true, size = 15f)

        BTheme.drawText(c, "TITANIUM TRACKPAD · UPPER SCREEN POINTER", card.left + 24f, layout.padHeadBaseline, 13f, 0xFF938F83.toInt(), BTheme.tfMonoBold, letterSpacing = 0.12f)
        val liveOn = ui.utilPadActive
        val liveText = "LIVE"
        val liveW = BTheme.measure(liveText, 14f, BTheme.tfMono, 0.12f)
        val liveRight = card.right - 24f
        BTheme.drawText(c, liveText, liveRight, layout.padHeadBaseline, 14f, 0xFFFF8E69.toInt(), BTheme.tfMono, Paint.Align.RIGHT, 0.12f, if (liveOn) 1f else 0.9f)
        val dotX = liveRight - liveW - 13f
        val dotY = layout.padHeadBaseline - 5f
        BTheme.fillRect(c, dotX - (if (liveOn) 7f else 6f), dotY - (if (liveOn) 7f else 6f), dotX + (if (liveOn) 7f else 6f), dotY + (if (liveOn) 7f else 6f), 0x40FF4B1F, 8f)
        BTheme.fillRect(c, dotX - 3.5f, dotY - 3.5f, dotX + 3.5f, dotY + 3.5f, BTheme.ACCENT, 3.5f)

        // 触控板表面
        val s = layout.padSurface
        clipPath.reset()
        clipPath.addRoundRect(s.left, s.top, s.right, s.bottom, 14f, 14f, Path.Direction.CW)
        c.save()
        c.clipPath(clipPath)
        BTheme.fillRect(c, s.left, s.top, s.right, s.bottom, 0xFF141410.toInt())
        BTheme.fillRect(c, s.left, s.top, s.right, s.top + (s.bottom - s.top) * 0.55f, 0xFF11110E.toInt(), 0f, 0.55f)
        c.drawRect(s.left, s.top, s.right, s.bottom, dotPaint)
        // 中心十字参考线
        val midX = s.centerX()
        val midY = s.centerY()
        BTheme.fillRect(c, midX - 0.5f, midY - 90f, midX + 0.5f, midY + 90f, 0xFFFFFFFF.toInt(), 0f, 0.06f)
        BTheme.fillRect(c, midX - 90f, midY - 0.5f, midX + 90f, midY + 0.5f, 0xFFFFFFFF.toInt(), 0f, 0.06f)
        c.restore()

        BTheme.strokeRect(c, s.left, s.top, s.right, s.bottom, if (ui.utilPadActive) BTheme.ACCENT else 0xFF34332D.toInt(), 14f, if (ui.utilPadActive) 2f else 1.5f, if (ui.utilPadActive) 0.7f else 1f)
        if (ui.utilPadActive) {
            BTheme.strokeRect(c, s.left - 2f, s.top - 2f, s.right + 2f, s.bottom + 2f, BTheme.ACCENT, 16f, 3f, 0.16f)
        }

        // 四角橙色 L 角标
        val cor = 26f
        val ins = 14f
        val cc = 0x80FF4B1F.toInt()
        // TL
        BTheme.rule(c, s.left + ins, s.left + ins + cor, s.top + ins, cc, 2f)
        BTheme.fillRect(c, s.left + ins, s.top + ins, s.left + ins + 2f, s.top + ins + cor, cc)
        // TR
        BTheme.rule(c, s.right - ins - cor, s.right - ins, s.top + ins, cc, 2f)
        BTheme.fillRect(c, s.right - ins - 2f, s.top + ins, s.right - ins, s.top + ins + cor, cc)
        // BL
        BTheme.rule(c, s.left + ins, s.left + ins + cor, s.bottom - ins, cc, 2f)
        BTheme.fillRect(c, s.left + ins, s.bottom - ins - cor, s.left + ins + 2f, s.bottom - ins, cc)
        // BR
        BTheme.rule(c, s.right - ins - cor, s.right - ins, s.bottom - ins, cc, 2f)
        BTheme.fillRect(c, s.right - ins - 2f, s.bottom - ins - cor, s.right - ins, s.bottom - ins, cc)

        // 中心提示（触摸时淡化）
        val centerAlpha = if (ui.utilPadActive) 0.35f else 1f
        val boxSize = 78f
        val bx = midX - boxSize / 2f
        val by = midY - 82f
        BTheme.fillRect(c, bx, by, bx + boxSize, by + boxSize, 0xFF20201B.toInt(), 19f, centerAlpha)
        BTheme.strokeRect(c, bx, by, bx + boxSize, by + boxSize, 0xFF3D3C35.toInt(), 19f, 1.5f, centerAlpha)
        Icons.draw(c, Icons.MOUSE, midX, by + boxSize / 2f, 38f, BTheme.alpha(0xFFFF7A4D.toInt(), centerAlpha))
        BTheme.drawText(c, "在此滑动 · 移动上屏指针", midX, midY + 34f, 26f, 0xFFF2EFE6.toInt(), BTheme.tfSansBold, Paint.Align.CENTER, a = centerAlpha)
        BTheme.drawText(c, "单指点按 = 左键点击 · 双指滑动 = 滚轮", midX, midY + 64f, 16f, 0xFF938F83.toInt(), BTheme.tfMono, Paint.Align.CENTER, a = centerAlpha)

        // 点按波纹
        if (ui.utilPadRippleAnim < 1f) {
            val p = ui.utilPadRippleAnim.coerceIn(0f, 1f)
            val rad = 10f + 58f * p
            BTheme.setFill(BTheme.ACCENT, 0.16f * (1f - p))
            c.drawCircle(ui.utilPadRippleX, ui.utilPadRippleY, rad, BTheme.fill)
            BTheme.setStroke(BTheme.ACCENT_2, 2f, 0.9f * (1f - p))
            c.drawCircle(ui.utilPadRippleX, ui.utilPadRippleY, rad, BTheme.stroke)
        }

        // 底部提示行
        val fy = layout.padFootBaseline
        var fx = card.left + 24f
        fx += BTheme.iconLabel(c, -1, "", fx, fy, 0f, 15f, 0xFF9C978B.toInt(), 0f, BTheme.tfMono)
        fx = drawFootSpan(c, "单指点按", fx, fy, true)
        fx = drawFootSpan(c, " 左键", fx, fy, false) + 18f
        fx = drawFootSpan(c, "双指滑动", fx, fy, true)
        drawFootSpan(c, " 滚动", fx, fy, false)
        BTheme.drawText(c, "上屏 · 1920 × 1080", card.right - 24f, fy, 17f, 0xFFF2EFE6.toInt(), BTheme.tfMonoBold, Paint.Align.RIGHT)

        // 右侧：左键 / 右键
        drawPadKey(c, layout.padLeft, "左键", "单指点按", Icons.POINTER, primary = true,
            pressed = ui.utilPressedKind == 2 && ui.utilPressedIndex == 0)
        drawPadKey(c, layout.padRight, "右键", "上下文菜单", Icons.MENU, primary = false,
            pressed = ui.utilPressedKind == 2 && ui.utilPressedIndex == 1)

        // 选项卡
        val opt = layout.optionsCard
        BTheme.drawLightCard(c, opt.left, opt.top, opt.right, opt.bottom, 16f, border = BTheme.LINE_STRONG, bottomShadow = 3f, softShadow = true)
        val innerL = opt.left + 16f
        val innerR = opt.right - 16f
        val row1Cy = opt.top + 44f
        val row2Cy = opt.top + 124f
        val row3Cy = opt.top + 204f
        drawOptLabel(c, "指针速度", "POINTER SPEED", innerL, row1Cy)
        drawSeg(c, 0, ui.utilSpeed, ui.utilPressedKind == 3, ui.utilPressedIndex)
        BTheme.rule(c, innerL, innerR, (row1Cy + 27f + row2Cy - 27f) / 2f, BTheme.LINE_SOFT, 1f)
        drawOptLabel(c, "自然滚动", "NATURAL SCROLL", innerL, row2Cy)
        BTheme.drawSwitch(c, innerR - 116f, row2Cy - 30f, ui.utilNatural, 116f, 60f)
        BTheme.rule(c, innerL, innerR, (row2Cy + 30f + row3Cy - 30f) / 2f, BTheme.LINE_SOFT, 1f)
        drawOptLabel(c, "点击反馈", "HAPTIC FEEDBACK", innerL, row3Cy)
        BTheme.drawSwitch(c, innerR - 116f, row3Cy - 30f, ui.utilHaptic, 116f, 60f)

        // 手势映射卡
        val g = layout.gestureCard
        BTheme.drawLightCard(c, g.left, g.top, g.right, g.bottom, 16f, border = BTheme.LINE_STRONG, bottomShadow = 3f, softShadow = true)
        BTheme.drawText(c, "手势映射", g.left + 18f, g.top + 34f, 23f, BTheme.INK, BTheme.tfSansBold)
        BTheme.drawText(c, "GESTURE MAP", g.right - 16f, g.top + 32f, 12f, BTheme.INK_3, BTheme.tfMono, Paint.Align.RIGHT, 0.13f)
        for (i in 0 until 4) {
            val r = layout.gestureRows[i]
            if (i > 0) BTheme.rule(c, r.left, r.right, r.top, BTheme.LINE_SOFT, 1f)
            val cy = r.centerY()
            BTheme.drawDarkKey(c, r.left + 2f, cy - 21f, r.left + 44f, cy + 21f, 10f, primary = false)
            Icons.draw(c, GESTURE_ICONS[i], r.left + 23f, cy, 21f, BTheme.ACCENT_2)
            BTheme.drawText(c, GESTURE_TITLES[i], r.left + 58f, cy - 1f, 21f, BTheme.INK, BTheme.tfSansBold)
            BTheme.drawText(c, GESTURE_SUBS[i], r.left + 58f, cy + 20f, 15.5f, BTheme.INK_2, BTheme.tfMono)
        }
    }

    private fun drawFootSpan(c: Canvas, text: String, x: Float, baseline: Float, bold: Boolean): Float {
        val size = if (bold) 16f else 15f
        val color = if (bold) 0xFFF2EFE6.toInt() else 0xFF9C978B.toInt()
        val tf = if (bold) BTheme.tfSansBold else BTheme.tfMono
        BTheme.drawText(c, text, x, baseline, size, color, tf)
        return x + BTheme.measure(text, size, tf)
    }

    private fun drawOptLabel(c: Canvas, title: String, sub: String, x: Float, cy: Float) {
        BTheme.drawText(c, title, x, cy - 1f, 23f, BTheme.INK, BTheme.tfSansBold)
        BTheme.drawText(c, sub, x, cy + 19f, 12.5f, BTheme.INK_2, BTheme.tfMono, letterSpacing = 0.02f)
    }

    private fun drawSeg(c: Canvas, kind: Int, active: Int, pressedKind: Boolean, pressedIndex: Int) {
        val btns = layout.speedButtons
        pairs.clear(); rects.clear()
        val labels = SEG_LABELS
        for (i in 0 until 3) {
            val b = btns[i]
            pairs.add(labels[i] to i)
            val pr = segPool[i]
            pr.set(b.rect.left, b.rect.top, b.rect.right, b.rect.bottom)
            rects.add(pr)
        }
        val first = btns[0].rect
        val last = btns[2].rect
        container.set(first.left - 5f, first.top - 5f, last.right + 5f, last.bottom + 5f)
        BTheme.drawSegmented(c, pairs, rects, container, active, if (pressedKind) pressedIndex else -1, fontSize = 21f)
        // kind 参数保留用于未来扩展
        @Suppress("UNUSED_VARIABLE") val unused = kind
    }

    private fun drawPadKey(c: Canvas, r: com.sour.duoglide.core.layout.BRect, title: String, sub: String, icon: Int, primary: Boolean, pressed: Boolean) {
        BTheme.drawButton(c, r.left, r.top, r.right, r.bottom, null, primary = primary, pressed = pressed, radius = 14f)
        val dy = if (pressed) 2f else 0f
        val cx = r.centerX()
        val cy = r.centerY() + dy
        val fg = if (primary) BTheme.ACCENT_INK else BTheme.INK
        val subFg = if (primary) BTheme.alpha(BTheme.ACCENT_INK, 0.82f) else BTheme.INK_2
        val icFg = if (primary) BTheme.alpha(BTheme.ACCENT_INK, 0.82f) else BTheme.INK_2
        Icons.draw(c, icon, r.left + 34f, cy, 26f, icFg)
        BTheme.drawText(c, title, cx, cy - 1f, 27f, fg, BTheme.tfSansBold, Paint.Align.CENTER)
        BTheme.drawText(c, sub, cx, cy + 25f, 16f, subFg, BTheme.tfMono, Paint.Align.CENTER)
    }

    /* ======================= 键盘页 ======================= */

    private fun drawKeyboard(c: Canvas, ui: PanelUiState) {
        val deck = layout.kbDeck
        BTheme.drawLightCard(c, deck.left, deck.top, deck.right, deck.bottom, 18f, border = BTheme.LINE_STRONG, bottomShadow = 3f, softShadow = true)
        // 左上橙色标线 + 右上螺钉
        BTheme.fillRect(c, deck.left + 20f, deck.top - 1f, deck.left + 72f, deck.top + 2f, BTheme.ACCENT, 1.5f)
        BTheme.fillRect(c, deck.right - 27f, deck.top + 18f, deck.right - 18f, deck.top + 27f, 0xFFD9D3C5.toInt(), 2f)
        BTheme.strokeRect(c, deck.right - 27f, deck.top + 18f, deck.right - 18f, deck.top + 27f, 0x471C1C1A, 2f, 1f)

        // OLED 输入读数
        val rd = layout.kbReadout
        BTheme.drawDarkCard(c, rd.left, rd.top, rd.right, rd.bottom, 13f, glow = false)
        BTheme.drawCornerScrews(c, rd.left, rd.top, rd.right, rd.bottom, 12f, dark = true, size = 11f)
        BTheme.drawText(c, "UPPER INPUT · 直送上屏", rd.left + 18f, rd.top + 23f, 12f, 0xFF938F83.toInt(), BTheme.tfMonoBold, letterSpacing = 0.12f)
        val liveText = "LIVE"
        val liveW = BTheme.measure(liveText, 13f, BTheme.tfMono, 0.12f)
        val liveR = rd.right - 18f
        BTheme.drawText(c, liveText, liveR, rd.top + 23f, 13f, 0xFFFF8E69.toInt(), BTheme.tfMono, Paint.Align.RIGHT, 0.12f)
        val ldx = liveR - liveW - 11f
        BTheme.fillRect(c, ldx - 3.5f, rd.top + 18f - 3.5f, ldx + 3.5f, rd.top + 18f + 3.5f, BTheme.ACCENT, 3.5f)

        val textAvail = rd.width() - 36f
        val textBase = rd.top + 66f
        val raw = ui.utilText
        if (raw.isEmpty()) {
            BTheme.drawText(c, "点击下方按键输入…", rd.left + 18f, textBase, 25f, 0xFF6F6B62.toInt(), BTheme.tfSans)
            val cxp = rd.left + 18f + BTheme.measure("点击下方按键输入…", 25f, BTheme.tfSans) + 5f
            BTheme.fillRect(c, cxp, textBase - 24f, cxp + 3f, textBase + 5f, BTheme.ACCENT_2, 1.5f)
        } else {
            val shown = fitTail(raw, textAvail, 29f, BTheme.tfSansBold)
            BTheme.drawText(c, shown, rd.left + 18f, textBase, 29f, 0xFFF6F2E8.toInt(), BTheme.tfSansBold)
            val cxp = rd.left + 18f + BTheme.measure(shown, 29f, BTheme.tfSansBold) + 5f
            if (cxp < rd.right - 16f) {
                BTheme.fillRect(c, cxp, textBase - 26f, cxp + 3f, textBase + 5f, BTheme.ACCENT_2, 1.5f)
            }
        }

        // 清空键
        val db = layout.kbClear
        val clearPressed = ui.utilPressedKind == 5
        BTheme.drawLightKey(c, db.left, db.top, db.right, db.bottom, 13f, pressed = clearPressed, strong = true)
        val cdy = if (clearPressed) 2f else 0f
        Icons.draw(c, Icons.TRASH, db.centerX(), db.centerY() - 12f + cdy, 24f, BTheme.INK_2)
        BTheme.drawText(c, "清空", db.centerX(), db.centerY() + 24f + cdy, 21f, BTheme.INK, BTheme.tfSansBold, Paint.Align.CENTER)

        // 键帽
        val keys = layout.keys
        for (i in keys.indices) {
            val k = keys[i]
            val r = k.rect
            val pressed = ui.utilPressedKind == 6 && ui.utilPressedIndex == i
            var style = k.style
            val activeMod = when (k.id) {
                "SHIFT" -> ui.utilShift
                "CAPS" -> ui.utilCaps
                "CTRL" -> ui.utilCtrl
                "ALT" -> ui.utilAlt
                else -> false
            }
            if (style == UtilityLayout.KEY_DARK && activeMod) style = UtilityLayout.KEY_PRIMARY
            when (style) {
                UtilityLayout.KEY_PRIMARY -> BTheme.drawDarkKey(c, r.left, r.top, r.right, r.bottom, 12f, primary = true, pressed = pressed)
                UtilityLayout.KEY_DARK -> BTheme.drawDarkKey(c, r.left, r.top, r.right, r.bottom, 12f, primary = false, pressed = pressed)
                else -> BTheme.drawLightKey(c, r.left, r.top, r.right, r.bottom, 12f, pressed = pressed, strong = true)
            }
            val cy = r.centerY() + (if (pressed) 2f else 0f)
            val fg = when (style) {
                UtilityLayout.KEY_PRIMARY -> BTheme.ACCENT_INK
                UtilityLayout.KEY_DARK -> 0xFFF2EFE6.toInt()
                else -> BTheme.INK
            }
            when (k.id) {
                "BACK" -> Icons.draw(c, Icons.BACKSPACE, r.centerX(), cy, 26f, fg)
                "ENTER" -> {
                    Icons.draw(c, Icons.ENTER, r.centerX(), cy - 13f, 22f, fg)
                    BTheme.drawText(c, "回车", r.centerX(), cy + 23f, 21f, fg, BTheme.tfSansBold, Paint.Align.CENTER)
                }
                "ESC", "TAB", "CAPS", "SHIFT", "CTRL", "ALT" -> {
                    val fs = if (k.id == "CAPS" || k.id == "CTRL" || k.id == "ALT") 20f else 21f
                    BTheme.drawText(c, k.label, r.centerX(), cy + fs * 0.35f, fs, fg, BTheme.tfSansBold, Paint.Align.CENTER)
                }
                "LEFT", "UP", "DOWN", "RIGHT" -> {
                    BTheme.drawText(c, k.label, r.centerX(), cy + 9.5f, 28f, fg, BTheme.tfSansBold, Paint.Align.CENTER)
                }
                "SPACE" -> BTheme.drawText(c, "空格", r.centerX(), cy + 8.5f, 24f, fg, BTheme.tfSansBold, Paint.Align.CENTER)
                else -> BTheme.drawText(c, k.label, r.centerX(), cy + 9f, 26f, fg, BTheme.tfSansBold, Paint.Align.CENTER)
            }
        }
    }

    /** 文本过长时保留尾部并加前导省略号（单行读数）。 */
    private fun fitTail(text: String, maxW: Float, size: Float, tf: android.graphics.Typeface): String {
        if (BTheme.measure(text, size, tf) <= maxW) return text
        var start = 1
        while (start < text.length - 1 && BTheme.measure("…" + text.substring(start), size, tf) > maxW) start++
        return "…" + text.substring(start)
    }

    /* ======================= 底部提示条 ======================= */

    private fun drawHint(c: Canvas, tab: Int) {
        val y = layout.hintTop
        BTheme.rule(c, layout.bodyL, layout.bodyR, y, BTheme.LINE_SOFT, 1f)
        val base = y + 28f
        Icons.draw(c, Icons.FOCUS, layout.bodyL + 10f, base - 6f, 21f, BTheme.ACCENT_DEEP)
        val parts = if (tab == 0) HINT_PAD else HINT_KB
        var x = layout.bodyL + 34f
        for (i in parts.indices) {
            val p = parts[i]
            val size = if (p.second) 18f else 17f
            val tf = if (p.second) BTheme.tfSansBold else BTheme.tfMono
            val col = if (p.second) BTheme.INK else BTheme.INK_2
            val w = BTheme.measure(p.first, size, tf)
            if (x + w > layout.bodyR) break
            BTheme.drawText(c, p.first, x, base, size, col, tf)
            x += w
        }
    }

    private companion object {
        val SEG_LABELS = arrayOf("慢", "标准", "快")
        val GESTURE_ICONS = intArrayOf(Icons.POINTER, Icons.MOUSE, Icons.FOCUS, Icons.MENU)
        val GESTURE_TITLES = arrayOf("单指滑动", "单指点按", "双指滑动", "双指轻点")
        val GESTURE_SUBS = arrayOf("移动上屏指针", "左键点击", "滚轮滚动", "右键菜单")
        val HINT_PAD = listOf(
            "单指滑动" to true, " 移动上屏指针 · " to false,
            "单指点按" to true, " 左键 · " to false,
            "双指滑动" to true, " 滚动上屏 · " to false,
            "双指轻点" to true, " 右键" to false,
        )
        val HINT_KB = listOf(
            "点击按键输入" to true, " · Shift / Caps 切换大小写 · ⌫ 退格 · Enter 回车 · 文本直送上屏" to false,
        )
    }
}
