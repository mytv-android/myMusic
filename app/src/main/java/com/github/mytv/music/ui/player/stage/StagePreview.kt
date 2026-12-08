package com.github.mytv.music.ui.player.stage

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.mytv.music.data.LyricStagePrefs
import com.github.mytv.music.data.Song
import com.github.mytv.music.ui.player.blobColorCache
import com.github.mytv.music.ui.player.coverBlobColors
import kotlin.math.sin

/**
 * 动画面板里的缩略图：用模式自己的 [LyricVisualizer.Stage] 按“减少动态效果”画一张静帧（没有帧循环、不开律动），
 * 歌词是一句示例；宿主背景是 Latent 的画 Latent 的第 0 帧，经典流光换成封面主色的静态渐变。经典画成三行的小列表。
 * 整块不进读屏，也不接收点按。
 * 字号随卡片宽度走（手机上 13sp），电视上卡片窄一些，示例句也不会折行压到副行。
 * [big]：设置区顶上的大预览，字号上限放到 22sp、四周多留点边。
 */
@Composable
internal fun StagePreview(mode: LyricVisualizer, song: Song?, prefs: LyricStagePrefs, modifier: Modifier = Modifier, big: Boolean = false) {
    val scheme = MaterialTheme.colorScheme
    val colors = rememberStageColors(song?.cover.orEmpty())
    ResolveStageDevice()
    BoxWithConstraints(
        modifier
            .clearAndSetSemantics {}
            .background(scheme.surface),
    ) {
        val textSp = (maxWidth.value / CARD_DP_PER_TEXT_SP).coerceIn(MIN_PREVIEW_TEXT_SP, if (big) BIG_PREVIEW_TEXT_SP else PREVIEW_TEXT_SP)
        val previewSpectrum = big && prefs.spectrum
        val previewSpectrumHeight = 56.dp
        val density = LocalDensity.current
        val spectrumReserve = if (previewSpectrum) with(density) { (previewSpectrumHeight + 8.dp).toPx() } else 0f
        val previewAudio = remember(previewSpectrum) {
            if (!previewSpectrum) return@remember null
            StageAudio().apply {
                power = 0.58f
                live = true
                for (i in bands.indices) {
                    val tail = 1f - i.toFloat() / bands.size * 0.55f
                    bands[i] = (0.16f + 0.7f * (0.5f + 0.5f * sin(i * 0.53f)) * tail).coerceIn(0f, 1f)
                }
            }
        }
        if (mode.id == ClassicVisualizer.id) {
            PreviewBackdrop(colors)
            ClassicPreview(textSp / PREVIEW_TEXT_SP)
            return@BoxWithConstraints
        }
        val insets = remember { StageInsets() }
        val raw = prefs.settingsFor(mode.id)
        val font = com.github.mytv.music.ui.player.LocalLyricFont.current
        val ctx = remember(mode, song, colors, raw, prefs.subline, textSp, font, spectrumReserve) {
            // 能拖动的列表类模式（Rush）在缩略图里看得到上下句，多给一句“上一句”；其它模式的缩略图照旧只有两句
            val lines = if (mode.interactive) SAMPLE_LIST_LINES else SAMPLE_LINES
            val current = if (mode.interactive) 1 else 0
            val clock = StageClock().apply { publish(lines[current].startMs + lines[current].durationMs * 6 / 10, 0L, 0f) }
            LyricStageContext(
                lines = lines,
                song = song ?: SAMPLE_SONG,
                seed = stableHash(mode.id),
                clock = clock,
                lineIndex = mutableIntStateOf(current),
                paused = mutableStateOf(false),
                colors = colors,
                display = StageDisplay(textSp, reduceMotion = true, tv = false, wide = true, insets = insets, reserveBottom = spectrumReserve),
                settings = SettingValues(mode.settings, raw),
                audio = null,
                subline = prefs.subline,
                font = font,
            )
        }
        Box(
            Modifier
                .fillMaxSize()
                // 安全区留一圈边，模式按它排字
                .layout { measurable, constraints ->
                    val pad = (if (big) 14.dp else 6.dp).toPx()
                    insets.set(pad, pad, pad, pad)
                    val placeable = measurable.measure(constraints)
                    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                },
        ) {
            when {
                // Folia 的七个模组：宿主背景按设置选，缩略图画它的静帧
                mode.paintsLatent -> FoliaBackdropStill(
                    prefs.backdrop,
                    song?.cover.orEmpty(),
                    song?.key.orEmpty(),
                    prefs.nomand,
                    Modifier.fillMaxSize(),
                )
                mode.hostBackground -> PreviewBackdrop(colors)
                else -> mode.Background(ctx, Modifier.fillMaxSize())
            }
            mode.Stage(ctx, Modifier.fillMaxSize())
            if (mode.hostSubtitles) HostSubtitle(ctx, mode)
            if (previewAudio != null) SpectrumLayer(previewAudio, ctx.clock, insets, colors, prefs.spectrumStyle, previewSpectrumHeight)
        }
    }
}

/**
 * 舞台配色：当前配色（播放页里是 PlayerTheme）加封面 [cover] 的量化色，量化色取到之前用配色补。
 * 舞台、缩略图和面板（颜色项的初值、取色面板的“从封面取”）共用。
 */
@Composable
internal fun rememberStageColors(cover: String): StageColors {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val coverColors by produceState(blobColorCache.get(cover), cover) { value = coverBlobColors(context, cover) }
    return remember(scheme.onSurface, scheme.primary, scheme.secondary, scheme.tertiary, scheme.primaryContainer, scheme.surface, coverColors) {
        stageColors(scheme, coverColors)
    }
}

/** 宿主流光背景的静态替身：封面两个主色从左上、右下晕开。 */
@Composable
private fun PreviewBackdrop(colors: StageColors) {
    Box(
        Modifier
            .fillMaxSize()
            .drawBehind {
                drawRect(
                    Brush.radialGradient(
                        listOf(colors.cover[0].copy(alpha = 0.55f), Color.Transparent),
                        center = Offset(size.width * 0.15f, size.height * 0.1f),
                        radius = size.maxDimension * 0.75f,
                    ),
                )
                drawRect(
                    Brush.radialGradient(
                        listOf(colors.cover[1].copy(alpha = 0.45f), Color.Transparent),
                        center = Offset(size.width * 0.9f, size.height * 0.95f),
                        radius = size.maxDimension * 0.7f,
                    ),
                )
                drawRect(Color.Black.copy(alpha = 0.25f))
            },
    )
}

/** 经典：上一句、当前句（放大、亮）、下一句。 */
@Composable
private fun ClassicPreview(scale: Float) {
    val on = MaterialTheme.colorScheme.onSurface
    val family = com.github.mytv.music.ui.player.LocalLyricFont.current?.family
    Column(
        Modifier.fillMaxSize().padding(horizontal = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
    ) {
        Text(SAMPLE_PREVIOUS, color = on.copy(alpha = 0.45f), fontFamily = family, fontSize = 10.sp * scale, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            SAMPLE_LINES[0].text,
            color = on,
            fontFamily = family,
            fontSize = 14.sp * scale,
            lineHeight = 18.sp * scale,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            textAlign = TextAlign.Start,
        )
        Text(SAMPLE_LINES[1].text, color = on.copy(alpha = 0.45f), fontFamily = family, fontSize = 10.sp * scale, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private const val PREVIEW_TEXT_SP = 13f
private const val BIG_PREVIEW_TEXT_SP = 22f
private const val MIN_PREVIEW_TEXT_SP = 9f
/** 手机面板的卡片约 176dp 宽，配 13sp。 */
private const val CARD_DP_PER_TEXT_SP = 13.5f
private const val SAMPLE_PREVIOUS = "晚风把街灯一盏盏点亮"

private val SAMPLE_LINES = listOf(
    StageLine(0, 10_000L, 14_000L, "风吹过的地方都有光", emptyList(), "Where the wind goes, there is light", ""),
    StageLine(1, 14_500L, 18_500L, "我们沿着河走回家", emptyList(), "We walk home along the river", ""),
)

/** [SAMPLE_LINES] 前面加上 [SAMPLE_PREVIOUS]，序号顺延。 */
private val SAMPLE_LIST_LINES = listOf(
    StageLine(0, 5_500L, 9_500L, SAMPLE_PREVIOUS, emptyList(), "Street lamps light up one by one", ""),
) + SAMPLE_LINES.map { StageLine(it.index + 1, it.startMs, it.endMs, it.text, it.words, it.translation, it.romanization) }

private val SAMPLE_SONG = Song(id = "preview", name = "示例")
