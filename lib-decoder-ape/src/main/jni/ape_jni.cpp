#include <jni.h>

#include <algorithm>
#include <cstring>
#include <memory>
#include <vector>

#include "All.h"
#include "IAPEIO.h"
#include "MACLib.h"

namespace {

/**
 * Memory-backed IAPEIO.
 *
 * The extractor reads the file sequentially and feeds every compressed frame here.
 * The SDK's CAPEDecompress reads one whole frame at a time (Seek + Read), so the
 * buffer only has to cover the frames around the current playback position.
 */
class VirtualApeIO final : public APE::IAPEIO {
public:
    VirtualApeIO(std::vector<uint8_t> header, int64_t fileSize)
        : header_(std::move(header)),
          windowStart_(static_cast<int64_t>(header_.size())),
          position_(0),
          size_(fileSize) {}

    int Open(const APE::str_utfn *, bool) override { return APE_ERROR_SUCCESS; }
    int Close() override { return APE_ERROR_SUCCESS; }
    int Write(const void *, APE::int64, APE::int64 *) override { return APE_ERROR_IO_WRITE; }
    int Create(const APE::str_utfn *) override { return APE_ERROR_IO_WRITE; }
    int Delete() override { return APE_ERROR_SUCCESS; }
    int SetEOF() override { return APE_ERROR_SUCCESS; }
    unsigned char *GetBuffer(int *) override { return nullptr; }

    int Read(void *buffer, APE::int64 bytesToRead, APE::int64 *bytesRead) override {
        if (bytesToRead < 0) return APE_ERROR_IO_READ;
        if (bytesRead != nullptr) *bytesRead = 0;

        auto *out = static_cast<uint8_t *>(buffer);
        int64_t left = bytesToRead;
        const int64_t headerEnd = static_cast<int64_t>(header_.size());
        const int64_t windowEnd = windowStart_ + static_cast<int64_t>(window_.size());

        while (left > 0) {
            int64_t copied = 0;
            if (position_ >= 0 && position_ < headerEnd) {
                copied = std::min(left, headerEnd - position_);
                std::memcpy(out, header_.data() + position_, static_cast<size_t>(copied));
            } else if (position_ >= windowStart_ && position_ < windowEnd) {
                copied = std::min(left, windowEnd - position_);
                std::memcpy(out, window_.data() + (position_ - windowStart_), static_cast<size_t>(copied));
            } else {
                // Reads past the end (tag/terminator padding) and reads during the
                // initial header probe are zero-filled. Missing audio data is an error.
                const bool pastEnd = size_ >= 0 && position_ >= size_;
                if (!pastEnd && !allowMissing_) return APE_ERROR_IO_READ;
                std::memset(out, 0, static_cast<size_t>(left));
                position_ += left;
                if (bytesRead != nullptr) *bytesRead = bytesToRead;
                return APE_ERROR_SUCCESS;
            }

            out += copied;
            position_ += copied;
            left -= copied;
        }

        if (bytesRead != nullptr) *bytesRead = bytesToRead;
        return APE_ERROR_SUCCESS;
    }

    int Seek(APE::int64 offset, APE::SeekMethod method) override {
        int64_t base = 0;
        switch (method) {
            case APE::SeekFileBegin: base = 0; break;
            case APE::SeekFileCurrent: base = position_; break;
            case APE::SeekFileEnd: base = size_; break;
            default: return APE_ERROR_BAD_PARAMETER;
        }
        const int64_t target = base + offset;
        if (target < 0) return APE_ERROR_BAD_PARAMETER;
        position_ = target;
        return APE_ERROR_SUCCESS;
    }

    APE::int64 GetPosition() override { return position_; }
    APE::int64 GetSize() override { return size_; }

    void SetAllowMissing(bool allow) { allowMissing_ = allow; }

    void Feed(int64_t offset, const uint8_t *data, size_t length) {
        // A frame is fed in order. A different offset means playback restarted
        // at a seek point, so the old window no longer applies.
        if (window_.empty() || offset != windowStart_ + static_cast<int64_t>(window_.size())) {
            windowStart_ = offset;
            window_.clear();
        }
        window_.insert(window_.end(), data, data + length);
    }

    void TrimTo(int64_t keepFrom) {
        if (keepFrom <= windowStart_) return;
        const int64_t drop = keepFrom - windowStart_;
        if (drop >= static_cast<int64_t>(window_.size())) {
            window_.clear();
            windowStart_ = keepFrom;
            return;
        }
        window_.erase(window_.begin(), window_.begin() + static_cast<size_t>(drop));
        windowStart_ = keepFrom;
    }

private:
    std::vector<uint8_t> header_;
    std::vector<uint8_t> window_;
    int64_t windowStart_;
    int64_t position_;
    int64_t size_;
    bool allowMissing_ = true;
};

struct ApeHandle {
    std::unique_ptr<VirtualApeIO> io;
    APE::IAPEDecompress *decoder = nullptr;
    ~ApeHandle() {
        if (decoder != nullptr) {
            delete decoder;
            decoder = nullptr;
        }
    }
};

ApeHandle *FromHandle(jlong handle) {
    return reinterpret_cast<ApeHandle *>(handle);
}

}  // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_github_mytv_music_ape_ApeDecoderJni_nativeOpen(JNIEnv *env, jobject, jbyteArray header, jlong fileLength) {
    if (header == nullptr) return 0;
    const jsize headerLength = env->GetArrayLength(header);
    if (headerLength <= 0) return 0;

    std::vector<uint8_t> headerBytes(static_cast<size_t>(headerLength));
    env->GetByteArrayRegion(header, 0, headerLength, reinterpret_cast<jbyte *>(headerBytes.data()));

    auto handle = std::unique_ptr<ApeHandle>(new ApeHandle());
    handle->io = std::unique_ptr<VirtualApeIO>(
        new VirtualApeIO(std::move(headerBytes), fileLength));

    int errorCode = 0;
    handle->decoder = CreateIAPEDecompressEx(handle->io.get(), &errorCode);
    if (handle->decoder == nullptr || errorCode != APE_ERROR_SUCCESS) {
        return 0;
    }
    handle->decoder->SetNumberOfThreads(1);
    handle->io->SetAllowMissing(false);
    return reinterpret_cast<jlong>(handle.release());
}

JNIEXPORT void JNICALL
Java_com_github_mytv_music_ape_ApeDecoderJni_nativeFeed(JNIEnv *env, jobject, jlong handle, jlong offset,
                                                   jbyteArray data, jint length) {
    if (handle == 0 || data == nullptr || length <= 0) return;
    ApeHandle *ape = FromHandle(handle);
    std::vector<uint8_t> bytes(static_cast<size_t>(length));
    env->GetByteArrayRegion(data, 0, length, reinterpret_cast<jbyte *>(bytes.data()));
    ape->io->Feed(offset, bytes.data(), bytes.size());
}

JNIEXPORT jint JNICALL
Java_com_github_mytv_music_ape_ApeDecoderJni_nativeDecode(JNIEnv *env, jobject, jlong handle, jlong startBlock,
                                                     jint blocks, jbyteArray output) {
    if (handle == 0 || output == nullptr) return -1;
    ApeHandle *ape = FromHandle(handle);
    const jsize outputLength = env->GetArrayLength(output);

    int errorCode = ape->decoder->Seek(startBlock);
    if (errorCode != APE_ERROR_SUCCESS) return -errorCode;

    std::vector<uint8_t> pcm(static_cast<size_t>(outputLength));
    APE::IAPEDecompress::APE_GET_DATA_PROCESSING processing = {};
    processing.bApplyFloatProcessing = true;
    processing.bApplySigned8BitProcessing = true;
    processing.bApplyBigEndianProcessing = true;
    APE::int64 blocksRetrieved = 0;
    errorCode = ape->decoder->GetData(pcm.data(), blocks, &blocksRetrieved, &processing);
    if (errorCode != APE_ERROR_SUCCESS) return -errorCode;

    if (blocksRetrieved <= 0) return 0;
    const APE::int64 blockAlign = ape->decoder->GetInfo(APE::IAPEDecompress::APE_INFO_BLOCK_ALIGN);
    const auto written = static_cast<jsize>(
        std::min<APE::int64>(outputLength, blocksRetrieved * blockAlign));
    env->SetByteArrayRegion(output, 0, written, reinterpret_cast<const jbyte *>(pcm.data()));
    return static_cast<jint>(blocksRetrieved);
}

JNIEXPORT void JNICALL
Java_com_github_mytv_music_ape_ApeDecoderJni_nativeTrim(JNIEnv *, jobject, jlong handle, jlong keepFrom) {
    if (handle == 0) return;
    FromHandle(handle)->io->TrimTo(keepFrom);
}

JNIEXPORT void JNICALL
Java_com_github_mytv_music_ape_ApeDecoderJni_nativeClose(JNIEnv *, jobject, jlong handle) {
    if (handle == 0) return;
    delete FromHandle(handle);
}

}  // extern "C"
