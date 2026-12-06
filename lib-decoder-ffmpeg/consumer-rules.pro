# DefaultRenderersFactory 用 Class.forName("...FfmpegAudioRenderer") 反射加载，
# 只在字符串里出现，R8 看不到引用，必须显式保留。
-keep class androidx.media3.decoder.ffmpeg.FfmpegAudioRenderer { *; }
-keep class androidx.media3.decoder.ffmpeg.FfmpegLibrary { *; }

# 原生方法名不能被混淆：JNI 是按 Java_包名_类名_方法名 查找的。
-keepclasseswithmembernames class * {
    native <methods>;
}
