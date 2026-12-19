package com.github.mytv.music

import com.github.mytv.music.data.native.KuwoProvider
import com.github.mytv.music.data.native.MiguProvider
import com.github.mytv.music.data.native.SodaProvider
import com.github.mytv.music.data.native.convertTtmlToLrc
import com.github.mytv.music.data.native.convertYrcToLrc
import com.github.mytv.music.data.native.dropPlaceholderTranslation
import com.github.mytv.music.data.native.mergeLyricLayers
import com.github.mytv.music.ui.LyricsParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 逐字歌词来源转换：网易 YRC、酷我/汽水逐字标签、Apple TTML，输出统一为增强 LRC。 */
class VerbatimLyricTest {
    private val kuwo = KuwoProvider()
    private val soda = SodaProvider()
    private val migu = MiguProvider()

    @Test
    fun neteaseYrcConvertsToVerbatimLrc() {
        val yrc = "[1000,2000](1000,300,0)难(1300,300,0)道(1600,600,0)是"
        assertEquals(
            "[00:01.000]<00:01.000>难</00:01.300><00:01.300>道</00:01.600><00:01.600>是</00:02.200>",
            convertYrcToLrc(yrc),
        )
    }

    @Test
    fun neteaseYrcKeepsWordDurations() {
        val words = LyricsParser.parse(convertYrcToLrc("[1000,2000](1000,600,0)长(1600,300,0)短")).lines.single().words
        assertEquals(1_600L, words[0].endMs)
        assertEquals(1_900L, words[1].endMs)
    }

    @Test
    fun neteaseTranslationMergesByTimestamp() {
        val merged = mergeLyricLayers(
            original = "[00:01.000]<00:01.000>Hello",
            translation = "[00:01.00]你好\n[00:03.00]世界",
            romaji = "[00:01.00]haro",
        )
        assertEquals("[00:01.000]<00:01.000>Hello\n[00:01.000]haro\n[00:01.000]你好", merged)
    }

    @Test
    fun neteaseTranslationAlignsWithLrcOrderWhenYrcTimesDiffer() {
        val yrc = """
            [0,4000](0,1000,0)编(1000,1000,0)曲(2000,1000,0)：(3000,1000,0)某人
            [4000,3000](4000,1000,0)我(5000,1000,0)曾(6000,1000,0)将
            [9000,3000](9000,1000,0)青(10000,1000,0)春(11000,1000,0)翻
        """.trimIndent()
        val merged = mergeLyricLayers(
            original = convertYrcToLrc(yrc),
            translation = "[00:06.820]I once\n[00:10.460]youth",
            reference = "[00:04.402]编曲：某人\n[00:06.820]我曾将\n[00:10.460]青春翻",
        )
        assertEquals(
            "[00:00.000]<00:00.000>编</00:01.000><00:01.000>曲</00:02.000><00:02.000>：</00:03.000><00:03.000>某人</00:04.000>\n" +
                "[00:04.000]<00:04.000>我</00:05.000><00:05.000>曾</00:06.000><00:06.000>将</00:07.000>\n" +
                "[00:04.000]I once\n" +
                "[00:09.000]<00:09.000>青</00:10.000><00:10.000>春</00:11.000><00:11.000>翻</00:12.000>\n" +
                "[00:09.000]youth",
            merged,
        )
    }

    @Test
    fun neteaseHeaderLineDoesNotStealFirstTranslation() {
        val merged = mergeLyricLayers(
            original = "[00:00.700]作词 : X\n[00:00.900]Hello",
            translation = "[00:00.851]你好",
            reference = "[00:00.636]作词 : X\n[00:00.851]Hello",
        )
        assertEquals("[00:00.700]作词 : X\n[00:00.900]Hello\n[00:00.900]你好", merged)
    }

    @Test
    fun neteaseTranslationToleratesFractionFormatting() {
        val merged = mergeLyricLayers(
            original = "[00:01.851]Hello",
            translation = "[00:01.85]你好",
            reference = "[00:01.851]Hello",
        )
        assertEquals("[00:01.851]Hello\n[00:01.851]你好", merged)
    }

    @Test
    fun neteaseAlignmentSkipsExtraLrcLine() {
        val merged = mergeLyricLayers(
            original = "[00:01.000]A\n[00:05.000]B",
            translation = "[00:01.050]甲\n[00:05.050]乙",
            reference = "[00:00.000]作词\n[00:01.050]A\n[00:05.050]B",
        )
        assertEquals("[00:01.000]A\n[00:01.000]甲\n[00:05.000]B\n[00:05.000]乙", merged)
    }

    @Test
    fun translationStaysWithItsOwnLineWhenNeighbourTimesAreClose() {
        // 两句只隔 300ms，译文只给了后一句且时间略偏。旧逻辑对每句各自取 300ms 内最近的译文，
        // 会把「世界」同时贴到 Hello 和 World 上；按时间单调配对时它只属于更近的 World。
        val merged = mergeLyricLayers(
            original = "[00:01.000]Hello\n[00:01.300]World",
            translation = "[00:01.250]世界",
        )
        assertEquals("[00:01.000]Hello\n[00:01.300]World\n[00:01.300]世界", merged)
    }

    @Test
    fun missingTranslationKeepsFollowingLinesAligned() {
        // 中间一句没有译文，后面的译文仍跟着自己的原文行，不能整体提前一行
        val merged = mergeLyricLayers(
            original = "[00:01.000]A\n[00:03.000]B\n[00:05.000]C",
            translation = "[00:01.020]甲\n[00:05.020]丙",
        )
        assertEquals("[00:01.000]A\n[00:01.000]甲\n[00:03.000]B\n[00:05.000]C\n[00:05.000]丙", merged)
    }

    @Test
    fun romanizationWithoutTranslationIsNotMisreadAsTranslation() {
        // 某一句只有音译、没有译文：序列化时补一行原文占位，
        // 解析层才会把这行认成「原文 + 音译」而不是「原文 + 假译文」。
        val merged = mergeLyricLayers(
            original = "[00:01.000]A\n[00:05.000]B\n[00:09.000]C",
            romaji = "[00:01.000]a\n[00:05.000]b\n[00:09.000]c",
            translation = "[00:05.000]乙\n[00:09.000]丙",
        )
        val lines = LyricsParser.parse(merged).lines
        assertEquals(listOf("A", "B", "C"), lines.map { it.text })
        assertEquals(listOf("", "乙", "丙"), lines.map { it.translation })
        assertEquals(listOf("a", "b", "c"), lines.map { it.romanization })
    }

    @Test
    fun repeatedChorusTranslationFillsEveryTimestamp() {
        // 普通 LRC 的译文可以一行挂多个时间戳（同一段副歌重复），每个时间戳都要配到译文
        val merged = mergeLyricLayers(
            original = "[00:01.000]Hello\n[00:30.000]Hello",
            translation = "[00:01.000][00:30.000]你好",
        )
        val lines = LyricsParser.parse(merged).lines
        assertEquals(listOf("Hello", "Hello"), lines.map { it.text })
        assertEquals(listOf("你好", "你好"), lines.map { it.translation })
    }

    @Test
    fun neteaseYrcLineWithoutWordsKeepsText() {
        assertEquals("[00:01.000]前奏", convertYrcToLrc("[1000,2000]前奏"))
    }

    @Test
    fun neteaseYrcFallsBackWhenUnparseable() {
        assertEquals("", convertYrcToLrc("not a yrc"))
        assertEquals("", convertYrcToLrc(" "))
    }

    /**
     * 真实载荷（酷我 MUSIC_268255《吉祥如意》newlyric lrcx=1，2026-12-19 抓取），期望值按 lx-music-desktop
     * kw lrcTools.getWordInfo 逐字算出：`[kuwo:026]` 八进制 22 → 起点、词长都除以 4，整句 4.53 秒唱完。
     * 以前把 `<a,b>` 当成「起点, 时长」读，这句到 03:05 还只亮到「遥」（issue #134 的截图）。
     */
    @Test
    fun kuwoDecodesWordTimingsWithHeaderScale() {
        val raw = "[kuwo:026]\n[ver:v1.0]\n[ti:吉祥如意]\n" +
            "[02:59.490]<480,-480>飘<1240,-280>向<2860,-380>那<3480,2240>遥<4480,2480>远<5100,3860>遥" +
            "<5800,4400>远<6320,5280>的<8440,4200>地<9060,7820>方\n" +
            "[00:40.760]<860,-860>很<3580,-1860>远<4240,2920>很<4840,3640>远<5860,3820>的<7220,4500>地<8220,6220>方"
        assertEquals(
            "[ver:v1.0]\n[ti:吉祥如意]\n" +
                "[02:59.490]<02:59.490>飘</02:59.730><02:59.730>向</03:00.110><03:00.110>那</03:00.920>" +
                "<03:00.920>遥</03:01.230><03:01.230>远</03:01.730><03:01.730>遥</03:02.040><03:02.040>远</03:02.390>" +
                "<03:02.390>的</03:02.650><03:02.650>地</03:03.710><03:03.710>方</03:04.020>\n" +
                "[00:40.760]<00:40.760>很</00:41.190><00:41.190>远</00:42.550><00:42.550>很</00:42.880>" +
                "<00:42.880>远</00:43.180><00:43.180>的</00:43.690><00:43.690>地</00:44.370><00:44.370>方</00:44.870>",
            kuwo.convertKuwoNewLyric(raw),
        )
    }

    @Test
    fun kuwoWithoutHeaderUsesUnitScale() {
        val raw = "[00:26.500]<300,-300>难<900,-300>道"
        assertEquals(
            "[00:26.500]<00:26.500>难</00:26.800><00:26.800>道</00:27.400>",
            kuwo.convertKuwoNewLyric(raw),
        )
    }

    @Test
    fun kuwoClipsPreviousWordWhenNextStartsEarlier() {
        // 前一个词算出来 0–500ms，后一个词 100ms 就开始：前一个截到 100ms
        val raw = "[00:01.000]<500,-500>a<300,-100>b"
        assertEquals(
            "[00:01.000]<00:01.000>a</00:01.100><00:01.100>b</00:01.300>",
            kuwo.convertKuwoNewLyric(raw),
        )
    }

    @Test
    fun kuwoInvalidHeaderFallsBackToWholeLine() {
        val raw = "[kuwo:0]\n[00:01.000]<500,-500>a<300,-100>b"
        assertEquals("[00:01.000]ab", kuwo.convertKuwoNewLyric(raw))
    }

    @Test
    fun kuwoTranslationLinesStayWholeLine() {
        val raw = "[kuwo:026]\n[00:26.500]<300,-300>难<900,-300>道\n[00:26.500]<0,0>难道是错"
        assertEquals(
            "[00:26.500]<00:26.500>难</00:26.650><00:26.650>道</00:26.950>\n[00:26.500]难道是错",
            kuwo.convertKuwoNewLyric(raw),
        )
    }

    @Test
    fun kuwoSongInfoPutsOriginalBeforeTranslation() {
        val lrc = kuwo.convertKuwoSongInfoLrc(
            listOf(
                13.93 to "要怎么做？就这么做",
                13.93 to "またほら君と話そうか",
                19.36 to "现在还能和你说话吧",
                19.36 to "あれだってこれだって",
            ),
        )
        assertEquals(
            "[00:13.93]またほら君と話そうか\n[00:13.93]要怎么做？就这么做\n" +
                "[00:19.36]あれだってこれだって\n[00:19.36]现在还能和你说话吧\n",
            lrc,
        )
    }

    @Test
    fun sodaRelativeWordTimingsShiftToLineStart() {
        assertEquals(
            "[00:05.00]<00:05.100>难</00:05.400><00:05.400>道</00:05.700>\n",
            soda.parseSodaLyric("[5000,2000]<100,300>难<400,300>道"),
        )
    }

    @Test
    fun sodaAbsoluteWordTimingsStayAbsolute() {
        assertEquals("[00:05.00]<00:05.100>难</00:05.400>\n", soda.parseSodaLyric("[5000,2000]<5100,300>难"))
    }

    @Test
    fun sodaPlainLinesUnchanged() {
        assertEquals("[00:05.00]难道\n", soda.parseSodaLyric("[5000,2000]难道"))
    }

    @Test
    fun sodaTranslationFollowsItsOriginalLine() {
        // 汽水《Mystery of Love》抓来的原文与 translations.cn
        val raw = "[17660,4240]<0,430,0>Oh <560,430,0>to <1040,360,0>see <1400,350,0>without <1800,430,0>my <2230,2010,0>eyes\n" +
            "[21900,4560]<0,320,0>The <320,310,0>first <720,430,0>time <1320,430,0>that <1840,430,0>you <2320,1360,0>kissed <3680,880,0>me\n" +
            "[26460,4280]<0,1070,0>Boundless <1200,340,0>by <1540,200,0>the <1740,240,0>time <1980,370,0>I <2350,1930,0>cried\n" +
            "[30740,4640]<0,410,0>I <410,300,0>built <760,430,0>your <1320,550,0>walls <1960,430,0>around <3560,1080,0>me\n" +
            "[35380,4440]<0,550,0>White <560,510,0>noise <1160,320,0>what <1480,270,0>an <1750,480,0>awful <2230,2210,0>sound\n" +
            "[39820,4480]<0,1110,0>Fumbling <1200,430,0>by <1680,710,0>rogue <2390,2090,0>river"
        val translation = "[00:17.66]Oh 不用眼睛就能看见\n" +
            "[00:21.90]你初次吻我的场景\n" +
            "[00:26.46]我的泪水似乎流之不尽\n" +
            "[00:30.74]将自己困在你的温柔乡之中\n" +
            "[00:35.38]白噪声真是令人焦虑的声音\n" +
            "[00:39.82]在罗格河畔游荡"
        val lines = LyricsParser.parse(soda.parseSodaLyric(raw, translation)).lines
        assertEquals(6, lines.size)
        assertEquals("Oh to see without my eyes", lines[0].text)
        assertEquals("Oh 不用眼睛就能看见", lines[0].translation)
        assertEquals(6, lines[0].words.size)
        assertEquals("The first time that you kissed me", lines[1].text)
        assertEquals("你初次吻我的场景", lines[1].translation)
        assertEquals("Boundless by the time I cried", lines[2].text)
        assertEquals("我的泪水似乎流之不尽", lines[2].translation)
        assertEquals("将自己困在你的温柔乡之中", lines[3].translation)
        assertEquals("白噪声真是令人焦虑的声音", lines[4].translation)
        assertEquals("Fumbling by rogue river", lines[5].text)
        assertEquals("在罗格河畔游荡", lines[5].translation)
    }

    @Test
    fun sodaTranslationMergesIntoLyricLineTranslation() {
        val lrc = soda.parseSodaLyric("[17660,4240]<0,430,0>Oh <560,430,0>to", "[00:17.66]不用眼睛就能看见")
        val line = LyricsParser.parse(lrc).lines.single()
        assertEquals("Oh to", line.text)
        assertEquals("不用眼睛就能看见", line.translation)
    }

    @Test
    fun sodaWithoutTranslationKeepsOriginalOnly() {
        assertEquals(
            "[00:05.00]<00:05.100>难</00:05.400>\n",
            soda.parseSodaLyric("[5000,2000]<100,300>难", ""),
        )
    }

    @Test
    fun sodaTranslationSameAsOriginalIsNotRepeated() {
        assertEquals("[00:05.00]难道\n", soda.parseSodaLyric("[5000,2000]难道", "[00:05.00]难道"))
    }

    @Test
    fun sodaTranslationSkipsBlankAndUnparsableLines() {
        val lrc = soda.parseSodaLyric("[5000,2000]难道", "\n[坏]译文\n[00:05.00]\n[00:09.00]后来")
        assertEquals("[00:05.00]难道\n[00:05.00]后来\n", lrc)
    }

    @Test
    fun sodaTranslationPairsByLineWhenCountsDiffer() {
        // 译文比原文少一行（中间有纯音乐段），按时间就近贴，不能整段错位
        val raw = "[1000,1000]one\n[2000,1000]two\n[9000,1000]three"
        val translation = "[00:01.00]一\n[00:09.00]三"
        assertEquals("[00:01.00]one\n[00:01.00]一\n[00:02.00]two\n[00:09.00]three\n[00:09.00]三\n", soda.parseSodaLyric(raw, translation))
    }

    @Test
    fun qqPlainTranslationDropsInstrumentalPlaceholders() {
        // QQ 的 trans 是普通 LRC，间奏写成 `//`
        val raw = "[ti:Hello]\n[00:00.00]//\n[00:06.34]你好吗 是我\n[00:11.86]我犹豫着要不要给你来电"
        val merged = mergeLyricLayers(
            original = "[00:06.34]<00:06.34>Hello</00:09.00>\n[00:11.86]<00:11.86>I</00:12.02>",
            translation = dropPlaceholderTranslation(raw),
        )
        assertEquals(
            "[00:06.340]<00:06.34>Hello</00:09.00>\n[00:06.340]你好吗 是我\n" +
                "[00:11.860]<00:11.86>I</00:12.02>\n[00:11.860]我犹豫着要不要给你来电",
            merged,
        )
    }

    @Test
    fun miguTranslationDropsSongInfoHeader() {
        // 咪咕译文开头那几行歌曲信息挤在 00:00.00，和原文 00:00.03~08 错位，合并前丢掉
        val trc = "[00:00.00]歌曲名 NANIMONO\n[00:00.00]作曲：Yasutaka Nakata\n[00:16.07]透过楼梯旁的窗户\n[00:19.45]眺望人群"
        val original = "[00:00.03]歌曲名 NANIMONO\n[00:16.07]踊り 場の 窓か ら\n[00:19.45]人並み を 眺め て い た"
        val merged = mergeLyricLayers(original = original, translation = migu.dropMiguLyricMeta(trc))
        assertEquals(
            "[00:00.030]歌曲名 NANIMONO\n" +
                "[00:16.070]踊り 場の 窓か ら\n[00:16.070]透过楼梯旁的窗户\n" +
                "[00:19.450]人並み を 眺め て い た\n[00:19.450]眺望人群",
            merged,
        )
    }

    @Test
    fun appleTtmlConvertsSpansToWords() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml"><body><div>
            <p begin="00:00:06.29" end="00:00:10.25"><span begin="00:00:06.29" end="00:00:06.83">难</span><span begin="00:00:06.83" end="00:00:07.20">道</span></p>
            <p begin="00:00:12.00" end="00:00:14.00">普通行</p>
            </div></body></tt>
        """.trimIndent()
        assertEquals(
            "[00:06.290]<00:06.290>难</00:06.830><00:06.830>道</00:07.200>\n[00:12.000]普通行",
            convertTtmlToLrc(ttml),
        )
    }

    @Test
    fun appleTtmlDecodesEntitiesOnce() {
        val ttml = "<tt><body><div><p begin=\"00:00:01.00\"><span begin=\"00:00:01.00\">A &amp; B &amp;lt; C</span></p></div></body></tt>"
        assertEquals("[00:01.000]<00:01.000>A & B &lt; C", convertTtmlToLrc(ttml))
    }

    @Test
    fun appleTtmlReturnsRawWhenNoLines() {
        assertEquals("plain text", convertTtmlToLrc("plain text"))
        assertEquals("", convertTtmlToLrc(""))
    }

    @Test
    fun verbatimLrcParsesIntoWordTimings() {
        val parsed = LyricsParser.parse(convertYrcToLrc("[1000,2000](1000,300,0)难(1300,300,0)道"))
        assertTrue(parsed.synced)
        val words = parsed.lines.single().words
        assertEquals(2, words.size)
        assertEquals(1_000L, words[0].startMs)
        assertEquals(1_300L, words[0].endMs)
        assertEquals(1_300L, words[1].startMs)
        assertEquals(1_600L, words[1].endMs)
        assertEquals("难道", parsed.lines.single().text)
    }

    @Test
    fun explicitWordEndHoldsUntilNextWord() {
        val parsed = LyricsParser.parse("[00:01.000]<00:01.000>长</00:03.000><00:03.000>短</00:03.500>")
        val words = parsed.lines.single().words
        assertEquals(3_000L, words[0].endMs)
        assertEquals(3_500L, words[1].endMs)
    }

    @Test
    fun legacyWordTagsStillEndAtNextWord() {
        val parsed = LyricsParser.parse("[00:01.000]<00:01.000>难<00:01.300>道")
        val words = parsed.lines.single().words
        assertEquals(1_300L, words[0].endMs)
        assertEquals(1_300L, words[1].startMs)
    }

    @Test
    fun lastWordWithoutEndStopsAtNextLine() {
        val parsed = LyricsParser.parse("[00:01.000]<00:01.000>最后\n[00:02.500]下一句")
        assertEquals(2_500L, parsed.lines[0].words.single().endMs)
    }

    @Test
    fun sameTimestampLayersMergeIntoTranslation() {
        val parsed = LyricsParser.parse("[00:01.000]<00:01.000>Hello\n[00:01.000]你好\n[00:03.000]World")
        assertEquals(2, parsed.lines.size)
        assertEquals("Hello", parsed.lines[0].text)
        assertEquals("你好", parsed.lines[0].translation)
        assertEquals("", parsed.lines[1].translation)
    }
}
