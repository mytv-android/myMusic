package com.mytv.mymusic.ui.player.stage

import androidx.compose.ui.geometry.Rect
import kotlin.math.max
import kotlin.math.min

/** 宽屏封面一栏的样子，见 [LyricVisualizer.coverColumn]。 */
enum class CoverColumnStyle {
    /** 经典：用户选的形状封面，歌名歌手居中在封面下面；栏宽占文字区 40%（矮文字区 36%），电视放左半屏正中。 */
    Centered,

    /** Rush 7.5.3 横屏：栏从文字区左边起、宽占舞台 30%，封面占栏宽 80%、圆角方形，歌名歌手和封面左边对齐。 */
    Rush,

    /** AMLL（照 Apple Music 横屏）：栏位和经典一样，圆角方形封面，歌名歌手和封面左边对齐。 */
    Apple;

    /** 封面用圆角方形，不用形状封面、不转。 */
    val squared: Boolean get() = this != Centered

    /** 歌名歌手居中在封面下面；false 时和封面左边对齐。 */
    val centerMeta: Boolean get() = this == Centered
}

/**
 * [coverColumn] 的结果（px，舞台坐标）：封面、歌名歌手那一块的左上角和宽度，以及扣掉这一栏后的文字区 [text]。
 * 歌名歌手宽 [metaWidth]：居中时是整栏宽（文字在里面居中），左对齐时和封面一样宽。
 */
internal class CoverColumnFrame(val cover: Rect, val metaX: Float, val metaY: Float, val metaWidth: Float, val text: Rect)

/**
 * 封面一栏的摆放，纯函数，宿主在测量阶段算。[safe] 是宿主原来的文字区，[area] 是可用区（电视整屏，见 [StageInsets.areaStart]），
 * [stageWidth] 舞台宽，[metaHeight] 是歌名歌手那一块的高，[dp] 每 dp 的像素数；[short] 是桌面姿态上半屏这种矮文字区。
 * - 电视（经典、AMLL）：封面最大 288dp，圆心在可用区 25% 处（和黑胶同一条线），文字区从可用区中线右边 24dp 起。
 * - 其余（经典、AMLL）：栏宽占文字区 40%（矮的 36%），封面最大 340dp、不过文字区高的 60%，栏两边各留 24dp（矮的 12dp、不限高）。
 * - Rush：栏从文字区左边起、宽占舞台 30%，封面占栏宽 80%。
 * 封面加歌名一整块在文字区里竖向居中，放不下时缩封面；文字区从栏右边 24dp 起（矮的 16dp）。
 */
internal fun coverColumn(
    style: CoverColumnStyle,
    safe: Rect,
    area: Rect,
    stageWidth: Float,
    metaHeight: Float,
    dp: Float,
    tv: Boolean,
    short: Boolean = false,
): CoverColumnFrame {
    val gap = (if (short) COVER_META_GAP_SHORT else COVER_META_GAP) * dp
    val colLeft: Float
    val colRight: Float
    val textLeft: Float
    val maxCover: Float
    when {
        style == CoverColumnStyle.Rush -> {
            colLeft = safe.left
            colRight = safe.left + stageWidth * RUSH_COLUMN
            maxCover = (colRight - colLeft) * RUSH_COVER
            textLeft = colRight + TEXT_GAP * dp
        }
        tv -> {
            colLeft = area.left
            colRight = area.center.x
            maxCover = min(TV_COVER * dp, colRight - colLeft - 2 * TV_EDGE * dp)
            textLeft = area.center.x + TEXT_GAP * dp
        }
        else -> {
            colLeft = safe.left
            colRight = safe.left + safe.width * (if (short) SHORT_COLUMN else WIDE_COLUMN)
            val cap = if (short) Float.MAX_VALUE else safe.height * WIDE_COVER_HEIGHT
            maxCover = minOf(WIDE_COVER * dp, colRight - colLeft - (if (short) 24f else 48f) * dp, cap)
            textLeft = colRight + (if (short) TEXT_GAP_SHORT else TEXT_GAP) * dp
        }
    }
    val size = min(maxCover, safe.height - gap - metaHeight).coerceAtLeast(0f)
    val top = safe.top + max(0f, (safe.height - size - gap - metaHeight) / 2f)
    val cx = (colLeft + colRight) / 2f
    val cover = Rect(cx - size / 2f, top, cx + size / 2f, top + size)
    val metaX = if (style.centerMeta) colLeft else cover.left
    val metaWidth = if (style.centerMeta) colRight - colLeft else size
    val text = Rect(min(textLeft, safe.right), safe.top, safe.right, safe.bottom)
    return CoverColumnFrame(cover, metaX, cover.bottom + gap, metaWidth, text)
}

/** 先按这个宽量歌名歌手，再拿量到的高去算 [coverColumn]：两次的宽差一点也不重叠（左对齐时文字最多宽出封面几 dp）。 */
internal fun coverColumnMetaWidth(style: CoverColumnStyle, safe: Rect, area: Rect, stageWidth: Float, dp: Float, tv: Boolean, short: Boolean = false): Float =
    coverColumn(style, safe, area, stageWidth, metaHeight = 0f, dp = dp, tv = tv, short = short).metaWidth

private const val COVER_META_GAP = 16f
private const val COVER_META_GAP_SHORT = 10f
private const val TEXT_GAP = 24f
private const val TEXT_GAP_SHORT = 16f
private const val TV_COVER = 288f
private const val TV_EDGE = 48f
private const val WIDE_COVER = 340f
private const val WIDE_COLUMN = 0.4f
private const val WIDE_COVER_HEIGHT = 0.6f
private const val SHORT_COLUMN = 0.36f
private const val RUSH_COLUMN = 0.3f
private const val RUSH_COVER = 0.8f
