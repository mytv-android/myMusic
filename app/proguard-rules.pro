-keep class go.** { *; }
-keep class com.github.mytv.music.musicbridge.** { *; }
# SuperLyricApi 通过系统隐藏 ServiceManager 定位歌词服务；运行时由 SuperLyric 模块提供。
-dontwarn android.os.ServiceManager
-dontwarn go.**
