package com.sour.duoglide.overlay

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF

/**
 * 纸感线性图标（24×24 归一化坐标手绘，对应原型 SVG symbols）。
 * 约定与原型 `.ic` 一致：默认 stroke 1.9（此处 2.0）、圆头圆角；plane / moon 等填充。
 * 仅主线程 onDraw 调用；Path / RectF 预分配复用。
 */
object Icons {
    const val WIFI = 0
    const val BT = 1
    const val MOON = 2
    const val PLANE = 3
    const val ROTATE = 4
    const val SILENT = 5
    const val SHOT = 6
    const val REC = 7
    const val BOLT = 8
    const val FAN = 9
    const val REFRESH = 10
    const val FOCUS = 11
    const val CHIP = 12
    const val DROP = 13
    const val AUDIO = 14
    const val SLIDERS = 15
    const val GRID = 16
    const val GEAR = 17
    const val CLOSE = 18
    const val BACK = 19
    const val MOVE = 20
    const val LAYERS = 21
    const val HOME = 22
    const val MUSIC = 23
    const val PLAY = 24
    const val PAUSE = 25
    const val SEARCH = 26
    const val CHECK = 27
    const val SHIELD = 28
    const val HAND = 29
    const val LOCK = 30
    const val DOWNLOAD = 31
    const val MARK = 32
    const val SUN = 33
    const val KEYBOARD = 34
    const val POINTER = 35
    const val MENU = 36
    const val TRASH = 37
    const val ENTER = 38
    const val BACKSPACE = 39
    const val MOUSE = 40

    // ---- Phase 1 · M3 Expressive 新增图标（41 起；统一 24×24 / 2.1f 描边 / 圆头圆角） ----
    /** 性能脉搏折线。 */
    const val ACTIVITY = 41
    /** 温度计。 */
    const val THERMO = 42
    /** 内存条。 */
    const val RAM = 43
    /** 显卡 / 图形核心。 */
    const val GPU = 44
    /** 通知铃铛。 */
    const val BELL = 45
    /** 右箭头 ›。 */
    const val CHEVRON_RIGHT = 46
    /** 开锁。 */
    const val UNLOCK = 47
    /** 日夜主题切换。 */
    const val SUN_MOON = 48
    /** 上一曲。 */
    const val PREV = 49
    /** 下一曲。 */
    const val NEXT = 50
    /** 调色板 / 主题色。 */
    const val PALETTE = 51
    /** 扬声器。 */
    const val SPEAKER = 52
    /** 耳机 / 蓝牙耳机。 */
    const val HEADPHONES = 53
    /** 上下双屏。 */
    const val DUAL_SCREEN = 54
    /** 仅上屏。 */
    const val SCREEN_UPPER = 55
    /** 仅下屏。 */
    const val SCREEN_LOWER = 56
    /** 信息。 */
    const val INFO = 57
    /** 一键清理（星芒法杖）。 */
    const val SWEEP = 58

    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.0f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    /** 新增图标统一 2.1f 描边（与原型新一代线性图标 `.ic` 一致）。 */
    private val stroke21 = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.1f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val path = Path()
    private val p1 = Path()
    private val p2 = Path()
    private val oval = RectF()
    private val oval2 = RectF()

    fun draw(canvas: Canvas, icon: Int, cx: Float, cy: Float, size: Float, color: Int) {
        canvas.save()
        canvas.translate(cx - size / 2f, cy - size / 2f)
        canvas.scale(size / 24f, size / 24f)
        stroke.color = color
        stroke21.color = color
        fill.color = color
        when (icon) {
            WIFI -> drawWifi(canvas)
            BT -> drawBluetooth(canvas)
            MOON -> drawMoon(canvas)
            PLANE -> drawPlane(canvas)
            ROTATE -> drawRotate(canvas)
            SILENT -> drawSilent(canvas)
            SHOT -> drawShot(canvas)
            REC -> drawRecord(canvas)
            BOLT -> drawBolt(canvas)
            FAN -> drawFan(canvas)
            REFRESH -> drawRefresh(canvas)
            FOCUS -> drawFocus(canvas)
            CHIP -> drawChip(canvas)
            DROP -> drawDrop(canvas)
            AUDIO -> drawAudio(canvas)
            SLIDERS -> drawSliders(canvas)
            GRID -> drawGrid(canvas)
            GEAR -> drawGear(canvas)
            CLOSE -> drawClose(canvas)
            BACK -> drawChevron(canvas)
            MOVE -> drawMove(canvas)
            LAYERS -> drawLayers(canvas)
            HOME -> drawHome(canvas)
            MUSIC -> drawMusic(canvas)
            PLAY -> drawPlay(canvas)
            PAUSE -> drawPause(canvas)
            SEARCH -> drawSearch(canvas)
            CHECK -> drawCheck(canvas)
            SHIELD -> drawShield(canvas)
            HAND -> drawHand(canvas)
            LOCK -> drawLock(canvas)
            DOWNLOAD -> drawDownload(canvas)
            MARK -> drawMark(canvas)
            SUN -> drawSun(canvas)
            KEYBOARD -> drawKeyboard(canvas)
            POINTER -> drawPointer(canvas)
            MENU -> drawMenu(canvas)
            TRASH -> drawTrash(canvas)
            ENTER -> drawEnter(canvas)
            BACKSPACE -> drawBackspace(canvas)
            MOUSE -> drawMouse(canvas)
            ACTIVITY -> drawActivity(canvas)
            THERMO -> drawThermo(canvas)
            RAM -> drawRam(canvas)
            GPU -> drawGpu(canvas)
            BELL -> drawBell(canvas)
            CHEVRON_RIGHT -> drawChevronRight(canvas)
            UNLOCK -> drawUnlock(canvas)
            SUN_MOON -> drawSunMoon(canvas)
            PREV -> drawPrev(canvas)
            NEXT -> drawNext(canvas)
            PALETTE -> drawPalette(canvas)
            SPEAKER -> drawSpeaker(canvas)
            HEADPHONES -> drawHeadphones(canvas)
            DUAL_SCREEN -> drawDualScreen(canvas)
            SCREEN_UPPER -> drawScreenUpper(canvas)
            SCREEN_LOWER -> drawScreenLower(canvas)
            INFO -> drawInfo(canvas)
            SWEEP -> drawSweep(canvas)
        }
        canvas.restore()
    }

    private fun drawWifi(c: Canvas) {
        arc(c, 12f, 22.6f, 14f, 232f, 76f)
        arc(c, 12f, 22.0f, 9.4f, 234f, 72f)
        arc(c, 12f, 21.2f, 4.8f, 238f, 64f)
        c.drawCircle(12f, 19.6f, 1.1f, fill)
    }

    private fun drawBluetooth(c: Canvas) {
        path.reset()
        path.moveTo(7f, 7f); path.lineTo(17f, 17f); path.lineTo(12f, 21f); path.lineTo(12f, 3f)
        path.lineTo(17f, 7f); path.lineTo(7f, 17f)
        c.drawPath(path, stroke)
    }

    private fun drawMoon(c: Canvas) {
        p1.reset(); p1.addCircle(11.6f, 11.6f, 8.6f, Path.Direction.CW)
        p2.reset(); p2.addCircle(15.4f, 8.2f, 7.0f, Path.Direction.CW)
        path.reset()
        path.op(p1, p2, Path.Op.DIFFERENCE)
        c.drawPath(path, fill)
    }

    private fun drawPlane(c: Canvas) {
        path.reset()
        path.moveTo(21f, 16f); path.lineTo(21f, 14f); path.lineTo(13f, 9f)
        path.lineTo(13f, 4.2f)
        path.quadTo(13f, 2.6f, 11.5f, 2.6f)
        path.quadTo(10f, 2.6f, 10f, 4.2f)
        path.lineTo(10f, 9f); path.lineTo(2f, 14f); path.lineTo(2f, 16f)
        path.lineTo(10f, 13.5f); path.lineTo(10f, 19f); path.lineTo(7.5f, 21f)
        path.lineTo(7.5f, 22f); path.lineTo(11.5f, 21f); path.lineTo(15.5f, 22f)
        path.lineTo(15.5f, 21f); path.lineTo(13f, 19f); path.lineTo(13f, 13.5f)
        path.close()
        c.drawPath(path, fill)
    }

    private fun drawRotate(c: Canvas) {
        oval.set(4f, 4f, 20f, 20f)
        c.drawArc(oval, 205f, 120f, false, stroke)
        path.reset()
        path.moveTo(20f, 4f); path.lineTo(20f, 8f); path.lineTo(16f, 8f)
        c.drawPath(path, stroke)
        c.drawArc(oval, 25f, 120f, false, stroke)
        path.reset()
        path.moveTo(4f, 20f); path.lineTo(4f, 16f); path.lineTo(8f, 16f)
        c.drawPath(path, stroke)
    }

    private fun drawSilent(c: Canvas) {
        path.reset()
        path.moveTo(4f, 9f); path.lineTo(7f, 9f); path.lineTo(12f, 5f)
        path.lineTo(12f, 19f); path.lineTo(7f, 15f); path.lineTo(4f, 15f); path.close()
        c.drawPath(path, stroke)
        path.reset()
        path.moveTo(16.5f, 9.5f); path.lineTo(21.5f, 14.5f)
        path.moveTo(21.5f, 9.5f); path.lineTo(16.5f, 14.5f)
        c.drawPath(path, stroke)
    }

    private fun drawShot(c: Canvas) {
        path.reset()
        path.moveTo(4f, 8f); path.lineTo(4f, 5.8f); path.quadTo(4f, 4f, 5.8f, 4f); path.lineTo(8f, 4f)
        path.moveTo(16f, 4f); path.lineTo(18.2f, 4f); path.quadTo(20f, 4f, 20f, 5.8f); path.lineTo(20f, 8f)
        path.moveTo(20f, 16f); path.lineTo(20f, 18.2f); path.quadTo(20f, 20f, 18.2f, 20f); path.lineTo(16f, 20f)
        path.moveTo(8f, 20f); path.lineTo(5.8f, 20f); path.quadTo(4f, 20f, 4f, 18.2f); path.lineTo(4f, 16f)
        c.drawPath(path, stroke)
        oval.set(8.5f, 8.5f, 15.5f, 15.5f)
        c.drawRoundRect(oval, 1.5f, 1.5f, stroke)
    }

    private fun drawRecord(c: Canvas) {
        c.drawCircle(12f, 12f, 8.2f, stroke)
        c.drawCircle(12f, 12f, 3.4f, fill)
    }

    private fun drawBolt(c: Canvas) {
        path.reset()
        path.moveTo(13f, 3f); path.lineTo(5.5f, 13.5f); path.lineTo(11f, 13.5f)
        path.lineTo(10f, 21f); path.lineTo(17.5f, 10.5f); path.lineTo(12f, 10.5f)
        path.close()
        c.drawPath(path, fill)
    }

    private fun drawFan(c: Canvas) {
        c.drawCircle(12f, 12f, 2.2f, stroke)
        path.reset()
        path.moveTo(12f, 9.8f)
        path.cubicTo(12f, 6.2f, 13.6f, 4.2f, 16f, 4f)
        path.cubicTo(16.2f, 7.8f, 14.6f, 9.8f, 12f, 9.8f)
        path.close()
        for (i in 0 until 4) {
            c.save()
            c.rotate(i * 90f, 12f, 12f)
            c.drawPath(path, stroke)
            c.restore()
        }
    }

    private fun drawRefresh(c: Canvas) {
        oval.set(4f, 4f, 20f, 20f)
        c.drawArc(oval, 0f, 322f, false, stroke)
        path.reset()
        path.moveTo(20f, 4f); path.lineTo(20f, 9f); path.moveTo(20f, 4f); path.lineTo(15f, 4f)
        c.drawPath(path, stroke)
    }

    private fun drawFocus(c: Canvas) {
        c.drawCircle(12f, 12f, 5.2f, stroke)
        c.drawCircle(12f, 12f, 1.4f, fill)
        path.reset()
        path.moveTo(12f, 3f); path.lineTo(12f, 6.5f)
        path.moveTo(12f, 17.5f); path.lineTo(12f, 21f)
        path.moveTo(3f, 12f); path.lineTo(6.5f, 12f)
        path.moveTo(17.5f, 12f); path.lineTo(21f, 12f)
        c.drawPath(path, stroke)
    }

    private fun drawChip(c: Canvas) {
        oval.set(6f, 6f, 18f, 18f)
        c.drawRoundRect(oval, 2f, 2f, stroke)
        oval.set(9.5f, 9.5f, 14.5f, 14.5f)
        c.drawRoundRect(oval, 1f, 1f, stroke)
        path.reset()
        path.moveTo(9f, 3f); path.lineTo(9f, 6f)
        path.moveTo(15f, 3f); path.lineTo(15f, 6f)
        path.moveTo(9f, 18f); path.lineTo(9f, 21f)
        path.moveTo(15f, 18f); path.lineTo(15f, 21f)
        path.moveTo(3f, 9f); path.lineTo(6f, 9f)
        path.moveTo(3f, 15f); path.lineTo(6f, 15f)
        path.moveTo(18f, 9f); path.lineTo(21f, 9f)
        path.moveTo(18f, 15f); path.lineTo(21f, 15f)
        c.drawPath(path, stroke)
    }

    private fun drawDrop(c: Canvas) {
        path.reset()
        path.moveTo(12f, 3.5f)
        path.cubicTo(14.5f, 6.6f, 18f, 9.8f, 18f, 13.3f)
        path.cubicTo(18f, 16.8f, 15.3f, 19.5f, 12f, 19.5f)
        path.cubicTo(8.7f, 19.5f, 6f, 16.8f, 6f, 13.3f)
        path.cubicTo(6f, 9.8f, 9.5f, 6.6f, 12f, 3.5f)
        path.close()
        c.drawPath(path, stroke)
    }

    private fun drawAudio(c: Canvas) {
        path.reset()
        path.moveTo(4f, 9f); path.lineTo(7f, 9f); path.lineTo(12f, 5f)
        path.lineTo(12f, 19f); path.lineTo(7f, 15f); path.lineTo(4f, 15f); path.close()
        c.drawPath(path, stroke)
        arc(c, 14.5f, 12f, 4.4f, -52f, 104f)
        arc(c, 13.5f, 12f, 8.6f, -52f, 104f)
    }

    private fun drawSliders(c: Canvas) {
        path.reset()
        path.moveTo(4f, 7f); path.lineTo(13f, 7f)
        path.moveTo(18f, 7f); path.lineTo(20f, 7f)
        path.moveTo(4f, 17f); path.lineTo(5.5f, 17f)
        path.moveTo(10.5f, 17f); path.lineTo(20f, 17f)
        c.drawPath(path, stroke)
        c.drawCircle(15.5f, 7f, 2.5f, stroke)
        c.drawCircle(8f, 17f, 2.5f, stroke)
    }

    private fun drawGrid(c: Canvas) {
        oval.set(4f, 4f, 10.5f, 10.5f); c.drawRoundRect(oval, 1.6f, 1.6f, stroke)
        oval.set(13.5f, 4f, 20f, 10.5f); c.drawRoundRect(oval, 1.6f, 1.6f, stroke)
        oval.set(4f, 13.5f, 10.5f, 20f); c.drawRoundRect(oval, 1.6f, 1.6f, stroke)
        oval.set(13.5f, 13.5f, 20f, 20f); c.drawRoundRect(oval, 1.6f, 1.6f, stroke)
    }

    private fun drawGear(c: Canvas) {
        c.drawCircle(12f, 12f, 3.2f, stroke)
        path.reset()
        path.moveTo(12f, 2.5f); path.lineTo(12f, 5.5f)
        path.moveTo(12f, 18.5f); path.lineTo(12f, 21.5f)
        path.moveTo(4.2f, 4.2f); path.lineTo(6.3f, 6.3f)
        path.moveTo(17.7f, 17.7f); path.lineTo(19.8f, 19.8f)
        path.moveTo(2.5f, 12f); path.lineTo(5.5f, 12f)
        path.moveTo(18.5f, 12f); path.lineTo(21.5f, 12f)
        path.moveTo(4.2f, 19.8f); path.lineTo(6.3f, 17.7f)
        path.moveTo(17.7f, 6.3f); path.lineTo(19.8f, 4.2f)
        c.drawPath(path, stroke)
    }

    private fun drawClose(c: Canvas) {
        path.reset()
        path.moveTo(6f, 6f); path.lineTo(18f, 18f); path.moveTo(18f, 6f); path.lineTo(6f, 18f)
        c.drawPath(path, stroke)
    }

    private fun drawChevron(c: Canvas) {
        path.reset()
        path.moveTo(15f, 5f); path.lineTo(8f, 12f); path.lineTo(15f, 19f)
        c.drawPath(path, stroke)
    }

    private fun drawMove(c: Canvas) {
        path.reset()
        path.moveTo(4f, 12f); path.lineTo(20f, 12f)
        path.moveTo(7.5f, 8.5f); path.lineTo(4f, 12f); path.lineTo(7.5f, 15.5f)
        path.moveTo(16.5f, 8.5f); path.lineTo(20f, 12f); path.lineTo(16.5f, 15.5f)
        c.drawPath(path, stroke)
    }

    private fun drawLayers(c: Canvas) {
        path.reset()
        path.moveTo(12f, 3.5f); path.lineTo(21f, 8.3f); path.lineTo(12f, 13.1f); path.lineTo(3f, 8.3f); path.close()
        path.moveTo(3f, 12.5f); path.lineTo(12f, 17.3f); path.lineTo(21f, 12.5f)
        path.moveTo(3f, 16.8f); path.lineTo(12f, 21.6f); path.lineTo(21f, 16.8f)
        c.drawPath(path, stroke)
    }

    private fun drawHome(c: Canvas) {
        path.reset()
        path.moveTo(4f, 11f); path.lineTo(12f, 4f); path.lineTo(20f, 11f); path.lineTo(20f, 20f)
        path.lineTo(14.8f, 20f); path.lineTo(14.8f, 14f); path.lineTo(9.2f, 14f)
        path.lineTo(9.2f, 20f); path.lineTo(4f, 20f); path.close()
        c.drawPath(path, stroke)
    }

    private fun drawMusic(c: Canvas) {
        c.drawCircle(7.5f, 17.4f, 2.7f, fill)
        c.drawCircle(16.8f, 15.6f, 2.7f, fill)
        path.reset()
        path.moveTo(10.2f, 17.4f); path.lineTo(10.2f, 5.6f); path.lineTo(19.5f, 3.8f)
        path.lineTo(19.5f, 15.6f)
        c.drawPath(path, stroke)
    }

    private fun drawPlay(c: Canvas) {
        path.reset()
        path.moveTo(8f, 5f); path.lineTo(19.5f, 12f); path.lineTo(8f, 19f)
        path.close()
        c.drawPath(path, fill)
    }

    private fun drawPause(c: Canvas) {
        c.drawRoundRect(6.5f, 5f, 10.5f, 19f, 1.2f, 1.2f, fill)
        c.drawRoundRect(13.5f, 5f, 17.5f, 19f, 1.2f, 1.2f, fill)
    }

    private fun drawSearch(c: Canvas) {
        c.drawCircle(11f, 11f, 6.5f, stroke)
        path.reset(); path.moveTo(15.8f, 15.8f); path.lineTo(21f, 21f)
        c.drawPath(path, stroke)
    }

    private fun drawCheck(c: Canvas) {
        path.reset(); path.moveTo(5f, 12.5f); path.lineTo(9.6f, 17f); path.lineTo(19f, 6.8f)
        c.drawPath(path, stroke)
    }

    private fun drawShield(c: Canvas) {
        path.reset()
        path.moveTo(12f, 3f); path.lineTo(19f, 5.8f); path.lineTo(19f, 11.5f)
        path.cubicTo(19f, 15.7f, 16.2f, 18.9f, 12f, 20.7f)
        path.cubicTo(7.8f, 18.9f, 5f, 15.7f, 5f, 11.5f)
        path.lineTo(5f, 5.8f); path.close()
        c.drawPath(path, stroke)
        path.reset(); path.moveTo(8.8f, 11.8f); path.lineTo(11f, 14f); path.lineTo(15.2f, 9.6f)
        c.drawPath(path, stroke)
    }

    private fun drawHand(c: Canvas) {
        path.reset()
        path.moveTo(9f, 11.5f); path.lineTo(9f, 5.4f)
        path.quadTo(9f, 3.8f, 10.6f, 3.8f); path.quadTo(12.2f, 3.8f, 12.2f, 5.4f)
        path.lineTo(12.2f, 10f)
        path.moveTo(12.2f, 10f); path.lineTo(12.2f, 8.4f)
        path.quadTo(12.2f, 6.8f, 13.8f, 6.8f); path.quadTo(15.4f, 6.8f, 15.4f, 8.4f)
        path.lineTo(15.4f, 11f)
        path.moveTo(15.4f, 10.8f); path.quadTo(15.4f, 9.2f, 17f, 9.2f); path.quadTo(18.6f, 9.2f, 18.6f, 10.8f)
        path.lineTo(18.6f, 15.1f)
        path.cubicTo(18.6f, 18.3f, 16.2f, 20.6f, 13.1f, 20.6f)
        path.lineTo(11.6f, 20.6f)
        path.cubicTo(9.7f, 20.6f, 8.4f, 19.8f, 7.3f, 18.2f)
        path.lineTo(5f, 13.6f)
        path.quadTo(4.3f, 12.1f, 5.5f, 11.4f); path.quadTo(6.7f, 10.7f, 7.8f, 12f)
        path.lineTo(9f, 13.4f)
        c.drawPath(path, stroke)
    }

    private fun drawLock(c: Canvas) {
        oval.set(5f, 10.5f, 19f, 20f); c.drawRoundRect(oval, 2f, 2f, stroke)
        path.reset(); path.moveTo(8f, 10.5f); path.lineTo(8f, 8f)
        path.cubicTo(8f, 5.2f, 9.8f, 4f, 12f, 4f); path.cubicTo(14.2f, 4f, 16f, 5.2f, 16f, 8f)
        path.lineTo(16f, 10.5f)
        c.drawPath(path, stroke)
    }

    private fun drawDownload(c: Canvas) {
        path.reset(); path.moveTo(12f, 4f); path.lineTo(12f, 15f)
        path.moveTo(7.5f, 11f); path.lineTo(12f, 15.5f); path.lineTo(16.5f, 11f)
        path.moveTo(4.5f, 19.5f); path.lineTo(19.5f, 19.5f)
        c.drawPath(path, stroke)
    }

    private fun drawMark(c: Canvas) {
        path.reset()
        path.moveTo(4f, 7.5f); path.lineTo(20f, 7.5f)
        path.moveTo(4f, 12f); path.lineTo(20f, 12f)
        path.moveTo(4f, 16.5f); path.lineTo(20f, 16.5f)
        path.moveTo(12f, 3.8f); path.lineTo(12f, 8.2f)
        path.moveTo(12f, 18.2f); path.lineTo(12f, 20.2f)
        c.drawPath(path, stroke)
    }

    private fun drawSun(c: Canvas) {
        c.drawCircle(12f, 12f, 4f, stroke)
        path.reset()
        path.moveTo(12f, 2.8f); path.lineTo(12f, 5.4f)
        path.moveTo(12f, 18.6f); path.lineTo(12f, 21.2f)
        path.moveTo(4.2f, 4.2f); path.lineTo(6.1f, 6.1f)
        path.moveTo(17.9f, 17.9f); path.lineTo(19.8f, 19.8f)
        path.moveTo(2.8f, 12f); path.lineTo(5.4f, 12f)
        path.moveTo(18.6f, 12f); path.lineTo(21.2f, 12f)
        path.moveTo(4.2f, 19.8f); path.lineTo(6.1f, 17.9f)
        path.moveTo(17.9f, 6.1f); path.lineTo(19.8f, 4.2f)
        c.drawPath(path, stroke)
    }



    private fun drawMouse(c: Canvas) {
        oval.set(6.5f, 3f, 17.5f, 21f)
        c.drawRoundRect(oval, 5.5f, 5.5f, stroke)
        path.reset()
        path.moveTo(12f, 3f); path.lineTo(12f, 10f)
        path.moveTo(6.5f, 10f); path.lineTo(17.5f, 10f)
        c.drawPath(path, stroke)
    }

    private fun drawKeyboard(c: Canvas) {
        oval.set(2.5f, 6f, 21.5f, 18f)
        c.drawRoundRect(oval, 2.4f, 2.4f, stroke)
        path.reset()
        path.moveTo(6f, 10f); path.lineTo(6.1f, 10f)
        path.moveTo(9.4f, 10f); path.lineTo(9.5f, 10f)
        path.moveTo(12.8f, 10f); path.lineTo(12.9f, 10f)
        path.moveTo(16.2f, 10f); path.lineTo(16.3f, 10f)
        path.moveTo(19f, 10f); path.lineTo(19.1f, 10f)
        path.moveTo(6f, 13.6f); path.lineTo(6.1f, 13.6f)
        path.moveTo(18.4f, 13.6f); path.lineTo(18.5f, 13.6f)
        path.moveTo(9.2f, 14f); path.lineTo(14.8f, 14f)
        c.drawPath(path, stroke)
    }

    private fun drawPointer(c: Canvas) {
        path.reset()
        path.moveTo(5f, 3.5f); path.lineTo(18.5f, 10.8f); path.lineTo(12.3f, 12.2f)
        path.lineTo(9.7f, 18.7f); path.close()
        c.drawPath(path, fill)
    }

    private fun drawMenu(c: Canvas) {
        path.reset()
        path.moveTo(4.5f, 7f); path.lineTo(19.5f, 7f)
        path.moveTo(4.5f, 12f); path.lineTo(19.5f, 12f)
        path.moveTo(4.5f, 17f); path.lineTo(19.5f, 17f)
        c.drawPath(path, stroke)
        c.drawCircle(7f, 7f, 1.1f, fill)
        c.drawCircle(7f, 12f, 1.1f, fill)
        c.drawCircle(7f, 17f, 1.1f, fill)
    }

    private fun drawTrash(c: Canvas) {
        path.reset()
        path.moveTo(4.5f, 7f); path.lineTo(19.5f, 7f)
        path.moveTo(9.5f, 7f); path.lineTo(9.5f, 4.5f); path.lineTo(14.5f, 4.5f); path.lineTo(14.5f, 7f)
        path.moveTo(7f, 7f); path.lineTo(8f, 19.5f); path.lineTo(16f, 19.5f); path.lineTo(17f, 7f)
        path.moveTo(10f, 10.5f); path.lineTo(10f, 16f)
        path.moveTo(14f, 10.5f); path.lineTo(14f, 16f)
        c.drawPath(path, stroke)
    }

    private fun drawEnter(c: Canvas) {
        path.reset()
        path.moveTo(19f, 5f); path.lineTo(19f, 13.5f); path.lineTo(7f, 13.5f)
        path.moveTo(10.5f, 10f); path.lineTo(6.5f, 13.5f); path.lineTo(10.5f, 17f)
        c.drawPath(path, stroke)
    }

    private fun drawBackspace(c: Canvas) {
        path.reset()
        path.moveTo(9f, 6f); path.lineTo(19.5f, 6f)
        path.quadTo(21f, 6f, 21f, 7.5f); path.lineTo(21f, 16.5f)
        path.quadTo(21f, 18f, 19.5f, 18f); path.lineTo(9f, 18f); path.lineTo(3.5f, 12f); path.close()
        c.drawPath(path, stroke)
        path.reset()
        path.moveTo(12.2f, 9.5f); path.lineTo(17.2f, 14.5f)
        path.moveTo(17.2f, 9.5f); path.lineTo(12.2f, 14.5f)
        c.drawPath(path, stroke)
    }

    // ==================================================================
    // Phase 1 · M3 Expressive 新增图标（24×24 坐标空间，stroke21 = 2.1f）
    // ==================================================================

    /** 性能脉搏折线（心电图式节拍，用于「性能」入口与实时采样状态）。 */
    private fun drawActivity(c: Canvas) {
        path.reset()
        path.moveTo(2.6f, 13.2f); path.lineTo(6.6f, 13.2f)
        path.lineTo(9.2f, 6.6f); path.lineTo(12.2f, 17.6f)
        path.lineTo(14.7f, 10.6f); path.lineTo(16.4f, 13.2f); path.lineTo(21.4f, 13.2f)
        c.drawPath(path, stroke21)
    }

    /** 温度计：外壳 + 球泡 + 汞柱 + 两根刻度。 */
    private fun drawThermo(c: Canvas) {
        oval.set(10.2f, 3.0f, 13.8f, 16.6f)
        c.drawRoundRect(oval, 1.8f, 1.8f, stroke21)
        c.drawCircle(12f, 18.2f, 3.4f, stroke21)
        c.drawCircle(12f, 18.2f, 1.7f, fill)
        path.reset()
        path.moveTo(15.4f, 9.2f); path.lineTo(17.2f, 9.2f)
        path.moveTo(15.4f, 12.6f); path.lineTo(17.2f, 12.6f)
        c.drawPath(path, stroke21)
    }

    /** 内存条：模块外壳 + 三条颗粒分隔 + 四根金手指。 */
    private fun drawRam(c: Canvas) {
        oval.set(2.8f, 7.0f, 21.2f, 17.0f)
        c.drawRoundRect(oval, 2.0f, 2.0f, stroke21)
        path.reset()
        path.moveTo(7.2f, 7.0f); path.lineTo(7.2f, 13.0f)
        path.moveTo(12f, 7.0f); path.lineTo(12f, 13.0f)
        path.moveTo(16.8f, 7.0f); path.lineTo(16.8f, 13.0f)
        path.moveTo(5.4f, 17.0f); path.lineTo(5.4f, 19.6f)
        path.moveTo(8.8f, 17.0f); path.lineTo(8.8f, 19.6f)
        path.moveTo(15.2f, 17.0f); path.lineTo(15.2f, 19.6f)
        path.moveTo(18.6f, 17.0f); path.lineTo(18.6f, 19.6f)
        c.drawPath(path, stroke21)
    }

    /** 显卡 / 图形核心：板卡外壳 + 风扇核心 + 显存排线 + 供电针。 */
    private fun drawGpu(c: Canvas) {
        oval.set(3.4f, 6.4f, 20.6f, 17.6f)
        c.drawRoundRect(oval, 3.0f, 3.0f, stroke21)
        c.drawCircle(9.2f, 12f, 2.6f, stroke21)
        path.reset()
        path.moveTo(13.6f, 9.6f); path.lineTo(18.0f, 9.6f)
        path.moveTo(13.6f, 14.4f); path.lineTo(18.0f, 14.4f)
        path.moveTo(7.6f, 17.6f); path.lineTo(7.6f, 20.2f)
        path.moveTo(16.4f, 17.6f); path.lineTo(16.4f, 20.2f)
        c.drawPath(path, stroke21)
    }

    /** 通知铃铛。 */
    private fun drawBell(c: Canvas) {
        path.reset()
        path.moveTo(6.2f, 17.0f); path.lineTo(6.2f, 11.0f)
        path.cubicTo(6.2f, 7.6f, 8.8f, 5.0f, 12f, 5.0f)
        path.cubicTo(15.2f, 5.0f, 17.8f, 7.6f, 17.8f, 11.0f)
        path.lineTo(17.8f, 17.0f)
        path.moveTo(4.6f, 17.0f); path.lineTo(19.4f, 17.0f)
        path.moveTo(10.2f, 19.1f)
        path.cubicTo(10.5f, 20.4f, 11.1f, 21.0f, 12f, 21.0f)
        path.cubicTo(12.9f, 21.0f, 13.5f, 20.4f, 13.8f, 19.1f)
        path.moveTo(12f, 5.0f); path.lineTo(12f, 3.6f)
        c.drawPath(path, stroke21)
    }

    /** 右箭头 ›（与 BACK 的左箭头成对）。 */
    private fun drawChevronRight(c: Canvas) {
        path.reset()
        path.moveTo(9.4f, 5.2f); path.lineTo(16.2f, 12f); path.lineTo(9.4f, 18.8f)
        c.drawPath(path, stroke21)
    }

    /** 开锁（右侧扣环抬起，用于白名单 / 免清理标记）。 */
    private fun drawUnlock(c: Canvas) {
        oval.set(4.6f, 10.8f, 19.4f, 20.2f)
        c.drawRoundRect(oval, 2.6f, 2.6f, stroke21)
        path.reset()
        path.moveTo(8.2f, 10.8f); path.lineTo(8.2f, 7.8f)
        path.cubicTo(8.2f, 4.9f, 10.0f, 3.4f, 12.6f, 3.4f)
        path.cubicTo(15.2f, 3.4f, 17.0f, 4.9f, 17.0f, 7.6f)
        c.drawPath(path, stroke21)
        c.drawCircle(12f, 15.4f, 1.35f, fill)
    }

    /** 日夜主题切换：圆环 + 右半实心。 */
    private fun drawSunMoon(c: Canvas) {
        c.drawCircle(12f, 12f, 7.3f, stroke21)
        oval.set(4.7f, 4.7f, 19.3f, 19.3f)
        p1.reset()
        p1.addArc(oval, -90f, 180f)
        p1.close()
        c.drawPath(p1, fill)
    }

    /** 上一曲：左三角 + 起始竖条。 */
    private fun drawPrev(c: Canvas) {
        path.reset()
        path.moveTo(18.4f, 5.2f); path.lineTo(18.4f, 18.8f); path.lineTo(8.6f, 12f)
        path.close()
        c.drawPath(path, fill)
        c.drawRoundRect(5.0f, 5.2f, 7.4f, 18.8f, 1.2f, 1.2f, fill)
    }

    /** 下一曲：右三角 + 收尾竖条。 */
    private fun drawNext(c: Canvas) {
        path.reset()
        path.moveTo(5.6f, 5.2f); path.lineTo(5.6f, 18.8f); path.lineTo(15.4f, 12f)
        path.close()
        c.drawPath(path, fill)
        c.drawRoundRect(16.6f, 5.2f, 19.0f, 18.8f, 1.2f, 1.2f, fill)
    }

    /** 调色板 / 主题色：圆盘 + 三枚色点。 */
    private fun drawPalette(c: Canvas) {
        c.drawCircle(12f, 12f, 7.6f, stroke21)
        c.drawCircle(8.7f, 9.7f, 1.35f, fill)
        c.drawCircle(15.3f, 9.7f, 1.35f, fill)
        c.drawCircle(12f, 15.4f, 1.35f, fill)
    }

    /** 扬声器（扩音喇叭 + 单道声波）。 */
    private fun drawSpeaker(c: Canvas) {
        path.reset()
        path.moveTo(3.4f, 9.6f); path.lineTo(8.2f, 9.6f); path.lineTo(15.6f, 5.2f)
        path.lineTo(15.6f, 18.8f); path.lineTo(8.2f, 14.4f); path.lineTo(3.4f, 14.4f)
        path.close()
        c.drawPath(path, stroke21)
        path.reset()
        path.moveTo(9.6f, 14.6f); path.lineTo(10.8f, 19.2f)
        c.drawPath(path, stroke21)
        oval2.set(15.6f, 9.4f, 20.4f, 14.6f)
        c.drawArc(oval2, -62f, 124f, false, stroke21)
    }

    /** 耳机（头梁 + 双耳罩）。 */
    private fun drawHeadphones(c: Canvas) {
        oval.set(4.2f, 4.2f, 19.8f, 19.8f)
        c.drawArc(oval, 180f, 180f, false, stroke21)
        c.drawRoundRect(4.0f, 12.6f, 7.9f, 19.4f, 1.9f, 1.9f, stroke21)
        c.drawRoundRect(16.1f, 12.6f, 20.0f, 19.4f, 1.9f, 1.9f, stroke21)
    }

    /** 上下双屏（两块等高屏，用于「双屏同时」选项）。 */
    private fun drawDualScreen(c: Canvas) {
        c.drawRoundRect(5.0f, 3.2f, 19.0f, 11.0f, 2.2f, 2.2f, stroke21)
        c.drawRoundRect(5.0f, 13.0f, 19.0f, 20.8f, 2.2f, 2.2f, stroke21)
    }

    /** 仅上屏（上屏实心强调，下屏弱化）。 */
    private fun drawScreenUpper(c: Canvas) {
        c.drawRoundRect(5.0f, 3.2f, 19.0f, 11.0f, 2.2f, 2.2f, fill)
        c.drawRoundRect(5.0f, 13.0f, 19.0f, 20.8f, 2.2f, 2.2f, stroke21)
    }

    /** 仅下屏（下屏实心强调，上屏弱化）。 */
    private fun drawScreenLower(c: Canvas) {
        c.drawRoundRect(5.0f, 3.2f, 19.0f, 11.0f, 2.2f, 2.2f, stroke21)
        c.drawRoundRect(5.0f, 13.0f, 19.0f, 20.8f, 2.2f, 2.2f, fill)
    }

    /** 信息圆圈。 */
    private fun drawInfo(c: Canvas) {
        c.drawCircle(12f, 12f, 8.4f, stroke21)
        c.drawCircle(12f, 8.4f, 1.15f, fill)
        path.reset()
        path.moveTo(12f, 11.4f); path.lineTo(12f, 16.4f)
        c.drawPath(path, stroke21)
    }

    /** 一键清理：星芒法杖（大星芒 + 小星芒）。 */
    private fun drawSweep(c: Canvas) {
        path.reset()
        path.moveTo(4.4f, 19.6f); path.lineTo(13.4f, 10.6f)
        c.drawPath(path, stroke21)
        sparkle(c, 16.6f, 7.4f, 4.0f)
        sparkle(c, 9.0f, 5.4f, 2.2f)
    }

    /** 四角星芒（填充），复用 path 缓冲。 */
    private fun sparkle(c: Canvas, cx: Float, cy: Float, r: Float) {
        val k = r * 0.16f
        path.reset()
        path.moveTo(cx, cy - r)
        path.quadTo(cx + k, cy - k, cx + r, cy)
        path.quadTo(cx + k, cy + k, cx, cy + r)
        path.quadTo(cx - k, cy + k, cx - r, cy)
        path.quadTo(cx - k, cy - k, cx, cy - r)
        path.close()
        c.drawPath(path, fill)
    }

    private fun arc(c: Canvas, cx: Float, cy: Float, r: Float, start: Float, sweep: Float) {
        oval2.set(cx - r, cy - r, cx + r, cy + r)
        c.drawArc(oval2, start, sweep, false, stroke)
    }
}
