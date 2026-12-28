package com.sour.duoglide.overlay

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.fonts.Font
import android.graphics.fonts.FontFamily
import android.graphics.fonts.FontStyle
import com.sour.duoglide.core.anim.MotionMath
import com.sour.duoglide.core.prefs.Prefs
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * DuoGlide · Material 3 Expressive Canvas 绘制引擎。
 *
 * 设计真源：`原型/性能检测台/tokens.css`（颜色 + 形状系统）与 `原型/性能检测台/index.html`
 * （Hero 光学渐变、媒体卡、联动形态按钮、粗胶囊滑块、M3 开关、分段进度条）。
 *
 * ## 零分配约定
 * 所有 Paint / Path / Matrix / FloatArray 都是字段，类初始化时创建一次；
 * 渐变 Shader 只在 [apply] 切换主题时重建，绘制时仅用 `setLocalMatrix` 把「单位空间渐变」
 * 映射到当前矩形 —— 因此 `onDraw` 内没有任何 `new`、没有 `intArrayOf`、没有字符串拼接。
 * （唯一的例外是首帧为未知配色的曲线面积缓存一次 Shader，之后全部命中缓存。）
 *
 * ## 用法
 * ```
 * private val m3 = M3Theme()
 * override fun onDraw(c: Canvas) {
 *     m3.syncFromContext(context)          // 主题变了才重建渐变，返回是否变化
 *     m3.drawStageBackground(c, w, h)
 *     m3.drawHeroSurface(c, 20f, 20f, w - 20f, 346f)
 * }
 * ```
 *
 * 单线程使用（主线程 onDraw / 绘制准备阶段），不是线程安全的。
 */
class M3Theme {

    // ==================================================================
    // 主题状态
    // ==================================================================

    /** 当前生效的完整令牌。只能通过 [apply] / [syncFromContext] 改变，避免 Shader 与颜色脱节。 */
    var tokens: M3Tokens = M3Palettes.DEFAULT_TOKENS
        private set

    /** 当前色板 id（已归一化为 M3Palettes 中的合法 id）。 */
    var paletteId: String = M3Palettes.DEFAULT_ID
        private set

    /** 当前是否深色。 */
    var isDark: Boolean = false
        private set

    /**
     * 切换到指定色板 / 明暗。**只有真正变化时才重建缓存的渐变**。
     * @return 是否发生了变化（调用方可据此决定是否刷新其它缓存）
     */
    fun apply(paletteId: String, dark: Boolean): Boolean {
        val spec = M3Palettes.byId(paletteId)
        val changed = this.paletteId != spec.id || this.isDark != dark
        this.paletteId = spec.id
        this.isDark = dark
        this.tokens = if (dark) spec.dark else spec.light
        if (changed) rebuildShaders()
        return changed
    }

    /**
     * 从 [Prefs] + 系统夜间模式同步主题。
     * `KEY_THEME_MODE = 0` 时跟随系统（`uiMode and UI_MODE_NIGHT_MASK`）。
     * @return 是否发生了变化
     */
    fun syncFromContext(context: Context): Boolean {
        M3Fonts.ensure(context)
        displayTf = M3Fonts.display
        boldTf = M3Fonts.bold
        semiboldTf = M3Fonts.semiBold
        mediumTf = M3Fonts.medium
        regularTf = M3Fonts.regular
        val mode = Prefs.themeMode(context)
        val dark = when (mode) {
            Prefs.THEME_MODE_LIGHT -> false
            Prefs.THEME_MODE_DARK -> true
            else -> (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
        }
        return apply(Prefs.paletteId(context), dark)
    }

    // ==================================================================
    // 字体排印（Android 10+ 可变字重，真 weight 而非伪粗体）
    // ==================================================================

    private var displayTf: Typeface = TF_DISPLAY
    private var boldTf: Typeface = TF_BOLD
    private var semiboldTf: Typeface = TF_SEMIBOLD
    private var mediumTf: Typeface = TF_MEDIUM
    private var regularTf: Typeface = TF_REGULAR
    val tfDisplay: Typeface get() = displayTf
    val tfBold: Typeface get() = boldTf
    val tfSemiBold: Typeface get() = semiboldTf
    val tfMedium: Typeface get() = mediumTf
    val tfRegular: Typeface get() = regularTf
    val tfMono: Typeface = TF_MONO

    // ==================================================================
    // 复用画笔与几何对象（全部一次性创建）
    // ==================================================================

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val measurePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    private val heroPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val heroGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val heroShadePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val mediaPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val mediaGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sparkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val sparkFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    private val path = Path()
    private val clipPath = Path()
    private val sparkFillPath = Path()
    private val tmpMatrix = Matrix()
    /** 四角圆角 [tl, tl, tr, tr, br, br, bl, bl]，喂给 Path.addRoundRect。 */
    private val radii = FloatArray(8)

    // ---- 缓存的渐变（apply 时重建，绘制时只 setLocalMatrix） ----
    private var heroGrad: LinearGradient? = null
    private var heroGlowGrad: RadialGradient? = null
    private var mediaGrad: LinearGradient? = null
    private var mediaGlowGrad: RadialGradient? = null

    /** Hero 右下暗角：rgba(0,0,0,.16) → 透明，与主题无关，创建一次即可。 */
    private val heroShadeGrad: RadialGradient = RadialGradient(
        0f, 0f, 1f,
        intArrayOf(0x29000000, 0x00000000),
        floatArrayOf(0f, 1f),
        Shader.TileMode.CLAMP,
    )

    // ---- 曲线面积渐变缓存（按颜色对缓存，稳态零分配） ----
    private val sparkShaderCache = arrayOfNulls<LinearGradient>(SPARK_STYLE_SLOTS)
    private val sparkShaderTop = IntArray(SPARK_STYLE_SLOTS)
    private val sparkShaderBottom = IntArray(SPARK_STYLE_SLOTS)
    private var sparkShaderCount = 0
    private var sparkShaderCursor = 0

    // ---- 曲线采样点（Catmull-Rom 控制点复用缓冲） ----
    private val sparkX = FloatArray(SPARK_CAPACITY)
    private val sparkY = FloatArray(SPARK_CAPACITY)

    init {
        rebuildShaders()
    }

    // ==================================================================
    // Shader 构建与映射
    // ==================================================================

    private fun rebuildShaders() {
        val t = tokens
        // 单位空间（0,0 → 1,0）线性渐变，方向与长度全部交给 Matrix，从而对任意矩形复用同一 Shader。
        heroGrad = LinearGradient(0f, 0f, 1f, 0f, t.heroBg1, t.heroBg2, Shader.TileMode.CLAMP)
        heroGlowGrad = RadialGradient(
            0f, 0f, 1f,
            intArrayOf(t.heroGlow, withAlpha(t.heroGlow, (alphaOf(t.heroGlow) * 0.42f).toInt()), withAlpha(t.heroGlow, 0)),
            floatArrayOf(0f, 0.46f, 1f),
            Shader.TileMode.CLAMP,
        )
        mediaGrad = LinearGradient(0f, 0f, 1f, 0f, t.mediaBg1, t.mediaBg2, Shader.TileMode.CLAMP)
        mediaGlowGrad = RadialGradient(
            0f, 0f, 1f,
            intArrayOf(withAlpha(brightAccent(t), 0x38), withAlpha(brightAccent(t), 0x00)),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP,
        )
        // 预热常用曲线填充色，保证首帧也不分配。
        sparkShaderCount = 0
        sparkShaderCursor = 0
        prewarmSpark(t.heroChartFillTop, t.heroChartFillBottom)
        prewarmSpark(withAlpha(t.sparkCpu, 0x38), withAlpha(t.sparkCpu, 0))
        prewarmSpark(withAlpha(t.sparkGpu, 0x38), withAlpha(t.sparkGpu, 0))
        prewarmSpark(withAlpha(t.sparkPwr, 0x38), withAlpha(t.sparkPwr, 0))
    }

    private fun prewarmSpark(top: Int, bottom: Int) {
        sparkShader(top, bottom)
    }

    /** 取（或惰性创建并缓存）一组上下色的竖向渐变；稳态下只做整数比较。 */
    private fun sparkShader(top: Int, bottom: Int): LinearGradient? {
        for (i in 0 until sparkShaderCount) {
            if (sparkShaderTop[i] == top && sparkShaderBottom[i] == bottom) return sparkShaderCache[i]
        }
        val g = LinearGradient(0f, 0f, 0f, 1f, top, bottom, Shader.TileMode.CLAMP)
        val slot = if (sparkShaderCount < SPARK_STYLE_SLOTS) {
            sparkShaderCount++
        } else {
            sparkShaderCursor = (sparkShaderCursor + 1) % SPARK_STYLE_SLOTS
            sparkShaderCursor
        }
        sparkShaderCache[slot] = g
        sparkShaderTop[slot] = top
        sparkShaderBottom[slot] = bottom
        return g
    }

    /** 把「水平单位渐变」映射到矩形内、按 CSS 角度（0° 向上 / 90° 向右）真实铺开。 */
    private fun mapLinear(shader: Shader?, angleDeg: Float, l: Float, t: Float, r: Float, b: Float) {
        if (shader == null) return
        val w = r - l
        val h = b - t
        if (w <= 0f || h <= 0f) return
        val rad = angleDeg * (PI / 180.0)
        val dx = sin(rad).toFloat()
        val dy = -cos(rad).toFloat()
        // CSS 渐变线长度：|w·sinθ| + |h·cosθ|
        val len = abs(w * dx) + abs(h * dy)
        if (len <= 0.0001f) return
        tmpMatrix.setScale(len, 1f)
        tmpMatrix.postRotate(angleDeg - 90f)
        tmpMatrix.postTranslate(
            (l + r) * 0.5f - dx * len * 0.5f,
            (t + b) * 0.5f - dy * len * 0.5f,
        )
        shader.setLocalMatrix(tmpMatrix)
    }

    /** 把「单位径向渐变」映射成以 (cx,cy) 为心、rx×ry 为半径的椭圆。 */
    private fun mapRadial(shader: Shader?, cx: Float, cy: Float, rx: Float, ry: Float) {
        if (shader == null || rx <= 0f || ry <= 0f) return
        tmpMatrix.setScale(rx, ry)
        tmpMatrix.postTranslate(cx, cy)
        shader.setLocalMatrix(tmpMatrix)
    }

    // ==================================================================
    // 1 · 舞台背景
    // ==================================================================

    /** 铺满纯净的 Material You 表面色（不再有 B 版的拉丝 / 噪点 / 螺钉）。 */
    fun drawStageBackground(c: Canvas, w: Float, h: Float) {
        fillPaint.shader = null
        fillPaint.color = tokens.surface
        fillPaint.alpha = alphaOf(tokens.surface)
        c.drawRect(0f, 0f, w, h, fillPaint)
    }

    // ==================================================================
    // 2 · 色调卡片
    // ==================================================================

    /**
     * M3 色调卡片：可选柔和扩散阴影 + 圆角实心 + 1px 描边 + 顶部 1px 内高光。
     *
     * @param elevated 抬起态：叠加低 alpha 的柔和阴影（不用旧版硬边黑阴影）
     */
    fun drawTonalCard(
        c: Canvas,
        l: Float, t: Float, r: Float, b: Float,
        radius: Float,
        bgColor: Int,
        borderColor: Int = tokens.hairline,
        highlight: Boolean = true,
        elevated: Boolean = false,
    ) {
        if (r <= l || b <= t) return
        if (elevated) {
            // CSS --shadow-card: 0 2px 8px rgba(16,30,22,.035) (dark: 0 2px 10px rgba(0,0,0,.18))
            drawDropShadow(
                c, l, t, r, b, radius,
                blurRadius = if (isDark) 10f else 8f,
                dy = 2f, shadowColor = tokens.shadowCard, fillColor = bgColor,
            )
        }

        fillPaint.shader = null
        fillPaint.color = bgColor
        fillPaint.alpha = alphaOf(bgColor)
        c.drawRoundRect(l, t, r, b, radius, radius, fillPaint)

        if (highlight) {
            strokePaint.shader = null
            strokePaint.color = tokens.cardHighlight
            strokePaint.strokeWidth = 1.2f
            strokePaint.alpha = alphaOf(tokens.cardHighlight)
            c.drawLine(l + radius, t + 1.1f, r - radius, t + 1.1f, strokePaint)
        }
        strokePaint.color = borderColor
        strokePaint.strokeWidth = 1f
        strokePaint.alpha = alphaOf(borderColor)
        val ir = (radius - 0.5f).coerceAtLeast(0f)
        c.drawRoundRect(l + 0.5f, t + 0.5f, r - 0.5f, b - 0.5f, ir, ir, strokePaint)
    }

    /**
     * 硬件加速原生高斯投影（Android 10+ 硬件 Canvas 原生支持 setShadowLayer，零分配无硬边）。
     */
    fun drawDropShadow(
        c: Canvas,
        l: Float, t: Float, r: Float, b: Float,
        radius: Float,
        blurRadius: Float,
        dy: Float,
        shadowColor: Int,
        fillColor: Int = tokens.surfaceContainerLowest,
        dx: Float = 0f,
    ) {
        if (r <= l || b <= t || alphaOf(shadowColor) <= 0) return
        shadowPaint.color = fillColor
        shadowPaint.alpha = alphaOf(fillColor).coerceAtLeast(1)
        shadowPaint.setShadowLayer(blurRadius, dx, dy, shadowColor)
        c.drawRoundRect(l, t, r, b, radius, radius, shadowPaint)
    }

    /**
     * 主题主色胶囊投影（CSS `--shadow-pill: 0 4px 12px rgba(primary, 0.22)` / 夜间 `0 4px 14px rgba(0,0,0,0.30)`）。
     */
    fun drawPillShadow(c: Canvas, l: Float, t: Float, r: Float, b: Float, radius: Float, fillColor: Int = tokens.primary) {
        val sc = if (isDark) 0x4D000000 else withAlpha(tokens.primary, 0x38)
        drawDropShadow(
            c, l, t, r, b, radius,
            blurRadius = if (isDark) 12f else 10f,
            dy = 4f, shadowColor = sc, fillColor = fillColor,
        )
    }

    // ==================================================================
    // 3 · Hero 光学表面
    // ==================================================================

    /**
 * Hero 曲面屏帧率卡：155° 光学渐变 + 左上柔光 + 右下暗角 + 顶部 1px 高光。
     * 渐变 Shader 全部预先创建，此处只更新 Matrix。
     */
    fun drawHeroSurface(c: Canvas, l: Float, t: Float, r: Float, b: Float, radius: Float = 40f) {
        if (r <= l || b <= t) return
        val w = r - l
        val h = b - t

        // CSS --shadow-hero: 0 18px 40px rgba(hero, .22)
        drawDropShadow(
            c, l, t, r, b, radius,
            blurRadius = if (isDark) 30f else 26f,
            dy = 14f, shadowColor = tokens.shadowHero, fillColor = tokens.heroBg2,
        )

        clipPath.reset()
        clipPath.addRoundRect(l, t, r, b, radius, radius, Path.Direction.CW)
        val save = c.save()
        c.clipPath(clipPath)

        mapLinear(heroGrad, HERO_GRADIENT_ANGLE, l, t, r, b)
        heroPaint.shader = heroGrad
        heroPaint.alpha = 255
        c.drawRect(l, t, r, b, heroPaint)

        // 左上 14% / 0% 处的柔光（对应 CSS `radial-gradient(620px 340px at 14% 0%)`）
        mapRadial(heroGlowGrad, l + w * 0.14f, t, w * 0.48f, h * 1.06f)
        heroGlowPaint.shader = heroGlowGrad
        heroGlowPaint.alpha = 255
        c.drawRect(l, t, r, b, heroGlowPaint)

        // 右下暗角，增加体积与光泽对比
        mapRadial(heroShadeGrad, l + w * 0.94f, b, w * 0.38f, h * 0.95f)
        heroShadePaint.shader = heroShadeGrad
        heroShadePaint.alpha = 255
        c.drawRect(l, t, r, b, heroShadePaint)

        c.restoreToCount(save)

        strokePaint.shader = null
        strokePaint.color = tokens.heroLine
        strokePaint.strokeWidth = 1f
        strokePaint.alpha = alphaOf(tokens.heroLine)
        val ir = (radius - 0.5f).coerceAtLeast(0f)
        c.drawRoundRect(l + 0.5f, t + 0.5f, r - 0.5f, b - 0.5f, ir, ir, strokePaint)

        strokePaint.color = tokens.heroGlassBorder
        strokePaint.strokeWidth = 1.4f
        strokePaint.alpha = alphaOf(tokens.heroGlassBorder)
        c.drawLine(l + radius * 0.92f, t + 1.2f, r - radius * 0.92f, t + 1.2f, strokePaint)
    }

    // ==================================================================
    // 4 · 媒体播放表面
    // ==================================================================

    /** 媒体卡：150° 深色渐变 + 左上品牌柔光 + 10% 白描边 + 顶部高光。 */
    fun drawMediaSurface(c: Canvas, l: Float, t: Float, r: Float, b: Float, radius: Float = 26f) {
        if (r <= l || b <= t) return
        val w = r - l
        val h = b - t

        // 媒体卡 / 触控板大卡柔和深色扩散投影
        drawDropShadow(
            c, l, t, r, b, radius,
            blurRadius = if (isDark) 24f else 20f,
            dy = 10f, shadowColor = if (isDark) 0x52000000 else 0x260A1812, fillColor = tokens.mediaBg2,
        )

        clipPath.reset()
        clipPath.addRoundRect(l, t, r, b, radius, radius, Path.Direction.CW)
        val save = c.save()
        c.clipPath(clipPath)

        mapLinear(mediaGrad, MEDIA_GRADIENT_ANGLE, l, t, r, b)
        mediaPaint.shader = mediaGrad
        mediaPaint.alpha = 255
        c.drawRect(l, t, r, b, mediaPaint)

        mapRadial(mediaGlowGrad, l, t, w * 0.42f, h * 0.92f)
        mediaGlowPaint.shader = mediaGlowGrad
        mediaGlowPaint.alpha = 255
        c.drawRect(l, t, r, b, mediaGlowPaint)

        c.restoreToCount(save)

        strokePaint.shader = null
        strokePaint.color = tokens.mediaStroke
        strokePaint.strokeWidth = 1f
        strokePaint.alpha = alphaOf(tokens.mediaStroke)
        val ir = (radius - 0.5f).coerceAtLeast(0f)
        c.drawRoundRect(l + 0.5f, t + 0.5f, r - 0.5f, b - 0.5f, ir, ir, strokePaint)

        strokePaint.color = tokens.heroGlassBorder
        strokePaint.strokeWidth = 1.3f
        strokePaint.alpha = alphaOf(tokens.heroGlassBorder)
        c.drawLine(l + radius * 0.9f, t + 1.1f, r - radius * 0.9f, t + 1.1f, strokePaint)
    }

    // ==================================================================
    // 5 · 四角独立圆角
    // ==================================================================

    /**
     * 四角独立圆角矩形（Connected Button Group 必备：外角 28 / 内角 12 / 选中 999 全胶囊）。
     * Path + FloatArray(8) 复用，不产生任何对象。
     */
    fun drawRoundRectRadii(
        c: Canvas,
        l: Float, t: Float, r: Float, b: Float,
        tl: Float, tr: Float, br: Float, bl: Float,
        fillColor: Int,
        strokeColor: Int = 0,
        strokeWidth: Float = 1f,
    ) {
        if (r <= l || b <= t) return
        radii[0] = tl; radii[1] = tl
        radii[2] = tr; radii[3] = tr
        radii[4] = br; radii[5] = br
        radii[6] = bl; radii[7] = bl
        path.reset()
        path.addRoundRect(l, t, r, b, radii, Path.Direction.CW)

        fillPaint.shader = null
        fillPaint.color = fillColor
        fillPaint.alpha = alphaOf(fillColor)
        c.drawPath(path, fillPaint)

        if (strokeColor != 0 && alphaOf(strokeColor) > 0 && strokeWidth > 0f) {
            strokePaint.shader = null
            strokePaint.color = strokeColor
            strokePaint.strokeWidth = strokeWidth
            strokePaint.alpha = alphaOf(strokeColor)
            c.drawPath(path, strokePaint)
        }
    }

    // ==================================================================
    // 6 · Android 16 联动形态按钮（Connected Button Group）
    // ==================================================================

    /**
     * 联动形态分段按钮。
     *
     * - 未选中：外侧端角 `28f`、内侧邻接角 `12f`，底 `surfaceContainerLowest`
     *   （深色用 `surfaceContainerHigh`），描边 `outlineVariant`；
     * - 选中：四角瞬间变形为完整胶囊 `(b-t)/2`，底 `primary`；
     * - 按压：围绕中心按 [pressScale] 缩小。
     */
    fun drawConnectedSegment(
        c: Canvas,
        l: Float, t: Float, r: Float, b: Float,
        isFirst: Boolean,
        isLast: Boolean,
        selected: Boolean,
        pressScale: Float = 1f,
        selectedBlend: Float = 0f,
        unselectedBg: Int = 0,
        unselectedBorder: Boolean = true,
    ) {
        if (r <= l || b <= t) return
        val blend = if (selected) 0f else selectedBlend.coerceIn(0f, 1f)
        if (!selected && blend >= 0.98f) return

        val cap = (b - t) * 0.5f
        val tl: Float
        val tr: Float
        val br: Float
        val bl: Float
        if (selected) {
            tl = cap; tr = cap; br = cap; bl = cap
        } else {
            val baseTl = if (isFirst) SEG_OUTER_RADIUS else SEG_INNER_RADIUS
            val baseTr = if (isLast) SEG_OUTER_RADIUS else SEG_INNER_RADIUS
            val baseBr = if (isLast) SEG_OUTER_RADIUS else SEG_INNER_RADIUS
            val baseBl = if (isFirst) SEG_OUTER_RADIUS else SEG_INNER_RADIUS
            tl = baseTl + (cap - baseTl) * blend
            tr = baseTr + (cap - baseTr) * blend
            br = baseBr + (cap - baseBr) * blend
            bl = baseBl + (cap - baseBl) * blend
        }

        val sc = pressScale.coerceIn(0.60f, 1f)
        val save = c.save()
        if (sc < 0.999f) c.scale(sc, sc, (l + r) * 0.5f, (t + b) * 0.5f)

        if (selected) {
            drawPillShadow(c, l, t, r, b, cap, tokens.primary)
        }

        val bg = when {
            selected -> tokens.primary
            unselectedBg != 0 -> unselectedBg
            isDark -> tokens.surfaceContainerHigh
            else -> tokens.surfaceContainerLowest
        }
        val vis = 1f - blend
        drawRoundRectRadii(
            c, l, t, r, b, tl, tr, br, bl,
            fillColor = if (vis < 0.999f) withAlpha(bg, vis) else bg,
            strokeColor = if (selected || !unselectedBorder) 0 else if (vis < 0.999f) withAlpha(tokens.outlineVariant, vis) else tokens.outlineVariant,
            strokeWidth = 1f,
        )
        if (!selected && vis > 0.05f) {
            strokePaint.shader = null
            strokePaint.color = tokens.cardHighlight
            strokePaint.strokeWidth = 1.1f
            strokePaint.alpha = (alphaOf(tokens.cardHighlight) * vis).toInt().coerceIn(0, 255)
            c.drawLine(l + tl, t + 1f, r - tr, t + 1f, strokePaint)
        }
        c.restoreToCount(save)
    }

    // ==================================================================
    // 7 · Android 16 粗胶囊滑块
    // ==================================================================

    /**
     * 粗胶囊滑块（视觉基准高 56px，按传入矩形等比缩放）。
     *
     * 轨道 `surfaceContainerHigh` → 左侧激活填充（最小宽 56px 以容纳图标，右端 12 圆角、
     * 与手柄之间 6px 留白）→ 24px 图标 → 5×32 竖条手柄。
     *
     * ## 满格融合（p == 1 严丝合缝）
     * 最后 10%（0.90 → 1.00）由 [MotionMath.smoothstep] 丝滑过渡：填充右端 `lerp(normal, r)`、
     * 右端圆角 `lerp(12k, cap)`、手柄 `lerp(normalX, r - 18k)` 且颜色融为 `onPrimary` 半透明白
     * —— 于是 `progress == 1f` 时填充严丝合缝顶满整条轨道，左右对称成饱满胶囊、零灰色空尾巴；
     * 而中段仍保留「填充 + 6px 间隙 + 竖条手柄」的原有形态。
     */
    fun drawThickSlider(
        c: Canvas,
        l: Float, t: Float, r: Float, b: Float,
        progress: Float,
        iconId: Int,
        accentColor: Int = tokens.primary,
    ) {
        if (r <= l || b <= t) return
        val h = b - t
        val k = h / 56f                      // 以 56px 视觉基准等比缩放
        val cap = h * 0.5f
        val cy = (t + b) * 0.5f
        val p = progress.coerceIn(0f, 1f)

        val minFill = 56f * k
        val barW = 5f * k
        val gap = 6f * k
        // 满格融合因子：只在最后 10% 区间内平滑生效
        val fullT = MotionMath.smoothstep(0.90f, 1.0f, p)
        // 中段普通态：手柄中心留出左右安全边，避免贴边或被图标泡吞掉
        val normalHandleX = (l + (r - l) * p).coerceIn(l + minFill + gap + barW, r - 18f * k)
        val normalFillRight = (normalHandleX - barW * 0.5f - gap).coerceIn(l + minFill, r)
        // 满格融合态：填充顶满 r、右端圆角长成胶囊、手柄内收为内侧高光竖标
        val fillRight = MotionMath.lerp(normalFillRight, r, fullT)
        val rightR = MotionMath.lerp(12f * k, cap, fullT)
        val handleX = MotionMath.lerp(normalHandleX, r - 18f * k, fullT)
        val handleColor = lerpColor(accentColor, withAlpha(tokens.onPrimary, 215), fullT)

        // 轨道
        drawPill(c, l, t, r, b, tokens.surfaceContainerHigh)

        // 激活填充（中段右端 12 圆角、满格时与左端对称成胶囊）
        drawRoundRectRadii(c, l, t, fillRight, b, cap, rightR, rightR, cap, accentColor)

        // 左侧图标：坐在 56px 圆泡中心
        if (iconId >= 0) {
            Icons.draw(c, iconId, l + 28f * k, cy, 24f * k, tokens.onPrimary)
        }

        // 竖条手柄（满格时内收为胶囊内侧一抹白色高光竖标）
        fillPaint.shader = null
        fillPaint.color = handleColor
        fillPaint.alpha = alphaOf(handleColor)
        c.drawRoundRect(
            handleX - barW * 0.5f, cy - 16f * k,
            handleX + barW * 0.5f, cy + 16f * k,
            barW * 0.5f, barW * 0.5f, fillPaint,
        )
        // 中段：手柄中心 1px 柔和高光，让竖条更锐利（满格融合后不再叠白线）
        if (fullT < 0.999f) {
            strokePaint.shader = null
            strokePaint.color = 0x40FFFFFF
            strokePaint.strokeWidth = 1f
            strokePaint.alpha = ((1f - fullT) * 0x40).toInt().coerceIn(1, 0x40)
            c.drawLine(handleX, cy - 12f * k, handleX, cy + 12f * k, strokePaint)
        }
    }

    // ==================================================================
    // 8 · M3 开关
    // ==================================================================

    /** 64×40 药丸开关（视觉基准，按矩形等比缩放），支持 0..1 平滑动画。 */
    fun drawM3Switch(c: Canvas, l: Float, t: Float, r: Float, b: Float, animProgress: Float) {
        if (r <= l || b <= t) return
        val h = b - t
        val k = h / 40f
        val p = animProgress.coerceIn(0f, 1f)
        val cy = (t + b) * 0.5f

        // 轨道：关闭 surfaceContainerHighest + 2px outline 描边 → 开启 primary
        val track = lerpColor(tokens.surfaceContainerHighest, tokens.primary, p)
        val strokeColor = if (p > 0.94f) 0 else withAlpha(tokens.outline, ((1f - p) * 210f).toInt())
        drawPill(c, l, t, r, b, track, strokeColor, 2f * k)

        // 圆点：直径 18 → 26，颜色 outline → onPrimary
        val dotD = (18f + 8f * p) * k
        val offCx = l + 20f * k
        val onCx = r - 20f * k
        val kx = offCx + (onCx - offCx) * p
        val dotColor = lerpColor(tokens.outline, tokens.onPrimary, p)
        fillPaint.shader = null
        fillPaint.color = dotColor
        fillPaint.alpha = alphaOf(dotColor)
        c.drawCircle(kx, cy, dotD * 0.5f, fillPaint)

        // 对勾：0.7 之后淡入，颜色取 primary
        if (p > 0.7f) {
            val a = ((p - 0.7f) / 0.3f * 235f).toInt().coerceIn(0, 235)
            path.reset()
            path.moveTo(kx - 4.6f * k, cy + 0.3f * k)
            path.lineTo(kx - 1.2f * k, cy + 3.4f * k)
            path.lineTo(kx + 4.8f * k, cy - 3.6f * k)
            strokePaint.shader = null
            strokePaint.color = tokens.primary
            strokePaint.strokeWidth = 2.2f * k
            strokePaint.alpha = a
            c.drawPath(path, strokePaint)
        }
    }

    // ==================================================================
    // 9 · 分段进度条
    // ==================================================================

    /**
     * M3 Expressive 分段进度条：左段填充 + 5px 间断 + 右段圆角底轨 + 右端 4px 终止圆点。
     * 视觉基准高 10px，按矩形等比缩放。
     */
    fun drawSegmentedProgressBar(
        c: Canvas,
        l: Float, t: Float, r: Float, b: Float,
        progress: Float,
        fillColor: Int = tokens.primary,
        trackColor: Int = tokens.surfaceContainerHigh,
    ) {
        if (r <= l || b <= t) return
        val h = b - t
        val k = h / 10f
        val cy = (t + b) * 0.5f
        val p = progress.coerceIn(0f, 1f)
        val gap = 5f * k
        val dot = 4f * k
        val filledRight = l + (r - l) * p

        // 右段底轨
        val trackLeft = filledRight + gap
        val trackRight = r - dot
        if (trackRight - trackLeft > 1f) drawPill(c, trackLeft, t, trackRight, b, trackColor)

        // 左段填充
        if (filledRight - l > h) drawPill(c, l, t, filledRight, b, fillColor)

        // 右端终止圆点（满进度时让位给填充条末端，不再画）
        if (p < 0.995f) {
            fillPaint.shader = null
            fillPaint.color = trackColor
            fillPaint.alpha = alphaOf(trackColor)
            c.drawCircle(r - dot * 0.5f, cy, dot * 0.5f, fillPaint)
        }
    }

    // ==================================================================
    // 10 · 丝滑折线（Catmull-Rom → 三次贝塞尔）
    // ==================================================================

    /**
     * 中点平滑的实时曲线：三次贝塞尔 + 可选面积渐变 + 右端呼吸亮点。
     * 复用 [sparkX] / [sparkY] / [path] / [sparkFillPath]，稳态零分配。
     *
     * @param count 有效点数（可小于 [values].size）
     * @param minV 纵轴下界（<= 该值贴底）
     * @param maxV 纵轴上界（>= 该值贴顶）
     * @param drawEndDot 是否画右端亮点（FPS 大图用）
     */
    fun drawSmoothSparkline(
        c: Canvas,
        l: Float, t: Float, r: Float, b: Float,
        values: FloatArray,
        count: Int,
        minV: Float,
        maxV: Float,
        lineColor: Int,
        fillTopColor: Int = 0,
        fillBottomColor: Int = 0,
        strokeWidth: Float = 2.8f,
        drawEndDot: Boolean = false,
    ) {
        val n = minOf(count, values.size, SPARK_CAPACITY)
        if (n < 2) return
        val w = r - l
        val h = b - t
        if (w <= 0f || h <= 0f) return

        val span = if (maxV - minV <= 0f) 1f else (maxV - minV)
        val stepX = w / (n - 1)
        for (i in 0 until n) {
            val norm = ((values[i] - minV) / span).coerceIn(0f, 1f)
            sparkX[i] = l + i * stepX
            sparkY[i] = b - norm * h
        }

        // Catmull-Rom：c1 = p1 + (p2-p0)/6，c2 = p2 - (p3-p1)/6
        path.reset()
        path.moveTo(sparkX[0], sparkY[0])
        var i = 0
        while (i < n - 1) {
            val p0x = if (i == 0) sparkX[0] else sparkX[i - 1]
            val p0y = if (i == 0) sparkY[0] else sparkY[i - 1]
            val p1x = sparkX[i]
            val p1y = sparkY[i]
            val p2x = sparkX[i + 1]
            val p2y = sparkY[i + 1]
            val p3x = if (i + 2 < n) sparkX[i + 2] else sparkX[n - 1]
            val p3y = if (i + 2 < n) sparkY[i + 2] else sparkY[n - 1]
            path.cubicTo(
                p1x + (p2x - p0x) / 6f, p1y + (p2y - p0y) / 6f,
                p2x - (p3x - p1x) / 6f, p2y - (p3y - p1y) / 6f,
                p2x, p2y,
            )
            i++
        }

        if (alphaOf(fillTopColor) > 0 || alphaOf(fillBottomColor) > 0) {
            val grad = sparkShader(fillTopColor, fillBottomColor)
            if (grad != null) {
                sparkFillPath.rewind()
                sparkFillPath.addPath(path)
                sparkFillPath.lineTo(sparkX[n - 1], b)
                sparkFillPath.lineTo(sparkX[0], b)
                sparkFillPath.close()
                // 单位竖向渐变 → 当前矩形
                tmpMatrix.setScale(1f, h)
                tmpMatrix.postTranslate(0f, t)
                grad.setLocalMatrix(tmpMatrix)
                sparkFillPaint.shader = grad
                sparkFillPaint.alpha = 255
                c.drawPath(sparkFillPath, sparkFillPaint)
                sparkFillPaint.shader = null
            }
        }

        sparkPaint.shader = null
        sparkPaint.color = lineColor
        sparkPaint.strokeWidth = strokeWidth
        sparkPaint.alpha = alphaOf(lineColor)
        c.drawPath(path, sparkPaint)

        if (drawEndDot) {
            val ex = sparkX[n - 1]
            val ey = sparkY[n - 1]
            fillPaint.shader = null
            fillPaint.color = lineColor
            fillPaint.alpha = (alphaOf(lineColor) * 0.20f).toInt().coerceIn(1, 255)
            c.drawCircle(ex, ey, strokeWidth * 2.7f, fillPaint)
            fillPaint.alpha = alphaOf(lineColor)
            c.drawCircle(ex, ey, strokeWidth * 1.7f, fillPaint)
        }
    }

    // ==================================================================
    // 11 · 全胶囊辅助
    // ==================================================================

    fun drawPill(
        c: Canvas,
        l: Float, t: Float, r: Float, b: Float,
        bgColor: Int,
        strokeColor: Int = 0,
        strokeWidth: Float = 1f,
    ) {
        val cap = (b - t) * 0.5f
        drawRoundRectRadii(c, l, t, r, b, cap, cap, cap, cap, bgColor, strokeColor, strokeWidth)
    }

    // ==================================================================
    // 12 · 模态弹层
    // ==================================================================

    /**
     * 模态遮罩：按 [progress] 渐入的深绿墨 scrim，让弹窗视觉焦点瞬间浮出。
     *
     * 浅色 `0x7A0A1711`（alpha 122）/ 深色 `0xAD040906`（alpha 173）。
     */
    fun drawSheetBackdrop(c: Canvas, w: Float, h: Float, progress: Float) {
        val p = progress.coerceIn(0f, 1f)
        if (p <= 0f) return
        val scrim = if (isDark) SHEET_SCRIM_DARK else SHEET_SCRIM_LIGHT
        fillPaint.shader = null
        fillPaint.color = scrim
        fillPaint.alpha = (alphaOf(scrim) * p).toInt().coerceIn(1, 255)
        c.drawRect(0f, 0f, w, h, fillPaint)
    }

    /**
     * Bottom Sheet / 弹层容器：**双层陶瓷质感**。
     *
     * 底层是 4 层大半径柔和扩散投影；容器底色取 [M3Tokens.surface]
     * （浅色 `#F2F7F1` / 深色 `#0E1511`，与原型 `.sheet { background: var(--surface) }` 一致），
     * 于是容器里所有 [M3Tokens.surfaceContainerLowest]（浅色纯白 / 深色更亮一级）卡片、
     * 列表行与未选中按钮立刻浮出「第二层陶瓷」的清透立体层次；再叠 1.2px 精致描边与顶部玻璃微光。
     */
    fun drawSheetContainer(c: Canvas, l: Float, t: Float, r: Float, b: Float, radius: Float = 38f) {
        if (r <= l || b <= t) return
        // 1 · 底层：CSS --shadow-sheet: 0 28px 72px rgba(8,18,13,.32) / dark 0 30px 80px rgba(0,0,0,.65)
        drawDropShadow(
            c, l, t, r, b, radius,
            blurRadius = if (isDark) 48f else 42f,
            dy = 20f, shadowColor = tokens.shadowSheet, fillColor = tokens.surface,
        )

        // 2 · 容器体：与原型一致的 surface（而非纯白 surfaceContainerLowest）
        fillPaint.shader = null
        fillPaint.color = tokens.surface
        fillPaint.alpha = alphaOf(tokens.surface)
        c.drawRoundRect(l, t, r, b, radius, radius, fillPaint)

        // 3 · 顶部极细玻璃微光（1.2px）
        strokePaint.shader = null
        strokePaint.color = tokens.cardHighlight
        strokePaint.strokeWidth = 1.2f
        strokePaint.alpha = alphaOf(tokens.cardHighlight)
        c.drawLine(l + radius * 0.9f, t + 1.1f, r - radius * 0.9f, t + 1.1f, strokePaint)

        // 4 · 精致 1.2px 描边：浅色 outlineVariant(α210)，深色 8% 白
        val border = if (isDark) withAlpha(0xFFFFFFFF.toInt(), 30) else withAlpha(tokens.outlineVariant, 210)
        strokePaint.color = border
        strokePaint.strokeWidth = 1.2f
        strokePaint.alpha = alphaOf(border)
        val ir = (radius - 0.5f).coerceAtLeast(0f)
        c.drawRoundRect(l + 0.6f, t + 0.6f, r - 0.6f, b - 0.6f, ir, ir, strokePaint)
    }

    // ==================================================================
    // 13 · 文本
    // ==================================================================

    /**
     * 左对齐文本。
     *
     * @param tf 字体（默认 [tfSemiBold]）
     * @param weight >0 时覆盖 [tf]，直接按字重取内置可变字体（400/500/600/700/800）
     * @param tabular 等宽数字（`tnum`），杜绝 FPS / 百分比每帧左右跳动
     */
    fun drawText(
        c: Canvas, str: String, x: Float, baseline: Float, size: Float, color: Int,
        tf: Typeface = tfSemiBold,
        weight: Int = 0,
        align: Paint.Align = Paint.Align.LEFT,
        letterSpacing: Float = 0f,
        tabular: Boolean = false,
        alpha: Float = 1f,
    ) {
        applyText(size, color, tf, weight, align, letterSpacing, tabular, alpha)
        c.drawText(str, x, baseline, textPaint)
    }

    /** 右对齐文本（x 为右边界）。 */
    fun drawTextRight(
        c: Canvas, str: String, xRight: Float, baseline: Float, size: Float, color: Int,
        tf: Typeface = tfSemiBold,
        weight: Int = 0,
        letterSpacing: Float = 0f,
        tabular: Boolean = false,
        alpha: Float = 1f,
    ) {
        applyText(size, color, tf, weight, Paint.Align.RIGHT, letterSpacing, tabular, alpha)
        c.drawText(str, xRight, baseline, textPaint)
    }

    /** 水平居中文本（x 为中心）。 */
    fun drawTextCenter(
        c: Canvas, str: String, cx: Float, baseline: Float, size: Float, color: Int,
        tf: Typeface = tfSemiBold,
        weight: Int = 0,
        letterSpacing: Float = 0f,
        tabular: Boolean = false,
        alpha: Float = 1f,
    ) {
        applyText(size, color, tf, weight, Paint.Align.CENTER, letterSpacing, tabular, alpha)
        c.drawText(str, cx, baseline, textPaint)
    }

    fun measureText(
        str: String,
        size: Float,
        tf: Typeface = tfMedium,
        letterSpacing: Float = 0f,
        tabular: Boolean = false,
    ): Float {
        measurePaint.textSize = size
        measurePaint.typeface = tf
        measurePaint.letterSpacing = letterSpacing
        measurePaint.fontFeatureSettings = if (tabular) TABULAR_FEATURE else null
        return measurePaint.measureText(str)
    }

    /** 单行省略号截断（会创建子串——调用方请缓存结果，勿在每帧对长文本调用）。 */
    fun ellipsize(
        str: String,
        maxWidth: Float,
        size: Float,
        tf: Typeface = tfSemiBold,
        letterSpacing: Float = 0f,
    ): String {
        if (str.isEmpty()) return str
        if (measureText(str, size, tf, letterSpacing) <= maxWidth) return str
        val ellW = measureText(ELLIPSIS, size, tf, letterSpacing)
        var len = str.length
        while (len > 1 && measureText(str.substring(0, len), size, tf, letterSpacing) + ellW > maxWidth) len--
        return str.substring(0, len) + ELLIPSIS
    }

    private fun applyText(
        size: Float,
        color: Int,
        tf: Typeface,
        weight: Int,
        align: Paint.Align,
        letterSpacing: Float,
        tabular: Boolean,
        alpha: Float,
    ) {
        textPaint.textSize = size
        textPaint.color = color
        textPaint.typeface = if (weight > 0) typefaceForWeight(weight) else tf
        textPaint.textAlign = align
        textPaint.letterSpacing = letterSpacing
        textPaint.fontFeatureSettings = if (tabular) TABULAR_FEATURE else null
        textPaint.alpha = (alphaOf(color) * alpha.coerceIn(0f, 1f)).toInt().coerceIn(0, 255)
    }

    private fun typefaceForWeight(weight: Int): Typeface = when {
        weight >= 800 -> tfDisplay
        weight >= 700 -> tfBold
        weight >= 600 -> tfSemiBold
        weight >= 500 -> tfMedium
        else -> tfRegular
    }

    // ==================================================================
    // 14 · 颜色工具
    // ==================================================================

    fun lerpColor(a: Int, b: Int, t: Float): Int {
        if (t <= 0f) return a
        if (t >= 1f) return b
        val inv = 1f - t
        val aa = (alphaOf(a) * inv + alphaOf(b) * t).toInt().coerceIn(0, 255)
        val rr = (((a shr 16) and 0xFF) * inv + ((b shr 16) and 0xFF) * t).toInt().coerceIn(0, 255)
        val gg = (((a shr 8) and 0xFF) * inv + ((b shr 8) and 0xFF) * t).toInt().coerceIn(0, 255)
        val bb = ((a and 0xFF) * inv + (b and 0xFF) * t).toInt().coerceIn(0, 255)
        return (aa shl 24) or (rr shl 16) or (gg shl 8) or bb
    }

    fun withAlpha(color: Int, alpha: Int): Int =
        (color and 0x00FFFFFF) or (alpha.coerceIn(0, 255) shl 24)

    fun withAlpha(color: Int, alpha: Float): Int =
        withAlpha(color, (alpha.coerceIn(0f, 1f) * 255f + 0.5f).toInt())

    fun alphaOf(color: Int): Int = color ushr 24

    /** 取「更亮的那个」品牌色，用于深色媒体卡上的柔光。 */
    private fun brightAccent(t: M3Tokens): Int =
        if (relativeLum(t.primary) >= relativeLum(t.primaryContainer)) t.primary else t.primaryContainer

    /** 整数化的相对亮度（sRGB 线性化，用于同族色之间的明暗比较）。 */
    private fun relativeLum(color: Int): Float {
        val r = linear(((color shr 16) and 0xFF) / 255f)
        val g = linear(((color shr 8) and 0xFF) / 255f)
        val b = linear((color and 0xFF) / 255f)
        return 0.2126f * r + 0.7152f * g + 0.0722f * b
    }

    private fun linear(v: Float): Float =
        if (v <= 0.03928f) v / 12.92f else Math.pow(((v + 0.055f) / 1.055f).toDouble(), 2.4).toFloat()

    // ==================================================================
    // 常量 / 共享字体
    // ==================================================================

    companion object {
/** Hero 光学渐变角度（CSS 约定：0° 向上；155° 与原型 `linear-gradient(155deg,…)` 像素级一致）。 */
const val HERO_GRADIENT_ANGLE = 155f
        /** 媒体卡渐变角度。 */
        const val MEDIA_GRADIENT_ANGLE = 150f

        /** 联动按钮外侧端角。 */
        const val SEG_OUTER_RADIUS = 28f
        /** 联动按钮内侧邻接角。 */
        const val SEG_INNER_RADIUS = 12f

        /** 弹层遮罩：浅色深绿墨 rgba(10,23,17,.478) —— 与原型 `.sheet-backdrop` 同族更深。 */
        const val SHEET_SCRIM_LIGHT: Int = 0x7A0A1711
        /** 弹层遮罩：深色近黑墨 rgba(4,9,6,.678)（alpha 173）。 */
        val SHEET_SCRIM_DARK: Int = 0xAD040906.toInt()

        private const val TABULAR_FEATURE = "tnum"
        private const val ELLIPSIS = "…"
        private const val SPARK_CAPACITY = 512
        private const val SPARK_STYLE_SLOTS = 8

        /** Display / 800 —— 大号数字与页面标题。 */
        val TF_DISPLAY: Typeface = Typeface.create(Typeface.SANS_SERIF, 800, false)
        /** Bold / 700。 */
        val TF_BOLD: Typeface = Typeface.create(Typeface.SANS_SERIF, 700, false)
        /** SemiBold / 600 —— 默认正文字重。 */
        val TF_SEMIBOLD: Typeface = Typeface.create(Typeface.SANS_SERIF, 600, false)
        /** Medium / 500。 */
        val TF_MEDIUM: Typeface = Typeface.create(Typeface.SANS_SERIF, 500, false)
        /** Regular / 400。 */
        val TF_REGULAR: Typeface = Typeface.create(Typeface.SANS_SERIF, 400, false)
        /** 等宽数字（时间、帧率、毫秒数值）。 */
        val TF_MONO: Typeface = Typeface.create(Typeface.MONOSPACE, 600, false)
    }
}

/**
 * 与设计稿 `tokens.css` 一致的 Outfit 拉丁/数字字体（SIL OFL 1.1）。
 * 静态实例化后的 5 个字重放在 assets/fonts/outfit_*.ttf；中文由系统 Noto Sans CJK 回退。
 * 若读取失败则保留系统 sans-serif 兜底，不影响启动。
 */
object M3Fonts {
    @Volatile private var loaded = false
    var display: Typeface = M3Theme.TF_DISPLAY; private set
    var bold: Typeface = M3Theme.TF_BOLD; private set
    var semiBold: Typeface = M3Theme.TF_SEMIBOLD; private set
    var medium: Typeface = M3Theme.TF_MEDIUM; private set
    var regular: Typeface = M3Theme.TF_REGULAR; private set

    fun ensure(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            try {
                val a = context.applicationContext.assets
                display = buildWeighted(a, "fonts/outfit_800.ttf", 800)
                bold = buildWeighted(a, "fonts/outfit_700.ttf", 700)
                semiBold = buildWeighted(a, "fonts/outfit_600.ttf", 600)
                medium = buildWeighted(a, "fonts/outfit_500.ttf", 500)
                regular = buildWeighted(a, "fonts/outfit_400.ttf", 400)
                loaded = true
            } catch (_: Throwable) {
                loaded = false
            }
        }
    }

    /** 用 CustomFallbackBuilder 为 Outfit 声明精确字重，使中文回退至同字重 Noto Sans CJK。 */
    private fun buildWeighted(assets: android.content.res.AssetManager, path: String, weight: Int): Typeface {
        val style = FontStyle(weight, FontStyle.FONT_SLANT_UPRIGHT)
        val font = Font.Builder(assets, path).setWeight(weight).setSlant(FontStyle.FONT_SLANT_UPRIGHT).build()
        return Typeface.CustomFallbackBuilder(FontFamily.Builder(font).build())
            .setStyle(style)
            .setSystemFallback("sans-serif")
            .build()
    }
}
