package com.github.mytv.music.separation;

/**
 * 本机分离人声用的 ONNX Runtime 桥。运行时本体不打进安装包：用户下载后传它的绝对路径给 {@link #load}。
 * 一个进程只加载一次；会话句柄用完调 {@link #release}。推理是阻塞调用，放后台线程里跑。
 */
public final class OrtBridge {
    private static boolean glueLoaded;

    private OrtBridge() {
    }

    /** 加载下载好的 libonnxruntime.so；成功返回 null，失败返回原因。 */
    public static synchronized String load(String runtimePath) {
        try {
            if (!glueLoaded) {
                System.loadLibrary("ortbridge");
                glueLoaded = true;
            }
        } catch (Throwable error) {
            return String.valueOf(error.getMessage());
        }
        return nativeLoad(runtimePath);
    }

    /** 建推理会话；失败返回 0，原因写进 error[0]。 */
    public static long createSession(String modelPath, int threads, String[] error) {
        return nativeCreateSession(modelPath, threads, error);
    }

    /** input / output 都是 {2, splits, 512, 1024} 的 float；成功返回 null。 */
    public static String run(long session, float[] input, int splits, float[] output) {
        return nativeRun(session, input, splits, output);
    }

    public static void release(long session) {
        nativeRelease(session);
    }

    private static native String nativeLoad(String runtimePath);

    private static native long nativeCreateSession(String modelPath, int threads, String[] error);

    private static native String nativeRun(long session, float[] input, int splits, float[] output);

    private static native void nativeRelease(long session);
}
