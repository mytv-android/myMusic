# 原生方法名不能被混淆：JNI 是按 Java_包名_类名_方法名 查找的。
-keep class com.github.mytv.music.separation.OrtBridge {
    native <methods>;
}
