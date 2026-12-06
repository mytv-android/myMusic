package com.github.mytv.music.ui.player.stage

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.github.mytv.music.data.NomandBackdropPrefs
import com.github.mytv.music.data.NomandEffect
import com.github.mytv.music.ui.components.ConnectedToggleGroup
import com.github.mytv.music.ui.components.LocalAppWindow
import com.github.mytv.music.ui.components.tvFocusRing
import java.util.Locale
import kotlin.math.roundToInt

/** 设置里的效果名字。 */
internal val NomandEffect.backdropLabel: String
    get() = when (this) {
        NomandEffect.Dithering -> "像素画"
        NomandEffect.FlutedGlass -> "毛玻璃"
        NomandEffect.PaperTexture -> "纸纹"
        NomandEffect.HalftoneDots -> "网点"
        NomandEffect.LensDistortion -> "畸变"
    }

/**
 * 漫游背景的调参：效果、像素画的点阵大小、格大小和色阶数。
 * 设置 › 播放页 › 动画背景 和全屏歌词页的 ✦ 面板共用（面板里进草稿，设置页里立即生效）。
 */
@Composable
internal fun NomandBackdropSettings(
    prefs: NomandBackdropPrefs,
    onChange: (NomandBackdropPrefs) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ConnectedToggleGroup(
            options = NomandEffect.entries,
            selected = prefs.effect,
            onSelect = { effect -> onChange(prefs.copy(effect = effect)) },
            label = { it.backdropLabel },
            modifier = Modifier.fillMaxWidth(),
        )
        if (prefs.effect == NomandEffect.Dithering) {
            ConnectedToggleGroup(
                options = listOf(2, 4, 8),
                selected = prefs.ditherType,
                onSelect = { type -> onChange(prefs.copy(ditherType = type)) },
                label = { "$it×$it" },
                modifier = Modifier.fillMaxWidth(),
            )
            NomandSlider(
                title = "格大小",
                value = prefs.cellSize,
                range = 0.5f..20f,
                format = { String.format(Locale.ROOT, "%.1f dp", it) },
            ) { onChange(prefs.copy(cellSize = it)) }
            NomandSlider(
                title = "色阶",
                value = prefs.colorSteps.toFloat(),
                range = 1f..7f,
                format = { "${it.roundToInt()} 级" },
            ) { onChange(prefs.copy(colorSteps = it.roundToInt())) }
        }
    }
}

/** 一行带值的滑块：手机上是普通滑块，电视上左右键调、上下键换行。 */
@Composable
private fun NomandSlider(
    title: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    format: (Float) -> String,
    onChange: (Float) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val tv = LocalAppWindow.current.isTv
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(scheme.surfaceContainer)
            .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, color = scheme.onSurface)
        Text(
            format(value),
            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.labelLarge,
            color = scheme.primary,
            fontWeight = FontWeight.Medium,
        )
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = range,
            modifier = Modifier
                .fillMaxWidth()
                .then(if (tv) Modifier.tvSliderKeys(value, 0.05f, range) { onChange(it) } else Modifier)
                .tvFocusRing(RoundedCornerShape(12.dp)),
        )
    }
}
