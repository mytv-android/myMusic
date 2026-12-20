package com.github.mytv.music.ui.theme

import android.app.WallpaperManager
import android.content.Context
import android.os.Build
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import com.materialkolor.dynamiccolor.ColorSpec
import com.materialkolor.material3.dynamicColorScheme
import com.materialkolor.material3.ktx.animateColorScheme
import com.materialkolor.material3.rememberDynamicColorScheme
import com.github.mytv.music.R
import com.github.mytv.music.data.INTERFACE_SCALE_DEFAULT
import com.github.mytv.music.data.INTERFACE_SCALE_RANGE
import com.github.mytv.music.ui.components.ProvideAppHaptics

val LocalAppearance = staticCompositionLocalOf { Appearance() }

/** 当前生效的种子色，播放页用它生成自己的深色 Vibrant 配色。 */
val LocalSeedColor = staticCompositionLocalOf { BrandSeed }

/**
 * Roboto Flex：保留字重、字宽、斜度三个轴，只含拉丁字符的可变字体（约 214KB），中文由系统字体回退显示。
 * 界面只调字重，字宽、斜度留在默认值（100、0），和只有字重轴时渲染一样；歌词分享卡片才用到另两个轴。
 * Android 8.0 以下不支持可变字体的轴，只声明常规字重，让 Compose 合成粗体，否则所有字重都会显示成常规。
 */
private val RobotoFlex: FontFamily = if (Build.VERSION.SDK_INT >= 26) {
    FontFamily(
        listOf(300, 400, 500, 600, 700, 800, 900).map { weight ->
            Font(
                R.font.roboto_flex,
                FontWeight(weight),
                variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
            )
        },
    )
} else {
    FontFamily(Font(R.font.roboto_flex, FontWeight.Normal))
}

/** M3 基线字号；强调只改字重，不改字号。标签类文字用等宽数字，时间和计数不跳动。 */
val AppTypography = typographyWith(RobotoFlex)

private fun typographyWith(family: FontFamily): Typography {
    val base = Typography()
    return base.copy(
    displayLarge = base.displayLarge.copy(fontFamily = family),
    displayLargeEmphasized = base.displayLargeEmphasized.copy(fontFamily = family),
    displayMedium = base.displayMedium.copy(fontFamily = family),
    displayMediumEmphasized = base.displayMediumEmphasized.copy(fontFamily = family),
    displaySmall = base.displaySmall.copy(fontFamily = family, fontWeight = FontWeight.Bold),
    displaySmallEmphasized = base.displaySmallEmphasized.copy(fontFamily = family),
    headlineLarge = base.headlineLarge.copy(fontFamily = family, fontWeight = FontWeight.Bold),
    headlineLargeEmphasized = base.headlineLargeEmphasized.copy(fontFamily = family),
    headlineMedium = base.headlineMedium.copy(fontFamily = family, fontWeight = FontWeight.Bold),
    headlineMediumEmphasized = base.headlineMediumEmphasized.copy(fontFamily = family),
    headlineSmall = base.headlineSmall.copy(fontFamily = family, fontWeight = FontWeight.Bold),
    headlineSmallEmphasized = base.headlineSmallEmphasized.copy(fontFamily = family),
    titleLarge = base.titleLarge.copy(fontFamily = family, fontWeight = FontWeight.SemiBold),
    titleLargeEmphasized = base.titleLargeEmphasized.copy(fontFamily = family),
    titleMedium = base.titleMedium.copy(fontFamily = family),
    titleMediumEmphasized = base.titleMediumEmphasized.copy(fontFamily = family),
    titleSmall = base.titleSmall.copy(fontFamily = family),
    titleSmallEmphasized = base.titleSmallEmphasized.copy(fontFamily = family),
    bodyLarge = base.bodyLarge.copy(fontFamily = family),
    bodyLargeEmphasized = base.bodyLargeEmphasized.copy(fontFamily = family),
    bodyMedium = base.bodyMedium.copy(fontFamily = family),
    bodyMediumEmphasized = base.bodyMediumEmphasized.copy(fontFamily = family),
    bodySmall = base.bodySmall.copy(fontFamily = family),
    bodySmallEmphasized = base.bodySmallEmphasized.copy(fontFamily = family),
    labelLarge = base.labelLarge.copy(fontFamily = family, fontFeatureSettings = "tnum"),
    labelLargeEmphasized = base.labelLargeEmphasized.copy(fontFamily = family),
    labelMedium = base.labelMedium.copy(fontFamily = family, fontFeatureSettings = "tnum"),
    labelMediumEmphasized = base.labelMediumEmphasized.copy(fontFamily = family),
    labelSmall = base.labelSmall.copy(fontFamily = family, fontFeatureSettings = "tnum"),
    labelSmallEmphasized = base.labelSmallEmphasized.copy(fontFamily = family),
    )
}

private const val COLOR_TRANSITION_MS = 450

/** 页面比例只乘一次 density；sp 会随 density 缩放，文字大小再独立乘到 fontScale。 */
internal fun appDensity(source: Density, interfaceScale: Int, fontScale: FontScale): Density {
    val scale = interfaceScale.coerceIn(INTERFACE_SCALE_RANGE).toFloat() / INTERFACE_SCALE_DEFAULT
    if (scale == 1f && fontScale == FontScale.Standard) return source
    return Density(source.density * scale, source.fontScale * fontScale.scale)
}

/**
 * 低内存设备一律按“减少动画”走：逐帧歌词、波浪进度条、模糊、律动分析这类最耗 GPU / CPU 的效果全都关掉。
 * 设置里的开关仍显示用户自己存的选择；低内存设备上关掉开关也还是减少动画（外观快照里的 [Appearance.reduceMotion] 已被置为 true）。
 * 从 [LocalAppearance] 读到的就是这份生效值，各页面不用再各自判断低内存。
 */
internal fun Appearance.effectiveFor(lowRam: Boolean): Appearance =
    if (lowRam && !reduceMotion) copy(reduceMotion = true) else this

@Composable
fun MyMusicTheme(appearance: Appearance, coverSeed: Color?, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val lowRam = remember(context) { context.isLowRamDevice() }
    val effective = remember(appearance, lowRam) { appearance.effectiveFor(lowRam) }
    val scaledDensity = remember(density, effective.interfaceScale, effective.fontScale) {
        appDensity(density, effective.interfaceScale, effective.fontScale)
    }
    val physicalTv = remember(context) { context.isTelevision() }
    val tv = physicalTv || effective.layout == LayoutMode.Tv
    val dark = effective.effectiveDark(isSystemInDarkTheme(), physicalTv)
    val wallpaperSeed = remember(context) { context.wallpaperSeed() }
    val seed = remember(effective, coverSeed, wallpaperSeed) { effective.effectiveSeed(coverSeed, wallpaperSeed) }
    val scheme = remember(seed, dark, effective) { appColorScheme(seed, dark, effective) }
    CompositionLocalProvider(
        LocalAppearance provides effective,
        LocalDensity provides scaledDensity,
        LocalSeedColor provides seed,
        LocalBlurPolicy provides rememberBlurPolicy(effective.blur, tv),
    ) {
        ProvideAppHaptics(effective.hapticStrength) {
            MaterialExpressiveTheme(
                colorScheme = animated(scheme, effective.reduceMotion),
                motionScheme = if (effective.reduceMotion) MotionScheme.standard() else MotionScheme.expressive(),
                typography = AppTypography,
            ) { OnSurfaceContent(content) }
        }
    }
}

/** 当前外观实际生效的深浅：电视固定深色。主题和启动窗口底色共用这一份判断。 */
internal fun Appearance.effectiveDark(systemDark: Boolean, physicalTv: Boolean): Boolean =
    physicalTv || layout == LayoutMode.Tv || isDark(systemDark)

/** 当前外观实际生效的种子色；封面取色还没取到时用上次的，再退到品牌色。 */
internal fun Appearance.effectiveSeed(coverSeed: Color?, wallpaperSeed: Color?): Color = when (colorSource) {
    ColorSource.Cover -> coverSeed ?: lastSeed.takeIf { it != 0 }?.let(::Color) ?: BrandSeed
    ColorSource.Wallpaper -> wallpaperSeed ?: BrandSeed
    ColorSource.Brand -> BrandSeed
    ColorSource.Custom -> Color(customSeed)
}

/** App 主题配色。启动窗口底色也用这同一份算法，界面首帧的 surface 和它一致。 */
internal fun appColorScheme(seed: Color, dark: Boolean, appearance: Appearance): ColorScheme =
    dynamicColorScheme(
        seedColor = seed,
        isDark = dark,
        isAmoled = appearance.amoled,
        style = appearance.browseStyle.palette,
        contrastLevel = appearance.contrast.toDouble(),
        specVersion = ColorSpec.SpecVersion.SPEC_2025,
    )

/**
 * 播放页固定深色，用同一个种子色生成彩度更高的 Vibrant 配色。
 * [seed] 默认是当前种子色；歌词分享页传打开那一刻的种子色，切歌后配色不跟着变。
 */
@Composable
fun PlayerTheme(seed: Color = LocalSeedColor.current, content: @Composable () -> Unit) {
    val appearance = LocalAppearance.current
    val scheme = rememberDynamicColorScheme(
        seedColor = seed,
        isDark = true,
        isAmoled = false,
        style = appearance.playerStyle.palette,
        contrastLevel = appearance.contrast.toDouble(),
        specVersion = ColorSpec.SpecVersion.SPEC_2025,
    )
    MaterialExpressiveTheme(
        colorScheme = animated(scheme, appearance.reduceMotion),
        motionScheme = if (appearance.reduceMotion) MotionScheme.standard() else MotionScheme.expressive(),
        typography = AppTypography,
    ) { OnSurfaceContent(content) }
}

/** 没有 Surface 包着的文字和图标默认用 onSurface，而不是 Compose 的默认黑色（深色主题下会看不见）。 */
@Composable
private fun OnSurfaceContent(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface, content = content)
}

@Composable
private fun animated(scheme: ColorScheme, reduceMotion: Boolean): ColorScheme =
    if (reduceMotion) scheme else animateColorScheme(scheme, animationSpec = { tween(COLOR_TRANSITION_MS) })

/** 壁纸取色：Android 12+ 读系统强调色，8.1+ 读壁纸主色。 */
internal fun Context.wallpaperSeed(): Color? = runCatching {
    when {
        Build.VERSION.SDK_INT >= 31 -> Color(getColor(android.R.color.system_accent1_500))
        Build.VERSION.SDK_INT >= 27 -> WallpaperManager.getInstance(this)
            .getWallpaperColors(WallpaperManager.FLAG_SYSTEM)
            ?.primaryColor
            ?.toArgb()
            ?.let(::Color)
        else -> null
    }
}.getOrNull()
