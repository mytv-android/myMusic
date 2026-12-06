package com.github.mytv.music.ui.player.share

import android.net.Uri
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import com.github.mytv.music.data.ShareCardPalette
import com.github.mytv.music.data.Song

/** 一次分享里现在是哪一页：选句层，还是分享页。 */
internal enum class SharePage { Pick, Share }

/**
 * 一次分享：长按那一刻拍的快照，之后切歌、歌词重新解析、换动画都不影响这次分享（稿子「不影响播放」）。
 *
 * @param link 平台上这首歌的链接（[shareLink]），没有为空串。
 * @param lines 选句列表（[pickLines]，副行已按「歌词下面那一行」换好）。
 * @param seed 打开那一刻的种子色：选句层和分享页按它建 PlayerTheme，切歌后配色（含卡片的「播放页」配色）不跟着漂。
 * @param initial 先选上的那句（[initialPick]）。
 */
@Stable
internal class ShareSession(
    val song: Song,
    val link: String,
    val lines: List<PickLine>,
    val synced: Boolean,
    val seed: Color,
    val initial: Int,
) {
    var page by mutableStateOf(SharePage.Pick)

    /** 选中的句子（[PickLine.order]）。 */
    var selected by mutableStateOf(setOf(initial))

    /** 乱排卡的种子，「重新打乱」+1；只这一次分享。 */
    var messySeed by mutableLongStateOf(0L)

    /** 自选背景图（叠卡、封面卡），只这一次分享用，不保存。 */
    var picture by mutableStateOf<Uri?>(null)

    /** 换到粗糙卡时自动切成自定义配色前的配色（离开粗糙卡时换回）；用户在粗糙卡上手动点了配色就清掉。 */
    var paletteBeforeBrat by mutableStateOf<ShareCardPalette?>(null)

    /**
     * 卡片右下角二维码指向哪里。进页面时由 [defaultQrTarget] 给默认值；
     * 用户手动选过以后（[qrTargetPinned]）不再覆盖。
     */
    var qrTarget by mutableStateOf(ShareQrTarget.Off)

    /** 用户手动点过二维码目标：之后有没有原曲链接的变化也不改他的选择。 */
    var qrTargetPinned by mutableStateOf(false)

    /**
     * 卡片二维码左上角在卡片里的位置（卡片像素）；空表示右下角默认位。
     * 只属于这一次分享：拖动后保存，换样式或比例时回到默认位；预览和导出读的是同一个值。
     */
    var qrOffset by mutableStateOf<androidx.compose.ui.geometry.Offset?>(null)


    /** 有没有副行（翻译 / 罗马音）：没有就不显示「译文」开关。 */
    val hasSubline: Boolean = lines.any { it.sub.isNotBlank() }
}
