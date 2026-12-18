plugins {
    alias(libs.plugins.android.library)
}

// 本机分离人声的 JNI 桥：只有几十 KB。ONNX Runtime 本体和 UVR MDX-Net 模型都在用户点下载时才取，
// 运行时 dlopen 下载好的 libonnxruntime.so，按它的 C API（OrtGetApiBase）建会话、跑推理。
android {
    namespace = "com.github.mytv.music.separation"
    compileSdk = libs.versions.compileSdk.get().toInt()
    buildToolsVersion = libs.versions.buildTools.get()
    ndkVersion = "27.0.12077973"

    defaultConfig {
        minSdk = libs.versions.minSdk.get().toInt()
        ndk.abiFilters += listOf("armeabi-v7a", "arm64-v8a", "x86", "x86_64")
        consumerProguardFiles("consumer-rules.pro")
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/jni/CMakeLists.txt")
            version = "3.22.1"
        }
    }
}
