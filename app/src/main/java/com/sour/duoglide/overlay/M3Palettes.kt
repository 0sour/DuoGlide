package com.sour.duoglide.overlay

/**
 * DuoGlide · Material 3 Expressive 动态主题色板。
 *
 * **唯一真源**：`原型/性能检测台/tokens.css`。本文件逐条翻译该样式表中的 6 套配色
 * （emerald / cobalt / terracotta / iris / rose / graphite），每套含 Light 与 Dark 两个完整
 * [M3Tokens]。所有 rgba() 的 alpha 已按 `alpha = round(a * 255)` 精确换算。
 *
 * 关于「继承」：CSS 的层叠在这里必须显式还原 —— tokens.css 中
 * `html[data-palette="cobalt"]` 只覆盖了部分变量，未覆盖的（error / hero-text-2 /
 * hero-border / card-sheen / shadow-* 等）会回落到 `:root`（emerald light）或
 * `html[data-theme="dark"]`（emerald dark）。因此本文件用 `emeraldLight.copy(...)` /
 * `emeraldDark.copy(...)` 的方式书写其余 5 套色板：**只覆盖 tokens.css 里真正声明过的值，
 * 其余一律继承**，与浏览器渲染结果一致。少数 tokens.css 明确定义在「浅色块」里、深色块
 * 未覆盖的变量（如 cobalt 的 `--media-text`），深色侧也按层叠规则取浅色块的值。
 *
 * 纯 Kotlin：不依赖 android.graphics，可在 JVM 单测中直接断言（见 M3PalettesTest）。
 */

/**
 * 一套完整的 Material 3 Expressive 色彩令牌（ARGB Int）。
 *
 * 字段顺序即语义分组：品牌色 → 表面/描边 → Hero 光学表面 → 媒体卡 → 曲线 → 徽标 → 阴影。
 */
data class M3Tokens(
    val isDark: Boolean,

    // ---- 品牌色 ----
    val primary: Int,
    val primaryHover: Int,
    val onPrimary: Int,
    val primaryContainer: Int,
    val onPrimaryContainer: Int,

    val secondary: Int,
    val secondaryContainer: Int,
    val onSecondaryContainer: Int,

    val tertiary: Int,
    val tertiaryContainer: Int,
    val onTertiaryContainer: Int,

    val error: Int,
    val errorContainer: Int,
    val onErrorContainer: Int,

    // ---- 表面 / 文字 / 描边 ----
    val surface: Int,
    val surfaceContainerLowest: Int,
    val surfaceContainerLow: Int,
    val surfaceContainer: Int,
    val surfaceContainerHigh: Int,
    val surfaceContainerHighest: Int,

    val onSurface: Int,
    val onSurfaceVariant: Int,
    val outline: Int,
    /** `--outline-variant`：10% 前后景混合色，用于分隔线与弱描边。 */
    val outlineVariant: Int,
    /** `--hairline`：7.5% 极细描边，卡片边框默认值。 */
    val hairline: Int,
    /** `--card-sheen` 的 inset 高光色（浅色 85% 白 / 深色 6.5% 白）。 */
    val cardHighlight: Int,

    // ---- Hero 光学表面 ----
    val heroBg1: Int,
    val heroBg2: Int,
    val heroGlow: Int,
    val heroOn: Int,
    val heroMeta: Int,
    val heroDim: Int,
    val heroGlass: Int,
    val heroGlassBorder: Int,
    val heroLine: Int,

    // ---- 媒体播放卡 ----
    val mediaBg1: Int,
    val mediaBg2: Int,
    val mediaOn: Int,
    val mediaSub: Int,

    // ---- 曲线 / 传感器 ----
    val sparkCpu: Int,
    val sparkGpu: Int,
    val sparkPwr: Int,

    // ---- 弹层 / 阴影 ----
    val scrim: Int,
    val shadowCard: Int,
    val shadowHero: Int,
    val shadowSheet: Int,

    // ==================================================================
    // 以下字段由 [derive] 从上面的令牌推导，请勿手填（构造时给 0 即可）。
    // ==================================================================

    /** 媒体卡描边：tokens.css `.media-card` 的 `rgba(255,255,255,.10)`。 */
    val mediaStroke: Int = 0,
    /** 媒体卡强调色（播放键 / 进度）：CSS 里的 `var(--primary-container)`。 */
    val mediaAccent: Int = 0,

    /** 实时采样徽标：`.sample-pill` 的 `background: var(--secondary-container)`。 */
    val badgeLiveBg: Int = 0,
    val badgeLiveFg: Int = 0,
    /** 呼吸圆点：`.sample-dot` 的 `var(--primary)`。 */
    val badgeLiveDot: Int = 0,

    /** 暂停徽标：`.sample-pill.is-paused` 的 `var(--tertiary-container)`。 */
    val badgePauseBg: Int = 0,
    val badgePauseFg: Int = 0,
    val badgePauseDot: Int = 0,

    /** Hero 内曲线面积渐变上端：`--hero-glow` 的色相提到 30% alpha。 */
    val heroChartFillTop: Int = 0,
    /** Hero 内曲线面积渐变下端：同色相全透明。 */
    val heroChartFillBottom: Int = 0,
)

/** 单套色板：选择器展示用的三个色块 + Light / Dark 两套令牌。 */
data class M3PaletteSpec(
    val id: String,
    val name: String,
    val desc: String,
    val swatchPrimary: Int,
    val swatchSecondary: Int,
    val swatchTertiary: Int,
    val light: M3Tokens,
    val dark: M3Tokens,
)

object M3Palettes {

    const val DEFAULT_ID = "emerald"

    /** tokens.css 未定义的派生值集中在这里推导，保证 12 套令牌的派生规则完全一致。 */
    private fun M3Tokens.derive(): M3Tokens = copy(
        mediaStroke = 0x1AFFFFFF,
        mediaAccent = primaryContainer,
        badgeLiveBg = secondaryContainer,
        badgeLiveFg = onSecondaryContainer,
        badgeLiveDot = primary,
        badgePauseBg = tertiaryContainer,
        badgePauseFg = onTertiaryContainer,
        badgePauseDot = tertiary,
        // 30% alpha 的面积填充 → 完全透明，形成自上而下的柔和衰减
        heroChartFillTop = (heroGlow and 0x00FFFFFF) or (0x4D shl 24),
        heroChartFillBottom = heroGlow and 0x00FFFFFF,
    )

    // ==================================================================
    // 主题 1 · 翡翠玉石（emerald）—— tokens.css `:root` / dark 块
    // ==================================================================

    private val EMERALD_LIGHT: M3Tokens = M3Tokens(
        isDark = false,
        primary = 0xFF006B50.toInt(),
        primaryHover = 0xFF005B44.toInt(),
        onPrimary = 0xFFFFFFFF.toInt(),
        primaryContainer = 0xFFC2ECD9.toInt(),
        onPrimaryContainer = 0xFF002117.toInt(),
        secondary = 0xFF3E6658.toInt(),
        secondaryContainer = 0xFFC4EBDB.toInt(),
        onSecondaryContainer = 0xFF082018.toInt(),
        tertiary = 0xFF965900.toInt(),
        tertiaryContainer = 0xFFFFDCBC.toInt(),
        onTertiaryContainer = 0xFF311900.toInt(),
        error = 0xFFBA1A1A.toInt(),
        errorContainer = 0xFFFFDAD6.toInt(),
        onErrorContainer = 0xFF410002.toInt(),
        surface = 0xFFF2F7F1.toInt(),
        surfaceContainerLowest = 0xFFFFFFFF.toInt(),
        surfaceContainerLow = 0xFFEBF2EA.toInt(),
        surfaceContainer = 0xFFE3ECE2.toInt(),
        surfaceContainerHigh = 0xFFD9E5D8.toInt(),
        surfaceContainerHighest = 0xFFCFDEC2.toInt(),
        onSurface = 0xFF141C18.toInt(),
        onSurfaceVariant = 0xFF44514A.toInt(),
        outline = 0xFF6E7B73.toInt(),
        outlineVariant = 0x1A141C18,          // rgba(20,28,24,.10)
        hairline = 0x13141C18,                // rgba(20,28,24,.075)
        cardHighlight = 0xD9FFFFFF.toInt(),   // rgba(255,255,255,.85)
        heroBg1 = 0xFF046B50.toInt(),
        heroBg2 = 0xFF024D3A.toInt(),
        heroGlow = 0x297EF7C6,                // rgba(126,247,198,.16)
        heroOn = 0xFFFFFFFF.toInt(),
        heroMeta = 0xD6E6FCF2.toInt(),        // rgba(230,252,242,.84)
        heroDim = 0xA8D6F5E8.toInt(),         // rgba(214,245,232,.66)
        heroGlass = 0x18FFFFFF,               // rgba(255,255,255,.095)
        heroGlassBorder = 0x26FFFFFF,         // rgba(255,255,255,.15)
        heroLine = 0x24FFFFFF,                // --hero-border rgba(255,255,255,.14)
        mediaBg1 = 0xFF162E26.toInt(),
        mediaBg2 = 0xFF0F201A.toInt(),
        mediaOn = 0xFFF2FBF6.toInt(),
        mediaSub = 0xB8D6F0E3.toInt(),        // rgba(214,240,227,.72)
        sparkCpu = 0xFF006B50.toInt(),
        sparkGpu = 0xFF0D646B.toInt(),
        sparkPwr = 0xFF965900.toInt(),
        scrim = 0x5C000000,                   // M3 scrim，浅色 36%
        shadowCard = 0x09101E16,              // rgba(16,30,22,.035)
        shadowHero = 0x3803563F,              // rgba(3,86,63,.22)
        shadowSheet = 0x5208120D,             // rgba(8,18,13,.32)
    ).derive()

    private val EMERALD_DARK: M3Tokens = M3Tokens(
        isDark = true,
        primary = 0xFF6BE0B4.toInt(),
        primaryHover = 0xFF83EBC4.toInt(),
        onPrimary = 0xFF003828.toInt(),
        primaryContainer = 0xFF00513C.toInt(),
        onPrimaryContainer = 0xFF9CF2CF.toInt(),
        secondary = 0xFFA9CFC0.toInt(),
        secondaryContainer = 0xFF24483B.toInt(),
        onSecondaryContainer = 0xFFC4EBDB.toInt(),
        tertiary = 0xFFFFB960.toInt(),
        tertiaryContainer = 0xFF663B00.toInt(),
        onTertiaryContainer = 0xFFFFDCBC.toInt(),
        error = 0xFFFFB4AB.toInt(),
        errorContainer = 0xFF690005.toInt(),
        onErrorContainer = 0xFFFFDAD6.toInt(),
        surface = 0xFF0F1512.toInt(),
        surfaceContainerLowest = 0xFF17201C.toInt(),
        surfaceContainerLow = 0xFF1B2520.toInt(),
        surfaceContainer = 0xFF202C26.toInt(),
        surfaceContainerHigh = 0xFF28362F.toInt(),
        surfaceContainerHighest = 0xFF32423A.toInt(),
        onSurface = 0xFFE6EFE9.toInt(),
        onSurfaceVariant = 0xFFB5C4BC.toInt(),
        outline = 0xFF6E7E75.toInt(),
        outlineVariant = 0x1AE6EFE9,          // rgba(230,239,233,.10)
        hairline = 0x13E6EFE9,                // rgba(230,239,233,.075)
        cardHighlight = 0x11FFFFFF,           // rgba(255,255,255,.065)
        heroBg1 = 0xFF0D4B3B.toInt(),
        heroBg2 = 0xFF083227.toInt(),
        heroGlow = 0x296BE0B4,                // rgba(107,224,180,.16)
        heroOn = 0xFFF2FBF6.toInt(),
        heroMeta = 0xD1D7F4E8.toInt(),        // rgba(215,244,232,.82)
        heroDim = 0xA3B6E0CF.toInt(),         // rgba(182,224,207,.64)
        heroGlass = 0x11FFFFFF,               // rgba(255,255,255,.065)
        heroGlassBorder = 0x24A0EBCE.toInt(), // rgba(160,235,206,.14)
        heroLine = 0x3383EBC4.toInt(),        // rgba(131,235,196,.20)
        mediaBg1 = 0xFF1C3129.toInt(),
        mediaBg2 = 0xFF14241E.toInt(),
        mediaOn = 0xFFF2FBF6.toInt(),
        mediaSub = 0xB8D6F0E3.toInt(),
        sparkCpu = 0xFF78E6BD.toInt(),
        sparkGpu = 0xFF7CE0E8.toInt(),
        sparkPwr = 0xFFFFC374.toInt(),
        scrim = 0x99000000.toInt(),           // M3 scrim，深色 60%
        shadowCard = 0x2E000000,              // rgba(0,0,0,.18)
        shadowHero = 0x5C000000,              // rgba(0,0,0,.36)
        shadowSheet = 0xA6000000.toInt(),     // rgba(0,0,0,.65)
    ).derive()

    // ==================================================================
    // 主题 2 · 晴空钴蓝（cobalt）—— 仅覆盖 tokens.css 中声明过的变量
    // ==================================================================

    private val COBALT_LIGHT: M3Tokens = EMERALD_LIGHT.copy(
        isDark = false,
        primary = 0xFF1B5AC6.toInt(),
        primaryHover = 0xFF154AA6.toInt(),
        onPrimary = 0xFFFFFFFF.toInt(),
        primaryContainer = 0xFFD4E3FF.toInt(),
        onPrimaryContainer = 0xFF001A44.toInt(),
        secondary = 0xFF485E82.toInt(),
        secondaryContainer = 0xFFD5E3FA.toInt(),
        onSecondaryContainer = 0xFF0F1F3A.toInt(),
        tertiary = 0xFF9C5310.toInt(),
        tertiaryContainer = 0xFFFFDCC1.toInt(),
        onTertiaryContainer = 0xFF331700.toInt(),
        surface = 0xFFF2F5FA.toInt(),
        surfaceContainerLowest = 0xFFFFFFFF.toInt(),
        surfaceContainerLow = 0xFFEBF0F8.toInt(),
        surfaceContainer = 0xFFE3EAF4.toInt(),
        surfaceContainerHigh = 0xFFD8E2F0.toInt(),
        surfaceContainerHighest = 0xFFCCD8EA.toInt(),
        onSurface = 0xFF141923.toInt(),
        onSurfaceVariant = 0xFF444E61.toInt(),
        outline = 0xFF6E788C.toInt(),
        outlineVariant = 0x1A141923,
        hairline = 0x13141923,
        heroBg1 = 0xFF1C58BE.toInt(),
        heroBg2 = 0xFF123D8B.toInt(),
        heroGlow = 0x339AC4FF,                // rgba(154,196,255,.20)
        heroMeta = 0xDEFFFFFF.toInt(),        // 87% 中性白（不泛色相）
        heroDim = 0xADFFFFFF.toInt(),         // 68% 中性白
        mediaBg1 = 0xFF18253D.toInt(),
        mediaBg2 = 0xFF101A2C.toInt(),
        mediaOn = 0xFFF2F6FD.toInt(),
        mediaSub = 0xB8D4E2FA.toInt(),        // rgba(212,226,250,.72)
        sparkCpu = 0xFF1B5AC6.toInt(),
        sparkGpu = 0xFF0D6172.toInt(),
        sparkPwr = 0xFF9C5310.toInt(),
        shadowHero = 0x3D1848A0,              // rgba(24,72,160,.24)
    ).derive()

    private val COBALT_DARK: M3Tokens = EMERALD_DARK.copy(
        isDark = true,
        primary = 0xFF93BAFF.toInt(),
        primaryHover = 0xFFADC9FF.toInt(),
        onPrimary = 0xFF002D6F.toInt(),
        primaryContainer = 0xFF0C429C.toInt(),
        onPrimaryContainer = 0xFFD4E3FF.toInt(),
        secondary = 0xFFB2C6E8.toInt(),
        secondaryContainer = 0xFF283F63.toInt(),
        onSecondaryContainer = 0xFFD5E3FA.toInt(),
        tertiary = 0xFFFFB87A.toInt(),
        tertiaryContainer = 0xFF6E3905.toInt(),
        onTertiaryContainer = 0xFFFFDCC1.toInt(),
        surface = 0xFF0F131A.toInt(),
        surfaceContainerLowest = 0xFF161C26.toInt(),
        surfaceContainerLow = 0xFF1A212E.toInt(),
        surfaceContainer = 0xFF202938.toInt(),
        surfaceContainerHigh = 0xFF283346.toInt(),
        surfaceContainerHighest = 0xFF323F55.toInt(),
        onSurface = 0xFFE6ECF7.toInt(),
        onSurfaceVariant = 0xFFB3BFD4.toInt(),
        outline = 0xFF6B7890.toInt(),
        outlineVariant = 0x1AE6ECF7,
        hairline = 0x13E6ECF7,
        heroBg1 = 0xFF183E84.toInt(),
        heroBg2 = 0xFF102B5E.toInt(),
        heroGlow = 0x2E93BAFF,                // rgba(147,186,255,.18)
        heroGlassBorder = 0x26A8C8FF,         // rgba(168,200,255,.15)
        heroLine = 0x38A8C8FF,                // rgba(168,200,255,.22)
        mediaBg1 = 0xFF1C2942.toInt(),
        mediaBg2 = 0xFF141E30.toInt(),
        // 层叠：--media-text 只在 cobalt 浅色块声明 → 深色侧同样取它
        mediaOn = COBALT_LIGHT.mediaOn,
        mediaSub = COBALT_LIGHT.mediaSub,
        sparkCpu = 0xFF9AC0FF.toInt(),
        sparkGpu = 0xFF82DFEE.toInt(),
    ).derive()

    // ==================================================================
    // 主题 3 · 陶土暖砂（terracotta）
    // ==================================================================

    private val TERRACOTTA_LIGHT: M3Tokens = EMERALD_LIGHT.copy(
        isDark = false,
        primary = 0xFFA6441E.toInt(),
        primaryHover = 0xFF8E3816.toInt(),
        onPrimary = 0xFFFFFFFF.toInt(),
        primaryContainer = 0xFFFFDBCC.toInt(),
        onPrimaryContainer = 0xFF381002.toInt(),
        secondary = 0xFF75584A.toInt(),
        secondaryContainer = 0xFFF7DDD0.toInt(),
        onSecondaryContainer = 0xFF2B170E.toInt(),
        tertiary = 0xFF366948.toInt(),
        tertiaryContainer = 0xFFC6EED2.toInt(),
        onTertiaryContainer = 0xFF082313.toInt(),
        surface = 0xFFFAF5F0.toInt(),
        surfaceContainerLowest = 0xFFFFFFFF.toInt(),
        surfaceContainerLow = 0xFFF4EDE6.toInt(),
        surfaceContainer = 0xFFEEE4DC.toInt(),
        surfaceContainerHigh = 0xFFE6D9CE.toInt(),
        surfaceContainerHighest = 0xFFDDCEC2.toInt(),
        onSurface = 0xFF211A16.toInt(),
        onSurfaceVariant = 0xFF574A43.toInt(),
        outline = 0xFF85766E.toInt(),
        outlineVariant = 0x1A211A16,
        hairline = 0x13211A16,
        heroBg1 = 0xFFA5431D.toInt(),
        heroBg2 = 0xFF7A2F12.toInt(),
        heroGlow = 0x38FFC8A8,                // rgba(255,200,168,.22)
        heroMeta = 0xDEFFFFFF.toInt(),        // 87% 中性白（不泛色相）
        heroDim = 0xADFFFFFF.toInt(),         // 68% 中性白
        mediaBg1 = 0xFF342119.toInt(),
        mediaBg2 = 0xFF241610.toInt(),
        mediaOn = 0xFFFDF6F2.toInt(),
        mediaSub = 0xB8F6E0D4.toInt(),        // rgba(246,224,212,.72)
        sparkCpu = 0xFFA6441E.toInt(),
        sparkGpu = 0xFF92550A.toInt(),
        sparkPwr = 0xFF9D4A16.toInt(),
        shadowHero = 0x3D8A3412,              // rgba(138,52,18,.24)
    ).derive()

    private val TERRACOTTA_DARK: M3Tokens = EMERALD_DARK.copy(
        isDark = true,
        primary = 0xFFFFB496.toInt(),
        primaryHover = 0xFFFFC6AF.toInt(),
        onPrimary = 0xFF591D06.toInt(),
        primaryContainer = 0xFF7F2F10.toInt(),
        onPrimaryContainer = 0xFFFFDBCC.toInt(),
        secondary = 0xFFE3BFAF.toInt(),
        secondaryContainer = 0xFF5A3E31.toInt(),
        onSecondaryContainer = 0xFFF7DDD0.toInt(),
        tertiary = 0xFF8EDBA8.toInt(),
        tertiaryContainer = 0xFF1F5132.toInt(),
        onTertiaryContainer = 0xFFC6EED2.toInt(),
        surface = 0xFF181310.toInt(),
        surfaceContainerLowest = 0xFF221B17.toInt(),
        surfaceContainerLow = 0xFF27201C.toInt(),
        surfaceContainer = 0xFF2E2521.toInt(),
        surfaceContainerHigh = 0xFF382E29.toInt(),
        surfaceContainerHighest = 0xFF433732.toInt(),
        onSurface = 0xFFF3EAE5.toInt(),
        onSurfaceVariant = 0xFFCEBEB6.toInt(),
        outline = 0xFF86766E.toInt(),
        outlineVariant = 0x1AF3EAE5,
        hairline = 0x13F3EAE5,
        heroBg1 = 0xFF7C3216.toInt(),
        heroBg2 = 0xFF56210D.toInt(),
        heroGlow = 0x2EFFB496,                // rgba(255,180,150,.18)
        heroGlassBorder = 0x26FFC6AF,         // rgba(255,198,175,.15)
        heroLine = 0x38FFC6AF,                // rgba(255,198,175,.22)
        mediaBg1 = 0xFF37251E.toInt(),
        mediaBg2 = 0xFF261914.toInt(),
        mediaOn = TERRACOTTA_LIGHT.mediaOn,
        mediaSub = TERRACOTTA_LIGHT.mediaSub,
        sparkCpu = 0xFFFFB99D.toInt(),
        sparkGpu = 0xFFFFCD8C.toInt(),
        // sparkPwr：深色块未覆盖 --tone-pwr-fg → 继承 emerald dark #FFC374
    ).derive()

    // ==================================================================
    // 主题 4 · 暮紫星云（iris）
    // ==================================================================

    private val IRIS_LIGHT: M3Tokens = EMERALD_LIGHT.copy(
        isDark = false,
        primary = 0xFF5D43B8.toInt(),
        primaryHover = 0xFF4E36A0.toInt(),
        onPrimary = 0xFFFFFFFF.toInt(),
        primaryContainer = 0xFFE5DEFF.toInt(),
        onPrimaryContainer = 0xFF1B0659.toInt(),
        secondary = 0xFF5E587A.toInt(),
        secondaryContainer = 0xFFE5DFF8.toInt(),
        onSecondaryContainer = 0xFF1B1633.toInt(),
        tertiary = 0xFF0F6E5D.toInt(),
        tertiaryContainer = 0xFFBBEFE3.toInt(),
        onTertiaryContainer = 0xFF00231C.toInt(),
        surface = 0xFFF6F4FB.toInt(),
        surfaceContainerLowest = 0xFFFFFFFF.toInt(),
        surfaceContainerLow = 0xFFEFECF8.toInt(),
        surfaceContainer = 0xFFE8E3F4.toInt(),
        surfaceContainerHigh = 0xFFDFD8EE.toInt(),
        surfaceContainerHighest = 0xFFD4CCE8.toInt(),
        onSurface = 0xFF1A1724.toInt(),
        onSurfaceVariant = 0xFF4B465E.toInt(),
        outline = 0xFF78728D.toInt(),
        outlineVariant = 0x1A1A1724,
        hairline = 0x131A1724,
        heroBg1 = 0xFF5A40B4.toInt(),
        heroBg2 = 0xFF3E2A87.toInt(),
        heroGlow = 0x38CEBCFF,                // rgba(206,188,255,.22)
        heroMeta = 0xDEFFFFFF.toInt(),        // 87% 中性白（不泛色相）
        heroDim = 0xADFFFFFF.toInt(),         // 68% 中性白
        mediaBg1 = 0xFF231C3B.toInt(),
        mediaBg2 = 0xFF171229.toInt(),
        mediaOn = 0xFFF6F4FD.toInt(),
        mediaSub = 0xB8E0D8F8.toInt(),        // rgba(224,216,248,.72)
        sparkCpu = 0xFF5D43B8.toInt(),
        sparkGpu = 0xFF0D6472.toInt(),
        sparkPwr = 0xFF965900.toInt(),
        shadowHero = 0x3D483098,              // rgba(72,48,152,.24)
    ).derive()

    private val IRIS_DARK: M3Tokens = EMERALD_DARK.copy(
        isDark = true,
        primary = 0xFFC8B8FF.toInt(),
        primaryHover = 0xFFD8CCFF.toInt(),
        onPrimary = 0xFF2D127B.toInt(),
        primaryContainer = 0xFF452B98.toInt(),
        onPrimaryContainer = 0xFFE5DEFF.toInt(),
        secondary = 0xFFC6BEE0.toInt(),
        secondaryContainer = 0xFF433D61.toInt(),
        onSecondaryContainer = 0xFFE5DFF8.toInt(),
        tertiary = 0xFF7BE0CB.toInt(),
        tertiaryContainer = 0xFF075346.toInt(),
        onTertiaryContainer = 0xFFBBEFE3.toInt(),
        surface = 0xFF12101A.toInt(),
        surfaceContainerLowest = 0xFF1A1724.toInt(),
        surfaceContainerLow = 0xFF1F1B2B.toInt(),
        surfaceContainer = 0xFF252134.toInt(),
        surfaceContainerHigh = 0xFF2E2940.toInt(),
        surfaceContainerHighest = 0xFF38324D.toInt(),
        onSurface = 0xFFECE8F7.toInt(),
        onSurfaceVariant = 0xFFBEB8D4.toInt(),
        outline = 0xFF76708E.toInt(),
        outlineVariant = 0x1AECE8F7,
        hairline = 0x13ECE8F7,
        heroBg1 = 0xFF452F8E.toInt(),
        heroBg2 = 0xFF2F1F66.toInt(),
        heroGlow = 0x33C8B8FF,                // rgba(200,184,255,.20)
        heroGlassBorder = 0x26D2C4FF,         // rgba(210,196,255,.15)
        heroLine = 0x38D2C4FF,                // rgba(210,196,255,.22)
        mediaBg1 = 0xFF261F3E.toInt(),
        mediaBg2 = 0xFF1A152C.toInt(),
        mediaOn = IRIS_LIGHT.mediaOn,
        mediaSub = IRIS_LIGHT.mediaSub,
        sparkCpu = 0xFFD0C2FF.toInt(),
        sparkGpu = 0xFF8CE0EE.toInt(),
    ).derive()

    // ==================================================================
    // 主题 5 · 绯樱晚霞（rose）
    // ==================================================================

    private val ROSE_LIGHT: M3Tokens = EMERALD_LIGHT.copy(
        isDark = false,
        primary = 0xFFA82C5A.toInt(),
        primaryHover = 0xFF8E234B.toInt(),
        onPrimary = 0xFFFFFFFF.toInt(),
        primaryContainer = 0xFFFFD9E4.toInt(),
        onPrimaryContainer = 0xFF3E001A.toInt(),
        secondary = 0xFF75535E.toInt(),
        secondaryContainer = 0xFFFBDCE4.toInt(),
        onSecondaryContainer = 0xFF2C141C.toInt(),
        tertiary = 0xFF8A5B14.toInt(),
        tertiaryContainer = 0xFFFFE0B8.toInt(),
        onTertiaryContainer = 0xFF2E1B00.toInt(),
        surface = 0xFFFBF3F6.toInt(),
        surfaceContainerLowest = 0xFFFFFFFF.toInt(),
        surfaceContainerLow = 0xFFF5EAEF.toInt(),
        surfaceContainer = 0xFFEFE1E7.toInt(),
        surfaceContainerHigh = 0xFFE7D5DD.toInt(),
        surfaceContainerHighest = 0xFFDEC9D2.toInt(),
        onSurface = 0xFF22171B.toInt(),
        onSurfaceVariant = 0xFF59464D.toInt(),
        outline = 0xFF887179.toInt(),
        outlineVariant = 0x1A22171B,
        hairline = 0x1322171B,
        heroBg1 = 0xFFA52A58.toInt(),
        heroBg2 = 0xFF7A1C3F.toInt(),
        heroGlow = 0x38FFBED6,                // rgba(255,190,214,.22)
        heroMeta = 0xDEFFFFFF.toInt(),        // 87% 中性白（不泛色相）
        heroDim = 0xADFFFFFF.toInt(),         // 68% 中性白
        mediaBg1 = 0xFF361B26.toInt(),
        mediaBg2 = 0xFF241119.toInt(),
        mediaOn = 0xFFFDF4F7.toInt(),
        mediaSub = 0xB8F8DCE6.toInt(),        // rgba(248,220,230,.72)
        sparkCpu = 0xFFA82C5A.toInt(),
        sparkGpu = 0xFF5E43A6.toInt(),
        sparkPwr = 0xFF8E560C.toInt(),
        shadowHero = 0x3D8C2048,              // rgba(140,32,72,.24)
    ).derive()

    private val ROSE_DARK: M3Tokens = EMERALD_DARK.copy(
        isDark = true,
        primary = 0xFFFFAEC9.toInt(),
        primaryHover = 0xFFFFC2D7.toInt(),
        onPrimary = 0xFF61072A.toInt(),
        primaryContainer = 0xFF861844.toInt(),
        onPrimaryContainer = 0xFFFFD9E4.toInt(),
        secondary = 0xFFE2BCC7.toInt(),
        secondaryContainer = 0xFF5B3A46.toInt(),
        onSecondaryContainer = 0xFFFBDCE4.toInt(),
        tertiary = 0xFFF8C074.toInt(),
        tertiaryContainer = 0xFF684205.toInt(),
        onTertiaryContainer = 0xFFFFE0B8.toInt(),
        surface = 0xFF1A1115.toInt(),
        surfaceContainerLowest = 0xFF23181D.toInt(),
        surfaceContainerLow = 0xFF291C22.toInt(),
        surfaceContainer = 0xFF312128.toInt(),
        surfaceContainerHigh = 0xFF3B2931.toInt(),
        surfaceContainerHighest = 0xFF47323C.toInt(),
        onSurface = 0xFFF5E9EE.toInt(),
        onSurfaceVariant = 0xFFD0BCC4.toInt(),
        outline = 0xFF867179.toInt(),
        outlineVariant = 0x1AF5E9EE,
        hairline = 0x13F5E9EE,
        heroBg1 = 0xFF7B1F43.toInt(),
        heroBg2 = 0xFF56132E.toInt(),
        heroGlow = 0x2EFFAEC9,                // rgba(255,174,201,.18)
        heroGlassBorder = 0x26FFC2D7,         // rgba(255,194,215,.15)
        heroLine = 0x38FFC2D7,                // rgba(255,194,215,.22)
        mediaBg1 = 0xFF3A1E2A.toInt(),
        mediaBg2 = 0xFF28131C.toInt(),
        mediaOn = ROSE_LIGHT.mediaOn,
        mediaSub = ROSE_LIGHT.mediaSub,
        sparkCpu = 0xFFFFB8CF.toInt(),
        sparkGpu = 0xFFCFC2FF.toInt(),
    ).derive()

    // ==================================================================
    // 主题 6 · 极简石墨（graphite）
    // ==================================================================

    private val GRAPHITE_LIGHT: M3Tokens = EMERALD_LIGHT.copy(
        isDark = false,
        primary = 0xFF2D3532.toInt(),
        primaryHover = 0xFF1E2522.toInt(),
        onPrimary = 0xFFFFFFFF.toInt(),
        primaryContainer = 0xFFD8E0DD.toInt(),
        onPrimaryContainer = 0xFF121715.toInt(),
        secondary = 0xFF535C58.toInt(),
        secondaryContainer = 0xFFDCE3E0.toInt(),
        onSecondaryContainer = 0xFF181D1B.toInt(),
        tertiary = 0xFF0F6B50.toInt(),
        tertiaryContainer = 0xFFC4ECDB.toInt(),
        onTertiaryContainer = 0xFF002116.toInt(),
        surface = 0xFFF3F5F4.toInt(),
        surfaceContainerLowest = 0xFFFFFFFF.toInt(),
        surfaceContainerLow = 0xFFECEFED.toInt(),
        surfaceContainer = 0xFFE4E8E6.toInt(),
        surfaceContainerHigh = 0xFFDAE0DD.toInt(),
        surfaceContainerHighest = 0xFFCFD6D3.toInt(),
        onSurface = 0xFF151917.toInt(),
        onSurfaceVariant = 0xFF48504C.toInt(),
        outline = 0xFF747E79.toInt(),
        outlineVariant = 0x1A151917,
        hairline = 0x14151917,                // graphite 用 .08 → 0x14
        heroBg1 = 0xFF28302D.toInt(),
        heroBg2 = 0xFF181D1B.toInt(),
        heroGlow = 0x24C4E0D4,                // rgba(196,224,212,.14)
        heroMeta = 0xDEFFFFFF.toInt(),        // 87% 中性白（不泛色相）
        heroDim = 0xADFFFFFF.toInt(),         // 68% 中性白
        mediaBg1 = 0xFF202523.toInt(),
        mediaBg2 = 0xFF141816.toInt(),
        mediaOn = 0xFFF4F7F6.toInt(),
        mediaSub = 0xB8DCE4E0.toInt(),        // rgba(220,228,224,.72)
        sparkCpu = 0xFF2D3532.toInt(),
        sparkGpu = 0xFF1F5C64.toInt(),
        sparkPwr = 0xFF8C570E.toInt(),
        shadowHero = 0x38141816,              // rgba(20,24,22,.22)
    ).derive()

    private val GRAPHITE_DARK: M3Tokens = EMERALD_DARK.copy(
        isDark = true,
        primary = 0xFFCDD6D2.toInt(),
        primaryHover = 0xFFE0E7E4.toInt(),
        onPrimary = 0xFF181E1C.toInt(),
        primaryContainer = 0xFF38413E.toInt(),
        onPrimaryContainer = 0xFFE5ECE9.toInt(),
        secondary = 0xFFB7C0BC.toInt(),
        secondaryContainer = 0xFF333B38.toInt(),
        onSecondaryContainer = 0xFFDCE3E0.toInt(),
        tertiary = 0xFF75DDB4.toInt(),
        tertiaryContainer = 0xFF0D513C.toInt(),
        onTertiaryContainer = 0xFFC4ECDB.toInt(),
        surface = 0xFF111312.toInt(),
        surfaceContainerLowest = 0xFF191C1B.toInt(),
        surfaceContainerLow = 0xFF1E2220.toInt(),
        surfaceContainer = 0xFF242927.toInt(),
        surfaceContainerHigh = 0xFF2D3331.toInt(),
        surfaceContainerHighest = 0xFF383F3C.toInt(),
        onSurface = 0xFFE9EEEC.toInt(),
        onSurfaceVariant = 0xFFB7C0BC.toInt(),
        outline = 0xFF6E7773.toInt(),
        outlineVariant = 0x1AE9EEEC,
        hairline = 0x14E9EEEC,                // graphite 深色 .08 → 0x14
        heroBg1 = 0xFF2A312E.toInt(),
        heroBg2 = 0xFF1B201E.toInt(),
        heroGlow = 0x24D2E0DA,                // rgba(210,224,218,.14)
        heroGlassBorder = 0x21DCE6E2,         // rgba(220,230,226,.13)
        heroLine = 0x2EDCE6E2,                // rgba(220,230,226,.18)
        mediaBg1 = 0xFF232826.toInt(),
        mediaBg2 = 0xFF171B19.toInt(),
        mediaOn = GRAPHITE_LIGHT.mediaOn,
        mediaSub = GRAPHITE_LIGHT.mediaSub,
        sparkCpu = 0xFFD5DDD9.toInt(),
        sparkGpu = 0xFF8CDCE6.toInt(),
    ).derive()

    // ==================================================================
    // 公开 API
    // ==================================================================

    /** 6 套色板，顺序即设置页展示顺序（emerald 永远第一位 = 默认）。 */
    val ALL: List<M3PaletteSpec> = listOf(
        M3PaletteSpec(
            id = "emerald", name = "翡翠玉石", desc = "默认 · 温润翠绿",
            swatchPrimary = EMERALD_LIGHT.primary,
            swatchSecondary = EMERALD_LIGHT.secondary,
            swatchTertiary = EMERALD_LIGHT.tertiary,
            light = EMERALD_LIGHT, dark = EMERALD_DARK,
        ),
        M3PaletteSpec(
            id = "cobalt", name = "晴空钴蓝", desc = "Pixel 原生蓝",
            swatchPrimary = COBALT_LIGHT.primary,
            swatchSecondary = COBALT_LIGHT.secondary,
            swatchTertiary = COBALT_LIGHT.tertiary,
            light = COBALT_LIGHT, dark = COBALT_DARK,
        ),
        M3PaletteSpec(
            id = "terracotta", name = "陶土暖砂", desc = "暖日大地陶赤",
            swatchPrimary = TERRACOTTA_LIGHT.primary,
            swatchSecondary = TERRACOTTA_LIGHT.secondary,
            swatchTertiary = TERRACOTTA_LIGHT.tertiary,
            light = TERRACOTTA_LIGHT, dark = TERRACOTTA_DARK,
        ),
        M3PaletteSpec(
            id = "iris", name = "暮紫星云", desc = "经典鸢尾紫",
            swatchPrimary = IRIS_LIGHT.primary,
            swatchSecondary = IRIS_LIGHT.secondary,
            swatchTertiary = IRIS_LIGHT.tertiary,
            light = IRIS_LIGHT, dark = IRIS_DARK,
        ),
        M3PaletteSpec(
            id = "rose", name = "绯樱玫瑰", desc = "活力樱莓红",
            swatchPrimary = ROSE_LIGHT.primary,
            swatchSecondary = ROSE_LIGHT.secondary,
            swatchTertiary = ROSE_LIGHT.tertiary,
            light = ROSE_LIGHT, dark = ROSE_DARK,
        ),
        M3PaletteSpec(
            id = "graphite", name = "极简石墨", desc = "硬件低饱和灰",
            swatchPrimary = GRAPHITE_LIGHT.primary,
            swatchSecondary = GRAPHITE_LIGHT.secondary,
            swatchTertiary = GRAPHITE_LIGHT.tertiary,
            light = GRAPHITE_LIGHT, dark = GRAPHITE_DARK,
        ),
    )

    private val MAP: Map<String, M3PaletteSpec> = ALL.associateBy { it.id }

    /** 按 id 取色板；未知 id（含空串、大小写差异）一律回落到 emerald。 */
    fun byId(id: String): M3PaletteSpec {
        MAP[id]?.let { return it }
        val key = id.trim().lowercase()
        MAP[key]?.let { return it }
        return ALL[0]
    }

    /** 取某色板在指定明暗下的完整令牌。 */
    fun resolve(id: String, dark: Boolean): M3Tokens {
        val spec = byId(id)
        return if (dark) spec.dark else spec.light
    }

    /** 默认色板的浅色令牌（绘制引擎的初始状态）。 */
    val DEFAULT_TOKENS: M3Tokens = ALL[0].light
}
