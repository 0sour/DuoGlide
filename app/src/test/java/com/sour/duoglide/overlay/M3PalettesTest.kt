package com.sour.duoglide.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * M3Palettes 纯 JVM 单测（不依赖 android.graphics，无需 Robolectric）。
 *
 * 覆盖：6 套色板齐全且 Light/Dark 成对、id 唯一、未知 id 回落、
 * 关键文字/底色对比度 ≥ 4.5:1（WCAG AA）、派生令牌自洽、以及 tokens.css 的抽样回归值。
 */
class M3PalettesTest {

    private val expectedIds = listOf("emerald", "cobalt", "terracotta", "iris", "rose", "graphite")

    // ------------------------------------------------------------------
    // 结构完整性
    // ------------------------------------------------------------------

    @Test
    fun allSixPalettesArePresent() {
        assertEquals(6, M3Palettes.ALL.size)
        assertEquals(expectedIds, M3Palettes.ALL.map { it.id })
        for (spec in M3Palettes.ALL) {
            assertTrue("${spec.id} 缺少名称", spec.name.isNotBlank())
            assertTrue("${spec.id} 缺少描述", spec.desc.isNotBlank())
            assertTrue("${spec.id} light 应标记为非深色", !spec.light.isDark)
            assertTrue("${spec.id} dark 应标记为深色", spec.dark.isDark)
        }
    }

    @Test
    fun paletteIdsAreUnique() {
        val ids = M3Palettes.ALL.map { it.id }
        assertEquals("色板 id 必须唯一", ids.size, ids.toSet().size)
    }

    @Test
    fun swatchesComeFromLightTokens() {
        for (spec in M3Palettes.ALL) {
            assertEquals(spec.id, spec.light.primary, spec.swatchPrimary)
            assertEquals(spec.id, spec.light.secondary, spec.swatchSecondary)
            assertEquals(spec.id, spec.light.tertiary, spec.swatchTertiary)
        }
    }

    @Test
    fun everyPaletteLooksDifferent() {
        val primaries = M3Palettes.ALL.map { it.light.primary }.toSet()
        assertEquals("6 套色板的主色不应重复", 6, primaries.size)
        val darkPrimaries = M3Palettes.ALL.map { it.dark.primary }.toSet()
        assertEquals("6 套深色主色不应重复", 6, darkPrimaries.size)
    }

    // ------------------------------------------------------------------
    // 查询与回落
    // ------------------------------------------------------------------

    @Test
    fun byIdResolvesEveryKnownId() {
        for (id in expectedIds) {
            assertEquals(id, id, M3Palettes.byId(id).id)
        }
    }

    @Test
    fun byIdIsCaseAndWhitespaceTolerant() {
        assertEquals("cobalt", M3Palettes.byId("COBALT").id)
        assertEquals("iris", M3Palettes.byId("  Iris  ").id)
    }

    @Test
    fun unknownIdFallsBackToEmerald() {
        assertEquals("emerald", M3Palettes.byId("does-not-exist").id)
        assertEquals("emerald", M3Palettes.byId("").id)
        assertEquals("emerald", M3Palettes.byId("   ").id)
        assertSame(M3Palettes.ALL[0], M3Palettes.byId("nope"))
        assertEquals(M3Palettes.DEFAULT_ID, M3Palettes.byId("nope").id)
    }

    @Test
    fun resolvePicksRequestedMode() {
        for (spec in M3Palettes.ALL) {
            assertSame(spec.light, M3Palettes.resolve(spec.id, dark = false))
            assertSame(spec.dark, M3Palettes.resolve(spec.id, dark = true))
            assertSame(M3Palettes.ALL[0].light, M3Palettes.resolve("nope", dark = false))
        }
        assertSame(M3Palettes.ALL[0].light, M3Palettes.DEFAULT_TOKENS)
    }

    // ------------------------------------------------------------------
    // 对比度（WCAG AA 4.5:1）
    // ------------------------------------------------------------------

    @Test
    fun surfacesMeetContrastForBodyText() {
        for (spec in M3Palettes.ALL) {
            for (t in listOf(spec.light, spec.dark)) {
                val ratio = contrast(t.onSurface, t.surface)
                assertTrue(
                    "${spec.id}(dark=${t.isDark}) onSurface/surface 对比度仅 $ratio",
                    ratio >= 4.5,
                )
                // 次级文字用于 14sp+ 说明文本，同样要求 AA
                val variantRatio = contrast(t.onSurfaceVariant, t.surface)
                assertTrue(
                    "${spec.id}(dark=${t.isDark}) onSurfaceVariant/surface 对比度仅 $variantRatio",
                    variantRatio >= 4.5,
                )
            }
        }
    }

    @Test
    fun filledButtonsMeetContrast() {
        for (spec in M3Palettes.ALL) {
            for (t in listOf(spec.light, spec.dark)) {
                val ratio = contrast(t.onPrimary, t.primary)
                assertTrue(
                    "${spec.id}(dark=${t.isDark}) onPrimary/primary 对比度仅 $ratio",
                    ratio >= 4.5,
                )
                val containerRatio = contrast(t.onPrimaryContainer, t.primaryContainer)
                assertTrue(
                    "${spec.id}(dark=${t.isDark}) onPrimaryContainer/primaryContainer 对比度仅 $containerRatio",
                    containerRatio >= 4.5,
                )
            }
        }
    }

    @Test
    fun badgeContainersMeetContrast() {
        for (spec in M3Palettes.ALL) {
            for (t in listOf(spec.light, spec.dark)) {
                assertTrue(
                    "${spec.id}(dark=${t.isDark}) 采样徽标对比度不足",
                    contrast(t.badgeLiveFg, t.badgeLiveBg) >= 4.5,
                )
                assertTrue(
                    "${spec.id}(dark=${t.isDark}) 暂停徽标对比度不足",
                    contrast(t.badgePauseFg, t.badgePauseBg) >= 4.5,
                )
            }
        }
    }

    @Test
    fun heroTextMeetsContrastOnHeroSurface() {
        for (spec in M3Palettes.ALL) {
            // Hero 使用 heroBg1/heroBg2 渐变，取较亮的一端做最坏情况校验
            val heroBg = brighter(spec.light.heroBg1, spec.light.heroBg2)
            val ratio = contrast(spec.light.heroOn, heroBg)
            assertTrue("${spec.id} heroOn/heroBg 对比度仅 $ratio", ratio >= 4.5)
            val metaRatio = contrast(spec.light.heroMeta, heroBg)
            assertTrue("${spec.id} heroMeta/heroBg 对比度仅 $metaRatio", metaRatio >= 3.0)
        }
    }

    // ------------------------------------------------------------------
    // 派生令牌自洽
    // ------------------------------------------------------------------

    @Test
    fun derivedTokensFollowTokensCss() {
        for (spec in M3Palettes.ALL) {
            for (t in listOf(spec.light, spec.dark)) {
                val tag = "${spec.id}(dark=${t.isDark})"
                assertEquals("$tag mediaAccent 应取 primaryContainer", t.primaryContainer, t.mediaAccent)
                assertEquals("$tag mediaStroke 应为 10% 白", 0x1A, alphaOf(t.mediaStroke))
                assertEquals("$tag 采样徽标底应为 secondaryContainer", t.secondaryContainer, t.badgeLiveBg)
                assertEquals("$tag 采样徽标字应为 onSecondaryContainer", t.onSecondaryContainer, t.badgeLiveFg)
                assertEquals("$tag 采样圆点应为 primary", t.primary, t.badgeLiveDot)
                assertEquals("$tag 暂停徽标底应为 tertiaryContainer", t.tertiaryContainer, t.badgePauseBg)
                assertEquals("$tag 暂停徽标字应为 onTertiaryContainer", t.onTertiaryContainer, t.badgePauseFg)
                assertEquals("$tag 暂停圆点应为 tertiary", t.tertiary, t.badgePauseDot)
                // 面积渐变：上端 30% alpha，下端全透明，色相来自 --hero-glow
                assertEquals("$tag heroChartFillTop 应为 30% alpha", 0x4D, alphaOf(t.heroChartFillTop))
                assertEquals("$tag heroChartFillBottom 应全透明", 0, alphaOf(t.heroChartFillBottom))
                assertEquals(
                    "$tag 曲线填充色相应与 heroGlow 一致",
                    t.heroGlow and 0x00FFFFFF,
                    t.heroChartFillTop and 0x00FFFFFF,
                )
            }
        }
    }

    @Test
    fun weakLinesStaySubtle() {
        for (spec in M3Palettes.ALL) {
            for (t in listOf(spec.light, spec.dark)) {
                val tag = "${spec.id}(dark=${t.isDark})"
                assertTrue("$tag outlineVariant 过重", alphaOf(t.outlineVariant) in 1..0x33)
                assertTrue("$tag hairline 过重", alphaOf(t.hairline) in 1..0x33)
                assertTrue("$tag cardHighlight 不应完全透明", alphaOf(t.cardHighlight) >= 0x0A)
                assertTrue("$tag scrim 不应完全透明", alphaOf(t.scrim) >= 0x40)
            }
        }
    }

    @Test
    fun coreTextTokensAreOpaque() {
        for (spec in M3Palettes.ALL) {
            for (t in listOf(spec.light, spec.dark)) {
                val tag = "${spec.id}(dark=${t.isDark})"
                assertEquals("$tag onSurface 必须不透明", 0xFF, alphaOf(t.onSurface))
                assertEquals("$tag onPrimary 必须不透明", 0xFF, alphaOf(t.onPrimary))
                assertEquals("$tag surface 必须不透明", 0xFF, alphaOf(t.surface))
                assertEquals("$tag primary 必须不透明", 0xFF, alphaOf(t.primary))
                assertEquals("$tag heroOn 必须不透明", 0xFF, alphaOf(t.heroOn))
                assertEquals("$tag mediaBg1 必须不透明", 0xFF, alphaOf(t.mediaBg1))
            }
        }
    }

    @Test
    fun darkAndLightSurfacesAreDistinct() {
        for (spec in M3Palettes.ALL) {
            assertNotEquals("${spec.id} 明暗表面色不应相同", spec.light.surface, spec.dark.surface)
            assertTrue(
                "${spec.id} 深色表面应比浅色表面暗",
                luminance(spec.dark.surface) < luminance(spec.light.surface),
            )
        }
    }

    // ------------------------------------------------------------------
    // tokens.css 抽样回归（防止手抄走样）
    // ------------------------------------------------------------------

    @Test
    fun emeraldMatchesTokensCss() {
        val light = M3Palettes.resolve("emerald", dark = false)
        assertEquals(0xFF006B50.toInt(), light.primary)
        assertEquals(0xFFC2ECD9.toInt(), light.primaryContainer)
        assertEquals(0xFFF2F7F1.toInt(), light.surface)
        assertEquals(0xFF141C18.toInt(), light.onSurface)
        assertEquals(0xFF046B50.toInt(), light.heroBg1)
        assertEquals(0xFF024D3A.toInt(), light.heroBg2)
        assertEquals("hairline 应为 rgba(20,28,24,.075)", 0x13141C18, light.hairline)
        assertEquals("outlineVariant 应为 rgba(20,28,24,.10)", 0x1A141C18, light.outlineVariant)
        assertEquals("card-sheen 应为 rgba(255,255,255,.85)", 0xD9FFFFFF.toInt(), light.cardHighlight)

        val dark = M3Palettes.resolve("emerald", dark = true)
        assertEquals(0xFF6BE0B4.toInt(), dark.primary)
        assertEquals(0xFF003828.toInt(), dark.onPrimary)
        assertEquals(0xFF0F1512.toInt(), dark.surface)
        assertEquals("深色 card-sheen 应为 rgba(255,255,255,.065)", 0x11FFFFFF, dark.cardHighlight)
        assertEquals(0xFF78E6BD.toInt(), dark.sparkCpu)
    }

    @Test
    fun cobaltMatchesTokensCss() {
        val light = M3Palettes.resolve("cobalt", dark = false)
        assertEquals(0xFF1B5AC6.toInt(), light.primary)
        assertEquals(0xFFF2F5FA.toInt(), light.surface)
        assertEquals(0xFF1C58BE.toInt(), light.heroBg1)
        // cobalt 未声明 --error → 层叠回落到 emerald
        assertEquals(0xFFBA1A1A.toInt(), light.error)

        val dark = M3Palettes.resolve("cobalt", dark = true)
        assertEquals(0xFF93BAFF.toInt(), dark.primary)
        assertEquals(0xFF002D6F.toInt(), dark.onPrimary)
        assertEquals("cobalt 深色应继承浅色块声明的 media-text", light.mediaOn, dark.mediaOn)
    }

    @Test
    fun graphiteMatchesTokensCss() {
        val light = M3Palettes.resolve("graphite", dark = false)
        assertEquals(0xFF2D3532.toInt(), light.primary)
        assertEquals("graphite 浅色 hairline 为 .08", 0x14, alphaOf(light.hairline))
        assertEquals(0xFF202523.toInt(), light.mediaBg1)

        val dark = M3Palettes.resolve("graphite", dark = true)
        assertEquals(0xFFCDD6D2.toInt(), dark.primary)
        assertEquals("graphite 深色 hairline 为 .08", 0x14, alphaOf(dark.hairline))
    }

    @Test
    fun allTwelveTokenSetsAreFullyPopulated() {
        for (spec in M3Palettes.ALL) {
            for (t in listOf(spec.light, spec.dark)) {
                val ints = listOf(
                    t.primary, t.onPrimary, t.primaryContainer, t.primaryHover,
                    t.secondary, t.tertiary, t.error, t.errorContainer,
                    t.surface, t.surfaceContainerLowest, t.surfaceContainerLow,
                    t.surfaceContainer, t.surfaceContainerHigh, t.surfaceContainerHighest,
                    t.onSurface, t.onSurfaceVariant, t.outline, t.outlineVariant, t.hairline,
                    t.heroBg1, t.heroBg2, t.heroGlow, t.heroOn, t.heroMeta, t.heroDim,
                    t.heroGlass, t.heroGlassBorder, t.heroLine,
                    t.heroChartFillTop, t.heroChartFillBottom,
                    t.mediaBg1, t.mediaBg2, t.mediaStroke, t.mediaOn, t.mediaSub, t.mediaAccent,
                    t.sparkCpu, t.sparkGpu, t.sparkPwr,
                    t.badgeLiveBg, t.badgePauseDot,
                    t.scrim, t.shadowCard, t.shadowHero, t.shadowSheet,
                )
                for (v in ints) {
                    assertNotEquals("${spec.id}(dark=${t.isDark}) 存在未填充令牌", 0, v)
                }
            }
        }
    }

    // ------------------------------------------------------------------
    // 测试辅助
    // ------------------------------------------------------------------

    private fun alphaOf(color: Int): Int = color ushr 24

    private fun brighter(a: Int, b: Int): Int = if (luminance(a) >= luminance(b)) a else b

    /** WCAG 相对亮度。 */
    private fun luminance(color: Int): Double {
        fun channel(v: Int): Double {
            val s = v / 255.0
            return if (s <= 0.03928) s / 12.92 else Math.pow((s + 0.055) / 1.055, 2.4)
        }
        val r = channel((color shr 16) and 0xFF)
        val g = channel((color shr 8) and 0xFF)
        val b = channel(color and 0xFF)
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    /** WCAG 对比度。 */
    private fun contrast(a: Int, b: Int): Double {
        val la = luminance(a)
        val lb = luminance(b)
        val hi = if (la >= lb) la else lb
        val lo = if (la >= lb) lb else la
        return (hi + 0.05) / (lo + 0.05)
    }
}
