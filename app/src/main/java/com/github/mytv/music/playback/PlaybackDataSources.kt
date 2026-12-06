package com.github.mytv.music.playback

import android.content.Context
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource

/**
 * 播放用的默认数据源。[DefaultDataSource.Factory] 的唯一区别是允许跨协议重定向：
 * 洛雪脚本给的地址经常是 http → https 的 302，[DefaultHttpDataSource] 默认不跟跨协议跳转，
 * 播放器会直接报 `ERROR_CODE_IO_BAD_HTTP_STATUS(2004) Response code: 302`。
 */
@UnstableApi
internal fun playbackDefaultDataSourceFactory(context: Context): DataSource.Factory =
    DefaultDataSource.Factory(
        context,
        DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true),
    )
