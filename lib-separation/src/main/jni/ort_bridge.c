// 本机分离人声的 JNI 桥：dlopen 下载好的 libonnxruntime.so，只用它导出的 OrtGetApiBase。
// 模型只有一个 float 输入、取第一个 float 输出；输入输出名建会话时从模型里读，形状由调用方逐次给出并核对。
#include <jni.h>
#include <dlfcn.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include "onnxruntime_c_api.h"

typedef const OrtApiBase *(*GetApiBaseFn)(void);

// 一个会话：ORT 会话、它的输入输出名，以及推理用的 RunOptions（取消时在别的线程上置终止标志）
typedef struct {
    OrtSession *session;
    OrtRunOptions *run_options;
    char *input_name;
    char *output_name;
} Session;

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

// 读第 0 个输入 / 输出的名字，拷一份自己管（ORT 分配的那份立刻还回去）
static OrtStatus *copy_name(OrtSession *session, int output, char **name) {
    OrtAllocator *allocator = NULL;
    OrtStatus *status = g_api->GetAllocatorWithDefaultOptions(&allocator);
    if (status != NULL) return status;
    char *value = NULL;
    status = output
             ? g_api->SessionGetOutputName(session, 0, allocator, &value)
             : g_api->SessionGetInputName(session, 0, allocator, &value);
    if (status != NULL) return status;
    *name = strdup(value);
    OrtStatus *freed = g_api->AllocatorFree(allocator, value);
    if (freed != NULL) g_api->ReleaseStatus(freed);
    return NULL;
}

static void free_session(Session *s) {
    if (s == NULL) return;
    if (s->session != NULL) g_api->ReleaseSession(s->session);
    if (s->run_options != NULL) g_api->ReleaseRunOptions(s->run_options);
    free(s->input_name);
    free(s->output_name);
    free(s);
}

static void put_error(JNIEnv *env, jobjectArray error, jstring message) {
    if (error != NULL && (*env)->GetArrayLength(env, error) > 0) {
        (*env)->SetObjectArrayElement(env, error, 0, message);
    }
}

JNIEXPORT jlong JNICALL
Java_com_github_mytv_music_separation_OrtBridge_nativeCreateSession(
        JNIEnv *env, jclass clazz, jstring model, jint threads, jobjectArray error) {
    if (g_api == NULL) return 0;
    Session *s = (Session *) calloc(1, sizeof(Session));
    if (s == NULL) {
        put_error(env, error, (*env)->NewStringUTF(env, "out of memory"));
        return 0;
    }
    OrtSessionOptions *options = NULL;
    OrtStatus *status = g_api->CreateSessionOptions(&options);
    if (status == NULL) status = g_api->SetIntraOpNumThreads(options, threads);
    if (status == NULL) status = g_api->SetSessionGraphOptimizationLevel(options, ORT_ENABLE_ALL);
    /*
     * MDX-Net 一段 2048x256 的中间张量单层就上百 MB。默认的 CPU arena 按 2 的幂往上扩、用完不还，
     * 内存模式又按整图峰值预留：桌面上实测常驻 1.1 GB，2 GB 内存的手机直接被 lmkd 杀掉。
     * 两个都关：峰值约 600 MB，推理完回落到 110 MB 左右，速度不变。
     */
    if (status == NULL) status = g_api->DisableCpuMemArena(options);
    if (status == NULL) status = g_api->DisableMemPattern(options);
    if (status == NULL) {
        const char *file = (*env)->GetStringUTFChars(env, model, NULL);
        status = g_api->CreateSession(g_env, file, options, &s->session);
        (*env)->ReleaseStringUTFChars(env, model, file);
    }
    if (options != NULL) g_api->ReleaseSessionOptions(options);
    if (status == NULL) {
        size_t inputs = 0;
        size_t outputs = 0;
        status = g_api->SessionGetInputCount(s->session, &inputs);
        if (status == NULL) status = g_api->SessionGetOutputCount(s->session, &outputs);
        if (status == NULL && (inputs != 1 || outputs < 1)) {
            free_session(s);
            put_error(env, error, (*env)->NewStringUTF(env, "model must have one input and at least one output"));
            return 0;
        }
    }
    if (status == NULL) status = copy_name(s->session, 0, &s->input_name);
    if (status == NULL) status = copy_name(s->session, 1, &s->output_name);
    if (status == NULL) status = g_api->CreateRunOptions(&s->run_options);
    if (status == NULL && (s->input_name == NULL || s->output_name == NULL)) {
        free_session(s);
        put_error(env, error, (*env)->NewStringUTF(env, "out of memory"));
        return 0;
    }
    if (status != NULL) {
        put_error(env, error, take_status(env, status));
        free_session(s);
        return 0;
    }
    return (jlong) (intptr_t) s;
}

// 形状各维的乘积；有非正的维度返回 -1
static int64_t element_count(const int64_t *shape, size_t rank) {
    int64_t count = 1;
    for (size_t i = 0; i < rank; i++) {
        if (shape[i] <= 0) return -1;
        count *= shape[i];
    }
    return count;
}

JNIEXPORT jstring JNICALL
Java_com_github_mytv_music_separation_OrtBridge_nativeRun(
        JNIEnv *env, jclass clazz, jlong handle,
        jfloatArray input, jlongArray input_shape, jfloatArray output, jlongArray output_shape) {
    if (g_api == NULL || handle == 0) return (*env)->NewStringUTF(env, "session not ready");
    Session *s = (Session *) (intptr_t) handle;
    jsize in_rank = (*env)->GetArrayLength(env, input_shape);
    jsize out_rank = (*env)->GetArrayLength(env, output_shape);
    if (in_rank <= 0 || in_rank > 8 || out_rank <= 0 || out_rank > 8) {
        return (*env)->NewStringUTF(env, "bad tensor rank");
    }
    int64_t in_dims[8];
    int64_t out_dims[8];
    (*env)->GetLongArrayRegion(env, input_shape, 0, in_rank, (jlong *) in_dims);
    (*env)->GetLongArrayRegion(env, output_shape, 0, out_rank, (jlong *) out_dims);
    jsize length = (*env)->GetArrayLength(env, input);
    if (element_count(in_dims, (size_t) in_rank) != (int64_t) length) {
        return (*env)->NewStringUTF(env, "input size mismatch");
    }
    int64_t out_count = element_count(out_dims, (size_t) out_rank);
    if (out_count < 0 || out_count > (int64_t) (*env)->GetArrayLength(env, output)) {
        return (*env)->NewStringUTF(env, "output size mismatch");
    }

    jfloat *data = (*env)->GetFloatArrayElements(env, input, NULL);
    if (data == NULL) return (*env)->NewStringUTF(env, "out of memory");
    OrtMemoryInfo *memory = NULL;
    OrtValue *x = NULL;
    OrtValue *y = NULL;
    OrtTensorTypeAndShapeInfo *info = NULL;
    jstring result = NULL;
    OrtStatus *status = g_api->RunOptionsUnsetTerminate(s->run_options);
    if (status == NULL) status = g_api->CreateCpuMemoryInfo(OrtArenaAllocator, OrtMemTypeDefault, &memory);
    if (status == NULL) {
        status = g_api->CreateTensorWithDataAsOrtValue(
                memory, data, (size_t) length * sizeof(float), in_dims, (size_t) in_rank,
                ONNX_TENSOR_ELEMENT_DATA_TYPE_FLOAT, &x);
    }
    if (status == NULL) {
        const char *input_names[] = {s->input_name};
        const char *output_names[] = {s->output_name};
        status = g_api->Run(s->session, s->run_options, input_names, (const OrtValue *const *) &x, 1,
                            output_names, 1, &y);
    }
    if (status == NULL) status = g_api->GetTensorTypeAndShape(y, &info);
    if (status == NULL) {
        // 输出的维度、类型都得和调用方说的一样，不然按位置拷就错了
        size_t rank = 0;
        ONNXTensorElementDataType type = ONNX_TENSOR_ELEMENT_DATA_TYPE_UNDEFINED;
        int64_t dims[8];
        status = g_api->GetTensorElementType(info, &type);
        if (status == NULL) status = g_api->GetDimensionsCount(info, &rank);
        if (status == NULL && rank == (size_t) out_rank) status = g_api->GetDimensions(info, dims, rank);
        if (status == NULL) {
            int same = type == ONNX_TENSOR_ELEMENT_DATA_TYPE_FLOAT && rank == (size_t) out_rank;
            for (size_t i = 0; same && i < rank; i++) same = dims[i] == out_dims[i];
            if (!same) result = (*env)->NewStringUTF(env, "output shape mismatch");
        }
    }
    if (status == NULL && result == NULL) {
        float *values = NULL;
        status = g_api->GetTensorMutableData(y, (void **) &values);
        if (status == NULL) (*env)->SetFloatArrayRegion(env, output, 0, (jsize) out_count, values);
    }
    if (status != NULL) result = take_status(env, status);
    if (info != NULL) g_api->ReleaseTensorTypeAndShapeInfo(info);
    if (y != NULL) g_api->ReleaseValue(y);
    if (x != NULL) g_api->ReleaseValue(x);
    if (memory != NULL) g_api->ReleaseMemoryInfo(memory);
    (*env)->ReleaseFloatArrayElements(env, input, data, JNI_ABORT);
    return result;
}

JNIEXPORT void JNICALL
Java_com_github_mytv_music_separation_OrtBridge_nativeTerminate(JNIEnv *env, jclass clazz, jlong handle) {
    if (g_api == NULL || handle == 0) return;
    Session *s = (Session *) (intptr_t) handle;
    OrtStatus *status = g_api->RunOptionsSetTerminate(s->run_options);
    if (status != NULL) g_api->ReleaseStatus(status);
}

JNIEXPORT void JNICALL
Java_com_github_mytv_music_separation_OrtBridge_nativeRelease(JNIEnv *env, jclass clazz, jlong handle) {
    if (g_api == NULL || handle == 0) return;
    free_session((Session *) (intptr_t) handle);
}
