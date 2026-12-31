package com.github.mytv.music.overlay

import com.github.mytv.music.data.PlaybackIslandMode
import com.github.mytv.music.widget.PlaybackSnapshot

/** 原生岛没有“已经显示”的回调；只有明确探测到支持时才让悬浮岛让路。 */
internal fun floatingIslandRequested(
    mode: PlaybackIslandMode,
    nativeSupported: Boolean,
    television: Boolean,
): Boolean = !television && when (mode) {
    PlaybackIslandMode.Off -> false
    PlaybackIslandMode.Auto -> !nativeSupported
    PlaybackIslandMode.AlwaysFloating -> true
}

internal fun floatingIslandAllowed(
    mode: PlaybackIslandMode,
    nativeSupported: Boolean,
    television: Boolean,
    hasPermission: Boolean,
): Boolean = floatingIslandRequested(mode, nativeSupported, television) && hasPermission

internal data class PlaybackIslandContent(
    val songKey: String,
    val title: String,
    val artist: String,
    val cover: String,
    val playing: Boolean,
    val hasPrevious: Boolean,
    val hasNext: Boolean,
)

internal fun playbackIslandContent(snapshot: PlaybackSnapshot): PlaybackIslandContent = PlaybackIslandContent(
    songKey = snapshot.song.key,
    title = snapshot.song.title,
    artist = snapshot.song.artist.ifBlank { "未知歌手" },
    cover = snapshot.song.cover,
    playing = snapshot.playing,
    hasPrevious = snapshot.hasPrevious,
    hasNext = snapshot.hasNext,
)

/** Media3 风格的 0..1000 进度；直播和未知时长不伪造进度。 */
internal fun playbackIslandProgress(snapshot: PlaybackSnapshot, now: Long): Int? {
    if (snapshot.durationMs <= 0L) return null
    return (snapshot.positionAt(now) * 1000L / snapshot.durationMs).toInt().coerceIn(0, 1000)
}

internal fun playbackIslandWidth(screenWidth: Int, density: Float): Int {
    val margin = (16f * density).toInt()
    val maxWidth = (400f * density).toInt()
    return (screenWidth - margin * 2).coerceAtLeast(0).coerceAtMost(maxWidth)
}

/** 悬浮岛贴在状态栏下方 6dp；[statusBarHeight] 必须是整块屏幕的状态栏高度，不能是悬浮窗自己读到的 insets。 */
internal fun playbackIslandTop(statusBarHeight: Int, density: Float): Int =
    statusBarHeight + (6f * density).toInt()
