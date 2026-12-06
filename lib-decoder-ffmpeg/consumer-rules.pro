# DefaultRenderersFactory 用 Class.forName("...FfmpegAudioRenderer") 反射加载，
# 只在字符串里出现，R8 看不到引用，必须显式保留。
-keep class androidx.media3.decoder.ffmpeg.FfmpegAudioRenderer { *; }
-keep class androidx.media3.decoder.ffmpeg.FfmpegLibrary { *; }

# 原生方法名不能被混淆：JNI 是按方法名 RegisterNatives / GetMethodID 查找的。
-keep,includedescriptorclasses class androidx.media3.decoder.ffmpeg.** {
    native <methods>;
}

# growOutputBuffer 由 native 层按名字调用。
-keep,includedescriptorclasses class androidx.media3.decoder.ffmpeg.FfmpegAudioDecoder {
    private java.nio.ByteBuffer growOutputBuffer(androidx.media3.decoder.SimpleDecoderOutputBuffer, int);
}
