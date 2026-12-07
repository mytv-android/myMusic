// 本机分离人声的 JNI 桥：dlopen 下载好的 libonnxruntime.so，只用它导出的 OrtGetApiBase。
// 模型输入 x / 输出 y 都是 float，形状 {2, splits, 512, 1024}（两声道、若干段、512 帧、1024 个频点）。
#include <jni.h>
#include <dlfcn.h>
#include <stdint.h>
#include <string.h>
#include "onnxruntime_c_api.h"

typedef const OrtApiBase *(*GetApiBaseFn)(void);

static const OrtApi *g_api = NULL;
static OrtEnv *g_env = NULL;
static void *g_handle = NULL;

static jstring take_status(JNIEnv *env, OrtStatus *status) {
    const char *message = g_api->GetErrorMessage(status);
    jstring result = (*env)->NewStringUTF(env, message ? message : "onnxruntime error");
    g_api->ReleaseStatus(status);
    return result;
}

JNIEXPORT jstring JNICALL
Java_com_github_mytv_music_separation_OrtBridge_nativeLoad(JNIEnv *env, jclass clazz, jstring path) {
    if (g_api != NULL) return NULL;
    const char *file = (*env)->GetStringUTFChars(env, path, NULL);
    void *handle = dlopen(file, RTLD_NOW | RTLD_LOCAL);
    (*env)->ReleaseStringUTFChars(env, path, file);
    if (handle == NULL) {
        const char *error = dlerror();
        return (*env)->NewStringUTF(env, error ? error : "dlopen failed");
    }
    GetApiBaseFn get_base = (GetApiBaseFn) dlsym(handle, "OrtGetApiBase");
    if (get_base == NULL) {
        dlclose(handle);
        return (*env)->NewStringUTF(env, "OrtGetApiBase not found");
    }
    const OrtApi *api = get_base()->GetApi(ORT_API_VERSION);
    if (api == NULL) {
        dlclose(handle);
        return (*env)->NewStringUTF(env, "onnxruntime API version not supported");
    }
    OrtEnv *ort_env = NULL;
    OrtStatus *status = api->CreateEnv(ORT_LOGGING_LEVEL_WARNING, "mymusic", &ort_env);
    if (status != NULL) {
        g_api = api;
        jstring message = take_status(env, status);
        g_api = NULL;
        dlclose(handle);
        return message;
    }
    g_api = api;
    g_env = ort_env;
    g_handle = handle;
    return NULL;
}

JNIEXPORT jlong JNICALL
Java_com_github_mytv_music_separation_OrtBridge_nativeCreateSession(
        JNIEnv *env, jclass clazz, jstring model, jint threads, jobjectArray error) {
    if (g_api == NULL) return 0;
    OrtSessionOptions *options = NULL;
    OrtStatus *status = g_api->CreateSessionOptions(&options);
    if (status == NULL) status = g_api->SetIntraOpNumThreads(options, threads);
    if (status == NULL) status = g_api->SetSessionGraphOptimizationLevel(options, ORT_ENABLE_ALL);
    OrtSession *session = NULL;
    if (status == NULL) {
        const char *file = (*env)->GetStringUTFChars(env, model, NULL);
        status = g_api->CreateSession(g_env, file, options, &session);
        (*env)->ReleaseStringUTFChars(env, model, file);
    }
    if (options != NULL) g_api->ReleaseSessionOptions(options);
    if (status != NULL) {
        jstring message = take_status(env, status);
        if (error != NULL && (*env)->GetArrayLength(env, error) > 0) {
            (*env)->SetObjectArrayElement(env, error, 0, message);
        }
        return 0;
    }
    return (jlong) (intptr_t) session;
}

JNIEXPORT jstring JNICALL
Java_com_github_mytv_music_separation_OrtBridge_nativeRun(
        JNIEnv *env, jclass clazz, jlong handle, jfloatArray input, jint splits, jfloatArray output) {
    if (g_api == NULL || handle == 0) return (*env)->NewStringUTF(env, "session not ready");
    OrtSession *session = (OrtSession *) (intptr_t) handle;
    jsize length = (*env)->GetArrayLength(env, input);
    int64_t shape[4] = {2, splits, 512, 1024};
    if ((int64_t) length != shape[0] * shape[1] * shape[2] * shape[3]) {
        return (*env)->NewStringUTF(env, "input size mismatch");
    }
    jfloat *data = (*env)->GetFloatArrayElements(env, input, NULL);
    OrtMemoryInfo *memory = NULL;
    OrtValue *x = NULL;
    OrtValue *y = NULL;
    jstring result = NULL;
    OrtStatus *status = g_api->CreateCpuMemoryInfo(OrtArenaAllocator, OrtMemTypeDefault, &memory);
    if (status == NULL) {
        status = g_api->CreateTensorWithDataAsOrtValue(
                memory, data, (size_t) length * sizeof(float), shape, 4,
                ONNX_TENSOR_ELEMENT_DATA_TYPE_FLOAT, &x);
    }
    if (status == NULL) {
        const char *input_names[] = {"x"};
        const char *output_names[] = {"y"};
        status = g_api->Run(session, NULL, input_names, (const OrtValue *const *) &x, 1, output_names, 1, &y);
    }
    if (status == NULL) {
        float *values = NULL;
        status = g_api->GetTensorMutableData(y, (void **) &values);
        if (status == NULL) {
            jsize out_length = (*env)->GetArrayLength(env, output);
            (*env)->SetFloatArrayRegion(env, output, 0, out_length < length ? out_length : length, values);
        }
    }
    if (status != NULL) result = take_status(env, status);
    if (y != NULL) g_api->ReleaseValue(y);
    if (x != NULL) g_api->ReleaseValue(x);
    if (memory != NULL) g_api->ReleaseMemoryInfo(memory);
    (*env)->ReleaseFloatArrayElements(env, input, data, JNI_ABORT);
    return result;
}

JNIEXPORT void JNICALL
Java_com_github_mytv_music_separation_OrtBridge_nativeRelease(JNIEnv *env, jclass clazz, jlong handle) {
    if (g_api == NULL || handle == 0) return;
    g_api->ReleaseSession((OrtSession *) (intptr_t) handle);
}
