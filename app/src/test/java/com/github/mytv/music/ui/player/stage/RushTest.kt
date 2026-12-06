package com.github.mytv.music.ui.player.stage

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.IntSize
import com.materialkolor.hct.Hct
import com.materialkolor.ktx.blend
import com.materialkolor.ktx.darken
import com.materialkolor.ktx.lighten
import com.materialkolor.ktx.toColor
import com.materialkolor.ktx.toHct
import com.github.mytv.music.ui.LyricWord
import com.github.mytv.music.ui.player.lyricAnchorError
import com.github.mytv.music.ui.player.stage.modes.RUSH_COLORS_CUSTOM
import com.github.mytv.music.ui.player.stage.modes.RUSH_COLORS_MUTED
import com.github.mytv.music.ui.player.stage.modes.RUSH_COLORS_PLAYER
import com.github.mytv.music.ui.player.stage.modes.RUSH_COLORS_VIBRANT
import com.github.mytv.music.ui.player.stage.modes.RUSH_EDGE_FRACTION
import com.github.mytv.music.ui.player.stage.modes.RUSH_HYPNOTIC_PALETTE
import com.github.mytv.music.ui.player.stage.modes.RUSH_MESH_COLUMNS
import com.github.mytv.music.ui.player.stage.modes.RUSH_MESH_ROWS
import com.github.mytv.music.ui.player.stage.modes.RUSH_MESH_STATIC_PHASE
import com.github.mytv.music.ui.player.stage.modes.RUSH_MESH_WOBBLE
import com.github.mytv.music.ui.player.stage.modes.RushAlign
import com.github.mytv.music.ui.player.stage.modes.RushMesh
import com.github.mytv.music.ui.player.stage.modes.RushSpring
import com.github.mytv.music.ui.player.stage.modes.RushVisualizer
import com.github.mytv.music.ui.player.stage.modes.rushAnchorPadding
import com.github.mytv.music.ui.player.stage.modes.rushBlurDp
import com.github.mytv.music.ui.player.stage.modes.rushBlurLabel
import com.github.mytv.music.ui.player.stage.modes.rushCurrentRow
import com.github.mytv.music.ui.player.stage.modes.rushCatmullRom
import com.github.mytv.music.ui.player.stage.modes.rushDotProgress
import com.github.mytv.music.ui.player.stage.modes.rushEdgeStrips
import com.github.mytv.music.ui.player.stage.modes.rushGradientColors
import com.github.mytv.music.ui.player.stage.modes.rushHypnoticColors
import com.github.mytv.music.ui.player.stage.modes.rushIsCjk
import com.github.mytv.music.ui.player.stage.modes.rushLineProgress
import com.github.mytv.music.ui.player.stage.modes.rushLook
import com.github.mytv.music.ui.player.stage.modes.rushMeshImageSize
import com.github.mytv.music.ui.player.stage.modes.rushMeshPhase
import com.github.mytv.music.ui.player.stage.modes.rushMeshSample
import com.github.mytv.music.ui.player.stage.modes.rushMeshVertex
import com.github.mytv.music.ui.player.stage.modes.rushMeshVertexColor
import com.github.mytv.music.ui.player.stage.modes.rushOklabToSrgb
import com.github.mytv.music.ui.player.stage.modes.rushPalette
import com.github.mytv.music.ui.player.stage.modes.rushRows
import com.github.mytv.music.ui.player.stage.modes.rushShouldSnap
import com.github.mytv.music.ui.player.stage.modes.rushSrgbToOklab
import com.github.mytv.music.ui.player.stage.modes.rushTokens
import com.github.mytv.music.ui.player.stage.modes.rushWordWeight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.roundToInt

class RushTest {

    // ---- 锚点与滚动 ----

    @Test
    fun anchorPaddingPutsTheFirstAndLastRowsAtOneThird() {
        val (top, bottom) = rushAnchorPadding(900f)
        assertEquals(300f, top, 1e-3f)
        assertEquals(600f, bottom, 1e-3f)
    }

    @Test
    fun scrollToItemThenAnchorErrorCentersTheRowAtOneThird() {
        // 视口 900px、上留白 300px：scrollToItem 后这一行顶在 300 处，误差是半个行高；滚过去以后中心正好在 1/3
        val viewport = 900
        val start = -300
        val size = 120
        val error = lyricAnchorError(itemOffset = 0, itemSize = size, viewportStartOffset = start, viewportHeight = viewport, anchor = 1f / 3f)
        assertEquals(60f, error, 1e-3f)
        val after = lyricAnchorError(itemOffset = -error.toInt(), itemSize = size, viewportStartOffset = start, viewportHeight = viewport, anchor = 1f / 3f)
        assertEquals(0f, after, 1e-3f)
        // 中心离视口顶 = offset − viewportStart + size / 2
        assertEquals(viewport / 3f, -error - start + size / 2f, 1e-3f)
    }

    @Test
    fun farJumpsSnapNearOnesScroll() {
        assertFalse(rushShouldSnap(target = 12, firstVisible = 2, placed = true, reduceMotion = false, resized = false))
        assertTrue(rushShouldSnap(target = 13, firstVisible = 2, placed = true, reduceMotion = false, resized = false))
        assertTrue(rushShouldSnap(target = 0, firstVisible = 40, placed = true, reduceMotion = false, resized = false))
        assertTrue(rushShouldSnap(target = 3, firstVisible = 2, placed = false, reduceMotion = false, resized = false))
        assertTrue(rushShouldSnap(target = 3, firstVisible = 2, placed = true, reduceMotion = true, resized = false))
        assertTrue(rushShouldSnap(target = 3, firstVisible = 2, placed = true, reduceMotion = false, resized = true))
    }

    @Test
    fun rowsAddAnIntroAndLongInterludes() {
        val lines = listOf(
            line(0, 4_000, 6_000, "第一句"),
            line(1, 6_500, 8_000, "第二句"),
            // 上一句 8 秒唱完，下一句 13 秒才来：中间 5 秒算间奏
            line(2, 13_000, 15_000, "第三句"),
        )
        val rows = rushRows(lines)
        assertEquals(listOf("intro", "l0", "l1", "gap1", "l2"), rows.map { it.key })
        assertNull(rows[0].line)
        assertEquals(0L, rows[0].startMs)
        assertEquals(4_000L, rows[0].nextMs)
        assertEquals(6_500L, rows[1].nextMs)
        assertEquals(8_000L, rows[3].startMs)
        assertEquals(13_000L, rows[3].nextMs)
        assertNull(rows[4].nextMs)
        assertEquals(rows.size, rows.map { it.key }.toSet().size)
        // 开场不到 1 秒不放三点
        assertEquals("l0", rushRows(listOf(line(0, 900, 2_000, "早"))).first().key)
        // 等歌词：一行占位三点
        val waiting = rushRows(emptyList())
        assertEquals(1, waiting.size)
        assertTrue(waiting[0].placeholder)
    }

    @Test
    fun currentRowIsTheLastStartedOne() {
        val rows = rushRows(listOf(line(0, 4_000, 6_000, "a"), line(1, 6_500, 8_000, "b"), line(2, 13_000, 15_000, "c")))
        assertEquals(0, rushCurrentRow(rows, 0))
        assertEquals(0, rushCurrentRow(rows, 3_999))
        assertEquals(1, rushCurrentRow(rows, 4_000))
        assertEquals(1, rushCurrentRow(rows, 6_499))
        assertEquals(2, rushCurrentRow(rows, 6_500))
        // 唱完到间奏开始之前仍停在上一句
        assertEquals(2, rushCurrentRow(rows, 7_999))
        assertEquals(3, rushCurrentRow(rows, 8_000))
        assertEquals(4, rushCurrentRow(rows, 13_000))
        assertEquals(4, rushCurrentRow(rows, 99_000))
        assertEquals(0, rushCurrentRow(rushRows(emptyList()), 5_000))
    }

    // ---- 模糊阶梯 ----

    @Test
    fun blurLadderAddsThreeDpPerLineUpToTen() {
        // 强度 1（“中”）就是原来开着的样子
        assertEquals(listOf(0f, 3f, 6f, 9f, 10f, 10f), (0..5).map { rushBlurDp(it, depth = 1f, manual = false) })
        assertEquals(6f, rushBlurDp(-2, depth = 1f, manual = false), 0f)
        assertEquals(0f, rushBlurDp(3, depth = 0f, manual = false), 0f)
        assertEquals(0f, rushBlurDp(3, depth = 1f, manual = true), 0f)
    }

    @Test
    fun blurDepthScalesStepAndCap() {
        val strong = (1..4).map { rushBlurDp(it, depth = 1.5f, manual = false) }
        assertEquals(listOf(4.5f, 9f, 13.5f, 15f), strong.map { (it * 100).roundToInt() / 100f })
        val weak = (1..4).map { rushBlurDp(it, depth = 0.5f, manual = false) }
        assertEquals(listOf(1.5f, 3f, 4.5f, 5f), weak.map { (it * 100).roundToInt() / 100f })
        assertEquals(0f, rushBlurDp(2, depth = 1.5f, manual = true), 0f)
    }

    @Test
    fun blurLabelNamesTheLevel() {
        assertEquals("关", rushBlurLabel(0f))
        assertEquals("关", rushBlurLabel(0.01f))
        assertEquals("弱 · 每离一句多 1.5dp，最多 5dp", rushBlurLabel(0.5f))
        assertEquals("中 · 每离一句多 3.0dp，最多 10dp", rushBlurLabel(1f))
        assertEquals("中 · 每离一句多 2.3dp，最多 8dp", rushBlurLabel(0.75f))
        assertEquals("强 · 每离一句多 4.5dp，最多 15dp", rushBlurLabel(1.5f))
        assertTrue(rushBlurLabel(0.74f).startsWith("弱"))
        assertTrue(rushBlurLabel(1.25f).startsWith("强"))
    }

    // ---- 间奏三点 ----

    @Test
    fun dotProgressStaggersByFifteenPercent() {
        assertEquals(0f, rushDotProgress(0f, 0), 0f)
        assertEquals(0.7f, rushDotProgress(0.5f, 0), 1e-5f)
        assertEquals(0.49f, rushDotProgress(0.5f, 1), 1e-5f)
        assertEquals(0.28f, rushDotProgress(0.5f, 2), 1e-5f)
        assertEquals(0f, rushDotProgress(0.2f, 2), 0f)
        assertEquals(1f, rushDotProgress(1f, 0), 0f)
        assertEquals(1f, rushDotProgress(1f, 1), 0f)
        assertEquals(0.98f, rushDotProgress(1f, 2), 1e-5f)
    }

    @Test
    fun lineProgressRunsToTheNextRow() {
        assertEquals(0f, rushLineProgress(500, 1_000, 3_000), 0f)
        assertEquals(0.5f, rushLineProgress(2_000, 1_000, 3_000), 1e-6f)
        assertEquals(1f, rushLineProgress(9_000, 1_000, 3_000), 0f)
        assertEquals(1f, rushLineProgress(0, 1_000, null), 0f)
        assertEquals(1f, rushLineProgress(0, 1_000, 1_000), 0f)
    }

    // ---- 逐字粗细 ----

    @Test
    fun wordWeightFollowsRushDurationTable() {
        assertEquals(300, rushWordWeight(0))
        assertEquals(300, rushWordWeight(500))
        assertEquals(500, rushWordWeight(501))
        assertEquals(500, rushWordWeight(1_000))
        assertEquals(700, rushWordWeight(1_001))
        assertEquals(700, rushWordWeight(1_500))
        assertEquals(900, rushWordWeight(1_501))
        assertEquals(900, rushWordWeight(4_000))
    }

    // ---- 拆词 ----

    @Test
    fun latinSyllablesStayTogetherAndSpacesBecomeGaps() {
        val l = line(0, 0, 3_000, "Welcome to Rush", words = listOf(word("Wel", 0, 300), word("come ", 300, 900), word("to ", 900, 1_200), word("Rush", 1_200, 3_000)))
        val tokens = rushTokens(l, wordTimed = true)
        assertEquals(listOf("Wel", "come", "to", "Rush"), tokens.map { it.text })
        assertEquals(listOf(false, false, true, true), tokens.map { it.gapBefore })
        assertEquals(listOf(true, false, true, true), tokens.map { it.breakBefore })
        assertTrue(tokens.none { it.cjk })
    }

    @Test
    fun cjkCharactersHaveNoGapsAndPunctuationSticks() {
        val l = line(0, 0, 2_000, "我爱你，", words = listOf(word("我", 0, 400), word("爱", 400, 800), word("你", 800, 1_500), word("，", 1_500, 1_600)))
        val tokens = rushTokens(l, wordTimed = true)
        assertEquals(listOf("我", "爱", "你", "，"), tokens.map { it.text })
        assertTrue(tokens.all { it.cjk })
        assertTrue(tokens.none { it.gapBefore })
        assertEquals(listOf(true, true, true, false), tokens.map { it.breakBefore })
        assertTrue(rushIsCjk("が"))
        assertTrue(rushIsCjk("사"))
        assertFalse(rushIsCjk("a"))
    }

    @Test
    fun plainLrcLinesLightUpAsAWhole() {
        val l = line(0, 5_000, 9_000, "你好 world")
        val tokens = rushTokens(l, wordTimed = false)
        assertEquals(listOf("你", "好", "world"), tokens.map { it.text })
        assertEquals(listOf(false, false, true), tokens.map { it.gapBefore })
        assertTrue(tokens.all { it.progress(4_999) == 0f })
        assertTrue(tokens.all { it.progress(5_000) == 1f })
    }

    @Test
    fun untimedLineInATimedSongSplitsByCharTimings() {
        val l = line(0, 0, 1_000, "ab cd")
        val tokens = rushTokens(l, wordTimed = true)
        assertEquals(listOf("ab", "cd"), tokens.map { it.text })
        // 4 个字分句长的 85%：第一个词占前两个字
        assertEquals(0L, tokens[0].startMs)
        assertEquals(425L, tokens[0].endMs)
        assertTrue(tokens[1].startMs >= tokens[0].endMs)
        assertEquals(0.5f, tokens[0].progress(212), 0.01f)
    }

    // ---- 配色对比度 ----

    @Test
    fun coverTonesStayDarkAndTextKeepsFourAndAHalfToOne() {
        val playerText = Color(0xFFE2E2E9) // 播放页深色主题的 onSurface（色调 90 左右）
        for (hue in 0 until 360 step 15) {
            for (chroma in listOf(0.0, 8.0, 30.0, 60.0, 100.0)) {
                for (tone in listOf(5.0, 20.0, 40.0, 55.0, 75.0, 95.0)) {
                    val seed = Hct.from(hue.toDouble(), chroma, tone).toColor()
                    val (vibrant, muted) = coverTones(seed)
                    val label = "hue=$hue chroma=$chroma tone=$tone"
                    assertTrue(label, vibrant.toHct().tone <= 40.6)
                    assertTrue(label, muted.toHct().tone <= vibrant.toHct().tone + 0.6)
                    assertTrue(label, contrastRatio(vibrant, readableOn(vibrant)) >= 4.5f)
                    assertTrue(label, contrastRatio(muted, readableOn(muted)) >= 4.5f)
                    // 页头、控件是播放页的浅色字，压在 Rush 底色上也要看得清
                    assertTrue(label, contrastRatio(vibrant, playerText) >= 4.5f)
                    assertTrue(label, contrastRatio(muted, playerText) >= 4.5f)
                }
            }
        }
    }

    @Test
    fun everyPaletteChoiceIsReadable() {
        val stage = StageColors(
            text = Color(0xFFE2E2E9),
            dim = Color(0x47E2E2E9),
            accent = Color(0xFFAAC7FF),
            accentAlt = Color(0xFFDCBCE0),
            surface = Color(0xFF111318),
            cover = List(4) { Color(0xFFE0485A) },
            coverVibrant = Color.Unspecified,
            onCoverVibrant = Color.Unspecified,
            coverMuted = Color.Unspecified,
            onCoverMuted = Color.Unspecified,
        ).let { base ->
            val (v, m) = coverTones(base.cover[0])
            base.copy(coverVibrant = v, onCoverVibrant = readableOn(v), coverMuted = m, onCoverMuted = readableOn(m))
        }
        for (choice in listOf(RUSH_COLORS_VIBRANT, RUSH_COLORS_MUTED, RUSH_COLORS_PLAYER)) {
            val palette = rushPalette(stage, choice)
            assertTrue(choice, contrastRatio(palette.background, palette.content) >= 4.5f)
            assertEquals(6, palette.hypnotic.size)
        }
        assertEquals(stage.coverVibrant, rushPalette(stage, "unknown").background)
        assertEquals(21f, contrastRatio(Color.White, Color.Black), 1e-3f)
        assertEquals(Color.Black, readableOn(Color.White))
        assertEquals(Color.White, readableOn(Color(0xFF202020)))
    }

    @Test
    fun customPaletteUsesTheTwoSettingColors() {
        val stage = sampleStage()
        val background = Color(0xFF1B2A4A)
        val text = Color(0xFFF4C7D0)
        val palette = rushPalette(stage, RUSH_COLORS_CUSTOM, background, text)
        assertEquals(background, palette.background)
        assertEquals(text, palette.content)
        assertEquals(background.blend(text, 0.25f), palette.wave)
        assertEquals(6, palette.hypnotic.size)
        assertEquals(background.lighten(2f), palette.hypnotic.first())
        assertEquals(background.darken(2f), palette.hypnotic.last())
        // 自定义不跟封面变
        val otherCover = stage.copy(coverVibrant = Color(0xFF203040), cover = List(4) { Color(0xFF00FF00) })
        assertEquals(palette.background, rushPalette(otherCover, RUSH_COLORS_CUSTOM, background, text).background)
    }

    @Test
    fun customColorsAreSettings() {
        val schema = RushVisualizer.settings
        val colors = schema[2] as LyricSetting.Choice
        assertEquals(listOf("vibrant", "muted", "player", "custom"), colors.options.map { it.first })
        assertEquals("自定义", colors.options.last().second)
        assertEquals(setOf("custom"), colors.shuffleExclude)
        val background = schema[3] as LyricSetting.Color
        val text = schema[4] as LyricSetting.Color
        assertEquals("背景", background.label)
        assertEquals("文字", text.label)
        assertEquals(SettingCondition("colors", setOf("custom")), background.visibleWhen)
        assertEquals(SettingCondition("colors", setOf("custom")), text.visibleWhen)
        // 初值取封面的鲜艳色和它的文字色
        val stage = sampleStage()
        assertEquals(stage.coverVibrant, background.seed!!(stage))
        assertEquals(stage.onCoverVibrant, text.seed!!(stage))

        val look = rushLook(SettingValues(schema, mapOf("colors" to "custom", "customBackground" to "#1b2a4a", "customText" to "#F4C7D0")))
        assertEquals("custom", look.colors)
        assertEquals(Color(0xFF1B2A4A), look.customBackground)
        assertEquals(Color(0xFFF4C7D0), look.customText)
        val defaults = rushLook(SettingValues(schema, emptyMap()))
        assertEquals(Color(0xFF2C5F5A), defaults.customBackground)
        assertEquals(Color(0xFFFFE9B8), defaults.customText)
        // 只有选了自定义才显示两个色块
        assertFalse(SettingValues(schema, emptyMap()).visible(background))
        assertTrue(SettingValues(schema, mapOf("colors" to "custom")).visible(text))
    }

    @Test
    fun autoTextColorIsAlwaysReadable() {
        for (hue in 0 until 360 step 36) {
            for (tone in listOf(8.0, 30.0, 55.0, 85.0)) {
                for (chroma in listOf(0.0, 40.0, 90.0)) {
                    val background = Hct.from(hue.toDouble(), chroma, tone).toColor()
                    val text = autoTextColor(background)
                    assertTrue("hue=$hue tone=$tone chroma=$chroma", contrastRatio(background, text) >= 4.5f)
                }
            }
        }
        // 底色亮配深字、底色暗配浅字，同色相、低彩度
        assertTrue(autoTextColor(Color(0xFFFFE9B8)).luminance() < 0.1f)
        assertTrue(autoTextColor(Color(0xFF1B2A4A)).luminance() > 0.6f)
        assertTrue(autoTextColor(Color(0xFF1B2A4A)).toHct().chroma <= 16.5)
    }

    @Test
    fun coverSwatchesAreSixDistinctColors() {
        val swatches = coverSwatches(sampleStage(cover = listOf(Color(0xFFE0485A), Color(0xFF3060C0), Color(0xFF40A070), Color(0xFFE0485A))))
        assertEquals(6, swatches.size)
        assertEquals(6, swatches.map { it.toHex() }.toSet().size)
        // 封面只有一种颜色时也凑得出来，不重复
        val flat = coverSwatches(sampleStage(cover = List(4) { Color(0xFF808080) }))
        assertEquals(flat.map { it.toHex() }.toSet().size, flat.size)
        assertTrue(flat.size in 3..6)
    }

    @Test
    fun recentColorsKeepTheNewestEight() {
        var recent = emptyList<String>()
        for (i in 1..10) recent = pushRecentColor(recent, Color(0xFF000000 + i))
        assertEquals(8, recent.size)
        assertEquals("#00000A", recent.first())
        recent = pushRecentColor(recent, Color(0xFF000005))
        assertEquals("#000005", recent.first())
        assertEquals(1, recent.count { it == "#000005" })
        assertEquals(listOf("#ABCDEF"), pushRecentColor(listOf("#abcdef"), Color(0xFFABCDEF)))
    }

    private fun sampleStage(cover: List<Color> = List(4) { Color(0xFFE0485A) }): StageColors {
        val (v, m) = coverTones(cover[0])
        return StageColors(
            text = Color(0xFFE2E2E9),
            dim = Color(0x47E2E2E9),
            accent = Color(0xFFAAC7FF),
            accentAlt = Color(0xFFDCBCE0),
            surface = Color(0xFF111318),
            cover = cover,
            coverVibrant = v,
            onCoverVibrant = readableOn(v),
            coverMuted = m,
            onCoverMuted = readableOn(m),
        )
    }

    @Test
    fun gradientColorsIncludeBothEnds() {
        val colors = rushGradientColors(Color.White, Color.Black, 6)
        assertEquals(6, colors.size)
        assertEquals(Color.White, colors.first())
        assertEquals(Color.Black, colors.last())
        assertEquals(0.6f, colors[2].red, 1e-5f)
    }

    @Test
    fun hypnoticPaletteIsTwelveColorsLikeRush753() {
        val light = Color(0xFFB1D1F3)
        val dark = Color(0xFF0068B4)
        val colors = rushHypnoticColors(light, dark)
        assertEquals(RUSH_HYPNOTIC_PALETTE, colors.size)
        // 前 6 个是两端之间的渐变，后 6 个是两端各掺 20% 蓝、红、绿
        assertEquals(rushGradientColors(light, dark, 6), colors.subList(0, 6))
        assertEquals(light, colors[0])
        assertEquals(dark, colors[5])
        assertEquals(
            listOf(Color.Blue, Color.Red, Color.Green).flatMap { listOf(light.blend(it, 0.2f), dark.blend(it, 0.2f)) },
            colors.subList(6, 12),
        )
    }

    // ---- 流光网格 ----

    @Test
    fun meshVerticesMatchRushGoldenValues() {
        // 照 Rush 7.5.3 的式子另算的值：相位 0 和静止帧 0.17
        assertOffset(Offset(0.229410f, 0.382142f), rushMeshVertex(1, 1, 0f))
        assertOffset(Offset(0.562744f, 1f / 3f), rushMeshVertex(1, 2, 0f))
        assertOffset(Offset(0.437256f, 0.780793f), rushMeshVertex(2, 1, 0f))
        assertOffset(Offset(0.230690f, 0.260781f), rushMeshVertex(1, 1, RUSH_MESH_STATIC_PHASE))
        assertOffset(Offset(0.669180f, 0.438490f), rushMeshVertex(1, 2, RUSH_MESH_STATIC_PHASE))
        // 边上的顶点只沿边滑
        assertOffset(Offset(0.435977f, 0f), rushMeshVertex(0, 1, RUSH_MESH_STATIC_PHASE))
        assertOffset(Offset(0f, 0.360735f), rushMeshVertex(1, 0, RUSH_MESH_STATIC_PHASE))
    }

    @Test
    fun meshCornersStayPinnedAndTheLoopIsSeamless() {
        for (phase in listOf(0f, 0.17f, 0.42f, 0.9f)) {
            for (row in 0..RUSH_MESH_ROWS) for (column in 0..RUSH_MESH_COLUMNS) {
                val p = rushMeshVertex(row, column, phase)
                val fx = column / RUSH_MESH_COLUMNS.toFloat()
                val fy = row / RUSH_MESH_ROWS.toFloat()
                assertTrue(abs(p.x - fx) <= RUSH_MESH_WOBBLE + 1e-6f && abs(p.y - fy) <= RUSH_MESH_WOBBLE + 1e-6f)
                if (column == 0 || column == RUSH_MESH_COLUMNS) assertEquals(fx, p.x, 0f)
                if (row == 0 || row == RUSH_MESH_ROWS) assertEquals(fy, p.y, 0f)
                // 一圈接下一圈不跳
                assertOffset(p, rushMeshVertex(row, column, phase + 1f))
            }
        }
        // 相位从静止帧起步，60 秒一圈
        assertEquals(RUSH_MESH_STATIC_PHASE, rushMeshPhase(0f), 1e-6f)
        assertEquals(RUSH_MESH_STATIC_PHASE, rushMeshPhase(60f), 1e-5f)
        assertEquals(RUSH_MESH_STATIC_PHASE + 0.5f, rushMeshPhase(30f), 1e-5f)
    }

    @Test
    fun meshSampleWalksTheColorList() {
        val colors = listOf(Color.Red, Color.Green, Color.Blue)
        assertEquals(Color.Red, rushMeshSample(colors, 0f))
        assertEquals(Color.Blue, rushMeshSample(colors, 1f))
        assertEquals(Color.Green, rushMeshSample(colors, 0.5f))
        assertEquals(Color.Blue, rushMeshSample(colors, 2f))
        assertEquals(Color.Red, rushMeshSample(listOf(Color.Red), 0.7f))
    }

    @Test
    fun catmullRomWeightsHitTheMiddlePointsAtTheEnds() {
        val w = FloatArray(4)
        rushCatmullRom(0f, w)
        assertEquals(listOf(0f, 1f, 0f, 0f), w.toList())
        rushCatmullRom(1f, w)
        assertEquals(listOf(0f, 0f, 1f, 0f), w.toList())
        rushCatmullRom(0.37f, w)
        assertEquals(1f, w.sum(), 1e-6f)
    }

    @Test
    fun oklabMatchesComposeAndRoundTrips() {
        val lab = FloatArray(3)
        val rgb = FloatArray(3)
        for (c in listOf(Color(0xFF0068B4), Color(0xFFB1D1F3), Color(0xFFE0485A), Color.White, Color.Black, Color(0xFF2C5F5A))) {
            rushSrgbToOklab(c.red, c.green, c.blue, lab)
            val ref = c.convert(ColorSpaces.Oklab)
            assertEquals(ref.red, lab[0], 2e-3f)
            assertEquals(ref.green, lab[1], 2e-3f)
            assertEquals(ref.blue, lab[2], 2e-3f)
            rushOklabToSrgb(lab[0], lab[1], lab[2], rgb)
            assertEquals(c.red, rgb[0], 1e-3f)
            assertEquals(c.green, rgb[1], 1e-3f)
            assertEquals(c.blue, rgb[2], 1e-3f)
        }
    }

    @Test
    fun meshPatchesHitTheVertexPositionsAndColorsExactly() {
        val palette = rushHypnoticColors(Color(0xFFB1D1F3), Color(0xFF0068B4))
        val phase = 0.42f
        val mesh = RushMesh()
        mesh.prepare(phase, palette)
        for (pr in 0 until RUSH_MESH_ROWS) for (pc in 0 until RUSH_MESH_COLUMNS) {
            for ((du, dv) in listOf(0 to 0, 1 to 0, 0 to 1, 1 to 1)) {
                val row = pr + dv
                val column = pc + du
                assertOffset(rushMeshVertex(row, column, phase), mesh.position(pr, pc, du.toFloat(), dv.toFloat()))
                assertColor(rushMeshVertexColor(row, column, phase, palette), mesh.color(pr, pc, du.toFloat(), dv.toFloat()), 1.5f / 255f)
            }
        }
        // 相邻两片共用的边上位置和颜色一样，没有接缝
        for (v in listOf(0.2f, 0.5f, 0.8f)) {
            assertOffset(mesh.position(1, 0, 1f, v), mesh.position(1, 1, 0f, v))
            assertColor(mesh.color(1, 0, 1f, v), mesh.color(1, 1, 0f, v), 1.5f / 255f)
            assertOffset(mesh.position(0, 2, v, 1f), mesh.position(1, 2, v, 0f))
            assertColor(mesh.color(0, 2, v, 1f), mesh.color(1, 2, v, 0f), 1.5f / 255f)
        }
    }

    @Test
    fun meshRenderCoversEveryPixelAndFollowsTheBicubicSurface() {
        val palette = rushHypnoticColors(Color(0xFFFFE9B8), Color(0xFF2C5F5A))
        val mesh = RushMesh()
        for ((w, h) in listOf(72 to 160, 160 to 90, 50 to 50, 7 to 3)) {
            val out = IntArray(w * h)
            // 不铺底：三角形自己要把每个像素都盖到
            mesh.render(RUSH_MESH_STATIC_PHASE, palette, w, h, out, ground = false)
            assertTrue("${w}x$h", out.all { it ushr 24 == 0xFF })
            if (w < 50) continue
            // 像素中心反解回网格上的 (u, v)，和直接按 Bezier 片 + Catmull-Rom 算的颜色比
            val pixels = listOf(0 to 0, w - 1 to 0, 0 to h - 1, w - 1 to h - 1, w / 2 to h / 2, w / 3 to h / 5, w * 4 / 5 to h * 2 / 3)
            for ((x, y) in pixels) {
                val expected = meshColorAt(mesh, (x + 0.5f) / w, (y + 0.5f) / h)
                assertColor(expected, Color(out[y * w + x]), 3f / 255f)
            }
        }
    }

    /** 网格上归一化位置 (x, y) 的颜色：逐片用牛顿法解 position(u, v) = (x, y)，落在片内就取那里的颜色。 */
    private fun meshColorAt(mesh: RushMesh, x: Float, y: Float): Color {
        for (pr in 0 until RUSH_MESH_ROWS) for (pc in 0 until RUSH_MESH_COLUMNS) {
            var u = 0.5f
            var v = 0.5f
            repeat(30) {
                val p = mesh.position(pr, pc, u, v)
                val d = 1e-3f
                val pu = mesh.position(pr, pc, u + d, v)
                val pv = mesh.position(pr, pc, u, v + d)
                val a = (pu.x - p.x) / d
                val b = (pv.x - p.x) / d
                val c = (pu.y - p.y) / d
                val e = (pv.y - p.y) / d
                val det = a * e - b * c
                val ex = x - p.x
                val ey = y - p.y
                u += (e * ex - b * ey) / det
                v += (-c * ex + a * ey) / det
            }
            if (u in -1e-3f..1.001f && v in -1e-3f..1.001f) return mesh.color(pr, pc, u.coerceIn(0f, 1f), v.coerceIn(0f, 1f))
        }
        error("($x, $y) is not on the mesh")
    }

    @Test
    fun meshImageIsAQuarterCappedAt160() {
        assertEquals(IntSize(72, 160), rushMeshImageSize(1080f, 2400f))
        assertEquals(IntSize(160, 90), rushMeshImageSize(1920f, 1080f))
        assertEquals(IntSize(100, 75), rushMeshImageSize(400f, 300f))
        assertEquals(IntSize(2, 2), rushMeshImageSize(3f, 2f))
    }

    // ---- 两端渐变模糊 ----

    @Test
    fun edgeStripsCoverTenPercentAtEachEndWithFallingRadius() {
        val strips = rushEdgeStrips(1000f, 18f)
        assertEquals(6, strips.size)
        val top = strips.take(3)
        val bottom = strips.drop(3)
        assertEquals(0f, top.first().top, 0f)
        assertEquals(1000f * RUSH_EDGE_FRACTION, top.last().bottom, 1e-3f)
        assertEquals(1000f * (1f - RUSH_EDGE_FRACTION), bottom.first().top, 1e-3f)
        assertEquals(1000f, bottom.last().bottom, 1e-3f)
        // 条与条首尾相接，从上往下排
        for (i in 1 until strips.size) if (i != 3) assertEquals(strips[i - 1].bottom, strips[i].top, 1e-3f)
        // 边上 5/6、中间 1/2、靠里 1/6 倍
        top.map { it.radius }.zip(listOf(15f, 9f, 3f)).forEach { (r, e) -> assertEquals(e, r, 1e-4f) }
        bottom.map { it.radius }.zip(listOf(3f, 9f, 15f)).forEach { (r, e) -> assertEquals(e, r, 1e-4f) }
        assertTrue(rushEdgeStrips(0f, 18f).isEmpty())
        assertTrue(rushEdgeStrips(1000f, 0f).isEmpty())
    }

    private fun assertOffset(expected: Offset, actual: Offset) {
        assertEquals("x of $actual", expected.x, actual.x, 1e-5f)
        assertEquals("y of $actual", expected.y, actual.y, 1e-5f)
    }

    private fun assertColor(expected: Color, actual: Color, tolerance: Float) {
        assertEquals("red of $actual", expected.red, actual.red, tolerance)
        assertEquals("green of $actual", expected.green, actual.green, tolerance)
        assertEquals("blue of $actual", expected.blue, actual.blue, tolerance)
    }

    // ---- 律动弹簧 ----

    @Test
    fun criticallyDampedSpringSettlesWithoutOvershoot() {
        val spring = RushSpring(50f)
        var peak = 0f
        repeat(300) {
            spring.step(100f, 1f / 60f)
            peak = maxOf(peak, spring.value)
        }
        assertEquals(100f, spring.value, 0.5f)
        assertTrue(peak <= 100.001f)
    }

    // ---- 声明与设置默认值 ----

    @Test
    fun declarationMatchesTheBrief() {
        assertEquals("rush", RushVisualizer.id)
        assertEquals("Rush", RushVisualizer.label)
        assertEquals(1, RushVisualizer.order)
        assertEquals(ModOrigin("Rush", "7.5.3", "shub39", "GPL-3.0", kind = "应用"), RushVisualizer.origin)
        assertEquals(2, RushVisualizer.hiddenSettings)
        assertFalse(RushVisualizer.hostBackground)
        assertFalse(RushVisualizer.hostSubtitles)
        assertTrue(RushVisualizer.interactive)
        assertFalse(RushVisualizer.wantsAudio)
        assertSame(RushVisualizer, LyricVisualizers.all[1])
        assertSame(RushVisualizer, LyricVisualizers.byId("rush"))
    }

    @Test
    fun settingsDefaultsMatchTheDesign() {
        val schema = RushVisualizer.settings
        assertEquals(
            listOf("background", "rhythm", "colors", "customBackground", "customText", "align", "size", "blur", "expressive"),
            schema.map { it.key },
        )
        // 同一台设备上每次拿到的是同一份表（设置值按表身份比较）
        assertSame(schema, RushVisualizer.settings)
        val defaults = SettingValues(schema, emptyMap())
        val look = rushLook(defaults)
        assertEquals("solid", look.background)
        assertEquals("wave", look.rhythm)
        assertEquals("vibrant", look.colors)
        assertEquals(RushAlign.Start, look.align)
        assertEquals(1f, look.size, 0f)
        // 单测里没定设备档位，按能实时模糊算：默认“中”
        assertEquals(1f, look.blur, 0f)
        assertFalse(look.expressive)
        assertEquals(0, defaults.changed)
        assertEquals("背景选“律动”时生效", schema[1].summary)

        val size = schema[6] as LyricSetting.Number
        assertEquals(0.8f, size.min, 0f)
        assertEquals(1.4f, size.max, 0f)
        assertEquals(0.1f, size.step, 0f)
        assertEquals(1.4f, SettingValues(schema, mapOf("size" to "1.6")).number("size"), 1e-6f)
        assertEquals(1.2f, SettingValues(schema, mapOf("size" to "1.2")).number("size"), 1e-6f)
        assertEquals("solid", SettingValues(schema, mapOf("background" to "bogus")).choice("background"))
        assertEquals(RushAlign.End, rushLook(SettingValues(schema, mapOf("align" to "end"))).align)

        val blur = schema[7] as LyricSetting.Slider
        assertEquals(0f, blur.min, 0f)
        assertEquals(1.5f, blur.max, 0f)
        assertEquals(listOf(0f, 0.5f, 1f, 1.5f), blur.ticks)
        assertEquals(listOf("关", "弱", "中", "强"), blur.tickLabels)
        assertEquals(31, blur.minSdk)
        assertEquals(1.5f, rushLook(SettingValues(schema, mapOf("blur" to "1.5"))).blur, 0f)
    }

    @Test
    fun oldBlurToggleMigrates() {
        val schema = RushVisualizer.settings
        // 旧版本存的是开关
        assertEquals(0f, rushLook(SettingValues(schema, mapOf("blur" to "false"))).blur, 0f)
        assertEquals(1f, rushLook(SettingValues(schema, mapOf("blur" to "true"))).blur, 0f)
        // 下次写设置时改写成数（等于默认的“中”就不存）
        assertEquals(mapOf("blur" to "0.0"), sanitizeSettings(schema, mapOf("blur" to "false")))
        assertEquals(emptyMap<String, String>(), sanitizeSettings(schema, mapOf("blur" to "true")))
    }

    @Test
    fun audioOnlyForTheRhythmBackground() {
        val schema = RushVisualizer.settings
        assertFalse(RushVisualizer.wantsAudio(SettingValues(schema, emptyMap())))
        for (bg in listOf("solid", "cover", "hypnotic")) {
            assertFalse(bg, RushVisualizer.wantsAudio(SettingValues(schema, mapOf("background" to bg))))
        }
        assertTrue(RushVisualizer.wantsAudio(SettingValues(schema, mapOf("background" to "rhythm"))))
        // 其它模式不改设置也照旧
        val rings = LyricVisualizers.byId("rings")
        assertEquals(rings.wantsAudio, rings.wantsAudio(SettingValues(rings.settings, emptyMap())))
    }

    private fun line(index: Int, start: Long, end: Long, text: String, words: List<LyricWord> = emptyList()) =
        StageLine(index, start, end, text, words, "", "")

    private fun word(text: String, start: Long, end: Long) = LyricWord(start, end, text)
}
