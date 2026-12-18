package com.github.mytv.music.separation;

/**
 * 本机分离人声用的 ONNX Runtime 桥。运行时本体不打进安装包：用户下载后传它的绝对路径给 {@link #load}。
 * 一个进程只加载一次；会话句柄用完调 {@link #release}。推理是阻塞调用，放后台线程里跑；
 * 要中途停下就从别的线程调 {@link #terminate}。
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

    /** 建推理会话（模型要有一个输入，取第一个输出，名字从模型里读）；失败返回 0，原因写进 error[0]。 */
    public static long createSession(String modelPath, int threads, String[] error) {
        return nativeCreateSession(modelPath, threads, error);
    }

    /**
     * 跑一次推理：input 按 inputShape（行主序）排好；输出的形状必须正好是 outputShape，
     * 结果写进 output 开头。成功返回 null，失败（含被 {@link #terminate} 打断）返回原因。
     */
    public static String run(long session, float[] input, long[] inputShape, float[] output, long[] outputShape) {
        return nativeRun(session, input, inputShape, output, outputShape);
    }

    /** 让这个会话正在跑的推理尽快返回（返回错误）；下一次 {@link #run} 开始时自动清掉。 */
    public static void terminate(long session) {
        nativeTerminate(session);
    }

    public static void release(long session) {
        nativeRelease(session);
    }

    private static native String nativeLoad(String runtimePath);

    private static native long nativeCreateSession(String modelPath, int threads, String[] error);

    private static native String nativeRun(long session, float[] input, long[] inputShape, float[] output, long[] outputShape);

    private static native void nativeTerminate(long session);

    private static native void nativeRelease(long session);
}
