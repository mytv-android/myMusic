package com.github.mytv.music.playback

/**
 * 播放缓存总开关（设置 › 存储 › 播放缓存上限里的「关闭」）。
 * 关掉后播放器与智能过渡分析都不再走 CacheDataSource，歌曲字节只在线流过、不落盘。
 * 由 MyMusicApp 跟着设置更新，取流线程每次打开数据源时读一次。
 */
object PlaybackCachePolicy {
    @Volatile
    var enabled: Boolean = true
        private set

    fun update(enabled: Boolean) {
        this.enabled = enabled
    }
}
