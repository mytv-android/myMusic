package com.github.mytv.music.ui

/**
 * AI 分类成功提示的文案：带上歌曲来源平台，用户才知道这条提示说的是哪个平台收藏的歌。
 *
 * [source] 是 Song.source（平台 provider id），[platformName] 是已经解析好的用户可读平台名。
 * 来源为空，或者平台名没命中映射、原样回退成了 provider id（例如自定义音源）时，
 * 不加平台前缀，避免提示里冒出 "netease" 这种内部 id。
 */
internal fun aiClassifiedText(playlistName: String, source: String, platformName: String): String {
    val platform = platformName.takeIf { source.isNotBlank() && it.isNotBlank() && it != source }
    return if (platform == null) "AI 已归入「$playlistName」" else "AI 已归入「$platform · $playlistName」"
}
